package dev.david

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Unpacks the runtime on first launch and after each app update.
 *
 * The runtime ships as one zip rather than as loose assets: walking the asset tree with
 * AssetManager.list() silently skipped entire subtrees (539 of 1209 files, no error
 * reported), and a single ordered stream cannot lie about what is in it.
 *
 * Everything here is data — the bundle, the interpreter, the stdlib — except the two
 * executables, which live in `nativeLibraryDir` because that is the only place Android
 * still permits exec from. `usr/bin` entries are symlinks back to them, so the shell
 * sees ordinary command names and `python3` is simply on PATH.
 */
class Bootstrap(
    private val context: Context,
    private val root: File,
    private val nativeLib: File,
    private val version: String,
) {
    fun ensure() {
        relink()
        val stamp = File(root, "usr/.version")
        if (stamp.isFile && stamp.readText().trim() == version) return

        synchronized(LOCK) {
            if (stamp.isFile && stamp.readText().trim() == version) return
            unpack()
            clearModuleCache()
            // The stamp exists only once the whole tree is in place, so an interrupted
            // unpack is retried next launch rather than trusted.
            stamp.writeText(version)
        }
        relink()
    }

    /** jiti caches transpiled extensions under HOME, which survives extraction; without this
     * a changed extension keeps loading its previous code. */
    private fun clearModuleCache() {
        File(root, "home/.cache").deleteRecursively()
    }

    private fun unpack() {
        val staging = File(root, "staging")
        staging.deleteRecursively()
        staging.mkdirs()

        var files = 0
        val buffer = ByteArray(64 * 1024)
        context.assets.open(ZIP).use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(staging, entry.name)
                    if (!out.canonicalPath.startsWith(staging.canonicalPath)) {
                        throw IllegalStateException("entry escapes the staging dir: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { sink ->
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                sink.write(buffer, 0, n)
                            }
                        }
                        files += 1
                    }
                    zip.closeEntry()
                }
            }
        }
        Log.i(TAG, "unpacked $files files")

        for (dir in DIRS) {
            val target = File(root, dir)
            val staged = File(staging, dir)
            if (!staged.isDirectory) continue
            target.deleteRecursively()
            if (!staged.renameTo(target)) Log.w(TAG, "could not swap in $dir")
        }
        staging.deleteRecursively()
    }

    private fun relink() {
        val bin = File(root, "usr/bin")
        bin.mkdirs()
        for ((name, target) in LINKS) {
            val link = File(bin, name)
            link.delete()
            runCatching { Os.symlink(File(nativeLib, target).path, link.path) }
                .onFailure { Log.w(TAG, "symlink $name failed: ${it.message}") }
        }
    }

    companion object {
        const val TAG = "david"

        private const val ZIP = "runtime.zip"
        private val LOCK = Any()
        private val DIRS = listOf("usr", "pi", "ext")
        private val LINKS =
            mapOf(
                "node" to "libnode.so",
                "python3" to "libpython3.so",
                "python3.14" to "libpython3.so",
            )
    }
}
