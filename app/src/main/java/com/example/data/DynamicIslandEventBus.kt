package com.example.data

import com.example.model.DynamicIslandAlertKind
import com.example.model.DynamicIslandEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Lightweight event bus connecting Launcher subsystems (Control Panel toggles, Mini Music Player,
 * Mini Camera, Lock Screen shortcuts, and Launcher Settings) to the live Dynamic Island overlay.
 */
object DynamicIslandEventBus {

    sealed class Command {
        data class PostEvent(val event: DynamicIslandEvent, val makeCurrent: Boolean = true) : Command()
        data class RemoveEvent(val id: String) : Command()
        data class StartSampleTimer(val title: String, val durationSeconds: Int) : Command()
        data class StartRecording(val isVideoMode: Boolean, val title: String) : Command()
        data class PostSystemToggle(
            val kind: DynamicIslandAlertKind,
            val title: String,
            val badgeText: String,
            val isActive: Boolean,
            val accentColor: Int,
            val progressFraction: Float? = null,
            val batteryPercent: Int? = null
        ) : Command()
    }

    private val _commands = Channel<Command>(
        capacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val commands: Flow<Command> = _commands.receiveAsFlow()

    fun emit(command: Command) {
        _commands.trySend(command)
    }
}
