package com.dmgallery.campfire

import com.dmgallery.campfire.estimator.receipts.OcrResult
import com.dmgallery.campfire.estimator.receipts.ReceiptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptParserTest {

    @Test
    fun testLowesReceiptParsing() {
        val ocrLines = listOf(
            "LOWE'S HOME CENTERS, LLC",
            "1000 GALLERY BOULEVARD",
            "SOUTH PORTLAND, ME 04106",
            "(207) 773-0000",
            "SALE",
            "954434 5-GAL LOWE'S BUCKET  4.58",
            "12845 MICROFIBER TOWELS 3PK  8.98",
            "40283 FRESH SCENT CLEANER  12.96",
            "330429 JOHNI JUMBO WAX RNG KIT  5.98",
            "803925 CLOROX CLEANUP SPRAY  14.16",
            "112044 TOILET BOLT SET  4.78",
            "425370 PUTTY KNIFE FLEX 3IN  10.16",
            "SUBTOTAL:  61.62",
            "TOTAL TAX:  3.39",
            "TOTAL:  65.01"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("Lowe's", parsed.vendor)
        assertEquals(61.62, parsed.subtotal, 0.01)
        assertEquals(3.39, parsed.salesTax, 0.01)
        assertEquals(65.01, parsed.total, 0.01)

        assertEquals("Should parse exactly 7 items", 7, parsed.items.size)

        val itemPrices = parsed.items.map { it.lineTotal }
        val expectedPrices = listOf(4.58, 8.98, 12.96, 5.98, 14.16, 4.78, 10.16)
        assertEquals(expectedPrices, itemPrices)

        assertTrue("Tax figure 3.39 must not be an item", parsed.items.none { kotlin.math.abs(it.lineTotal - 3.39) < 0.01 })
        assertTrue("Unresolved lines should be empty when fully reconciled", parsed.unresolved.isEmpty())
    }

    @Test
    fun testLowesReceiptWithMultiQuantitySublines() {
        val ocrLines = listOf(
            "LOJE'S HOME CENTERS",
            "1000 GALLERY BOULEVARD",
            "330429 JOHNI JUMBO WAX RNG KIT  14.16",
            "2 @ 7.08",
            "SUBTOTAL:  14.16",
            "TAX:  0.78",
            "TOTAL:  14.94"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("Lowe's", parsed.vendor)
        assertEquals(14.16, parsed.subtotal, 0.01)
        assertEquals(1, parsed.items.size)

        val item = parsed.items.first()
        assertEquals(2.0, item.qty, 0.01)
        assertEquals(7.08, item.unitPrice, 0.01)
        assertEquals(14.16, item.lineTotal, 0.01)
        assertTrue(parsed.unresolved.isEmpty())
    }

    @Test
    fun testRealHomeDepotMultiquantityReceipt() {
        val ocrLines = listOf(
            "THE HOME DEPOT",
            "550 ALFRED STREET",
            "BIDDEFORD, ME 04005 (207)284-1115",
            "2405 00061 94369 09/02/26 04:24 PM",
            "SALE CASHIER MONTE",
            "762935301231 PVC BOARD <A>",
            "1X3-8FT VERANDA PVC TRIM BOARD",
            "2014.98  29.96",
            "042928183149 40 NAIL <A>  12.91",
            "1-1/2\" PLASTIC ROUND CAP NAIL 1LB",
            "042928189047 6D NAIL <A>  5.58",
            "2\" EG ROOFING NAIL '1 LB",
            "J73590408433 PRO START <A>  54.97",
            "GAF PROSTART STARTER STRIP SHINGLES",
            "OU00-777-990 TLNS PEWTR <A>",
            "GAS TIMeERLINE NS PEWTER GRAY (SG)",
            "3045.97  137.91",
            "1006-314-57 SAR PEWTER <A>  59.97",
            "GAF SEAL-A-RIDGE PEWIER GRAY",
            "686046526560 12IN SNIP <A>  32.96",
            "12* COMBI::!ATION SNIPS W/AL:HAN SLE",
            "686046539409 SIOING TOOL <A>  6.98",
            "SIDING REMOVAL TOOL",
            "081725208919 208R 10.1 OZ <A>  7.97",
            "1ENRY 208R WET PATCH 10,i OZ",
            "049821552176 F8 WH AL PR <A>",
            "F8 OPN HEMMD PREM ALUM DRI EDGE WH",
            "3@15.48  46.44",
            "070673836848 PLANK 1X4-12 <4-  29.98",
            "3/4 X3-1/2X12 PVC TRMPLNK WHITE",
            "773204004982 49 CRWN PRMD <Á",
            "9/16 X3-5/8 PFJ LWM49 CRON",
            "1602.58  41.28",
            "719968000006 1/2 R-MATTE <A-  21.82",
            "1/2\"X4'X8' R-3.2 ISO R-M ITE PLUS-3",
            "SUBTOTAL: 488.75",
            "SALES TAX  26.88",
            "TOTAL  $515.63"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("The Home Depot", parsed.vendor)
        assertEquals(488.75, parsed.subtotal, 0.01)
        assertEquals(26.88, parsed.salesTax, 0.01)
        assertEquals(515.63, parsed.total, 0.01)

        assertEquals("Should parse all 13 items", 13, parsed.items.size)

        // Check multi-quantity items
        val item1 = parsed.items.first { it.description.contains("VERANDA") }
        assertEquals(2.0, item1.qty, 0.01)
        assertEquals(14.98, item1.unitPrice, 0.01)
        assertEquals(29.96, item1.lineTotal, 0.01)

        val item5 = parsed.items.first { it.description.contains("TIMeERLINE") || it.description.contains("PEWTER") }
        assertEquals(3.0, item5.qty, 0.01)
        assertEquals(45.97, item5.unitPrice, 0.01)
        assertEquals(137.91, item5.lineTotal, 0.01)

        val item10 = parsed.items.first { it.description.contains("EDGE") || it.description.contains("HEMMD") }
        assertEquals(3.0, item10.qty, 0.01)
        assertEquals(15.48, item10.unitPrice, 0.01)
        assertEquals(46.44, item10.lineTotal, 0.01)

        val item12 = parsed.items.first { it.description.contains("LWM49") || it.description.contains("CRON") }
        assertEquals(16.0, item12.qty, 0.01)
        assertEquals(2.58, item12.unitPrice, 0.01)
        assertEquals(41.28, item12.lineTotal, 0.01)

        assertTrue("Unresolved lines should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testUserExactHomeDepotReceiptWithGarbledPricesAndNoUnparsedLines() {
        val ocrLines = listOf(
            "HOM  How doers",
            "get more done.",
            "530 ALFRED STREET",
            "B1GUEFORU, ME 04005 (207)284-1115",
            "2405 00061 94369  09/02/26 04:24 PM",
            "SALE CASHIÉR MONTĚ",
            "762935301231 PVC BOARD <A>",
            "1X3-8F T VERANDA PVC 1RIM 8OARD  29.96",
            "2014.98  042923183149 4n NAIL <A>  12.91",
            "1-1/2 PLAṢTIIC ROUND CAP NAIL 1LB  5.58",
            "0429281E9047 6D NAIL <Á>",
            "2\" EG ROOFING NAIL '1 LB  54.97",
            "073590408433 PRO START <A",
            "GAF PROSTART STARTER STRIP SHINGLLES",
            "OU00-777-90 TLNS PEWTR <A>",
            "GAT TIMEERLINE NS PEWIER GRAY (SG)",
            "137.91",
            "3@45 47  1006-314-557 SAK PEWTER <A>",
            "59.97",
            "686046526560 12IN SNIP  GAF SEAL-A-RIDGE",
            "PEWIER GRAV  A  32. o",
            "COMBTHATION SNIPS W/ALUHA  6.98  E",
            "686046539409 SIDING TOOL <A>",
            "SIDING REMOVAL TOOL  081725208919 208R",
            "10.1 OZ <A>  7.97",
            "HENRY  208R WET PATCH 10.i OZ",
            "049821552176 F8 WH AL PR <A",
            "Ho OPN HEMMD PREM ALUM DRIP EDGE WH",
            "3@15.48  46.44",
            "070673836848 PLANK 1X4-12 <4  29.98",
            "7732040212 PVC TRMPLNK WHITE  49 CRWN",
            "PRMD <A",
            "9/16 X3-5/8 PFJ LWM49 CRO%I",
            "1692.58  41.28",
            "719968000006 1/2  R-MATTE <A-  21.82",
            "1/2\"X4'X8' R-3.2 ISO R-M TE PLUS-3",
            "SUBTOTAL: 488.75",
            "SALES TAX  26.88",
            "TOTAL  $515.63",
            "XXXXXXXXXXXX9753 HOME DEPO)",
            "USD$ 515.63",
            "AUTH CODE 002038/1613096  TA",
            "AUTH MODE - ISSUER",
            "RETURN POLICY DEFINITTONS"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("The Home Depot", parsed.vendor)
        assertEquals(488.75, parsed.subtotal, 0.01)
        assertEquals(26.88, parsed.salesTax, 0.01)
        assertEquals(515.63, parsed.total, 0.01)

        assertTrue("Footer payment line must NOT be an item", parsed.items.none { it.description.contains("HOME DEPO") || it.description.contains("9753") || kotlin.math.abs(it.lineTotal - 515.63) < 0.01 })
        assertTrue("Subtotal line 488.75 must NOT be an item", parsed.items.none { kotlin.math.abs(it.lineTotal - 488.75) < 0.01 })

        // Ensure Seal-A-Ridge $32.00 was parsed despite '32. o' OCR
        assertTrue("Should contain Seal-A-Ridge or 32.00", parsed.items.any { kotlin.math.abs(it.lineTotal - 32.00) < 0.01 })

        // Ensure 100% reconciled and NO unparsed lines for already parsed items!
        assertTrue("Unresolved lines should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testAdvanceAutoPartsDiscountReceipt() {
        val ocrLines = listOf(
            "ADVANCE YOUR AUTO",
            "www.AdvanceAutoParts.com",
            "Store 5961",
            "(207) 774-1944",
            "1364 CONGRESS STREET",
            "PORTLAND, ME 04102",
            "10/28/2026 11:32AM Reg: 02",
            "TM: Scott W.",
            "Online Order Store Pick-up Receipt",
            "Order t# 534974577 Order Date: 10/28/2026",
            "Item Qty Price Total",
            "Front Brake Pads: Semi-metallic, Long",
            "20410",
            "030",
            "MKD1328  $62.99  $62.99",
            "Item $ Discount  $-8.99",
            "LIMITED LIFETIME REPLACEMENT",
            "Sub Total  $54.00",
            "Tax  $2.97",
            "Total  $56.97"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals(54.00, parsed.subtotal, 0.01)
        assertEquals(2.97, parsed.salesTax, 0.01)
        assertEquals(56.97, parsed.total, 0.01)

        assertEquals("Should have exactly 1 net item", 1, parsed.items.size)

        val item = parsed.items.first()
        assertEquals(54.00, item.lineTotal, 0.01)
        assertEquals(8.99, parsed.discounts, 0.01)

        assertTrue("Unresolved lines should be empty when fully reconciled", parsed.unresolved.isEmpty())
    }

    @Test
    fun testUserExactLowesUndersillReceipt() {
        val ocrLines = listOf(
            "LOWE'S HOME CENTERS, LLC",
            "64 MANCHESTER DRIVE",
            "WINDHAM, ME 04062 (207) 893-4016",
            "- SALE -",
            "SALES#: S2629EIE 5383473 TRANS#: 798696872 10-30-26",
            "6285 GRAY UNDERSILL VINYL SIDI  20.96",
            "2 @ 10.48",
            "SUBTOTAL:  20.96",
            "INVOICE 50830 TOTAL:  22.11",
            "TOTAL TAX:  1.15",
            "TOTAL:  22.11",
            "M/C:  22.11"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("Lowe's", parsed.vendor)
        assertEquals(20.96, parsed.subtotal, 0.01)
        assertEquals(1.15, parsed.salesTax, 0.01)
        assertEquals(22.11, parsed.total, 0.01)

        assertEquals("Should parse exactly 1 item", 1, parsed.items.size)
        val item = parsed.items[0]
        assertEquals(2.0, item.qty, 0.001)
        assertEquals(10.48, item.unitPrice, 0.001)
        assertEquals(20.96, item.lineTotal, 0.001)
        assertTrue(item.description.contains("GRAY UNDERSILL VINYL SIDI", ignoreCase = true))
        assertTrue("Unresolved lines should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testUserExactAdvanceAutoPartsReceipt() {
        val ocrLines = listOf(
            "Advance Auto Parts",
            "www.AdvanceAutoParts.com",
            "Store # 6435",
            "(207) 892-5890",
            "715 Roosevelt Trail",
            "Windham, ME 04062",
            "10/30/2026 12:48PM Reg: 02",
            "TM Michelle S",
            "Online Order Store Pick-up Receipt",
            "Order # 534974577 Order Date: 10/28/2026",
            "Item Qty Price Total",
            "Extended Performance 5W-30 Full Synthe 10618",
            "119",
            "14977 1 $49.99 $49.99",
            "Item $ Discount $-0.59",
            "30 DAY REPLACEMENT IF DEFECTIV",
            "Full Synthetic High Mileage with MaxLi 11153",
            "429",
            "849644 2 $12.99 $25.98",
            "Item $ Discount $-0.32",
            "30 DAY REPLACEMENT IF DEFECTIV",
            "MaxLife 5W-20 Synthetic Blend Motor Oi 11707",
            "034",
            "881162 1 $36.99 $36.99",
            "Item $ Discount $-8.21",
            "30 DAY REPLACEMENT IF DEFECTIV",
            "High Mileage 5W-20 Full Synthetic Moto 11761",
            "710",
            "881171 1 $42.99 $42.99",
            "Item $ Discount $-8.52",
            "30 DAY REPLACEMENT IF DEFECTIV",
            "DOT 3 Brake Fluid: MAX Synthetic, High 12494",
            "757",
            "AS410 1 $11.99 $11.99",
            "Item $ Discount $-0.14",
            "30 DAY REPLACEMENT IF DEFECTIV",
            "Brake Pads: Semi-Metallic, Reliable an 20410",
            "031",
            "MKD1329 1 $49.99 $49.99",
            "Item $ Discount $-7.13",
            "LIMITED LIFETIME REPLACEMENT",
            "Coated Brake Rotor: High Carbon Conten 50153",
            "777",
            "YH286282HC 2 $136.99 $273.98",
            "Item $ Discount $-62.62",
            "3 YR REPLACEMENT IF DEFECTIVE",
            "Sub Total $404.38",
            "Tax $22.25",
            "Total $426.63"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("Advance Auto Parts", parsed.vendor)
        assertEquals(404.38, parsed.subtotal, 0.01)
        assertEquals(22.25, parsed.salesTax, 0.01)
        assertEquals(426.63, parsed.total, 0.01)
        assertEquals(87.53, parsed.discounts, 0.01)

        assertEquals("Should parse all 7 items", 7, parsed.items.size)

        // Item 0: Extended Performance 5W-30 Full Synthe
        val item0 = parsed.items[0]
        assertTrue(item0.description.contains("Extended Performance 5W-30 Full Synthe", ignoreCase = true))
        assertEquals(1.0, item0.qty, 0.01)
        assertEquals(49.40, item0.lineTotal, 0.01)
        assertEquals(0.59, item0.discount, 0.01)
        assertEquals(49.99, item0.originalUnitPrice ?: 0.0, 0.01)

        // Item 1: Full Synthetic High Mileage with MaxLi (qty 2)
        val item1 = parsed.items[1]
        assertTrue(item1.description.contains("Full Synthetic High Mileage with MaxLi", ignoreCase = true))
        assertEquals(2.0, item1.qty, 0.01)
        assertEquals(25.66, item1.lineTotal, 0.01)
        assertEquals(0.32, item1.discount, 0.01)
        assertEquals(12.99, item1.originalUnitPrice ?: 0.0, 0.01)

        // Item 6: Coated Brake Rotor (qty 2)
        val item6 = parsed.items[6]
        assertTrue(item6.description.contains("Coated Brake Rotor", ignoreCase = true))
        assertEquals(2.0, item6.qty, 0.01)
        assertEquals(211.36, item6.lineTotal, 0.01)
        assertEquals(62.62, item6.discount, 0.01)
        assertEquals(136.99, item6.originalUnitPrice ?: 0.0, 0.01)

        // Net sum of items equals subtotal
        val netSum = parsed.items.sumOf { it.lineTotal }
        assertEquals(404.38, netSum, 0.01)
        assertTrue("Unresolved lines should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testUserExactCarquestReceiptWithCoreChargeReconciliation() {
        val ocrLines = listOf(
            "CARQUEST AUTO PARTS",
            "CORNISH AUTO PARTS",
            "200 MAPLE ST - SUITE #4",
            "CORNISH, ME 04020",
            "STORE: 13625 10/30/2026",
            "CASHIER: JOHNS 12:06 PM",
            "Amanda Tucker REF# 135791",
            "1 WVR GNAD1421 59.39 7",
            "BRAKE PADS-PREM GOLD",
            "1 SLB H11BUBP2 53.15 Y",
            "H11 SU 2PK BULB",
            "1 CFI 84502 7.78 Y",
            "OIL FILTER LD 1 EA C",
            "1 CFI 85372 8.01 Y",
            "ENGINE OIL FILTER",
            "1 CLP 18-B5270 84.87 Y",
            "FRICTION RDY CALIPER",
            "CORE CHARGE 40.00 Y",
            "1 CLP 18-B5271 84.87 Y",
            "FRICTION RDY CALIPER",
            "CORE CHARGE 40.00 Y",
            "1 AGS BK-1A 1.71 Y",
            "BRAKE LUBRICANT",
            "1 WIL W4057 5.99 Y",
            "EASY-FILL FUNNEL 1QT",
            "1 MOB 14976 14.81 Y",
            "OIL 5W30-EP",
            "SUBTOTAL 320.58",
            "CORE 80.00",
            "TAX 22.02",
            "TOTAL 422.60"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals("Carquest", parsed.vendor)
        assertEquals(320.58, parsed.subtotal, 0.01)
        assertEquals(80.00, parsed.otherFees, 0.01)
        assertEquals(22.02, parsed.salesTax, 0.01)
        assertEquals(422.60, parsed.total, 0.01)

        println("CARQUEST ITEMS: " + parsed.items.map { "${it.description} / qty=${it.qty} / unit=${it.unitPrice} / tot=${it.lineTotal}" })
        println("CARQUEST UNRESOLVED: " + parsed.unresolved)
        assertEquals("Should parse all 11 items including the 2 line-item core charges", 11, parsed.items.size)

        // Verify the first item is Brake pads 59.39 and cleaned of leading cryptic codes
        val item0 = parsed.items[0]
        assertEquals(59.39, item0.lineTotal, 0.01)
        assertTrue("Description should have Brake Pads: ${item0.description}", item0.description.contains("Brake Pads", ignoreCase = true))

        val itemSum = parsed.items.sumOf { it.lineTotal }
        assertEquals(400.58, itemSum, 0.01)

        assertTrue("Unresolved lines should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testUnaccountedFeeBelowSubtotalIsAddedAsLineItem() {
        val ocrLines = listOf(
            "TOOL RENTAL DEPOT",
            "123 MAIN ST",
            "HAMMER DRILL RENTAL 45.00",
            "SUBTOTAL 45.00",
            "ENVIRONMENTAL FEE 4.50",
            "TAX 2.50",
            "TOTAL 52.00"
        )

        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )

        val parsed = ReceiptParser.parse(ocrResult)

        assertEquals(45.00, parsed.subtotal, 0.01)
        assertEquals(4.50, parsed.otherFees, 0.01)
        assertEquals(2.50, parsed.salesTax, 0.01)
        assertEquals(52.00, parsed.total, 0.01)

        // Environmental fee was NOT in line items, so it should be added as a fee line item
        assertEquals(2, parsed.items.size)
        assertTrue(parsed.items.any { it.description.contains("Environmental Fee", ignoreCase = true) && kotlin.math.abs(it.lineTotal - 4.50) < 0.01 })
        assertEquals(49.50, parsed.items.sumOf { it.lineTotal }, 0.01)
    }

    @Test
    fun testUserExactCarquestReceiptSecondScanWithBarePriceAndOcrVariations() {
        val ocrLines = listOf(
            "AUTO PARTS",
            "CORNISH AUTO PART8",
            "200 MAPLE S9\" SUITH #4",
            "CORNISH, MR: 04020",
            "STORE 1 B625",
            "CASHIRRI JOHNA   10/30 /2026",
            "12 106 PM",
            "Amanda Tudker  74997",
            "(508)e63-6440",
            "Po Box 208",
            "Hiram, ME 04041",
            "REE...13579 1",
            "Fait/ept",
            "1 WVR GNAD1421   59.39Y",
            "BRAKE PADS-PREM GOLD",
            "1 SI.B H11sUBP2   53.15 Y",
            "H11 SU 2PK ULB",
            "1 CEI 84502   7.76 Y",
            "OIL FILTER LD 1 EA C",
            "1 CEI 05372   8.01 Y",
            "ENGINE OIL FILTER",
            "1 CLP 18-B5270   84.87 Y",
            "FRICTION RIbY CALIPER",
            "CORE CHARGE   40.00 Y",
            "1 CLP 18-95271   84.87 Y",
            "FRICTION RDY CALIPER",
            "CORE CHARGE   40.00 Y",
            "1 AGS BK-1A   1.71 Y",
            "BRAKE LUBRIGANT",
            "1 WIL W4057   5.99 Y",
            "EASY-FILL FUNNEL l0T",
            "14.81 Y",
            "1 MOB 14976",
            "OIL 5W30-EP",
            "SUHTOAL.   320.58",
            "CORE   80.00",
            "TAK   22.02",
            "TOTAL   422.60"
        )
        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )
        val parsed = ReceiptParser.parse(ocrResult)
        assertEquals(320.58, parsed.subtotal, 0.01)
        assertEquals(22.02, parsed.salesTax, 0.01)
        assertEquals(80.00, parsed.otherFees, 0.01)
        assertEquals(422.60, parsed.total, 0.01)
        assertEquals("Should parse all 11 items", 11, parsed.items.size)

        // Item 0: Brake Pads (59.39)
        val item0 = parsed.items[0]
        assertEquals(59.39, item0.lineTotal, 0.01)
        assertTrue("Item 0 description: ${item0.description}", item0.description.contains("BRAKE PADS-PREM GOLD", ignoreCase = true))

        // Item 10: Oil (14.81)
        val item10 = parsed.items[10]
        assertEquals(14.81, item10.lineTotal, 0.01)
        assertTrue("Item 10 description: ${item10.description}", item10.description.contains("OIL 5W30-EP", ignoreCase = true))

        assertTrue("Unresolved should be empty", parsed.unresolved.isEmpty())
    }

    @Test
    fun testAdvanceAutoPartsWithTotelMisspellingDoesNotAddTotalAsLineItem() {
        val ocrLines = listOf(
            "Advance Auto Parts",
            "Item Qty Price Total",
            "Extended Performance 5W-30 Full Synthe 10618",
            "119",
            "14977 1 $49.99 $49.99",
            "Item $ Discount $-0.59",
            "Sub Total $49.40",
            "Tax $2.72",
            "Totel $52.12"
        )
        val ocrResult = OcrResult(
            rawText = ocrLines.joinToString("\n"),
            lines = ocrLines,
            blocks = listOf(ocrLines)
        )
        val parsed = ReceiptParser.parse(ocrResult)
        assertEquals(49.40, parsed.subtotal, 0.01)
        assertEquals(2.72, parsed.salesTax, 0.01)
        assertEquals(52.12, parsed.total, 0.01)
        assertEquals(1, parsed.items.size)
        assertTrue("Total must not be added as an item", parsed.items.none { it.description.contains("totel", ignoreCase = true) || it.description.contains("total", ignoreCase = true) })
    }
}
