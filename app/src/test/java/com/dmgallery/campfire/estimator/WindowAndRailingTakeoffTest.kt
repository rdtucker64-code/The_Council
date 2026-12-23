package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowAndRailingTakeoffTest {

    private class InMemoryCostBookDao(private val items: List<CostBookEntity>) : CostBookDao {
        override suspend fun get(key: String): CostBookEntity? = items.firstOrNull { it.key == key }
        override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(items)
        override suspend fun count(): Int = items.size
        override suspend fun findByName(term: String): CostBookEntity? =
            items.firstOrNull { it.canonicalName.contains(term, ignoreCase = true) }
        override suspend fun findByTrade(trade: String): CostBookEntity? =
            items.firstOrNull { it.trade.equals(trade, ignoreCase = true) }
        override suspend fun getForTrade(trade: String): List<CostBookEntity> =
            items.filter { it.trade.equals(trade, ignoreCase = true) }
        override suspend fun upsert(entry: CostBookEntity) {}
        override suspend fun upsertAll(entries: List<CostBookEntity>) {}
        override suspend fun deleteAll() {}
    }

    @Test
    fun windowAndPtRailingJobProducesVisibleMaterialsNear10kWithSuppliesFee() = runBlocking {
        val brief = "remove and replace 5 windows along the rear of a house, 4x 36x60 1x 28x45, " +
            "also remove and replace 32lnft of pt deck railings and turned ballusters. " +
            "and 28lnft of pt stair railings and turned ballusters. contractor supplying all materials"

        // Realistic receipt cost book entries
        val costBook = InMemoryCostBookDao(
            listOf(
                CostBookEntity(
                    key = "win_36x60",
                    canonicalName = "36x60 Double-Hung Vinyl Replacement Window",
                    unit = "ea",
                    trade = "carpenter",
                    lastUnitCost = 625.0,
                    sampleCount = 4
                ),
                CostBookEntity(
                    key = "win_28x45",
                    canonicalName = "28x45 Double-Hung Vinyl Replacement Window",
                    unit = "ea",
                    trade = "carpenter",
                    lastUnitCost = 495.0,
                    sampleCount = 2
                ),
                CostBookEntity(
                    key = "pt_railing_lf",
                    canonicalName = "Pressure-Treated Deck & Stair Railing Top/Bottom Rails",
                    unit = "lf",
                    trade = "carpenter",
                    lastUnitCost = 22.50,
                    sampleCount = 6
                ),
                CostBookEntity(
                    key = "turned_baluster_ea",
                    canonicalName = "Pressure-Treated Turned Wood Baluster 2x2x36",
                    unit = "ea",
                    trade = "carpenter",
                    lastUnitCost = 4.75,
                    sampleCount = 12
                ),
                CostBookEntity(
                    key = "pt_post_4x4",
                    canonicalName = "4x4x8 Pressure-Treated Structural Railing Post",
                    unit = "ea",
                    trade = "carpenter",
                    lastUnitCost = 28.00,
                    sampleCount = 5
                ),
                CostBookEntity(
                    key = "ext_win_trim",
                    canonicalName = "PVC Exterior Window Casing Trim Kit",
                    unit = "ea",
                    trade = "carpenter",
                    lastUnitCost = 85.00,
                    sampleCount = 3
                )
            )
        )

        val scope = ScopeWorkflow(
            projectId = "p_win_rail",
            projectName = "Window and Railing Replacement",
            brief = brief,
            phases = listOf(
                WorkflowPhase(
                    id = "site_prep_and_protection",
                    name = "Site Prep and Demolition",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = "site_prep_and_protection", description = "Protect surrounding landscaping and ground areas", trade = "carpentry", qty = 1.0, unit = "lot"),
                        ScopeTaskItem(phaseId = "site_prep_and_protection", description = "Remove existing 5 windows along rear of house", trade = "carpentry", qty = 5.0, unit = "ea"),
                        ScopeTaskItem(phaseId = "site_prep_and_protection", description = "Remove existing 32 lf of PT deck railings", trade = "carpentry", qty = 32.0, unit = "lf"),
                        ScopeTaskItem(phaseId = "site_prep_and_protection", description = "Remove existing 28 lf of PT stair railings", trade = "carpentry", qty = 28.0, unit = "lf")
                    )
                ),
                WorkflowPhase(
                    id = "window_and_railing_replacement",
                    name = "Window and Railing Replacement",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = "window_and_railing_replacement", description = "Install new 4x 36x60 windows and 1x 28x45 window into existing rough openings", trade = "carpentry", qty = 5.0, unit = "ea"),
                        ScopeTaskItem(phaseId = "window_and_railing_replacement", description = "Install exterior window trim and casing around all 5 installed windows", trade = "carpentry", qty = 5.0, unit = "ea"),
                        ScopeTaskItem(phaseId = "window_and_railing_replacement", description = "Install new PT deck railings and turned balusters", trade = "carpentry", qty = 32.0, unit = "lf"),
                        ScopeTaskItem(phaseId = "window_and_railing_replacement", description = "Install new PT stair railings and turned balusters", trade = "carpentry", qty = 28.0, unit = "lf")
                    )
                ),
                WorkflowPhase(
                    id = "finishing_and_cleanup",
                    name = "Finishing and Cleanup",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = "finishing_and_cleanup", description = "Inspect all installed windows and railings for fit and alignment", trade = "carpentry", qty = 1.0, unit = "lot"),
                        ScopeTaskItem(phaseId = "finishing_and_cleanup", description = "Perform final site cleanup and remove debris", trade = "cleanup", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        var capturedPrompt = ""
        val takeoffSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String {
                capturedPrompt = user
                return """
                    TAKEOFF: window_and_railing_replacement | 36x60 Double-Hung Replacement Window | 4 | ea | 36x60 window | major | 600
                    TAKEOFF: window_and_railing_replacement | 28x45 Double-Hung Replacement Window | 1 | ea | 28x45 window | major | 480
                    TAKEOFF: window_and_railing_replacement | Exterior Window Casing Trim Kit | 5 | ea | window casing trim | major | 80
                    TAKEOFF: window_and_railing_replacement | PT Deck Railing Rails | 32 | lf | pt railing | major | 22
                    TAKEOFF: window_and_railing_replacement | PT Stair Railing Rails | 28 | lf | pt railing | major | 22
                    TAKEOFF: window_and_railing_replacement | Turned PT Balusters | 60 | lf | turned baluster | major | 14
                    TAKEOFF: window_and_railing_replacement | 4x4 PT Structural Railing Posts | 2 | ea | 4x4 pt post | major | 28
                    TAKEOFF: window_and_railing_replacement | Exterior Window Flashing Tape & Caulk | 5 | ea | flashing tape caulk | consumable | 18
                    TAKEOFF: window_and_railing_replacement | Exterior Structural Deck Screws | 2 | box | deck screws | consumable | 35
                """.trimIndent()
            }
        }

        // 5 days labor (40 hrs @ $65 = $2,600) + materials (~$5,686) + 8% supplies (~$455) + 15% markup (~$1,311) ~= $10k
        val result = ScopeCostCalculator.calculate(
            projectId = "p_win_rail",
            estimateId = "e_win_rail",
            scope = scope,
            costBookDao = costBook,
            answerEffects = AnswerEffects(
                takeoff = mapOf(
                    TakeoffKeys.DURATION_DAYS to 5.0,
                    TakeoffKeys.MARKUP_PCT to 0.15
                ),
                notes = listOf("Existing framing condition around window openings -> Existing framing is sound")
            ),
            session = takeoffSession
        )

        // 1. Prompt received brief, approved tasks, and clarifier notes
        assertTrue(capturedPrompt.contains("32lnft of pt deck railings"))
        assertTrue(capturedPrompt.contains("Existing framing is sound"))

        // 2. Windows, deck/stair rails, balusters (converted 60 lf -> 180 ea!), and 2 posts are visible lines
        val matLines = result.lines.filter { it.unit != "HRS" }
        assertTrue("36x60 windows must appear", matLines.any { it.description.contains("36x60") && it.qty == 4.0 && it.materialUnitCost == 625.0 })
        assertTrue("28x45 window must appear", matLines.any { it.description.contains("28x45") && it.qty == 1.0 && it.materialUnitCost == 495.0 })
        assertTrue("Deck railings must appear", matLines.any { it.description.contains("Deck Railing", ignoreCase = true) && it.qty == 32.0 && it.materialUnitCost == 22.50 })
        assertTrue("Stair railings must appear", matLines.any { it.description.contains("Stair Railing", ignoreCase = true) && it.qty == 28.0 && it.materialUnitCost == 22.50 })
        val balusters = matLines.firstOrNull { it.description.contains("Baluster", ignoreCase = true) }
        assertNotNull("Turned balusters must appear", balusters)
        assertEquals("60 lf of balusters must convert to 180 ea at 3/lf", 180.0, balusters!!.qty, 0.01)
        assertEquals("ea", balusters.unit)
        assertEquals(4.75, balusters.materialUnitCost, 0.01)
        assertTrue("2 PT posts must appear", matLines.any { it.description.contains("Post", ignoreCase = true) && it.qty == 2.0 && it.materialUnitCost == 28.0 })

        // 3. Consumable screws/tape dropped from LLM takeoff and handled via itemized hardware or supplies fee (no double counting)
        val suppliesFee = result.fees.firstOrNull { it.label == "Supplies & Consumables" }
        val hasItemizedHardware = result.lines.any { it.description.contains("Hardware", ignoreCase = true) || it.description.contains("Fastener", ignoreCase = true) }
        if (hasItemizedHardware) {
            assertNull("Supplies fee omitted when hardware/consumables are itemized directly", suppliesFee)
        } else {
            assertNotNull("Supplies fee added when no itemized hardware/consumables exist", suppliesFee)
        }

        // 4. Matched items are verified (priceUnverified == false), no parentheses in any description
        val modelLines = matLines.filter { it.phase == "window_and_railing_replacement" && (it.description.contains("window", ignoreCase = true) || it.description.contains("railing", ignoreCase = true) || it.description.contains("baluster", ignoreCase = true) || it.description.contains("post", ignoreCase = true)) && it.source == LineSource.COST_BOOK }
        assertTrue(modelLines.isNotEmpty() && modelLines.all { !it.priceUnverified })
        assertTrue("No parentheses allowed in estimate line descriptions", result.lines.none { it.description.contains("(") || it.description.contains(")") })
        val linesWithParens = result.lines.filter { it.description.contains("(") || it.description.contains(")") }
        if (linesWithParens.isNotEmpty()) {
            org.junit.Assert.fail("Found parentheses in descriptions: " + linesWithParens.map { it.description })
        }

        // 5. Grand total lands near $10k
        val totals = EstimateMath.summarize(result.lines, result.fees)
        assertTrue(
            "Expected grand total near $10k (got ${totals.grandTotal})",
            totals.grandTotal in 9000.0..11500.0
        )
    }

    @Test
    fun unmatchedPriceIsTaggedUnverifiedAndSameNameQuantitiesAreSummed() = runBlocking {
        val emptyCostBook = InMemoryCostBookDao(emptyList())
        val scope = ScopeWorkflow(
            projectId = "p_sum",
            projectName = "Railing Replacement",
            brief = "Replace 32 lf deck railing and 28 lf stair railing",
            phases = listOf(
                WorkflowPhase(
                    id = "railing",
                    name = "Railing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = "railing", description = "Install 32 lf PT railing", trade = "carpentry", qty = 32.0, unit = "lf"),
                        ScopeTaskItem(phaseId = "railing", description = "Install 28 lf PT railing", trade = "carpentry", qty = 28.0, unit = "lf")
                    )
                )
            )
        )

        val duplicateNameSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                TAKEOFF: railing | PT Wood Railing Assembly | 32 | lf | pt railing | major | 25
                TAKEOFF: railing | PT Wood Railing Assembly | 28 | lf | pt railing | major | 25
            """.trimIndent()
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p_sum",
            estimateId = "e_sum",
            scope = scope,
            costBookDao = emptyCostBook,
            session = duplicateNameSession
        )

        val railLine = result.lines.firstOrNull { it.description.contains("PT Wood Railing Assembly") }
        assertNotNull(railLine)
        assertEquals("Duplicate non-incidental lines must SUM (32 + 28 = 60), not max", 60.0, railLine!!.qty, 0.01)
        assertTrue("Unmatched item must be tagged priceUnverified = true", railLine.priceUnverified)
    }

    @Test
    fun unknownQuantityCarriesNeedsMeasurementAndBlocksQuotePresentation() = runBlocking {
        val emptyCostBook = InMemoryCostBookDao(emptyList())
        val scope = ScopeWorkflow(
            projectId = "p_meas",
            projectName = "Baluster Install",
            brief = "Install turned balusters on deck",
            phases = listOf(
                WorkflowPhase(
                    id = "railing",
                    name = "Railing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "railing",
                            description = "Install new turned balusters between deck railing sections",
                            trade = "carpentry",
                            qty = 0.0,
                            unit = "ea",
                            qtyKnown = false,
                            qtySource = QtySource.UNKNOWN
                        )
                    )
                )
            )
        )

        val unknownQtySession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = "TAKEOFF: railing | Turned PT Balusters | unknown | ea | turned baluster | major | 5.00"
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p_meas",
            estimateId = "e_meas",
            scope = scope,
            costBookDao = emptyCostBook,
            session = unknownQtySession
        )

        val balusterLine = result.lines.firstOrNull { it.description.contains("Baluster", ignoreCase = true) }
        assertNotNull(balusterLine)
        assertTrue("Unknown qty must carry needsMeasurement = true", balusterLine!!.needsMeasurement)
        assertEquals(0.0, balusterLine.qty, 0.001)
        assertEquals(0.0, balusterLine.materialTotal, 0.001)

        val presentation = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, hideMarkup = false)
        assertTrue("EstimateMath.present must flag hasUnmeasuredLines = true", presentation.hasUnmeasuredLines)
        assertTrue(presentation.unmeasuredDescriptions.any { it.contains("Baluster", ignoreCase = true) })

        // Once user enters a measurement (qty = 96), needsMeasurement clears and total unblocks
        val measuredLines = result.lines.map {
            if (it.id == balusterLine.id) it.copy(qty = 96.0, materialTotal = Money.round(96.0 * it.materialUnitCost), needsMeasurement = false) else it
        }
        val unblocked = EstimateMath.present(measuredLines, result.fees, DisplayMode.ITEMIZED, hideMarkup = false)
        assertFalse("Entering measurement must unblock presentation", unblocked.hasUnmeasuredLines)
    }

    @Test
    fun costBookMatcherConvertsBoardLengthAndRejectsDimensionMismatch() {
        val entries = listOf(
            CostBookEntity(key = "w36", canonicalName = "36x60 Vinyl Window", unit = "ea", trade = "carpenter", lastUnitCost = 625.0, sampleCount = 3),
            CostBookEntity(key = "w28", canonicalName = "28x45 Vinyl Window", unit = "ea", trade = "carpenter", lastUnitCost = 495.0, sampleCount = 2),
            CostBookEntity(key = "rail8", canonicalName = "8 ft PT Railing Section", unit = "ea", trade = "carpenter", lastUnitCost = 96.0, sampleCount = 4)
        )

        val m36 = CostBookMatcher.match("36x60 window", "36x60 Window", 4.0, "ea", entries)
        assertNotNull(m36)
        assertEquals("w36", m36!!.matchedEntry.key)
        assertEquals(625.0, m36.unitCost, 0.01)

        val m28 = CostBookMatcher.match("28x45 window", "28x45 Window", 1.0, "ea", entries)
        assertNotNull(m28)
        assertEquals("w28", m28!!.matchedEntry.key)
        assertEquals(495.0, m28.unitCost, 0.01)

        // 32 lf of railing against an 8 ft PT Railing Section receipt -> 4 ea @ $96
        val rail = CostBookMatcher.match("pt railing", "PT Deck Railing", 32.0, "lf", entries)
        assertNotNull(rail)
        assertEquals(4.0, rail!!.effectiveQty, 0.01)
        assertEquals("ea", rail.effectiveUnit)
        assertEquals(96.0, rail.unitCost, 0.01)
    }
}
