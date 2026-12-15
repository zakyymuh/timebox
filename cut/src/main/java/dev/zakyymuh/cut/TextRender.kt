package dev.zakyymuh.cut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import dev.zakyymuh.timebox.core.cut.ExportSpec
import dev.zakyymuh.timebox.core.cut.Fonts
import dev.zakyymuh.timebox.core.cut.TextBox
import kotlin.math.ceil

/**
 * Draws a text box into a bitmap at export size (1080×1920 pixels). The preview shows the
 * same bitmap scaled down, so what you see is what exports.
 */
object TextRender {
    private val cache = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val typefaces = HashMap<Int, Typeface>()

    fun bitmap(context: Context, box: TextBox): Bitmap? {
        if (box.text.isBlank()) return null
        val key = "${box.text}|${box.size}|${box.font}|${box.weight}|${box.color}|${box.background}"
        cache.get(key)?.let { return it }
        val bmp = draw(context, box)
        cache.put(key, bmp)
        return bmp
    }

    /** [font] at [weight]. Poppins has a file per weight; the others are one variable file (see [weight]). */
    internal fun typeface(context: Context, font: Int, weight: Int): Typeface {
        val id = when (font) {
            Fonts.BEBAS -> R.font.bebas_neue
            Fonts.PLAYFAIR -> R.font.playfair_italic
            Fonts.CAVEAT -> R.font.caveat
            Fonts.MONTSERRAT -> R.font.montserrat
            Fonts.OSWALD -> R.font.oswald
            Fonts.POPPINS -> when (weight) {
                0 -> R.font.poppins_regular
                1 -> R.font.poppins_medium
                else -> R.font.poppins_bold
            }
            else -> dev.zakyymuh.timebox.shared.R.font.inter_regular
        }
        return typefaces.getOrPut(id) { ResourcesCompat.getFont(context, id) ?: Typeface.DEFAULT_BOLD }
    }

    private fun draw(context: Context, box: TextBox): Bitmap {
        val textSize = box.size * ExportSpec.HEIGHT
        val color = box.color.toInt()
        // A highlight box is in the text colour, so the text turns dark or light against it.
        val ink = if (box.background == 2) (if (luminance(color) > 0.6) Color.rgb(0x2A, 0x2C, 0x31) else Color.WHITE) else color
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(context, box.font, box.weight)
            this.textSize = textSize
            this.color = ink
            fontVariationSettings = weight(box.font, box.weight)
            if (box.background == 0) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.04f, Color.argb(140, 0, 0, 0))
        }
        val maxWidth = (ExportSpec.WIDTH * 0.9f).toInt()
        val lines = box.text.split('\n')
        val width = lines.maxOf { ceil(paint.measureText(it)).toInt() }.coerceIn(1, maxWidth)
        val layout = StaticLayout.Builder.obtain(box.text, 0, box.text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
        val pad = if (box.background == 0) textSize * 0.25f else textSize * 0.35f
        val w = (layout.width + pad * 2).toInt().coerceAtLeast(1)
        val h = (layout.height + pad * 2).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (box.background != 0) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = if (box.background == 2) color else Color.argb(200, 0x1C, 0x1D, 0x20)
            }
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), textSize * 0.3f, textSize * 0.3f, fill)
        }
        canvas.translate(pad, pad)
        layout.draw(canvas)
        return bmp
    }

    /** The weight axis for the variable fonts; null for the ones with one weight per file. */
    internal fun weight(font: Int, weight: Int): String? =
        if (font == Fonts.BEBAS || font == Fonts.POPPINS) null
        else "'wght' ${Fonts.WEIGHTS[weight.coerceIn(0, Fonts.WEIGHTS.lastIndex)]}"

    private fun luminance(c: Int): Double =
        (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0
}
