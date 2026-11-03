package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculateTest {

    @Test
    fun testFractions() {
        val r1 = CalculateTools.evaluateExpression("3/4 + 1/2")
        assertEquals("1.25", r1)

        val r2 = CalculateTools.evaluateExpression("1/3 * 3")
        assertEquals("1", r2)

        val r3 = CalculateTools.evaluateExpression("3 1/2 + 2 1/4")
        assertEquals("5.75", r3)
    }

    @Test
    fun testFtInParsing() {
        val r1 = CalculateTools.evaluateExpression("5' 3 1/2\"")
        assertEquals("63.5 in = 5' 3 1/2\"", r1)

        val r2 = CalculateTools.evaluateExpression("5'-3 1/2\"")
        assertEquals("63.5 in = 5' 3 1/2\"", r2)

        val r3 = CalculateTools.evaluateExpression("5' 3-1/2\"")
        assertEquals("63.5 in = 5' 3 1/2\"", r3)

        val r4 = CalculateTools.evaluateExpression("5ft 3in")
        assertEquals("63 in = 5' 3\"", r4)

        val r5 = CalculateTools.evaluateExpression("5' 3 1/2\" + 2' 9 3/4\"")
        assertEquals("97.25 in = 8' 1 1/4\"", r5)
    }

    @Test
    fun testNestedParentheses() {
        val r1 = CalculateTools.evaluateExpression("((2 + 3) * (4 + 1)) ^ 2")
        assertEquals("625", r1)

        val r2 = CalculateTools.evaluateExpression("2 * (3 + (4 * (5 - 2)))")
        assertEquals("30", r2)
    }

    @Test
    fun testDivideByZero() {
        val tool = CalculateTools()
        val r1 = tool.calculate("10 / 0")
        assertTrue(r1.startsWith("Could not calculate: Division by zero"))

        val r2 = tool.calculate("5 / (2 - 2)")
        assertTrue(r2.startsWith("Could not calculate: Division by zero"))
    }

    @Test
    fun testFeetSubtractionAndAddition() {
        // 10' - 4' = 6' 0" (72 inches)
        val r1 = CalculateTools.evaluateExpression("10' - 4'")
        assertEquals("72 in = 6' 0\"", r1)

        // 10' + 4' = 14' 0" (168 inches)
        val r2 = CalculateTools.evaluateExpression("10' + 4'")
        assertEquals("168 in = 14' 0\"", r2)

        // 5'-3" = 5' 3" (63 inches)
        val r3 = CalculateTools.evaluateExpression("5'-3\"")
        assertEquals("63 in = 5' 3\"", r3)

        // 5' 3 1/2" + 2' 9 3/4" = 8' 1 1/4" (97.25 inches)
        val r4 = CalculateTools.evaluateExpression("5' 3 1/2\" + 2' 9 3/4\"")
        assertEquals("97.25 in = 8' 1 1/4\"", r4)
    }

    @Test
    fun testPercentages() {
        // 150 + 20% = 180
        val r1 = CalculateTools.evaluateExpression("150 + 20%")
        assertEquals("180", r1)

        // 150 - 20% = 120
        val r2 = CalculateTools.evaluateExpression("150 - 20%")
        assertEquals("120", r2)

        // 20% of 150 = 30
        val r3 = CalculateTools.evaluateExpression("20% of 150")
        assertEquals("30", r3)

        // Standalone 20% = 0.2
        val r4 = CalculateTools.evaluateExpression("20%")
        assertEquals("0.2", r4)
    }

    @Test
    fun testExponentiationAndNegation() {
        // -2^2 should be -4
        val r1 = CalculateTools.evaluateExpression("-2^2")
        assertEquals("-4", r1)

        // 2^-2 should be 0.25
        val r2 = CalculateTools.evaluateExpression("2^-2")
        assertEquals("0.25", r2)

        // (-2)^2 should be 4
        val r3 = CalculateTools.evaluateExpression("(-2)^2")
        assertEquals("4", r3)
    }

    @Test
    fun testUnitDimensionsAndArea() {
        // 10' * 12' = 120 sq ft = 17280 sq in
        val rArea = CalculateTools.evaluateExpression("10' * 12'")
        assertEquals("17280 sq in = 120 sq ft", rArea)

        // 10' / 2' = scalar ratio 5
        val rRatio = CalculateTools.evaluateExpression("10' / 2'")
        assertEquals("5", rRatio)

        // 12 * 10' = 120 ft (1440 in)
        val rScalarMult = CalculateTools.evaluateExpression("12 * 10'")
        assertEquals("1440 in = 120' 0\"", rScalarMult)
    }

    @Test
    fun testHelpers() {
        // boardfeet(thicknessIn, widthIn, lengthFt) -> (2 * 6 * 10) / 12 = 10
        val rBf = CalculateTools.evaluateExpression("boardfeet(2, 6, 10)")
        assertEquals("10", rBf)

        // 12 2x6 at 10ft -> 12 * 10 = 120
        val rBf12 = CalculateTools.evaluateExpression("12 * boardfeet(2, 6, 10)")
        assertEquals("120", rBf12)

        // sqft(lengthFt, widthFt) -> (10 * 12) * (12 * 12) = 17280 sq in = 120 sq ft
        val rSqft = CalculateTools.evaluateExpression("sqft(10, 12)")
        assertEquals("17280 sq in = 120 sq ft", rSqft)

        // cuyd(lengthFt, widthFt, depthIn) -> (10 * 12 * (4 / 12)) / 27 = 40 / 27 = 1.4815
        val rCuyd = CalculateTools.evaluateExpression("cuyd(10, 12, 4)")
        assertEquals("1.4815", rCuyd)

        // area_circle(r) -> pi * 2^2 = 12.5664
        val rArea = CalculateTools.evaluateExpression("area_circle(2)")
        assertEquals("12.5664", rArea)

        // pythag(a, b) -> sqrt(3^2 + 4^2) = 5
        val rPythag = CalculateTools.evaluateExpression("pythag(3, 4)")
        assertEquals("5", rPythag)
    }
}
