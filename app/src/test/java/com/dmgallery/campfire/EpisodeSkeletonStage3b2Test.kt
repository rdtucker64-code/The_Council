package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Step 2b Phase 3b-ii tests:
 * - Formal accusation flow (confirm/yes/no/absent/ambiguous/negated/question/pronoun/charge)
 * - Pending flag cleared on END_EPISODE, wait/rest, and unbound target
 * - ActionClassifier suppression of Intimidation roll for "accuse" when episode has ACCUSE rule
 * - Condition-gated Rule.actionKeywords (room presence, conversation exit, same-triggerFilter isolation, negation/question)
 * - wrongAccusationWarnings cleanup verification
 */
class EpisodeSkeletonStage3b2Test {

    private fun newRepo(): Triple<StoryRepository, InMemoryStoryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao)
        return Triple(repo, storyDao, charDao)
    }

    private val distinctCast = mapOf(
        "npc_name_host_official" to "Tomas Reed",
        "npc_name_insider" to "Maren Vance",
        "npc_name_sharp_guest" to "Clara Pike",
        "npc_name_staff_member" to "Bram Cole"
    )

    private fun resolveMainJavaRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.isDirectory) return candidate
            val direct = File(dir, "src/main/java")
            if (direct.isDirectory && dir?.name == "app") return direct
            dir = dir?.parentFile
        }
        error("Could not locate app/src/main/java")
    }

    // ------------------------------------------------------------------ 1. Correct Accusation + Confirmation Flow

    @Test
    fun correctFormalAccusationRequiresConfirmationAndResolvesSuccessWithZeroLlmCalls() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_correct_accuse"
        val sheet = CharacterSheet(name = "Sleuth", gold = 10)
        repo.saveCharacterSheet(cid, sheet)
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)

        repo.markClueFound(cid, "clue_victim_room")
        repo.markClueFound(cid, "clue_motive_record")
        repo.markClueFound(cid, "clue_broken_alibi")

        val engine = TurnEngine(repo)
        var llmCalls = 0

        // Step 1: Initiate accusation -> asks confirmation, 0 LLM calls, episode NOT ended yet
        val promptRes = engine.executeTurn(cid, "I formally accuse Maren Vance", sheet = sheet) { _, _ ->
            llmCalls++
            "LLM should not be called"
        }
        assertEquals(0, llmCalls)
        assertTrue(promptRes.narrationText.contains("Accuse Maren Vance formally?", ignoreCase = true))
        assertFalse(NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!.completed)
        assertTrue(NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)).isNotBlank())

        // Step 2: Confirm "yes" -> resolves SUCCESS, ARRESTED in npcStates, DETAINED in NpcEntity.status, epilogue in episodeMessages
        val confirmRes = engine.executeTurn(cid, "yes", sheet = sheet) { _, _ ->
            llmCalls++
            "LLM should not be called"
        }
        assertEquals(0, llmCalls)
        assertTrue("Narration must be >= 10 chars to avoid Reply-cut-short guard", confirmRes.narrationText.length >= 10)
        assertEquals(1, confirmRes.episodeMessages.size)
        assertTrue(confirmRes.episodeMessages.first().contains("custody", ignoreCase = true))

        val finalFlags = JSONObject(storyDao.getState(cid)!!.flags)
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(finalFlags))
        val finalRt = NestedFlagsCodec.getActiveEpisode(finalFlags)!!
        assertTrue(finalRt.completed)
        assertEquals(OutcomeTier.SUCCESS, finalRt.resolvedOutcome)
        assertEquals("ARRESTED", finalRt.npcStates["insider"])
        assertEquals("DETAINED", storyDao.getNpcs(cid).first { it.rosterId == "insider" }.status)
    }

    // ------------------------------------------------------------------ 2. Wrong Accusation + Role-Tag Resolution

    @Test
    fun wrongAccusationAndRoleTagMatchingResolveFailWithZeroLlmCalls() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_wrong_role_accuse"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)

        val engine = TurnEngine(repo)
        var llmCalls = 0

        // Match by prettified role tag ("observant guest" -> sharp_guest / Clara Pike)
        val promptRes = engine.executeTurn(cid, "I accuse the observant guest", sheet = sheet) { _, _ ->
            llmCalls++; "no"
        }
        assertEquals(0, llmCalls)
        assertTrue("Role tag must resolve to Clara Pike", promptRes.narrationText.contains("Accuse Clara Pike formally?"))

        val confirmRes = engine.executeTurn(cid, "yes", sheet = sheet) { _, _ ->
            llmCalls++; "no"
        }
        assertEquals(0, llmCalls)
        assertEquals(1, confirmRes.episodeMessages.size)
        val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals(OutcomeTier.FAIL, finalRt.resolvedOutcome)
        assertEquals(-2, storyDao.getFactions(cid).first { it.rosterId == "local_authority" }.standing)
    }

    // ------------------------------------------------------------------ 3. Absent Target, Ambiguous Target, Declined & Wait-Clears-Pending

    @Test
    fun absentAmbiguousDeclinedAndWaitClearPendingAccusation() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_edge_cases"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)

        // Two present NPCs intentionally sharing surname "Vance" for ambiguity test
        val sharedSurnameCast = mapOf(
            "npc_name_host_official" to "Tomas Reed",
            "npc_name_insider" to "Maren Vance",
            "npc_name_sharp_guest" to "Clara Vance",
            "npc_name_staff_member" to "Bram Cole"
        )
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = sharedSurnameCast)
        val engine = TurnEngine(repo)
        var llmCalls = 0

        // 1. Target absent (Bram Cole is in service_area, player is in hub_lounge)
        val absentRes = engine.executeTurn(cid, "I accuse Bram Cole", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertEquals(0, llmCalls)
        assertTrue(absentRes.narrationText.contains("not here", ignoreCase = true))
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)))

        // 2. Ambiguous target ("Vance" matches both Maren Vance and Clara Vance)
        val ambigRes = engine.executeTurn(cid, "I accuse Vance", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertEquals(0, llmCalls)
        assertTrue(ambigRes.narrationText.contains("Maren Vance") && ambigRes.narrationText.contains("Clara Vance"))
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)))

        // 3. Declined confirmation ("no")
        engine.executeTurn(cid, "I accuse Maren Vance", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertTrue(NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)).isNotBlank())
        val cancelRes = engine.executeTurn(cid, "no", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertEquals(0, llmCalls)
        assertTrue(cancelRes.narrationText.contains("hold off", ignoreCase = true))
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)))
        assertFalse(NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!.completed)

        // 4. Typing "wait 10 minutes" while confirmation is pending clears pending flag cleanly
        engine.executeTurn(cid, "I accuse Maren Vance", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertTrue(NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)).isNotBlank())
        engine.executeTurn(cid, "wait 10 minutes", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)))
    }

    // ------------------------------------------------------------------ 4. Negated, Question, Pronoun ("I accuse you"), "charge", & ActionClassifier Suppression

    @Test
    fun negatedQuestionPronounAndChargeNeverTriggerFormalAccusation() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_guards"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)

        // Unit check isFormalAccusationIntent guards
        for (nonAccuse in listOf(
            "I won't accuse Maren Vance",
            "Should I accuse Maren Vance?",
            "I don't want to accuse him yet",
            "I accuse you",
            "I arrest you right now",
            "I charge into the hall",
            "I charge into the room with my sword"
        )) {
            assertFalse("'$nonAccuse' must NOT trigger formal accusation", PlayerInputRouter.isFormalAccusationIntent(nonAccuse))
        }
        assertTrue(
            "'I charge Maren Vance with murder' must trigger formal accusation",
            PlayerInputRouter.isFormalAccusationIntent("I charge Maren Vance with murder")
        )

        // ActionClassifier suppresses Intimidation roll for "accuse" when episode has an ACCUSE rule
        val classifier = ActionClassifier()
        val suppressed = classifier.classify(
            playerInput = "I won't accuse Maren Vance",
            currentLocationExits = emptyList(),
            presentNpcs = listOf("n1" to "Maren Vance"),
            pois = emptyList(),
            suppressAccuseRoll = true
        )
        assertFalse("ActionClassifier must not force Intimidation roll when suppressAccuseRoll=true", suppressed.requiresRoll)

        // Open-world parity: suppressAccuseRoll=false preserves existing behavior
        val openWorld = classifier.classify(
            playerInput = "I accuse Maren Vance",
            currentLocationExits = emptyList(),
            presentNpcs = listOf("n1" to "Maren Vance"),
            pois = emptyList(),
            suppressAccuseRoll = false
        )
        assertTrue("Open-world accuse must preserve existing social roll", openWorld.requiresRoll)
        assertEquals("Intimidation", openWorld.skill)

        // "I accuse you" while in conversation with an NPC goes to informal face-to-face path, NOT formal accusation
        val insider = storyDao.getNpcs(cid).first { it.rosterId == "insider" }
        NpcConversationEngine.enterConversation(repo, cid, insider.id)
        val engine = TurnEngine(repo)
        var llmCalled = false
        val convRes = engine.executeTurn(cid, "I accuse you of lying!", sheet = sheet) { _, _ ->
            llmCalled = true
            "Watch your tongue—you have no proof!"
        }
        assertTrue("Informal 'I accuse you' in conversation must reach NPC conversation, not formal prompt", llmCalled)
        assertFalse(convRes.narrationText.contains("This ends the case"))
        assertEquals("", NestedFlagsCodec.getPendingFormalAccusation(JSONObject(storyDao.getState(cid)!!.flags)))
    }

    // ------------------------------------------------------------------ 5. Condition-Gated Rule.actionKeywords (Room Presence, Isolation, & Guards)

    @Test
    fun actionKeywordsRespectConditionsRoomPresenceNegationAndMatchedRuleId() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_keywords"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val engine = TurnEngine(repo)

        // 1. Condition fails (host_official attitude == 0): declarative "I ask for the office key" must NOT fire or swallow chat
        val host = storyDao.getNpcs(cid).first { it.rosterId == "host_official" }
        storyDao.saveNpc(host.copy(attitude = 0))
        var llmCalls = 0
        engine.executeTurn(cid, "I ask for the office key", sheet = sheet) { _, _ -> llmCalls++; "The official shakes his head." }
        assertEquals("Chat must NOT be swallowed when keyword rule conditions fail", 1, llmCalls)
        assertTrue(storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["locked_office"] }.all { it.locked })

        // 2. Condition passes (attitude == 1) BUT player is in service_area (host_official is in hub_lounge) -> MUST NOT fire!
        storyDao.saveNpc(host.copy(attitude = 1))
        repo.movePlayerTo(cid, rt.locationBindings.getValue("service_area"))
        engine.executeTurn(cid, "I ask for the office key", sheet = sheet) { _, _ -> llmCalls++; "Nobody with the key is here." }
        assertEquals("Keyword rule referencing host_official must NOT fire from another room", 2, llmCalls)
        assertTrue(storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["locked_office"] }.all { it.locked })

        // 3. Return to hub_lounge: negated & question forms must NOT fire
        repo.movePlayerTo(cid, rt.locationBindings.getValue("hub_lounge"))
        engine.executeTurn(cid, "I won't unlock the office", sheet = sheet) { _, _ -> llmCalls++; "You step back." }
        engine.executeTurn(cid, "Should I unlock the office?", sheet = sheet) { _, _ -> llmCalls++; "You hesitate." }
        assertEquals(4, llmCalls)
        assertTrue(storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["locked_office"] }.all { it.locked })

        // 4. Declarative phrase in hub_lounge with attitude >= 1 -> FIRES deterministically with 0 LLM calls!
        val beforeCalls = llmCalls
        val okRes = engine.executeTurn(cid, "I ask for the office key", sheet = sheet) { _, _ -> llmCalls++; "no" }
        assertEquals("Matched keyword rule must resolve with 0 LLM calls", beforeCalls, llmCalls)
        assertTrue(okRes.narrationText.length >= 10)
        assertTrue("locked_office must now be unlocked", storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["locked_office"] }.all { !it.locked })
        assertTrue(repo.getCharacterSheet(cid)!!.inventory.any { it.name.equals("Office Key", ignoreCase = true) })
    }

    @Test
    fun twoKeywordRulesSharingTriggerFilterFireOnlyTheMatchedRule() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b2_shared_filter_kw"
        val sheet = CharacterSheet(name = "Hero")
        repo.saveCharacterSheet(cid, sheet)

        val skel = EpisodeSkeleton(
            skeletonId = "shared_filter_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Shared"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            rules = listOf(
                Rule(
                    ruleId = "kw_pull_lever",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "INTERACT",
                    actionKeywords = listOf("pull the lever"),
                    once = true,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "lever_pulled", value = "true"))
                ),
                Rule(
                    ruleId = "kw_ring_bell",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "INTERACT",
                    actionKeywords = listOf("ring the bell"),
                    once = true,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "bell_rung", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, skel)
        val engine = TurnEngine(repo)
        engine.executeTurn(cid, "I pull the lever right now", sheet = sheet) { _, _ -> "no" }

        val rt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("true", rt.episodeFlags["lever_pulled"])
        assertFalse("Second rule sharing triggerFilter='INTERACT' must NOT fire", rt.episodeFlags.containsKey("bell_rung"))
    }

    // ------------------------------------------------------------------ 6. Cleanup Verification

    @Test
    fun wrongAccusationWarningsHasZeroReferencesInMainSources() {
        val mainJava = resolveMainJavaRoot()
        val hits = mainJava.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    if (line.contains("wrongAccusationWarnings")) "${f.name}:${i + 1}" else null
                }
            }
            .toList()
        assertTrue("wrongAccusationWarnings must be completely removed from main sources: $hits", hits.isEmpty())
    }
}
