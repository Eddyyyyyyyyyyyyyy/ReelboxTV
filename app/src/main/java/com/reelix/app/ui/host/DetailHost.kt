package com.reelix.app.ui.host

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.reelix.app.R
import com.reelix.app.data.alist.AlistLibraryBuilder
import com.reelix.app.data.db.PlayProgressEntity
import com.reelix.app.data.image.LibraryArtworkLoader
import com.reelix.app.data.image.OnlineArtworkOverrides
import com.reelix.app.data.image.OnlineMetadataStore
import com.reelix.app.data.image.shouldScrapeDetailArtwork
import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.repo.LibraryRepository
import com.reelix.app.data.repo.ProgressRepository
import com.reelix.app.data.settings.SettingsRepository
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.source.online.OnlineSiteSnapshot
import com.reelix.app.data.tmdb.ArtworkResolver
import com.reelix.app.data.tmdb.TmdbClient
import com.reelix.app.ui.screen.detail.DetailView
import com.reelix.app.ui.theme.layout.NativeThemeLayout
import com.reelix.app.ui.viewmodel.OnlineViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 详情页数据从哪来 */
internal enum class DetailSource { Mock, Library, Online }

@Composable
internal fun DetailHost(
    context: Context,
    scope: CoroutineScope,
    currentDetail: MediaItem,
    detailSource: DetailSource?,
    onlineDetail: MediaDetail?,
    onlineDetailLoading: Boolean,
    onlineVm: OnlineViewModel,
    sourceState: SourceManager.State,
    cachedSiteKeys: List<OnlineSiteSnapshot>,
    artworkSite: SourceManager.SiteEntry?,
    libraryRepo: LibraryRepository,
    libraryState: LibraryRepository.LibraryState,
    libraryArtworkLoader: LibraryArtworkLoader,
    libraryArtworkTick: Int,
    onBumpArtworkTick: () -> Unit,
    settings: SettingsRepository.AppSettings,
    settingsRepo: SettingsRepository,
    progressMap: Map<String, PlayProgressEntity>,
    progressRepo: ProgressRepository,
    nativeTheme: NativeThemeLayout?,
    onExitUp: () -> Unit,
    onPlay: (PlayingTarget) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onChangeArtwork: (MediaItem) -> Unit,
    onAdvanceHistoryPastDeleted: suspend (AlistLibraryBuilder.LibraryEntry, Episode) -> Unit,
    onViewRef: (DetailView?) -> Unit,
) {
    // 在线源条目：先显示上一份线路/选集快照。详情 key 必须同时区分站点和作品 id；
    // 任一不同即视为上一部作品，不能等待网络返回后才替换。
    val activeOnlineDetail = onlineDetail?.takeIf {
        detailSource == DetailSource.Online &&
            it.item.sourceKey == currentDetail.sourceKey &&
            it.item.sourceId == currentDetail.sourceId
    }
    LaunchedEffect(currentDetail.sourceKey, currentDetail.sourceId, detailSource, sourceState) {
        if (detailSource != DetailSource.Online) return@LaunchedEffect
        onlineVm.loadOnlineDetail(currentDetail.sourceKey, currentDetail.sourceId, sourceState)
    }

    val baseDetail = activeOnlineDetail
        ?: buildDetail(
            currentDetail,
            detailSource,
            libraryRepo,
            (libraryState as? LibraryRepository.LibraryState.Ready)?.entries,
        )
    val metadataBinding = libraryRepo.artworkBinding(baseDetail.item.id)
    val metadataCoverOnly = libraryRepo.coverOnly(baseDetail.item.id)
    val metadataArtwork = libraryRepo.automaticArtwork(baseDetail.item.id)
    val onlineOverrideSource = OnlineArtworkOverrides.sourceOf(baseDetail.item)
    val onlineOverrideIdentity = OnlineArtworkOverrides.identityOf(baseDetail.item)
    LaunchedEffect(
        baseDetail.item.id,
        metadataBinding,
        metadataCoverOnly,
        artworkSite,
        metadataArtwork?.identity,
        settings.tmdbApiKey,
        settings.tmdbEnabled,
        settings.tmdbLanguage,
        settings.artworkChannels,
        settings.artworkOrder,
        libraryArtworkTick,
        onlineOverrideSource,
        onlineOverrideIdentity,
    ) {
        if (!baseDetail.item.fromLibrary) {
            val cachedEntry = OnlineMetadataStore.get(baseDetail.item)
            if (onlineOverrideSource != null || onlineOverrideIdentity != null) {
                val identity = onlineOverrideIdentity ?: run {
                    Log.i(
                        "OnlineMetadata",
                        "手动换图无身份，资料保持: ${baseDetail.item.sourceKey}/${baseDetail.item.sourceId}",
                    )
                    return@LaunchedEffect
                }
                val sameCachedWork = cachedEntry?.identity?.let {
                    it.provider == identity.provider &&
                        it.id == identity.id &&
                        it.siteKey == identity.siteKey
                } == true
                if (cachedEntry?.manual == true && sameCachedWork) {
                    Log.d("OnlineMetadata", "手动资料缓存命中: ${identity.provider}/${identity.id}")
                    return@LaunchedEffect
                }
                Log.i("OnlineMetadata", "手动资料开始: ${baseDetail.item.title} -> ${identity.provider}/${identity.id}")
                try {
                    val record = libraryArtworkLoader.loadMetadataByIdentity(
                        baseDetail.item,
                        identity,
                        artworkSite,
                        settingsRepo.current.tmdbApiKey,
                        settingsRepo.current.tmdbEnabled,
                        channels = settingsRepo.current.artworkChannels,
                        order = settingsRepo.current.artworkOrder,
                    )
                    if (record != null) {
                        OnlineMetadataStore.save(
                            baseDetail.item,
                            OnlineMetadataStore.Entry(
                                rating = record.rating,
                                ratingSource = record.ratingSource,
                                overview = record.overview,
                                year = record.identity.year,
                                directors = record.directors,
                                cast = record.cast,
                                identity = record.identity,
                                manual = true,
                            ),
                        )
                        Log.i(
                            "OnlineMetadata",
                            "手动资料已保存: ${identity.provider}/${identity.id} " +
                                "overview=${!record.overview.isNullOrBlank()} cast=${record.cast.size} " +
                                "rating=${record.rating}",
                        )
                        onBumpArtworkTick()
                    } else {
                        Log.i("OnlineMetadata", "手动资料无内容，保留旧值: ${identity.provider}/${identity.id}")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("OnlineMetadata", "手动资料失败: ${identity.provider}/${identity.id}", e)
                }
                return@LaunchedEffect
            }
            if (cachedEntry != null) return@LaunchedEffect
            try {
                val record = libraryArtworkLoader.loadOnlineMetadata(
                    baseDetail.item,
                    settingsRepo.current.tmdbApiKey,
                    settingsRepo.current.tmdbEnabled,
                    settingsRepo.current.tmdbLanguage,
                    channels = settingsRepo.current.artworkChannels,
                    order = settingsRepo.current.artworkOrder,
                )
                if (record != null) {
                    OnlineMetadataStore.save(
                        baseDetail.item,
                        OnlineMetadataStore.Entry(
                            rating = record.rating,
                            ratingSource = record.ratingSource,
                            overview = record.overview,
                            year = record.identity.year,
                            directors = record.directors,
                            cast = record.cast,
                            identity = record.identity,
                            manual = false,
                        ),
                    )
                    Log.i("OnlineMetadata", "自动资料已保存: ${record.identity.provider}/${record.identity.id}")
                    onBumpArtworkTick()
                } else {
                    Log.i("OnlineMetadata", "自动资料无结果: ${baseDetail.item.title}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("OnlineMetadata", "自动资料失败: ${baseDetail.item.title}", e)
            }
            return@LaunchedEffect
        }
        try {
            val record = libraryArtworkLoader.loadMetadata(
                baseDetail.item,
                metadataBinding,
                metadataCoverOnly,
                metadataArtwork,
                libraryRepo.metadata(baseDetail.item.id),
                artworkSite,
                settingsRepo.current.tmdbApiKey,
                settingsRepo.current.tmdbEnabled,
                settingsRepo.current.tmdbLanguage,
                channels = settingsRepo.current.artworkChannels,
                order = settingsRepo.current.artworkOrder,
            )
            if (record != null) libraryRepo.setMetadata(baseDetail.item.id, metadataBinding, record)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            /* Existing valid metadata remains visible when a provider fails. */
        }
    }

    val savedProgress = progressMap[baseDetail.item.id]
    val overrideItem = OnlineMetadataStore.apply(libraryRepo.effectiveArtwork(baseDetail.item))
    val displayDetail = if (savedProgress != null) {
        baseDetail.copy(
            item = overrideItem.copy(
                progress = savedProgress.progress,
                lastEpisode = savedProgress.episodeIndex,
            ),
        )
    } else {
        baseDetail.copy(item = overrideItem)
    }

    val canScrapeBackdrop = !displayDetail.item.fromLibrary && shouldScrapeDetailArtwork(
        displayDetail.item,
        settings.tmdbEnabled,
        settings.tmdbApiKey,
        channelsAvailable = settings.artworkChannels.any { it.enabled },
    )
    val tmdbFirst = settings.artworkOrder.firstOrNull()?.let { it == "TMDB" } ?: true
    val tmdbCanContribute = settings.tmdbEnabled && settings.tmdbApiKey.isNotBlank()
    var detailScraped by remember(
        displayDetail.item.id,
        displayDetail.item.title,
        displayDetail.item.year,
        displayDetail.item.backdrop,
        displayDetail.item.poster,
        settings.tmdbApiKey,
        settings.tmdbEnabled,
        settings.tmdbLanguage,
        settings.artworkOrder,
    ) {
        mutableStateOf(
            if (canScrapeBackdrop && tmdbFirst && tmdbCanContribute && displayDetail.item.backdrop.isNullOrBlank()) {
                TmdbClient.cachedMatch(
                    displayDetail.item.title,
                    displayDetail.item.year,
                    settings.tmdbLanguage,
                )?.backdropUrlW1280
            } else {
                null
            },
        )
    }
    var detailArtworkReady by remember(
        displayDetail.item.id,
        displayDetail.item.poster,
        settings.tmdbApiKey,
        settings.tmdbEnabled,
        settings.tmdbLanguage,
        settings.artworkOrder,
    ) {
        mutableStateOf(
            !canScrapeBackdrop ||
                !displayDetail.item.backdrop.isNullOrBlank() ||
                !displayDetail.item.backdropRes.isNullOrBlank() ||
                (tmdbFirst && tmdbCanContribute && TmdbClient.isCacheLoaded),
        )
    }
    LaunchedEffect(
        displayDetail.item.id,
        displayDetail.item.backdrop,
        displayDetail.item.poster,
        settings.tmdbApiKey,
        settings.tmdbEnabled,
        settings.tmdbLanguage,
        settings.artworkChannels,
        settings.artworkOrder,
    ) {
        val item = displayDetail.item
        val hasWide = !item.backdrop.isNullOrBlank() || !item.backdropRes.isNullOrBlank()
        if (hasWide) {
            detailScraped = null
            detailArtworkReady = true
            return@LaunchedEffect
        }
        if (!canScrapeBackdrop) {
            detailArtworkReady = true
            return@LaunchedEffect
        }
        if (tmdbFirst && tmdbCanContribute) {
            TmdbClient.awaitCache(context)
            detailScraped = TmdbClient.cachedMatch(item.title, item.year, settings.tmdbLanguage)?.backdropUrlW1280
        } else {
            detailScraped = null
        }
        detailArtworkReady = true
        if (!detailScraped.isNullOrBlank()) return@LaunchedEffect
        detailScraped = runCatching {
            ArtworkResolver.resolve(
                tmdbKey = settings.tmdbApiKey,
                tmdbEnabled = settings.tmdbEnabled,
                title = item.title,
                year = item.year,
                language = settings.tmdbLanguage,
                needOverview = false,
                channels = settings.artworkChannels,
                order = settings.artworkOrder,
            ).backdrop
        }.getOrNull()
    }
    LaunchedEffect(displayDetail.item.id, detailScraped, displayDetail.item.backdrop) {
        val backdrop = detailScraped?.takeIf { it.isNotBlank() }
            ?: displayDetail.item.backdrop?.takeIf { it.isNotBlank() }
            ?: return@LaunchedEffect
        runCatching {
            progressRepo.updateBackdropIfEmpty(displayDetail.item.id, backdrop)
        }.onFailure {
            Log.w("ReelixArtwork", "History backdrop update skipped", it)
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            DetailView(
                context = ctx,
                theme = nativeTheme,
                onExitUp = onExitUp,
                onPlay = { route, episode ->
                    // ★ 详情渲染与播放共用同一份 displayDetail，不再各自重建；
                    //   缺失线路时由 playbackTargetFor 补齐，播放目标直接携带点中的 Episode/PlayRoute。
                    val detailForPlayback = if (displayDetail.item.backdrop.isNullOrBlank() && !detailScraped.isNullOrBlank()) {
                        displayDetail.copy(item = displayDetail.item.copy(backdrop = detailScraped))
                    } else {
                        displayDetail
                    }
                    val target = playbackTargetFor(detailForPlayback, route, episode)
                    Log.i(
                        "ReelixPlay",
                        "进播放页: routes=${target.detail.routes.size} rIdx=${target.routeIndex} " +
                            "eps=${route.episodes.size} eIdx=${target.episodeIndex}",
                    )
                    if (target.detail.item.fromLibrary) {
                        scope.launch {
                            runCatching { libraryRepo.setPreferredResource(target.detail.item.id, episode.playId) }
                        }
                    }
                    onPlay(target)
                },
                onOpenItem = onOpenItem,
                onChangeArtwork = onChangeArtwork,
                onDeleteEpisode = { episode ->
                    val entry = (libraryState as? LibraryRepository.LibraryState.Ready)
                        ?.entries?.firstOrNull { candidate ->
                            candidate.episodes.any { it.playId == episode.playId }
                        }
                    if (entry != null) {
                        scope.launch {
                            libraryRepo.removePathsFromSnapshot(setOf(episode.playId))
                            onAdvanceHistoryPastDeleted(entry, episode)
                            libraryRepo.persistSnapshotCache()
                            val result = libraryRepo.deleteFile(episode)
                            val failure = result.exceptionOrNull()
                            if (failure != null) {
                                Log.w(
                                    "ReelixDelete",
                                    "remote delete failed, item will reappear after rescan " +
                                        "source=${episode.sourceKey.ifBlank { entry.item.sourceKey }} " +
                                        "path=${episode.playId}",
                                    failure,
                                )
                                Toast.makeText(
                                    context,
                                    R.string.library_delete_drive_failed,
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                },
            ).also(onViewRef)
        },
        onRelease = { _ -> onViewRef(null) },
        update = { view ->
            view.applyScrapedBackdrop(detailScraped)
            view.setSourceLabel(
                if (displayDetail.item.fromLibrary) {
                    context.getString(R.string.settings_cat_library) + " · " + displayDetail.item.sourceId
                } else {
                    (sourceState as? SourceManager.State.Ready)?.sites?.firstOrNull {
                        it.site.key == displayDetail.item.sourceKey
                    }?.displayName
                        ?: cachedSiteKeys.firstOrNull { it.key == displayDetail.item.sourceKey }?.name
                },
            )
            view.render(
                detail = displayDetail,
                loadingRoutes = detailSource == DetailSource.Online && onlineDetailLoading,
                finished = savedProgress?.finished == true,
                deferBackdrop = !detailArtworkReady,
                progressRecord = savedProgress,
            )
        },
    )
}

internal fun buildDetail(
    item: MediaItem,
    source: DetailSource?,
    repo: LibraryRepository,
    libraryEntries: List<AlistLibraryBuilder.LibraryEntry>? = null,
): MediaDetail {
    return when (source) {
        DetailSource.Online -> {
            MediaDetail(
                item = item,
                routes = emptyList(),
                related = emptyList(),
            )
        }
        DetailSource.Library -> {
            val entries = libraryEntries ?: (repo.state.value as? LibraryRepository.LibraryState.Ready)?.entries
            val entry = AlistLibraryBuilder.find(entries.orEmpty(), item)
            MediaDetail(
                item = entry?.item?.copy(
                    matchedResourcePath = item.matchedResourcePath,
                    matchedResourceName = item.matchedResourceName,
                ) ?: item,
                routes = entry?.let { AlistLibraryBuilder.toPlayRoutes(it, item.sourceId) }.orEmpty(),
                related = entries.orEmpty()
                    .filter { it.item.id != item.id }
                    .take(8)
                    .map { it.item },
            )
        }
        else -> MediaDetail(item = item, routes = emptyList(), related = emptyList())
    }
}
