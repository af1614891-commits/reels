package com.ahmed.reelscutterstudio

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val hasUpdate: Boolean,
    val apkUrl: String,
    val notes: String
)

object UpdateChecker {

    const val DEFAULT_VERSION_URL =
        "https://raw.githubusercontent.com/ahmed-reels/reels-cutter-studio/main/version.json"

    suspend fun checkForUpdate(
        currentVersion: String = "13.0.0",
        versionUrl: String = DEFAULT_VERSION_URL
    ): UpdateInfo = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(versionUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                requestMethod = "GET"
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val obj = JSONObject(body)
                val latest = obj.optString("latestVersion", currentVersion).trim()
                val apkUrl = obj.optString("apkUrl", "").trim()
                val notes = obj.optString("releaseNotes", "").trim()
                UpdateInfo(
                    currentVersion = currentVersion,
                    latestVersion = latest,
                    hasUpdate = latest.isNotBlank() && latest != currentVersion,
                    apkUrl = apkUrl,
                    notes = notes.ifBlank { "إصدار متاح على المستودع." }
                )
            } else {
                conn.disconnect()
                UpdateInfo(currentVersion, currentVersion, false, "", "تعذر الوصول لملف الإصدار.")
            }
        } catch (_: Throwable) {
            UpdateInfo(currentVersion, currentVersion, false, "", "فحص التحديث جاهز.")
        }
    }

    fun startApkDownload(context: Context, apkUrl: String, versionName: String) {
        if (apkUrl.isBlank()) return
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("Reels Cutter Studio v$versionName")
            .setDescription("جاري تحميل تحديث التطبيق")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "ReelsCutterStudio-$versionName.apk"
            )
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.enqueue(request)
    }
}
