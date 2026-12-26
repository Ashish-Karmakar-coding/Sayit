package org.quicknotes.pocket

import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    @Test fun meterFollowsSpeechAndReleasesWithoutChangingSamples() {
        val quiet = FloatArray(512)
        val speech = FloatArray(512) { if (it % 2 == 0) .09f else -.09f }
        val original = speech.copyOf()
        assertEquals(0f, meterLevel(quiet, 0f), 0f)
        val peak = meterLevel(speech, 0f)
        assertTrue(peak > meterLevel(FloatArray(512) { .01f }, 0f))
        assertArrayEquals(original, speech, 0f)
        var decay = meterLevel(quiet, peak)
        assertTrue(decay > peak / 2 && decay < peak)
        repeat(32) { decay = meterLevel(quiet, decay) }
        assertTrue(decay < .002f)
        assertEquals(1f, meterLevel(FloatArray(512) { 1f }, 1f), 0f)
    }

    @Test fun islandHasOneBoundedReboundAtCommonRefreshRates() {
        for (hz in listOf(60,90,120,144)) {
            val samples = (0..hz).map { islandSpread(it * 1000f / hz) }
            assertTrue(samples.all { it in 0f..1f })
            assertTrue(samples.zipWithNext().all { (a,b) -> kotlin.math.abs(a-b) < .1f })
            val directions = samples.zipWithNext().map { (a,b) -> b.compareTo(a) }.filter { it != 0 }
            assertEquals(2, directions.zipWithNext().count { (a,b) -> a != b })
            assertEquals(1f,samples.last(),0f)
        }
    }
}
