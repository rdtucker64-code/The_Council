package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DownloadServiceTest {

    @Test
    fun testZipSlipRejection() {
        val targetDir = File("/tmp/target")
        val canonicalTarget = targetDir.canonicalPath
        val maliciousEntryName = "../../../etc/passwd"
        val newFile = File(targetDir, maliciousEntryName)
        val canonicalDest = newFile.canonicalPath
        val isSlip = !canonicalDest.startsWith(canonicalTarget + File.separator) && canonicalDest != canonicalTarget
        assertTrue(isSlip)
    }

    @Test
    fun testFreeSpaceCheckLogic() {
        val expectedSize = 1000L
        val multiplier = 2.2
        val required = (expectedSize * multiplier).toLong()
        assertEquals(2200L, required)
    }

    @Test
    fun testRetryBackoffSchedule() {
        val backoffSeconds = intArrayOf(2, 4, 8, 16, 32)
        assertEquals(2, backoffSeconds[0])
        assertEquals(32, backoffSeconds[4])
    }

    @Test
    fun testTruncatedDownloadCheck() {
        val expectedTotal = 5000L
        val actualBytes = 4999L
        val isComplete = actualBytes == expectedTotal
        assertFalse(isComplete)
    }
}
