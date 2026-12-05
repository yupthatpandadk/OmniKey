package com.omnikey.keyboard.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.button.MaterialButton
import com.omnikey.keyboard.Prefs
import com.omnikey.keyboard.ai.AiClient
import com.omnikey.keyboard.text.Dictionary
import com.omnikey.keyboard.theme.Themes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Setup steps, a place to try the keyboard, and all settings. */
class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, dp(8))
        }
        header.addView(TextView(this).apply {
            text = "⌨️ OmniKey"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
        })
        status = TextView(this).apply { textSize = 14f; setPadding(0, dp(4), 0, dp(8)) }
        header.addView(status)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(MaterialButton(this).apply {
            text = "1. Turn on"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        buttons.addView(MaterialButton(this).apply {
            text = "2. Choose OmniKey"
            setOnClickListener { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(buttons)
        header.addView(EditText(this).apply { hint = "Try the keyboard here…" })
        root.addView(header)

        val container = FrameLayout(this).apply { id = View.generateViewId() }
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(container.id, SettingsFragment()).commit()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateStatus()
    }

    private fun updateStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val selected = current.startsWith("$packageName/")
        status.text = when {
            selected -> "✅ OmniKey is your keyboard. Settings below."
            enabled -> "Step 2: choose OmniKey as your keyboard."
            else -> "Step 1: turn on OmniKey in your keyboard settings."
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

class SettingsFragment : PreferenceFragmentCompat() {

    private val pickBackground = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) saveBackground(uri)
    }
    private val pickStickers = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) importStickers(uris)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(com.omnikey.keyboard.R.xml.preferences, rootKey)

        findPreference<ListPreference>(Prefs.K_THEME)?.apply {
            entries = arrayOf<CharSequence>(*(Themes.presets.map { it.name } + "Custom (colours below)").toTypedArray())
            entryValues = arrayOf<CharSequence>(*(Themes.presets.map { it.id } + "custom").toTypedArray())
        }
        click("pick_background") {
            pickBackground.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        click("remove_background") {
            Themes.backgroundFile(requireContext()).delete()
            bumpLook(); toast("Background removed")
        }
        click("clear_learned") {
            listOf("en", "da").forEach { Dictionary(requireContext(), it).clearLearned() }
            toast("Learned words forgotten. Switch keyboards once to reload.")
        }
        click("import_stickers") {
            pickStickers.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        click("clear_stickers") {
            File(requireContext().filesDir, "stickers").listFiles()?.forEach { it.delete() }
            toast("Stickers removed")
        }
        click("ai_test") { testAi() }
    }

    private fun click(key: String, action: () -> Unit) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener { action(); true }
    }

    private fun toast(msg: String) {
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_LONG).show() }
    }

    private fun bumpLook() {
        val sp = Prefs(context ?: return).sp
        sp.edit().putLong(Prefs.K_BG_VERSION, System.currentTimeMillis()).apply()
    }

    private fun saveBackground(uri: Uri) {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = decodeScaled(ctx, uri, 1440) ?: return@runCatching false
                    Themes.backgroundFile(ctx).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    true
                }.getOrDefault(false)
            }
            if (ok) { bumpLook(); toast("Background set 🎉") } else toast("Couldn't use that picture")
        }
    }

    private fun importStickers(uris: List<Uri>) {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                val dir = File(ctx.filesDir, "stickers").apply { mkdirs() }
                uris.count { uri ->
                    runCatching {
                        val bmp = decodeScaled(ctx, uri, 512) ?: return@runCatching false
                        File(dir, "sticker_${System.nanoTime()}.png").outputStream().use {
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                        true
                    }.getOrDefault(false)
                }
            }
            toast("Added $count sticker(s). Find them under GIF → My stickers.")
        }
    }

    private fun decodeScaled(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        return if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    }

    private fun testAi() {
        val client = AiClient(Prefs(requireContext()))
        toast("Testing…")
        lifecycleScope.launch {
            val msg = try {
                val r = client.run(AiClient.Action.FIX, "this are a test of the keybord")
                "✅ Works! Got: $r"
            } catch (e: Exception) {
                "⚠️ ${e.message}"
            }
            toast(msg)
        }
    }
}
