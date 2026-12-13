package com.cavearchive.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.FileOutputStream
import java.io.File as JFile

fun executeSqlScript(db: SQLiteDatabase, sqlContent: String) {
    db.beginTransaction()
    try {
        val lines = sqlContent.split('\n')
        val currentStmt = java.lang.StringBuilder()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("--") || trimmed.startsWith("//")) {
                continue
            }
            currentStmt.append(line).append("\n")
            if (trimmed.endsWith(";")) {
                val stmt = currentStmt.toString().trim()
                if (stmt.isNotEmpty()) {
                    try {
                        db.execSQL(stmt)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                currentStmt.setLength(0)
            }
        }

        // Execute any remaining statement that didn't end with a semicolon
        val finalStmt = currentStmt.toString().trim()
        if (finalStmt.isNotEmpty()) {
            try {
                db.execSQL(finalStmt)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

fun createTempDbFromSurveySql(context: Context, sqlBytes: ByteArray, tableCreateSqls: List<String>): JFile? {
    val tempDbFile = JFile(context.cacheDir, "temp_survey_sql_${System.currentTimeMillis()}_${(Math.random() * 1000).toInt()}.sqlite")
    if (tempDbFile.exists()) tempDbFile.delete()

    return try {
        val sqlText = String(sqlBytes, Charsets.UTF_8)

        // Parse exact column count for each table dynamically from survey.sql INSERT statements
        val tableColCounts = mutableMapOf<String, Int>()
        val insertRegex = Regex("""INSERT\s+into\s+(\w+)\s+values\s*\((.*)\)\s*;?""", RegexOption.IGNORE_CASE)

        sqlText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val match = insertRegex.matchEntire(trimmed)
            if (match != null) {
                val tableName = match.groupValues[1].lowercase()
                val valsStr = match.groupValues[2]
                var inQuote = false
                var commaCount = 0
                for (i in 0 until valsStr.length) {
                    val ch = valsStr[i]
                    if (ch == '"') {
                        inQuote = !inQuote
                    } else if (ch == ',' && !inQuote) {
                        commaCount++
                    }
                }
                val colCount = commaCount + 1
                val currentMax = tableColCounts[tableName] ?: 0
                if (colCount > currentMax) {
                    tableColCounts[tableName] = colCount
                }
            }
        }

        SQLiteDatabase.openOrCreateDatabase(tempDbFile, null).use { db ->
            tableColCounts.forEach { (tName, colCount) ->
                val colDefs = (0 until colCount).joinToString(", ") { i -> "col_$i TEXT" }
                try {
                    db.execSQL("CREATE TABLE IF NOT EXISTS $tName ($colDefs);")
                } catch (_: Exception) {}
            }
            executeSqlScript(db, sqlText)
        }
        tempDbFile
    } catch (e: Exception) {
        e.printStackTrace()
        if (tempDbFile.exists()) tempDbFile.delete()
        null
    }
}

fun rowToInsertSql(tableName: String, cursor: Cursor, newNameOverride: String? = null): String {
    val values = mutableListOf<String>()
    for (i in 0 until cursor.columnCount) {
        val colName = cursor.getColumnName(i)
        if (colName == "caveArchive" || colName == "archiveId") continue

        when (cursor.getType(i)) {
            Cursor.FIELD_TYPE_INTEGER -> values.add(cursor.getLong(i).toString())
            Cursor.FIELD_TYPE_FLOAT -> values.add(cursor.getDouble(i).toString())
            Cursor.FIELD_TYPE_STRING -> {
                var str = cursor.getString(i) ?: ""
                
                // Override the name field if requested (specifically for surveys table upload)
                if (tableName == "surveys" && colName == "name" && newNameOverride != null) {
                    str = newNameOverride
                }
                
                val escaped = str.replace("\"", "\"\"")
                values.add("\"$escaped\"")
            }
            Cursor.FIELD_TYPE_BLOB -> {
                val blob = cursor.getBlob(i)
                if (blob != null) {
                    val hex = blob.joinToString("") { "%02x".format(it) }
                    values.add("X'$hex'")
                } else {
                    values.add("''")
                }
            }
            else -> values.add("NULL")
        }
    }
    return "INSERT into $tableName values( ${values.joinToString(", ")} );"
}

fun ensureCaveArchiveColumn(db: SQLiteDatabase) {
    val tables = listOf("surveys")
    for (table in tables) {
        try {
            val cursor = db.rawQuery("SELECT * FROM $table LIMIT 0", null)
            val hasOld = cursor.getColumnIndex("caveArchive") != -1
            val hasNew = cursor.getColumnIndex("archiveId") != -1
            cursor.close()

            if (hasOld && !hasNew) {
                db.execSQL("ALTER TABLE $table ADD COLUMN archiveId INTEGER DEFAULT 0")
                db.execSQL("UPDATE $table SET archiveId = caveArchive")
            } else if (!hasNew) {
                db.execSQL("ALTER TABLE $table ADD COLUMN archiveId INTEGER DEFAULT 0")
            }
        } catch (e: Exception) {
            // Table might not exist yet
        }
    }
    db.execSQL("CREATE TABLE IF NOT EXISTS CA_Archives (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, url TEXT, is_auto_download INTEGER DEFAULT 0, repository_type TEXT DEFAULT 'ONEDRIVE')")
    db.execSQL("CREATE TABLE IF NOT EXISTS CA_Surveys (id INTEGER PRIMARY KEY AUTOINCREMENT, archiveId INTEGER, file_name TEXT, drive_id TEXT, modified_time TEXT)")
    db.execSQL("CREATE TABLE IF NOT EXISTS CA_Files (id INTEGER PRIMARY KEY AUTOINCREMENT, archiveId INTEGER, path TEXT, drive_id TEXT, modified_time TEXT)")

    try {
        val cursor = db.rawQuery("SELECT * FROM CA_Archives LIMIT 0", null)
        if (cursor.getColumnIndex("is_auto_download") == -1) {
            db.execSQL("ALTER TABLE CA_Archives ADD COLUMN is_auto_download INTEGER DEFAULT 0")
        }
        if (cursor.getColumnIndex("repository_type") == -1) {
            db.execSQL("ALTER TABLE CA_Archives ADD COLUMN repository_type TEXT DEFAULT 'ONEDRIVE'")
        }
        if (cursor.getColumnIndex("ftp_username") == -1) {
            db.execSQL("ALTER TABLE CA_Archives ADD COLUMN ftp_username TEXT DEFAULT ''")
        }
        if (cursor.getColumnIndex("ftp_password") == -1) {
            db.execSQL("ALTER TABLE CA_Archives ADD COLUMN ftp_password TEXT DEFAULT ''")
        }
        if (cursor.getColumnIndex("is_light_mode") == -1) {
            db.execSQL("ALTER TABLE CA_Archives ADD COLUMN is_light_mode INTEGER DEFAULT 0")
        }
        cursor.close()
    } catch (e: Exception) {}

    try {
        val cursor = db.rawQuery("SELECT * FROM CA_Files LIMIT 0", null)
        if (cursor.getColumnIndex("local_path") == -1) {
            db.execSQL("ALTER TABLE CA_Files ADD COLUMN local_path TEXT")
        }
        cursor.close()
    } catch (e: Exception) {}
}

fun cursorToFirst(c: Cursor?): Boolean = c?.moveToFirst() ?: false

fun copyTempTableToDestDb(
    sDb: SQLiteDatabase,
    destDb: SQLiteDatabase,
    tableName: String,
    sId: Int,
    archiveId: Int? = null,
    isLightMode: Boolean = false
) {
    try {
        sDb.query(tableName, null, null, null, null, null, null).use { sc ->
            if (cursorToFirst(sc)) {
                destDb.delete(tableName, "surveyId = ?", arrayOf(sId.toString()))

                val srcCols = sc.columnNames
                val isColBased = srcCols.isNotEmpty() && !srcCols[0].startsWith("col_")

                val allDestCols = destDb.query(tableName, null, "1=0", null, null, null, null).use { it.columnNames }
                    .filter { it != "archiveId" && it != "caveArchive" }

                val extendIdx = if (isColBased) sc.getColumnIndex("extend") else allDestCols.indexOf("extend")
                val fStationIdx = if (isColBased) sc.getColumnIndex("fStation") else allDestCols.indexOf("fStation")
                val tStationIdx = if (isColBased) sc.getColumnIndex("tStation") else allDestCols.indexOf("tStation")

                do {
                    if (isLightMode && tableName == "shots") {
                        val extVal = if (extendIdx != -1 && !sc.isNull(extendIdx)) sc.getInt(extendIdx) else 0
                        val fStat = if (fStationIdx != -1 && !sc.isNull(fStationIdx)) sc.getString(fStationIdx) else ""
                        val tStat = if (tStationIdx != -1 && !sc.isNull(tStationIdx)) sc.getString(tStationIdx) else ""
                        if (extVal == 2 || fStat.isBlank() || tStat.isBlank()) {
                            continue
                        }
                    }

                    val row = ContentValues()
                    if (isColBased) {
                        for (destCol in allDestCols) {
                            if (destCol == "surveyId") {
                                row.put("surveyId", sId)
                            } else {
                                val srcIdx = sc.getColumnIndex(destCol)
                                if (srcIdx != -1 && !sc.isNull(srcIdx)) {
                                    when (sc.getType(srcIdx)) {
                                        Cursor.FIELD_TYPE_INTEGER -> row.put(destCol, sc.getLong(srcIdx))
                                        Cursor.FIELD_TYPE_FLOAT -> row.put(destCol, sc.getDouble(srcIdx))
                                        Cursor.FIELD_TYPE_STRING -> row.put(destCol, sc.getString(srcIdx))
                                        Cursor.FIELD_TYPE_BLOB -> row.put(destCol, sc.getBlob(srcIdx))
                                        else -> row.putNull(destCol)
                                    }
                                }
                            }
                        }
                    } else {
                        if (tableName == "shots" || tableName == "plots" || tableName == "fixeds") {
                            if (sc.columnCount > 1 && !sc.isNull(1)) {
                                row.put("id", sc.getLong(1))
                            }
                            row.put("surveyId", sId)

                            for (srcIdx in 2 until minOf(sc.columnCount, allDestCols.size)) {
                                val destColName = allDestCols[srcIdx]
                                when (sc.getType(srcIdx)) {
                                    Cursor.FIELD_TYPE_INTEGER -> row.put(destColName, sc.getLong(srcIdx))
                                    Cursor.FIELD_TYPE_FLOAT -> row.put(destColName, sc.getDouble(srcIdx))
                                    Cursor.FIELD_TYPE_STRING -> row.put(destColName, sc.getString(srcIdx))
                                    Cursor.FIELD_TYPE_BLOB -> row.put(destColName, sc.getBlob(srcIdx))
                                    else -> row.putNull(destColName)
                                }
                            }
                        } else {
                            row.put("surveyId", sId)
                            for (srcIdx in 1 until minOf(sc.columnCount, allDestCols.size)) {
                                val destColName = allDestCols[srcIdx]
                                when (sc.getType(srcIdx)) {
                                    Cursor.FIELD_TYPE_INTEGER -> row.put(destColName, sc.getLong(srcIdx))
                                    Cursor.FIELD_TYPE_FLOAT -> row.put(destColName, sc.getDouble(srcIdx))
                                    Cursor.FIELD_TYPE_STRING -> row.put(destColName, sc.getString(srcIdx))
                                    Cursor.FIELD_TYPE_BLOB -> row.put(destColName, sc.getBlob(srcIdx))
                                    else -> row.putNull(destColName)
                                }
                            }
                        }
                    }

                    if (archiveId != null && tableName == "surveys") {
                        row.put("archiveId", archiveId)
                    }
                    destDb.insertWithOnConflict(tableName, null, row, SQLiteDatabase.CONFLICT_REPLACE)
                } while (sc.moveToNext())
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}


suspend fun migrateJsonToDb(context: Context, folderUri: Uri) = withContext(Dispatchers.IO) {
    try {
        val parent = DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext
        val archiveFolder = parent.findFile("CaveArchive") ?: return@withContext
        val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext

        val settingsFile = archiveFolder.findFile("CaveArchive_Settings.json")
        if (settingsFile != null) {
            val current = loadSettings(context, folderUri)
            if (current.isEmpty()) {
                val jsonStr = context.contentResolver.openInputStream(settingsFile.uri)
                    ?.use { it.bufferedReader().readText() } ?: ""
                val array = JSONObject(jsonStr).getJSONArray("archives")
                val toMigrate = List(array.length()) { i ->
                    val obj = array.getJSONObject(i)
                    ArchiveConfig(name = obj.getString("name"), url = obj.getString("url"))
                }
                if (toMigrate.isNotEmpty()) {
                    saveSettingsSuspend(context, folderUri, toMigrate)
                }
            }
        }

        val inventoryFile = archiveFolder.findFile("CaveArchive_files.json")
        if (inventoryFile != null) {
            val tempDb = JFile(context.cacheDir, "migrate_files_temp.sqlite")
            context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
                FileOutputStream(tempDb).use { output -> input.copyTo(output) }
            }

            SQLiteDatabase.openOrCreateDatabase(tempDb, null).use { db ->
                ensureCaveArchiveColumn(db)
                val count = db.rawQuery("SELECT COUNT(*) FROM CA_Files", null)
                    .use { if (it.moveToFirst()) it.getInt(0) else 0 }
                if (count == 0) {
                    val jsonStr = context.contentResolver.openInputStream(inventoryFile.uri)
                        ?.use { it.bufferedReader().readText() } ?: ""
                    val array = JSONObject(jsonStr).getJSONArray("downloaded_files")
                    val archives = loadSettings(context, folderUri)
                    if (archives.isNotEmpty()) {
                        val firstArchiveId = archives.first().id
                        db.beginTransaction()
                        try {
                            for (i in 0 until array.length()) {
                                val item = array.get(i)
                                val obj = if (item is JSONObject) item else null
                                if (obj != null) {
                                    val values = ContentValues().apply {
                                        put("archiveId", firstArchiveId)
                                        put("path", obj.getString("path"))
                                        put("drive_id", obj.getString("drive_id"))
                                        put("modified_time", obj.getString("modified_time"))
                                    }
                                    db.insert("CA_Files", null, values)
                                }
                            }
                            db.setTransactionSuccessful()
                        } finally {
                            db.endTransaction()
                        }
                    }
                }
            }
            val outputStream = try {
                context.contentResolver.openOutputStream(dbFile.uri, "wt")
            } catch (_: Exception) {
                context.contentResolver.openOutputStream(dbFile.uri, "w")
            }
            outputStream?.use { output ->
                tempDb.inputStream().use { input -> input.copyTo(output) }
                output.flush()
            }
           tempDb.delete()
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

suspend fun loadSettings(context: Context, folderUri: Uri): List<ArchiveConfig> {
    return withContext(Dispatchers.IO) {
        try {
            val parent =
                DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext emptyList()
            val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext emptyList()

            val tempDb = JFile(context.cacheDir, "load_settings_temp.sqlite")
            context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
                FileOutputStream(tempDb).use { output -> input.copyTo(output) }
            }

            val result = mutableListOf<ArchiveConfig>()
            SQLiteDatabase.openDatabase(tempDb.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                .use { db ->
                    ensureCaveArchiveColumn(db)
                    db.query("CA_Archives", null, null, null, null, null, null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val repoTypeStr = if (cursor.getColumnIndex("repository_type") != -1) cursor.getString(cursor.getColumnIndexOrThrow("repository_type")) else "ONEDRIVE"
                            val repoType = try { RepositoryType.valueOf(repoTypeStr) } catch (e: Exception) { RepositoryType.ONEDRIVE }
                            val isLight = if (cursor.getColumnIndex("is_light_mode") != -1) cursor.getInt(cursor.getColumnIndexOrThrow("is_light_mode")) == 1 else false
                            result.add(
                                ArchiveConfig(
                                    id = cursor.getInt(cursor.getColumnIndexOrThrow("id")),
                                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                                    url = cursor.getString(cursor.getColumnIndexOrThrow("url")),
                                    isAutoDownload = cursor.getInt(cursor.getColumnIndexOrThrow("is_auto_download")) == 1,
                                    repositoryType = repoType,
                                    ftpUsername = if (cursor.getColumnIndex("ftp_username") != -1) cursor.getString(cursor.getColumnIndexOrThrow("ftp_username")) ?: "" else "",
                                    ftpPassword = if (cursor.getColumnIndex("ftp_password") != -1) cursor.getString(cursor.getColumnIndexOrThrow("ftp_password")) ?: "" else "",
                                    isLightMode = isLight
                                )
                            )
                        }
                    }
                }
            tempDb.delete()
            result
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
}

suspend fun saveSettingsSuspend(context: Context, folderUri: Uri, archives: List<ArchiveConfig>) =
        withContext(Dispatchers.IO) {
            try {
                val parent = DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext
                val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext

                val tempDb = JFile(context.cacheDir, "save_settings_temp.sqlite")
                context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
                    FileOutputStream(tempDb).use { output -> input.copyTo(output) }
                }

                SQLiteDatabase.openOrCreateDatabase(tempDb, null).use { db ->
                    ensureCaveArchiveColumn(db)
                    db.beginTransaction()
                    try {
                        db.delete("CA_Archives", null, null)
                        for (archive in archives) {
                            val values = ContentValues().apply {
                                put("name", archive.name)
                                put("url", archive.url)
                                put("is_auto_download", if (archive.isAutoDownload) 1 else 0)
                                put("repository_type", archive.repositoryType.name)
                                put("ftp_username", archive.ftpUsername)
                                put("ftp_password", archive.ftpPassword)
                                put("is_light_mode", if (archive.isLightMode) 1 else 0)
                                if (archive.id > 0) put("id", archive.id)
                            }
                            db.insert("CA_Archives", null, values)
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }

                val outputStream = try {
                    context.contentResolver.openOutputStream(dbFile.uri, "wt")
                } catch (_: Exception) {
                    context.contentResolver.openOutputStream(dbFile.uri, "w")
                }
                outputStream?.use { output ->
                    tempDb.inputStream().use { input -> input.copyTo(output) }
                    output.flush()
                }
                tempDb.delete()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }






data class JunctionData(val firstStation: String, val otherSurveyName: String, val secondStation: String)
data class SurveyStationsData(val stations: List<String>, val hasGeopoint: Boolean)

suspend fun loadStationsAndGeopointFromDb(context: Context, folderUri: Uri, surveyId: Int): SurveyStationsData = withContext(Dispatchers.IO) {
    val stations = mutableSetOf<String>()
    var hasGeopoint = false
    try {
        val parent = DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext SurveyStationsData(emptyList(), false)
        val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext SurveyStationsData(emptyList(), false)
        val tempDb = JFile(context.cacheDir, "temp_load_stations.sqlite")
        context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
            FileOutputStream(tempDb).use { output -> input.copyTo(output) }
        }
        SQLiteDatabase.openDatabase(tempDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.query("shots", arrayOf("fStation", "tStation"), "surveyId = ?", arrayOf(surveyId.toString()), null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val f = cursor.getString(0)
                    val t = cursor.getString(1)
                    if (!f.isNullOrBlank()) stations.add(f)
                    if (!t.isNullOrBlank()) stations.add(t)
                }
            }
            db.query("fixeds", arrayOf("id"), "surveyId = ?", arrayOf(surveyId.toString()), null, null, "id LIMIT 1").use { cursor ->
                hasGeopoint = cursor.moveToFirst()
            }
        }
        tempDb.delete()
    } catch (e: Exception) { e.printStackTrace() }
    SurveyStationsData(stations.toList().sorted(), hasGeopoint)
}

suspend fun loadArchiveSurveysFromDb(context: Context, folderUri: Uri, archiveId: Int): List<SurveyInfo> = withContext(Dispatchers.IO) {
    val list = mutableListOf<SurveyInfo>()
    try {
        val parent = DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext emptyList()
        val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext emptyList()
        val tempDb = JFile(context.cacheDir, "temp_load_arch_surveys.sqlite")
        context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
            FileOutputStream(tempDb).use { output -> input.copyTo(output) }
        }
        SQLiteDatabase.openDatabase(tempDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.query("surveys", arrayOf("id", "name"), "archiveId = ?", arrayOf(archiveId.toString()), null, null, "name ASC").use { cursor ->
                while (cursor.moveToNext()) {
                    list.add(SurveyInfo(cursor.getInt(0), cursor.getString(1)))
                }
            }
        }
        tempDb.delete()
    } catch (e: Exception) { e.printStackTrace() }
    list
}

suspend fun loadSurveysFromDb(context: Context, folderUri: Uri): List<SurveyInfo> = withContext(Dispatchers.IO) {
    val list = mutableListOf<SurveyInfo>()
    try {
        val parent = DocumentFile.fromTreeUri(context, folderUri) ?: return@withContext emptyList()
        val dbFile = parent.findFile("distox14.sqlite") ?: return@withContext emptyList()
        val tempDb = JFile(context.cacheDir, "temp_load_surveys.sqlite")
        context.contentResolver.openInputStream(dbFile.uri)?.use { input ->
            FileOutputStream(tempDb).use { output -> input.copyTo(output) }
        }
        SQLiteDatabase.openDatabase(tempDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.query("surveys", arrayOf("id", "name"), null, null, null, null, "name ASC").use { cursor ->
                while (cursor.moveToNext()) {
                    list.add(SurveyInfo(cursor.getInt(0), cursor.getString(1)))
                }
            }
        }
        tempDb.delete()
    } catch (e: Exception) { e.printStackTrace() }
    list
}
