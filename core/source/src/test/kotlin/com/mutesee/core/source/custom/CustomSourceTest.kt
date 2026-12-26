package com.mutesee.core.source.custom

import com.mutesee.core.source.MatchService
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceEngine
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpResponse
import com.mutesee.core.source.http.HttpTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CustomSourceTest {
    private class FakeTransport(private val handler: (HttpRequest) -> HttpResponse) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()

        override fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return handler(request)
        }
    }

    private val sampleJson = """
        {
          "schema": 1,
          "id": "demo",
          "name": "Demo Music",
          "description": "sample",
          "levels": ["standard", {"id": "lossless", "name": "无损"}],
          "headers": {"User-Agent": "MuteSee-Test", "Referer": "https://demo.example/"},
          "search": {
            "url": "https://api.demo.example/search?q={keyword}&page={page}&limit={limit}",
            "method": "GET",
            "listPath": "data.list",
            "fields": {
              "rid": "id",
              "name": "name",
              "artist": "artists[0].name | singer",
              "album": "album.name",
              "cover": "pic",
              "duration": "duration"
            }
          },
          "resolve": {
            "url": "https://api.demo.example/play?rid={rid}&quality={level}",
            "urlPath": "data.url",
            "formatPath": "data.format",
            "headersPath": "data.headers",
            "backupUrlsPath": "data.backups"
          }
        }
    """.trimIndent()

    private fun parseValid(text: String = sampleJson): CustomSourceConfig =
        (CustomSourceParser.parse(text) as? CustomSourceParseResult.Valid)?.config
            ?: error("expected valid config: ${CustomSourceParser.parse(text)}")

    private fun issuesOf(text: String): List<CustomSourceIssue> =
        (CustomSourceParser.parse(text) as? CustomSourceParseResult.Invalid)?.issues
            ?: error("expected invalid config")

    private fun codes(text: String): List<String> = issuesOf(text).map { it.code }

    @Before
    fun setUp() = CustomSourceRegistry.clear()

    @After
    fun tearDown() = CustomSourceRegistry.clear()

    // ---- parser ----

    @Test
    fun validConfigCarriesAllSections() {
        val config = parseValid()
        assertEquals(1, config.schema)
        assertEquals("demo", config.id)
        assertEquals("Demo Music", config.name)
        assertEquals(listOf("standard", "lossless"), config.levelIds())
        assertEquals("标准音质", config.levels[0].name)
        assertEquals("无损", config.levels[1].name)
        assertEquals("MuteSee-Test", config.headers["User-Agent"])
        assertEquals("https://api.demo.example/search?q={keyword}&page={page}&limit={limit}", config.search.url)
        assertEquals("data.list", config.search.listPath)
        assertEquals("artists[0].name | singer", config.search.fields.artist)
        assertEquals("https://api.demo.example/play?rid={rid}&quality={level}", config.resolve.url)
        assertEquals("data.url", config.resolve.urlPath)
        assertEquals("data.backups", config.resolve.backupUrlsPath)
        // listPath may be omitted: the response itself is the array.
        val rootArray = parseValid(
            """{"id":"demo","name":"D","levels":["standard"],"search":{"url":"https://x.example/s?q={keyword}","fields":{"rid":"id","name":"title"}},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"url"}}""",
        )
        assertEquals("$", rootArray.search.listPath)
        assertEquals("", rootArray.resolve.formatPath)
    }

    @Test
    fun malformedJsonAndRootTypeAreReported() {
        assertEquals(listOf("INVALID_JSON"), codes("{id: "))
        assertEquals(listOf("ROOT_NOT_OBJECT"), codes("[]"))
        assertEquals(listOf("TOO_LARGE"), codes("x".repeat(70_000)))
    }

    @Test
    fun missingRequiredSectionsAreListedWithPaths() {
        val issues = issuesOf("{}")
        val missing = issues.filter { it.code == "MISSING_FIELD" }.map { it.path }
        assertTrue(missing.containsAll(listOf("id", "name", "levels", "search", "resolve")))

        val noFields = issuesOf(
            """{"id":"demo","name":"D","levels":["standard"],"search":{"url":"https://x.example/s?q={keyword}"},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"url"}}""",
        ).map { it.path }
        assertTrue(noFields.contains("search.fields"))
    }

    @Test
    fun unknownFieldsAreRejectedAtEveryLevel() {
        val json = """
            {
              "id": "demo", "name": "Demo", "levels": [{"id": "standard", "extra": 1}],
              "typo": true,
              "search": {"url": "https://x.example/s?q={keyword}", "fields": {"rid": "id", "name": "n", "bogus": "x"}, "surprise": 1},
              "resolve": {"url": "https://x.example/p/{rid}", "urlPath": "url", "urlP": "x"}
            }
        """.trimIndent()
        val paths = issuesOf(json).filter { it.code == "UNKNOWN_FIELD" }.map { it.path }
        assertEquals(
            listOf("typo", "levels[0].extra", "search.surprise", "search.fields.bogus", "resolve.urlP"),
            paths,
        )
    }

    @Test
    fun idsMustBeLowercaseShortAndNotReserved() {
        fun withId(id: String) = """{"id":"$id","name":"Demo","levels":["standard"],"search":{"url":"https://x.example/s?q={keyword}","fields":{"rid":"id","name":"n"}},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"url"}}"""
        for (bad in listOf("wy", "kw", "text", "auto", "all")) {
            assertEquals("reserved $bad", listOf("INVALID_ID"), codes(withId(bad)))
        }
        for (bad in listOf("A", "Bad-Id", "9abc", "x", "a".repeat(25))) {
            assertTrue("bad $bad", "INVALID_ID" in codes(withId(bad)))
        }
        parseValid(withId("my_source_1"))
    }

    @Test
    fun levelsMustBeNonEmptyUniqueAndWellFormed() {
        fun withLevels(levels: String) = """{"id":"demo","name":"Demo","levels":$levels,"search":{"url":"https://x.example/s?q={keyword}","fields":{"rid":"id","name":"n"}},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"url"}}"""
        assertTrue("INVALID_LEVELS" in codes(withLevels("[]")))
        assertTrue(codes(withLevels("""["lossless","lossless"]""")).isNotEmpty())
        assertEquals(listOf("INVALID_LEVELS"), codes(withLevels("""["Bad Level"]""")))
        assertTrue(codes(withLevels("""["standard","exhigh","lossless","hires","atmos","master","sky","sur","clear"]""")).isNotEmpty())
        parseValid(withLevels("""["standard","exhigh","lossless"]"""))
    }

    @Test
    fun placeholdersAreCheckedPerSection() {
        val typo = sampleJson.replace("{keyword}", "{keywrod}")
        val typoIssue = issuesOf(typo).first { it.code == "UNKNOWN_PLACEHOLDER" }
        assertEquals("search.url", typoIssue.path)
        assertEquals("keywrod", typoIssue.detail)

        val noKeyword = sampleJson.replace("?q={keyword}&page={page}&limit={limit}", "?q=static")
        assertTrue("MISSING_KEYWORD_PLACEHOLDER" in codes(noKeyword))

        val noRid = sampleJson.replace("rid={rid}&quality", "rid=1&quality")
        assertEquals(listOf("MISSING_RID_PLACEHOLDER"), codes(noRid))

        val wrongPlaceholder = sampleJson.replace("rid={rid}", "rid={rid}&page={page}")
        val wrongIssue = issuesOf(wrongPlaceholder).first { it.code == "UNKNOWN_PLACEHOLDER" }
        assertEquals("resolve.url", wrongIssue.path)
        assertEquals("page", wrongIssue.detail)

        val headerPlaceholder = sampleJson.replace(
            """"Referer": "https://demo.example/"""",
            """"Referer": "https://demo.example/{rid}"""",
        )
        val headerIssue = issuesOf(headerPlaceholder).first { it.code == "UNKNOWN_PLACEHOLDER" }
        assertEquals("headers.Referer", headerIssue.path)
        assertEquals("rid", headerIssue.detail)

        val searchHeaderPlaceholder = sampleJson.replace(
            """"listPath": "data.list",""",
            """"listPath": "data.list",
            "headers": {"X-Page": "{rid}"},""",
        )
        val searchHeaderIssue = issuesOf(searchHeaderPlaceholder).first { it.code == "UNKNOWN_PLACEHOLDER" }
        assertEquals("search.headers.X-Page", searchHeaderIssue.path)
    }

    @Test
    fun urlsMethodsAndBodiesAreValidated() {
        val ftp = sampleJson.replace("https://api.demo.example/search", "ftp://api.demo.example/search")
        assertTrue("INVALID_URL" in codes(ftp))

        val put = sampleJson.replace("\"method\": \"GET\"", "\"method\": \"PUT\"")
        assertTrue("INVALID_METHOD" in codes(put))

        val getWithBody = sampleJson.replace(
            "\"method\": \"GET\",",
            "\"method\": \"GET\",\n            \"body\": \"q={keyword}\",",
        )
        assertEquals(listOf("BODY_NOT_ALLOWED"), codes(getWithBody))

        // POST with a JSON body using keyword is valid even without the keyword in the URL.
        val post = sampleJson
            .replace("https://api.demo.example/search?q={keyword}&page={page}&limit={limit}", "https://api.demo.example/search")
            .replace("\"method\": \"GET\"", "\"method\": \"POST\",\n            \"body\": \"{\\\"q\\\":\\\"{keyword}\\\"}\"")
        parseValid(post)
    }

    @Test
    fun jsonPathsAreSyntaxChecked() {
        val badList = sampleJson.replace("\"listPath\": \"data.list\"", "\"listPath\": \"data..list\"")
        assertEquals(listOf("INVALID_PATH"), codes(badList))
        val badField = sampleJson.replace("\"rid\": \"id\"", "\"rid\": \"data id\"")
        assertEquals(listOf("INVALID_PATH"), codes(badField))
        val badUrlPath = sampleJson.replace("\"urlPath\": \"data.url\"", "\"urlPath\": \"data[0].url.extra long\"")
        assertTrue("INVALID_PATH" in codes(badUrlPath))
    }

    @Test
    fun schemaMustBeOneAndNameLengthIsLimited() {
        assertTrue("UNSUPPORTED_SCHEMA" in codes(sampleJson.replace("\"schema\": 1", "\"schema\": 2")))
        assertTrue("INVALID_TYPE" in codes(sampleJson.replace("\"schema\": 1", "\"schema\": \"x\"")))
        assertTrue("INVALID_NAME" in codes(sampleJson.replace("\"Demo Music\"", "\"${"n".repeat(33)}\"")))
    }

    // ---- template & JSON path ----

    @Test
    fun templateRendererEscapesByMode() {
        val vars = mapOf("keyword" to "周杰伦 A&B\"x\"", "page" to "2")
        assertEquals(
            "https://x.example/s?q=%E5%91%A8%E6%9D%B0%E4%BC%A6%20A%26B%22x%22&p=2",
            TemplateRenderer.render("https://x.example/s?q={keyword}&p={page}", vars, TemplateMode.URL),
        )
        assertEquals(
            "{\"q\":\"周杰伦 A&B\\\"x\\\"\",\"page\":2}",
            TemplateRenderer.render("{\"q\":\"{keyword}\",\"page\":{page}}", vars, TemplateMode.JSON),
        )
        assertEquals("line1 line2", TemplateRenderer.render("line1{keyword}", mapOf("keyword" to "\r\n line2"), TemplateMode.HEADER).replace("\n", " "))
        assertEquals("q=a%20b", TemplateRenderer.render("q={keyword}", mapOf("keyword" to "a b"), TemplateMode.FORM))
        assertEquals("keep {unknown}", TemplateRenderer.render("keep {unknown}", vars, TemplateMode.URL))
    }

    @Test
    fun jsonPathReadsNestedKeysIndexesAndAlternatives() {
        val root = CustomSourceClientTestSupport.json(
            """{"data":{"list":[{"id":7,"artists":[{"name":"A"}],"alt":null,"singer":"B","nested":{"k":"v"}}],"empty":""}}""",
        )
        assertEquals("7", JsonPath.string(root, "data.list[0].id"))
        assertEquals("A", JsonPath.string(root, "data.list[0].artists[0].name"))
        assertEquals("B", JsonPath.string(root, "data.list[0].alt | data.list[0].singer"))
        assertEquals("v", JsonPath.string(root, "data.list[0].nested.k"))
        assertNull(JsonPath.string(root, "data.list[1].id"))
        assertNull(JsonPath.string(root, "data.missing"))
        assertTrue(JsonPath.get(root, "data.list") is kotlinx.serialization.json.JsonArray)
        assertEquals(root, JsonPath.get(root, "$"))
    }

    // ---- client ----

    private fun sampleConfig(): CustomSourceConfig = parseValid()

    @Test
    fun searchBuildsRequestAndMapsSongs() = runBlocking {
        val body = """
            {"data":{"list":[
              {"id":101,"name":"晴天","artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"pic":"//img.example/a.jpg","duration":"04:29"},
              {"id":102,"name":"七里香","singer":"周杰伦","duration":299},
              {"id":"","name":"broken"},
              "not an object"
            ]}}
        """.trimIndent()
        val transport = FakeTransport { HttpResponse(200, body) }
        val client = CustomSourceClient(transport)
        val result = client.search(sampleConfig(), "晴天 周杰伦", 2)

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://api.demo.example/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6&page=2&limit=30",
            request.url,
        )
        assertEquals("MuteSee-Test", request.headers["User-Agent"])
        assertEquals("https://demo.example/", request.headers["Referer"])
        assertNull(request.body)

        assertEquals("demo", result.source)
        assertEquals(2, result.page)
        assertEquals(2, result.count)
        assertEquals(listOf("standard", "lossless"), result.levels)
        assertEquals("custom", result.method)
        val first = result.items[0]
        assertEquals("demo", first.source)
        assertEquals("101", first.rid)
        assertEquals("晴天", first.name)
        assertEquals("周杰伦", first.artist)
        assertEquals("叶惠美", first.album)
        assertEquals("https://img.example/a.jpg", first.pic)
        assertEquals(269.0, first.durationSeconds!!, 0.0)
        assertEquals("4:29", first.duration)
        assertEquals(listOf("standard", "lossless"), first.quality.map { it.level })
        assertEquals(listOf("无损", "标准音质").sorted(), first.quality.map { it.quality }.sorted())
        assertEquals("102", result.items[1].rid)
        assertEquals("周杰伦", result.items[1].artist)
        assertEquals(299.0, result.items[1].durationSeconds!!, 0.0)
        assertEquals("", result.items[1].pic)
    }

    @Test
    fun postJsonAndFormBodiesAreTemplated() = runBlocking {
        val jsonConfig = parseValid(
            """{"id":"demo","name":"D","levels":["standard"],"search":{"url":"https://x.example/api/search","method":"POST","body":"{\"q\":\"{keyword}\",\"page\":{page}}","fields":{"rid":"id","name":"t"}},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"u"}}""",
        )
        val jsonTransport = FakeTransport { HttpResponse(200, """[{"id":"1","t":"A & \"B\""}]""") }
        val result = CustomSourceClient(jsonTransport).search(jsonConfig, """A & "B"""", 3)
        val postRequest = jsonTransport.requests.single()
        assertEquals("POST", postRequest.method)
        assertEquals("""{"q":"A & \"B\"","page":3}""", postRequest.body)
        assertEquals("application/json", postRequest.headers["Content-Type"])
        assertEquals("""A & "B"""", result.items.single().name)
        assertEquals("1", result.items.single().rid)

        val formConfig = parseValid(
            """{"id":"demo","name":"D","levels":["standard"],"search":{"url":"https://x.example/api/search","method":"POST","body":"q={keyword}&page={page}","fields":{"rid":"id","name":"t"}},"resolve":{"url":"https://x.example/p/{rid}","urlPath":"u"}}""",
        )
        val formTransport = FakeTransport { HttpResponse(200, """[{"id":"1","t":"A"}]""") }
        CustomSourceClient(formTransport).search(formConfig, "a b", 1)
        val formRequest = formTransport.requests.single()
        assertEquals("q=a%20b&page=1", formRequest.body)
        assertEquals("application/x-www-form-urlencoded", formRequest.headers["Content-Type"])
    }

    @Test
    fun resolveMapsUrlFormatHeadersAndBackups() = runBlocking {
        val body = """
            {"data":{
              "url":"https://cdn.example/a.flac",
              "format":"flac",
              "headers":{"User-Agent":"CDN-UA","Referer":"https://demo.example/"},
              "backups":["https://cdn2.example/a.flac","",  "https://cdn3.example/a.flac"]
            }}
        """.trimIndent()
        val transport = FakeTransport { HttpResponse(200, body) }
        val resolved = CustomSourceClient(transport).resolve(sampleConfig(), "101", "lossless")
        val request = transport.requests.single()
        assertEquals("https://api.demo.example/play?rid=101&quality=lossless", request.url)
        assertEquals("demo", resolved.source)
        assertEquals("101", resolved.rid)
        assertEquals("lossless", resolved.level)
        assertEquals("https://cdn.example/a.flac", resolved.url)
        assertEquals("flac", resolved.format)
        assertEquals("CDN-UA", resolved.headers?.get("User-Agent"))
        assertEquals("https://demo.example/", resolved.headers?.get("Referer"))
        assertEquals(listOf("https://cdn2.example/a.flac", "https://cdn3.example/a.flac"), resolved.backupUrls)
        assertEquals("direct", resolved.playbackMode)
        assertFalse(resolved.needDecrypt)

        // Format is inferred from the URL when formatPath is absent.
        val inferred = parseValid(
            """{"id":"demo","name":"D","levels":["standard"],"search":{"url":"https://x.example/s?q={keyword}","fields":{"rid":"id","name":"n"}},"resolve":{"url":"https://x.example/p/{rid}?l={level}","urlPath":"u"}}""",
        )
        val inferredTransport = FakeTransport { HttpResponse(200, """{"u":"https://cdn.example/song.MP3?sign=1"}""") }
        val noExtras = CustomSourceClient(inferredTransport).resolve(inferred, "7", "standard")
        assertEquals("mp3", noExtras.format)
        assertNull(noExtras.headers)
        assertTrue(noExtras.backupUrls.isEmpty())
    }

    @Test
    fun clientMapsHttpAndPayloadErrors() = runBlocking {
        val config = sampleConfig()
        suspend fun failure(status: Int, body: String): SourceException {
            val client = CustomSourceClient(FakeTransport { HttpResponse(status, body) })
            try {
                client.search(config, "x", 1)
            } catch (e: SourceException) {
                return e
            }
            error("expected failure")
        }
        assertEquals("NOT_FOUND", failure(404, "{}").code)
        assertEquals("SERVER", failure(503, "{}").code)
        assertEquals("AUTH", failure(401, "{}").code)
        assertEquals("RATE_LIMIT", failure(429, "{}").code)
        assertEquals("INVALID_JSON", failure(200, "<html>nope</html>").code)
        assertEquals("INVALID_JSON", failure(200, "   ").code)
        assertEquals("BAD_RESPONSE", failure(200, """{"data":{"list":"not-array"}}""").code)

        val resolveClient = CustomSourceClient(FakeTransport { HttpResponse(200, """{"data":{"url":"ftp://bad"}}""") })
        val badUrl = try {
            resolveClient.resolve(config, "1", "standard")
            error("expected failure")
        } catch (e: SourceException) {
            e
        }
        assertEquals("BAD_RESPONSE", badUrl.code)
        val missingUrl = CustomSourceClient(FakeTransport { HttpResponse(200, """{"data":{}}""") })
        val missing = try {
            missingUrl.resolve(config, "1", "standard")
            error("expected failure")
        } catch (e: SourceException) {
            e
        }
        assertEquals("BAD_RESPONSE", missing.code)
    }

    // ---- engine, registry & match integration ----

    @Test
    fun engineSearchesAndResolvesRegisteredCustomSource() = runBlocking {
        val config = sampleConfig()
        CustomSourceRegistry.setActive(listOf(config))

        val transport = FakeTransport { request ->
            when {
                request.url.startsWith("https://api.demo.example/search") ->
                    HttpResponse(200, """{"data":{"list":[{"id":"101","name":"晴天","singer":"周杰伦","pic":"https://img/a.jpg"}]}}""")
                request.url.startsWith("https://api.demo.example/play") ->
                    HttpResponse(200, """{"data":{"url":"https://cdn.example/101.flac","format":"flac"}}""")
                else -> HttpResponse(404, "{}")
            }
        }
        val engine = SourceEngine(transport)
        val search = engine.search("demo", "晴天")
        assertEquals("demo", search.source)
        assertEquals("101", search.items.single().rid)
        assertEquals("周杰伦", search.items.single().artist)
        assertEquals(listOf("standard", "lossless"), search.levels)
        assertTrue(engine.listSources().any { it.id == "demo" && it.name == "Demo Music" })

        val resolved = engine.resolve("demo", "101", "lossless")
        assertEquals("https://cdn.example/101.flac", resolved.url)
        assertEquals("flac", resolved.format)
        assertEquals("lossless", resolved.level)

        // Custom levels follow the platform config.
        assertTrue(com.mutesee.core.source.LevelPolicy.supports("demo", "lossless"))
        assertFalse(com.mutesee.core.source.LevelPolicy.supports("demo", "master"))
        assertEquals("https://cdn.example/101.flac", engine.resolve("demo", "101", "lossless").url)
        // Unsupported level is rejected before any request.
        val requestsBefore = transport.requests.size
        try {
            engine.resolve("demo", "101", "master")
            error("expected failure")
        } catch (e: SourceException) {
            assertEquals("INVALID_LEVEL", e.code)
        }
        assertEquals(requestsBefore, transport.requests.size)
    }

    @Test
    fun registryExposesEnabledSourcesToConfigAndMatching() = runBlocking {
        val config = sampleConfig()
        CustomSourceRegistry.setActive(listOf(config, config.copy(id = "disabled_one", name = "Off", enabled = false)))
        assertEquals(listOf("demo"), CustomSourceRegistry.ids())
        assertTrue("demo" in SourceConfig.allSourceIds())
        assertTrue("demo" in SourceConfig.activeSourceIds())
        assertFalse("disabled_one" in SourceConfig.allSourceIds())
        assertEquals("Demo Music", SourceConfig.source("demo")?.name)
        assertEquals(listOf("standard", "lossless"), SourceConfig.source("demo")?.levels)
        assertEquals("无损", CustomSourceRegistry.levelName("lossless"))

        val match = MatchService(
            search = { source, _ ->
                SearchResult(
                    source = source,
                    page = 1,
                    count = 1,
                    items = listOf(SongItem(source = source, rid = "r1", name = "晴天", artist = "周杰伦")),
                    method = "test",
                )
            },
            sources = emptyList(),
            extraSources = { CustomSourceRegistry.ids() },
        )
        val outcome = match.match("晴天", "周杰伦")
        assertNotNull(outcome.result.best)
        assertEquals("demo", outcome.result.best?.song?.source)

        CustomSourceRegistry.clear()
        assertNull(SourceConfig.source("demo"))
        assertFalse("demo" in SourceConfig.allSourceIds())
        assertNull(CustomSourceRegistry.levelName("lossless"))
    }
}

/** Small helpers shared by the custom-source tests. */
internal object CustomSourceClientTestSupport {
    fun json(text: String) = kotlinx.serialization.json.Json.parseToJsonElement(text)
}
