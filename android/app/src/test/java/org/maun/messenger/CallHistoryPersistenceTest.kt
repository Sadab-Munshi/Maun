package org.maun.messenger

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.data.AppDatabase
import org.maun.messenger.data.CallHistory
import org.maun.messenger.data.CallRecord
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CallHistoryPersistenceTest {
    @Test
    fun `preview metadata survives reopen and cache remains bounded`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "preview-cache-restart.db"
        context.deleteDatabase(name)
        try {
            val db = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            for (i in 0 until 66) db.meta().put(org.maun.messenger.data.MetaEntry("link-preview:account:$i", "preview-$i"))
            db.meta().put(org.maun.messenger.data.MetaEntry("other", "keep"))
            db.meta().trimPreviewCache("link-preview:account:")
            db.close()
            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            try {
                assertEquals(null, reopened.meta().get("link-preview:account:0"))
                assertEquals("preview-65", reopened.meta().get("link-preview:account:65"))
                assertEquals("keep", reopened.meta().get("other"))
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun `deleted calls stay deleted after late snapshots and restart`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "call-deletion.db"
        context.deleteDatabase(name)
        val a = CallRecord("1", "peer", incoming = true, video = false, startedAt = 20)
        val b = a.copy(id = "2", startedAt = 10)
        try {
            val db = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            val history = CallHistory(db.callHistory(), "account")
            history.save(a); history.save(b)
            CallHistory(db.callHistory(), "other").save(a)
            history.delete(listOf(a)); history.save(a.copy(finished = true))
            assertEquals(listOf(b), history.observe().first())
            assertEquals(listOf(a), CallHistory(db.callHistory(), "other").observe().first())
            db.close()
            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            try {
                val persisted = CallHistory(reopened.callHistory(), "account")
                assertEquals(listOf(b), persisted.observe().first())
                persisted.save(a.copy(finished = true))
                assertEquals(listOf(b), persisted.observe().first())
                persisted.clear(); persisted.save(b.copy(finished = true))
                assertTrue(persisted.observe().first().isEmpty())
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun `call records survive database close and reopening`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "call-history-restart.db"
        context.deleteDatabase(name)
        try {
            val record = CallRecord("call-1", "peer", incoming = true, video = true, startedAt = 123,
                answered = true, finished = true, durationMillis = 12_000, result = "Call ended")
            val db = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            CallHistory(db.callHistory(), "account").save(record)
            db.close()
            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            try {
                val history = CallHistory(reopened.callHistory(), "account")
                assertEquals(listOf(record), history.observe().first())
                assertTrue(CallHistory(reopened.callHistory(), "another-account").observe().first().isEmpty())
                history.save(record.copy(answered = false, finished = false, durationMillis = 0, result = ""))
                assertEquals(listOf(record), history.observe().first())
                val other = CallHistory(reopened.callHistory(), "another-account")
                other.save(record)
                history.clear()
                assertTrue(history.observe().first().isEmpty())
                assertEquals(listOf(record), other.observe().first())
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }
}
