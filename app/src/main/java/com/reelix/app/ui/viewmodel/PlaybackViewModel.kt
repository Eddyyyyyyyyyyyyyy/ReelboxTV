package com.reelix.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import com.reelix.app.data.model.Episode
import com.reelix.app.data.source.PlayResolution
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.source.Spider
import com.reelix.app.data.source.TvBoxParse
import com.reelix.app.data.source.jar.ParseExecutor
import com.reelix.app.data.source.jar.SniffRules
import com.reelix.app.data.source.jar.WebViewSniffer
import com.reelix.app.data.source.jar.combinePlaybackHeaders
import com.reelix.app.data.source.jar.isDirectPlayback
import com.reelix.app.data.source.jar.playbackWebRequests
import com.reelix.app.data.source.online.PlayResolutionCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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
 * 把原本写在 `ReelboxRoot.resolveEpisode` 里的完整解析链搬到这里：
 *   ① jar 给媒体直链          → 直接用
 *   ②-a jar 给页面 URL        → HTTP 解析接口
 *   ②-b 接口没命中            → WebView 嗅探
 *   ③ 网盘分享页              → 直接报"要登录"
 *   ④ 兜底                    → 把原始 URL 交给播放器
 *   ⑤ 片库分支                → libraryRepo.resolveEpisode
 *
 * UI 层（`ReelboxRoot`）通过 `resolveState` 读取 `stage`、`startedAt`、`error`，
 * 只管渲染，不再自己运行任何异步逻辑。
 *
 * **WebViewSniffer 对 Context 的说明：**
 * `WebViewSniffer` 需要 Context 来初始化 WebView，但不能用 `Activity` Context
 * （否则 ViewModel 会持有 Activity 引用导致泄漏）。这里使用 `applicationContext`，
 * Android 8+ 的 WebView 在 ApplicationContext 下可正常运行。
 */
class PlaybackViewModel(app: Application) : AndroidViewModel(app) {

    private val appContext: Context = app.applicationContext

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

