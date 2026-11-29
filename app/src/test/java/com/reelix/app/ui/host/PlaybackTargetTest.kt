package com.reelix.app.ui.host

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.model.PlayRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTargetTest {

    private fun episode(index: Int, number: Int) = Episode(
        index = index,
        name = "第${number}集",
        flag = "src",
        playId = "id$index",
        episodeNumber = number,
    )

    private fun detail(routes: List<PlayRoute>) =
        MediaDetail(item = MediaItem(id = "item", title = "测试"), routes = routes)

    @Test
    fun `clicking a later episode keeps that episode`() {
        val route = PlayRoute("线路A", (1..5).map { episode(it, it) })
        val target = playbackTargetFor(detail(listOf(route)), route, route.episodes[3])

        assertEquals(0, target.routeIndex)
        assertEquals(3, target.episodeIndex)
        assertEquals(route.episodes[3], target.episode)
    }

    @Test
    fun `display order does not affect the selected episode`() {
        val route = PlayRoute("线路A", (1..5).map { episode(it, it) })
        val sorted = route.episodes.sortedByDescending { it.index }
        val clicked = sorted.first { it.index == 2 }

        val target = playbackTargetFor(detail(listOf(route)), route, clicked)

        assertEquals(1, target.episodeIndex)
        assertEquals(clicked, target.episode)
    }

    @Test
    fun `missing route is injected instead of losing the episode`() {
        val route = PlayRoute("线路A", (1..3).map { episode(it, it) })
        val target = playbackTargetFor(detail(emptyList()), route, route.episodes[2])

        assertEquals(1, target.detail.routes.size)
        assertEquals(route.name, target.detail.routes.first().name)
        assertEquals(2, target.episodeIndex)
        assertEquals(route.episodes[2], target.episode)
    }

    @Test
    fun `route matched by name when episode lists differ`() {
        val original = PlayRoute("线路A", (1..3).map { episode(it, it) })
        val displayed = original.copy(episodes = original.episodes.take(2))

        val target = playbackTargetFor(detail(listOf(original)), displayed, displayed.episodes[1])

        assertEquals(0, target.routeIndex)
        assertEquals(1, target.episodeIndex)
    }
}
