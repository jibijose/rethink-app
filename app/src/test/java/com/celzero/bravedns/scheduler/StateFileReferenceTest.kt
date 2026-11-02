package com.celzero.bravedns.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StateFileReferenceTest {

    @Test
    fun `test state file reference creation with json extension`() {
        val ref = StateFileReference.fromFileName("rethink_state_1100.json")
        assertEquals("rethink_state_1100", ref.stateName)
        assertEquals("rethink_state_1100.json", ref.fileName)
    }

    @Test
    fun `test state file reference creation without json extension`() {
        val ref = StateFileReference.fromFileName("rethink_state_1100")
        assertEquals("rethink_state_1100", ref.stateName)
        assertEquals("rethink_state_1100.json", ref.fileName)
    }

    @Test
    fun `test json serialization and deserialization`() {
        val original = StateFileReference("rethink_state_1100", "rethink_state_1100.json")
        val json = original.toJson()
        val restored = StateFileReference.fromJson(json)

        assertNotNull(restored)
        assertEquals(original.stateName, restored?.stateName)
        assertEquals(original.fileName, restored?.fileName)
    }

    @Test
    fun `test extract state references from command json array`() {
        val commandJson = """
            [
                {
                    "command": "import",
                    "data": "state",
                    "file": "rethink_state_1100.json",
                    "execute": true
                },
                {
                    "command": "import",
                    "data": "state",
                    "file": "rethink_state_2000.json",
                    "executeAt": "08:00 PM",
                    "execute": true
                },
                {
                    "command": "export",
                    "data": "stats",
                    "file": "rethink_automated_stats.xls",
                    "execute": true
                }
            ]
        """.trimIndent()

        val refs = AutomationManager.extractStateReferencesFromCommandJson(commandJson)
        assertEquals(2, refs.size)

        assertEquals("rethink_state_1100", refs[0].stateName)
        assertEquals("rethink_state_1100.json", refs[0].fileName)

        assertEquals("rethink_state_2000", refs[1].stateName)
        assertEquals("rethink_state_2000.json", refs[1].fileName)
    }

    @Test
    fun `test extract state references from command json object with commands array and duplicates`() {
        val commandJson = """
            {
                "commands": [
                    {
                        "command": "import",
                        "data": "state",
                        "file": "rethink_state_1100.json",
                        "execute": true
                    },
                    {
                        "command": "import",
                        "data": "state",
                        "file": "rethink_state_1100.json",
                        "execute": false
                    },
                    {
                        "command": "import",
                        "data": "state",
                        "file": "rethink_state_custom",
                        "execute": true
                    }
                ]
            }
        """.trimIndent()

        val refs = AutomationManager.extractStateReferencesFromCommandJson(commandJson)
        assertEquals(2, refs.size)

        assertEquals("rethink_state_1100", refs[0].stateName)
        assertEquals("rethink_state_1100.json", refs[0].fileName)

        assertEquals("rethink_state_custom", refs[1].stateName)
        assertEquals("rethink_state_custom.json", refs[1].fileName)
    }
}
