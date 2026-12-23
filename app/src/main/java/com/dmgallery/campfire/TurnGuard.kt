package com.dmgallery.campfire

import java.util.concurrent.atomic.AtomicBoolean

class TurnGuard {
    private val webSearchCalled = AtomicBoolean(false)
    private val webSearchInBatch = AtomicBoolean(false)
    private val batchModeFlag = AtomicBoolean(false)

    var isWebSearchTurn: Boolean
        get() = webSearchCalled.get()
        set(value) = webSearchCalled.set(value)

    var batchMode: Boolean
        get() = batchModeFlag.get()
        set(value) = batchModeFlag.set(value)

    fun recordWebSearch() {
        if (batchModeFlag.get()) {
            webSearchInBatch.set(true)
        } else {
            webSearchCalled.set(true)
        }
    }

    fun commitBatch() {
        if (webSearchInBatch.compareAndSet(true, false)) {
            webSearchCalled.set(true)
        }
    }

    fun reset() {
        webSearchCalled.set(false)
        webSearchInBatch.set(false)
        batchModeFlag.set(false)
    }
}
