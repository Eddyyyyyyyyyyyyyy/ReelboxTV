package com.reelix.app.ui.screen.player

import android.content.Context
import com.reelix.app.data.model.Episode
import com.reelix.app.player.AudioPreference
import com.reelix.app.player.EngineKind
import com.reelix.app.player.SubtitleChoice
import com.reelix.app.player.episodeKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class SubtitlePreference(
    val disabled: Boolean,
    val label: String = "",
    val trackIndex: Int = -1,
)

data class WorkPlaybackPrefs(
    val aspectMode: AspectMode? = null,
    val speed: Float? = null,
    val manualEngine: EngineKind? = null,
    val audioAuto: Boolean? = null,
    val audioPref: AudioPreference? = null,
    val subtitlePref: SubtitlePreference? = null,
)

@Serializable
private data class StoredAudioPref(
    val key: String,
    val label: String,
    val language: String,
    val channels: Int,
)

@Serializable
private data class StoredSubtitlePref(
    val disabled: Boolean,
    val label: String = "",
    val trackIndex: Int = -1,
)

@Serializable
private data class StoredWorkPlaybackPrefs(
    val aspectMode: String? = null,
    val speed: Float? = null,
    val manualEngine: String? = null,
    val audioAuto: Boolean? = null,
    val audioPref: StoredAudioPref? = null,
    val subtitlePref: StoredSubtitlePref? = null,
)

private val memoryJson = Json { ignoreUnknownKeys = true }

internal fun encodeWorkPlaybackPrefs(prefs: WorkPlaybackPrefs): String = memoryJson.encodeToString(
    StoredWorkPlaybackPrefs(
        aspectMode = prefs.aspectMode?.name,
        speed = prefs.speed,
        manualEngine = prefs.manualEngine?.name,
        audioAuto = prefs.audioAuto,
        audioPref = prefs.audioPref?.let { StoredAudioPref(it.key, it.label, it.language, it.channels) },
        subtitlePref = prefs.subtitlePref?.let { StoredSubtitlePref(it.disabled, it.label, it.trackIndex) },
    ),
)

internal fun decodeWorkPlaybackPrefs(raw: String?): WorkPlaybackPrefs {
    if (raw.isNullOrBlank()) return WorkPlaybackPrefs()
    return runCatching {
        val stored = memoryJson.decodeFromString<StoredWorkPlaybackPrefs>(raw)
        WorkPlaybackPrefs(
            aspectMode = stored.aspectMode?.let { name -> AspectMode.entries.firstOrNull { it.name == name } },
            speed = stored.speed?.takeIf { it in 0.25f..4f },
            manualEngine = stored.manualEngine?.let { name -> EngineKind.entries.firstOrNull { it.name == name } },
            audioAuto = stored.audioAuto,
            audioPref = stored.audioPref?.let { AudioPreference(it.key, it.label, it.language, it.channels) },
            subtitlePref = stored.subtitlePref?.let { SubtitlePreference(it.disabled, it.label, it.trackIndex) },
        )
    }.getOrDefault(WorkPlaybackPrefs())
}

/**
 * 匹配已保存的字幕偏好：
 * - 若记忆为关闭字幕，直接返回 `"off"`；
 * - 若记忆了某条字幕轨，先按完整标签匹配，名称不一致时按真实字幕序号兜底。
 */
internal fun matchSubtitlePreference(
    tracks: List<SubtitleChoice>,
    pref: SubtitlePreference?,
): String? {
    if (pref == null) return null
    if (pref.disabled) return "off"
    val realTracks = tracks.filter { !isSubtitleDisabledKey(it.key) }
    if (realTracks.isEmpty()) return null
    if (pref.label.isNotBlank()) {
        realTracks.firstOrNull { it.label.equals(pref.label, ignoreCase = true) }?.let { return it.key }
    }
    return realTracks.getOrNull(pref.trackIndex)?.key
}

internal fun subtitleDelayStorageKey(mediaId: String, episode: Episode): String =
    "delay|$mediaId|${episodeKey(episode)}"

/**
 * 播放器菜单偏好持久化：
 * - 画面模式、倍速、手动指定内核、音轨、字幕轨按作品（mediaId）保存；
 * - 字幕时间偏移按集保存。
 */
object PlaybackMemoryStore {
    private const val PREFS = "reelix_playback_memory"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadWork(context: Context, mediaId: String): WorkPlaybackPrefs =
        decodeWorkPlaybackPrefs(prefs(context).getString("work|$mediaId", null))

    fun updateWork(
        context: Context,
        mediaId: String,
        transform: (WorkPlaybackPrefs) -> WorkPlaybackPrefs,
    ) {
        val current = loadWork(context, mediaId)
        val next = transform(current)
        if (next == current) return
        prefs(context).edit().putString("work|$mediaId", encodeWorkPlaybackPrefs(next)).apply()
    }

    fun loadSubtitleDelay(context: Context, mediaId: String, episode: Episode): Long =
        prefs(context).getLong(subtitleDelayStorageKey(mediaId, episode), 0L)
            .coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)

    fun saveSubtitleDelay(context: Context, mediaId: String, episode: Episode, delayMs: Long) {
        val clamped = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
        val editor = prefs(context).edit()
        val key = subtitleDelayStorageKey(mediaId, episode)
        if (clamped == 0L) editor.remove(key) else editor.putLong(key, clamped)
        editor.apply()
    }
}
