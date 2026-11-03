package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LineExpanderTest {

    @Test
    fun testParseExample() {
        val sample = """
LINE: 2 in. PVC DWV pipe, 10 ft stick
Qty: 2
Unit: ea
Price: 9.50
LINE: 2 in. PVC P-trap
Qty: 1
Unit: ea
Price: 6.75
LINE: 2 in. PVC fittings (elbows, couplings, tees)
Qty: 1
Unit: lot
Price: 18.00
LINE: PVC primer and solvent cement
Qty: 1
Unit: ea
Price: 14.00
LINE: Pipe hangers and straps
Qty: 1
Unit: lot
Price: 8.00
LINE: Drain relocation rough-in labor
Qty: 6
Unit: HRS
Price: labor
        """.trimIndent()

        val lines = LineExpander.parse(sample, "plumbing")

        assertEquals(6, lines.size)

        // Line 0: PVC pipe
        assertEquals("2 in. PVC DWV pipe, 10 ft stick", lines[0].description)
        assertEquals(2.0, lines[0].qty, 0.001)
        assertEquals("ea", lines[0].unit)
        assertEquals(9.50, lines[0].modelPrice!!, 0.001)
        assertFalse(lines[0].isLabor)
        assertEquals("plumbing", lines[0].trade)

        // Line 1: P-trap
        assertEquals("2 in. PVC P-trap", lines[1].description)
        assertEquals(1.0, lines[1].qty, 0.001)
        assertEquals("ea", lines[1].unit)
        assertEquals(6.75, lines[1].modelPrice!!, 0.001)
        assertFalse(lines[1].isLabor)

        // Line 2: fittings
        assertEquals("2 in. PVC fittings (elbows, couplings, tees)", lines[2].description)
        assertEquals(1.0, lines[2].qty, 0.001)
        assertEquals("lot", lines[2].unit)
        assertEquals(18.00, lines[2].modelPrice!!, 0.001)
        assertFalse(lines[2].isLabor)

        // Line 3: primer
        assertEquals("PVC primer and solvent cement", lines[3].description)
        assertEquals(1.0, lines[3].qty, 0.001)
        assertEquals("ea", lines[3].unit)
        assertEquals(14.00, lines[3].modelPrice!!, 0.001)
        assertFalse(lines[3].isLabor)

        // Line 4: hangers
        assertEquals("Pipe hangers and straps", lines[4].description)
        assertEquals(1.0, lines[4].qty, 0.001)
        assertEquals("lot", lines[4].unit)
        assertEquals(8.00, lines[4].modelPrice!!, 0.001)
        assertFalse(lines[4].isLabor)

        // Line 5: labor
        assertEquals("Drain relocation rough-in labor", lines[5].description)
        assertEquals(6.0, lines[5].qty, 0.001)
        assertEquals("HRS", lines[5].unit)
        assertNull(lines[5].modelPrice)
        assertTrue(lines[5].isLabor)
    }

    @Test
    fun testParseDropInvalidLines() {
        val invalidSample = """
LINE: Valid screw box
Qty: 5
Unit: box
Price: 12.50

LINE: Zero qty item
Qty: 0
Unit: ea
Price: 10.00

LINE: Negative qty item
Qty: -2
Unit: ea
Price: 10.00

LINE: Excessive qty item
Qty: 2500
Unit: ea
Price: 1.00

LINE: Expensive item over 5000
Qty: 1
Unit: ea
Price: 5500.00

LINE: Invalid unit item
Qty: 2
Unit: unknownunit
Price: 15.00
        """.trimIndent()

        val lines = LineExpander.parse(invalidSample)
        assertEquals(1, lines.size)
        assertEquals("Valid screw box", lines[0].description)
        assertEquals(5.0, lines[0].qty, 0.001)
        assertEquals("box", lines[0].unit)
        assertEquals(12.50, lines[0].modelPrice!!, 0.001)
    }
}
