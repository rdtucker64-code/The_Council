package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import java.util.UUID

object DndTownService {

    fun isShoppingOrCommerceIntent(playerText: String): Boolean {
        val t = playerText.lowercase()
        return t.contains("shop") || t.contains("store") || t.contains("merchant") ||
                t.contains("blacksmith") || t.contains("forge") || t.contains("armorer") ||
                t.contains("weaponsmith") || t.contains("apothecary") || t.contains("potion") ||
                t.contains("salvage") || t.contains("scrapper") || t.contains("buy") ||
                t.contains("sell") || t.contains("market") || t.contains("exchange") ||
                t.contains("trader") || t.contains("bazaar") || t.contains("outfitter")
    }

    fun isJobBoardIntent(playerText: String): Boolean {
        val t = playerText.lowercase()
        return t.contains("job board") || t.contains("notice board") || t.contains("bounty board") ||
                t.contains("bulletin") || t.contains("bounties") || t.contains("contracts") ||
                t.contains("notice") || t.contains("board")
    }

    suspend fun resolveOrCreateSettlement(
        campaignId: String,
        locationName: String,
        storyRepository: StoryRepository,
        skin: CampaignSkin
    ): SettlementEntity {
        val locs = storyRepository.getLocations(campaignId)
        val curLoc = locs.firstOrNull {
            it.name.equals(locationName, ignoreCase = true) ||
                locationName.contains(it.name, ignoreCase = true) ||
                it.name.contains(locationName, ignoreCase = true)
        }
        val existing = storyRepository.getSettlements(campaignId)
        val matched = (if (curLoc != null) existing.firstOrNull { it.locationId == curLoc.id } else null)
            ?: existing.firstOrNull {
                it.name.equals(locationName, ignoreCase = true) ||
                    locationName.contains(it.name, ignoreCase = true) ||
                    it.name.contains(locationName, ignoreCase = true)
            }
        if (matched != null) {
            if (matched.locationId.isBlank() && curLoc != null) {
                val linked = matched.copy(locationId = curLoc.id)
                storyRepository.saveSettlement(linked)
                return linked
            }
            return matched
        }

        val cleanName = curLoc?.name ?: locationName.ifBlank { "Settlement" }
        val newSettlement = SettlementEntity(
            id = "set_" + UUID.randomUUID().toString().take(8),
            campaignId = campaignId,
            name = cleanName,
            type = if (cleanName.contains("Outpost", ignoreCase = true)) "Outpost" else "Town",
            region = curLoc?.region?.ifBlank { "Local Region" } ?: "Local Region",
            controllingFaction = "Local Inhabitants",
            description = curLoc?.baseDescription?.ifBlank { curLoc.region }?.ifBlank { "A settlement in the region." }
                ?: "A settlement in the region.",
            locationId = curLoc?.id.orEmpty(),
            controllingFactionId = ""
        )
        storyRepository.saveSettlement(newSettlement)
        return newSettlement
    }

    private data class ShopSpec(
        val name: String,
        val type: String,
        val ownerName: String,
        val personality: String = "Practical and sharp-eyed merchant.",
        val motivation: String = "Earn a decent living trading goods."
    )

    internal fun parseGeneratedShops(raw: String): List<Triple<String, String, String>> {
        return parseGeneratedShopSpecs(raw).map { Triple(it.name, it.type, it.ownerName) }
    }

