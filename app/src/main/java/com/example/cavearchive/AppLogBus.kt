package com.cavearchive.app

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLogBus {
    private val _logs = MutableSharedFlow<LogMessage>(extraBufferCapacity = 50)
    val logs = _logs.asSharedFlow()

    private val fileMutex = Mutex()

    fun emitLog(message: String, color: Color = Color.White, context: Context? = null) {
        val currentTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _logs.tryEmit(LogMessage(message, color, currentTime))

        if (context != null) {
            // Launch in a separate coroutine scope to await Mutex without blocking
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                appendLogToFile(context, "[$currentTime] $message")
            }
        }
    }

    private suspend fun appendLogToFile(context: Context, logLine: String) {
        fileMutex.withLock {
            try {
                val logFile = File(context.filesDir, "app_logs.txt")
                if (logFile.exists() && logFile.length() > 512 * 1024) {
                    try { logFile.delete() } catch (_: Exception) {}
                }
                FileOutputStream(logFile, true).use { fos ->
                    fos.write((logLine + "\n").toByteArray())
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    suspend fun readAndClearLogs(context: Context): List<String> = withContext(Dispatchers.IO) {
        fileMutex.withLock {
            val logFile = File(context.filesDir, "app_logs.txt")
            if (!logFile.exists()) return@withLock emptyList()

            val lines = try {
                logFile.useLines { sequence ->
                    val deque = ArrayDeque<String>(500)
                    for (line in sequence) {
                        if (deque.size >= 500) {
                            deque.removeFirst()
                        }
                        deque.addLast(line)
                    }
                    deque.toList()
                }
            } catch (e: Exception) {
                emptyList()
            }

            try {
                logFile.delete() // Delete the file entirely instead of just writing ""
            } catch (e: Exception) {
                e.printStackTrace()
            }

            lines
        }
    }
}
