package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.runBlocking
import java.util.UUID

class DndTools(
    private val campaignId: String,
    private val playerStateDao: PlayerStateDao,
    private val settlementDao: SettlementDao,
    private val shopDao: ShopDao,
    private val jobDao: JobDao,
    private val storyDao: StoryDao,
    private val onAction: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Dynamically invent and record a new settlement, village, town, or city in the world.")
    fun inventTown(
        @ToolParam(description = "Name of the settlement, e.g. 'Oakhollow' or 'Redfall'") name: String,
        @ToolParam(description = "Type: Village, Town, City, Outpost, Fortress, Ruins") type: String,
        @ToolParam(description = "Geographic region or territory") region: String,
        @ToolParam(description = "Atmospheric description of the town") description: String,
        @ToolParam(description = "Name of the controlling faction, guild, or ruler") controllingFaction: String
    ): String = runBlocking {
        val id = "settlement_${UUID.randomUUID().toString().take(8)}"
        val entity = SettlementEntity(
            id = id,
            campaignId = campaignId,
            name = name.trim(),
            type = type.trim(),
            region = region.trim(),
            controllingFaction = controllingFaction.trim(),
            description = description.trim()
        )
        settlementDao.save(entity)

        // Seed default tavern and general store
        val tavernId = "shop_${UUID.randomUUID().toString().take(8)}"
        val storeId = "shop_${UUID.randomUUID().toString().take(8)}"
        shopDao.save(
            ShopEntity(
                id = tavernId,
                campaignId = campaignId,
                settlementId = id,
                name = "${name.trim()} Tavern",
                type = "Tavern",
                shopkeeperName = "Innkeeper",
                inventoryJson = ShopItem.toJson(DndRulesEngine.tavernCatalog())
            )
        )
        shopDao.save(
            ShopEntity(
                id = storeId,
                campaignId = campaignId,
                settlementId = id,
                name = "${name.trim()} Provisions",
                type = "General Store",
                shopkeeperName = "Shopkeeper",
                inventoryJson = ShopItem.toJson(DndRulesEngine.generalStoreCatalog())
            )
        )

        onAction("Invented town: $name ($type)")
        "Settlement '$name' ($type) in '$region' registered with standard Tavern and General Store."
    }

    @Tool(description = "Invent and open a new shop, tavern, blacksmith, or apothecary in a settlement.")
    fun inventShop(
        @ToolParam(description = "Name of the settlement the shop is located in") settlementName: String,
        @ToolParam(description = "Name of the shop, e.g. 'The Iron Anvil'") shopName: String,
        @ToolParam(description = "Type: Blacksmith, Apothecary, General Store, Tavern, Magic Curios") shopType: String,
        @ToolParam(description = "Name of the merchant or proprietor") shopkeeperName: String
    ): String = runBlocking {
        val settlements = settlementDao.getAllForCampaign(campaignId)
        val matchedSettlement = settlements.firstOrNull { it.name.contains(settlementName, ignoreCase = true) }
        val settlementId = matchedSettlement?.id ?: "unknown"

        val catalog = DndRulesEngine.defaultCatalogForShopType(shopType)
        val id = "shop_${UUID.randomUUID().toString().take(8)}"
        val shop = ShopEntity(
            id = id,
            campaignId = campaignId,
            settlementId = settlementId,
            name = shopName.trim(),
            type = shopType.trim(),
            shopkeeperName = shopkeeperName.trim(),
            inventoryJson = ShopItem.toJson(catalog)
        )
        shopDao.save(shop)
        onAction("Opened shop: $shopName ($shopType) in $settlementName")
        "Shop '$shopName' ($shopType) operated by $shopkeeperName registered with ${catalog.size} standard wares."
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
        val settlements = settlementDao.getAllForCampaign(campaignId)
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
        storyDao.saveNpc(npc)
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
        val settlements = settlementDao.getAllForCampaign(campaignId)
        val settlementId = settlements.firstOrNull { it.name.contains(settlementName, ignoreCase = true) }?.id.orEmpty()
        val id = "job_${UUID.randomUUID().toString().take(8)}"
        val job = JobEntity(
            id = id,
            campaignId = campaignId,
            settlementId = settlementId,
            title = title.trim(),
            jobType = jobType.trim(),
            issuer = issuer.trim(),
            description = description.trim(),
            rewardGp = rewardGp.coerceAtLeast(1),
            rewardXp = (rewardGp * 10).coerceAtLeast(50),
            status = "AVAILABLE"
        )
        jobDao.save(job)
        onAction("Posted job: $title ($rewardGp GP)")
        "Job '$title' posted on notice board in $settlementName for $rewardGp GP."
    }

    @Tool(description = "Perform a deterministic d20 ability or skill check against a Difficulty Class (DC).")
    fun rollCheck(
        @ToolParam(description = "Action attempted, e.g. 'Pick the lock'") action: String,
        @ToolParam(description = "Ability: STR, DEX, CON, INT, WIS, CHA") ability: String,
        @ToolParam(description = "Difficulty Class (e.g. 10=Easy, 15=Medium, 20=Hard)") dc: Int,
        @ToolParam(description = "True if player has advantage") advantage: Boolean,
        @ToolParam(description = "True if player has disadvantage") disadvantage: Boolean
    ): String = runBlocking {
        val hero = playerStateDao.getForCampaign(campaignId)
        val score = when (ability.trim().uppercase()) {
            "STR" -> hero?.str ?: 10
            "DEX" -> hero?.dex ?: 10
            "CON" -> hero?.con ?: 10
            "INT" -> hero?.intScore ?: 10
            "WIS" -> hero?.wis ?: 10
            "CHA" -> hero?.cha ?: 10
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
        val hero = playerStateDao.getForCampaign(campaignId)
        if (hero == null) {
            "No player state found."
        } else {
            val newHp = (hero.hpCurrent + delta).coerceIn(0, hero.hpMax)
            playerStateDao.save(hero.copy(hpCurrent = newHp))
            onAction("HP updated: $newHp / ${hero.hpMax} (delta $delta)")
            "Player HP is now $newHp / ${hero.hpMax} (change: $delta)."
        }
    }

    @Tool(description = "Modify the player character's gold coins (GP). Use positive to award gold, negative to spend.")
    fun modifyGold(
        @ToolParam(description = "Gold delta, e.g. +25 for reward, -10 for buying an item") deltaGp: Int
    ): String = runBlocking {
        val hero = playerStateDao.getForCampaign(campaignId)
        if (hero == null) {
            "No player state found."
        } else {
            val newGold = (hero.goldGp + deltaGp).coerceAtLeast(0)
            playerStateDao.save(hero.copy(goldGp = newGold))
            onAction("Gold updated: $newGold GP (delta $deltaGp)")
            "Player now has $newGold GP (change: $deltaGp)."
        }
    }
}
