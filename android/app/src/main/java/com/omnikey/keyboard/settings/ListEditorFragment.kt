package com.omnikey.keyboard.settings

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.omnikey.keyboard.text.PairStore
import com.omnikey.keyboard.text.PromptStore
import com.omnikey.keyboard.text.ShortcutStore

/** Edit text shortcuts or saved AI prompts. */
class ListEditorFragment : Fragment() {

    companion object {
        const val SHORTCUTS = "shortcuts"
        const val PROMPTS = "prompts"
        fun of(kind: String) = ListEditorFragment().apply { arguments = Bundle().apply { putString("kind", kind) } }
    }

    private val kind get() = arguments?.getString("kind") ?: SHORTCUTS
    private val store: PairStore get() = if (kind == SHORTCUTS) ShortcutStore(requireContext()) else PromptStore(requireContext())
    private lateinit var list: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(96)) }
        val frame = FrameLayout(ctx)
        frame.addView(ScrollView(ctx).apply { addView(list) })
        frame.addView(ExtendedFloatingActionButton(ctx).apply {
            text = if (kind == SHORTCUTS) "Add shortcut" else "Add prompt"
            setOnClickListener { edit(null) }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(16), dp(16), dp(16), dp(24))
        })
        render()
        return frame
    }

    private fun render() {
        val ctx = context ?: return
        list.removeAllViews()
        list.addView(TextView(ctx).apply {
            text = if (kind == SHORTCUTS)
                "Type a shortcut on the keyboard and tap the → suggestion to expand it. Tip: use shortcuts like “addr” for your address or “@@” for your email."
            else
                "Your own AI buttons. They show as ⭐ in the keyboard's ✨ panel and work on the selected text or the whole message."
            textSize = 14f
            setTextColor(MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, 0))
            setPadding(dp(4), dp(4), dp(4), dp(12))
        })
        val items = store.all()
        if (items.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "Nothing here yet."
                gravity = Gravity.CENTER
                setPadding(0, dp(32), 0, 0)
            })
        }
        items.forEach { (k, v) ->
            val card = MaterialCardView(ctx).apply {
                radius = dp(14).toFloat(); cardElevation = 0f; strokeWidth = 0
                setCardBackgroundColor(MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0))
                isClickable = true
                setOnClickListener { edit(k to v) }
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(8), dp(12))
            }
            val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(ctx).apply { text = if (kind == SHORTCUTS) k else "⭐ $k"; textSize = 16f; setTypeface(typeface, android.graphics.Typeface.BOLD) })
            texts.addView(TextView(ctx).apply { text = v; textSize = 14f; maxLines = 3 })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = "Delete"
                setOnClickListener { store.remove(k); render() }
            })
            card.addView(row)
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(4), 0, dp(4))
            })
        }
    }

    private fun edit(existing: Pair<String, String>?) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val keyField = EditText(ctx).apply {
            hint = if (kind == SHORTCUTS) "Shortcut, e.g. brb" else "Button name, e.g. Pirate"
            setSingleLine()
            setText(existing?.first.orEmpty())
        }
        val valueField = EditText(ctx).apply {
            hint = if (kind == SHORTCUTS) "Expands to, e.g. be right back" else "Instruction, e.g. Rewrite this like a pirate"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            setText(existing?.second.orEmpty())
        }
        box.addView(keyField); box.addView(valueField)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(if (existing == null) "Add" else "Edit")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val k = keyField.text.toString().trim()
                val v = valueField.text.toString().trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    val s = store
                    if (existing != null && existing.first != k) s.remove(existing.first)
                    s.put(if (kind == SHORTCUTS) k.replace(" ", "") else k, v)
                    render()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
