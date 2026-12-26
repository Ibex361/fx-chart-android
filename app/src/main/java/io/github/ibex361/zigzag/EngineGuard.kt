package io.github.ibex361.zigzag

import android.content.Context
import java.io.File

/** Stops a crash loop: more than [MAX] engine starts inside [WINDOW_MS] and the service gives up and says so. */
object EngineGuard {
    private const val MAX = 4
    private const val WINDOW_MS = 120_000L
    private fun file(ctx: Context) = File(ctx.filesDir, "engine-starts.txt")

    /** Records a start; false when there have been too many recently. */
    fun allowStart(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        val f = file(ctx)
        val recent = (if (f.exists()) f.readLines() else emptyList()).mapNotNull { it.toLongOrNull() }.filter { now - it < WINDOW_MS }
        if (recent.size >= MAX) return false
        f.writeText((recent + now).joinToString("\n"))
        return true
    }

    /** The person opened the app or saved settings: a fresh start. */
    fun reset(ctx: Context) {
        file(ctx).delete()
    }
}
