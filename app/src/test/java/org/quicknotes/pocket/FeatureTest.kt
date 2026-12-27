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

    @Test fun taskReminderClauses() {
        val named=plan("Add a task call Alex and set a reminder tomorrow at 9 AM")
        assertEquals("call Alex",named.body)
        assertEquals(now.plusDays(1).withHour(9).withMinute(0).toInstant().toEpochMilli(),named.due)
        val unnamed=plan("Add a task and set remainder in ten minutes")
        assertEquals("",unnamed.body)
        assertEquals(now.plusMinutes(10).toInstant().toEpochMilli(),unnamed.due)
        assertEquals("",plan("Add a task and set reminder at noon").body)
        val incomplete=plan("Add a task read Tomorrow and set reminder tomorrow")
        assertEquals(0L,incomplete.due)
        assertEquals("read Tomorrow",SpokenTime.parse("9 AM",incomplete,now)!!.body)
    }

    @Test fun variedReminderRequests() {
        val expected = now.withHour(20).withMinute(50).toInstant().toEpochMilli()
        for (command in listOf("Add a task, call and set a reminder of", "Write a task call and remind me at",
            "Make a to-do list and add call with a reminder for", "Please add to my list call, set reminder at",
            "Could you create a new task named call and then schedule a reminder for",
            "Add a task call at", "Remind me to call at", "Set a reminder to call at")) {
            for (clock in listOf("8:50 p.m.", "8.50 PM", "eight fifty p. m.", "850pm", "8 50 pm", "20:50")) {
                val phrase = "$command $clock"
                val result = plan(phrase)
                assertEquals(phrase,"call",result.body)
                assertEquals(phrase,expected,result.due)
            }
        }
    }

    @Test fun reminderBoundaries() {
        for (time in listOf("8", "8:72 pm", "13 pm", "26:00", "8 pm or 9 pm", "today at 9 am")) {
            assertEquals(time,0L,plan("Add a task call and set a reminder for $time").due)
        }
        for (phrase in listOf("Take a note remind me at 8 PM", "Add a task read Tomorrow",
            "Do not add a task call and remind me at 9 pm", "Add a task buy ten apples")) {
            assertNull(phrase,SpokenTime.parse(phrase))
        }
        assertEquals(now.plusMinutes(85).toInstant().toEpochMilli(),
            plan("Remind me in an hour and twenty five minutes to call").due)
        assertEquals(now.plusDays(1).withHour(0).withMinute(0).toInstant().toEpochMilli(),
            plan("Remind me at 12 AM to call").due)
        assertEquals(now.withHour(12).withMinute(0).toInstant().toEpochMilli(),plan("Remind me at noon to call").due)
    }

    @Test fun spokenDatesAndTimeCorrections() {
        val tomorrow = now.plusDays(1).withHour(8).withMinute(5).toInstant().toEpochMilli()
        for (phrase in listOf("Add a task call tomorrow at eight oh five AM",
            "Add a task call at 8:05 am tomorrow", "Please remind me tomorrow at eight oh five am to call",
            "Set a reminder for tomorrow at 8:05 in the morning to call")) {
            assertEquals(phrase,tomorrow,plan(phrase).due)
            assertEquals(phrase,"call",plan(phrase).body)
        }
        assertEquals("buy one book",plan("Remind me to buy one book in twenty-five minutes").body)
        assertNull(SpokenTime.parse("Add a task call but don't set a reminder at 8 pm"))
        assertEquals("",plan("Set a reminder for 9 pm").body)
        val missing = plan("Add a task read Tomorrow and remind me tomorrow at 8")
        assertEquals(0L,missing.due)
        val corrected = checkNotNull(SpokenTime.parse("eight oh five a.m.",missing,now))
        assertEquals(tomorrow,corrected.due)
        assertEquals("read Tomorrow",corrected.body)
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
