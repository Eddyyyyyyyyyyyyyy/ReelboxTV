package com.reelix.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.reelix.app.data.model.Episode
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.source.TvBoxParse
import com.reelix.app.data.source.jar.ParseExecutor
import com.reelix.app.data.source.jar.WebViewSniffer
import com.reelix.app.data.source.online.PlaybackResolveResult
import com.reelix.app.data.source.online.ResolvePlaybackUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ──────────────────────────────────────────────────────────
//  播放解析状态
// ──────────────────────────────────────────────────────────

data class PlaybackResolveState(
    /** 当前正在执行的解析阶段文字（null = 未在解析） */
    val stage: String? = null,
    /** 解析开始的时间戳（ms），用于显示"已等待 X.X 秒" */
    val startedAt: Long = 0L,
    /** 解析失败的原因文字（null = 未失败） */
    val error: String? = null,
)

/**
 * 播放直链解析 ViewModel。
 *
 * 负责持有 UI 订阅的 [resolveState]，具体解析链委托给纯逻辑 [ResolvePlaybackUseCase]。
 *
 * **WebViewSniffer 对 Context 的说明：**
 * `WebViewSniffer` 需要 Context 来初始化 WebView，但不能用 `Activity` Context
 * （否则 ViewModel 会持有 Activity 引用导致泄漏）。这里使用 `applicationContext`，
 * Android 8+ 的 WebView 在 ApplicationContext 下可正常运行。
 */
class PlaybackViewModel(app: Application) : AndroidViewModel(app) {

    private val appContext: Context = app.applicationContext

    private val useCase = ResolvePlaybackUseCase(
        httpParse = { pageUrl, lineFlag, parses ->
            ParseExecutor.resolve(pageUrl, lineFlag, parses)
        },
        sniffWeb = { url, headers ->
            WebViewSniffer(appContext).sniff(url, headers)
        },
        log = { tag, message -> Log.i(tag, message) },
    )

    private val _resolveState = MutableStateFlow(PlaybackResolveState())
    val resolveState: StateFlow<PlaybackResolveState> = _resolveState.asStateFlow()

    /**
     * 解析单集直链。
     *
     * @param ep 当前选中的 Episode（url 可能是页面地址或空）
     * @param srcKey 在线源的 site key；空字符串表示片库条目
     * @param sourceState SourceManager 的当前状态
     * @param parses 配置里的 HTTP/嗅探解析器列表
     * @param resolveLibraryEpisode 片库分支：由外部注入的挂起函数，调用 libraryRepo.resolveEpisode
     * @param buildErrorString 解析失败时用于显示错误提示（由 UI 提供的字符串资源构建函数）
     * @return 带有最终可播 URL 的 Episode，或 null（失败）
     */
    suspend fun resolve(
        ep: Episode,
        srcKey: String,
        sourceState: SourceManager.State,
        parses: List<TvBoxParse>,
        resolveLibraryEpisode: suspend (Episode) -> Episode?,
        buildErrorString: (sniffError: String) -> String,
    ): Episode? {
        _resolveState.value = PlaybackResolveState()

        val onlineSites = (sourceState as? SourceManager.State.Ready)?.sites.orEmpty()
        val onlineSpider = onlineSites.firstOrNull { it.site.key == srcKey }?.spider

        return when (
            val result = useCase.execute(
                ep = ep,
                srcKey = srcKey,
                onlineSpider = onlineSpider,
                parses = parses,
                resolveLibraryEpisode = resolveLibraryEpisode,
                buildSniffFailedMessage = buildErrorString,
                onStage = { stage, startedAtMs ->
                    _resolveState.update { current ->
                        current.copy(
                            stage = stage,
                            startedAt = startedAtMs ?: current.startedAt,
                            error = null,
                        )
                    }
                },
            )
        ) {
            is PlaybackResolveResult.Success -> result.episode
            is PlaybackResolveResult.Failure -> {
                _resolveState.update { it.copy(error = result.error) }
                null
            }
        }
    }

    /** 播放页关闭时重置解析状态 */
    fun resetResolveState() {
        _resolveState.value = PlaybackResolveState()
    }

    /**
     * 退出播放页时保存进度。
     *
     * 使用 `viewModelScope` + `NonCancellable`（替代原有的 `GlobalScope`）：
     * 离开 `PlayerScreen` 组合后写入不会被取消，同时仍受 ViewModel 生命周期管理。
     */
    fun saveProgressOnExit(save: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            runCatching { save() }
                .onFailure { Log.e("PlaybackVM", "exit saveProgress failed", it) }
        }
    }
}
