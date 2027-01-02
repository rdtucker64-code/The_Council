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

    private val PROCEDURAL_MERCHANT_PERSONAS: List<Pair<String, String>> = listOf(
        "Brisk, loud-voiced, and proud of every item on the shelves." to "Keep trade brisk and outshine rival stalls.",
        "Soft-spoken, meticulous, and quick to inspect every coin under the light." to "Maintain an impeccable reputation for honest stock.",
        "Dry-humored, watchful, and fond of trading local gossip alongside goods." to "Hear every rumor passing through town before anyone else.",
        "Warm, talkative, and quick to offer samples or practical travel advice." to "Make every traveler remember this stall on their return trip.",
        "Terse, weathered, and protective of hard-won inventory." to "Keep the shelves stocked despite lean supply routes.",
        "Curious, fidgety, and eager to examine rare curiosities or odd salvage." to "Acquire one truly extraordinary piece to display."
    )

    fun catalogForShopRole(shopType: String, shopName: String = ""): List<ShopItem> {
        val combined = "$shopType $shopName".lowercase()
        return when {
            combined.contains("blacksmith") || combined.contains("smith") || combined.contains("scrap") ||
                combined.contains("armorer") || combined.contains("weapon") || combined.contains("forge") ||
                combined.contains("rigging") || combined.contains("shipwright") || combined.contains("quartermaster") ||
                combined.contains("gunsmith") || combined.contains("hardware") || combined.contains("cyber") ||
                combined.contains("outfitter") || combined.contains("gear") -> DndRulesEngine.blacksmithCatalog()
            combined.contains("apoth") || combined.contains("stim") || combined.contains("med") ||
                combined.contains("alchem") || combined.contains("heal") || combined.contains("witch") ||
                combined.contains("tonic") || combined.contains("remedy") || combined.contains("clinic") ||
                combined.contains("herb") -> DndRulesEngine.apothecaryCatalog()
            combined.contains("magic") || combined.contains("arcane") || combined.contains("relic") ||
                combined.contains("curio") || combined.contains("scroll") || combined.contains("rune") ||
                combined.contains("enchant") || combined.contains("crystal") || combined.contains("mystic") ||
                combined.contains("occult") || combined.contains("artifice") || combined.contains("oddities") ||
                combined.contains("wizard") -> DndRulesEngine.magicCuriosCatalog()
            combined.contains("tavern") || combined.contains("inn") || combined.contains("pub") ||
                combined.contains("rumhouse") || combined.contains("saloon") || combined.contains("cantina") ||
                combined.contains("alehouse") || combined.contains("taproom") || combined.contains("brewery") ||
                combined.contains("kitchen") || combined.contains("bakery") -> DndRulesEngine.tavernCatalog()
            else -> DndRulesEngine.generalStoreCatalog()
        }
    }

    private fun distinctProceduralPersona(seed: Long, index: Int, shopType: String): Pair<String, String> {
        val typeHint = shopType.lowercase()
        val baseOffset = kotlin.math.abs((seed xor (index.toLong() * 31L)).toInt()) % PROCEDURAL_MERCHANT_PERSONAS.size
        val pickedIdx = (baseOffset + index) % PROCEDURAL_MERCHANT_PERSONAS.size
        val (basePers, baseMot) = PROCEDURAL_MERCHANT_PERSONAS[pickedIdx]
        return when {
            typeHint.contains("arcane") || typeHint.contains("relic") || typeHint.contains("magic") || typeHint.contains("curio") ->
                "Hushed, sharp-eyed, and fiercely protective of delicate curios." to "Authenticate rare relics without drawing unwanted eyes."
            typeHint.contains("smith") || typeHint.contains("forge") || typeHint.contains("arm") || typeHint.contains("weapon") ->
                "Blunt, soot-smudged, and impatient with shoddy steel." to "Keep blades sharp and commissions paid on time."
            typeHint.contains("apoth") || typeHint.contains("herb") || typeHint.contains("alchem") ->
                "Careful, ink-stained, and precise about every dose and tincture." to "Source clean reagents and keep locals healthy."
            typeHint.contains("tavern") || typeHint.contains("inn") || typeHint.contains("rumhouse") ->
                "Boisterous, quick with a pour, and alert to troublemakers." to "Keep mugs full and brawls outside the door."
            else -> basePers to baseMot
        }
    }

    private data class ShopSpec(
        val name: String,
        val type: String,
        val ownerName: String,
        val personality: String = "",
        val motivation: String = ""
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

    private val TRADE_LOCATION_KEYWORDS = Regex(
        "\\b(town|city|village|settlement|outpost|port|harbor|harbour|station|trading\\s+post|trade\\s+post|" +
            "market|marketplace|bazaar|exchange|plaza|square|docks?|pier|wharf|landing|anchorage|" +
            "tavern|inn|saloon|cantina|pub|hub|colony|fort|citadel|bastion|quarter|district|barge|depot|lode|haven|crossing|waystation)\\b",
        RegexOption.IGNORE_CASE
    )

    private val NON_TRADE_LOCATION_KEYWORDS = Regex(
        "\\b(ruins?|cave|cavern|crypt|tomb|lair|swamp|marsh|wilderness|dungeon|sewer|abyss|chasm|crater|wreck|derelict|wasteland|barrens|jungle|depths|nest)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isTradeCapableLocation(
        location: LocationEntity,
        settlements: List<SettlementEntity>
    ): Boolean {
        if (settlements.any { it.locationId == location.id }) return true
        val combined = "${location.name} ${location.layoutType} ${location.region} ${location.baseDescription}".trim()
        if (combined.isBlank()) return false
        if (NON_TRADE_LOCATION_KEYWORDS.containsMatchIn(location.name) ||
            NON_TRADE_LOCATION_KEYWORDS.containsMatchIn(location.layoutType)
        ) {
            return false
        }
        return TRADE_LOCATION_KEYWORDS.containsMatchIn(combined)
    }

    /**
     * Idempotently ensures at least one committed merchant shop + catalog exists at [location]
     * if [location] is a trade-capable settlement/trading post (and reuses any existing shop at
     * [location.id] without duplicating shops or keepers on repeated calls or existing saves).
     */
    suspend fun ensureMerchantForLocationIfTradeCapable(
        campaignId: String,
        location: LocationEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin
    ): List<ShopEntity> {
        val allShops = storyRepository.getShopsForCampaign(campaignId)
        val allSettlements = storyRepository.getSettlements(campaignId)
        val localSettlementIds = allSettlements.filter { it.locationId == location.id }.map { it.id }.toSet()
        val existingHere = allShops.filter { it.locationId == location.id || it.settlementId in localSettlementIds }
        if (existingHere.isNotEmpty()) {
            // Ensure linked shopkeepers are MET and stationed here (no duplicates)
            val npcsById = storyRepository.getNpcs(campaignId).associateBy { it.id }
            for (shop in existingHere) {
                if (shop.locationId.isBlank()) {
                    storyRepository.saveShop(shop.copy(locationId = location.id))
                }
                val keeper = shop.shopkeeperNpcId.takeIf { it.isNotBlank() }?.let { npcsById[it] }
                if (keeper != null && keeper.status.equals("ALIVE", ignoreCase = true) &&
                    (!keeper.metState.equals("MET", ignoreCase = true) || keeper.lastSeenLocationId.isBlank())
                ) {
                    storyRepository.saveNpc(
                        keeper.copy(
                            metState = "MET",
                            lastSeenLocationId = keeper.lastSeenLocationId.ifBlank { location.id }
                        )
                    )
                }
            }
            return existingHere
        }
        if (!isTradeCapableLocation(location, allSettlements)) {
            return emptyList()
        }
        val settlement = resolveOrCreateSettlement(campaignId, location.name, storyRepository, skin)
        return ensureShopsForSettlement(
            campaignId = campaignId,
            settlement = settlement,
            storyRepository = storyRepository,
            skin = skin,
            llmCall = null
        )
    }

    suspend fun findNearestTradeLocationName(
        campaignId: String,
        currentLocationId: String,
        storyRepository: StoryRepository
    ): String? {
        val locs = storyRepository.getLocations(campaignId)
        val locById = locs.associateBy { it.id }
        val shops = storyRepository.getShopsForCampaign(campaignId)
        val settlements = storyRepository.getSettlements(campaignId)
        val edges = storyRepository.getEdges(campaignId)

        val tradeLocIds = buildSet {
            shops.map { it.locationId }.filter { it.isNotBlank() }.forEach { add(it) }
            settlements.map { it.locationId }.filter { it.isNotBlank() }.forEach { add(it) }
            locs.filter { it.id != currentLocationId && isTradeCapableLocation(it, settlements) }.forEach { add(it.id) }
        } - currentLocationId
        if (tradeLocIds.isEmpty()) return null

        // Prefer directly connected trade location first
        val adjacentIds = edges
            .filter { !it.hidden && (it.fromId == currentLocationId || it.toId == currentLocationId) }
            .map { if (it.fromId == currentLocationId) it.toId else it.fromId }
        adjacentIds.firstOrNull { it in tradeLocIds }?.let { return locById[it]?.name }

        // Next prefer any location with an existing committed shop
        shops.firstOrNull { it.locationId in tradeLocIds }?.let { return locById[it.locationId]?.name }
        return tradeLocIds.firstNotNullOfOrNull { locById[it]?.name }
    }

    suspend fun ensureShopsForSettlement(
        campaignId: String,
        settlement: SettlementEntity,
        storyRepository: StoryRepository,
        skin: CampaignSkin,
        llmCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): List<ShopEntity> {
        val existingBySettlement = storyRepository.getShopsForSettlement(settlement.id)
        if (existingBySettlement.isNotEmpty()) return existingBySettlement

        val locs = storyRepository.getLocations(campaignId)
        val linkedLoc = settlement.locationId.takeIf { it.isNotBlank() }?.let { lid -> locs.firstOrNull { it.id == lid } }
        val settlementDisplayName = linkedLoc?.name?.takeIf { it.isNotBlank() } ?: settlement.name
        val shopLocationId = linkedLoc?.id ?: settlement.locationId

        val shopTypes = skin.effectiveShopTypes(settlement.type, settlement.region)
        val shopTypesList = shopTypes.joinToString(", ")
        val skinBlock = skin.toCompactSkinBlock()
        val nameStyle = skin.nameStyleSummary()

        val canonDigest = storyRepository.loadActiveCanon(campaignId).toCompactDigest(320)
        val generatedSpecs = if (llmCall != null) {
            val sysPrompt = "Design 3 grounded local shops for a tabletop RPG settlement matching the World Canon, campaign skin, and naming style. " +
                "Do not use markdown. Output exactly 3 lines in this format and nothing else:\n" +
                "SHOP: <Shop Name> | <one of: $shopTypesList> | <Proprietor Name matching the naming style> | <1-sentence personality> | <1-sentence motivation>"
            val userPrompt = buildString {
                append("SETTLEMENT: $settlementDisplayName (${settlement.type}, ${settlement.region})\n")
                if (skinBlock.isNotBlank()) append("$skinBlock\n")
                if (nameStyle.isNotBlank()) append("NAMING STYLE: $nameStyle\n")
                append("SHOP TYPES FOR THIS SETTLEMENT: $shopTypesList\n")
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
            val tradition = NameGenerator.selectTradition(skin.nameTradition, rand)
            val usedOwners = HashSet<String>()
            val combinedNameHint = "${skin.nameTradition} ${skin.epithetPolicy}".lowercase()
            val useEpithets = Regex("\\b(epithet|nickname|byname|handle|pirate|nautical|seafaring|buccaneer|corsair|outlaw|gang|moniker|callsign)\\b")
                .containsMatchIn(combinedNameHint) &&
                !Regex("\\b(no epithets|without epithets|epithets?:\\s*none|avoid epithets)\\b").containsMatchIn(combinedNameHint)
            val nauticalContext = Regex("\\b(pirate|nautical|seafaring|maritime|harbor|port|cove|ship|sea|buccaneer|corsair)\\b")
                .containsMatchIn("$combinedNameHint ${settlement.type} ${settlement.region} ${shopTypesList}".lowercase())
            val epithetHandles = if (nauticalContext) {
                listOf("Captain", "Peg-Leg", "Salt-Beard", "Red-Handed", "Iron-Jaw", "Barnacle", "One-Eyed", "Copper-Hook", "Storm-Eye")
            } else {
                listOf("Iron-Jaw", "Red-Handed", "Quick-Eye", "Brass-Knuckle", "Cold-Iron", "Ash-Hand", "Long-Shot", "Split-Ear", "Grim-Smile")
            }
            fun nextProceduralOwner(): String {
                repeat(24) {
                    val first = tradition.firstNames[rand.nextInt(tradition.firstNames.size)]
                    val last = tradition.surnames[rand.nextInt(tradition.surnames.size)]
                    val full = if (useEpithets) {
                        val handle = epithetHandles[rand.nextInt(epithetHandles.size)]
                        if (handle == "Captain") "Captain $last" else "$handle $first"
                    } else {
                        "$first $last"
                    }
                    if (usedOwners.add(full.lowercase())) return full
                }
                return "${tradition.firstNames.first()} ${tradition.surnames.last()}"
            }
            shopTypes.take(3).mapIndexed { idx, shopType ->
                val cleanType = shopType.trim()
                val shopName = "$settlementDisplayName $cleanType"
                val (pers, mot) = distinctProceduralPersona(seed, idx, cleanType)
                ShopSpec(
                    name = shopName.take(60),
                    type = cleanType.take(40),
                    ownerName = nextProceduralOwner(),
                    personality = pers,
                    motivation = mot
                )
            }
        }

        val result = mutableListOf<ShopEntity>()
        val npcs = storyRepository.getNpcs(campaignId).toMutableList()
        val npcHomeId = shopLocationId.ifBlank { settlement.id }

        shops.forEachIndexed { idx, spec ->
            val shopName = spec.name
            val shopType = spec.type
            val ownerName = spec.ownerName
            val catalog = catalogForShopRole(shopType, shopName)
            val fallbackPersona = distinctProceduralPersona("${campaignId}_${settlement.id}".hashCode().toLong(), idx, shopType)
            val finalPersonality = spec.personality.trim().ifBlank { fallbackPersona.first }
            val finalMotivation = spec.motivation.trim().ifBlank { fallbackPersona.second }

            // Reuse existing matching NPC personality if already committed, rather than overwriting with a template
            val existingKeeper = npcs.firstOrNull { it.name.equals(ownerName, ignoreCase = true) && it.status.equals("ALIVE", ignoreCase = true) }
            val npcEntity = if (existingKeeper != null) {
                val updated = existingKeeper.copy(
                    homeLocationId = existingKeeper.homeLocationId.ifBlank { npcHomeId },
                    lastSeenLocationId = existingKeeper.lastSeenLocationId.ifBlank { npcHomeId },
                    metState = "MET",
                    settlementId = existingKeeper.settlementId.ifBlank { settlement.id },
                    personality = existingKeeper.personality.ifBlank { finalPersonality },
                    motivation = existingKeeper.motivation.ifBlank { finalMotivation }
                )
                storyRepository.saveNpc(updated)
                updated
            } else {
                val nextRosterId = StoryRepository.nextRosterId("N", npcs.map { it.rosterId })
                val created = NpcEntity(
                    id = "${campaignId}_$nextRosterId",
                    campaignId = campaignId,
                    rosterId = nextRosterId,
                    name = ownerName,
                    homeLocationId = npcHomeId,
                    lastSeenLocationId = npcHomeId,
                    status = "ALIVE",
                    attitude = 0,
                    metState = "MET",
                    role = "$shopType Proprietor",
                    settlementId = settlement.id,
                    personality = finalPersonality,
                    motivation = finalMotivation
                )
                storyRepository.saveNpc(created)
                npcs.add(created)
                created
            }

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
        val heroLevel = (storyRepository.getCharacterSheet(campaignId)?.level ?: 1).coerceAtLeast(1)
        val result = mutableListOf<QuestEntity>()
        for ((title, desc, reward) in jobData) {
            val cappedGold = reward.coerceAtLeast(0).coerceAtMost(StoryRepository.maxRewardGoldForLevel(heroLevel))
            val cappedXp = (cappedGold * 2).coerceAtMost(StoryRepository.maxRewardXpForLevel(heroLevel))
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
                rewardXp = cappedXp,
                rewardGold = cappedGold,
                rewardGranted = false,
                deadlineDay = currentDay + 4,
                sortIndex = allQuests.size
            )
            storyRepository.saveQuest(quest)
            storyRepository.saveEvent(
                StoryEventEntity(
                    id = "ev_board_${UUID.randomUUID().toString().take(8)}",
                    campaignId = campaignId,
                    day = currentDay,
                    minute = storyRepository.getState(campaignId)?.minuteOfDay ?: 480,
                    type = "QUEST_OFFERED",
                    payload = "Quest offered on notice board: ${quest.title}",
                    source = "APP",
                    targetId = quest.id
                )
            )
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
