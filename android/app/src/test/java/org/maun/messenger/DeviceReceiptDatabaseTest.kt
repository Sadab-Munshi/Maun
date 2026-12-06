package org.maun.messenger

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.data.AppDatabase
import org.maun.messenger.data.MessageEntity
import org.maun.messenger.data.MetaEntry
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceReceiptDatabaseTest {
    @Test
    fun `receipt and message commit and rollback together in Room`() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            assertThrows(IllegalStateException::class.java) {
                db.inTransaction {
                    db.chat().insertMessage(MessageEntity(peer = "peer", id = "id", outgoing = false, text = "hello", at = 1))
                    db.meta().putInTransaction(MetaEntry("receipt", "digest"))
                    throw IllegalStateException("disk failure")
                }
            }
            assertNull(db.meta().getInTransaction("receipt"))
            assertEquals(0, db.chat().messagesWith("peer").size)
            db.inTransaction {
                db.chat().insertMessage(MessageEntity(peer = "peer", id = "id", outgoing = false, text = "hello", at = 1))
                db.meta().putInTransaction(MetaEntry("receipt", "digest"))
            }
            assertEquals("digest", db.meta().getInTransaction("receipt"))
            assertEquals(1, db.chat().messagesWith("peer").size)
        } finally {
            db.close()
        }
    }
}
