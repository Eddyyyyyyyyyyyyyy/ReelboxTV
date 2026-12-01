package com.reelix.app.player

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.PlayRoute

fun episodeKey(episode: Episode): String = "${episode.flag}|${episode.playId}|${episode.index}"
fun episodePresentation(episodes: List<Episode>, reversed: Boolean): List<Episode> =
    if (reversed) episodes.asReversed() else episodes
fun episodePosition(episodes: List<Episode>, key: String?, fallback: Int): Int =
    episodes.indexOfFirst { episodeKey(it) == key }.takeIf { it >= 0 }
        ?: fallback.coerceIn(0, episodes.lastIndex.coerceAtLeast(0))

/** Shared only for this process/session; no global sort preference or change to playback order. */
object EpisodeOrderSession {
    private val orders = mutableMapOf<String, Boolean>()
    fun reversed(workId: String): Boolean = orders[workId] == true
    fun set(workId: String, reversed: Boolean) { orders[workId] = reversed }
}

data class EpisodeFocusTarget(
    val episodeKey: String,
    val routeName: String? = null,
    val folderId: String? = null,
)

/**
 * Remembers which episode card opened the player, so BACK can put focus there.
 *
 * 只对"从选集卡进播放器再返回"生效：播放页销毁后详情页会重建，实例字段留不住，
 * 所以按作品 id 记在进程内；`forget` 在焦点真正落回卡片后清理，下次重新进详情页仍回到「继续观看」。
 * 同时记录线路名与片库目录 id，避免播放失败未写历史时跳回上次成功播放的线路/目录。
 */
object EpisodeFocusSession {
    private val lastPlayed = mutableMapOf<String, EpisodeFocusTarget>()

    @Synchronized
    fun remember(workId: String, key: String, routeName: String? = null, folderId: String? = null) {
        lastPlayed[workId] = EpisodeFocusTarget(key, routeName, folderId)
    }

    @Synchronized
    fun forget(workId: String) {
        lastPlayed.remove(workId)
    }

    @Synchronized
    fun last(workId: String): String? = lastPlayed[workId]?.episodeKey

    @Synchronized
    fun lastTarget(workId: String): EpisodeFocusTarget? = lastPlayed[workId]
}

/**
 * 在线详情首次渲染时线路列表往往为空；必须等到线路真正到达且用户尚未手动切换过线路时，
 * 才执行一次初始线路恢复并标记已完成，避免被首次空列表锁死在第 1 条线路。
 */
fun shouldRestoreInitialRoute(
    alreadyRestored: Boolean,
    userSelectedRoute: Boolean,
    routeCount: Int,
): Boolean = !alreadyRestored && !userSelectedRoute && routeCount > 0

/**
 * 详情页重建时的初始线路下标：优先恢复刚点击进播放器的那条线路，
 * 避免点失败未写播放记录时被历史记录拉回上次成功的线路。
 */
fun resolveInitialRouteIndex(
    routes: List<PlayRoute>,
    focusTarget: EpisodeFocusTarget?,
    progressRouteName: String?,
    fromLibrary: Boolean,
): Int {
    if (fromLibrary || routes.isEmpty()) return 0
    if (focusTarget != null) {
        focusTarget.routeName?.takeIf { it.isNotBlank() }?.let { name ->
            val byName = routes.indexOfFirst { it.name == name }
            if (byName >= 0) return byName
        }
        val byEpisode = routes.indexOfFirst { route ->
            route.episodes.any { episodeKey(it) == focusTarget.episodeKey }
        }
        if (byEpisode >= 0) return byEpisode
    }
    if (!progressRouteName.isNullOrBlank()) {
        val byProgress = routes.indexOfFirst { it.name == progressRouteName }
        if (byProgress >= 0) return byProgress
    }
    return 0
}

/**
 * 详情页选集行提交数据时的初始选中下标：
 * 若存在刚点击返回待恢复的选集卡，必须直接定位到该卡，避免先滚到上次成功的选集卡导致焦点落空。
 */
fun resolveInitialEpisodeSelectIndex(
    shown: List<Episode>,
    focusEpisodeKey: String?,
    preferredEpisodeKey: String?,
    currentEpisodeIndex: Int?,
    lastEpisodeIndex: Int?,
): Int {
    if (shown.isEmpty()) return 0
    if (!focusEpisodeKey.isNullOrBlank()) {
        val byFocus = shown.indexOfFirst { episodeKey(it) == focusEpisodeKey }
        if (byFocus >= 0) return byFocus
    }
    if (!preferredEpisodeKey.isNullOrBlank()) {
        val byPreferred = shown.indexOfFirst { episodeKey(it) == preferredEpisodeKey }
        if (byPreferred >= 0) return byPreferred
    }
    val targetIndex = currentEpisodeIndex ?: lastEpisodeIndex
    return shown.indexOfFirst { it.index == targetIndex }.coerceAtLeast(0)
}
