package com.mrl.headmouse

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String,
    val isUpdateAvailable: Boolean,
)

data class RemoteModelEntry(
    val id: String,
    val name: String,
    val file: String,
    val description: String,
    val downloadUrl: String,
)

object UpdateManager {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun checkForAppUpdate(
        onResult: (AppUpdateInfo) -> Unit,
        onError: (String) -> Unit,
    ) {
        io.execute {
            try {
                val manifest = runCatching { fetchText(BuildConfig.UPDATE_MANIFEST_URL) }.getOrNull()
                var code = BuildConfig.VERSION_CODE
                var name = BuildConfig.VERSION_NAME
                var apkUrl = ""
                var notes = ""

                if (!manifest.isNullOrBlank()) {
                    val obj = JSONObject(manifest)
                    code = obj.optInt("versionCode", code)
                    name = obj.optString("versionName", name)
                    apkUrl = obj.optString("apkUrl", "")
                    notes = obj.optString("releaseNotes", "")
                }

                // Also check GitHub Releases latest tag in case release asset is newer
                runCatching {
                    val gh = JSONObject(fetchText(BuildConfig.GITHUB_RELEASES_API))
                    val tag = gh.optString("tag_name", "")
                    val assets = gh.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val aName = asset.optString("name", "")
                            if (aName.endsWith(".apk")) {
                                val url = asset.optString("browser_download_url", "")
                                val ghVer = tag.removePrefix("android-v").removePrefix("v")
                                if (url.isNotBlank() && apkUrl.isBlank()) {
                                    apkUrl = url
                                }
                                if (gh.optString("body", "").isNotBlank() && notes.isBlank()) {
                                    notes = gh.optString("body", "")
                                }
                                if (ghVer.isNotBlank() && code <= BuildConfig.VERSION_CODE && ghVer != BuildConfig.VERSION_NAME) {
                                    name = ghVer
                                }
                                break
                            }
                        }
                    }
                }

                val hasNewer = code > BuildConfig.VERSION_CODE && apkUrl.isNotBlank()
                val info = AppUpdateInfo(code, name, apkUrl, notes, hasNewer)
                main.post { onResult(info) }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "Failed to check updates") }
            }
        }
    }

    fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit,
        onReadyToInstall: (Intent) -> Unit,
        onError: (String) -> Unit,
    ) {
        io.execute {
            try {
                val dlDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: throw IllegalStateException("Downloads directory unavailable")
                if (!dlDir.exists()) dlDir.mkdirs()
                val outFile = File(dlDir, "HeadMouse-update.apk")
                val tmpFile = File(dlDir, "HeadMouse-update.apk.part")
                downloadFile(apkUrl, tmpFile, onProgress)
                if (tmpFile.length() < 100_000L) {
                    tmpFile.delete()
                    throw IllegalStateException("Downloaded APK is invalid")
                }
                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)

                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile,
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                main.post { onReadyToInstall(installIntent) }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "APK download failed") }
            }
        }
    }

    fun fetchAvailableModels(
        onResult: (List<RemoteModelEntry>) -> Unit,
        onError: (String) -> Unit,
    ) {
        io.execute {
            try {
                val base = BuildConfig.MODELS_MANIFEST_URL.substringBeforeLast("/")
                val json = JSONObject(fetchText(BuildConfig.MODELS_MANIFEST_URL))
                val arr = json.optJSONArray("models")
                val list = mutableListOf<RemoteModelEntry>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val file = o.optString("file", "")
                        if (file.endsWith(".onnx")) {
                            list.add(
                                RemoteModelEntry(
                                    id = o.optString("id", file),
                                    name = o.optString("name", file),
                                    file = file,
                                    description = o.optString("description", ""),
                                    downloadUrl = "$base/$file",
                                )
                            )
                        }
                    }
                }
                main.post { onResult(list) }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "Model registry unreachable") }
            }
        }
    }

    fun downloadAndActivateModel(
        context: Context,
        entry: RemoteModelEntry,
        onProgress: (Int) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        io.execute {
            try {
                val targetFile = HeadMousePrefs.getOtaModelFile(context)
                val tmpFile = File(targetFile.parentFile, "active_eye_model.onnx.tmp")
                downloadFile(entry.downloadUrl, tmpFile, onProgress)
                if (tmpFile.length() < 100_000L) {
                    tmpFile.delete()
                    throw IllegalStateException("Downloaded ONNX file is empty/invalid")
                }

                // Verify ONNX model loads cleanly and has eye_state head before swapping
                val bytes = tmpFile.readBytes()
                OrtEnvironment.getEnvironment().createSession(bytes, OrtSession.SessionOptions()).use { s ->
                    if (!s.outputNames.contains("eye_state")) {
                        tmpFile.delete()
                        throw IllegalStateException("Model missing eye_state output")
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                tmpFile.renameTo(targetFile)
                HeadMousePrefs.setActiveModel(context, entry.name, entry.file)

                if (HeadMouseService.isRunning) {
                    context.startService(
                        Intent(context, HeadMouseService::class.java)
                            .setAction(HeadMouseService.ACTION_RELOAD_MODEL)
                    )
                }
                main.post { onSuccess(entry.name) }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "Model update failed") }
            }
        }
    }

    private fun fetchText(urlStr: String): String {
        val conn = openRedirectedConnection(urlStr)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, outFile: File, onProgress: (Int) -> Unit) {
        val conn = openRedirectedConnection(urlStr)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            main.post { onProgress(pct) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openRedirectedConnection(urlStr: String): HttpURLConnection {
        var current = urlStr
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Accept", "application/json, application/vnd.github+json, */*")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IllegalStateException("Redirect without Location")
                current = next
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    fun needsInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
}
