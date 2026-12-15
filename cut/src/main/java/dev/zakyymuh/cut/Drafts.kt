package dev.zakyymuh.cut

import android.content.Context
import dev.zakyymuh.timebox.core.cut.Caption
import dev.zakyymuh.timebox.core.cut.CaptionStyle
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Word
import dev.zakyymuh.timebox.core.cut.Framing
import dev.zakyymuh.timebox.core.cut.TextBox
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One saved edit. Clips only point at gallery videos; nothing is copied. */
data class Draft(
    val id: String,
    val name: String,
    val editedAt: Long,
    val exported: Boolean = false,
    val clips: List<Clip> = emptyList(),
    val texts: List<TextBox> = emptyList(),
    val captions: List<Caption> = emptyList(),
    val captionStyle: CaptionStyle = CaptionStyle(),
) {
    val lengthMs: Long get() = clips.sumOf { it.lengthMs }
}

/** Drafts as JSON files in app storage, one file each. */
object DraftStore {
    private fun dir(context: Context) = File(context.filesDir, "drafts").apply { mkdirs() }
    private fun file(context: Context, id: String) = File(dir(context), "$id.json")

    fun list(context: Context): List<Draft> =
        dir(context).listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { runCatching { decode(JSONObject(it.readText())) }.getOrNull() }
            .sortedByDescending { it.editedAt }

    fun load(context: Context, id: String): Draft? =
        runCatching { decode(JSONObject(file(context, id).readText())) }.getOrNull()

    /** Written to a temp file first, so a kill mid-write never corrupts a draft. */
    fun save(context: Context, draft: Draft) {
        val tmp = File(dir(context), "${draft.id}.tmp")
        tmp.writeText(encode(draft).toString())
        tmp.renameTo(file(context, draft.id))
    }

    fun delete(context: Context, id: String) {
        file(context, id).delete()
    }

    private fun encode(d: Draft) = JSONObject()
        .put("id", d.id).put("name", d.name).put("editedAt", d.editedAt).put("exported", d.exported)
        .put("clips", JSONArray(d.clips.map { c ->
            JSONObject()
                .put("id", c.id).put("uri", c.uri).put("sourceMs", c.sourceMs).put("startMs", c.startMs).put("endMs", c.endMs)
                .put("frameRate", c.frameRate.toDouble()).put("width", c.width).put("height", c.height)
                .put("volume", c.volume.toDouble()).put("muted", c.muted)
                .put("turns", c.framing.quarterTurns).put("angle", c.framing.angle.toDouble())
                .put("zoom", c.framing.zoom.toDouble()).put("panX", c.framing.panX.toDouble()).put("panY", c.framing.panY.toDouble())
        }))
        .put("texts", JSONStore.encodeTexts(d.texts))
        .put("captions", JSONArray(d.captions.map { c ->
            JSONObject()
                .put("id", c.id).put("startMs", c.startMs).put("endMs", c.endMs)
                .put("words", JSONArray(c.words.map { w -> JSONArray().put(w.text).put(w.startMs).put(w.endMs) }))
        }))
        .put("captionStyle", JSONStore.encodeStyle(d.captionStyle))

    private fun decode(o: JSONObject): Draft {
        val clips = o.optJSONArray("clips") ?: JSONArray()
        val captions = o.optJSONArray("captions") ?: JSONArray()
        return Draft(
            id = o.getString("id"),
            name = o.optString("name"),
            editedAt = o.optLong("editedAt"),
            exported = o.optBoolean("exported"),
            clips = (0 until clips.length()).map { i ->
                val c = clips.getJSONObject(i)
                Clip(
                    id = c.getLong("id"),
                    uri = c.getString("uri"),
                    sourceMs = c.getLong("sourceMs"),
                    startMs = c.getLong("startMs"),
                    endMs = c.getLong("endMs"),
                    frameRate = c.optDouble("frameRate", 30.0).toFloat(),
                    width = c.optInt("width", 1080),
                    height = c.optInt("height", 1920),
                    framing = Framing(
                        quarterTurns = c.optInt("turns"),
                        angle = c.optDouble("angle", 0.0).toFloat(),
                        zoom = c.optDouble("zoom", 1.0).toFloat(),
                        panX = c.optDouble("panX", 0.0).toFloat(),
                        panY = c.optDouble("panY", 0.0).toFloat(),
                    ),
                    volume = c.optDouble("volume", 1.0).toFloat(),
                    muted = c.optBoolean("muted"),
                )
            },
            texts = JSONStore.decodeTexts(o.optJSONArray("texts")),
            captions = (0 until captions.length()).map { i ->
                val c = captions.getJSONObject(i)
                val words = c.optJSONArray("words") ?: JSONArray()
                Caption(
                    id = c.getLong("id"),
                    words = (0 until words.length()).map { k ->
                        val w = words.getJSONArray(k)
                        Word(w.getString(0), w.getLong(1), w.getLong(2))
                    },
                    startMs = c.getLong("startMs"),
                    endMs = c.getLong("endMs"),
                )
            },
            captionStyle = JSONStore.decodeStyle(o.optJSONObject("captionStyle") ?: JSONObject()),
        )
    }
}

