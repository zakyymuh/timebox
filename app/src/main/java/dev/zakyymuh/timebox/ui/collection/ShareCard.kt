package dev.zakyymuh.timebox.ui.collection

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.zakyymuh.timebox.ServiceLocator
import dev.zakyymuh.timebox.core.collection.ShareLabel
import dev.zakyymuh.timebox.core.collection.Story
import dev.zakyymuh.timebox.core.motor.Money
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Random

/**
 * A picture to share, shaped as an Instagram Story ([Story], 1080×1920): the photo(s) on
 * rounded corners filling the tall space inside a white frame, a title and a subtitle under
 * them set flush left, and the papacti rosette pressed over the photo's lower-right corner
 * like a gyotaku ink print, half on the photo and half on the frame. Colours are fixed, so
 * the card looks the same in light and dark mode.
 */
object ShareCard {
    private const val W = Story.WIDTH
    private const val H = Story.HEIGHT
    private const val MARGIN = 56f
    private const val RADIUS = 44f

    private const val INK = 0xFF1F2A22.toInt()
    private const val INK_SOFT = 0xFF6B7A70.toInt()
    private const val ROSE = 0xFF141413.toInt() // black, the logo's
    private const val PASTEL = 0xFFF7F1EE.toInt() // cream, behind a missing photo

    /** The print's side; the leaf tips reach about 0.48 of it from the centre. */
    private const val PRINT = 342
    private const val PRINT_REACH = PRINT * 0.48f

    /** One plant: its photo [file] (null draws plain pastel) and its museum label. */
    suspend fun sharePlant(context: Context, file: String?, name: String, species: String, note: String) =
        sharePortrait(context, file, name, ShareLabel.of(name, species, note), price = null)

    /** A plant up for sale: the same story as [sharePlant], with its asking [price] at the end of the label. */
    suspend fun sharePlantForSale(context: Context, file: String?, name: String, price: Long?, species: String, note: String) =
        sharePortrait(context, file, name, ShareLabel.of(name, species, note), price)

    /** The photo fills a tall portrait box, full width inside the margin, ending [Story.PHOTO_BOTTOM]. */
    private suspend fun sharePortrait(context: Context, file: String?, name: String, label: ShareLabel, price: Long?) {
        val photo = load(context, file)
        share(context, name) { canvas ->
            val box = RectF(MARGIN, MARGIN, W - MARGIN, Story.PHOTO_BOTTOM)
            drawPhoto(canvas, photo, box)
            drawLabel(canvas, label, top = box.bottom + 76f, right = printLeft(box) - 24f, price = price)
            drawPrint(canvas, box)
        }
    }

