package com.dmgallery.campfire.keyboard

import android.Manifest
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.dmgallery.campfire.ui.theme.CampfireTheme

class DictationKeyboardService : InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val vmStore = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = vmStore
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private lateinit var pipeline: DictationPipeline
    private lateinit var audioCapture: AudioCapture
    private lateinit var transcriber: WhisperTranscriber
    private lateinit var cleaner: LiteRtCleaner

    private var inDictationMode by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        audioCapture = AudioCapture()
        transcriber = CampfireWhisperTranscriber(applicationContext)
        cleaner = CampfireLiteRtCleaner(applicationContext)
        pipeline = DictationPipeline(
            audioCapture = audioCapture,
            transcriber = transcriber,
            cleaner = cleaner,
            hasAudioPermission = {
                ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    override fun onCreateInputView(): View {
        val window = window?.window
        val decorView = window?.decorView
        if (decorView != null) {
            decorView.setViewTreeLifecycleOwner(this)
            decorView.setViewTreeViewModelStoreOwner(this)
            decorView.setViewTreeSavedStateRegistryOwner(this)
        }

        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                CampfireTheme {
                    val state by pipeline.state.collectAsState()
                    val amplitude by pipeline.amplitude.collectAsState()

                    if (inDictationMode) {
                        DictationScreen(
                            state = state,
                            amplitude = amplitude,
                            onStopClick = {
                                pipeline.stopAndProcess { committedText ->
                                    if (committedText.isNotBlank()) {
                                        currentInputConnection?.commitText(committedText, 1)
                                    }
                                    inDictationMode = false
                                }
                            },
                            onCancelClick = {
                                pipeline.cancel()
                                inDictationMode = false
                            },
                            onCommitRawClick = {
                                pipeline.commitRawIfAvailable { raw ->
                                    if (raw.isNotBlank()) {
                                        currentInputConnection?.commitText(raw, 1)
                                    }
                                    inDictationMode = false
                                }
                            }
                        )
                    } else {
                        KeyboardScreen(
                            onChar = { char ->
                                currentInputConnection?.commitText(char, 1)
                            },
                            onBackspace = {
                                val ic = currentInputConnection
                                if (ic != null) {
                                    val selected = ic.getSelectedText(0)
                                    if (!selected.isNullOrEmpty()) {
                                        ic.commitText("", 1)
                                    } else {
                                        ic.deleteSurroundingText(1, 0)
                                    }
                                }
                            },
                            onEnter = {
                                val ic = currentInputConnection
                                ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                                ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                            },
                            onSpaceTap = {
                                // Short tap = single space
                                currentInputConnection?.commitText(" ", 1)
                            },
                            onSpaceLongPress = {
                                // Long press (~400ms) = start dictation, NO space inserted
                                inDictationMode = true
                                pipeline.startListening { committedText ->
                                    if (committedText.isNotBlank()) {
                                        currentInputConnection?.commitText(committedText, 1)
                                    }
                                    inDictationMode = false
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (inDictationMode) {
            pipeline.cancel()
            inDictationMode = false
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    }

    override fun onDestroy() {
        super.onDestroy()
        pipeline.release()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        vmStore.clear()
    }
}