    private fun parseGeneratedShopSpecs(raw: String): List<ShopSpec> {
        val out = mutableListOf<ShopSpec>()
        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("SHOP:", ignoreCase = true)) continue
            val payload = trimmed.substringAfter(":").trim()
            val parts = payload.split("|").map { it.trim() }
            if (parts.size >= 3 && parts[0].isNotBlank() && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                out.add(
                    ShopSpec(
                        name = parts[0].take(60),
                        type = parts[1].take(40),
                        ownerName = parts[2].take(50),
                        personality = parts.getOrNull(3)?.takeIf { it.isNotBlank() }?.take(120)
                            ?: "Practical and sharp-eyed local proprietor.",
                        motivation = parts.getOrNull(4)?.takeIf { it.isNotBlank() }?.take(120)
                            ?: "Keep the business running in a shifting region."
                    )
                )
            }
        }
        return out.take(3)
    }

    suspend fun ensureShopsForSettlement(
        campaignId: String,
        settlement: SettlementEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin,
        llmCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): List<ShopEntity> {
        val existing = storyRepository.getShopsForSettlement(settlement.id)
        if (existing.isNotEmpty()) return existing

        val locs = storyRepository.getLocations(campaignId)
        val linkedLoc = settlement.locationId.takeIf { it.isNotBlank() }?.let { lid -> locs.firstOrNull { it.id == lid } }
        val settlementDisplayName = linkedLoc?.name?.takeIf { it.isNotBlank() } ?: settlement.name
        val shopLocationId = linkedLoc?.id ?: settlement.locationId

        val isWastelandOrScifi = skin.currencySingular.contains("scrap", ignoreCase = true) ||
                skin.currencySingular.contains("credit", ignoreCase = true) ||
                skin.currencyPlural.contains("credit", ignoreCase = true)

        val canonDigest = storyRepository.loadActiveCanon(campaignId).toCompactDigest(320)
        val generatedSpecs = if (llmCall != null) {
            val sysPrompt = "Design 3 grounded local shops for a tabletop RPG settlement matching the World Canon and setting. " +
                "Output exactly 3 lines in this format and nothing else:\n" +
                "SHOP: <Shop Name> | <Blacksmith or Apothecary or Tavern> | <Proprietor Full Name> | <1-sentence personality> | <1-sentence motivation>"
            val userPrompt = buildString {
                append("SETTLEMENT: $settlementDisplayName (${settlement.type}, ${settlement.region})\n")
                append("CURRENCY: ${skin.currencySingular}/${skin.currencyPlural}\n")
                if (canonDigest.isNotBlank()) append("WORLD CANON: $canonDigest\n")
            }
            val raw = runCatching { llmCall(sysPrompt, userPrompt) }.getOrDefault("")
            parseGeneratedShopSpecs(raw)
        } else {
            emptyList()
        }

        val shops: List<ShopSpec> = if (generatedSpecs.size >= 2) {
            generatedSpecs
        } else {
            val seed = "${campaignId}_${settlement.id}".hashCode().toLong()
            val rand = java.util.Random(seed)
            val tradition = NameGenerator.selectTradition("", rand)
            val usedOwners = HashSet<String>()
            fun nextProceduralOwner(): String {
                repeat(20) {
                    val first = tradition.firstNames[rand.nextInt(tradition.firstNames.size)]
                    val last = tradition.surnames[rand.nextInt(tradition.surnames.size)]
                    val full = "$first $last"
                    if (usedOwners.add(full.lowercase())) return full
                }
                return "${tradition.firstNames.first()} ${tradition.surnames.last()}"
            }
            if (isWastelandOrScifi) {
                listOf(
                    ShopSpec("$settlementDisplayName Gear & Salvage", "Scrap & Equipment", nextProceduralOwner()),
                    ShopSpec("$settlementDisplayName Med & Stim Supply", "Apothecary & Stims", nextProceduralOwner()),
                    ShopSpec("$settlementDisplayName Cantina", "Saloon & Rations", nextProceduralOwner())
                )
            } else {
                listOf(
                    ShopSpec("$settlementDisplayName Smithy & Forge", "Blacksmith", nextProceduralOwner()),
                    ShopSpec("$settlementDisplayName Apothecary", "Apothecary", nextProceduralOwner()),
                    ShopSpec("$settlementDisplayName Common Tavern", "Tavern", nextProceduralOwner())
                )
            }
        }

        val result = mutableListOf<ShopEntity>()
        val npcs = storyRepository.getNpcs(campaignId).toMutableList()
        val npcHomeId = shopLocationId.ifBlank { settlement.id }

        for (spec in shops) {
            val shopName = spec.name
            val shopType = spec.type
            val ownerName = spec.ownerName
            val typeLow = shopType.lowercase()
            val catalog = when {
                typeLow.contains("blacksmith") || typeLow.contains("smith") || typeLow.contains("scrap") || typeLow.contains("gear") || typeLow.contains("arm") || typeLow.contains("weapon") -> DndRulesEngine.blacksmithCatalog()
                typeLow.contains("apoth") || typeLow.contains("stim") || typeLow.contains("med") || typeLow.contains("alchem") || typeLow.contains("heal") -> DndRulesEngine.apothecaryCatalog()
                else -> DndRulesEngine.tavernCatalog()
            }

            // Register shopkeeper NPC first so ShopEntity links by shopkeeperNpcId
            val nextRosterId = StoryRepository.nextRosterId("N", npcs.map { it.rosterId })
            val npcEntity = NpcEntity(
                id = "${campaignId}_$nextRosterId",
                campaignId = campaignId,
                rosterId = nextRosterId,
                name = ownerName,
                homeLocationId = npcHomeId,
                lastSeenLocationId = npcHomeId,
                status = "ALIVE",
                attitude = 0,
                metState = "MET",
                role = "$shopType Proprietor at $shopName",
                settlementId = settlement.id,
                personality = spec.personality,
                motivation = spec.motivation
            )
            storyRepository.saveNpc(npcEntity)
            npcs.add(npcEntity)

            val shop = ShopEntity(
                id = "shop_" + UUID.randomUUID().toString().take(8),
                campaignId = campaignId,
                settlementId = settlement.id,
                name = shopName,
                type = shopType,
                shopkeeperName = npcEntity.name,
                inventoryJson = ShopItem.toJson(catalog),
                locationId = shopLocationId,
                shopkeeperNpcId = npcEntity.id
            )
            storyRepository.saveShop(shop)
            result.add(shop)
        }

        return result
    }

    suspend fun ensureJobsForSettlement(
        campaignId: String,
        settlement: SettlementEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin
    ): List<QuestEntity> {
        val targetLocId = settlement.locationId.ifBlank { settlement.id }
        val existing = storyRepository.getOfferedQuestsForLocation(
            campaignId = campaignId,
            locationId = settlement.locationId,
            settlementId = settlement.id
        )
        if (existing.isNotEmpty()) return existing

        val isWasteland = skin.currencySingular.contains("scrap", ignoreCase = true) ||
                skin.currencySingular.contains("credit", ignoreCase = true) ||
                skin.currencyPlural.contains("credit", ignoreCase = true)

        val jobData = if (isWasteland) {
            listOf(
                Triple("Bounty: Scavenger Raiders", "Scavengers have been harassing supply haulers along the ridge. Clear them out.", 60),
                Triple("Salvage Run: Abandoned Comm Relay", "Retrieve three functional power cells from the derelict relay station.", 45),
                Triple("Escort: Water Caravan", "Guard the water purveyor's tanker wagon across the sun-baked gulch.", 75)
            )
        } else {
            listOf(
                Triple("Bounty: Road Bandits", "Brigands have set up an ambush along the main highway. Clear the road.", 50),
                Triple("Gathering: Rare Herb Harvest", "Collect wild sunbloom roots from the valley for the medicine chest.", 35),
                Triple("Investigation: Stolen Cargo", "A merchant wagon arrived missing half its freight. Track down the missing goods.", 60)
            )
        }

        val currentDay = storyRepository.getState(campaignId)?.day ?: 1
        val allQuests = storyRepository.getQuests(campaignId).toMutableList()
        val result = mutableListOf<QuestEntity>()
        for ((title, desc, reward) in jobData) {
            val rosterId = StoryRepository.nextRosterId("Q", allQuests.map { it.rosterId })
            val questId = "job_" + UUID.randomUUID().toString().take(8)
            val quest = QuestEntity(
                id = questId,
                campaignId = campaignId,
                rosterId = rosterId,
                title = title,
                status = "OFFERED",
                giverNpcId = "",
                targetLocationId = targetLocId,
                rewardXp = reward * 2,
                rewardGold = reward,
                rewardGranted = false,
                deadlineDay = currentDay + 4,
                sortIndex = allQuests.size
            )
            storyRepository.saveQuest(quest)
            storyRepository.saveQuestStep(
                QuestStepEntity(
                    id = "${questId}_S1",
                    campaignId = campaignId,
                    questId = questId,
                    rosterId = "${rosterId}.1",
                    idx = 0,
                    text = desc,
                    playerText = desc,
                    status = "ACTIVE",
                    triggerType = "MANUAL"
                )
            )
            allQuests.add(quest)
            result.add(quest)
        }
        return result
    }
}
