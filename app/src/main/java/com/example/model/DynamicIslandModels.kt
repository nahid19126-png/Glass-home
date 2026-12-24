package com.example.model

import android.graphics.Bitmap
import androidx.annotation.ColorInt

data class DynamicIslandConfig(
    val enabled: Boolean = true,
    val offsetXDp: Int = 0,
    val offsetYDp: Int = 0,
    val triggerMusic: Boolean = true,
    val triggerConnectivity: Boolean = true,
    val triggerTorchDnd: Boolean = true,
    val triggerBattery: Boolean = true,
    val triggerLiveActivities: Boolean = true,
    val tapToExpand: Boolean = true,
    val showIdleCutoutPill: Boolean = true
)

enum class DynamicIslandDisplayMode {
    HIDDEN,
    DORMANT,
    COMPACT,
    EXPANDED
}

enum class DynamicIslandAlertKind(val defaultPriority: Int) {
    LOW_BATTERY(98),
    CHARGING(88),
    BLUETOOTH_AUDIO(92),
    DND_FOCUS(86),
    FLASHLIGHT(85),
    WIFI(82),
    HOTSPOT(82),
    AIRPLANE(84),
    BATTERY_SAVER(83),
    SLEEP_TIMER(80)
}

sealed class DynamicIslandEvent {
    abstract val id: String
    abstract val priority: Int
    abstract val isTransient: Boolean
    abstract val createdAtMs: Long

