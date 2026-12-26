package com.mutesee.core.source.imports

import com.mutesee.core.source.FakeTransport
import com.mutesee.core.source.http.HttpResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkImportTest {
    // ---- link recognition ----

    @Test
    fun extractsFirstUrlFromShareText() {
        assertEquals(
            "https://y.qq.com/n/ryqq/playlist/3805603854",
            LinkParsing.extractUrl("分享周杰伦的歌单《精选》https://y.qq.com/n/ryqq/playlist/3805603854 来自QQ音乐"),
        )
        assertEquals(
            "https://music.163.com/#/playlist?id=123",
            LinkParsing.extractUrl("来看 https://music.163.com/#/playlist?id=123."),
        )
        assertEquals(
            "https://music.163.com/playlist?id=123",
            LinkParsing.extractUrl("(https://music.163.com/playlist?id=123)"),
        )
        assertNull(LinkParsing.extractUrl("复制这段话打开 App，没有链接"))
    }

    @Test
    fun recognizesPlatformsAndDirectTargets() {
        assertEquals(ImportPlatform.WY, LinkParsing.platformOf("https://music.163.com/playlist?id=1"))
        assertEquals(ImportPlatform.TX, LinkParsing.platformOf("https://y.qq.com/n/ryqq/playlist/1"))
        assertEquals(ImportPlatform.KG, LinkParsing.platformOf("https://www.kugou.com/yy/special/single/1.html"))
        assertEquals(ImportPlatform.KW, LinkParsing.platformOf("https://www.kuwo.cn/playlist_detail/1"))
        assertEquals(ImportPlatform.QS, LinkParsing.platformOf("https://music.douyin.com/qishui/share/track?track_id=1"))
        assertNull(LinkParsing.platformOf("https://example.com/playlist?id=1"))

        assertEquals(
            LinkTarget.Direct(ImportPlatform.WY, ImportKind.PLAYLIST, "123"),
            LinkParsing.parse("https://music.163.com/playlist?id=123"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.WY, ImportKind.PLAYLIST, "123"),
            LinkParsing.parse("https://music.163.com/#/playlist?id=123"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.WY, ImportKind.PLAYLIST, "19723756"),
            LinkParsing.parse("https://music.163.com/discover/toplist?id=19723756"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.WY, ImportKind.TRACK, "456"),
            LinkParsing.parse("https://y.music.163.com/m/song?id=456&userid=1"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.TX, ImportKind.PLAYLIST, "3805603854"),
            LinkParsing.parse("https://y.qq.com/n/ryqq/playlist/3805603854"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.TX, ImportKind.PLAYLIST, "99"),
            LinkParsing.parse("https://i.y.qq.com/n2/m/share/details/taoge.html?id=99"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.TX, ImportKind.TRACK, "0039MnYb0qxYhV"),
            LinkParsing.parse("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KG, ImportKind.PLAYLIST, "709458"),
            LinkParsing.parse("https://www.kugou.com/yy/special/single/709458.html"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KG, ImportKind.PLAYLIST, "123"),
            LinkParsing.parse("https://m.kugou.com/plist/list/123"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KG, ImportKind.TRACK, "hd74i75"),
            LinkParsing.parse("https://www.kugou.com/mixsong/hd74i75.html"),
        )
        assertEquals(
            LinkTarget.Direct(
                ImportPlatform.KG,
                ImportKind.TRACK,
                "AC02FA4308AFF9229FDF82B2C068AF15",
                hash = "AC02FA4308AFF9229FDF82B2C068AF15",
            ),
            LinkParsing.parse("https://www.kugou.com/song/#hash=AC02FA4308AFF9229FDF82B2C068AF15"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KW, ImportKind.PLAYLIST, "280301309"),
            LinkParsing.parse("https://www.kuwo.cn/playlist_detail/280301309"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KW, ImportKind.PLAYLIST, "280301309"),
            LinkParsing.parse("https://m.kuwo.cn/newh5app/playlist_detail/280301309"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.KW, ImportKind.TRACK, "211090702"),
            LinkParsing.parse("https://www.kuwo.cn/play_detail/211090702"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.QS, ImportKind.TRACK, "7167147048196638721"),
            LinkParsing.parse("https://music.douyin.com/qishui/share/track?track_id=7167147048196638721&sec_sharer_id=x"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.QS, ImportKind.PLAYLIST, "7483742879434457125"),
            LinkParsing.parse("https://www.qishui.com/share/playlist?playlist_id=7483742879434457125"),
        )
        assertEquals(
            LinkTarget.Direct(ImportPlatform.QS, ImportKind.TRACK, "123"),
            LinkParsing.parse("https://m.douyin.com/qishui/song/123"),
        )
    }

    @Test
    fun shortLinksAndUnsupportedKinds() {
        assertEquals(LinkTarget.Short(ImportPlatform.WY), LinkParsing.parse("https://163cn.tv/abc"))
        assertEquals(LinkTarget.Short(ImportPlatform.TX), LinkParsing.parse("https://c6.y.qq.com/base/fcgi-bin/u?__=abc"))
        assertEquals(LinkTarget.Short(ImportPlatform.KG), LinkParsing.parse("https://t1.kugou.com/song.html?id=abc"))
        assertEquals(LinkTarget.Short(ImportPlatform.QS), LinkParsing.parse("https://qishui.douyin.com/s/iCYTapG6"))
        assertEquals(LinkTarget.Unsupported(ImportPlatform.WY), LinkParsing.parse("https://music.163.com/album?id=1"))
        assertEquals(
            LinkTarget.Unsupported(ImportPlatform.TX),
            LinkParsing.parse("https://y.qq.com/n/ryqq/albumDetail/123"),
        )
        assertEquals(LinkTarget.Unsupported(ImportPlatform.KW), LinkParsing.parse("https://www.kuwo.cn/album_detail/1"))
    }

    @Test
    fun looksSupportedOnlyForImportableLinks() {
        assertTrue(LinkParsing.looksSupported("分享歌单 https://music.163.com/playlist?id=123 来听"))
        assertTrue(LinkParsing.looksSupported("https://qishui.douyin.com/s/iCYTapG6"))
        assertFalse(LinkParsing.looksSupported("周杰伦 - 晴天\n林俊杰 - 江南"))
        assertFalse(LinkParsing.looksSupported("https://example.com/song/1"))
        assertFalse(LinkParsing.looksSupported("https://music.163.com/album?id=1"))
    }

    // ---- pure parsers ----

    @Test
    fun parsesWyPlaylistAndSongs() {
        val playlist = ImportParsers.parseWyPlaylist(
            """{"code":200,"playlist":{"name":"热歌榜","coverImgUrl":"http://p1.music.126.net/cover.jpg","trackCount":3,"trackIds":[{"id":1},{"id":2}],"tracks":[{"id":1,"name":"晴天","duration":269000,"artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美","picUrl":"http://p4.music.126.net/a.jpg"}}]}}""",
        )
        assertEquals("热歌榜", playlist.title)
        assertEquals("https://p1.music.126.net/cover.jpg", playlist.coverUrl)
        assertEquals(listOf("1", "2"), playlist.trackIds)
        assertEquals(1, playlist.tracks.size)
        assertEquals(3, playlist.totalCount)
        val song = playlist.tracks[0]
        assertEquals("wy", song.source)
        assertEquals("1", song.rid)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals("叶惠美", song.album)
        assertEquals("https://p4.music.126.net/a.jpg", song.pic)
        assertEquals(269.0, song.durationSeconds!!, 0.001)
        assertEquals("4:29", song.duration)

        val songs = ImportParsers.parseWySongs(
            """{"code":200,"songs":[{"id":186016,"name":"晴天","duration":269000,"artists":[{"name":"周杰伦"},{"name":"A"}],"album":{"name":"叶惠美","picUrl":"http://p4.music.126.net/a.jpg"}}]}""",
        )
        assertEquals(1, songs.size)
        assertEquals("周杰伦/A", songs[0].artist)

        assertEquals(ImportFailure.INVALID_LINK, failureOf { ImportParsers.parseWyPlaylist("""{"code":404}""") })
        assertEquals(ImportFailure.PRIVATE, failureOf { ImportParsers.parseWyPlaylist("""{"code":401}""") })
        assertEquals(ImportFailure.SERVER, failureOf { ImportParsers.parseWyPlaylist("""{"code":-462}""") })
    }

    @Test
    fun parsesTxPlaylistAndSong() {
        val playlist = ImportParsers.parseTxPlaylist(
            """{"code":0,"data":{"cdlist":[{"dissname":"精选","logo":"http://qpic.y.qq.com/cover","songnum":2,"songlist":[{"songmid":"AAA","songname":"恒星","singer":[{"name":"周杰伦"},{"name":"吴建豪"}],"albumname":"专辑A","albummid":"001","interval":287},{"songmid":"BBB","songname":"晴天","singer":[{"name":"周杰伦"}],"albumname":"叶惠美","albummid":"002","interval":269}]}]}}""",
        )
        assertEquals("精选", playlist.title)
        assertEquals("https://qpic.y.qq.com/cover", playlist.coverUrl)
        assertEquals(2, playlist.total)
        assertEquals(2, playlist.songs.size)
        assertEquals("周杰伦/吴建豪", playlist.songs[0].artist)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000001.jpg", playlist.songs[0].pic)
        assertEquals("AAA", playlist.songs[0].rid)
        assertEquals("4:47", playlist.songs[0].duration)

        val song = ImportParsers.parseTxSong(
            """{"code":0,"req":{"code":0,"data":{"track_info":{"id":97773,"mid":"0039MnYb0qxYhV","name":"晴天","title":"晴天","interval":269,"singer":[{"name":"周杰伦","mid":"0025NhlN2yWrP4"}],"album":{"name":"叶惠美","mid":"000MkMni19ClKG"}}}}}""",
        )
        assertEquals("0039MnYb0qxYhV", song.rid)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals("叶惠美", song.album)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000000MkMni19ClKG.jpg", song.pic)
        assertEquals(269.0, song.durationSeconds!!, 0.001)

        assertEquals(ImportFailure.PRIVATE, failureOf { ImportParsers.parseTxPlaylist("""{"code":0,"data":{"cdlist":[]}}""") })
        assertEquals(
            ImportFailure.INVALID_LINK,
            failureOf { ImportParsers.parseTxSong("""{"code":0,"req":{"code":404}}""") },
        )
    }

    @Test
    fun parsesKgPlaylistSongPageAndInfo() {
        val page = ImportParsers.parseKgSpecial(
            """{"status":1,"data":{"total":2,"info":[{"hash":"112F7684f4d115b1472ccd1d82d38e2b","filename":"Alyssa Reid - Tomorrow","duration":234},{"hash":"AC02FA4308AFF9229FDF82B2C068AF15","filename":"纯音乐","duration":180}]}}""",
        )
        assertEquals(2, page.total)
        assertEquals("Alyssa Reid", page.songs[0].artist)
        assertEquals("Tomorrow", page.songs[0].name)
        assertEquals("112F7684F4D115B1472CCD1D82D38E2B", page.songs[0].rid)
        assertEquals("", page.songs[1].artist)
        assertEquals("纯音乐", page.songs[1].name)

        val info = ImportParsers.parseKgSpecialInfo(
            """{"status":1,"data":{"specialname":"英语歌单","imgurl":"http://imge.kugou.com/soft/collection/{size}/a.jpg"}}""",
        )
        assertEquals("英语歌单", info.title)
        assertEquals("https://imge.kugou.com/soft/collection/400/a.jpg", info.coverUrl)

        val mixHtml =
            """<script>var dataFromSmarty = [{"hash":"AC02FA4308AFF9229FDF82B2C068AF15","timelength":234631,"audio_name":"Masetti - Our Own Heaven","author_name":"Masetti","song_name":"Our Own Heaven","album_id":650082,"encode_album_audio_id":"hd74i75"}],//当前页面歌曲信息</script>"""
        val mixSong = ImportParsers.parseKgMixSong(mixHtml, "hd74i75")
        assertEquals("AC02FA4308AFF9229FDF82B2C068AF15", mixSong.rid)
        assertEquals("Our Own Heaven", mixSong.name)
        assertEquals("Masetti", mixSong.artist)
        assertEquals(234.631, mixSong.durationSeconds!!, 0.001)
        assertEquals("3:55", mixSong.duration)

        val shareHtml = """<script>window.__DATA__={"hash":"AC02FA4308AFF9229FDF82B2C068AF15","audio_name":"A - B"}</script>"""
        assertEquals("AC02FA4308AFF9229FDF82B2C068AF15", ImportParsers.parseKgShareHash(shareHtml))

        val songInfo = ImportParsers.parseKgSongInfo(
            """{"status":1,"data":{"filename":"Masetti - Our Own Heaven","songname":"Our Own Heaven","singername":"Masetti","imgurl":"http://singerimg.kugou.com/uploadpic/{size}/a.jpg","duration":234}}""",
            "ac02fa4308aff9229fdf82b2c068af15",
        )
        assertEquals("AC02FA4308AFF9229FDF82B2C068AF15", songInfo.rid)
        assertEquals("Masetti", songInfo.artist)
        assertEquals("https://singerimg.kugou.com/uploadpic/400/a.jpg", songInfo.pic)
        assertEquals(234.0, songInfo.durationSeconds!!, 0.001)

        assertEquals(ImportFailure.INVALID_LINK, failureOf { ImportParsers.parseKgSpecial("""{"status":0}""") })
        assertEquals(ImportFailure.PARSE, failureOf { ImportParsers.parseKgMixSong("<html></html>", "x") })
    }

    @Test
    fun parsesKwPlaylistAndSong() {
        val page = ImportParsers.parseKwPlaylistPage(
            """{"code":200,"data":{"name":"摇滚","img700":"http://img1.kuwo.cn/cover.jpg","total":3,"musicList":[{"rid":101,"name":"Break","artist":"Avril","album":"Love Sux","duration":111,"pic":"http://img3.kuwo.cn/a.jpg"}]}}""",
        )
        assertEquals("摇滚", page.title)
        assertEquals("https://img1.kuwo.cn/cover.jpg", page.coverUrl)
        assertEquals(3, page.total)
        assertEquals("101", page.songs[0].rid)
        assertEquals("1:51", page.songs[0].duration)
        assertEquals("https://img3.kuwo.cn/a.jpg", page.songs[0].pic)

        val song = ImportParsers.parseKwSong(
            """{"code":200,"data":{"rid":211090702,"name":"Break Of A Heartache","artist":"Avril Lavigne","album":"Love Sux","duration":111,"albumpic":"http://img3.kuwo.cn/a.jpg"}}""",
        )
        assertEquals("211090702", song.rid)
        assertEquals("Break Of A Heartache", song.name)
        assertEquals("Avril Lavigne", song.artist)
        assertEquals("Love Sux", song.album)

        assertEquals(ImportFailure.INVALID_LINK, failureOf { ImportParsers.parseKwSong("""{"code":-1}""") })
    }

    @Test
    fun parsesQsTrackPageWithNestedBraces() {
        val html =
            """<html><body><script data-script-src="modern-inline">window._ROUTER_DATA = {"loaderData":{"track_page":{"track_id":"716","audioWithLyricsOption":{"status_code":0,"track_id":"716","trackName":"Levitating {Remix}","artistName":"The New Fantations","duration":205.193,"coverURL":"https://p3-luna.douyinpic.com/img/a.jpg","album_id":"9","trackInfo":{"id":"716","name":"Levitating {Remix}","album":{"id":"9","name":"Girls, Girls, Girls"},"artists":[{"name":"The New Fantations"}]}}}}}</script></body></html>"""
        val result = ImportParsers.parseQsPage(html, "https://music.douyin.com/qishui/share/track?track_id=716")
        assertEquals(ImportPlatform.QS, result.platform)
        assertEquals(ImportKind.TRACK, result.kind)
        assertEquals("Levitating {Remix}", result.title)
        assertEquals(1, result.songs.size)
        val song = result.songs[0]
        assertEquals("716", song.rid)
        assertEquals("The New Fantations", song.artist)
        assertEquals("Girls, Girls, Girls", song.album)
        assertEquals(205.193, song.durationSeconds!!, 0.001)
        assertEquals("3:25", song.duration)
        assertEquals("https://p3-luna.douyinpic.com/img/a.jpg", song.pic)

        val errorHtml =
            """<script>window._ROUTER_DATA = {"loaderData":{"track_page":{"happenError":true,"audioWithLyricsOption":null}}}</script>"""
        assertEquals(ImportFailure.INVALID_LINK, failureOf { ImportParsers.parseQsPage(errorHtml, "u") })
        assertEquals(ImportFailure.PARSE, failureOf { ImportParsers.parseQsPage("<html>nothing</html>", "u") })
    }

    @Test
    fun parsesQsPlaylistPage() {
        val html =
            """<script>window._ROUTER_DATA = {"loaderData":{"playlist_page":{"playlistInfo":{"id":"748","title":"民谣神曲","url_cover":{"uri":"tos-cn-i/abc","urls":["https://p3-luna.douyinpic.com/img/"]},"count_tracks":2},"medias":[{"type":"track","entity":{"track":{"id":"708","name":"理想三旬","artists":[{"name":"陈鸿宇"}],"duration":210860,"album":{"name":"浓烟下的诗歌电台","url_cover":{"uri":"tos-cn-v/def","urls":["https://p3-luna.douyinpic.com/img/"]}}}}},{"type":"track","entity":{"track":{"id":"709","name":"无封面","artists":[{"name":"歌手"}],"duration":200000,"album":{"name":""}}}}],"audioWithLyricsOptionList":[]}}}</script>"""
        val result = ImportParsers.parseQsPage(html, "https://www.qishui.com/share/playlist?playlist_id=748")
        assertEquals(ImportKind.PLAYLIST, result.kind)
        assertEquals("民谣神曲", result.title)
        assertEquals("https://p3-luna.douyinpic.com/img/tos-cn-i/abc~c5_375x375.jpg", result.coverUrl)
        assertEquals(2, result.songs.size)
        assertEquals(2, result.totalCount)
        val first = result.songs[0]
        assertEquals("708", first.rid)
        assertEquals("陈鸿宇", first.artist)
        assertEquals("浓烟下的诗歌电台", first.album)
        assertEquals(210.86, first.durationSeconds!!, 0.001)
        assertEquals("3:31", first.duration)
        assertEquals("https://p3-luna.douyinpic.com/img/tos-cn-v/def~c5_375x375.jpg", first.pic)
        assertEquals(result.coverUrl, result.songs[1].pic)
        assertEquals(200.0, result.songs[1].durationSeconds!!, 0.001)
    }

    // ---- importer flow with fake transport ----

    private val qsTrackHtml =
        """<script>window._ROUTER_DATA = {"loaderData":{"track_page":{"audioWithLyricsOption":{"status_code":0,"track_id":"716","trackName":"Levitating","artistName":"The New Fantations","duration":205.193,"coverURL":"https://p3-luna.douyinpic.com/img/a.jpg","trackInfo":{"album":{"name":"Girls, Girls, Girls"}}}}}}</script>"""

    private val wyPlaylistFull =
        """{"code":200,"playlist":{"name":"热歌榜","coverImgUrl":"http://p1.music.126.net/cover.jpg","trackCount":2,"trackIds":[{"id":1},{"id":2}],"tracks":[{"id":1,"name":"晴天","duration":269000,"artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美","picUrl":"http://p4.music.126.net/a.jpg"}},{"id":2,"name":"稻香","duration":223000,"artists":[{"name":"周杰伦"}],"album":{"name":"魔杰座","picUrl":"http://p4.music.126.net/b.jpg"}}]}}"""

    @Test
    fun importsQsShortLinkByFollowingRedirect() {
        val transport = FakeTransport { req ->
            when {
                req.url.startsWith("https://qishui.douyin.com/s/") ->
                    HttpResponse(302, "", mapOf("Location" to "https://music.douyin.com/qishui/share/track?track_id=716&sec_sharer_id=abc"))
                req.url.startsWith("https://www.qishui.com/share/track?track_id=716") ->
                    HttpResponse(200, qsTrackHtml)
                else -> HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("复制打开 https://qishui.douyin.com/s/iCYTapG6，听好歌") }
        assertEquals(ImportPlatform.QS, result.platform)
        assertEquals(ImportKind.TRACK, result.kind)
        assertEquals("Levitating", result.title)
        assertEquals(1, result.totalCount)
        assertFalse(result.truncated)
        val first = transport.requests.first()
        assertTrue(first.url.startsWith("https://qishui.douyin.com/s/"))
        assertFalse(first.followRedirects)
        assertTrue(transport.requests.any { it.url == "https://www.qishui.com/share/track?track_id=716" && it.followRedirects })
    }

    @Test
    fun rejectsAfterTooManyRedirects() {
        val transport = FakeTransport { HttpResponse(302, "", mapOf("location" to "https://qishui.douyin.com/s/loop")) }
        assertEquals(ImportFailure.INVALID_LINK, importFailure("https://qishui.douyin.com/s/start", transport))
        assertEquals(5, transport.requests.size)
    }

    @Test
    fun retriesWyRiskControlOnce() {
        var playlistCalls = 0
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/api/v6/playlist/detail") -> {
                    playlistCalls++
                    if (playlistCalls == 1) HttpResponse(200, """{"code":-462}""") else HttpResponse(200, wyPlaylistFull)
                }
                else -> HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("https://music.163.com/playlist?id=3778678") }
        assertEquals(2, playlistCalls)
        assertEquals("热歌榜", result.title)
        assertEquals(2, result.songs.size)
        assertEquals("https://p1.music.126.net/cover.jpg", result.coverUrl)
        assertTrue(transport.requests.first().headers["Referer"] == "https://music.163.com/")
    }

    @Test
    fun fillsMissingWyTracksFromIds() {
        val partialPlaylist =
            """{"code":200,"playlist":{"name":"飙升榜","trackCount":2,"trackIds":[{"id":1},{"id":2}],"tracks":[{"id":1,"name":"晴天","duration":269000,"artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美"}}]}}"""
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/api/v6/playlist/detail") -> HttpResponse(200, partialPlaylist)
                req.url.contains("/api/song/detail?ids=%5B1,2%5D") -> HttpResponse(
                    200,
                    """{"code":200,"songs":[{"id":1,"name":"晴天","duration":269000,"artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美"}},{"id":2,"name":"稻香","duration":223000,"artists":[{"name":"周杰伦"}],"album":{"name":"魔杰座"}}]}""",
                )
                else -> HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("https://music.163.com/playlist?id=19723756") }
        assertEquals(listOf("1", "2"), result.songs.map { it.rid })
        assertEquals(2, result.totalCount)
    }

    @Test
    fun importsTxSongViaPost() {
        val transport = FakeTransport { req ->
            if (req.url == "https://u.y.qq.com/cgi-bin/musicu.fcg" && req.method == "POST" && req.body!!.contains("0039MnYb0qxYhV")) {
                HttpResponse(
                    200,
                    """{"code":0,"req":{"code":0,"data":{"track_info":{"mid":"0039MnYb0qxYhV","name":"晴天","interval":269,"singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美","mid":"000MkMni19ClKG"}}}}}""",
                )
            } else {
                HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV") }
        assertEquals(ImportPlatform.TX, result.platform)
        assertEquals(ImportKind.TRACK, result.kind)
        assertEquals("晴天", result.title)
        assertEquals("4:29", result.songs[0].duration)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun mapsHttpErrorsAndEmptyPlaylists() {
        val notFound = FakeTransport { HttpResponse(404, "") }
        assertEquals(ImportFailure.INVALID_LINK, importFailure("https://www.kugou.com/mixsong/missing.html", notFound))

        val failing = FakeTransport { HttpResponse(500, "") }
        assertEquals(ImportFailure.SERVER, importFailure("https://www.kuwo.cn/play_detail/1", failing))
        assertEquals(2, failing.requests.size)

        val empty = FakeTransport { HttpResponse(200, """{"code":0,"data":{"cdlist":[{"dissname":"空","songnum":0,"songlist":[]}]}}""") }
        assertEquals(ImportFailure.EMPTY, importFailure("https://y.qq.com/n/ryqq/playlist/1", empty))

        val private = FakeTransport { HttpResponse(200, """{"code":0,"data":{"cdlist":[]}}""") }
        assertEquals(ImportFailure.PRIVATE, importFailure("https://y.qq.com/n/ryqq/playlist/1", private))
    }

    @Test
    fun capsImportedSongsAndReportsTotal() {
        val transport = FakeTransport {
            HttpResponse(
                200,
                """{"code":0,"data":{"cdlist":[{"dissname":"三首","logo":"http://qpic.y.qq.com/c","songnum":3,"songlist":[{"songmid":"A","songname":"一","singer":[{"name":"X"}],"interval":200},{"songmid":"B","songname":"二","singer":[{"name":"Y"}],"interval":200},{"songmid":"C","songname":"三","singer":[{"name":"Z"}],"interval":200}]}]}}""",
            )
        }
        val result = runBlocking { LinkImporter(transport, maxSongs = 2).importFromText("https://y.qq.com/n/ryqq/playlist/1") }
        assertEquals(2, result.songs.size)
        assertEquals(3, result.totalCount)
        assertTrue(result.truncated)
    }

    @Test
    fun followsKuwoPaginationUntilTotal() {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("pn=1") -> HttpResponse(
                    200,
                    """{"code":200,"data":{"name":"摇滚","img700":"http://img1.kuwo.cn/cover.jpg","total":3,"musicList":[{"rid":1,"name":"一","artist":"A","duration":100},{"rid":2,"name":"二","artist":"B","duration":100}]}}""",
                )
                req.url.contains("pn=2") -> HttpResponse(
                    200,
                    """{"code":200,"data":{"name":"","total":3,"musicList":[{"rid":3,"name":"三","artist":"C","duration":100}]}}""",
                )
                else -> HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("https://www.kuwo.cn/playlist_detail/280301309") }
        assertEquals(listOf("1", "2", "3"), result.songs.map { it.rid })
        assertEquals("摇滚", result.title)
        assertEquals(3, result.totalCount)
        assertEquals("https://img1.kuwo.cn/cover.jpg", result.coverUrl)
        assertTrue(transport.requests.any { it.url.contains("pn=2") })
    }

    @Test
    fun importsKgPlaylistWithInfoAndPaging() {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/special/info") -> HttpResponse(
                    200,
                    """{"status":1,"data":{"specialname":"英语歌单","imgurl":"http://imge.kugou.com/{size}/a.jpg"}}""",
                )
                req.url.contains("/special/song") && req.url.contains("page=1") -> HttpResponse(
                    200,
                    """{"status":1,"data":{"total":1,"info":[{"hash":"AC02FA4308AFF9229FDF82B2C068AF15","filename":"Masetti - Our Own Heaven","duration":234}]}}""",
                )
                else -> HttpResponse(404, "")
            }
        }
        val result = runBlocking { LinkImporter(transport).importFromText("https://www.kugou.com/yy/special/single/709458.html") }
        assertEquals(ImportPlatform.KG, result.platform)
        assertEquals("英语歌单", result.title)
        assertEquals("https://imge.kugou.com/400/a.jpg", result.coverUrl)
        assertEquals(1, result.songs.size)
        assertEquals("Masetti", result.songs[0].artist)
    }

    @Test
    fun rejectsUnsupportedAndNoLinkInputs() {
        val neverCalled = FakeTransport { throw AssertionError("network must not be touched") }
        assertEquals(ImportFailure.NO_LINK, importFailure("只有文字没有链接", neverCalled))
        assertEquals(ImportFailure.UNSUPPORTED_PLATFORM, importFailure("https://example.com/playlist?id=1", neverCalled))
        assertEquals(ImportFailure.UNSUPPORTED_LINK, importFailure("https://y.qq.com/n/ryqq/albumDetail/123", neverCalled))
        assertTrue(neverCalled.requests.isEmpty())
    }

    private fun importFailure(text: String, transport: FakeTransport, maxSongs: Int = 500): ImportFailure? =
        try {
            runBlocking { LinkImporter(transport, maxSongs).importFromText(text) }
            null
        } catch (e: ImportException) {
            assertNotNull(e.failure)
            e.failure
        }

    private fun failureOf(block: () -> Unit): ImportFailure? =
        try {
            block()
            null
        } catch (e: ImportException) {
            e.failure
        }
}
