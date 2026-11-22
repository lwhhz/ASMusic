package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.PosterRatio
import com.kyant.backdrop.catalog.appstore.music.PosterBg
import com.kyant.backdrop.catalog.appstore.music.PosterConfig
import com.kyant.backdrop.catalog.appstore.music.KugouKrc
import com.kyant.backdrop.catalog.appstore.music.ArtistInfo
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import com.kyant.backdrop.catalog.appstore.music.AvatarSource
import com.kyant.backdrop.catalog.appstore.music.CacheInfo
import com.kyant.backdrop.catalog.appstore.music.CacheScope
import com.kyant.backdrop.catalog.appstore.music.CommentItem
import com.kyant.backdrop.catalog.appstore.music.DetailTopStyle
import com.kyant.backdrop.catalog.appstore.music.Fixtures
import com.kyant.backdrop.catalog.appstore.music.CollectKind
import com.kyant.backdrop.catalog.appstore.music.CollectOutcome
import com.kyant.backdrop.catalog.appstore.music.CollectRow
import com.kyant.backdrop.catalog.appstore.music.LocalPlaylist
import com.kyant.backdrop.catalog.appstore.music.platformKey
import com.kyant.backdrop.catalog.appstore.music.LyricLine
import com.kyant.backdrop.catalog.appstore.music.MusicBridge
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlatformAlbum
import com.kyant.backdrop.catalog.appstore.music.PlatformArtist
import com.kyant.backdrop.catalog.appstore.music.PlatformAccount
import com.kyant.backdrop.catalog.appstore.music.PlatformLoginChannel
import com.kyant.backdrop.catalog.appstore.music.QrLoginStatus
import com.kyant.backdrop.catalog.appstore.music.MusicServices
import com.kyant.backdrop.catalog.appstore.music.PlayStats
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Playlist
import com.kyant.backdrop.catalog.appstore.music.PlaylistKind
import com.kyant.backdrop.catalog.appstore.music.QrStatus
import com.kyant.backdrop.catalog.appstore.music.ScriptInfo
import com.kyant.backdrop.catalog.appstore.music.SelfCheckItem
import com.kyant.backdrop.catalog.appstore.music.SelfCheckLevel
import com.kyant.backdrop.catalog.appstore.music.SearchResults
import com.kyant.backdrop.catalog.appstore.music.Song
import com.kyant.backdrop.catalog.appstore.music.SongQuality
import com.kyant.backdrop.catalog.appstore.music.SongStorageInfo
import com.kyant.backdrop.catalog.appstore.music.snapUiScale
import com.kyant.backdrop.catalog.appstore.music.SongSocial
import com.kyant.backdrop.catalog.appstore.music.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** Android implementation: Netease API + ExoPlayer + Rhino scripts + SharedPreferences. */
class MusicBridgeImpl(
    private val appContext: Context,
    private val config: AppConfig,
    private val proxy: NeteaseApi,
    private val direct: NeteaseDirect,
    private val cache: MusicCache,
    private val player: MusicPlayer,
    private val openPicker: () -> Unit
) : MusicBridge {

    /** 版本号来自构建产物，避免设置页硬编码字符串与实际版本不一致。 */
    override val appVersion: String get() = BuildConfig.VERSION_NAME

    /** Direct mode talks to music.163.com from the phone itself; proxy mode needs a PC service. */
    private val api: MusicApi
        get() = if (config.directMode) direct else proxy

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val st get() = MusicServices.state
    private val sharedMusic = SharedMusic(appContext)
    private val queuedDownloads = mutableSetOf<String>()
    private val downloadMutex = kotlinx.coroutines.sync.Mutex()
    private var localSongs = emptyMap<Long, Song>()

    override fun hasLocalMusicPermission(): Boolean = sharedMusic.canScan()

    override fun requestLocalMusicPermission(onResult: (Boolean) -> Unit) {
        if (sharedMusic.canScan()) onResult(true)
        else MainActivity.instance?.requestMediaPermission(sharedMusic.readPermission(), onResult) ?: onResult(false)
    }

    override suspend fun scanLocalMusic(): List<Song> {
        val songs = sharedMusic.scan()
        withContext(Dispatchers.Main.immediate) {
            localSongs = songs.associateBy { it.id }
            st.downloadedSongKeys = withContext(Dispatchers.IO) { sharedMusic.downloadedKeys() }
        }
        return songs
    }

    override suspend fun scanDownloadedMusic(): List<Song> = withContext(Dispatchers.Main.immediate) {
        val keysBeforeScan = st.downloadedSongKeys
        val library = sharedMusic.scanDownloads()
        val finishedWhileScanning = st.downloadedSongKeys - keysBeforeScan
        st.downloadedSongKeys = library.sourceKeys + finishedWhileScanning
        localSongs = localSongs + library.songs.associateBy { it.id }
        library.songs
    }

    override fun downloadSongs(songs: List<Song>) {
        val batch = songs.filter { it.platform != MusicPlatform.Local }.distinctBy { it.platformKey }
        if (batch.isEmpty()) {
            showToast("所选歌曲已在本机")
            return
        }
        val permission = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (android.os.Build.VERSION.SDK_INT <= 28 && appContext.checkCallingOrSelfPermission(permission) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            MainActivity.instance?.requestMediaPermission(permission) { granted ->
                if (granted) downloadSongs(batch) else showToast("请允许存储权限后再下载")
            } ?: showToast("请在应用内开启存储权限后再下载")
            return
        }
        val added = batch.filter { queuedDownloads.add(it.platformKey) }
        if (added.isEmpty()) {
            showToast("所选歌曲已在下载队列中")
            return
        }
        showToast("已排队下载 "+added.size+" 首")
        scope.launch {
            var saved = 0
            var skipped = 0
            try {
                downloadMutex.lock()
                try {
                    for (song in added) {
                        try {
                            if (withContext(Dispatchers.IO) { sharedMusic.uriFor(song) } != null) {
                                skipped++
                            } else {
                                val url = resolveUrl(song, updatePlaybackQuality = false) ?: continue
                                sharedMusic.download(song, url)
                                saved++
                            }
                            st.downloadedSongKeys = st.downloadedSongKeys + song.platformKey
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            android.util.Log.w("ASMusicDownload", "Download failed: "+error.javaClass.simpleName)
                        }
                    }
                } finally {
                    downloadMutex.unlock()
                }
                val failed = added.size - saved - skipped
                showToast("已下载 "+saved+" 首，已存在 "+skipped+" 首，失败 "+failed+" 首" +
                    if (failed > 0) "。请检查音源、网络和存储空间" else "")
            } finally {
                added.forEach { queuedDownloads.remove(it.platformKey) }
            }
        }
    }

    private suspend fun localPlaybackUri(song: Song): String? = withContext(Dispatchers.IO) {
        if (song.platform != MusicPlatform.Local || sharedMusic.canPlayLocal(song.sourceId)) {
            sharedMusic.uriFor(song)
        } else null
    }
    private val probeHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val scriptHttp = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Up-next list, filled by [playFrom] so the capsule's prev/next buttons work. */
    private var queue: List<Song> = emptyList()
    /** 心动模式预取的推荐曲，避免每切一首就发一次网络请求。 */
    private val heartPool = ArrayDeque<Song>()
    /** 心动模式进入前的队列快照，用于退出时恢复。 */
    private var heartSavedQueue: List<Song>? = null
    private var heartSavedIndex = 0
    /** 心动流的前瞻窗口（老歌 / 推荐交替）。 */
    private val heartStream = ArrayDeque<Song>()
    /** 最近播放过的歌曲，用于去重。 */
    private val recentPlayed = ArrayDeque<Long>()
    private var queueIndex = 0
    private var playToken = 0
    /** Seek requested before the new stream finished resolving. */
    private var pendingSeekMs: Long? = null
    /** Per-session quality map; /song/detail is not re-requested for every play. */
    private val qualityCache = HashMap<Long, List<SongQuality>>()
    private data class ScriptCandidate(
        val url: String,
        val latencyMs: Long,
        val qualityLevel: String,
        val sourceId: String
    )
    /** Stable random pick for the “随机个人歌单” Today card (one per session). */
    private var randomCustomCard: Playlist? = null
    /** Resolved LX script URLs, valid for a short window to avoid re-running the script. */
    private val scriptUrlCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    init {
        // Called by MusicPlayer.toggle() after a network/IO error. Re-resolve the
        // current song and resume from where playback was interrupted.
        player.resumeRetry = {
            val song = st.currentSong
            if (song != null) {
                val quality = targetQualityLevel()
                scriptUrlCache.remove("${song.id}:$quality")
                val position = st.positionMs
                scope.launch {
                    val tResolve = System.currentTimeMillis()
            val url = withContext(Dispatchers.IO) { resolveUrl(song) }
            timingLog("resolve song=${song.id} ${System.currentTimeMillis() - tResolve}ms url=${if (url.isNullOrBlank()) "null" else "ok"}")
                    if (url.isNullOrBlank()) {
                        showToast("重试失败：请检查网络或音源")
                    } else {
                        player.playUrl(song, url, quality)
                        player.seek(position)
                        st.positionMs = position
                    }
                }
            }
        }
    }

    // ---- 平台索引（M1/T15） ----
    @Volatile private var lastIndexSaveAt = 0L

    /** 从 SharedPreferences 恢复合成 id 索引；坏数据直接忽略，不影响启动。 */
    private fun loadPlatformIndex() {
        val raw = config.platformIndex
        if (raw.isBlank() || raw == "[]") return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val platform = MusicPlatform.fromId(item.optString("p")) ?: continue
                val id = item.optLong("id", 0L)
                if (id == 0L) continue
                st.rememberPlatform(id, platform, item.optString("s"))
            }
        }
    }

    /** 导出索引（最多 500 条，最新的在后）以便重启后识别非网易云歌曲。 */
    private fun encodePlatformIndex(): String {
        val ids = st.platformIndex.keys.toList()
        val arr = JSONArray()
        for (i in (ids.size - 500).coerceAtLeast(0) until ids.size) {
            val id = ids[i]
            val ref = st.platformIndex[id] ?: continue
            arr.put(JSONObject().put("id", id).put("p", ref.platform.id).put("s", ref.sourceId))
        }
        return arr.toString()
    }

    /** 索引写入很频繁（搜索一次几十首），限流到 30 秒一次。 */
    private fun persistPlatformIndexIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastIndexSaveAt < 30_000L) return
        lastIndexSaveAt = now
        runCatching { config.platformIndex = encodePlatformIndex() }
    }

    override fun rememberSong(song: Song) {
        st.rememberPlatform(song.id, song.platform, song.sourceId.ifBlank { song.id.toString() })
        if (song.platform != MusicPlatform.Netease) persistPlatformIndexIfDue()
    }

    /** true = 该 id 属于非网易云平台，不能拿去请求网易云接口（否则会拿到别人的歌词/评论）。 */
    // ---- 搜索历史 / 参与平台持久化（M4/T10、T11） ----
    override fun addSearchHistory(query: String) {
        super.addSearchHistory(query)
        runCatching { config.searchHistory = st.searchHistory }
    }

    override fun removeSearchHistory(query: String) {
        super.removeSearchHistory(query)
        runCatching { config.searchHistory = st.searchHistory }
    }

    override fun clearSearchHistory() {
        super.clearSearchHistory()
        runCatching { config.searchHistory = emptyList<String>() }
    }

    override fun setAvatarSource(source: AvatarSource) {
        super.setAvatarSource(source)
        runCatching { config.avatarSource = source.encode() }
    }

    override suspend fun localImage(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
    }

    override fun setPlatformSearchEnabled(platform: MusicPlatform, enabled: Boolean) {
        super.setPlatformSearchEnabled(platform, enabled)
        runCatching { config.searchPlatforms = st.searchPlatformIds.joinToString(",") }
    }

    /** 启动时恢复搜索历史与参与平台；坏数据忽略。 */
    private fun loadSearchPrefs() {
        st.searchHistory = config.searchHistory
        val raw = config.searchPlatforms
        if (!raw.isNullOrBlank()) {
            st.searchPlatformIds = raw.split(",").filter { it.isNotBlank() }.toSet()
            st.searchPlatformsConfigured = true
        }
    }

    private fun isForeignSong(id: Long): Boolean =
        (st.platformIndex[id]?.platform ?: return false) != MusicPlatform.Netease

    fun initState() {
        scope.launch {
            val keys = withContext(Dispatchers.IO) { sharedMusic.downloadedKeys() }
            st.downloadedSongKeys = st.downloadedSongKeys + keys
        }
        st.serverUrl = config.serverUrl
        st.directMode = config.directMode
        st.loggedIn = !config.cookie.isNullOrBlank()
        // 恢复上次退出前的歌曲与进度：底栏播放器常驻显示，但不自动播放。
        runCatching {
            if (st.currentSong == null) {
                val raw = config.lastSongJson
                if (raw.isNotBlank()) {
                    val saved = songFromJson(JSONObject(raw))
                    st.currentSong = saved
                    st.durationMs = saved.durationMs
                    // 上次停在末尾（播完）就从 0 开始，别一进来就"结尾暂停"。
                    val savedPos = config.lastSongPosMs
                    st.positionMs = if (saved.durationMs > 0 && savedPos >= saved.durationMs - 3_000L) {
                        0L
                    } else {
                        savedPos.coerceIn(0L, saved.durationMs)
                    }
                    st.playing = false
                    queue = listOf(saved)
                    queueIndex = 0
                    st.playQueue = queue
                    st.queueIndex = 0
                }
            }
        }
        // 每 5 秒把当前歌曲与位置写盘，被杀掉也能接上。
        scope.launch {
            while (true) {
                delay(5_000)
                val song = st.currentSong ?: continue
                runCatching {
                    config.lastSongJson = songToJson(song).toString()
                    // 播完停在末尾时不要把 duration 记成"上次进度"，否则下次恢复一进来就是结尾。
                    val d = st.durationMs
                    config.lastSongPosMs =
                        if (d > 0 && st.positionMs >= d - 1_000L) 0L else st.positionMs
                }
            }
        }
        // 预热内置 Node 服务：解压 music-api.zip 并拉起 LX/QQ/酷狗 三个本地服务，
        // 这样首次点「QQ/酷狗 登录」或首次播放时不用再等解压。
        scope.launch(Dispatchers.IO) { runCatching { ensureLocalPlaylists() } }
        scope.launch(Dispatchers.IO) {
            runCatching { NodeRuntime.ensure(appContext) }
            runCatching { ensureMusicApiReady(MusicPlatform.QQMusic) }
        }
        loadPlatformIndex()
        loadAccounts()
        loadSearchPrefs()
        st.qqLyricEnabled = config.qqLyricEnabled
        st.avatarSource = AvatarSource.decode(config.avatarSource)
        st.todayKinds = config.todayKinds
            .filter { it != PlaylistKind.NewRelease }
            .ifEmpty { Fixtures.defaultTodayKinds }
        st.capsuleOnLeft = config.capsuleOnLeft
        st.capsuleCorner = config.capsuleCorner
        st.detailTopStyle = runCatching {
            DetailTopStyle.valueOf(config.detailTopStyle)
        }.getOrDefault(DetailTopStyle.Solid)
        st.audioCacheLimitMb = config.audioCacheLimitMb
        st.playMode = runCatching { PlayMode.valueOf(config.playMode) }.getOrDefault(PlayMode.LoopAll)
        st.weekGoalMinutes = config.weekGoalMinutes
        st.wifiQuality = config.wifiQuality
        st.mobileQuality = config.mobileQuality
        st.wordByWord = config.wordByWord
        st.showTranslation = config.showTranslation
        st.lyricGlow = config.lyricGlow
        st.amllFontSize = config.amllFontSize
        st.amllFontWeight = config.amllFontWeight
        st.amllFontFamily = config.amllFontFamily
        st.amllMaskProfanity = config.amllMaskProfanity
        st.amllTtmlEnabled = config.amllTtmlEnabled
        st.amllTtmlSource = config.amllTtmlSource
        st.amllFontFile = config.amllFontFile
        st.amllResumeDelay = config.amllResumeDelay
        st.amllStaticBg = config.amllStaticBg
        st.posterConfig = PosterConfig(
            bg = PosterBg.entries.getOrElse(config.posterBg) { PosterBg.Blur },
            blurLevel = config.posterBlur.coerceIn(1, 3),
            ratio = PosterRatio.entries.getOrElse(config.posterRatio) { PosterRatio.Story9x16 },
            lyricLines = config.posterLines.coerceIn(1, 4),
            fontScale = config.posterFont,
            showTranslation = config.posterTrans,
            showInfoCard = config.posterInfo,
            showAvatar = config.posterAvatar,
            showAlbum = config.posterAlbum,
            watermark = config.posterWatermark
        )
        st.heartMode = config.heartMode
        st.kugouKrcEnabled = config.kugouKrcEnabled
        st.lyricSynthWords = config.lyricSynthWords
        st.lyricKeepSung = config.lyricKeepSung
        st.keepAmllWarm = config.keepAmllWarm
        st.prefetchNext = config.prefetchNext
        st.waitForCache = config.waitForCache
        st.lyricSpring = config.lyricSpring
        st.lyricFlow = config.lyricFlow
        st.lyricFont = config.lyricFont
        st.translationFont = config.translationFont
        st.backgroundAllowed = BatteryAssist.isFullyAllowed(appContext)
        st.hazeHeightDp = config.hazeHeightDp
        st.hazeOpaqueDp = config.hazeOpaqueDp
        st.hazeBlurDp = config.hazeBlurDp
        st.hazeScrim = config.hazeScrim
        st.uiScale = config.uiScale
        st.detailHideTabs = config.detailHideTabs
        st.fluidBlurDp = config.fluidBlurDp
        st.fluidWarp = config.fluidWarp
        st.fluidSpeed = config.fluidSpeed
        st.fluidDark = config.fluidDark
        refreshScripts()
        scope.launch {
            st.recentSongs = withContext(Dispatchers.IO) { cache.recentSongs(20) }
            st.cacheInfo = withContext(Dispatchers.IO) {
                cache.info().copy(audioBytes = player.audioCacheBytes())
            }
            // Recover a QR authorization that the UI poller missed.
            if (!st.loggedIn) redeemQr()
            if (st.loggedIn) {
                // Cache first so the avatar appears instantly, then refresh it.
                val cached = runCatching { profile() }.getOrNull()
                st.nickname = cached?.nickname ?: "网易云用户"
                st.avatarUrl = cached?.avatarUrl
                launch {
                    runCatching { api.profile() }.getOrNull()?.let { rememberProfile(it) }
                }
            }
        }
    }

    // ---- catalogue (cache first, then real API, then local fallback) ----

    // ---- 本地歌单（P3） ----
    private val localPlaylistLock = Any()
    @Volatile private var localPlaylistsLoaded = false
    private val localPlaylistsKey = "local_playlists_v1"

    private suspend fun ensureLocalPlaylists(): List<LocalPlaylist> {
        if (localPlaylistsLoaded) return st.localPlaylists
        val json = runCatching { cache.read(localPlaylistsKey) }.getOrNull()
        val list = json?.let { parseLocalPlaylists(it) }.orEmpty()
        st.localPlaylists = list
        localPlaylistsLoaded = true
        return list
    }

    private fun parseLocalPlaylists(j: JSONObject): List<LocalPlaylist> {
        val arr = j.optJSONArray("v") ?: return emptyList()
        val out = ArrayList<LocalPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out += LocalPlaylist(
                id = id,
                name = o.optString("name").ifBlank { "未命名歌单" },
                coverUrl = o.optString("cover").takeIf { it.isNotBlank() },
                createdAt = o.optLong("createdAt", 0L),
                order = o.optInt("order", 0),
                songs = songsFromJson(o.optJSONObject("songs"))
            )
        }
        return out.sortedBy { it.order }
    }

    private fun localPlaylistsToJson(list: List<LocalPlaylist>): JSONObject = JSONObject().put(
        "v",
        JSONArray().apply {
            list.forEach { p ->
                put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("cover", p.coverUrl ?: "")
                        .put("createdAt", p.createdAt)
                        .put("order", p.order)
                        .put("songs", songsToJson(p.songs))
                )
            }
        }
    )

    private suspend fun persistLocalPlaylists(list: List<LocalPlaylist>) {
        st.localPlaylists = list
        runCatching { cache.write(localPlaylistsKey, localPlaylistsToJson(list)) }
    }

    override suspend fun localPlaylists(): List<LocalPlaylist> = ensureLocalPlaylists()

    override suspend fun createLocalPlaylist(name: String): LocalPlaylist? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext null
        val list = ensureLocalPlaylists()
        val created = LocalPlaylist(
            id = "local-" + System.currentTimeMillis().toString(36),
            name = clean,
            createdAt = System.currentTimeMillis(),
            order = (list.maxOfOrNull { it.order } ?: -1) + 1
        )
        persistLocalPlaylists(list + created)
        created
    }

    override suspend fun renameLocalPlaylist(id: String, name: String): Boolean = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext false
        val list = ensureLocalPlaylists()
        if (list.none { it.id == id }) return@withContext false
        persistLocalPlaylists(list.map { if (it.id == id) it.copy(name = clean) else it })
        true
    }

    override suspend fun deleteLocalPlaylist(id: String): Boolean = withContext(Dispatchers.IO) {
        val list = ensureLocalPlaylists()
        if (list.none { it.id == id }) return@withContext false
        persistLocalPlaylists(
            list.filterNot { it.id == id }.mapIndexed { i, p -> p.copy(order = i) }
        )
        true
    }

    override suspend fun addSongsToLocalPlaylist(id: String, songs: List<Song>): Boolean = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext false
        val list = ensureLocalPlaylists()
        val target = list.firstOrNull { it.id == id } ?: return@withContext false
        val seen = target.songs.map { it.platformKey }.toMutableSet()
        val merged = target.songs.toMutableList()
        songs.forEach { song ->
            if (seen.add(song.platformKey)) merged += song.copy(variants = emptyList())
        }
        persistLocalPlaylists(
            list.map { p ->
                if (p.id == id) p.copy(songs = merged, coverUrl = p.coverUrl ?: merged.firstOrNull()?.coverUrl)
                else p
            }
        )
        true
    }

    override suspend fun removeSongsFromLocalPlaylist(id: String, songKeys: Set<String>): Boolean = withContext(Dispatchers.IO) {
        val list = ensureLocalPlaylists()
        val target = list.firstOrNull { it.id == id } ?: return@withContext false
        val remaining = target.songs.filterNot { it.platformKey in songKeys }
        persistLocalPlaylists(list.map {
            if (it.id == id) it.copy(songs = remaining, coverUrl = remaining.firstOrNull()?.coverUrl) else it
        })
        true
    }

    override suspend fun reorderLocalPlaylist(id: String, orderedSongKeys: List<String>): Boolean = withContext(Dispatchers.IO) {
        val list = ensureLocalPlaylists()
        val target = list.firstOrNull { it.id == id } ?: return@withContext false
        val byKey = target.songs.associateBy { it.platformKey }
        val wanted = orderedSongKeys.toSet()
        val ordered = orderedSongKeys.mapNotNull { byKey[it] } + target.songs.filterNot { it.platformKey in wanted }
        persistLocalPlaylists(list.map { if (it.id == id) it.copy(songs = ordered, coverUrl = ordered.firstOrNull()?.coverUrl) else it })
        true
    }

    override suspend fun reorderLocalPlaylists(orderedIds: List<String>): Boolean = withContext(Dispatchers.IO) {
        val list = ensureLocalPlaylists()
        val byId = list.associateBy { it.id }
        val wanted = orderedIds.toSet()
        val ordered = orderedIds.mapNotNull { byId[it] } + list.filterNot { it.id in wanted }
        persistLocalPlaylists(ordered.mapIndexed { i, p -> p.copy(order = i) })
        true
    }

    override fun localPlaylistContains(id: String, song: Song): Boolean =
        st.localPlaylists.firstOrNull { it.id == id }?.songs?.any { it.platformKey == song.platformKey } == true

    // ---- 收藏抽屉（P1） ----
    private val neteasePlaylistMembers = HashMap<Long, Pair<Long, Set<Long>>>()
    private val neteasePlaylistMembersTtl = 5 * 60_000L

    private suspend fun neteasePlaylistMemberIds(playlistId: Long): Set<Long> {
        val now = System.currentTimeMillis()
        neteasePlaylistMembers[playlistId]?.let { (at, ids) ->
            if (now - at < neteasePlaylistMembersTtl) return ids
        }
        val songs = runCatching { playlistSongs(playlistId) }.getOrNull().orEmpty()
        val ids = songs.map { it.id }.toSet()
        neteasePlaylistMembers[playlistId] = now to ids
        return ids
    }

    override suspend fun collectTargets(song: Song): List<CollectRow> = withContext(Dispatchers.IO) {
        val rows = ArrayList<CollectRow>()
        if (song.platform != MusicPlatform.Local) {
            val liked = st.likedIds.contains(song.id)
            rows += CollectRow(
                kind = CollectKind.Liked,
                id = song.id,
                name = "我喜欢的音乐",
                contains = liked,
                enabled = song.platform == MusicPlatform.Netease,
                note = if (song.platform != MusicPlatform.Netease) "该平台不支持喜欢" else ""
            )
            val playlists = runCatching { personalPlaylists() }.getOrNull().orEmpty()
            val members = coroutineScope {
                playlists.map { p -> async { p.id to neteasePlaylistMemberIds(p.id) } }.awaitAll()
            }.toMap()
            playlists.forEach { p ->
                val contains = members[p.id]?.contains(song.id) == true
                rows += CollectRow(
                    kind = CollectKind.Netease,
                    id = p.id,
                    name = p.name,
                    coverUrl = p.coverUrl,
                    contains = contains,
                    enabled = false,
                    note = if (contains) "已在歌单中" else "暂不支持写入"
                )
            }
        }
        ensureLocalPlaylists().forEach { lp ->
            val contains = lp.songs.any { it.platformKey == song.platformKey }
            rows += CollectRow(
                kind = CollectKind.Local,
                localId = lp.id,
                name = lp.name,
                coverUrl = lp.coverUrl,
                contains = contains,
                enabled = true,
                note = ""
            )
        }
        rows
    }

    override suspend fun collectTo(song: Song, row: CollectRow, add: Boolean): CollectOutcome = withContext(Dispatchers.IO) {
        when (row.kind) {
            CollectKind.Liked -> {
                if (song.platform != MusicPlatform.Netease) return@withContext CollectOutcome.Unsupported
                if (st.likedIds.contains(song.id) == add) return@withContext CollectOutcome.AlreadyThere
                if (likeSong(song.id, add)) CollectOutcome.Added else CollectOutcome.Failed
            }
            CollectKind.Netease -> CollectOutcome.Unsupported
            CollectKind.Local -> {
                val ok = if (add) addSongsToLocalPlaylist(row.localId, listOf(song))
                else removeSongsFromLocalPlaylist(row.localId, setOf(song.platformKey))
                if (ok) CollectOutcome.Added else CollectOutcome.Failed
            }
        }
    }

    // ---- 平台专辑 / 歌手（M8/T18） ----
    override suspend fun albumDetail(platform: MusicPlatform, sourceId: String): PlatformAlbum? =
        withContext(Dispatchers.IO) { PlatformMedia.album(platform, sourceId) }

    override suspend fun artistDetail(platform: MusicPlatform, sourceId: String): PlatformArtist? =
        withContext(Dispatchers.IO) { PlatformMedia.artist(platform, sourceId) }

    // ---- 平台歌词 / 评论（M7/T17） ----
    override suspend fun lyricFor(song: Song): List<LyricLine>? = when (song.platform) {
        MusicPlatform.Netease -> lyric(song.sourceId.toLongOrNull() ?: song.id)
        MusicPlatform.QQMusic -> if (st.qqLyricEnabled) PlatformExtras.qqLyrics(song.sourceId) else emptyList()
        MusicPlatform.Kugou -> withContext(Dispatchers.IO) {
            com.kyant.backdrop.catalog.appstore.music.KugouKrc.lyrics(
                appContext, song.name, song.artist, song.durationMs, emptyList(), song.sourceId
            )
        }
        // 本地歌曲暂无歌词文件解析（P5 实现）。
        MusicPlatform.Local -> emptyList()
    }

    override suspend fun commentsFor(song: Song): List<CommentItem> = when (song.platform) {
        MusicPlatform.Netease -> comments(song.sourceId.toLongOrNull() ?: song.id)
        MusicPlatform.Kugou -> PlatformExtras.kugouComments(song.platformExtra)
        // QQ 评论接口上游已失效（Don't have id or rootcommentid），暂不支持。
        MusicPlatform.QQMusic -> emptyList()
        MusicPlatform.Local -> emptyList()
    }

    // ---- 聚合搜索（M3/T8） ----
    override suspend fun searchMulti(query: String, platforms: List<MusicPlatform>): SearchResults {
        val q = query.trim()
        if (q.isBlank()) return SearchResults()
        val targets = (if (platforms.isEmpty()) effectiveSearchPlatforms().ifEmpty { listOf(MusicPlatform.Netease) } else platforms)
            .distinct()
            .sortedBy { it.ordinal }
        // 只有一个平台时合并没有意义，直接走原路径（保留它的缓存与降级行为）。
        if (targets.size == 1 && targets.first() == MusicPlatform.Netease) return search(q)
        // v6：旧条目没有 variants/tags，会让详情页只剩一个平台胶囊，必须换 key。
        // v7：上一版结果缺少 platformExtra（酷狗评论要用 MixSongID），换 key 强制重取。
        // v8：上一版酷狗封面是未替换 {size} 的模板 URL，换 key 强制重取。
        // v9：上一版结果没有平台的专辑/歌手标识（T18），换 key 强制重取。
        // v10：结果开始带平台专辑/艺人分组（T18f），换 key 强制重取。
        val cacheKey = "search10:" + targets.joinToString("+") { it.id } + ":" + q.lowercase()
        cache.read(cacheKey, TTL_DAY)?.let { cached ->
            val value = searchFromJson(cached)
            if (!value.isEmpty) {
                rememberSongs(value.songs)
                return value
            }
        }
        val started = System.currentTimeMillis()
        val parts = coroutineScope {
            targets.map { platform ->
                async {
                    val result = withTimeoutOrNull(3_500L) {
                        runCatching { searchOne(platform, q) }.getOrDefault(SearchResults())
                    } ?: SearchResults()
                    platform to result
                }
            }.awaitAll()
        }
        val merged = mergeSearch(parts)
        if (!merged.isEmpty) {
            rememberSongs(merged.songs)
            runCatching { cache.write(cacheKey, searchToJson(merged)) }
        }
        timingLog("multi-search " + targets.joinToString("+") { it.id } + " " +
            (System.currentTimeMillis() - started) + "ms songs=" + merged.songs.size)
        return if (merged.isEmpty) search(q) else merged
    }

    private suspend fun searchOne(platform: MusicPlatform, q: String): SearchResults = when (platform) {
        MusicPlatform.Netease -> search(q)
        MusicPlatform.QQMusic -> SearchResults(songs = NodeSearch.qq(q))
        MusicPlatform.Kugou -> SearchResults(songs = NodeSearch.kugou(q))
        MusicPlatform.Local -> SearchResults()
    }

    /** 严格去重（S1）：同名 + 同歌手 + 时长差 ≤3s 视为同一首，合并来源 tag。 */
    private fun mergeSearch(parts: List<Pair<MusicPlatform, SearchResults>>): SearchResults {
        val songs = ArrayList<Song>()
        var artists: List<com.kyant.backdrop.catalog.appstore.music.ArtistBrief> = emptyList()
        var albums: List<com.kyant.backdrop.catalog.appstore.music.AlbumBrief> = emptyList()
        parts.forEach { (platform, result) ->
            if (artists.isEmpty()) artists = result.artists
            if (albums.isEmpty()) albums = result.albums
            result.songs.forEach { song ->
                val nameKey = normalized(song.name) + "|" + normalized(song.artist)
                val hit = songs.indexOfFirst { existing ->
                    normalized(existing.name) + "|" + normalized(existing.artist) == nameKey &&
                        kotlin.math.abs(existing.durationMs - song.durationMs) <= 3_000L
                }
                if (hit >= 0) {
                    val base = songs[hit]
                    val plain = song.copy(variants = emptyList())
                    songs[hit] = base.copy(
                        tags = (base.tags + base.platform + platform).distinct(),
                        variants = (base.variants + plain).distinctBy { it.platform }
                    )
                } else {
                    val plain = song.copy(variants = emptyList())
                    songs += plain.copy(tags = listOf(platform), variants = listOf(plain))
                }
            }
        }
        // 平台专辑/艺人（T18f）：QQ/酷狗 没有独立的搜索分组接口，直接从命中歌曲里反推。
        val derivedArtists = deriveArtists(songs)
        val derivedAlbums = deriveAlbums(songs)
        return SearchResults(
            songs = songs.take(60),
            artists = (artists + derivedArtists).distinctBy { it.platform.id + ":" + it.sourceId + ":" + it.id },
            albums = (albums + derivedAlbums).distinctBy { it.platform.id + ":" + it.sourceId + ":" + it.id }
        )
    }

    /** 从结果歌曲反推平台专辑（去重后作为搜索页「专辑」分组的数据源）。 */
    private fun deriveAlbums(songs: List<Song>): List<com.kyant.backdrop.catalog.appstore.music.AlbumBrief> =
        songs.filter {
            it.platform != MusicPlatform.Netease && it.albumSourceId.isNotBlank() && it.album.isNotBlank()
        }.distinctBy { it.platform.id + ":" + it.albumSourceId }.map {
            com.kyant.backdrop.catalog.appstore.music.AlbumBrief(
                id = it.id,
                name = it.album,
                artist = it.artist,
                coverUrl = it.coverUrl,
                platform = it.platform,
                sourceId = it.albumSourceId
            )
        }

    /** 从结果歌曲反推平台艺人；QQ 头像可直接由 singer.mid 拼出。 */
    private fun deriveArtists(songs: List<Song>): List<com.kyant.backdrop.catalog.appstore.music.ArtistBrief> =
        songs.filter { it.platform != MusicPlatform.Netease && it.artistSourceId.isNotBlank() }
            .distinctBy { it.platform.id + ":" + it.artistSourceId }.map { s ->
                com.kyant.backdrop.catalog.appstore.music.ArtistBrief(
                    id = 0L,
                    name = s.artist.split("/").firstOrNull()?.trim().orEmpty().ifBlank { s.artist },
                    coverUrl = if (s.platform == MusicPlatform.QQMusic)
                        "https://y.gtimg.cn/music/photo_new/T001R300x300M000" + s.artistSourceId + ".jpg"
                    else null,
                    platform = s.platform,
                    sourceId = s.artistSourceId
                )
            }

    /** 归一化：只保留字母与数字，避免全角/半角、空格与标点造成漏合并。 */
    private fun normalized(value: String): String {
        val builder = StringBuilder(value.length)
        value.lowercase().forEach { ch ->
            if (ch.isLetterOrDigit()) builder.append(ch)
        }
        return builder.toString()
    }

    override suspend fun search(q: String): SearchResults {
        if (q.isBlank()) return Fixtures.search(q)
        // v3 key: entries written before covers / artist portraits were resolved are stale.
        val key = "search3:${q.trim().lowercase()}"
        cache.read(key, TTL_DAY)?.let { cached ->
            val value = searchFromJson(cached)
            if (!value.isEmpty) {
                refreshInBackground(key, fetch = { api.search(q) }, encode = { searchToJson(it) })
                return value
            }
        }
        val fresh = api.search(q)
        if (fresh != null && !fresh.isEmpty) {
            cache.write(key, searchToJson(fresh))
            return fresh
        }
        cache.read(key)?.let { stale ->
            val value = searchFromJson(stale)
            if (!value.isEmpty) return value
        }
        return Fixtures.search(q)
    }

    override suspend fun newReleases(): List<Playlist> =
        cachedPlaylists("newsong", Fixtures.newReleases) { api.newReleases() }

    override suspend fun newAlbums(): List<Playlist> =
        cachedPlaylists("newalbum", emptyList()) { api.newAlbums() }

    override suspend fun dailySongs(): List<Song> =
        cachedSongs("daily", ttlMs = TTL_DAY) { api.dailySongs() } ?: Fixtures.dailySongs

    override suspend fun toplists(): List<Playlist> =
        cachedPlaylists("toplists", emptyList()) { api.toplists() }

    override suspend fun albumDescription(id: Long): String? {
        val key = "albumdesc2:$id"
        cache.read(key, TTL_WEEK)?.let { cached ->
            val text = cached.optString("d")
            if (text.isNotBlank()) return text
        }
        val fresh = runCatching { api.albumDescription(id) }.getOrNull()
        if (!fresh.isNullOrBlank()) {
            cache.write(key, JSONObject().put("d", fresh))
            return fresh
        }
        return cache.read(key)?.optString("d")?.takeIf { it.isNotBlank() }
    }

    override suspend fun playlistDisplayOrder(): List<String> = config.playlistDisplayOrder

    override suspend fun savePlaylistDisplayOrder(keys: List<String>): Boolean {
        config.playlistDisplayOrder = keys
        return true
    }

    override suspend fun personalPlaylists(): List<Playlist> =
        cachedPlaylists("myplaylists", Fixtures.personalPlaylists) { api.personalPlaylists() }

    override suspend fun playlistSongs(id: Long): List<Song> {
        // 401 / 402 / 406 are Today-page cards, not playlist ids — asking the API for
        // them returns an unrelated playlist (or nothing), which is why the detail
        // page used to show someone else's tracks.
        if (Fixtures.isVirtualCard(id)) {
            val card = todayCards().firstOrNull { it.id == id }
            if (!card?.songs.isNullOrEmpty()) return card.songs
        }
        return cachedSongs("pl:$id") { api.playlistSongs(id) } ?: Fixtures.playlistSongs(id)
    }

    override suspend fun albumSongs(id: Long): List<Song>? =
        cachedSongs("al:$id", allowEmpty = true) { api.albumSongs(id) }

    override suspend fun artistInfo(id: Long): ArtistInfo? {
        val key = "artistinfo:$id"
        cache.read(key, TTL_WEEK)?.let { json ->
            return ArtistInfo(
                id = id,
                avatarUrl = json.optString("avatar").takeIf { it.isNotBlank() },
                brief = json.optString("brief"),
                desc = json.optString("desc")
            )
        }
        val info = api.artistInfo(id) ?: return null
        runCatching {
            cache.write(
                key,
                JSONObject()
                    .put("avatar", info.avatarUrl ?: "")
                    .put("brief", info.brief)
                    .put("desc", info.desc)
            )
        }
        return info
    }

    override suspend fun artistSongs(id: Long): List<Song> =
        cachedSongs("artist:$id", ttlMs = TTL_WEEK) { api.artistSongs(id) } ?: emptyList()

    override suspend fun todayCards(): List<Playlist> {
        val kinds = st.todayKinds
        val fallback = Fixtures.todayCards(kinds)
        if (!st.loggedIn) return fallback

        val daily = dailySongs()
        val mine = personalPlaylists()
        val releases = newReleases()
        // The "我喜欢的音乐" playlist is a real list; parse kind by specialType.
        val liked = mine.firstOrNull { it.kind == PlaylistKind.Liked } ?: mine.firstOrNull()
        val customs = mine.filter { it.kind != PlaylistKind.Liked }
        val randomCustom = randomCustomCard?.takeIf { rc -> customs.any { it.id == rc.id } }
            ?: (customs.randomOrNull() ?: liked)?.also { randomCustomCard = it }
        val newSongs = releases.flatMap { it.songs }.distinctBy { it.id }

        fun pick(index: Int): Playlist? = customs.getOrNull(index) ?: customs.firstOrNull() ?: liked

        return kinds.map { kind ->
            val card: Playlist? = when (kind) {
                PlaylistKind.Daily -> Playlist(
                    id = Fixtures.DAILY_CARD_ID,
                    name = "每日推荐",
                    subtitle = "根据你的口味生成 · ${daily.size} 首",
                    coverUrl = daily.firstOrNull()?.coverUrl,
                    songCount = daily.size,
                    kind = kind,
                    songs = daily
                )
                PlaylistKind.PrivateFm -> {
                    // No dedicated FM endpoint that survives risk control; rotate the
                    // daily list so the card still plays real, personal tracks.
                    val fm = if (daily.size > 1) daily.drop(1) + daily.take(1) else daily
                    Playlist(
                        id = Fixtures.FM_CARD_ID,
                        name = "私人 FM",
                        subtitle = "私人漫游 · ${fm.size} 首",
                        coverUrl = fm.firstOrNull()?.coverUrl,
                        songCount = fm.size,
                        kind = kind,
                        songs = fm
                    )
                }
                PlaylistKind.Liked -> liked?.copy(
                    kind = PlaylistKind.Liked,
                    subtitle = "红心歌曲 · ${liked.songCount} 首"
                )
                PlaylistKind.Exclusive -> pick(1)?.copy(
                    kind = PlaylistKind.Exclusive,
                    subtitle = "共 ${pick(1)?.songCount ?: 0} 首"
                )
                PlaylistKind.Custom -> randomCustom?.let { rc ->
                    rc.copy(
                        kind = PlaylistKind.Custom,
                        name = "随机个人歌单",
                        subtitle = "随机自「${rc.name}」 · ${rc.songCount} 首"
                    )
                }
                PlaylistKind.NewRelease -> Playlist(
                    id = Fixtures.NEW_CARD_ID,
                    name = "新歌速递",
                    subtitle = "本周新上架 · ${newSongs.size} 首",
                    coverUrl = newSongs.firstOrNull()?.coverUrl,
                    songCount = newSongs.size,
                    kind = kind,
                    songs = newSongs
                )
            }
            card ?: fallback.first { it.kind == kind }
        }
    }

    override suspend fun songDetail(id: Long): Song? {
        localSongs[id]?.let { return it }
        st.currentSong?.takeIf { it.id == id && it.platform == MusicPlatform.Local }?.let { return it }
        if (isForeignSong(id)) return null
        val key = "song3:$id"
        cache.read(key, TTL_WEEK)?.let { cached ->
            refreshInBackground(key, fetch = { api.songDetail(id) }, encode = { songToJson(it) })
            return songFromJson(cached)
        }
        val fresh = api.songDetail(id)
        if (fresh != null) {
            cache.write(key, songToJson(fresh))
            return fresh
        }
        return cache.read(key)?.let { songFromJson(it) }
    }

    override suspend fun lyric(id: Long): List<LyricLine> {
        // 非网易云歌曲没有歌词接口；拿合成 id 去问会拿到别人的歌词。
        if (isForeignSong(id) || localSongs.containsKey(id) ||
            st.currentSong?.let { it.id == id && it.platform == MusicPlatform.Local } == true) return emptyList()
        // v2 key: older entries carry neither translations nor karaoke timings.
        val key = "lyric2:$id"
        val wantWords = st.wordByWord
        // A cached entry is usable unless the caller wants karaoke timings and this
        // entry is known to lack them. "Known" has to include a recorded miss (`nw`):
        // most songs have no yrc at all, so a plain "has words?" test would reject the
        // cache forever and put a blocking network round trip in front of every visit.
        cache.readWithAge(key, TTL_WEEK)?.let { (cached, age) ->
            val value = lyricFromJson(cached)
            val hasWords = value.any { it.words.isNotEmpty() }
            val wordsProbedEmpty = cached.optBoolean("nw", false)
            if (value.isNotEmpty() && (!wantWords || hasWords || wordsProbedEmpty)) {
                // Revalidate by age instead of on every hit: the TTL already bounds how
                // old an entry may be, so refreshing on each read was pure duplicate
                // traffic. A plain-text entry is re-probed sooner because Netease
                // usually attaches timings to a new song within days.
                val refreshAfter = if (hasWords) TTL_WEEK / 2 else TTL_HOUR * 6
                Log.d(
                    "ASMusicLyric",
                    "hit id=$id age=${age / 1000}s words=$hasWords nw=$wordsProbedEmpty" +
                        if (age > refreshAfter) " revalidate" else ""
                )
                if (age > refreshAfter) refreshLyricInBackground(id)
                return value
            }
        }
        Log.d("ASMusicLyric", "fetch id=$id wantWords=$wantWords")
        var fresh = api.lyric(id)
        // No word-level timings from Netease: try the opt-in Kugou KRC source.
        if (st.kugouKrcEnabled && (fresh.isNullOrEmpty() || fresh.none { it.words.isNotEmpty() })) {
            val song = st.currentSong?.takeIf { it.id == id }
                ?: queue.firstOrNull { it.id == id }
            if (song != null) {
                val krc = withContext(Dispatchers.IO) {
                    runCatching {
                        KugouKrc.lyrics(
                            appContext,
                            song.name,
                            song.artist,
                            song.durationMs,
                            fresh.orEmpty()
                        )
                    }.getOrDefault(emptyList())
                }
                if (krc.isNotEmpty()) fresh = krc
            }
        }
        if (!fresh.isNullOrEmpty()) {
            cache.write(
                key,
                lyricToJson(
                    fresh,
                    wordsProbedEmpty = wantWords && fresh.none { it.words.isNotEmpty() }
                )
            )
        }
        cache.read(key)?.let { stale ->
            val value = lyricFromJson(stale)
            if (value.isNotEmpty()) return value
        }
        return fresh ?: Fixtures.lyric(id)
    }

    /**
     * Quiet re-fetch of a cached lyric. Never downgrades: a plain-text result will not
     * overwrite an entry that already carries word timings.
     */
    private fun refreshLyricInBackground(id: Long) {
        val key = "lyric2:$id"
        scope.launch(Dispatchers.IO) {
            val fresh = runCatching { api.lyric(id) }.getOrNull().orEmpty()
            if (fresh.isEmpty()) return@launch
            val hasWords = fresh.any { it.words.isNotEmpty() }
            Log.d("ASMusicLyric", "revalidate id=$id words=$hasWords")
            if (!hasWords) {
                val cached = cache.read(key)?.let { lyricFromJson(it) }.orEmpty()
                if (cached.any { it.words.isNotEmpty() }) return@launch
            }
            cache.write(
                key,
                lyricToJson(fresh, wordsProbedEmpty = st.wordByWord && !hasWords)
            )
        }
    }

    override suspend fun comments(id: Long): List<CommentItem> {
        if (isForeignSong(id)) return emptyList()
        val key = "comments:$id"
        cache.read(key, TTL_DAY)?.let { cached ->
            val value = commentsFromJson(cached)
            if (value.isNotEmpty()) {
                refreshInBackground(key, fetch = { api.comments(id) }, encode = { commentsToJson(it) })
                return value
            }
        }
        val fresh = api.comments(id)
        if (!fresh.isNullOrEmpty()) cache.write(key, commentsToJson(fresh))
        cache.read(key)?.let { stale ->
            val value = commentsFromJson(stale)
            if (value.isNotEmpty()) return value
        }
        // 没有评论就是没有：不再回落到占位评论，否则新歌会显示几条不存在的热门评论。
        return fresh.orEmpty()
    }

    override suspend fun allComments(id: Long): List<CommentItem> {
        if (isForeignSong(id)) return emptyList()
        val key = "allcomments2:$id"
        cache.read(key, TTL_DAY)?.let { cached ->
            val value = commentsFromJson(cached)
            if (value.isNotEmpty()) return value
        }
        val fresh = api.allComments(id)
        if (!fresh.isNullOrEmpty()) {
            cache.write(key, commentsToJson(fresh))
            return fresh
        }
        return comments(id)
    }

    override suspend fun songQualities(id: Long): List<SongQuality> {
        if (isForeignSong(id)) return emptyList()
        qualityCache[id]?.let {
            st.availableQualities = it
            return it
        }
        val list = runCatching { api.songQualities(id) }.getOrNull().orEmpty()
        if (list.isNotEmpty()) qualityCache[id] = list
        st.availableQualities = list
        return list
    }

    private fun isWifi(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching true
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)

    private fun targetQualityLevel(): String = st.qualityOverride
        ?: if (isWifi()) st.wifiQuality else st.mobileQuality

    /**
     * Pick the requested quality, falling back to the best playable option the
     * account may use. The boolean is true only when the requested quality exists
     * but is blocked by account permission (that is when the UI shows a toast).
     */
    private fun chooseQuality(
        qualities: List<SongQuality>,
        targetLevel: String
    ): Pair<SongQuality?, Boolean> {
        if (qualities.isEmpty()) return null to false
        val targetRank = AudioQuality.from(targetLevel).rank
        val target = qualities.firstOrNull { it.level == targetLevel }
        if (target != null && target.playable) return target to false
        val fallback = qualities
            .filter { it.playable && it.rank <= targetRank }
            .maxByOrNull { it.rank }
            ?: qualities.filter { it.playable }.maxByOrNull { it.rank }
        return fallback to (target != null)
    }

    override suspend fun songSocial(id: Long): SongSocial? {
        if (isForeignSong(id)) return null
        val key = "social:$id"
        cache.read(key, TTL_DAY)?.let { cached ->
            val value = socialFromJson(cached)
            if (value != null) {
                refreshInBackground(
                    key,
                    fetch = { api.songSocial(id) },
                    encode = { socialToJson(it) },
                    keepWhenEmpty = true
                )
                return value
            }
        }
        val fresh = runCatching { api.songSocial(id) }.getOrNull()
        if (fresh != null) {
            cache.write(key, socialToJson(fresh))
            return fresh
        }
        return cache.read(key)?.let { socialFromJson(it) }
    }

    override suspend fun stats(): PlayStats {
        val local = withContext(Dispatchers.IO) { cache.localStats() }
        val remote = remoteStats()
        if (remote == null || remote.topSongs.isEmpty()) {
            return local.copy(
                note = if (!st.loggedIn) "本机统计 · 登录网易云后可同步账号榜单"
                else "本机统计 · 仅统计在本应用内的播放"
            )
        }
        return if (local.totalPlays > 0) {
            local.copy(
                topSongs = remote.topSongs,
                topArtists = remote.topArtists.ifEmpty { local.topArtists },
                note = "播放次数与时长来自本机 · 榜单来自网易云周榜",
                local = true
            )
        } else {
            remote.copy(
                note = "数据来自网易云账号周榜 · 播放时长在播放后开始统计",
                local = false
            )
        }
    }

    override suspend fun profile(): UserProfile? {
        val key = "profile"
        cache.read(key, TTL_HOUR)?.let { cached ->
            refreshInBackground(key, fetch = { api.profile() }, encode = { profileToJson(it) })
            profileFromJson(cached)?.let { return rememberProfile(it) }
        }
        val fresh = api.profile()
        if (fresh != null) {
            cache.write(key, profileToJson(fresh))
            return rememberProfile(fresh)
        }
        cache.read(key)?.let { profileFromJson(it)?.let { p -> return rememberProfile(p) } }
        return if (st.loggedIn) Fixtures.profile else null
    }

    /** Keep the app-wide avatar / nickname in sync whenever the profile is resolved. */
    private fun rememberProfile(p: UserProfile): UserProfile {
        st.avatarUrl = p.avatarUrl
        if (p.nickname.isNotBlank()) st.nickname = p.nickname
        return p
    }

    // 同一张图并发请求合并：列表里多行共用一张封面时，避免重复解码与重复下载。
    private val imageInflight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ImageBitmap?>>()

    override suspend fun image(url: String, maxEdge: Int): ImageBitmap? {
        val key = "$url@$maxEdge"
        imageInflight[key]?.let { return it.await() }
        val job = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { loadImage(url, maxEdge) }
        val existing = imageInflight.putIfAbsent(key, job)
        if (existing != null) {
            job.cancel()
            return existing.await()
        }
        job.start()
        return try {
            job.await()
        } finally {
            imageInflight.remove(key, job)
        }
    }

    private suspend fun loadImage(url: String, maxEdge: Int): ImageBitmap? {
        // maxEdge 必须透传：否则列表行请求 128/256 px 也会走 512 的默认档，
        // 内存里全是同一张图的大尺寸副本。
        cache.image(url, maxEdge)?.let { return it }
        val bitmap = api.image(url) ?: return null
        return cache.putImage(url, bitmap)
    }

    override suspend fun coverPalette(url: String): List<Int>? = withContext(Dispatchers.IO) {
        val bitmap = runCatching { image(url) }.getOrNull()?.asAndroidBitmap() ?: return@withContext null
        CoverPalette.extract(bitmap, 4)
    }

    override fun shareLyricPoster(song: Song, line: String?, translation: String?) {
        scope.launch {
            val poster = withContext(Dispatchers.IO) {
                val cover = song.coverUrl
                    ?.let { runCatching { image(it) }.getOrNull() }
                    ?.asAndroidBitmap()
                val avatar = st.avatarUrl
                    ?.let { runCatching { image(it) }.getOrNull() }
                    ?.asAndroidBitmap()
                LyricPoster.render(
                    songName = song.name,
                    artist = song.artist,
                    album = song.album,
                    line = line,
                    translation = translation,
                    cover = cover,
                    avatar = avatar,
                    nickname = st.nickname,
                    posterConfig = st.posterConfig
                )
            }
            runCatching { sharePosterBitmap(poster) }
                .onFailure { showToast("海报分享失败") }
        }
    }

    /** Write the poster into the shared cache and hand it to the system share sheet. */
    private fun sharePosterBitmap(bitmap: Bitmap) {
        val dir = File(appContext.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "lyric-poster-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            // The system share sheet reads the URI to build its thumbnail: it needs the
            // grant as ClipData as well, otherwise the preview stays a placeholder.
            clipData = android.content.ClipData.newRawUri("poster", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享歌词海报").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(chooser)
    }

    // ---- cache helpers ----

    private suspend fun cachedSongs(
        key: String,
        ttlMs: Long = TTL_WEEK,
        allowEmpty: Boolean = false,
        fetch: suspend () -> List<Song>?
    ): List<Song>? {
        cache.read(key, ttlMs)?.let { cached ->
            val value = songsFromJson(cached)
            if (value.isNotEmpty() || allowEmpty) {
                refreshInBackground(
                    key,
                    fetch = { fetch() },
                    encode = { songsToJson(it) },
                    keepWhenEmpty = value.isNotEmpty()
                )
                return value
            }
        }
        val fresh = fetch()
        if (fresh != null && (fresh.isNotEmpty() || allowEmpty)) {
            cache.write(key, songsToJson(fresh))
            return fresh
        }
        // Network failed — serve whatever we had, even if it is past its TTL.
        cache.read(key)?.let { stale ->
            val value = songsFromJson(stale)
            if (value.isNotEmpty() || allowEmpty) return value
        }
        return null
    }

    private suspend fun cachedPlaylists(
        key: String,
        fallback: List<Playlist>,
        ttlMs: Long = TTL_SHORT,
        fetch: suspend () -> List<Playlist>?
    ): List<Playlist> {
        cache.read(key, ttlMs)?.let { cached ->
            val value = playlistsFromJson(cached)
            if (value.isNotEmpty()) {
                refreshInBackground(key, fetch = { fetch() }, encode = { playlistsToJson(it) })
                return value
            }
        }
        val fresh = fetch()
        if (!fresh.isNullOrEmpty()) {
            cache.write(key, playlistsToJson(fresh))
            return fresh
        }
        cache.read(key)?.let { stale ->
            val value = playlistsFromJson(stale)
            if (value.isNotEmpty()) return value
        }
        return fallback
    }

    private suspend fun remoteStats(): PlayStats? {
        val key = "stats"
        cache.read(key, TTL_HOUR)?.let { cached ->
            statsFromJson(cached)?.let { value ->
                refreshInBackground(key, fetch = { api.stats() }, encode = { statsToJson(it) })
                return value
            }
        }
        val fresh = api.stats()
        if (fresh != null) {
            cache.write(key, statsToJson(fresh))
            return fresh
        }
        return cache.read(key)?.let { statsFromJson(it) }
    }

    /**
     * Return cached data immediately, then update the entry in the background so the
     * next visit is fresh even though this one was instant.
     */
    private fun <T> refreshInBackground(
        key: String,
        fetch: suspend () -> T?,
        encode: (T) -> JSONObject,
        keepWhenEmpty: Boolean = false
    ) {
        scope.launch(Dispatchers.IO) {
            val fresh = runCatching { fetch() }.getOrNull() ?: return@launch
            if (!keepWhenEmpty && fresh is List<*> && fresh.isEmpty()) return@launch
            runCatching { cache.write(key, encode(fresh)) }
        }
    }

    // ---- 多平台扫码登录通道（M2/T2） ----
    private val neteaseChannel by lazy { NeteaseQrChannel(this) }
    private val qqChannel by lazy {
        NodeQrChannel(
            MusicPlatform.QQMusic,
            "http://127.0.0.1:32124",
            ::onPlatformConfirmed,
            ::onPlatformLogout
        ) { ensureMusicApiReady(MusicPlatform.QQMusic) }
    }
    private val kugouChannel by lazy {
        NodeQrChannel(
            MusicPlatform.Kugou,
            "http://127.0.0.1:32125",
            ::onPlatformConfirmed,
            ::onPlatformLogout
        ) { ensureMusicApiReady(MusicPlatform.Kugou) }
    }

    override fun loginChannel(platform: MusicPlatform): PlatformLoginChannel? = when (platform) {
        MusicPlatform.Netease -> neteaseChannel
        MusicPlatform.QQMusic -> qqChannel
        MusicPlatform.Kugou -> kugouChannel
        MusicPlatform.Local -> null
    }

    /**
     * 确保内置 Node 服务在跑，并等目标平台的上游就绪（最多约 10 秒）。
     *
     * NodeRuntime.ensure 会顺带解压 music-api.zip；上游两个 HTTP 服务是异步启动的，
     * 所以这里继续轮询 /health，直到该平台变成 ready（down / missing 立即失败）。
     */
    /**
     * 把本地保存的 QQ 凭据推回 Node 服务，并顺手刷新昵称/头像。
     *
     * 背景：每次 bundle 版本升级都会重建 qq/ 目录，上游的 user-info.json 跟着清空，
     * 于是「已登录但服务端不认」——表现为头像拿不到、搜索退化成匿名。
     */
    private suspend fun syncQqProfile() {
        val cookie = config.cookieTx ?: return
        val base = "http://127.0.0.1:32124"
        val encoded = java.net.URLEncoder.encode(cookie, "UTF-8")
        NodeHttp.getText(base + "/asmusic/restore?cookie=" + encoded)
        val profile = NodeHttp.get(base + "/asmusic/user") ?: return
        val nickname = profile.optString("nickname").takeIf { it.isNotBlank() }
        val avatar = profile.optString("avatar").takeIf { it.isNotBlank() }
        val current = st.accountOf(MusicPlatform.QQMusic) ?: return
        if (!current.loggedIn) return
        // 上游没有资料接口时昵称会退化成「QQ 音乐用户」；这里用刚拉到的真实资料覆盖它。
        val nextNickname = nickname ?: current.nickname
        val nextAvatar = avatar ?: current.avatarUrl
        val nextUserId = current.userId.ifBlank { profile.optString("uin") }
        if (nextNickname != current.nickname ||
            nextAvatar != current.avatarUrl ||
            nextUserId != current.userId
        ) {
            upsertAccount(
                current.copy(
                    nickname = nextNickname,
                    avatarUrl = nextAvatar,
                    userId = nextUserId
                )
            )
        }
    }

    private suspend fun ensureMusicApiReady(platform: MusicPlatform): Boolean = withContext(Dispatchers.IO) {
        if (!NodeRuntime.ensure(appContext)) {
            Log.w("MusicBridgeImpl", "node runtime unavailable: " + NodeRuntime.lastError)
            return@withContext false
        }
        repeat(40) {
            val health = NodeHttp.get("http://127.0.0.1:32123/health")
            val state = when (platform) {
                MusicPlatform.QQMusic -> health?.optString("tx")
                MusicPlatform.Kugou -> health?.optString("kg")
                MusicPlatform.Netease, MusicPlatform.Local -> "ready"
            }
            when (state) {
                "ready" -> {
                    if (platform == MusicPlatform.QQMusic) runCatching { syncQqProfile() }
                    return@withContext true
                }
                "down", "missing" -> return@withContext false
            }
            delay(500L)
        }
        false
    }

    /** QQ / 酷狗 确认登录后的收尾：存凭据、写账号、提示。 */
    private fun onPlatformConfirmed(platform: MusicPlatform, status: QrLoginStatus) {
        when (platform) {
            MusicPlatform.Netease, MusicPlatform.Local -> Unit
            MusicPlatform.QQMusic -> config.cookieTx = status.credential
            MusicPlatform.Kugou -> config.cookieKg = status.credential
        }
        upsertAccount(
            PlatformAccount(
                platform = platform,
                loggedIn = true,
                userId = status.userId,
                nickname = status.nickname ?: (platform.label + " 用户"),
                avatarUrl = status.avatarUrl,
                lastLoginAt = System.currentTimeMillis()
            )
        )
        showToast(platform.label + " 登录成功")
    }

    private fun onPlatformLogout(platform: MusicPlatform) {
        when (platform) {
            MusicPlatform.Netease, MusicPlatform.Local -> Unit
            MusicPlatform.QQMusic -> config.cookieTx = null
            MusicPlatform.Kugou -> config.cookieKg = null
        }
        logoutPlatform(platform)
        showToast("已退出 " + platform.label)
    }

    // ---- 账号集合持久化（M2/T1） ----
    /** 重启后恢复各平台账号；坏数据忽略，不影响启动。 */
    private fun loadAccounts() {
        val raw = config.accounts
        if (raw.isBlank() || raw == "[]") return
        runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<PlatformAccount>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val platform = MusicPlatform.fromId(o.optString("p")) ?: continue
                list += PlatformAccount(
                    platform = platform,
                    loggedIn = o.optBoolean("in", false),
                    userId = o.optString("u"),
                    nickname = o.optString("n").takeIf { it.isNotBlank() },
                    avatarUrl = o.optString("a").takeIf { it.isNotBlank() },
                    lastLoginAt = o.optLong("t", 0L),
                    participateInSearch = o.optBoolean("s", true)
                )
            }
            if (list.isNotEmpty()) {
                st.accounts = list
                st.syncLegacyAccount()
            }
        }
    }

    override fun upsertAccount(account: PlatformAccount) {
        super.upsertAccount(account)
        saveAccounts()
    }

    private fun saveAccounts() {
        val arr = JSONArray()
        st.accounts.forEach { a ->
            arr.put(
                JSONObject()
                    .put("p", a.platform.id)
                    .put("in", a.loggedIn)
                    .put("u", a.userId)
                    .put("n", a.nickname ?: "")
                    .put("a", a.avatarUrl ?: "")
                    .put("t", a.lastLoginAt)
                    .put("s", a.participateInSearch)
            )
        }
        runCatching { config.accounts = arr.toString() }
    }

    // ---- QR login ----

    override suspend fun qrKey(): String? = api.qrKey()
    override suspend fun qrImage(key: String): ImageBitmap? = api.qrImage(key)
    override suspend fun qrCheck(key: String): QrStatus = api.qrCheck(key)

    override suspend fun applyCookie(cookie: String) {
        config.cookie = cleanCookie(cookie)
        // Cached lists were fetched anonymously / for another account — drop them.
        cache.clearData()
        st.loggedIn = true
        val profile = runCatching { api.profile() }.getOrNull()
        st.nickname = profile?.nickname ?: "网易云用户"
        st.avatarUrl = profile?.avatarUrl
        if (profile == null) showToast("登录凭证未生效，请重新扫码")
        upsertAccount(
            PlatformAccount(
                platform = MusicPlatform.Netease,
                loggedIn = true,
                userId = profile?.userId?.toString().orEmpty(),
                nickname = profile?.nickname ?: "网易云用户",
                avatarUrl = profile?.avatarUrl,
                lastLoginAt = System.currentTimeMillis()
            )
        )
        st.cacheInfo = withContext(Dispatchers.IO) { cache.info() }
    }

    override fun rememberQrKey(key: String) {
        config.lastQrKey = key
    }

    override suspend fun redeemQr(): Boolean {
        val key = config.lastQrKey ?: return false
        val status = runCatching { api.qrCheck(key) }.getOrNull() ?: return false
        val cookie = status.cookie
        if (!status.isSuccess || cookie == null) return false
        applyCookie(cookie)
        config.lastQrKey = null
        return true
    }

    override suspend fun logout() {
        logoutPlatform(MusicPlatform.Netease)
        config.cookie = null
        cache.clearData()
        st.loggedIn = false
        st.nickname = null
        st.avatarUrl = null
        st.cacheInfo = withContext(Dispatchers.IO) { cache.info() }
    }

    // ---- playback ----

    override fun play(song: Song) {
        queue = listOf(song)
        queueIndex = 0
        start(song)
    }

    override fun playFrom(songs: List<Song>, song: Song) {
        leaveHeartModeForNewQueue()
        val list = songs.ifEmpty { listOf(song) }
        val index = list.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        // Picking a song from a list always replaces the up-next queue, even when
        // that very song is already the loaded one.
        queue = list
        queueIndex = index
        st.playQueue = list
        st.queueIndex = index
        if (st.currentSong?.id == song.id) {
            // Never restart a track that is already loaded: only resume when paused.
            if (!st.playing) player.toggle()
            return
        }
        start(song)
    }

    private fun start(song: Song) {
        // Switching songs must cut the previous stream at once. Otherwise track A
        // keeps playing until B's URL is resolved, and only then gets interrupted.
        player.stopNow()
        st.currentSong = song
        runCatching {
            config.lastSongJson = songToJson(song).toString()
            config.lastSongPosMs = 0L
        }
        st.durationMs = song.durationMs
        st.positionMs = 0
        st.playing = true
        st.playQueue = queue
        st.queueIndex = queueIndex
        pendingSeekMs = null
        // Keep the local play log / recent list in sync for the stats page, and warm
        // the cache for this song so its detail page opens instantly next time.
        scope.launch {
            withContext(Dispatchers.IO) {
                cache.recordPlay(song)
                runCatching { prefetch(song) }
            }
            st.recentSongs = withContext(Dispatchers.IO) { cache.recentSongs(20) }
        }
        val token = ++playToken
        scope.launch {
            val localUri = localPlaybackUri(song)
            if (token != playToken) return@launch
            if (localUri != null) {
                st.currentQuality = null
                player.playLocal(song, localUri)
                pendingSeekMs?.let { player.seek(it) }
                pendingSeekMs = null
                return@launch
            }
            if (song.platform == MusicPlatform.Local) {
                st.playing = false
                showToast("无法读取本地歌曲，请重新扫描音乐库")
                return@launch
            }
            st.downloadedSongKeys = st.downloadedSongKeys - song.platformKey
            val t0 = System.currentTimeMillis()
            val quality = targetQualityLevel()
            val cached = withContext(Dispatchers.IO) {
                player.hasCompleteCache(song.id, quality, song.sizeBytes) &&
                    player.hasCachedUrl(song.id, quality)
            }
            if (token != playToken) return@launch
            timingLog("start song=${song.id} cacheCheck=${System.currentTimeMillis() - t0}ms cached=$cached")
            if (cached) {
                // Avoid resolving a fresh signed URL just to replay a fully cached
                // song. Media3 reads all bytes from the cache.
                player.playCached(song, quality)
                pendingSeekMs?.let { ms ->
                    player.seek(ms)
                    pendingSeekMs = null
                }
                return@launch
            }
            val tResolveStart = System.currentTimeMillis()
            val url = withContext(Dispatchers.IO) { resolveUrl(song) }
            timingLog("start song=${song.id} resolve=${System.currentTimeMillis() - tResolveStart}ms url=${if (url.isNullOrBlank()) "null" else "ok"}")
            if (token != playToken) return@launch
            if (url.isNullOrBlank()) {
                st.playing = false
                showToast("JS 音源无法播放：请确认已导入并启用可用音源")
            } else {
                if (st.waitForCache) {
                    // Buffer the whole track first so progress never jumps because of
                    // a half-filled stream buffer.
                    withContext(Dispatchers.IO) {
                        runCatching {
                            withTimeoutOrNull(20_000) {
                                player.prefetchToCache(song.id, quality, url)
                            }
                        }
                    }
                    if (token != playToken) return@launch
                }
                player.playUrl(song, url, quality)
                if (st.prefetchNext) {
                    scope.launch(Dispatchers.IO) { runCatching { prefetchNextTrack(song) } }
                }
                // A seek may have arrived while the URL was still resolving
                // (e.g. tapping a lyric card of a song that was not playing yet).
                pendingSeekMs?.let { ms ->
                    player.seek(ms)
                    pendingSeekMs = null
                }
            }
        }
    }

    /** 池子少于 2 首时，按刚播放的歌曲再补一批推荐（异步，不阻塞播放）。 */
    private fun refillHeartPool(direct: NeteaseDirect, songId: Long) {
        if (heartPool.size >= 2) return
        scope.launch {
            val list = runCatching { direct.heartRecommend(songId) }.getOrNull().orEmpty()
            list.filter { candidate ->
                queue.none { it.id == candidate.id } && heartPool.none { it.id == candidate.id }
            }.forEach { heartPool.addLast(it) }
        }
    }

    override fun next() {
        if (st.heartMode) {
            val nextSong = heartStream.removeFirstOrNull()
            if (nextSong != null) {
                rememberPlayed(nextSong.id)
                start(nextSong)
                refillHeartStream()
                scope.launch(Dispatchers.IO) {
                    heartStream.firstOrNull()?.let { runCatching { prefetchSongCache(it) } }
                }
                return
            }
            // 窗口空了：先补一次，补不到就回落到普通队列。
            refillHeartStream()
            heartStream.removeFirstOrNull()?.let {
                rememberPlayed(it.id)
                start(it)
                return
            }
        }
        if (queue.size <= 1) return
        advanceQueue()
    }

    private fun rememberPlayed(id: Long) {
        recentPlayed.addLast(id)
        while (recentPlayed.size > 50) recentPlayed.removeFirst()
    }

    override fun enterHeartMode(fromHome: Boolean) {
        if (st.heartMode) return
        if (!st.loggedIn) {
            showToast("需要登录网易云才能使用心动模式")
            return
        }
        heartSavedQueue = queue
        heartSavedIndex = queueIndex
        st.heartMode = true
        st.heartModeFromHome = fromHome
        st.heartRecommendedIds = emptySet()
        heartStream.clear()
        scope.launch {
            fillHeartStream(5)
            heartStream.removeFirstOrNull()?.let { first ->
                rememberPlayed(first.id)
                start(first)
            }
            // 只预取心动流的下一首，绝不批量缓存整个池子。
            heartStream.firstOrNull()?.let { next ->
                withContext(Dispatchers.IO) { runCatching { prefetchSongCache(next) } }
            }
        }
    }

    override fun exitHeartMode() {
        if (!st.heartMode) return
        if (st.heartModeFromHome) return
        st.heartMode = false
        st.heartModeFromHome = false
        st.heartRecommendedIds = emptySet()
        heartStream.clear()
        heartPool.clear()
        val saved = heartSavedQueue
        heartSavedQueue = null
        if (!saved.isNullOrEmpty()) {
            queue = saved
            queueIndex = heartSavedIndex.coerceIn(0, saved.lastIndex)
            st.playQueue = queue
            st.queueIndex = queueIndex
        }
    }

    /** 补窗口：完全使用网易云心动推荐（不做本地老歌挑选）。 */
    private suspend fun fillHeartStream(target: Int) {
        while (heartStream.size < target) {
            val pick = nextRecommended() ?: break
            heartStream.addLast(pick)
        }
    }

    private fun refillHeartStream() {
        if (!st.heartMode) return
        // 窗口已满就不要每次切歌都起协程/打网络，避免持续的后台活动。
        if (heartStream.size >= 5) return
        scope.launch { fillHeartStream(5) }
    }

    // 心动模式不再改写播放队列：模式进行时禁用队列与播放模式按钮，退出时恢复进入前的快照。

    private suspend fun nextRecommended(): Song? {
        // 首页卡片进入时还没有播放中的歌曲：用红心歌单/今日推荐里的一首当种子。
        val seed = st.currentSong?.id
            ?: heartStream.lastOrNull()?.id
            ?: heartPool.firstOrNull()?.id
            ?: likedSongsCache.firstOrNull()?.id
            ?: runCatching { api.dailySongs()?.firstOrNull()?.id }.getOrNull()
            ?: return null
        val direct = api as? NeteaseDirect ?: return null
        val list = runCatching { direct.heartRecommend(seed) }.getOrNull().orEmpty()
        val pick = list.firstOrNull { song ->
            song.id !in recentPlayed &&
                heartStream.none { it.id == song.id } &&
                st.currentSong?.id != song.id
        } ?: return null
        st.heartRecommendedIds = st.heartRecommendedIds + pick.id
        return pick
    }

    /** 「我喜欢的音乐」里的歌曲（缓存 5 分钟）。 */
    private var likedSongsCache: List<Song> = emptyList()
    private var likedSongsAt = 0L

    private suspend fun likedPlaylistSongs(): List<Song> {
        val now = System.currentTimeMillis()
        if (likedSongsCache.isNotEmpty() && now - likedSongsAt < 5 * 60_000L) return likedSongsCache
        val direct = api as? NeteaseDirect ?: return likedSongsCache
        val songs = runCatching { direct.likedSongs() }.getOrNull().orEmpty()
        if (songs.isNotEmpty()) {
            likedSongsCache = songs
            likedSongsAt = now
            // 红心状态以云端为准：把这些 id 设为已喜欢，界面心形才是实心。
            st.likedIds = st.likedIds + songs.map { it.id }
        }
        return likedSongsCache
    }

    /** A new queue was started from a list: heart mode no longer applies. */
    private fun leaveHeartModeForNewQueue() {
        if (!st.heartMode) return
        st.heartMode = false
        st.heartModeFromHome = false
        st.heartRecommendedIds = emptySet()
        heartStream.clear()
        heartSavedQueue = null
    }

    private fun advanceQueue() {
        if (queue.size <= 1) return
        queueIndex = if (st.playMode == PlayMode.Shuffle) {
            // Shuffle stays inside the current queue and never repeats the same song twice.
            var candidate = queueIndex
            while (candidate == queueIndex) candidate = queue.indices.random()
            candidate
        } else {
            (queueIndex + 1) % queue.size
        }
        start(queue[queueIndex])
    }

    override fun previous() {
        if (queue.size <= 1) return
        queueIndex = (queueIndex - 1 + queue.size) % queue.size
        start(queue[queueIndex])
    }

    override fun playQueueIndex(index: Int) {
        if (index !in queue.indices) return
        queueIndex = index
        start(queue[index])
    }

    override fun setPlayMode(mode: PlayMode) {
        config.playMode = mode.name
        st.playMode = mode
    }

    override fun setPlaybackQuality(level: String?) {
        val song = st.currentSong ?: return
        if (song.platform == MusicPlatform.Local || song.platformKey in st.downloadedSongKeys) {
            showToast("本地文件使用保存时的音质")
            return
        }
        st.qualityOverride = level
        val position = st.positionMs
        val wasPlaying = st.playing
        scope.launch {
            val url = resolveUrl(song)
            if (url.isNullOrBlank()) {
                showToast("JS 音源无法解析当前音质")
                return@launch
            }
            player.playUrl(song, url, targetQualityLevel())
            player.seek(position)
            st.positionMs = position
            if (!wasPlaying) {
                player.pause()
                st.playing = false
            }
        }
    }

    override fun setWifiQuality(level: String) {
        config.wifiQuality = level
        st.wifiQuality = level
    }

    override fun setMobileQuality(level: String) {
        config.mobileQuality = level
        st.mobileQuality = level
    }

    override fun refreshBackgroundPermission() {
        st.backgroundAllowed = BatteryAssist.isFullyAllowed(appContext)
    }

    override fun openBackgroundSettings() {
        BatteryAssist.openSettings(appContext)
    }

    override fun setFluidBlurDp(value: Float) {
        config.fluidBlurDp = value
        st.fluidBlurDp = value.coerceIn(0f, 64f)
    }

    override fun setFluidWarp(value: Float) {
        config.fluidWarp = value
        st.fluidWarp = value.coerceIn(0f, 3f)
    }

    override fun setFluidSpeed(value: Float) {
        config.fluidSpeed = value
        st.fluidSpeed = value.coerceIn(0.1f, 3f)
    }

    override fun setFluidDark(value: Float) {
        config.fluidDark = value
        st.fluidDark = value.coerceIn(0f, 1f)
    }

    override suspend fun selfCheck(): List<SelfCheckItem> = withContext(Dispatchers.IO) {
        checkRuntime()
    }

    override suspend fun selfRepair(): List<SelfCheckItem> = withContext(Dispatchers.IO) {
        scriptUrlCache.clear()
        NodeProcess.stop()
        rewriteSources()
        NodeRuntime.restart(appContext)
        checkRuntime()
    }

    private fun rewriteSources() {
        val directory = File(appContext.filesDir, "node_sources").apply { mkdirs() }
        config.scripts.filter { it.enabled }.forEach { script ->
            val safe = script.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val file = File(directory, "$safe.js")
            if (!file.exists() || file.readText() != script.content) {
                file.writeText(script.content)
            }
        }
    }

    /**
     * 软件全面自检：逐项跑真实检查（会发网络请求、会启动 Node），供用户手动触发。
     *
     * 与 [selfCheck] 的分工：那个只看「音源能不能用」，几毫秒出结果，设置页一点就显示；
     * 这个要把「出问题时需要知道的一切」都测一遍——环境、网络、接口、账号、播放内核、
     * 缓存与存储，结果可以复制出来贴给开发者。所以每一条的 detail 都带上具体数值
     * （版本号、耗时、路径、字节数），而不是一句「正常」。
     */
    override suspend fun fullSelfCheck(): List<SelfCheckItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<SelfCheckItem>()

        fun add(
            group: String,
            label: String,
            level: SelfCheckLevel,
            detail: String
        ) {
            items += SelfCheckItem(label, level == SelfCheckLevel.Pass, detail, level, group)
        }
        fun ok(group: String, label: String, detail: String) =
            add(group, label, SelfCheckLevel.Pass, detail)
        fun warn(group: String, label: String, detail: String) =
            add(group, label, SelfCheckLevel.Warn, detail)
        fun fail(group: String, label: String, detail: String) =
            add(group, label, SelfCheckLevel.Fail, detail)

        // ---------------- 运行环境 ----------------
        val versionName = BuildConfig.VERSION_NAME
        val versionCode = BuildConfig.VERSION_CODE
        ok("运行环境", "应用版本", "$versionName ($versionCode)")

        val sdk = Build.VERSION.SDK_INT
        ok(
            "运行环境", "系统版本",
            "Android ${Build.VERSION.RELEASE} · API $sdk · ${Build.MANUFACTURER} ${Build.MODEL}"
        )

        // jniLibs 只有 arm64-v8a 一份；x86 模拟器上 Node 必然不可用，先把原因写清楚。
        val arm64 = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }
        if (arm64) {
            ok("运行环境", "CPU 架构", Build.SUPPORTED_ABIS.joinToString(" / "))
        } else {
            warn(
                "运行环境", "CPU 架构",
                "${Build.SUPPORTED_ABIS.joinToString(" / ")} · 未提供 arm64-v8a，Node 音源不可用"
            )
        }

        val runtime = Runtime.getRuntime()
        val heapMaxMb = runtime.maxMemory() / 1024 / 1024
        val heapUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024
        val heapRatio = if (heapMaxMb > 0) heapUsedMb * 100 / heapMaxMb else 0
        val heapDetail = "已用 ${heapUsedMb}MB / 上限 ${heapMaxMb}MB（$heapRatio%）"
        if (heapRatio >= 85) warn("运行环境", "堆内存", "$heapDetail · 接近上限，可能被系统回收")
        else ok("运行环境", "堆内存", heapDetail)

        // ---------------- 网络与接口 ----------------
        val host = if (config.directMode) "music.163.com" else {
            config.serverUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
        }
        val hostLabel = if (config.directMode) "music.163.com" else "代理 $host"
        val probeStart = System.currentTimeMillis()
        val hostOk = runCatching {
            probeHttp.newCall(
                Request.Builder()
                    .url(
                        if (config.directMode) "https://music.163.com/"
                        else config.serverUrl.ifBlank { "http://127.0.0.1/" }
                    )
                    .get()
                    .build()
            ).execute().use { it.isSuccessful || it.code in 300..499 }
        }.getOrDefault(false)
        val probeMs = System.currentTimeMillis() - probeStart
        if (hostOk) ok("网络与接口", "域名连通", "$hostLabel · ${probeMs}ms")
        else fail("网络与接口", "域名连通", "$hostLabel 不可达（${probeMs}ms）")

        val apiStart = System.currentTimeMillis()
        val probeSong = runCatching { api.songDetail(186016L) }.getOrNull()
        val apiMs = System.currentTimeMillis() - apiStart
        if (probeSong != null) {
            ok(
                "网络与接口", "网易云接口",
                "${if (config.directMode) "直连" else "代理"} · ${probeSong.name} · ${apiMs}ms"
            )
        } else {
            fail("网络与接口", "网易云接口", "song/detail 无返回（${apiMs}ms），接口可能被限制")
        }

        if (config.cookie.isNullOrBlank()) {
            warn("网络与接口", "账号状态", "未登录 · 仅能匿名搜索与试听")
        } else {
            val profileStart = System.currentTimeMillis()
            val profile = runCatching { api.profile() }.getOrNull()
            val profileMs = System.currentTimeMillis() - profileStart
            if (profile != null) {
                ok("网络与接口", "账号状态", "${profile.nickname} · cookie 有效 · ${profileMs}ms")
            } else {
                fail("网络与接口", "账号状态", "cookie 已失效，请重新扫码登录")
            }
        }

        // ---------------- 平台账号（M5/T12） ----------------
        val loggedPlatforms = st.accounts.filter { it.loggedIn }
        if (loggedPlatforms.isEmpty()) {
            warn("平台账号", "QQ / 酷狗", "未登录 · 聚合搜索里只能匿名检索")
        } else {
            loggedPlatforms.forEach { account ->
                ok(
                    "平台账号",
                    account.platform.label,
                    (account.nickname ?: "已登录") + " · 凭据已保存"
                )
            }
        }
        // 内置 Node 服务：播放取流与 QQ / 酷狗 接口都依赖它，因此单独列一行。
        val nodeHealth = runCatching {
            val connection = java.net.URL("http://127.0.0.1:32123/health").openConnection()
                as java.net.HttpURLConnection
            connection.connectTimeout = 800
            connection.readTimeout = 800
            connection.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
        if (nodeHealth == null) {
            warn("平台账号", "内置服务", "未启动 · 播放或进入账号页后会自动拉起")
        } else {
            val healthJson = runCatching { JSONObject(nodeHealth) }.getOrNull()
            val tx = healthJson?.optString("tx") ?: "?"
            val kg = healthJson?.optString("kg") ?: "?"
            ok("平台账号", "内置服务", "QQ=" + tx + " · 酷狗=" + kg)
        }

        // ---------------- 播放内核 ----------------
        // 注意：这里在 IO 线程上跑，不能碰 ExoPlayer 的状态（必须在其 looper 线程读，
        // 否则抛 IllegalStateException，只能拿到 -1）。只取实例是否存在 + MusicState
        // 里已经同步好的快照。
        val current = st.currentSong
        val positionText = run {
            fun fmt(ms: Long): String {
                val total = (ms / 1000).coerceAtLeast(0)
                return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
            }
            if (current == null) "空闲"
            else if (st.playing) "播放中 ${fmt(st.positionMs)} / ${fmt(st.durationMs)}"
            else "已暂停"
        }
        val trackText = current?.let { "${it.name} - ${it.artist}" } ?: "当前无歌曲"
        ok("播放内核", "播放器实例", "ExoPlayer 已创建 · $positionText")
        ok("播放内核", "当前曲目", "$trackText · 队列 ${queue.size} 首")
        ok("播放内核", "解析缓存", "${scriptUrlCache.size} 条待用链接（按歌曲+音质缓存 5 分钟）")

        // ---------------- Node 运行时（音源） ----------------
        val nativeDir = File(appContext.applicationInfo.nativeLibraryDir)
        listOf("libnode.so", "libnode_exec.so", "libc++_shared.so").forEach { name ->
            val file = File(nativeDir, name)
            if (file.exists()) {
                // 只报大小：完整路径长达三行，会把这个页面撑成两屏。
                // 小于 1 MB 用 KB，否则那 4.5 KB 的壳会显示成 "0.0 MB"。
                val size = file.length()
                val label = if (size < 1024 * 1024) "${(size + 1023) / 1024} KB"
                else String.format("%.1f MB", size / 1024.0 / 1024.0)
                ok("Node 运行时", name, label)
            } else {
                fail("Node 运行时", name, "缺失 · 需要重新安装带 jniLibs 的完整包")
            }
        }

        val nodeStart = System.currentTimeMillis()
        val nodeOk = NodeRuntime.ensure(appContext)
        val nodeMs = System.currentTimeMillis() - nodeStart
        if (nodeOk) {
            ok("Node 运行时", "解析服务", "127.0.0.1:32123 健康 · ${nodeMs}ms")
        } else {
            fail(
                "Node 运行时", "解析服务",
                NodeRuntime.lastError ?: "端口 32123 无响应（${nodeMs}ms）"
            )
        }

        // ---------------- 音源与歌词源 ----------------
        val enabledScripts = config.scripts.filter { it.enabled }
        val sourcesDir = File(appContext.filesDir, "node_sources")
        val missing = enabledScripts.count { script ->
            val safe = script.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            !File(sourcesDir, "$safe.js").exists()
        }
        if (enabledScripts.isEmpty()) {
            warn("音源与歌词源", "音源脚本", "没有启用的脚本，播放依赖内置接口")
        } else if (missing == 0) {
            ok(
                "音源与歌词源", "音源脚本",
                "${enabledScripts.size} 个已启用 · ${enabledScripts.joinToString { it.name }}"
            )
        } else {
            fail("音源与歌词源", "音源脚本", "$missing 个脚本文件缺失，可在「自检与修复」里修复")
        }
        ok(
            "音源与歌词源", "歌词源",
            "TTML ${if (st.amllTtmlEnabled) "开" else "关"} · 酷狗 KRC ${if (st.kugouKrcEnabled) "开" else "关"} · 逐字 ${if (st.wordByWord) "开" else "关"}"
        )

        // ---------------- 缓存与存储 ----------------
        val cacheStart = System.currentTimeMillis()
        val probeKey = "selfcheck:probe"
        val cacheOk = runCatching {
            cache.write(probeKey, JSONObject().put("at", cacheStart))
            cache.read(probeKey)?.optLong("at") == cacheStart
        }.getOrDefault(false)
        val cacheMs = System.currentTimeMillis() - cacheStart
        if (cacheOk) ok("缓存与存储", "缓存读写", "写入并回读成功 · ${cacheMs}ms")
        else fail("缓存与存储", "缓存读写", "缓存目录不可写，设置里的清理功能会失效")

        val info = runCatching { cache.info() }.getOrNull()
        if (info != null) {
            val mb = { bytes: Long -> "${bytes / 1024 / 1024} MB" }
            ok(
                "缓存与存储", "缓存占用",
                "音频 ${mb(info.audioBytes)} · 图像 ${mb(info.imageBytes)} · 数据 ${mb(info.dataBytes)}"
            )
        }

        val freeMb = runCatching { appContext.filesDir.usableSpace / 1024 / 1024 }.getOrDefault(-1L)
        val freeText = when {
            freeMb < 0 -> "无法读取"
            freeMb >= 10_240 -> String.format("%.1f GB", freeMb / 1024.0)
            else -> "${freeMb}MB"
        }
        if (freeMb < 0) {
            warn("缓存与存储", "可用空间", freeText)
        } else if (freeMb < 500) {
            warn("缓存与存储", "可用空间", "$freeText · 空间不足，缓存与下载可能失败")
        } else {
            ok("缓存与存储", "可用空间", freeText)
        }

        // ---------------- 权限与后台 ----------------
        val notificationOk = Build.VERSION.SDK_INT < 33 ||
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (notificationOk) ok("权限与后台", "通知权限", "系统媒体控制可用")
        else warn("权限与后台", "通知权限", "通知被关闭，媒体控制与播放状态不可见")

        if (BatteryAssist.isFullyAllowed(appContext)) {
            ok("权限与后台", "后台常驻", "已允许无限制后台运行")
        } else {
            warn("权限与后台", "后台常驻", "建议设为无限制，避免解析服务被回收")
        }

        items
    }

    private fun checkRuntime(): List<SelfCheckItem> {
        val enabled = config.scripts.filter { it.enabled }
        val executable = File(appContext.applicationInfo.nativeLibraryDir, "libnode_exec.so")
        val directory = File(appContext.filesDir, "node_sources")
        val missing = enabled.count { script ->
            val safe = script.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            !File(directory, "$safe.js").exists()
        }
        val nodeOk = NodeRuntime.ensure(appContext)
        val notificationOk = Build.VERSION.SDK_INT < 33 ||
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val batteryOk = BatteryAssist.isFullyAllowed(appContext)
        return listOf(
            SelfCheckItem(
                "JS 音源脚本",
                enabled.isNotEmpty(),
                if (enabled.isEmpty()) "没有启用的音源脚本"
                else "${enabled.size} 个已启用 · ${enabled.joinToString { it.name }}"
            ),
            SelfCheckItem(
                "Node 可执行文件",
                executable.exists(),
                if (executable.exists()) "已安装" else "缺少 libnode_exec.so"
            ),
            SelfCheckItem(
                "音源文件",
                missing == 0,
                if (missing == 0) "全部脚本文件可读" else "$missing 个脚本文件缺失，可一键修复"
            ),
            SelfCheckItem(
                "Node 解析服务",
                nodeOk,
                if (nodeOk) "健康检查通过" else (NodeRuntime.lastError ?: "未启动或端口 32123 无响应")
            ),
            SelfCheckItem(
                "通知权限",
                notificationOk,
                if (notificationOk) "系统媒体控制可用" else "通知被关闭，媒体控制可能不可见"
            ),
            SelfCheckItem(
                "后台常驻权限",
                batteryOk,
                if (batteryOk) "完全允许后台行为" else "建议设为无限制，避免解析服务被回收"
            )
        )
    }


    /**
     * Called by the player when a track finishes naturally. The next action depends on
     * the playback order: 单曲循环 replays, 随机 picks another queue song, 顺序播放 stops
     * after the last song, 循环播放 wraps around.
     */
    fun onTrackEnded() {
        if (queue.isEmpty()) {
            st.playing = false
            return
        }
        when (st.playMode) {
            PlayMode.RepeatOne -> player.replay()
            PlayMode.Shuffle -> {
                if (queue.size <= 1) player.replay() else next()
            }
            PlayMode.LoopAll -> next()
            PlayMode.Sequential -> {
                if (queueIndex < queue.lastIndex) {
                    queueIndex++
                    start(queue[queueIndex])
                } else {
                    // End of the queue in sequential mode: stop, keep the last song loaded.
                    st.playing = false
                    st.positionMs = st.durationMs
                }
            }
        }
    }

    override fun setAudioCacheLimitMb(mb: Int) {
        val value = mb.coerceIn(512, 20480)
        config.audioCacheLimitMb = value
        st.audioCacheLimitMb = value
        player.setAudioCacheLimit(value.toLong() * 1024L * 1024L)
        st.cacheInfo = st.cacheInfo.copy(audioBytes = player.audioCacheBytes())
    }

    override suspend fun barStyle(): String = config.playerBarStyle

    override suspend fun setBarStyle(style: String) {
        config.playerBarStyle = style
    }

    override suspend fun cacheInfo(): CacheInfo = withContext(Dispatchers.IO) {
        cache.info().copy(audioBytes = player.audioCacheBytes())
    }.also { st.cacheInfo = it }

    override suspend fun clearCache(scope: CacheScope) {
        withContext(Dispatchers.IO) {
            when (scope) {
                CacheScope.All -> {
                    cache.clearAll()
                    player.clearAudioCache()
                }
                CacheScope.Data -> cache.clearData()
                CacheScope.Images -> cache.clearImages()
                CacheScope.Audio -> player.clearAudioCache()
            }
        }
        st.cacheInfo = withContext(Dispatchers.IO) {
            cache.info().copy(audioBytes = player.audioCacheBytes())
        }
        st.recentSongs = withContext(Dispatchers.IO) { cache.recentSongs(20) }
    }

    private suspend fun resolveUrl(song: Song, updatePlaybackQuality: Boolean = true): String? {
        if (song.platform == MusicPlatform.Local) return null
        val json = JSONObject()
            .put("id", song.id)
            .put("name", song.name)
            .put("artist", song.artist)
            .put("album", song.album)
            .put("duration", song.durationMs)
            .put("cover", song.coverUrl ?: "")
            // 多平台：脚本协议用 source 选平台（wy/tx/kg），用平台内真实 ID 检索。
            .put("source", song.platform.id)
            .put("sourceId", song.sourceId.ifBlank { song.id.toString() })
            .put("songmid", song.sourceId.ifBlank { song.id.toString() })
            .put("hash", song.sourceId.ifBlank { song.id.toString() })
            .put("albumId", song.albumId)
            .toString()
        val scriptQuality = targetQualityLevel()
        val cacheKey = "${song.id}:$scriptQuality"
        val cached = scriptUrlCache[cacheKey]?.takeIf {
            System.currentTimeMillis() - it.second < 10 * 60_000L
        }
        if (cached != null && withContext(Dispatchers.IO) { probeUrl(cached.first) }) {
            if (updatePlaybackQuality) markScriptQuality(scriptQuality)
            return cached.first
        }
        val candidates = withContext(Dispatchers.IO) {
            runCatching { resolveCandidates(json, scriptQuality) }.getOrDefault(emptyList())
        }
        // Sources often return a syntactically valid but dead URL (404/403). Probe
        // each candidate and keep the first actually playable one.
        for (candidate in candidates) {
            val ok = withContext(Dispatchers.IO) { probeUrl(candidate) }
            if (!ok) continue
            scriptUrlCache[cacheKey] = candidate to System.currentTimeMillis()
            if (updatePlaybackQuality) markScriptQuality(scriptQuality)
            return candidate
        }
        if (updatePlaybackQuality) st.currentQuality = null
        return null
    }

    /** Cheap liveness probe: any 2xx/3xx response counts. */
    private fun probeUrl(url: String): Boolean = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .header("User-Agent", "Mozilla/5.0")
            .get()
            .build()
        probeHttp.newCall(request).execute().use { response ->
            response.code in 200..399
        }
    }.getOrDefault(false)


    private suspend fun resolveCandidates(songJson: String, quality: String): List<String> {
        val scripts = config.scripts.filter { it.enabled }
        if (scripts.isEmpty()) return emptyList()
        val results = NodeSourceResolver.resolve(
            context = appContext,
            sources = scripts.map { it.id to it.content },
            songJson = songJson,
            quality = quality
        ) ?: run {
            return emptyList()
        }
        return results
            .filter { !it.url.isNullOrBlank() }
            .sortedBy { it.latencyMs }
            .mapNotNull { it.url }
            .distinct()
    }

    /**
     * 播放耗时日志。曾经直接 appendText 到 /sdcard（主线程同步写盘，每次切歌 2 次），
     * 而且 Android 11+ 分区存储下基本写不进去。改为走 Logcat：零 IO，仍然可用
     * `adb logcat -s ASMusicTiming` 取到同样的信息。
     */
    private fun timingLog(line: String) {
        android.util.Log.d("ASMusicTiming", line)
    }

    private fun markScriptQuality(level: String) {
        st.currentQuality = SongQuality(AudioQuality.from(level))
    }

    /** Cache lyrics + cover of a played song so its detail page opens instantly next time. */
    /** Downloads the next queue song into the playback cache while this one plays. */
    private suspend fun prefetchNextTrack(current: Song) {
        if (st.heartMode) {
            heartStream.firstOrNull()?.let { prefetchSongCache(it) }
            return
        }
        if (queue.size <= 1) return
        val nextSong = queue.getOrNull((queueIndex + 1) % queue.size) ?: return
        if (nextSong.id == current.id) return
        prefetchSongCache(nextSong)
    }

    /** Warm the playback cache for [song] without changing what is playing. */
    private suspend fun prefetchSongCache(song: Song) {
        if (song.platform == MusicPlatform.Local || song.platformKey in st.downloadedSongKeys) return
        val quality = targetQualityLevel()
        if (player.hasCompleteCache(song.id, quality, song.sizeBytes)) return
        val url = resolveUrl(song, updatePlaybackQuality = false) ?: return
        player.prefetchToCache(song.id, quality, url)
    }

    private suspend fun prefetch(song: Song) {
        if (song.platform != MusicPlatform.Netease) return
        // 必须和 lyric() 用同一个 key：这里曾写成 "lyric:"，导致预取的歌词永远读不到，
        // 每次切歌还要多打一次歌词接口。
        val lyricKey = "lyric2:${song.id}"
        if (cache.read(lyricKey, TTL_WEEK) == null) {
            api.lyric(song.id)?.takeIf { it.isNotEmpty() }
                ?.let { cache.write(lyricKey, lyricToJson(it)) }
        }
        song.coverUrl?.let { url ->
            if (cache.image(url) == null) {
                api.image(url)?.let { cache.putImage(url, it) }
            }
        }
    }

    override fun toggle() {
        val song = st.currentSong ?: return
        // 冷启动恢复出来的歌曲还没装媒体项：按上次位置重新起播。
        if (!player.hasMediaItem()) {
            val resumeAt = st.positionMs
            start(song)
            pendingSeekMs = resumeAt
            st.positionMs = resumeAt
            return
        }
        player.toggle()
    }

    override fun pause() {
        player.pause()
        st.playing = false
    }

    override fun sendAppToBack() {
        MainActivity.instance?.moveTaskToBack(true)
    }

    override fun seek(ms: Long) {
        // ExoPlayer clamps a seek to the very end back to the last decodable sample,
        // which made the bar jump backwards. Stop just short of the end instead so the
        // track plays out normally.
        val duration = st.durationMs
        val upper = if (duration > 600L) duration - 500L else Long.MAX_VALUE
        val target = ms.coerceIn(0L, upper)
        pendingSeekMs = target
        player.seek(target)
    }

    // ---- settings / plugins ----

    override fun setServerUrl(url: String) {
        config.serverUrl = url
        st.serverUrl = config.serverUrl
    }

    override fun setDirectMode(enabled: Boolean) {
        config.directMode = enabled
        st.directMode = enabled
    }

    override fun setTodayKinds(kinds: List<PlaylistKind>) {
        val cleaned = kinds.filter { it != PlaylistKind.NewRelease }
            .ifEmpty { Fixtures.defaultTodayKinds }
        config.todayKinds = cleaned
        st.todayKinds = cleaned
    }

    override fun setCapsuleOnLeft(onLeft: Boolean) {
        config.capsuleOnLeft = onLeft
        st.capsuleOnLeft = onLeft
    }

    override fun setCapsuleCorner(corner: Float) {
        val value = corner.coerceIn(0f, 1f)
        config.capsuleCorner = value
        st.capsuleCorner = value
    }

    override fun setDetailTopStyle(style: DetailTopStyle) {
        config.detailTopStyle = style.name
        st.detailTopStyle = style
    }

    override fun setHazeHeightDp(value: Float) {
        val clamped = value.coerceIn(64f, 420f)
        config.hazeHeightDp = clamped
        st.hazeHeightDp = clamped
        if (config.hazeOpaqueDp > clamped) {
            config.hazeOpaqueDp = clamped
            st.hazeOpaqueDp = clamped
        }
    }

    override fun setHazeOpaqueDp(value: Float) {
        val clamped = value.coerceIn(64f, 320f)
        config.hazeOpaqueDp = clamped
        st.hazeOpaqueDp = clamped
    }

    override fun setHazeBlurDp(value: Float) {
        config.hazeBlurDp = value
        st.hazeBlurDp = value.coerceIn(0f, 140f)
    }

    override fun setDetailHideTabs(enabled: Boolean) {
        config.detailHideTabs = enabled
        st.detailHideTabs = enabled
    }

    override fun setHazeScrim(value: Float) {
        config.hazeScrim = value
        st.hazeScrim = value.coerceIn(0f, 1f)
    }

    override fun setUiScale(value: Float) {
        config.uiScale = value
        st.uiScale = snapUiScale(value)
    }


    override fun setWeekGoal(minutes: Int) {
        val goal = minutes.coerceIn(30, 10080)
        config.weekGoalMinutes = goal
        st.weekGoalMinutes = goal
    }

    override fun setWordByWord(enabled: Boolean) {
        config.wordByWord = enabled
        st.wordByWord = enabled
    }

    override fun setShowTranslation(enabled: Boolean) {
        config.showTranslation = enabled
        st.showTranslation = enabled
    }

    override fun setLyricGlow(value: Float) {
        config.lyricGlow = value
        st.lyricGlow = value
    }

    override fun setLyricFlow(enabled: Boolean) {
        config.lyricFlow = enabled
        st.lyricFlow = enabled
    }

    override fun setLyricSpring(value: Float) {
        config.lyricSpring = value
        st.lyricSpring = value
    }

    override fun setLyricFont(value: Float) {
        config.lyricFont = value
        st.lyricFont = value
    }

    override fun setAmllFontSize(value: Float) {
        config.amllFontSize = value
        st.amllFontSize = value
    }

    override fun setAmllFontWeight(value: Float) {
        config.amllFontWeight = value
        st.amllFontWeight = value
    }

    override fun setAmllFontFamily(value: Int) {
        config.amllFontFamily = value
        st.amllFontFamily = value
    }

    override fun setAmllMaskProfanity(value: Boolean) {
        config.amllMaskProfanity = value
        st.amllMaskProfanity = value
    }

    override fun setAmllTtmlEnabled(value: Boolean) {
        config.amllTtmlEnabled = value
        st.amllTtmlEnabled = value
    }

    override fun setAmllTtmlSource(value: String) {
        config.amllTtmlSource = value
        st.amllTtmlSource = config.amllTtmlSource
    }

    override fun setAmllFontFile(value: String) {
        config.amllFontFile = value
        st.amllFontFile = value
    }

    override fun setAmllResumeDelay(value: Float) {
        config.amllResumeDelay = value
        st.amllResumeDelay = value
    }

    override fun setPrefetchNext(value: Boolean) {
        config.prefetchNext = value
        st.prefetchNext = value
    }

    override fun setKeepAmllWarm(value: Boolean) {
        config.keepAmllWarm = value
        st.keepAmllWarm = value
    }

    override fun setPosterConfig(value: PosterConfig) {
        st.posterConfig = value
        config.posterBg = value.bg.ordinal
        config.posterBlur = value.blurLevel
        config.posterRatio = value.ratio.ordinal
        config.posterLines = value.lyricLines
        config.posterFont = value.fontScale
        config.posterTrans = value.showTranslation
        config.posterInfo = value.showInfoCard
        config.posterAvatar = value.showAvatar
        config.posterAlbum = value.showAlbum
        config.posterWatermark = value.watermark
    }

    override fun setAmllStaticBg(value: Boolean) {
        config.amllStaticBg = value
        st.amllStaticBg = value
    }

    override suspend fun likeSong(id: Long, like: Boolean): Boolean {
        if (isForeignSong(id)) return false
        val ok = runCatching { api.likeSong(id, like) }.getOrNull() == true
        if (ok) {
            st.likedIds = if (like) st.likedIds + id else st.likedIds - id
        }
        return ok
    }

    override suspend fun heartPoolSongs(): List<Song> = withContext(Dispatchers.IO) {
        if (heartPool.isEmpty()) {
            val direct = api as? NeteaseDirect
            // No playback yet (home page): seed from today's recommendation so the
            // card has something to show.
            val seedId = st.currentSong?.id
                ?: runCatching { api.dailySongs()?.firstOrNull()?.id }.getOrNull()
            val currentId = seedId
            if (direct != null && currentId != null) {
                runCatching { direct.heartRecommend(currentId) }.getOrNull().orEmpty()
                    .forEach { heartPool.addLast(it) }
            }
        }
        heartPool.toList()
    }

    override suspend fun artistAlbums(id: Long): List<Playlist> =
        runCatching { api.artistAlbums(id) }.getOrNull().orEmpty()

    override fun setHeartMode(value: Boolean) {
        config.heartMode = value
        st.heartMode = value
    }

    override fun setQqLyricEnabled(value: Boolean) {
        st.qqLyricEnabled = value
        runCatching { config.qqLyricEnabled = value }
    }

    override fun setKugouKrcEnabled(value: Boolean) {
        config.kugouKrcEnabled = value
        st.kugouKrcEnabled = value
    }

    override fun setLyricSynthWords(value: Boolean) {
        config.lyricSynthWords = value
        st.lyricSynthWords = value
    }

    override fun setLyricKeepSung(value: Boolean) {
        config.lyricKeepSung = value
        st.lyricKeepSung = value
    }

    override fun setWaitForCache(value: Boolean) {
        config.waitForCache = value
        st.waitForCache = value
    }
    override fun setTranslationFont(value: Float) {
        config.translationFont = value
        st.translationFont = value
    }

    override fun importScript(name: String, content: String): ScriptInfo? =
        persistScript(content, catalogId = "", sourceUrl = "")

    override suspend fun importScriptFromUrl(url: String, catalogId: String): ScriptInfo? {
        val text = withContext(Dispatchers.IO) { fetchScriptText(url) } ?: return null
        return withContext(Dispatchers.Main.immediate) {
            persistScript(text, catalogId = catalogId, sourceUrl = url)
        }
    }

    private fun persistScript(
        content: String,
        catalogId: String,
        sourceUrl: String
    ): ScriptInfo? {
        val info = ScriptEngine.info(content) ?: return null
        val existing = config.scripts.firstOrNull { record ->
            (catalogId.isNotBlank() && record.catalogId == catalogId) ||
                (sourceUrl.isNotBlank() && record.sourceUrl == sourceUrl) ||
                record.name == info.name
        }
        val record = existing?.copy(
            name = info.name,
            version = info.version,
            description = info.description,
            content = content,
            catalogId = catalogId,
            sourceUrl = sourceUrl
        ) ?: AppConfig.ScriptRecord(
            id = "s_${System.currentTimeMillis()}",
            name = info.name,
            version = info.version,
            description = info.description,
            enabled = true,
            content = content,
            catalogId = catalogId,
            sourceUrl = sourceUrl
        )
        config.scripts = config.scripts.filter {
            it.id != record.id &&
                it.name != record.name &&
                (catalogId.isBlank() || it.catalogId != catalogId)
        } + record
        scriptUrlCache.clear()
        refreshScripts()
        return ScriptInfo(
            record.id,
            record.name,
            record.version,
            record.description,
            record.enabled,
            record.catalogId,
            record.sourceUrl
        )
    }

    /** Downloads only HTTPS scripts. Raw GitHub URLs are retried via gh-proxy.org. */
    private fun fetchScriptText(rawUrl: String): String? {
        val url = rawUrl.trim()
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "https") return null
        val candidates = buildList {
            add(parsed.toString())
            when (parsed.host) {
                "raw.githubusercontent.com" ->
                    add("https://gh-proxy.org/" + parsed.toString().removePrefix("https://"))
                "gh-proxy.org" -> {
                    val path = parsed.encodedPath
                    if (path.startsWith("/raw.githubusercontent.com/")) {
                        val query = parsed.encodedQuery?.let { "?$it" } ?: ""
                        add("https://" + path.removePrefix("/") + query)
                    }
                }
            }
        }.distinct()
        for (candidate in candidates) {
            val text = fetchOne(candidate) ?: continue
            if (ScriptEngine.info(text) != null) return text
        }
        return null
    }

    private fun fetchOne(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleMusic/1.3.5")
            .header("Accept", "text/javascript, application/javascript, text/plain, */*")
            .build()
        scriptHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val declared = response.body?.contentLength() ?: -1L
            if (declared > MAX_SCRIPT_BYTES) return@use null
            val text = response.body?.string() ?: return@use null
            if (text.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) null else text
        }
    }.getOrNull()

    override suspend fun songStorageInfo(songId: Long): SongStorageInfo =
        withContext(Dispatchers.IO) { player.songStorageInfo(songId) }

    override fun setScriptEnabled(id: String, enabled: Boolean) {
        config.scripts = config.scripts.map { if (it.id == id) it.copy(enabled = enabled) else it }
        scriptUrlCache.clear()
        refreshScripts()
    }

    override fun removeScript(id: String) {
        config.scripts = config.scripts.filter { it.id != id }
        scriptUrlCache.clear()
        refreshScripts()
    }

    override fun loadSampleScript() {
        importScript("sample-source.js", Fixtures.SAMPLE_SCRIPT)
    }

    override fun openScriptPicker() {
        openPicker()
    }

    override fun showToast(text: String) {
        st.toast = text
    }

    private fun refreshScripts() {
        st.scripts = config.scripts.map {
            ScriptInfo(
                it.id,
                it.name,
                it.version,
                it.description,
                it.enabled,
                it.catalogId,
                it.sourceUrl
            )
        }
    }

    fun release() {
        player.release()
        scope.cancel()
    }

    private companion object {
        const val TTL_HOUR = 3_600_000L
        const val TTL_SHORT = 6 * TTL_HOUR
        const val TTL_DAY = 24 * TTL_HOUR
        const val TTL_WEEK = 7 * TTL_DAY
        const val MAX_SCRIPT_BYTES = 2_000_000L
    }
}
