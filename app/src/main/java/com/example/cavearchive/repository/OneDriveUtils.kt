package com.cavearchive.app

import android.content.Context
import com.cavearchive.app.R
import com.cavearchive.app.ui.encodeFileName
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.exception.MsalException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.resume

data class OneDriveItem(
    val id: String,
    val name: String,
    val size: Long,
    val lastModifiedTime: String,
    val downloadUrl: String?,
    val isFolder: Boolean
)

suspend fun getOneDriveToken(
    context: Context,
    existingMsalApp: ISingleAccountPublicClientApplication? = null
): String? {
    var app = existingMsalApp
    if (app == null) {
        app = withContext(Dispatchers.Main) {
            kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                PublicClientApplication.createSingleAccountPublicClientApplication(
                    context.applicationContext,
                    R.raw.msal_config,
                    object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                        override fun onCreated(application: ISingleAccountPublicClientApplication) {
                            if (continuation.isActive) continuation.resume(application)
                        }

                        override fun onError(exception: MsalException) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                )
            }
        }
    }

    val currentApp = app ?: return null

    return withContext(Dispatchers.IO) {
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            currentApp.getCurrentAccountAsync(object : ISingleAccountPublicClientApplication.CurrentAccountCallback {
                override fun onAccountLoaded(activeAccount: IAccount?) {
                    if (activeAccount == null) {
                        if (continuation.isActive) continuation.resume(null)
                        return
                    }
                    val scopes = arrayOf("Files.ReadWrite", "User.Read")
                    currentApp.acquireTokenSilentAsync(
                        scopes,
                        activeAccount.authority,
                        object : com.microsoft.identity.client.SilentAuthenticationCallback {
                            override fun onSuccess(authenticationResult: IAuthenticationResult) {
                                if (continuation.isActive) continuation.resume(authenticationResult.accessToken)
                            }

                            override fun onError(exception: MsalException) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        }
                    )
                }

                override fun onAccountChanged(priorAccount: IAccount?, currentAccount: IAccount?) {
                    if (continuation.isActive) continuation.resume(null)
                }

                override fun onError(exception: MsalException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            })
        }
    }
}

fun listOneDriveFolderChildren(token: String, folderIdOrUrl: String): List<OneDriveItem> {
    val items = mutableListOf<OneDriveItem>()
    val endpoint = when {
        folderIdOrUrl.startsWith("http://") || folderIdOrUrl.startsWith("https://") -> {
            val encodedUrl = "u!" + android.util.Base64.encodeToString(
                folderIdOrUrl.toByteArray(Charsets.UTF_8),
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
            )
            "https://graph.microsoft.com/v1.0/shares/$encodedUrl/driveItem/children"
        }
        folderIdOrUrl.contains("/") -> {
            val cleanPath = folderIdOrUrl.trim('/').split("/").joinToString("/") { encodeFileName(it) }
            "https://graph.microsoft.com/v1.0/me/drive/root:/$cleanPath:/children"
        }
        else -> {
            "https://graph.microsoft.com/v1.0/me/drive/items/$folderIdOrUrl/children"
        }
    }

    var nextLink: String? = endpoint
    while (nextLink != null) {
        val url = java.net.URL(nextLink)
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 30000
        conn.readTimeout = 120000
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")

        if (conn.responseCode == 200) {
            val responseText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(responseText)
            val array = json.optJSONArray("value") ?: JSONArray()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.getString("id")
                val name = obj.getString("name")
                val size = obj.optLong("size", 0L)
                val modified = obj.optString("lastModifiedDateTime", "")
                val downloadUrl = obj.optString("@microsoft.graph.downloadUrl", null)
                val isFolder = obj.has("folder")
                items.add(OneDriveItem(id, name, size, modified, downloadUrl, isFolder))
            }
            val link = json.optString("@odata.nextLink", "")
            nextLink = if (link.isNotEmpty()) link else null
        } else {
            nextLink = null
        }
    }
    return items
}

