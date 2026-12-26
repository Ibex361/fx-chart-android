package io.github.ibex361.zigzag

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.io.IOException

/** Node needs real files, not APK assets: the engine is copied to app storage whenever the build changes. */
object EngineFiles {
    fun install(ctx: Context): File {
        val root = File(ctx.filesDir, "nodejs-project")
        val stamp = File(ctx.filesDir, "nodejs-project.stamp")
        val current = BuildConfig.ENGINE_STAMP
        val fresh = !current.endsWith("-local") && stamp.exists() && stamp.readText() == current && File(root, "main.js").exists()
        if (fresh) return root
        stamp.delete()
        root.deleteRecursively() // never touches DATA_DIR, which is a separate folder
        copy(ctx.assets, "nodejs-project", root)
        if (!File(root, "main.js").exists()) throw IOException("engine files missing from the app")
        stamp.writeText(current)
        return root
    }

    private fun copy(am: AssetManager, path: String, dest: File) {
        val kids = am.list(path)
        if (kids.isNullOrEmpty()) {
            try {
                am.open(path).use { input ->
                    dest.parentFile?.mkdirs()
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
            } catch (e: IOException) {
                dest.mkdirs() // an empty directory
            }
        } else {
            dest.mkdirs()
            for (k in kids) copy(am, "$path/$k", File(dest, k))
        }
    }
}
