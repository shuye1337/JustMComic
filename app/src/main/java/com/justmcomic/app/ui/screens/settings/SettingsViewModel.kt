package com.justmcomic.app.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.model.NetworkDispatchMode
import com.justmcomic.app.data.model.ProxyType
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.data.model.ThemeMode
import com.justmcomic.app.data.model.ThemePalette
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val clientManager: JmClientManager,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val imageLoader: ImageLoader,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private val _activeDomains = MutableStateFlow<List<String>>(emptyList())
    val activeDomains: StateFlow<List<String>> = _activeDomains.asStateFlow()

    private val _activeImageDomains = MutableStateFlow<List<String>>(emptyList())
    val activeImageDomains: StateFlow<List<String>> = _activeImageDomains.asStateFlow()

    private val _domainLatencies = MutableStateFlow<Map<String, Long>>(emptyMap())
    val domainLatencies: StateFlow<Map<String, Long>> = _domainLatencies.asStateFlow()

    private val _imageDomainLatencies = MutableStateFlow<Map<String, Long>>(emptyMap())
    val imageDomainLatencies: StateFlow<Map<String, Long>> = _imageDomainLatencies.asStateFlow()

    private val _isProbingDomains = MutableStateFlow(false)
    val isProbingDomains: StateFlow<Boolean> = _isProbingDomains.asStateFlow()

    private val _imageCacheSizeBytes = MutableStateFlow(0L)
    val imageCacheSizeBytes: StateFlow<Long> = _imageCacheSizeBytes.asStateFlow()

    private val _offlineStorageBytes = MutableStateFlow(0L)
    val offlineStorageBytes: StateFlow<Long> = _offlineStorageBytes.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    init {
        refreshRuntimeInfo()
    }

    fun refreshRuntimeInfo() {
        val client = clientManager.currentClient()
        _activeDomains.value = client.getDomainList()
        _activeImageDomains.value = client.getImageDomainList()
        _domainLatencies.value = client.getDomainLatencies()
        _imageDomainLatencies.value = client.getImageDomainLatencies()
        viewModelScope.launch {
            _offlineStorageBytes.value = offlineDownloadManager.calculateTotalStorageBytes()
            _imageCacheSizeBytes.value = withContext(Dispatchers.IO) {
                File(context.cacheDir, "coil_image_cache")
                    .walkTopDown()
                    .filter { it.isFile }
                    .sumOf { it.length() }
            }
        }
    }

    fun setClientMode(mode: ClientProtocolMode) {
        if (settingsRepository.current.clientMode == mode) return
        settingsRepository.update { it.copy(clientMode = mode) }
        clientManager.rebuildClient()
        refreshRuntimeInfo()
        _toastEvent.tryEmit(
            if (mode == ClientProtocolMode.API) "已切换至移动端加密 API" else "已切换至网页端 HTML"
        )
    }

    fun setNetworkDispatchMode(mode: NetworkDispatchMode) {
        if (settingsRepository.current.networkDispatchMode == mode) return
        settingsRepository.update { it.copy(networkDispatchMode = mode) }
        clientManager.rebuildClient()
        refreshRuntimeInfo()
        _toastEvent.tryEmit(
            if (mode == NetworkDispatchMode.BALANCED_HEDGED) {
                "已切换至智能竞速模式（慢节点自动对冲）"
            } else {
                "已切换至传统顺序模式"
            }
        )
    }

    fun updateCustomDomains(rawText: String) {
        val list = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        settingsRepository.update { it.copy(customDomains = list) }
        clientManager.rebuildClient()
        refreshRuntimeInfo()
        _toastEvent.tryEmit("主站域名配置已更新")
    }

    fun updateCustomImageDomains(rawText: String) {
        val list = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        settingsRepository.update { it.copy(customImageDomains = list) }
        clientManager.rebuildClient()
        refreshRuntimeInfo()
        _toastEvent.tryEmit("图床 CDN 配置已更新")
    }

    fun discoverDomains() {
        if (_isProbingDomains.value) return
        _isProbingDomains.value = true
        viewModelScope.launch {
            try {
                val routes = clientManager.discoverAvailableDomains()
                _isProbingDomains.value = false
                refreshRuntimeInfo()
                val best = routes.firstOrNull { it.failCount == 0 && it.latencyMs != null }
                _toastEvent.tryEmit(
                    if (best != null) {
                        "已选最佳线路: ${best.domain} (${best.latencyMs}ms)"
                    } else {
                        "已刷新 ${routes.size} 个候选节点"
                    }
                )
            } catch (t: Throwable) {
                _isProbingDomains.value = false
                _toastEvent.tryEmit("测速失败: ${t.message ?: "网络异常"}")
            }
        }
    }

    fun updateProxy(type: ProxyType, host: String, port: Int) {
        settingsRepository.update {
            it.copy(
                proxyType = type,
                proxyHost = host.trim(),
                proxyPort = port.coerceIn(1, 65535),
            )
        }
        clientManager.rebuildClient()
        _toastEvent.tryEmit("代理配置已生效")
    }

    fun setLanguage(lang: String) {
        settingsRepository.update { it.copy(language = lang) }
        clientManager.rebuildClient()
    }

    fun setClientCacheEnabled(enabled: Boolean) {
        settingsRepository.update { it.copy(enableClientCache = enabled) }
        clientManager.rebuildClient()
    }

    fun clearClientMemoryCache() {
        clientManager.clearCache()
        _toastEvent.tryEmit("已清空接口内存缓存")
    }

    fun setUseDynamicColor(enabled: Boolean) {
        settingsRepository.update { it.copy(useDynamicColor = enabled) }
    }

    fun setThemePalette(palette: ThemePalette) {
        settingsRepository.update { it.copy(themePalette = palette) }
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsRepository.update { it.copy(themeMode = mode) }
    }

    fun setUseAmoledDark(enabled: Boolean) {
        settingsRepository.update { it.copy(useAmoledDark = enabled) }
    }

    fun setDefaultReaderMode(mode: ReaderMode) {
        settingsRepository.update { it.copy(defaultReaderMode = mode) }
    }

    fun setVolumeKeyTurnPage(enabled: Boolean) {
        settingsRepository.update { it.copy(volumeKeyTurnPage = enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        settingsRepository.update { it.copy(keepScreenOn = enabled) }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearImageDiskCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            }
            refreshRuntimeInfo()
            _toastEvent.tryEmit("已清理图片缓存")
        }
    }

    fun clearOfflineDownloads() {
        viewModelScope.launch {
            offlineDownloadManager.clearAllDownloads()
            refreshRuntimeInfo()
            _toastEvent.tryEmit("已清空所有离线下载")
        }
    }
}