/** The JSON for the parts drafts and templates share. */
internal object JSONStore {
    fun encodeTexts(texts: List<TextBox>) = JSONArray(texts.map { t ->
        JSONObject()
            .put("id", t.id).put("text", t.text).put("startMs", t.startMs).put("endMs", t.endMs)
            .put("x", t.x.toDouble()).put("y", t.y.toDouble()).put("size", t.size.toDouble())
            .put("font", t.font).put("weight", t.weight).put("color", t.color).put("background", t.background)
    })

    fun encodeStyle(st: CaptionStyle): JSONObject = JSONObject()
        .put("font", st.font).put("weight", st.weight).put("box", st.box).put("color", st.color).put("highlight", st.highlight)
        .put("highlightOn", st.highlightOn).put("position", st.position).put("perLine", st.perLine)

    fun decodeTexts(texts: JSONArray?): List<TextBox> =
        if (texts == null) emptyList() else (0 until texts.length()).map { i ->
            val t = texts.getJSONObject(i)
            TextBox(
                id = t.getLong("id"),
                text = t.optString("text"),
                startMs = t.getLong("startMs"),
                endMs = t.getLong("endMs"),
                x = t.optDouble("x", 0.5).toFloat(),
                y = t.optDouble("y", 0.4).toFloat(),
                size = t.optDouble("size", 0.045).toFloat(),
                font = t.optInt("font"),
                // Before weights, every text was drawn bold.
                weight = t.optInt("weight", 2),
                color = t.optLong("color", 0xFFFFFFFF),
                background = t.optInt("background"),
            )
        }

    fun decodeStyle(st: JSONObject): CaptionStyle = CaptionStyle(
        font = st.optInt("font", 0),
        weight = st.optInt("weight", 2),
        box = st.optBoolean("box", false),
        color = st.optLong("color", 0xFFFFFFFF),
        highlight = st.optLong("highlight", 0xFFFDE047),
        highlightOn = st.optBoolean("highlightOn", true),
        position = st.optInt("position", 2),
        perLine = st.optInt("perLine", 1),
    )
}

/** Text boxes and a caption style, saved from a draft to start new videos with. */
data class Template(
    val id: String,
    val name: String,
    val createdAt: Long,
    val texts: List<TextBox>,
    val captionStyle: CaptionStyle,
)

/** Templates as JSON files in app storage, one file each. */
object TemplateStore {
    private fun dir(context: Context) = File(context.filesDir, "templates").apply { mkdirs() }
    private fun file(context: Context, id: String) = File(dir(context), "$id.json")

    fun list(context: Context): List<Template> =
        dir(context).listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { runCatching { decode(JSONObject(it.readText())) }.getOrNull() }
            .sortedByDescending { it.createdAt }

    fun save(context: Context, t: Template) {
        val tmp = File(dir(context), "${t.id}.tmp")
        tmp.writeText(
            JSONObject()
                .put("id", t.id).put("name", t.name).put("createdAt", t.createdAt)
                .put("texts", JSONStore.encodeTexts(t.texts))
                .put("captionStyle", JSONStore.encodeStyle(t.captionStyle))
                .toString(),
        )
        tmp.renameTo(file(context, t.id))
    }

    fun delete(context: Context, id: String) {
        file(context, id).delete()
    }

    private fun decode(o: JSONObject) = Template(
        id = o.getString("id"),
        name = o.optString("name"),
        createdAt = o.optLong("createdAt"),
        texts = JSONStore.decodeTexts(o.optJSONArray("texts")),
        captionStyle = JSONStore.decodeStyle(o.optJSONObject("captionStyle") ?: JSONObject()),
    )
}