fun resolveOneDriveFolderId(token: String, folderIdOrUrl: String): String {
    val clean = folderIdOrUrl.trim()
    if (clean.isBlank()) return ""

    if (!clean.startsWith("http://") && !clean.startsWith("https://") && !clean.contains("/")) {
        return clean
    }

    if (clean.startsWith("http://") || clean.startsWith("https://")) {
        val encodedUrl = "u!" + android.util.Base64.encodeToString(
            clean.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
        )
        val endpoint = "https://graph.microsoft.com/v1.0/shares/$encodedUrl/driveItem"
        val url = java.net.URL(endpoint)
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 30000
        conn.readTimeout = 120000
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")

        if (conn.responseCode == 200) {
            val responseText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(responseText).getString("id")
        } else {
            val errText = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
            throw Exception("Cannot resolve OneDrive folder link: HTTP ${conn.responseCode} ${errText ?: ""}")
        }
    }

    val cleanPath = clean.trim('/').split("/").joinToString("/") { encodeFileName(it) }
    val endpoint = "https://graph.microsoft.com/v1.0/me/drive/root:/$cleanPath"
    val url = java.net.URL(endpoint)
    val conn = url.openConnection() as java.net.HttpURLConnection
    conn.requestMethod = "GET"
    conn.connectTimeout = 15000
    conn.readTimeout = 30000
    conn.setRequestProperty("Authorization", "Bearer $token")
    conn.setRequestProperty("Accept", "application/json")

    if (conn.responseCode == 200) {
        val responseText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return JSONObject(responseText).getString("id")
    } else {
        val errText = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
        throw Exception("Cannot resolve OneDrive folder path: HTTP ${conn.responseCode} ${errText ?: ""}")
    }
}

fun getOrCreateOneDriveFolder(token: String, parentIdOrUrl: String, folderName: String): String {
    val existingItems = listOneDriveFolderChildren(token, parentIdOrUrl)
    val existingFolder = existingItems.find { it.name.equals(folderName, ignoreCase = true) && it.isFolder }
    if (existingFolder != null) return existingFolder.id

    val parentEndpoint = when {
        parentIdOrUrl.startsWith("http://") || parentIdOrUrl.startsWith("https://") -> {
            val encodedUrl = "u!" + android.util.Base64.encodeToString(
                parentIdOrUrl.toByteArray(Charsets.UTF_8),
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
            )
            "https://graph.microsoft.com/v1.0/shares/$encodedUrl/driveItem/children"
        }
        parentIdOrUrl.contains("/") -> {
            val cleanPath = parentIdOrUrl.trim('/').split("/").joinToString("/") { encodeFileName(it) }
            "https://graph.microsoft.com/v1.0/me/drive/root:/$cleanPath:/children"
        }
        else -> {
            "https://graph.microsoft.com/v1.0/me/drive/items/$parentIdOrUrl/children"
        }
    }

    val url = java.net.URL(parentEndpoint)
    val conn = url.openConnection() as java.net.HttpURLConnection
    conn.requestMethod = "POST"
    conn.connectTimeout = 15000
    conn.readTimeout = 30000
    conn.setRequestProperty("Authorization", "Bearer $token")
    conn.setRequestProperty("Content-Type", "application/json")
    conn.doOutput = true

    val body = JSONObject().apply {
        put("name", folderName)
        put("folder", JSONObject())
        put("@microsoft.graph.conflictBehavior", "replace")
    }

    val bodyBytes = body.toString().toByteArray(Charsets.UTF_8)
    conn.setFixedLengthStreamingMode(bodyBytes.size)
    conn.outputStream.use { it.write(bodyBytes) }

    if (conn.responseCode == 200 || conn.responseCode == 201) {
        val res = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return JSONObject(res).getString("id")
    } else {
        val errText = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
        throw Exception("Error creating folder $folderName: HTTP ${conn.responseCode} ${errText ?: ""}")
    }
}

