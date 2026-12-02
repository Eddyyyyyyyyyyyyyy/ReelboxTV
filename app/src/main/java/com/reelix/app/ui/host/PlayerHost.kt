package com.reelix.app.ui.host

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.reelix.app.R
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.repo.LibraryRepository
import com.reelix.app.data.repo.ProgressRepository
import com.reelix.app.data.repo.canResumeEpisode
import com.reelix.app.data.settings.SettingsRepository
import com.reelix.app.data.source.SourceManager
import com.reelix.app.player.DecoderMode
import com.reelix.app.ui.screen.player.PlayerPanelSize
import com.reelix.app.ui.screen.player.PlayerScreen
import com.reelix.app.ui.screen.player.ResumePoint
import com.reelix.app.ui.viewmodel.PlaybackResolveState
import com.reelix.app.ui.viewmodel.PlaybackViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Composable
internal fun PlayerHost(
    context: Context,
    target: PlayingTarget,
    settings: SettingsRepository.AppSettings,
    sourceState: SourceManager.State,
    sourceManager: SourceManager,
    libraryRepo: LibraryRepository,
    progressRepo: ProgressRepository,
    playbackVm: PlaybackViewModel,
    playResolveState: PlaybackResolveState,
    onSubtitleSizeChange: (Int) -> Unit = {},
    onBack: () -> Unit,
) {
    val warmUpScope = rememberCoroutineScope()
    PlayerScreen(
        detail = target.detail,
        defaultDecoder = DecoderMode.fromStored(settings.defaultDecoder),
        controlsHideSeconds = settings.controlsHideSeconds,
        panelSize = PlayerPanelSize.fromStored(settings.playerPanelSize),
        initialSubtitleSize = settings.subtitleSize,
        onSubtitleSizeChange = onSubtitleSizeChange,
        initialRouteIndex = target.routeIndex,
        initialEpisodeIndex = target.episodeIndex,
        initialRoute = target.route,
        initialEpisode = target.episode,
        onBack = {
            playbackVm.resetResolveState()
            onBack()
        },
        resolveEpisode = { ep ->
            playbackVm.resolve(
                ep = ep,
                srcKey = target.detail.item.sourceKey,
                sourceState = sourceState,
                parses = sourceManager.parses(),
                resolveLibraryEpisode = { libraryRepo.resolveEpisode(it) },
                buildErrorString = { sniffErr ->
                    context.getString(R.string.playback_parse_failed, sniffErr)
                },
            )
        },
        externalError = playResolveState.error,
        resolveStage = playResolveState.stage,
        resolveStartedAt = playResolveState.startedAt,
        loadResumePosition = {
            val route = target.detail.routes.getOrNull(target.routeIndex)
            val selected = route?.episodes?.getOrNull(target.episodeIndex)
            val record = progressRepo.find(target.detail.item.id)
            val can = record?.let {
                canResumeEpisode(
                    it,
                    selected,
                    route?.name.orEmpty(),
                    target.detail.item.fromLibrary,
                )
            } == true
            record?.takeIf { can }?.let {
                ResumePoint(it.episodeIndex, it.positionMs)
            }
        },
        onSaveProgress = { epIdx, epName, routeName, pos, dur, finished ->
            Log.i(
                "ReelixSave",
                "onSaveProgress: id=${target.detail.item.id} title=${target.detail.item.title} " +
                    "ep=$epIdx pos=$pos dur=$dur finished=$finished",
            )
            val savedEpisode = target.detail.routes
                .firstOrNull { it.name == routeName }
                ?.episodes
                ?.firstOrNull { it.index == epIdx }
                ?: target.detail.routes
                    .flatMap { it.episodes }
                    .firstOrNull { it.index == epIdx }
            progressRepo.save(
                item = if (target.detail.item.fromLibrary) {
                    target.detail.item.copy(
                        sourceId = savedEpisode?.playId ?: target.detail.item.sourceId,
                    )
                } else {
                    target.detail.item
                },
                episodeIndex = epIdx,
                episodeName = epName,
                routeName = routeName,
                positionMs = pos,
                durationMs = dur,
                finished = finished,
                // ★ 退出播放页时强制保存（节流由 PlayerScreen 负责）。
                force = true,
            )
        },
        launchExitSave = playbackVm::saveProgressOnExit,
        warmUpPlayback = { url, headers -> warmUpPlayback(warmUpScope, url, headers) },
    )
}

private val warmUpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
}

/**
 * 解析成功后只预取前 256KB：让插件代理/网络提前开始工作，
 * 播放器随后连上去时首包已经在路上。失败完全忽略，不影响播放。
 */
private fun warmUpPlayback(scope: CoroutineScope, url: String, headers: Map<String, String>) {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
    scope.launch(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-262143")
                .apply {
                    headers.forEach { (name, value) ->
                        if (name.isNotBlank() && value.isNotBlank()) header(name, value)
                    }
                }
                .build()
            warmUpClient.newCall(request).execute().use { response ->
                response.body?.byteStream()?.read(ByteArray(16 * 1024))
            }
        }
    }
}
