package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import com.example.R
import kotlin.math.ceil
import kotlin.math.min

fun loadRobotoCondensed(context: Context): Typeface {
    return ResourcesCompat.getFont(context, R.font.roboto_condensed)
        ?: Typeface.create("sans-serif-condensed", Typeface.NORMAL)
}

/**
 * Strictly single-line opaque white Roboto Condensed text view with solid black stroke outline.
 * Never word-wraps; always truncates with end ellipsis using TextUtils.ellipsize.
 */
class OutlinedTextView(
    context: Context,
    typeface: Typeface,
) : View(context) {

    private val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        alpha = 255
    }

    private val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = Color.WHITE
        style = Paint.Style.FILL
        alpha = 255
    }

    private var textValue: String = ""
    private var ellipsizedValue: String = ""
    private var lastAvailWidth: Int = -1
    private var outlinePadX: Int = 2
    private var outlinePadY: Int = 1
    private var tightTop: Int = -10
    private var tightBottom: Int = 2
    private var textSizeSpValue: Float = 13f
    private val glyphBounds = Rect()

    init {
        setTextSizeSp(13f)
    }

    fun setText(value: String) {
        val singleLine = value.replace('\n', ' ').replace('\r', ' ')
        if (textValue == singleLine) return
        textValue = singleLine
        lastAvailWidth = -1
        invalidate()
    }

    data class TightTextMetrics(
        val tightTop: Int,
        val tightBottom: Int,
        val outlinePadX: Int,
        val outlinePadY: Int,
        val totalHeightPx: Int,
    )

    companion object {
        private val scratchBounds = Rect()
        private val scratchPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

        fun measureTightMetrics(context: Context, typeface: Typeface, sp: Float): TightTextMetrics {
            val px = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                sp,
                context.resources.displayMetrics
            )
            val outlinePx = (px * 0.22f).coerceIn(1.2f, 7.5f)
            scratchPaint.typeface = typeface
            scratchPaint.textSize = px
            val padX = ceil(outlinePx * 0.52f).toInt().coerceAtLeast(1)
            val padY = ceil(outlinePx * 0.35f).toInt().coerceAtLeast(0)
            scratchPaint.getTextBounds("Hygjp0", 0, 6, scratchBounds)
            val tightTop = scratchBounds.top
            val tightBottom = scratchBounds.bottom
            val totalHeight = (tightBottom - tightTop).coerceAtLeast(1) + padY * 2
            return TightTextMetrics(
                tightTop = tightTop,
                tightBottom = tightBottom,
                outlinePadX = padX,
                outlinePadY = padY,
                totalHeightPx = totalHeight,
            )
        }
    }

    fun setTextSizeSp(sp: Float) {
        val px = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            sp,
            resources.displayMetrics
        )
        if (textSizeSpValue == sp && fillPaint.textSize == px) return
        textSizeSpValue = sp
        val outlinePx = (px * 0.22f).coerceIn(1.2f, 7.5f)
        strokePaint.textSize = px
        strokePaint.strokeWidth = outlinePx
        fillPaint.textSize = px
        val metrics = measureTightMetrics(context, fillPaint.typeface, sp)
        outlinePadX = metrics.outlinePadX
        outlinePadY = metrics.outlinePadY
        tightTop = metrics.tightTop
        tightBottom = metrics.tightBottom
        lastAvailWidth = -1
        requestLayout()
        invalidate()
    }

    fun visualDescenderPx(): Int = tightBottom.coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val desiredWidth = if (widthMode == MeasureSpec.EXACTLY) {
            widthSize
        } else {
            val measured = ceil(fillPaint.measureText(textValue.ifEmpty { "0:00" })).toInt() + outlinePadX * 2
            if (widthMode == MeasureSpec.AT_MOST) min(measured, widthSize) else measured
        }

        val tightHeight = (tightBottom - tightTop).coerceAtLeast(1)
        val totalHeight = tightHeight + outlinePadY * 2
        setMeasuredDimension(desiredWidth, resolveSize(totalHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (textValue.isEmpty()) return
        val availWidth = (width - outlinePadX * 2).coerceAtLeast(0)
        if (availWidth <= 0) return

        if (lastAvailWidth != availWidth) {
            ellipsizedValue = TextUtils.ellipsize(
                textValue,
                fillPaint,
                availWidth.toFloat(),
                TextUtils.TruncateAt.END
            ).toString()
            lastAvailWidth = availWidth
        }

        if (ellipsizedValue.isEmpty()) return
        val tightHeight = (tightBottom - tightTop).coerceAtLeast(1)
        val baseline = (height - tightHeight) / 2f - tightTop
        val x = outlinePadX.toFloat()
        canvas.drawText(ellipsizedValue, x, baseline, strokePaint)
        canvas.drawText(ellipsizedValue, x, baseline, fillPaint)
    }
}

