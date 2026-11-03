package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkItemExtractorTest {

    @Test
    fun testParseSampleReplyWithRejectionAndExclusion() {
        val brief = "Client is supplying new shower stall, mixing valve stays, plumbing includes drain relocation. Do not touch exterior siding."

        val sampleReply = """
            ITEM: Shower Unit
            Trade: plumbing
            Action: replace
            Supplier: client
            Qty: 1
            Unit: ea
            Location: master bath
            Details: client supplied stall
            Stated: Client is supplying new shower stall

            ITEM: Luxury Chandelier
            Trade: electrical
            Action: new
            Supplier: contractor
            Qty: 2
            Unit: ea
            Location: ballroom
            Details: install solid gold fixtures
            Stated: install imported crystal chandeliers in the ballroom

            ITEM: Shower Drain
            Trade: plumbing
            Action: replace
            Supplier: contractor
            Qty: 1
            Unit: ea
            Location: master bath
            Details: relocate existing drain
            Stated: plumbing includes drain relocation

            ROOM: Length=10; Width=8; Ceiling=9
            EXCLUDE: exterior siding; painting facade
        """.trimIndent()

        val result = WorkItemExtractor.parse(sampleReply, brief)

        // Acceptance: exactly 2 items kept (fake chandelier rejected)
        assertEquals(2, result.items.size)

        // Item 1: Shower Unit
        val showerItem = result.items.find { it.label == "Shower Unit" }
        assertNotNull(showerItem)
        assertEquals("shower.unit", showerItem!!.key)
        assertEquals(Phases.PLUMBING, showerItem.trade)
        assertEquals(WorkAction.REPLACE, showerItem.action)
        assertEquals(Supplier.CLIENT, showerItem.supplier)
        assertEquals(1.0, showerItem.qty ?: 0.0, 0.001)
        assertEquals("ea", showerItem.unit)
        assertEquals("Client is supplying new shower stall", showerItem.stated)

        // Fake item rejected
        val fakeItem = result.items.find { it.label == "Luxury Chandelier" }
        assertNull("Chandelier with fabricated Stated line must be rejected", fakeItem)

        // Item 2: Shower Drain
        val drainItem = result.items.find { it.label == "Shower Drain" }
        assertNotNull(drainItem)
        assertEquals("shower.drain", drainItem!!.key)
        assertEquals(Phases.PLUMBING, drainItem.trade)
        assertEquals(WorkAction.REPLACE, drainItem.action)
        assertEquals(Supplier.CONTRACTOR, drainItem.supplier)
        assertEquals("plumbing includes drain relocation", drainItem.stated)

        // Exclusions
        assertEquals(2, result.exclusions.size)
        assertTrue(result.exclusions.contains("exterior siding"))
        assertTrue(result.exclusions.contains("painting facade"))

        // Room dimensions
        assertEquals(10.0, result.lengthFt ?: 0.0, 0.001)
        assertEquals(8.0, result.widthFt ?: 0.0, 0.001)
        assertEquals(9.0, result.ceilingFt ?: 0.0, 0.001)
    }

    @Test
    fun testBlankStatedLineRejected() {
        val brief = "Replace the toilet and vanity in master bath."
        val sampleReply = """
            ITEM: Vanity
            Trade: plumbing
            Action: replace
            Supplier: contractor
            Qty: 1
            Unit: ea
            Location: master bath
            Details: replace existing vanity
            Stated:

            ITEM: Toilet
            Trade: plumbing
            Action: replace
            Supplier: contractor
            Qty: 1
            Unit: ea
            Location: master bath
            Details: replace existing toilet
            Stated: Replace the toilet
        """.trimIndent()

        val result = WorkItemExtractor.parse(sampleReply, brief)
        assertEquals(1, result.items.size)
        assertEquals("Toilet", result.items[0].label)
    }
}
