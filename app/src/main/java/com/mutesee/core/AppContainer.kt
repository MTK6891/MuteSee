package com.mutesee.core

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mutesee.ZeroApp
import com.mutesee.data.AndroidDeviceInfoProvider
import com.mutesee.data.DeviceInfoProvider
import androidx.room.Room
import com.mutesee.data.SettingsRepository
import com.mutesee.data.recognize.RecognizeDatabase
import com.mutesee.data.download.DownloadEngine
import com.mutesee.data.history.PlayHistoryRepository
import com.mutesee.data.playlist.SavedPlaylistRepository
import com.mutesee.data.source.CustomSourceRepository
import com.mutesee.data.source.GatewayConfigRepository
import com.mutesee.core.ocr.PlaylistOcrEngine
import com.mutesee.core.ocr.OcrEngine
import com.mutesee.data.SharedPreferencesSettingsStorage
import com.mutesee.feature.player.AudioCache
import com.mutesee.feature.player.PlayerController
import com.mutesee.feature.welcome.AndroidSetupChecks
import com.mutesee.feature.welcome.SetupChecks
import com.mutesee.core.source.MatchService
import com.mutesee.core.source.PrecheckManager
import com.mutesee.core.source.SourceEngine
import com.mutesee.core.source.imports.LinkImporter

/** Application-wide dependencies. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings: SettingsRepository by lazy {
        SettingsRepository(SharedPreferencesSettingsStorage(appContext)) {
            Log.w("Settings", "Stored settings were unreadable; defaults loaded", it)
        }
    }
    val sourceEngine: SourceEngine by lazy { SourceEngine() }
    val linkImporter: LinkImporter by lazy { LinkImporter() }
    val matchService: MatchService by lazy { MatchService(sourceEngine) }
    val precheckManager: PrecheckManager by lazy { PrecheckManager(sourceEngine) }
    val gatewayConfigRepository: GatewayConfigRepository by lazy {
        GatewayConfigRepository(appContext) {
            sourceEngine.clearCache()
            matchService.clearCache()
            precheckManager.clearCache()
        }.also { it.load() }
    }
    val downloadEngine: DownloadEngine by lazy {
        DownloadEngine(
            context = appContext,
            database = recognizeDatabase,
            settings = settings,
            sourceEngine = sourceEngine,
            precheckManager = precheckManager,
        )
    }
    val audioCache: AudioCache by lazy { AudioCache(appContext, settings) }
    val playHistoryRepository: PlayHistoryRepository by lazy {
        PlayHistoryRepository(recognizeDatabase.playHistoryDao())
    }
    val savedPlaylistRepository: SavedPlaylistRepository by lazy {
        SavedPlaylistRepository(recognizeDatabase.savedPlaylistDao())
    }
    val customSourceRepository: CustomSourceRepository by lazy {
        CustomSourceRepository(
            dao = recognizeDatabase.customSourceDao(),
            onSourcesChanged = {
                sourceEngine.clearCache()
                matchService.clearCache()
            },
        )
    }
    val playerController: PlayerController by lazy {
        PlayerController(
            context = appContext,
            engine = sourceEngine,
            audioCache = audioCache,
            onSongStarted = { song -> playHistoryRepository.record(song) },
            defaultQuality = {
                settings.settings.value.playbackQuality.takeIf { it.isNotBlank() }
            },
        )
    }
    val recognizeDatabase: RecognizeDatabase by lazy {
        Room.databaseBuilder(appContext, RecognizeDatabase::class.java, "mutesee.db")
            .addMigrations(
                RecognizeDatabase.MIGRATION_1_2,
                RecognizeDatabase.MIGRATION_2_3,
                RecognizeDatabase.MIGRATION_3_4,
                RecognizeDatabase.MIGRATION_4_5,
                RecognizeDatabase.MIGRATION_5_6,
            )
            .build()
    }
    val ocrEngine: OcrEngine by lazy { PlaylistOcrEngine(appContext) }
    val deviceInfo: DeviceInfoProvider by lazy { AndroidDeviceInfoProvider() }
    val setupChecks: SetupChecks by lazy { AndroidSetupChecks(appContext, minimumSdk = Build.VERSION_CODES.N) }
}

/** Returns the [VM] of the current store owner, creating it from the [AppContainer]. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: AppContainer.() -> VM): VM {
    val container = (LocalContext.current.applicationContext as ZeroApp).container
    return viewModel<VM>(
        factory = viewModelFactory {
            initializer { container.create() }
        },
    )
}
