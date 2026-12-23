package com.dmgallery.campfire

import kotlin.math.floor
import kotlin.random.Random

data class DiceRollResult(
    val total: Int,
    val naturalRoll: Int,
    val secondRoll: Int? = null,
    val modifier: Int = 0,
    val isCritSuccess: Boolean = false,
    val isCritFail: Boolean = false,
    val meetsDc: Boolean? = null,
    val dc: Int? = null
)

object DndRulesEngine {

    // 5e standard DC scale
    const val DC_VERY_EASY = 5
    const val DC_EASY = 10
    const val DC_MEDIUM = 15
    const val DC_HARD = 20
    const val DC_VERY_HARD = 25
    const val DC_NEARLY_IMPOSSIBLE = 30

    fun standardDc(label: String): Int {
        return when (label.trim().lowercase()) {
            "very easy" -> DC_VERY_EASY
            "easy" -> DC_EASY
            "medium" -> DC_MEDIUM
            "hard" -> DC_HARD
            "very hard" -> DC_VERY_HARD
            "nearly impossible" -> DC_NEARLY_IMPOSSIBLE
            else -> DC_MEDIUM
        }
    }

    /**
     * Standard 5e ability modifier formula: floor((score - 10) / 2)
     */
    fun modifierFor(score: Int): Int {
        return floor((score - 10) / 2.0).toInt()
    }

    /**
     * Standard 5e proficiency bonus: +2 at level 1-4, +3 at 5-8, +4 at 9-12, +5 at 13-16, +6 at 17-20
     */
    fun proficiencyForLevel(level: Int): Int {
        return 2 + ((level.coerceIn(1, 20) - 1) / 4)
    }

    /**
     * Deterministic d20 roller supporting advantage, disadvantage, and DC check evaluation.
     */
    fun rollD20(
        modifier: Int = 0,
        advantage: Boolean = false,
        disadvantage: Boolean = false,
        dc: Int? = null,
        rng: Random = Random.Default
    ): DiceRollResult {
        val r1 = rng.nextInt(1, 21)
        val r2 = if (advantage || disadvantage) rng.nextInt(1, 21) else null

        val chosenRoll = when {
            advantage && !disadvantage && r2 != null -> maxOf(r1, r2)
            disadvantage && !advantage && r2 != null -> minOf(r1, r2)
            else -> r1
        }

        val total = chosenRoll + modifier
        val critSuccess = (chosenRoll == 20)
        val critFail = (chosenRoll == 1)
        val meets = dc?.let {
            if (critSuccess) true
            else if (critFail) false
            else total >= it
        }

        return DiceRollResult(
            total = total,
            naturalRoll = chosenRoll,
            secondRoll = r2,
            modifier = modifier,
            isCritSuccess = critSuccess,
            isCritFail = critFail,
            meetsDc = meets,
            dc = dc
        )
    }

    // Pre-seeded 5e equipment catalogs
    fun blacksmithCatalog(): List<ShopItem> = listOf(
        ShopItem("Dagger", 2, "Weapon", "1d4 piercing, finesse, light, thrown (20/60)"),
        ShopItem("Shortsword", 10, "Weapon", "1d6 piercing, finesse, light"),
        ShopItem("Longsword", 15, "Weapon", "1d8 slashing, versatile (1d10)"),
        ShopItem("Greatsword", 50, "Weapon", "2d6 slashing, heavy, two-handed"),
        ShopItem("Handaxe", 5, "Weapon", "1d6 slashing, light, thrown (20/60)"),
        ShopItem("Light Crossbow", 25, "Weapon", "1d8 piercing, ammunition (80/320), loading, two-handed"),
        ShopItem("Crossbow Bolts (20)", 1, "Ammunition", "Bundle of 20 bolts"),
        ShopItem("Leather Armor", 10, "Armor", "AC 11 + Dex modifier"),
        ShopItem("Chain Shirt", 50, "Armor", "AC 13 + Dex modifier (max 2)"),
        ShopItem("Chain Mail", 75, "Armor", "AC 16, Str 13 req, stealth disadvantage"),
        ShopItem("Shield", 10, "Armor", "+2 AC")
    )

