package com.ahmed.reelscutterstudio;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class UpdateChecker {

    public static final String DEFAULT_VERSION_URL =
            "https://raw.githubusercontent.com/ahmed-reels/reels-cutter-studio/main/version.json";

    public static class UpdateInfo {
        public final String currentVersion;
        public final String latestVersion;
        public final boolean hasUpdate;
        public final String apkUrl;
        public final String notes;

        public UpdateInfo(String currentVersion, String latestVersion, boolean hasUpdate, String apkUrl, String notes) {
            this.currentVersion = currentVersion;
            this.latestVersion = latestVersion;
            this.hasUpdate = hasUpdate;
            this.apkUrl = apkUrl;
            this.notes = notes;
        }
    }

    public static UpdateInfo checkForUpdate(String currentVersion, String versionUrl) {
        try {
            URL url = new URL(versionUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");

            if (conn.getResponseCode() >= 200 && conn.getResponseCode() <= 299) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }
                conn.disconnect();
                JSONObject obj = new JSONObject(sb.toString());
                String latest = obj.optString("latestVersion", currentVersion).trim();
                String apkUrl = obj.optString("apkUrl", "").trim();
                String notes = obj.optString("releaseNotes", "").trim();
                boolean hasUpdate = !latest.isEmpty() && !latest.equals(currentVersion);
                return new UpdateInfo(currentVersion, latest, hasUpdate, apkUrl, notes.isEmpty() ? "إصدار متاح على المستودع." : notes);
            } else {
                conn.disconnect();
            }
        } catch (Throwable ignored) {
        }
        return new UpdateInfo(currentVersion, currentVersion, false, "", "فحص التحديث جاهز.");
    }

    public static void startApkDownload(Context context, String apkUrl, String versionName) {
        if (apkUrl == null || apkUrl.trim().isEmpty()) return;
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("Reels Cutter Studio v" + versionName)
                .setDescription("جاري تحميل تحديث التطبيق")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ReelsCutterStudio-" + versionName + ".apk");
        DownloadManager dm = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm != null) {
            dm.enqueue(request);
        }
    }
}
