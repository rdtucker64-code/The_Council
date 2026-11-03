package com.dmgallery.campfire

import java.util.concurrent.atomic.AtomicBoolean

class TurnGuard {
    private val webSearchCalled = AtomicBoolean(false)

    var isWebSearchTurn: Boolean
        get() = webSearchCalled.get()
        set(value) = webSearchCalled.set(value)

    fun reset() {
        webSearchCalled.set(false)
    }
}
