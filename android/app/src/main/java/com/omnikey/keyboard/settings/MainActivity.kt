package com.omnikey.keyboard.settings

import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar

/** Home screen + one page per settings section. */
class MainActivity : AppCompatActivity() {

    companion object {
        /** Started from the keyboard's voice panel to ask for the microphone. */
        const val EXTRA_ASK_MIC = "ask_mic"
    }

    private val micPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        android.widget.Toast.makeText(this,
            if (ok) "Microphone on 🎤 Go back and tap the mic in OmniKey" else "Voice typing needs the microphone",
            android.widget.Toast.LENGTH_LONG).show()
        if (ok && intent?.getBooleanExtra(EXTRA_ASK_MIC, false) == true) finish()
    }

    private lateinit var toolbar: MaterialToolbar
    private var containerId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbar = MaterialToolbar(this)
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val container = FrameLayout(this).apply { id = android.view.View.generateViewId() }
        containerId = container.id
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        setSupportActionBar(toolbar)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        supportFragmentManager.addOnBackStackChangedListener { updateTitle() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(containerId, HomeFragment()).commit()
        }
        if (intent?.getBooleanExtra(EXTRA_ASK_MIC, false) == true) micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        updateTitle()
    }

    /** Opens a settings page on top of the home screen. */
    fun open(fragment: Fragment, title: String) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out, android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(containerId, fragment)
            .addToBackStack(title)
            .commit()
    }

    private fun updateTitle() {
        val count = supportFragmentManager.backStackEntryCount
        val title = if (count == 0) "OmniKey" else supportFragmentManager.getBackStackEntryAt(count - 1).name ?: "OmniKey"
        supportActionBar?.title = title
        supportActionBar?.setDisplayHomeAsUpEnabled(count > 0)
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