    data class SystemAlert(
        override val id: String,
        val kind: DynamicIslandAlertKind,
        val title: String,
        val badgeText: String,
        val progressFraction: Float? = null,
        @ColorInt val accentColor: Int,
        val isActive: Boolean = true,
        val isLowBattery: Boolean = false,
        val batteryPercent: Int? = null,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : DynamicIslandEvent() {
        override val priority: Int = kind.defaultPriority
        override val isTransient: Boolean = true
    }

    data class Music(
        override val id: String = ID_MUSIC,
        val title: String,
        val artist: String,
        val sourcePackage: String? = null,
        val sourceLabel: String = "Music",
        val elapsedSeconds: Int = 0,
        val durationSeconds: Int = 215,
        val isPlaying: Boolean = true,
        @ColorInt val accentColor: Int = 0xFF22C55E.toInt(),
        val albumArt: Bitmap? = null,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : DynamicIslandEvent() {
        override val priority: Int = 55
        override val isTransient: Boolean = false
    }

    data class Timer(
        override val id: String = ID_TIMER,
        val title: String,
        val totalSeconds: Int,
        val remainingSeconds: Int,
        val isPaused: Boolean = false,
        @ColorInt val accentColor: Int = 0xFFF97316.toInt(),
        val targetPackage: String? = null,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : DynamicIslandEvent() {
        override val priority: Int = 72
        override val isTransient: Boolean = false

        val progressFraction: Float
            get() = if (totalSeconds <= 0) 0f
            else (remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
    }

    data class Recording(
        override val id: String,
        val isVideoMode: Boolean,
        val title: String,
        val elapsedSeconds: Int = 0,
        val isPaused: Boolean = false,
        val isMicMuted: Boolean = false,
        val isCameraOn: Boolean = true,
        val zoomLabel: String = "1×",
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : DynamicIslandEvent() {
        override val priority: Int = 78
        override val isTransient: Boolean = false
    }

    companion object {
        const val ID_MUSIC = "island_music"
        const val ID_TIMER = "island_timer"
        const val ID_VIDEO_REC = "island_video_rec"
        const val ID_VOICE_REC = "island_voice_rec"
    }
}

/**
 * Deterministic priority queue & concurrent multi-event switcher for the Dynamic Island.
 * Keeps persistent live activities (Music, Timer, Recording) alongside transient System Alerts,
 * allowing smooth horizontal swipe / badge cycling without event loss.
 */
class DynamicIslandQueueManager(
    private val transientTtlMs: Long = DEFAULT_TRANSIENT_TTL_MS
) {
    private val events = mutableListOf<DynamicIslandEvent>()
    private var selectedEventId: String? = null

    fun upsertEvent(event: DynamicIslandEvent, makeCurrent: Boolean = true) {
        val existingIdx = events.indexOfFirst { it.id == event.id }
        if (existingIdx >= 0) {
            events[existingIdx] = event
        } else {
            events.add(event)
        }
        sortEvents()
        if (makeCurrent || selectedEventId == null) {
            selectedEventId = event.id
        }
    }

    fun removeEvent(id: String): Boolean {
        val removed = events.removeAll { it.id == id }
        if (removed && selectedEventId == id) {
            selectedEventId = events.firstOrNull()?.id
        }
        return removed
    }

    fun clearAll() {
        events.clear()
        selectedEventId = null
    }

    fun clearTransient() {
        val hadTransient = events.any { it.isTransient }
        if (!hadTransient) return
        events.removeAll { it.isTransient }
        if (selectedEventId != null && events.none { it.id == selectedEventId }) {
            selectedEventId = events.firstOrNull()?.id
        }
    }

    fun expireTransientAlerts(nowMs: Long = System.currentTimeMillis()): Boolean {
        val expiredIds = events
            .filter { it.isTransient && (nowMs - it.createdAtMs) >= transientTtlMs }
            .map { it.id }
            .toSet()
        if (expiredIds.isEmpty()) return false
        events.removeAll { it.id in expiredIds }
        if (selectedEventId in expiredIds || events.none { it.id == selectedEventId }) {
            selectedEventId = events.firstOrNull()?.id
        }
        return true
    }

    fun cycleNext(): DynamicIslandEvent? {
        if (events.size <= 1) return activeEvent()
        val idx = currentIndex()
        val nextIdx = (idx + 1) % events.size
        selectedEventId = events[nextIdx].id
        return events[nextIdx]
    }

    fun cyclePrev(): DynamicIslandEvent? {
        if (events.size <= 1) return activeEvent()
        val idx = currentIndex()
        val prevIdx = if (idx <= 0) events.lastIndex else idx - 1
        selectedEventId = events[prevIdx].id
        return events[prevIdx]
    }

    fun selectById(id: String): DynamicIslandEvent? {
        val found = events.firstOrNull { it.id == id } ?: return activeEvent()
        selectedEventId = found.id
        return found
    }

    fun activeEvent(): DynamicIslandEvent? {
        val current = events.firstOrNull { it.id == selectedEventId }
        if (current != null) return current
        val top = events.firstOrNull()
        selectedEventId = top?.id
        return top
    }

    fun allEvents(): List<DynamicIslandEvent> = events.toList()

    fun eventCount(): Int = events.size

    fun currentIndex(): Int {
        val idx = events.indexOfFirst { it.id == selectedEventId }
        return if (idx >= 0) idx else 0
    }

    fun tickOneSecond(nowMs: Long = System.currentTimeMillis()): TickResult {
        var timerFinishedTitle: String? = null
        var changed = false
        val iterator = events.listIterator()
        while (iterator.hasNext()) {
            when (val ev = iterator.next()) {
                is DynamicIslandEvent.Timer -> {
                    if (!ev.isPaused) {
                        val nextRem = (ev.remainingSeconds - 1).coerceAtLeast(0)
                        changed = true
                        if (nextRem == 0) {
                            timerFinishedTitle = ev.title
                            iterator.remove()
                        } else {
                            iterator.set(ev.copy(remainingSeconds = nextRem))
                        }
                    }
                }
                is DynamicIslandEvent.Recording -> {
                    if (!ev.isPaused) {
                        iterator.set(ev.copy(elapsedSeconds = ev.elapsedSeconds + 1))
                        changed = true
                    }
                }
                is DynamicIslandEvent.Music -> {
                    if (ev.isPlaying) {
                        val nextSec = if (ev.durationSeconds > 0 && ev.elapsedSeconds >= ev.durationSeconds) {
                            0
                        } else {
                            ev.elapsedSeconds + 1
                        }
                        iterator.set(ev.copy(elapsedSeconds = nextSec))
                        changed = true
                    }
                }
                is DynamicIslandEvent.SystemAlert -> Unit
            }
        }
        if (expireTransientAlerts(nowMs)) {
            changed = true
        }
        if (selectedEventId != null && events.none { it.id == selectedEventId }) {
            selectedEventId = events.firstOrNull()?.id
            changed = true
        }
        return TickResult(changed = changed, finishedTimerTitle = timerFinishedTitle)
    }

    data class TickResult(
        val changed: Boolean,
        val finishedTimerTitle: String?
    )

    private fun sortEvents() {
        events.sortWith(
            compareByDescending<DynamicIslandEvent> { it.priority }
                .thenByDescending { it.createdAtMs }
        )
    }

    companion object {
        const val DEFAULT_TRANSIENT_TTL_MS = 3_200L
    }
}
