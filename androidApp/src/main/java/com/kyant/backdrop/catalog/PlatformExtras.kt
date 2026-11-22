package com.kyant.backdrop.catalog

import com.kyant.backdrop.catalog.appstore.music.CommentItem
import com.kyant.backdrop.catalog.appstore.music.LyricLine
import java.net.URLEncoder

/**
 * QQ / 酷狗 的歌词与评论适配（M7/T17）。
 *
 * 全部走内置 Node 服务（127.0.0.1），不额外引入依赖：
 *  - QQ 歌词：上游 getLyric 返回 LRC 文本；
 *  - 酷狗歌词：复用项目自带的 KugouKrc（KRC 逐字，按歌名/歌手/时长检索）；
 *  - 酷狗评论：上游 comment/music?mixsongid=。
 *
 * QQ 评论接口上游已失效（返回 Don't have id or rootcommentid），暂不支持。
 */
internal object PlatformExtras {

    suspend fun qqLyrics(songmid: String): List<LyricLine> {
        if (songmid.isBlank()) return emptyList()
        val json = NodeHttp.get("http://127.0.0.1:32124/getLyric?songmid=" + encode(songmid))
            ?: return emptyList()
        val lrc = json.optJSONObject("response")?.optString("lyric").orEmpty()
        return parseLrc(lrc)
    }

    suspend fun kugouComments(mixSongId: String, limit: Int = 20): List<CommentItem> {
        if (mixSongId.isBlank()) return emptyList()
        val url = "http://127.0.0.1:32125/comment/music?mixsongid=" + encode(mixSongId) +
            "&page=1&pagesize=" + limit
        val json = NodeHttp.get(url) ?: return emptyList()
        val list = json.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<CommentItem>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val content = o.optString("content")
            if (content.isBlank()) continue
            out += CommentItem(
                id = o.optLong("id", 0L),
                user = o.optString("user_name").ifBlank { "酷狗用户" },
                avatarUrl = o.optString("user_pic").takeIf { it.isNotBlank() },
                content = content,
                liked = o.optJSONObject("like")?.optInt("count", 0) ?: 0,
                time = o.optString("addtime")
            )
        }
        return out
    }

    /** 极简 LRC 解析：只取 [mm:ss.xx] 时间轴与文本，够详情页逐行高亮用。 */
    private fun parseLrc(text: String): List<LyricLine> {
        if (text.isBlank()) return emptyList()
        val lines = ArrayList<LyricLine>()
        text.split('\n').forEach { raw ->
            val line = raw.trim()
            if (line.length < 4 || line[0] != '[') return@forEach
            val close = line.indexOf(']')
            if (close <= 1) return@forEach
            val body = line.substring(close + 1).trim()
            if (body.isEmpty()) return@forEach
            val parts = line.substring(1, close).split(':', '.')
            if (parts.size < 2) return@forEach
            val minute = parts[0].toLongOrNull() ?: return@forEach
            val second = parts[1].toLongOrNull() ?: return@forEach
            val frac = parts.getOrNull(2)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
            lines += LyricLine(minute * 60_000L + second * 1000L + frac, body)
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
