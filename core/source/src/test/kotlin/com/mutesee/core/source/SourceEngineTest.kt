package com.mutesee.core.source

import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.http.HttpResponse
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SourceEngineTest {
    private val testGatewaySecret = "test-gateway-secret"

    private val gatewaySuccess = """{"code":0,"traceId":"tr-1","data":{
        "url":"https://cdn.example/a.flac","backup_urls":["https://b.example/a.flac"],
        "headers":{"Referer":"https://music.example/"},
        "expires_at":"2026-12-17T02:00:00Z","duration":245,
        "need_decrypt":true,"encryption":"cenc","cenc":"cenc-payload","playback_mode":"direct"}}"""

    @Test
    fun resolveThroughGatewaySignsRequestAndMapsDecryptFields() = runBlocking {
        val transport = FakeTransport { req ->
            val expected = GatewayAuth.buildHeaders(
                method = "POST",
                url = req.url,
                bodyText = req.body ?: "",
                ts = req.headers.getValue("X-Qing-Ts"),
                nonce = req.headers.getValue("X-Qing-Nonce"),
                deviceId = req.headers.getValue("X-Qing-Device-Id"),
                secret = testGatewaySecret,
            )["X-Qing-Sign"]
            assertEquals(expected, req.headers["X-Qing-Sign"])
            assertEquals("""{"source":"kw","rid":"123","level":"standard"}""", req.body)
            assertTrue(req.url.startsWith("https://gw.test/v1/music/resolve-url"))
            jsonResponse(gatewaySuccess)
        }
        val engine = SourceEngine(
            transport = transport,
            clock = { 1_700_000_000_000L },
            gatewayBaseUrls = listOf("https://gw.test/v1"),
            gatewaySignSecret = testGatewaySecret,
        )
        val result = engine.resolve("kw", "123", "standard")

        assertEquals("kw", result.source)
        assertEquals("123", result.rid)
        assertEquals("https://cdn.example/a.flac", result.url)
        assertEquals(listOf("https://b.example/a.flac"), result.backupUrls)
        assertEquals("https://music.example/", result.headers?.get("Referer"))
        assertEquals("2026-12-17T02:00:00Z", result.expiresAt)
        assertEquals(245L, result.duration)
        assertEquals("flac", result.format)
        assertEquals("direct", result.playbackMode)
        assertTrue(result.needDecrypt)
        assertEquals("cenc-payload", result.cenc?.toString()?.trim('"'))
        assertEquals("tr-1", result.traceId)
    }

    @Test
    fun gatewayRetriesSecondMirrorOnNetworkOrBadResponse() = runBlocking {
        var calls = 0
        val transport = FakeTransport { req ->
            calls++
            if (req.url.startsWith("https://gw1")) {
                throw SourceException("down", code = "NETWORK", url = req.url)
            }
            if (req.url.startsWith("https://gw2")) {
                return@FakeTransport jsonResponse("<html>bad gateway</html>", status = 502)
            }
            jsonResponse(gatewaySuccess)
        }
        val engine = SourceEngine(
            transport = transport,
            gatewayBaseUrls = listOf("https://gw1/v1", "https://gw2/v1", "https://gw3/v1"),
            gatewaySignSecret = testGatewaySecret,
        )
        val result = engine.resolve("kw", "123")
        assertEquals("https://cdn.example/a.flac", result.url)
        assertEquals(3, calls)
        assertEquals(listOf("https://gw1/v1/music/resolve-url", "https://gw2/v1/music/resolve-url", "https://gw3/v1/music/resolve-url"), transport.requests.map { it.url })
    }

    @Test
    fun gatewayStructuredErrorDoesNotRetryMirrors() = runBlocking {
        val transport = FakeTransport {
            jsonResponse("""{"code":1001,"message":"VIP required","traceId":"tr-err"}""")
        }
        val engine = SourceEngine(
            transport = transport,
            gatewayBaseUrls = listOf("https://gw1/v1", "https://gw2/v1"),
            gatewaySignSecret = testGatewaySecret,
        )
        try {
            engine.resolve("kw", "123")
            fail("expected SourceException")
        } catch (e: SourceException) {
            assertEquals("1001", e.code)
            assertEquals("VIP required", e.message?.removePrefix("Gateway resolve failed: "))
            assertEquals("tr-err", e.traceId)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun validationErrorsCarryClearCodes() = runBlocking {
        val engine = SourceEngine(transport = FakeTransport { jsonResponse("{}") })
        assertEquals("INVALID_SOURCE", runCatching { engine.search("nope", "x") }.exceptionOrNull().code())
        assertEquals("INVALID_KEYWORD", runCatching { engine.search("kw", "  ") }.exceptionOrNull().code())
        assertEquals("INVALID_RID", runCatching { engine.resolve("kw", " ") }.exceptionOrNull().code())
        assertEquals("INVALID_LEVEL", runCatching { engine.resolve("kw", "1", "bogus") }.exceptionOrNull().code())
        assertEquals("INVALID_LEVEL", runCatching { engine.resolve("bili", "BV1", "standard") }.exceptionOrNull().code())
    }

    @Test
    fun searchCacheLastsTenMinutesAndAvoidsRepeatRequests() = runBlocking {
        var now = 1_700_000_000_000L
        val transport = FakeTransport {
            jsonResponse("""{"abslist":[],"TOTAL":0}""")
        }
        val engine = SourceEngine(transport = transport, clock = { now })
        val first = engine.search("kw", "晴天", 1)
        val second = engine.search("kw", " 晴天 ", 1)
        assertEquals(1, transport.requests.size)
        assertEquals(first, second)
        assertEquals(SourceConfig.source("kw")!!.levels, first.levels)

        now += SourceEngine.DEFAULT_CACHE_TTL_MS - 1
        engine.search("kw", "晴天", 1)
        assertEquals(1, transport.requests.size)

        now += 1
        engine.search("kw", "晴天", 1)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun searchAllRunsAtMostTwoSearchesAtOnce() = runBlocking {
        val transport = FakeTransport { req -> slowMinimalResponse(req.url) }
        val engine = SourceEngine(
            transport = transport,
            gatewaySignSecret = testGatewaySecret,
            txProxyBaseUrl = "https://proxy.test",
            qsProxyBaseUrl = "https://proxy.test",
            mgSignSalt = "test-mg-salt",
        )
        val outcomes = engine.searchAll("晴天")

        assertEquals(SourceConfig.SOURCE_IDS, outcomes.map { it.source })
        assertTrue(outcomes.all { it.isSuccess })
        assertTrue("maxActive=${transport.maxActive}", transport.maxActive <= 2)
        assertTrue("maxActive=${transport.maxActive}", transport.maxActive == 2)
    }

    @Test
    fun searchAllKeepsOtherSourcesWhenOnePlatformFails() = runTest {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("music.163.com") -> jsonResponse("""{"message":"blocked"}""")
                else -> minimalResponse(req.url)
            }
        }
        val engine = SourceEngine(transport = transport)
        val outcomes = engine.searchAll("晴天", sources = listOf("kw", "wy", "tx"))
        assertEquals(3, outcomes.size)
        assertTrue(outcomes.first { it.source == "kw" }.isSuccess)
        assertTrue(outcomes.first { it.source == "tx" }.isSuccess)
        val wy = outcomes.first { it.source == "wy" }
        assertFalse(wy.isSuccess)
        assertEquals("WY_SEARCH_FAILED", wy.error?.code)
    }

    @Test
    fun resolveResultsAreCachedToo() = runBlocking {
        val transport = FakeTransport { jsonResponse(gatewaySuccess) }
        val engine = SourceEngine(
            transport = transport,
            gatewayBaseUrls = listOf("https://gw.test/v1"),
            gatewaySignSecret = testGatewaySecret,
        )
        engine.resolve("kw", "123")
        engine.resolve("kw", "123")
        assertEquals(1, transport.requests.size)
    }

    private fun Throwable?.code(): String? = (this as? SourceException)?.code

    private fun minimalResponse(url: String): HttpResponse = jsonResponse(
        when {
            url.contains("search.kuwo.cn") -> """{"abslist":[],"TOTAL":0}"""
            url.contains("songsearch.kugou.com") -> """{"error_code":0,"data":{"lists":[],"total":0}}"""
            url.contains("music.163.com") -> """{"result":{"songs":[],"songCount":0}}"""
            url.contains("u.y.qq.com") -> """{"code":0,"req_0":{"code":0,"data":{"body":{"song":{"list":[],"totalnum":0}}}}}"""
            url.contains("qishui-search.php") -> """{"data":{"list":[]}}"""
            url.contains("jadeite.migu.cn") -> """{"code":"000000","songResultData":{"resultList":[]}}"""
            url.contains("/x/frontend/finger/spi") -> """{"data":{"b_3":"b3","b_4":"b4"}}"""
            url.contains("/x/web-interface/nav") -> """{"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png","sub_url":"https://i0.hdslb.com/bfs/wbi/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png"}}}"""
            url.contains("/x/web-interface/search/type") -> """{"code":0,"data":{"result":[],"numResults":0}}"""
            else -> error("unexpected url: $url")
        },
    )

    private fun slowMinimalResponse(url: String): HttpResponse {
        Thread.sleep(60)
        return minimalResponse(url)
    }
}
