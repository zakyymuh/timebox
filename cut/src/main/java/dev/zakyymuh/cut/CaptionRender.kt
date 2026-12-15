package dev.zakyymuh.cut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import dev.zakyymuh.timebox.core.cut.Caption
import dev.zakyymuh.timebox.core.cut.CaptionStyle
import dev.zakyymuh.timebox.core.cut.ExportSpec
import kotlin.math.ceil

/**
 * Draws one caption line, with word [spoken] highlighted, into a bitmap at export size.
 * The preview shows the same bitmap scaled down, so what you see is what exports.
 */
object CaptionRender {
    private val cache = object : android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun bitmap(context: Context, caption: Caption, spoken: Int, style: CaptionStyle): Bitmap? {
        if (caption.words.isEmpty()) return null
        val lit = if (style.highlightOn) spoken else -1
        val key = "${caption.text}|$lit|$style"
        cache.get(key)?.let { return it }
        val bmp = draw(context, caption, lit, style)
        cache.put(key, bmp)
        return bmp
    }

    private fun draw(context: Context, caption: Caption, lit: Int, style: CaptionStyle): Bitmap {
        val textSize = style.size * ExportSpec.HEIGHT
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = TextRender.typeface(context, style.font, style.weight)
            this.textSize = textSize
            color = style.color.toInt()
            fontVariationSettings = TextRender.weight(style.font, style.weight)
            if (!style.box) setShadowLayer(textSize * 0.14f, 0f, textSize * 0.05f, Color.argb(170, 0, 0, 0))
        }
        val text = caption.text
        val spanned = SpannableString(text)
        if (lit in caption.words.indices) {
            val from = caption.words.take(lit).sumOf { it.text.length + 1 }
            val to = from + caption.words[lit].text.length
            spanned.setSpan(ForegroundColorSpan(style.highlight.toInt()), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val maxWidth = (ExportSpec.WIDTH * 0.86f).toInt()
        val width = ceil(paint.measureText(text)).toInt().coerceIn(1, maxWidth)
        val layout = StaticLayout.Builder.obtain(spanned, 0, spanned.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
        val pad = if (style.box) textSize * 0.4f else textSize * 0.3f
        val w = (layout.width + pad * 2).toInt().coerceAtLeast(1)
        val h = (layout.height + pad * 2).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (style.box) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(205, 0x1C, 0x1D, 0x20) }
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), textSize * 0.3f, textSize * 0.3f, fill)
        }
        canvas.translate(pad, pad)
        layout.draw(canvas)
        return bmp
    }
}
