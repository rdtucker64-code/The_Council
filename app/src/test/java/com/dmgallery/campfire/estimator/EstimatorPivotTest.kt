package com.dmgallery.campfire.estimator

import com.dmgallery.campfire.AssistantPromptAssembler
import com.dmgallery.campfire.ChatClarificationTools
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Estimator Pivot Behavior Suite ("Chat Scopes, Code Does Math" — docs/ESTIMATOR_PIVOT_SPEC.md).
 *
 * Uses varied jobs and wordings (detached 20x24 garage framing/sheathing, 18x10 back porch redeck,
 * mudroom tile & trim, pantry closet remodel, general-chat city/price follow-ups) rather than
 * copying shower/deck/wall fixtures.
 */
class EstimatorPivotTest {

    private class InMemoryCostBookDao(
        private val entries: List<CostBookEntity>
    ) : CostBookDao {
        override suspend fun get(key: String): CostBookEntity? = entries.firstOrNull { it.key == key }
        override suspend fun getForTrade(trade: String): List<CostBookEntity> =
            entries.filter { it.trade.equals(trade, ignoreCase = true) }
        override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(entries)
        override suspend fun count(): Int = entries.size
        override suspend fun findByName(term: String): CostBookEntity? =
            entries.filter { it.canonicalName.contains(term, ignoreCase = true) }.maxByOrNull { it.sampleCount }
        override suspend fun findByTrade(trade: String): CostBookEntity? =
            entries.filter { it.trade.equals(trade, ignoreCase = true) && it.sampleCount > 0 }.maxByOrNull { it.sampleCount }
        override suspend fun upsertAll(entries: List<CostBookEntity>) {}
        override suspend fun upsert(entry: CostBookEntity) {}
        override suspend fun deleteAll() {}
    }

    private class ScriptedLlmSession(private vararg val replies: String) : LlmSession {
        var calls = 0
        override suspend fun generate(
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            imagePath: String?,
            thinking: Boolean
        ): String {
            val idx = calls.coerceAtMost(replies.lastIndex)
            calls++
            return replies[idx]
        }
    }

    // 1. Brief facts suppress redundant questions; duplicate question keys & topics collapse
    @Test
    fun briefFactsSuppressRedundantQuestions_andDuplicateTopicsCollapse() {
        val garageBrief = "Frame and sheath a 20x24 detached garage with 10 ft 2x6 walls at 24 in OC. 3 days."
        val intake = BriefIntakeEngine.extractDeterministic(garageBrief)
        val factKeys = intake.facts.map { it.key }.toSet()

        assertTrue("Must extract wall.stud_spacing_in from brief", "wall.stud_spacing_in" in factKeys)
        assertTrue("Must extract wall.height_ft from brief", "wall.height_ft" in factKeys)
        assertTrue("Must extract job.duration_days from brief", TakeoffKeys.DURATION_DAYS in factKeys)

        val candidateQuestions = listOf(
            Question(
                id = "q_stud_1",
                prompt = "What stud spacing are you framing at?",
                kind = QuestionKind.CHOICE,
                bindsTo = "wall.stud_spacing_in",
                options = listOf(QuestionOption("16", "16 in OC"), QuestionOption("24", "24 in OC"))
            ),
            Question(
                id = "q_stud_2",
                prompt = "Are the studs 16 in OC or 24 in OC?",
                kind = QuestionKind.CHOICE,
                options = listOf(QuestionOption("16", "16 in OC"), QuestionOption("24", "24 in OC"))
            ),
            Question(
                id = "q_dur_dup",
                prompt = "How long do you expect this project to take?",
                kind = QuestionKind.CHOICE,
                targetKey = TakeoffKeys.DURATION_DAYS,
                options = listOf(QuestionOption("3d", "3 days", numeric = 3.0))
            ),
            Question(
                id = "q_sheath_a",
                prompt = "Which sheathing thickness do you want?",
                kind = QuestionKind.CHOICE,
                bindsTo = "wall.sheathing_type",
                options = listOf(QuestionOption("osb_716", "7/16 in OSB"), QuestionOption("ply_12", "1/2 in CDX plywood"))
            ),
            Question(
                id = "q_sheath_b",
                prompt = "What wall sheathing should we use?",
                kind = QuestionKind.CHOICE,
                bindsTo = "wall.sheathing_type",
                options = listOf(QuestionOption("osb_716", "7/16 in OSB"), QuestionOption("ply_12", "1/2 in CDX plywood"))
            )
        )

        val filtered = QuestionHygiene.deduplicateAndFilter(candidateQuestions, intake.facts, garageBrief)
        assertEquals("Only the single unanswered sheathing question should survive", 1, filtered.size)
        assertEquals("q_sheath_a", filtered.first().id)

        // Even when stud spacing is NOT in brief, two stud spacing questions must collapse to 1
        val briefNoSpacing = "Frame a 20x24 detached garage with 10 ft 2x6 walls."
        val collapsed = QuestionHygiene.deduplicateAndFilter(candidateQuestions.take(2), emptyList(), briefNoSpacing)
        assertEquals("Duplicate stud spacing questions must collapse to one", 1, collapsed.size)
    }

