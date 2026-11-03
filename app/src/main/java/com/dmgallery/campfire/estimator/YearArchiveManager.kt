package com.dmgallery.campfire.estimator

import android.content.Context
import com.dmgallery.campfire.ChatDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class YearArchiveManager(private val db: ChatDatabase, private val context: Context) {

    private val projectDao = db.projectDao()
    private val estimateDao = db.estimateDao()
    private val estimateLineDao = db.estimateLineDao()
    private val estimateFeeDao = db.estimateFeeDao()
    private val scopeItemDao = db.scopeItemDao()
    private val receiptDao = db.receiptDao()
    private val receiptItemDao = db.receiptItemDao()
    private val projectPhotoDao = db.projectPhotoDao()
    private val yearArchiveDao = db.yearArchiveDao()

    suspend fun archiveYear(year: Int, title: String): YearArchiveEntity = withContext(Dispatchers.IO) {
        val allProjects = projectDao.getProjectsSync()
        val allReceipts = receiptDao.getReceiptsSync()

        val allReceiptItems = mutableListOf<ReceiptItemEntity>()
        for (r in allReceipts) {
            allReceiptItems.addAll(receiptItemDao.getForReceipt(r.id))
        }

        // Financial totals
        val totalRevenue = Money.round(allProjects.sumOf { it.quotedTotal })
        val totalMaterialActuals = Money.round(allProjects.sumOf { it.actualMaterialCost })
        val shopItems = allReceiptItems.filter { it.shopCategory != null }
        val totalShopOverhead = Money.round(shopItems.sumOf { it.lineTotal })

        val archiveDir = File(context.filesDir, "archives/$year").apply { mkdirs() }
        val receiptsDir = File(archiveDir, "RECEIPTS").apply { mkdirs() }
        val projectsDir = File(archiveDir, "PROJECTS").apply { mkdirs() }

        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        // 1. Accountant Summary Report
        val summaryTxt = buildString {
            appendLine("====================================================")
            appendLine("ACCOUNTANT TAX HANDOFF SUMMARY - YEAR $year")
            appendLine("Archive Title: $title")
            appendLine("Generated Date: ${dateFormat.format(Date())}")
            appendLine("====================================================")
            appendLine()
            appendLine("1. FINANCIAL OVERVIEW")
            appendLine("----------------------------------------------------")
            appendLine("Total Project Quoted Revenue:   ${Money.fmt(totalRevenue)}")
            appendLine("Total Job-Costed Material Actuals: ${Money.fmt(totalMaterialActuals)}")
            appendLine("Total Shop / Business Overhead:    ${Money.fmt(totalShopOverhead)}")
            appendLine()
            appendLine("2. SHOP OVERHEAD BREAKDOWN BY SUB-CATEGORY")
            appendLine("----------------------------------------------------")
            ShopCategories.ALL.forEach { category ->
                val catItems = shopItems.filter { it.shopCategory == category }
                val catTotal = Money.round(catItems.sumOf { it.lineTotal })
                appendLine("${ShopCategories.icon(category)} ${ShopCategories.label(category)}: ${Money.fmt(catTotal)} (${catItems.size} items)")
                catItems.forEach { item ->
                    val r = allReceipts.firstOrNull { it.id == item.receiptId }
                    val vendor = r?.vendor?.ifBlank { "Receipt" } ?: "Receipt"
                    val pDate = if (r != null) dateFormat.format(Date(r.purchaseDate)) else "Unknown Date"
                    val imgFile = if (r?.imagePath.orEmpty().isNotBlank()) File(r!!.imagePath).name else "No image"
                    appendLine("    • [${item.description}] - ${Money.fmt(item.lineTotal)} (Vendor: $vendor, Date: $pDate, ReceiptImg: $imgFile)")
                }
                appendLine()
            }
            appendLine("3. JOB-COSTED PROJECT BREAKDOWN")
            appendLine("----------------------------------------------------")
            allProjects.forEach { proj ->
                appendLine("📁 Project: ${proj.name}")
                appendLine("   Client: ${proj.clientName} | Address: ${proj.address}")
                appendLine("   Quoted: ${Money.fmt(proj.quotedTotal)} | Material Actuals: ${Money.fmt(proj.actualMaterialCost)}")
                appendLine("   Brief: ${proj.brief}")
                val pItems = allReceiptItems.filter { it.projectId == proj.id }
                if (pItems.isNotEmpty()) {
                    appendLine("   Material Purchases (${pItems.size} items):")
                    pItems.forEach { item ->
                        val r = allReceipts.firstOrNull { it.id == item.receiptId }
                        val vendor = r?.vendor?.ifBlank { "Receipt" } ?: "Receipt"
                        val pDate = if (r != null) dateFormat.format(Date(r.purchaseDate)) else "Unknown Date"
                        val imgFile = if (r?.imagePath.orEmpty().isNotBlank()) File(r!!.imagePath).name else "No image"
                        appendLine("      - [${item.description}] - ${Money.fmt(item.lineTotal)} (Vendor: $vendor, Date: $pDate, ReceiptImg: $imgFile)")
                    }
                }
                appendLine()
            }
        }

        File(archiveDir, "ACCOUNTANT_SUMMARY_$year.txt").writeText(summaryTxt)

        // Copy receipt image files into RECEIPTS folder
        allReceipts.forEach { r ->
            if (r.imagePath.isNotBlank()) {
                val imgFile = File(r.imagePath)
                if (imgFile.exists()) {
                    val dest = File(receiptsDir, imgFile.name)
                    runCatching { imgFile.copyTo(dest, overwrite = true) }
                }
            }
        }

        // Copy project photo files into PROJECTS folder
        for (proj in allProjects) {
            val pPhotos = projectPhotoDao.getForProject(proj.id)
            val pDir = File(projectsDir, proj.name.replace(Regex("""[^\w\-. ]"""), "_")).apply { mkdirs() }
            pPhotos.forEach { photo ->
                val pFile = File(photo.id)
                if (pFile.exists()) {
                    runCatching { pFile.copyTo(File(pDir, pFile.name), overwrite = true) }
                }
            }
        }

        // Compress archive into ZIP
        val zipFile = File(context.filesDir, "archives/Year_Archive_$year.zip")
        createZipFromFolder(archiveDir, zipFile)

        val summaryJson = JSONObject().apply {
            put("year", year)
            put("title", title)
            put("totalRevenue", totalRevenue)
            put("totalMaterialActuals", totalMaterialActuals)
            put("totalShopOverhead", totalShopOverhead)
            put("projectCount", allProjects.size)
            put("receiptCount", allReceipts.size)
        }.toString()

        val archiveEntity = YearArchiveEntity(
            id = UUID.randomUUID().toString(),
            year = year,
            title = title,
            createdAt = System.currentTimeMillis(),
            archiveZipPath = zipFile.absolutePath,
            summaryJson = summaryJson,
            totalRevenue = totalRevenue,
            totalMaterialActuals = totalMaterialActuals,
            totalShopOverhead = totalShopOverhead,
            projectCount = allProjects.size,
            receiptCount = allReceipts.size
        )

        yearArchiveDao.upsert(archiveEntity)

        // ── Fresh Slate Database Clear for Active App Data ─────────────────────
        // Clears active projects, estimates, lines, fees, scope items, receipts, items, and photos.
        // Preserves cost_book and price_observations so pricing intelligence stays intact!
        for (proj in allProjects) {
            projectDao.delete(proj.id)
            val estimates = estimateDao.getForProject(proj.id)
            for (est in estimates) {
                estimateLineDao.deleteAllForEstimate(est.id)
                estimateFeeDao.deleteAllForEstimate(est.id)
                estimateDao.delete(est.id)
            }
            scopeItemDao.deleteAllForProject(proj.id)
            projectPhotoDao.deleteAllForProject(proj.id)
        }

        for (r in allReceipts) {
            receiptItemDao.deleteAllForReceipt(r.id)
            receiptDao.delete(r.id)
        }

        archiveEntity
    }

    private fun createZipFromFolder(sourceFolder: File, zipFile: File) {
        val zipOut = ZipOutputStream(FileOutputStream(zipFile))
        val baseUri = sourceFolder.toURI()

        fun addFileToZip(file: File) {
            if (file.isDirectory) {
                file.listFiles()?.forEach { addFileToZip(it) }
            } else {
                val relativePath = baseUri.relativize(file.toURI()).path
                val entry = ZipEntry(relativePath)
                zipOut.putNextEntry(entry)
                file.inputStream().use { input -> input.copyTo(zipOut) }
                zipOut.closeEntry()
            }
        }

        sourceFolder.listFiles()?.forEach { addFileToZip(it) }
        zipOut.close()
    }
}