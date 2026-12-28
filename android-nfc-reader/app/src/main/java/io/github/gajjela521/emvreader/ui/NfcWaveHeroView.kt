package io.github.gajjela521.emvreader.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import io.github.gajjela521.emvreader.R

/**
 * Apple Pay-inspired animated contactless NFC radar & status emblem.
 * Draws concentric pulsing RF waves around a crisp center icon that adapts to reader state.
 */
class NfcWaveHeroView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { READY, READING, SUCCESS, WARNING, ERROR }

    var state: State = State.READY
        set(value) {
            if (field != value) {
                field = value
                updateAnimationSpeed()
                invalidate()
            }
        }

    private var pulseProgress = 0f
    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            pulseProgress = it.animatedValue as Float
            invalidate()
        }
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastGlowColor = 0
    private var lastGlowCx = -1f
    private var lastGlowCy = -1f
    private var lastGlowRadius = -1f
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val centerCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val centerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cardRect = RectF()
    private val waveArcRect = RectF()
    private val checkPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!pulseAnimator.isStarted) pulseAnimator.start()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    private fun updateAnimationSpeed() {
        pulseAnimator.duration = when (state) {
            State.READING -> 1100L
            State.READY -> 2600L
            else -> 3200L
        }
    }

    private fun accentColor(): Int = when (state) {
        State.READY, State.READING -> ContextCompat.getColor(context, R.color.accent_blue)
        State.SUCCESS -> ContextCompat.getColor(context, R.color.accent_green)
        State.WARNING -> ContextCompat.getColor(context, R.color.accent_amber)
        State.ERROR -> ContextCompat.getColor(context, R.color.accent_red)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxRadius = (minOf(width, height) * 0.46f).coerceAtLeast(1f)
        val centerRadius = maxRadius * 0.40f
        val accent = accentColor()
        val dp = resources.displayMetrics.density

        // Soft ambient radial glow behind center emblem
        val glowAlpha = if (state == State.READING) 68 else 40
        val glowColor = (accent and 0x00FFFFFF) or (glowAlpha shl 24)
        val glowChanged = glowColor != lastGlowColor || maxRadius != lastGlowRadius
        val centerChanged = cx != lastGlowCx || cy != lastGlowCy
        if (glowChanged || centerChanged) {
            lastGlowColor = glowColor
            lastGlowCx = cx
            lastGlowCy = cy
            lastGlowRadius = maxRadius
            glowPaint.shader = RadialGradient(
                cx, cy, maxRadius,
                intArrayOf(glowColor, 0x00000000),
                floatArrayOf(0.25f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, maxRadius, glowPaint)

        // Concentric pulsing RF rings (3 staggered waves)
        val ringCount = if (state == State.ERROR) 1 else 3
        for (i in 0 until ringCount) {
            val phase = (pulseProgress + i / ringCount.toFloat()) % 1f
            val radius = centerRadius + (maxRadius - centerRadius) * phase
            val fade = (1f - phase)
            val baseAlpha = if (state == State.READING) 170 else 105
            ringPaint.color = (accent and 0x00FFFFFF) or (((baseAlpha * fade * fade).toInt()) shl 24)
            ringPaint.strokeWidth = (2.2f * dp) * (0.6f + 0.4f * fade)
            canvas.drawCircle(cx, cy, radius, ringPaint)
        }

        // Center glossy circle
        val bgCard = ContextCompat.getColor(context, R.color.bg_card)
        centerCirclePaint.color = bgCard
        canvas.drawCircle(cx, cy, centerRadius, centerCirclePaint)

        centerBorderPaint.color = (accent and 0x00FFFFFF) or (0x44 shl 24)
        centerBorderPaint.strokeWidth = 1.5f * dp
        canvas.drawCircle(cx, cy, centerRadius, centerBorderPaint)

        // Draw crisp center symbol
        iconPaint.color = accent
        iconPaint.strokeWidth = 2.4f * dp

        when (state) {
            State.SUCCESS -> {
                // Crisp checkmark
                val r = centerRadius * 0.42f
                checkPath.reset()
                checkPath.moveTo(cx - r * 0.72f, cy + r * 0.05f)
                checkPath.lineTo(cx - r * 0.16f, cy + r * 0.62f)
                checkPath.lineTo(cx + r * 0.80f, cy - r * 0.50f)
                iconPaint.strokeWidth = 3.2f * dp
                canvas.drawPath(checkPath, iconPaint)
            }
            State.WARNING, State.ERROR -> {
                // Exclamation mark inside emblem
                val r = centerRadius * 0.42f
                iconPaint.strokeWidth = 3.0f * dp
                canvas.drawLine(cx, cy - r * 0.65f, cx, cy + r * 0.22f, iconPaint)
                canvas.drawPoint(cx, cy + r * 0.65f, iconPaint)
            }
            State.READY, State.READING -> {
                // Stylized contactless card + NFC waves
                val w = centerRadius * 0.92f
                val h = w * 0.66f
                cardRect.set(cx - w * 0.56f, cy - h * 0.46f, cx + w * 0.34f, cy + h * 0.54f)
                canvas.drawRoundRect(cardRect, 4.5f * dp, 4.5f * dp, iconPaint)

                // Magnetic / chip hint line inside mini card
                val lineY = cardRect.top + cardRect.height() * 0.34f
                canvas.drawLine(cardRect.left + 3 * dp, lineY, cardRect.right - 3 * dp, lineY, iconPaint)

                // Contactless waves at top-right of mini card
                val waveCx = cardRect.right - 2 * dp
                val waveCy = cardRect.top - 1 * dp
                for (arcIdx in 1..3) {
                    val arcR = arcIdx * 4.8f * dp
                    waveArcRect.set(waveCx - arcR, waveCy - arcR, waveCx + arcR, waveCy + arcR)
                    canvas.drawArc(waveArcRect, -65f, 70f, false, iconPaint)
                }
            }
        }
    }
}
