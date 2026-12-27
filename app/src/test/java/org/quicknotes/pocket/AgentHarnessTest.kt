package org.quicknotes.pocket

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentHarnessTest {
    @Test fun refuseUnsafeAndHallucinatedPlans() {
        for ((text,raw) in listOf(
            "Don't complete buy milk" to """["complete","buy milk",""]""",
            "Erase my study folder" to """["folder","","study"]""",
            "I have finished reading chapter three" to """["complete","chapter three",""]""",
            "Please tick off call Mom" to """["task","","call Mom"]""",
            "Delete everything" to """["complete","everything",""]""",
            "Create a folder Work and mark shopping done" to """["folder","","Work"]""",
            "Take a screenshot" to """["screenshot","",""]""",
            "Make a folder Study" to """["folder","","Secret"]""",
            "Complete shopping" to """["complete","","shopping"]""",
            "Create a folder Work" to """["folder","","Work"] []""",
            "Find my notes" to """["delete","","notes"]""",
            "Call Dad" to """["clarify","",""]"""
        )) assertNull(text,AgentHarness.decode(text,raw))
    }

    @Test fun verifiedToolsUseTheExistingDatabase() = runBlocking {
        val book = Notebook(RuntimeEnvironment.getApplication())
        suspend fun apply(text: String, json: String) {
            val request = checkNotNull(AgentHarness.decode(text,json))
            checkNotNull(AgentHarness.preview(book,request)).apply()
        }
        apply("Make a folder Ideas","""["folder","","Ideas"]""")
        apply("Rename Ideas to Study","""["rename_folder","Ideas","Study"]""")
        assertEquals("Study",book.folders.value.single().name)
        apply("Write down Maths","""["note","","Maths"]""")
        apply("Append Practice to Maths","""["append","Maths","Practice"]""")
        assertEquals("Practice",book.entries.value.single().parts.single().caption)
        book.save(Entry(kind=Kind.TASK,text="Pay rent",due=System.currentTimeMillis()+3600000))
        apply("Move Pay rent to tomorrow at noon","""["reschedule","Pay rent","tomorrow at noon"]""")
        val task = book.entries.value.single { it.kind == Kind.TASK }
        assertEquals(SpokenTime.parse("remind me tomorrow at noon")!!.due,task.due)
        val request = Request(Tool.COMPLETE,"Pay rent","")
        val stale = checkNotNull(AgentHarness.preview(book,request))
        book.save(task.copy(text="Other"))
        assertTrue(runCatching { stale.apply() }.isFailure)
        book.save(task)
        book.save(task.copy(id=0))
        assertNull(AgentHarness.preview(book,request))
        book.close()
    }
}
