package com.example.ui

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.MediaPlaybackState
import com.example.data.MediaSessionOption
import com.example.data.OverlayElement
import com.example.data.OverlayPrefs
import com.example.data.OverlayPreset
import com.example.data.OverlaySettings
import com.example.data.ServiceRuntimeState
import com.example.overlay.FloatingOverlayView
import com.example.service.MediaControllerHolder
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.BorderStrong
import com.example.ui.theme.CheckerDark
import com.example.ui.theme.CheckerLight
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private val FixedOrange = Color(0xFFFF8C00)

data class PermissionStatus(
    val overlayGranted: Boolean,
    val notificationAccessGranted: Boolean,
    val postNotificationsGranted: Boolean,
)

@Composable
fun MainScreen(
    settings: OverlaySettings,
    presets: List<OverlayPreset>,
    media: MediaPlaybackState,
    sessions: List<MediaSessionOption>,
    autoSelectSession: Boolean,
    runtime: ServiceRuntimeState,
    permissions: PermissionStatus,
    toastMessage: String?,
    onToggleOverlay: () -> Unit,
    onToggleHide: () -> Unit,
    onToggleClickThrough: () -> Unit,
    onResetPosition: () -> Unit,
    onExitApp: () -> Unit,
    onSelectSession: (String?) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationAccess: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onUpdateSettings: ((OverlaySettings) -> OverlaySettings) -> Unit,
    onSavePreset: (String) -> Unit,
    onApplyPreset: (OverlayPreset) -> Unit,
    onDeletePreset: (OverlayPreset) -> Unit,
) {
    val scrollState = rememberScrollState()
    var previewTickMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    LaunchedEffect(media.isPlaying) {
        while (media.isPlaying) {
            previewTickMs = SystemClock.elapsedRealtime()
            delay(300L)
        }
        previewTickMs = SystemClock.elapsedRealtime()
    }

    val context = LocalContext.current
    val minHeightDp = remember(
        context,
        settings.titleSizeSp,
        settings.timeSizeSp,
        settings.controlSizeDp,
        settings.seekSizeDp,
        settings.titleLines,
        settings.elementOrder,
        settings.showTitle,
        settings.showArtist,
        settings.showControls,
        settings.showTime,
        settings.showSeekBar,
        settings.rowSpacingDp,
    ) {
        FloatingOverlayView.computeMinHeightDp(context, settings)
    }
    val effectiveHeightDp = maxOf(settings.heightDp, minHeightDp)

    val statusText = when {
        !runtime.isRunning -> "OFF"
        runtime.isHidden && runtime.isClickThrough -> "HIDDEN · PASS"
        runtime.isHidden -> "HIDDEN"
        runtime.isClickThrough -> "CLICK-THRU"
        settings.isFixed -> "FIXED"
        else -> "ACTIVE"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Compact Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_notif_media),
                        contentDescription = stringResource(R.string.cd_overlay_icon),
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.app_short_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = if (runtime.isRunning) BorderStrong else BorderHairline,
                            shape = RoundedCornerShape(3.dp),
                        )
                        .background(
                            color = if (runtime.isRunning) SurfaceElevated else PureBlack,
                            shape = RoundedCornerShape(3.dp),
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (runtime.isRunning) TextPrimary else TextSecondary,
                    )
                }
            }

            // Live Overlay Preview
            SectionCard(title = stringResource(R.string.section_preview)) {
                val previewBoxH = maxOf(136, effectiveHeightDp + 10).dp
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewBoxH)
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, BorderHairline, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    CheckerboardBackdrop(modifier = Modifier.fillMaxSize())
                    val maxPreviewW = (maxWidth - 12.dp).coerceAtLeast(1.dp)
                    val targetW = settings.widthDp.dp.coerceIn(OverlayPrefs.MIN_WIDTH_DP.dp, maxPreviewW)
                    val targetH = effectiveHeightDp.dp.coerceIn(
                        0.dp,
                        maxOf(OverlayPrefs.MAX_HEIGHT_DP, minHeightDp).dp,
                    )
                    val previewMedia = remember(media) {
                        if (media.hasActiveSession) {
                            media
                        } else {
                            MediaPlaybackState(
                                title = "Midnight Signal (Extended Cut)",
                                artist = "Sample Preview Artist Name",
                                isPlaying = false,
                                positionMs = 74_000L,
                                durationMs = 218_000L,
                                hasActiveSession = false,
                            )
                        }
                    }
                    val displayPos = remember(previewMedia, previewTickMs) {
                        previewMedia.estimatedPositionMs(previewTickMs)
                    }
                    AndroidView(
                        modifier = Modifier
                            .width(targetW)
                            .height(targetH)
                            .testTag("overlay_preview"),
                        factory = { ctx ->
                            FloatingOverlayView(
                                context = ctx,
                                isPreview = true,
                                onRewind10 = { MediaControllerHolder.rewind10s() },
                                onPrevious = { MediaControllerHolder.previous() },
                                onPlayPause = { MediaControllerHolder.playPause() },
                                onNext = { MediaControllerHolder.next() },
                                onForward10 = { MediaControllerHolder.forward10s() },
                                onSeekEnd = { pos -> MediaControllerHolder.seekTo(pos) },
                                onToggleFixed = { onUpdateSettings { it.copy(isFixed = !it.isFixed) } },
                            )
                        },
                        update = { view ->
                            view.applySettings(settings, isClickThrough = false)
                            view.applyMedia(previewMedia, displayPos)
                        },
                    )
                }
                Text(
                    text = "Top-left dot: UI · Top-right dot: fix (white/gray) · Corner: resize",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 1.dp, start = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Compact Control Bar
            SectionCard(title = stringResource(R.string.section_overlay)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    CompactActionButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_toggle_overlay"),
                        iconRes = R.drawable.ic_power,
                        label = stringResource(if (runtime.isRunning) R.string.btn_stop else R.string.btn_start),
                        contentDescription = stringResource(R.string.cd_power),
                        active = runtime.isRunning,
                        onClick = onToggleOverlay,
                    )
                    CompactActionButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_toggle_hide"),
                        iconRes = if (runtime.isHidden) R.drawable.ic_eye else R.drawable.ic_eye_off,
                        label = stringResource(if (runtime.isHidden) R.string.btn_show else R.string.btn_hide),
                        contentDescription = stringResource(R.string.cd_eye),
                        active = runtime.isHidden,
                        enabled = runtime.isRunning,
                        onClick = onToggleHide,
                    )
                    CompactActionButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_toggle_click_through"),
                        iconRes = R.drawable.ic_touch,
                        label = stringResource(R.string.btn_click_through),
                        contentDescription = stringResource(R.string.cd_touch),
                        active = runtime.isClickThrough,
                        enabled = runtime.isRunning,
                        onClick = onToggleClickThrough,
                    )
                    CompactActionButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_reset_pos"),
                        iconRes = R.drawable.ic_reset,
                        label = stringResource(R.string.btn_reset_pos),
                        contentDescription = stringResource(R.string.cd_reset),
                        active = false,
                        onClick = onResetPosition,
                    )
                    CompactActionButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_exit"),
                        iconRes = R.drawable.ic_close,
                        label = stringResource(R.string.btn_exit),
                        contentDescription = stringResource(R.string.cd_exit),
                        active = false,
                        onClick = onExitApp,
                    )
                }
            }

            // Selectable Media Output Notifications
            MediaSourceCard(
                sessions = sessions,
                autoSelect = autoSelectSession,
                notificationAccessGranted = permissions.notificationAccessGranted,
                onSelectSession = onSelectSession,
            )

            // Appearance (box dimensions, opacities, fixed mode, auto-start, lock resize)
            SectionCard(title = stringResource(R.string.section_appearance)) {
                CompactSliderRow(
                    label = stringResource(R.string.label_opacity),
                    valueText = "${settings.opacity}%",
                    value = settings.opacity.toFloat(),
                    valueRange = OverlayPrefs.MIN_OPACITY.toFloat()..OverlayPrefs.MAX_OPACITY.toFloat(),
                    testTag = "slider_opacity",
                    onValueChange = { v -> onUpdateSettings { it.copy(opacity = v.toInt()) } },
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_content_opacity),
                    valueText = "${settings.contentOpacity}%",
                    value = settings.contentOpacity.toFloat(),
                    valueRange = OverlayPrefs.MIN_OPACITY.toFloat()..OverlayPrefs.MAX_OPACITY.toFloat(),
                    testTag = "slider_content_opacity",
                    onValueChange = { v -> onUpdateSettings { it.copy(contentOpacity = v.toInt()) } },
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_width),
                    valueText = "${settings.widthDp}dp",
                    value = settings.widthDp.toFloat(),
                    valueRange = OverlayPrefs.MIN_WIDTH_DP.toFloat()..OverlayPrefs.MAX_WIDTH_DP.toFloat(),
                    testTag = "slider_width",
                    onValueChange = { v -> onUpdateSettings { it.copy(widthDp = v.toInt()) } },
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_height),
                    valueText = if (settings.heightDp < minHeightDp) {
                        "${settings.heightDp}dp (min ${minHeightDp}dp)"
                    } else {
                        "${settings.heightDp}dp"
                    },
                    value = settings.heightDp.toFloat(),
                    valueRange = OverlayPrefs.MIN_HEIGHT_DP.toFloat()..OverlayPrefs.MAX_HEIGHT_DP.toFloat(),
                    testTag = "slider_height",
                    onValueChange = { v -> onUpdateSettings { it.copy(heightDp = v.toInt()) } },
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_roundness),
                    valueText = "${settings.cornerRadiusDp}dp",
                    value = settings.cornerRadiusDp.toFloat(),
                    valueRange = OverlayPrefs.MIN_CORNER_DP.toFloat()..OverlayPrefs.MAX_CORNER_DP.toFloat(),
                    testTag = "slider_roundness",
                    onValueChange = { v -> onUpdateSettings { it.copy(cornerRadiusDp = v.toInt()) } },
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_row_spacing),
                    valueText = "${settings.rowSpacingDp}dp",
                    value = settings.rowSpacingDp.toFloat(),
                    valueRange = OverlayPrefs.MIN_ROW_SPACING_DP.toFloat()..OverlayPrefs.MAX_ROW_SPACING_DP.toFloat(),
                    testTag = "slider_row_spacing",
                    onValueChange = { v -> onUpdateSettings { it.copy(rowSpacingDp = v.toInt()) } },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    CompactOptionPill(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.label_fixed_mode),
                        selected = settings.isFixed,
                        testTag = "toggle_fixed_mode",
                        onClick = { onUpdateSettings { it.copy(isFixed = !it.isFixed) } },
                    )
                    CompactOptionPill(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.label_lock_size),
                        selected = settings.lockResize,
                        testTag = "toggle_lock_resize",
                        onClick = { onUpdateSettings { it.copy(lockResize = !it.lockResize) } },
                    )
                    CompactOptionPill(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.option_1_line),
                        selected = settings.titleLines == 1,
                        testTag = "btn_lines_1",
                        onClick = { onUpdateSettings { it.copy(titleLines = 1) } },
                    )
                    CompactOptionPill(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.option_2_lines),
                        selected = settings.titleLines == 2,
                        testTag = "btn_lines_2",
                        onClick = { onUpdateSettings { it.copy(titleLines = 2) } },
                    )
                }

                CompactToggle(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("toggle_auto_start"),
                    label = stringResource(R.string.label_auto_start),
                    checked = settings.autoStart,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(autoStart = checked) } },
                )
            }

            // Reorderable + independently toggleable & resizable Elements
            SectionCard(title = stringResource(R.string.section_elements)) {
                settings.elementOrder.forEachIndexed { index, element ->
                    val canMoveUp = index > 0
                    val canMoveDown = index < settings.elementOrder.lastIndex
                    ElementConfigRow(
                        element = element,
                        settings = settings,
                        canMoveUp = canMoveUp,
                        canMoveDown = canMoveDown,
                        onMoveUp = { onUpdateSettings { it.moveElement(element, -1) } },
                        onMoveDown = { onUpdateSettings { it.moveElement(element, 1) } },
                        onToggleShow = {
                            onUpdateSettings {
                                when (element) {
                                    OverlayElement.TITLE -> it.copy(showTitle = !it.showTitle)
                                    OverlayElement.ARTIST -> it.copy(showArtist = !it.showArtist)
                                    OverlayElement.CONTROL -> it.copy(showControls = !it.showControls)
                                    OverlayElement.TIME -> it.copy(showTime = !it.showTime)
                                    OverlayElement.SEEK -> it.copy(showSeekBar = !it.showSeekBar)
                                }
                            }
                        },
                        onSizeChange = { newVal ->
                            onUpdateSettings {
                                when (element) {
                                    OverlayElement.TITLE,
                                    OverlayElement.ARTIST -> it.copy(titleSizeSp = newVal, artistSizeSp = newVal)
                                    OverlayElement.CONTROL -> it.copy(controlSizeDp = newVal)
                                    OverlayElement.TIME -> it.copy(timeSizeSp = newVal)
                                    OverlayElement.SEEK -> it.copy(seekSizeDp = newVal)
                                }
                            }
                        },
                    )
                }
            }

            // Presets Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark, RoundedCornerShape(5.dp))
                    .border(1.dp, BorderHairline, RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.section_presets),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                presetNameInput = "Preset ${presets.size + 1}"
                                showSaveDialog = true
                            }
                            .testTag("btn_save_preset"),
                        color = TextPrimary,
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "+ ${stringResource(R.string.btn_save_preset)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = PureBlack,
                            )
                        }
                    }
                }

                if (presets.isEmpty()) {
                    Text(
                        text = stringResource(R.string.preset_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEach { preset ->
                            PresetChip(
                                preset = preset,
                                onApply = { onApplyPreset(preset) },
                                onDelete = { onDeletePreset(preset) },
                            )
                        }
                    }
                }
            }

            // Permissions
            SectionCard(title = stringResource(R.string.section_permissions)) {
                PermissionRow(
                    label = stringResource(R.string.perm_overlay),
                    granted = permissions.overlayGranted,
                    testTag = "perm_overlay_row",
                    onClick = onRequestOverlayPermission,
                )
                PermissionRow(
                    label = stringResource(R.string.perm_notification_access),
                    granted = permissions.notificationAccessGranted,
                    testTag = "perm_notif_listener_row",
                    onClick = onRequestNotificationAccess,
                )
                PermissionRow(
                    label = stringResource(R.string.perm_post_notifications),
                    granted = permissions.postNotificationsGranted,
                    testTag = "perm_post_notif_row",
                    onClick = onRequestPostNotifications,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }

        // Brief 1-second toast pill at bottom
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
        ) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, BorderStrong),
            ) {
                Text(
                    text = toastMessage.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextPrimary,
            title = {
                Text(
                    text = stringResource(R.string.preset_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it.take(24) },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.preset_name_hint),
                            color = TextSecondary,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BorderStrong,
                        unfocusedBorderColor = BorderHairline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_preset_name"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSavePreset(presetNameInput)
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("btn_confirm_save_preset"),
                ) {
                    Text(
                        text = stringResource(R.string.btn_save_preset),
                        color = TextPrimary,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(
                        text = stringResource(R.string.btn_cancel),
                        color = TextSecondary,
                    )
                }
            },
        )
    }
}

