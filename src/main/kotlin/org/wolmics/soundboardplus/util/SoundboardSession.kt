package org.wolmics.soundboardplus.util

import org.wolmics.soundboardplus.gui.SoundboardScreen.SortMethod

object SoundboardSession {
    private var selectedCategory: String? = null
    private var tabScroll: Float? = null
    private var sortingMethod: SortMethod? = null

    // Sound ids that loop. Session-only on purpose: looping does not survive a restart.
    private val loopingSounds = mutableSetOf<Int>()

    fun getSelectedCategory(): String? {
        return selectedCategory
    }

    fun setSelectedCategory(category: String?) {
        selectedCategory = category
    }

    fun getTabScroll(): Float? {
        return tabScroll
    }

    fun setTabScroll(scroll: Float?) {
        tabScroll = scroll
    }

    fun getSortingMethod(): SortMethod? {
        return sortingMethod
    }

    fun setSortingMethod(sort: SortMethod?) {
        this.sortingMethod = sort
    }

    fun isLooping(id: Int): Boolean = id in loopingSounds

    fun setLooping(id: Int, looping: Boolean) {
        if (looping) loopingSounds.add(id) else loopingSounds.remove(id)
    }
}