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
