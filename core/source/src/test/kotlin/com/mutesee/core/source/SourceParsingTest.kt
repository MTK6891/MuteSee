package com.mutesee.core.source

import com.mutesee.core.source.sources.BiliSource
import com.mutesee.core.source.sources.KgSource
import com.mutesee.core.source.sources.KwSource
import com.mutesee.core.source.sources.MgSource
import com.mutesee.core.source.sources.QsSource
import com.mutesee.core.source.sources.TxSource
import com.mutesee.core.source.sources.WySource
import com.mutesee.core.source.util.long
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.str
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SourceParsingTest {
    @Test
    fun kwParsesSearchItemAndQualities() = runBlocking {
        val transport = FakeTransport {
            jsonResponse(
                """{"abslist":[{"MUSICRID":"MUSIC_12345","N_MINFO":"level:standard,bitrate:320,format:mp3,size:8.5;level:flac,bitrate:2000,format:flac,size:30.2;","SONGNAME":"晴天","ARTIST":"A&B","ALBUM":"叶惠美","web_albumpic_short":"abc_120.jpg","DURATION":245}],"TOTAL":"123"}""",
            )
        }
        val result = KwSource(transport).search("晴天")
        assertEquals("kw", result.source)
        assertEquals("kw-public-search", result.method)
        assertEquals(123L, result.total)
        assertEquals(1, result.count)
        val item = result.items.single()
        assertEquals("12345", item.rid)
        assertEquals("晴天", item.name)
        assertEquals("A、B", item.artist)
        assertEquals("https://img4.kuwo.cn/star/albumcover/abc_800.jpg", item.pic)
        assertEquals("4:05", item.duration)
        assertEquals(245.0, item.durationSeconds)
        assertEquals(listOf("exhigh", "lossless"), item.quality.map { it.level })
        assertEquals("8.50 MB (约)", item.quality[0].size)
        assertEquals("30.20 MB (约)", item.quality[1].size)
        assertEquals("flac", item.quality[1].format)
    }

    @Test
    fun kgParsesSearchItemAndErrors() = runBlocking {
        val transport = FakeTransport {
            jsonResponse(
                """{"error_code":0,"data":{"total":5,"lists":[{"FileHash":"abc123","SongName":"A&amp;B","Singers":[{"name":"X"},{"singerName":"Y"}],"AlbumName":"Alb","Img":"https://img/{size}.jpg","Duration":180,"FileSize":1024,"HQFileSize":2048,"SQFileSize":0,"HQFileHash":"hq1","Audioid":99}]}}""",
            )
        }
        val result = KgSource(transport).search("晴天")
        val item = result.items.single()
        assertEquals("ABC123", item.rid)
        assertEquals("A&B", item.name)
        assertEquals("X / Y", item.artist)
        assertEquals("https://img/240.jpg", item.pic)
        assertEquals("3:00", item.duration)
        assertEquals(listOf("standard", "exhigh"), item.quality.map { it.level })
        assertEquals("1.00 KB", item.quality[0].size)
        assertEquals("hq1", item.extra.str("hqHash"))
        assertEquals(99L, item.extra.long("audioId"))

        val failing = FakeTransport { jsonResponse("""{"error_code":-1,"error_msg":"bad"}""") }
        val err = runCatching { runBlocking { KgSource(failing).search("x") } }.exceptionOrNull() as SourceException
        assertEquals("KG_SEARCH_FAILED", err.code)
    }

    @Test
    fun wyParsesEapiSearchAndSendsEncryptedBody() = runBlocking {
        val transport = FakeTransport { req ->
            assertTrue(req.url.contains("interface.music.163.com/eapi/batch"))
            assertTrue(req.body!!.startsWith("params="))
            assertTrue(req.headers["Cookie"]!!.contains("os=pc"))
            jsonResponse(
                """{"result":{"songCount":42,"songs":[{"id":1001,"name":"晴天","ar":[{"name":"周杰伦"}],"al":{"name":"叶惠美","picUrl":"http://p1.music.126.net/a.jpg"},"dt":269000,"l":{"size":1024},"h":{"size":2048},"sq":{"size":4096},"privilege":{"maxBrLevel":"hires","maxbr":999}}]}}""",
            )
        }
        val result = WySource(transport).search("晴天")
        assertEquals(42L, result.total)
        val item = result.items.single()
        assertEquals("1001", item.rid)
        assertEquals("周杰伦", item.artist)
        assertEquals("叶惠美", item.album)
        assertEquals("http://p1.music.126.net/a.jpg?param=300y300", item.pic)
        assertEquals("4:29", item.duration)
        assertEquals(269.0, item.durationSeconds)
        assertEquals(listOf("standard", "exhigh", "lossless"), item.quality.map { it.level })
        assertEquals(999L, item.extra.obj("privilege").long("maxbr"))
    }

    @Test
    fun wyFallsBackToTypedEndpointThenFailsWithCode() = runTestWithVirtualDelay {
        val transport = FakeTransport { req ->
            val body = req.body ?: ""
            // First three eapi calls get blocked; the typed fallback returns an empty payload.
            jsonResponse("""{"message":"blocked"}""")
        }
        val err = runCatching { WySource(transport).search("晴天") }.exceptionOrNull() as SourceException
        assertEquals("WY_SEARCH_FAILED", err.code)
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun wyTypedFallbackMapsSongs() = runTestWithVirtualDelay {
        var call = 0
        val transport = FakeTransport {
            call++
            if (call <= 3) {
                jsonResponse("""{"message":"blocked"}""")
            } else {
                jsonResponse("""{"data":{"resources":[{"id":77,"name":"晴天","ar":[{"name":"周杰伦"}],"al":{"name":"叶惠美","picUrl":"p.jpg"},"duration":269000}]}}""")
            }
        }
        val result = WySource(transport).search("晴天")
        assertEquals("wy-eapi-typed", result.method)
        assertEquals("77", result.items.single().rid)
        assertEquals("4:29", result.items.single().duration)
    }

    @Test
    fun txParsesDesktopSearch() = runBlocking {
        val transport = FakeTransport { req ->
            assertTrue(req.url.contains("u.y.qq.com/cgi-bin/musicu.fcg"))
            jsonResponse(
                """{"code":0,"req_0":{"code":0,"data":{"body":{"song":{"totalnum":12,"list":[{"mid":"mid1","name":"<em>晴天</em>","singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美","mid":"alb1"},"interval":269,"file":{"size":[{"type":128,"size":4096},{"type":"flac","size":8192}]}}]}}}}}""",
            )
        }
        val result = TxSource(transport).search("晴天")
        assertEquals(12L, result.total)
        assertEquals("tx-musicu-desktop", result.method)
        val item = result.items.single()
        assertEquals("mid1", item.rid)
        assertEquals("晴天", item.name)
        assertEquals("叶惠美", item.album)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000alb1.jpg", item.pic)
        assertEquals(listOf("standard", "lossless"), item.quality.map { it.level })
        assertEquals("4.00 KB", item.quality[0].size)
        assertEquals("8.00 KB", item.quality[1].size)
    }

    @Test
    fun txFallsBackToProxyWhenMusicuFails() = runBlocking {
        val transport = FakeTransport { req ->
            if (req.url.contains("u.y.qq.com")) {
                jsonResponse("""{"code":-1,"req_0":{"code":-1}}""")
            } else {
                assertTrue(req.url.startsWith("https://proxy.test/search/qq-search.php?name="))
                jsonResponse("""{"code":200,"data":[{"mid":"p1","name":"Proxy","artist":"A","album":"B","pic":"P","duration":"3:00","interval":180,"quality":[{"level":"standard","quality":"普通音质MP3","size":"未知大小"}]}]}""")
            }
        }
        val result = TxSource(transport, proxyBaseUrl = "https://proxy.test").search("晴天")
        assertEquals("tx-author-proxy-search", result.method)
        val item = result.items.single()
        assertEquals("p1", item.rid)
        assertEquals("Proxy", item.name)
        assertEquals("3:00", item.duration)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun qsParsesProxySearchAndErrors() = runBlocking {
        val transport = FakeTransport {
            jsonResponse(
                """{"errno":0,"data":{"list":[{"item_id":"q1","title":"晴天","author_info":{"name":"周杰伦"},"collection_name":"叶惠美","cover_url":"https://c.jpg","duration":269,"play_url":"https://p","video_id":"v1"}]}}""",
            )
        }
        val result = QsSource(transport, proxyBaseUrl = "https://proxy.test").search("晴天")
        val item = result.items.single()
        assertEquals("q1", item.rid)
        assertEquals("周杰伦", item.artist)
        assertEquals("叶惠美", item.album)
        assertEquals(listOf("standard", "lossless"), item.quality.map { it.level })
        assertEquals("https://p", item.extra.str("playUrl"))
        assertEquals("v1", item.extra.str("videoId"))

        val bad = FakeTransport { jsonResponse("""{"errno":1,"msg":"denied"}""") }
        val err = runCatching { runBlocking { QsSource(bad, proxyBaseUrl = "https://proxy.test").search("x") } }.exceptionOrNull() as SourceException
        assertEquals("QS_SEARCH_FAILED", err.code)
    }

    @Test
    fun mgDeduplicatesSongsAndParsesFormats() = runBlocking {
        val transport = FakeTransport { req ->
            assertEquals("1700000000000", req.headers["timestamp"])
            assertEquals(MgSource.mgSign("晴天", "1700000000000", "test-mg-salt"), req.headers["sign"])
            jsonResponse(
                """{"code":"000000","resultNum":"2","songResultData":{"resultList":[[{"songId":"m1","name":"晴天","singerList":[{"name":"周杰伦"}],"album":"叶惠美","duration":269,"img3":"/v1/a.jpg"}],[{"songId":"m1","name":"晴天"},{"songId":"m2","name":"七里香","audioFormats":[{"formatType":"SQ","asize":4096},{"formatType":"PQ","isize":1024}]}]]}}""",
            )
        }
        val result = MgSource(transport, clock = { 1_700_000_000_000L }, signSalt = "test-mg-salt").search("晴天")
        assertEquals(2L, result.total)
        assertEquals(2, result.count)
        assertEquals(listOf("m1", "m2"), result.items.map { it.rid })
        val first = result.items[0]
        assertEquals("周杰伦", first.artist)
        assertEquals("http://d.musicapp.migu.cn/v1/a.jpg", first.pic)
        assertEquals("普通音质MP3", first.quality.single().quality)
        val second = result.items[1]
        assertEquals(listOf("lossless", "standard"), second.quality.map { it.level })
        assertEquals("4.00 KB", second.quality[0].size)

        val bad = FakeTransport { jsonResponse("""{"code":"1001","info":"no permission"}""") }
        val err = runCatching { runBlocking { MgSource(bad, signSalt = "test-mg-salt").search("x") } }.exceptionOrNull() as SourceException
        assertEquals("MG_SEARCH_FAILED", err.code)
    }

    @Test
    fun biliSearchAndResolvePickHighestBandwidthStream() = runBlocking {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/x/frontend/finger/spi") ->
                    jsonResponse("""{"data":{"b_3":"v3","b_4":"v4"}}""")
                req.url.contains("/x/web-interface/nav") ->
                    jsonResponse("""{"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png","sub_url":"https://i0.hdslb.com/bfs/wbi/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png"}}}""")
                req.url.contains("/x/web-interface/search/type") -> {
                    assertTrue(req.url.contains("w_rid="))
                    assertTrue(req.headers["Cookie"]!!.contains("buvid3=v3"))
                    jsonResponse("""{"code":0,"data":{"numResults":7,"result":[{"bvid":"BV1xx","title":"<em>晴天</em>","author":"Jay","duration":"04:05","pic":"//i0.hdslb.com/x.jpg","aid":5,"play":100,"typeid":3}]}}""")
                }
                req.url.contains("/x/web-interface/view") ->
                    jsonResponse("""{"code":0,"data":{"duration":269,"title":"晴天","owner":{"name":"Jay"},"pic":"p","pages":[{"cid":999}]}}""")
                req.url.contains("/x/player/playurl") -> {
                    assertTrue(req.url.contains("cid=999"))
                    jsonResponse("""{"code":0,"data":{"dash":{"audio":[{"baseUrl":"https://low","bandwidth":100},{"baseUrl":"https://high","backupUrl":["https://bk"],"bandwidth":320,"mimeType":"audio/mp4"}]}}}""")
                }
                else -> error("unexpected url ${req.url}")
            }
        }
        val source = BiliSource(transport, clock = { 1_700_000_000_000L })
        val search = source.search("晴天")
        assertEquals(7L, search.total)
        val item = search.items.single()
        assertEquals("BV1xx", item.rid)
        assertEquals("晴天", item.name)
        assertEquals("Jay", item.artist)
        assertEquals("哔哩哔哩", item.album)
        assertEquals("https://i0.hdslb.com/x.jpg", item.pic)
        assertEquals("4:05", item.duration)
        assertEquals(245.0, item.durationSeconds)
        assertEquals("bili192", item.quality.single().level)

        val resolved = source.resolve("BV1xx")
        assertEquals("https://high", resolved.url)
        assertEquals(listOf("https://bk"), resolved.backupUrls)
        assertEquals("m4a", resolved.format)
        assertEquals("audio/mp4", resolved.mimeType)
        assertEquals(269L, resolved.duration)
        assertTrue(resolved.headers!!["Referer"]!!.contains("BV1xx"))
        assertEquals(999L, resolved.extra.long("cid"))
        assertEquals(320L, resolved.extra.long("bandwidth"))
        assertFalse(resolved.needDecrypt)
        // session cached: spi + nav + search + view + playurl
        assertEquals(5, transport.requests.size)
    }

    @Test
    fun biliErrorsUseClearCodes() = runBlocking {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/x/frontend/finger/spi") -> jsonResponse("""{"data":{"b_3":"v3","b_4":"v4"}}""")
                req.url.contains("/x/web-interface/nav") -> jsonResponse("""{"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png","sub_url":"https://i0.hdslb.com/bfs/wbi/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png"}}}""")
                else -> jsonResponse("""{"code":-403,"message":"forbidden"}""")
            }
        }
        val err = runCatching { runBlocking { BiliSource(transport).search("x") } }.exceptionOrNull() as SourceException
        assertEquals("BILI_SEARCH_FAILED", err.code)
        assertTrue(err.message!!.contains("forbidden"))
    }

    @Test
    fun txProxyFailureUsesClearErrorCode() = runBlocking {
        val failing = FakeTransport {
            if (it.url.contains("u.y.qq.com")) jsonResponse("""{"code":-1,"req_0":{"code":-1}}""")
            else jsonResponse("""{"code":500,"msg":"nope"}""")
        }
        val err = runCatching { TxSource(failing, proxyBaseUrl = "https://proxy.test").search("x") }.exceptionOrNull() as SourceException
        assertEquals("TX_SEARCH_FAILED", err.code)
        assertEquals(2, failing.requests.size)
    }
}

/** Runs the block under runTest's virtual time so the 3 retry sleeps are skipped. */
private fun runTestWithVirtualDelay(block: suspend () -> Unit) {
    kotlinx.coroutines.test.runTest { block() }
}
