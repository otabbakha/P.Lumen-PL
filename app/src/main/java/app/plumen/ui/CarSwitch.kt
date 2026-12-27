package app.plumen.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Changing the car while a fetch runs. */
class CarSwitch(private val refreshing: StateFlow<Boolean>) {
    private val open = MutableStateFlow(0)
    val running: Flow<Boolean> = open.map { it > 0 }

    /** Does [change] and returns when no fetch is running any more: one that starts now is not skipped, and is for the new car. */
    suspend fun run(change: suspend () -> Unit) {
        open.update { it + 1 }
        try {
            change()
            refreshing.first { !it }
        } finally { open.update { it - 1 } }
    }
}
