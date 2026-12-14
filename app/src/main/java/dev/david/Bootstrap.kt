package dev.david

import android.content.Context
import java.io.File

/**
 * Copies the frozen runtime out of `assets` on first launch (and again after an app
 * update). Assets are data — read, never executed — so this is legal on targetSdk 35.
 * Only `node` itself lives in `nativeLibraryDir`, which is the one place Android still
 * permits exec from.
 *
 * Assets are flattened in the APK, so the directory walk uses AssetManager.list().
 */
class Bootstrap(
    private val context: Context,
    private val root: File,
    private val version: String,
) {
    fun ensure() {
        val stamp = File(root, "usr/.version")
        if (stamp.isFile && stamp.readText().trim() == version) return

        copy("usr", File(root, "usr"))
        copy("pi", File(root, "pi"))
        copy("ext", File(root, "ext"))
        stamp.parentFile?.mkdirs()
        stamp.writeText(version)
    }

    private fun copy(
        assetDir: String,
        dest: File,
    ) {
        val am = context.assets
        val pending = ArrayDeque<String>().apply { add(assetDir) }
        val buffer = ByteArray(64 * 1024)

        while (pending.isNotEmpty()) {
            val path = pending.removeLast()
            val children = am.list(path).orEmpty()
            if (children.isEmpty()) {
                val out = File(dest, path.removePrefix("$assetDir/"))
                out.parentFile?.mkdirs()
                am.open(path).use { input ->
                    out.outputStream().use { output ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                        }
                    }
                }
                out.setReadable(true, true)
            } else {
                for (child in children) pending.add("$path/$child")
            }
        }
    }
}
