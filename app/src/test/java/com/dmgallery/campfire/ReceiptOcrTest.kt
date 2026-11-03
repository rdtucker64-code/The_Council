package com.dmgallery.campfire

import com.dmgallery.campfire.estimator.receipts.GeometricRowReconstructor
import com.dmgallery.campfire.estimator.receipts.OcrFragment
import com.dmgallery.campfire.estimator.receipts.OcrPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptOcrTest {

    @Test
    fun testTiltedTwoColumnReceiptRowReconstruction() {
        val tan3 = kotlin.math.tan(Math.toRadians(3.0))

        fun makeRotatedBox(text: String, leftX: Int, rightX: Int, baseY: Int, height: Int): OcrFragment {
            val y0 = (baseY + leftX * tan3).toInt()
            val y1 = (baseY + rightX * tan3).toInt()
            val corner0 = OcrPoint(leftX, y0)
            val corner1 = OcrPoint(rightX, y1)
            val corner2 = OcrPoint(rightX, y1 + height)
            val corner3 = OcrPoint(leftX, y0 + height)
            val top = minOf(y0, y1)
            val bottom = maxOf(y0, y1) + height

            return OcrFragment(
                text = text,
                left = leftX,
                top = top,
                right = rightX,
                bottom = bottom,
                cornerPoints = listOf(corner0, corner1, corner2, corner3)
            )
        }

        val fragments = listOf(
            makeRotatedBox("954434 5-GAL BUCKET", leftX = 50, rightX = 350, baseY = 100, height = 20),
            makeRotatedBox("61.62", leftX = 600, rightX = 680, baseY = 100, height = 20),

            makeRotatedBox("100234 2X4X8 SPF STUD", leftX = 50, rightX = 380, baseY = 200, height = 20),
            makeRotatedBox("4.15", leftX = 600, rightX = 670, baseY = 200, height = 20),

            makeRotatedBox("88321 GRK STRUCTURAL SCREWS", leftX = 50, rightX = 420, baseY = 300, height = 20),
            makeRotatedBox("36.50", leftX = 600, rightX = 680, baseY = 300, height = 20)
        )

        val estimatedSkew = GeometricRowReconstructor.estimatePageSkewDegrees(fragments)
        assertTrue("Estimated skew should be close to 3.0 degrees", kotlin.math.abs(estimatedSkew - 3.0) < 0.5)

        val rows = GeometricRowReconstructor.buildRows(fragments)
        assertEquals("Should build exactly 3 rows", 3, rows.size)

        assertEquals("Row 1 joins description and price with two spaces", "954434 5-GAL BUCKET  61.62", rows[0].text)
        assertEquals("Row 2 joins description and price with two spaces", "100234 2X4X8 SPF STUD  4.15", rows[1].text)
        assertEquals("Row 3 joins description and price with two spaces", "88321 GRK STRUCTURAL SCREWS  36.50", rows[2].text)
    }

    @Test
    fun testExcessiveSkewGuard() {
        val tan20 = kotlin.math.tan(Math.toRadians(20.0))
        fun makeSkewedBox(text: String, leftX: Int, rightX: Int, baseY: Int, height: Int): OcrFragment {
            val y0 = (baseY + leftX * tan20).toInt()
            val y1 = (baseY + rightX * tan20).toInt()
            val corner0 = OcrPoint(leftX, y0)
            val corner1 = OcrPoint(rightX, y1)
            return OcrFragment(
                text = text,
                left = leftX,
                top = minOf(y0, y1),
                right = rightX,
                bottom = maxOf(y0, y1) + height,
                cornerPoints = listOf(corner0, corner1)
            )
        }

        val fragments = listOf(
            makeSkewedBox("WIDE PRODUCT LINE TEXT SAMPLE", 50, 400, 100, 20)
        )

        val estimatedSkew = GeometricRowReconstructor.estimatePageSkewDegrees(fragments)
        assertEquals("Skew over 15 degrees should fallback to 0.0", 0.0, estimatedSkew, 0.001)
    }
}