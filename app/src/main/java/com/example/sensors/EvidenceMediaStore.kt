package com.example.sensors

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "EvidenceMediaStore"
private const val MEDIA_DIR_NAME = "evidence_media"
private const val MAX_LOCAL_VIDEO_BYTES = 45L * 1024L * 1024L // 45 MB app-private review archive cap

/**
 * Stores and resolves app-private media artifacts (imported videos, live scan response WAV audio,
 * and captured face frame snapshots) so users can revisit and replay evidence alongside AI Q&A logs.
 * Uses zero external storage permissions and enforces strict filename + canonical containment checks.
 */
class EvidenceMediaStore(context: Context) {

    private val appContext = context.applicationContext
    private val mediaDir: File = File(appContext.filesDir, MEDIA_DIR_NAME)

    suspend fun archiveImportedVideo(sourceUri: Uri, mimeType: String): String? =
        withContext(Dispatchers.IO) {
            if (!sourceUri.scheme.equals("content", ignoreCase = true)) {
                return@withContext null
            }
            try {
                if (!mediaDir.exists()) mediaDir.mkdirs()
                val ext = extensionForMime(mimeType)
                val fileName = "vid_${UUID.randomUUID().toString().replace("-", "").take(16)}.$ext"
                val destFile = resolveSafeFile(fileName) ?: return@withContext null

                var totalWritten = 0L
                val copied = appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalWritten += read
                            if (totalWritten > MAX_LOCAL_VIDEO_BYTES) {
                                return@use false
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                        true
                    }
                } ?: false

                if (!copied || totalWritten <= 0L) {
                    destFile.delete()
                    null
                } else {
                    fileName
                }
            } catch (e: Exception) {
                Log.e(TAG, "Unable to archive imported video for local review", e)
                null
            }
        }

    suspend fun archiveLiveAudioWav(wavBytes: ByteArray?): String? = withContext(Dispatchers.IO) {
        if (wavBytes == null || wavBytes.isEmpty() || wavBytes.size > MAX_LOCAL_AUDIO_BYTES) {
            return@withContext null
        }
        try {
            if (!mediaDir.exists()) mediaDir.mkdirs()
            val fileName = "aud_${UUID.randomUUID().toString().replace("-", "").take(16)}.wav"
            val destFile = resolveSafeFile(fileName) ?: return@withContext null
            destFile.writeBytes(wavBytes)
            fileName
        } catch (e: Exception) {
            Log.e(TAG, "Unable to archive live scan audio", e)
            null
        }
    }

    suspend fun archiveFaceSnapshot(bitmap: Bitmap?): String? = withContext(Dispatchers.IO) {
        if (bitmap == null || bitmap.isRecycled) return@withContext null
        try {
            if (!mediaDir.exists()) mediaDir.mkdirs()
            val fileName = "img_${UUID.randomUUID().toString().replace("-", "").take(16)}.jpg"
            val destFile = resolveSafeFile(fileName) ?: return@withContext null
            FileOutputStream(destFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.flush()
            }
            fileName
        } catch (e: Exception) {
            Log.e(TAG, "Unable to archive live scan face snapshot", e)
            null
        }
    }

    fun resolveExistingFile(fileName: String): File? {
        val candidate = resolveSafeFile(fileName) ?: return null
        return if (candidate.exists() && candidate.isFile && candidate.length() > 0L) {
            candidate
        } else {
            null
        }
    }

    fun deleteFile(fileName: String): Boolean {
        val candidate = resolveSafeFile(fileName) ?: return false
        return try {
            if (candidate.exists() && candidate.isFile) candidate.delete() else false
        } catch (e: Exception) {
            Log.w(TAG, "Unable to delete archived media file", e)
            false
        }
    }

    private fun resolveSafeFile(fileName: String): File? {
        if (!SAFE_FILE_NAME_REGEX.matches(fileName) || fileName.contains("..")) {
            return null
        }
        return try {
            val baseCanonical = mediaDir.canonicalFile
            val candidate = File(baseCanonical, fileName).canonicalFile
            if (candidate.parentFile == baseCanonical) candidate else null
        } catch (e: Exception) {
            Log.w(TAG, "Rejected unsafe media file name", e)
            null
        }
    }

    private fun extensionForMime(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/3gpp" -> "3gp"
            "video/x-matroska" -> "mkv"
            else -> "mp4"
        }
    }

    companion object {
        private const val MAX_LOCAL_AUDIO_BYTES = 12 * 1024 * 1024 // 12 MB WAV cap (covers up to 5 min 16kHz mono)
        val SAFE_FILE_NAME_REGEX =
            Regex("^(vid|aud|img)_[a-zA-Z0-9_\\-]{1,64}\\.(mp4|webm|mov|3gp|mkv|wav|jpg)$")
    }
}
