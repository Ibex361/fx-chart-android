package io.github.ibex361.zigzag

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.widget.Toast

/**
 * Files in and out of the chart page. A WebView has no file picker and no downloads of its own:
 * import opens Android's picker; export saves to the Downloads folder, as Chrome does
 * (before Android 10, Android's "Save as" screen asks where). No storage permission is needed for any of it.
 */
class WebFiles(private val activity: Activity) {
    private var chooser: ValueCallback<Array<Uri>>? = null
    private var waitingToSave: ByteArray? = null

    /** The page tapped a file field. The callback must always be answered, or the field stays dead. */
    fun choose(callback: ValueCallback<Array<Uri>>, multiple: Boolean): Boolean {
        chooser?.onReceiveValue(null)
        chooser = callback
        // Any type: file managers label .json and .txt files inconsistently and would grey them out. The page checks the content.
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        try {
            activity.startActivityForResult(pick, PICK)
        } catch (_: Exception) {
            chooser = null
            callback.onReceiveValue(null)
            tell("No file picker on this phone")
        }
        return true
    }

    fun onResult(request: Int, result: Int, data: Intent?) {
        val ok = result == Activity.RESULT_OK
        if (request == PICK) {
            val clip = data?.clipData
            val uris = when {
                !ok -> null
                clip != null -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                else -> data?.data?.let { arrayOf(it) }
            }
            chooser?.onReceiveValue(uris)
            chooser = null
        } else if (request == SAVE_AS) {
            val bytes = waitingToSave
            waitingToSave = null
            val uri = data?.data
            if (!ok || uri == null) return tell("Not saved")
            if (bytes == null) return tell("Not saved. Export again.")
            try { write(uri, bytes); tell("Saved") } catch (e: Exception) { tell("Could not save: ${e.message}") }
        }
    }

    /** Called by zigzag_shim.js, on a WebView thread. */
    @JavascriptInterface
    fun save(name: String, mime: String, base64: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val safe = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').take(150).ifEmpty { "download" }
            val type = mime.substringBefore(';').ifBlank { "application/octet-stream" }
            if (Build.VERSION.SDK_INT >= 29) toDownloads(safe, type, bytes) else saveAs(safe, type, bytes)
        } catch (e: Exception) {
            tell("Could not save $name: ${e.message}")
        }
    }

    @JavascriptInterface
    fun failed(name: String, why: String) = tell("Could not save $name: $why")

    private fun toDownloads(name: String, type: String, bytes: ByteArray) {
        val resolver = activity.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Downloads is not available")
        try {
            write(uri, bytes)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // Android renames a duplicate ("name (1).json"): show the name it really has
        val real = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        tell("Saved to Downloads/${real ?: name}")
    }

    private fun saveAs(name: String, type: String, bytes: ByteArray) = activity.runOnUiThread {
        waitingToSave = bytes
        val create = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type).putExtra(Intent.EXTRA_TITLE, name)
        try { activity.startActivityForResult(create, SAVE_AS) } catch (_: Exception) { tell("No file manager on this phone") }
    }

    private fun write(uri: Uri, bytes: ByteArray) {
        val out = activity.contentResolver.openOutputStream(uri) ?: error("cannot open the file")
        out.use { it.write(bytes) }
    }

    private fun tell(text: String) = activity.runOnUiThread { Toast.makeText(activity, text, Toast.LENGTH_LONG).show() }

    private companion object {
        const val PICK = 41
        const val SAVE_AS = 42
    }
}
