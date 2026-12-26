package com.mutesee

import android.app.Application
import com.mutesee.core.AppContainer
import com.mutesee.data.AppLogger
import com.mutesee.data.CrashLogger
import com.mutesee.feature.settings.ThemeMode
import com.zeroui.kit.theme.DarkMode
import com.zeroui.kit.theme.syncApplicationNightMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Application entry that owns the dependency container. */
class ZeroApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        val settings = container.settings.settings.value
        // Load the stored encrypted gateway config into memory before the first search.
        container.gatewayConfigRepository
        AppLogger.install(this, BuildConfig.VERSION_NAME)
        CrashLogger.install(this, settings.crashLog)
        // Keep the system night mode in sync before the activity inflates its theme,
        // so the launching window and splash use the user's light/dark choice.
        syncApplicationNightMode(
            this,
            when (settings.themeMode) {
                ThemeMode.System -> DarkMode.System
                ThemeMode.Light -> DarkMode.Light
                ThemeMode.Dark -> DarkMode.Dark
            },
        )
        container.downloadEngine.recoverOnAppStart()
        // Load enabled custom sources into the registry before the first search.
        CoroutineScope(Dispatchers.IO).launch {
            container.customSourceRepository.reloadRegistry()
        }
    }
}
