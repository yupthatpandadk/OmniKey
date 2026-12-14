package com.omnikey.keyboard.settings

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omnikey.keyboard.Prefs
import com.omnikey.keyboard.R
import com.omnikey.keyboard.ai.AiClient
import com.omnikey.keyboard.panels.ClipboardStore
import com.omnikey.keyboard.theme.Themes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One settings page. Which page is decided by the "xml" argument. */
class SectionFragment : PreferenceFragmentCompat() {

    companion object {
        const val TYPING = "typing"; const val SMART = "smart"; const val LOOK = "look"; const val FEEL = "feel"
        const val AI = "ai"; const val GIFS = "gifs"; const val CLIPBOARD = "clipboard"; const val PRIVACY = "privacy"

        fun of(section: String) = SectionFragment().apply { arguments = Bundle().apply { putString("section", section) } }
    }

    private val pickBackground = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) saveBackground(uri)
    }
    private val pickStickers = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) importStickers(uris)
    }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writeBackup(uri)
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readBackup(uri)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val xml = when (arguments?.getString("section")) {
            TYPING -> R.xml.prefs_typing
            SMART -> R.xml.prefs_smart
            LOOK -> R.xml.prefs_look
            FEEL -> R.xml.prefs_feel
            AI -> R.xml.prefs_ai
            GIFS -> R.xml.prefs_gifs
            CLIPBOARD -> R.xml.prefs_clipboard
            else -> R.xml.prefs_privacy
        }
        setPreferencesFromResource(xml, rootKey)

        findPreference<ListPreference>(Prefs.K_THEME)?.apply {
            entries = arrayOf<CharSequence>(*(Themes.presets.map { it.name } + "Custom (pick your colours)").toTypedArray())
            entryValues = arrayOf<CharSequence>(*(Themes.presets.map { it.id } + "custom").toTypedArray())
        }
        val custom = Prefs(requireContext()).themeId == "custom"
        listOf(Prefs.K_CUSTOM_KEY, Prefs.K_CUSTOM_TEXT, Prefs.K_CUSTOM_ACCENT).forEach { findPreference<Preference>(it)?.isVisible = custom }
        findPreference<ListPreference>(Prefs.K_THEME)?.setOnPreferenceChangeListener { _, v ->
            listOf(Prefs.K_CUSTOM_KEY, Prefs.K_CUSTOM_TEXT, Prefs.K_CUSTOM_ACCENT).forEach { findPreference<Preference>(it)?.isVisible = v == "custom" }
            true
        }

        click("pick_background") { pickBackground.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        click("remove_background") { Themes.backgroundFile(requireContext()).delete(); bumpLook(); toast("Background removed") }
        click("clear_learned") {
            confirm("Forget learned words?", "Learned words and next-word guesses are deleted.") {
                DataTools.clearLearned(requireContext()); toast("Forgotten")
            }
        }
        click("import_stickers") { pickStickers.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        click("clear_stickers") { File(requireContext().filesDir, "stickers").listFiles()?.forEach { it.delete() }; toast("Stickers removed") }
        click("ai_test") { testAi() }
        click("choose_model") { chooseModel() }
        click("relearn_style") { learnStyleNow() }
        click("forget_style") {
            confirm("Forget my style?", "The saved sentences and the learned style are deleted.") {
                com.omnikey.keyboard.text.StyleMemory(requireContext()).clear()
                Prefs(requireContext()).sp.edit().remove(Prefs.K_LEARNED_STYLE).putInt(Prefs.K_STYLE_SINCE, 0).apply()
                updateStyleSummary(); toast("Forgotten")
            }
        }
        updateStyleSummary()
        updateModelSummary()
        click("clear_clipboard") { ClipboardStore(requireContext()).clearUnpinned(); DataTools.bumpData(requireContext()); toast("Cleared (pins kept)") }
        click("open_shortcuts") { (activity as? MainActivity)?.open(ListEditorFragment.of(ListEditorFragment.SHORTCUTS), "Text shortcuts") }
        click("open_prompts") { (activity as? MainActivity)?.open(ListEditorFragment.of(ListEditorFragment.PROMPTS), "Saved AI prompts") }
        click("incognito_apps") { pickIncognitoApps() }
        click("backup") { createBackup.launch("omnikey-backup.json") }
        click("restore") { openBackup.launch(arrayOf("application/json", "text/plain", "*/*")) }
        click("reset_all") {
            confirm("Reset everything?", "All settings, learned words, shortcuts, prompts and clipboard are deleted.") {
                DataTools.resetAll(requireContext()); toast("OmniKey has been reset")
                activity?.recreate()
            }
        }
        updateIncognitoSummary()
    }

    private fun click(key: String, action: () -> Unit) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener { action(); true }
    }

    private fun toast(msg: String) { context?.let { Toast.makeText(it, msg, Toast.LENGTH_LONG).show() } }

    private fun confirm(title: String, message: String, onYes: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(message)
            .setPositiveButton("Yes") { _, _ -> onYes() }.setNegativeButton("Cancel", null).show()
    }

    private fun bumpLook() {
        val sp = Prefs(context ?: return).sp
        sp.edit().putLong(Prefs.K_BG_VERSION, System.currentTimeMillis()).apply()
    }

    // ---- incognito apps

    private fun pickIncognitoApps() {
        val ctx = requireContext()
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { it.first != ctx.packageName }
            .sortedBy { it.second.lowercase() }
        val prefs = Prefs(ctx)
        val chosen = prefs.incognitoApps.toMutableSet()
        val checked = apps.map { it.first in chosen }.toBooleanArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Incognito apps")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on ->
                if (on) chosen += apps[i].first else chosen -= apps[i].first
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.sp.edit().putStringSet(Prefs.K_INCOGNITO_APPS, chosen).apply()
                updateIncognitoSummary()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateIncognitoSummary() {
        val p = findPreference<Preference>("incognito_apps") ?: return
        val n = Prefs(requireContext()).incognitoApps.size
        p.summary = if (n == 0) "No apps yet. Password fields are always incognito." else "$n app(s): OmniKey learns nothing and saves no clipboard there."
    }

    // ---- pictures

    private fun saveBackground(uri: Uri) {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = DataTools.decodeScaled(ctx, uri, 1440) ?: return@runCatching false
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
                        val bmp = DataTools.decodeScaled(ctx, uri, 512) ?: return@runCatching false
                        File(dir, "sticker_${System.nanoTime()}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        true
                    }.getOrDefault(false)
                }
            }
            toast("Added $count sticker(s). Find them under GIF → My stickers.")
        }
    }

    // ---- learned style

    private fun updateStyleSummary() {
        val ctx = context ?: return
        val p = findPreference<Preference>("learned_style") ?: return
        val style = Prefs(ctx).learnedStyle
        val n = com.omnikey.keyboard.text.StyleMemory(ctx).samples().size
        p.summary = if (style.isEmpty()) "Nothing yet — $n sentence(s) saved. It learns after about 12." else "$style\n($n sentences saved)"
    }

    private fun learnStyleNow() {
        val ctx = requireContext().applicationContext
        val samples = com.omnikey.keyboard.text.StyleMemory(ctx).samples()
        if (samples.size < 5) { toast("Type a few more messages first (${samples.size}/5 sentences saved)"); return }
        toast("Learning your style…")
        lifecycleScope.launch {
            val msg = try {
                val style = AiClient(Prefs(ctx)).learnStyle(samples)
                Prefs(ctx).sp.edit().putString(Prefs.K_LEARNED_STYLE, style).putInt(Prefs.K_STYLE_SINCE, 0).apply()
                "✅ Learned your style"
            } catch (e: Exception) { "⚠️ ${e.message}" }
            updateStyleSummary(); toast(msg)
        }
    }

    // ---- AI model

    private fun updateModelSummary() {
        val p = findPreference<Preference>("choose_model") ?: return
        val m = Prefs(context ?: return).aiModel
        p.summary = if (m.isEmpty()) "Automatic (first model on your server). Tap to pick." else m
    }

    private fun chooseModel() {
        val prefs = Prefs(requireContext())
        toast("Asking your server for its models…")
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { AiClient(prefs).listModels() } }
            val ctx = context ?: return@launch
            result.onSuccess { models ->
                if (models.isEmpty()) { toast("Your server has no models yet. Run: ollama pull llama3.1"); return@onSuccess }
                val names = (listOf("Automatic") + models).toTypedArray()
                val current = names.indexOf(prefs.aiModel).let { if (it < 0) 0 else it }
                MaterialAlertDialogBuilder(ctx).setTitle("Choose a model")
                    .setSingleChoiceItems(names, current) { d, i ->
                        prefs.setAiModel(if (i == 0) "" else names[i]); updateModelSummary(); d.dismiss()
                    }.setNegativeButton("Cancel", null).show()
            }.onFailure { toast("⚠️ Couldn't reach ${prefs.aiUrl}: ${it.message}") }
        }
    }

    // ---- AI test

    private fun testAi() {
        val client = AiClient(Prefs(requireContext()))
        toast("Testing…")
        lifecycleScope.launch {
            val msg = try {
                "✅ Works! Got: " + client.run(AiClient.Action.FIX, "this are a test of the keybord").also { updateModelSummary() }
            } catch (e: Exception) {
                "⚠️ ${e.message}"
            }
            toast(msg)
        }
    }

    // ---- backup

    private fun writeBackup(uri: Uri) {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(DataTools.exportJson(ctx).toByteArray()) }
                    true
                }.getOrDefault(false)
            }
            toast(if (ok) "Backup saved ✅" else "Couldn't save the backup")
        }
    }

    private fun readBackup(uri: Uri) {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@runCatching false
                    DataTools.importJson(ctx, text)
                    true
                }.getOrDefault(false)
            }
            toast(if (ok) "Restored ✅" else "That doesn't look like an OmniKey backup")
            if (ok) activity?.recreate()
        }
    }
}
