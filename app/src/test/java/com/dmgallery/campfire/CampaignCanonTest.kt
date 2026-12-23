package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampaignCanonTest {

    @Test
    fun `parseReply extracts body and tappable suggestion chips`() {
        val raw = """
            A crumbling salt-trade republic on a drying inland sea is a strong foundation.
            Should the main pressure be guild monopolies or refugees from the drylands?
            SUGGESTIONS: Guild salt monopolies | Dryland refugee crisis | Leave open, next topic
        """.trimIndent()

        val (body, chips) = Session0Prompts.parseReply(raw)
        assertTrue(body.contains("salt-trade republic"))
        assertFalse(body.contains("SUGGESTIONS:"))
        assertEquals(
            listOf("Guild salt monopolies", "Dryland refugee crisis", "Leave open, next topic"),
            chips
        )
    }

    @Test
    fun `parseDistilledCanon keeps agreed fields and clears OPEN markers`() {
        val raw = """
            Setting & Tone: Grounded low-magic frontier after a collapsed canal empire.
            Core Themes: Scarcity, fragile truces, forgotten infrastructure.
            Central Tension: The spring sluices are failing and upstream towns are hoarding water.
            Factions & Goals: The Lockkeepers want to preserve the old treaties; the Silt Barons want to privatize the canals.
            World Lore & Rules: OPEN
            Key Places & NPCs: Open (Gemma decides)
            Player Character / Tie-In: Former canal surveyor owed back pay by the Lockkeepers.
            Avoid: No world-ending prophecies or chosen-one destiny.
        """.trimIndent()

        val canon = Session0Prompts.parseDistilledCanon(raw)
        assertTrue(canon.hasContent())
        assertEquals("Grounded low-magic frontier after a collapsed canal empire.", canon.settingAndTone)
        assertEquals("Scarcity, fragile truces, forgotten infrastructure.", canon.coreThemes)
        assertTrue(canon.factionsAndGoals.contains("Lockkeepers"))
        assertEquals("", canon.worldLoreAndRules)
        assertEquals("", canon.keyPlacesAndNpcs)
        assertTrue(canon.playerCharacterTieIn.contains("canal surveyor"))
        assertTrue(canon.avoid.contains("chosen-one"))

        // JSON round-trip
        val restored = CampaignCanon.fromJson(canon.toJson())
        assertEquals(canon, restored)

        // KB note round-trip
        val kbRestored = CampaignCanon.fromKbNoteFields(canon.toKbNoteFields())
        assertEquals(canon, kbRestored)

        // Prompt block includes locked facts and omits open fields
        val block = canon.toBuilderPromptBlock()
        assertTrue(block.contains("CAMPAIGN CANON"))
        assertTrue(block.contains("Lockkeepers"))
        assertFalse(block.contains("World Lore & Rules:"))
    }

    @Test
    fun `classifyPremise treats Open world length as open-world archetype`() {
        val archetype = CampaignBuilder.classifyPremise(
            idea = "A quiet coastal valley of rival fishing guilds",
            genres = listOf("Low fantasy"),
            briefFields = emptyMap(),
            length = "Open world"
        )
        assertEquals("open-world", archetype)
    }

    @Test
    fun `parseGeneratedShops parses grounded LLM shop lines`() {
        val raw = """
            SHOP: Ironwake Forge | Blacksmith | Bramwell Vane | Blunt and soot-stained | Needs coal shipments from the north ridge
            SHOP: Brine & Root Apothecary | Apothecary | Maren Okafor | Quietly observant | Tracks a creeping marsh fever
            SHOP: The Dry Lock | Tavern | Tova Lind | Boisterous storyteller | Keeps canal workers fed on credit
        """.trimIndent()

        val parsed = DndTownService.parseGeneratedShops(raw)
        assertEquals(3, parsed.size)
        assertEquals("Ironwake Forge", parsed[0].first)
        assertEquals("Blacksmith", parsed[0].second)
        assertEquals("Bramwell Vane", parsed[0].third)
    }

    @Test
    fun `buildNarratorSystemPrompt includes world canon hint when present`() {
        val skin = CampaignSkin.defaultFantasy()
        val withCanon = PromptAssembler.buildNarratorSystemPrompt("serious", skin, "Themes: Scarcity & guild intrigue")
        assertTrue(withCanon.contains("WORLD CANON"))
        assertTrue(withCanon.contains("Scarcity"))

        val withoutCanon = PromptAssembler.buildNarratorSystemPrompt("serious", skin)
        assertFalse(withoutCanon.contains("WORLD CANON"))
    }
}
