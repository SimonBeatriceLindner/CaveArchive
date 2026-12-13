package com.cavearchive.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.documentfile.provider.DocumentFile
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.io.File as JFile

private data class ParsedFileInfo(
    val baseName: String,
    val extension: String,
    val version: Int
)

private data class CaFileMeta(
    val fullPath: String,
    val driveId: String,
    val modifiedTime: String,
    val localPath: String
)

suspend fun uploadSurveyToDrive(
    context: Context,
    archive: ArchiveConfig,
    localFolderUri: Uri,
    survey: SurveyInfo,
    newName: String,
    junctions: List<JunctionData>,
    onLog: (String, Color) -> Unit
) = withContext(Dispatchers.IO) {
    fun getLog(resId: Int, vararg args: Any): String = context.getString(resId, *args)

    try {
        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_starting, newName), Color.Cyan) }
        val provider = RepositoryProviderFactory.getProvider(archive)
        val folderId = provider.resolveFolderId(context, archive.url)
        if (folderId.isBlank()) return@withContext

        val parent = DocumentFile.fromTreeUri(context, localFolderUri) ?: return@withContext
        val dbDocFile = parent.findFile("distox14.sqlite") ?: return@withContext

        val tempSrcDb = JFile(context.cacheDir, "temp_src_upload.sqlite")
        context.contentResolver.openInputStream(dbDocFile.uri)?.use { input ->
            FileOutputStream(tempSrcDb).use { output -> input.copyTo(output) }
        }

        val uploadZipFile = JFile(context.cacheDir, "$newName.zip")
        if (uploadZipFile.exists()) uploadZipFile.delete()
        val surveyDataJson = JSONObject()

        val srcDb = SQLiteDatabase.openDatabase(tempSrcDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            var realSurveyId = survey.id
            srcDb.query(
                "surveys",
                arrayOf("id"),
                "LOWER(name) = LOWER(?)",
                arrayOf(survey.name.trim()),
                null,
                null,
                null
            ).use { c ->
                if (c.moveToFirst()) realSurveyId = c.getInt(0)
            }
            withContext(Dispatchers.Main) {
                onLog(getLog(R.string.upload_processing, realSurveyId, survey.name), Color.Gray)
            }

            srcDb.query(
                "surveys",
                null,
                "id = ?",
                arrayOf(realSurveyId.toString()),
                null,
                null,
                null
            ).use { sc ->
                if (sc.moveToFirst()) {
                    surveyDataJson.put("name", newName)
                    surveyDataJson.put("day", sc.getString(sc.getColumnIndexOrThrow("day")))
                    surveyDataJson.put("team", sc.getString(sc.getColumnIndexOrThrow("team")))
                    surveyDataJson.put(
                        "comment",
                        sc.getString(sc.getColumnIndexOrThrow("comment"))
                    )
                    surveyDataJson.put(
                        "declination",
                        sc.getString(sc.getColumnIndexOrThrow("declination"))
                    )
                    surveyDataJson.put(
                        "init_station",
                        sc.getString(sc.getColumnIndexOrThrow("init_station"))
                    )
                    surveyDataJson.put("shotsFile", "caves/$newName.zip")
                }
            }

            val fixedsArray = JSONArray()
            srcDb.query(
                "fixeds",
                null,
                "surveyId = ?",
                arrayOf(realSurveyId.toString()),
                null,
                null,
                null
            ).use { fc ->
                while (fc.moveToNext()) {
                    val fixedsObj = JSONObject()
                    fixedsObj.put(
                        "station",
                        fc.getString(fc.getColumnIndexOrThrow("station"))
                    )
                    fixedsObj.put(
                        "longitude",
                        fc.getDouble(fc.getColumnIndexOrThrow("longitude"))
                    )
                    fixedsObj.put(
                        "latitude",
                        fc.getDouble(fc.getColumnIndexOrThrow("latitude"))
                    )
                    fixedsObj.put(
                        "altimetric",
                        fc.getDouble(fc.getColumnIndexOrThrow("altimetric"))
                    )
                    fixedsObj.put(
                        "altitude",
                        fc.getDouble(fc.getColumnIndexOrThrow("altitude"))
                    )
                    fixedsArray.put(fixedsObj)
                }
            }

            if (fixedsArray.length() > 0) {
                surveyDataJson.put("fixeds", fixedsArray)
            } else if (junctions.isEmpty()) {
                throw Exception("No coordinates (geopoint) found in the survey, and no branch junction was specified. Please connect this survey to an existing branch.")
            }

            // Generate TopoDroid Zip Archive
            val dateFormat = java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.US)
            val currentDate = dateFormat.format(java.util.Date())
            val manifestContent = "6.3.63 603063\n60\n$newName\n$currentDate\n"

            val sqlDump = StringBuilder()
            srcDb.query("surveys", null, "id = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                while (c.moveToNext()) {
                    sqlDump.append(rowToInsertSql("surveys", c, newNameOverride = newName)).append("\n")
                }
            }
            srcDb.query("plots", null, "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                while (c.moveToNext()) {
                    sqlDump.append(rowToInsertSql("plots", c)).append("\n")
                }
            }
            srcDb.query("shots", null, "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                while (c.moveToNext()) {
                    sqlDump.append(rowToInsertSql("shots", c)).append("\n")
                }
            }
            srcDb.query("fixeds", null, "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                while (c.moveToNext()) {
                    sqlDump.append(rowToInsertSql("fixeds", c)).append("\n")
                }
            }
            try {
                srcDb.query("audios", null, "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                    while (c.moveToNext()) {
                        sqlDump.append(rowToInsertSql("audios", c)).append("\n")
                    }
                }
            } catch (_: Exception) {}
            try {
                srcDb.query("photos", null, "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, null).use { c ->
                    while (c.moveToNext()) {
                        sqlDump.append(rowToInsertSql("photos", c)).append("\n")
                    }
                }
            } catch (_: Exception) {}

            // Query plot names from plots table in SQLite for realSurveyId
            val plotNames = mutableListOf<String>()
            try {
                srcDb.query("plots", arrayOf("name"), "surveyId = ?", arrayOf(realSurveyId.toString()), null, null, "id ASC").use { c ->
                    val nameIdx = c.getColumnIndex("name")
                    if (nameIdx != -1) {
                        while (c.moveToNext()) {
                            val pName = c.getString(nameIdx)
                            if (!pName.isNullOrBlank()) {
                                plotNames.add(pName.trim())
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            // Locate candidate folders (Documents/TDX/TopoDroid/<surveyName>/tdr, etc.)
            val candidateFolders = mutableSetOf<DocumentFile>()
            val photoFolders = mutableSetOf<DocumentFile>()
            val audioFolders = mutableSetOf<DocumentFile>()
            var noteFile: DocumentFile? = null

            val surveyFolder = parent.findFile(survey.name)
            if (surveyFolder != null && surveyFolder.isDirectory) {
                candidateFolders.add(surveyFolder)
                surveyFolder.findFile("tdr")?.let { if (it.isDirectory) candidateFolders.add(it) }
                surveyFolder.findFile("photo")?.let { if (it.isDirectory) photoFolders.add(it) }
                surveyFolder.findFile("audio")?.let { if (it.isDirectory) audioFolders.add(it) }
                surveyFolder.findFile("note")?.let { if (it.isDirectory) noteFile = it.findFile("${survey.name}.txt") }
            }
            if (noteFile == null) {
                parent.findFile("note")?.let { if (it.isDirectory) noteFile = it.findFile("${survey.name}.txt") }
            }

            if (!newName.equals(survey.name, ignoreCase = true)) {
                parent.findFile(newName)?.let { newFolder ->
                    if (newFolder.isDirectory) {
                        candidateFolders.add(newFolder)
                        newFolder.findFile("tdr")?.let { if (it.isDirectory) candidateFolders.add(it) }
                        newFolder.findFile("photo")?.let { if (it.isDirectory) photoFolders.add(it) }
                        newFolder.findFile("audio")?.let { if (it.isDirectory) audioFolders.add(it) }
                        if (noteFile == null) {
                            newFolder.findFile("note")?.let {
                                if (it.isDirectory) noteFile = it.findFile("$newName.txt") ?: it.findFile("${survey.name}.txt")
                            }
                        }
                    }
                }
            }
            parent.findFile("tdr")?.let { if (it.isDirectory) candidateFolders.add(it) }
            parent.findFile("photo")?.let { if (it.isDirectory) photoFolders.add(it) }
            parent.findFile("audio")?.let { if (it.isDirectory) audioFolders.add(it) }
            candidateFolders.add(parent)
            photoFolders.add(parent)
            audioFolders.add(parent)

            val addedZipEntries = mutableSetOf<String>()
            var drawingCount = 0

            java.util.zip.ZipOutputStream(FileOutputStream(uploadZipFile)).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("manifest"))
                zos.write(manifestContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("survey.sql"))
                zos.write(sqlDump.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Add note file if found
                if (noteFile != null) {
                    val zipEntryName = "$newName.txt"
                    val entryKey = zipEntryName.lowercase()
                    if (!addedZipEntries.contains(entryKey)) {
                        addedZipEntries.add(entryKey)
                        context.contentResolver.openInputStream(noteFile.uri)?.use { input ->
                            zos.putNextEntry(java.util.zip.ZipEntry(zipEntryName))
                            input.copyTo(zos)
                            zos.closeEntry()
                        }
                        withContext(Dispatchers.Main) {
                            onLog("Added note: $zipEntryName", Color.Gray)
                        }
                    }
                }

                // Primary Pass: Exact plot matching from plots table
                for (plotName in plotNames) {
                    val sName = survey.name
                    val candidates = listOf(
                        "$sName-$plotName.tdr",
                        "${sName}_$plotName.tdr",
                        "$plotName.tdr"
                    )

                    var drawingFile: DocumentFile? = null
                    for (folder in candidateFolders) {
                        for (cand in candidates) {
                            drawingFile = folder.findFile(cand)
                            if (drawingFile != null && !drawingFile.isDirectory) break
                        }
                        if (drawingFile != null) break

                        try {
                            drawingFile = folder.listFiles().find { f ->
                                val fn = f.name ?: ""
                                !f.isDirectory && fn.endsWith(".tdr", ignoreCase = true) &&
                                        !fn.endsWith(".bc", ignoreCase = true) &&
                                        !fn.endsWith(".bck", ignoreCase = true) &&
                                        candidates.any { c -> fn.equals(c, ignoreCase = true) }
                            }
                        } catch (_: Exception) {}
                        if (drawingFile != null) break
                    }

                    if (drawingFile != null) {
                        val zipEntryName = "$newName-$plotName.tdr"
                        val entryKey = zipEntryName.lowercase()

                        if (!addedZipEntries.contains(entryKey)) {
                            addedZipEntries.add(entryKey)
                            context.contentResolver.openInputStream(drawingFile.uri)?.use { input ->
                                zos.putNextEntry(java.util.zip.ZipEntry(zipEntryName))
                                input.copyTo(zos)
                                zos.closeEntry()
                            }
                            drawingCount++
                            withContext(Dispatchers.Main) {
                                onLog("Added drawing: $zipEntryName", Color.Gray)
                            }
                        }
                    }
                }

                // Fallback Pass: Match any .tdr file that starts strictly with survey.name + "-"
                candidateFolders.forEach { folder ->
                    try {
                        folder.listFiles().forEach { docFile ->
                            val fname = docFile.name ?: ""
                            if (!docFile.isDirectory && fname.endsWith(".tdr", ignoreCase = true) &&
                                !fname.endsWith(".bc", ignoreCase = true) &&
                                !fname.endsWith(".bck", ignoreCase = true)
                            ) {
                                val isMatch = fname.startsWith("${survey.name}-", ignoreCase = true) ||
                                        fname.startsWith("${survey.name}_", ignoreCase = true)

                                if (isMatch) {
                                    val zipEntryName = when {
                                        fname.startsWith("${survey.name}-", ignoreCase = true) ->
                                            fname.replaceFirst(Regex("^" + Regex.escape(survey.name) + "-", RegexOption.IGNORE_CASE), "$newName-")
                                        fname.startsWith("${survey.name}_", ignoreCase = true) ->
                                            fname.replaceFirst(Regex("^" + Regex.escape(survey.name) + "_", RegexOption.IGNORE_CASE), "$newName-")
                                        else -> fname
                                    }

                                    val entryKey = zipEntryName.lowercase()
                                    if (!addedZipEntries.contains(entryKey)) {
                                        addedZipEntries.add(entryKey)
                                        context.contentResolver.openInputStream(docFile.uri)?.use { input ->
                                            zos.putNextEntry(java.util.zip.ZipEntry(zipEntryName))
                                            input.copyTo(zos)
                                            zos.closeEntry()
                                        }
                                        drawingCount++
                                        withContext(Dispatchers.Main) {
                                            onLog("Added drawing: $zipEntryName", Color.Gray)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }

                // Add Photos and Audios
                var photoAudioCount = 0
                val mediaFolders = photoFolders + audioFolders
                mediaFolders.forEach { folder ->
                    try {
                        folder.listFiles().forEach { docFile ->
                            val fname = docFile.name ?: ""
                            if (!docFile.isDirectory && (fname.endsWith(".jpg", ignoreCase = true) || fname.endsWith(".png", ignoreCase = true) || fname.endsWith(".wav", ignoreCase = true))) {
                                val entryKey = fname.lowercase()
                                if (!addedZipEntries.contains(entryKey)) {
                                    addedZipEntries.add(entryKey)
                                    context.contentResolver.openInputStream(docFile.uri)?.use { input ->
                                        zos.putNextEntry(java.util.zip.ZipEntry(fname))
                                        input.copyTo(zos)
                                        zos.closeEntry()
                                    }
                                    photoAudioCount++
                                    withContext(Dispatchers.Main) {
                                        onLog("Added media: $fname", Color.Gray)
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }

                withContext(Dispatchers.Main) {
                    onLog("Zip archive built ($drawingCount drawings, $photoAudioCount media files included)", Color.Gray)
                }
            }
        } finally {
            srcDb.close()
        }

        val cavesFolderId = provider.getOrCreateFolder(context, folderId, "caves")
        val projectFolderId = provider.getOrCreateFolder(context, folderId, "project")

        withContext(Dispatchers.Main) {
            onLog(getLog(R.string.upload_cleaning), Color.Cyan)
        }
        val caveDirFiles = provider.listChildren(context, cavesFolderId)
        caveDirFiles.filter { it.name == "$newName.sqlite" || it.name == "$newName.zip" }.forEach {
            try {
                provider.deleteFile(context, it.id)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onLog(getLog(R.string.upload_duplicate_warning, it.name), Color.Yellow)
                }
            }
        }

        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_sqlite), Color.Cyan) }
        provider.uploadFile(context, cavesFolderId, "$newName.zip", uploadZipFile.readBytes(), "application/zip")

        val rootFiles = provider.listChildren(context, folderId)
        val cavesJsonPattern = Regex("caves([0-9a-fA-F]{5})\\.json")
        val cavesJsonFiles = rootFiles.mapNotNull { f ->
            val match = cavesJsonPattern.matchEntire(f.name)
            if (match != null) f to match.groupValues[1].toInt(16) else null
        }.sortedByDescending { it.second }

        val latestVersion = cavesJsonFiles.firstOrNull()?.second ?: 0
        val nextVersion = latestVersion + 1
        val nextName = "caves${nextVersion.toString(16).padStart(5, '0').uppercase()}.json"

        val caveJsonObject = if (cavesJsonFiles.isNotEmpty()) {
            val content = provider.downloadText(context, cavesJsonFiles.first().first)
            JSONObject(content)
        } else {
            JSONObject().apply { put("caves", JSONArray()) }
        }

        val cavesArray = caveJsonObject.optJSONArray("caves") ?: JSONArray().also {
            caveJsonObject.put(
                "caves",
                it
            )
        }
        var foundInCaves = false
        for (i in 0 until cavesArray.length()) {
            if (cavesArray.getJSONObject(i).getString("name") == newName) {
                cavesArray.put(i, surveyDataJson)
                foundInCaves = true
                break
            }
        }
        if (!foundInCaves) {
            cavesArray.put(surveyDataJson)
        }

        val projectDirFiles = provider.listChildren(context, projectFolderId)
        val tdPattern = Regex("(.+?)([0-9a-fA-F]{5})\\.tdconfig")

        var currentProjectPath = caveJsonObject.optString("projectFile")
        if (currentProjectPath.isEmpty()) {
            val safeArchiveName = archive.name.replace(Regex("[^a-zA-Z0-9]"), "_")
            currentProjectPath = "project/$safeArchiveName.tdconfig"
        }

        val baseName = currentProjectPath.split("/").last().let { name ->
            tdPattern.matchEntire(name)?.groupValues?.get(1) ?: name.removeSuffix(".tdconfig")
        }

        val versions = projectDirFiles.filter { it.name.startsWith(baseName) && it.name.endsWith(".tdconfig") }

        try {
            val updatedTdContent: String
            val nextTdName: String
            val nextTdPath: String

            if (versions.isEmpty()) {
                val nextVer = 1
                nextTdName = "$baseName${nextVer.toString(16).padStart(5, '0').uppercase()}.tdconfig"
                nextTdPath = "project/$nextTdName"

                val color = (Math.random() * 16777215).toInt()
                val sb = StringBuilder()
                sb.append("source\n")
                sb.append("  survey \"$baseName\"\n")
                sb.append("    load \"$newName\" -color $color\n")
                junctions.forEach { j ->
                    sb.append("    equate \"${j.firstStation}@$newName\" \"${j.secondStation}@${j.otherSurveyName}\"\n")
                }
                sb.append("  endsurvey\n")
                sb.append("endsource")
                updatedTdContent = sb.toString()
            } else {
                val latest = versions.mapNotNull { f ->
                    val m = tdPattern.matchEntire(f.name)
                    if (m != null) f to m.groupValues[2].toInt(16) else f to 0
                }.maxByOrNull { it.second }!!

                val currentFile = latest.first
                val nextVer = latest.second + 1
                nextTdName = "$baseName${nextVer.toString(16).padStart(5, '0').uppercase()}.tdconfig"
                nextTdPath = "project/$nextTdName"

                val content = provider.downloadText(context, currentFile)
                val lines = content.lines().toMutableList()
                val searchPattern = "load \"$newName\""

                if (!lines.any { it.trim().startsWith(searchPattern) }) {
                    var insertIndex = -1
                    for (i in lines.indices.reversed()) {
                        if (lines[i].trim().startsWith("load ") || lines[i].trim().startsWith("survey ")) {
                            insertIndex = i + 1; break
                        }
                    }
                    if (insertIndex != -1) {
                        val color = (Math.random() * 16777215).toInt()
                        lines.add(insertIndex, "    load \"$newName\" -color $color")
                        var equateIndex = lines.size - 1
                        for (i in lines.indices.reversed()) if (lines[i].trim() == "endsurvey") {
                            equateIndex = i; break
                        }
                        junctions.forEach { j ->
                            lines.add(
                                equateIndex,
                                "    equate \"${j.firstStation}@$newName\" \"${j.secondStation}@${j.otherSurveyName}\""
                            )
                            equateIndex++ // Important: move index forward for next equate
                        }
                    }
                    updatedTdContent = lines.joinToString("\n")
                } else {
                    updatedTdContent = ""
                }
            }

            if (updatedTdContent.isNotEmpty()) {
                val tdTempFile = JFile(context.cacheDir, "temp_project_${System.currentTimeMillis()}.tdconfig")
                tdTempFile.writeText(updatedTdContent, Charsets.UTF_8)
                provider.uploadFile(context, projectFolderId, nextTdName, tdTempFile.readBytes())
                if (tdTempFile.exists()) tdTempFile.delete()

                caveJsonObject.put("projectFile", nextTdPath)

                withContext(Dispatchers.Main) {
                    onLog(getLog(R.string.upload_version_created, nextTdName), Color.Green)
                }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onLog(getLog(R.string.upload_project_error, e.localizedMessage ?: ""), Color.Red)
            }
        }

        val jsonTempFile = JFile(context.cacheDir, "temp_json_${System.currentTimeMillis()}.json")
        jsonTempFile.writeText(caveJsonObject.toString(3), Charsets.UTF_8)
        provider.uploadFile(context, folderId, nextName, jsonTempFile.readBytes(), "application/json")

        tempSrcDb.delete(); uploadZipFile.delete(); if (jsonTempFile.exists()) jsonTempFile.delete()
        withContext(Dispatchers.Main) {
            onLog(getLog(R.string.upload_completed_version, nextName), Color.Green)
            onLog(getLog(R.string.upload_completed_success), Color.Green)
        }
    } catch (e: Exception) {
        e.printStackTrace()
        val msg = e.message ?: e.toString()
        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_error, msg), Color.Red) }
        throw e
    }
}

suspend fun uploadDemToDrive(
    context: Context,
    archive: ArchiveConfig,
    fileUri: Uri,
    fileName: String,
    onLog: (String, Color) -> Unit
) = withContext(Dispatchers.IO) {
    fun getLog(resId: Int, vararg args: Any): String = context.getString(resId, *args)
    try {
        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_starting, fileName), Color.Cyan) }
        val provider = RepositoryProviderFactory.getProvider(archive)
        val folderId = provider.resolveFolderId(context, archive.url)
        if (folderId.isBlank()) return@withContext

        val demFolderId = provider.getOrCreateFolder(context, folderId, "dem")

        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_dem), Color.Cyan) }

        val safeTempName = "temp_upload_dem_${System.currentTimeMillis()}"
        val tempFile = JFile(context.cacheDir, safeTempName)
        context.contentResolver.openInputStream(fileUri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        val cleanFileName = fileName.split("/").last()

        // Compress DEM file to zip before uploading
        val remoteFileName: String
        val targetUploadFile: JFile

        if (!cleanFileName.endsWith(".zip", ignoreCase = true)) {
            remoteFileName = "$cleanFileName.zip"
            targetUploadFile = JFile(context.cacheDir, "temp_upload_zip_${System.currentTimeMillis()}.zip")
            tempFile.inputStream().use { input ->
                zipStream(cleanFileName, input, targetUploadFile)
            }
        } else {
            remoteFileName = cleanFileName
            targetUploadFile = tempFile
        }

        provider.uploadFile(context, demFolderId, remoteFileName, targetUploadFile.readBytes())

        val rootFiles = provider.listChildren(context, folderId)
        val cavesJsonPattern = Regex("caves([0-9a-fA-F]{5})\\.json")
        val cavesJsonFiles = rootFiles.mapNotNull { f ->
            val match = cavesJsonPattern.matchEntire(f.name)
            if (match != null) f to match.groupValues[1].toInt(16) else null
        }.sortedByDescending { it.second }

        val latestVersion = cavesJsonFiles.firstOrNull()?.second ?: 0
        val nextVersion = latestVersion + 1
        val nextName = "caves${nextVersion.toString(16).padStart(5, '0').uppercase()}.json"

        val caveJsonObject = if (cavesJsonFiles.isNotEmpty()) {
            val content = provider.downloadText(context, cavesJsonFiles.first().first)
            JSONObject(content)
        } else {
            JSONObject().apply { put("caves", JSONArray()) }
        }

        caveJsonObject.put("demFile", "dem/$remoteFileName")

        val jsonFileTemp = JFile(context.cacheDir, "temp_json_${System.currentTimeMillis()}.json")
        jsonFileTemp.writeText(caveJsonObject.toString(3), Charsets.UTF_8)
        provider.uploadFile(context, folderId, nextName, jsonFileTemp.readBytes(), "application/json")

        tempFile.delete()
        if (targetUploadFile.exists()) targetUploadFile.delete()
        if (jsonFileTemp.exists()) jsonFileTemp.delete()

        withContext(Dispatchers.Main) {
            onLog(getLog(R.string.upload_completed_version, nextName), Color.Green)
            onLog(getLog(R.string.upload_completed_success), Color.Green)
        }
    } catch (e: Exception) {
        e.printStackTrace()
        val msg = e.message ?: e.toString()
        withContext(Dispatchers.Main) { onLog(getLog(R.string.upload_error, msg), Color.Red) }
        throw e
    }
}

