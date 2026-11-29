package com.reelix.app.data.repo

import com.reelix.app.data.db.PlayProgressEntity
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.model.MediaKind
import com.reelix.app.data.source.CategoryContent
import com.reelix.app.data.source.HomeContent
import com.reelix.app.ui.screen.search.OnlineSearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCacheRepositoryTest {

    private fun progress(
        id: String,
        title: String,
        poster: String? = null,
        backdrop: String? = null,
    ) = PlayProgressEntity(
        mediaId = id,
        title = title,
        posterUrl = poster,
        backdropUrl = backdrop,
        episodeIndex = 0,
        episodeName = "第1集",
        routeName = "默认",
        positionMs = 10_000,
        durationMs = 100_000,
        updatedAt = 1_000L,
    )

    private fun item(
        id: String,
        title: String,
        poster: String? = null,
        backdrop: String? = null,
    ) = MediaItem(
        id = id,
        title = title,
        kind = MediaKind.MOVIE,
        poster = poster,
        backdrop = backdrop,
    )

    @Test
    fun `collectVisibleOnlineItems 汇总首页推荐与Hero及分类和搜索结果`() {
        val home = HomeContent(
            recommendations = listOf(item("1", "片A", poster = "https://img/a.jpg")),
            heroes = listOf(item("2", "片B", backdrop = "https://img/b.jpg")),
        )
        val category = CategoryContent(
            items = listOf(item("3", "片C", poster = "https://img/c.jpg")),
        )
        val search = OnlineSearchUiState(
            results = listOf(
                com.reelix.app.data.source.jar.OnlineSearch.SiteResult(
                    siteKey = "s1",
                    siteName = "站点1",
                    items = listOf(item("4", "片D", poster = "https://img/d.jpg")),
                ),
            ),
        )

        val visible = collectVisibleOnlineItems(home, category, search)
        assertEquals(listOf("1", "2", "3", "4"), visible.map { it.id })
    }

    @Test
    fun `buildArtworkRetentionSet 同时保留历史和可见列表的海报与标题`() {
        val history = listOf(
            progress("h1", "流浪地球2", poster = "https://img/h1.jpg", backdrop = "https://img/h1_w.jpg"),
        )
        val visible = listOf(
            item("v1", "三体", poster = "https://img/v1.jpg"),
        )

        val retention = buildArtworkRetentionSet(history, visible)
        assertTrue("https://img/h1.jpg" in retention.keepUrls)
        assertTrue("https://img/h1_w.jpg" in retention.keepUrls)
        assertTrue("https://img/v1.jpg" in retention.keepUrls)
        assertTrue(retention.keepTitles.isNotEmpty())
    }
}