enum class LineIconType {
    REWIND_10,
    PREVIOUS,
    PLAY,
    PAUSE,
    NEXT,
    FORWARD_10,
    RESIZE_GRIP,
}

/**
 * Pure line icon drawn strictly with opaque black outer stroke + opaque white inner stroke.
 * Scales smoothly all the way down to tiny overlay sizes.
 */
class OutlinedLineIconView(
    context: Context,
    private val typeface: Typeface,
    initialType: LineIconType,
) : View(context) {

    var iconType: LineIconType = initialType
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var contentAlpha: Int = 255
        set(value) {
            val clamped = value.coerceIn(0, 255)
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    private var pressedVisual = false

    private val blackStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        alpha = 255
    }

    private val whiteStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        alpha = 255
    }

    private val textStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
        alpha = 255
    }

    private val textFillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = Color.WHITE
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        alpha = 255
    }

    private val path = Path()
    private val arcRect = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val nowPressed = isPressed
        if (nowPressed != pressedVisual) {
            pressedVisual = nowPressed
            invalidate()
        }
    }

    private fun strokePath(canvas: Canvas, p: Path, whiteWidth: Float, outlineWidth: Float) {
        blackStrokePaint.strokeWidth = whiteWidth + outlineWidth * 2f
        whiteStrokePaint.strokeWidth = whiteWidth
        canvas.drawPath(p, blackStrokePaint)
        canvas.drawPath(p, whiteStrokePaint)
    }

    private fun strokeLine(
        canvas: Canvas,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        whiteWidth: Float,
        outlineWidth: Float
    ) {
        blackStrokePaint.strokeWidth = whiteWidth + outlineWidth * 2f
        whiteStrokePaint.strokeWidth = whiteWidth
        canvas.drawLine(x1, y1, x2, y2, blackStrokePaint)
        canvas.drawLine(x1, y1, x2, y2, whiteStrokePaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f || contentAlpha <= 0) return

        val dim = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val scale = if (pressedVisual) 0.88f else 1.0f

        val layerSave = if (contentAlpha < 255) {
            canvas.saveLayerAlpha(0f, 0f, w, h, contentAlpha)
        } else {
            -1
        }
        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        val whiteWidth = (dim * 0.082f).coerceIn(1.0f, 5.0f)
        val outlineWidth = (whiteWidth * 0.58f).coerceIn(0.8f, 3.2f)
        val strokePad = whiteWidth * 0.5f + outlineWidth
        val usableDim = (dim - strokePad * 2f).coerceAtLeast(1f)

        when (iconType) {
            LineIconType.PLAY -> {
                val r = usableDim * 0.42f
                val left = cx - r * 0.62f
                val right = cx + r * 0.90f
                path.reset()
                path.moveTo(left, cy - r)
                path.lineTo(right, cy)
                path.lineTo(left, cy + r)
                path.close()
                strokePath(canvas, path, whiteWidth * 1.05f, outlineWidth)
            }

            LineIconType.PAUSE -> {
                val halfH = usableDim * 0.42f
                val dx = usableDim * 0.19f
                val bw = whiteWidth * 1.15f
                strokeLine(canvas, cx - dx, cy - halfH, cx - dx, cy + halfH, bw, outlineWidth)
                strokeLine(canvas, cx + dx, cy - halfH, cx + dx, cy + halfH, bw, outlineWidth)
            }

            LineIconType.PREVIOUS -> {
                val halfH = usableDim * 0.42f
                val barX = cx - usableDim * 0.36f
                val tipX = barX + usableDim * 0.12f
                val backX = cx + usableDim * 0.38f
                path.reset()
                path.moveTo(backX, cy - halfH)
                path.lineTo(tipX, cy)
                path.lineTo(backX, cy + halfH)
                path.close()
                strokePath(canvas, path, whiteWidth, outlineWidth)
                strokeLine(canvas, barX, cy - halfH, barX, cy + halfH, whiteWidth, outlineWidth)
            }

            LineIconType.NEXT -> {
                val halfH = usableDim * 0.42f
                val barX = cx + usableDim * 0.36f
                val tipX = barX - usableDim * 0.12f
                val backX = cx - usableDim * 0.38f
                path.reset()
                path.moveTo(backX, cy - halfH)
                path.lineTo(tipX, cy)
                path.lineTo(backX, cy + halfH)
                path.close()
                strokePath(canvas, path, whiteWidth, outlineWidth)
                strokeLine(canvas, barX, cy - halfH, barX, cy + halfH, whiteWidth, outlineWidth)
            }

            LineIconType.REWIND_10 -> drawSkip10(canvas, cx, cy, usableDim, forward = false, whiteWidth, outlineWidth)
            LineIconType.FORWARD_10 -> drawSkip10(canvas, cx, cy, usableDim, forward = true, whiteWidth, outlineWidth)

            LineIconType.RESIZE_GRIP -> {
                val pad = (dim * 0.12f).coerceAtLeast(1.0f)
                val gw = (dim * 0.085f).coerceIn(1.0f, 2.4f)
                val go = (gw * 0.65f).coerceIn(0.8f, 1.8f)
                strokeLine(canvas, w - pad, h * 0.38f, w * 0.38f, h - pad, gw, go)
                strokeLine(canvas, w - pad, h * 0.69f, w * 0.69f, h - pad, gw, go)
            }
        }

        canvas.restore()
        if (layerSave != -1) {
            canvas.restoreToCount(layerSave)
        }
    }

    private fun drawSkip10(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        usableDim: Float,
        forward: Boolean,
        whiteWidth: Float,
        outlineWidth: Float,
    ) {
        val r = usableDim * 0.42f
        val lineW = whiteWidth * 0.86f
        val outW = outlineWidth * 0.90f
        arcRect.set(cx - r, cy - r, cx + r, cy + r)

        path.reset()
        if (!forward) {
            path.addArc(arcRect, -110f, 290f)
            val ax = cx - r * 0.35f
            val ay = cy - r * 0.94f
            path.moveTo(ax - r * 0.24f, ay - r * 0.14f)
            path.lineTo(ax - r * 0.04f, ay + r * 0.06f)
            path.lineTo(ax + r * 0.22f, ay - r * 0.12f)
        } else {
            path.addArc(arcRect, -70f, -290f)
            val ax = cx + r * 0.35f
            val ay = cy - r * 0.94f
            path.moveTo(ax + r * 0.24f, ay - r * 0.14f)
            path.lineTo(ax + r * 0.04f, ay + r * 0.06f)
            path.lineTo(ax - r * 0.22f, ay - r * 0.12f)
        }
        strokePath(canvas, path, lineW, outW)

        if (usableDim >= 11f) {
            val numSize = (usableDim * 0.40f).coerceIn(6f, 44f)
            val numStroke = (numSize * 0.22f).coerceIn(0.8f, 4.4f)
            textStrokePaint.textSize = numSize
            textStrokePaint.strokeWidth = numStroke
            textFillPaint.textSize = numSize
            val fm = textFillPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText("10", cx, baseline, textStrokePaint)
            canvas.drawText("10", cx, baseline, textFillPaint)
        }
    }
}

