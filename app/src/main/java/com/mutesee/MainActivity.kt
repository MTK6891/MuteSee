package com.mutesee

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mutesee.perf.FrameMeter
import com.zeroui.kit.components.HighRefreshRateEffect
import com.zeroui.kit.components.LocalRefreshRatePreference
import com.zeroui.kit.glass.OverlayHost
import com.zeroui.kit.theme.ZeroTheme
import com.mutesee.data.AppSettings
import com.mutesee.data.HomeBackground
import com.mutesee.data.LocaleHelper
import com.mutesee.data.SettingsRepository
import com.mutesee.data.toThemeSettings
import com.mutesee.feature.home.BackgroundPreload
import com.mutesee.feature.home.LocalHomeBackground
import com.mutesee.feature.home.rememberSharedBackground
import com.mutesee.feature.settings.ThemeMode
import androidx.compose.ui.graphics.asImageBitmap
import com.mutesee.feature.settings.AppController
import com.mutesee.feature.settings.KeyColorFromBackground
import com.mutesee.feature.settings.LocalAppController
import com.mutesee.feature.settings.LocalAppearanceExtras
import com.mutesee.feature.settings.LocalMonetEnabled
import com.mutesee.feature.settings.languageOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Single activity host. */
class MainActivity : ComponentActivity() {
    companion object {
        internal val showFrameMeter = mutableStateOf(false)
    }
    private val sharedImage = mutableStateOf<Uri?>(null)
    private val sharedText = mutableStateOf<String?>(null)
    private val preloadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var contentStarted = false

    // The locale has to be in place before the activity loads any resource, and this
    // is the earliest hook there is. Compose is not running yet, hence languageOf.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase, languageOf(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        enableEdgeToEdge()
        val repository = (application as ZeroApp).container.settings
        val settings = repository.settings.value
        applyWindowBackground(settings)
        val name = settings.homeBackground
        val blur = settings.extras.bgBlur
        if (name.isNotEmpty() && BackgroundPreload.bitmap(name, blur) == null) {
            // The system splash stays up until the first frame is drawn. Decode the chosen
            // background and its derived colour first, so the first frame is already the
            // user's theme instead of the default one fading into it.
            preloadScope.launch {
                val loaded = withTimeoutOrNull(3_000L) {
                    withContext(Dispatchers.IO) {
                        val appContext = applicationContext
                        val bitmap = HomeBackground.file(appContext, name)
                            ?.let { file -> runCatching { HomeBackground.decodeDisplay(file, blur) }.getOrNull() }
                            ?.asImageBitmap()
                        val seed = runCatching { HomeBackground.cachedSeed(appContext, name) }.getOrDefault(0)
                        bitmap to seed
                    }
                }
                if (isFinishing || isDestroyed) return@launch
                if (loaded != null) {
                    BackgroundPreload.putBitmap(name, blur, loaded.first)
                    BackgroundPreload.putSeed(name, loaded.second)
                }
                startContent(repository)
            }
        } else {
            startContent(repository)
        }
    }

    override fun onDestroy() {
        preloadScope.cancel()
        super.onDestroy()
    }

    /** Paints the window in the chosen light/dark base colour before Compose draws. */
    private fun applyWindowBackground(settings: AppSettings) {
        val dark = when (settings.themeMode) {
            ThemeMode.System ->
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        val color = if (dark) {
            android.graphics.Color.BLACK
        } else {
            android.graphics.Color.rgb(0xF7, 0xF7, 0xF7)
        }
        window.setBackgroundDrawable(ColorDrawable(color))
    }

    private fun startContent(repository: SettingsRepository) {
        if (contentStarted) return
        contentStarted = true
        val appContext = applicationContext
        val initialSettings = repository.settings.value
        if (initialSettings.homeBackground.isNotEmpty() && BackgroundPreload.seed(initialSettings.homeBackground) == null) {
            BackgroundPreload.putSeed(
                initialSettings.homeBackground,
                HomeBackground.knownSeed(appContext, initialSettings.homeBackground),
            )
        }
        setContent {
            if (BuildConfig.DEBUG && showFrameMeter.value) {
                LifecycleResumeEffect(Unit) {
                    val meter = FrameMeter(this@MainActivity)
                    val decor = window.decorView
                    val attach = Runnable { meter.start() }
                    decor.post(attach)
                    onPauseOrDispose {
                        decor.removeCallbacks(attach)
                        meter.stop()
                    }
                }
            }
            val settingsState = repository.settings.collectAsStateWithLifecycle()
            val settings = settingsState.value
            // Seed and bitmap are prepared before setContent on a cold start, so the first
            // frame already carries the user's theme. Later changes still resolve here.
            val initialSeed = remember {
                if (!settings.monet || settings.homeBackground.isEmpty()) {
                    0
                } else {
                    BackgroundPreload.seed(settings.homeBackground)
                        ?: HomeBackground.knownSeed(appContext, settings.homeBackground)
                }
            }
            val backgroundSeed = remember { mutableIntStateOf(initialSeed) }
            val background = rememberSharedBackground(settings.homeBackground, settings.extras.bgBlur)
            LaunchedEffect(settings.homeBackground, settings.monet) {
                // The color picker needs the swatch even when another Monet seed is selected.
                backgroundSeed.intValue = if (!settings.monet || settings.homeBackground.isEmpty()) {
                    0
                } else {
                    withContext(Dispatchers.IO) {
                        HomeBackground.cachedSeed(appContext, settings.homeBackground).also {
                            BackgroundPreload.putSeed(settings.homeBackground, it)
                        }
                    }
                }
            }
            HighRefreshRateEffect(settings.extras.refreshRate)
            val controller = remember(repository) {
                AppController(
                    settingsState = settingsState,
                    backgroundSeedState = backgroundSeed,
                    update = repository::update,
                    reset = repository::resetAppearance,
                )
            }
            val themeSeed = if (settings.monet && settings.monetKeyColor == KeyColorFromBackground) {
                backgroundSeed.intValue
            } else 0
            ZeroTheme(settings.toThemeSettings(themeSeed)) {
                CompositionLocalProvider(
                    LocalHomeBackground provides background,
                    LocalAppController provides controller,
                    LocalAppearanceExtras provides settings.extras,
                    LocalMonetEnabled provides settings.monet,
                    LocalRefreshRatePreference provides settings.extras.refreshRate,
                ) {
                    OverlayHost {
                        AppRoot(
                            welcomeCompleted = settings.welcomeCompleted,
                            pageTransition = settings.extras.pageTransition,
                            sharedImage = sharedImage.value,
                            onSharedConsumed = { sharedImage.value = null },
                            sharedText = sharedText.value,
                            onSharedTextConsumed = { sharedText.value = null },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (BuildConfig.DEBUG && intent?.action == Intent.ACTION_MAIN && intent.hasExtra("mutesee_frames")) {
            showFrameMeter.value = intent.getBooleanExtra("mutesee_frames", false)
        }
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("image/") == true) {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                sharedImage.value = uri
                return
            }
        }
        if (intent.type?.startsWith("text/") == true) {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if (!text.isNullOrBlank()) sharedText.value = text
        }
    }
}
