package app.amisles.hanime.feature.settings

import android.app.Application
import android.os.Build
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.amisles.hanime.domain.repository.AppLockResult
import app.amisles.hanime.domain.repository.AppLockSettings
import app.amisles.hanime.domain.repository.VideoDetailCacheRepository
import app.amisles.hanime.domain.remote.CloudflareChallenge
import app.amisles.hanime.domain.repository.PersistenceHealth
import app.amisles.hanime.domain.model.SubtitleModelState
import app.amisles.hanime.domain.model.TranslationModelState
import app.amisles.hanime.domain.repository.SessionRepository
import app.amisles.hanime.domain.repository.SettingsRepository
import app.amisles.hanime.domain.repository.SubtitleModelRepository
import app.amisles.hanime.domain.repository.TranslationRepository
import app.amisles.hanime.domain.preferences.ThemeMode
import app.amisles.hanime.core.ui.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import app.amisles.hanime.core.common.util.AppLogger

/** 设置页 UI 状态：聚合所有设置项当前值。 */
data class SettingsUiState(
    val appLanguage: String = SettingsRepository.LANGUAGE_ZH_CN,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val privacyMode: Boolean = false,
    val appLockEnabled: Boolean = false,
    val maxDownloadConcurrent: Int = DEFAULT_MAX_DOWNLOAD_CONCURRENT,
    val downloadRateLimit: Int = 0,
    val downloadWifiOnly: Boolean = false,
    val downloadChargingOnly: Boolean = false,
    val downloadNightOnly: Boolean = false,
    val subscriptionReminder: Boolean = false,
    val baseUrl: String = SettingsRepository.DEFAULT_BASE_URL,
    val isLoginSupported: Boolean = true,
    val downloadStoragePath: String = "",
    val longPressBoostSpeed: Float = 2f,
    val doubleTapSeek: Boolean = true,
    val autoQuality: Boolean = true,
    val autoRotateFullscreen: Boolean = true,
    val autoPlayRelated: Boolean = false,
    val translationModel: TranslationModelState = TranslationModelState.NotDownloaded,
    val isTranslationModelPublished: Boolean = false,
    val subtitleModel: SubtitleModelState = SubtitleModelState.NotDownloaded,
    val watchStatsEnabled: Boolean = true,
    val videoDetailCacheLimit: Int = SettingsRepository.DEFAULT_VIDEO_DETAIL_CACHE_LIMIT
) {
    val isDefaultBaseUrl: Boolean get() = baseUrl == SettingsRepository.DEFAULT_BASE_URL

    companion object {
        /** 与持久化层的默认并发数保持一致。 */
        const val DEFAULT_MAX_DOWNLOAD_CONCURRENT = 3
    }
}

/** 一次性 UI 事件（Toast），避免在 Composable 中直接操作 Context。 */
sealed class SettingsUiEvent {
    data class Toast(val messageResId: Int, val arg: Any? = null) : SettingsUiEvent()
}