/**
 * Pure line seekbar with opaque black outlines on track, progress, and hollow circle thumb.
 */
class OutlinedSeekBar(
    context: Context,
) : View(context) {

    var durationMs: Long = 0L
        set(value) {
            field = value.coerceAtLeast(0L)
            invalidate()
        }

    var positionMs: Long = 0L
        set(value) {
            if (isScrubbing) return
            field = value.coerceAtLeast(0L)
            invalidate()
        }

    var onScrubStart: (() -> Unit)? = null
    var onScrubProgress: ((Long) -> Unit)? = null
    var onScrubEnd: ((Long) -> Unit)? = null

    private var isScrubbing = false
    private var scrubPositionMs = 0L

    private val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        alpha = 255
    }

    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        alpha = 255
    }

    private val thumbBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
        alpha = 255
    }

    private fun thumbMetricsForHeight(h: Float): Triple<Float, Float, Float> {
        val density = resources.displayMetrics.density
        val scale = (h / (16f * density)).coerceIn(0.28f, 1.50f)
        val ringWhite = (2.0f * density * scale).coerceAtLeast(1.0f)
        val ringOutline = (1.6f * density * scale).coerceAtLeast(0.9f)
        val ringHalfStroke = ringWhite * 0.5f + ringOutline
        val usableHalfH = (h * 0.5f - ringHalfStroke).coerceAtLeast(0.8f)
        // Match the 0.42f (8% outer inset) proportion of control icons when resting; allow subtle pop while scrubbing without clipping.
        val maxRadius = usableHalfH * (if (isScrubbing) 0.94f else 0.84f)
        val desiredRadius = (if (isScrubbing) 5.6f else 4.5f) * density * scale
        val thumbRadius = desiredRadius.coerceAtMost(maxRadius).coerceAtLeast(0.8f)
        return Triple(thumbRadius, ringWhite, ringOutline)
    }

    private fun trackPaddingPx(): Float {
        val density = resources.displayMetrics.density
        val (thumbRadius, ringWhite, ringOutline) = thumbMetricsForHeight(height.toFloat().coerceAtLeast(1f))
        val thumbOuterR = thumbRadius + ringWhite * 0.5f + ringOutline
        return maxOf(6f * density, thumbOuterR).coerceAtMost(width * 0.40f)
    }

    private fun computePositionFromX(x: Float): Long {
        val pad = trackPaddingPx()
        val usable = (width - pad * 2f).coerceAtLeast(1f)
        val fraction = ((x - pad) / usable).coerceIn(0f, 1f)
        return (durationMs * fraction).toLong()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || durationMs <= 0L) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                isScrubbing = true
                scrubPositionMs = computePositionFromX(event.x)
                onScrubStart?.invoke()
                onScrubProgress?.invoke(scrubPositionMs)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isScrubbing) return false
                scrubPositionMs = computePositionFromX(event.x)
                onScrubProgress?.invoke(scrubPositionMs)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!isScrubbing) return false
                val target = computePositionFromX(event.x)
                isScrubbing = false
                positionMs = target
                onScrubEnd?.invoke(target)
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isScrubbing = false
                onScrubEnd?.invoke(scrubPositionMs)
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 2f || h <= 1f) return

        val density = resources.displayMetrics.density
        val pad = trackPaddingPx()
        val cy = h / 2f
        val startX = pad
        val endX = (w - pad).coerceAtLeast(startX)
        val usable = endX - startX

        val displayPos = if (isScrubbing) scrubPositionMs else positionMs
        val fraction = if (durationMs > 0L) (displayPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        val progressX = startX + usable * fraction

        val scale = (h / (16f * density)).coerceIn(0.28f, 1.50f)
        val trackWhite = (1.6f * density * scale).coerceAtLeast(1.0f)
        val progWhite = (2.8f * density * scale).coerceAtLeast(1.6f)
        val outline = (1.7f * density * scale).coerceAtLeast(1.0f)

        blackPaint.strokeWidth = trackWhite + outline * 2f
        whitePaint.strokeWidth = trackWhite
        canvas.drawLine(startX, cy, endX, cy, blackPaint)
        canvas.drawLine(startX, cy, endX, cy, whitePaint)

        if (progressX > startX) {
            blackPaint.strokeWidth = progWhite + outline * 2f
            whitePaint.strokeWidth = progWhite
            canvas.drawLine(startX, cy, progressX, cy, blackPaint)
            canvas.drawLine(startX, cy, progressX, cy, whitePaint)
        }

        val (thumbRadius, ringWhite, ringOutline) = thumbMetricsForHeight(h)
        canvas.drawCircle(progressX, cy, thumbRadius + ringOutline * 0.5f, thumbBgPaint)
        blackPaint.strokeWidth = ringWhite + ringOutline * 2f
        whitePaint.strokeWidth = ringWhite
        canvas.drawCircle(progressX, cy, thumbRadius, blackPaint)
        canvas.drawCircle(progressX, cy, thumbRadius, whitePaint)
    }
}

