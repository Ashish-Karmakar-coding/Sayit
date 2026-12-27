package org.quicknotes.pocket

import org.junit.Assert.*
import org.junit.Test

class RamTest {
    @Test fun systemUsageUsesAvailableMemoryRatherThanOnlyUnusedPages() {
        val sample = RamReading(150_000_000,2_000_000_000,800_000_000,8_000_000_000)
        assertEquals(.75f,sample.usedFraction!!)
        assertEquals(5_850_000_000L,sample.otherBytes)
        assertEquals(0.01875f,sample.appFraction,0.00001f)
        assertEquals(sample.total,sample.app!! + sample.available!! + sample.otherBytes!!)
        assertEquals("150 MB",ramSize(sample.app))
        assertEquals("2.00 GB",ramSize(sample.available).replace(',','.'))
        assertEquals(1024000L,freeRamBytes("MemFree:          1000 kB"))
        assertEquals(0L,freeRamBytes("MemFree: 0 kB"))
    }

    @Test fun missingOrInvalidValuesAreNotReportedAsZero() {
        assertNull(RamReading(null,2,null,8).otherBytes)
        assertNull(RamReading(3,7,null,8).otherBytes)
        assertNull(RamReading(3,null,null,8).otherBytes)
        assertEquals(0L,RamReading(3,5,null,8).otherBytes)
        assertNull(freeRamBytes(null))
        assertNull(freeRamBytes("MemAvailable: 1024 kB"))
        assertNull(freeRamBytes("MemFree:  invalid kB"))
        assertNull(freeRamBytes("MemFree: -2 kB"))
        assertNull(RamReading(null,null,null,0).usedFraction)
        assertEquals("—",ramSize(null))
        assertEquals(0f,RamReading(null,10,null,9).usedFraction!!)
    }
}
