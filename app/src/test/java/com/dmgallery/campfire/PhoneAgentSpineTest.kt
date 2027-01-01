package com.dmgallery.campfire

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.dmgallery.campfire.assistant.AssistantErrorMapper
import com.dmgallery.campfire.assistant.EstimatorAgentTools
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.OverlayAgentController
import com.dmgallery.campfire.assistant.PendingOutwardAction
import com.dmgallery.campfire.assistant.PhoneActionAuditLog
import com.dmgallery.campfire.assistant.PhoneActionGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneAgentSpineTest {

    private class InMemorySharedPreferences : SharedPreferences {
        val data = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    private fun tempContext(prefs: InMemorySharedPreferences = InMemorySharedPreferences()): Triple<ContextWrapper, File, InMemorySharedPreferences> {
        val dir = File(System.getProperty("java.io.tmpdir"), "campfire_spine_${System.nanoTime()}").apply { mkdirs() }
        lateinit var wrapper: ContextWrapper
        wrapper = object : ContextWrapper(null) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = wrapper
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
        return Triple(wrapper, dir, prefs)
    }

    private fun generalProfile(
        phoneEnabled: Boolean = true,
        contactsEnabled: Boolean = true,
        searchEnabled: Boolean = true
    ) = ProfileEntity(
        id = "general",
        name = "Chat",
        systemPrompt = AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT,
        createdAt = 1L,
        toolsEnabled = true,
        webSearchEnabled = searchEnabled,
        kiwixEnabled = searchEnabled,
        smartSearchEnabled = searchEnabled,
        contactsEnabled = contactsEnabled,
        phoneToolsEnabled = phoneEnabled,
        imageGenEnabled = false,
        musicGenEnabled = false
    )

    @Test
    fun overlayPlanUsesToolGateAndProfileToggles_noBroadToolDump() {
        val full = generalProfile(phoneEnabled = true, contactsEnabled = true, searchEnabled = true)
        val greeting = OverlayAgentController.planTurn("hi", full, "Friday, December 25, 2026")
        assertTrue("Greeting must attach zero tools in overlay", greeting.gatedTools.isEmpty())

        val contactsOff = generalProfile(phoneEnabled = false, contactsEnabled = false, searchEnabled = false)
        val blockedSms = OverlayAgentController.planTurn("send a text to Mom saying hi", contactsOff)
        assertFalse("Contacts toggle off must block CONTACTS tool", GatedTool.CONTACTS in blockedSms.gatedTools)

        val blockedAlarm = OverlayAgentController.planTurn("set an alarm for 6:30am", contactsOff)
        assertFalse("Phone toggle off must block PHONE tool", GatedTool.PHONE in blockedAlarm.gatedTools)

        val smsTurn = OverlayAgentController.planTurn("send a text to Mom saying hi", full)
        assertEquals(setOf(GatedTool.CONTACTS), smsTurn.gatedTools)

        val estimateTurn = OverlayAgentController.planTurn("start an estimate for a 12x16 deck", full)
        assertTrue("Overlay must opt in to ESTIMATOR tool on estimate intent", GatedTool.ESTIMATOR in estimateTurn.gatedTools)
        assertFalse("Overlay must not dump unrelated SMS/PHONE tools on estimate intent", GatedTool.CONTACTS in estimateTurn.gatedTools)
        assertFalse("Overlay must not dump unrelated PHONE tools on estimate intent", GatedTool.PHONE in estimateTurn.gatedTools)
    }

    @Test
    fun overlayUsesPersonalityAndMainChatToolGateStaysUnchangedForEstimator() {
        val full = generalProfile()
        val plan = OverlayAgentController.planTurn("start an estimate for a garage", full)
        assertTrue("Overlay prompt must include Ryan's personality", plan.systemPrompt.contains("You are Ryan's assistant"))
        assertTrue("Overlay prompt must state estimator boundary", plan.systemPrompt.contains("cannot approve scope or send customer copies"))

        // Default main chat ToolGate call must NOT attach ESTIMATOR unless opted in
        val mainChatTools = ToolGate.selectTools("start an estimate for a garage", full)
        assertFalse("Main chat ToolGate must stay unchanged by default", GatedTool.ESTIMATOR in mainChatTools)
    }

    @Test
    fun phoneActionGateStagesSmsWithIrreversibilityAndWritesAuditLog() {
        val (ctx, dir, _) = tempContext()
        try {
            var staged: PendingOutwardAction? = null
            var directSentCount = 0
            val gate = PhoneActionGate(ctx, source = "overlay") { staged = it }
            val smsTools = SmsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                hasSendSmsPermOverride = { true },
                resolvePhoneOverride = { "5551234567" },
                directSendExecutor = { _, _ -> directSentCount++ }
            )

            val stageReply = smsTools.sendTextMessage("Mom", "Running 10 minutes late")
            assertTrue("Must wait for explicit approval", stageReply.startsWith("AWAITING_USER_APPROVAL:"))
            assertEquals("Must NOT send SMS before approval", 0, directSentCount)
            assertNotNull(staged)
            val firstStaged = staged!!
            assertTrue("Direct SMS must be labelled irreversible", firstStaged.irreversible)
            assertTrue(firstStaged.irreversibilityLabel.contains("Irreversible", ignoreCase = true))
            assertEquals("Mom (+15551234567)", firstStaged.recipient)
            assertEquals("Running 10 minutes late", firstStaged.content)

            // Decline path
            val declineMsg = gate.decline(firstStaged.id)
            assertEquals("Action cancelled by user.", declineMsg)
            assertEquals("Declined SMS must NOT send", 0, directSentCount)

            // Re-stage and approve
            smsTools.sendTextMessage("Mom", "Heading home now")
            val approveMsg = gate.approve(staged!!.id)
            assertTrue(approveMsg.contains("successfully sent"))
            assertEquals("Approved SMS sends exactly once", 1, directSentCount)

            // TurnGuard blocked path
            val webGuard = TurnGuard().apply { isWebSearchTurn = true }
            val guardedSms = SmsTools(
                context = ctx,
                turnGuard = webGuard,
                actionGate = gate,
                hasSendSmsPermOverride = { true },
                resolvePhoneOverride = { "5551234567" },
                directSendExecutor = { _, _ -> directSentCount++ }
            )
            val blockedMsg = guardedSms.sendTextMessage("Mom", "Check this link")
            assertTrue(blockedMsg.startsWith("Refused:"))
            assertEquals("Blocked SMS must NOT send", 1, directSentCount)

            val entries = PhoneActionAuditLog.readAll(ctx)
            assertEquals(listOf("declined", "approved", "blocked"), entries.map { it.outcome })
            assertTrue(entries.all { it.kind == OutwardActionKind.SEND_SMS.name && it.source == "overlay" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun smsToolsWithoutActionGateNeverSilentlySendsViaSmsManager() {
        val (ctx, dir, _) = tempContext()
        try {
            var directSentCount = 0
            var composerOpenedCount = 0
            val smsTools = SmsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = null, // defensive test: missing gate must never bypass approval
                hasSendSmsPermOverride = { true }, // even when SEND_SMS is granted
                resolvePhoneOverride = { "5559876543" },
                directSendExecutor = { _, _ -> directSentCount++ },
                composerLauncher = { _, _ -> composerOpenedCount++ }
            )

            val res = smsTools.sendTextMessage("Bob", "See you at 7")
            assertEquals("Without approval gate, direct SmsManager send must NEVER run", 0, directSentCount)
            assertEquals("Without approval gate, SMS composer must NEVER launch unapproved", 0, composerOpenedCount)
            assertTrue(res.startsWith("Approval gate unavailable:"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun overlaySanitizeReplyStripsClarifyLeaksAndExtractsSingleChipQuestion() {
        val raw = "Let's check that breaker first.\n" +
            "CLARIFY: breaker | Is it a 15A or 20A breaker? | Determines wire gauge | 15A, 20A | choice\n" +
            "CLARIFY: second | Ignored second question? | Extra | A, B | choice"
        val clean = OverlayAgentController.sanitizeReply(raw, "my outlet tripped", fromClarifyChip = false)
        assertTrue(clean.hadClarifyMarkers)
        assertFalse("Must never leak CLARIFY: into overlay UI or TTS", clean.text.contains("CLARIFY:", ignoreCase = true))
        assertNotNull(clean.clarifyQuestion)
        assertEquals("breaker", clean.clarifyQuestion!!.id)

        val suppressed = OverlayAgentController.sanitizeReply(raw, "20A", fromClarifyChip = true)
        assertNull("Follow-up after chip tap must suppress chained chip prompt", suppressed.clarifyQuestion)
        assertFalse(suppressed.text.contains("CLARIFY:", ignoreCase = true))
    }

    @Test
    fun assistantErrorMapperHidesRawNativeErrorsAndPreservesPlainGuidance() {
        val nativeErr = RuntimeException("com.google.ai.edge.litertlm.LiteRtException: FAILED_PRECONDITION in nativeSendMessageAsync")
        val safe = AssistantErrorMapper.toUserSafeMessage(nativeErr)
        assertFalse(safe.contains("nativeSendMessageAsync"))
        assertFalse(safe.contains("FAILED_PRECONDITION"))
        assertFalse(safe.contains("LiteRt"))

        val oomErr = OutOfMemoryError("java.lang.OutOfMemoryError: heap exhausted")
        assertTrue(AssistantErrorMapper.toUserSafeMessage(oomErr).contains("low on memory", ignoreCase = true))

        val clean = AssistantErrorMapper.sanitizeMessage("Please try again in a second.")
        assertEquals("Please try again in a second.", clean)
    }

    @Test
    fun engineLifecycleStatusAndPreloadGuardsWork() = runBlocking {
        val (ctx, dir, prefs) = tempContext()
        try {
            LlmEngineManager.resetGuardForTest()
            assertEquals(LlmEngineManager.EngineLifecycleState.UNLOADED, LlmEngineManager.engineStatus.value.state)

            LlmEngineManager.isUnloadedForImageGen = true
            val skippedImg = LlmEngineManager.preloadIfEligible(ctx) {
                throw AssertionError("Must not load when unloaded for image gen")
            }
            assertFalse(skippedImg)
            assertEquals(LlmEngineManager.EngineLifecycleState.UNLOADED, LlmEngineManager.engineStatus.value.state)

            LlmEngineManager.isUnloadedForImageGen = false
            prefs.data[LlmEngineManager.KEY_UNLOADED_AFTER_CRASH] = true
            val skippedCrash = LlmEngineManager.preloadIfEligible(ctx) {
                throw AssertionError("Must not load when auto-load is suppressed after crash")
            }
            assertFalse(skippedCrash)
            assertEquals(LlmEngineManager.EngineLifecycleState.ERROR, LlmEngineManager.engineStatus.value.state)
            assertTrue(LlmEngineManager.engineStatus.value.message.contains("Model Manager"))

            prefs.data[LlmEngineManager.KEY_UNLOADED_AFTER_CRASH] = false
            val failed = LlmEngineManager.preloadIfEligible(ctx) {
                throw IllegalStateException("FAILED_PRECONDITION in nativeSendMessageAsync")
            }
            assertFalse(failed)
            val errStatus = LlmEngineManager.engineStatus.value
            assertEquals(LlmEngineManager.EngineLifecycleState.ERROR, errStatus.state)
            assertFalse("ERROR status must never leak raw native error", errStatus.message.contains("nativeSendMessageAsync"))
        } finally {
            LlmEngineManager.resetGuardForTest()
            dir.deleteRecursively()
        }
    }

    @Test
    fun estimatorAgentToolsBoundary_onlyBriefStartAndReviewOpen() {
        val (ctx, dir, _) = tempContext()
        try {
            var lastAction = ""
            var lastExtras: Map<String, String> = emptyMap()
            val tools = EstimatorAgentTools(
                context = ctx,
                findProjectId = { q -> if (q.contains("deck", ignoreCase = true)) "proj_42" to "Back Porch Deck" else null },
                launchMainActivity = { action, extras ->
                    lastAction = action
                    lastExtras = extras
                }
            )

            // Verify strict @Tool surface: only startEstimatorBrief and openEstimateReview
            val toolMethods = EstimatorAgentTools::class.java.declaredMethods
                .filter { it.isAnnotationPresent(com.google.ai.edge.litertlm.Tool::class.java) }
                .map { it.name }
                .toSet()
            assertEquals(setOf("startEstimatorBrief", "openEstimateReview"), toolMethods)

            val briefRes = tools.startEstimatorBrief("Shop Addition", "Frame 20x24 garage walls")
            assertEquals(EstimatorAgentTools.ACTION_ESTIMATOR_NEW_BRIEF, lastAction)
            assertEquals("Shop Addition: Frame 20x24 garage walls", lastExtras[EstimatorAgentTools.EXTRA_ESTIMATOR_BRIEF])
            assertTrue(briefRes.contains("Nothing is approved or sent"))

            val reviewRes = tools.openEstimateReview("deck")
            assertEquals(EstimatorAgentTools.ACTION_ESTIMATOR_OPEN_REVIEW, lastAction)
            assertEquals("proj_42", lastExtras[EstimatorAgentTools.EXTRA_PROJECT_ID])
            assertTrue(reviewRes.contains("Back Porch Deck"))
            assertTrue(reviewRes.contains("Nothing has been approved or sent"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun overlayExposesSingleSearchToolAndForceRoutesExplicitWebsearch() {
        val (ctx, dir, _) = tempContext()
        try {
            val full = generalProfile(phoneEnabled = true, contactsEnabled = true, searchEnabled = true)
            val router = com.dmgallery.campfire.search.UnifiedSearchRouter(
                kbProvider = object : com.dmgallery.campfire.search.SearchProvider {
                    override val sourceName = "KB"
                    override val timeoutMs = 1000L
                    override fun search(query: String, excludeNoteIds: Set<String>) =
                        com.dmgallery.campfire.search.ProviderOutcome.Empty("KB")
                },
                webProvider = object : com.dmgallery.campfire.search.SearchProvider {
                    override val sourceName = "Web"
                    override val timeoutMs = 1000L
                    override fun search(query: String, excludeNoteIds: Set<String>) =
                        com.dmgallery.campfire.search.ProviderOutcome.Hits(
                            "Web",
                            listOf(
                                com.dmgallery.campfire.search.SearchCandidate(
                                    com.dmgallery.campfire.search.SearchSourceKind.WEB,
                                    "[Web: ford.com]",
                                    "Maverick Towing",
                                    "2024 Ford Maverick towing capacity is 4,000 lbs with 4K Tow Package.",
                                    url = "https://www.ford.com/maverick"
                                )
                            ),
                            "page"
                        )
                },
                kiwixProvider = object : com.dmgallery.campfire.search.SearchProvider {
                    override val sourceName = "Kiwix"
                    override val timeoutMs = 1000L
                    override fun search(query: String, excludeNoteIds: Set<String>) =
                        com.dmgallery.campfire.search.ProviderOutcome.Empty("Kiwix")
                },
                ircProvider = object : com.dmgallery.campfire.search.SearchProvider {
                    override val sourceName = "IRC"
                    override val timeoutMs = 1000L
                    override fun search(query: String, excludeNoteIds: Set<String>) =
                        com.dmgallery.campfire.search.ProviderOutcome.Empty("IRC")
                },
                wifiChecker = object : com.dmgallery.campfire.search.WifiConnectivityChecker {
                    override fun isWifiConnected() = true
                },
                zimGate = java.util.concurrent.locks.ReentrantLock()
            )

            // 1. Implicit factual question exposes single search(query) tool on overlay
            val implicitPlan = OverlayAgentController.planTurn("what is the boiling point of antifreeze?", full)
            assertTrue(GatedTool.SEARCH in implicitPlan.gatedTools)
            val toolSets = OverlayAgentController.buildToolSets(
                context = ctx,
                plan = implicitPlan,
                actionGate = PhoneActionGate(ctx),
                searchRouter = router
            )
            val toolNames = toolSets.flatMap { ts ->
                ts.javaClass.declaredMethods
                    .filter { it.isAnnotationPresent(com.google.ai.edge.litertlm.Tool::class.java) }
                    .map { it.name }
            }
            assertEquals(listOf("search"), toolNames)

            // 2. Explicit "do a websearch" force-routes pre-turn, KEEPS SEARCH attached (Item 2),
            //    and caches pre-fetched results so any model call to search() never re-runs the router.
            val explicitPlan = OverlayAgentController.planTurn(
                userMessage = "do a websearch for 2024 Ford Maverick towing capacity",
                profile = full,
                searchRouter = router
            )
            assertTrue(explicitPlan.searchForceRouted)
            assertTrue("Force-routed overlay turn MUST keep SEARCH attached so tool list is truthful", GatedTool.SEARCH in explicitPlan.gatedTools)
            assertNotNull("Force-routed overlay plan must carry preFetchedSearchResult", explicitPlan.preFetchedSearchResult)
            assertTrue(explicitPlan.preTurnReferenceBlock.contains("[Web: ford.com]"))
            assertTrue(explicitPlan.routingStatusLine.contains("Web: 1 page"))

            val pillCountAfterForceRoute = java.util.concurrent.atomic.AtomicInteger(0)
            val forceRoutedTools = OverlayAgentController.buildToolSets(
                context = ctx,
                plan = explicitPlan,
                actionGate = PhoneActionGate(ctx),
                searchRouter = router,
                onSources = { pillCountAfterForceRoute.incrementAndGet() }
            )
            val searchTool = forceRoutedTools.filterIsInstance<com.dmgallery.campfire.search.SearchTool>().single()
            val cachedBlock = searchTool.search("2024 Ford Maverick towing capacity")
            assertEquals("Cached guard must return exact pre-fetched fenced block", explicitPlan.preTurnReferenceBlock, cachedBlock)
            assertEquals("Cached guard must NOT emit a second pill", 0, pillCountAfterForceRoute.get())
        } finally {
            dir.deleteRecursively()
        }
    }
}