    /** A cross: mother and father side by side with a × between, its name and its code. */
    suspend fun shareCross(context: Context, mother: String?, father: String?, title: String, subtitle: String) {
        val m = load(context, mother)
        val f = load(context, father)
        share(context, title) { canvas ->
            val gap = 28f
            val side = (W - 2 * MARGIN - gap) / 2
            // Side by side and as tall as the single photo, the × on the seam.
            val box = RectF(MARGIN, MARGIN, W - MARGIN, Story.PHOTO_BOTTOM)
            drawPhoto(canvas, m, RectF(box.left, box.top, box.left + side, box.bottom))
            drawPhoto(canvas, f, RectF(box.right - side, box.top, box.right, box.bottom))
            // The × sits on a white disc over the seam.
            val cx = W / 2f
            val cy = box.centerY()
            canvas.drawCircle(cx, cy, 52f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
            canvas.drawText("×", cx, cy + 26f, text(76f, ROSE, bold = true))
            drawLabel(canvas, ShareLabel(title, italic = false, cultivar = null, curator = subtitle), top = box.bottom + 76f, right = printLeft(box) - 24f)
            drawPrint(canvas, box)
        }
    }

    /** Decoded for the story's height, so the tall crop doesn't go soft. */
    private suspend fun load(context: Context, file: String?): Bitmap? =
        file?.let { ServiceLocator.photoStore(context).load(it, H) }

    /**
     * Draws the card, writes it to cache/share and opens the share sheet. A card that can't be
     * made (cache full, out of memory) says so instead of crashing the app.
     */
    private suspend fun share(context: Context, title: String, draw: (Canvas) -> Unit) {
        try {
            shareOrThrow(context, title, draw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, "Couldn't make the share card", Toast.LENGTH_SHORT).show()
        } catch (e: OutOfMemoryError) {
            Toast.makeText(context, "Couldn't make the share card", Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun shareOrThrow(context: Context, title: String, draw: (Canvas) -> Unit) {
        val file = withContext(Dispatchers.Default) {
            val card = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(card)
            canvas.drawColor(0xFFFFFFFF.toInt())
            draw(canvas)
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "share").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() } // only the latest card is kept
                File(dir, "papacti-${System.currentTimeMillis()}.jpg").also { out ->
                    out.outputStream().use { card.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share $title"))
    }

    /** [photo] cropped to fill [box] with rounded corners, square photos too; plain pastel when there is none. */
    private fun drawPhoto(canvas: Canvas, photo: Bitmap?, box: RectF) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (photo == null) {
            paint.color = PASTEL
            canvas.drawRoundRect(box, RADIUS, RADIUS, paint)
            return
        }
        // Always cropped to fill the box, so the story has no empty bars.
        val target = box
        val scale = maxOf(target.width() / photo.width, target.height() / photo.height)
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(target.left + (target.width() - photo.width * scale) / 2, target.top + (target.height() - photo.height * scale) / 2)
        }
        paint.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        canvas.drawRoundRect(target, RADIUS, RADIUS, paint)
    }

    /**
     * The museum label, flush left and kept clear of the print at [right]: the title (italic
     * serif for a binomial), the cultivar, the curator line over up to two lines, and a [price].
     */
    private fun drawLabel(canvas: Canvas, label: ShareLabel, top: Float, right: Float, price: Long? = null) {
        val room = right - MARGIN
        val title = text(60f, INK).apply {
            textAlign = Paint.Align.LEFT
            typeface = if (label.italic) Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) else Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        var y = top
        canvas.drawText(TextUtils.ellipsize(label.title, title, room, TextUtils.TruncateAt.END).toString(), MARGIN, y, title)
        label.cultivar?.let {
            val cultivar = text(42f, INK).apply { textAlign = Paint.Align.LEFT; typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
            y += 56f
            canvas.drawText(TextUtils.ellipsize(it, cultivar, room, TextUtils.TruncateAt.END).toString(), MARGIN, y, cultivar)
        }
        label.curator?.let {
            val small = text(36f, INK_SOFT).apply { textAlign = Paint.Align.LEFT }
            val layout = StaticLayout.Builder.obtain(it, 0, it.length, small, room.toInt())
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setLineSpacing(6f, 1f)
                .build()
            y += 30f
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height - 8f
        }
        if (price != null) {
            val bold = text(46f, ROSE, bold = true).apply { textAlign = Paint.Align.LEFT }
            y += 66f
            canvas.drawText(Money.rupiah(price), MARGIN, y, bold)
        }
    }

    private fun printCentre(box: RectF) = box.right - 70f to box.bottom + 20f
    private fun printLeft(box: RectF) = printCentre(box).first - PRINT_REACH

    /** The gyotaku rosette over the photo's lower-right corner, multiplied into what is under it. */
    private fun drawPrint(canvas: Canvas, box: RectF) {
        val (cx, cy) = printCentre(box)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (0.9f * 255).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) blendMode = BlendMode.MULTIPLY
        }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-6.9f)
        canvas.drawBitmap(print, -PRINT / 2f, -PRINT / 2f, paint)
        canvas.restore()
    }

    /** The rosette's rings: rotation, scale and the gap between leaves, as the launcher draws it. */
    private val RINGS: List<Triple<Float, Float, Float>> =
        (0 until 8).map { Triple(it * 45f, 2f, 3f) } +
            (0 until 8).map { Triple(22.5f + it * 45f, 1.5f, 4f) } +
            (0 until 6).map { Triple(it * 60f, 1f, 6f) } +
            (0 until 5).map { Triple(36f + it * 72f, 0.55f, 10.9f) }

    private val LEAF = Path().apply {
        moveTo(0f, 0f)
        cubicTo(38f, -18f, 46f, -62f, 0f, -100f)
        cubicTo(-46f, -62f, -38f, -18f, 0f, 0f)
        close()
    }

    /** Drawn once and kept; a fixed seed makes every card carry the same print. */
    private val print: Bitmap by lazy { gyotaku(PRINT, ROSE) }

    /**
     * The rosette as a gyotaku: inked leaves pressed onto paper. Dense rims and a paler middle,
     * midribs and veins left unprinted, blotches and grain where the ink didn't take, and a
     * slight bleed at the edges.
     */
    private fun gyotaku(size: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = Random(7)
        fun rnd() = r.nextFloat()
        val clear = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val lift = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = clear }
        val vein = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = clear; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        }
        val gap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = clear; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; this.color = Color.BLACK
        }

        c.translate(size / 2f, size / 2f)
        c.scale(size / 420f, size / 420f)
        for ((rot, sc, sw) in RINGS) {
            c.save()
            c.rotate(rot + (rnd() - 0.5f) * 2.5f)
            c.scale(sc, sc)
            ink.alpha = ((0.92f + rnd() * 0.08f) * 255).toInt()
            c.drawPath(LEAF, ink)

            c.save()
            c.clipPath(LEAF)
            val a = ((0.25f + rnd() * 0.2f) * 255).toInt()
            lift.shader = LinearGradient(
                -30f, 0f, 30f, 0f,
                intArrayOf(0, Color.argb(a, 0, 0, 0), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
            c.drawRect(-50f, -100f, 50f, 0f, lift)
            vein.color = Color.argb(191, 0, 0, 0)
            vein.strokeWidth = 2.2f / sc
            c.drawPath(Path().apply { moveTo(0f, -6f); quadTo((rnd() - 0.5f) * 6f, -50f, 0f, -92f) }, vein)
            vein.color = Color.argb(115, 0, 0, 0)
            vein.strokeWidth = 1.1f / sc
            var y = -20f
            while (y > -85f) {
                for (d in intArrayOf(-1, 1)) {
                    val reach = d * (16f + rnd() * 8f) * (1 + y / 130f)
                    c.drawPath(Path().apply { moveTo(0f, y); quadTo(d * 10f, y - 6f, reach, y - 16f) }, vein)
                }
                y -= 13f + rnd() * 6f
            }
            c.restore()

            gap.strokeWidth = sw + 1.5f
            c.drawPath(LEAF, gap)
            c.restore()
        }
        c.drawCircle(0f, 0f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = clear })

        // Blotches where the paper didn't touch the ink.
        c.setMatrix(null)
        val blot = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = clear }
        repeat(70) {
            val x = rnd() * size
            val y = rnd() * size
            val rad = size * (0.02f + rnd() * 0.07f)
            blot.shader = RadialGradient(
                x, y, rad, Color.argb(((0.15f + rnd() * 0.35f) * 255).toInt(), 0, 0, 0), 0, Shader.TileMode.CLAMP,
            )
            c.drawCircle(x, y, rad, blot)
        }

        // Paper grain, then a light [1 2 1] blur of the ink so the edges bleed a little.
        val px = IntArray(size * size)
        bmp.getPixels(px, 0, size, 0, 0, size, size)
        val alpha = FloatArray(px.size) { i ->
            val a = (px[i] ushr 24).toFloat()
            if (a == 0f) 0f else { val n = rnd(); a * if (n < 0.06f) 0.15f else 0.78f + n * 0.22f }
        }
        val tmp = FloatArray(alpha.size)
        for (row in 0 until size) for (col in 0 until size) {
            val i = row * size + col
            tmp[i] = (alpha[i - if (col > 0) 1 else 0] + 2 * alpha[i] + alpha[i + if (col < size - 1) 1 else 0]) / 4
        }
        val rgb = color and 0xFFFFFF
        for (row in 0 until size) for (col in 0 until size) {
            val i = row * size + col
            val a = (tmp[i - if (row > 0) size else 0] + 2 * tmp[i] + tmp[i + if (row < size - 1) size else 0]) / 4
            px[i] = (a.toInt().coerceIn(0, 255) shl 24) or rgb
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.CENTER
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
}
