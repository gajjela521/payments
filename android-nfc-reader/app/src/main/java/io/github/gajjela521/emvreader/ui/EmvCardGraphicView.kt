package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import io.github.gajjela521.emvreader.emv.CardInfo
import kotlin.math.roundToInt

/**
 * Custom Canvas-rendered payment card inspired by Apple Wallet.
 * Draws an ISO 7810 ID-1 proportioned card with metallic shading, EMV chip,
 * contactless wave symbol, network emblem, masked PAN, expiry, and cardholder name.
 */
class EmvCardGraphicView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Network { VISA, MASTERCARD, AMEX, DISCOVER, GENERIC }

    private var network: Network = Network.GENERIC
    private var appTitle: String = "CONTACTLESS CARD"
    private var panText: String = "••••  ••••  ••••  ••••"
    private var expiryText: String = "••/••"
    private var holderText: String = "CARDHOLDER"
    private var isPlaceholder: Boolean = true

    private val cardRect = RectF()
    private val chipRect = RectF()
    private val waveRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(140, 92, 68, 22)
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(215, 255, 255, 255)
    }
    private val labelSmallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 255, 255, 255)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 255, 255)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val panPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.MONOSPACE
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(245, 255, 255, 255)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val networkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.RIGHT
    }

    fun bind(info: CardInfo?, showFullPan: Boolean = true) {
        if (info == null) {
            isPlaceholder = true
            network = Network.GENERIC
            appTitle = "EMV STATIC INSPECTOR"
            panText = "••••  ••••  ••••  ••••"
            expiryText = "••/••"
            holderText = "TAP CARD TO READ"
        } else {
            isPlaceholder = false
            network = detectNetwork(info)
            appTitle = (info.appLabel ?: defaultNetworkName(network)).uppercase()
            panText = if (showFullPan) formatGroupedFullPan(info.pan) else formatGroupedPan(info.pan)
            expiryText = info.formattedExpiry() ?: "NOT EXPOSED"
            holderText = (info.formattedDisplayName() ?: "NAME NOT EXPOSED").uppercase()
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val idealHeight = (width / 1.62f).roundToInt()
        val resolvedHeight = resolveSize(idealHeight, heightMeasureSpec)
        setMeasuredDimension(width, resolvedHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        val pad = 2f * dp
        cardRect.set(pad, pad, width - pad, height - pad)
        val corner = 20f * dp

        drawCardSurface(canvas, corner, dp)

        val insetX = cardRect.left + 22f * dp
        val insetRight = cardRect.right - 22f * dp
        drawHeaderRow(canvas, insetX, insetRight, dp)
        drawEmvChip(canvas, insetX, dp)
        drawCardFields(canvas, insetX, dp)
        drawNetworkMark(canvas, insetRight, cardRect.bottom - 24f * dp, dp)
    }

    private fun drawCardSurface(canvas: Canvas, corner: Float, dp: Float) {
        val colors = when (network) {
            Network.VISA -> intArrayOf(
                Color.parseColor("#0B1B3B"),
                Color.parseColor("#183E7A"),
                Color.parseColor("#0F244D")
            )
            Network.MASTERCARD -> intArrayOf(
                Color.parseColor("#16161A"),
                Color.parseColor("#2A2A32"),
                Color.parseColor("#121216")
            )
            Network.AMEX -> intArrayOf(
                Color.parseColor("#133834"),
                Color.parseColor("#266059"),
                Color.parseColor("#102B28")
            )
            Network.DISCOVER -> intArrayOf(
                Color.parseColor("#231D1A"),
                Color.parseColor("#543A28"),
                Color.parseColor("#1E1815")
            )
            Network.GENERIC -> intArrayOf(
                Color.parseColor("#1C1C1E"),
                Color.parseColor("#323236"),
                Color.parseColor("#18181A")
            )
        }
        bgPaint.shader = LinearGradient(
            cardRect.left, cardRect.top,
            cardRect.right, cardRect.bottom,
            colors,
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardRect, corner, corner, bgPaint)

        sheenPaint.shader = LinearGradient(
            cardRect.left, cardRect.top,
            cardRect.width() * 0.72f, cardRect.height() * 0.85f,
            intArrayOf(
                Color.argb(38, 255, 255, 255),
                Color.argb(8, 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardRect, corner, corner, sheenPaint)

        borderPaint.color = Color.argb(46, 255, 255, 255)
        borderPaint.strokeWidth = 1f * dp
        canvas.drawRoundRect(cardRect, corner, corner, borderPaint)
    }

    private fun drawHeaderRow(canvas: Canvas, insetX: Float, insetRight: Float, dp: Float) {
        val topY = cardRect.top + 22f * dp
        titlePaint.textSize = 13.5f * dp
        titlePaint.letterSpacing = 0.08f
        val maxTitleWidth = cardRect.width() - 96f * dp
        var displayTitle = appTitle
        if (titlePaint.measureText(displayTitle) > maxTitleWidth) {
            while (displayTitle.length > 4 && titlePaint.measureText("$displayTitle…") > maxTitleWidth) {
                displayTitle = displayTitle.dropLast(1)
            }
            displayTitle = "$displayTitle…"
        }
        canvas.drawText(displayTitle, insetX, topY + 11f * dp, titlePaint)
        drawContactlessSymbol(canvas, insetRight - 14f * dp, topY + 7f * dp, dp)
    }

    private fun drawEmvChip(canvas: Canvas, insetX: Float, dp: Float) {
        val chipW = 42f * dp
        val chipH = 31f * dp
        val chipTop = cardRect.top + cardRect.height() * 0.27f
        chipRect.set(insetX, chipTop, insetX + chipW, chipTop + chipH)
        chipPaint.shader = LinearGradient(
            chipRect.left, chipRect.top,
            chipRect.right, chipRect.bottom,
            intArrayOf(
                Color.parseColor("#F3DDA0"),
                Color.parseColor("#D4AF5A"),
                Color.parseColor("#B88E36")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(chipRect, 6f * dp, 6f * dp, chipPaint)

        chipLinePaint.strokeWidth = 1f * dp
        val midX = chipRect.centerX()
        val thirdY1 = chipRect.top + chipH * 0.34f
        val thirdY2 = chipRect.top + chipH * 0.66f
        canvas.drawLine(chipRect.left + 2f * dp, thirdY1, chipRect.right - 2f * dp, thirdY1, chipLinePaint)
        canvas.drawLine(chipRect.left + 2f * dp, thirdY2, chipRect.right - 2f * dp, thirdY2, chipLinePaint)
        val leftBarX = midX - 5f * dp
        val rightBarX = midX + 5f * dp
        canvas.drawLine(leftBarX, chipRect.top + 2f * dp, leftBarX, chipRect.bottom - 2f * dp, chipLinePaint)
        canvas.drawLine(rightBarX, chipRect.top + 2f * dp, rightBarX, chipRect.bottom - 2f * dp, chipLinePaint)
    }

    private fun drawCardFields(canvas: Canvas, insetX: Float, dp: Float) {
        val panY = cardRect.top + cardRect.height() * 0.62f
        val panSize = if (panText.length > 24) 15.5f * dp else 18.5f * dp
        panPaint.textSize = panSize
        panPaint.letterSpacing = 0.06f
        panPaint.alpha = if (isPlaceholder) 130 else 255
        canvas.drawText(panText, insetX, panY, panPaint)

        val labelY = cardRect.bottom - 38f * dp
        val valY = cardRect.bottom - 20f * dp
        labelSmallPaint.textSize = 9.5f * dp
        labelSmallPaint.letterSpacing = 0.1f
        valuePaint.textSize = 13f * dp
        valuePaint.letterSpacing = 0.04f

        canvas.drawText("CARDHOLDER", insetX, labelY, labelSmallPaint)
        canvas.drawText(holderText.take(20), insetX, valY, valuePaint)

        val expX = cardRect.left + cardRect.width() * 0.56f
        canvas.drawText("EXPIRES", expX, labelY, labelSmallPaint)
        canvas.drawText(expiryText, expX, valY, valuePaint)
    }

    private fun drawContactlessSymbol(canvas: Canvas, cx: Float, cy: Float, dp: Float) {
        wavePaint.strokeWidth = 2.0f * dp
        for (i in 1..4) {
            val r = i * 4.2f * dp
            waveRect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(waveRect, -42f, 84f, false, wavePaint)
        }
    }

    private fun drawNetworkMark(canvas: Canvas, rightX: Float, centerY: Float, dp: Float) {
        when (network) {
            Network.MASTERCARD -> {
                val r = 11.5f * dp
                val overlap = 7f * dp
                badgePaint.color = Color.argb(235, 235, 0, 27)
                canvas.drawCircle(rightX - r - overlap * 1.4f, centerY, r, badgePaint)
                badgePaint.color = Color.argb(225, 247, 158, 27)
                canvas.drawCircle(rightX - r, centerY, r, badgePaint)
            }
            Network.VISA -> {
                networkPaint.textSize = 18f * dp
                networkPaint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)
                canvas.drawText("VISA", rightX, centerY + 6f * dp, networkPaint)
            }
            Network.AMEX -> {
                networkPaint.textSize = 13f * dp
                networkPaint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                canvas.drawText("AMEX", rightX, centerY + 5f * dp, networkPaint)
            }
            Network.DISCOVER -> {
                networkPaint.textSize = 12f * dp
                networkPaint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                canvas.drawText("DISCOVER", rightX, centerY + 4f * dp, networkPaint)
            }
            Network.GENERIC -> {
                networkPaint.textSize = 11f * dp
                networkPaint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                networkPaint.alpha = 180
                canvas.drawText("EMV", rightX, centerY + 4f * dp, networkPaint)
                networkPaint.alpha = 255
            }
        }
    }
}

private fun detectNetwork(info: CardInfo): EmvCardGraphicView.Network {
    val aid = info.aid?.uppercase().orEmpty()
    val pan = info.pan.orEmpty()
    return when {
        aid.startsWith("A000000003") -> EmvCardGraphicView.Network.VISA
        aid.startsWith("A000000004") || aid.startsWith("A000000005") ->
            EmvCardGraphicView.Network.MASTERCARD
        aid.startsWith("A000000025") -> EmvCardGraphicView.Network.AMEX
        aid.startsWith("A000000152") || aid.startsWith("A000000324") ->
            EmvCardGraphicView.Network.DISCOVER
        pan.startsWith("4") -> EmvCardGraphicView.Network.VISA
        pan.startsWith("5") || pan.startsWith("2") -> EmvCardGraphicView.Network.MASTERCARD
        pan.startsWith("34") || pan.startsWith("37") -> EmvCardGraphicView.Network.AMEX
        pan.startsWith("6") -> EmvCardGraphicView.Network.DISCOVER
        else -> EmvCardGraphicView.Network.GENERIC
    }
}

private fun defaultNetworkName(net: EmvCardGraphicView.Network): String = when (net) {
    EmvCardGraphicView.Network.VISA -> "Visa Contactless"
    EmvCardGraphicView.Network.MASTERCARD -> "Mastercard"
    EmvCardGraphicView.Network.AMEX -> "American Express"
    EmvCardGraphicView.Network.DISCOVER -> "Discover"
    EmvCardGraphicView.Network.GENERIC -> "EMV Contactless"
}

private fun formatGroupedPan(pan: String?): String {
    if (pan.isNullOrBlank()) return "PAN NOT EXPOSED"
    if (pan.length < 4) return pan
    val masked = "•".repeat(pan.length - 4) + pan.takeLast(4)
    return masked.chunked(4).joinToString("  ")
}

private fun formatGroupedFullPan(pan: String?): String {
    if (pan.isNullOrBlank()) return "PAN NOT EXPOSED"
    return pan.chunked(4).joinToString("  ")
}
