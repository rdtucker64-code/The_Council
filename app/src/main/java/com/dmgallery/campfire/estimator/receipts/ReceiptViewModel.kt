package com.dmgallery.campfire.estimator.receipts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.estimator.CostBookEntity
import com.dmgallery.campfire.estimator.LlmSession
import com.dmgallery.campfire.estimator.Money
import com.dmgallery.campfire.estimator.Phases
import com.dmgallery.campfire.estimator.PriceObservationEntity
import com.dmgallery.campfire.estimator.ReceiptEntity
import com.dmgallery.campfire.estimator.ReceiptItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Receipt capture, review, tagging, and cost-book learning.
 *
 * Flow:
 *   capture photo → OCR (ML Kit) → rules parse → optional model fill-in
 *   → user reviews/toggles items → saves → price observations update CostBook
 *
 * The write to `cost_book` is the whole point: every confirmed receipt makes the
 * next estimate's material pricing more accurate, which is the actual advantage
 * over the app you're replacing.
 */
class ReceiptViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DatabaseProvider.get(app)
    private val receiptDao = db.receiptDao()
    private val itemDao = db.receiptItemDao()
    private val priceObsDao = db.priceObservationDao()
    private val costBookDao = db.costBookDao()
    private val projectDao = db.projectDao()

    private val ocr = ReceiptOcr(app)

    sealed class ScanState {
        object Idle : ScanState()
        object OcrRunning : ScanState()
        data class ModelRunning(val note: String) : ScanState()
        data class Ready(val parsed: ParsedReceipt, val imagePath: String) : ScanState()
        data class Failed(val message: String) : ScanState()
    }

    private val _scan = MutableStateFlow<ScanState>(ScanState.Idle)
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private val _saved = MutableStateFlow<String?>(null)
    val savedReceiptId: StateFlow<String?> = _saved.asStateFlow()

    /** Receipt loaded for viewing/tagging after the fact. */
    private val _openReceiptId = MutableStateFlow<String?>(null)
    val openReceiptId: StateFlow<String?> = _openReceiptId.asStateFlow()

    // ─── Capture ─────────────────────────────────────────────────────────────

    /**
     * [session] is nullable: OCR and rules must work with no model available, so
     * the user can always record a receipt even if the LLM is unloaded. The model
     * pass only runs when a session is supplied AND the rules left gaps.
     */
    fun processPhoto(imagePath: String, session: LlmSession?) {
        viewModelScope.launch(Dispatchers.IO) {
            _scan.value = ScanState.OcrRunning
            val ocrResult = ocr.recognize(imagePath)
            if (ocrResult == null) {
                _scan.value = ScanState.Failed(
                    "Couldn't read that image. Try again with more light, or enter the items manually."
                )
                return@launch
            }

            val parsed = ReceiptParser.parse(ocrResult)

            var workingParsed = parsed

            // Decode/clean up garbled OCR material descriptions using LiteRT-LM model if session is available
            if (session != null && parsed.items.isNotEmpty()) {
                _scan.value = ScanState.ModelRunning("Decoding material names with model…")
                try {
                    workingParsed = ReceiptInterpreter(session).decodeDescriptions(parsed.vendor, parsed)
                } catch (_: Throwable) {
                    workingParsed = parsed
                }
            }

            val itemSum = Money.round(workingParsed.items.sumOf { it.lineTotal })
            val rulesReconciled = workingParsed.items.isNotEmpty() && workingParsed.subtotal > 0.0 && kotlin.math.abs(itemSum - workingParsed.subtotal) < 0.05
            val needsModel = !rulesReconciled && (workingParsed.unresolved.isNotEmpty() || workingParsed.items.isEmpty())

            if (needsModel && session != null) {
                _scan.value = ScanState.ModelRunning(
                    if (workingParsed.items.isEmpty()) "Reading the receipt…"
                    else "Filling in ${workingParsed.unresolved.size} unclear line(s)…"
                )
                try {
                    val interp = ReceiptInterpreter(session).interpret(workingParsed.vendor, workingParsed)
                    val merged = workingParsed.copy(
                        vendor = interp.vendor ?: workingParsed.vendor,
                        items = interp.items
                    )
                    val finalized = ReceiptParser.finalize(merged)
                    _scan.value = ScanState.Ready(finalized, imagePath)
                } catch (_: Throwable) {
                    _scan.value = ScanState.Ready(workingParsed, imagePath)
                }
            } else {
                _scan.value = ScanState.Ready(workingParsed, imagePath)
            }
        }
    }

    fun resetScan() {
        _scan.value = ScanState.Idle
        _saved.value = null
    }

    // ─── Date Parsing Helper ──────────────────────────────────────────────────

    fun parseReceiptDate(rawLines: List<String>): Long {
        val dateRegexes = listOf(
            Regex("""\b(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})\b"""),
            Regex("""\b(\d{4})[/-](\d{1,2})[/-](\d{1,2})\b"""),
            Regex("""\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+(\d{1,2})[,\s]+\s*(\d{2,4})\b""", RegexOption.IGNORE_CASE)
        )

        for (line in rawLines) {
            dateRegexes[0].find(line)?.let { m ->
                val month = m.groupValues[1].toIntOrNull() ?: return@let
                val day = m.groupValues[2].toIntOrNull() ?: return@let
                var year = m.groupValues[3].toIntOrNull() ?: return@let
                if (year < 100) year += 2000
                if (month in 1..12 && day in 1..31 && year in 2000..2100) {
                    runCatching {
                        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                        cal.set(year, month - 1, day, 12, 0, 0)
                        return cal.timeInMillis
                    }
                }
            }
            dateRegexes[1].find(line)?.let { m ->
                var year = m.groupValues[1].toIntOrNull() ?: return@let
                val month = m.groupValues[2].toIntOrNull() ?: return@let
                val day = m.groupValues[3].toIntOrNull() ?: return@let
                if (year < 100) year += 2000
                if (month in 1..12 && day in 1..31 && year in 2000..2100) {
                    runCatching {
                        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                        cal.set(year, month - 1, day, 12, 0, 0)
                        return cal.timeInMillis
                    }
                }
            }
            dateRegexes[2].find(line)?.let { m ->
                val monthStr = m.groupValues[1].lowercase()
                val day = m.groupValues[2].toIntOrNull() ?: return@let
                var year = m.groupValues[3].toIntOrNull() ?: return@let
                if (year < 100) year += 2000
                val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
                val monthIdx = months.indexOfFirst { monthStr.startsWith(it) }
                if (monthIdx >= 0 && day in 1..31 && year in 2000..2100) {
                    runCatching {
                        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                        cal.set(year, monthIdx, day, 12, 0, 0)
                        return cal.timeInMillis
                    }
                }
            }
        }
        return System.currentTimeMillis()
    }

    // ─── Persist ─────────────────────────────────────────────────────────────

    /**
     * Saves the receipt and its items. [defaultProjectId] tags the whole receipt at
     * once; individual items can carry their own projectId to split a shared run.
     */
    fun saveReceipt(
        parsed: ParsedReceipt,
        imagePath: String,
        items: List<ReceiptItemEntity>,
        defaultProjectId: String?,
        region: String = "Portland, ME"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val receiptId = UUID.randomUUID().toString()
            val parsedDate = parseReceiptDate(parsed.rawLines)

            receiptDao.upsert(
                ReceiptEntity(
                    id = receiptId,
                    vendor = parsed.vendor,
                    purchaseDate = parsedDate,
                    imagePath = imagePath,
                    subtotal = parsed.subtotal,
                    tax = parsed.tax,
                    total = parsed.total,
                    defaultProjectId = defaultProjectId,
                    rawOcrText = parsed.rawLines.joinToString("\n")
                )
            )

            val rows = items.map { it.copy(receiptId = receiptId) }
            itemDao.upsertAll(rows)

            rows.filter { it.projectId != null }.forEach { row ->
                recordObservation(row, parsed.vendor, region)
            }

            refreshProjectActuals(rows.mapNotNull { it.projectId }.distinct())

            _saved.value = receiptId
            _scan.value = ScanState.Idle
        }
    }

    /** Live re-tagging from the receipt detail or review screen. */
    fun updateItemTag(item: ReceiptItemEntity, projectId: String?, phase: String?, shopCategory: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = item.copy(
                projectId = if (shopCategory != null) null else projectId,
                phase = if (shopCategory != null) null else phase,
                shopCategory = shopCategory
            )
            itemDao.upsert(updated)

            // Delete old observations for this item
            priceObsDao.deleteForReceiptItems(listOf(item.id))
            recomputeCostBookStats(item.costKey)

            if (updated.projectId != null) {
                val receipt = receiptDao.get(item.receiptId)
                recordObservation(updated, receipt?.vendor ?: "", "Portland, ME")
            }
            refreshProjectActuals(listOfNotNull(projectId, item.projectId).distinct())
        }
    }

    fun updateItemProject(item: ReceiptItemEntity, projectId: String?, phase: String?) {
        updateItemTag(item, projectId = projectId, phase = phase, shopCategory = null)
    }

    fun updateItemShopCategory(item: ReceiptItemEntity, shopCategory: String?) {
        updateItemTag(item, projectId = null, phase = null, shopCategory = shopCategory)
    }

    /**
     * Deletes a receipt, its items, price observations, and image file, then
     * updates actual costs on any tagged projects.
     */
    fun deleteReceipt(receiptId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val receipt = receiptDao.get(receiptId)
            val items = itemDao.getForReceipt(receiptId)
            val itemIds = items.map { it.id }
            val affectedProjectIds = items.mapNotNull { it.projectId }.distinct().toMutableList()
            if (receipt?.defaultProjectId != null && receipt.defaultProjectId !in affectedProjectIds) {
                affectedProjectIds.add(receipt.defaultProjectId)
            }

            if (itemIds.isNotEmpty()) {
                priceObsDao.deleteForReceiptItems(itemIds)
            }

            itemDao.deleteAllForReceipt(receiptId)
            receiptDao.delete(receiptId)

            receipt?.imagePath?.let { path ->
                if (path.isNotBlank()) {
                    runCatching { File(path).delete() }
                }
            }

            refreshProjectActuals(affectedProjectIds)

            if (_openReceiptId.value == receiptId) {
                _openReceiptId.value = null
            }
        }
    }

    private fun parseLumberLengthFeet(description: String): Double? {
        val desc = description.uppercase()
        val dimMatch = Regex("""\b\d+\s*[X×]\s*\d+\s*[X×]\s*(\d{1,2})\b""").find(desc)
        if (dimMatch != null) {
            val len = dimMatch.groupValues[1].toDoubleOrNull()
            if (len != null && len in 6.0..24.0) return len
        }
        val ftMatch = Regex("""\b(\d{1,2})\s*(?:'|FT|FEET)\b""").find(desc)
        if (ftMatch != null) {
            val len = ftMatch.groupValues[1].toDoubleOrNull()
            if (len != null && len in 6.0..24.0) return len
        }
        return null
    }

    private suspend fun recomputeCostBookStats(key: String?) {
        if (key == null) return
        val samples = priceObsDao.getRecent(key, 20).map { it.unitCost }.sorted()
        val existing = costBookDao.get(key) ?: return

        if (samples.isEmpty()) {
            costBookDao.upsert(
                existing.copy(
                    lastUnitCost = 0.0,
                    medianUnitCost = 0.0,
                    minUnitCost = 0.0,
                    maxUnitCost = 0.0,
                    sampleCount = 0,
                    updatedAt = System.currentTimeMillis()
                )
            )
            return
        }

        val median = if (samples.size % 2 == 1) samples[samples.size / 2]
        else (samples[samples.size / 2 - 1] + samples[samples.size / 2]) / 2.0

        costBookDao.upsert(
            existing.copy(
                lastUnitCost = samples.last(),
                medianUnitCost = Money.round(median),
                minUnitCost = samples.first(),
                maxUnitCost = samples.last(),
                sampleCount = samples.size,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    // ─── Cost book learning ──────────────────────────────────────────────────

    /**
     * Writes one observation and refreshes the rolling statistics.
     */
    private suspend fun recordObservation(
        item: ReceiptItemEntity,
        vendor: String,
        region: String
    ) {
        val key = item.costKey ?: return
        val rawUnit = item.unit.ifBlank { CostKeyMatcher.unitForKey(key) }

        var unitCost = if (item.qty > 0.0) Money.round(item.lineTotal / item.qty) else item.unitPrice
        var storedQty = item.qty

        if (rawUnit.equals("LF", ignoreCase = true) || key.startsWith("lumber.")) {
            val lengthFt = parseLumberLengthFeet(item.description)
            if (lengthFt != null && lengthFt > 0) {
                val totalLf = item.qty * lengthFt
                unitCost = Money.round(item.lineTotal / totalLf)
                storedQty = totalLf
            }
        }

        if (unitCost <= 0.0) return

        priceObsDao.insert(
            PriceObservationEntity(
                id = UUID.randomUUID().toString(),
                costKey = key,
                unitCost = unitCost,
                qty = storedQty,
                vendor = vendor,
                region = region,
                observedAt = System.currentTimeMillis(),
                receiptItemId = item.id
            )
        )

        recomputeCostBookStats(key)
    }
    private fun tradeForKey(key: String): String = when {
        key.startsWith("lumber.") || key.startsWith("sheet.") -> "carpenter"
        key.startsWith("drywall.") -> "drywall"
        key.startsWith("insulation.") -> "carpenter"
        key.startsWith("electrical.") -> "electrician"
        key.startsWith("plumbing.") -> "plumber"
        key.startsWith("roofing.") -> "roofer"
        key.startsWith("siding.") || key.startsWith("envelope.") -> "carpenter"
        key.startsWith("paint.") -> "painter"
        key.startsWith("concrete.") -> "laborer"
        key.startsWith("site.") -> "laborer"
        else -> "carpenter"
    }

    private suspend fun refreshProjectActuals(projectIds: List<String>) {
        projectIds.forEach { id ->
            val actual = itemDao.sumForProject(id)
            val project = projectDao.get(id) ?: return@forEach
            projectDao.setTotals(id, project.quotedTotal, actual)
        }
    }

    // ─── Queries for the UI ──────────────────────────────────────────────────

    fun observeReceipts() = receiptDao.observeAll()
    fun observeItems(receiptId: String) = itemDao.observeForReceipt(receiptId)
    fun observeProjectItems(projectId: String) = itemDao.observeForProject(projectId)
    fun observeCostBook() = costBookDao.observeAll()
    fun observeProjects() = projectDao.observeAll()

    fun openReceipt(id: String) { _openReceiptId.value = id }
    fun closeReceipt() { _openReceiptId.value = null }

    suspend fun getReceipt(id: String) = withContext(Dispatchers.IO) { receiptDao.get(id) }
    suspend fun getItems(id: String) = withContext(Dispatchers.IO) { itemDao.getForReceipt(id) }

    /**
     * Converts a parsed receipt into draft item rows ready for the review screen.
     * Kept separate from save so toggling project tags is pure UI state until the
     * user commits.
     */
    fun draftItems(parsed: ParsedReceipt, defaultProjectId: String?): List<ReceiptItemEntity> =
        parsed.items.map { p ->
            ReceiptItemEntity(
                id = UUID.randomUUID().toString(),
                receiptId = "",
                projectId = defaultProjectId,
                phase = null,
                rawText = p.rawText,
                description = p.description,
                qty = p.qty,
                unit = p.unit.ifBlank { CostKeyMatcher.unitForKey(p.costKey) },
                unitPrice = p.unitPrice,
                lineTotal = p.lineTotal,
                costKey = p.costKey,
                discount = p.discount,
                originalUnitPrice = p.originalUnitPrice
            )
        }

    /** Phase suggestions for the tag UI, ordered. */
    fun phaseChoices(): List<String> = Phases.ORDER

    override fun onCleared() {
        super.onCleared()
        ocr.close()
    }
}
