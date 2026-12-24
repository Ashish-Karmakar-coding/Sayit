package org.quicknotes.pocket

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class FeatureTest {
    private val now = ZonedDateTime.parse("2026-01-01T10:15:00Z")
    private fun plan(s:String) = checkNotNull(SpokenTime.parse(s,now=now))

    @Test fun dates() {
        assertEquals(now.plusMinutes(30).toInstant().toEpochMilli(),plan("Remind me in thirty minutes to rest").due)
        val later = plan("remind me tomorrow to call mom")
        assertTrue(SpokenTime.parse("9 AM",later,now)!!.due>0)
        val morning=plan("Remind me tomorrow at 9 a.m. to call Mom")
        assertEquals("call mom",morning.body)
        assertEquals(now.plusDays(1).withHour(9).withMinute(0).toInstant().toEpochMilli(),morning.due)
        assertEquals(0L,plan("Remind me at 9 to go").due)
        assertEquals(7,plan("Remind me every Monday at nine AM to work").days)
        assertTrue(plan("Set an alarm at 7 PM to exercise").alarm)
        assertEquals(1,plan("Remind me every day at 7 PM to exercise").days)
        assertNull(SpokenTime.parse("Do not remind me to go"))
    }

    @Test fun collections() {
        assertEquals("Python",collectionPlan("Create a note called Python.")?.name)
        assertEquals("Python",collectionPlan("Take a screenshot and add it to Python")?.name)
        assertTrue(collectionPlan("Take another screenshot")!!.shot)
        assertNull(collectionPlan("Do not take a screenshot"))
        assertNull(collectionPlan("Remind me to take a screenshot"))
        assertTrue(collectionPlan("Finish this note")!!.finish)
    }

    @Test fun categoryConfidence() {
        assertEquals("Shopping",Categories.predict("Buy milk"))
        assertEquals("Travel",Categories.predict("Book flight tickets"))
        assertEquals("Work",Categories.predict("Client meeting"))
        assertEquals(Categories.OTHER,Categories.predict("zebra"))
        assertEquals(Categories.OTHER,Categories.predict("hotel homework"))
    }
}
