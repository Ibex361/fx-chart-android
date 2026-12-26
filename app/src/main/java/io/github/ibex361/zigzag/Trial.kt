package io.github.ibex361.zigzag

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Expiry fixed when the APK is compiled (BuildConfig.EXPIRES_AT_MS; 0 = this is not a trial build).
 * The latest time ever seen is kept in a file, so setting the phone's clock back does not give more time.
 * This is a deterrent for honest testers, not protection against someone who clears the app's data or repackages the APK.
 */
class TrialClock(
    private val expiresAt: Long,
    private val seenFile: File,
    private val wallClock: () -> Long = { System.currentTimeMillis() },
) {
    val isTrial: Boolean get() = expiresAt > 0

    fun now(): Long {
        val seen = try { seenFile.readText().trim().toLong() } catch (_: Exception) { 0L }
        val t = maxOf(wallClock(), seen)
        if (seen == 0L || t - seen > 60_000) {
            try {
                val tmp = File(seenFile.path + ".tmp")
                tmp.writeText(t.toString())
                tmp.renameTo(seenFile)
            } catch (_: Exception) {}
        }
        return t
    }

    fun expired(): Boolean = isTrial && now() >= expiresAt

    fun endsText(): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(expiresAt))
}

object Trial {
    val isTrial: Boolean get() = BuildConfig.EXPIRES_AT_MS > 0

    private fun clock(ctx: Context) = TrialClock(BuildConfig.EXPIRES_AT_MS, File(ctx.filesDir, "trial-seen"))

    fun expired(ctx: Context): Boolean = isTrial && clock(ctx).expired()

    fun endsText(ctx: Context): String = clock(ctx).endsText()
}
