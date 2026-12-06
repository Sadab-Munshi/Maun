package org.maun.messenger

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.data.AppDatabase
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceOutboxMigrationTest {
    @Test
    fun `schema seven migrates without losing existing contacts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "device-outbox-migration.db"
        context.deleteDatabase(name)
        try {
            // Version 8 differs from 7 only by the new table. Build a version 7
            // database with its committed Room identity hash and a preserved row.
            val initial = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            initial.openHelper.writableDatabase
            initial.close()
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                old.execSQL("DROP TABLE device_outbox")
                old.execSQL("UPDATE room_master_table SET identity_hash = '19130b6c25cd6c95efb1f5561a968d0e' WHERE id = 42")
                old.execSQL("INSERT INTO contacts (id, name, verified, added_at, username) VALUES ('contact', 'Existing', 1, 123, NULL)")
                old.execSQL("PRAGMA user_version = 7")
            }
            val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
            try {
                assertEquals("Existing", upgraded.chat().contact("contact")?.name)
                assertTrue(upgraded.deviceOutbox().pending().isEmpty())
                assertEquals(8, upgraded.openHelper.readableDatabase.version)
            } finally {
                upgraded.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
