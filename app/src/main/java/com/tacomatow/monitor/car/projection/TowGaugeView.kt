package com.tacomatow.monitor.car.projection

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.tacomatow.monitor.obd.ObdUiState

/**
 * The whole car screen, drawn by hand on one Canvas.
 *
 * Why a Canvas and not Compose: this runs inside the legacy projection activity
 * on whatever display the head unit reports, with no host template to lay
 * anything out for us. A handful of rects and baselines is the smallest thing
 * that cannot surprise us, and [GaugeLayout] has already decided every string
 * before `onDraw` is reached, so the draw pass only paints.
 *
 * Deliberately static: no animation, no needle sweep, nothing to tap. A gauge
 * that moves for its own sake pulls eyes off the road.
 */
class TowGaugeView(context: Context) : View(context) {

    private var screen: Screen = GaugeLayout.screen(ObdUiState(), 0L)

    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density

    private val pad = dp(14f)
    private val gap = dp(12f)
    private val bannerHeight = dp(52f)
    private val cardRadius = dp(10f)

    private val background = Paint().apply { color = C_BG }

    private val bannerFill = Paint()
    private val bannerDot = Paint()
    private val bannerText = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(19f)
        color = C_TEXT
    }

    private val labelText = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(13f)
        letterSpacing = 0.14f
        color = C_MUTED
    }

    private val valueText = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        color = C_TEXT
    }

    private val unitText = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = dp(20f)
        color = C_TEXT.withAlpha(200)
    }

    private val noteText = Paint().apply {
        isAntiAlias = true
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = dp(14f)
        color = C_MUTED
    }

    private val cardFill = Paint()
    private val bandTrack = Paint().apply { color = C_BAND_TRACK }
    private val bandOk = Paint().apply { color = C_OK }
    private val bandWarn = Paint().apply { color = C_WARN }
    private val bandCrit = Paint().apply { color = C_CRIT }
    private val tickPaint = Paint().apply {
        color = C_TEXT
        isAntiAlias = true
    }

    private val bannerRect = RectF()
    private val tileRect = RectF()
    private val bandRect = RectF()
    private val segmentRect = RectF()
    private var valueBaseline = 0f

    /** Redraws only when the computed screen actually changed. */
    fun render(next: Screen) {
        if (next == screen) return
        screen = next
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        // One big numeral per tile; the tile is the unit of layout.
        val tileWidth = (width - 2 * pad - gap) / 2f
        val tilesHeight = height - (pad + bannerHeight + gap) - pad
        val tileHeight = (tilesHeight - gap) / 2f
        valueText.textSize = minOf(tileWidth * 0.30f, tileHeight * 0.42f)
        valueBaseline = -valueText.fontMetrics.ascent
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, background)

        drawBanner(canvas, w)
        drawTiles(canvas, h)
    }

    private fun drawBanner(canvas: Canvas, w: Float) {
        bannerRect.set(pad, pad, w - pad, pad + bannerHeight)
        val accent = accentFor(screen.banner.tone)
        bannerFill.color = surfaceFor(screen.banner.tone)
        canvas.drawRoundRect(bannerRect, cardRadius, cardRadius, bannerFill)

        bannerDot.color = accent
        bannerDot.isAntiAlias = true
        val dotR = dp(5f)
        val dotX = bannerRect.left + dp(18f)
        val dotY = bannerRect.centerY()
        canvas.drawCircle(dotX, dotY, dotR, bannerDot)

        // Clip the banner string to the strip rather than let it run over the
        // edge: a truncated "Stop — cool down" still reads.
        val textLeft = dotX + dotR + dp(12f)
        canvas.save()
        canvas.clipRect(textLeft, bannerRect.top, bannerRect.right - dp(12f), bannerRect.bottom)
        bannerText.color = accent
        val metrics = bannerText.fontMetrics
        canvas.drawText(screen.banner.text, textLeft, dotY - (metrics.ascent + metrics.descent) / 2f, bannerText)
        canvas.restore()
    }

    private fun drawTiles(canvas: Canvas, h: Float) {
        val tilesHeight = h - (pad + bannerHeight + gap) - pad
        val tileWidth = (width - 2 * pad - gap) / 2f
        val tileHeight = (tilesHeight - gap) / 2f
        val top = pad + bannerHeight + gap
        screen.tiles.forEachIndexed { index, tile ->
            val column = index % 2
            val row = index / 2
            val left = pad + column * (tileWidth + gap)
            val tileTop = top + row * (tileHeight + gap)
            tileRect.set(left, tileTop, left + tileWidth, tileTop + tileHeight)
            drawTile(canvas, tile, tileRect)
        }
    }

    private fun drawTile(canvas: Canvas, tile: Tile, rect: RectF) {
        val accent = accentFor(tile.tone)
        cardFill.color = surfaceFor(tile.tone)
        canvas.drawRoundRect(rect, cardRadius, cardRadius, cardFill)

        val innerLeft = rect.left + dp(16f)
        val innerRight = rect.right - dp(16f)

        canvas.drawText(tile.label.uppercase(), innerLeft, rect.top + dp(24f), labelText)

        // Value and unit share a baseline; a missing reading shows an em dash
        // rather than a stale number.
        val valueTop = rect.top + rect.height() * 0.30f
        canvas.drawText(tile.value, innerLeft, valueTop + valueBaseline, valueText)
        if (tile.unit.isNotEmpty()) {
            val valueWidth = valueText.measureText(tile.value)
            val unitBaseline = valueTop + valueBaseline - dp(6f)
            canvas.drawText(tile.unit, innerLeft + valueWidth + dp(6f), unitBaseline, unitText)
        }

        val bandTop = rect.bottom - dp(34f)
        bandRect.set(innerLeft, bandTop, innerRight, bandTop + dp(7f))
        drawBand(canvas, tile, bandRect)

        noteText.color = if (tile.tone == Tone.IDLE) C_MUTED else accent
        canvas.save()
        canvas.clipRect(innerLeft, bandRect.bottom, innerRight, rect.bottom)
        canvas.drawText(tile.note, innerLeft, bandRect.bottom + dp(19f), noteText)
        canvas.restore()
    }

    private fun drawBand(canvas: Canvas, tile: Tile, rect: RectF) {
        val radius = rect.height() / 2f
        canvas.drawRoundRect(rect, radius, radius, bandTrack)

        // Threshold positions for the pan/converter bands come from the same
        // numbers GaugeLayout used for the value fraction, so the tick and the
        // zone edges cannot disagree.
        val warnAt = tile.warnFraction
        val critAt = tile.critFraction
        if (warnAt >= 0f && critAt >= 0f) {
            segmentRect.set(rect.left, rect.top, rect.left + rect.width() * warnAt, rect.bottom)
            canvas.drawRoundRect(segmentRect, radius, radius, bandOk)
            segmentRect.set(
                rect.left + rect.width() * warnAt,
                rect.top,
                rect.left + rect.width() * critAt,
                rect.bottom,
            )
            canvas.drawRect(segmentRect, bandWarn)
            segmentRect.set(rect.left + rect.width() * critAt, rect.top, rect.right, rect.bottom)
            canvas.drawRect(segmentRect, bandCrit)
        }

        if (tile.bandFraction >= 0f) {
            val x = rect.left + rect.width() * tile.bandFraction
            tickPaint.strokeWidth = dp(3f)
            tickPaint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(x, rect.top - dp(3f), x, rect.bottom + dp(3f), tickPaint)
        }
    }

    private fun accentFor(tone: Tone): Int = when (tone) {
        Tone.OK -> C_OK
        Tone.WARN -> C_WARN
        Tone.CRIT -> C_CRIT
        Tone.IDLE -> C_MUTED
    }

    private fun surfaceFor(tone: Tone): Int = when (tone) {
        Tone.OK -> C_CARD_OK
        Tone.WARN -> C_CARD_WARN
        Tone.CRIT -> C_CARD_CRIT
        Tone.IDLE -> C_CARD
    }

    private fun Int.withAlpha(alpha: Int): Int = (this and 0x00FFFFFF) or (alpha shl 24)

    private companion object {
        const val C_BG = 0xFF0B0F12.toInt()
        const val C_CARD = 0xFF141A20.toInt()
        const val C_CARD_OK = 0xFF111C14.toInt()
        const val C_CARD_WARN = 0xFF221B0F.toInt()
        const val C_CARD_CRIT = 0xFF241114.toInt()
        const val C_TEXT = 0xFFF2F5F7.toInt()
        const val C_MUTED = 0xFF93A1AE.toInt()
        const val C_BAND_TRACK = 0xFF232C34.toInt()
        const val C_OK = 0xFF3BC46B.toInt()
        const val C_WARN = 0xFFF0A32E.toInt()
        const val C_CRIT = 0xFFE5484D.toInt()
    }
}
