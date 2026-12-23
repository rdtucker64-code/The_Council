# Work order: fix the estimator scope→estimate handoff
*For whichever agent implements it (Android Studio agent / Antigravity / Freebuff), reviewed by Turnk before and after. Prepared 2026-12-22 from a read-only code trace. Line numbers are from that trace and may drift — verify before editing.*

## Ryan's decisions (non-negotiable)

1. **Never bill tarps or drop cloths.** Ryan is the contractor; he already owns them. No tarp/drop-cloth material line may appear on any estimate, from any code path, regardless of brief, scope wording, paint phase, or LLM output.
2. Incidentals that a job actually consumes (joist hangers, hanger nails, framing nails, drywall screws, etc.) must appear reliably **to Ryan in estimate review**, itemized. A toggle controls the printed customer copy:
   - **Toggle off (phase summary):** customer copy shows only material and labor charges per phase. Incidentals are folded into each phase's material total — not deleted, not double-counted, totals unchanged.
   - **Toggle on (full itemized):** customer copy shows the full itemized bill, every material/labor/incidental line, for customer or insurance requests.
   - Ryan's internal review always shows the full itemization regardless of the print toggle. The toggle is a print-format choice, not a data-visibility choice for Ryan.
   - Both printed formats must produce **identical totals**. A supplies/consumables percentage, if kept at all, must never double-count itemized incidentals.

## Before changing code

- Confirm the current working tree is committed in git (snapshot commit if not). Work on a branch or at minimum a clean, revertible state.
- Build and run existing estimator unit tests; record baseline pass/fail. Do not proceed on a red baseline without reporting it.
- Scope of this work order: estimator handoff only. No new features, trades, domains, or modules. No D&D/chat/chess changes. No file-splitting refactors.

## Change 1 — Deterministic incidentals always run (highest impact)

Problem: in `PhaseBreakdownEngine.breakdownAndPrice`, when `LlmTakeoffEngine` returns any parseable line, `phaseHandledByLlmTakeoff` disables the deterministic fallback/`TradeRelations` for non-formula items in whole phases, and LLM lines tagged `consumable` (fasteners, nails, screws, caulk, tape, adhesive — per `LlmTakeoffEngine` prompt) are dropped into an 8% supplies fee.

Required behavior:
- For every approved scope item, deterministic incidentals (`TradeRelations.findIncidentalItems`, plus `TradeFormulas` where they match) run **regardless of LLM availability or LLM success**.
- LLM takeoff may only supply *primary* materials for items with no formula/fallback match. It must not replace or suppress deterministic incidentals.
- LLM consumable lines are reconciled against deterministic incidentals: if already covered deterministically, drop the LLM duplicate; if not covered and it's a real consumable, either itemize it or count it in supplies % — never silently delete it, never double-count it.
- Routing is **per item**, not per phase. Each unmatched task must be accounted for: if the LLM result has no line for a task, that task falls back to deterministic material resolution.
- Raise or split the 1000-token takeoff cap (e.g. per phase) so multi-phase jobs don't truncate silently; if truncation/failure occurs, surface a warning (Change 4).
- Unknown quantity must not disable incidentals: use `TradeRelations` minimums and flag the line as needs-measurement instead of omitting it.
- Dedup/consolidation of canonical incidentals must **sum** quantities across items/areas, not keep the maximum.

## Change 2 — Tarps/drop cloths never billed

