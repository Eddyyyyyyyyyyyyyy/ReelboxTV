package com.reelix.app.ui.host

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.PlayRoute
import com.reelix.app.player.episodeKey

/** 播放目标：哪一部、哪条线路、哪一集。 */
internal data class PlayingTarget(
    val detail: MediaDetail,
    val routeIndex: Int,
    val episodeIndex: Int,
    /** 用户实际点开的那一集；优先于下标，避免排序/快照不一致时播错。 */
    val episode: Episode? = null,
    /** 用户实际点开的那条线路；同样优先于下标。 */
    val route: PlayRoute? = null,
)

/**
 * 由“详情页正在显示的那份 detail + 用户点中的线路/选集”构造播放目标。
 *
 * 规则：
 * - detail 是唯一权威数据，不再重新 build；缺线路时才补进去；
 * - 线路按名字匹配，选集按 [episodeKey] 匹配；
 * - 下标只作为播放器内部切换用的辅助值，不参与“播哪一集”的判断。
 */
internal fun playbackTargetFor(
    detail: MediaDetail,
    route: PlayRoute,
    episode: Episode,
): PlayingTarget {
    val routeMatch = detail.routes.indexOfFirst { it.name == route.name }
    val playbackDetail = if (routeMatch >= 0) detail
        else detail.copy(routes = listOf(route) + detail.routes)
    val routeIndex = if (routeMatch >= 0) routeMatch else 0
    val routeAt = playbackDetail.routes.getOrNull(routeIndex) ?: route
    val key = episodeKey(episode)
    val episodeIndex = routeAt.episodes
        .indexOfFirst { episodeKey(it) == key }
        .takeIf { it >= 0 }
        ?: routeAt.episodes
            .indexOfFirst { it.playId.isNotBlank() && it.playId == episode.playId }
            .coerceAtLeast(0)
    return PlayingTarget(
        detail = playbackDetail,
        routeIndex = routeIndex,
        episodeIndex = episodeIndex,
        episode = episode,
        route = route,
    )
}
