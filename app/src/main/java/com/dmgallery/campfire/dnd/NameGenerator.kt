package com.dmgallery.campfire

import java.util.Random

data class NameTradition(
    val style: String,
    val firstNames: List<String>,
    val surnames: List<String>
)

data class CampaignRoster(
    val tradition: String,
    val heroName: String,
    val npcNamesBySlot: Map<String, Pair<String, String>>, // slotId -> (FirstName, Surname)
    val placeNamesBySlot: Map<String, String>             // slotId -> PlaceName
) {
    fun allNpcFullNames(): List<String> = npcNamesBySlot.values.map { "${it.first} ${it.second}" }
    fun allNpcFirstNames(): List<String> = npcNamesBySlot.values.map { it.first }
    fun allPlaceNames(): List<String> = placeNamesBySlot.values.toList()
}

object NameGenerator {

    val BLACKLISTED_NAMES = setOf(
        "Elara", "Kael", "Silas", "Thorne", "Lyra", "Aldric", "Seraphina", "Blackthorn", "Whisperwind"
    )

    private val TRADITIONS = listOf(
        NameTradition("Welsh",
            listOf("Gwilym", "Bryn", "Carys", "Rhys", "Eira", "Iwan", "Owain", "Sian", "Dylan", "Gwen"),
            listOf("Vaughan", "Llewellyn", "Bevan", "Pryce", "Trevor", "Bowen", "Morgan", "Griffiths", "Meredith", "Rees")),
        NameTradition("Dutch",
            listOf("Bram", "Anouk", "Lars", "Fenning", "Sanne", "Thijs", "Lieke", "Stijn", "Femke", "Joost"),
            listOf("De Jong", "Van Dijk", "Bakker", "Visser", "Smit", "Meijer", "De Wit", "Mulder", "Bos", "Vos")),
        NameTradition("Basque",
            listOf("Unai", "Ainhoa", "Iker", "Amaia", "Eneko", "Maialen", "Gorka", "Itziar", "Asier", "Nerea"),
            listOf("Aguirre", "Zabala", "Ochoa", "Echeverria", "Goikoetxea", "Mendoza", "Larrea", "Salazar", "Ibarra", "Urteaga")),
        NameTradition("Slavic",
            listOf("Marek", "Zofia", "Jan", "Katarina", "Pavel", "Milena", "Tomas", "Danica", "Ivan", "Vera"),
            listOf("Nowak", "Dvorak", "Kovacic", "Horvat", "Petrov", "Novotny", "Jankovic", "Blazek", "Popov", "Svoboda")),
        NameTradition("Norse",
            listOf("Sigurd", "Astrid", "Leif", "Freja", "Torstein", "Ingrid", "Einar", "Solveig", "Gunnar", "Brenna"),
            listOf("Lindqvist", "Erickson", "Stensson", "Nystrom", "Halvorsen", "Berg", "Dahl", "Lund", "Strom", "Holm")),
        NameTradition("Scots Gaelic",
            listOf("Hamish", "Isla", "Callum", "Fiona", "Ewan", "Mairi", "Alasdair", "Catriona", "Lachlan", "Kirsty"),
            listOf("MacLeod", "MacKenzie", "MacDonald", "Sinclair", "Forbes", "Fraser", "Gunn", "Munro", "Ross", "Campbell")),
        NameTradition("Spanish",
            listOf("Mateo", "Lucia", "Diego", "Elena", "Javier", "Carmen", "Gonzalo", "Ines", "Ramon", "Teresa"),
            listOf("Navarro", "Iglesias", "Serrano", "Morales", "Ortega", "Delgado", "Castro", "Romero", "Marin", "Soler")),
        NameTradition("Mexican",
            listOf("Gael", "Ximena", "Adrian", "Valeria", "Emilio", "Camila", "Rodrigo", "Sofía", "Hector", "Renata"),
            listOf("Zavala", "Orozco", "Fuentes", "Estrada", "Cabrera", "Valencia", "Rios", "Padilla", "Velasco", "Mejia")),
        NameTradition("Hungarian",
            listOf("Attila", "Eszt", "Balint", "Réka", "Zoltan", "Orsolya", "Matyas", "Kinga", "Gabor", "Csilla"),
            listOf("Kovacs", "Szabo", "Toth", "Nagy", "Varga", "Horvath", "Molnar", "Németh", "Farkas", "Takacs")),
        NameTradition("Georgian",
            listOf("Luka", "Nino", "Giorgi", "Mariam", "Dachi", "Tamar", "Revaz", "Ketevan", "Bakar", "Ana"),
            listOf("Beridze", "Kapanadze", "Gelašvili", "Maisuradze", "Nozadze", "Kavtaradze", "Lomidze", "Dolidze", "Shengelia", "Japaridze")),
        NameTradition("Finnish",
            listOf("Eetu", "Aino", "Onni", "Helmi", "Veikko", "Tyyne", "Oskari", "Hilma", "Toivo", "Kerttu"),
            listOf("Korhonen", "Virtanen", "Mäkinen", "Nieminen", "Mäkelä", "Hämäläinen", "Laine", "Koskinen", "Järvinen", "Heikkinen")),
        NameTradition("Breton",
            listOf("Yann", "Gwenola", "Loic", "Rozenn", "Ewen", "Aziliz", "Erwan", "Enora", "Gurvan", "Sterenn"),
            listOf("Le Gall", "Le Bihan", "Le Goffic", "Kermarrec", "Tanguy", "Guivarch", "Bothorel", "Le Roux", "Piriou", "Stephan")),
        NameTradition("Japanese",
            listOf("Ren", "Aoi", "Haruto", "Yui", "Souta", "Hina", "Takumi", "Mei", "Kaito", "Sakura"),
            listOf("Takahashi", "Watanabe", "Ito", "Yamamoto", "Nakamura", "Kobayashi", "Saito", "Kato", "Yoshida", "Yamada")),
        NameTradition("Italian",
            listOf("Marco", "Giulia", "Matteo", "Chiara", "Lorenzo", "Francesca", "Alessandro", "Giorgia", "Davide", "Elena"),
            listOf("Moretti", "Ricci", "De Luca", "Santoro", "Lombardi", "Fontana", "Rinaldi", "Caruso", "Ferraro", "Marchetti")),
        NameTradition("Czech",
            listOf("Jakub", "Eliška", "Jan", "Tereza", "Tomáš", "Adéla", "Filip", "Kristýna", "Vojtěch", "Natálie"),
            listOf("Novák", "Svoboda", "Novotný", "Dvořák", "Černý", "Procházka", "Kučera", "Veselý", "Horák", "Němec")),
        NameTradition("Irish",
            listOf("Connor", "Saoirse", "Liam", "Maeve", "Cian", "Niamh", "Ronan", "Aoife", "Oisin", "Ciara"),
            listOf("O'Brien", "O meara", "O'Connor", "O'Neill", "McCarthy", "Gallagher", "O'Sullivan", "Walsh", "Ryan", "Doyle")),
        NameTradition("Armenian",
            listOf("Arman", "Anahit", "Gevorg", "Lilit", "Aram", "Nare", "Hayk", "Tatev", "Vahan", "Siranush"),
            listOf("Sargsyan", "Harutyunyan", "Hovhannisyan", "Hakobyan", "Grigoryan", "Petrosyan", "Gevorgyan", "Vardanyan", "Khachatryan", "Karapetyan"))
    )