Remove or neutralize every adder (verify each in current code):
1. Scope prompt example order in `ScopeGenerator` ("Site Prep & Protection -> …") — protection tasks may remain in scope as labor if Ryan approves them, but must not generate billed protection materials.
2. Deterministic scope templates that add protection materials (general construction, flooring, lean-to tarps, dump-run tarps).
3. Site-prep pricing gate in `ScopeCostCalculator.resolveMaterialRequirement` that prices drop cloths/tarps when the brief mentions drywall/sheetrock/sand/dust/etc. — this gate must not produce billed tarp/drop-cloth lines. (Note: it reads the brief, not the approved scope.)
4. Paint incidentals in `TradeRelations` unconditionally adding drop cloths — remove drop cloths from that bundle (tape/rollers/brush may stay per supplies policy).
5. Final safety net in the approval path: filter out any material line whose canonical item is tarps/drop cloths/plastic sheeting for protection, whatever its source (LLM, template, cost book). This guarantees Ryan's rule even if a future agent re-adds an adder.
6. Wire or delete the dead flags (`owns_drop_cloths`, `floor_protection`) so they don't mislead the next agent. Simplest correct state: contractor-owned protection is the hard-coded assumption; no question needed.
7. Scope of the rule (Ryan's decision, 2026-12-22): tarps/drop cloths (and plastic sheeting used as a drop cloth) only. Ram board, floor-protection runner, dust-barrier plastic, and zippered dust containment ARE billable when a job actually uses them — the safety-net filter must not remove them.
7. Cost-book seeds for drop cloths/Ram Board/dust-barrier kits may stay in the cost book (receipts may reference them) but must never auto-add to an estimate.

Labor note: this work order removes billed *materials*. If a site-prep/protection task Ryan approved carries labor, that labor stays unless Ryan says otherwise — flag it in the summary for his review.

## Change 3 — Homeowner-supplied materials behave consistently

- Confirm and implement one rule across all paths: client-supplied primary materials are not charged (show at $0 if shown); fasteners/incidentals Ryan supplies remain charged.
- Gray-area companions to a client-supplied primary (Ryan's decision, 2026-12-22: "it depends — app should ask"): when the client supplies flooring, the app must ask a clarifying question whether underlayment and transitions are also client-supplied or contractor-supplied, and price them accordingly ($0 if client-supplied, charged if Ryan supplies them). Do not silently assume either way. Apply the same ask-don't-assume pattern to analogous companions (e.g. client-supplied fixtures vs supply lines/valves) where the existing clarifying-question system supports it; fasteners always stay charged without asking.
- Fix known holes: LLM path zeroing *all* major lines under mixed supply; framing lumber still chargeable because "primary bulk" categories only cover flooring/drywall/paint/roof/siding; `homeowner_supplies_shower`/`customer_supplied_fixtures` flags unread by `PhaseBreakdownEngine`.

## Change 4 — Reconciliation + visible warnings

After pricing, before review, compare estimate lines against approved scope and populate the currently-hardcoded-empty gaps/warnings with:
- Approved tasks that produced no material lines.
- Material lines that trace to no approved task (orphans, incl. LLM inventions).
- Per-trade incidentals checklist gaps (reuse `TradeChecklists` deterministically in the approval path — not via LLM, not only in RecursiveEstimator).
- Placeholder/allowance lines (generic $50 allowance, LLM-guessed prices, needs-measurement quantities) highlighted as unverified.
- Any fallback that fired (LLM failed/truncated, template scope, deterministic fallback) stated visibly.

## Change 5 — Dead code quarantine (only after Changes 1–4 pass tests)

- `RecursiveEstimator`, `EstimatorTakeoff` trade calculators, `TaskLibrary`, and `PhaseBreakdownEngine.breakdownWithLlm` are not in the approval path. Delete them or mark unreachable + deprecated with a dated comment, so future agents stop patching the wrong pipeline. Deletion preferred once tests pass without them; do it as its own commit.
- Make the `PhaseBreakdownEngine` header comment true ("identical totals regardless of LLM session") or correct it. After Change 1, totals should differ only where LLM gap-filling legitimately adds primary materials — and those lines must be flagged unverified.

## Change 6 — Review vs customer-copy presentation

Current state found in code (2026-12-22): a `DisplayMode` toggle already exists (`ITEMIZED` / `PHASE_SUMMARY`, persisted on the estimate, radio buttons in `EstimateReviewScreen` "QUOTE FORMAT", plus a separate hide-markup switch), and `EstimateMath.present(...)` computes a presentation. But:
- `EstimatePdfGenerator` ignores itemization: it always prints per-phase Labor/Material/Subtotal rows, so the "full itemized" customer copy never actually itemizes in the PDF.
- In review, selecting phase summary also hides the itemized lines from Ryan (`presentation.showItemizedLines`), which contradicts Ryan's requirement that incidentals always show to him in review.

Required behavior:
- Ryan's estimate review always shows full itemization, including every incidental line, regardless of print toggle.
- The toggle (reuse `DisplayMode`; relabel clearly as customer-copy format if needed) controls only the printed/PDF customer copy:
  - `PHASE_SUMMARY`: per phase, Material charge + Labor charge + phase subtotal; incidentals folded into phase material totals.
  - `ITEMIZED`: every line (materials, incidentals, labor) with quantities/prices, grouped by phase.
- Identical grand totals, phase subtotals, fees, and tax in both formats; only detail level differs. Hide-markup behavior must be consistent and explicit in both formats (insurance itemized copy must still reconcile to the same total).
- Default print format: phase summary unless Ryan chooses otherwise (confirm with Ryan; do not silently default to itemized customer copies).
- CSV export, if used as a customer/insurance artifact, follows the same toggle; internal exports may stay fully itemized but must be labeled as such.

## Acceptance tests (add unit tests; all must pass)

1. **Joist job, model loaded:** approved scope with joists (no formula match) + LLM takeoff returning lines → estimate contains joist hangers and hanger nails as itemized lines.
2. **Drywall job:** brief and scope mention drywall (+ paint phase) → estimate contains drywall screws/tape/mud, and contains **no** tarp/drop-cloth line.
3. **Paint job:** no drop-cloth line; tape/rollers handled per supplies policy without double-counting.
4. **LLM partial coverage:** takeoff reply covers 1 of 3 unmatched tasks → other 2 tasks get deterministic materials; warning surfaced.
5. **LLM absent/fails:** same approved scope produces deterministic incidentals (no missing hangers/screws); fallback warning surfaced.
6. **Unknown quantity:** drywall/framing item without confirmed quantity → incidentals present at minimums, flagged needs-measurement.
7. **Two drywall areas in one phase:** mud/tape/screws quantities sum, not max.
8. **Homeowner supplies flooring/drywall/framing lumber:** primaries $0/not charged, fasteners still charged, consistently in LLM and fallback paths.
9. **Protection scope task approved:** no billed protection materials; labor handling reported.
10. Existing estimator test suite still passes (or failures are pre-existing baseline, documented).
11. **Review always itemized:** with print toggle set to phase summary, Ryan's review still shows incidental lines (hangers, screws, nails).
12. **Customer phase-summary PDF:** per-phase Material + Labor + Subtotal only; no incidental line items; incidentals included in phase material totals.
13. **Customer itemized PDF:** every material/incidental/labor line shown, grouped by phase.
14. **Totals reconcile:** phase-summary and itemized PDFs for the same estimate have identical phase subtotals and grand total (with hide-markup on and off).
15. **Client-supplied flooring companions:** clarifying question asks who supplies underlayment/transitions; answering client → those lines $0, answering contractor → charged; fasteners charged either way; primary flooring $0 either way.

## Reporting back

The implementing agent must report, in plain English:
- Files changed and why, per change above.
- Test results vs baseline, including the new acceptance tests.
- Anything it could not do or had to assume.
- How to revert (commit hash / branch).

Turnk reviews the diff against this spec before Ryan is asked to test on his phone. Ryan's phone test: one drywall-ish job and one framing/joist-ish job, checking hangers/screws present in review and tarps/drop cloths absent; then print both customer formats and confirm summary vs itemized totals match.
