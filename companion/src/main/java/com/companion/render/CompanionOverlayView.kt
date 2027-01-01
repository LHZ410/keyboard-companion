package com.companion.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.companion.loader.HandSprite
import com.companion.loader.LoadedCharacterPack
import com.companion.protocol.ArmPhase
import com.companion.protocol.ArmState
import com.companion.protocol.CompanionAnchorPosition
import com.companion.protocol.CompanionExpression
import com.companion.protocol.CompanionFeedbackType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin

/**
 * Non-intercepting layered character overlay for Android IME keyboards.
 *
 * Implements the 9-layer Z-order, graceful fallback rendering, zero-allocation `onDraw`,
 * and idle `Choreographer` auto-stop specified in `keyboard_companion_spec.md` v1.0.
 */
class CompanionOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val sim = CompanionSimulation(density)
    private var pack: LoadedCharacterPack? = null

    private var anchorPosition: CompanionAnchorPosition = CompanionAnchorPosition.TOP_RIGHT
    private var horizontalFraction: Float? = null
    private var anchorLineY: Float = 0f
    private var edgeMarginPx: Float = dp(6f)
    private var dragMarginPx: Float? = null
    private var charScale: Float = 1f
    private var isDarkMode: Boolean = false
    private var isContentSuppressed: Boolean = false
    private var isDraggable: Boolean = true

    /** Invoked on ACTION_UP after the user drags the character horizontally (`0f..1f`). */
    var onPositionChanged: ((xFraction: Float) -> Unit)? = null

    // Touch-drag state (strictly limited to the character body above anchorLineY)
    private val touchSlop: Float = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var isPointerInCharacter = false
    private var isDragging = false
    private var dragDownX = 0f
    private var dragStartLeft = 0f

    // Cached render rect updated on layout/anchor changes (zero allocations in onDraw)
    private val renderRect = RectF()
    private val tempRect = RectF()
    private val tempPath = Path()
    private val clipPath = Path()

    // Reusable paints
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val armFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val armOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fallbackParticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fallbackExprPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sweatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7BC8FF")
        style = Paint.Style.FILL
    }
    private val comboTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF9B38")
        textSize = dp(14.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val comboEchoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFAE52")
        textSize = dp(17.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private var cachedParticleTintFilterPrimary: PorterDuffColorFilter? = null
    private var cachedParticleTintFilterSecondary: PorterDuffColorFilter? = null

    // Animation loop (stops automatically at idle / hidden for 0% CPU drain)
    private var isLoopRunning = false
    private var lastFrameNanos = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    private val idleBlinkRunnable = Runnable {
        if (shouldRender() && sim.triggerIdleBlink(SystemClock.uptimeMillis())) {
            startLoopIfNeeded()
        }
        scheduleNextIdleBlink()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isLoopRunning) return
            val dtMs = if (lastFrameNanos == 0L) {
                16.6f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000f).coerceIn(1f, 40f)
            }
            lastFrameNanos = frameTimeNanos

            val keepRunning = sim.step(dtMs, SystemClock.uptimeMillis())
            invalidate()

            if (keepRunning && shouldRender()) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                isLoopRunning = false
                lastFrameNanos = 0L
            }
        }
    }

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        setWillNotDraw(false)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event == null || !shouldRender() || !isDraggable || width <= 0 || renderRect.width() <= 0f) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isInsideDragHitBox(event.x, event.y)) {
                    isPointerInCharacter = false
                    isDragging = false
                    return false
                }
                isPointerInCharacter = true
                isDragging = false
                dragDownX = event.x
                dragStartLeft = renderRect.left
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isPointerInCharacter) return false
                val dx = event.x - dragDownX
                if (!isDragging && abs(dx) > touchSlop) {
                    isDragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    sim.leftArm.reset()
                    sim.rightArm.reset()
                    sim.syncRestPositionsIfIdle()
                }
                if (isDragging) {
                    val margin = effectiveDragMarginPx()
                    val frac = CompanionGeometry.leftToHorizontalFraction(
                        leftPx = dragStartLeft + dx,
                        overlayWidth = width.toFloat(),
                        sizePx = renderRect.width(),
                        dragMarginPx = margin
                    )
                    horizontalFraction = frac
                    recomputeGeometry()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isPointerInCharacter) return false
                val wasDragging = isDragging
                val finalFrac = horizontalFraction
                isPointerInCharacter = false
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasDragging) {
                    invalidate()
                    if (finalFrac != null) {
                        onPositionChanged?.invoke(finalFrac)
                    }
                }
                return true
            }
            else -> return isPointerInCharacter
        }
    }

    private fun isInsideDragHitBox(x: Float, y: Float): Boolean {
        val insetX = renderRect.width() * 0.14f
        val left = renderRect.left + insetX
        val right = renderRect.right - insetX
        val top = renderRect.top + renderRect.height() * 0.04f
        // Stop strictly at anchorLineY so taps on the top key row always pass through
        val bottom = anchorLineY
        return x in left..right && y in top..bottom
    }

    private fun effectiveDragMarginPx(): Float = dragMarginPx ?: edgeMarginPx

    /**
     * Crucial Android IME fix: default `View.getDefaultSize()` returns the full `AT_MOST` size
     * (entire screen height) when placed inside a `wrap_content` IME root `FrameLayout`.
     * Never let a transparent overlay expand its parent window beyond the keyboard height.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            suggestedMinimumHeight
        }
        setMeasuredDimension(w, h)
    }

    fun setPack(newPack: LoadedCharacterPack?) {
        pack = newPack
        if (newPack != null) {
            val ps = newPack.manifest.particles
            if (!ps.useOriginalColors) {
                cachedParticleTintFilterPrimary = PorterDuffColorFilter(ps.primaryTint, PorterDuff.Mode.SRC_IN)
                cachedParticleTintFilterSecondary = PorterDuffColorFilter(ps.secondaryTint, PorterDuff.Mode.SRC_IN)
            } else {
                cachedParticleTintFilterPrimary = null
                cachedParticleTintFilterSecondary = null
            }
        } else {
            cachedParticleTintFilterPrimary = null
            cachedParticleTintFilterSecondary = null
            stopLoop()
        }
        recomputeGeometry()
        syncVisibilityAndLoop()
        invalidate()
    }

    fun getPack(): LoadedCharacterPack? = pack

    fun setAnchorPosition(position: CompanionAnchorPosition) {
        if (anchorPosition == position) return
        anchorPosition = position
        if (position == CompanionAnchorPosition.OFF) {
            isPointerInCharacter = false
            isDragging = false
            sim.clearTransientState()
            stopLoop()
        }
        recomputeGeometry()
        syncVisibilityAndLoop()
        invalidate()
    }

    fun getAnchorPosition(): CompanionAnchorPosition = anchorPosition

    /**
     * Sets a custom horizontal position (`0f` = left edge, `1f` = right edge),
     * or `null` to snap back to the preset [anchorPosition] (`TOP_LEFT` / `TOP_RIGHT`).
     */
    fun setHorizontalFraction(fraction: Float?) {
        val clamped = fraction?.coerceIn(0f, 1f)
        if (horizontalFraction == clamped) return
        if (horizontalFraction != null && clamped != null && abs(horizontalFraction!! - clamped) <= 0.001f) return
        horizontalFraction = clamped
        recomputeGeometry()
        invalidate()
    }

    fun getHorizontalFraction(): Float? = horizontalFraction

    fun setDragBoundsMarginPx(marginPx: Float?) {
        dragMarginPx = marginPx
        recomputeGeometry()
        invalidate()
    }

    fun setDraggable(enabled: Boolean) {
        if (isDraggable == enabled) return
        isDraggable = enabled
        if (!enabled) {
            isPointerInCharacter = false
            isDragging = false
            invalidate()
        }
    }

    fun setAnchorLineY(yPx: Float) {
        if (abs(anchorLineY - yPx) <= 0.5f) return
        anchorLineY = yPx
        recomputeGeometry()
        invalidate()
    }

    fun setEdgeMarginPx(marginPx: Float) {
        if (abs(edgeMarginPx - marginPx) <= 0.5f) return
        edgeMarginPx = marginPx
        recomputeGeometry()
        invalidate()
    }

    fun setScale(scale: Float) {
        val clamped = scale.coerceIn(0.4f, 2.0f)
        if (abs(charScale - clamped) <= 0.01f) return
        charScale = clamped
        recomputeGeometry()
        invalidate()
    }

    fun setDarkMode(dark: Boolean) {
        if (isDarkMode == dark) return
        isDarkMode = dark
        invalidate()
    }

    /**
     * Anti-shoulder-surfing privacy mode: forces shy blindfold pose and suppresses all particles/strikes.
     */
    fun setPasswordMode(enabled: Boolean) {
        sim.setPasswordMode(enabled)
        if (enabled) {
            stopLoop()
        }
        invalidate()
    }

    /**
     * Suppresses rendering when host IME overlays (clipboard, tools, handwriting, hint bubbles) are visible.
     */
    fun setContentSuppressed(suppressed: Boolean) {
        if (isContentSuppressed == suppressed) return
        isContentSuppressed = suppressed
        if (suppressed) {
            isPointerInCharacter = false
            isDragging = false
            sim.clearTransientState()
            stopLoop()
            mainHandler.removeCallbacks(idleBlinkRunnable)
        } else {
            scheduleNextIdleBlink()
        }
        invalidate()
    }

    /**
     * Call on `ACTION_DOWN` of an actual key press. Coordinates are in this View's local space.
     */
    fun onKeyStrike(keyX: Float, keyY: Float, type: CompanionFeedbackType) {
        if (width == 0 || height == 0 || !shouldRender()) return
        sim.onKeyStrike(keyX, keyY, type, SystemClock.uptimeMillis())
        startLoopIfNeeded()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == View.VISIBLE && shouldRender()) {
            scheduleNextIdleBlink()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopLoop()
        mainHandler.removeCallbacks(idleBlinkRunnable)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE && shouldRender()) {
            scheduleNextIdleBlink()
        } else {
            stopLoop()
            mainHandler.removeCallbacks(idleBlinkRunnable)
            sim.resetForHide()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeGeometry()
    }

    private fun shouldRender(): Boolean {
        return pack != null &&
            pack?.isRecycled == false &&
            anchorPosition != CompanionAnchorPosition.OFF &&
            !isContentSuppressed
    }

    private fun syncVisibilityAndLoop() {
        if (shouldRender() && windowVisibility == View.VISIBLE) {
            scheduleNextIdleBlink()
        } else {
            stopLoop()
            mainHandler.removeCallbacks(idleBlinkRunnable)
        }
    }

    private fun recomputeGeometry() {
        val loaded = pack ?: return
        if (width <= 0) return

        val m = loaded.manifest
        val rect = CompanionGeometry.computeRenderRect(
            overlayWidth = width.toFloat(),
            anchorLineY = anchorLineY,
            position = anchorPosition,
            display = m.display,
            density = density,
            scale = charScale,
            edgeMarginPx = edgeMarginPx,
            horizontalFraction = horizontalFraction,
            dragMarginPx = effectiveDragMarginPx()
        )
        renderRect.set(rect.left, rect.top, rect.right, rect.bottom)

        val s = renderRect.width()
        val a = m.anchors
        sim.centerX = renderRect.centerX()
        sim.centerY = renderRect.centerY()
        sim.shoulderLeftX = renderRect.left + a.shoulderLeft.x * s
        sim.shoulderLeftY = renderRect.top + a.shoulderLeft.y * s
        sim.shoulderRightX = renderRect.left + a.shoulderRight.x * s
        sim.shoulderRightY = renderRect.top + a.shoulderRight.y * s
        sim.restLeftX = renderRect.left + a.handRestLeft.pivotX * s
        sim.restLeftY = renderRect.top + a.handRestLeft.pivotY * s
        sim.restRightX = renderRect.left + a.handRestRight.pivotX * s
        sim.restRightY = renderRect.top + a.handRestRight.pivotY * s
        sim.syncRestPositionsIfIdle()
    }

    private fun startLoopIfNeeded() {
        if (!isLoopRunning && isAttachedToWindow && shouldRender()) {
            isLoopRunning = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun stopLoop() {
        if (isLoopRunning) {
            isLoopRunning = false
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
    }

    private fun scheduleNextIdleBlink() {
        mainHandler.removeCallbacks(idleBlinkRunnable)
        if (!shouldRender()) return
        mainHandler.postDelayed(idleBlinkRunnable, sim.nextBlinkDelayMs())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val loaded = pack ?: return
        if (loaded.isRecycled || width == 0 || height == 0 || !shouldRender()) return
        if (renderRect.width() <= 0f) recomputeGeometry()

        // Layer 1: Particle pool across keyboard
        drawParticles(canvas, loaded)

        // Layer 2: Combo popup (×30 / ×50 / ×100)
        drawComboPopup(canvas, loaded)

        // Subtle tactile lift while the user drags the character along the keyboard edge
        val lift = if (isDragging) 1.06f else 1f
        if (isDragging) {
            canvas.save()
            canvas.scale(lift, lift, renderRect.centerX(), anchorLineY)
        }

        val expr = sim.expression
        val isShy = sim.isPasswordMode || expr == CompanionExpression.PASSWORD_SHY
        val hideArmsOnShy = isShy && loaded.manifest.expressions.hideArmsOnShy

        // Layer 3: Active elastic Bezier arms behind body
        if (!hideArmsOnShy) {
            if (sim.leftArm.isAnimating()) drawElasticArm(canvas, loaded, sim.leftArm)
            if (sim.rightArm.isAnimating()) drawElasticArm(canvas, loaded, sim.rightArm)
        }

        // Layer 4: Static resting hands behind body when idle
        if (!isShy) {
            if (!sim.leftArm.isAnimating() && loaded.handLeft != null && !loaded.handLeft.isRecycled) {
                canvas.drawBitmap(loaded.handLeft, null, renderRect, bitmapPaint)
            }
            if (!sim.rightArm.isAnimating() && loaded.handRight != null && !loaded.handRight.isRecycled) {
                canvas.drawBitmap(loaded.handRight, null, renderRect, bitmapPaint)
            }
        }

        // Layer 5: Character body
        if (!loaded.body.isRecycled) {
            canvas.drawBitmap(loaded.body, null, renderRect, bitmapPaint)
        }

        // Layer 6: Eye whites + clipped translated pupils
        val exprSpec = loaded.manifest.expressions
        val hideBaseEyes = (expr == CompanionExpression.BLINK && loaded.hasBlinkOverlay && exprSpec.hideBaseEyesOnBlink) ||
            (expr == CompanionExpression.ANGRY_DELETE && loaded.hasAngryOverlay && exprSpec.hideBaseEyesOnAngry) ||
            (isShy && loaded.hasShyOverlay && exprSpec.hideBaseEyesOnShy)

        if (!hideBaseEyes && loaded.eyeWhite != null && !loaded.eyeWhite.isRecycled) {
            canvas.drawBitmap(loaded.eyeWhite, null, renderRect, bitmapPaint)
            drawTrackedPupil(canvas, loaded.pupilLeft, loaded.manifest.anchors.eyeLeft)
            drawTrackedPupil(canvas, loaded.pupilRight, loaded.manifest.anchors.eyeRight)
        }

        // Layer 7a: Blink / Angry expressions (underneath foreground accessories like eyeglasses)
        when (expr) {
            CompanionExpression.BLINK -> {
                if (loaded.exprBlink != null && !loaded.exprBlink.isRecycled) {
                    canvas.drawBitmap(loaded.exprBlink, null, renderRect, bitmapPaint)
                } else {
                    drawFallbackBlink(canvas, loaded)
                }
            }
            CompanionExpression.ANGRY_DELETE -> {
                if (loaded.exprAngry != null && !loaded.exprAngry.isRecycled) {
                    canvas.drawBitmap(loaded.exprAngry, null, renderRect, bitmapPaint)
                } else {
                    drawFallbackAngryBrows(canvas, loaded)
                }
            }
            else -> {}
        }

        // Layer 7b: Optional foreground layer (e.g., round eyeglasses worn over tracked eyes)
        if (loaded.foreground != null && !loaded.foreground.isRecycled) {
            canvas.drawBitmap(loaded.foreground, null, renderRect, bitmapPaint)
        }

        // Layer 7c: Password shy overlay (hands cover OUTSIDE eyeglasses)
        if (expr == CompanionExpression.PASSWORD_SHY) {
            if (loaded.exprShy != null && !loaded.exprShy.isRecycled) {
                canvas.drawBitmap(loaded.exprShy, null, renderRect, bitmapPaint)
            } else {
                drawFallbackShyArms(canvas, loaded)
            }
        }

        // Layer 8: Active rotated hand sprites at Bezier tips
        if (!hideArmsOnShy) {
            if (sim.leftArm.isAnimating()) drawHandTip(canvas, loaded, sim.leftArm)
            if (sim.rightArm.isAnimating()) drawHandTip(canvas, loaded, sim.rightArm)
        }

        // Layer 9: Fast-typing sweat drops
        drawSweatDrops(canvas, loaded)

        if (isDragging) {
            canvas.restore()
        }
    }

    private fun drawTrackedPupil(
        canvas: Canvas,
        pupil: Bitmap?,
        eye: com.companion.protocol.EyeAnchorSpec
    ) {
        if (pupil == null || pupil.isRecycled) return
        val s = renderRect.width()
        val cx = renderRect.left + eye.x * s
        val cy = renderRect.top + eye.y * s
        val rx = eye.clipRx * s
        val ry = eye.clipRy * s
        val dx = sim.gazeCurrentX * eye.maxShiftX * s
        val dy = sim.gazeCurrentY * eye.maxShiftY * s

        canvas.save()
        if (rx > 0f && ry > 0f) {
            clipPath.reset()
            clipPath.addOval(cx - rx, cy - ry, cx + rx, cy + ry, Path.Direction.CW)
            canvas.clipPath(clipPath)
        }
        canvas.translate(dx, dy)
        canvas.drawBitmap(pupil, null, renderRect, bitmapPaint)
        canvas.restore()
    }

    private fun drawElasticArm(canvas: Canvas, loaded: LoadedCharacterPack, arm: ArmState) {
        val m = loaded.manifest.arm
        val anchorX = if (arm.isRight) sim.shoulderRightX else sim.shoulderLeftX
        val anchorY = if (arm.isRight) sim.shoulderRightY else sim.shoulderLeftY
        val fillColor = if (arm.isRight) m.rightColor else m.leftColor
        val fillW = dp(m.strokeDp) * charScale
        val outlineW = fillW + dp(m.outlineWidthDp * 2f) * charScale

        tempPath.reset()
        tempPath.moveTo(anchorX, anchorY)
        if (arm.phase == ArmPhase.RETRACTING) {
            tempPath.quadTo(arm.ctrlX, arm.ctrlY, arm.tipX, arm.tipY)
        } else {
            tempPath.lineTo(arm.tipX, arm.tipY)
        }

        armOutlinePaint.color = m.outlineColor
        armOutlinePaint.strokeWidth = outlineW
        canvas.drawPath(tempPath, armOutlinePaint)

        armFillPaint.color = fillColor
        armFillPaint.strokeWidth = fillW
        canvas.drawPath(tempPath, armFillPaint)
    }

    private fun drawHandTip(canvas: Canvas, loaded: LoadedCharacterPack, arm: ArmState) {
        val sprite: HandSprite = (if (arm.isRight) loaded.handRightSprite else loaded.handLeftSprite) ?: return
        if (sprite.bitmap.isRecycled) return

        val anchorX = if (arm.isRight) sim.shoulderRightX else sim.shoulderLeftX
        val anchorY = if (arm.isRight) sim.shoulderRightY else sim.shoulderLeftY
        val tanX: Float
        val tanY: Float
        if (arm.phase == ArmPhase.RETRACTING) {
            tanX = arm.tipX - arm.ctrlX
            tanY = arm.tipY - arm.ctrlY
        } else {
            tanX = arm.tipX - anchorX
            tanY = arm.tipY - anchorY
        }
        val rotDeg = CompanionGeometry.computeHandRotationDeg(tanX, tanY)
        val handAnchor = if (arm.isRight) loaded.manifest.anchors.handRestRight else loaded.manifest.anchors.handRestLeft
        val scaledCanvas = renderRect.width() * handAnchor.drawSizeScale

        val left = sprite.offsetFromPivotLeftNorm * scaledCanvas
        val top = sprite.offsetFromPivotTopNorm * scaledCanvas
        val right = left + sprite.widthNorm * scaledCanvas
        val bottom = top + sprite.heightNorm * scaledCanvas
        tempRect.set(left, top, right, bottom)

        canvas.save()
        canvas.translate(arm.tipX, arm.tipY)
        canvas.rotate(rotDeg)
        canvas.drawBitmap(sprite.bitmap, null, tempRect, bitmapPaint)
        canvas.restore()
    }

    private fun drawFallbackBlink(canvas: Canvas, loaded: LoadedCharacterPack) {
        val s = renderRect.width()
        val a = loaded.manifest.anchors
        fallbackExprPaint.color = loaded.manifest.arm.outlineColor
        fallbackExprPaint.strokeWidth = dp(1.8f) * charScale
        for (eye in arrayOf(a.eyeLeft, a.eyeRight)) {
            val cx = renderRect.left + eye.x * s
            val cy = renderRect.top + eye.y * s
            val rx = eye.clipRx * s * 0.9f
            tempRect.set(cx - rx, cy - rx * 0.35f, cx + rx, cy + rx * 0.35f)
            canvas.drawArc(tempRect, 15f, 150f, false, fallbackExprPaint)
        }
    }

    private fun drawFallbackAngryBrows(canvas: Canvas, loaded: LoadedCharacterPack) {
        val s = renderRect.width()
        val a = loaded.manifest.anchors
        fallbackExprPaint.color = loaded.manifest.arm.outlineColor
        fallbackExprPaint.strokeWidth = dp(2.0f) * charScale

        val lx = renderRect.left + a.eyeLeft.x * s
        val ly = renderRect.top + a.eyeLeft.y * s
        val lrx = a.eyeLeft.clipRx * s
        canvas.drawLine(lx - lrx, ly - lrx * 0.7f, lx + lrx * 0.9f, ly - lrx * 0.1f, fallbackExprPaint)

        val rx = renderRect.left + a.eyeRight.x * s
        val ry = renderRect.top + a.eyeRight.y * s
        val rrx = a.eyeRight.clipRx * s
        canvas.drawLine(rx + rrx, ry - rrx * 0.7f, rx - rrx * 0.9f, ry - rrx * 0.1f, fallbackExprPaint)
    }

    /**
     * Graceful fallback when `expr_shy.webp` is omitted: raises both procedural arms
     * (and hand sprites if available) straight over the eye anchors.
     */
    private fun drawFallbackShyArms(canvas: Canvas, loaded: LoadedCharacterPack) {
        val s = renderRect.width()
        val a = loaded.manifest.anchors
        val m = loaded.manifest.arm
        val fillW = dp(m.strokeDp) * charScale
        val outlineW = fillW + dp(m.outlineWidthDp * 2f) * charScale

        val sides = arrayOf(
            Triple(sim.shoulderLeftX, sim.shoulderLeftY, a.eyeLeft),
            Triple(sim.shoulderRightX, sim.shoulderRightY, a.eyeRight)
        )
        for (i in sides.indices) {
            val isRight = i == 1
            val (sx, sy, eye) = sides[i]
            val ex = renderRect.left + eye.x * s
            val ey = renderRect.top + eye.y * s

            armOutlinePaint.color = m.outlineColor
            armOutlinePaint.strokeWidth = outlineW
            canvas.drawLine(sx, sy, ex, ey, armOutlinePaint)

            armFillPaint.color = if (isRight) m.rightColor else m.leftColor
            armFillPaint.strokeWidth = fillW
            canvas.drawLine(sx, sy, ex, ey, armFillPaint)

            val sprite = if (isRight) loaded.handRightSprite else loaded.handLeftSprite
            if (sprite != null && !sprite.bitmap.isRecycled) {
                val rotDeg = CompanionGeometry.computeHandRotationDeg(ex - sx, ey - sy)
                val handAnchor = if (isRight) a.handRestRight else a.handRestLeft
                val scaledCanvas = s * handAnchor.drawSizeScale
                val left = sprite.offsetFromPivotLeftNorm * scaledCanvas
                val top = sprite.offsetFromPivotTopNorm * scaledCanvas
                tempRect.set(left, top, left + sprite.widthNorm * scaledCanvas, top + sprite.heightNorm * scaledCanvas)
                canvas.save()
                canvas.translate(ex, ey)
                canvas.rotate(rotDeg)
                canvas.drawBitmap(sprite.bitmap, null, tempRect, bitmapPaint)
                canvas.restore()
            }
        }
    }

    private fun drawParticles(canvas: Canvas, loaded: LoadedCharacterPack) {
        val ps = loaded.manifest.particles
        val bmp = loaded.particle
        val useBmp = bmp != null && !bmp.isRecycled
        val half = dp(ps.sizeDp * 0.5f) * charScale

        for (i in sim.particles.indices) {
            val p = sim.particles[i]
            if (!p.active || p.alpha <= 0.01f) continue

            val s = p.baseScale * (0.85f + 0.15f * p.alpha)
            val alpha = (p.alpha * 235f).toInt().coerceIn(0, 255)

            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.rotationDeg)
            canvas.scale(s, s)

            if (useBmp) {
                particlePaint.alpha = alpha
                particlePaint.colorFilter = if (i % 2 == 0) cachedParticleTintFilterPrimary else cachedParticleTintFilterSecondary
                tempRect.set(-half, -half, half, half)
                canvas.drawBitmap(bmp!!, null, tempRect, particlePaint)
            } else {
                fallbackParticlePaint.color = if (i % 2 == 0) ps.primaryTint else ps.secondaryTint
                fallbackParticlePaint.alpha = alpha
                tempPath.reset()
                val outer = half
                val inner = half * 0.36f
                tempPath.moveTo(0f, -outer)
                tempPath.lineTo(inner, -inner)
                tempPath.lineTo(outer, 0f)
                tempPath.lineTo(inner, inner)
                tempPath.lineTo(0f, outer)
                tempPath.lineTo(-inner, inner)
                tempPath.lineTo(-outer, 0f)
                tempPath.lineTo(-inner, -inner)
                tempPath.close()
                canvas.drawPath(tempPath, fallbackParticlePaint)
            }

            canvas.restore()
        }
    }

    private fun drawSweatDrops(canvas: Canvas, loaded: LoadedCharacterPack) {
        val s = renderRect.width()
        val a = loaded.manifest.anchors
        for (drop in sim.sweatDrops) {
            if (!drop.active) continue
            val t = (drop.ageMs / drop.lifeMs).coerceIn(0f, 1f)
            sweatPaint.alpha = (sin(t * PI).toFloat() * 235f).toInt().coerceIn(0, 255)

            val origin = if (drop.side < 0) a.sweatOriginLeft else a.sweatOriginRight
            val sx = renderRect.left + origin.x * s + drop.offsetX
            val sy = renderRect.top + origin.y * s + drop.offsetY
            val angleDeg = (atan2(drop.vy.toDouble(), drop.vx.toDouble()) * 180.0 / PI).toFloat() - 90f

            canvas.save()
            canvas.translate(sx, sy)
            canvas.rotate(angleDeg * 0.25f)
            canvas.scale(drop.scale, drop.scale)
            tempPath.reset()
            tempPath.moveTo(0f, -dp(4.2f))
            tempPath.quadTo(dp(3.0f), dp(0.6f), 0f, dp(3.0f))
            tempPath.quadTo(-dp(3.0f), dp(0.6f), 0f, -dp(4.2f))
            tempPath.close()
            canvas.drawPath(tempPath, sweatPaint)
            canvas.restore()
        }
    }

    private fun drawComboPopup(canvas: Canvas, loaded: LoadedCharacterPack) {
        val popup = sim.comboPopup
        if (!popup.active) return
        val t = (popup.ageMs / popup.lifeMs).coerceIn(0f, 1f)
        val s = renderRect.width()
        val ca = loaded.manifest.anchors.comboAnchor
        // Flip combo side toward keyboard center based on live horizontal position
        val onLeftHalf = renderRect.centerX() < width * 0.5f
        val normX = if (onLeftHalf) (1f - ca.x) else ca.x
        val baseX = renderRect.left + normX * s
        val baseY = renderRect.top + ca.y * s - dp(12f) * t

        val popScale = if (t < 0.18f) {
            val k = t / 0.18f
            0.65f + 0.50f * sin(k * PI * 0.65).toFloat()
        } else {
            1.0f
        }
        val mainAlpha = if (t > 0.55f) ((1f - (t - 0.55f) / 0.45f) * 255f).toInt().coerceIn(0, 255) else 255

        if (t < 0.35f) {
            val echoT = t / 0.35f
            comboEchoPaint.alpha = ((1f - echoT) * 185f).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(baseX, baseY - dp(2f) - dp(6f) * echoT)
            val es = 1.0f + 0.25f * echoT
            canvas.scale(es, es)
            canvas.drawText(popup.echoText, 0f, 0f, comboEchoPaint)
            canvas.restore()
        }

        comboTextPaint.alpha = mainAlpha
        canvas.save()
        canvas.translate(baseX, baseY)
        canvas.scale(popScale, popScale)
        canvas.drawText(popup.text, 0f, 0f, comboTextPaint)
        canvas.restore()
    }
}
