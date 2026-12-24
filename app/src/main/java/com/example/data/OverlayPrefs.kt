package com.example.data

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.service.MediaNotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

enum class OverlayElement(val key: String) {
    TITLE("TITLE"),
    ARTIST("ARTIST"),
    CONTROL("CONTROL"),
    TIME("TIME"),
    SEEK("SEEK");

    companion object {
        val DEFAULT_ORDER: List<OverlayElement> = listOf(TITLE, ARTIST, CONTROL, TIME, SEEK)

        fun parseOrder(raw: String?): List<OverlayElement> {
            if (raw.isNullOrBlank()) return DEFAULT_ORDER
            val result = mutableListOf<OverlayElement>()
            raw.split(",").forEach { token ->
                val el = entries.firstOrNull { it.key == token.trim() }
                if (el != null && el !in result) result.add(el)
            }
            entries.forEach { el ->
                if (el !in result) result.add(el)
            }
            return result
        }

        fun serializeOrder(order: List<OverlayElement>): String {
            return parseOrder(order.joinToString(",") { it.key }).joinToString(",") { it.key }
        }
    }
}

data class OverlaySettings(
    val opacity: Int = 80,          // 0..100 background opacity only
    val contentOpacity: Int = 100,  // 0..100 text, icons, seekbar, grip, dot opacity
    val titleSizeSp: Int = 13,      // 6..30 (shared with Artist)
    val artistSizeSp: Int = 13,     // 6..30
    val controlSizeDp: Int = 26,    // 12..60
    val timeSizeSp: Int = 10,       // 6..26
    val seekSizeDp: Int = 12,       // 4..32
    val widthDp: Int = 276,         // 50..460
    val heightDp: Int = 112,        // 0..280 (rendered overlay cannot shrink below visible elements)
    val cornerRadiusDp: Int = 6,    // 0..32
    val rowSpacingDp: Int = 4,      // 0..8 even vertical spacing between visible rows
    val posX: Int = Int.MIN_VALUE,  // px; MIN_VALUE = default position
    val posY: Int = Int.MIN_VALUE,
    val titleLines: Int = 2,        // 1 ("Title - Artist") or 2 (Title & Artist separate)
    val elementOrder: List<OverlayElement> = OverlayElement.DEFAULT_ORDER,
    val showTitle: Boolean = true,
    val showArtist: Boolean = true,
    val showControls: Boolean = true,
    val showTime: Boolean = true,
    val showSeekBar: Boolean = true,
    val isFixed: Boolean = false,   // Orange dot switch: locks drag/resize so seeking is effortless
    val autoStart: Boolean = false,
    val lockResize: Boolean = false,
) {
    fun moveElement(element: OverlayElement, direction: Int): OverlaySettings {
        val list = elementOrder.toMutableList()
        val idx = list.indexOf(element)
        if (idx < 0) return this
        val target = idx + direction
        if (target !in list.indices) return this
        val tmp = list[target]
        list[target] = list[idx]
        list[idx] = tmp
        return copy(elementOrder = list)
    }
}

