package com.mutesee.data.source

import com.mutesee.core.source.custom.CustomSourceParseResult
import com.mutesee.core.source.custom.CustomSourceParser
import com.mutesee.core.source.custom.CustomSourceRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CustomSourceRepositoryTest {
    private class FakeDao : CustomSourceDao {
        val items = MutableStateFlow<List<CustomSourceEntity>>(emptyList())

        override fun observe(): Flow<List<CustomSourceEntity>> = items

        override suspend fun list(): List<CustomSourceEntity> = items.value.sortedBy { it.createdAt }

        override suspend fun byId(id: String): CustomSourceEntity? = items.value.firstOrNull { it.id == id }

        override suspend fun upsert(source: CustomSourceEntity) {
            items.value = items.value.filterNot { it.id == source.id } + source
        }

        override suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(enabled = enabled, updatedAt = updatedAt) else it
            }
        }

        override suspend fun delete(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    private fun json(id: String, name: String, enabled: Boolean = true) = """
        {"id":"$id","name":"$name","enabled":$enabled,"levels":["standard","lossless"],
         "search":{"url":"https://api.example.com/s?q={keyword}","fields":{"rid":"id","name":"title"}},
         "resolve":{"url":"https://api.example.com/p/{rid}?q={level}","urlPath":"data.url"}}
    """.trimIndent()

    @Before
    fun setUp() = CustomSourceRegistry.clear()

    @After
    fun tearDown() = CustomSourceRegistry.clear()

    @Test
    fun importStoresValidConfigAndActivatesIt() = runBlocking {
        val dao = FakeDao()
        var changes = 0
        var now = 10L
        val repo = CustomSourceRepository(dao, clock = { now }, onSourcesChanged = { changes++ })
        val outcome = repo.import(json("demo", "Demo"))
        assertTrue(outcome is CustomSourceImportOutcome.Imported)
        outcome as CustomSourceImportOutcome.Imported
        assertEquals("demo", outcome.id)
        assertEquals("Demo", outcome.name)
        assertFalse(outcome.replaced)
        assertEquals(1, changes)
        val entity = dao.byId("demo")!!
        assertEquals(10L, entity.createdAt)
        assertEquals("Demo", entity.name)
        assertTrue(entity.enabled)
        assertEquals(listOf("demo"), CustomSourceRegistry.ids())
        assertEquals(listOf("standard", "lossless"), CustomSourceRegistry.get("demo")?.levelIds())
    }

    @Test
    fun invalidJsonReturnsEveryIssueAndChangesNothing() = runBlocking {
        val dao = FakeDao()
        val repo = CustomSourceRepository(dao)
        val outcome = repo.import("""{"id":"Bad Id","levels":[]}""")
        assertTrue(outcome is CustomSourceImportOutcome.Invalid)
        val codes = (outcome as CustomSourceImportOutcome.Invalid).issues.map { it.code }
        assertTrue("MISSING_FIELD" in codes)
        assertTrue("INVALID_ID" in codes)
        assertTrue("INVALID_LEVELS" in codes)
        assertTrue(dao.items.value.isEmpty())
        assertTrue(CustomSourceRegistry.ids().isEmpty())
    }

    @Test
    fun reimportSameIdUpdatesJsonButKeepsCreatedAtAndSwitch() = runBlocking {
        val dao = FakeDao()
        var now = 1L
        val repo = CustomSourceRepository(dao, clock = { now })
        repo.import(json("demo", "First"))
        repo.setEnabled("demo", false)
        now = 50L
        val outcome = repo.import(json("demo", "Second", enabled = true)) as CustomSourceImportOutcome.Imported
        assertTrue(outcome.replaced)
        val entity = dao.byId("demo")!!
        assertEquals("Second", entity.name)
        assertEquals(1L, entity.createdAt)
        assertEquals(50L, entity.updatedAt)
        // The user's off switch survives a config update.
        assertFalse(entity.enabled)
        assertTrue(CustomSourceRegistry.ids().isEmpty())
        assertTrue(dao.items.value.size == 1)
    }

    @Test
    fun disabledOnImportStaysOutOfRegistryUntilToggled() = runBlocking {
        val dao = FakeDao()
        val repo = CustomSourceRepository(dao)
        repo.import(json("demo", "Demo", enabled = false))
        assertEquals(1, dao.items.value.size)
        assertTrue(CustomSourceRegistry.ids().isEmpty())
        assertTrue(repo.setEnabled("demo", true))
        assertEquals(listOf("demo"), CustomSourceRegistry.ids())
        assertTrue(repo.setEnabled("demo", false))
        assertTrue(CustomSourceRegistry.ids().isEmpty())
        assertFalse(repo.setEnabled("missing", true))
    }

    @Test
    fun deleteRemovesRowAndDeactivatesSource() = runBlocking {
        val dao = FakeDao()
        val repo = CustomSourceRepository(dao)
        repo.import(json("demo", "Demo"))
        repo.delete("demo")
        assertTrue(dao.items.value.isEmpty())
        assertTrue(CustomSourceRegistry.ids().isEmpty())
    }

    @Test
    fun reloadRegistrySkipsCorruptRowsAndPublishesOnlyEnabledOnes() = runBlocking {
        val dao = FakeDao()
        dao.upsert(CustomSourceEntity("good", "Good", json("good", "Good"), true, 1L, 1L))
        dao.upsert(CustomSourceEntity("off", "Off", json("off", "Off"), false, 2L, 2L))
        dao.upsert(CustomSourceEntity("broken", "Broken", "{not json", true, 3L, 3L))
        val repo = CustomSourceRepository(dao)
        repo.reloadRegistry()
        assertEquals(listOf("good"), CustomSourceRegistry.ids())
        assertEquals("Good", CustomSourceRegistry.info("good")?.name)
    }

    @Test
    fun parserAcceptsTheSameDocumentTwice() {
        val text = json("demo", "Demo")
        val first = CustomSourceParser.parse(text) as CustomSourceParseResult.Valid
        assertEquals("demo", first.config.id)
        assertEquals(first.config, CustomSourceParser.parseConfigOrNull(text))
        assertEquals(null, CustomSourceParser.parseConfigOrNull("{}"))
    }
}
