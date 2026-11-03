package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeFormulasTest {

    @Test
    fun testComputeFramingWall100Lnft() {
        val lines = TradeFormulas.computeFramingWall(100.0)

        // 100 lf @ 16 in oc = 75 studs. With 15% corners = 87 studs
        val studs = lines.find { it.description.contains("Stud", ignoreCase = true) }
        assertNotNull("Must include studs", studs)
        assertTrue("Stud count should be ~87 studs", studs!!.qty >= 85.0 && studs.qty <= 90.0)

        // Plates: bottom plate (100 lf) + double top plate (200 lf) = 300 lf
        val plates = lines.find { it.description.contains("plates", ignoreCase = true) }
        assertNotNull("Must include plates", plates)
        assertEquals(300.0, plates!!.qty, 0.01)

        // 16d nails
        val nails = lines.find { it.description.contains("16d", ignoreCase = true) }
        assertNotNull("Must include 16d nails", nails)
        assertTrue("Nails should be around 25 lbs", nails!!.qty >= 20.0)
    }

    @Test
    fun testComputeDrywall400Sqft() {
        val lines = TradeFormulas.computeDrywall(400.0)

        // 400 sqft / 32 = 12.5 -> with waste ~ 14 sheets
        val sheets = lines.find { it.unit == "sheet" }
        assertNotNull("Must include drywall sheets", sheets)
        assertEquals(14.0, sheets!!.qty, 0.01)

        // Incidentals
        val screws = lines.find { it.description.contains("screws", ignoreCase = true) }
        assertNotNull("Must include screws", screws)

        val mud = lines.find { it.description.contains("compound", ignoreCase = true) }
        assertNotNull("Must include mud", mud)

        val tape = lines.find { it.description.contains("tape", ignoreCase = true) }
        assertNotNull("Must include tape", tape)
    }

    @Test
    fun testComputePainting350Sqft() {
        val lines = TradeFormulas.computePainting(350.0, coats = 2)

        val primer = lines.find { it.description.contains("primer", ignoreCase = true) }
        assertNotNull("Must include primer", primer)
        assertEquals(1.0, primer!!.qty, 0.01)

        val paint = lines.find { it.description.contains("paint", ignoreCase = true) && !it.description.contains("primer") }
        assertNotNull("Must include finish paint", paint)
        assertEquals(2.0, paint!!.qty, 0.01) // 350 * 2 / 350 = 2 gal
    }

    @Test
    fun testMatchAndComputeBulkWork() {
        val framingResult = TradeFormulas.matchAndCompute("Frame 60 linear ft interior partition wall", Phases.FRAMING)
        assertNotNull("Must match framing linear feet", framingResult)
        assertTrue(framingResult!!.any { it.description.contains("Stud", ignoreCase = true) })

        val drywallResult = TradeFormulas.matchAndCompute("Hang and finish 500 sq ft drywall on walls", Phases.DRYWALL)
        assertNotNull("Must match drywall sqft", drywallResult)
        assertTrue(drywallResult!!.any { it.unit == "sheet" })
    }
}