data class OverlayPreset(
    val id: String,
    val name: String,
    val opacity: Int,
    val contentOpacity: Int = 100,
    val titleSizeSp: Int = 13,
    val artistSizeSp: Int = 11,
    val controlSizeDp: Int = 26,
    val timeSizeSp: Int = 10,
    val seekSizeDp: Int = 12,
    val widthDp: Int,
    val heightDp: Int,
    val cornerRadiusDp: Int = 6,
    val rowSpacingDp: Int = 4,
    val posX: Int,
    val posY: Int,
    val titleLines: Int,
    val elementOrder: List<OverlayElement> = OverlayElement.DEFAULT_ORDER,
    val showTitle: Boolean = true,
    val showArtist: Boolean = true,
    val showControls: Boolean = true,
    val showTime: Boolean = true,
    val showSeekBar: Boolean = true,
    val isFixed: Boolean = false,
    val lockResize: Boolean,
) {
    fun applyTo(current: OverlaySettings): OverlaySettings = current.copy(
        opacity = opacity.coerceIn(OverlayPrefs.MIN_OPACITY, OverlayPrefs.MAX_OPACITY),
        contentOpacity = contentOpacity.coerceIn(OverlayPrefs.MIN_OPACITY, OverlayPrefs.MAX_OPACITY),
        titleSizeSp = titleSizeSp.coerceIn(OverlayPrefs.MIN_TEXT_SP, OverlayPrefs.MAX_TEXT_SP),
        artistSizeSp = titleSizeSp.coerceIn(OverlayPrefs.MIN_TEXT_SP, OverlayPrefs.MAX_TEXT_SP),
        controlSizeDp = controlSizeDp.coerceIn(OverlayPrefs.MIN_CONTROL_DP, OverlayPrefs.MAX_CONTROL_DP),
        timeSizeSp = timeSizeSp.coerceIn(OverlayPrefs.MIN_TEXT_SP, OverlayPrefs.MAX_TIME_SP),
        seekSizeDp = seekSizeDp.coerceIn(OverlayPrefs.MIN_SEEK_DP, OverlayPrefs.MAX_SEEK_DP),
        widthDp = widthDp.coerceIn(OverlayPrefs.MIN_WIDTH_DP, OverlayPrefs.MAX_WIDTH_DP),
        heightDp = heightDp.coerceIn(OverlayPrefs.MIN_HEIGHT_DP, OverlayPrefs.MAX_HEIGHT_DP),
        cornerRadiusDp = cornerRadiusDp.coerceIn(OverlayPrefs.MIN_CORNER_DP, OverlayPrefs.MAX_CORNER_DP),
        rowSpacingDp = rowSpacingDp.coerceIn(OverlayPrefs.MIN_ROW_SPACING_DP, OverlayPrefs.MAX_ROW_SPACING_DP),
        posX = posX,
        posY = posY,
        titleLines = titleLines.coerceIn(1, 2),
        elementOrder = OverlayElement.parseOrder(OverlayElement.serializeOrder(elementOrder)),
        showTitle = showTitle,
        showArtist = showArtist,
        showControls = showControls,
        showTime = showTime,
        showSeekBar = showSeekBar,
        isFixed = isFixed,
        lockResize = lockResize,
    )

    companion object {
        fun fromSettings(id: String, name: String, s: OverlaySettings): OverlayPreset = OverlayPreset(
            id = id,
            name = name.trim().ifEmpty { "Preset" },
            opacity = s.opacity,
            contentOpacity = s.contentOpacity,
            titleSizeSp = s.titleSizeSp,
            artistSizeSp = s.artistSizeSp,
            controlSizeDp = s.controlSizeDp,
            timeSizeSp = s.timeSizeSp,
            seekSizeDp = s.seekSizeDp,
            widthDp = s.widthDp,
            heightDp = s.heightDp,
            cornerRadiusDp = s.cornerRadiusDp,
            rowSpacingDp = s.rowSpacingDp,
            posX = s.posX,
            posY = s.posY,
            titleLines = s.titleLines.coerceIn(1, 2),
            elementOrder = s.elementOrder,
            showTitle = s.showTitle,
            showArtist = s.showArtist,
            showControls = s.showControls,
            showTime = s.showTime,
            showSeekBar = s.showSeekBar,
            isFixed = s.isFixed,
            lockResize = s.lockResize,
        )
    }
}

data class MediaPlaybackState(
    val title: String = "",
    val artist: String = "",
    val packageName: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val lastUpdateElapsedMs: Long = 0L,
    val hasActiveSession: Boolean = false,
) {
    fun displayTitleArtist(fallback: String): String {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        return when {
            cleanTitle.isNotEmpty() && cleanArtist.isNotEmpty() -> "$cleanTitle - $cleanArtist"
            cleanTitle.isNotEmpty() -> cleanTitle
            cleanArtist.isNotEmpty() -> cleanArtist
            else -> fallback
        }
    }

    fun estimatedPositionMs(nowElapsedMs: Long): Long {
        if (!isPlaying || lastUpdateElapsedMs <= 0L) {
            return clampPosition(positionMs, durationMs)
        }
        val elapsed = (nowElapsedMs - lastUpdateElapsedMs).coerceAtLeast(0L)
        val delta = (elapsed * playbackSpeed.coerceAtLeast(0f)).toLong()
        return clampPosition(positionMs + delta, durationMs)
    }

    private fun clampPosition(pos: Long, dur: Long): Long {
        val nonNeg = pos.coerceAtLeast(0L)
        return if (dur > 0L) nonNeg.coerceAtMost(dur) else nonNeg
    }
}