    // 2. Question answer types match; no diagnostic template options; no CLARIFY: leak in general chat
    @Test
    fun questionAnswerTypesMatch_andNoDiagnosticTemplateOrClarifyLeak() {
        val assembledPrompt = AssistantPromptAssembler.assemble(includeClarifyHint = true)
        assertFalse("Assistant prompt must NOT contain diagnostic template options", assembledPrompt.contains("Runs briefly then stops"))
        assertFalse("Assistant prompt must NOT contain 'Doesn't start'", assembledPrompt.contains("Doesn't start"))

        val leakedReply = "Happy to help estimate that.\n" +
            "CLARIFY: city | What city and state is the job in? | Local pricing varies | Doesn't start, Runs briefly then stops, Grinds | choice\n" +
            "Also let me know your lumber yard price. CLARIFY: price | What is your local 2x6 stud price? | Unit cost | Doesn't start, Grinds | choice"
        val extracted = ChatClarificationTools.extractClarifyMarkers(leakedReply, maxQuestions = 2)
        assertFalse("Cleaned chat reply must never leak CLARIFY: prefix", extracted.cleanedText.contains("CLARIFY:", ignoreCase = true))
        assertTrue("Diagnostic template options must be rejected for city/price questions", extracted.questions.isEmpty())

        // Verify typed IntakeQuestion mapping for all 5 answer types
        assertEquals(QuestionKind.CHOICE, IntakeQuestion("q1", "Finish level?", "choice", listOf("Standard", "Premium")).toQuestion().kind)
        assertEquals(QuestionKind.YES_NO, IntakeQuestion("q2", "Pulling a permit?", "yes_no").toQuestion().kind)
        assertEquals(QuestionKind.NUMERIC, IntakeQuestion("q3", "How many windows?", "numeric", bindsTo = "openings.windows").toQuestion().kind)
        assertEquals(QuestionKind.DIMENSIONS, IntakeQuestion("q4", "Room dimensions?", "dimensions").toQuestion().kind)
        assertEquals(QuestionKind.FREE_TEXT, IntakeQuestion("q5", "What city and state is the job in?", "free_text").toQuestion().kind)
    }

