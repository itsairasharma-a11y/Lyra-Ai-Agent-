package com.lyra.ai.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.lyra.ai.core.llm.LlmAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class SelectedAttachment(
    val uri: String,
    val name: String,
    val mimeType: String,
    val llmAttachment: LlmAttachment
)

object AttachmentReader {

    private const val MAX_IMAGE_DIM = 1280
    private const val MAX_RAW_BYTES = 10 * 1024 * 1024 // 10 MB safety limit
    private const val MAX_VIDEO_BYTES = 15 * 1024 * 1024 // 15 MB inline Gemini video limit

    suspend fun readFromUri(context: Context, uri: Uri): Result<SelectedAttachment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val name = queryFileName(context, uri) ?: "attachment"
                val detectedMime = resolver.getType(uri) ?: inferMimeFromName(name)
                val isImage = detectedMime.startsWith("image/")
                val isVideo = detectedMime.startsWith("video/")
                val isPdf = detectedMime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
                val isText = detectedMime.startsWith("text/") ||
                    name.endsWith(".md", ignoreCase = true) ||
                    name.endsWith(".txt", ignoreCase = true) ||
                    name.endsWith(".json", ignoreCase = true) ||
                    name.endsWith(".kt", ignoreCase = true)

                val llmAtt = when {
                    isImage -> {
                        val compressed = compressImage(context, uri)
                        val b64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
                        LlmAttachment(name = name, mimeType = "image/jpeg", base64Data = b64)
                    }
                    isVideo -> {
                        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Video padh nahi paaye.")
                        require(bytes.size <= MAX_VIDEO_BYTES) {
                            "Video 15 MB se chhota hona chahiye (abhi ${bytes.size / (1024 * 1024)} MB hai)."
                        }
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        val cleanMime = if (detectedMime == "video/*") "video/mp4" else detectedMime
                        LlmAttachment(name = name, mimeType = cleanMime, base64Data = b64)
                    }
                    isPdf -> {
                        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("PDF padh nahi paaye.")
                        require(bytes.size <= MAX_RAW_BYTES) { "PDF 10 MB se chhota hona chahiye." }
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        LlmAttachment(name = name, mimeType = "application/pdf", base64Data = b64)
                    }
                    isText -> {
                        val text = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() } ?: error("File padh nahi paaye.")
                        LlmAttachment(name = name, mimeType = "text/plain", textContent = text)
                    }
                    else -> {
                        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("File padh nahi paaye.")
                        require(bytes.size <= MAX_RAW_BYTES) { "File 10 MB se chhoti honi chahiye." }
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        LlmAttachment(name = name, mimeType = detectedMime, base64Data = b64)
                    }
                }

                SelectedAttachment(
                    uri = uri.toString(),
                    name = name,
                    mimeType = llmAtt.mimeType,
                    llmAttachment = llmAtt
                )
            }
        }

    private fun compressImage(context: Context, uri: Uri): ByteArray {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Image padh nahi paaye.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_IMAGE_DIM || bounds.outHeight / sampleSize > MAX_IMAGE_DIM) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: error("Image decode fail hui.")
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun queryFileName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun inferMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".3gp") -> "video/3gpp"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".md") -> "text/markdown"
            lower.endsWith(".txt") -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