/**
 * 设置页 ViewModel：封装设置读写，并把落盘失败如实反馈给界面。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val app: Application,
    private val settings: SettingsRepository,
    private val session: SessionRepository,
    private val videoDetailCache: VideoDetailCacheRepository,
    private val persistenceHealth: PersistenceHealth,
    private val appLock: AppLockSettings,
    private val translation: TranslationRepository,
    private val subtitleModel: SubtitleModelRepository
) : AndroidViewModel(app) {

    private val _events = MutableSharedFlow<SettingsUiEvent>(
        replay = 0,
        extraBufferCapacity = 4
    )
    val events: SharedFlow<SettingsUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            persistenceHealth.writeFailed.collect { failed ->
                if (failed) _events.emit(SettingsUiEvent.Toast(R.string.local_save_failed))
            }
        }
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        settings.appLanguageFlow,
        settings.themeModeFlow,
        settings.maxDownloadConcurrentFlow,
        settings.baseUrlFlow,
        settings.loginSupportedFlow
    ) { language, theme, concurrent, url, loginSupported ->
        SettingsUiState(
            appLanguage = language,
            themeMode = theme,
            maxDownloadConcurrent = concurrent,
            baseUrl = url,
            isLoginSupported = loginSupported,
            downloadStoragePath = settings.downloadStoragePathFlow.value
        )
    }.combine(settings.downloadRateLimitFlow) { state, rateLimit ->
        state.copy(downloadRateLimit = rateLimit)
    }.combine(settings.subscriptionReminderFlow) { state, enabled ->
        state.copy(subscriptionReminder = enabled)
    }.combine(settings.watchStatsEnabledFlow) { state, enabled ->
        state.copy(watchStatsEnabled = enabled)
    }.combine(settings.downloadStoragePathFlow) { state, storagePath ->
        state.copy(downloadStoragePath = storagePath)
    }.combine(settings.longPressBoostSpeedFlow) { state, speed ->
        state.copy(longPressBoostSpeed = speed)
    }.combine(settings.doubleTapSeekFlow) { state, enabled ->
        state.copy(doubleTapSeek = enabled)
    }.combine(settings.autoQualityFlow) { state, enabled ->
        state.copy(autoQuality = enabled)
    }.combine(settings.autoRotateFullscreenFlow) { state, enabled ->
        state.copy(autoRotateFullscreen = enabled)
    }.combine(settings.autoPlayRelatedFlow) { state, enabled ->
        state.copy(autoPlayRelated = enabled)
    }.combine(settings.downloadWifiOnlyFlow) { state, enabled ->
        state.copy(downloadWifiOnly = enabled)
    }.combine(settings.downloadChargingOnlyFlow) { state, enabled ->
        state.copy(downloadChargingOnly = enabled)
    }.combine(settings.downloadNightOnlyFlow) { state, enabled ->
        state.copy(downloadNightOnly = enabled)
    }.combine(settings.videoDetailCacheLimitFlow) { state, limit ->
        state.copy(videoDetailCacheLimit = limit)
    }.combine(settings.dynamicColorFlow) { state, enabled ->
        state.copy(dynamicColor = enabled)
    }.combine(settings.privacyModeFlow) { state, enabled ->
        state.copy(privacyMode = enabled)
    }.combine(appLock.appLockEnabledFlow) { state, enabled ->
        state.copy(appLockEnabled = enabled)
    }.combine(translation.modelStateFlow) { state, modelState ->
        state.copy(translationModel = modelState)
    }.combine(subtitleModel.state) { state, modelState ->
        state.copy(subtitleModel = modelState)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = initialState()
    )

    /** 用当前持久化值构造初始态，只在 VM 初始化时调用一次。 */
    private fun initialState(): SettingsUiState = SettingsUiState(
        appLanguage = settings.appLanguage,
        themeMode = settings.themeMode,
        dynamicColor = settings.dynamicColor,
        privacyMode = settings.privacyMode,
        appLockEnabled = appLock.appLockEnabledFlow.value,
        maxDownloadConcurrent = settings.maxDownloadConcurrent,
        downloadRateLimit = settings.downloadRateLimit,
        downloadWifiOnly = settings.downloadWifiOnly,
        downloadChargingOnly = settings.downloadChargingOnly,
        downloadNightOnly = settings.downloadNightOnly,
        subscriptionReminder = settings.subscriptionReminder,
        watchStatsEnabled = settings.watchStatsEnabled,
        baseUrl = settings.baseUrl,
        isLoginSupported = settings.isLoginSupported,
        downloadStoragePath = settings.downloadStoragePathFlow.value,
        longPressBoostSpeed = settings.longPressBoostSpeed,
        doubleTapSeek = settings.doubleTapSeek,
        autoQuality = settings.autoQuality,
        autoRotateFullscreen = settings.autoRotateFullscreen,
        autoPlayRelated = settings.autoPlayRelated,
        translationModel = translation.modelStateFlow.value,
        isTranslationModelPublished = translation.isModelPublished,
        subtitleModel = subtitleModel.state.value,
        videoDetailCacheLimit = settings.videoDetailCacheLimit
    )

    /**
     * 打开人机校验窗口。
     *
     * 站点要求校验时普通请求一律被拦成 403，界面自己无法通过，只能让用户在 WebView 里点一次。
     */
    fun verifyCloudflare() {
        val host = runCatching { settings.baseUrl.toUri().host?.lowercase() }.getOrNull()
        if (host.isNullOrBlank()) {
            _events.tryEmit(SettingsUiEvent.Toast(R.string.settings_cloudflare_verify_no_host))
            return
        }
        CloudflareChallenge.request(host)
    }

    fun setAppLanguage(code: String) {
        settings.setAppLanguage(code)
        syncApplicationLocales(code)
    }

    // 同步系统「按应用语言」设置，供系统设置页展示与跨设备迁移；界面语言由组合层的 LocalContext 就地切换
    private fun syncApplicationLocales(code: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            val manager = app.getSystemService(android.app.LocaleManager::class.java) ?: return
            val target = android.os.LocaleList(localeOf(code))
            if (manager.applicationLocales != target) {
                manager.applicationLocales = target
            }
        }
    }

    private fun localeOf(code: String): java.util.Locale = when (code) {
        SettingsRepository.LANGUAGE_ZH_TW -> java.util.Locale.forLanguageTag("zh-TW")
        SettingsRepository.LANGUAGE_EN -> java.util.Locale.ENGLISH
        SettingsRepository.LANGUAGE_JA -> java.util.Locale.JAPANESE
        else -> java.util.Locale.forLanguageTag("zh-CN")
    }

    fun setThemeMode(mode: ThemeMode) {
        settings.setThemeMode(mode)
    }

    fun setDynamicColor(enabled: Boolean) {
        settings.setDynamicColor(enabled)
    }

    fun setPrivacyMode(enabled: Boolean) {
        settings.setPrivacyMode(enabled)
    }

    fun setAppLockPin(pin: String) {
        viewModelScope.launch {
            if (!appLock.setPin(pin)) _events.emit(SettingsUiEvent.Toast(R.string.local_save_failed))
        }
    }

    fun disableAppLock() {
        appLock.disableAppLock()
    }

    suspend fun verifyAppLockPin(pin: String): AppLockResult = appLock.verifyPin(pin)

    fun setMaxDownloadConcurrent(count: Int) {
        settings.setMaxDownloadConcurrent(count)
    }

    fun setVideoDetailCacheLimit(limit: Int) {
        settings.setVideoDetailCacheLimit(limit)
        // 调小上限后立刻按新上限淘汰，不必等下一次写入详情缓存时才收拢
        viewModelScope.launch { videoDetailCache.trimTo(limit) }
    }

    fun setDownloadRateLimit(megabytesPerSecond: Int) {
        settings.setDownloadRateLimit(megabytesPerSecond)
    }

    fun setDownloadWifiOnly(enabled: Boolean) {
        settings.setDownloadWifiOnly(enabled)
    }

    fun setDownloadChargingOnly(enabled: Boolean) {
        settings.setDownloadChargingOnly(enabled)
    }

    fun setDownloadNightOnly(enabled: Boolean) {
        settings.setDownloadNightOnly(enabled)
    }

    fun setSubscriptionReminder(enabled: Boolean) {
        settings.setSubscriptionReminder(enabled)
    }

    fun setWatchStatsEnabled(enabled: Boolean) {
        settings.setWatchStatsEnabled(enabled)
    }

    fun setLongPressBoostSpeed(speed: Float) {
        settings.setLongPressBoostSpeed(speed)
    }

    fun setDoubleTapSeek(enabled: Boolean) {
        settings.setDoubleTapSeek(enabled)
    }

    fun setAutoQuality(enabled: Boolean) {
        settings.setAutoQuality(enabled)
    }

    fun setAutoRotateFullscreen(enabled: Boolean) {
        settings.setAutoRotateFullscreen(enabled)
    }

    fun setAutoPlayRelated(enabled: Boolean) {
        settings.setAutoPlayRelated(enabled)
    }

    fun downloadTranslationModel() {
        translation.downloadModel()
    }

    fun cancelTranslationModelDownload() {
        translation.cancelDownload()
    }

    fun deleteTranslationModel() {
        translation.deleteModel()
    }

    fun downloadSubtitleModel() {
        subtitleModel.download()
    }

    fun cancelSubtitleModelDownload() {
        subtitleModel.cancel()
    }

    fun deleteSubtitleModel() {
        subtitleModel.delete()
    }

    /** 设置站点基址；返回 true = 已生效，false = 输入非法（非 https 域名）且原设置不变。 */
    fun setBaseUrl(url: String): Boolean = settings.setBaseUrl(url)

    fun restoreDefaultBaseUrl() {
        settings.setBaseUrl(SettingsRepository.DEFAULT_BASE_URL)
    }

    /** 设置下载存储路径；空串表示「默认目录」，非空路径会做可写校验，不可写则保留原设置并提示。 */
    fun setDownloadStoragePath(rawPath: String) {
        val path = rawPath.trim()
        if (path.isBlank()) {
            settings.downloadStoragePath = ""
            viewModelScope.launch { _events.emit(SettingsUiEvent.Toast(R.string.settings_download_storage_restored)) }
            return
        }
        val dir = File(path)
        // 可写性校验（含 mkdirs）与偏好写入都切到 IO 调度器，避免主线程卡顿
        viewModelScope.launch {
            val writable = withContext(Dispatchers.IO) {
                val ok = runCatching {
                    if (!dir.exists()) dir.mkdirs()
                    dir.exists() && dir.isDirectory && dir.canWrite()
                }.getOrDefault(false)
                if (ok) settings.downloadStoragePath = path
                ok
            }
            _events.emit(
                SettingsUiEvent.Toast(
                    if (writable) R.string.settings_download_storage_updated
                    else R.string.settings_download_storage_unwritable
                )
            )
        }
    }

    /** 清除应用缓存；删除在 IO 调度器上执行，完成后通过 [events] 发送成功/失败 Toast。 */
    fun clearAppCache() {
        viewModelScope.launch {
            // 详情解析缓存落在 filesDir，与缓存目录是两套存储：不在这里一并丢弃，清缓存后进入详情页仍会命中旧解析结果
            videoDetailCache.clear()
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val cacheDir = app.cacheDir
                    if (!cacheDir.exists()) 0
                    else cacheDir.listFiles()
                        ?.filter { it.name !in PERSISTENT_CACHE_DIRS }
                        ?.count { !it.deleteRecursively() }
                        ?: 0
                }
            }
            result.fold(
                onSuccess = { failed ->
                    if (failed > 0) {
                        AppLogger.e("SettingsViewModel", "清除缓存未完全成功: $failed 项未能删除")
                        _events.emit(SettingsUiEvent.Toast(R.string.settings_cache_clear_failed))
                    } else {
                        _events.emit(SettingsUiEvent.Toast(R.string.settings_cache_cleared))
                    }
                },
                onFailure = { e ->
                    AppLogger.e("SettingsViewModel", "清除缓存失败: ${e.message}", e)
                    _events.emit(SettingsUiEvent.Toast(R.string.settings_cache_clear_failed))
                }
            )
        }
    }

    private companion object {
        /** ExoPlayer SimpleCache 与 Coil DiskCache 的进程级实例常驻打开，删除其目录会让写入失效；
         *  两者各有容量上限与 LRU 淘汰，不参与「清除缓存」。 */
        val PERSISTENT_CACHE_DIRS = setOf("exoplayer-video-cache", "image_cache")
    }
}
