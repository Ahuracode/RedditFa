package com.redditfa

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.redditfa.core.database.TranslationDao
import com.redditfa.core.database.TranslationDatabase
import com.redditfa.core.database.TranslationEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation tests for [TranslationDatabase] and [TranslationDao].
 *
 * Runs against an in-memory Room database so no on-device cache file is
 * touched and each test gets a clean schema.
 */
@RunWith(AndroidJUnit4::class)
class TranslationDatabaseTest {

    private lateinit var database: TranslationDatabase
    private lateinit var dao: TranslationDao

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, TranslationDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.translationDao()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    private fun entity(
        hash: String = "hash-$hashCode()",
        source: String = "Hello",
        translated: String = "سلام",
        modelVersion: String = "test-v1",
        timestamp: Long = System.currentTimeMillis()
    ) = TranslationEntity(
        sourceTextHash = hash,
        sourceText = source,
        translatedText = translated,
        modelVersion = modelVersion,
        timestamp = timestamp
    )

    @Test
    fun insert_thenGetByHash_returnsEntity() = runBlocking {
        val inserted = entity(hash = "abc123")
        dao.insert(inserted)

        val found = dao.getByHash("abc123")

        assertNotNull(found)
        assertEquals(inserted.sourceText, found?.sourceText)
        assertEquals(inserted.translatedText, found?.translatedText)
        assertEquals(inserted.modelVersion, found?.modelVersion)
    }

    @Test
    fun getByHash_missingHash_returnsNull() = runBlocking {
        assertNull(dao.getByHash("does-not-exist"))
    }

    @Test
    fun insert_sameHash_replacesExistingEntry() = runBlocking {
        dao.insert(entity(hash = "dup", source = "first", translated = "اول"))
        val updated = dao.insert(
            entity(hash = "dup", source = "second", translated = "دوم")
        )

        // REPLACE conflict strategy means only one row keeps this hash.
        val all = dao.getAll().first().filter { it.sourceTextHash == "dup" }
        assertEquals(1, all.size)
        assertEquals("second", all.first().sourceText)
        assertTrue(updated > 0)
    }

    @Test
    fun deleteOld_removesOnlyExpiredEntries() = runBlocking {
        val now = System.currentTimeMillis()

        dao.insert(entity(hash = "old", timestamp = now - 10_000L))
        dao.insert(entity(hash = "fresh", timestamp = now))
        dao.insert(entity(hash = "older", timestamp = now - 50_000L))

        val deleted = dao.deleteOld(now - 5_000L)

        assertEquals(2, deleted)
        assertNull(dao.getByHash("old"))
        assertNull(dao.getByHash("older"))
        assertNotNull(dao.getByHash("fresh"))
    }

    @Test
    fun deleteOld_emptyDatabase_returnsZero() = runBlocking {
        val deleted = dao.deleteOld(System.currentTimeMillis())
        assertEquals(0, deleted)
    }

    @Test
    fun getAll_ordersByTimestampDescending() = runBlocking {
        dao.insert(entity(hash = "a", timestamp = 1_000L))
        dao.insert(entity(hash = "b", timestamp = 3_000L))
        dao.insert(entity(hash = "c", timestamp = 2_000L))

        val order = dao.getAll().first().map { it.sourceTextHash }
        assertEquals(listOf("b", "c", "a"), order)
    }
}