@Composable
private fun ElementConfigRow(
    element: OverlayElement,
    settings: OverlaySettings,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleShow: () -> Unit,
    onSizeChange: (Int) -> Unit,
) {
    val label = when (element) {
        OverlayElement.TITLE -> stringResource(R.string.toggle_title)
        OverlayElement.ARTIST -> stringResource(R.string.toggle_artist)
        OverlayElement.CONTROL -> stringResource(R.string.toggle_control)
        OverlayElement.TIME -> stringResource(R.string.toggle_time)
        OverlayElement.SEEK -> stringResource(R.string.toggle_seek)
    }
    val visible = when (element) {
        OverlayElement.TITLE -> settings.showTitle
        OverlayElement.ARTIST -> settings.showArtist
        OverlayElement.CONTROL -> settings.showControls
        OverlayElement.TIME -> settings.showTime
        OverlayElement.SEEK -> settings.showSeekBar
    }
    val currentVal = when (element) {
        OverlayElement.TITLE -> settings.titleSizeSp
        OverlayElement.ARTIST -> settings.artistSizeSp
        OverlayElement.CONTROL -> settings.controlSizeDp
        OverlayElement.TIME -> settings.timeSizeSp
        OverlayElement.SEEK -> settings.seekSizeDp
    }
    val unit = when (element) {
        OverlayElement.CONTROL, OverlayElement.SEEK -> "dp"
        else -> "sp"
    }
    val range = when (element) {
        OverlayElement.TITLE -> OverlayPrefs.MIN_TEXT_SP.toFloat()..OverlayPrefs.MAX_TEXT_SP.toFloat()
        OverlayElement.ARTIST -> OverlayPrefs.MIN_TEXT_SP.toFloat()..OverlayPrefs.MAX_TEXT_SP.toFloat()
        OverlayElement.CONTROL -> OverlayPrefs.MIN_CONTROL_DP.toFloat()..OverlayPrefs.MAX_CONTROL_DP.toFloat()
        OverlayElement.TIME -> OverlayPrefs.MIN_TEXT_SP.toFloat()..OverlayPrefs.MAX_TIME_SP.toFloat()
        OverlayElement.SEEK -> OverlayPrefs.MIN_SEEK_DP.toFloat()..OverlayPrefs.MAX_SEEK_DP.toFloat()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ArrowButton(
            iconRes = R.drawable.ic_arrow_up,
            contentDescription = stringResource(R.string.cd_move_up),
            enabled = canMoveUp,
            onClick = onMoveUp,
        )
        ArrowButton(
            iconRes = R.drawable.ic_arrow_down,
            contentDescription = stringResource(R.string.cd_move_down),
            enabled = canMoveDown,
            onClick = onMoveDown,
        )
        Surface(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .width(52.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(3.dp))
                .clickable(onClick = onToggleShow)
                .testTag("btn_show_${element.key.lowercase()}"),
            color = if (visible) TextPrimary else SurfaceElevated,
            shape = RoundedCornerShape(3.dp),
            border = BorderStroke(1.dp, if (visible) BorderStrong else BorderHairline),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (visible) FontWeight.Bold else FontWeight.Normal,
                    ),
                    color = if (visible) PureBlack else TextSecondary,
                    maxLines = 1,
                )
            }
        }
        Slider(
            value = currentVal.toFloat(),
            onValueChange = { onSizeChange(it.toInt()) },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = if (visible) TextPrimary else TextSecondary,
                activeTrackColor = if (visible) TextPrimary else BorderHairline,
                inactiveTrackColor = BorderHairline,
            ),
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .testTag("slider_size_${element.key.lowercase()}"),
        )
        Text(
            text = "$currentVal$unit",
            style = MaterialTheme.typography.labelSmall,
            color = if (visible) TextPrimary else TextSecondary,
            modifier = Modifier.width(34.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun ArrowButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(26.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderHairline, RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = contentDescription,
            tint = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.25f),
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun CompactOptionPill(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    activeColor: Color = TextPrimary,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = if (selected) activeColor else SurfaceElevated,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, if (selected) activeColor else BorderHairline),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                ),
                color = if (selected) PureBlack else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PresetChip(
    preset: OverlayPreset,
    onApply: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderHairline, RoundedCornerShape(4.dp))
            .clickable(onClick = onApply)
            .padding(start = 9.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(verticalArrangement = Arrangement.Center) {
            Text(
                text = preset.name,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${preset.widthDp}×${preset.heightDp} · BG${preset.opacity}% · FG${preset.contentOpacity}% · ${preset.titleLines}L",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(30.dp)
                .clip(RoundedCornerShape(4.dp))
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_close),
                contentDescription = stringResource(R.string.cd_delete_preset),
                tint = TextSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceDark, RoundedCornerShape(5.dp))
            .border(1.dp, BorderHairline, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.padding(start = 2.dp, bottom = 1.dp),
        )
        content()
    }
}

