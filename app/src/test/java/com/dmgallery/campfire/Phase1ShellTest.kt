package com.dmgallery.campfire

import com.dmgallery.campfire.keyboard.PreferredSttModel
import com.dmgallery.campfire.keyboard.WhisperModelRegistry
import com.dmgallery.campfire.ui.shell.HomeGreetingFormatter
import com.dmgallery.campfire.ui.shell.PermissionsStatusHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Phase1ShellTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun assistantPromptEnforcesConciseFormattingWhenNoTokenCapGuidanceInjected() {
        val assembled = AssistantPromptAssembler.assemble(
            todayStr = "Tuesday, December 29, 2026",
            gatedTools = emptySet(),
            includeClarifyHint = true,
            responseBudgetTokens = 0,
            budgetMode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT
        )
        assertTrue(
            "Assistant prompt must retain concise personality framing",
            assembled.contains("Short answers for short questions.")
        )
        assertTrue(
            "Assistant prompt must include concise/formatted reply guidance when responseBudgetTokens=0",
            assembled.contains(AssistantPromptAssembler.CONCISE_FORMATTING_NOTE)
        )
        assertFalse(
            "Assistant prompt must not inject comprehensive 4096-token verbosity guidance",
            assembled.contains("Response length budget: comprehensive")
        )
    }

    @Test
    fun assistantMaxBudgetsWithAlwaysOnThinkingNeverStarveVisibleReply() {
        val resolved = ResponseBudgetPolicy.resolve(
            requestedResponseTokens = ResponseBudgetPolicy.ASSISTANT_MAX_RESPONSE_TOKENS,
            requestedContextWindow = 8192,
            loadedEngineContextWindow = 8192,
            thinkingEnabled = true,
            systemPromptTokens = 450,
            historyTokens = 600,
            incomingTurnTokens = 150,
            mode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT
        )

        assertTrue("Thinking must stay enabled", resolved.thinkingEnabled)
        assertEquals(4096, resolved.reservedResponseTokens)
        assertEquals(2048, resolved.thinkingTokenBudget)
        assertEquals(6144, resolved.liteRtMaxOutputToken)
    }

    @Test
    fun whisperRegistryHonorsTinyOrBasePreferenceAndFallsBackCleanly() {
        val baseDir = tempFolder.newFolder("app_files")
        val sttDir = File(baseDir, WhisperModelRegistry.RELATIVE_STT_DIR).apply { mkdirs() }
        val tinyFile = File(sttDir, PreferredSttModel.TINY.fileName).apply {
            writeBytes(ByteArray(20_000) { 1 })
        }
        val baseFile = File(sttDir, PreferredSttModel.BASE.fileName).apply {
            writeBytes(ByteArray(20_000) { 2 })
        }

        val pickedTiny = WhisperModelRegistry.resolveInstalledModelFileInDirs(
            baseDirs = listOf(baseDir),
            preferred = PreferredSttModel.TINY
        )
        assertEquals(tinyFile.name, pickedTiny?.name)

        val pickedBase = WhisperModelRegistry.resolveInstalledModelFileInDirs(
            baseDirs = listOf(baseDir),
            preferred = PreferredSttModel.BASE
        )
        assertEquals(baseFile.name, pickedBase?.name)

        // Delete Base -> preferring Base must fall back to installed Tiny
        assertTrue(baseFile.delete())
        val fallbackTiny = WhisperModelRegistry.resolveInstalledModelFileInDirs(
            baseDirs = listOf(baseDir),
            preferred = PreferredSttModel.BASE
        )
        assertEquals(tinyFile.name, fallbackTiny?.name)

        // Delete Tiny too -> null
        assertTrue(tinyFile.delete())
        assertNull(
            WhisperModelRegistry.resolveInstalledModelFileInDirs(
                baseDirs = listOf(baseDir),
                preferred = PreferredSttModel.TINY
            )
        )

        assertEquals(PreferredSttModel.TINY, PreferredSttModel.fromId(null))
        assertEquals(PreferredSttModel.TINY, PreferredSttModel.fromId("unknown"))
        assertEquals(PreferredSttModel.BASE, PreferredSttModel.fromId("whisper_base"))
    }

    @Test
    fun permissionsStatusHelperMatchesAssistantAndKeyboardComponentIds() {
        val pkg = "com.dmgallery.campfire"
        assertTrue(
            PermissionsStatusHelper.isPackageSelectedInComponentSetting(
                "$pkg/.assistant.CampfireVoiceInteractionService",
                pkg
            )
        )
        assertTrue(
            PermissionsStatusHelper.isPackageSelectedInComponentSetting(pkg, pkg)
        )
        assertFalse(
            PermissionsStatusHelper.isPackageSelectedInComponentSetting(
                "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService",
                pkg
            )
        )
        assertFalse(PermissionsStatusHelper.isPackageSelectedInComponentSetting(null, pkg))
        assertFalse(PermissionsStatusHelper.isPackageSelectedInComponentSetting("", pkg))

        assertTrue(
            PermissionsStatusHelper.isKeyboardEnabledInIds(
                listOf(
                    "com.samsung.android.honeyboard/.service.HoneyBoardService",
                    "$pkg/.keyboard.DictationKeyboardService"
                ),
                pkg
            )
        )
        assertFalse(
            PermissionsStatusHelper.isKeyboardEnabledInIds(
                listOf("com.samsung.android.honeyboard/.service.HoneyBoardService"),
                pkg
            )
        )
    }

    @Test
    fun homeGreetingFormatterCoversAllTimeWindowsAndBlankName() {
        assertEquals("Good morning, Ryan", HomeGreetingFormatter.greetingForHour(8, "Ryan"))
        assertEquals("Good afternoon, Ryan", HomeGreetingFormatter.greetingForHour(14, " Ryan "))
        assertEquals("Good evening, Ryan", HomeGreetingFormatter.greetingForHour(19, "Ryan"))
        assertEquals("Late session, Ryan", HomeGreetingFormatter.greetingForHour(1, "Ryan"))
        assertEquals("Good morning", HomeGreetingFormatter.greetingForHour(9, ""))
    }
}
