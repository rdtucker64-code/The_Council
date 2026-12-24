package com.dmgallery.campfire.estimator.pdf

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.dmgallery.campfire.estimator.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

class EstimatePdfGenerator(private val context: Context) {

    companion object {
        const val PAGE_WIDTH = 612 // 8.5 inches at 72 dpi
        const val PAGE_HEIGHT = 792 // 11.0 inches at 72 dpi

        const val MARGIN_LEFT = 40f
        const val MARGIN_RIGHT = 40f
        const val MARGIN_TOP = 40f
        const val MARGIN_BOTTOM = 40f

        const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT // 532f

        val COLOR_PRIMARY = Color.rgb(0x1C, 0x1C, 0x1E)
        val COLOR_MUTED = Color.rgb(0x66, 0x66, 0x66)
        val COLOR_LIGHT_MUTED = Color.rgb(0x8E, 0x8E, 0x93)
        val COLOR_DIVIDER = Color.rgb(0xE5, 0xE5, 0xEA)
        val COLOR_DOT = Color.rgb(0xC7, 0xC7, 0xCC)
        val COLOR_BADGE_BG = Color.rgb(0xFF, 0xF9, 0xC4)
        val COLOR_BADGE_BORDER = Color.rgb(0xFF, 0xE0, 0x82)
        val COLOR_BADGE_TEXT = Color.rgb(0xF5, 0x7F, 0x17)
    }

    fun generate(
        project: ProjectEntity,
        estimate: EstimateEntity,
        lines: List<EstimateLineEntity>,
        fees: List<EstimateFeeEntity>,
        scopeItems: List<ScopeItemEntity> = emptyList(),
        profile: ContractorProfile = ContractorProfile.load(context),
        clientPhone: String = "",
        displayMode: String = estimate.displayMode
    ): File {
        val outputDir = File(context.filesDir, "estimates").apply { mkdirs() }
        val dateStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val sanitizedProject = project.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20)
        val modeSuffix = if (displayMode == DisplayMode.PHASE_SUMMARY) "summary" else "itemized"
        val outFile = File(outputDir, "Estimate_${sanitizedProject}_${modeSuffix}_$dateStamp.pdf")

        val presentation = EstimateMath.present(
            lines,
            fees,
            displayMode,
            estimate.hideMarkup
        )