suspend fun wipeManagedData(
        context: Context,
        localFolderUri: Uri,
        archiveId: Int? = null,
        onLog: (String, Color) -> Unit
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        fun getLog(resId: Int, vararg args: Any): String = context.getString(resId, *args)
        try {
            val parentFolder = DocumentFile.fromTreeUri(context, localFolderUri)
                ?: return@withContext false to "Local folder error"
            val dbDocFile = parentFolder.findFile("distox14.sqlite")
                ?: return@withContext false to "distox14.sqlite not found"

            val tempDb = JFile(context.cacheDir, "temp_wipe_${System.currentTimeMillis()}.sqlite")
            try {
                context.contentResolver.openInputStream(dbDocFile.uri)?.use { input ->
                    FileOutputStream(tempDb).use { output -> input.copyTo(output) }
                }

                SQLiteDatabase.openOrCreateDatabase(tempDb, null).use { db ->
                    db.beginTransaction()
                    try {
                        ensureCaveArchiveColumn(db)
                        val whereClause =
                            if (archiveId == null) "archiveId > 0" else "archiveId = ?"
                        val whereArgs =
                            if (archiveId == null) null else arrayOf(archiveId.toString())

                        withContext(Dispatchers.Main) {
                            onLog(getLog(R.string.wipe_starting, archiveId?.toString() ?: getLog(R.string.wipe_all)), Color.Cyan)
                        }

                        val surveyIdsToDelete = mutableListOf<String>()
                        val surveysToDelete = mutableListOf<String>()
                        db.query("surveys", arrayOf("id", "name"), whereClause, whereArgs, null, null, null).use { cursor ->
                            while (cursor.moveToNext()) {
                                surveyIdsToDelete.add(cursor.getInt(0).toString())
                                surveysToDelete.add(cursor.getString(1))
                            }
                        }

                        var fixedDeleted = 0
                        var shotsDeleted = 0
                        if (surveyIdsToDelete.isNotEmpty()) {
                            val inClause = surveyIdsToDelete.joinToString(",") { "?" }
                            val idArgs = surveyIdsToDelete.toTypedArray()

                            try { fixedDeleted = db.delete("fixeds", "surveyId IN ($inClause)", idArgs) } catch (_: Exception) {}
                            try { shotsDeleted = db.delete("shots", "surveyId IN ($inClause)", idArgs) } catch (_: Exception) {}
                            try { db.delete("plots", "surveyId IN ($inClause)", idArgs) } catch (_: Exception) {}
                            try { db.delete("photos", "surveyId IN ($inClause)", idArgs) } catch (_: Exception) {}
                            try { db.delete("audios", "surveyId IN ($inClause)", idArgs) } catch (_: Exception) {}
                        }

                        val surveysDeleted = db.delete("surveys", whereClause, whereArgs)

                        db.query(
                            "CA_Surveys",
                            arrayOf("file_name"),
                            if (archiveId == null) null else "archiveId = ?",
                            whereArgs,
                            null,
                            null,
                            null
                        ).use { cursor ->
                            while (cursor.moveToNext()) {
                                val fileName = cursor.getString(0).removeSuffix(".sqlite").removeSuffix(".zip")
                                surveysToDelete.add(fileName)
                                db.delete(
                                    "surveys",
                                    "name = ? AND archiveId = 0",
                                    arrayOf(fileName)
                                )
                                db.execSQL("DELETE FROM shots WHERE surveyId NOT IN (SELECT id FROM surveys)")
                                db.execSQL("DELETE FROM fixeds WHERE surveyId NOT IN (SELECT id FROM surveys)")
                            }
                        }

                        val parent = DocumentFile.fromTreeUri(context, localFolderUri)

                        // Delete specific survey folders
                        var deletedFoldersCount = 0
                        surveysToDelete.forEach { surveyName ->
                            parent?.findFile(surveyName)?.let { surveyFolder ->
                                if (surveyFolder.isDirectory) {
                                    surveyFolder.delete()
                                    deletedFoldersCount++
                                }
                            }
                        }
                        var deletedFilesCount = 0
                        db.query(
                            "CA_Files",
                            arrayOf("path", "local_path"),
                            if (archiveId == null) null else "archiveId = ?",
                            whereArgs,
                            null,
                            null,
                            null
                        ).use { cursor ->
                            while (cursor.moveToNext()) {
                                val localPath = cursor.getString(1)
                                if (!localPath.isNullOrEmpty()) {
                                    val lpParts = localPath.split("/")
                                    if (lpParts.size == 2) {
                                        val file = parent?.findFile(lpParts[0])?.findFile(lpParts[1])
                                        if (file?.delete() == true) deletedFilesCount++
                                    }
                                }
                            }
                        }
                        db.delete(
                            "CA_Files",
                            if (archiveId == null) null else "archiveId = ?",
                            whereArgs
                        )
                        db.delete(
                            "CA_Surveys",
                            if (archiveId == null) null else "archiveId = ?",
                            whereArgs
                        )

                        withContext(Dispatchers.Main) {
                            onLog(getLog(R.string.wipe_data_deleted, surveysDeleted, shotsDeleted, fixedDeleted), Color.Yellow)
                            onLog(getLog(R.string.wipe_files_deleted, deletedFilesCount), Color.Yellow)
                            if (deletedFoldersCount > 0) onLog("Deleted $deletedFoldersCount survey folders.", Color.Yellow)
                        }

                        if (archiveId == null) {
                            val archiveFolder = parent?.findFile("caves")
                            archiveFolder?.findFile("CaveArchive_synched_caves.json")?.delete()
                        }

                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }

                val outputStream = try {
                    context.contentResolver.openOutputStream(dbDocFile.uri, "wt")
                } catch (_: Exception) {
                    context.contentResolver.openOutputStream(dbDocFile.uri, "w")
                }
                outputStream?.use { output ->
                    tempDb.inputStream().use { input -> input.copyTo(output) }
                    output.flush()
                }
                return@withContext true to getLog(R.string.wipe_success)
            } finally {
                if (tempDb.exists()) tempDb.delete()
            }
        } catch (e: Exception) {
            return@withContext false to getLog(R.string.wipe_error, e.localizedMessage ?: "")
        }
    }

suspend fun downloadOneDriveFolder(
    context: Context,
    msalApp: ISingleAccountPublicClientApplication?,
    archive: ArchiveConfig,
    localFolderUri: Uri,
    onLog: (String, Color) -> Unit,
    onProgressLog: (String, Color) -> Unit
): Triple<Boolean, String, Int> {
    return withContext(Dispatchers.IO) {
        suspend fun safeLog(text: String, color: Color = Color.White) {
            withContext(Dispatchers.Main) { onLog(text, color) }
        }

        suspend fun safeUpdateLog(text: String, color: Color = Color.White) {
            withContext(Dispatchers.Main) { onProgressLog(text, color) }
        }

        fun checkCancelled(): Boolean = !isActive

        fun getLog(resId: Int, vararg args: Any): String = context.getString(resId, *args)

        suspend fun <T> runWithRetry(name: String, block: suspend () -> T): T {
            var lastEx: Throwable? = null
            var currentDelay = 2000L
            for (i in 1..3) {
                yield()
                try {
                    return withTimeout(300000) {
                        block()
                    }
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException && t !is kotlinx.coroutines.TimeoutCancellationException) {
                        throw t
                    }
                    lastEx = t
                    if (i < 3) {
                        safeLog("Retry $i/3: $name (${t.localizedMessage ?: "Error"})", Color.Yellow)
                        delay(currentDelay)
                        currentDelay *= 2
                    }
                }
            }
            throw lastEx ?: Exception("Task $name failed")
        }

        try {
            val provider = RepositoryProviderFactory.getProvider(archive, msalApp)
            if (!provider.isAuthenticated(context)) {
                return@withContext Triple(false, context.getString(R.string.btn_onedrive_login), 0)
            }

            val folderId = provider.resolveFolderId(context, archive.url)
            if (folderId.isBlank()) return@withContext Triple(false, getLog(R.string.download_error_invalid_url), 0)

            safeLog(getLog(R.string.download_connecting), Color.Cyan)
            val rootFiles = runWithRetry("file list") {
                provider.listChildren(context, folderId)
            }

            val cavesJsonPattern = Regex("caves([0-9a-fA-F]{5})\\.json")
            val latestCavesFile = rootFiles.mapNotNull { f ->
                val match = cavesJsonPattern.matchEntire(f.name)
                if (match != null) f to match.groupValues[1].toInt(16) else null
            }.maxByOrNull { it.second }?.first
                ?: return@withContext Triple(false, getLog(R.string.download_config_not_found), 0)

            safeLog(getLog(R.string.download_using_config, latestCavesFile.name), Color.Green)
            val jsonStr = runWithRetry("download ${latestCavesFile.name}") {
                provider.downloadText(context, latestCavesFile)
            }
            val caveJsonObject = JSONObject(jsonStr)
            val caves = caveJsonObject.getJSONArray("caves")

            val cavesFolderItem = rootFiles.find { it.name.equals("caves", true) && it.isFolder }

            val validCaveNames = mutableSetOf<String>()
            val validFilesPaths = mutableSetOf<String>()

            val parentFolder = DocumentFile.fromTreeUri(context, localFolderUri)
                ?: return@withContext Triple(false, "Local folder error", 0)
            val dbDocFile = parentFolder.findFile("distox14.sqlite")

            var totalUpdates = 0

            // --- PHASE 1: PRE-FETCH & DOWNLOAD ALL NETWORK FILES (Zero SQLite Transaction Locks) ---
            val downloadedSurveys = mutableMapOf<String, JFile>()
            val modifiedMap = mutableMapOf<String, String>()
            val caFilesModifiedMap = mutableMapOf<String, String>()

            if (dbDocFile != null) {
                val tempCheck = JFile(context.cacheDir, "temp_check_${System.currentTimeMillis()}.sqlite")
                try {
                    context.contentResolver.openInputStream(dbDocFile.uri)?.use { input ->
                        FileOutputStream(tempCheck).use { output -> input.copyTo(output) }
                    }
                    SQLiteDatabase.openDatabase(tempCheck.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { checkDb ->
                        ensureCaveArchiveColumn(checkDb)
                        checkDb.query("CA_Surveys", arrayOf("file_name", "modified_time"), "archiveId = ?", arrayOf(archive.id.toString()), null, null, null).use { cursor ->
                            while (cursor.moveToNext()) {
                                modifiedMap[cursor.getString(0)] = cursor.getString(1) ?: ""
                            }
                        }
                        checkDb.query("CA_Files", arrayOf("path", "modified_time"), "archiveId = ?", arrayOf(archive.id.toString()), null, null, null).use { cursor ->
                            while (cursor.moveToNext()) {
                                caFilesModifiedMap[cursor.getString(0)] = cursor.getString(1) ?: ""
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    tempCheck.delete()
                }
            }

            val remoteCaveFiles = if (cavesFolderItem != null) {
                runWithRetry("list caves folder") {
                    provider.listChildren(context, cavesFolderItem.id)
                }
            } else emptyList()

            for (i in 0 until caves.length()) {
                if (checkCancelled()) break
                val cave = caves.getJSONObject(i)
                val sNameWithPath = cave.getString("shotsFile")
                val sName = sNameWithPath.split("/").last()
                validCaveNames.add(sName)

                val baseName = sName.substringBeforeLast('.')
                val sFile = remoteCaveFiles.find { it.name == sName }
                    ?: remoteCaveFiles.find { it.name.substringBeforeLast('.') == baseName }

                if (sFile != null) {
                    val currentModifiedTime = sFile.lastModifiedTime
                    val existingModifiedTime = modifiedMap[sName] ?: modifiedMap[sFile.name]

                    if (existingModifiedTime == currentModifiedTime) {
                        safeLog(getLog(R.string.download_is_up_to_date, sName), Color.Gray)
                    } else {
                        val tShots = JFile(context.cacheDir, "temp_shots_${System.currentTimeMillis()}_$i.tmp")
                        try {
                            runWithRetry("download ${sFile.name}") {
                                FileOutputStream(tShots).use { out ->
                                    safeLog(getLog(R.string.download_downloading, sFile.name), Color.Gray)
                                    provider.downloadFileWithProgress(context, sFile, out) { pct ->
                                        safeUpdateLog(getLog(R.string.download_downloading_pct, sFile.name, pct), Color.Gray)
                                    }
                                }
                            }
                            downloadedSurveys[sName] = tShots
                        } catch (e: Exception) {
                            safeLog(getLog(R.string.download_error, "Error downloading ${sFile.name}: ${e.localizedMessage}"), Color.Red)
                            if (tShots.exists()) tShots.delete()
                        }
                    }
                } else {
                    safeLog(getLog(R.string.download_error_shots_not_found, sName), Color.Red)
                }
            }

            // Process DEMs & Project Files (Phase 1 pre-fetch, outside DB transaction)
            val pendingCaFilesMeta = mutableListOf<CaFileMeta>()

            suspend fun syncFilesListInternal(jsonArray: JSONArray, localDirName: String) {
                fun parseFileInfo(fileName: String): ParsedFileInfo {
                    val cleanName = if (fileName.endsWith(".zip", ignoreCase = true)) {
                        fileName.substring(0, fileName.length - 4)
                    } else {
                        fileName
                    }

                    val patternC = Regex("""^(.+)\.(asc|asci|ascii|tdconfig)([0-9a-fA-F]{5})$""", RegexOption.IGNORE_CASE)
                    val matchC = patternC.matchEntire(cleanName)
                    if (matchC != null) {
                        val base = matchC.groupValues[1]
                        val ext = matchC.groupValues[2]
                        val ver = matchC.groupValues[3].toIntOrNull(16) ?: 0
                        return ParsedFileInfo(base, ext, ver)
                    }

                    val patternBA = Regex("""^(.+?)([0-9a-fA-F]{5})\.(asc|asci|ascii|tdconfig)$""", RegexOption.IGNORE_CASE)
                    val matchBA = patternBA.matchEntire(cleanName)
                    if (matchBA != null) {
                        val base = matchBA.groupValues[1]
                        val ver = matchBA.groupValues[2].toIntOrNull(16) ?: 0
                        val ext = matchBA.groupValues[3]
                        return ParsedFileInfo(base, ext, ver)
                    }

                    val patternStd = Regex("""^(.+)\.(asc|asci|ascii|tdconfig)$""", RegexOption.IGNORE_CASE)
                    val matchStd = patternStd.matchEntire(cleanName)
                    if (matchStd != null) {
                        val base = matchStd.groupValues[1]
                        val ext = matchStd.groupValues[2]
                        return ParsedFileInfo(base, ext, 0)
                    }

                    val patternNoExtHex = Regex("""^(.+?)([0-9a-fA-F]{5})$""", RegexOption.IGNORE_CASE)
                    val matchNoExtHex = patternNoExtHex.matchEntire(cleanName)
                    if (matchNoExtHex != null) {
                        val base = matchNoExtHex.groupValues[1]
                        val ver = matchNoExtHex.groupValues[2].toIntOrNull(16) ?: 0
                        return ParsedFileInfo(base, "", ver)
                    }

                    val base = cleanName.substringBeforeLast('.')
                    val ext = if (cleanName.contains('.')) cleanName.substringAfterLast('.') else ""
                    return ParsedFileInfo(base, ext, 0)
                }

                fun cleanLocalName(fileName: String): String {
                    val nameOnly = fileName.split("/").last().split("\\").last()
                    val parsed = parseFileInfo(nameOnly)
                    return if (parsed.extension.isNotBlank()) {
                        "${parsed.baseName}.${parsed.extension}"
                    } else {
                        parsed.baseName
                    }
                }

                suspend fun saveStreamToTargetFile(
                    localDirName: String,
                    localName: String,
                    openInputStream: () -> java.io.InputStream,
                    totalBytes: Long,
                    logPrefix: String,
                    onProgress: (suspend (Long) -> Unit)? = null
                ): Boolean {
                    try {
                        val uriStr = Uri.decode(localFolderUri.toString())
                        if (uriStr.contains("primary:")) {
                            val subPath = uriStr.substringAfter("primary:").trim('/')
                            val rootPath = "/storage/emulated/0"
                            val targetDir = if (subPath.isBlank()) JFile(rootPath, localDirName) else JFile(JFile(rootPath, subPath), localDirName)
                            if (!targetDir.exists()) targetDir.mkdirs()
                            val targetFile = JFile(targetDir, localName)

                            openInputStream().use { inputStream ->
                                FileOutputStream(targetFile).use { out ->
                                    val buffer = ByteArray(65536)
                                    var bytesRead: Int
                                    var copiedBytes = 0L
                                    var lastPct = -1
                                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                                        yield()
                                        out.write(buffer, 0, bytesRead)
                                        copiedBytes += bytesRead
                                        if (onProgress != null) {
                                            onProgress(copiedBytes)
                                        } else if (totalBytes > 0) {
                                            val pct = ((copiedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                            if (pct != lastPct) {
                                                lastPct = pct
                                                safeUpdateLog(getLog(R.string.download_downloading_pct, "$logPrefix $localName", pct), Color.Gray)
                                            }
                                        }
                                    }
                                    out.flush()
                                }
                            }
                            return true
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        safeLog("Direct I/O error ($localName), falling back to SAF: ${e.localizedMessage ?: e.message}", Color.Gray)
                    }

                    try {
                        val destDir = parentFolder.listFiles().find { it.name.equals(localDirName, ignoreCase = true) && it.isDirectory }
                            ?: parentFolder.createDirectory(localDirName)

                        if (destDir != null) {
                            val mimeType = "application/octet-stream"
                            val target = destDir.findFile(localName) ?: destDir.createFile(mimeType, localName)
                            if (target != null) {
                                val outputStream = try {
                                    context.contentResolver.openOutputStream(target.uri, "wt")
                                } catch (_: Exception) {
                                    context.contentResolver.openOutputStream(target.uri, "w")
                                }
                                if (outputStream == null) {
                                    safeLog("SAF openOutputStream returned null for $localName", Color.Red)
                                    return false
                                }
                                outputStream.use { out ->
                                    openInputStream().use { inputStream ->
                                        val buffer = ByteArray(65536)
                                        var bytesRead: Int
                                        var copiedBytes = 0L
                                        var lastPct = -1
                                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                                            yield()
                                            out.write(buffer, 0, bytesRead)
                                            copiedBytes += bytesRead
                                            if (onProgress != null) {
                                                onProgress(copiedBytes)
                                            } else if (totalBytes > 0) {
                                                val pct = ((copiedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                                if (pct != lastPct) {
                                                    lastPct = pct
                                                    safeUpdateLog(getLog(R.string.download_downloading_pct, "$logPrefix $localName", pct), Color.Gray)
                                                }
                                            }
                                        }
                                        out.flush()
                                    }
                                }
                                return true
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        safeLog("SAF save error ($localName): ${e.localizedMessage ?: e.message}", Color.Red)
                    }
                    return false
                }

                for (j in 0 until jsonArray.length()) {
                    if (checkCancelled()) break
                    val fullPath = jsonArray.getString(j)
                    validFilesPaths.add(fullPath)
                    val parts = fullPath.split("/")
                    if (parts.size != 2) continue

                    val remoteDirName = parts[0]
                    val fileNameWithExt = parts[1]

                    val remoteFolderItem = rootFiles.find { it.name.equals(remoteDirName, true) && it.isFolder }
                    if (remoteFolderItem == null) continue

                    val remoteFiles = runWithRetry("list $remoteDirName") {
                        provider.listChildren(context, remoteFolderItem.id)
                    }

                    val targetInfo = parseFileInfo(fileNameWithExt)

                    val latestRemoteFile = remoteFiles.filter { f ->
                        if (f.isFolder) false
                        else {
                            val parsedExt = parseFileInfo(f.name).extension.lowercase()
                            val isZip = f.name.endsWith(".zip", ignoreCase = true)
                            if (localDirName.equals("DTM", ignoreCase = true)) {
                                isZip || parsedExt == "asc" || parsedExt == "asci" || parsedExt == "ascii"
                            } else if (localDirName.equals("thconfig", ignoreCase = true)) {
                                isZip || parsedExt == "tdconfig"
                            } else true
                        }
                    }.mapNotNull { f ->
                        val remoteInfo = parseFileInfo(f.name)
                        if (remoteInfo.baseName.equals(targetInfo.baseName, ignoreCase = true)) {
                            f to remoteInfo.version
                        } else null
                    }.maxWithOrNull(compareBy<Pair<RemoteFileItem, Int>> { it.second }.thenBy { it.first.lastModifiedTime })?.first

                    if (latestRemoteFile != null) {
                        val currentModifiedTime = latestRemoteFile.lastModifiedTime
                        val existingModifiedTime = caFilesModifiedMap[fullPath]
                        val needsUpdate = (existingModifiedTime != currentModifiedTime)

                        if (needsUpdate) {
                            val tempDownloadFile = JFile(context.cacheDir, "temp_download_${System.currentTimeMillis()}")
                            try {
                                runWithRetry("download ${latestRemoteFile.name}") {
                                    FileOutputStream(tempDownloadFile).use { out ->
                                        safeLog(getLog(R.string.download_downloading, latestRemoteFile.name), Color.Gray)
                                        provider.downloadFileWithProgress(context, latestRemoteFile, out) { pct ->
                                            safeUpdateLog(getLog(R.string.download_downloading_pct, latestRemoteFile.name, pct), Color.Gray)
                                        }
                                    }
                                }

                                val isZipped = isZipFile(tempDownloadFile)
                                var savedSuccessfully = false
                                var localName = cleanLocalName(latestRemoteFile.name)

                                if (isZipped) {
                                    try {
                                        java.util.zip.ZipFile(tempDownloadFile).use { zf ->
                                            val entries = zf.entries().asSequence().toList()
                                            val validEntries = entries.filter { entry ->
                                                if (entry.isDirectory) false
                                                else {
                                                    val entryName = entry.name.split("/").last().split("\\").last()
                                                    entryName.isNotBlank() && !entryName.startsWith(".")
                                                }
                                            }

                                            val targetEntry = validEntries.find { entry ->
                                                val entryName = entry.name.split("/").last().split("\\").last().lowercase()
                                                entryName.endsWith(".asc") || entryName.endsWith(".asci") || entryName.endsWith(".ascii")
                                            } ?: validEntries.firstOrNull()

                                            if (targetEntry != null) {
                                                val rawEntryName = targetEntry.name.split("/").last().split("\\").last()
                                                localName = cleanLocalName(rawEntryName)
                                                val uncompressedSize = targetEntry.size
                                                var lastPct = -1
                                                var lastLogTime = 0L
                                                var lastMbStr = ""

                                                safeLog("Unzipping $localName...", Color.Gray)

                                                savedSuccessfully = saveStreamToTargetFile(
                                                    localDirName = localDirName,
                                                    localName = localName,
                                                    openInputStream = { zf.getInputStream(targetEntry) },
                                                    totalBytes = uncompressedSize,
                                                    logPrefix = "Unzipping",
                                                    onProgress = { copiedBytes ->
                                                        if (uncompressedSize > 0) {
                                                            val pct = ((copiedBytes * 100) / uncompressedSize).toInt().coerceIn(0, 100)
                                                            if (pct != lastPct) {
                                                                lastPct = pct
                                                                safeUpdateLog("Unzipping $localName: $pct%", Color.Gray)
                                                            }
                                                        } else {
                                                            val now = System.currentTimeMillis()
                                                            val mbStr = String.format(java.util.Locale.US, "%.1f MB", copiedBytes / (1024.0 * 1024.0))
                                                            if (now - lastLogTime >= 500 && mbStr != lastMbStr) {
                                                                lastMbStr = mbStr
                                                                lastLogTime = now
                                                                safeUpdateLog("Unzipping $localName: $mbStr...", Color.Gray)
                                                            }
                                                        }
                                                    }
                                                )

                                                if (savedSuccessfully) {
                                                    safeLog("Unzip completed: $localName", Color.Green)
                                                }
                                            } else {
                                                safeLog("Unzip Error: No valid file entry found in zip archive", Color.Red)
                                            }
                                        }
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                        safeLog("Unzip Error: ${e.localizedMessage ?: e.message}", Color.Red)
                                    }
                                } else {
                                    localName = cleanLocalName(latestRemoteFile.name)
                                    val ext = parseFileInfo(latestRemoteFile.name).extension

                                    if (ext.equals("tdconfig", ignoreCase = true)) {
                                        try {
                                            val content = tempDownloadFile.readText(Charset.forName("UTF-8"))
                                            val surveyMatch = Regex("""\bsurvey\s+"([^"]+)"""").find(content)
                                            surveyMatch?.groupValues?.get(1)?.let { internalName ->
                                                localName = "$internalName.tdconfig"
                                            }
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        }
                                    }

                                    val totalLen = tempDownloadFile.length()
                                    var lastPct = -1

                                    safeLog("Saving $localName...", Color.Gray)

                                    savedSuccessfully = saveStreamToTargetFile(
                                        localDirName = localDirName,
                                        localName = localName,
                                        openInputStream = { tempDownloadFile.inputStream() },
                                        totalBytes = totalLen,
                                        logPrefix = "Saving",
                                        onProgress = { copiedBytes ->
                                            if (totalLen > 0) {
                                                val pct = ((copiedBytes * 100) / totalLen).toInt().coerceIn(0, 100)
                                                if (pct != lastPct) {
                                                    lastPct = pct
                                                    safeUpdateLog("Saving $localName: $pct%", Color.Gray)
                                                }
                                            }
                                        }
                                    )

                                    if (savedSuccessfully) {
                                        safeLog("Saved: $localName", Color.Green)
                                    }
                                }

                                if (savedSuccessfully) {
                                    pendingCaFilesMeta.add(
                                        CaFileMeta(
                                            fullPath = fullPath,
                                            driveId = latestRemoteFile.id,
                                            modifiedTime = currentModifiedTime,
                                            localPath = "$localDirName/$localName"
                                        )
                                    )
                                    totalUpdates++
                                }
                            } finally {
                                if (tempDownloadFile.exists()) tempDownloadFile.delete()
                            }
                        } else {
                            safeLog(getLog(R.string.download_is_up_to_date, latestRemoteFile.name), Color.Gray)
                        }
                    }
                }
            }

            val demFile = caveJsonObject.optString("demFile")
            if (demFile.isNotEmpty()) {
                syncFilesListInternal(JSONArray().put(demFile), "DTM")
            }

            safeLog("Checking project files...", Color.Cyan)
            val projectFile = caveJsonObject.optString("projectFile")
            if (projectFile.isNotEmpty()) {
                syncFilesListInternal(JSONArray().put(projectFile), "thconfig")
            }

            // --- PHASE 2: BATCH UPDATE SQLITE DATABASE (Fast In-Memory Transaction, All Network Downloads Complete) ---
            if (dbDocFile != null) {
                val suffix = System.currentTimeMillis()
                val tempDb = JFile(context.cacheDir, "temp_distox14_$suffix.sqlite")
                try {
                    safeLog(getLog(R.string.download_updating_db), Color.Cyan)
                    context.contentResolver.openInputStream(dbDocFile.uri)
                        ?.use { input -> FileOutputStream(tempDb).use { input.copyTo(it) } }

                    SQLiteDatabase.openOrCreateDatabase(tempDb, null).use { db ->
                        ensureCaveArchiveColumn(db)
                        val tableCreateSqls = mutableListOf<String>()
                        db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name IN ('surveys', 'plots', 'shots', 'fixeds', 'photos', 'audios')", null).use { c ->
                            while (c.moveToNext()) {
                                c.getString(0)?.let { tableCreateSqls.add(it) }
                            }
                        }
                        db.beginTransaction()
                        try {
                            for (i in 0 until caves.length()) {
                                if (checkCancelled()) break
                                val cave = caves.getJSONObject(i)
                                val name = cave.getString("name")
                                val sNameWithPath = cave.getString("shotsFile")
                                val sName = sNameWithPath.split("/").last()

                                val vals = ContentValues().apply {
                                    put("name", name); put("day", cave.optString("day", ""))
                                    put("team", cave.optString("team", ""))
                                    put("comment", cave.optString("comment", "")); put("archiveId", archive.id)
                                    put("declination", cave.optDouble("declination", 0.0))
                                    put("init_station", cave.optString("init_station", ""))
                                    put("xsections", 0); put("datamode", 0)
                                    put("extend", 0); put("created", 0); put("immutable", 0)
                                }

                                val sId = db.query("surveys", arrayOf("id"), "name = ?", arrayOf(name), null, null, null).use { c ->
                                    if (cursorToFirst(c)) {
                                        db.update("surveys", vals, "name = ?", arrayOf(name))
                                        c.getInt(0)
                                    } else {
                                        val next = db.rawQuery("SELECT MAX(id) FROM surveys", null).use { if (cursorToFirst(it)) it.getInt(0) + 1 else 1 }
                                        vals.put("id", next); db.insert("surveys", null, vals); next
                                    }
                                }

                                val hasJsonFixeds = cave.has("fixeds")
                                if (hasJsonFixeds) {
                                    val fixedsItem = cave.get("fixeds")
                                    val fixedsArray = if (fixedsItem is JSONArray) fixedsItem else JSONArray().put(fixedsItem)

                                    for (j in 0 until fixedsArray.length()) {
                                        val f = fixedsArray.getJSONObject(j)
                                        val station = f.optString("station", "")
                                        val fv = ContentValues().apply {
                                            put("surveyId", sId)
                                            put("station", station)
                                            put("longitude", f.optDouble("longitude", 0.0))
                                            put("latitude", f.optDouble("latitude", 0.0))
                                            put("altitude", f.optDouble("altitude", 0.0))
                                            put("altimetric", f.optDouble("altimetric", 0.0))
                                            put("comment", "")
                                            put("status", 0); put("cs_name", ""); put("cs_longitude", 0.0)
                                            put("cs_latitude", 0.0); put("cs_altitude", 0.0); put("source", 2)
                                            put("cs_decimals", 2); put("convergence", 0.0)
                                        }

                                        db.query("fixeds", arrayOf("id"), "surveyId = ? AND station = ?", arrayOf(sId.toString(), station), null, null, null).use { c ->
                                            if (cursorToFirst(c)) {
                                                db.update("fixeds", fv, "id = ?", arrayOf(c.getInt(0).toString()))
                                            } else {
                                                db.insert("fixeds", null, fv)
                                            }
                                        }
                                    }
                                }

                                val tShots = downloadedSurveys[sName]
                                val baseName = sName.substringBeforeLast('.')
                                val sFile = remoteCaveFiles.find { it.name == sName }
                                    ?: remoteCaveFiles.find { it.name.substringBeforeLast('.') == baseName }

                                if (tShots != null && tShots.exists() && sFile != null) {
                                    val metaVals = ContentValues().apply {
                                        put("archiveId", archive.id); put("file_name", sName)
                                        put("drive_id", sFile.id); put("modified_time", sFile.lastModifiedTime)
                                    }
                                    if (db.update("CA_Surveys", metaVals, "archiveId = ? AND file_name = ?", arrayOf(archive.id.toString(), sName)) == 0)
                                        db.insert("CA_Surveys", null, metaVals)

                                    val isZip = isZipFile(tShots) || sFile.name.endsWith(".zip", ignoreCase = true) || sName.endsWith(".zip", ignoreCase = true)

                                    var tempSqliteDb: JFile? = null
                                    val sDb: SQLiteDatabase? = if (isZip) {
                                        val zipEntries = extractZipContents(tShots)
                                        val sqlBytes = zipEntries["survey.sql"]
                                        val openedDb = if (sqlBytes != null) {
                                            tempSqliteDb = createTempDbFromSurveySql(context, sqlBytes, tableCreateSqls)
                                            if (tempSqliteDb != null) {
                                                SQLiteDatabase.openDatabase(tempSqliteDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                                            } else null
                                        } else null

                                        // Extract .tdr drawing files and .txt notes if present into TopoDroid survey folder structure
                                        val tdrEntries = if (!archive.isLightMode) zipEntries.filter { it.key.endsWith(".tdr", ignoreCase = true) } else emptyMap()
                                        val noteEntries = zipEntries.filter { it.key.endsWith(".txt", ignoreCase = true) }

                                        if (tdrEntries.isNotEmpty() || noteEntries.isNotEmpty()) {
                                            val surveyFolder = parentFolder.findFile(name) ?: parentFolder.createDirectory(name)
                                            surveyFolder?.let { sf ->
                                                val tdrFolder = sf.findFile("tdr") ?: sf.createDirectory("tdr")
                                                val noteFolder = sf.findFile("note") ?: sf.createDirectory("note")
                                                sf.findFile("tmp") ?: sf.createDirectory("tmp")
                                                sf.findFile("audio") ?: sf.createDirectory("audio")
                                                sf.findFile("out") ?: sf.createDirectory("out")
                                                sf.findFile("photo") ?: sf.createDirectory("photo")

                                                if (tdrEntries.isNotEmpty()) {
                                                    tdrFolder?.let { tfolder ->
                                                        tdrEntries.forEach { (tdrName, tdrBytes) ->
                                                            try {
                                                                val cleanTdrName = tdrName.split("/").last()
                                                                val existingTdr = tfolder.findFile(cleanTdrName)
                                                                val targetFile = existingTdr ?: tfolder.createFile("application/octet-stream", cleanTdrName)
                                                                targetFile?.let { tf ->
                                                                    context.contentResolver.openOutputStream(tf.uri, "w")?.use { out ->
                                                                        out.write(tdrBytes)
                                                                        out.flush()
                                                                    }
                                                                }
                                                            } catch (e: Exception) {
                                                                e.printStackTrace()
                                                            }
                                                        }
                                                    }
                                                }

                                                if (noteEntries.isNotEmpty()) {
                                                    noteFolder?.let { nfolder ->
                                                        noteEntries.forEach { (noteName, noteBytes) ->
                                                            try {
                                                                val cleanNoteName = noteName.split("/").last()
                                                                val existingNote = nfolder.findFile(cleanNoteName)
                                                                val targetFile = existingNote ?: nfolder.createFile("text/plain", cleanNoteName)
                                                                targetFile?.let { tf ->
                                                                    context.contentResolver.openOutputStream(tf.uri, "w")?.use { out ->
                                                                        out.write(noteBytes)
                                                                        out.flush()
                                                                    }
                                                                }
                                                            } catch (e: Exception) {
                                                                e.printStackTrace()
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // Extract Audios and Photos if present (only when not in light mode)
                                        if (!archive.isLightMode) {
                                            val audioEntries = zipEntries.filter { it.key.endsWith(".wav", ignoreCase = true) }
                                            val photoEntries = zipEntries.filter { it.key.endsWith(".jpg", ignoreCase = true) || it.key.endsWith(".png", ignoreCase = true) }

                                            if (audioEntries.isNotEmpty() || photoEntries.isNotEmpty()) {
                                                val surveyFolder = parentFolder.findFile(name) ?: parentFolder.createDirectory(name)
                                                surveyFolder?.let { sf ->
                                                    val audioFolder = sf.findFile("audio") ?: sf.createDirectory("audio")
                                                    val photoFolder = sf.findFile("photo") ?: sf.createDirectory("photo")

                                                    audioFolder?.let { afolder ->
                                                        audioEntries.forEach { (audioName, audioBytes) ->
                                                            try {
                                                                val cleanName = audioName.split("/").last()
                                                                val existingFile = afolder.findFile(cleanName)
                                                                val targetFile = existingFile ?: afolder.createFile("audio/wav", cleanName)
                                                                targetFile?.let { tf ->
                                                                    context.contentResolver.openOutputStream(tf.uri, "w")?.use { out ->
                                                                        out.write(audioBytes)
                                                                        out.flush()
                                                                    }
                                                                }
                                                            } catch (e: Exception) {
                                                                e.printStackTrace()
                                                            }
                                                        }
                                                    }

                                                    photoFolder?.let { pfolder ->
                                                        photoEntries.forEach { (photoName, photoBytes) ->
                                                            try {
                                                                val cleanName = photoName.split("/").last()
                                                                val mime = if (cleanName.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
                                                                val existingFile = pfolder.findFile(cleanName)
                                                                val targetFile = existingFile ?: pfolder.createFile(mime, cleanName)
                                                                targetFile?.let { tf ->
                                                                    context.contentResolver.openOutputStream(tf.uri, "w")?.use { out ->
                                                                        out.write(photoBytes)
                                                                        out.flush()
                                                                    }
                                                                }
                                                            } catch (e: Exception) {
                                                                e.printStackTrace()
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        openedDb
                                    } else {
                                        SQLiteDatabase.openDatabase(tShots.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                                    }

                                    try {
                                        if (sDb != null) {
                                            copyTempTableToDestDb(sDb, db, "shots", sId, archive.id, archive.isLightMode)
                                            if (!archive.isLightMode) {
                                                copyTempTableToDestDb(sDb, db, "plots", sId)
                                                copyTempTableToDestDb(sDb, db, "photos", sId)
                                                copyTempTableToDestDb(sDb, db, "audios", sId)
                                            }

                                            // If caves.json did NOT contain fixeds, check if sDb has fixeds
                                            if (!hasJsonFixeds) {
                                                copyTempTableToDestDb(sDb, db, "fixeds", sId)
                                            }
                                            totalUpdates++
                                        }
                                    } finally {
                                        sDb?.close()
                                        if (tempSqliteDb != null && tempSqliteDb.exists()) {
                                            tempSqliteDb.delete()
                                        }
                                    }
                                }
                            }

                            for (meta in pendingCaFilesMeta) {
                                val metaVals = ContentValues().apply {
                                    put("archiveId", archive.id)
                                    put("path", meta.fullPath)
                                    put("drive_id", meta.driveId)
                                    put("modified_time", meta.modifiedTime)
                                    put("local_path", meta.localPath)
                                }
                                val updatedRows = db.update("CA_Files", metaVals, "archiveId = ? AND path = ?", arrayOf(archive.id.toString(), meta.fullPath))
                                if (updatedRows == 0) {
                                    db.insert("CA_Files", null, metaVals)
                                }
                            }

                            // Cleanup Phase
                            safeLog("Starting cleanup phase...", Color.Cyan)

                            val activeLocalPaths = mutableSetOf<String>()
                            db.query("CA_Files", arrayOf("path", "local_path"), "archiveId = ?", arrayOf(archive.id.toString()), null, null, null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val cloudPath = cursor.getString(0)
                                    val localPath = cursor.getString(1)
                                    if (validFilesPaths.contains(cloudPath) && !localPath.isNullOrEmpty()) {
                                        activeLocalPaths.add(localPath.lowercase())
                                    }
                                }
                            }

                            db.query("CA_Surveys", arrayOf("file_name"), "archiveId = ?", arrayOf(archive.id.toString()), null, null, null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val fileName = cursor.getString(0)
                                    if (!validCaveNames.contains(fileName)) {
                                        val surveyName = fileName.removeSuffix(".sqlite").removeSuffix(".zip")
                                        db.delete("surveys", "name = ? AND archiveId = ?", arrayOf(surveyName, archive.id.toString()))
                                        db.delete("CA_Surveys", "file_name = ? AND archiveId = ?", arrayOf(fileName, archive.id.toString()))
                                        db.execSQL("DELETE FROM shots WHERE surveyId NOT IN (SELECT id FROM surveys)")
                                        db.execSQL("DELETE FROM fixeds WHERE surveyId NOT IN (SELECT id FROM surveys)")
                                        totalUpdates++
                                    }
                                }
                            }

                            db.query("CA_Files", arrayOf("path", "local_path"), "archiveId = ?", arrayOf(archive.id.toString()), null, null, null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val cloudPath = cursor.getString(0)
                                    val localPath = cursor.getString(1)
                                    if (!validFilesPaths.contains(cloudPath)) {
                                        if (!localPath.isNullOrEmpty()) {
                                            val lpLower = localPath.lowercase()
                                            if (!activeLocalPaths.contains(lpLower)) {
                                                val lpParts = localPath.split("/")
                                                if (lpParts.size == 2) {
                                                    parentFolder.findFile(lpParts[0])?.findFile(lpParts[1])?.delete()
                                                }
                                            }
                                        }
                                        db.delete("CA_Files", "path = ? AND archiveId = ?", arrayOf(cloudPath, archive.id.toString()))
                                        totalUpdates++
                                    }
                                }
                            }

                            if (!checkCancelled()) db.setTransactionSuccessful()
                        } finally {
                            if (db.inTransaction()) db.endTransaction()
                        }
                    }

                    if (!checkCancelled()) {
                        withContext(kotlinx.coroutines.NonCancellable) {
                            safeLog("Writing local database...", Color.Cyan)
                            val outputStream = try {
                                context.contentResolver.openOutputStream(dbDocFile.uri, "wt")
                            } catch (_: Exception) {
                                context.contentResolver.openOutputStream(dbDocFile.uri, "w")
                            }
                            outputStream?.use { out ->
                                tempDb.inputStream().use { it.copyTo(out) }
                                out.flush()
                            }
                            safeLog(getLog(R.string.download_db_updated, totalUpdates), Color.Green)
                        }
                    }
                } catch (e: Exception) {
                    safeLog("DB Error: ${e.localizedMessage}", Color.Red)
                } finally {
                    downloadedSurveys.values.forEach { if (it.exists()) it.delete() }
                    if (tempDb.exists()) tempDb.delete()
                }
            }

            return@withContext Triple(true, getLog(R.string.download_completed), totalUpdates)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) return@withContext Triple(false, getLog(R.string.download_interrupted), 0)
            return@withContext Triple(false, getLog(R.string.download_error, t.localizedMessage ?: ""), 0)
        }
    }
}
