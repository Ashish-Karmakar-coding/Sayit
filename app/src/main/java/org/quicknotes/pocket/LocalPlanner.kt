package org.quicknotes.pocket

import android.app.ActivityManager
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

internal object NativePlanner {
    external fun supported(): Boolean
    external fun infer(path: ByteArray, command: ByteArray, threads: Int): ByteArray?
    external fun release()
    val available by lazy {
        try {
            System.loadLibrary("sayit")
            supported()
        } catch (_: LinkageError) { false }
    }
}

internal interface CommandPlanner {
    val enabled: Boolean
    suspend fun predict(text: String): Request?
}

internal class LocalPlanner(private val app: QuickNotes) : CommandPlanner {
    companion object {
        const val SHA = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897"
        const val SIZE = 1107409472L
        const val THREADS = 4
        const val IDLE_TIMEOUT_MS = 15_000L
    }
    private val model = File(app.noBackupFilesDir,"qwen3-1.7b-q4km.gguf")
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var idle: Job? = null
    val installed get() = model.length() == SIZE
    override var enabled: Boolean
        get() = app.preferences.getBoolean("agentEnabled",false) && installed
        set(on) {
            app.preferences.edit { putBoolean("agentEnabled",on) }
            if (!on) unload()
        }

    suspend fun install(uri: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(NativePlanner.available)
            val tmp = File.createTempFile("planner", ".part",app.noBackupFilesDir)
            try {
                val hash = MessageDigest.getInstance("SHA-256")
                var total = 0L
                checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val block = ByteArray(256 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(block)
                            if (n < 0) break
                            total += n
                            require(total <= SIZE)
                            hash.update(block,0,n)
                            output.write(block,0,n)
                        }
                    }
                }
                require(total == SIZE && hash.digest().joinToString("") { "%02x".format(it) } == SHA)
                NativePlanner.release()
                check(tmp.renameTo(model))
                // Prepare the prefix once during import, without any conversation data.
                try {
                    if (hasRoom()) checkNotNull(NativePlanner.infer(model.path.toByteArray(),byteArrayOf(),THREADS))
                } catch (e: Exception) {
                    model.delete()
                    throw e
                } finally {
                    NativePlanner.release()
                }
                enabled = true
            } finally { tmp.delete() }
        }
    }

    private fun hasRoom(): Boolean {
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return !info.lowMemory && (idle != null || info.availMem >= SIZE + info.threshold)
    }

    override suspend fun predict(text: String): Request? = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (!enabled || !AgentHarness.supported(text) || !NativePlanner.available) return@withLock null
            if (!hasRoom()) return@withLock null
            idle?.cancel()
            try {
                val raw = NativePlanner.infer(model.path.toByteArray(),text.toByteArray(),THREADS)
                ensureActive()
                if (raw == null || !enabled) null else AgentHarness.decode(text,raw.decodeToString())
            } finally {
                idle = scope.launch {
                    delay(IDLE_TIMEOUT_MS)
                    mutex.withLock {
                        // A later query may have replaced this timer while it waited for the lock.
                        if (idle === coroutineContext.job) release()
                    }
                }
            }
        }
    }

    private fun release() {
        if (idle != null) NativePlanner.release()
        idle = null
    }

    fun unload() {
        scope.launch { mutex.withLock { idle?.cancel(); release() } }
    }

    suspend fun remove() = withContext(Dispatchers.IO) {
        mutex.withLock {
            enabled = false
            release()
            check(!model.exists() || model.delete())
            File(model.path + ".b6500.prefix").delete()
            File(model.path + ".b6500.prefix.tmp").delete()
        }
    }
}
