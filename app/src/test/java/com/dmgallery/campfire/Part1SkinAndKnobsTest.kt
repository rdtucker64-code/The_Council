package com.dmgallery.campfire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class InMemoryKbEntryDao : KbEntryDao {
    private val map = LinkedHashMap<String, KbEntryEntity>()
    override fun observeForKb(kbId: String): Flow<List<KbEntryEntity>> =
        MutableStateFlow(map.values.filter { it.kbId == kbId })

    override suspend fun getAllForKb(kbId: String): List<KbEntryEntity> =
        map.values.filter { it.kbId == kbId }.sortedByDescending { it.updatedAt }

    override suspend fun getById(id: String, kbId: String): KbEntryEntity? =
        map[id]?.takeIf { it.kbId == kbId }

    override suspend fun getPinned(kbId: String): List<KbEntryEntity> =
        map.values.filter { it.kbId == kbId && it.pinned }

    override suspend fun search(kbId: String, pattern: String, limit: Int): List<KbEntryEntity> {
        val clean = pattern.trim('%').lowercase()
        return map.values.filter {
            it.kbId == kbId && (
                it.title.lowercase().contains(clean) ||
                it.topic.lowercase().contains(clean) ||
                it.content.lowercase().contains(clean)
            )
        }.take(limit)
    }

    override suspend fun save(entry: KbEntryEntity) {
        map[entry.id] = entry
    }

    override suspend fun delete(id: String, kbId: String) {
        if (map[id]?.kbId == kbId) map.remove(id)
    }

    override suspend fun deleteAllForKb(kbId: String) {
        val keys = map.filterValues { it.kbId == kbId }.keys.toList()
        keys.forEach { map.remove(it) }
    }
}

class InMemoryCampaignDao : CampaignDao {
    private val map = LinkedHashMap<String, CampaignEntity>()
    override fun observeAll(): Flow<List<CampaignEntity>> =
        MutableStateFlow(map.values.toList())

    override suspend fun getById(id: String): CampaignEntity? = map[id]

    override suspend fun save(campaign: CampaignEntity) {
        map[campaign.id] = campaign
    }

    override suspend fun delete(id: String) {
        map.remove(id)
    }
}

class InMemoryCharacterDao : CharacterDao {
    private val map = LinkedHashMap<String, CharacterEntity>()
    override suspend fun getForCampaign(campaignId: String): CharacterEntity? = map[campaignId]
    override fun observeForCampaign(campaignId: String): Flow<CharacterEntity?> =
        MutableStateFlow(map[campaignId])

    override suspend fun save(character: CharacterEntity) {
        map[character.campaignId] = character
    }

    override suspend fun deleteForCampaign(campaignId: String) {
        map.remove(campaignId)
    }
}

class InMemoryRelationDao : RelationDao {
    private val map = LinkedHashMap<String, RelationEntity>()
    override fun observeForKb(kbId: String): Flow<List<RelationEntity>> =
        MutableStateFlow(map.values.filter { it.kbId == kbId })

    override suspend fun getAllForKb(kbId: String): List<RelationEntity> =
        map.values.filter { it.kbId == kbId }

    override suspend fun getTouching(kbId: String, namesLower: List<String>, limit: Int): List<RelationEntity> =
        map.values.filter {
            it.kbId == kbId && (it.fromName.lowercase() in namesLower || it.toName.lowercase() in namesLower)
        }.take(limit)

    override suspend fun save(relation: RelationEntity) {
        map[relation.id] = relation
    }

    override suspend fun delete(id: String) {
        map.remove(id)
    }

    override suspend fun deleteAllForKb(kbId: String) {
        val keys = map.filterValues { it.kbId == kbId }.keys.toList()
        keys.forEach { map.remove(it) }
    }
}

class Part1SkinAndKnobsTest {

    @Before
    fun setUp() {
        DndLogger.clearMemoryLogs()
        CampaignAliasResolver.clearActiveSkin()
    }

