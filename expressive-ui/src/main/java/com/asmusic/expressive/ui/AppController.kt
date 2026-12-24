package com.asmusic.expressive.ui

import androidx.compose.runtime.Immutable
import com.asmusic.expressive.ui.port.ArtistUi
import com.asmusic.expressive.ui.port.PlaybackProgress
import com.asmusic.expressive.ui.port.PlayerUiState
import com.asmusic.expressive.ui.port.PlaylistUi
import com.asmusic.expressive.ui.port.TrackUi
import com.asmusic.expressive.ui.port.UiPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab(
    val label: String,
) {
    Home("今天"),
    Discover("发现"),
    Library("音乐库"),
    Profile("我的"),
}

sealed interface AppRoute {
    data object Search : AppRoute

    data class PlaylistDetail(
        val playlist: PlaylistUi,
    ) : AppRoute

    data class AlbumDetail(
        val album: PlaylistUi,
    ) : AppRoute

    data class ArtistDetail(
        val artist: ArtistUi,
    ) : AppRoute

    data class LocalPlaylistDetail(
        val playlist: PlaylistUi,
    ) : AppRoute

    data object LikedDetail : AppRoute

    data object Settings : AppRoute

    data object Accounts : AppRoute

    data object Stats : AppRoute

    data object SelfCheck : AppRoute
}

@Immutable
data class AppUiState(
    val tab: AppTab = AppTab.Home,
    val backStack: List<AppRoute> = emptyList(),
    val player: PlayerUiState = PlayerUiState(),
    val progress: PlaybackProgress = PlaybackProgress(),
    val preferences: UiPreferences = UiPreferences(),
    val playerExpanded: Boolean = false,
    val queueExpanded: Boolean = false,
    val refreshToken: Int = 0,
    val message: String? = null,
)

/**
 * Holds cross-screen navigation, the global player state and one-shot feedback. Page data itself is
 * fetched inside each screen from [MusicPorts] so a slow network call never blocks navigation.
 */
class AppController(
    val ports: com.asmusic.expressive.ui.port.MusicPorts,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var messageJob: Job? = null

    init {
        scope.launch {
            ports.player.session.collect { session -> _state.update { it.copy(player = session) } }
        }
        scope.launch {
            ports.player.progress.collect { progress -> _state.update { it.copy(progress = progress) } }
        }
        scope.launch {
            ports.settings.preferences.collect { preferences ->
                _state.update { it.copy(preferences = preferences) }
            }
        }
    }

    private val current: AppUiState get() = _state.value

    // region Navigation
    fun selectTab(tab: AppTab) {
        // Switching the page behind an open player must not dismiss the player; it closes only
        // through the explicit collapse control, system back, or the top swipe-down gesture.
        _state.update {
            it.copy(tab = tab, backStack = emptyList())
        }
    }

    fun push(route: AppRoute) {
        _state.update { it.copy(backStack = it.backStack + route) }
    }

    fun replaceTop(route: AppRoute) {
        _state.update { current ->
            current.copy(backStack = current.backStack.dropLast(1) + route)
        }
    }

    fun back() {
        _state.update { current ->
            when {
                current.queueExpanded -> current.copy(queueExpanded = false)
                current.playerExpanded -> current.copy(playerExpanded = false)
                current.backStack.isNotEmpty() -> current.copy(backStack = current.backStack.dropLast(1))
                else -> current
            }
        }
    }

    fun openPlayer() {
        if (current.player.current != null) {
            _state.update { it.copy(playerExpanded = true, queueExpanded = false) }
        }
    }

    fun closePlayer() {
        _state.update { it.copy(playerExpanded = false, queueExpanded = false) }
    }

    fun setQueueExpanded(expanded: Boolean) {
        _state.update { it.copy(queueExpanded = expanded) }
    }

    fun setPlayerCoverShape(shapeId: String) {
        ports.settings.setPlayerCoverShape(shapeId)
    }

    fun setLyricsImmersive(enabled: Boolean) {
        ports.settings.setLyricsImmersive(enabled)
    }
    // endregion

    // region Playback
    fun play(
        tracks: List<TrackUi>,
        startKey: String,
    ) {
        if (tracks.isEmpty()) return
        ports.player.play(tracks, startKey)
    }

    fun playAll(tracks: List<TrackUi>) {
        val first = tracks.firstOrNull() ?: return
        ports.player.play(tracks, first.key)
        showMessage("开始播放《${first.title}》")
    }

    fun shuffleAll(tracks: List<TrackUi>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        ports.player.play(shuffled, shuffled.first().key)
        showMessage("已随机播放 ${shuffled.size} 首")
    }

    fun playFrom(
        tracks: List<TrackUi>,
        track: TrackUi,
    ) {
        ports.player.play(tracks, track.key)
    }

    fun togglePlay() {
        if (current.player.current != null) ports.player.toggle()
    }

    fun next() {
        if (current.player.current != null) ports.player.next()
    }

    fun previous() {
        if (current.player.current != null) ports.player.previous()
    }

    fun seekToFraction(fraction: Float) {
        val duration = current.progress.durationMs.takeIf { it > 0L } ?: current.player.current?.durationMs ?: return
        ports.player.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun playQueueIndex(index: Int) {
        if (index in current.player.queue.indices) ports.player.playQueueIndex(index)
    }

    fun moveQueueItem(
        from: Int,
        to: Int,
    ) {
        if (from in current.player.queue.indices && to in current.player.queue.indices && from != to) {
            ports.player.moveQueueItem(from, to)
        }
    }

    fun cyclePlayMode() {
        val next = current.player.playMode.next()
        ports.player.setPlayMode(next)
        showMessage(next.label)
    }

    fun toggleLike() {
        val track = current.player.current ?: return
        val like = !current.player.isLiked
        scope.launch {
            val result = runCatching { ports.player.setLiked(track, like) }
            result
                .onSuccess { ok ->
                    if (ok) {
                        showMessage(if (like) "已加入我喜欢的音乐" else "已取消喜欢")
                    } else {
                        showMessage("喜欢操作未完成，请稍后重试")
                    }
                }.onFailure { showMessage("喜欢操作失败：${it.message ?: "未知错误"}") }
        }
    }

    fun setPlaybackQuality(level: String?) {
        ports.player.setPlaybackQuality(level)
        showMessage(if (level == null) "音质已切换为自动" else "音质：$level")
    }
    // endregion

    fun refresh() {
        _state.update { it.copy(refreshToken = it.refreshToken + 1) }
    }

    fun showMessage(text: String) {
        messageJob?.cancel()
        _state.update { it.copy(message = text) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
