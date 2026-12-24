package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.example.R
import com.example.data.MediaPlaybackState
import com.example.data.OverlayElement
import com.example.data.OverlayPrefs
import com.example.data.OverlaySettings
import com.example.data.formatTimeMs
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Compact, vertically dense floating media control view.
 * - Background opacity (0..100) applies only to the black fill.
 * - Content opacity (0..100) fades text, icons, seekbar, grip, and fixed dot via saveLayerAlpha.
 * - All 5 elements (Title, Artist, Control, Time, Seek) can be reordered vertically,
 *   shown/hidden independently, and sized independently.
 * - Upper-right edge dot switch toggles fixed mode (orange when fixed) to lock move/resize for easy seeking.
 */
@SuppressLint("ViewConstructor")
class FloatingOverlayView(
    context: Context,
    private val isPreview: Boolean = false,
    private val onRewind10: () -> Unit = {},
    private val onPrevious: () -> Unit = {},
    private val onPlayPause: () -> Unit = {},
    private val onNext: () -> Unit = {},
    private val onForward10: () -> Unit = {},
    private val onSeekStart: () -> Unit = {},
    private val onSeekEnd: (Long) -> Unit = {},
    private val onToggleFixed: () -> Unit = {},
    private val onOpenUi: () -> Unit = {},
    private val onMoveStart: () -> Unit = {},
    private val onMoveBy: (Int, Int) -> Unit = { _, _ -> },
    private val onMoveFinished: () -> Unit = {},
    private val onResizeStart: () -> Unit = {},
    private val onResizeBy: (Int, Int) -> Unit = { _, _ -> },
    private val onResizeFinished: () -> Unit = {},
) : FrameLayout(context) {

    companion object {
        fun computeMinHeightPx(context: Context, settings: OverlaySettings): Int {
            val density = context.resources.displayMetrics.density
            val typeface = loadRobotoCondensed(context)
            val titleArtistMetrics = OutlinedTextView.measureTightMetrics(
                context = context,
                typeface = typeface,
                sp = settings.titleSizeSp.toFloat(),
            )
            val timeMetrics = OutlinedTextView.measureTightMetrics(
                context = context,
                typeface = typeface,
                sp = settings.timeSizeSp.toFloat(),
            )
            val controlPx = (settings.controlSizeDp * density).toInt().coerceAtLeast(10)
            val seekPx = (settings.seekSizeDp * density).toInt().coerceAtLeast(4)

            val showTitleRow = if (settings.titleLines.coerceIn(1, 2) == 1) {
                settings.showTitle || settings.showArtist
            } else {
                settings.showTitle
            }
            val showArtistRow = settings.titleLines.coerceIn(1, 2) == 2 && settings.showArtist

            fun isVisible(el: OverlayElement): Boolean = when (el) {
                OverlayElement.TITLE -> showTitleRow
                OverlayElement.ARTIST -> showArtistRow
                OverlayElement.CONTROL -> settings.showControls
                OverlayElement.TIME -> settings.showTime
                OverlayElement.SEEK -> settings.showSeekBar
            }

            val order = OverlayElement.parseOrder(OverlayElement.serializeOrder(settings.elementOrder))
            val rowSpacingPx = (settings.rowSpacingDp.coerceIn(
                OverlayPrefs.MIN_ROW_SPACING_DP,
                OverlayPrefs.MAX_ROW_SPACING_DP
            ) * density).toInt()

            var rawHeightPx = 0
            var visibleCount = 0
            order.forEach { el ->
                if (!isVisible(el)) return@forEach
                rawHeightPx += when (el) {
                    OverlayElement.TITLE, OverlayElement.ARTIST -> titleArtistMetrics.totalHeightPx
                    OverlayElement.TIME -> timeMetrics.totalHeightPx
                    OverlayElement.CONTROL -> controlPx
                    OverlayElement.SEEK -> seekPx
                }
                visibleCount++
            }
            val gapsPx = (visibleCount - 1).coerceAtLeast(0) * rowSpacingPx
            val padV = maxOf((2f * density).toInt().coerceAtLeast(1), rowSpacingPx / 2)
            val hardMinPx = (OverlayPrefs.MIN_HEIGHT_DP * density).toInt()
            return (rawHeightPx + gapsPx + padV * 2).coerceAtLeast(hardMinPx)
        }

        fun computeMinHeightDp(context: Context, settings: OverlaySettings): Int {
            val density = context.resources.displayMetrics.density
            return ceil(computeMinHeightPx(context, settings) / density).toInt()
                .coerceAtLeast(OverlayPrefs.MIN_HEIGHT_DP)
        }
    }

    private val density = resources.displayMetrics.density
    private val robotoCondensed = loadRobotoCondensed(context)
    private var lastMinHeightPx: Int = (OverlayPrefs.MIN_HEIGHT_DP * density).toInt()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 6f * density
        setColor(Color.argb(204, 0, 0, 0))
    }

    private var contentAlphaInt: Int = 255

    private val contentColumn = object : LinearLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            val a = contentAlphaInt
            if (a <= 0) return
            if (a >= 255) {
                super.dispatchDraw(canvas)
            } else {
                val saved = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), a)
                super.dispatchDraw(canvas)
                canvas.restoreToCount(saved)
            }
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val titleView = OutlinedTextView(context, robotoCondensed)
    private val artistView = OutlinedTextView(context, robotoCondensed)

    private val controlsRow = ControlsRowLayout(context)

    private val btnRewind = createIconButton(LineIconType.REWIND_10, R.string.cd_rewind_10, onRewind10)
    private val btnPrev = createIconButton(LineIconType.PREVIOUS, R.string.cd_previous, onPrevious)
    private val btnPlayPause = createIconButton(LineIconType.PLAY, R.string.cd_play_pause, onPlayPause)
    private val btnNext = createIconButton(LineIconType.NEXT, R.string.cd_next, onNext)
    private val btnForward = createIconButton(LineIconType.FORWARD_10, R.string.cd_forward_10, onForward10)

    private val timeRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val timeView = OutlinedTextView(context, robotoCondensed)
    private val durationView = OutlinedTextView(context, robotoCondensed)
    private val seekBar = OutlinedSeekBar(context)

    private val resizeHandle = OutlinedLineIconView(context, robotoCondensed, LineIconType.RESIZE_GRIP).apply {
        contentDescription = context.getString(R.string.cd_resize_handle)
        isClickable = false
        isFocusable = false
    }

    private val openUiDot = FixedCornerDotView(context, alignLeft = true, isHollow = false).apply {
        contentDescription = context.getString(R.string.cd_open_ui_dot)
        isClickable = false
        isFocusable = false
    }

    private val fixedDot = FixedCornerDotView(context, alignLeft = false, isHollow = false).apply {
        contentDescription = context.getString(R.string.cd_fixed_dot)
        isClickable = false
        isFocusable = false
    }

    private var appliedOrder: List<OverlayElement> = emptyList()
    private var isScrubbingLocal = false
    private var lockResizeFlag = false
    private var clickThroughFlag = false
    private var isFixedFlag = false
    private var titleLinesMode = 2
    private var showTitleFlag = true
    private var showArtistFlag = true
    private var showControlsFlag = true
    private var showTimeFlag = true
    private var showSeekBarFlag = true
    private var lastMedia = MediaPlaybackState()
    private val noMediaFallback = context.getString(R.string.notif_no_media)

    // Gesture state anchored to ACTION_DOWN raw coordinates (zero drift, zero resize->move hijack)
    private var isOpenUiDotDown = false
    private var isDotDown = false
    private var isResizing = false
    private var resizeStartRawX = 0f
    private var resizeStartRawY = 0f

    private var isDraggingMove = false
    private var dragStartRawX = 0f
    private var dragStartRawY = 0f

    init {
        background = bgDrawable
        clipToPadding = false
        clipChildren = false

        val padH = (4f * density).toInt()
        val padV = (1f * density).toInt()
        contentColumn.setPadding(padH, padV, padH, padV)

        // Setup controls row contents (fixed square icon size; only spaces adjust with width)
        controlsRow.addView(btnRewind)
        controlsRow.addView(btnPrev)
        controlsRow.addView(btnPlayPause)
        controlsRow.addView(btnNext)
        controlsRow.addView(btnForward)

        // Setup time row contents
        timeRow.addView(
            timeView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        )
        timeRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        timeRow.addView(
            durationView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        )

        // Setup seekbar callbacks
        seekBar.onScrubStart = {
            isScrubbingLocal = true
            onSeekStart()
        }
        seekBar.onScrubProgress = { posMs ->
            timeView.setText(formatTimeMs(posMs))
        }
        seekBar.onScrubEnd = { posMs ->
            isScrubbingLocal = false
            timeView.setText(formatTimeMs(posMs))
            onSeekEnd(posMs)
        }

        // Initial element ordering
        reorderElements(OverlayElement.DEFAULT_ORDER)

        addView(
            contentColumn,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )

        // Bottom-right corner resize grip
        val gripSize = (22f * density).toInt()
        addView(
            resizeHandle,
            LayoutParams(gripSize, gripSize, Gravity.BOTTOM or Gravity.END)
        )

        // Upper-left edge UI dot switch (opens main settings UI)
        val dotSize = (10f * density).toInt()
        addView(
            openUiDot,
            LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.START)
        )

        // Upper-right edge fixed dot switch (flush to top-right corner)
        addView(
            fixedDot,
            LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END)
        )

        updateTextLines(lastMedia)
        timeView.setText("0:00")
        durationView.setText("0:00")
    }

    private fun viewForElement(element: OverlayElement): View = when (element) {
        OverlayElement.TITLE -> titleView
        OverlayElement.ARTIST -> artistView
        OverlayElement.CONTROL -> controlsRow
        OverlayElement.TIME -> timeRow
        OverlayElement.SEEK -> seekBar
    }

    private fun layoutParamsForElement(element: OverlayElement, controlPx: Int, seekPx: Int): LinearLayout.LayoutParams {
        return when (element) {
            OverlayElement.TITLE,
            OverlayElement.ARTIST,
            OverlayElement.TIME -> LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            OverlayElement.CONTROL -> LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                controlPx,
            )
            OverlayElement.SEEK -> LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                seekPx,
            )
        }
    }

    private fun reorderElements(order: List<OverlayElement>) {
        if (appliedOrder == order) return
        appliedOrder = order
        contentColumn.removeAllViews()
        order.forEach { el ->
            val v = viewForElement(el)
            val lp = v.layoutParams as? LinearLayout.LayoutParams
                ?: layoutParamsForElement(
                    el,
                    controlPx = (26f * density).toInt(),
                    seekPx = (12f * density).toInt(),
                )
            contentColumn.addView(v, lp)
        }
    }

    private fun createIconButton(
        type: LineIconType,
        cdRes: Int,
        action: () -> Unit,
    ): OutlinedLineIconView {
        return OutlinedLineIconView(context, robotoCondensed, type).apply {
            contentDescription = context.getString(cdRes)
            setOnClickListener { action() }
        }
    }

    private fun isInOpenUiDotZone(x: Float, y: Float): Boolean {
        if (isPreview || clickThroughFlag) return false
        if (width <= 0 || height <= 0) return false
        val hitW = (18f * density).coerceAtMost(width * 0.22f).coerceAtLeast(9f * density)
        val hitH = (18f * density).coerceAtMost(height * 0.40f).coerceAtLeast(9f * density)
        return x <= hitW && y <= hitH
    }

    private fun isInFixedDotZone(x: Float, y: Float): Boolean {
        if (isPreview || clickThroughFlag) return false
        if (width <= 0 || height <= 0) return false
        val hitW = (18f * density).coerceAtMost(width * 0.22f).coerceAtLeast(9f * density)
        val hitH = (18f * density).coerceAtMost(height * 0.40f).coerceAtLeast(9f * density)
        return x >= (width - hitW) && y <= hitH
    }

    private fun isInResizeZone(x: Float, y: Float): Boolean {
        if (isPreview || isFixedFlag || lockResizeFlag || clickThroughFlag) return false
        if (width <= 0 || height <= 0) return false
        val hitW = (20f * density).coerceAtMost(width * 0.26f).coerceAtLeast(11f * density)
        val hitH = (20f * density).coerceAtMost(height * 0.34f).coerceAtLeast(11f * density)
        return x >= (width - hitW) && y >= (height - hitH)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isPreview) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isInOpenUiDotZone(ev.x, ev.y)) {
                        isOpenUiDotDown = true
                        isDotDown = false
                        isResizing = false
                        isDraggingMove = false
                        return true
                    }
                    isOpenUiDotDown = false
                    if (isInFixedDotZone(ev.x, ev.y)) {
                        isDotDown = true
                        isResizing = false
                        isDraggingMove = false
                        return true
                    }
                    isDotDown = false
                    if (isInResizeZone(ev.x, ev.y)) {
                        isResizing = true
                        isDraggingMove = false
                        resizeStartRawX = ev.rawX
                        resizeStartRawY = ev.rawY
                        onResizeStart()
                        return true
                    }
                    isResizing = false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (isOpenUiDotDown || isDotDown) return true
                    if (isResizing) {
                        val totalDx = (ev.rawX - resizeStartRawX).toInt()
                        val totalDy = (ev.rawY - resizeStartRawY).toInt()
                        onResizeBy(totalDx, totalDy)
                        return true
                    }
                }

                MotionEvent.ACTION_UP -> {
                    if (isOpenUiDotDown) {
                        isOpenUiDotDown = false
                        onOpenUi()
                        return true
                    }
                    if (isDotDown) {
                        isDotDown = false
                        onToggleFixed()
                        return true
                    }
                    if (isResizing) {
                        val totalDx = (ev.rawX - resizeStartRawX).toInt()
                        val totalDy = (ev.rawY - resizeStartRawY).toInt()
                        onResizeBy(totalDx, totalDy)
                        isResizing = false
                        onResizeFinished()
                        return true
                    }
                }

                MotionEvent.ACTION_CANCEL -> {
                    isOpenUiDotDown = false
                    isDotDown = false
                    if (isResizing) {
                        isResizing = false
                        onResizeFinished()
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isPreview || isFixedFlag || isResizing || isDotDown || isOpenUiDotDown) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawX = ev.rawX
                dragStartRawY = ev.rawY
                isDraggingMove = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.rawX - dragStartRawX)
                val dy = abs(ev.rawY - dragStartRawY)
                if (dx > touchSlop || dy > touchSlop) {
                    isDraggingMove = true
                    onMoveStart()
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isPreview || isFixedFlag) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawX = event.rawX
                dragStartRawY = event.rawY
                isDraggingMove = true
                onMoveStart()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isDraggingMove) {
                    val totalDx = (event.rawX - dragStartRawX).toInt()
                    val totalDy = (event.rawY - dragStartRawY).toInt()
                    onMoveBy(totalDx, totalDy)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDraggingMove) {
                    val totalDx = (event.rawX - dragStartRawX).toInt()
                    val totalDy = (event.rawY - dragStartRawY).toInt()
                    onMoveBy(totalDx, totalDy)
                    isDraggingMove = false
                    onMoveFinished()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateTextLines(media: MediaPlaybackState) {
        if (!showTitleFlag && !showArtistFlag) {
            titleView.visibility = View.GONE
            artistView.visibility = View.GONE
            return
        }

        if (titleLinesMode == 1) {
            val combined = when {
                showTitleFlag && showArtistFlag -> media.displayTitleArtist(noMediaFallback)
                showTitleFlag -> media.title.trim().ifEmpty { noMediaFallback }
                else -> media.artist.trim()
            }
            titleView.setText(combined)
            titleView.visibility = View.VISIBLE
            artistView.visibility = View.GONE
        } else {
            val t = media.title.trim()
            val a = media.artist.trim()
            if (showTitleFlag) {
                titleView.setText(t.ifEmpty { if (a.isNotEmpty() && !showArtistFlag) a else noMediaFallback })
                titleView.visibility = View.VISIBLE
            } else {
                titleView.visibility = View.GONE
            }
            if (showArtistFlag) {
                artistView.setText(if (t.isNotEmpty() || !showTitleFlag) a else "")
                artistView.visibility = View.VISIBLE
            } else {
                artistView.visibility = View.GONE
            }
        }
    }

    fun applySettings(settings: OverlaySettings, isClickThrough: Boolean) {
        lockResizeFlag = settings.lockResize
        clickThroughFlag = isClickThrough
        isFixedFlag = settings.isFixed

        val bgAlphaInt = (settings.opacity.coerceIn(0, 100) * 255 / 100f).toInt().coerceIn(0, 255)
        bgDrawable.setColor(Color.argb(bgAlphaInt, 0, 0, 0))

        if (settings.opacity > 5) {
            val strokeAlpha = (bgAlphaInt * 0.45f).toInt().coerceIn(0, 110)
            bgDrawable.setStroke((1f * density).toInt().coerceAtLeast(1), Color.argb(strokeAlpha, 255, 255, 255))
        } else {
            bgDrawable.setStroke(0, Color.TRANSPARENT)
        }

        val fgAlphaInt = (settings.contentOpacity.coerceIn(0, 100) * 255 / 100f).toInt().coerceIn(0, 255)
        contentAlphaInt = fgAlphaInt
        resizeHandle.contentAlpha = fgAlphaInt
        openUiDot.contentAlpha = fgAlphaInt
        fixedDot.contentAlpha = fgAlphaInt
        fixedDot.isFixed = settings.isFixed
        contentColumn.invalidate()

        // Title and Artist share the exact same text size
        val titleArtistSp = settings.titleSizeSp.toFloat()
        titleView.setTextSizeSp(titleArtistSp)
        artistView.setTextSizeSp(titleArtistSp)
        val timeSp = settings.timeSizeSp.toFloat()
        timeView.setTextSizeSp(timeSp)
        durationView.setTextSizeSp(timeSp)

        val controlPx = (settings.controlSizeDp * density).toInt().coerceAtLeast(10)
        controlsRow.iconSizePx = controlPx
        val controlLp = controlsRow.layoutParams as LinearLayout.LayoutParams
        if (controlLp.height != controlPx) {
            controlLp.height = controlPx
            controlsRow.layoutParams = controlLp
        }

        val seekPx = (settings.seekSizeDp * density).toInt().coerceAtLeast(4)
        val seekLp = seekBar.layoutParams as LinearLayout.LayoutParams
        if (seekLp.height != seekPx) {
            seekLp.height = seekPx
            seekBar.layoutParams = seekLp
        }

        // Dynamic vertical ordering
        reorderElements(settings.elementOrder)

        val newLines = settings.titleLines.coerceIn(1, 2)
        val visibilityChanged =
            titleLinesMode != newLines ||
                showTitleFlag != settings.showTitle ||
                showArtistFlag != settings.showArtist ||
                showControlsFlag != settings.showControls ||
                showTimeFlag != settings.showTime ||
                showSeekBarFlag != settings.showSeekBar

        titleLinesMode = newLines
        showTitleFlag = settings.showTitle
        showArtistFlag = settings.showArtist
        showControlsFlag = settings.showControls
        showTimeFlag = settings.showTime
        showSeekBarFlag = settings.showSeekBar

        if (visibilityChanged) {
            updateTextLines(lastMedia)
            controlsRow.visibility = if (showControlsFlag) View.VISIBLE else View.GONE
            timeRow.visibility = if (showTimeFlag) View.VISIBLE else View.GONE
            seekBar.visibility = if (showSeekBarFlag) View.VISIBLE else View.GONE
        }

        // Apply uniform vertical spacing between all visible rows (no negative descender overlap)
        val rowSpacingPx = (settings.rowSpacingDp.coerceIn(
            OverlayPrefs.MIN_ROW_SPACING_DP,
            OverlayPrefs.MAX_ROW_SPACING_DP
        ) * density).toInt()
        var seenVisible = false
        for (i in 0 until contentColumn.childCount) {
            val child = contentColumn.getChildAt(i)
            val lp = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            val desiredTop = if (child.visibility == View.VISIBLE) {
                if (seenVisible) rowSpacingPx else 0.also { seenVisible = true }
            } else {
                0
            }
            if (lp.topMargin != desiredTop) {
                lp.topMargin = desiredTop
                child.layoutParams = lp
            }
        }

        // Compute exact minimum required height from visible inner elements (no clipping allowed)
        val minHeightPx = computeMinHeightPx(context, settings)
        lastMinHeightPx = minHeightPx

        val wDp = settings.widthDp
        val effectiveHeightPx = maxOf(settings.heightDp * density, minHeightPx.toFloat())
        val maxCornerPx = minOf(wDp * density, effectiveHeightPx) * 0.5f
        bgDrawable.cornerRadius = (settings.cornerRadiusDp * density).coerceIn(0f, maxCornerPx)

        val padV = maxOf((2f * density).toInt().coerceAtLeast(1), rowSpacingPx / 2)
        val padH = when {
            wDp < 80 -> (2f * density).toInt()
            wDp < 130 -> (3f * density).toInt()
            else -> (5f * density).toInt()
        }
        contentColumn.setPadding(padH, padV, padH, padV)

        // Keep bottom-right corner grip compact so it doesn't crowd the seek bar or right-most button
        val minDimPx = minOf(wDp * density, effectiveHeightPx)
        val targetGripPx = (12f * density).coerceAtMost(minDimPx * 0.30f).toInt().coerceAtLeast(7)
        val gripLp = resizeHandle.layoutParams as LayoutParams
        if (gripLp.width != targetGripPx || gripLp.height != targetGripPx) {
            gripLp.width = targetGripPx
            gripLp.height = targetGripPx
            resizeHandle.layoutParams = gripLp
        }
        resizeHandle.visibility = if (!isPreview && !isFixedFlag && !settings.lockResize && !isClickThrough) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // Keep upper-left UI dot & upper-right fixed dot sleek (~4.6dp visual)
        val targetDotPx = (10f * density).coerceAtMost(minDimPx * 0.40f).toInt().coerceAtLeast(6)
        val leftDotLp = openUiDot.layoutParams as LayoutParams
        if (leftDotLp.width != targetDotPx || leftDotLp.height != targetDotPx) {
            leftDotLp.width = targetDotPx
            leftDotLp.height = targetDotPx
            openUiDot.layoutParams = leftDotLp
        }
        val rightDotLp = fixedDot.layoutParams as LayoutParams
        if (rightDotLp.width != targetDotPx || rightDotLp.height != targetDotPx) {
            rightDotLp.width = targetDotPx
            rightDotLp.height = targetDotPx
            fixedDot.layoutParams = rightDotLp
        }
        openUiDot.visibility = View.VISIBLE
        fixedDot.visibility = View.VISIBLE

        alpha = 1f
        invalidate()
    }

    private fun computeRawContentHeightPx(): Int {
        var total = 0
        val wSpec = MeasureSpec.makeMeasureSpec(1000, MeasureSpec.AT_MOST)
        val hSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (i in 0 until contentColumn.childCount) {
            val child = contentColumn.getChildAt(i)
            if (child.visibility == View.VISIBLE) {
                child.measure(wSpec, hSpec)
                val lp = child.layoutParams as? LinearLayout.LayoutParams
                total += child.measuredHeight + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
            }
        }
        return total
    }

    fun minRequiredHeightPx(): Int = lastMinHeightPx

    fun applyMedia(media: MediaPlaybackState, currentPosMs: Long) {
        lastMedia = media
        updateTextLines(media)
        btnPlayPause.iconType = if (media.isPlaying) LineIconType.PAUSE else LineIconType.PLAY
        if (!isScrubbingLocal) {
            timeView.setText(formatTimeMs(currentPosMs))
            durationView.setText(formatTimeMs(media.durationMs))
            seekBar.durationMs = media.durationMs
            seekBar.positionMs = currentPosMs
        }
    }
}
