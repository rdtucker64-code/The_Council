package com.dmgallery.campfire

import kotlin.random.Random

enum class EncKind {
    COMBAT,
    MERCHANT,
    DISCOVERY,
    WEATHER,
    OMEN,
    NPC_TRAVELER
}

enum class TimeBand {
    DAWN,
    DAY,
    DUSK,
    NIGHT;

    companion object {
        fun fromMinuteOfDay(minuteOfDay: Int): TimeBand {
            val m = ((minuteOfDay % 1440) + 1440) % 1440
            return when {
                m in 300 until 480 -> DAWN
                m in 480 until 1080 -> DAY
                m in 1080 until 1260 -> DUSK
                else -> NIGHT
            }
        }
    }
}

data class EncounterEntry(
    val id: String,
    val kind: EncKind,
    val title: String,
    val blurb: String,
    val terrains: Set<String>,
    val weight: Int,
    val minDanger: Int = 1,
    val enemyTemplates: List<String> = emptyList(),
    val goldBonus: Int = 0
)

data class TravelEncounterOutcome(
    val triggered: Boolean,
    val entry: EncounterEntry? = null,
    val summary: String = ""
)

/**
 * Curated weighted open-world travel encounter table rolled per travel leg.
 */
object EncounterTables {

    val ENTRIES: List<EncounterEntry> = listOf(
        EncounterEntry(
            id = "bandit_toll",
            kind = EncKind.COMBAT,
            title = "Roadside Toll Ambush",
            blurb = "Armed brigands step out from behind boulders with crossbows raised, demanding every coin in your pack.",
            terrains = setOf("road", "hills", "plains", "wilderness"),
            weight = 14,
            minDanger = 1,
            enemyTemplates = listOf("Bandit", "Bandit"),
            goldBonus = 12
        ),
        EncounterEntry(
            id = "wolf_pack",
            kind = EncKind.COMBAT,
            title = "Hungry Wolf Pack",
            blurb = "Yellow eyes gleam between the trunks before gaunt wolves fan out to cut off the trail.",
            terrains = setOf("forest", "hills", "wilderness", "road"),
            weight = 13,
            minDanger = 1,
            enemyTemplates = listOf("Wolf", "Wolf", "Wolf")
        ),
        EncounterEntry(
            id = "mire_ghouls",
            kind = EncKind.COMBAT,
            title = "Fetid Marsh Crawlers",
            blurb = "Bubbles burst across the stagnant water as pale, mud-slick figures lunge onto the causeway.",
            terrains = setOf("swamp", "marsh", "coastal"),
            weight = 12,
            minDanger = 2,
            enemyTemplates = listOf("Ghoul", "Ghoul")
        ),
        EncounterEntry(
            id = "ridge_scouts",
            kind = EncKind.COMBAT,
            title = "Crag Ambushers",
            blurb = "Loose shale clatters down the slope just as raiders drop from the overlook.",
            terrains = setOf("mountain", "hills", "canyon"),
            weight = 12,
            minDanger = 2,
            enemyTemplates = listOf("Scout", "Bandit")
        ),
        EncounterEntry(
            id = "peddler_wagon",
            kind = EncKind.MERCHANT,
            title = "Tinker's Covered Wagon",
            blurb = "A lantern-hung mule cart creaks around the bend. The driver lifts a hand to trade supplies and rumors.",
            terrains = setOf("road", "plains", "coastal"),
            weight = 10,
            minDanger = 1
        ),
        EncounterEntry(
            id = "herbalist_forager",
            kind = EncKind.MERCHANT,
            title = "Wandering Herbalist",
            blurb = "An apothecary carrying bundles of dried moonleaf offers salves and tonics for coin.",
            terrains = setOf("forest", "swamp", "hills"),
            weight = 8,
            minDanger = 1
        ),
        EncounterEntry(
            id = "overturned_cart",
            kind = EncKind.DISCOVERY,
            title = "Abandoned Supply Cart",
            blurb = "A splattered merchant wagon sits axle-deep in a ditch, its crates pried half-open in haste.",
            terrains = setOf("road", "forest", "plains"),
            weight = 10,
            minDanger = 1,
            goldBonus = 15
        ),
        EncounterEntry(
            id = "moss_shrine",
            kind = EncKind.DISCOVERY,
            title = "Weathered Waystone Shrine",
            blurb = "Fresh candle wax and copper offerings rest beneath an ancient carved milestone.",
            terrains = setOf("forest", "hills", "mountain", "wilderness"),
            weight = 9,
            minDanger = 1,
            goldBonus = 8
        ),
        EncounterEntry(
            id = "washed_chest",
            kind = EncKind.DISCOVERY,
            title = "Tide-Worn Lockbox",
            blurb = "Half-buried in driftwood and reed grass lies a tarred strongbox with rusted clasps.",
            terrains = setOf("coastal", "swamp"),
            weight = 9,
            minDanger = 1,
            goldBonus = 18
        ),
        EncounterEntry(
            id = "cold_squall",
            kind = EncKind.WEATHER,
            title = "Sudden Cloudburst",
            blurb = "Slate-gray clouds spill cold rain across the track, turning ruts into slick mud.",
            terrains = setOf("road", "plains", "coastal", "hills", "forest", "wilderness"),
            weight = 9,
            minDanger = 1
        ),
        EncounterEntry(
            id = "crag_fog",
            kind = EncKind.WEATHER,
            title = "Blinding Valley Fog",
            blurb = "Thick mist rolls down from the high ridges, swallowing landmarks twenty paces ahead.",
            terrains = setOf("mountain", "swamp", "forest", "wilderness"),
            weight = 8,
            minDanger = 1
        ),
        EncounterEntry(
            id = "raven_murder",
            kind = EncKind.OMEN,
            title = "Silent Circle of Crows",
            blurb = "Dozens of black birds roost along dead branches overhead, watching your passage without a sound.",
            terrains = setOf("forest", "swamp", "road", "wilderness"),
            weight = 8,
            minDanger = 1
        ),
        EncounterEntry(
            id = "ringing_bell",
            kind = EncKind.OMEN,
            title = "Distant Iron Bell",
            blurb = "Three slow, heavy chimes drift across the wind from nowhere near any mapped steeple.",
            terrains = setOf("hills", "plains", "mountain", "coastal"),
            weight = 7,
            minDanger = 1
        ),
        EncounterEntry(
            id = "pilgrim_column",
            kind = EncKind.NPC_TRAVELER,
            title = "Hooded Pilgrims",
            blurb = "Three lantern-bearers pause beside the milestone to trade warnings about the road ahead.",
            terrains = setOf("road", "plains", "hills"),
            weight = 9,
            minDanger = 1
        ),
        EncounterEntry(
            id = "ranger_scout",
            kind = EncKind.NPC_TRAVELER,
            title = "Borderland Ranger",
            blurb = "A mud-spattered outrider checks the wind from horseback and shares fresh trail markings.",
            terrains = setOf("forest", "mountain", "wilderness"),
            weight = 9,
            minDanger = 1
        ),
        EncounterEntry(
            id = "goblin_skirmish",
            kind = EncKind.COMBAT,
            title = "Goblin Bushwhackers",
            blurb = "Cackles echo from a thicket before ragged skirmishers loose arrows down the path.",
            terrains = setOf("forest", "hills", "road", "wilderness"),
            weight = 11,
            minDanger = 1,
            enemyTemplates = listOf("Goblin", "Goblin", "Goblin"),
            goldBonus = 9
        ),
        EncounterEntry(
            id = "skeleton_patrol",
            kind = EncKind.COMBAT,
            title = "Risen Watchers",
            blurb = "Rusted mail scrapes over dry bone as ancient sentries drag halberds across the track.",
            terrains = setOf("swamp", "mountain", "wilderness"),
            weight = 9,
            minDanger = 3,
            enemyTemplates = listOf("Skeleton", "Skeleton", "Skeleton")
        ),
        EncounterEntry(
            id = "wreckage_salvage",
            kind = EncKind.DISCOVERY,
            title = "Fallen Watchtower Cache",
            blurb = "Beneath collapsed masonry you spot a dry satchel tucked beside a rusted lantern.",
            terrains = setOf("hills", "mountain", "plains"),
            weight = 8,
            minDanger = 1,
            goldBonus = 14
        ),
        EncounterEntry(
            id = "midnight_stalker",
            kind = EncKind.COMBAT,
            title = "Shadow Prowler",
            blurb = "Something heavy pads just outside the edge of your torchlight before springing.",
            terrains = setOf("forest", "swamp", "mountain", "wilderness", "road"),
            weight = 10,
            minDanger = 3,
            enemyTemplates = listOf("Cultist", "Wolf")
        ),
        EncounterEntry(
            id = "barge_ferryman",
            kind = EncKind.NPC_TRAVELER,
            title = "River Ferryman",
            blurb = "A weathered boatman poles along the shallows, offering news from settlements downstream.",
            terrains = setOf("coastal", "swamp", "road"),
            weight = 8,
            minDanger = 1
        )
    )

