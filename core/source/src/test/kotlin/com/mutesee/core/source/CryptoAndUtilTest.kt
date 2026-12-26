package com.mutesee.core.source

import com.mutesee.core.source.sources.BiliSource
import com.mutesee.core.source.sources.EapiCrypto
import com.mutesee.core.source.sources.MgSource
import com.mutesee.core.source.util.decodeHtmlEntities
import com.mutesee.core.source.util.encodeUriComponent
import com.mutesee.core.source.util.formatBytes
import com.mutesee.core.source.util.formatDuration
import com.mutesee.core.source.util.parseClockDuration
import com.mutesee.core.source.util.stripHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoAndUtilTest {
    @Test
    fun eapiEncryptMatchesNodeVector() {
        val data = """{"s":"晴天","type":1,"limit":30,"total":true,"offset":0}"""
        val actual = EapiCrypto.encrypt("/api/cloudsearch/pc", data)
        assertEquals(
            "2B5D64177AA6460FBAA3DCB1285E28954BBB4F7556E09B0FB25750F12398BB5037682BEE8E4AD93F62BEEEE05F00B9E0BEC3D279606179E1D7F85649C4B15E33A410F3C3A80CFD2AEE4A1E90B1EBC7D37E73770559316C1E3E0BF94AD50BC179BA36BD96D70EBD90DF834DDF9729EF42311201781CC91C5F100CD6F4A76204FEC895A47DD9398BA20B045C521D65AC67",
            actual,
        )
    }

    @Test
    fun mgSignMatchesNodeVector() {
        // The real salt is not published; this vector is computed with a local test salt.
        assertEquals("df55c946512d20cc77ca24bcc0c1d9dc", MgSource.mgSign("晴天", "1700000000000", "test-mg-salt"))
    }

    @Test
    fun biliMixinAndWbiSignMatchNodeVector() {
        val raw = "1111111111222222222233333333334444444444555555555566666666667777"
        val mixin = BiliSource.mixinKeyFromRaw(raw)
        assertEquals("55216134262461543515415233242452", mixin)
        val query = BiliSource.wbiSign(
            mapOf(
                "search_type" to "video",
                "keyword" to "晴天",
                "page" to "1",
                "page_size" to "30",
            ),
            mixin,
            1700000000000L,
        )
        assertEquals(
            "keyword=%E6%99%B4%E5%A4%A9&page=1&page_size=30&search_type=video&wts=1700000000&w_rid=caebe18345328dc9f1ccfc2aeac2aa49",
            query,
        )
    }

    @Test
    fun gatewaySignMatchesNodeVector() {
        val body = """{"source":"kw","rid":"12345","level":"standard"}"""
        val headers = GatewayAuth.buildHeaders(
            method = "POST",
            url = "https://gw.example/v1/music/resolve-url",
            bodyText = body,
            ts = "1700000000000",
            nonce = "0123456789abcdef0123456789abcdef",
            deviceId = "android-fixed",
            secret = "test-gateway-secret",
        )
        assertEquals("6bfac9ce7551af1e5091df689e76139466a64d2d17815b1a0f0699827cd3012b", headers["X-Qing-Sign"])
        assertEquals("android-fixed", headers["X-Qing-Device-Id"])
        assertEquals("1.4.2", headers["X-Qing-App-Version"])
        assertEquals("26", headers["X-Qing-App-Version-Code"])
        assertEquals("com.qingmusic.changqing", headers["X-Qing-App-Package"])
        assertEquals("/v1/music/resolve-url", GatewayAuth.signaturePath("https://gw.example/v1/music/resolve-url?x=1"))
    }

    @Test
    fun textHelpersBehaveLikeNodeVersion() {
        assertEquals("4:29", formatDuration(269.4))
        assertEquals("0:05", formatDuration(5.0))
        assertEquals(245L, parseClockDuration("04:05"))
        assertEquals(0L, parseClockDuration("x"))
        assertEquals("1.00 KB", formatBytes(1024.0))
        assertEquals("未知大小", formatBytes(0.0))
        assertEquals("A&B <中> 'q'", decodeHtmlEntities("A&amp;B &lt;&#x4e2d;&gt; &#39;q&#39;"))
        assertEquals("晴天", stripHtml("<em>晴天</em>"))
        assertEquals("%E6%99%B4%E5%A4%A9%20abc!'()*%2F", encodeUriComponent("晴天 abc!'()*/"))
        assertTrue(encodeUriComponent("a~b-c_d.e").contains("~"))
    }
}