        val narratives = ProjectBreakdownNarrative.build(project, estimate, lines, scopeItems)
        val issuedDate = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(estimate.createdAt))

        // We run a two-page layout matching SimplyWise:
        // Page 1: Header, Company Info, Metadata, Prepared For, and Project Breakdown Narrative
        // Page 2: Running Header, Line Items Table by Phase, Subtotals, and 30-Day Disclaimer Clause
        // If content in either section exceeds one page, we dynamically allocate additional pages.

        val pdfDoc = PdfDocument()

        val textPaint = TextPaint().apply { isAntiAlias = true }
        val paint = Paint().apply { isAntiAlias = true }

        // Determine total pages required
        val totalPages = calculateTotalPages(project, displayMode, narratives, presentation, profile)

        var currentPageIndex = 1
        var page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageIndex).create())
        var canvas = page.canvas

        // ═════════════════════════════════════════════════════════════════════════
        // PAGE 1: Overview & Scope Breakdown
        // ═════════════════════════════════════════════════════════════════════════
        var y = MARGIN_TOP

        // Top mini running line
        drawRunningHeader(canvas, profile.companyName, y, paint, textPaint)
        y += 24f

        // Company Name (bold, 20pt)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 20f
        textPaint.color = COLOR_PRIMARY
        canvas.drawText(profile.companyName, MARGIN_LEFT, y, textPaint)
        y += 18f

        // Address & Contact line
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 9.5f
        textPaint.color = COLOR_MUTED
        canvas.drawText(profile.address, MARGIN_LEFT, y, textPaint)
        y += 14f
        canvas.drawText(profile.contactLine, MARGIN_LEFT, y, textPaint)
        y += 20f

        // Metadata Bar: Estimate #EST-xxxx | Issued Oct 28, 2026 | Total $1,771.82 | [Pending]
        val estNumber = "EST-${estimate.id.take(4).uppercase()}"
        val grandTotalFormatted = Money.fmt(presentation.totals.grandTotal)

        textPaint.textSize = 9.5f
        textPaint.color = COLOR_MUTED
        canvas.drawText("Estimate ", MARGIN_LEFT, y, textPaint)
        val estLabelW = textPaint.measureText("Estimate ")

        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.color = COLOR_PRIMARY
        canvas.drawText("#$estNumber", MARGIN_LEFT + estLabelW, y, textPaint)
        var metaX = MARGIN_LEFT + estLabelW + textPaint.measureText("#$estNumber") + 14f

        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.color = COLOR_MUTED
        canvas.drawText("Issued ", metaX, y, textPaint)
        metaX += textPaint.measureText("Issued ")

        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.color = COLOR_PRIMARY
        canvas.drawText(issuedDate, metaX, y, textPaint)
        metaX += textPaint.measureText(issuedDate) + 14f

        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.color = COLOR_MUTED
        canvas.drawText("Total ", metaX, y, textPaint)
        metaX += textPaint.measureText("Total ")

        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.color = COLOR_PRIMARY
        canvas.drawText(grandTotalFormatted, metaX, y, textPaint)
        metaX += textPaint.measureText(grandTotalFormatted) + 14f

        // Pending Status Badge Pill
        val statusText = if (estimate.approvedAt != null) "Approved" else "Pending"
        drawBadgePill(canvas, statusText, metaX, y - 9f, paint, textPaint)
        y += 22f

        // ── PREPARED FOR ────────────────────────────────────────────────────────
        drawSectionHeader(canvas, "PREPARED FOR", y, paint, textPaint)
        y += 18f

        val clientDisplayName = project.clientName.ifBlank { "Client" }
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 13f
        textPaint.color = COLOR_PRIMARY
        canvas.drawText(clientDisplayName, MARGIN_LEFT, y, textPaint)
        y += 14f

        if (clientPhone.isNotBlank()) {
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.textSize = 9.5f
            textPaint.color = COLOR_MUTED
            canvas.drawText(clientPhone, MARGIN_LEFT, y, textPaint)
            y += 14f
        }

        if (project.address.isNotBlank()) {
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.textSize = 9.5f
            textPaint.color = COLOR_MUTED
            canvas.drawText(project.address, MARGIN_LEFT, y, textPaint)
            y += 14f
        }
        y += 8f

        // Divider
        drawDivider(canvas, y, paint)
        y += 16f

        // ── PROJECT BREAKDOWN ───────────────────────────────────────────────────
        drawSectionHeader(canvas, "PROJECT BREAKDOWN", y, paint, textPaint)
        y += 14f

        drawDivider(canvas, y, paint)
        y += 16f

        if (project.name.isNotBlank()) {
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 11.5f
            textPaint.color = COLOR_PRIMARY
            canvas.drawText("Project: ${project.name}", MARGIN_LEFT, y, textPaint)
            y += 16f
        }

        // Draw Narrative Sections
        narratives.forEach { narrative ->
            // Phase title
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 11f
            textPaint.color = COLOR_PRIMARY
            canvas.drawText(narrative.phaseName, MARGIN_LEFT, y, textPaint)
            y += 16f

            narrative.bullets.forEach { bulletText ->
                val bulletLayout = createStaticLayout(bulletText, CONTENT_WIDTH - 16f, 9.2f)
                val requiredH = bulletLayout.height + 6f

                if (y + requiredH > PAGE_HEIGHT - MARGIN_BOTTOM - 20f) {
                    drawFooter(canvas, issuedDate, currentPageIndex, totalPages, textPaint)
                    pdfDoc.finishPage(page)
                    currentPageIndex++
                    page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageIndex).create())
                    canvas = page.canvas
                    y = MARGIN_TOP
                    drawRunningHeader(canvas, profile.companyName, y, paint, textPaint)
                    y += 30f
                }

                // Draw bullet circle
                paint.color = COLOR_PRIMARY
                paint.style = Paint.Style.FILL
                canvas.drawCircle(MARGIN_LEFT + 4f, y + 4.5f, 1.8f, paint)

                canvas.save()
                canvas.translate(MARGIN_LEFT + 14f, y)
                bulletLayout.draw(canvas)
                canvas.restore()

                y += requiredH
            }
            y += 10f
        }

        // Draw Footer for Page 1
        drawFooter(canvas, issuedDate, currentPageIndex, totalPages, textPaint)
        pdfDoc.finishPage(page)

        // ═════════════════════════════════════════════════════════════════════════
        // PAGE 2: Line Items by Phase & 30-Day Disclaimer
        // ═════════════════════════════════════════════════════════════════════════
        currentPageIndex++
        page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageIndex).create())
        canvas = page.canvas
        y = MARGIN_TOP

        drawRunningHeader(canvas, profile.companyName, y, paint, textPaint)
        y += 36f

        // ── LINE ITEMS ──────────────────────────────────────────────────────────
        drawSectionHeader(canvas, "LINE ITEMS", y, paint, textPaint)
        y += 18f

        // Table Header
        drawDivider(canvas, y, paint)
        y += 12f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8.5f
        textPaint.color = COLOR_MUTED
        canvas.drawText("ITEM DESCRIPTION", MARGIN_LEFT, y, textPaint)
        val totalHeaderW = textPaint.measureText("TOTAL")
        canvas.drawText("TOTAL", PAGE_WIDTH - MARGIN_RIGHT - totalHeaderW, y, textPaint)
        y += 6f
        drawDivider(canvas, y, paint)
        y += 16f

        // Table Rows Broken Down by Phase (markup is already folded proportionally into phase.labor by EstimateMath.present)
        val isItemized = displayMode == DisplayMode.ITEMIZED

        fun checkPageOverflow(requiredHeight: Float) {
            if (y + requiredHeight > PAGE_HEIGHT - MARGIN_BOTTOM - 35f) {
                drawFooter(canvas, issuedDate, currentPageIndex, totalPages, textPaint)
                pdfDoc.finishPage(page)
                currentPageIndex++
                page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageIndex).create())
                canvas = page.canvas
                y = MARGIN_TOP
                drawRunningHeader(canvas, profile.companyName, y, paint, textPaint)
                y += 36f
            }
        }

        presentation.phases.forEach { phase ->
            checkPageOverflow(30f)

            // Phase Title in bold uppercase
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 9.5f
            textPaint.color = COLOR_PRIMARY
            canvas.drawText(phase.label.uppercase(), MARGIN_LEFT, y, textPaint)
            y += 18f

            if (isItemized) {
                var markupAppliedToPhaseLabor = false
                for (line in phase.lines) {
                    checkPageOverflow(16f)

                    val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
                    val cleanDesc = LineNamer.clean(line.description)
                    val lineAmount = if (isLabor) {
                        if (!markupAppliedToPhaseLabor) {
                            markupAppliedToPhaseLabor = true
                            Money.round(line.laborTotal + phase.markupShare)
                        } else {
                            line.laborTotal
                        }
                    } else {
                        line.materialTotal
                    }

                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    textPaint.textSize = 9.0f
                    textPaint.color = COLOR_PRIMARY

                    val descText = if (line.qty > 0.0) "$cleanDesc (${line.qty} ${line.unit})" else cleanDesc
                    canvas.drawText(descText, MARGIN_LEFT + 12f, y, textPaint)

                    val lineVal = Money.fmt(lineAmount)
                    val lineW = textPaint.measureText(lineVal)
                    canvas.drawText(lineVal, PAGE_WIDTH - MARGIN_RIGHT - lineW, y, textPaint)
                    y += 15f
                }
                // Material-only phase edge case: if markup share exists with no labor line, show folded Labor row
                if (!markupAppliedToPhaseLabor && phase.markupShare > 0.0) {
                    checkPageOverflow(16f)
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    textPaint.textSize = 9.0f
                    textPaint.color = COLOR_PRIMARY
                    canvas.drawText("Labor", MARGIN_LEFT + 12f, y, textPaint)
                    val valStr = Money.fmt(phase.markupShare)
                    canvas.drawText(valStr, PAGE_WIDTH - MARGIN_RIGHT - textPaint.measureText(valStr), y, textPaint)
                    y += 15f
                }
            } else {
                checkPageOverflow(32f)

                // Labor Row (includes this phase's proportional share of markup)
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                textPaint.textSize = 9.5f
                textPaint.color = COLOR_PRIMARY
                canvas.drawText("Labor", MARGIN_LEFT + 12f, y, textPaint)
                val laborVal = Money.fmt(phase.labor)
                val laborW = textPaint.measureText(laborVal)
                canvas.drawText(laborVal, PAGE_WIDTH - MARGIN_RIGHT - laborW, y, textPaint)
                y += 16f

                // Material Row (incidentals folded into phase material total)
                canvas.drawText("Material", MARGIN_LEFT + 12f, y, textPaint)
                val matVal = Money.fmt(phase.materials)
                val matW = textPaint.measureText(matVal)
                canvas.drawText(matVal, PAGE_WIDTH - MARGIN_RIGHT - matW, y, textPaint)
                y += 12f
            }

            // Dotted Subtotal Divider
            drawDottedLine(canvas, MARGIN_LEFT + 12f, PAGE_WIDTH - MARGIN_RIGHT, y, paint)
            y += 12f

            // Phase Subtotal Row
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            canvas.drawText("Subtotal", MARGIN_LEFT + 12f, y, textPaint)
            val phaseSubtotal = Money.fmt(Money.round(phase.labor + phase.materials))
            val phaseSubW = textPaint.measureText(phaseSubtotal)
            canvas.drawText(phaseSubtotal, PAGE_WIDTH - MARGIN_RIGHT - phaseSubW, y, textPaint)
            y += 20f
        }

        // Summary Divider
        drawDivider(canvas, y, paint)
        y += 14f

        // Table Grand Subtotal (materials + labour including folded markup)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 10f
        textPaint.color = COLOR_PRIMARY
        canvas.drawText("Subtotal", MARGIN_LEFT, y, textPaint)
        val phasesTotal = Money.round(presentation.totals.materials + presentation.totals.labor)
        val subtotalStr = Money.fmt(phasesTotal)
        val subW = textPaint.measureText(subtotalStr)
        canvas.drawText(subtotalStr, PAGE_WIDTH - MARGIN_RIGHT - subW, y, textPaint)
        y += 14f

        // Non-markup fees & tax (markup is never shown as a separate line on customer copies)
        presentation.feesAsShown.filter { it.amount > 0.0 }.forEach { feeRow ->
            checkPageOverflow(16f)
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.textSize = 9.5f
            textPaint.color = COLOR_PRIMARY
            canvas.drawText(feeRow.label, MARGIN_LEFT, y, textPaint)
            val feeStr = Money.fmt(feeRow.amount)
            canvas.drawText(feeStr, PAGE_WIDTH - MARGIN_RIGHT - textPaint.measureText(feeStr), y, textPaint)
            y += 14f
        }
        if (presentation.rolledUpHiddenFees > 0.0) {
            checkPageOverflow(16f)
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.textSize = 9.5f
            textPaint.color = COLOR_PRIMARY
            canvas.drawText("Other fees", MARGIN_LEFT, y, textPaint)
            val feeStr = Money.fmt(presentation.rolledUpHiddenFees)
            canvas.drawText(feeStr, PAGE_WIDTH - MARGIN_RIGHT - textPaint.measureText(feeStr), y, textPaint)
            y += 14f
        }

        drawDottedLine(canvas, MARGIN_LEFT, PAGE_WIDTH - MARGIN_RIGHT, y, paint)
        y += 14f

        // Table Total Row (Bold)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 10.5f
        textPaint.color = COLOR_PRIMARY
        canvas.drawText("Total", MARGIN_LEFT, y, textPaint)
        val grandStr = Money.fmt(presentation.totals.grandTotal)
        val grandW = textPaint.measureText(grandStr)
        canvas.drawText(grandStr, PAGE_WIDTH - MARGIN_RIGHT - grandW, y, textPaint)
        y += 10f

        drawDivider(canvas, y, paint)
        y += 32f

        // ── DISCLAIMER (30-day clause) ──────────────────────────────────────────
        drawSectionHeader(canvas, "DISCLAIMER", y, paint, textPaint)
        y += 14f

        drawDivider(canvas, y, paint)
        y += 14f

        val disclaimerLayout = createStaticLayout(profile.disclaimer, CONTENT_WIDTH, 9.2f)
        canvas.save()
        canvas.translate(MARGIN_LEFT, y)
        disclaimerLayout.draw(canvas)
        canvas.restore()

        // Page 2 Footer
        drawFooter(canvas, issuedDate, currentPageIndex, totalPages, textPaint)
        pdfDoc.finishPage(page)

        // Write to file
        FileOutputStream(outFile).use { out ->
            pdfDoc.writeTo(out)
        }
        pdfDoc.close()

        return outFile
    }

    private fun calculateTotalPages(
        project: ProjectEntity,
        displayMode: String,
        narratives: List<PhaseNarrative>,
        presentation: EstimateMath.QuotePresentation,
        profile: ContractorProfile
    ): Int {
        // Compute if narrative fits in 1 page:
        var estHeight = 220f // header, company info, meta, prepared for
        narratives.forEach { n ->
            estHeight += 24f
            n.bullets.forEach { b ->
                val l = createStaticLayout(b, CONTENT_WIDTH - 16f, 9.2f)
                estHeight += l.height + 6f
            }
        }

        val narrativePages = if (estHeight > (PAGE_HEIGHT - MARGIN_BOTTOM - 40f)) 2 else 1

        var lineItemHeight = 100f
        if (displayMode == DisplayMode.ITEMIZED) {
            presentation.phases.forEach { p ->
                lineItemHeight += 30f + p.lines.size * 16f + 30f
            }
        } else {
            presentation.phases.forEach { _ ->
                lineItemHeight += 80f
            }
        }
        val lineItemPages = Math.ceil((lineItemHeight / (PAGE_HEIGHT - MARGIN_BOTTOM - 60f)).toDouble()).toInt().coerceAtLeast(1)

        return narrativePages + lineItemPages
    }

    private fun drawRunningHeader(canvas: Canvas, company: String, y: Float, paint: Paint, textPaint: TextPaint) {
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 9f
        textPaint.color = COLOR_MUTED
        canvas.drawText(company, MARGIN_LEFT, y, textPaint)

        paint.color = COLOR_DIVIDER
        paint.strokeWidth = 0.75f
        canvas.drawLine(MARGIN_LEFT, y + 6f, PAGE_WIDTH - MARGIN_RIGHT, y + 6f, paint)
    }

    private fun drawSectionHeader(canvas: Canvas, title: String, y: Float, paint: Paint, textPaint: TextPaint) {
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8.5f
        textPaint.letterSpacing = 0.08f
        textPaint.color = COLOR_MUTED
        canvas.drawText(title, MARGIN_LEFT, y, textPaint)
        textPaint.letterSpacing = 0.0f
    }

    private fun drawDivider(canvas: Canvas, y: Float, paint: Paint) {
        paint.color = COLOR_DIVIDER
        paint.strokeWidth = 0.75f
        paint.pathEffect = null
        canvas.drawLine(MARGIN_LEFT, y, PAGE_WIDTH - MARGIN_RIGHT, y, paint)
    }

    private fun drawDottedLine(canvas: Canvas, startX: Float, endX: Float, y: Float, paint: Paint) {
        paint.color = COLOR_DOT
        paint.strokeWidth = 0.75f
        paint.pathEffect = DashPathEffect(floatArrayOf(2f, 3f), 0f)
        canvas.drawLine(startX, y, endX, y, paint)
        paint.pathEffect = null
    }

    private fun drawBadgePill(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, textPaint: TextPaint) {
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8.5f
        val textW = textPaint.measureText(text)
        val pillW = textW + 12f
        val pillH = 14f

        val rect = RectF(x, y - 2f, x + pillW, y + pillH - 2f)

        // Background
        paint.color = COLOR_BADGE_BG
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, 4f, 4f, paint)

        // Border
        paint.color = COLOR_BADGE_BORDER
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f
        canvas.drawRoundRect(rect, 4f, 4f, paint)

        // Text
        textPaint.color = COLOR_BADGE_TEXT
        canvas.drawText(text, x + 6f, y + 8.5f, textPaint)
    }

    private fun drawFooter(canvas: Canvas, date: String, page: Int, totalPages: Int, textPaint: TextPaint) {
        val y = PAGE_HEIGHT - MARGIN_BOTTOM + 16f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 8.5f
        textPaint.color = COLOR_MUTED

        canvas.drawText(date, MARGIN_LEFT, y, textPaint)

        val pageStr = "Page: $page/$totalPages"
        val pageW = textPaint.measureText(pageStr)
        canvas.drawText(pageStr, PAGE_WIDTH - MARGIN_RIGHT - pageW, y, textPaint)
    }

    private fun createStaticLayout(text: String, width: Float, textSize: Float): StaticLayout {
        val tp = TextPaint().apply {
            isAntiAlias = true
            this.textSize = textSize
            color = COLOR_PRIMARY
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, tp, width.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.25f)
                .setIncludePad(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, tp, width.toInt(), Layout.Alignment.ALIGN_NORMAL, 1.25f, 0f, false)
        }
    }
}
