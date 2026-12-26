package com.mutesee.core.source

import com.mutesee.core.source.config.GatewayConfig
import com.mutesee.core.source.config.GatewayConfigCodec
import com.mutesee.core.source.config.GatewayConfigHolder
import com.mutesee.core.source.config.GatewayConfigParseResult
import com.mutesee.core.source.config.GatewayConfigParser
import com.mutesee.core.source.config.GatewayConfigKeys
import com.mutesee.core.source.sources.MgSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GatewayConfigTest {
    private val plain = """{
        "schema":1,"kind":"mutesee_gateway","name":"测试网关",
        "gateway":{
            "baseUrls":["https://gw.test/v1/","https://gw2.test/v1"],
            "signSecret":"runtime-secret",
            "appId":"qingmusic-android","appVersion":"1.4.2","versionCode":"26",
            "package":"com.qingmusic.changqing","resolvePath":"/music/resolve-url"
        },
        "proxies":{"tx":"https://proxy.test","qs":"https://proxy.test/"},
        "migu":{"signSalt":"test-mg-salt","deviceId":"device-1"}
    }""".trimIndent()

    private fun key(): ByteArray = GatewayConfigKeys.keyFor("v1") ?: error("missing v1 key")

    @After
    fun tearDown() {
        GatewayConfigHolder.clear()
    }

    @Test
    fun encryptedEnvelopeRoundTripsWithAppKeyAndHidesSecrets() {
        val envelope = GatewayConfigCodec.encode(plain, key())
        assertFalse(envelope.contains("runtime-secret"))
        assertFalse(envelope.contains("gw.test"))
        assertFalse(envelope.contains("test-mg-salt"))
        val result = GatewayConfigCodec.decode(envelope)
        assertTrue(result is GatewayConfigParseResult.Valid)
        val cfg = (result as GatewayConfigParseResult.Valid).config
        assertEquals("v1", cfg.kid)
        assertEquals(listOf("https://gw.test/v1", "https://gw2.test/v1"), cfg.baseUrls)
        assertEquals("runtime-secret", cfg.signSecret)
        assertEquals("https://proxy.test", cfg.txProxyBaseUrl)
        assertEquals("https://proxy.test", cfg.qsProxyBaseUrl)
        assertEquals("test-mg-salt", cfg.mgSignSalt)
        assertEquals("device-1", cfg.mgDeviceId)
        assertEquals("/music/resolve-url", cfg.resolvePath)
        assertTrue(cfg.gatewayReady)
    }

    @Test
    fun tamperedCiphertextOrIvFailsClosed() {
        val envelope = GatewayConfigCodec.encode(plain, key())
        val dataIdx = envelope.indexOf("\"data\":\"") + 8
        val ch = envelope[dataIdx]
        val flipped = if (ch == 'A') 'B' else 'A'
        val tampered = envelope.substring(0, dataIdx) + flipped + envelope.substring(dataIdx + 1)
        val bad = GatewayConfigCodec.decode(tampered)
        assertTrue(bad is GatewayConfigParseResult.Invalid)
        assertEquals("DECRYPT_FAILED", (bad as GatewayConfigParseResult.Invalid).issues.first().code)

        val kidTampered = envelope.replace("\"kid\":\"v1\"", "\"kid\":\"v2\"")
        val bad2 = GatewayConfigCodec.decode(kidTampered)
        assertEquals("UNKNOWN_KEY", (bad2 as GatewayConfigParseResult.Invalid).issues.first().code)
    }

    @Test
    fun wrongKindMissingFieldsAndInvalidPlainAreRejected() {
        val badKind = GatewayConfigCodec.decode("""{"schema":1,"kind":"custom_source","kid":"v1","iv":"AA","data":"AA"}""")
        assertTrue(badKind is GatewayConfigParseResult.Invalid)
        assertTrue((badKind as GatewayConfigParseResult.Invalid).issues.any { it.code == "WRONG_KIND" })

        val missing = GatewayConfigCodec.decode("""{"schema":1,"kind":"mutesee_gateway_enc"}""")
        assertTrue(missing is GatewayConfigParseResult.Invalid)
        val codes = (missing as GatewayConfigParseResult.Invalid).issues.map { it.code }
        assertTrue("MISSING_FIELD" in codes)

        val badPlain = GatewayConfigParser.parse(
            """{"schema":1,"kind":"mutesee_gateway","gateway":{"baseUrls":["ftp://x"],"signSecret":"","bogus":1},"migu":{"oops":1}}""",
        )
        assertTrue(badPlain is GatewayConfigParseResult.Invalid)
        val issues = (badPlain as GatewayConfigParseResult.Invalid).issues
        assertTrue(issues.any { it.code == "INVALID_URL" && it.path == "gateway.baseUrls[0]" })
        assertTrue(issues.any { it.code == "MISSING_FIELD" && it.path == "gateway.signSecret" })
        assertTrue(issues.any { it.code == "UNKNOWN_FIELD" && it.path == "gateway.bogus" })
        assertTrue(issues.any { it.code == "UNKNOWN_FIELD" && it.path == "migu.oops" })
    }

    @Test
    fun runtimeConfigDrivesGatewayHeadersProxiesAndMigu() = runBlocking {
        val cfg = (GatewayConfigCodec.decode(GatewayConfigCodec.encode(plain, key())) as GatewayConfigParseResult.Valid).config
        GatewayConfigHolder.set(cfg)
        val transport = FakeTransport { req ->
            when {
                req.url.startsWith("https://gw.test/v1/music/resolve-url") -> {
                    val expected = GatewayAuth.buildHeaders(
                        method = "POST",
                        url = req.url,
                        bodyText = req.body ?: "",
                        ts = req.headers.getValue("X-Qing-Ts"),
                        nonce = req.headers.getValue("X-Qing-Nonce"),
                        deviceId = req.headers.getValue("X-Qing-Device-Id"),
                        secret = "runtime-secret",
                        appId = "qingmusic-android",
                        appVersion = "1.4.2",
                        versionCode = "26",
                        packageName = "com.qingmusic.changqing",
                    )["X-Qing-Sign"]
                    assertEquals(expected, req.headers["X-Qing-Sign"])
                    jsonResponse("""{"code":0,"traceId":"t","data":{"url":"https://cdn.test/a.mp3"}}""")
                }
                req.url.contains("qishui-search.php") -> jsonResponse("""{"data":{"list":[]}}""")
                req.url.contains("jadeite.migu.cn") -> {
                    assertEquals("device-1", req.headers["deviceId"])
                    assertEquals(MgSource.mgSign("晴天", req.headers.getValue("timestamp"), "test-mg-salt"), req.headers["sign"])
                    jsonResponse("""{"code":"000000","songResultData":{"resultList":[]}}""")
                }
                else -> error("unexpected url: ${req.url}")
            }
        }
        val engine = SourceEngine(transport = transport, clock = { 1_700_000_000_000L })
        assertEquals("https://cdn.test/a.mp3", engine.resolve("kw", "1", "standard").url)
        assertNotNull(engine.search("qs", "晴天").let { it.items })
        assertNotNull(engine.search("mg", "晴天"))
        // Restoring empty defaults makes the gateway refuse to resolve.
        GatewayConfigHolder.clear()
        try {
            engine.resolve("kw", "2", "standard")
            fail("expected GATEWAY_NOT_CONFIGURED")
        } catch (e: SourceException) {
            assertEquals("GATEWAY_NOT_CONFIGURED", e.code)
        }
    }
}