    private val THEMED_FIRST_NAMES = listOf("Ash", "Flint", "Bramble", "Thistle", "Rowan", "Clay", "Vale", "River", "Stone", "Storm")
    private val THEMED_SURNAMES = listOf("Forge", "Vane", "Strake", "Grit", "Pike", "Hollow", "Ridge", "Crag", "Haven", "Wold")

    fun selectTradition(namingStyle: String, rand: Random): NameTradition {
        if (namingStyle.equals("themed", ignoreCase = true)) {
            return NameTradition("Themed", THEMED_FIRST_NAMES, THEMED_SURNAMES)
        }
        val matched = TRADITIONS.firstOrNull { it.style.equals(namingStyle, ignoreCase = true) }
        if (matched != null) return matched

        return TRADITIONS[rand.nextInt(TRADITIONS.size)]
    }

    fun generateRoster(
        namingStyle: String,
        customHeroName: String?,
        skin: CampaignSkin,
        template: CampaignTemplate,
        seed: Long = System.currentTimeMillis()
    ): CampaignRoster {
        val rand = Random(seed)
        val tradition = selectTradition(namingStyle, rand)

        val usedFirstNames = mutableSetOf<String>()
        val usedSurnames = mutableSetOf<String>()

        val firstNamesPool = tradition.firstNames.shuffled(rand).filter { it !in BLACKLISTED_NAMES }.toMutableList()
        val surnamesPool = tradition.surnames.shuffled(rand).filter { it !in BLACKLISTED_NAMES }.toMutableList()

        val heroFirst = if (!customHeroName.isNullOrBlank()) {
            customHeroName.trim().substringBefore(" ")
        } else {
            firstNamesPool.removeAt(0).also { usedFirstNames.add(it) }
        }

        val npcNames = mutableMapOf<String, Pair<String, String>>()
        for (slot in template.npcs) {
            val fn = firstNamesPool.firstOrNull { it !in usedFirstNames } ?: "Npc${usedFirstNames.size + 1}"
            firstNamesPool.remove(fn)
            usedFirstNames.add(fn)

            val sn = surnamesPool.firstOrNull { it !in usedSurnames } ?: "Vane${usedSurnames.size + 1}"
            surnamesPool.remove(sn)
            usedSurnames.add(sn)

            npcNames[slot.slotId] = fn to sn
        }

        val placePrefixes = listOf("Old", "High", "Sunken", "Iron", "Shadow", "Whispering", "Grim", "Silent", "Lost", "Silver")
        val placeNouns = listOf("Keep", "Vault", "Crossing", "Haven", "Hollow", "Spire", "Manor", "Gate", "Refuge", "Sanctum")

        val placeNames = mutableMapOf<String, String>()
        val usedPlaces = mutableSetOf<String>()

        for ((idx, slot) in template.places.withIndex()) {
            val pref = placePrefixes[(idx * 2) % placePrefixes.size]
            val noun = placeNouns[(idx * 3 + rand.nextInt(3)) % placeNouns.size]
            var placeName = "$pref $noun"

            if (placeName in usedPlaces) {
                placeName = "${tradition.style} $noun ${idx + 1}"
            }

            usedPlaces.add(placeName)
            placeNames[slot.slotId] = placeName
        }

        return CampaignRoster(
            tradition = tradition.style,
            heroName = customHeroName?.ifBlank { null } ?: heroFirst,
            npcNamesBySlot = npcNames,
            placeNamesBySlot = placeNames
        )
    }
}

