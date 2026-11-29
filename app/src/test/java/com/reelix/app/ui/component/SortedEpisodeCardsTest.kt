package com.reelix.app.ui.component

import com.reelix.app.data.model.Episode
import org.junit.Assert.assertEquals
import org.junit.Test

class SortedEpisodeCardsTest {

    private fun episode(index: Int, name: String) =
        Episode(index = index, name = name, flag = "test", playId = "p$index")

    @Test
    fun `sorts by cleaned number instead of raw text`() {
        val episodes = listOf(
            episode(1, "第10集"),
            episode(2, "第2集"),
            episode(3, "第1集"),
        )
        assertEquals(
            listOf("第1集", "第2集", "第10集"),
            sortedEpisodeCards(episodes, reversed = false).map { it.name },
        )
    }

    @Test
    fun `episodes without a number go last`() {
        val episodes = listOf(
            episode(1, "花絮"),
            episode(2, "第2集"),
            episode(3, "第1集"),
        )
        assertEquals(
            listOf("第1集", "第2集", "花絮"),
            sortedEpisodeCards(episodes, reversed = false).map { it.name },
        )
    }

    @Test
    fun `reversed flips the sorted order`() {
        val episodes = listOf(
            episode(1, "第1集"),
            episode(2, "第2集"),
            episode(3, "第3集"),
        )
        assertEquals(
            listOf("第3集", "第2集", "第1集"),
            sortedEpisodeCards(episodes, reversed = true).map { it.name },
        )
    }
}
