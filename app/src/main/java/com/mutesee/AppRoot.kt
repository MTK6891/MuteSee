package com.mutesee

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.navigation.PageTransition
import com.zeroui.kit.navigation.ZeroNavHost
import com.zeroui.kit.navigation.page
import com.zeroui.kit.navigation.pushUnique
import com.mutesee.feature.gallery.GallerySectionScreen
import com.mutesee.feature.main.MainScreen
import com.mutesee.feature.settings.AboutPage
import com.mutesee.feature.settings.AppSettingsPage
import com.mutesee.feature.settings.RuntimeLogPage
import com.mutesee.feature.settings.BlurIntensityPage
import com.mutesee.feature.settings.GlassIntensityPage
import com.mutesee.feature.settings.CardTransparencyPage
import com.mutesee.feature.settings.GlassTransparencyPage
import com.mutesee.feature.settings.HomeBackgroundPage
import com.mutesee.feature.settings.LicensesPage
import com.mutesee.feature.settings.ThemeSettingsPage
import com.mutesee.feature.welcome.WelcomeScreen
import com.mutesee.navigation.AppRoute
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.nav.core.NavController
import top.yukonga.miuix.kmp.nav.core.rememberNavController
import kotlinx.coroutines.launch

/** Chooses between the welcome flow and the main navigation graph. */
@Composable
fun AppRoot(
    welcomeCompleted: Boolean,
    pageTransition: PageTransition,
    sharedImage: Uri? = null,
    onSharedConsumed: () -> Unit = {},
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {},
) {
    AnimatedContent(
        targetState = welcomeCompleted,
        transitionSpec = { ZeroMotion.crossFade() },
        label = "appRoot",
    ) { completed ->
        if (completed) {
            AppNavGraph(pageTransition, sharedImage, onSharedConsumed, sharedText, onSharedTextConsumed)
        } else {
            WelcomeScreen()
        }
    }
}

@Composable
private fun AppNavGraph(
    pageTransition: PageTransition,
    sharedImage: Uri?,
    onSharedConsumed: () -> Unit,
    sharedText: String?,
    onSharedTextConsumed: () -> Unit,
) {
    val controller = rememberNavController<AppRoute>(AppRoute.Main)
    ZeroNavHost(
        controller = controller,
        transition = pageTransition,
    ) {
        page<AppRoute.Main>(controller) {
            MainScreen(
                // Main stays composed under pushed pages; this tells it when it is covered.
                isActive = controller.backStack.size == 1,
                sharedImage = sharedImage,
                onSharedConsumed = onSharedConsumed,
                sharedText = sharedText,
                onSharedTextConsumed = onSharedTextConsumed,
                onNavigate = { route -> controller.pushUnique(route) },
            )
        }
        page<AppRoute.AppSettings>(controller) {
            SettingsPage(controller, R.string.app_settings) { padding ->
                AppSettingsPage(
                    pad = padding,
                    onTheme = { controller.pushUnique(AppRoute.Theme) },
                    onAbout = { controller.pushUnique(AppRoute.About) },
                    onRuntimeLog = { controller.pushUnique(AppRoute.RuntimeLog) },
                )
            }
        }
        page<AppRoute.Theme>(controller) {
            SettingsPage(controller, R.string.theme_settings) { padding ->
                ThemeSettingsPage(
                    pad = padding,
                    onGlassIntensity = { controller.pushUnique(AppRoute.GlassIntensity) },
                    onBlurIntensity = { controller.pushUnique(AppRoute.BlurIntensity) },
                    onGlassTransparency = { controller.pushUnique(AppRoute.GlassTransparency) },
                    onCardTransparency = { controller.pushUnique(AppRoute.CardTransparency) },
                    onHomeBackground = { controller.pushUnique(AppRoute.HomeBackground) },
                )
            }
        }
        page<AppRoute.HomeBackground>(controller) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            SettingsPage(controller, R.string.home_bg_title, snackbar) { padding ->
                HomeBackgroundPage(
                    pad = padding,
                    toast = { message -> scope.launch { snackbar.showSnackbar(message) } },
                )
            }
        }
        page<AppRoute.GlassIntensity>(controller) {
            SettingsPage(controller, R.string.glass_intensity) { padding -> GlassIntensityPage(padding) }
        }
        page<AppRoute.BlurIntensity>(controller) {
            SettingsPage(controller, R.string.blur_intensity) { padding -> BlurIntensityPage(padding) }
        }
        page<AppRoute.GlassTransparency>(controller) {
            SettingsPage(controller, R.string.glass_transparency) { padding -> GlassTransparencyPage(padding) }
        }
        page<AppRoute.CardTransparency>(controller) {
            SettingsPage(controller, R.string.card_transparency) { padding -> CardTransparencyPage(padding) }
        }
        page<AppRoute.About>(controller) {
            SettingsPage(controller, R.string.about) { padding ->
                AboutPage(
                    pad = padding,
                    onLicenses = { controller.pushUnique(AppRoute.Licenses) },
                )
            }
        }
        page<AppRoute.Licenses>(controller) {
            SettingsPage(controller, R.string.open_source_licenses) { padding -> LicensesPage(padding) }
        }
        page<AppRoute.RuntimeLog>(controller) {
            SettingsPage(controller, R.string.runtime_log_title) { padding -> RuntimeLogPage(padding) }
        }
        page<AppRoute.Components>(controller) { route ->
            GallerySectionScreen(section = route.section, onBack = { controller.pop() })
        }
    }
}

@Composable
private fun SettingsPage(
    controller: NavController,
    titleRes: Int,
    snackbar: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    ZeroPageFrame(
        title = stringResource(titleRes),
        onBack = { controller.pop() },
        bottomInset = 96.dp,
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
        content = content,
    )
}
