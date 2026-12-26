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
        val existing = storyRepository.getSettlements(campaignId)
        val matched = existing.firstOrNull {
            it.name.equals(locationName, ignoreCase = true) ||
            locationName.contains(it.name, ignoreCase = true) ||
            it.name.contains(locationName, ignoreCase = true)
        }
        if (matched != null) return matched

        val locs = storyRepository.getLocations(campaignId)
        val curLoc = locs.firstOrNull {
            it.name.equals(locationName, ignoreCase = true) ||
            locationName.contains(it.name, ignoreCase = true) ||
            it.name.contains(locationName, ignoreCase = true)
        }

        val cleanName = curLoc?.name ?: locationName.ifBlank { "Settlement" }
        val newSettlement = SettlementEntity(
            id = "set_" + UUID.randomUUID().toString().take(8),
            campaignId = campaignId,
            name = cleanName,
            type = if (cleanName.contains("Outpost", ignoreCase = true)) "Outpost" else "Town",
            region = curLoc?.region?.ifBlank { "Local Region" } ?: "Local Region",
            controllingFaction = "Local Inhabitants",
            description = curLoc?.region?.ifBlank { "A settlement in the region." } ?: "A settlement in the region."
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
        kbDao: KbEntryDao,
        skin: CampaignSkin,
        llmCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): List<ShopEntity> {
        val existing = storyRepository.getShopsForSettlement(settlement.id)
        if (existing.isNotEmpty()) return existing

        val isWastelandOrScifi = skin.currencySingular.contains("scrap", ignoreCase = true) ||
                skin.currencySingular.contains("credit", ignoreCase = true) ||
                skin.currencyPlural.contains("credit", ignoreCase = true)

        val canonDigest = CampaignCanon.loadActive(campaignId, kbDao).toCompactDigest(320)
        val generatedSpecs = if (llmCall != null) {
            val sysPrompt = "Design 3 grounded local shops for a tabletop RPG settlement matching the World Canon and setting. " +
                "Output exactly 3 lines in this format and nothing else:\n" +
                "SHOP: <Shop Name> | <Blacksmith or Apothecary or Tavern> | <Proprietor Full Name> | <1-sentence personality> | <1-sentence motivation>"
            val userPrompt = buildString {
                append("SETTLEMENT: ${settlement.name} (${settlement.type}, ${settlement.region})\n")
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
                    ShopSpec("${settlement.name} Gear & Salvage", "Scrap & Equipment", nextProceduralOwner()),
                    ShopSpec("${settlement.name} Med & Stim Supply", "Apothecary & Stims", nextProceduralOwner()),
                    ShopSpec("${settlement.name} Cantina", "Saloon & Rations", nextProceduralOwner())
                )
            } else {
                listOf(
                    ShopSpec("${settlement.name} Smithy & Forge", "Blacksmith", nextProceduralOwner()),
                    ShopSpec("${settlement.name} Apothecary", "Apothecary", nextProceduralOwner()),
                    ShopSpec("${settlement.name} Common Tavern", "Tavern", nextProceduralOwner())
                )
            }
        }

        val result = mutableListOf<ShopEntity>()
        val kbId = campaignKbId(campaignId)
        val npcs = storyRepository.getNpcs(campaignId).toMutableList()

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
            val shop = ShopEntity(
                id = "shop_" + UUID.randomUUID().toString().take(8),
                campaignId = campaignId,
                settlementId = settlement.id,
                name = shopName,
                type = shopType,
                shopkeeperName = ownerName,
                inventoryJson = ShopItem.toJson(catalog)
            )
            storyRepository.saveShop(shop)
            result.add(shop)

            // Register shopkeeper NPC
            val nextRosterId = StoryRepository.nextRosterId("N", npcs.map { it.rosterId })
            val npcEntity = NpcEntity(
                id = "${campaignId}_$nextRosterId",
                campaignId = campaignId,
                rosterId = nextRosterId,
                name = ownerName,
                homeLocationId = settlement.id,
                lastSeenLocationId = settlement.id,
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

            // Save KB Note
            val fields = LinkedHashMap<String, Any>().apply {
                put("Role", npcEntity.role)
                put("Attitude", "neutral (0)")
                put("Personality", npcEntity.personality)
                put("Location", settlement.name)
            }
            KbNotes.saveFromData(kbDao, kbId, null, NoteData("NPC", ownerName, fields), pinned = false, topic = "NPCs")
        }

        return result
    }

    suspend fun ensureJobsForSettlement(
        campaignId: String,
        settlement: SettlementEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin
    ): List<JobEntity> {
        val existing = storyRepository.getJobsForSettlement(settlement.id)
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

        val result = mutableListOf<JobEntity>()
        for ((title, desc, reward) in jobData) {
            val job = JobEntity(
                id = "job_" + UUID.randomUUID().toString().take(8),
                campaignId = campaignId,
                settlementId = settlement.id,
                title = title,
                jobType = if (title.startsWith("Bounty")) "Bounty" else if (title.startsWith("Escort")) "Escort" else "Investigation",
                issuer = "${settlement.name} Notice Board",
                description = desc,
                rewardGp = reward,
                rewardXp = reward * 2,
                status = "AVAILABLE",
                postedDay = 1,
                expiresDay = 5
            )
            storyRepository.saveJob(job)
            result.add(job)
        }
        return result
    }
}
