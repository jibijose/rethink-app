/*
 * Copyright 2026 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.celzero.bravedns.scheduler.AutomationManager
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_SCHEDULER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver listening for custom intents to switch/run state JSON files.
 *
 * Actions:
 *  - [ACTION_RUN_STATE] ("com.celzero.bravedns.intent.action.RUN_STATE")
 *  - [ACTION_LOAD_STATE] ("com.celzero.bravedns.intent.action.LOAD_STATE")
 *  - [ACTION_IMPORT_STATE] ("com.celzero.bravedns.intent.action.IMPORT_STATE")
 *  - [ACTION_SWITCH_STATE] ("com.celzero.bravedns.intent.action.SWITCH_STATE")
 *  - [ACTION_STATE] ("com.celzero.bravedns.intent.action.STATE")
 *
 * Extras:
 *  - "state": state name (e.g. "rethink_state_1100") or file name (e.g. "rethink_state_1100.json")
 *  - "file": file name or state name
 *  - "state_name" / "stateName": state name
 *  - "file_name" / "fileName": file name
 *  - "reference": state reference name
 *  - "name": state reference name
 */
class StateIntentReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "StateIntentReceiver"

        const val ACTION_RUN_STATE = "com.celzero.bravedns.intent.action.RUN_STATE"
        const val ACTION_LOAD_STATE = "com.celzero.bravedns.intent.action.LOAD_STATE"
        const val ACTION_IMPORT_STATE = "com.celzero.bravedns.intent.action.IMPORT_STATE"
        const val ACTION_SWITCH_STATE = "com.celzero.bravedns.intent.action.SWITCH_STATE"
        const val ACTION_STATE = "com.celzero.bravedns.intent.action.STATE"

        const val EXTRA_STATE = "state"
        const val EXTRA_FILE = "file"
        const val EXTRA_STATE_NAME = "state_name"
        const val EXTRA_FILE_NAME = "file_name"
        const val EXTRA_REFERENCE = "reference"
        const val EXTRA_NAME = "name"

        fun extractStateExtra(intent: Intent): String? {
            return intent.getStringExtra(EXTRA_STATE)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra(EXTRA_FILE)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra(EXTRA_STATE_NAME)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra("stateName")?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra(EXTRA_FILE_NAME)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra("fileName")?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra("state_file")?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra("stateFile")?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra(EXTRA_REFERENCE)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() }
                ?: intent.getStringExtra("uri")?.takeIf { it.isNotBlank() }
                ?: intent.dataString?.takeIf { it.isNotBlank() }
        }
    }

    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: "NO_ACTION"
        val stateIdentifier = extractStateExtra(intent)

        Logger.i(LOG_TAG_SCHEDULER, "$TAG: Received custom intent [action=$action, state=$stateIdentifier]")

        if (stateIdentifier.isNullOrBlank()) {
            val err = "No state extra provided in intent (expected 'state', 'file', 'state_name', etc.). Action: $action"
            Logger.w(LOG_TAG_SCHEDULER, "$TAG: $err")
            AutomationManager.logActivity(
                context,
                type = "Intent",
                action = "Run State",
                fileName = "UNKNOWN",
                status = "FAILED",
                details = err
            )
            return
        }

        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                AutomationManager.runStateFile(
                    context = context.applicationContext,
                    stateIdentifier = stateIdentifier,
                    source = "Intent ($action)"
                )
            } catch (e: Exception) {
                Logger.e(LOG_TAG_SCHEDULER, "$TAG: Error handling intent $action: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

