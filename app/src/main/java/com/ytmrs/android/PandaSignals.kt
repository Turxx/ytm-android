package com.ytmrs.android

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Player events the panda listens to. */
sealed interface PandaSignal {
    /** A song ended on its own. [queueEnded] is true when the queue finished. */
    data class SongEnded(val queueEnded: Boolean) : PandaSignal
}

object PandaSignals {
    private val _events = MutableSharedFlow<PandaSignal>(extraBufferCapacity = 8)
    val events: SharedFlow<PandaSignal> = _events

    fun songEnded(queueEnded: Boolean) {
        _events.tryEmit(PandaSignal.SongEnded(queueEnded))
    }
}