    @Test
    fun testFiveCampaignBuildsAndZeroZombieLeakInNonZombieBuilds() = runBlocking {
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()

        data class BuildSpec(
            val id: String,
            val input: BuildInput,
            val briefReply: String,
            val skinReply: String,
            val isNonZombie: Boolean
        )

        val toyWarSkin = """
            Species: Green Army Plastic; Tan Army Plastic; Tin Windup; Plush Bear; Block Figure
            Class names: Fighter=Rifleman; Barbarian=Heavy Trooper; Rogue=Commando; Ranger=Plastic Sniper; Paladin=Captain Figure; Cleric=Patch Medic; Bard=Bugler; Wizard=Battery Tinker; Sorcerer=Spark Caster; Warlock=Spring Caller; Druid=Garden Scout; Monk=Karate Action Figure
            Weapon names: Shortsword=Plastic Bayonet; Longsword=Officer Saber; Greatsword=Giant Ruler Blade; Dagger=Thumbtack Shiv; Rapier=Sewing Needle; Handaxe=Tomahawk Piece; Battleaxe=Snap Axe; Warhammer=Rubber Mallet; Mace=Marble Club; Quarterstaff=Pencil Staff; Club=Matchstick; Spear=Toothpick Pike; Shortbow=Rubber Band Bow; Longbow=Paperclip Launcher; Light Crossbow=Spring Dart Gun; Heavy Crossbow=Marble Cannon; Javelin=Plastic Dart; Hand Crossbow=Cap Pistol; Unarmed Strike=Plastic Fist
            Spell names: Fire Bolt=Magnifying Beam; Sacred Flame=Flashlight Glare; Ray of Frost=Freezer Blast; Eldritch Blast=Static Zap; Shocking Grasp=Battery Shock; Magic Missile=Triple BB Volley; Burning Hands=Match Flare; Thunderwave=Firecracker Pop; Guiding Bolt=Laser Pointer Tag; Cure Wounds=Superglue Patch; Healing Word=Pep Rally Call; Shield=Box Lid Cover; Mage Armor=Bubble Wrap Coat; Bless=Polish Shine; Sleep=Power Down; Faerie Fire=Glow Paint Splash; Scorching Ray=Roman Candle Burst; Shatter=Marble Crash; Hold Person=Sticky Tape Trap; Misty Step=Spring Jump; Spiritual Weapon=RC Helicopter Strike; Lesser Restoration=Spring Rewind; Fireball=M80 Blast; Revivify=Fresh Batteries; Counterspell=Signal Jam
            Armor names: Light=Molded Plastic; Medium=Cardboard Plate; Heavy=Diecast Metal; Shield=Coaster Shield
            Enemy names: minion=Tan Foot Soldier; Loose Marble; Dust Bunny; brute=Bulldozer Toy; Plush Gorilla; ranged=Tan Sharpshooter; Turret Block; fast=Pullback Racer; Paper Plane; tough=Tin Robot; Diecast Tank; elite=General Tan; Mecha Action Figure
            Currency: button and buttons
            Bonus illegal line: Roll 2d6+3 for extra damage
        """.trimIndent()

        val spaceCourierSkin = """
            Species: Terran Human; Voidborn; Synthminds; Jovian Splicer
            Class names: Fighter=Ship Enforcer; Barbarian=ZeroG Breacher; Rogue=Smuggler; Ranger=VoidTracker; Paladin=Star Marshal; Cleric=Med Tech; Bard=Comms Broker; Wizard=Nav Hacker; Sorcerer=Ion Channeler; Warlock=Signal Bound; Druid=Bio Riggers; Monk=Grav Acrobat
            Weapon names: Shortsword=Vibro Cutlass; Longsword=Arc Blade; Greatsword=Heavy Plasma Cutter; Dagger=Mono Shiv; Rapier=boarding Foil; Handaxe=Hull Hatchet; Battleaxe=Mag Cleaver; Warhammer=Kinetic Maul; Mace=Stun Baton; Quarterstaff=Shock Pike; Club=Pipe Wrench; Spear=Harpoon Lance; Shortbow=Needler Pistol; Longbow=Coil Rifle; Light Crossbow=Blaster Carbine; Heavy Crossbow=Rail Cannon; Javelin=Mag Javelin; Hand Crossbow=Holdout Welder; Unarmed Strike=Mag Glove Punch
            Spell names: Fire Bolt=Plasma Bolt; Sacred Flame=Targeting Flare; Ray of Frost=Cryo Vent; Eldritch Blast=Arc Beam; Shocking Grasp=Taser Touch; Magic Missile=Seeker Microdrones; Burning Hands=Thruster Wash; Thunderwave=Decompression Pulse; Guiding Bolt=Tracer Round; Cure Wounds=Medgel Injector; Healing Word=Stim Burst; Shield=Deflector Pulse; Mage Armor=Ablative Field; Bless=Targeting Sync; Sleep=Stun Gas; Faerie Fire=Sensor Tag; Scorching Ray=Twin Laser Sweep; Shatter=Sonic Charge; Hold Person=Mag Boot Lock; Misty Step=Thruster Hop; Spiritual Weapon=Combat Drone; Lesser Restoration=Antitoxin Flush; Fireball=Thermal Grenade; Revivify=Defib Surge; Counterspell=ECM Counter
            Armor names: Light=Flight Suit; Medium=Exo Rig; Heavy=Boarding Hardsuit; Shield=Riot Buckler
            Enemy names: minion=Pirate Skiff Crew; Scrap Drone; Dock Thug; brute=Loader Mech; Heavy Enforcer; ranged=Corsair Marksman; Laser Turret; fast=Interceptor Skiff; Grav Skimmer; tough=Armored Warden; Security Automaton; elite=Syndicate Captain; Void Gunship
            Currency: credit and credits
        """.trimIndent()

        val zombieTowerSkin = """
            Species: Urban Survivor; First Responder; Night Shift Worker; Veteran Guard
            Class names: Fighter=Tower Guard; Barbarian=Breacher; Rogue=Scavenger; Ranger=Rooftop Spotter; Paladin=Rescue Leader; Cleric=Trauma Medic; Bard=Radio Operator; Wizard=Field Engineer; Sorcerer=Pyro Improviser; Warlock=Signal Watcher; Druid=Urban Forager; Monk=Street Brawler
            Weapon names: Shortsword=Machete; Longsword=Fire Axe; Greatsword=Sledgehammer; Dagger=Kitchen Knife; Rapier=Sharpened Rebar; Handaxe=Camp Hatchet; Battleaxe=Crash Axe; Warhammer=Crowbar; Mace=Police Baton; Quarterstaff=Iron Pipe; Club=Baseball Bat; Spear=Broom Spear; Shortbow=Nail Gun; Longbow=Hunting Rifle; Light Crossbow=Service Pistol; Heavy Crossbow=Pump Shotgun; Javelin=Thrown Pipe; Hand Crossbow=Snub Pistol; Unarmed Strike=Boot Kick
            Spell names: Fire Bolt=Flare Shot; Sacred Flame=Spotlight Beam; Ray of Frost=Extinguisher Blast; Eldritch Blast=Taser Leads; Shocking Grasp=Live Wire; Magic Missile=Three Round Burst; Burning Hands=Molotov Splash; Thunderwave=Flashbang; Guiding Bolt=Laser Sight; Cure Wounds=Trauma Kit; Healing Word=Adrenaline Shot; Shield=Riot Cover; Mage Armor=Tactical Vest; Bless=Radio Callout; Sleep=Chloroform Rag; Faerie Fire=Paint Marker; Scorching Ray=Propane Torch; Shatter=Pipe Bomb; Hold Person=Zip Tie Restraint; Misty Step=Vault Roll; Spiritual Weapon=Spotlight Turret; Lesser Restoration=Antibiotics; Fireball=Fuel Canister Explosion; Revivify=Defibrillator; Counterspell=Signal Cutoff
            Armor names: Light=Leather Jacket; Medium=Riot Vest; Heavy=Swat Plate; Shield=Riot Shield
            Enemy names: minion=Shambler; Infected Walker; brute=Bloated Hulker; Riot Infected; ranged=Spitter; Roof Sniper; fast=Sprinter; Crawler; tough=Armored Infected; Hazmat Walker; elite=Alpha Infected; Siege Breaker
            Currency: ration token and ration tokens
        """.trimIndent()

        val specs = listOf(
            BuildSpec(
                id = "camp_toy",
                input = BuildInput(
                    name = "Playroom Frontline",
                    idea = "Green and Tan plastic toy soldiers fight for control of the upstairs playroom and hallway while the kids are at school.",
                    genres = listOf("War", "Comedy"),
                    length = "Short arc"
                ),
                briefReply = """
                    Title: Playroom Frontline
                    Archetype: adventure
                    Genre: Toy War
                    Setting: Upstairs playroom, hallway and nursery shelf
                    Main location: Toy Box Citadel
                    Location type: building interior
                    Structure: war
                    Scale: one site
                    Shape: hub
                    Drive: faction war
                    Clock unit: turns
                    Tone: absurd
                    Naming: themed
                    Factions: yes
                    Lore: none
                    Place count: 5
                    Cast size: 5
                    Themes: plastic valor, territory control, absurd stakes
                    Conflict: The Tan Empire pushes across the rug to seize the Toy Box Citadel before 3 PM.
                    Avoid: gore
                    Premise: You are a newly unboxed action figure rallying the Green Platoon to hold the playroom.
                """.trimIndent(),
                skinReply = toyWarSkin,
                isNonZombie = true
            ),
            BuildSpec(
                id = "camp_courier",
                input = BuildInput(
                    name = "Belt Runner",
                    idea = "A freelance space courier with a small ship taking timed delivery jobs between stations and moons in the Outer Belt.",
                    genres = listOf("Space opera"),
                    length = "Short arc"
                ),
                briefReply = """
                    Title: Belt Runner
                    Archetype: open-world
                    Genre: Space Opera
                    Setting: Asteroid stations and moons of the Outer Belt
                    Main location: Ceres Spindle Dock
                    Location type: mixed
                    Structure: sandbox
                    Scale: region
                    Shape: hub
                    Drive: job board
                    Clock unit: per-job deadlines
                    Tone: light
                    Naming: real-world
                    Factions: yes
                    Lore: brief
                    Place count: 5
                    Cast size: 6
                    Themes: tight deadlines, ship upkeep, shady dispatchers
                    Conflict: Syndicate blockades make every courier contract a race against time.
                    Avoid: magic
                    Premise: Your berth rent is due at Ceres Spindle Dock and three new delivery contracts just posted.
                """.trimIndent(),
                skinReply = spaceCourierSkin,
                isNonZombie = true
            ),
            BuildSpec(
                id = "camp_zombie",
                input = BuildInput(
                    name = "Apex Tower Extraction",
                    idea = "Survivors holed up in a skyscraper during a zombie outbreak must fight up to the roof helipad before the army helicopter arrives.",
                    genres = listOf("Post-apocalyptic", "Horror"),
                    length = "Short arc"
                ),
                briefReply = """
                    Title: Apex Tower Extraction
                    Archetype: escape_siege
                    Genre: Survival Horror
                    Setting: Apex Tower skyscraper during an outbreak
                    Main location: Apex Tower
                    Location type: building interior
                    Structure: escape_siege
                    Scale: one site
                    Shape: chain
                    Drive: threat clock
                    Clock unit: turns
                    Tone: serious
                    Naming: real-world
                    Factions: no
                    Lore: none
                    Place count: 5
                    Cast size: 5
                    Themes: scarcity, cooperation, countdown
                    Conflict: Defenses broke on Floor 1 and the helicopter arrives at the roof in 12 turns.
                    Avoid: fantasy magic
                    Premise: The army radioed that extraction is inbound; you must climb Apex Tower to the roof.
                """.trimIndent(),
                skinReply = zombieTowerSkin,
                isNonZombie = false
            ),
            BuildSpec(
                id = "camp_mystery",
                input = BuildInput(
                    name = "Clockwork Manor Murder",
                    idea = "A wealthy clockmaker is found murdered in his locked study during a storm.",
                    genres = listOf("Murder mystery"),
                    length = "Short arc"
                ),
                briefReply = """
                    Title: Clockwork Manor Murder
                    Archetype: mystery
                    Genre: Detective Mystery
                    Setting: Blackwood Manor during a storm
                    Main location: Blackwood Manor
                    Location type: building interior
                    Structure: investigation
                    Scale: one site
                    Shape: graph
                    Drive: hidden answer
                    Clock unit: none
                    Tone: serious
                    Naming: real-world
                    Factions: no
                    Lore: none
                    Place count: 5
                    Cast size: 6
                    Themes: secrets, alibis, clockwork clues
                    Conflict: The manor is flooded in and the killer is among the guests.
                    Avoid: supernatural
                    Premise: Elias Vane lies dead in the study and you must uncover who killed him.
                """.trimIndent(),
                skinReply = CampaignSkin.defaultFantasy().toLabeledLines(),
                isNonZombie = true
            ),
            BuildSpec(
                id = "camp_openworld",
                input = BuildInput(
                    name = "Greenvale Frontier",
                    idea = "An open-world sandbox where I roam a frontier valley taking odd jobs.",
                    genres = listOf("High fantasy"),
                    length = "Long campaign"
                ),
                briefReply = """
                    Title: Greenvale Frontier
                    Archetype: open-world
                    Genre: Fantasy Sandbox
                    Setting: The frontier valley of Greenvale
                    Main location: Oakhaven Crossing
                    Location type: mixed
                    Structure: sandbox
                    Scale: local area
                    Shape: graph
                    Drive: hidden answer
                    Clock unit: days
                    Tone: light
                    Naming: real-world
                    Factions: yes
                    Lore: brief
                    Place count: 5
                    Cast size: 6
                    Themes: exploration, local troubles, rumors
                    Conflict: Strange tremors beneath the old barrows unsettle the valley.
                    Avoid: chosen one destiny
                    Premise: You arrive at Oakhaven Crossing looking for honest work.
                """.trimIndent(),
                skinReply = CampaignSkin.defaultFantasy().toLabeledLines(),
                isNonZombie = true
            )
        )

        val capturedPromptsBySpec = LinkedHashMap<String, MutableList<String>>()

        for (spec in specs) {
            DndLogger.clearMemoryLogs()
            val prompts = mutableListOf<String>()
            capturedPromptsBySpec[spec.id] = prompts

            val now = System.currentTimeMillis()
            val initState = JSONObject().put("input", spec.input.toJson()).put("done", JSONArray()).toString()
            campDao.save(CampaignEntity(spec.id, spec.input.name, spec.input.idea, now, now, initState))

            val builder = CampaignBuilder(
                dao = kbDao,
                campaignDao = campDao,
                characterDao = charDao,
                relationDao = relDao,
                call = { sys, usr, _ ->
                    prompts.add(sys)
                    prompts.add(usr)
                    when {
                        sys.contains("Classify the campaign request") -> "Archetype: adventure\nReason: test"
                        sys.contains("Turn the request into a design brief") -> spec.briefReply
                        sys.contains("write the SKIN") -> spec.skinReply
                        sys.contains("OVERVIEW:") -> "OVERVIEW: A vivid setting overview for ${spec.input.name}.\nLORE: History\nNotes: Some background."
                        sys.contains("FACTION:") -> """
                            FACTION: Alpha Group
                            Goal: Hold the center
                            Leader: Captain Venn, stern commander
                            Methods: Patrols
                            Resources: Supplies
                            DM only: Short on fuel

                            FACTION: Beta Group
                            Goal: Take the hub
                            Leader: Major Korr, ambitious rival
                            Methods: Raids
                            Resources: Outposts
                            DM only: Divided ranks
                        """.trimIndent()
                        sys.contains("PLACE:") -> """
                            PLACE: Entry Hub
                            Description: Busy starting area with two exits.
                            Connected to: Upper Gallery, Side Passage
                            Points of interest: Control console leads to a clue; Locker leads to an item
                            DM only: Hidden keycard

                            PLACE: Upper Gallery
                            Description: Overlooks the main floor.
                            Connected to: Entry Hub, Side Passage, Command Deck
                            Points of interest: Broken vent leads to a way forward; Desk leads to a clue
                            DM only: Patrol log

                            PLACE: Side Passage
                            Description: Narrow maintenance route.
                            Connected to: Entry Hub, Upper Gallery, Command Deck
                            Points of interest: Tool rack leads to an item; Loose grate leads to nothing
                            DM only: Spare fuse

                            PLACE: Command Deck
                            Description: High control room.
                            Connected to: Upper Gallery, Side Passage, Extraction Point
                            Points of interest: Terminal leads to a clue; Supply crate leads to an item
                            DM only: Access code

                            PLACE: Extraction Point
                            Description: Final destination platform.
                            Connected to: Command Deck
                            Points of interest: Signal beacon leads to a way forward; Crate leads to nothing
                            DM only: Final flare
                        """.trimIndent()
                        sys.contains("NPC:") -> """
                            NPC: Mara Novak
                            Role: Quartermaster
                            Found at: Entry Hub
                            Personality: Direct and practical
                            Motivation: Keep the post running
                            Knows: The side passage bypasses the main gate
                            Stats: Level 1 scout, HP 10, AC 13, weapon +4
                            DM only: Lost the spare ledger

                            NPC: Tomas Lindqvist
                            Role: Victim
                            Status: dead
                            Found at: Upper Gallery
                            Personality: Quiet
                            Motivation: None
                            Knows: Nothing
                            Stats: Level 1 commoner, HP 4, AC 10
                            DM only: Discovered the plot

                            NPC: Vera Kovacs
                            Role: Technician
                            Found at: Side Passage
                            Personality: Alert
                            Motivation: Fix the relay
                            Knows: How the lift works
                            Stats: Level 1 guard, HP 11, AC 14
                            DM only: Hid the fuse

                            NPC: Lukas Dvorak
                            Role: Dispatcher
                            Found at: Command Deck
                            Personality: Brisk
                            Motivation: Clear the schedule
                            Knows: The beacon frequency
                            Stats: Level 1 commoner, HP 8, AC 12
                            DM only: Owed a debt
                        """.trimIndent()
                        sys.contains("CHARACTER:") -> """
                            CHARACTER:
                            Name: Rex Vance
                            Race: ${if (spec.id == "camp_toy") "Green Army Plastic" else if (spec.id == "camp_courier") "Terran Human" else "Human"}
                            Class: ${if (spec.id == "camp_toy") "Rifleman" else if (spec.id == "camp_courier") "Smuggler" else "Fighter"}
                            Level: 1
                            HP: 12
                            AC: 15
                            Speed: 30
                            Saves: STR, CON
                            Abilities: STR 15, DEX 14, CON 13, INT 10, WIS 12, CHA 8
                            Skills: Athletics +4, Perception +3, Stealth +4
                            Attacks: ${if (spec.id == "camp_toy") "Spring Dart Gun +4 (1d8+2 piercing); Plastic Bayonet +4 (1d6+2 piercing)" else if (spec.id == "camp_courier") "Blaster Carbine +4 (1d8+2 piercing); Vibro Cutlass +4 (1d6+2 slashing)" else "Shortsword +4 (1d6+2 piercing)"}
                            Spells: ${if (spec.id == "camp_toy") "Superglue Patch (1), Magnifying Beam (0)" else if (spec.id == "camp_courier") "Medgel Injector (1), Plasma Bolt (0)" else "Cure Wounds (1)"}
                            Spell slots: 2
                            Inventory: Field kit, rope
                            Gold: 15
                            Background: Veteran of the sector
                            Personality: Steady under pressure
                            Goal: Complete the mission
                        """.trimIndent()
                        sys.contains("plotting the backbone") -> {
                            val headerBlock = when {
                                spec.id == "camp_zombie" -> """
                                    ESCAPE STATE:
                                    Objective: Reach Extraction Point
                                    Location chain: Entry Hub -> Upper Gallery -> Side Passage -> Command Deck -> Extraction Point
                                    Clock: Stage 1 (Turn 0): Breach; Stage 2 (Turn 3): Wave 1 [WAVE]; Stage 3 (Turn 6): Wave 2 [WAVE]; Stage 4 (Turn 9): Wave 3 [WAVE]; Stage 5 (Turn 12): Extraction [WAVE]
                                    Current stage: Stage 1 (Turn 0): Breach
                                    Turn counter: 0
                                    Turns per stage: 3
                                    Wave enemy: Shambler x2
                                    Scarcity: Medkits and batteries
                                    Saboteur: none
                                    Routes: Stairwell search or technician talk
                                """.trimIndent()
                                spec.id == "camp_openworld" || spec.id == "camp_courier" -> """
                                    WORLD STATE:
                                    Threat: Growing tension across the region
                                    Clock: Stage 1: Quiet rumors; Stage 2: Patrols double; Stage 3: Checkpoints rise
                                    Current stage: Stage 1: Quiet rumors

                                    LOCAL HOOKS:
                                    Missing cargo crate at Entry Hub; Relay glitch at Upper Gallery
                                """.trimIndent()
                                else -> """
                                    ARC:
                                    Hook: Trouble begins at Entry Hub
                                    Victim: Tomas Lindqvist
                                    Killer: Lukas Dvorak
                                    Motive: Cover up the ledger
                                    Method: Struck in the gallery
                                    Timeline: 8:00 arrival; 9:00 alarm
                                    Red herrings: Missing keycard
                                    First act: Secure Entry Hub
                                    Second act: Cross Upper Gallery
                                    Third act: Reach Command Deck
                                    Villain plan: Seize the hub
                                    Twist: Optional complication
                                    Finale: Confrontation at Command Deck
                                    Current beat: Investigate Entry Hub
                                """.trimIndent()
                            }
                            """
                            $headerBlock

                            SECRET: Hidden Relay Code
                            Truth: The backup code is stored in the gallery desk
                            Revealed by: search or talk

                            SECRET: Missing Fuse Box
                            Truth: Vera stored the spare fuse in the side passage
                            Revealed by: talk or item

                            CLUE: Console Log
                            Clue: Points to the gallery desk
                            Found at: Entry Hub
                            Route: search
                            Points to: Hidden Relay Code

                            CLUE: Mara Tip
                            Clue: Mara mentions the gallery desk
                            Found at: Mara Novak
                            Route: talk
                            Points to: Hidden Relay Code

                            CLUE: Fuse Wrapper
                            Clue: Empty fuse box in the passage
                            Found at: Side Passage
                            Route: search
                            Points to: Missing Fuse Box

                            CLUE: Vera Note
                            Clue: Vera explains where the spare fuse is
                            Found at: Vera Kovacs
                            Route: talk
                            Points to: Missing Fuse Box

                            QUEST: Primary Mission
                            Status: active
                            Goal: Secure the route to Command Deck
                            Steps: Meet Mara Novak at Entry Hub; Search Upper Gallery; Reach Command Deck
                            Routes: Talk to Mara Novak; Search the control console
                            Reward: 100 XP and 25 gold
                            Deadline: none
                            Next: Speak with Mara Novak or examine the console at Entry Hub
                            """.trimIndent()
                        }
                        else -> """
                            SCENE:
                            Location: Entry Hub
                            Present: Mara Novak
                            Time: morning
                            Situation: Mara waves you over to the console.
                            NARRATION:
                            You stand in Entry Hub with Mara Novak beside the console.
                            1. [Perception, Easy] Check the console
                            2. Talk to Mara Novak
                            3. Move toward Upper Gallery
                        """.trimIndent()
                    }
                },
                onStep = { _, _ -> }
            )

            builder.run(spec.id)

            val savedCamp = campDao.getById(spec.id)!!
            CampaignAliasResolver.loadFromBuildState(spec.id, savedCamp.buildState)
            val knobs = CampaignAliasResolver.getActiveKnobs()
            val skin = CampaignAliasResolver.getActiveSkin()!!

            val c1 = RollConsequenceMenu.pick(knobs.drive, RollOutcomeTier.NEAR_MISS, "Perception", skin.defaultMinionName())!!
            val c2 = RollConsequenceMenu.pick(knobs.drive, RollOutcomeTier.FAIL, "Stealth", skin.defaultMinionName())!!
            val c3 = RollConsequenceMenu.pick(knobs.drive, RollOutcomeTier.NAT_1, "Athletics", skin.defaultMinionName())!!

            val waveUpdate = EscapeClockManager.advanceTurns(
                mapOf(
                    "Clock" to "Stage 1 (Turn 0): Start; Stage 2 (Turn 3): Wave [WAVE]",
                    "Current stage" to "Stage 1 (Turn 0): Start",
                    "Turn counter" to "2",
                    "Turns per stage" to "3"
                ),
                ticks = 1
            )!!

            if (spec.id == "camp_toy" || spec.id == "camp_courier") {
                println("=== PART 1 REPORT DATA FOR ${spec.id} ===")
                println("Knobs: ${knobs.toJson()}")
                println("Skin:\n${skin.toLabeledLines()}")
                println("Consequence 1 (NEAR_MISS): ${c1.narrativeCost}")
                println("Consequence 2 (FAIL): ${c2.narrativeCost}")
                println("Consequence 3 (NAT_1): ${c3.narrativeCost}")
                println("Validator logs: ${DndLogger.getMemoryLogs("SKIN_VALIDATE")}")
            }

            if (spec.isNonZombie) {
                val dmPromptText = DndConfig.dmPrompt(knobs, skin)
                val scribePromptText = DndConfig.scribePrompt(skin)
                val allTextToCheck = buildString {
                    prompts.forEach { append(it).append("\n") }
                    append(dmPromptText).append("\n")
                    append(scribePromptText).append("\n")
                    append(c1.narrativeCost).append("\n")
                    append(c2.narrativeCost).append("\n")
                    append(c3.narrativeCost).append("\n")
                    append(waveUpdate.waveEnemy).append("\n")
                    DndLogger.getMemoryLogs().forEach { append(it).append("\n") }
                }.lowercase()

                assertFalse("Non-zombie build ${spec.id} leaked 'zombie'", allTextToCheck.contains("zombie"))
                assertFalse("Non-zombie build ${spec.id} leaked 'infected'", allTextToCheck.contains("infected"))
                assertFalse("Non-zombie build ${spec.id} leaked 'horde'", allTextToCheck.contains("horde"))
            }
        }
    }