data class MediaSessionOption(
    val tokenKey: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val isSelected: Boolean,
) {
    val artistTitleText: String
        get() {
            val a = artist.trim()
            val t = title.trim()
            return when {
                a.isNotEmpty() && t.isNotEmpty() -> "$a - $t"
                t.isNotEmpty() -> t
                a.isNotEmpty() -> a
                else -> ""
            }
        }
}

data class ServiceRuntimeState(
    val isRunning: Boolean = false,
    val isHidden: Boolean = false,
    val isClickThrough: Boolean = false,
)

object AppState {
    private val _settings = MutableStateFlow(OverlaySettings())
    val settings: StateFlow<OverlaySettings> = _settings.asStateFlow()

    private val _presets = MutableStateFlow<List<OverlayPreset>>(emptyList())
    val presets: StateFlow<List<OverlayPreset>> = _presets.asStateFlow()

    private val _media = MutableStateFlow(MediaPlaybackState())
    val media: StateFlow<MediaPlaybackState> = _media.asStateFlow()

    private val _sessions = MutableStateFlow<List<MediaSessionOption>>(emptyList())
    val sessions: StateFlow<List<MediaSessionOption>> = _sessions.asStateFlow()

    private val _autoSelectSession = MutableStateFlow(true)
    val autoSelectSession: StateFlow<Boolean> = _autoSelectSession.asStateFlow()

    private val _runtime = MutableStateFlow(ServiceRuntimeState())
    val runtime: StateFlow<ServiceRuntimeState> = _runtime.asStateFlow()

    private var activityRef: WeakReference<Activity>? = null

    fun setSettings(value: OverlaySettings) {
        _settings.value = value
    }

    fun setPresets(value: List<OverlayPreset>) {
        _presets.value = value
    }

    fun setMedia(value: MediaPlaybackState) {
        _media.value = value
    }

    fun setSessions(value: List<MediaSessionOption>) {
        _sessions.value = value
    }

    fun setAutoSelectSession(value: Boolean) {
        _autoSelectSession.value = value
    }

    fun setRuntime(value: ServiceRuntimeState) {
        _runtime.value = value
    }

    fun attachActivity(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun detachActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    fun finishActivityAndTask() {
        activityRef?.get()?.let { act ->
            if (!act.isFinishing && !act.isDestroyed) {
                try {
                    act.finishAndRemoveTask()
                } catch (_: Exception) {
                    act.finish()
                }
            }
        }
        activityRef = null
    }
}

object OverlayPrefs {
    private const val PREF_NAME = "uncute_overlay_prefs"
    private const val KEY_OPACITY = "opacity"
    private const val KEY_CONTENT_OPACITY = "content_opacity"
    private const val KEY_FONT_SIZE = "font_size_sp" // legacy fallback
    private const val KEY_TITLE_SIZE = "title_size_sp"
    private const val KEY_ARTIST_SIZE = "artist_size_sp"
    private const val KEY_CONTROL_SIZE = "control_size_dp"
    private const val KEY_TIME_SIZE = "time_size_sp"
    private const val KEY_SEEK_SIZE = "seek_size_dp"
    private const val KEY_WIDTH = "width_dp"
    private const val KEY_HEIGHT = "height_dp"
    private const val KEY_CORNER_RADIUS = "corner_radius_dp"
    private const val KEY_ROW_SPACING = "row_spacing_dp"
    private const val KEY_POS_X = "pos_x"
    private const val KEY_POS_Y = "pos_y"
    private const val KEY_TITLE_LINES = "title_lines"
    private const val KEY_ELEMENT_ORDER = "element_order"
    private const val KEY_SHOW_TITLE = "show_title"
    private const val KEY_SHOW_ARTIST = "show_artist"
    private const val KEY_SHOW_CONTROLS = "show_controls"
    private const val KEY_SHOW_TIME = "show_time"
    private const val KEY_SHOW_SEEK = "show_seek"
    private const val KEY_IS_FIXED = "is_fixed"
    private const val KEY_AUTO_START = "auto_start"
    private const val KEY_LOCK_RESIZE = "lock_resize"
    private const val KEY_PRESETS = "presets_json"

