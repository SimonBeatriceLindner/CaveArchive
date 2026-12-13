package com.cavearchive.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder

fun shareQrCodeImage(context: Context, bitmap: Bitmap, archiveName: String) {
    try {
        val cachePath = File(context.cacheDir, "images")
        cachePath.mkdirs()
        val cleanName = archiveName.replace(Regex("[^a-zA-Z0-9_]"), "_")
        val file = File(cachePath, "qr_${cleanName}.png")
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.flush()
        }

        val authority = "${context.packageName}.provider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, "Share QR Code").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "Error sharing QR code: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}

fun encodeFileName(fileName: String): String {
    return URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
}

fun getDisplayName(uri: Uri): String = uri.path?.split(":")?.lastOrNull() ?: uri.toString()

fun Modifier.drawVerticalScrollbar(
    state: LazyListState,
    color: Color = Color.Gray.copy(alpha = 0.6f),
    width: Dp = 4.dp
): Modifier = this.drawWithContent {
    drawContent()

    val firstVisibleElementIndex = state.layoutInfo.visibleItemsInfo.firstOrNull()?.index
    val elementCount = state.layoutInfo.totalItemsCount

    if (firstVisibleElementIndex != null && elementCount > 0) {
        val elementHeight = size.height / elementCount
        val scrollbarOffsetY = firstVisibleElementIndex * elementHeight
        val visibleItemsCount = state.layoutInfo.visibleItemsInfo.size
        val scrollbarHeight = (visibleItemsCount * elementHeight).coerceAtLeast(24.dp.toPx())

        val widthPx = width.toPx()

        drawRoundRect(
            color = color,
            topLeft = Offset(size.width - widthPx, scrollbarOffsetY),
            size = Size(widthPx, scrollbarHeight),
            cornerRadius = CornerRadius(widthPx / 2, widthPx / 2)
        )
    }
}
