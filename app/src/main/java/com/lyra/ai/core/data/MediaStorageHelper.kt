package com.lyra.ai.core.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Handles saving generated images/videos inside `cacheDir/generated_media/` (scoped FileProvider),
 * exporting to the user's Gallery via zero-permission MediaStore (API 29+), and sharing intents.
 */
object MediaStorageHelper {

    private const val MEDIA_DIR = "generated_media"

    suspend fun saveGeneratedToCache(
        context: Context,
        bytes: ByteArray,
        mimeType: String,
        isVideo: Boolean
    ): Pair<File, String> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, MEDIA_DIR).apply { mkdirs() }
        val ext = when {
            isVideo -> "mp4"
            mimeType.contains("jpeg", ignoreCase = true) || mimeType.contains("jpg", ignoreCase = true) -> "jpg"
            mimeType.contains("webp", ignoreCase = true) -> "webp"
            else -> "png"
        }
        val prefix = if (isVideo) "lyra_vid" else "lyra_img"
        val fileName = "${prefix}_${System.currentTimeMillis()}.$ext"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        file to fileName
    }

    suspend fun saveToGallery(
        context: Context,
        uriString: String,
        displayName: String,
        mimeType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceUri = Uri.parse(uriString)
            val isVideo = mimeType.startsWith("video/")
            val resolver = context.contentResolver
            val bytes = when (sourceUri.scheme) {
                "file" -> File(sourceUri.path.orEmpty()).takeIf { it.exists() }?.readBytes()
                else -> resolver.openInputStream(sourceUri)?.use { it.readBytes() }
            } ?: error("Media file nahi mili.")

            val collection = if (isVideo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        if (isVideo) "${Environment.DIRECTORY_MOVIES}/LYRA"
                        else "${Environment.DIRECTORY_PICTURES}/LYRA"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val outUri = resolver.insert(collection, values)
                ?: error("Gallery me save karne ki permission/space check karo.")
            resolver.openOutputStream(outUri)?.use { it.write(bytes) }
                ?: error("Gallery stream open nahi hui.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(outUri, done, null, null)
            }
            if (isVideo) "Video Gallery (Movies/LYRA) me save ho gaya!"
            else "Image Gallery (Pictures/LYRA) me save ho gayi!"
        }
    }

    fun shareMedia(context: Context, uriString: String, mimeType: String) {
        runCatching {
            val rawUri = Uri.parse(uriString)
            val shareUri = if (rawUri.scheme == "file") {
                val file = File(rawUri.path.orEmpty())
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            } else {
                rawUri
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share via"))
        }
    }
}