    const val MIN_OPACITY = 0
    const val MAX_OPACITY = 100
    const val MIN_TEXT_SP = 6
    const val MAX_TEXT_SP = 30
    const val MAX_TIME_SP = 26
    const val MIN_CONTROL_DP = 12
    const val MAX_CONTROL_DP = 60
    const val MIN_SEEK_DP = 4
    const val MAX_SEEK_DP = 32
    const val MIN_WIDTH_DP = 50
    const val MAX_WIDTH_DP = 460
    const val MIN_HEIGHT_DP = 0
    const val MAX_HEIGHT_DP = 280
    const val MIN_CORNER_DP = 0
    const val MAX_CORNER_DP = 32
    const val MIN_ROW_SPACING_DP = 0
    const val DEFAULT_ROW_SPACING_DP = 4
    const val MAX_ROW_SPACING_DP = 8

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): OverlaySettings {
        val p = prefs(context)
        val legacyFont = p.getInt(KEY_FONT_SIZE, 13).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP)
        val loaded = OverlaySettings(
            opacity = p.getInt(KEY_OPACITY, 80).coerceIn(MIN_OPACITY, MAX_OPACITY),
            contentOpacity = p.getInt(KEY_CONTENT_OPACITY, 100).coerceIn(MIN_OPACITY, MAX_OPACITY),
            titleSizeSp = p.getInt(KEY_TITLE_SIZE, legacyFont).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
            artistSizeSp = p.getInt(KEY_TITLE_SIZE, legacyFont).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
            controlSizeDp = p.getInt(KEY_CONTROL_SIZE, 26).coerceIn(MIN_CONTROL_DP, MAX_CONTROL_DP),
            timeSizeSp = p.getInt(KEY_TIME_SIZE, (legacyFont * 0.85f).toInt().coerceAtLeast(MIN_TEXT_SP))
                .coerceIn(MIN_TEXT_SP, MAX_TIME_SP),
            seekSizeDp = p.getInt(KEY_SEEK_SIZE, 12).coerceIn(MIN_SEEK_DP, MAX_SEEK_DP),
            widthDp = p.getInt(KEY_WIDTH, 276).coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP),
            heightDp = p.getInt(KEY_HEIGHT, 112).coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP),
            cornerRadiusDp = p.getInt(KEY_CORNER_RADIUS, 6).coerceIn(MIN_CORNER_DP, MAX_CORNER_DP),
            rowSpacingDp = p.getInt(KEY_ROW_SPACING, DEFAULT_ROW_SPACING_DP)
                .coerceIn(MIN_ROW_SPACING_DP, MAX_ROW_SPACING_DP),
            posX = p.getInt(KEY_POS_X, Int.MIN_VALUE),
            posY = p.getInt(KEY_POS_Y, Int.MIN_VALUE),
            titleLines = p.getInt(KEY_TITLE_LINES, 2).coerceIn(1, 2),
            elementOrder = OverlayElement.parseOrder(p.getString(KEY_ELEMENT_ORDER, null)),
            showTitle = p.getBoolean(KEY_SHOW_TITLE, true),
            showArtist = p.getBoolean(KEY_SHOW_ARTIST, true),
            showControls = p.getBoolean(KEY_SHOW_CONTROLS, true),
            showTime = p.getBoolean(KEY_SHOW_TIME, true),
            showSeekBar = p.getBoolean(KEY_SHOW_SEEK, true),
            isFixed = p.getBoolean(KEY_IS_FIXED, false),
            autoStart = p.getBoolean(KEY_AUTO_START, false),
            lockResize = p.getBoolean(KEY_LOCK_RESIZE, false),
        )
        AppState.setSettings(loaded)
        AppState.setPresets(loadPresets(context))
        return loaded
    }

    fun save(context: Context, settings: OverlaySettings) {
        val clamped = settings.copy(
            opacity = settings.opacity.coerceIn(MIN_OPACITY, MAX_OPACITY),
            contentOpacity = settings.contentOpacity.coerceIn(MIN_OPACITY, MAX_OPACITY),
            titleSizeSp = settings.titleSizeSp.coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
            artistSizeSp = settings.artistSizeSp.coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
            controlSizeDp = settings.controlSizeDp.coerceIn(MIN_CONTROL_DP, MAX_CONTROL_DP),
            timeSizeSp = settings.timeSizeSp.coerceIn(MIN_TEXT_SP, MAX_TIME_SP),
            seekSizeDp = settings.seekSizeDp.coerceIn(MIN_SEEK_DP, MAX_SEEK_DP),
            widthDp = settings.widthDp.coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP),
            heightDp = settings.heightDp.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP),
            cornerRadiusDp = settings.cornerRadiusDp.coerceIn(MIN_CORNER_DP, MAX_CORNER_DP),
            rowSpacingDp = settings.rowSpacingDp.coerceIn(MIN_ROW_SPACING_DP, MAX_ROW_SPACING_DP),
            titleLines = settings.titleLines.coerceIn(1, 2),
            elementOrder = OverlayElement.parseOrder(OverlayElement.serializeOrder(settings.elementOrder)),
        )
        AppState.setSettings(clamped)
        prefs(context).edit()
            .putInt(KEY_OPACITY, clamped.opacity)
            .putInt(KEY_CONTENT_OPACITY, clamped.contentOpacity)
            .putInt(KEY_TITLE_SIZE, clamped.titleSizeSp)
            .putInt(KEY_ARTIST_SIZE, clamped.artistSizeSp)
            .putInt(KEY_CONTROL_SIZE, clamped.controlSizeDp)
            .putInt(KEY_TIME_SIZE, clamped.timeSizeSp)
            .putInt(KEY_SEEK_SIZE, clamped.seekSizeDp)
            .putInt(KEY_WIDTH, clamped.widthDp)
            .putInt(KEY_HEIGHT, clamped.heightDp)
            .putInt(KEY_CORNER_RADIUS, clamped.cornerRadiusDp)
            .putInt(KEY_ROW_SPACING, clamped.rowSpacingDp)
            .putInt(KEY_POS_X, clamped.posX)
            .putInt(KEY_POS_Y, clamped.posY)
            .putInt(KEY_TITLE_LINES, clamped.titleLines)
            .putString(KEY_ELEMENT_ORDER, OverlayElement.serializeOrder(clamped.elementOrder))
            .putBoolean(KEY_SHOW_TITLE, clamped.showTitle)
            .putBoolean(KEY_SHOW_ARTIST, clamped.showArtist)
            .putBoolean(KEY_SHOW_CONTROLS, clamped.showControls)
            .putBoolean(KEY_SHOW_TIME, clamped.showTime)
            .putBoolean(KEY_SHOW_SEEK, clamped.showSeekBar)
            .putBoolean(KEY_IS_FIXED, clamped.isFixed)
            .putBoolean(KEY_AUTO_START, clamped.autoStart)
            .putBoolean(KEY_LOCK_RESIZE, clamped.lockResize)
            .apply()
    }

    fun update(context: Context, transform: (OverlaySettings) -> OverlaySettings): OverlaySettings {
        val next = transform(AppState.settings.value)
        save(context, next)
        return AppState.settings.value
    }

    fun loadPresets(context: Context): List<OverlayPreset> {
        val raw = prefs(context).getString(KEY_PRESETS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val legacyFont = o.optInt("fontSizeSp", 13).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP)
                    add(
                        OverlayPreset(
                            id = o.optString("id", "p_$i"),
                            name = o.optString("name", "Preset"),
                            opacity = o.optInt("opacity", 80).coerceIn(MIN_OPACITY, MAX_OPACITY),
                            contentOpacity = o.optInt("contentOpacity", 100).coerceIn(MIN_OPACITY, MAX_OPACITY),
                            titleSizeSp = o.optInt("titleSizeSp", legacyFont).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
                            artistSizeSp = o.optInt("titleSizeSp", legacyFont).coerceIn(MIN_TEXT_SP, MAX_TEXT_SP),
                            controlSizeDp = o.optInt("controlSizeDp", 26).coerceIn(MIN_CONTROL_DP, MAX_CONTROL_DP),
                            timeSizeSp = o.optInt("timeSizeSp", (legacyFont * 0.85f).toInt().coerceAtLeast(MIN_TEXT_SP))
                                .coerceIn(MIN_TEXT_SP, MAX_TIME_SP),
                            seekSizeDp = o.optInt("seekSizeDp", 12).coerceIn(MIN_SEEK_DP, MAX_SEEK_DP),
                            widthDp = o.optInt("widthDp", 276).coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP),
                            heightDp = o.optInt("heightDp", 112).coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP),
                            cornerRadiusDp = o.optInt("cornerRadiusDp", 6).coerceIn(MIN_CORNER_DP, MAX_CORNER_DP),
                            rowSpacingDp = o.optInt("rowSpacingDp", DEFAULT_ROW_SPACING_DP)
                                .coerceIn(MIN_ROW_SPACING_DP, MAX_ROW_SPACING_DP),
                            posX = o.optInt("posX", Int.MIN_VALUE),
                            posY = o.optInt("posY", Int.MIN_VALUE),
                            titleLines = o.optInt("titleLines", 2).coerceIn(1, 2),
                            elementOrder = OverlayElement.parseOrder(o.optString("elementOrder", "")),
                            showTitle = o.optBoolean("showTitle", true),
                            showArtist = o.optBoolean("showArtist", true),
                            showControls = o.optBoolean("showControls", true),
                            showTime = o.optBoolean("showTime", true),
                            showSeekBar = o.optBoolean("showSeekBar", true),
                            isFixed = o.optBoolean("isFixed", false),
                            lockResize = o.optBoolean("lockResize", false),
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistPresets(context: Context, list: List<OverlayPreset>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("opacity", p.opacity)
                    put("contentOpacity", p.contentOpacity)
                    put("titleSizeSp", p.titleSizeSp)
                    put("artistSizeSp", p.artistSizeSp)
                    put("controlSizeDp", p.controlSizeDp)
                    put("timeSizeSp", p.timeSizeSp)
                    put("seekSizeDp", p.seekSizeDp)
                    put("widthDp", p.widthDp)
                    put("heightDp", p.heightDp)
                    put("cornerRadiusDp", p.cornerRadiusDp)
                    put("rowSpacingDp", p.rowSpacingDp)
                    put("posX", p.posX)
                    put("posY", p.posY)
                    put("titleLines", p.titleLines)
                    put("elementOrder", OverlayElement.serializeOrder(p.elementOrder))
                    put("showTitle", p.showTitle)
                    put("showArtist", p.showArtist)
                    put("showControls", p.showControls)
                    put("showTime", p.showTime)
                    put("showSeekBar", p.showSeekBar)
                    put("isFixed", p.isFixed)
                    put("lockResize", p.lockResize)
                }
            )
        }
        AppState.setPresets(list)
        prefs(context).edit().putString(KEY_PRESETS, arr.toString()).apply()
    }

    fun savePreset(context: Context, name: String, settings: OverlaySettings): OverlayPreset {
        val cleanName = name.trim().ifEmpty { "Preset ${AppState.presets.value.size + 1}" }
        val existing = AppState.presets.value
        val matchIdx = existing.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        val preset = OverlayPreset.fromSettings(
            id = if (matchIdx >= 0) existing[matchIdx].id else System.currentTimeMillis().toString(),
            name = cleanName,
            s = settings,
        )
        val updated = existing.toMutableList()
        if (matchIdx >= 0) {
            updated[matchIdx] = preset
        } else {
            updated.add(preset)
        }
        persistPresets(context, updated)
        return preset
    }

    fun deletePreset(context: Context, id: String) {
        val updated = AppState.presets.value.filterNot { it.id == id }
        persistPresets(context, updated)
    }
}

object PermissionHelper {
    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return false
        val target = ComponentName(context, MediaNotificationListenerService::class.java)
        return flat.split(":").any { entry ->
            val cn = ComponentName.unflattenFromString(entry)
            cn == target
        }
    }

    fun hasPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

fun formatTimeMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
