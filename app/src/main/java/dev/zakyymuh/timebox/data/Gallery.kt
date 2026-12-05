package dev.zakyymuh.timebox.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The phone's own photos, newest first, for the grid on a new plant's photo step. Reading
 * them needs the photo permission, asked for there; without it the grid offers the camera
 * and the system photo picker only.
 */
class Gallery(context: Context) {
    private val context = context.applicationContext

    /** What to ask for: on Android 14 the person may also grant only some photos. */
    val permissions: Array<String>
        get() = when {
            Build.VERSION.SDK_INT >= 34 ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun allowed(): Boolean =
        permissions.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Up to [limit] photos, newest first; empty without the permission. */
    suspend fun recent(limit: Int = 150): List<Uri> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        runCatching {
            val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val found = mutableListOf<Uri>()
            context.contentResolver.query(
                base,
                arrayOf(MediaStore.Images.Media._ID),
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { rows ->
                val id = rows.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (rows.moveToNext() && found.size < limit) {
                    found += ContentUris.withAppendedId(base, rows.getLong(id))
                }
            }
            found.toList()
        }.getOrDefault(emptyList())
    }

    /** A small square-ish thumbnail of [uri], about [side] px. */
    suspend fun thumbnail(uri: Uri, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$uri@$side"
        thumbs.get(key) ?: runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.loadThumbnail(uri, Size(side, side), null)
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }
        }.getOrNull()?.also { thumbs.put(key, it) }
    }

    private companion object {
        val thumbs = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
    }
}