    // 3. Invalid JSON retries once; persistent invalid JSON falls back visibly, never inventing totals
    @Test
    fun invalidJsonRetriesOnce_andFallsBackVisiblyWhenStillInvalid() = runBlocking {
        val scope = ScopeWorkflow(
            projectId = "p-json-retry",
            projectName = "Mudroom Tile",
            brief = "Install 90 sqft porcelain tile in a mudroom.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Mudroom Tile",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install porcelain floor tile", trade = "tile", qty = 90.0, unit = "sqft", qtyKnown = true))
                )
            )
        )

        // Case A: First response invalid, retry succeeds
        val recoveringSession = ScriptedLlmSession(
            "Sure! Here are your materials: 100 sqft tile = $500",
            """{"lines":[{"phase":"Mudroom Tile","item":"Porcelain floor tile 12x24","quantity":100,"unit":"sqft","supply":"contractor","basis":"90 sqft plus 10% cut waste","confidence":0.9}]}"""
        )
        val okRes = JsonTakeoffEngine.propose(scope.brief, scope, emptyList(), emptyList(), AnswerEffects(), recoveringSession)
        assertTrue("Should succeed on repair retry", okRes.succeeded)
        assertTrue("Should record that a retry occurred", okRes.retried)
        assertEquals("Should call LLM exactly twice (initial + 1 retry)", 2, recoveringSession.calls)
        assertEquals(1, okRes.lines.size)

        // Case B: Both responses invalid -> visible fallback warning, 0 lines
        val brokenSession = ScriptedLlmSession("not json at all", "still { broken json")
        val failRes = JsonTakeoffEngine.propose(scope.brief, scope, emptyList(), emptyList(), AnswerEffects(), brokenSession)
        assertFalse("Persistent invalid JSON must not report succeeded", failRes.succeeded)
        assertTrue("Persistent invalid JSON must emit visible warning", failRes.warnings.isNotEmpty())
        assertTrue("Persistent invalid JSON must return empty lines, never invented totals", failRes.lines.isEmpty())
    }

    // 4. Missing units, negative/zero quantities, and absurd quantities are flagged and excluded from totals
    @Test
    fun missingUnitsNegativeAndAbsurdQuantitiesFlaggedNeverTotaledSilently() {
        val garageScope = ScopeWorkflow(
            projectId = "p-val",
            projectName = "Detached Garage Walls",
            brief = "Frame and sheath exterior walls of a 20x24 detached garage, 10 ft walls.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Wall Framing",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FRAMING, description = "Frame 20x24 garage walls", trade = "carpenter", qty = 88.0, unit = "lf", qtyKnown = true))
                )
            )
        )
        val rawJson = """
            {
              "lines": [
                {"phase":"Wall Framing","item":"Mystery fastener pack","quantity":3,"unit":"","supply":"contractor","estimated_unit_cost":25.0},
                {"phase":"Wall Framing","item":"2x6 sill gasket","quantity":-5,"unit":"roll","supply":"contractor","estimated_unit_cost":15.0},
                {"phase":"Wall Framing","item":"2x6 x 10 ft KD stud","quantity":1,"unit":"ea","supply":"contractor","estimated_unit_cost":12.0,"basis":"model hallucinated 1 stud"},
                {"phase":"Wall Framing","item":"7/16 in OSB wall sheathing 4x8","quantity":2,"unit":"sheet","supply":"contractor","estimated_unit_cost":18.0,"basis":"model hallucinated 2 sheets"}
              ]
            }
        """.trimIndent()

        val parsed = JsonTakeoffEngine.parseJson(rawJson, listOf(Phases.FRAMING), mapOf(Phases.FRAMING to "Wall Framing"))
        val facts = BriefIntakeEngine.extractDeterministic(garageScope.brief).facts
        val validated = TakeoffValidator.validateAndPrice(
            proposedLines = parsed.lines,
            estimateId = "est-val",
            approvedScope = garageScope,
            facts = facts,
            costBookEntries = CostBookDefaults.ENTRIES
        )

        assertTrue("All 4 malformed/absurd lines must be flagged needsMeasurement", validated.lines.all { it.needsMeasurement })
        assertEquals("Flagged malformed/absurd lines must contribute $0.00 to material totals", 0.0, validated.lines.sumOf { it.materialTotal }, 0.001)
        assertTrue("Must emit explicit warnings for missing unit, negative qty, and absurd stud/OSB counts", validated.warnings.size >= 4)
    }

    // 5. Model-supplied totals are ignored; code recomputes exact line/phase/markup/grand totals
    @Test
    fun modelSuppliedTotalsIgnored_codeRecomputesExactTotals() {
        val pantryScope = ScopeWorkflow(
            projectId = "p-math",
            projectName = "Pantry Closet Build",
            brief = "Build and paint a 6x8 walk-in pantry closet.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang and finish drywall", trade = "drywall", qty = 224.0, unit = "sqft", qtyKnown = true))
                )
            )
        )

        val receiptCatalog = listOf(
            CostBookEntity(
                key = "drywall_sheet_4x8",
                canonicalName = "1/2 in Drywall Sheet 4x8",
                trade = Phases.DRYWALL,
                unit = "sheet",
                lastUnitCost = 14.37,
                medianUnitCost = 14.37,
                sampleCount = 3,
                updatedAt = 1L
            )
        )

        // Model deliberately lies about totals ($9999.99) and proposes fractional 7.2 sheets
        val rawJson = """
            {
              "lines": [
                {
                  "phase": "Drywall",
                  "item": "1/2 in Drywall Sheet 4x8",
                  "quantity": 7.2,
                  "unit": "sheet",
                  "supply": "contractor",
                  "basis": "224 sqft / 32 sqft per sheet plus waste",
                  "confidence": 0.9,
                  "line_total": 9999.99,
                  "subtotal": 9999.99,
                  "grand_total": 12345.67
                }
              ]
            }
        """.trimIndent()

        val parsed = JsonTakeoffEngine.parseJson(rawJson, listOf(Phases.DRYWALL), mapOf(Phases.DRYWALL to "Drywall"))
        val validated = TakeoffValidator.validateAndPrice(
            proposedLines = parsed.lines,
            estimateId = "est-math",
            approvedScope = pantryScope,
            costBookEntries = receiptCatalog
        )

        assertEquals(1, validated.lines.size)
        val line = validated.lines.first()
        assertEquals("7.2 sheets must package-round UP to 8 whole sheets in code", 8.0, line.qty, 0.001)
        assertEquals("Must use receipt unit price $14.37", 14.37, line.materialUnitCost, 0.001)
        assertEquals("Code must compute 8 * 14.37 = $114.96 and IGNORE model's $9999.99", 114.96, line.materialTotal, 0.001)
        assertFalse("Receipt-matched price must be verified", line.priceUnverified)
        assertEquals(LineSource.RECEIPT, line.source)
        assertEquals("224 sqft / 32 sqft per sheet plus waste", line.basis)
    }

    // 6. Customer-supplied primaries ($0 + label, companions billed), exclusions, and no-tarps ruling survive handoff
    @Test
    fun customerSuppliedAndExclusionsSurviveHandoff_andTarpsNeverBilled() {
        val scope = ScopeWorkflow(
            projectId = "p-supply",
            projectName = "Mudroom Tile & Framing",
            brief = "Install homeowner-supplied porcelain floor tile in mudroom; header material excluded; KD bottom plate, no PT sill.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Mudroom Tile",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install mudroom porcelain tile", trade = "tile", qty = 80.0, unit = "sqft", qtyKnown = true))
                )
            )
        )
        val intake = BriefIntakeEngine.extractDeterministic(scope.brief)
        val rawJson = """
            {
              "lines": [
                {"phase":"Mudroom Tile","item":"Porcelain floor tile 12x24","quantity":88,"unit":"sqft","supply":"customer","estimated_unit_cost":6.50,"basis":"80 sqft + 10%"},
                {"phase":"Mudroom Tile","item":"Modified thinset mortar 50 lb bag","quantity":2.2,"unit":"bag","supply":"contractor","estimated_unit_cost":24.00,"basis":"80 sqft coverage"},
                {"phase":"Mudroom Tile","item":"Canvas drop cloth tarp","quantity":2,"unit":"ea","supply":"contractor","estimated_unit_cost":22.00,"basis":"floor protection"},
                {"phase":"Mudroom Tile","item":"Ram board floor protection roll","quantity":1,"unit":"roll","supply":"contractor","estimated_unit_cost":49.00,"basis":"hallway protection"},
                {"phase":"Mudroom Tile","item":"2x10 LVL header material","quantity":2,"unit":"ea","supply":"contractor","estimated_unit_cost":85.00,"basis":"door opening"},
                {"phase":"Mudroom Tile","item":"Tapcon concrete anchor screws","quantity":1,"unit":"box","supply":"contractor","estimated_unit_cost":28.00,"basis":"sill"}
              ]
            }
        """.trimIndent()

        val parsed = JsonTakeoffEngine.parseJson(rawJson, listOf(Phases.FLOORING), mapOf(Phases.FLOORING to "Mudroom Tile"))
        val validated = TakeoffValidator.validateAndPrice(
            proposedLines = parsed.lines,
            estimateId = "est-sup",
            approvedScope = scope,
            facts = intake.facts,
            exclusions = intake.exclusions,
            costBookEntries = emptyList()
        )

        val tile = validated.lines.firstOrNull { it.description.contains("Porcelain", ignoreCase = true) }
        val thinset = validated.lines.firstOrNull { it.description.contains("thinset", ignoreCase = true) }
        val ramBoard = validated.lines.firstOrNull { it.description.contains("Ram board", ignoreCase = true) }

        assertNotNull("Customer-supplied tile must be present", tile)
        assertEquals("Customer-supplied primary must be $0", 0.0, tile!!.materialTotal, 0.001)
        assertTrue("Must be labelled Customer supplied", tile.description.contains("Customer supplied", ignoreCase = true))

        assertNotNull("Contractor companion thinset must be billed", thinset)
        assertEquals("2.2 bags must package-round UP to 3 whole bags", 3.0, thinset!!.qty, 0.001)
        assertEquals(72.0, thinset.materialTotal, 0.001)

        assertNotNull("Ram board remains billable when used", ramBoard)
        assertTrue("Tarps/drop cloths must NEVER be billed", validated.lines.none { it.description.contains("tarp", ignoreCase = true) || it.description.contains("drop cloth", ignoreCase = true) })
        assertTrue("Excluded header material must be dropped", validated.lines.none { it.description.contains("header", ignoreCase = true) })
        assertTrue("Excluded Tapcons/PT sill must be dropped", validated.lines.none { it.description.contains("tapcon", ignoreCase = true) })
    }

    // 7 & 8. Markup distribution exact to the cent; summary & itemized identical totals; markup hidden from customer
    @Test
    fun markupDistributionExactToCent_andSummaryItemizedIdenticalTotals() {
        val lines = listOf(
            EstimateLineEntity("l1", "e1", Phases.DEMO, "demo", "Labor", 4.0, "HRS", 0.0, 55.0, 0.0, 0.0, 220.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("l2", "e1", Phases.FRAMING, "carpenter", "Labor", 12.0, "HRS", 0.0, 67.5, 0.0, 0.0, 810.0, LineSource.CALCULATOR, 0.9, 1),
            EstimateLineEntity("l3", "e1", Phases.FRAMING, "carpenter", "2x4 KD Studs", 45.0, "ea", 5.33, 0.0, 0.0, 239.85, 0.0, LineSource.COST_BOOK, 0.9, 2),
            EstimateLineEntity("l4", "e1", Phases.PAINT, "paint", "Labor", 6.0, "HRS", 0.0, 55.0, 0.0, 0.0, 330.0, LineSource.CALCULATOR, 0.9, 3),
            EstimateLineEntity("l5", "e1", Phases.PAINT, "paint", "Interior Latex Paint 1 gal", 3.0, "gal", 42.19, 0.0, 0.0, 126.57, 0.0, LineSource.COST_BOOK, 0.9, 4)
        )
        val fees = listOf(
            EstimateFeeEntity("f1", "e1", FeeKinds.MARKUP, "Markup", ratePct = 0.15, flatAmount = 0.0, appliesTo = "materials", computedAmount = 0.0, hiddenFromCustomer = true, sortOrder = 0)
        )

        val itemized = EstimateMath.present(lines, fees, DisplayMode.ITEMIZED, hideMarkup = true)
        val summary = EstimateMath.present(lines, fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)

        assertEquals("Summary and itemized grand totals must be identical to the cent", itemized.totals.grandTotal, summary.totals.grandTotal, 0.001)
        val expectedMarkup = Money.round((239.85 + 126.57) * 0.15)
        assertEquals("Distributed phase markup shares must sum exactly to markup amount", expectedMarkup, Money.round(summary.phases.sumOf { it.markupShare }), 0.001)
        assertTrue("Customer fees must never contain a separate Markup line", summary.feesAsShown.none { it.label.contains("markup", ignoreCase = true) })
        assertEquals("Rolled-up hidden fees must be $0 because markup folds into phase labour", 0.0, summary.rolledUpHiddenFees, 0.001)
    }

    // 9. Varied wall-scale job (20x24 detached garage, 10 ft walls, 24 in OC) produces perimeter-scale takeoff without hardcoding fixture totals
    @Test
    fun variedWallScaleGarageJob_producesPerimeterScaleTakeoffFromStructuredFacts() = runBlocking {
        val garageBrief = "Frame and sheath exterior walls only on a 20x24 detached garage. 10 ft 2x6 walls at 24 in OC, OSB sheathing, double top plate, KD bottom plate, no PT sill. Header material excluded. 3 days."
        val scope = ScopeWorkflow(
            projectId = "p-garage",
            projectName = "20x24 Detached Garage Walls",
            brief = garageBrief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Wall Framing & Sheathing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FRAMING, description = "Frame 2x6 exterior walls and double top plate", trade = "carpenter", qty = 88.0, unit = "lf", qtyKnown = true),
                        ScopeTaskItem(phaseId = Phases.FRAMING, description = "Install 7/16 in OSB wall sheathing", trade = "carpenter", qty = 880.0, unit = "sqft", qtyKnown = true)
                    )
                )
            )
        )

        // Even if a model hallucinates 1 stud and 2 OSB sheets, code takeoff overrides with perimeter-scale math
        val badModelSession = ScriptedLlmSession(
            """{"lines":[{"phase":"Wall Framing & Sheathing","item":"2x6 stud","quantity":1,"unit":"ea","supply":"contractor","estimated_unit_cost":10.0},{"phase":"Wall Framing & Sheathing","item":"OSB sheathing","quantity":2,"unit":"sheet","supply":"contractor","estimated_unit_cost":18.0}]}"""
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "p-garage",
            estimateId = "est-garage",
            scope = scope,
            costBookDao = InMemoryCostBookDao(CostBookDefaults.ENTRIES),
            session = badModelSession,
            durationDays = 3.0
        )

        val mats = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        val studs = mats.firstOrNull { it.description.contains("2x6", ignoreCase = true) && (it.description.contains("stud", ignoreCase = true) || it.description.contains("10", ignoreCase = true)) && !it.description.contains("plate", ignoreCase = true) }
        val osb = mats.firstOrNull { it.description.contains("osb", ignoreCase = true) }
        val bottomPlate = mats.firstOrNull { it.description.contains("bottom plate", ignoreCase = true) }
        val topPlate = mats.firstOrNull { it.description.contains("top plate", ignoreCase = true) }

        assertNotNull("Must emit perimeter-scale 2x6 studs", studs)
        // 88 lf at 24 in OC = 44 + 1 = 45 * 1.15 = 52 studs
        assertTrue("20x24 garage at 24 in OC must produce ~52 studs, not 1 (was ${studs!!.qty})", studs.qty in 45.0..65.0)
        assertNotNull("Must emit perimeter-scale OSB sheathing", osb)
        // 88 * 10 = 880 sqft / 32 * 1.10 = 31 sheets
        assertTrue("880 sqft wall area must produce ~30-35 OSB sheets, not 2 (was ${osb!!.qty})", osb.qty in 26.0..38.0)
        assertNotNull("Must emit KD bottom plate", bottomPlate)
        assertNotNull("Must emit double top plate", topPlate)
        assertTrue("Must NOT include Tapcons or PT sill when KD bottom plate specified", mats.none { it.description.contains("tapcon", ignoreCase = true) || it.description.contains("pressure-treated sill", ignoreCase = true) })
        assertTrue("Must NOT include excluded header material", mats.none { it.description.contains("header", ignoreCase = true) })
    }

    // 10. Varied redeck job (18x10 back porch redeck) asks contractor-language reuse/repair scope and suppresses joist spacing
    @Test
    fun variedRedeckJob_asksContractorReuseRepair_andSuppressesJoistSpacing() {
        val porchBrief = "Strip old boards off an existing 18x10 back porch deck and redeck with customer-supplied composite boards. Reusing existing joists."
        val gaps = ScopeGenerator.buildDeterministicGaps(porchBrief, emptyList(), TakeoffInputs(emptyMap()))
        val framingQ = gaps.firstOrNull { it.id == "q_deck_framing" }

        assertNotNull("Must ask reuse vs repair vs replace framing scope", framingQ)
        assertFalse("Must NOT ask fixture-noun 'double front rim' option", framingQ!!.options.any { it.label.contains("double front rim", ignoreCase = true) })

        // Even if model emits a joist-spacing question phrased without the literal word "new", ScopeGapAnalyzer must suppress it
        val wf = ScopeWorkflow(
            projectId = "p-porch",
            projectName = "Back Porch Redeck",
            brief = porchBrief,
            phases = listOf(WorkflowPhase(Phases.FINISH_CARPENTRY, "Redecking", 1, items = listOf(ScopeTaskItem(phaseId = Phases.FINISH_CARPENTRY, description = "Install composite decking", trade = "carpenter", qty = 180.0, unit = "sqft", qtyKnown = true)))),
            gaps = gaps + Question(
                id = "q_model_joist_spacing",
                prompt = "What joist spacing are you using (12 in or 16 in OC)?",
                kind = QuestionKind.CHOICE,
                options = listOf(QuestionOption("12", "12 in OC"), QuestionOption("16", "16 in OC"))
            )
        )
        val analyzed = ScopeGapAnalyzer.apply(wf, porchBrief)
        assertTrue(
            "Redeck reusing existing joists must suppress any joist spacing question",
            analyzed.gaps.none { it.prompt.contains("joist spacing", ignoreCase = true) }
        )
    }

    // 11. Reconciler strips orphan material lines outside approved scope
    @Test
    fun reconcilerStripsOrphanLinesOutsideApprovedScope() {
        val approved = ScopeWorkflow(
            projectId = "p-rec",
            projectName = "Office Paint",
            brief = "Paint 300 sqft home office walls.",
            phases = listOf(
                WorkflowPhase(Phases.PAINT, "Painting", 1, items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint office walls", trade = "paint", qty = 300.0, unit = "sqft", qtyKnown = true)))
            )
        )
        val lines = listOf(
            EstimateLineEntity("l1", "e1", Phases.PAINT, "paint", "Labor", 6.0, "HRS", 0.0, 55.0, 0.0, 0.0, 330.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("l2", "e1", Phases.PAINT, "paint", "Interior Paint 1 gal", 2.0, "gal", 40.0, 0.0, 0.0, 80.0, 0.0, LineSource.COST_BOOK, 0.9, 1),
            EstimateLineEntity("l3", "e1", Phases.ELECTRICAL, "electrical", "15A GFCI Outlet", 4.0, "ea", 18.0, 0.0, 0.0, 72.0, 0.0, LineSource.MODEL, 0.7, 2)
        )
        val rec = TakeoffReconciler.reconcile(approved, lines)
        assertEquals("Orphan electrical line outside approved scope must be removed", 2, rec.lines.size)
        assertEquals(1, rec.removedOrphans.size)
        assertTrue("Reconciler must emit warning for removed orphan", rec.warnings.any { it.contains("orphan", ignoreCase = true) })
    }
}
