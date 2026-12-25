package com.dmgallery.campfire.estimator

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Ignore
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * ─────────────────────────────────────────────────────────────────────────────
 *  CAMPFIRE ESTIMATOR — Room 3 entities
 *  Package: com.dmgallery.campfire.estimator
 *  DB:      campfire.db  (shared with the rest of Campfire)  v17 → v18
 *
 *  Conventions deliberately matched to the existing codebase:
 *   - androidx.room3.* (NOT androidx.room.*)
 *   - no @ForeignKey — plain indexed id columns, cascade handled in the repo
 *   - no TypeConverters — enums are String + companion constants, so migrations
 *     stay raw SQL like every existing MIGRATION_n_n+1 in ChatDatabase.kt
 *   - money is Double, always rounded through Money.round() before display
 * ─────────────────────────────────────────────────────────────────────────────
 */

object Money {
    fun round(v: Double): Double = if (!v.isFinite()) 0.0 else Math.round(v * 100.0) / 100.0
    fun fmt(v: Double): String = String.format(java.util.Locale.US, "$%,.2f", round(v))
}

// ─── Phase / trade vocabulary ────────────────────────────────────────────────
// Kept as strings so the LLM can only ever emit values we recognise, and so a
// new trade never requires a migration.
object Phases {
    const val DEMO = "demo"
    const val SITEPREP = "site_prep"
    const val FOUNDATION = "foundation"
    const val FRAMING = "framing"
    const val ROOFING = "roofing"
    const val SIDING = "siding"
    const val WINDOWS_DOORS = "windows_doors"
    const val ELECTRICAL = "electrical"
    const val PLUMBING = "plumbing"
    const val HVAC = "hvac"
    const val INSULATION = "insulation"
    const val DRYWALL = "drywall"
    const val FINISH_CARPENTRY = "finish_carpentry"
    const val FLOORING = "flooring"
    const val PAINT = "paint"
    const val FIXTURES = "fixtures"
    const val CLEANUP = "cleanup"

    /** Fixed display order fallback. */
    val ORDER = listOf(
        SITEPREP, DEMO, FOUNDATION, FRAMING, PLUMBING, ELECTRICAL, HVAC,
        INSULATION, DRYWALL, FLOORING, FIXTURES, FINISH_CARPENTRY, PAINT,
        WINDOWS_DOORS, ROOFING, SIDING, CLEANUP
    )

    fun display(p: String, fallbackName: String = ""): String {
        val canonical = when (p) {
            DEMO -> "Demo"
            SITEPREP -> "Site Prep"
            FOUNDATION -> "Foundation"
            FRAMING -> "Framing"
            ROOFING -> "Roofing"
            SIDING -> "Siding"
            WINDOWS_DOORS -> "Windows & Doors"
            ELECTRICAL -> "Electrical"
            PLUMBING -> "Plumbing"
            HVAC -> "HVAC"
            INSULATION -> "Insulation"
            DRYWALL -> "Drywall"
            FINISH_CARPENTRY -> "Finish Carpentry"
            FLOORING -> "Flooring"
            PAINT -> "Paint"
            FIXTURES -> "Fixtures"
            CLEANUP -> "Cleanup"
            else -> p.replace('_', ' ').split(" ").filter { it.isNotBlank() }.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        }
        if (fallbackName.isNotBlank() && !fallbackName.equals(p, ignoreCase = true) && !fallbackName.equals("general", ignoreCase = true) && fallbackName.length <= 30) {
            return fallbackName
        }
        return canonical
    }

