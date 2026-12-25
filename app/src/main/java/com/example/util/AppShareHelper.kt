package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object AppShareHelper {
    const val DEFAULT_SHARE_URL = "https://github.com/SUBHOJITPAUL797/DASMO-SOUND-BOX/releases/latest"

    fun buildShareMessage(shareUrl: String): String {
        val cleanUrl = shareUrl.trim().ifBlank { DEFAULT_SHARE_URL }
        return "🔊 Try Dasmo SoundBox — instant voice alerts for PhonePe, GPay, Paytm, BHIM & Bank UPI payments!\n\nDownload v${BuildConfig.VERSION_NAME} here:\n$cleanUrl"
    }

    fun shareAppLink(context: Context, shareUrl: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Dasmo SoundBox App")
                putExtra(Intent.EXTRA_TEXT, buildShareMessage(shareUrl))
            }
            val chooser = Intent.createChooser(intent, "Share Dasmo SoundBox")
            if (context.findActivity() == null) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open share menu right now.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun copyShareLink(context: Context, shareUrl: String): Boolean {
        return try {
            val cleanUrl = shareUrl.trim().ifBlank { DEFAULT_SHARE_URL }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Dasmo SoundBox Link", cleanUrl))
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Prepares a cached copy of the currently installed APK with zero storage permissions
     * (reads applicationInfo.sourceDir) and exposes it via FileProvider for direct sharing.
     */
    suspend fun prepareInstalledApkForShare(context: Context): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val sourcePath = context.applicationInfo.sourceDir
                ?: throw IllegalStateException("App package source is unavailable.")
            val sourceFile = File(sourcePath)
            if (!sourceFile.exists() || !sourceFile.canRead()) {
                throw IllegalStateException("Unable to read installed app file.")
            }

            val shareDir = File(context.cacheDir, "share").apply {
                if (!exists()) mkdirs()
                // Clean old cached APK copies so cache stays slim
                listFiles()?.forEach { old ->
                    if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
                        runCatching { old.delete() }
                    }
                }
            }

            val safeVersion = BuildConfig.VERSION_NAME.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destFile = File(shareDir, "DASMO-SoundBox-v$safeVersion.apk")

            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                }
            }
            destFile
        }
    }

    fun launchApkShareChooser(context: Context, apkFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "DASMO SoundBox v${BuildConfig.VERSION_NAME}.apk")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Install Dasmo SoundBox v${BuildConfig.VERSION_NAME} directly from this APK."
                )
                clipData = ClipData.newRawUri(apkFile.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Send Dasmo SoundBox APK").apply {
                clipData = ClipData.newRawUri(apkFile.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Could not launch APK share sheet.", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
