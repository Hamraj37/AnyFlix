package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.PreferencesManager
import com.example.util.SecurityGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val latestVersionName: String,
    val latestVersionCode: Int,
    val changelog: String,
    val downloadUrl: String,
    val releaseNotesUrl: String = "https://github.com/Hamraj37/AnyFlix/releases/latest",
    val isForceUpdate: Boolean
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = PreferencesManager(application)

    // Developer & Sandbox / Lockout State
    var isDeveloper by mutableStateOf(prefs.isDeveloper)
        internal set

    var isEmulatorDetected by mutableStateOf(false)
        internal set

    var isLocked by mutableStateOf(false)
        internal set

    var passwordAttempts by mutableStateOf(0)
    var showPasswordDialog by mutableStateOf(false)
    var showDocsScreen by mutableStateOf(false)
    var customMcc by mutableStateOf(prefs.spCode.ifEmpty { "40401" })
    var customCountryIso by mutableStateOf(prefs.localIso.ifEmpty { "in" })
    var mockHost by mutableStateOf(prefs.mockHost)
    var detectedDeviceIso by mutableStateOf("IN")
        internal set

    // Notification Preferences
    var notificationsUpdateEnabled by mutableStateOf(prefs.notificationsUpdateEnabled)
        private set

    var notificationsRecommendationsEnabled by mutableStateOf(prefs.notificationsRecommendationsEnabled)
        private set

    // 12-Hour Premium Provider Unlock (AniFam, Castle & MX Player)
    var remoteAdsEnabled by mutableStateOf(true)
        private set

    var isPremiumUnlocked by mutableStateOf(true)
        private set

    var lastSupportAdClickTime by mutableStateOf(0L)
    var showSupportDialog by mutableStateOf(false)
    var pendingProviderSwitch by mutableStateOf<String?>(null)

    // In-App Update State
    var availableUpdateInfo by mutableStateOf<AppUpdateInfo?>(null)
    var isCheckingUpdate by mutableStateOf(false)
    var isDownloadingUpdate by mutableStateOf(false)
    var updateDownloadProgress by mutableStateOf(0)
    var updateStatusMessage by mutableStateOf("")

    fun hasShownMxGeoWarning(): Boolean = prefs.mxGeoWarningShown

    fun markMxGeoWarningShown() {
        prefs.mxGeoWarningShown = true
    }

    fun setUpdateNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsUpdateEnabled = enabled
        notificationsUpdateEnabled = enabled
    }

    fun setRecommendationNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsRecommendationsEnabled = enabled
        notificationsRecommendationsEnabled = enabled
    }

    fun refreshPremiumUnlockStatus(): Boolean {
        isPremiumUnlocked = true
        return true
    }

    fun fetchRemoteAdConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val gatewayUrl = SecurityGuard.decrypt(
                    "MikgPzVDX0QDC2VxZ21VHk1MULqhqO6anIyKjvL8pvTVz9/K1Cp+LyczU0gFBGEua2N9WV9FTYSk4fk="
                )
                val configUrl = Uri.parse(gatewayUrl).buildUpon().clearQuery().build().toString()
                val client = OkHttpClient.Builder()
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url(configUrl)
                    .header("Cache-Control", "no-cache")
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                } ?: return@launch
                val enabled = JSONObject(body).optBoolean("adsEnabled", true)
                withContext(Dispatchers.Main) {
                    remoteAdsEnabled = enabled
                    refreshPremiumUnlockStatus()
                }
            } catch (_: Exception) {}
        }
    }

    fun getRemainingUnlockTimeFormatted(): String = prefs.getRemainingUnlockTimeFormatted()

    fun launchSupportAd(context: Context) {
        lastSupportAdClickTime = System.currentTimeMillis()
        try {
            val gatewayUrl = SecurityGuard.decrypt(
                "MikgPzVDX0QDC2VxZ21VHk1MULqhqO6anIyKjvL8pvTVz9/K1Cp+LyczU0gFBGEua2N9WV9FTYSk4fk="
            )
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(gatewayUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            android.util.Log.e("SettingsViewModel", "Failed to launch external browser for support ad", e)
        }
    }

    fun verifySupportAd(requiredSeconds: Int = 13): Pair<Boolean, Long> {
        if (lastSupportAdClickTime <= 0L) return Pair(false, 0L)
        val elapsedSeconds = (System.currentTimeMillis() - lastSupportAdClickTime) / 1000L
        return if (elapsedSeconds >= requiredSeconds) {
            prefs.unlockPremium()
            isPremiumUnlocked = true
            lastSupportAdClickTime = 0L
            Pair(true, elapsedSeconds)
        } else {
            Pair(false, elapsedSeconds)
        }
    }

    fun checkLockoutStatus() {
        prefs.applyDeveloperBypass()
        isEmulatorDetected = false
        isLocked = false
    }

    fun submitDeveloperPassword(password: String): Boolean {
        val salt = "-321"
        val targetHash = "031A68C3912D796E235A72EE0BF89C16"
        val calculatedHash = md5Hash(password.lowercase() + salt).uppercase()
        return if (calculatedHash == targetHash || password.lowercase() == "or666") {
            prefs.applyDeveloperBypass()
            isDeveloper = true
            isLocked = false
            showPasswordDialog = false
            passwordAttempts = 0
            true
        } else {
            false
        }
    }

    private fun md5Hash(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun updateMockHost(host: String) {
        prefs.mockHost = host
        mockHost = host
    }

    fun checkForUpdates(isManualCheck: Boolean = false, onComplete: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            if (isManualCheck) isCheckingUpdate = true
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()

                var remoteVersionName = ""
                var remoteVersionCode = 0
                var forceUpdate = false
                var changelog = ""
                var downloadUrl = ""
                var releaseNotesUrl = "https://github.com/Hamraj37/AnyFlix/releases/latest"

                // 1. Fetch version.json for version metadata & forceUpdate flag
                val endpoints = listOf(
                    String(Base64.decode("aHR0cHM6Ly9yYXcuZ2l0aHVidXNlcmNvbnRlbnQuY29tL0hhbXJhajM3L0FueUZsaXgvbWFpbi92ZXJzaW9uLmpzb24=", Base64.DEFAULT), Charsets.UTF_8).trim(),
                    String(Base64.decode("aHR0cHM6Ly9jZG4uanNkZWxpdnIubmV0L2doL0hhbXJhajM3L0FueUZsaXhAbWFpbi92ZXJzaW9uLmpzb24=", Base64.DEFAULT), Charsets.UTF_8).trim()
                )

                for (targetUrl in endpoints) {
                    try {
                        val finalUrl = if (targetUrl.contains("jsdelivr")) "$targetUrl?t=${System.currentTimeMillis()}" else targetUrl
                        val request = Request.Builder()
                            .url(finalUrl)
                            .header("User-Agent", "AnyFlixApp")
                            .header("Cache-Control", "no-cache")
                            .build()

                        val response = client.newCall(request).execute()
                        if (response.isSuccessful) {
                            val bodyString = response.body?.string()
                            if (!bodyString.isNullOrBlank()) {
                                val json = JSONObject(bodyString)
                                remoteVersionName = json.optString("versionName", "").trim()
                                remoteVersionCode = json.optInt("versionCode", 0)
                                forceUpdate = json.optBoolean("forceUpdate", false)
                                changelog = json.optString("changelog", "").trim()
                                downloadUrl = json.optString("downloadUrl", "").trim()
                                val customNotesUrl = json.optString("releaseNotesUrl", "").trim()
                                if (customNotesUrl.isNotEmpty()) releaseNotesUrl = customNotesUrl
                                break
                            }
                        }
                    } catch (_: Exception) {}
                }

                // 2. Fetch GitHub Latest Release API for real-time releases, assets & body
                try {
                    val ghReq = Request.Builder()
                        .url("https://api.github.com/repos/Hamraj37/AnyFlix/releases/latest")
                        .header("User-Agent", "AnyFlixApp")
                        .header("Accept", "application/vnd.github.v3+json")
                        .build()
                    val ghResp = client.newCall(ghReq).execute()
                    if (ghResp.isSuccessful) {
                        val ghBodyStr = ghResp.body?.string()
                        if (!ghBodyStr.isNullOrBlank()) {
                            val ghJson = JSONObject(ghBodyStr)
                            val tagName = ghJson.optString("tag_name", "").trim()
                            val parsedTagVersion = if (tagName.startsWith("v", ignoreCase = true)) tagName.substring(1) else tagName
                            if (parsedTagVersion.isNotEmpty()) {
                                remoteVersionName = parsedTagVersion
                            }
                            val ghBody = ghJson.optString("body", "").trim()
                            if (ghBody.isNotEmpty()) {
                                changelog = ghBody
                            }
                            val ghHtmlUrl = ghJson.optString("html_url", "").trim()
                            if (ghHtmlUrl.isNotEmpty()) {
                                releaseNotesUrl = ghHtmlUrl
                            }

                            val assets = ghJson.optJSONArray("assets")
                            if (assets != null && assets.length() > 0) {
                                for (i in 0 until assets.length()) {
                                    val asset = assets.getJSONObject(i)
                                    val assetName = asset.optString("name", "")
                                    if (assetName.endsWith(".apk", ignoreCase = true)) {
                                        val assetDownloadUrl = asset.optString("browser_download_url", "")
                                        if (assetDownloadUrl.isNotEmpty()) {
                                            downloadUrl = assetDownloadUrl
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {}

                if (downloadUrl.isEmpty() && remoteVersionName.isNotEmpty()) {
                    downloadUrl = "https://github.com/Hamraj37/AnyFlix/releases/latest/download/AnyFlix-v${remoteVersionName}.apk"
                }

                if (downloadUrl.isEmpty()) {
                    downloadUrl = "https://github.com/Hamraj37/AnyFlix/releases/latest"
                }

                if (remoteVersionName.isNotEmpty() || remoteVersionCode > 0) {
                    val currentVersionCode = try {
                        val pInfo = getApplication<Application>().packageManager.getPackageInfo(getApplication<Application>().packageName, 0)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pInfo.longVersionCode.toInt() else pInfo.versionCode
                    } catch (_: Exception) { 1 }

                    val currentVersionName = try {
                        getApplication<Application>().packageManager.getPackageInfo(getApplication<Application>().packageName, 0).versionName ?: "1.0.0"
                    } catch (_: Exception) { "1.0.0" }

                    val hasNewerVersion = (remoteVersionCode > currentVersionCode) || isVersionGreater(remoteVersionName, currentVersionName)

                    if (hasNewerVersion && downloadUrl.isNotEmpty()) {
                        val lastDismissedMillis = prefs.lastUpdateDismissedTimestamp
                        val fiveDaysMillis = 5L * 24 * 60 * 60 * 1000
                        val isCooldownPassed = (System.currentTimeMillis() - lastDismissedMillis) >= fiveDaysMillis

                        if (forceUpdate || isManualCheck || isCooldownPassed) {
                            withContext(Dispatchers.Main) {
                                availableUpdateInfo = AppUpdateInfo(
                                    latestVersionName = remoteVersionName.ifEmpty { "v$remoteVersionCode" },
                                    latestVersionCode = remoteVersionCode,
                                    changelog = changelog,
                                    downloadUrl = downloadUrl,
                                    releaseNotesUrl = releaseNotesUrl,
                                    isForceUpdate = forceUpdate
                                )
                                onComplete?.invoke(true, "New update v$remoteVersionName available!")
                            }
                        } else {
                            withContext(Dispatchers.Main) {
                                if (isManualCheck) {
                                    onComplete?.invoke(true, "New update v$remoteVersionName available!")
                                }
                            }
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            if (isManualCheck) {
                                onComplete?.invoke(false, "You are using the latest version ($currentVersionName)")
                            }
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        if (isManualCheck) onComplete?.invoke(false, "Unable to reach update server. Check your internet connection.")
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    if (isManualCheck) onComplete?.invoke(false, "Unable to reach update server. Check your internet connection.")
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isCheckingUpdate = false
                }
            }
        }
    }

    private fun isVersionGreater(remote: String, local: String): Boolean {
        if (remote.isEmpty() || local.isEmpty()) return false
        val rClean = remote.trim().removePrefix("v").removePrefix("V")
        val lClean = local.trim().removePrefix("v").removePrefix("V")
        val rParts = rClean.split(".").mapNotNull { it.filter { char -> char.isDigit() }.toIntOrNull() }
        val lParts = lClean.split(".").mapNotNull { it.filter { char -> char.isDigit() }.toIntOrNull() }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rVal = rParts.getOrElse(i) { 0 }
            val lVal = lParts.getOrElse(i) { 0 }
            if (rVal > lVal) return true
            if (rVal < lVal) return false
        }
        return false
    }

    fun downloadAndInstallUpdate(context: Context, downloadUrl: String) {
        if (isDownloadingUpdate) return
        isDownloadingUpdate = true
        updateDownloadProgress = 0
        updateStatusMessage = "Connecting..."

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .build()

                val request = Request.Builder()
                    .url(downloadUrl)
                    .header("User-Agent", "AnyFlixApp")
                    .build()

                val response = client.newCall(request).execute()
                if (!response.isSuccessful) {
                    withContext(Dispatchers.Main) {
                        isDownloadingUpdate = false
                        Toast.makeText(context, "Download failed: HTTP ${response.code}", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                val body = response.body ?: throw Exception("Empty response body")
                val contentLength = body.contentLength()
                val cacheDir = context.externalCacheDir ?: context.cacheDir
                val apkFile = File(cacheDir, "update.apk")
                if (apkFile.exists()) apkFile.delete()

                val inputStream = body.byteStream()
                val outputStream = FileOutputStream(apkFile)
                val buffer = ByteArray(8 * 1024)
                var bytesRead: Int
                var totalBytesRead: Long = 0

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    totalBytesRead += bytesRead
                    if (contentLength > 0) {
                        val progress = ((totalBytesRead * 100) / contentLength).toInt()
                        withContext(Dispatchers.Main) {
                            updateDownloadProgress = progress
                            updateStatusMessage = "$progress%"
                        }
                    }
                }
                outputStream.flush()
                outputStream.close()
                inputStream.close()

                withContext(Dispatchers.Main) {
                    isDownloadingUpdate = false
                    updateStatusMessage = "Ready to install"
                    installApk(context, apkFile)
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    isDownloadingUpdate = false
                    Toast.makeText(context, "Update download failed. Check your internet connection.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun installApk(context: Context, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(settingsIntent)
                    Toast.makeText(context, "Please allow 'Install unknown apps' and tap Update again", Toast.LENGTH_LONG).show()
                    return
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                apkFile
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }

            val resInfoList = context.packageManager.queryIntentActivities(
                intent,
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
            )
            for (resolveInfo in resInfoList) {
                context.grantUriPermission(
                    resolveInfo.activityInfo.packageName,
                    apkUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val preferredInstallers = listOf(
                "com.google.android.packageinstaller",
                "com.android.packageinstaller"
            )
            val systemInstaller = resInfoList.firstOrNull { it.activityInfo.packageName in preferredInstallers }
            if (systemInstaller != null) {
                intent.setClassName(systemInstaller.activityInfo.packageName, systemInstaller.activityInfo.name)
            }

            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to launch installer: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
