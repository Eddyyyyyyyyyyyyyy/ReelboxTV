package com.reelix.app.data.repo

import android.content.Context
import com.reelix.app.data.db.PlayProgressEntity
import com.reelix.app.data.image.PosterCacheCleaner
import com.reelix.app.data.image.artworkTitleKeys
import com.reelix.app.data.image.collectArtworkReferences
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.source.CategoryContent
import com.reelix.app.data.source.HomeContent
import com.reelix.app.data.source.online.PlayResolutionCache
import com.reelix.app.data.tmdb.TmdbClient
import com.reelix.app.ui.screen.search.OnlineSearchUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 纯逻辑：计算当前仍被引用的海报 URL 集合与作品标题集合。
 * 供 [MediaCacheRepository] 在单条淘汰或后台批量清理时共用，避免两套口径不一致。
 */
internal data class ArtworkRetentionSet(
    val keepUrls: Set<String>,
    val keepTitles: Set<String>,
)

internal fun collectVisibleOnlineItems(
    onlineHome: HomeContent?,
    onlineCategory: CategoryContent?,
    onlineSearch: OnlineSearchUiState,
): List<MediaItem> =
    onlineHome?.let { it.recommendations + it.heroes }.orEmpty() +
        onlineCategory?.items.orEmpty() +
        onlineSearch.hits.flatMap { it.items }

internal fun buildArtworkRetentionSet(
    history: List<PlayProgressEntity>,
    visibleItems: List<MediaItem>,
): ArtworkRetentionSet {
    val keepUrls = collectArtworkReferences(
        history.map { it.posterUrl to it.backdropUrl } +
            visibleItems.map { it.poster to it.backdrop },
    )
    val keepTitles = artworkTitleKeys(
        history.map { it.title } + visibleItems.map { it.title },
    )
    return ArtworkRetentionSet(keepUrls = keepUrls, keepTitles = keepTitles)
}

/**
 * 统一缓存协调仓库（Repository 模式）。
 *
 * 将原本分散在 `MainActivity` 中的图片缓存清理、历史删除联动淘汰、
 * TMDB 缓存清理与播放直链短期缓存管理收敛到统一入口。
 */
class MediaCacheRepository(
    context: Context,
    private val progressRepo: ProgressRepository,
    private val libraryRepo: LibraryRepository,
) {
    private val appContext: Context = context.applicationContext

    /**
     * 删单条历史或批量清空历史后，统一淘汰不再被引用的海报/横图缓存。
     */
    suspend fun evictUnusedHistoryArtwork(
        removed: List<PlayProgressEntity>,
        onlineHome: HomeContent?,
        onlineCategory: CategoryContent?,
        onlineSearch: OnlineSearchUiState,
        forgetTitle: Boolean,
    ) {
        if (removed.isEmpty()) return
        val remaining = progressRepo.snapshotAll()
        val visible = libraryRepo.allItems() +
            collectVisibleOnlineItems(onlineHome, onlineCategory, onlineSearch)
        val retention = buildArtworkRetentionSet(remaining, visible)
        removed.forEach { record ->
            PosterCacheCleaner.evict(
                appContext,
                record.posterUrl,
                record.backdropUrl,
                record.title,
                retention.keepUrls,
                retention.keepTitles,
                forgetTitle = forgetTitle,
            )
        }
    }

    suspend fun evictUnusedHistoryArtwork(
        posterUrl: String?,
        backdropUrl: String?,
        title: String?,
        onlineHome: HomeContent?,
        onlineCategory: CategoryContent?,
        onlineSearch: OnlineSearchUiState,
        forgetTitle: Boolean,
    ) {
        val remaining = progressRepo.snapshotAll()
        val visible = libraryRepo.allItems() +
            collectVisibleOnlineItems(onlineHome, onlineCategory, onlineSearch)
        val retention = buildArtworkRetentionSet(remaining, visible)
        PosterCacheCleaner.evict(
            appContext,
            posterUrl,
            backdropUrl,
            title,
            retention.keepUrls,
            retention.keepTitles,
            forgetTitle = forgetTitle,
        )
    }

    /** App 进入后台时按周期清理 7 天未访问的图片缓存。 */
    suspend fun purgeStaleArtworkIfDue(
        history: List<PlayProgressEntity>,
        libraryEntries: List<com.reelix.app.data.alist.AlistLibraryBuilder.LibraryEntry>,
        onlineHome: HomeContent?,
        onlineCategory: CategoryContent?,
        onlineSearch: OnlineSearchUiState,
    ) {
        val keep = collectArtworkReferences(
            history.map { it.posterUrl to it.backdropUrl } +
                libraryEntries.map { it.item.poster to it.item.backdrop } +
                collectVisibleOnlineItems(onlineHome, onlineCategory, onlineSearch)
                    .map { it.poster to it.backdrop },
        )
        runCatching {
            PosterCacheCleaner.purgeIfDue(appContext, keep)
        }
    }

    /** 设置页「清除图片缓存」。 */
    suspend fun clearAllImages() {
        withContext(Dispatchers.IO) {
            PosterCacheCleaner.clearAll(appContext)
        }
    }

    /** TMDB Key 变更时清理内存匹配缓存。 */
    fun clearTmdbCache() {
        TmdbClient.clearCache()
    }

    /** 清理播放直链短期缓存。 */
    fun clearPlayResolutionCache() {
        PlayResolutionCache.clear()
    }
}
