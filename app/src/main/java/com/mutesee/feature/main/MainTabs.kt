package com.mutesee.feature.main

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.mutesee.R
import com.mutesee.core.vector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Settings

/** The five top-level pages of MuteSee; search sits in the middle of the bottom bar. */
enum class MainTab(@StringRes val labelRes: Int) {
    Recognize(R.string.tab_recognize),
    Downloads(R.string.tab_downloads),
    Search(R.string.tab_search),
    History(R.string.tab_history),
    Settings(R.string.tab_settings),
}

/** Icon of a tab. */
fun mainTabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.Recognize -> MiuixIcons.Symbol.Photos.vector()
    MainTab.Downloads -> MiuixIcons.Symbol.Download.vector()
    MainTab.Search -> MiuixIcons.Symbol.Search.vector()
    MainTab.History -> MiuixIcons.Symbol.Notes.vector()
    MainTab.Settings -> MiuixIcons.Symbol.Settings.vector()
}
