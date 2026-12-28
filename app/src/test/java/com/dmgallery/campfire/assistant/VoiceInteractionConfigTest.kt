package com.dmgallery.campfire.assistant

import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class VoiceInteractionConfigTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val appPackage = "com.dmgallery.campfire"

    private fun resolveAppFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app", relativePath)
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    private fun parseXml(file: File): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    @Test
    fun voiceInteractionServiceXmlDeclaresRequiredFullyQualifiedServicesAndFlags() {
        val root = parseXml(resolveAppFile("src/main/res/xml/voice_interaction_service.xml"))
        assertEquals("voice-interaction-service", root.tagName)

        val sessionService = root.getAttributeNS(androidNs, "sessionService")
        val recognitionService = root.getAttributeNS(androidNs, "recognitionService")
        val supportsAssist = root.getAttributeNS(androidNs, "supportsAssist")
        val supportsKeyguard = root.getAttributeNS(androidNs, "supportsLaunchVoiceAssistFromKeyguard")

        assertEquals(
            "com.dmgallery.campfire.assistant.CampfireVoiceInteractionSessionService",
            sessionService
        )
        assertFalse("sessionService must be fully qualified, not relative", sessionService.startsWith("."))
        assertTrue(
            VoiceInteractionSessionService::class.java.isAssignableFrom(Class.forName(sessionService))
        )

        assertEquals(
            "com.dmgallery.campfire.assistant.CampfireRecognitionService",
            recognitionService
        )
        assertFalse(
            "recognitionService must be fully qualified, not relative",
            recognitionService.startsWith(".")
        )
        assertTrue(
            RecognitionService::class.java.isAssignableFrom(Class.forName(recognitionService))
        )

        assertEquals("true", supportsAssist)
        assertEquals("false", supportsKeyguard)
    }

    @Test
    fun recognitionServiceXmlDisablesDefaultSystemSpeechSelection() {
        val root = parseXml(resolveAppFile("src/main/res/xml/recognition_service.xml"))
        assertEquals("recognition-service", root.tagName)
        assertEquals("false", root.getAttributeNS(androidNs, "selectableAsDefault"))
    }

    @Test
    fun androidManifestDeclaresVoiceInteractionSessionAndRecognitionServices() {
        val manifest = parseXml(resolveAppFile("src/main/AndroidManifest.xml"))
        val services = manifest.getElementsByTagName("service")
        val serviceMap = mutableMapOf<String, Element>()
        for (i in 0 until services.length) {
            val el = services.item(i) as Element
            val rawName = el.getAttributeNS(androidNs, "name")
            val fqcn = if (rawName.startsWith(".")) "$appPackage$rawName" else rawName
            serviceMap[fqcn] = el
        }

        val vis = serviceMap["com.dmgallery.campfire.assistant.CampfireVoiceInteractionService"]
        assertNotNull("CampfireVoiceInteractionService must be declared", vis)
        assertEquals("android.permission.BIND_VOICE_INTERACTION", vis!!.getAttributeNS(androidNs, "permission"))
        assertEquals("true", vis.getAttributeNS(androidNs, "exported"))
        assertTrue(hasIntentAction(vis, "android.service.voice.VoiceInteractionService"))
        assertEquals("@xml/voice_interaction_service", getMetaDataResource(vis, "android.voice_interaction"))
        assertTrue(
            VoiceInteractionService::class.java.isAssignableFrom(
                Class.forName("com.dmgallery.campfire.assistant.CampfireVoiceInteractionService")
            )
        )

        val session = serviceMap["com.dmgallery.campfire.assistant.CampfireVoiceInteractionSessionService"]
        assertNotNull("CampfireVoiceInteractionSessionService must be declared", session)
        assertEquals("android.permission.BIND_VOICE_INTERACTION", session!!.getAttributeNS(androidNs, "permission"))
        assertEquals("true", session.getAttributeNS(androidNs, "exported"))

        val recognition = serviceMap["com.dmgallery.campfire.assistant.CampfireRecognitionService"]
        assertNotNull("CampfireRecognitionService must be declared", recognition)
        assertEquals("true", recognition!!.getAttributeNS(androidNs, "exported"))
        assertTrue(hasIntentAction(recognition, "android.speech.RecognitionService"))
        assertEquals("@xml/recognition_service", getMetaDataResource(recognition, "android.speech"))
    }

    @Test
    fun recognitionServiceStubReportsClientErrorAndHandlesLifecycleNoOps() {
        assertEquals(SpeechRecognizer.ERROR_CLIENT, CampfireRecognitionService.ERROR_CODE)

        val service = CampfireRecognitionService()
        var reportedError: Int? = null
        service.handleStartListening { reportedError = it }
        assertEquals(SpeechRecognizer.ERROR_CLIENT, reportedError)

        val startMethod = CampfireRecognitionService::class.java.getDeclaredMethod(
            "onStartListening",
            android.content.Intent::class.java,
            RecognitionService.Callback::class.java
        ).apply { isAccessible = true }
        val cancelMethod = CampfireRecognitionService::class.java.getDeclaredMethod(
            "onCancel",
            RecognitionService.Callback::class.java
        ).apply { isAccessible = true }
        val stopMethod = CampfireRecognitionService::class.java.getDeclaredMethod(
            "onStopListening",
            RecognitionService.Callback::class.java
        ).apply { isAccessible = true }

        startMethod.invoke(service, null, null)
        cancelMethod.invoke(service, null)
        stopMethod.invoke(service, null)
    }

    private fun hasIntentAction(serviceEl: Element, expectedAction: String): Boolean {
        val actions = serviceEl.getElementsByTagName("action")
        for (i in 0 until actions.length) {
            val action = actions.item(i) as Element
            if (action.getAttributeNS(androidNs, "name") == expectedAction) return true
        }
        return false
    }

    private fun getMetaDataResource(serviceEl: Element, metaName: String): String? {
        val metas = serviceEl.getElementsByTagName("meta-data")
        for (i in 0 until metas.length) {
            val meta = metas.item(i) as Element
            if (meta.getAttributeNS(androidNs, "name") == metaName) {
                return meta.getAttributeNS(androidNs, "resource")
            }
        }
        return null
    }
}