/**
 * Tiny solid dot anchored flush at the very edge of an upper corner (~4.6dp total diameter).
 * Left corner: solid filled white dot to open the main UI.
 * Right corner: toggle dot — white when fixed (ON), gray when movable (OFF).
 */
class FixedCornerDotView(
    context: Context,
    private val alignLeft: Boolean = false,
    private val isHollow: Boolean = false,
) : View(context) {

    var isFixed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var contentAlpha: Int = 255
        set(value) {
            val clamped = value.coerceIn(0, 255)
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
        alpha = 255
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        alpha = 255
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        alpha = 255
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f || contentAlpha <= 0) return

        val density = resources.displayMetrics.density
        val dotRadius = (1.6f * density).coerceAtMost(min(w, h) * 0.28f).coerceAtLeast(1.3f)
        val strokePad = (0.7f * density).coerceAtLeast(0.6f)
        val cx = if (alignLeft) dotRadius + strokePad else w - dotRadius - strokePad
        val cy = dotRadius + strokePad

        val layerSave = if (contentAlpha < 255) {
            canvas.saveLayerAlpha(0f, 0f, w, h, contentAlpha)
        } else {
            -1
        }

        canvas.drawCircle(cx, cy, dotRadius + strokePad, outlinePaint)
        if (isHollow) {
            ringPaint.strokeWidth = (dotRadius * 0.62f).coerceAtLeast(1.0f)
            canvas.drawCircle(cx, cy, dotRadius * 0.72f, ringPaint)
        } else {
            dotPaint.color = if (alignLeft) {
                Color.WHITE
            } else {
                if (isFixed) Color.WHITE else 0xFF888888.toInt()
            }
            canvas.drawCircle(cx, cy, dotRadius, dotPaint)
        }

        if (layerSave != -1) {
            canvas.restoreToCount(layerSave)
        }
    }
}