        return if (onlineSpider != null) {
            resolveOnline(ep, srcKey, onlineSpider, parses, buildErrorString)
        } else {
            resolveLibrary(ep, resolveLibraryEpisode)
        }
    }

    private suspend fun resolveOnline(
        ep: Episode,
        srcKey: String,
        spider: Spider,
        parses: List<TvBoxParse>,
        buildErrorString: (String) -> String,
    ): Episode? {
        val cacheKey = PlayResolutionCache.key(srcKey, ep.flag, ep.playId)

        // 命中短期缓存 → 直接用
        val remembered = PlayResolutionCache.get(cacheKey)
        if (remembered != null) {
            Log.i("PLAYTRACE", "播放解析命中短期缓存: $cacheKey")
            return ep.copy(url = remembered.url, headers = remembered.headers)
        }

        _resolveState.update {
            it.copy(startedAt = System.currentTimeMillis(), stage = "正在向源站请求播放地址", error = null)
        }
        Log.i("PLAYTRACE", "开始 srcKey=$srcKey flag=${ep.flag} playId=${ep.playId.take(120)}")
        Log.i("Reelbox", "播放解析[在线]: srcKey=$srcKey flag=${ep.flag} id=${ep.playId}")

        val res = try {
            spider.resolvePlayUrl(ep.flag, ep.playId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            _resolveState.update { it.copy(error = failure.message) }
            null
        }

        Log.i(
            "PLAYTRACE",
            "playerContent -> url=${res?.url?.take(150) ?: "null"} direct=${res?.direct} parser=${res?.parserName} msg=${res?.msg}",
        )
        Log.i("Reelbox", "播放解析结果: url=${res?.url?.take(100)} direct=${res?.direct}")

        if (res == null || res.url.isBlank()) {
            PlayResolutionCache.remove(cacheKey)
            Log.w("PLAYTRACE", "无地址，msg=${res?.msg ?: "null"}")
            val msg = res?.msg ?: _resolveState.value.error
                ?: "源没有返回播放地址（网盘源需要先在「设置 → 网盘授权」里填 Cookie）"
            _resolveState.update { it.copy(error = msg) }
            Log.w("Reelbox", "播放解析失败: $msg")
            return null
        }

        val pageUrl = res.url
        Log.i(
            "PLAYTRACE",
            "looksLikeMedia=${SniffRules.looksLikeMedia(pageUrl)} isPanShare=${SniffRules.isPanSharePage(pageUrl)}",
        )

        // ① 直链 → 直接用
        if (!SniffRules.isPanSharePage(pageUrl) && isDirectPlayback(res)) {
            Log.i("Reelbox", "① 直链可播: ${pageUrl.take(90)}")
            PlayResolutionCache.put(cacheKey, pageUrl, res.headers)
            return ep.copy(url = pageUrl, headers = res.headers)
        }

        // ③ 网盘分享页 → 嗅探没意义，直接报"要登录"
        if (SniffRules.isPanSharePage(pageUrl)) {
            PlayResolutionCache.remove(cacheKey)
            val msg = "这条线路是网盘分享页，需要先在「设置 → 网盘授权」里登录对应网盘"
            _resolveState.update { it.copy(error = msg) }
            Log.w("Reelbox", "③ 网盘分享页: $pageUrl")
            return null
        }

        // ②-a HTTP 解析接口（一次 HTTP 约 500ms，比开 WebView 快一个数量级）
        _resolveState.update { it.copy(stage = "正在用解析接口解析", error = null) }
        return resolveWithParses(ep, res, pageUrl, cacheKey, parses, buildErrorString)
    }

    private suspend fun resolveWithParses(
        ep: Episode,
        res: PlayResolution,
        pageUrl: String,
        cacheKey: String,
        parses: List<TvBoxParse>,
        buildErrorString: (String) -> String,
    ): Episode? {
        if (res.playUrl.isNullOrBlank() && parses.any { it.type == 1 || it.type == 2 }) {
            val fast = try {
                ParseExecutor.resolve(pageUrl, ep.flag, parses)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (fast?.url != null) {
                Log.i("Reelbox", "②-a 接口解析成功(${fast.elapsedMs}ms, ${fast.parserName}): ${fast.url.take(90)}")
                val headers = combinePlaybackHeaders(res.headers, fast.headers)
                PlayResolutionCache.put(cacheKey, fast.url, headers)
                return ep.copy(url = fast.url, headers = headers)
            }
            Log.d("Reelbox", "②-a 接口解析未命中: ${fast?.error}")
        }

        // ②-b 播放页 HTML → WebView 嗅探
        _resolveState.update { it.copy(stage = "正在嗅探网页视频地址（最慢的一步）") }
        Log.i("Reelbox", "②-b 走嗅探: ${pageUrl.take(90)}")

        var sniff: WebViewSniffer.Result? = null
        for (request in playbackWebRequests(res, parses, ep.flag)) {
            currentCoroutineContext().ensureActive()
            sniff = try {
                WebViewSniffer(appContext).sniff(request.url, request.headers)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (sniff?.url != null) break
        }

        val sniffUrl = sniff?.url
        if (sniffUrl != null) {
            Log.i("Reelbox", "② 嗅探成功(${sniff?.elapsedMs}ms): ${sniffUrl.take(90)}")
            val headers = combinePlaybackHeaders(res.headers, sniff?.headers.orEmpty())
            PlayResolutionCache.put(cacheKey, sniffUrl, headers)
            return ep.copy(url = sniffUrl, headers = headers)
        }

        // ④ 兜底：把原始地址直接交给播放器试一次（可能是裸直链但没扩展名）
        val looksHttp = pageUrl.startsWith("http://", true) || pageUrl.startsWith("https://", true)
        if (looksHttp && !res.requiresParsing && res.playUrl.isNullOrBlank() && !SniffRules.isPanSharePage(pageUrl)) {
            Log.w("PLAYTRACE", "嗅探失败，兜底直接把原地址交给播放器: ${pageUrl.take(120)}")
            return ep.copy(url = pageUrl, headers = res.headers)
        }

        PlayResolutionCache.remove(cacheKey)
        val errorMsg = buildErrorString(sniff?.error.orEmpty())
        _resolveState.update { it.copy(error = errorMsg) }
        Log.w("Reelbox", "② 嗅探失败: $errorMsg")
        return null
    }

    private suspend fun resolveLibrary(
        ep: Episode,
        resolveLibraryEpisode: suspend (Episode) -> Episode?,
    ): Episode? {
        _resolveState.update { it.copy(startedAt = System.currentTimeMillis(), stage = "正在从片库取直链", error = null) }
        Log.i("ReelixPlay", "片库解析: playId=${ep.playId} flag=${ep.flag}")
        val r = resolveLibraryEpisode(ep)
        Log.i("ReelixPlay", "片库解析结果: url=${r?.url?.take(120)}")
        if (r == null) {
            _resolveState.update { it.copy(error = "片库取直链失败：playId=${ep.playId.take(80)}") }
        }
        return r
    }

    /** 播放页关闭时重置解析状态 */
    fun resetResolveState() {
        _resolveState.value = PlaybackResolveState()
    }
}