    fun triggerProbability(dangerLevel: Int, isOffRoad: Boolean, timeBand: TimeBand): Double {
        val base = 0.12 + dangerLevel.coerceIn(1, 5) * 0.08
        val offRoadMult = if (isOffRoad) 1.45 else 1.0
        val timeMult = when (timeBand) {
            TimeBand.NIGHT -> 1.30
            TimeBand.DAWN, TimeBand.DUSK -> 1.12
            TimeBand.DAY -> 1.0
        }
        return (base * offRoadMult * timeMult).coerceIn(0.05, 0.85)
    }

    fun roll(
        terrain: String,
        dangerLevel: Int,
        isOffRoad: Boolean,
        timeBand: TimeBand,
        rng: Random = Random.Default
    ): TravelEncounterOutcome {
        val chance = triggerProbability(dangerLevel, isOffRoad, timeBand)
        if (rng.nextDouble() >= chance) {
            return TravelEncounterOutcome(triggered = false)
        }
        val normTerrain = terrain.trim().lowercase().ifBlank { "road" }
        val d = dangerLevel.coerceIn(1, 5)
        val candidates = ENTRIES.filter {
            it.minDanger <= d && (normTerrain in it.terrains || "wilderness" in it.terrains)
        }.ifEmpty { ENTRIES.filter { it.minDanger <= d } }
            .ifEmpty { ENTRIES }

        val totalWeight = candidates.sumOf { it.weight.coerceAtLeast(1) }.coerceAtLeast(1)
        var rollW = rng.nextInt(totalWeight)
        var picked = candidates.first()
        for (c in candidates) {
            rollW -= c.weight.coerceAtLeast(1)
            if (rollW < 0) {
                picked = c
                break
            }
        }
        return TravelEncounterOutcome(
            triggered = true,
            entry = picked,
            summary = "${picked.title}: ${picked.blurb}"
        )
    }
}