object NameSanitizer {

    data class SanitizationResult(
        val cleanedText: String,
        val flaggedUnknownNames: List<String>,
        val replacedBlacklistedNames: List<String>
    )

    fun sanitize(text: String, roster: CampaignRoster): SanitizationResult {
        if (text.isBlank()) return SanitizationResult(text, emptyList(), emptyList())

        var resultText = text
        val replacedBlacklist = mutableListOf<String>()
        val flaggedUnknown = mutableListOf<String>()

        val rosterFirstNames = roster.allNpcFirstNames().toSet()
        val rosterFullNames = roster.allNpcFullNames().toSet()
        val rosterPlaces = roster.allPlaceNames().toSet()
        val validRosterNames = rosterFirstNames + rosterFullNames + rosterPlaces + setOf(roster.heroName)

        val firstRosterNpc = roster.allNpcFullNames().firstOrNull() ?: "Warden Vance"

        for (blacklisted in NameGenerator.BLACKLISTED_NAMES) {
            val regex = Regex("\\b" + Regex.escape(blacklisted) + "\\b", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(resultText)) {
                replacedBlacklist.add(blacklisted)
                resultText = regex.replace(resultText, firstRosterNpc)
            }
        }

        val capitalizedWordRegex = Regex("\\b[A-Z][a-z]{3,15}\\b")
        val matches = capitalizedWordRegex.findAll(resultText)

        val commonWords = setOf(
            "The", "That", "This", "There", "Here", "What", "When", "Where", "With", "From", "Your", "They",
            "Then", "After", "Before", "While", "North", "South", "East", "West", "You", "Have", "Will", "Could",
            "Would", "Should", "Option", "Step", "Look", "Talk", "Move", "Search", "Examine", "Check", "Roll"
        )

        for (m in matches) {
            val word = m.value
            if (word in commonWords) continue
            if (word !in validRosterNames && validRosterNames.none { it.contains(word, ignoreCase = true) }) {
                flaggedUnknown.add(word)
            }
        }

        return SanitizationResult(
            cleanedText = resultText,
            flaggedUnknownNames = flaggedUnknown.distinct(),
            replacedBlacklistedNames = replacedBlacklist.distinct()
        )
    }
}
