package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.runBlocking
import java.util.UUID

class DndTools(
    private val campaignId: String,
    private val storyRepository: StoryRepository,
    private val onAction: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Dynamically invent and record a new settlement, village, town, or city in the world.")
    fun inventTown(
        @ToolParam(description = "Name of the settlement, matching the campaign's setting and naming style") name: String,
        @ToolParam(description = "Type: Village, Town, City, Outpost, Fortress, Ruins") type: String,
        @ToolParam(description = "Geographic region or territory") region: String,
        @ToolParam(description = "Atmospheric description of the town") description: String,
        @ToolParam(description = "Name of the controlling faction, guild, or ruler") controllingFaction: String
    ): String = runBlocking {
        val cleanName = name.trim()
        val cleanRegion = region.trim()
        val cleanDesc = description.trim()
        val cleanFaction = controllingFaction.trim()

        // Ensure a canonical LocationEntity owns the place name and description
        val existingLocs = storyRepository.getLocations(campaignId)
        val existingLoc = existingLocs.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        val locEntity = existingLoc ?: run {
            val rosterId = StoryRepository.nextRosterId("L", existingLocs.map { it.rosterId })
            LocationEntity(
                id = "${campaignId}_$rosterId",
                campaignId = campaignId,
                rosterId = rosterId,
                name = cleanName,
                region = cleanRegion,
                baseDescription = cleanDesc,
                visited = false,
                autoCreated = true
            ).also { storyRepository.saveLocation(it) }
        }

        val factions = storyRepository.getFactions(campaignId)
        val matchedFactionId = Migration36To37.resolveFactionId(
            controllingFaction = cleanFaction,
            factions = factions.map { it.id to it.name }
        )
        val canonicalFactionName = factions.firstOrNull { it.id == matchedFactionId }?.name ?: cleanFaction

        val id = "settlement_${UUID.randomUUID().toString().take(8)}"
        val entity = SettlementEntity(
            id = id,
            campaignId = campaignId,
            name = locEntity.name,
            type = type.trim(),
            region = cleanRegion,
            controllingFaction = canonicalFactionName,
            description = cleanDesc,
            locationId = locEntity.id,
            controllingFactionId = matchedFactionId
        )
        storyRepository.saveSettlement(entity)

        // Seed default tavern and general store with linked locationId and shopkeeper NPCs
        val npcs = storyRepository.getNpcs(campaignId).toMutableList()
        fun createKeeper(roleTitle: String): NpcEntity {
            val rid = StoryRepository.nextRosterId("N", npcs.map { it.rosterId })
            val npc = NpcEntity(
                id = "${campaignId}_$rid",
                campaignId = campaignId,
                rosterId = rid,
                name = roleTitle,
                homeLocationId = locEntity.id,
                lastSeenLocationId = locEntity.id,
                metState = "HEARD_OF",
                status = "ALIVE",
                role = roleTitle,
                settlementId = id
            )
            npcs.add(npc)
            return npc
        }
        val tavernKeeper = createKeeper("Innkeeper")
        val storeKeeper = createKeeper("Shopkeeper")
        storyRepository.saveNpc(tavernKeeper)
        storyRepository.saveNpc(storeKeeper)

        val tavernId = "shop_${UUID.randomUUID().toString().take(8)}"
        val storeId = "shop_${UUID.randomUUID().toString().take(8)}"
        storyRepository.saveShop(
            ShopEntity(
                id = tavernId,
                campaignId = campaignId,
                settlementId = id,
                name = "$cleanName Tavern",
                type = "Tavern",
                shopkeeperName = tavernKeeper.name,
                inventoryJson = ShopItem.toJson(DndRulesEngine.tavernCatalog()),
                locationId = locEntity.id,
                shopkeeperNpcId = tavernKeeper.id
            )
        )
        storyRepository.saveShop(
            ShopEntity(
                id = storeId,
                campaignId = campaignId,
                settlementId = id,
                name = "$cleanName Provisions",
                type = "General Store",
                shopkeeperName = storeKeeper.name,
                inventoryJson = ShopItem.toJson(DndRulesEngine.generalStoreCatalog()),
                locationId = locEntity.id,
                shopkeeperNpcId = storeKeeper.id
            )
        )

        onAction("Invented town: $cleanName ($type)")
        "Settlement '$cleanName' ($type) in '$cleanRegion' registered with standard Tavern and General Store."
    }

    @Tool(description = "Invent and open a new shop, tavern, blacksmith, or apothecary in a settlement.")
    fun inventShop(
        @ToolParam(description = "Name of the settlement the shop is located in") settlementName: String,
        @ToolParam(description = "Name of the shop, e.g. 'The Iron Anvil'") shopName: String,
        @ToolParam(description = "Type: Blacksmith, Apothecary, General Store, Tavern, Magic Curios") shopType: String,
        @ToolParam(description = "Name of the merchant or proprietor") shopkeeperName: String
    ): String = runBlocking {
        val resolvedSettlements = storyRepository.getResolvedSettlements(campaignId)
        val matchedSettlement = resolvedSettlements.firstOrNull {
            it.displayName.contains(settlementName, ignoreCase = true) ||
                it.settlement.name.contains(settlementName, ignoreCase = true)
        }?.settlement
        val settlementId = matchedSettlement?.id ?: "unknown"
        val locationId = matchedSettlement?.locationId?.takeIf { it.isNotBlank() }
            ?: storyRepository.getLocations(campaignId)
                .firstOrNull { it.name.contains(settlementName, ignoreCase = true) }?.id.orEmpty()

        val cleanKeeper = shopkeeperName.trim()
        val npcs = storyRepository.getNpcs(campaignId)
        val existingNpc = npcs.firstOrNull { it.name.equals(cleanKeeper, ignoreCase = true) }
        val keeperNpc = existingNpc ?: run {
            val rid = StoryRepository.nextRosterId("N", npcs.map { it.rosterId })
            NpcEntity(
                id = "${campaignId}_$rid",
                campaignId = campaignId,
                rosterId = rid,
                name = cleanKeeper,
                homeLocationId = locationId.ifBlank { settlementId },
                lastSeenLocationId = locationId.ifBlank { settlementId },
                metState = "MET",
                status = "ALIVE",
                role = "${shopType.trim()} Proprietor",
                settlementId = settlementId
            ).also { storyRepository.saveNpc(it) }
        }

        val catalog = DndRulesEngine.defaultCatalogForShopType(shopType)
        val id = "shop_${UUID.randomUUID().toString().take(8)}"
        val shop = ShopEntity(
            id = id,
            campaignId = campaignId,
            settlementId = settlementId,
            name = shopName.trim(),
            type = shopType.trim(),
            shopkeeperName = keeperNpc.name,
            inventoryJson = ShopItem.toJson(catalog),
            locationId = locationId,
            shopkeeperNpcId = keeperNpc.id
        )
        storyRepository.saveShop(shop)
        onAction("Opened shop: $shopName ($shopType) in $settlementName")
        "Shop '$shopName' ($shopType) operated by ${keeperNpc.name} registered with ${catalog.size} standard wares."
    }

    @Tool(description = "Invent and register a new NPC with a personality and motivation.")
    fun inventNpc(
        @ToolParam(description = "NPC's name") name: String,
        @ToolParam(description = "NPC's role or trade, e.g. 'Guard Captain', 'Blacksmith', 'Shady Informant'") role: String,
        @ToolParam(description = "Home settlement or location name") settlementName: String,
        @ToolParam(description = "Faction or allegiances") faction: String,
        @ToolParam(description = "Personality traits and voice") personality: String,
        @ToolParam(description = "Current goal or motivation") motivation: String
    ): String = runBlocking {
        val settlements = storyRepository.getSettlements(campaignId)
        val settlementId = settlements.firstOrNull { it.name.contains(settlementName, ignoreCase = true) }?.id.orEmpty()
        val id = "npc_${UUID.randomUUID().toString().take(8)}"
        val npc = NpcEntity(
            id = id,
            campaignId = campaignId,
            rosterId = "",
            name = name.trim(),
            aliases = "[]",
            kbEntryId = "",
            factionId = faction.trim(),
            homeLocationId = settlementId,
            lastSeenLocationId = settlementId,
            lastSeenDay = 1,
            metState = "MET",
            attitude = 0,
            status = "ALIVE",
            role = role.trim(),
            settlementId = settlementId,
            personality = personality.trim(),
            motivation = motivation.trim()
        )
        storyRepository.saveNpc(npc)
        onAction("Invented NPC: $name ($role)")
        "NPC '$name' ($role) registered in $settlementName."
    }

    @Tool(description = "Post a quest, bounty, contract, or task onto the local town Notice Board.")
    fun postJob(
        @ToolParam(description = "Name of the settlement where the job is posted") settlementName: String,
        @ToolParam(description = "Short contract title, e.g. 'Bounty: Goblin Scout'") title: String,
        @ToolParam(description = "Type: Bounty, Escort, Gathering, Investigation, Monster Hunt") jobType: String,
        @ToolParam(description = "Entity or NPC offering the reward") issuer: String,
        @ToolParam(description = "Details of the objective") description: String,
        @ToolParam(description = "Gold pieces reward") rewardGp: Int
    ): String = runBlocking {
        val resolvedSettlements = storyRepository.getResolvedSettlements(campaignId)
        val matchedSettlement = resolvedSettlements.firstOrNull {
            it.displayName.contains(settlementName, ignoreCase = true) ||
                it.settlement.name.contains(settlementName, ignoreCase = true)
        }?.settlement
        val targetLocationId = matchedSettlement?.locationId?.takeIf { it.isNotBlank() }
            ?: storyRepository.getLocations(campaignId)
                .firstOrNull { it.name.contains(settlementName, ignoreCase = true) }?.id
            ?: matchedSettlement?.id.orEmpty()
        val giverNpcId = storyRepository.getNpcs(campaignId)
            .firstOrNull { it.name.equals(issuer.trim(), ignoreCase = true) }?.id.orEmpty()

        val existingQuests = storyRepository.getQuests(campaignId)
        val rosterId = StoryRepository.nextRosterId("Q", existingQuests.map { it.rosterId })
        val questId = "job_${UUID.randomUUID().toString().take(8)}"
        val cleanTitle = title.trim().ifBlank { "${jobType.trim()}: Contract" }
        val cleanDesc = description.trim()
        val heroLevel = (storyRepository.getCharacterSheet(campaignId)?.level ?: 1).coerceAtLeast(1)
        val safeGold = rewardGp.coerceAtLeast(1).coerceAtMost(StoryRepository.maxRewardGoldForLevel(heroLevel))
        val safeXp = (safeGold * 10).coerceAtLeast(50).coerceAtMost(StoryRepository.maxRewardXpForLevel(heroLevel))
        val quest = QuestEntity(
            id = questId,
            campaignId = campaignId,
            rosterId = rosterId,
            title = cleanTitle,
            status = "OFFERED",
            giverNpcId = giverNpcId,
            targetLocationId = targetLocationId,
            rewardXp = safeXp,
            rewardGold = safeGold,
            rewardGranted = false,
            sortIndex = existingQuests.size
        )
        storyRepository.saveQuest(quest)
        storyRepository.saveEvent(
            StoryEventEntity(
                id = "ev_postjob_${UUID.randomUUID().toString().take(8)}",
                campaignId = campaignId,
                day = storyRepository.getState(campaignId)?.day ?: 1,
                minute = storyRepository.getState(campaignId)?.minuteOfDay ?: 480,
                type = "QUEST_OFFERED",
                payload = "Quest offered on notice board: ${quest.title}",
                source = "APP",
                targetId = quest.id
            )
        )
        if (cleanDesc.isNotBlank()) {
            storyRepository.saveQuestStep(
                QuestStepEntity(
                    id = "${questId}_S1",
                    campaignId = campaignId,
                    questId = questId,
                    rosterId = "${rosterId}.1",
                    idx = 0,
                    text = cleanDesc,
                    playerText = cleanDesc,
                    status = "ACTIVE",
                    triggerType = "MANUAL"
                )
            )
        }
        onAction("Posted job: $cleanTitle ($safeGold GP)")
        "Job '$cleanTitle' posted on notice board in $settlementName for $safeGold GP."
    }

    @Tool(description = "Perform a deterministic d20 ability or skill check against a Difficulty Class (DC).")
    fun rollCheck(
        @ToolParam(description = "Action attempted, e.g. 'Pick the lock'") action: String,
        @ToolParam(description = "Ability: STR, DEX, CON, INT, WIS, CHA") ability: String,
        @ToolParam(description = "Difficulty Class (e.g. 10=Easy, 15=Medium, 20=Hard)") dc: Int,
        @ToolParam(description = "True if player has advantage") advantage: Boolean,
        @ToolParam(description = "True if player has disadvantage") disadvantage: Boolean
    ): String = runBlocking {
        val sheet = storyRepository.getCharacterSheet(campaignId)
        val score = when (ability.trim().uppercase()) {
            "STR" -> sheet?.abilities?.getOrElse(0) { 10 } ?: 10
            "DEX" -> sheet?.abilities?.getOrElse(1) { 10 } ?: 10
            "CON" -> sheet?.abilities?.getOrElse(2) { 10 } ?: 10
            "INT" -> sheet?.abilities?.getOrElse(3) { 10 } ?: 10
            "WIS" -> sheet?.abilities?.getOrElse(4) { 10 } ?: 10
            "CHA" -> sheet?.abilities?.getOrElse(5) { 10 } ?: 10
            else -> 10
        }
        val mod = DndRulesEngine.modifierFor(score)
        val roll = DndRulesEngine.rollD20(
            modifier = mod,
            advantage = advantage,
            disadvantage = disadvantage,
            dc = dc
        )
        val resultText = if (roll.meetsDc == true) "SUCCESS" else "FAILURE"
        val rollDetail = if (roll.secondRoll != null) "rolled [${roll.naturalRoll}, ${roll.secondRoll}]" else "rolled ${roll.naturalRoll}"
        onAction("Check: $action -> $resultText (Total ${roll.total} vs DC $dc)")
        "[CHECK: $action | $ability mod ${if (mod >= 0) "+$mod" else "$mod"} | $rollDetail | Total: ${roll.total} vs DC $dc -> $resultText]"
    }

    @Tool(description = "Modify the player character's current Hit Points (HP). Use negative numbers for damage, positive for healing.")
    fun modifyHp(
        @ToolParam(description = "HP delta, e.g. -5 for 5 damage, +8 for 8 healing") delta: Int
    ): String = runBlocking {
        val updated = storyRepository.updateCharacterSheet(campaignId) { it.withHpChange(delta) }
        if (updated == null) {
            "No character sheet found."
        } else {
            onAction("HP updated: ${updated.hp} / ${updated.hpMax} (delta $delta)")
            "Player HP is now ${updated.hp} / ${updated.hpMax} (change: $delta)."
        }
    }

    @Tool(description = "Modify the player character's gold coins (GP). Use positive to award gold, negative to spend.")
    fun modifyGold(
        @ToolParam(description = "Gold delta, e.g. +25 for reward, -10 for buying an item") deltaGp: Int
    ): String = runBlocking {
        val updated = storyRepository.updateCharacterSheet(campaignId) { it.withGoldChange(deltaGp) }
        if (updated == null) {
            "No character sheet found."
        } else {
            onAction("Gold updated: ${updated.gold} GP (delta $deltaGp)")
            "Player now has ${updated.gold} GP (change: $deltaGp)."
        }
    }
}
