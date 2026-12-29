package com.kozy.kuro.ui.main

/** Lets child fragments ask MainActivity to jump to Browse with a preset filter. */
interface BrowseNavigator {
    fun openBrowse(sort: String = "trending", genres: List<String> = emptyList())
}