/**
 * Lays out control icons at a fixed square size (matching control height) regardless of overlay width.
 * Widening or narrowing the overlay adjusts only the horizontal spacing between buttons.
 */
class ControlsRowLayout(context: Context) : ViewGroup(context) {

    var iconSizePx: Int = (26f * resources.displayMetrics.density).toInt()
        set(value) {
            val clamped = value.coerceAtLeast(10)
            if (field == clamped) return
            field = clamped
            requestLayout()
        }

    init {
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = resolveSize(iconSizePx, heightMeasureSpec)
        val iconDim = iconSizePx
        val childSpec = MeasureSpec.makeMeasureSpec(iconDim, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            getChildAt(i).measure(childSpec, childSpec)
        }
        val minContentW = iconDim * childCount
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(widthMeasureSpec)
        } else {
            resolveSize(minContentW, widthMeasureSpec)
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val count = childCount
        if (count == 0) return
        val availW = (r - l).coerceAtLeast(0)
        val availH = (b - t).coerceAtLeast(0)
        val iconDim = iconSizePx
        val top = ((availH - iconDim) / 2f).toInt()
        val bottom = top + iconDim
        val totalIconsW = iconDim * count

        if (count == 1) {
            val left = (availW - iconDim) / 2
            getChildAt(0).layout(left, top, left + iconDim, bottom)
            return
        }

        if (availW >= totalIconsW) {
            // Center each fixed-size icon inside its equal horizontal slot so only gaps grow/shrink.
            val slotW = availW.toFloat() / count.toFloat()
            for (i in 0 until count) {
                val centerX = slotW * (i + 0.5f)
                val left = (centerX - iconDim * 0.5f).toInt()
                getChildAt(i).layout(left, top, left + iconDim, bottom)
            }
        } else {
            // Narrower than total icon width: keep icon sizes fixed and distribute centers evenly inside bounds.
            val span = (availW - iconDim).coerceAtLeast(0).toFloat()
            val step = span / (count - 1).toFloat()
            for (i in 0 until count) {
                val left = (step * i).toInt()
                getChildAt(i).layout(left, top, left + iconDim, bottom)
            }
        }
    }
}
