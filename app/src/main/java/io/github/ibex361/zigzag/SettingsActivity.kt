package io.github.ibex361.zigzag

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Replaces the web app's .env file. Values are stored encrypted (SecretStore) and handed to the engine as environment
 * variables with the names server.js already reads. Cloud bar cache (R2) is deliberately not offered.
 */
class SettingsActivity : Activity() {
    private val inputs = LinkedHashMap<String, EditText>()
    private lateinit var port: EditText
    private lateinit var wake: Switch
    private lateinit var store: SecretStore
    private var oldPort = Schema.DEFAULT_PORT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SecretStore(this)
        val saved = store.load()
        oldPort = saved[Schema.PORT]?.toIntOrNull() ?: Schema.DEFAULT_PORT

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 32, 40, 64) }
        fun label(t: String, size: Float = 14f, color: String = "#9db2bd") = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.parseColor(color)); setPadding(0, 24, 0, 4)
        }
        fun edit(value: String, hint: String, secret: Boolean) = EditText(this).apply {
            setText(value); this.hint = hint; setSingleLine(true)
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#5d6b75"))
            inputType = InputType.TYPE_CLASS_TEXT or (if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI)
        }

        col.addView(label("Engine settings", 22f, "#ffffff"))
        col.addView(label("Stored encrypted on this phone, never uploaded. Deriv needs nothing. Fill in only the sources you use.", 13f))

        var section = ""
        for (f in Schema.fields) {
            if (f.section != section) { section = f.section; col.addView(label(section, 17f, "#2962ff")) }
            col.addView(label(f.label))
            val e = edit(saved[f.key].orEmpty(), f.hint, f.secret)
            inputs[f.key] = e
            col.addView(e)
        }

        col.addView(label("Phone", 17f, "#2962ff"))
        col.addView(label("Port (default ${Schema.DEFAULT_PORT})"))
        port = edit(saved[Schema.PORT].orEmpty(), Schema.DEFAULT_PORT.toString(), false).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        col.addView(port)
        wake = Switch(this).apply {
            text = "Keep the CPU awake (alerts and live prices with the screen off; uses more battery)"
            setTextColor(Color.parseColor("#d1d4dc"))
            isChecked = saved[Schema.WAKELOCK] != "0"
            setPadding(0, 24, 0, 8)
        }
        col.addView(wake)

        col.addView(Button(this).apply {
            text = "Battery optimisation settings"
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(this@SettingsActivity, "Open Settings > Apps > Zigzag > Battery and choose Unrestricted.", Toast.LENGTH_LONG).show() }
            }
        })
        col.addView(Button(this).apply { text = "Save and restart engine"; setOnClickListener { save() } })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#131722"))
            isFillViewport = true
            addView(col, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
    }

    private fun save() {
        val values = LinkedHashMap<String, String>()
        inputs.forEach { (k, e) -> values[k] = e.text.toString().trim() }
        values[Schema.PORT] = port.text.toString().trim()
        values[Schema.WAKELOCK] = if (wake.isChecked) "1" else "0"
        Schema.check(values)?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); return }
        try {
            store.save(values)
        } catch (t: Throwable) {
            Toast.makeText(this, "Could not save: ${t.message}", Toast.LENGTH_LONG).show()
            return
        }
        EngineService.restart(this, oldPort)
        Toast.makeText(this, "Saved. Restarting the engine…", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
