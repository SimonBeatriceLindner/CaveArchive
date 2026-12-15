package com.cavearchive.app

import android.content.Context
import com.cavearchive.app.R
import com.cavearchive.app.ui.encodeFileName
import com.microsoft.graph.models.DriveItem
import com.microsoft.graph.models.Folder
import com.microsoft.graph.serviceclient.GraphServiceClient
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.exception.MsalException
import com.microsoft.kiota.authentication.AccessTokenProvider
import com.microsoft.kiota.authentication.AllowedHostsValidator
import com.microsoft.kiota.authentication.BaseBearerTokenAuthenticationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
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

data class DriveAndItemId(
    val driveId: String,
    val itemId: String
)

fun createGraphClient(token: String): GraphServiceClient {
    val tokenProvider = object : AccessTokenProvider {
        override fun getAuthorizationToken(
            uri: java.net.URI,
            additionalAuthenticationContext: Map<String, Any>?
        ): String {
            return token
        }

        override fun getAllowedHostsValidator(): AllowedHostsValidator {
            return AllowedHostsValidator()
        }
    }
    val authProvider = BaseBearerTokenAuthenticationProvider(tokenProvider)
    return GraphServiceClient(authProvider)
}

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
                    val scopes = arrayOf("Files.ReadWrite.All", "User.Read")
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

suspend fun getGraphClient(
    context: Context,
    existingMsalApp: ISingleAccountPublicClientApplication? = null
): GraphServiceClient? {
    val token = getOneDriveToken(context, existingMsalApp) ?: return null
    return createGraphClient(token)
}

fun parseDriveAndItemId(graphClient: GraphServiceClient, resolvedId: String): DriveAndItemId {
    val clean = resolvedId.trim()
    if (clean.contains("|")) {
        val parts = clean.split("|", limit = 2)
        val driveId = parts[0]
        val itemId = parts[1]
        return DriveAndItemId(driveId, itemId)
    }
    if (clean.contains("!")) {
        val driveId = clean.substringBefore("!")
        val itemId = clean
        return DriveAndItemId(driveId, itemId)
    }
    val defaultDriveId = graphClient.me().drive().get()?.id ?: throw Exception("Cannot retrieve default user drive ID")
    return DriveAndItemId(defaultDriveId, clean)
}

fun resolveOneDriveFolderId(graphClient: GraphServiceClient, folderIdOrUrl: String): String {
    val clean = folderIdOrUrl.trim()
    if (clean.isBlank()) return ""

    if (clean.contains("|")) return clean

    if (clean.startsWith("http://") || clean.startsWith("https://")) {
        val shareId = "u!" + android.util.Base64.encodeToString(
            clean.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
        )
        val driveItem = graphClient.shares().bySharedDriveItemId(shareId).driveItem().get { requestConfig ->
            requestConfig.headers.add("Prefer", "redeemSharingLink")
        } ?: throw Exception("Cannot resolve OneDrive folder sharing link")

        val remote = driveItem.remoteItem
        val targetDriveId = remote?.parentReference?.driveId ?: driveItem.parentReference?.driveId
        val targetItemId = remote?.id ?: driveItem.id

        return if (targetDriveId != null && targetItemId != null) {
            "$targetDriveId|$targetItemId"
        } else if (targetItemId != null) {
            targetItemId
        } else {
            throw Exception("Failed to resolve driveId and itemId from sharing link")
        }
    }

    if (clean.contains("!")) {
        val driveId = clean.substringBefore("!")
        return "$driveId|$clean"
    }

    if (clean.contains("/")) {
        val cleanPath = clean.trim('/').split("/").joinToString("/") { encodeFileName(it) }
        val userDriveId = graphClient.me().drive().get()?.id ?: throw Exception("Cannot get user drive ID")
        val driveItem = graphClient.drives().byDriveId(userDriveId).items().byDriveItemId("root:/$cleanPath:").get()
        val targetDriveId = driveItem?.parentReference?.driveId ?: userDriveId
        val targetItemId = driveItem?.id ?: throw Exception("Cannot resolve OneDrive folder path: $folderIdOrUrl")
        return "$targetDriveId|$targetItemId"
    }

    return clean
}

fun resolveOneDriveFolderId(token: String, folderIdOrUrl: String): String {
    return resolveOneDriveFolderId(createGraphClient(token), folderIdOrUrl)
}

fun listOneDriveFolderChildren(graphClient: GraphServiceClient, folderIdOrUrl: String): List<OneDriveItem> {
    val items = mutableListOf<OneDriveItem>()
    val resolvedId = if (folderIdOrUrl.startsWith("http://") || folderIdOrUrl.startsWith("https://") || folderIdOrUrl.contains("/")) {
        resolveOneDriveFolderId(graphClient, folderIdOrUrl)
    } else {
        folderIdOrUrl
    }

    val (driveId, itemId) = parseDriveAndItemId(graphClient, resolvedId)

    val response = graphClient.drives()
        .byDriveId(driveId)
        .items()
        .byDriveItemId(itemId)
        .children()
        .get()

    val driveItems = response?.value ?: emptyList()
    for (obj in driveItems) {
        val id = obj.id ?: continue
        val fullId = if (id.contains("|")) id else "$driveId|$id"
        val name = obj.name ?: ""
        val size = obj.size ?: 0L
        val modified = obj.lastModifiedDateTime?.toString() ?: ""
        val downloadUrl = obj.additionalData?.get("@microsoft.graph.downloadUrl")?.toString()
        val isFolder = (obj.folder != null)
        items.add(OneDriveItem(fullId, name, size, modified, downloadUrl, isFolder))
    }
    return items
}

