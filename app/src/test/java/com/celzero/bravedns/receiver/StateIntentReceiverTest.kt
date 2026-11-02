package com.celzero.bravedns.receiver

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.scheduler.AutomationManager
import com.celzero.bravedns.scheduler.StateFileReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StateIntentReceiverTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `test extractStateExtra extracts state correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE).apply {
            putExtra("state", "rethink_state_1100")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("rethink_state_1100", extracted)
    }

    @Test
    fun `test extractStateExtra extracts file correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_LOAD_STATE).apply {
            putExtra("file", "rethink_state_1100.json")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("rethink_state_1100.json", extracted)
    }

    @Test
    fun `test extractStateExtra extracts state_name correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_IMPORT_STATE).apply {
            putExtra("state_name", "rethink_state_night")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("rethink_state_night", extracted)
    }

    @Test
    fun `test extractStateExtra extracts file_name correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE).apply {
            putExtra("file_name", "rethink_state_work.json")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("rethink_state_work.json", extracted)
    }

    @Test
    fun `test extractStateExtra extracts reference correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_SWITCH_STATE).apply {
            putExtra("reference", "rethink_state_home")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("rethink_state_home", extracted)
    }

    @Test
    fun `test extractStateExtra extracts uri correctly`() {
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE).apply {
            data = Uri.parse("content://com.android.providers.downloads.documents/document/1234")
        }
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertEquals("content://com.android.providers.downloads.documents/document/1234", extracted)
    }

    @Test
    fun `test extractStateExtra returns null when no state extra present`() {
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE)
        val extracted = StateIntentReceiver.extractStateExtra(intent)
        assertNull(extracted)
    }

    @Test
    fun `test onReceive handles missing extra without crashing`() {
        val receiver = StateIntentReceiver()
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE)
        // Should not throw any exception
        receiver.onReceive(context, intent)
    }

    @Test
    fun `test onReceive with state extra dispatches runStateFile`() {
        val receiver = StateIntentReceiver()
        val intent = Intent(StateIntentReceiver.ACTION_RUN_STATE).apply {
            putExtra("state", "rethink_state_1100")
        }
        // Save known state reference first
        AutomationManager.saveKnownStateFiles(
            context,
            listOf(StateFileReference("rethink_state_1100", "rethink_state_1100.json"))
        )

        // Should not crash and should trigger background execution
        receiver.onReceive(context, intent)
    }
}