    @Test
    fun testRenamedClassWeaponSpellAndEnemyAliasResolution() {
        DndLogger.clearMemoryLogs()
        val rawSkin = """
            Species: Terran Human; Voidborn
            Class names: Fighter=Ship Enforcer; Rogue=Smuggler; Wizard=Nav Hacker; Cleric=Med Tech
            Weapon names: Light Crossbow=Blaster Carbine; Shortsword=Vibro Cutlass; Longbow=Coil Rifle
            Spell names: Cure Wounds=Medgel Injector; Fire Bolt=Plasma Bolt; Shield=Deflector Pulse
            Armor names: Light=Flight Suit; Medium=Exo Rig; Heavy=Boarding Hardsuit; Shield=Riot Buckler
            Enemy names: minion=Pirate Skiff Crew; brute=Loader Mech; ranged=Corsair Marksman; fast=Grav Skimmer; tough=Armored Warden; elite=Syndicate Captain
            Currency: credit and credits
        """.trimIndent()
        val validated = SkinValidator.validate(rawSkin)
        val knobs = CampaignKnobs(scale = "region", shape = "hub", drive = "job board", clockUnit = "per-job deadlines", tone = "light", naming = "real-world")
        CampaignAliasResolver.setActiveSkin("camp_courier", validated.skin, knobs, legacyMode = false)

        // 1. Renamed class ("Ship Enforcer" -> Fighter) keeps base class features, hit die, and attacks per action
        val featuresL2 = DndRules.featuresForClassAndLevel("Ship Enforcer", 2)
        assertTrue("Ship Enforcer L2 should get Fighter Action Surge", featuresL2.any { it.name == "Action Surge" })
        val hitDie = DndRules.classHitDieInfo("Ship Enforcer")
        assertEquals(10, hitDie.dieSides)
        assertEquals(6, hitDie.avgRoll)

        val enforcerSheet = CharacterSheet(
            name = "Vex",
            cls = "Ship Enforcer",
            level = 5,
            hp = 40,
            hpMax = 40,
            ac = 16,
            abilities = listOf(16, 16, 14, 10, 12, 10),
            attacks = listOf(Attack("Blaster Carbine", 6, "1d8+3"), Attack("Vibro Cutlass", 6, "1d6+3")),
            spells = listOf(SpellEntry("Medgel Injector", 1), SpellEntry("Plasma Bolt", 0)),
            slotsMax = listOf(2, 0, 0, 0, 0, 0, 0, 0, 0)
        )
        assertEquals("Level 5 Ship Enforcer (Fighter) gets 2 attacks per action", 2, CombatTurns.attacksPerAction(enforcerSheet))

        // 2. Renamed weapon ("Blaster Carbine" -> Light Crossbow) keeps range & properties in combat
        val weaponInfo = DndRules.findWeaponInfo("Blaster Carbine")
        assertNotNull("Blaster Carbine must resolve to Light Crossbow WeaponInfo", weaponInfo)
        assertEquals("Light Crossbow", weaponInfo!!.name)
        assertTrue(DndRules.isRangedWeapon("Blaster Carbine"))
        assertTrue(DndRules.canUseWeaponAtDistance("Blaster Carbine", 60))
        assertFalse("Vibro Cutlass (Shortsword) is melee, not usable at 30ft", DndRules.canUseWeaponAtDistance("Vibro Cutlass", 30))

        // 3. Renamed spell ("Medgel Injector" -> Cure Wounds, "Plasma Bolt" -> Fire Bolt) is castable with correct rules
        val healSpell = DndRules.findSpellRule("Medgel Injector")
        assertNotNull("Medgel Injector must resolve to Cure Wounds", healSpell)
        assertEquals("Cure Wounds", healSpell!!.name)
        assertTrue(healSpell.isHealing)

        val damageSpell = DndRules.findSpellRule("Plasma Bolt")
        assertNotNull("Plasma Bolt must resolve to Fire Bolt", damageSpell)
        assertEquals("Fire Bolt", damageSpell!!.name)
        assertEquals(0, damageSpell.level)

        // 4. Skin enemy name ("Loader Mech" -> brute, "Corsair Marksman" -> ranged) spawns right stat block
        val bruteTemplate = EnemyTemplates.find("Loader Mech")
        assertEquals("brute", bruteTemplate.role)
        val rangedTemplate = EnemyTemplates.find("Corsair Marksman")
        assertEquals("ranged", rangedTemplate.role)

        // Unknown [ENCOUNTER:] enemy uses nearest role and logs a warning, never generic "Enemy" club
        val unknownTemplate = EnemyTemplates.find(" Void Sniper Drone ")
        assertEquals("ranged", unknownTemplate.role)
        assertNotEquals("Enemy", unknownTemplate.name)

        val aliasLogs = DndLogger.getMemoryLogs("ALIAS_RESOLVE")
        assertTrue("Expected ALIAS_RESOLVE logs", aliasLogs.isNotEmpty())
        println("Sample ALIAS_RESOLVE log from combat/rules: ${aliasLogs.first()}")
    }