fun listOneDriveFolderChildren(token: String, folderIdOrUrl: String): List<OneDriveItem> {
    return listOneDriveFolderChildren(createGraphClient(token), folderIdOrUrl)
}

fun getOrCreateOneDriveFolder(graphClient: GraphServiceClient, parentIdOrUrl: String, folderName: String): String {
    val existingItems = listOneDriveFolderChildren(graphClient, parentIdOrUrl)
    val existingFolder = existingItems.find { it.name.equals(folderName, ignoreCase = true) && it.isFolder }
    if (existingFolder != null) return existingFolder.id

    val resolvedId = if (parentIdOrUrl.startsWith("http://") || parentIdOrUrl.startsWith("https://") || parentIdOrUrl.contains("/")) {
        resolveOneDriveFolderId(graphClient, parentIdOrUrl)
    } else {
        parentIdOrUrl
    }
    val (driveId, itemId) = parseDriveAndItemId(graphClient, resolvedId)

    val newFolder = DriveItem().apply {
        name = folderName
        folder = Folder()
        additionalData = mapOf("@microsoft.graph.conflictBehavior" to "replace")
    }

    val createdItem = graphClient.drives()
        .byDriveId(driveId)
        .items()
        .byDriveItemId(itemId)
        .children()
        .post(newFolder) ?: throw Exception("Error creating folder $folderName")

    val createdId = createdItem.id ?: throw Exception("Created folder has null id")
    return if (createdId.contains("|")) createdId else "$driveId|$createdId"
}

fun getOrCreateOneDriveFolder(token: String, parentIdOrUrl: String, folderName: String): String {
    return getOrCreateOneDriveFolder(createGraphClient(token), parentIdOrUrl, folderName)
}

fun uploadOneDriveFile(
    graphClient: GraphServiceClient,
    parentFolderId: String,
    fileName: String,
    fileBytes: ByteArray,
    contentType: String = "application/octet-stream"
): OneDriveItem {
    val (driveId, itemId) = parseDriveAndItemId(graphClient, parentFolderId)
    val encodedName = encodeFileName(fileName)
    val inputStream = java.io.ByteArrayInputStream(fileBytes)

    val uploadedItem = graphClient.drives()
        .byDriveId(driveId)
        .items()
        .byDriveItemId("$itemId:/$encodedName:")
        .content()
        .put(inputStream) ?: throw Exception("Error uploading $fileName")

    val itemIdStr = uploadedItem.id ?: ""
    val fullId = if (itemIdStr.contains("|")) itemIdStr else "$driveId|$itemIdStr"
    return OneDriveItem(
        id = fullId,
        name = uploadedItem.name ?: fileName,
        size = uploadedItem.size ?: fileBytes.size.toLong(),
        lastModifiedTime = uploadedItem.lastModifiedDateTime?.toString() ?: "",
        downloadUrl = uploadedItem.additionalData?.get("@microsoft.graph.downloadUrl")?.toString(),
        isFolder = (uploadedItem.folder != null)
    )
}

fun uploadOneDriveFile(
    token: String,
    parentFolderId: String,
    fileName: String,
    fileBytes: ByteArray,
    contentType: String = "application/octet-stream"
): OneDriveItem {
    return uploadOneDriveFile(createGraphClient(token), parentFolderId, fileName, fileBytes, contentType)
}

fun deleteOneDriveFile(graphClient: GraphServiceClient, fileId: String) {
    val (driveId, itemId) = parseDriveAndItemId(graphClient, fileId)
    graphClient.drives()
        .byDriveId(driveId)
        .items()
        .byDriveItemId(itemId)
        .delete()
}

fun deleteOneDriveFile(token: String, fileId: String) {
    deleteOneDriveFile(createGraphClient(token), fileId)
}

private fun openOneDriveInputStream(graphClient: GraphServiceClient, item: OneDriveItem): Pair<InputStream, Long> {
    if (!item.downloadUrl.isNullOrEmpty()) {
        var currentUrl = item.downloadUrl
        for (redirect in 0..5) {
            val url = java.net.URL(currentUrl)
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.requestMethod = "GET"
            conn.connectTimeout = 30000
            conn.readTimeout = 120000

            val code = conn.responseCode
            if (code in 301..308) {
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
            break
        }
    }

    val (driveId, itemId) = parseDriveAndItemId(graphClient, item.id)
    val inputStream = graphClient.drives()
        .byDriveId(driveId)
        .items()
        .byDriveItemId(itemId)
        .content()
        .get() ?: throw Exception("Cannot open stream for ${item.name}")

    return inputStream to item.size
}

fun downloadOneDriveText(graphClient: GraphServiceClient, item: OneDriveItem): String {
    val (input, _) = openOneDriveInputStream(graphClient, item)
    return input.bufferedReader(Charsets.UTF_8).use { it.readText() }
}

fun downloadOneDriveText(token: String, item: OneDriveItem): String {
    return downloadOneDriveText(createGraphClient(token), item)
}

suspend fun downloadOneDriveFileWithProgress(
    graphClient: GraphServiceClient,
    item: OneDriveItem,
    outputStream: OutputStream,
    onProgress: suspend (Int) -> Unit
) {
    val (inStream, totalSize) = openOneDriveInputStream(graphClient, item)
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

suspend fun downloadOneDriveFileWithProgress(
    token: String,
    item: OneDriveItem,
    outputStream: OutputStream,
    onProgress: suspend (Int) -> Unit
) {
    downloadOneDriveFileWithProgress(createGraphClient(token), item, outputStream, onProgress)
}