fun uploadOneDriveFile(token: String, parentFolderId: String, fileName: String, fileBytes: ByteArray, contentType: String = "application/octet-stream"): OneDriveItem {
    val encodedName = encodeFileName(fileName)
    val endpoint = "https://graph.microsoft.com/v1.0/me/drive/items/$parentFolderId:/$encodedName:/content"

    val url = java.net.URL(endpoint)
    val conn = url.openConnection() as java.net.HttpURLConnection
    conn.requestMethod = "PUT"
    conn.connectTimeout = 30000
    conn.readTimeout = 120000
    conn.setRequestProperty("Authorization", "Bearer $token")
    conn.setRequestProperty("Content-Type", contentType)

    conn.setFixedLengthStreamingMode(fileBytes.size)
    conn.doOutput = true

    conn.outputStream.use { netOut ->
        netOut.write(fileBytes)
    }

    if (conn.responseCode == 200 || conn.responseCode == 201) {
        val res = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val obj = JSONObject(res)
        return OneDriveItem(
            id = obj.getString("id"),
            name = obj.getString("name"),
            size = obj.optLong("size", 0L),
            lastModifiedTime = obj.optString("lastModifiedDateTime", ""),
            downloadUrl = obj.optString("@microsoft.graph.downloadUrl", null),
            isFolder = obj.has("folder")
        )
    } else {
        val errText = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
        throw Exception("Error uploading $fileName: HTTP ${conn.responseCode} ${errText ?: ""}")
    }
}

fun deleteOneDriveFile(token: String, fileId: String) {
    val endpoint = "https://graph.microsoft.com/v1.0/me/drive/items/$fileId"
    val url = java.net.URL(endpoint)
    val conn = url.openConnection() as java.net.HttpURLConnection
    conn.requestMethod = "DELETE"
    conn.setRequestProperty("Authorization", "Bearer $token")
    conn.responseCode // execute
}

private fun openOneDriveInputStream(token: String, item: OneDriveItem): Pair<InputStream, Long> {
    val urlStr = item.downloadUrl ?: "https://graph.microsoft.com/v1.0/me/drive/items/${item.id}/content"
    var currentUrl = urlStr
    for (redirect in 0..5) {
        val url = java.net.URL(currentUrl)
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"
        conn.connectTimeout = 30000
        conn.readTimeout = 120000
        if (currentUrl.contains("graph.microsoft.com")) {
            conn.setRequestProperty("Authorization", "Bearer $token")
        }

        val code = conn.responseCode
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            val location = conn.getHeaderField("Location")
            if (location != null) {
                currentUrl = location
                continue
            }
        }
        if (code == 200) {
            val length = conn.contentLengthLong.let { if (it > 0) it else item.size }
            return conn.inputStream to length
        }
        val errText = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
        throw Exception("Error opening $urlStr: HTTP $code ${errText ?: ""}")
    }
    throw Exception("Too many redirects for $urlStr")
}

fun downloadOneDriveText(token: String, item: OneDriveItem): String {
    val (input, _) = openOneDriveInputStream(token, item)
    return input.bufferedReader(Charsets.UTF_8).use { it.readText() }
}

suspend fun downloadOneDriveFileWithProgress(
    token: String,
    item: OneDriveItem,
    outputStream: OutputStream,
    onProgress: suspend (Int) -> Unit
) {
    val (inStream, totalSize) = openOneDriveInputStream(token, item)
    var totalRead = 0L

    inStream.use { input ->
        outputStream.use { output ->
            val buffer = ByteArray(16384)
            var bytesRead: Int
            var lastPct = -1
            while (input.read(buffer).also { bytesRead = it } != -1) {
                yield()
                output.write(buffer, 0, bytesRead)
                totalRead += bytesRead
                if (totalSize > 0) {
                    val pct = ((totalRead * 100) / totalSize).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
            }
            output.flush()
        }
    }
}
