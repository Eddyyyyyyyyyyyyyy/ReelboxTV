package com.reelix.app.data.source.online

import com.reelix.app.data.model.Episode
import com.reelix.app.data.source.PlayResolution
import com.reelix.app.data.source.Spider
import com.reelix.app.data.source.TvBoxParse
import com.reelix.app.data.source.jar.ParseExecutor
import com.reelix.app.data.source.jar.SniffRules
import com.reelix.app.data.source.jar.WebViewSniffer
import com.reelix.app.data.source.jar.combinePlaybackHeaders
import com.reelix.app.data.source.jar.isDirectPlayback
import com.reelix.app.data.source.jar.playbackWebRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

sealed interface PlaybackResolveResult {
    data class Success(val episode: Episode) : PlaybackResolveResult
    data class Failure(val error: String) : PlaybackResolveResult
}

/**
 * 播放直链解析 UseCase（纯逻辑，不依赖 Android Context / ViewModel）。
 *
 * 完整解析链：
 * - 片库（`onlineSpider == null`）：调用 [resolveLibraryEpisode] 现取带签名直链
 * - 在线源：
 *   0. 命中 [PlayResolutionCache] 短期缓存 → 直接复用
 *   1. ① 媒体直链 → 写入缓存并返回
 *   2. ③ 网盘分享页 → 清缓存并提示登录，不走嗅探
 *   3. ②-a HTTP 解析接口（[httpParse]）→ 成功则合并请求头、写缓存并返回
 *   4. ②-b WebView 嗅探（[sniffWeb]）→ 成功则合并请求头、写缓存并返回
 *   5. ④ 裸 HTTP 兜底 → 若非 `requiresParsing` 且无 `playUrl`，直接交给播放器（不写缓存）
 */