    /** Professional breakdown narrative title matching contractor scope sheets. */
    fun displayBreakdown(p: String): String = when (p) {
        DEMO -> "Demolition and Site Protection"
        SITEPREP -> "Site Preparation and Protection"
        FOUNDATION -> "Foundation and Post Supports"
        FRAMING -> "Structural Preparation and Framing"
        ROOFING -> "Roof Demolition, Flashing, and Installation"
        SIDING -> "Exterior Siding and Trim Installation"
        WINDOWS_DOORS -> "Windows and Doors"
        ELECTRICAL -> "Electrical and Ventilation"
        PLUMBING -> "Plumbing Installation and Repairs"
        HVAC -> "HVAC and Ventilation"
        INSULATION -> "Insulation and Air Sealing"
        DRYWALL -> "Drywall and Wall Preparation"
        FINISH_CARPENTRY -> "Carpentry and Trim"
        FLOORING -> "Flooring and Baseboard Installation"
        PAINT -> "Painting and Finishing"
        FIXTURES -> "Fixture and Equipment Installation"
        CLEANUP -> "Final Cleanup and Handover"
        else -> p.replace('_', ' ').split(" ").filter { it.isNotBlank() }.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /** Uppercase trade category matching estimate sheet categories. */
    fun displayCategory(p: String): String = when (p) {
        DEMO -> "DEMOLITION & DISPOSAL"
        SITEPREP -> "SITE PREP & PROTECTION"
        FOUNDATION -> "FOUNDATION & POST SUPPORTS"
        FRAMING -> "CARPENTRY & FRAMING"
        ROOFING -> "ROOFING/FLASHING"
        SIDING -> "SIDING/TRIM"
        WINDOWS_DOORS -> "WINDOWS & DOORS"
        ELECTRICAL -> "ELECTRICAL"
        PLUMBING -> "PLUMBING"
        HVAC -> "HVAC"
        INSULATION -> "REFRAME / SHEATHING / INSULATION"
        DRYWALL -> "DRYWALL & FINISHING"
        FINISH_CARPENTRY -> "CARPENTRY & TRIM"
        FLOORING -> "FLOORING"
        PAINT -> "PAINTING & FINISHING"
        FIXTURES -> "FIXTURES & EQUIPMENT"
        CLEANUP -> "CLEANUP & DISPOSAL"
        else -> p.uppercase().replace('_', ' ')
    }

    fun index(p: String): Int {
        val exact = ORDER.indexOf(p)
        if (exact >= 0) return exact
        val lower = p.lowercase()
        return when {
            lower.contains("clean") || lower.contains("final") || lower.contains("handover") || lower.contains("punch") -> ORDER.indexOf(CLEANUP)
            lower.contains("site_prep") || lower.contains("siteprep") || lower.contains("protect") || lower.contains("mobiliz") || lower.startsWith("prep") -> ORDER.indexOf(SITEPREP)
            lower.contains("demo") || lower.contains("tear") || lower.contains("remov") -> ORDER.indexOf(DEMO)
            lower.contains("found") || lower.contains("footing") -> ORDER.indexOf(FOUNDATION)
            lower.contains("decking") || lower.contains("railing") || lower.contains("stair") || lower.contains("trim") || lower.contains("finish_carp") -> ORDER.indexOf(FINISH_CARPENTRY)
            lower.contains("fram") || lower.contains("struct") || lower.contains("refram") || lower.contains("joist") || lower.contains("rim") || lower.contains("carpentry") -> ORDER.indexOf(FRAMING)
            lower.contains("roof") -> ORDER.indexOf(ROOFING)
            lower.contains("siding") -> ORDER.indexOf(SIDING)
            lower.contains("window") || lower.contains("door") -> ORDER.indexOf(WINDOWS_DOORS)
            lower.contains("elect") -> ORDER.indexOf(ELECTRICAL)
            lower.contains("plumb") -> ORDER.indexOf(PLUMBING)
            lower.contains("hvac") -> ORDER.indexOf(HVAC)
            lower.contains("insul") -> ORDER.indexOf(INSULATION)
            lower.contains("drywall") || lower.contains("sheetrock") -> ORDER.indexOf(DRYWALL)
            lower.contains("floor") -> ORDER.indexOf(FLOORING)
            lower.contains("paint") -> ORDER.indexOf(PAINT)
            lower.contains("fixture") || lower.contains("shower") || lower.contains("enclosure") -> ORDER.indexOf(FIXTURES)
            else -> ORDER.indexOf(CLEANUP) - 1
        }
    }

    private val FINISH_FLOORING_PHRASE = Regex(
        """\b(?:tile|wood|vinyl|plank|laminate|hardwood|lvp|carpet|finish)\s+floor(?:s|ing)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val NON_FLOORING_PHASES = setOf(
        DEMO, FOUNDATION, FRAMING, ROOFING, SIDING, WINDOWS_DOORS,
        ELECTRICAL, PLUMBING, HVAC, INSULATION, DRYWALL, FIXTURES,
        FINISH_CARPENTRY, PAINT, SITEPREP, CLEANUP
    )

    private val NON_FLOORING_PHASE_KEYWORDS = listOf(
        "demo", "site_prep", "siteprep", "prep", "protect", "drywall", "plumb",
        "rough", "paint", "shower", "enclosure", "fixture", "fram", "roof",
        "siding", "clean", "elec", "hvac", "insul", "window", "door", "found",
        "carpentry", "trim"
    )

    private val NON_FLOORING_TEXT_KEYWORDS = listOf(
        "protect", "cover", "ram board", "drop cloth", "tarp", "dust",
        "shower", "drain", "subfloor", "joist", "framing", "stud",
        "first floor", "second floor", "clean"
    )

    /**
     * Returns true only for finish-flooring scope (not structural/level references
     * like "first floor walls", "second floor framing", "floor joists", or
     * "protect bathroom floor" during demo/site prep).
     */
    fun isFinishFlooring(phaseId: String, text: String = ""): Boolean {
        val p = phaseId.lowercase()
        if (p == FLOORING || p == "finish_flooring" || p.contains("flooring")) return true
        if (p in NON_FLOORING_PHASES) return false
        if (NON_FLOORING_PHASE_KEYWORDS.any { p.contains(it) }) return false
        val lower = text.lowercase()
        if (NON_FLOORING_TEXT_KEYWORDS.any { lower.contains(it) }) return false
        if (lower.contains("flooring") || lower.contains("lvp") ||
            lower.contains("vinyl plank") || lower.contains("laminate") ||
            lower.contains("hardwood") || lower.contains("engineered wood") ||
            lower.contains("click lock") || lower.contains("click-lock") ||
            lower.contains("carpet")
        ) {
            return true
        }
        return FINISH_FLOORING_PHRASE.containsMatchIn(lower)
    }
}

object FeeKinds {
    const val PERMIT = "permit"
    const val DISPOSAL = "disposal"
    const val EQUIPMENT = "equipment"
    const val MOBILIZATION = "mobilization"
    const val CONTINGENCY = "contingency"
    const val MARKUP = "markup"
    const val TAX = "tax"
    const val OTHER = "other"
}

object ProjectStatus {
    const val DRAFT = "draft"
    const val ESTIMATING = "estimating"
    const val ACTIVE = "active"
    const val COMPLETE = "complete"
    const val ARCHIVED = "archived"
}

object EstimateKind {
    const val ORIGINAL = "original"
    const val CHANGE_ORDER = "change_order"
}

object EstimateStatus {
    const val DRAFT = "draft"
    const val APPROVED = "approved"
    const val SUPERSEDED = "superseded"
}

object DisplayMode {
    const val ITEMIZED = "itemized"      // every line item shown
    const val PHASE_SUMMARY = "phase_summary" // materials + labor per phase only
}

object LineSource {
    const val MODEL = "model"
    const val CALCULATOR = "calculator"
    const val MANUAL = "manual"
    const val COST_BOOK = "cost_book"
    const val RECEIPT = "receipt"
    const val BRIEF = "brief"
    const val ANSWER = "answer"

    fun displayLabel(source: String): String = when (source) {
        RECEIPT -> "Receipt"
        COST_BOOK -> "Cost book"
        CALCULATOR -> "Formula"
        MANUAL -> "Manual"
        BRIEF -> "Brief"
        ANSWER -> "Clarifier"
        MODEL -> "Model estimate"
        else -> "Estimate"
    }
}

// ─── Project ─────────────────────────────────────────────────────────────────

@Entity(tableName = "projects", indices = [Index("status"), Index("updatedAt")])
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val clientName: String = "",
    val address: String = "",
    /** One-paragraph description the user typed. Feeds every generation pass. */
    val brief: String = "",
    val status: String = ProjectStatus.DRAFT,
    val priceRegion: String = "Portland, ME",
    /** Snapshotted totals so the list screen never has to aggregate. */
    val quotedTotal: Double = 0.0,
    val actualMaterialCost: Double = 0.0,
    /** Photos folded to lower resolution to reclaim phone storage. */
    val compressed: Boolean = false,
    val specJson: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE status = :status ORDER BY updatedAt DESC")
    fun observeByStatus(status: String): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: String): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    suspend fun getProjectsSync(): List<ProjectEntity>

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun setStatus(id: String, status: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET quotedTotal = :quoted, actualMaterialCost = :actual, updatedAt = :now WHERE id = :id")
    suspend fun setTotals(id: String, quoted: Double, actual: Double, now: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET compressed = :compressed WHERE id = :id")
    suspend fun setCompressed(id: String, compressed: Boolean)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)
}

// ─── Estimate (a project can hold an original + N change orders) ─────────────

@Entity(
    tableName = "estimates",
    indices = [Index("projectId"), Index("projectId", "kind")]
)
data class EstimateEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    /** 1 for the original, 2..n for successive revisions. */
    val revision: Int = 1,
    val kind: String = EstimateKind.ORIGINAL,
    val status: String = EstimateStatus.DRAFT,
    val title: String = "Original Estimate",
    /** DisplayMode.ITEMIZED or DisplayMode.PHASE_SUMMARY — the two quote styles. */
    val displayMode: String = DisplayMode.ITEMIZED,
    /** When true, markup is blended into fees and never shown as its own line. */
    val hideMarkup: Boolean = false,
    val notes: String = "",
    val subtotalMaterials: Double = 0.0,
    val subtotalLabor: Double = 0.0,
    val subtotalFees: Double = 0.0,
    val grandTotal: Double = 0.0,
    val createdAt: Long,
    val approvedAt: Long? = null
)

@Dao
interface EstimateDao {
    @Query("SELECT * FROM estimates WHERE projectId = :projectId ORDER BY revision DESC")
    fun observeForProject(projectId: String): Flow<List<EstimateEntity>>

    @Query("SELECT * FROM estimates WHERE projectId = :projectId AND status != 'superseded' ORDER BY revision DESC LIMIT 1")
    suspend fun latestForProject(projectId: String): EstimateEntity?

    @Query("SELECT * FROM estimates WHERE id = :id")
    fun observe(id: String): Flow<EstimateEntity?>

    @Query("SELECT * FROM estimates WHERE id = :id")
    suspend fun get(id: String): EstimateEntity?

    @Query("SELECT * FROM estimates WHERE projectId = :projectId")
    suspend fun getForProject(projectId: String): List<EstimateEntity>

    @Upsert
    suspend fun upsert(estimate: EstimateEntity)

    @Query("UPDATE estimates SET status = :status, approvedAt = :at WHERE id = :id")
    suspend fun setStatus(id: String, status: String, at: Long?)

    @Query("UPDATE estimates SET displayMode = :mode WHERE id = :id")
    suspend fun setDisplayMode(id: String, mode: String)

    @Query("UPDATE estimates SET hideMarkup = :hide WHERE id = :id")
    suspend fun setHideMarkup(id: String, hide: Boolean)

    @Query(
        "UPDATE estimates SET subtotalMaterials = :mat, subtotalLabor = :lab, " +
            "subtotalFees = :fees, grandTotal = :total WHERE id = :id"
    )
    suspend fun setTotals(id: String, mat: Double, lab: Double, fees: Double, total: Double)

    @Query("UPDATE estimates SET status = 'superseded' WHERE projectId = :projectId AND id != :keepId")
    suspend fun supersedeOthers(projectId: String, keepId: String)

    @Query("DELETE FROM estimates WHERE id = :id")
    suspend fun delete(id: String)
}

/**
 * One billable line. Materials and labour are kept separate all the way to the
 * screen so the "show only materials + labor" toggle is a pure projection —
 * no recomputation, no rounding drift.
 */
@Entity(tableName = "estimate_lines", indices = [Index("estimateId"), Index("phase")])
data class EstimateLineEntity(
    @PrimaryKey val id: String,
    val estimateId: String,
    val phase: String,
    val trade: String,
    val description: String,
    val qty: Double,
    val unit: String,
    val materialUnitCost: Double = 0.0,
    val laborUnitCost: Double = 0.0,
    /** e.g. 0.10 for 10% — applied to material qty only. */
    val wastePct: Double = 0.0,
    val materialTotal: Double = 0.0,
    val laborTotal: Double = 0.0,
    val source: String = LineSource.MODEL,
    /** 0..1 — how sure the generator was. Low values get a UI highlight. */
    val confidence: Double = 0.8,
    val sortOrder: Int = 0,
    /** Which recursive pass produced this line, for the audit trail. */
    val generationRunId: String? = null,
    /** Contractor already owns this tool/consumable; listed for clarity but contributes $0 to total. */
    val owned: Boolean = false,
    /** Explicitly excluded from totals (e.g. owned tool, optional/suggested item). */
    val excludeFromTotal: Boolean = false,
    /** Quantity was unknown in scope; blocks final quote approval and grand total until measured. */
    val needsMeasurement: Boolean = false,
    /** Unit price was not matched in the contractor's receipt cost book; must be confirmed. */
    val priceUnverified: Boolean = false,
    /** Derivation / audit basis text (e.g. "120 lf perimeter at 16 in OC plus corners/waste"). */
    val basis: String = ""
) {
    /** @Ignore is required — Room would otherwise reject a computed property in an @Entity. */
    @get:Ignore
    val lineTotal: Double get() = if (owned || excludeFromTotal) 0.0 else Money.round(materialTotal + laborTotal)
}

@Dao
interface EstimateLineDao {
    @Query("SELECT * FROM estimate_lines WHERE estimateId = :estimateId ORDER BY sortOrder ASC")
    fun observeForEstimate(estimateId: String): Flow<List<EstimateLineEntity>>

    @Query("SELECT * FROM estimate_lines WHERE estimateId = :estimateId ORDER BY sortOrder ASC")
    suspend fun getForEstimate(estimateId: String): List<EstimateLineEntity>

    @Upsert
    suspend fun upsert(line: EstimateLineEntity)

    @Upsert
    suspend fun upsertAll(lines: List<EstimateLineEntity>)

    @Update
    suspend fun update(line: EstimateLineEntity)

    @Query("DELETE FROM estimate_lines WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM estimate_lines WHERE estimateId = :estimateId AND phase = :phase")
    suspend fun deletePhase(estimateId: String, phase: String)

    @Query("DELETE FROM estimate_lines WHERE estimateId = :estimateId")
    suspend fun deleteAllForEstimate(estimateId: String)
}

/**
 * Fees, markups, permits, tax. `hidden` is the "hide the markup among the other
 * fees" requirement: hidden rows are still *charged* (they roll into the
 * subtotal) but are collapsed out of the printed quote behind an "Other costs"
 * line, so the customer never sees the markup broken out.
 */
@Entity(tableName = "estimate_fees", indices = [Index("estimateId")])
data class EstimateFeeEntity(
    @PrimaryKey val id: String,
    val estimateId: String,
    val kind: String,
    val label: String,
    /** Percent form, e.g. 0.18 for 18%. Used when flatAmount == 0. */
    val ratePct: Double = 0.0,
    val flatAmount: Double = 0.0,
    /** What the percentage applies to: materials | labor | subtotal */
    val appliesTo: String = "subtotal",
    val computedAmount: Double = 0.0,
    val hiddenFromCustomer: Boolean = false,
    val sortOrder: Int = 0
)

@Dao
interface EstimateFeeDao {
    @Query("SELECT * FROM estimate_fees WHERE estimateId = :estimateId ORDER BY sortOrder ASC")
    fun observeForEstimate(estimateId: String): Flow<List<EstimateFeeEntity>>

    @Query("SELECT * FROM estimate_fees WHERE estimateId = :estimateId ORDER BY sortOrder ASC")
    suspend fun getForEstimate(estimateId: String): List<EstimateFeeEntity>

    @Upsert
    suspend fun upsertAll(fees: List<EstimateFeeEntity>)

    @Upsert
    suspend fun upsert(fee: EstimateFeeEntity)

    @Query("DELETE FROM estimate_fees WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM estimate_fees WHERE estimateId = :estimateId")
    suspend fun deleteAllForEstimate(estimateId: String)
}

// ─── Scope sheet → checkable punch list ──────────────────────────────────────

@Entity(tableName = "scope_items", indices = [Index("projectId"), Index("projectId", "phase")])
data class ScopeItemEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val phase: String,
    val trade: String,
    val description: String,
    val qty: Double = 0.0,
    val unit: String = "",
    val done: Boolean = false,
    val doneAt: Long? = null,
    val notes: String = "",
    val sortOrder: Int = 0,
    /** "generated" | "manual" — so a scope change is distinguishable later. */
    val origin: String = "generated"
)

@Dao
interface ScopeItemDao {
    @Query("SELECT * FROM scope_items WHERE projectId = :projectId ORDER BY sortOrder ASC")
    fun observeForProject(projectId: String): Flow<List<ScopeItemEntity>>

    @Query("SELECT * FROM scope_items WHERE projectId = :projectId ORDER BY sortOrder ASC")
    suspend fun getForProject(projectId: String): List<ScopeItemEntity>

    @Upsert
    suspend fun upsert(item: ScopeItemEntity)

    @Upsert
    suspend fun upsertAll(items: List<ScopeItemEntity>)

    @Query("UPDATE scope_items SET done = :done, doneAt = :at WHERE id = :id")
    suspend fun setDone(id: String, done: Boolean, at: Long?)

    @Query("DELETE FROM scope_items WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM scope_items WHERE projectId = :projectId")
    suspend fun deleteAllForProject(projectId: String)
}

// ─── Receipts (built now, UI arrives in the receipt slice) ───────────────────

@Entity(tableName = "receipts", indices = [Index("purchaseDate")])
data class ReceiptEntity(
    @PrimaryKey val id: String,
    val vendor: String = "",
    val purchaseDate: Long = 0L,
    /** Absolute path in filesDir/receipts — never a cache path. IRS wants the image. */
    val imagePath: String = "",
    val subtotal: Double = 0.0,
    val tax: Double = 0.0,
    val total: Double = 0.0,
    /** Project-level default tag; individual items may override. */
    val defaultProjectId: String? = null,
    val rawOcrText: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts ORDER BY purchaseDate DESC")
    fun observeAll(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun get(id: String): ReceiptEntity?

    @Query("SELECT * FROM receipts ORDER BY purchaseDate DESC")
    suspend fun getReceiptsSync(): List<ReceiptEntity>

    @Upsert
    suspend fun upsert(receipt: ReceiptEntity)

    @Query("DELETE FROM receipts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE receipts SET defaultProjectId = NULL WHERE defaultProjectId = :projectId")
    suspend fun clearDefaultProject(projectId: String)
}

object ShopCategories {
    const val OFFICE = "Office"
    const val VEHICLE = "Vehicle"
    const val MARKETING = "Marketing"
    const val TOOLS = "Tools"
    const val SUPPLIES = "Supplies"

    val ALL = listOf(OFFICE, VEHICLE, MARKETING, TOOLS, SUPPLIES)

    fun label(category: String?): String = when (category) {
        OFFICE -> "Shop: Office"
        VEHICLE -> "Shop: Vehicle"
        MARKETING -> "Shop: Marketing"
        TOOLS -> "Shop: Tools (> $200)"
        SUPPLIES -> "Shop: Supplies (< $200)"
        else -> if (category != null) "Shop: $category" else "Untagged"
    }

    fun icon(category: String?): String = when (category) {
        OFFICE -> "🏪"
        VEHICLE -> "🚗"
        MARKETING -> "📣"
        TOOLS -> "🛠️"
        SUPPLIES -> "📦"
        else -> "🏪"
    }
}

// ─── Year Archives for Accountant Tax Handoff ────────────────────────────

@Entity(tableName = "year_archives", indices = [Index("year")])
data class YearArchiveEntity(
    @PrimaryKey val id: String,
    val year: Int,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val archiveZipPath: String,
    val summaryJson: String,
    val totalRevenue: Double = 0.0,
    val totalMaterialActuals: Double = 0.0,
    val totalShopOverhead: Double = 0.0,
    val projectCount: Int = 0,
    val receiptCount: Int = 0
)

@Dao
interface YearArchiveDao {
    @Query("SELECT * FROM year_archives ORDER BY year DESC")
    fun observeAll(): Flow<List<YearArchiveEntity>>

    @Query("SELECT * FROM year_archives WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): YearArchiveEntity?

    @Query("SELECT * FROM year_archives WHERE year = :year LIMIT 1")
    suspend fun getByYear(year: Int): YearArchiveEntity?

    @Upsert
    suspend fun upsert(archive: YearArchiveEntity)

    @Query("DELETE FROM year_archives WHERE id = :id")
    suspend fun delete(id: String)
}

@Entity(tableName = "receipt_items", indices = [Index("receiptId"), Index("projectId"), Index("costKey"), Index("shopCategory")])
data class ReceiptItemEntity(
    @PrimaryKey val id: String,
    val receiptId: String,
    /** Null = untagged or shop overhead. */
    val projectId: String? = null,
    val phase: String? = null,
    /** Shop expense sub-tag: "Office", "Vehicle", "Marketing", "Tools", "Supplies", or null for job materials/untagged. */
    val shopCategory: String? = null,
    val rawText: String = "",
    val description: String = "",
    val qty: Double = 1.0,
    val unit: String = "EA",
    val unitPrice: Double = 0.0,
    val lineTotal: Double = 0.0,
    /** Resolved CostBook key, e.g. "lumber.2x4x8.spf". Drives price learning. */
    val costKey: String? = null,
    val discount: Double = 0.0,
    val originalUnitPrice: Double? = null
)

@Dao
interface ReceiptItemDao {
    @Query("SELECT * FROM receipt_items WHERE receiptId = :receiptId ORDER BY rowid ASC")
    fun observeForReceipt(receiptId: String): Flow<List<ReceiptItemEntity>>

    @Query("SELECT * FROM receipt_items WHERE projectId = :projectId")
    fun observeForProject(projectId: String): Flow<List<ReceiptItemEntity>>

    @Query("SELECT * FROM receipt_items WHERE shopCategory IS NOT NULL")
    fun observeForShop(): Flow<List<ReceiptItemEntity>>

    @Query("SELECT * FROM receipt_items WHERE shopCategory = :shopCategory")
    fun observeForShopCategory(shopCategory: String): Flow<List<ReceiptItemEntity>>

    @Query("SELECT * FROM receipt_items WHERE receiptId = :receiptId")
    suspend fun getForReceipt(receiptId: String): List<ReceiptItemEntity>

    @Upsert
    suspend fun upsertAll(items: List<ReceiptItemEntity>)

    @Upsert
    suspend fun upsert(item: ReceiptItemEntity)

    @Query("SELECT COALESCE(SUM(lineTotal), 0.0) FROM receipt_items WHERE projectId = :projectId")
    suspend fun sumForProject(projectId: String): Double

    @Query("SELECT COALESCE(SUM(lineTotal), 0.0) FROM receipt_items WHERE shopCategory = :shopCategory")
    suspend fun sumForShopCategory(shopCategory: String): Double

    @Query("SELECT COALESCE(SUM(lineTotal), 0.0) FROM receipt_items WHERE shopCategory IS NOT NULL")
    suspend fun sumForShop(): Double

    @Query("DELETE FROM receipt_items WHERE receiptId = :receiptId")
    suspend fun deleteAllForReceipt(receiptId: String)

    @Query("UPDATE receipt_items SET projectId = NULL WHERE projectId = :projectId")
    suspend fun clearProject(projectId: String)
}

// ─── Project photos, phase-tagged ────────────────────────────────────────────

@Entity(tableName = "project_photos", indices = [Index("projectId"), Index("projectId", "phase")])
data class ProjectPhotoEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val phase: String = "",
    val filePath: String,
    val caption: String = "",
    val takenAt: Long = System.currentTimeMillis(),
    val compressed: Boolean = false,
    val originalBytes: Long = 0L,
    val currentBytes: Long = 0L,
    /** Kept for marketing/reference use after the job closes. */
    val usableForAds: Boolean = false
)

@Dao
interface ProjectPhotoDao {
    @Query("SELECT * FROM project_photos WHERE projectId = :projectId ORDER BY takenAt DESC")
    fun observeForProject(projectId: String): Flow<List<ProjectPhotoEntity>>

    @Query("SELECT * FROM project_photos WHERE projectId = :projectId AND phase = :phase ORDER BY takenAt DESC")
    fun observeForPhase(projectId: String, phase: String): Flow<List<ProjectPhotoEntity>>

    @Query("SELECT * FROM project_photos WHERE projectId = :projectId")
    suspend fun getForProject(projectId: String): List<ProjectPhotoEntity>

    @Upsert
    suspend fun upsert(photo: ProjectPhotoEntity)

    @Upsert
    suspend fun upsertAll(photos: List<ProjectPhotoEntity>)

    @Query("UPDATE project_photos SET compressed = 1, currentBytes = :bytes, filePath = :path WHERE id = :id")
    suspend fun markCompressed(id: String, bytes: Long, path: String)

    @Query("DELETE FROM project_photos WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM project_photos WHERE projectId = :projectId")
    suspend fun deleteAllForProject(projectId: String)
}

// ─── The offline cost book that receipts feed ────────────────────────────────

/**
 * Canonical material catalogue. Seeded from the user's own price sheet, then
 * continuously corrected by PriceObservation rows coming off receipts.
 * The estimator reads this — never the LLM — for unit costs.
 */
@Entity(tableName = "cost_book", indices = [Index("trade"), Index("canonicalName")])
data class CostBookEntity(
    @PrimaryKey val key: String,
    val canonicalName: String,
    val unit: String,
    val trade: String,
    val lastUnitCost: Double = 0.0,
    val medianUnitCost: Double = 0.0,
    val minUnitCost: Double = 0.0,
    val maxUnitCost: Double = 0.0,
    val sampleCount: Int = 0,
    /** Default labour rate for this material's trade, per its unit basis. */
    val laborUnitCost: Double = 0.0,
    val laborBasis: String = "unit",
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface CostBookDao {
    @Query("SELECT * FROM cost_book WHERE key = :key")
    suspend fun get(key: String): CostBookEntity?

    @Query("SELECT * FROM cost_book WHERE trade = :trade")
    suspend fun getForTrade(trade: String): List<CostBookEntity>

    @Query("SELECT * FROM cost_book ORDER BY trade, canonicalName")
    fun observeAll(): Flow<List<CostBookEntity>>

    @Query("SELECT COUNT(*) FROM cost_book")
    suspend fun count(): Int

    /** Fuzzy lookup used by the pricer to replace placeholder costs with real ones. */
    @Query("SELECT * FROM cost_book WHERE LOWER(canonicalName) LIKE '%' || LOWER(:term) || '%' ORDER BY sampleCount DESC LIMIT 1")
    suspend fun findByName(term: String): CostBookEntity?

    /** Fallback lookup by trade when the name can't be matched. */
    @Query("SELECT * FROM cost_book WHERE trade = :trade AND sampleCount > 0 ORDER BY sampleCount DESC LIMIT 1")
    suspend fun findByTrade(trade: String): CostBookEntity?

    @Upsert
    suspend fun upsertAll(entries: List<CostBookEntity>)

    @Upsert
    suspend fun upsert(entry: CostBookEntity)

    @Query("DELETE FROM cost_book")
    suspend fun deleteAll()
}

/** One observed real-world price. Receipts append here; statistics are derived. */
@Entity(tableName = "price_observations", indices = [Index("costKey"), Index("observedAt")])
data class PriceObservationEntity(
    @PrimaryKey val id: String,
    val costKey: String,
    val unitCost: Double,
    val qty: Double = 1.0,
    val vendor: String = "",
    val region: String = "Portland, ME",
    val observedAt: Long,
    val receiptItemId: String? = null
)

@Dao
interface PriceObservationDao {
    @Query("SELECT * FROM price_observations WHERE costKey = :costKey ORDER BY observedAt DESC")
    suspend fun getForCostKey(costKey: String): List<PriceObservationEntity>

    @Query("SELECT * FROM price_observations WHERE costKey = :costKey ORDER BY observedAt DESC LIMIT :limit")
    suspend fun getRecent(costKey: String, limit: Int): List<PriceObservationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(observation: PriceObservationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(observations: List<PriceObservationEntity>)

    @Query("DELETE FROM price_observations WHERE costKey = :costKey")
    suspend fun deleteForCostKey(costKey: String)

    @Query("DELETE FROM price_observations WHERE receiptItemId IN (:receiptItemIds)")
    suspend fun deleteForReceiptItems(receiptItemIds: List<String>)

    @Query("DELETE FROM price_observations")
    suspend fun deleteAll()
}

// ─── Measurements captured during takeoff ────────────────────────────────────

/**
 * Every number the estimator is allowed to trust. The LLM may *propose* these
 * (from a photo or from the brief) but only a value stored here is used for
 * arithmetic. Blank/zero means "unknown" and the line gets flagged.
 */
@Entity(tableName = "takeoff_inputs", indices = [Index("projectId")], primaryKeys = ["projectId", "key"])
data class TakeoffInputEntity(
    val projectId: String,
    val key: String,
    val value: Double,
    val unit: String = "",
    /** "user" | "model" | "vision" — how this number arrived. */
    val source: String = "user",
    /** 0..1 */
    val confidence: Double = 1.0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface TakeoffInputDao {
    @Query("SELECT * FROM takeoff_inputs WHERE projectId = :projectId")
    suspend fun getForProject(projectId: String): List<TakeoffInputEntity>

    @Query("SELECT * FROM takeoff_inputs WHERE projectId = :projectId")
    fun observeForProject(projectId: String): Flow<List<TakeoffInputEntity>>

    @Upsert
    suspend fun upsertAll(inputs: List<TakeoffInputEntity>)

    @Query("DELETE FROM takeoff_inputs WHERE projectId = :projectId")
    suspend fun deleteAllForProject(projectId: String)
}

// ─── Audit trail for the recursive pipeline ──────────────────────────────────

/**
 * One row per LLM pass. This is what makes the estimate defensible: you can
 * always see which prompt produced which phase, what it cost in tokens, and
 * what failed and was retried.
 */
@Entity(tableName = "generation_runs", indices = [Index("projectId"), Index("estimateId")])
data class GenerationRunEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val estimateId: String? = null,
    /** 1 = scope plan, 2 = per-phase items, 3 = gap check */
    val pass: Int,
    val phase: String = "",
    val promptTokensEst: Int = 0,
    val outputChars: Int = 0,
    val ok: Boolean = true,
    val error: String = "",
    val output: String = "",
    val startedAt: Long,
    val durationMs: Long = 0L
)

@Dao
interface GenerationRunDao {
    @Query("SELECT * FROM generation_runs WHERE projectId = :projectId ORDER BY startedAt ASC")
    fun observeForProject(projectId: String): Flow<List<GenerationRunEntity>>

    @Upsert
    suspend fun upsert(run: GenerationRunEntity)

    @Query("DELETE FROM generation_runs WHERE projectId = :projectId")
    suspend fun deleteAllForProject(projectId: String)
}