@Composable
private fun CompactActionButton(
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int,
    label: String,
    contentDescription: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = if (active) TextPrimary else SurfaceElevated
    val fg = when {
        !enabled -> TextSecondary.copy(alpha = 0.45f)
        active -> PureBlack
        else -> TextPrimary
    }
    val stroke = if (active) BorderStrong else BorderHairline

    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick),
        color = bg,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, stroke),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = TextPrimary,
                activeTrackColor = TextPrimary,
                inactiveTrackColor = BorderHairline,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .testTag(testTag),
        )
    }
}

@Composable
private fun CompactToggle(
    modifier: Modifier = Modifier,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderHairline, RoundedCornerShape(4.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PureBlack,
                checkedTrackColor = TextPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = PureBlack,
                uncheckedBorderColor = BorderHairline,
            ),
        )
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceElevated)
            .border(1.dp, if (granted) BorderHairline else BorderStrong.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(if (granted) R.string.status_granted else R.string.status_missing),
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) TextPrimary else TextSecondary,
            )
            Icon(
                painter = painterResource(id = if (granted) R.drawable.ic_check else R.drawable.ic_chevron_right),
                contentDescription = stringResource(if (granted) R.string.cd_check else R.string.cd_warning),
                tint = if (granted) TextPrimary else TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun CheckerboardBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val tile = 14.dp.toPx()
        val cols = (size.width / tile).toInt() + 1
        val rows = (size.height / tile).toInt() + 1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val color = if ((r + c) % 2 == 0) CheckerLight else CheckerDark
                drawRect(
                    color = color,
                    topLeft = Offset(c * tile, r * tile),
                    size = Size(tile, tile),
                )
            }
        }
    }
}
