package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.R
import kotlin.math.max

/**
 * Custom Canvas bar chart visualizing per-APDU round-trip latency (ms) and status.
 */
class ApduTimingChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var entries: List<ApduEntry> = emptyList()
    private val barRect = RectF()

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val avgLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        val dp = resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(5f * dp, 4f * dp), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
    }

    fun setEntries(apdus: List<ApduEntry>) {
        entries = apdus
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        val padL = 6f * dp
        val padR = 6f * dp
        val padT = 18f * dp
        val padB = 20f * dp

        val sepColor = ContextCompat.getColor(context, R.color.separator)
        val tertiary = ContextCompat.getColor(context, R.color.text_tertiary)
        val blue = ContextCompat.getColor(context, R.color.accent_blue)
        val green = ContextCompat.getColor(context, R.color.accent_green)
        val red = ContextCompat.getColor(context, R.color.accent_red)
        val amber = ContextCompat.getColor(context, R.color.accent_amber)

        val chartW = (width - padL - padR).coerceAtLeast(1f)
        val chartH = (height - padT - padB).coerceAtLeast(1f)
        val baselineY = padT + chartH

        // Baseline
        gridPaint.color = sepColor
        gridPaint.strokeWidth = 1f * dp
        canvas.drawLine(padL, baselineY, width - padR, baselineY, gridPaint)

        if (entries.isEmpty()) {
            labelPaint.color = tertiary
            labelPaint.textSize = 11f * dp
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("No APDU timings yet", width / 2f, padT + chartH / 2f, labelPaint)
            return
        }

        val maxMs = max(10L, entries.maxOf { it.durationMs.coerceAtLeast(1L) })
        val avgMs = entries.map { it.durationMs }.average()

        // Dashed average line
        val avgY = baselineY - ((avgMs.toFloat() / maxMs.toFloat()) * chartH).coerceIn(2f * dp, chartH)
        avgLinePaint.color = (blue and 0x00FFFFFF) or (0x88 shl 24)
        avgLinePaint.strokeWidth = 1.2f * dp
        canvas.drawLine(padL, avgY, width - padR, avgY, avgLinePaint)

        labelPaint.textSize = 9.5f * dp
        labelPaint.color = blue
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("avg ${avgMs.toInt()} ms · peak ${maxMs} ms", width - padR, 11f * dp, labelPaint)

        val count = entries.size
        val slotW = chartW / count.toFloat()
        val barW = (slotW * 0.62f).coerceIn(4f * dp, 24f * dp)
        val radius = barW * 0.35f

        entries.forEachIndexed { idx, entry ->
            val cx = padL + slotW * idx + slotW / 2f
            val ratio = (entry.durationMs.coerceAtLeast(1L).toFloat() / maxMs.toFloat()).coerceIn(0.06f, 1f)
            val barH = (chartH * ratio).coerceAtLeast(4f * dp)

            barPaint.color = when {
                entry.errorMessage != null -> red
                entry.label.startsWith("SELECT") || entry.label.startsWith("PEEK") -> blue
                entry.isSuccess -> green
                entry.sw == "6A82" || entry.sw == "6A83" -> (tertiary and 0x00FFFFFF) or (0x66 shl 24)
                else -> amber
            }

            barRect.set(cx - barW / 2f, baselineY - barH, cx + barW / 2f, baselineY)
            canvas.drawRoundRect(barRect, radius, radius, barPaint)

            // Index label on first, middle, and last bar if crowded
            val showLabel = count <= 12 || idx == 0 || idx == count - 1 || idx == count / 2
            if (showLabel) {
                labelPaint.color = tertiary
                labelPaint.textSize = 9f * dp
                labelPaint.textAlign = Paint.Align.CENTER
                canvas.drawText("${idx + 1}", cx, height - 4f * dp, labelPaint)
            }
        }
    }
}