class ResolvePlaybackUseCase(
    private val httpParse: suspend (pageUrl: String, lineFlag: String, parses: List<TvBoxParse>) -> ParseExecutor.Result?,
    private val sniffWeb: suspend (url: String, headers: Map<String, String>) -> WebViewSniffer.Result?,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val log: (tag: String, message: String) -> Unit = { _, _ -> },
) {
    suspend fun execute(
        ep: Episode,
        srcKey: String,
        onlineSpider: Spider?,
        parses: List<TvBoxParse>,
        resolveLibraryEpisode: suspend (Episode) -> Episode?,
        buildSniffFailedMessage: (sniffError: String) -> String,
        onStage: (stage: String, startedAtMs: Long?) -> Unit = { _, _ -> },
    ): PlaybackResolveResult {
        return if (onlineSpider != null) {
            resolveOnline(
                ep = ep,
                srcKey = srcKey,
                spider = onlineSpider,
                parses = parses,
                buildSniffFailedMessage = buildSniffFailedMessage,
                onStage = onStage,
            )
        } else {
            resolveLibrary(
                ep = ep,
                resolveLibraryEpisode = resolveLibraryEpisode,
                onStage = onStage,
            )
        }
    }

    private suspend fun resolveOnline(
        ep: Episode,
        srcKey: String,
        spider: Spider,
        parses: List<TvBoxParse>,
        buildSniffFailedMessage: (String) -> String,
        onStage: (String, Long?) -> Unit,
    ): PlaybackResolveResult {
        val cacheKey = PlayResolutionCache.key(srcKey, ep.flag, ep.playId)
        val remembered = PlayResolutionCache.get(cacheKey, now = nowMs())
        if (remembered != null) {
            log("PLAYTRACE", "播放解析命中短期缓存: $cacheKey")
            return PlaybackResolveResult.Success(
                ep.copy(url = remembered.url, headers = remembered.headers),
            )
        }

        onStage("正在向源站请求播放地址", nowMs())
        log("PLAYTRACE", "开始 srcKey=$srcKey flag=${ep.flag} playId=${ep.playId.take(120)}")
        log("Reelbox", "播放解析[在线]: srcKey=$srcKey flag=${ep.flag} id=${ep.playId}")

        var spiderError: String? = null
        val res = try {
            spider.resolvePlayUrl(ep.flag, ep.playId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            spiderError = failure.message
            null
        }

        log(
            "PLAYTRACE",
            "playerContent -> url=${res?.url?.take(150) ?: "null"} direct=${res?.direct} parser=${res?.parserName} msg=${res?.msg}",
        )
        log("Reelbox", "播放解析结果: url=${res?.url?.take(100)} direct=${res?.direct}")

        if (res == null || res.url.isBlank()) {
            PlayResolutionCache.remove(cacheKey)
            log("PLAYTRACE", "无地址，msg=${res?.msg ?: "null"}")
            val msg = res?.msg ?: spiderError
                ?: "源没有返回播放地址（网盘源需要先在「设置 → 网盘授权」里填 Cookie）"
            log("Reelbox", "播放解析失败: $msg")
            return PlaybackResolveResult.Failure(msg)
        }

        val pageUrl = res.url
        log(
            "PLAYTRACE",
            "looksLikeMedia=${SniffRules.looksLikeMedia(pageUrl)} isPanShare=${SniffRules.isPanSharePage(pageUrl)}",
        )

        // ① 直链 → 直接用
        if (!SniffRules.isPanSharePage(pageUrl) && isDirectPlayback(res)) {
            log("Reelbox", "① 直链可播: ${pageUrl.take(90)}")
            PlayResolutionCache.put(cacheKey, pageUrl, res.headers, now = nowMs())
            return PlaybackResolveResult.Success(ep.copy(url = pageUrl, headers = res.headers))
        }

        // ③ 网盘分享页 → 嗅探没意义，直接报"要登录"
        if (SniffRules.isPanSharePage(pageUrl)) {
            PlayResolutionCache.remove(cacheKey)
            val msg = "这条线路是网盘分享页，需要先在「设置 → 网盘授权」里登录对应网盘"
            log("Reelbox", "③ 网盘分享页: $pageUrl")
            return PlaybackResolveResult.Failure(msg)
        }

        // ②-a HTTP 解析接口
        onStage("正在用解析接口解析", null)
        return resolveWithParses(
            ep = ep,
            res = res,
            pageUrl = pageUrl,
            cacheKey = cacheKey,
            parses = parses,
            buildSniffFailedMessage = buildSniffFailedMessage,
            onStage = onStage,
        )
    }

    private suspend fun resolveWithParses(
        ep: Episode,
        res: PlayResolution,
        pageUrl: String,
        cacheKey: String,
        parses: List<TvBoxParse>,
        buildSniffFailedMessage: (String) -> String,
        onStage: (String, Long?) -> Unit,
    ): PlaybackResolveResult {
        if (res.playUrl.isNullOrBlank() && parses.any { it.type == 1 || it.type == 2 }) {
            val fast = try {
                httpParse(pageUrl, ep.flag, parses)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (fast?.url != null) {
                log("Reelbox", "②-a 接口解析成功(${fast.elapsedMs}ms, ${fast.parserName}): ${fast.url.take(90)}")
                val headers = combinePlaybackHeaders(res.headers, fast.headers)
                PlayResolutionCache.put(cacheKey, fast.url, headers, now = nowMs())
                return PlaybackResolveResult.Success(ep.copy(url = fast.url, headers = headers))
            }
            log("Reelbox", "②-a 接口解析未命中: ${fast?.error}")
        }

        // ②-b 播放页 HTML → WebView 嗅探
        onStage("正在嗅探网页视频地址（最慢的一步）", null)
        log("Reelbox", "②-b 走嗅探: ${pageUrl.take(90)}")

        var sniff: WebViewSniffer.Result? = null
        for (request in playbackWebRequests(res, parses, ep.flag)) {
            currentCoroutineContext().ensureActive()
            sniff = try {
                sniffWeb(request.url, request.headers)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (sniff?.url != null) break
        }

        val sniffUrl = sniff?.url
        if (sniffUrl != null) {
            log("Reelbox", "② 嗅探成功(${sniff?.elapsedMs}ms): ${sniffUrl.take(90)}")
            val headers = combinePlaybackHeaders(res.headers, sniff?.headers.orEmpty())
            PlayResolutionCache.put(cacheKey, sniffUrl, headers, now = nowMs())
            return PlaybackResolveResult.Success(ep.copy(url = sniffUrl, headers = headers))
        }

        // ④ 兜底：把原始地址直接交给播放器试一次（可能是裸直链但没扩展名）
        val looksHttp = pageUrl.startsWith("http://", true) || pageUrl.startsWith("https://", true)
        if (looksHttp && !res.requiresParsing && res.playUrl.isNullOrBlank() && !SniffRules.isPanSharePage(pageUrl)) {
            log("PLAYTRACE", "嗅探失败，兜底直接把原地址交给播放器: ${pageUrl.take(120)}")
            return PlaybackResolveResult.Success(ep.copy(url = pageUrl, headers = res.headers))
        }

        PlayResolutionCache.remove(cacheKey)
        val errorMsg = buildSniffFailedMessage(sniff?.error.orEmpty())
        log("Reelbox", "② 嗅探失败: $errorMsg")
        return PlaybackResolveResult.Failure(errorMsg)
    }

    private suspend fun resolveLibrary(
        ep: Episode,
        resolveLibraryEpisode: suspend (Episode) -> Episode?,
        onStage: (String, Long?) -> Unit,
    ): PlaybackResolveResult {
        onStage("正在从片库取直链", nowMs())
        log("ReelixPlay", "片库解析: playId=${ep.playId} flag=${ep.flag}")
        val resolved = resolveLibraryEpisode(ep)
        log("ReelixPlay", "片库解析结果: url=${resolved?.url?.take(120)}")
        return if (resolved != null) {
            PlaybackResolveResult.Success(resolved)
        } else {
            PlaybackResolveResult.Failure("片库取直链失败：playId=${ep.playId.take(80)}")
        }
    }
}
