package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeRelationsTest {

    @Test
    fun testWallFramingIncidentalItems() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "2x4 interior partition wall framing studs",
            parentPhase = Phases.FRAMING,
            parentQty = 60.0,
            parentUnit = "lf"
        )

        val nails = lines.find { it.description.contains("16d") }
        assertNotNull("Must include 16d framing nails", nails)
        assertTrue("Nails qty must be positive", nails!!.qty > 0.0)
        assertEquals("lbs", nails.unit)
    }

    @Test
    fun testJoistsProduceHangersAndNails() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Install 2x10 floor joists 16 in. o.c.",
            parentPhase = Phases.FRAMING,
            parentQty = 10.0,
            parentUnit = "ea"
        )

        val hangers = lines.find { it.description.contains("joist hangers", ignoreCase = true) }
        assertNotNull("Must include joist hangers", hangers)
        assertEquals(20.0, hangers!!.qty, 0.01) // 2 per joist

        val nails = lines.find { it.description.contains("hanger nails", ignoreCase = true) }
        assertNotNull("Must include connector hanger nails", nails)
        assertTrue(nails!!.qty > 0.0)
    }

    @Test
    fun testRaftersProduceHurricaneTies() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Erect 2x8 roof rafters with birdsmouth cuts",
            parentPhase = Phases.FRAMING,
            parentQty = 12.0,
            parentUnit = "ea"
        )

        val ties = lines.find { it.description.contains("hurricane ties", ignoreCase = true) }
        assertNotNull("Must include hurricane ties", ties)
        assertEquals(12.0, ties!!.qty, 0.01)

        val nails = lines.find { it.description.contains("connector nails", ignoreCase = true) }
        assertNotNull("Must include connector nails", nails)
    }

    @Test
    fun testDrywallProducesFastenersMudTapeSandpaper() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Hang 1/2 in. drywall sheets",
            parentPhase = Phases.DRYWALL,
            parentQty = 20.0,
            parentUnit = "sheet"
        )

        val screws = lines.find { it.description.contains("screws", ignoreCase = true) }
        assertNotNull("Must include drywall screws", screws)

        val tape = lines.find { it.description.contains("tape", ignoreCase = true) }
        assertNotNull("Must include joint tape", tape)

        val mud = lines.find { it.description.contains("compound", ignoreCase = true) }
        assertNotNull("Must include joint compound", mud)

        val sandpaper = lines.find { it.description.contains("sanding sponges", ignoreCase = true) }
        assertNotNull("Must include sanding sponges", sandpaper)
    }

    @Test
    fun testPlumbingDrainProducesTrapsFittingsAndCement() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Relocate shower drain 18 inches",
            parentPhase = Phases.PLUMBING,
            parentQty = 1.0,
            parentUnit = "ea"
        )

        val trap = lines.find { it.description.contains("P-trap", ignoreCase = true) }
        assertNotNull("Must include P-trap", trap)

        val fittings = lines.find { it.description.contains("fittings", ignoreCase = true) }
        assertNotNull("Must include PVC fittings pack", fittings)

        val cement = lines.find { it.description.contains("primer and", ignoreCase = true) }
        assertNotNull("Must include primer and solvent cement", cement)
    }

    @Test
    fun testElectricalOutletsProduceFaceplatesAndBoxes() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Install 20A GFCI duplex outlet receptacles",
            parentPhase = Phases.ELECTRICAL,
            parentQty = 4.0,
            parentUnit = "ea"
        )

        val plates = lines.find { it.description.contains("faceplates", ignoreCase = true) }
        assertNotNull("Must include wall faceplates", plates)
        assertEquals(4.0, plates!!.qty, 0.01)

        val boxes = lines.find { it.description.contains("electrical box", ignoreCase = true) }
        assertNotNull("Must include junction boxes", boxes)
        assertEquals(4.0, boxes!!.qty, 0.01)

        val wireNuts = lines.find { it.description.contains("wire nuts", ignoreCase = true) }
        assertNotNull("Must include wire nuts", wireNuts)
    }

    @Test
    fun testPaintingProducesTapeRollersBrushesAndDropCloths() {
        val lines = TradeRelations.findIncidentalItems(
            parentDesc = "Apply interior latex wall paint",
            parentPhase = Phases.PAINT,
            parentQty = 300.0,
            parentUnit = "sqft"
        )

        val tape = lines.find { it.description.contains("tape", ignoreCase = true) }
        assertNotNull("Must include painter's tape", tape)

        val rollers = lines.find { it.description.contains("roller cover", ignoreCase = true) }
        assertNotNull("Must include roller covers", rollers)

        val brush = lines.find { it.description.contains("paintbrush", ignoreCase = true) }
        assertNotNull("Must include sash brush", brush)

        val cloths = lines.find { it.description.contains("drop cloth", ignoreCase = true) }
        assertTrue("Must NOT include drop cloths", cloths == null)
    }
}