    @Test
    fun testOldCampaignOpensUnchangedAndReviewScreenEditsStick() {
        // Old campaign with blank buildState or no skin loads in legacy mode without error
        CampaignAliasResolver.loadFromBuildState("old_camp", "")
        assertNull(CampaignAliasResolver.getActiveSkin())
        assertEquals("Shortsword", DndRules.findWeaponInfo("Shortsword")?.name)
        assertEquals(10, DndRules.classHitDieInfo("Fighter").dieSides)

        // Review screen edits stick
        val initialBuildState = JSONObject()
            .put("knobs", CampaignKnobs(scale = "one site", shape = "hub", drive = "faction war", clockUnit = "turns", tone = "absurd", naming = "themed").toJson())
            .put("skin", CampaignSkin.defaultFantasy().toJson())
            .toString()

        val editedSkinText = CampaignSkin.defaultFantasy().toLabeledLines()
            .replace("Fighter=Fighter", "Fighter= Plastic Commando ")
            .replace("gold coin and gold coins", "stud and studs")

        val updatedStateStr = applyEditedSkinToBuildState("camp_edit_test", initialBuildState, editedSkinText)
        CampaignAliasResolver.loadFromBuildState("camp_edit_test", updatedStateStr)
        val reloadedSkin = CampaignAliasResolver.getActiveSkin()!!
        assertEquals("Plastic Commando", reloadedSkin.classNames["Fighter"])
        assertEquals("stud", reloadedSkin.currencySingular)
        assertEquals("studs", reloadedSkin.currencyPlural)
        assertEquals("Fighter", CampaignAliasResolver.resolveClass("Plastic Commando"))
    }
}
