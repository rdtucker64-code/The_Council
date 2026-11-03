package com.dmgallery.campfire

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DownloadStatus {
    NOT_INSTALLED,
    QUEUED,
    DOWNLOADING,
    EXTRACTING,
    RETRYING,
    PAUSED,
    FAILED,
    INSTALLED
}

data class DownloadItemState(
    val status: DownloadStatus = DownloadStatus.NOT_INSTALLED,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val message: String = ""
)

object DownloadState {
    private val _states = MutableStateFlow<Map<String, DownloadItemState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadItemState>> = _states.asStateFlow()

    fun update(id: String, state: DownloadItemState) {
        val current = _states.value.toMutableMap()
        current[id] = state
        _states.value = current
    }

    fun get(id: String): DownloadItemState {
        return _states.value[id] ?: DownloadItemState()
    }
}
