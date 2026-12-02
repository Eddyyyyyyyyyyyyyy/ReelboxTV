package com.reelix.app.ui.screen.player

import com.reelix.app.data.model.Episode
import com.reelix.app.player.AudioPreference
import com.reelix.app.player.EngineKind
import com.reelix.app.player.SubtitleChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackMemoryTest {

    private val sampleSubtitles = listOf(
        SubtitleChoice("off", "关闭字幕", false),
        SubtitleChoice("exo-text:0:0", "简体中文 · zh", true),
        SubtitleChoice("exo-text:1:0", "English · en", false),
    )

    @Test
    fun `字幕记忆为关闭时应返回 off`() {
        val result = matchSubtitlePreference(
            tracks = sampleSubtitles,
            pref = SubtitlePreference(disabled = true),
        )
        assertEquals("off", result)
    }

    @Test
    fun `字幕记忆优先按名称匹配，名称不一致时按真实字幕序号兜底`() {
        val byLabel = matchSubtitlePreference(
            tracks = sampleSubtitles,
            pref = SubtitlePreference(disabled = false, label = "English · en", trackIndex = 0),
        )
        assertEquals("exo-text:1:0", byLabel)

        val byIndexFallback = matchSubtitlePreference(
            tracks = listOf(
                SubtitleChoice("off", "关闭字幕", false),
                SubtitleChoice("vlc-spu:10", "Track 1", false),
                SubtitleChoice("vlc-spu:11", "Track 2", false),
            ),
            pref = SubtitlePreference(disabled = false, label = "English · en", trackIndex = 1),
        )
        assertEquals("vlc-spu:11", byIndexFallback)
    }

    @Test
    fun `无记忆或没有真实字幕轨时返回 null`() {
        assertNull(matchSubtitlePreference(sampleSubtitles, null))
        assertNull(
            matchSubtitlePreference(
                listOf(SubtitleChoice("off", "关闭字幕", true)),
                SubtitlePreference(disabled = false, label = "简体中文", trackIndex = 0),
            ),
        )
    }

    @Test
    fun `按作品保存的播放记忆序列化往返一致`() {
        val original = WorkPlaybackPrefs(
            aspectMode = AspectMode.CROP,
            speed = 1.5f,
            manualEngine = EngineKind.VLC,
            audioAuto = false,
            audioPref = AudioPreference("vlc:2", "粤语", "yue", 6),
            subtitlePref = SubtitlePreference(disabled = false, label = "简体中文 · zh", trackIndex = 0),
        )
        val encoded = encodeWorkPlaybackPrefs(original)
        val decoded = decodeWorkPlaybackPrefs(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `字幕时间偏移按集区分存储 key`() {
        val ep1 = Episode(index = 1, name = "第1集", playId = "ep-1", flag = "r1")
        val ep2 = Episode(index = 2, name = "第2集", playId = "ep-2", flag = "r1")
        assertNotEquals(
            subtitleDelayStorageKey("work-1", ep1),
            subtitleDelayStorageKey("work-1", ep2),
        )
    }
}
