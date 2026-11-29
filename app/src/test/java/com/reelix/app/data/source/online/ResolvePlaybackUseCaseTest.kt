package com.reelix.app.data.source.online

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.source.CategoryContent
import com.reelix.app.data.source.HomeContent
import com.reelix.app.data.source.PlayResolution
import com.reelix.app.data.source.Spider
import com.reelix.app.data.source.TvBoxParse
import com.reelix.app.data.source.jar.ParseExecutor
import com.reelix.app.data.source.jar.WebViewSniffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ResolvePlaybackUseCaseTest {

    private class FakeSpider(
        private val onResolve: suspend (flag: String, id: String) -> PlayResolution,
    ) : Spider {
        var resolveCalls = 0
        override val key: String = "site1"
        override val name: String = "测试站"
        override val searchable: Boolean = true

        override suspend fun home(): HomeContent = HomeContent()
        override suspend fun category(categoryId: String, page: Int, extend: Map<String, String>): CategoryContent =
            CategoryContent()
        override suspend fun detail(id: String): MediaDetail = error("unused")
        override suspend fun search(keyword: String, page: Int): List<MediaItem> = emptyList()
        override suspend fun resolvePlayUrl(routeFlag: String, episodeId: String): PlayResolution {
            resolveCalls++
            return onResolve(routeFlag, episodeId)
        }
    }

    private fun episode(playId: String = "ep1", flag: String = "线路A") =
        Episode(index = 0, name = "第1集", playId = playId, flag = flag)

    @Before
    fun setUp() {
        PlayResolutionCache.clear()
    }

    @After
    fun tearDown() {
        PlayResolutionCache.clear()
    }

    @Test
    fun `命中短期缓存时不重复请求源站`() = runBlocking {
        val ep = episode()
        val cacheKey = PlayResolutionCache.key("site1", ep.flag, ep.playId)
        PlayResolutionCache.put(cacheKey, "https://cached.example/video.m3u8", mapOf("Referer" to "https://cached.example"), now = 1_000L)

        val spider = FakeSpider { _, _ -> error("不应请求 spider") }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> error("不应走 HTTP 解析") },
            sniffWeb = { _, _ -> error("不应走嗅探") },
            nowMs = { 2_000L },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
        )

        assertEquals(0, spider.resolveCalls)
        val success = result as PlaybackResolveResult.Success
        assertEquals("https://cached.example/video.m3u8", success.episode.url)
        assertEquals(mapOf("Referer" to "https://cached.example"), success.episode.headers)
    }

    @Test
    fun `直链可直接播放并写入短期缓存`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(
                url = "https://cdn.example/stream.m3u8",
                headers = mapOf("User-Agent" to "Reelbox"),
                direct = true,
            )
        }
        val stages = mutableListOf<Pair<String, Long?>>()
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> error("直链不应走 HTTP 解析") },
            sniffWeb = { _, _ -> error("直链不应走嗅探") },
            nowMs = { 5_000L },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = listOf(TvBoxParse("JSON", 1, "https://jx.example/?url=")),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
            onStage = { stage, ts -> stages += stage to ts },
        )

        val success = result as PlaybackResolveResult.Success
        assertEquals("https://cdn.example/stream.m3u8", success.episode.url)
        assertEquals(mapOf("User-Agent" to "Reelbox"), success.episode.headers)
        assertEquals(listOf("正在向源站请求播放地址" to 5_000L), stages)

        val cached = PlayResolutionCache.get(PlayResolutionCache.key("site1", ep.flag, ep.playId), now = 5_000L)
        assertEquals("https://cdn.example/stream.m3u8", cached?.url)
    }

    @Test
    fun `网盘分享页直接返回登录提示且清理缓存`() = runBlocking {
        val ep = episode()
        val cacheKey = PlayResolutionCache.key("site1", ep.flag, ep.playId)
        val spider = FakeSpider { _, _ ->
            PlayResolution(url = "https://pan.quark.cn/s/abc123", direct = false)
        }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> error("网盘页不应走 HTTP 解析") },
            sniffWeb = { _, _ -> error("网盘页不应走嗅探") },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = listOf(TvBoxParse("JSON", 1, "https://jx.example/?url=")),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
        )

        val failure = result as PlaybackResolveResult.Failure
        assertTrue(failure.error.contains("网盘分享页"))
        assertNull(PlayResolutionCache.get(cacheKey))
    }

    @Test
    fun `HTTP解析接口命中时不触发WebView嗅探并合并请求头`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(
                url = "https://video.example/play/123",
                headers = mapOf("Referer" to "https://old.example", "Cookie" to "a=1"),
                direct = false,
                requiresParsing = true,
            )
        }
        val stages = mutableListOf<String>()
        val useCase = ResolvePlaybackUseCase(
            httpParse = { pageUrl, flag, _ ->
                assertEquals("https://video.example/play/123", pageUrl)
                assertEquals(ep.flag, flag)
                ParseExecutor.Result(
                    url = "https://cdn.example/parsed.m3u8",
                    headers = mapOf("referer" to "https://new.example"),
                    parserName = "快速接口",
                    elapsedMs = 120,
                )
            },
            sniffWeb = { _, _ -> error("HTTP 解析命中后不应触发嗅探") },
            nowMs = { 10_000L },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = listOf(TvBoxParse("快速接口", 1, "https://jx.example/?url=")),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
            onStage = { stage, _ -> stages += stage },
        )

        val success = result as PlaybackResolveResult.Success
        assertEquals("https://cdn.example/parsed.m3u8", success.episode.url)
        assertEquals(mapOf("Cookie" to "a=1", "referer" to "https://new.example"), success.episode.headers)
        assertEquals(listOf("正在向源站请求播放地址", "正在用解析接口解析"), stages)
    }

    @Test
    fun `HTTP解析未命中后走WebView嗅探成功并写缓存`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(
                url = "https://video.example/watch/1",
                headers = mapOf("User-Agent" to "SpiderUA"),
                direct = false,
                requiresParsing = true,
            )
        }
        val sniffedUrls = mutableListOf<String>()
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> ParseExecutor.Result(url = null, error = "miss") },
            sniffWeb = { url, _ ->
                sniffedUrls += url
                if (url.startsWith("https://webjx.example/")) {
                    WebViewSniffer.Result(
                        url = null,
                        candidates = emptyList(),
                        elapsedMs = 500,
                        error = "timeout",
                    )
                } else {
                    WebViewSniffer.Result(
                        url = "https://cdn.example/sniffed.mp4",
                        candidates = listOf("https://cdn.example/sniffed.mp4"),
                        elapsedMs = 800,
                        headers = mapOf("Referer" to "https://video.example/"),
                    )
                }
            },
            nowMs = { 20_000L },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = listOf(
                TvBoxParse("JSON", 1, "https://jsonjx.example/?url="),
                TvBoxParse("嗅探器", 0, "https://webjx.example/?url="),
            ),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
        )

        val success = result as PlaybackResolveResult.Success
        assertEquals(2, sniffedUrls.size)
        assertEquals("https://cdn.example/sniffed.mp4", success.episode.url)
        assertEquals(
            mapOf("User-Agent" to "SpiderUA", "Referer" to "https://video.example/"),
            success.episode.headers,
        )
        val cached = PlayResolutionCache.get(PlayResolutionCache.key("site1", ep.flag, ep.playId), now = 20_000L)
        assertEquals("https://cdn.example/sniffed.mp4", cached?.url)
    }

    @Test
    fun `嗅探失败但原始地址无需解析时兜底直传播放器且不写缓存`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(
                url = "https://cdn.example/v/opaque_token?sign=123",
                headers = mapOf("User-Agent" to "UA"),
                direct = false,
                requiresParsing = false,
            )
        }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> null },
            sniffWeb = { _, _ ->
                WebViewSniffer.Result(
                    url = null,
                    candidates = emptyList(),
                    elapsedMs = 100,
                    error = "no media",
                )
            },
            nowMs = { 30_000L },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { "failed: $it" },
        )

        val success = result as PlaybackResolveResult.Success
        assertEquals("https://cdn.example/v/opaque_token?sign=123", success.episode.url)
        assertNull(PlayResolutionCache.get(PlayResolutionCache.key("site1", ep.flag, ep.playId), now = 30_000L))
    }

    @Test
    fun `嗅探失败且源要求解析时返回错误提示`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(
                url = "https://video.example/player",
                direct = false,
                requiresParsing = true,
            )
        }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> null },
            sniffWeb = { _, _ ->
                WebViewSniffer.Result(
                    url = null,
                    candidates = emptyList(),
                    elapsedMs = 100,
                    error = "timeout",
                )
            },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { err -> "解析失败：$err" },
        )

        val failure = result as PlaybackResolveResult.Failure
        assertEquals("解析失败：timeout", failure.error)
    }

    @Test
    fun `源站返回空地址时优先透传源站msg`() = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ ->
            PlayResolution(url = "", msg = "请先扫码登录阿里网盘")
        }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> null },
            sniffWeb = { _, _ -> null },
        )

        val result = useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { it },
        )

        val failure = result as PlaybackResolveResult.Failure
        assertEquals("请先扫码登录阿里网盘", failure.error)
    }

    @Test(expected = CancellationException::class)
    fun `协程取消异常必须原样抛出`(): Unit = runBlocking {
        val ep = episode()
        val spider = FakeSpider { _, _ -> throw CancellationException("cancelled") }
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> null },
            sniffWeb = { _, _ -> null },
        )

        useCase.execute(
            ep = ep,
            srcKey = "site1",
            onlineSpider = spider,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { it },
        )
    }

    @Test
    fun `片库分支成功与失败分别正确返回`() = runBlocking {
        val ep = episode(playId = "/movies/demo.mkv", flag = "片库")
        val useCase = ResolvePlaybackUseCase(
            httpParse = { _, _, _ -> null },
            sniffWeb = { _, _ -> null },
            nowMs = { 40_000L },
        )

        val ok = useCase.execute(
            ep = ep,
            srcKey = "",
            onlineSpider = null,
            parses = emptyList(),
            resolveLibraryEpisode = { it.copy(url = "http://192.168.1.2:5244/d/demo.mkv?sign=xyz") },
            buildSniffFailedMessage = { it },
        ) as PlaybackResolveResult.Success
        assertEquals("http://192.168.1.2:5244/d/demo.mkv?sign=xyz", ok.episode.url)

        val fail = useCase.execute(
            ep = ep,
            srcKey = "",
            onlineSpider = null,
            parses = emptyList(),
            resolveLibraryEpisode = { null },
            buildSniffFailedMessage = { it },
        ) as PlaybackResolveResult.Failure
        assertTrue(fail.error.contains("片库取直链失败"))
    }
}
