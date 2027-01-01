package com.kozy.kuro.ui.main

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.kozy.kuro.R
import com.kozy.kuro.ui.browse.BrowseFragment
import com.kozy.kuro.ui.home.HomeFragment
import com.kozy.kuro.ui.library.LibraryFragment
import com.kozy.kuro.ui.search.SearchFragment
import com.kozy.kuro.ui.update.UpdatePrompt

/** Single-activity shell with a floating bottom navigation bar. */
class MainActivity : AppCompatActivity(), BrowseNavigator {

    private val tags = arrayOf("tab_home", "tab_browse", "tab_search", "tab_library")
    private var current = 0

    private lateinit var navItems: Array<LinearLayout>
    private lateinit var navIcons: Array<ImageView>
    private lateinit var navLabels: Array<TextView>
    private lateinit var bottomNav: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindNav()

        if (savedInstanceState == null) {
            val home = HomeFragment()
            val browse = BrowseFragment.newInstance("trending", emptyList())
            val search = SearchFragment()
            val library = LibraryFragment()
            supportFragmentManager.beginTransaction()
                .add(R.id.fragment_container, home, tags[0])
                .add(R.id.fragment_container, browse, tags[1]).hide(browse)
                .add(R.id.fragment_container, search, tags[2]).hide(search)
                .add(R.id.fragment_container, library, tags[3]).hide(library)
                .commitNow()
            current = 0
            updateNav()
        } else {
            current = savedInstanceState.getInt(KEY_TAB, 0)
            showTab(current, animate = false)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != 0) {
                    showTab(0)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Silent, throttled check for a newer release; shows the update dialog when available.
        UpdatePrompt.checkAutomatically(this)
    }

    override fun onResume() {
        super.onResume()
        UpdatePrompt.onActivityResume(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, current)
    }

    private fun bindNav() {
        bottomNav = findViewById(R.id.bottom_nav)
        val itemIds = intArrayOf(R.id.nav_home, R.id.nav_browse, R.id.nav_search, R.id.nav_library)
        val iconIds =
            intArrayOf(R.id.nav_home_icon, R.id.nav_browse_icon, R.id.nav_search_icon, R.id.nav_library_icon)
        val labelIds =
            intArrayOf(R.id.nav_home_label, R.id.nav_browse_label, R.id.nav_search_label, R.id.nav_library_label)
        navItems = Array(4) { i -> findViewById<LinearLayout>(itemIds[i]) }
        navIcons = Array(4) { i -> findViewById<ImageView>(iconIds[i]) }
        navLabels = Array(4) { i -> findViewById<TextView>(labelIds[i]) }
        navItems.forEachIndexed { index, item ->
            item.setOnClickListener { selectTab(index) }
        }
    }

    /** Switch to a bottom-nav tab by index (0 home, 1 browse, 2 search, 3 library). */
    fun selectTab(index: Int) {
        showTab(index.coerceIn(0, 3))
    }

    private fun showTab(index: Int, animate: Boolean = true) {
        val fm = supportFragmentManager
        val target = fm.findFragmentByTag(tags[index])
        if (target != null && target.isVisible && index == current) return
        val tx = fm.beginTransaction()
        if (animate) tx.setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
        for (i in tags.indices) {
            if (i == index) continue
            fm.findFragmentByTag(tags[i])?.let { f: Fragment ->
                if (f.isAdded && !f.isHidden) tx.hide(f)
            }
        }
        if (target != null) {
            if (target.isAdded) tx.show(target) else tx.add(R.id.fragment_container, target, tags[index])
        }
        tx.commitAllowingStateLoss()
        current = index
        updateNav()
    }

    private fun updateNav() {
        // Search is a focused, full-screen experience with its own back button.
        bottomNav.visibility = if (current == 2) View.GONE else View.VISIBLE
        val active = ContextCompat.getColor(this, R.color.text_primary)
        val idle = ContextCompat.getColor(this, R.color.text_tertiary)
        for (i in 0 until 4) {
            val selected = i == current
            val color = if (selected) active else idle
            navIcons[i].imageTintList = ColorStateList.valueOf(color)
            navLabels[i].setTextColor(color)
            navItems[i].isSelected = selected
        }
    }

    override fun openBrowse(sort: String, genres: List<String>) {
        showTab(1)
        val browse = supportFragmentManager.findFragmentByTag(tags[1]) as? BrowseFragment
        browse?.applyFilter(sort, genres)
    }

    /** Jump to the Search tab (used by the home top-bar search button). */
    fun openSearch() {
        showTab(2)
    }

    companion object {
        private const val KEY_TAB = "kuro_tab"
    }
}
