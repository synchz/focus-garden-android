package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveStatusTest {
    @Test
    fun runningAndPausedAnnounceTheSessionLine() {
        assertEquals(LiveStatus.SESSION, liveStatusOf(FocusUiState(status = FocusStatus.RUNNING, sessionId = 1L)))
        assertEquals(LiveStatus.SESSION, liveStatusOf(FocusUiState(status = FocusStatus.PAUSED, sessionId = 1L)))
    }

    @Test
    fun completionAndNoticesAreAnnounced() {
        assertEquals(LiveStatus.COMPLETED, liveStatusOf(FocusUiState(status = FocusStatus.COMPLETED)))
        assertEquals(LiveStatus.INTERRUPTED, liveStatusOf(FocusUiState(interruptedSessionId = 3L)))
    }

    @Test
    fun errorsComeFirstAndOnlyOneLineIsChosen() {
        assertEquals(LiveStatus.LOAD_ERROR, liveStatusOf(FocusUiState(status = FocusStatus.ERROR, operationError = FocusOperation.START)))
        assertEquals(
            LiveStatus.OPERATION_ERROR,
            liveStatusOf(FocusUiState(status = FocusStatus.RUNNING, sessionId = 1L, operationError = FocusOperation.PAUSE, interruptedSessionId = 3L)),
        )
    }

    @Test
    fun idleAndLoadingAnnounceNothing() {
        assertEquals(LiveStatus.NONE, liveStatusOf(FocusUiState()))
        assertEquals(LiveStatus.NONE, liveStatusOf(FocusUiState(status = FocusStatus.LOADING)))
    }
}