    fun apothecaryCatalog(): List<ShopItem> = listOf(
        ShopItem("Potion of Healing", 50, "Potion", "Regains 2d4+2 hit points"),
        ShopItem("Antitoxin", 50, "Consumable", "Advantage on saving throws against poison for 1 hour"),
        ShopItem("Healer's Kit", 5, "Tool", "10 uses. Stabilizes a dying creature without a check"),
        ShopItem("Herbalism Pouch", 5, "Tool", "Assorted rare herbs for salves and tinctures"),
        ShopItem("Calming Draught", 25, "Potion", "Removes the Frightened condition"),
        ShopItem("Vial of Acid", 25, "Consumable", "Thrown 20 ft, deals 2d6 acid damage"),
        ShopItem("Alchemist's Fire", 50, "Consumable", "Ignites target for 1d4 fire per turn")
    )

    fun generalStoreCatalog(): List<ShopItem> = listOf(
        ShopItem("Backpack", 2, "Adventuring Gear", "Capacity 1 cubic foot / 30 pounds"),
        ShopItem("Bedroll", 1, "Adventuring Gear", "Warm travel sleeping pad"),
        ShopItem("Rations (5 days)", 2, "Provisions", "Dry meats, hardtack, and dried fruit"),
        ShopItem("Hempen Rope (50 ft)", 1, "Adventuring Gear", "Standard sturdy climbing rope"),
        ShopItem("Torches (x5)", 1, "Adventuring Gear", "Bright light 20ft, dim light 20ft for 1 hour"),
        ShopItem("Tinderbox", 1, "Adventuring Gear", "Flint, fire steel, and tinder"),
        ShopItem("Waterskin", 1, "Adventuring Gear", "Holds 4 pints of liquid"),
        ShopItem("Crowbar", 2, "Tool", "Grants advantage on Strength checks where leverage applies"),
        ShopItem("Grappling Hook", 2, "Adventuring Gear", "Iron three-pronged hook"),
        ShopItem("Steel Mirror", 5, "Adventuring Gear", "Polished steel small hand mirror")
    )

    fun tavernCatalog(): List<ShopItem> = listOf(
        ShopItem("Hearty Meat Stew & Bread", 1, "Food", "Hot comforting tavern meal"),
        ShopItem("Mug of Common Ale", 1, "Drink", "Local brew (4 cp rounded to 1 gp or tab)"),
        ShopItem("Pitcher of Dwarven Stout", 2, "Drink", "Heavy, dark, and potent brew"),
        ShopItem("Bottle of Fine Elven Wine", 10, "Drink", "Aged vintage with floral notes"),
        ShopItem("Night in Common Room", 1, "Lodging", "Bunk bed by the hearth"),
        ShopItem("Private Room (per night)", 2, "Lodging", "Quiet room with lock and feather mattress")
    )

    fun magicCuriosCatalog(): List<ShopItem> = listOf(
        ShopItem("Driftglobe", 100, "Wondrous Item", "Floating sphere casting Light or Daylight"),
        ShopItem("Scroll of Detect Magic", 50, "Scroll", "Level 1 spell scroll"),
        ShopItem("Scroll of Shield", 75, "Scroll", "Level 1 reaction spell scroll (+5 AC)"),
        ShopItem("Potion of Greater Healing", 150, "Potion", "Regains 4d4+4 hit points"),
        ShopItem("Feather Token (Tree)", 100, "Wondrous Item", "Sprouts an instant oak tree"),
        ShopItem("Bag of Holding", 400, "Wondrous Item", "Holds up to 500 lbs in an extradimensional space")
    )

    fun defaultCatalogForShopType(type: String): List<ShopItem> {
        return when (type.trim().lowercase()) {
            "blacksmith", "armorer", "weaponsmith", "forge" -> blacksmithCatalog()
            "apothecary", "alchemist", "herbalist" -> apothecaryCatalog()
            "tavern", "inn", "pub" -> tavernCatalog()
            "magic curios", "magic", "wizard shop", "arcane" -> magicCuriosCatalog()
            else -> generalStoreCatalog()
        }
    }
}
