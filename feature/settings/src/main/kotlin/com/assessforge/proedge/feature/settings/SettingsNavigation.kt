package com.assessforge.proedge.feature.settings



/** Where these pages lead. */
interface SettingsNavigation {
    fun back()
    fun backup()
    fun privacy()
    fun library()
    fun licence(file: String)
}
