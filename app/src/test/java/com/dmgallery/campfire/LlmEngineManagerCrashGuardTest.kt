package com.dmgallery.campfire

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LlmEngineManagerCrashGuardTest {

    private lateinit var prefs: FakeSharedPreferences
    private lateinit var context: Context

    @Before
    fun setUp() {
        LlmEngineManager.resetGuardForTest()
        prefs = FakeSharedPreferences()
        context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    @Test
    fun cleanStartup_doesNotSuppressAutoLoad() {
        prefs.edit().putString(LlmEngineManager.KEY_ACTIVE_MODEL, "gemma-4-E2B-it.litertlm").commit()

        val crashed = LlmEngineManager.checkAndHandlePreviousLoadCrash(context)

        assertNull(crashed)
        assertFalse(LlmEngineManager.isAutoLoadSuppressed(context))
        assertNull(LlmEngineManager.getLastCrashedModelName(context))
        assertEquals("gemma-4-E2B-it.litertlm", prefs.getString(LlmEngineManager.KEY_ACTIVE_MODEL, null))
    }

    @Test
    fun crashDuringModelLoad_unloadsModelAndSuppressesAutoLoad() {
        prefs.edit().putString(LlmEngineManager.KEY_ACTIVE_MODEL, "gemma-4-12b-it.litertlm").commit()

        // Simulate starting a load and the process dying (OOM/SIGKILL) before endModelLoadGuard runs
        LlmEngineManager.beginModelLoadGuard(context, "gemma-4-12b-it.litertlm")
        LlmEngineManager.resetGuardForTest() // simulates fresh process memory

        val crashed = LlmEngineManager.checkAndHandlePreviousLoadCrash(context)

        assertEquals("gemma-4-12b-it.litertlm", crashed)
        assertTrue(LlmEngineManager.isAutoLoadSuppressed(context))
        assertEquals("gemma-4-12b-it.litertlm", LlmEngineManager.getLastCrashedModelName(context))
        assertEquals("", prefs.getString(LlmEngineManager.KEY_ACTIVE_MODEL, null))
        assertNull(prefs.getString(LlmEngineManager.KEY_PENDING_MODEL_LOAD, null))
    }

    @Test
    fun completedModelLoad_clearsPendingSentinel() {
        LlmEngineManager.beginModelLoadGuard(context, "gemma-4-E2B-it.litertlm")
        assertEquals("gemma-4-E2B-it.litertlm", prefs.getString(LlmEngineManager.KEY_PENDING_MODEL_LOAD, null))

        LlmEngineManager.endModelLoadGuard(context)
        assertNull(prefs.getString(LlmEngineManager.KEY_PENDING_MODEL_LOAD, null))

        assertNull(LlmEngineManager.checkAndHandlePreviousLoadCrash(context))
        assertFalse(LlmEngineManager.isAutoLoadSuppressed(context))
    }

    @Test
    fun nestedGuards_keepSentinelUntilOuterGuardEnds() {
        LlmEngineManager.beginModelLoadGuard(context, "gemma-4-12b-it.litertlm")
        LlmEngineManager.beginModelLoadGuard(context, "gemma-4-12b-it.litertlm")

        // Inner guard finishes (e.g., Engine.initialize returned), outer still active (e.g., newConversation)
        LlmEngineManager.endModelLoadGuard(context)
        assertEquals("gemma-4-12b-it.litertlm", prefs.getString(LlmEngineManager.KEY_PENDING_MODEL_LOAD, null))

        // Simulate crash before outer guard finishes
        LlmEngineManager.resetGuardForTest()
        val crashed = LlmEngineManager.checkAndHandlePreviousLoadCrash(context)
        assertEquals("gemma-4-12b-it.litertlm", crashed)
        assertTrue(LlmEngineManager.isAutoLoadSuppressed(context))
    }

    @Test
    fun ensureEngine_refusesAutoLoadWhenSuppressedAfterCrash() = runBlocking {
        LlmEngineManager.beginModelLoadGuard(context, "gemma-4-12b-it.litertlm")
        LlmEngineManager.resetGuardForTest()
        LlmEngineManager.checkAndHandlePreviousLoadCrash(context)

        var threw = false
        try {
            LlmEngineManager.ensureEngine(context)
        } catch (e: IllegalStateException) {
            threw = true
            assertTrue(e.message.orEmpty().contains("crashed", ignoreCase = true))
        }
        assertTrue("ensureEngine should refuse auto-loading after a crash", threw)
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            if (key != null && data.containsKey(key)) data[key] as? String else defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (key != null && data.containsKey(key)) data[key] as? MutableSet<String> else defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = value }
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = values }
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = value }
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = value }
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = value }
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); pending[key] = value }
            }
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) { pending.remove(key); removals.add(key) }
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                data.putAll(pending)
                return true
            }
            override fun apply() { commit() }
        }
    }
}
