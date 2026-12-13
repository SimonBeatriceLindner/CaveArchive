package com.cavearchive.app

import java.io.File as JFile

fun zipBytes(fileName: String, bytes: ByteArray): ByteArray {
    val baos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(baos).use { zos ->
        val entry = java.util.zip.ZipEntry(fileName)
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }
    return baos.toByteArray()
}

fun zipStream(fileName: String, input: java.io.InputStream, zipFile: JFile) {
    java.util.zip.ZipOutputStream(java.io.FileOutputStream(zipFile)).use { zos ->
        val entry = java.util.zip.ZipEntry(fileName)
        zos.putNextEntry(entry)
        input.copyTo(zos)
        zos.closeEntry()
    }
}

fun unzipFirstFile(zipBytes: ByteArray): Pair<String, ByteArray> {
    java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zipBytes)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            if (!entry.isDirectory) {
                val entryName = entry.name.split("/").last()
                val baos = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var read: Int
                while (zis.read(buffer).also { read = it } != -1) {
                    baos.write(buffer, 0, read)
                }
                return entryName to baos.toByteArray()
            }
            entry = zis.nextEntry
        }
    }
    throw Exception("No file found in zip archive")
}

fun isZipFile(file: JFile): Boolean {
    if (!file.exists() || file.length() < 4) return false
    return try {
        java.io.FileInputStream(file).use { fis ->
            val header = ByteArray(4)
            val read = fis.read(header)
            read == 4 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                ((header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                 (header[2] == 0x05.toByte() && header[3] == 0x06.toByte()) ||
                 (header[2] == 0x07.toByte() && header[3] == 0x08.toByte()))
        }
    } catch (_: Exception) {
        false
    }
}

fun extractZipContents(zipFile: JFile): Map<String, ByteArray> {
    val result = mutableMapOf<String, ByteArray>()
    try {
        java.util.zip.ZipInputStream(java.io.FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val entryName = entry.name.split("/").last()
                    val baos = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (zis.read(buffer).also { read = it } != -1) {
                        baos.write(buffer, 0, read)
                    }
                    result[entryName] = baos.toByteArray()
                }
                entry = zis.nextEntry
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return result
}
