package com.dmgallery.campfire

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Procedural top-down RPG sprite renderer for tiles, doors/stairs/windows, and furniture/set pieces.
 * Draws recognizable 16-bit style details inside each object's exact real-size [FurnitureNormalizedBounds].
 */
object FurnitureSpriteRenderer {

    /**
     * Draws rich top-down terrain and architectural exit details on top of the cell background.
     * Returns true if custom artwork was drawn (so the caller can skip drawing a bare ASCII glyph).
     */
    fun DrawScope.drawDetailedTile(
        tile: TileType,
        exit: MapExit?,
        left: Float,
        top: Float,
        cellPx: Float,
        paletteWall: Color,
        highlightExit: Boolean
    ): Boolean {
        val pad = cellPx * 0.08f
        val innerW = cellPx - pad * 2f
        val innerH = cellPx - pad * 2f

        // 1. Architectural Exits (Doors, Stairs, Windows)
        if (exit != null) {
            when (exit.kind) {
                MapExitKind.DOOR, MapExitKind.DOOR_OPEN -> {
                    val jambW = cellPx * 0.14f
                    val frameColor = if (highlightExit) Color(0xFF4DD0E1) else Color(0xFF78909C)
                    // Stone jamb posts on left & right
                    drawRect(frameColor, Offset(left + pad, top + cellPx * 0.34f), Size(jambW, cellPx * 0.32f))
                    drawRect(frameColor, Offset(left + cellPx - pad - jambW, top + cellPx * 0.34f), Size(jambW, cellPx * 0.32f))
                    if (exit.kind == MapExitKind.DOOR_OPEN) {
                        // Swung-open wooden door leaf + bright threshold
                        drawLine(
                            color = Color(0xFF8D5B34),
                            start = Offset(left + pad + jambW, top + cellPx * 0.5f),
                            end = Offset(left + cellPx * 0.68f, top + cellPx * 0.18f),
                            strokeWidth = (cellPx * 0.12f).coerceAtLeast(3f)
                        )
                        drawCircle(
                            color = Color(0xFFFFD54F),
                            radius = (cellPx * 0.06f).coerceAtLeast(2f),
                            center = Offset(left + cellPx * 0.62f, top + cellPx * 0.24f)
                        )
                    } else {
                        // Closed paneled oak door + brass doorknob
                        val doorTop = top + cellPx * 0.38f
                        val doorH = cellPx * 0.24f
                        val doorLeft = left + pad + jambW * 0.8f
                        val doorW = cellPx - (pad + jambW * 0.8f) * 2f
                        drawRoundRect(
                            color = Color(0xFF7A4B2A),
                            topLeft = Offset(doorLeft, doorTop),
                            size = Size(doorW, doorH),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                        drawRoundRect(
                            color = Color(0xFFBC8A5F),
                            topLeft = Offset(doorLeft, doorTop),
                            size = Size(doorW, doorH),
                            cornerRadius = CornerRadius(2f, 2f),
                            style = Stroke(width = 1.2f)
                        )
                        drawCircle(
                            color = Color(0xFFFFD54F),
                            radius = (cellPx * 0.065f).coerceAtLeast(2f),
                            center = Offset(doorLeft + doorW * 0.78f, top + cellPx * 0.5f)
                        )
                    }
                    return true
                }

                MapExitKind.STAIRS_UP, MapExitKind.STAIRS_DOWN -> {
                    val steps = 4
                    val stepH = innerH / steps
                    val isUp = exit.kind == MapExitKind.STAIRS_UP
                    for (i in 0 until steps) {
                        val shade = if (isUp) 0.55f + i * 0.12f else 0.95f - i * 0.13f
                        val stepColor = Color(
                            red = (0.58f * shade).coerceIn(0f, 1f),
                            green = (0.48f * shade).coerceIn(0f, 1f),
                            blue = (0.34f * shade).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                        val sy = top + pad + i * stepH
                        drawRect(stepColor, Offset(left + pad, sy), Size(innerW, stepH - 1f))
                        drawLine(
                            color = Color(0xFF261C14),
                            start = Offset(left + pad, sy + stepH - 1f),
                            end = Offset(left + pad + innerW, sy + stepH - 1f),
                            strokeWidth = 1f
                        )
                    }
                    // Crisp directional chevron (up or down)
                    val cx = left + cellPx * 0.5f
                    val cy = top + cellPx * 0.5f
                    val r = cellPx * 0.16f
                    val arrow = Path().apply {
                        if (isUp) {
                            moveTo(cx - r, cy + r * 0.4f)
                            lineTo(cx, cy - r * 0.6f)
                            lineTo(cx + r, cy + r * 0.4f)
                        } else {
                            moveTo(cx - r, cy - r * 0.4f)
                            lineTo(cx, cy + r * 0.6f)
                            lineTo(cx + r, cy - r * 0.4f)
                        }
                    }
                    drawPath(arrow, color = Color(0xFFFFE082), style = Stroke(width = 2.2f))
                    return true
                }

                MapExitKind.WINDOW -> {
                    val winLeft = left + pad * 1.4f
                    val winTop = top + cellPx * 0.30f
                    val winW = cellPx - pad * 2.8f
                    val winH = cellPx * 0.40f
                    drawRoundRect(Color(0xFF4FC3F7).copy(alpha = 0.55f), Offset(winLeft, winTop), Size(winW, winH), CornerRadius(2f, 2f))
                    drawRoundRect(Color(0xFFB3E5FC), Offset(winLeft, winTop), Size(winW, winH), CornerRadius(2f, 2f), style = Stroke(1.5f))
                    drawLine(Color(0xFFE1F5FE), Offset(winLeft + winW * 0.5f, winTop), Offset(winLeft + winW * 0.5f, winTop + winH), 1.2f)
                    drawLine(Color(0xFFE1F5FE), Offset(winLeft, winTop + winH * 0.5f), Offset(winLeft + winW, winTop + winH * 0.5f), 1.2f)
                    return true
                }
            }
        }

        // 2. Detailed Terrain Tiles
        return when (tile) {
            TileType.WALL -> {
                val brickDark = Color(0xFF192029)
                val brickTop = Color(0xFF3A4656)
                drawRect(paletteWall, Offset(left + 1f, top + 1f), Size(cellPx - 2f, cellPx - 2f))
                // Top stone bevel highlight
                drawLine(brickTop, Offset(left + 2f, top + 2f), Offset(left + cellPx - 2f, top + 2f), 1.4f)
                // Mortar brick courses
                val midY = top + cellPx * 0.5f
                drawLine(brickDark, Offset(left + 1f, midY), Offset(left + cellPx - 1f, midY), 1.2f)
                drawLine(brickDark, Offset(left + cellPx * 0.35f, top + 1f), Offset(left + cellPx * 0.35f, midY), 1.2f)
                drawLine(brickDark, Offset(left + cellPx * 0.72f, midY), Offset(left + cellPx * 0.72f, top + cellPx - 1f), 1.2f)
                true
            }

            TileType.TREE -> {
                val cx = left + cellPx * 0.5f
                val cy = top + cellPx * 0.5f
                drawCircle(Color(0xFF0E1D13), cellPx * 0.38f, Offset(cx + 1.5f, cy + 2f))
                drawCircle(Color(0xFF234D2E), cellPx * 0.35f, Offset(cx, cy))
                drawCircle(Color(0xFF387A45), cellPx * 0.24f, Offset(cx - cellPx * 0.08f, cy - cellPx * 0.08f))
                drawCircle(Color(0xFF4FA35D), cellPx * 0.13f, Offset(cx - cellPx * 0.10f, cy - cellPx * 0.12f))
                true
            }

            TileType.WATER -> {
                val y1 = top + cellPx * 0.34f
                val y2 = top + cellPx * 0.66f
                drawLine(Color(0xFF4FC3F7).copy(alpha = 0.65f), Offset(left + cellPx * 0.16f, y1), Offset(left + cellPx * 0.58f, y1), 1.6f)
                drawLine(Color(0xFF81D4FA).copy(alpha = 0.55f), Offset(left + cellPx * 0.40f, y2), Offset(left + cellPx * 0.84f, y2), 1.6f)
                true
            }

            TileType.FENCE -> {
                val postW = cellPx * 0.16f
                drawRect(Color(0xFF8D6E63), Offset(left + pad, top + cellPx * 0.30f), Size(innerW, cellPx * 0.12f))
                drawRect(Color(0xFF795548), Offset(left + pad, top + cellPx * 0.58f), Size(innerW, cellPx * 0.12f))
                drawRect(Color(0xFFBCAAA4), Offset(left + pad, top + cellPx * 0.20f), Size(postW, cellPx * 0.60f))
                drawRect(Color(0xFFBCAAA4), Offset(left + cellPx - pad - postW, top + cellPx * 0.20f), Size(postW, cellPx * 0.60f))
                true
            }

            TileType.CLIFF -> {
                val p = Path().apply {
                    moveTo(left + pad, top + cellPx * 0.72f)
                    lineTo(left + cellPx * 0.34f, top + cellPx * 0.26f)
                    lineTo(left + cellPx * 0.58f, top + cellPx * 0.54f)
                    lineTo(left + cellPx * 0.78f, top + cellPx * 0.30f)
                    lineTo(left + cellPx - pad, top + cellPx * 0.72f)
                }
                drawPath(p, color = Color(0xFFA1887F), style = Stroke(width = 1.8f))
                true
            }

            TileType.COVER -> {
                val r = cellPx * 0.22f
                drawRoundRect(
                    color = Color(0xFF6D5D43),
                    topLeft = Offset(left + cellPx * 0.5f - r, top + cellPx * 0.5f - r * 0.7f),
                    size = Size(r * 2f, r * 1.4f),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawRoundRect(
                    color = Color(0xFFBBA37B),
                    topLeft = Offset(left + cellPx * 0.5f - r, top + cellPx * 0.5f - r * 0.7f),
                    size = Size(r * 2f, r * 1.4f),
                    cornerRadius = CornerRadius(4f, 4f),
                    style = Stroke(1.2f)
                )
                true
            }

            TileType.DIFFICULT -> {
                val dot = Color(0xFF9575CD).copy(alpha = 0.65f)
                drawCircle(dot, cellPx * 0.06f, Offset(left + cellPx * 0.32f, top + cellPx * 0.36f))
                drawCircle(dot, cellPx * 0.05f, Offset(left + cellPx * 0.66f, top + cellPx * 0.44f))
                drawCircle(dot, cellPx * 0.055f, Offset(left + cellPx * 0.46f, top + cellPx * 0.68f))
                true
            }

            TileType.FLOOR -> false
        }
    }

    /**
     * Renders detailed top-down furniture & set-piece artwork inside [fLeft, fTop, fW, fH].
     */
    fun DrawScope.drawDetailedFurniture(
        obj: FurnitureObject,
        fLeft: Float,
        fTop: Float,
        fW: Float,
        fH: Float,
        isPlayerElevatedHere: Boolean
    ) {
        val cat = obj.catalogId.trim().lowercase()
        val nameLower = obj.name.trim().lowercase()
        val minDim = min(fW, fH)

        // Soft drop shadow beneath every piece of furniture
        drawRoundRect(
            color = Color(0x55000000),
            topLeft = Offset(fLeft + 2f, fTop + 2.5f),
            size = Size(fW, fH),
            cornerRadius = CornerRadius(3f, 3f)
        )

        when {
            // Special POI set pieces matched by name first
            nameLower.contains("body") -> drawFallenBody(fLeft, fTop, fW, fH)
            nameLower.contains("wheel") && !nameLower.contains("paddle") -> drawShipWheel(fLeft, fTop, fW, fH)
            nameLower.contains("firebox") || nameLower.contains("furnace") || nameLower.contains("pilot light") || cat == "hearth" ->
                drawHearth(fLeft, fTop, fW, fH)
            nameLower.contains("music box") -> drawMusicBox(fLeft, fTop, fW, fH, obj.opened)
            nameLower.contains("safe") || nameLower.contains("strongbox") || nameLower.contains("deposit") ->
                drawIronSafe(fLeft, fTop, fW, fH, obj.opened)
            nameLower.contains("pylon") || cat == "pillar" ->
                drawPillar(fLeft, fTop, fW, fH, arcane = nameLower.contains("ward") || nameLower.contains("pylon"))
            nameLower.contains("drain") || nameLower.contains("grate") || nameLower.contains("culvert") ->
                drawIronGrate(fLeft, fTop, fW, fH)

            // Standard furniture catalog sprites
            cat == "table" -> drawTable(fLeft, fTop, fW, fH, nameLower)
            cat == "chair" -> drawChair(fLeft, fTop, fW, fH)
            cat == "desk" -> drawDesk(fLeft, fTop, fW, fH)
            cat == "chest" -> drawChest(fLeft, fTop, fW, fH, obj.opened, obj.locked)
            cat == "bed" -> drawBed(fLeft, fTop, fW, fH)
            cat == "bookshelf" -> drawBookshelf(fLeft, fTop, fW, fH)
            cat == "bar_counter" -> drawBarCounter(fLeft, fTop, fW, fH)
            cat == "barrel" -> drawBarrel(fLeft, fTop, fW, fH)
            cat == "wardrobe" -> drawWardrobe(fLeft, fTop, fW, fH)
            cat == "weapon_rack" -> drawWeaponRack(fLeft, fTop, fW, fH)
            cat == "altar" -> drawAltar(fLeft, fTop, fW, fH)
            cat == "market_stall" -> drawMarketStall(fLeft, fTop, fW, fH)
            else -> drawCrate(fLeft, fTop, fW, fH, obj.opened)
        }

        // Player elevation highlight ring
        if (isPlayerElevatedHere) {
            drawRoundRect(
                color = Color(0xFF81C784),
                topLeft = Offset(fLeft - 1f, fTop - 1f),
                size = Size(fW + 2f, fH + 2f),
                cornerRadius = CornerRadius(4f, 4f),
                style = Stroke(width = 2f)
            )
        }

        // Subtle interactable POI glint pip in top-right corner
        if (obj.interactable && minDim >= 10f) {
            val pipR = (minDim * 0.11f).coerceIn(2.2f, 4f)
            val pipColor = when {
                obj.opened -> Color(0xFF81C784)
                obj.locked -> Color(0xFFFF8A65)
                else -> Color(0xFFFFD54F)
            }
            drawCircle(
                color = Color(0xFF10151C),
                radius = pipR + 1.2f,
                center = Offset(fLeft + fW - pipR - 1.5f, fTop + pipR + 1.5f)
            )
            drawCircle(
                color = pipColor,
                radius = pipR,
                center = Offset(fLeft + fW - pipR - 1.5f, fTop + pipR + 1.5f)
            )
        }
    }

    private fun DrawScope.drawTable(x: Float, y: Float, w: Float, h: Float, nameLower: String) {
        val woodBase = Color(0xFF6B4423)
        val woodRim = Color(0xFFB07B4A)
        val woodGrain = Color(0xFF513218)
        drawRoundRect(woodBase, Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        // Wood plank seams
        if (w >= h) {
            drawLine(woodGrain, Offset(x + 2f, y + h * 0.34f), Offset(x + w - 2f, y + h * 0.34f), 1f)
            drawLine(woodGrain, Offset(x + 2f, y + h * 0.67f), Offset(x + w - 2f, y + h * 0.67f), 1f)
        } else {
            drawLine(woodGrain, Offset(x + w * 0.34f, y + 2f), Offset(x + w * 0.34f, y + h - 2f), 1f)
            drawLine(woodGrain, Offset(x + w * 0.67f, y + 2f), Offset(x + w * 0.67f, y + h - 2f), 1f)
        }
        // Special set-piece tabletop accents
        when {
            nameLower.contains("faro") || nameLower.contains("card") || nameLower.contains("gambl") -> {
                val pad = min(w, h) * 0.16f
                drawRoundRect(Color(0xFF1E5631), Offset(x + pad, y + pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(2f, 2f))
                // Tiny cards & gold chip dots
                drawRect(Color(0xFFF5F5F5), Offset(x + w * 0.34f, y + h * 0.36f), Size(w * 0.10f, h * 0.24f))
                drawRect(Color(0xFFF5F5F5), Offset(x + w * 0.50f, y + h * 0.40f), Size(w * 0.10f, h * 0.24f))
                drawCircle(Color(0xFFFFD54F), min(w, h) * 0.08f, Offset(x + w * 0.72f, y + h * 0.50f))
            }
            nameLower.contains("war") || nameLower.contains("map") -> {
                val pad = min(w, h) * 0.18f
                drawRect(Color(0xFFD7C29E), Offset(x + pad, y + pad), Size(w - pad * 2f, h - pad * 2f))
                drawCircle(Color(0xFFE53935), min(w, h) * 0.07f, Offset(x + w * 0.42f, y + h * 0.45f))
                drawCircle(Color(0xFF1E88E5), min(w, h) * 0.07f, Offset(x + w * 0.62f, y + h * 0.58f))
            }
            else -> {
                // Subtle pewter mug & plate detail
                val r = min(w, h) * 0.11f
                drawCircle(Color(0xFFB0BEC5), r, Offset(x + w * 0.28f, y + h * 0.48f))
                drawCircle(Color(0xFFD7CCC8), r * 0.85f, Offset(x + w * 0.72f, y + h * 0.52f))
            }
        }
        drawRoundRect(woodRim, Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.4f))
    }

    private fun DrawScope.drawChair(x: Float, y: Float, w: Float, h: Float) {
        val seat = Color(0xFF7B4E2D)
        val cushion = Color(0xFF9C6644)
        val back = Color(0xFF4E2F18)
        drawRoundRect(seat, Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f))
        // Cushioned seat center
        val pad = min(w, h) * 0.18f
        drawRoundRect(cushion, Offset(x + pad, y + pad * 1.3f), Size(w - pad * 2f, h - pad * 2.2f), CornerRadius(2f, 2f))
        // Distinct backrest bar along top edge
        drawRoundRect(back, Offset(x, y), Size(w, (h * 0.28f).coerceAtLeast(2.5f)), CornerRadius(1.5f, 1.5f))
        drawRoundRect(Color(0xFFC89B6C), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f), style = Stroke(1f))
    }

    private fun DrawScope.drawDesk(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF5D3A1A), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        // Leather writing blotter
        drawRect(Color(0xFF1E3A34), Offset(x + w * 0.22f, y + h * 0.20f), Size(w * 0.56f, h * 0.60f))
        // Parchment page
        drawRect(Color(0xFFECE2C6), Offset(x + w * 0.30f, y + h * 0.28f), Size(w * 0.34f, h * 0.42f))
        // Brass lamp/inkwell dot
        drawCircle(Color(0xFFFFD54F), (min(w, h) * 0.13f).coerceAtLeast(2f), Offset(x + w * 0.80f, y + h * 0.30f))
        drawRoundRect(Color(0xFFC08A52), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.3f))
    }

    private fun DrawScope.drawChest(x: Float, y: Float, w: Float, h: Float, opened: Boolean, locked: Boolean) {
        val wood = if (opened) Color(0xFF4A311B) else Color(0xFF7A4B24)
        val band = Color(0xFFC99B3B)
        drawRoundRect(wood, Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f))
        if (opened) {
            // Dark open interior recess + raised lid rim
            drawRect(Color(0xFF1A120B), Offset(x + w * 0.14f, y + h * 0.34f), Size(w * 0.72f, h * 0.52f))
            drawRect(Color(0xFF8C5A2B), Offset(x + w * 0.08f, y + h * 0.08f), Size(w * 0.84f, h * 0.24f))
        } else {
            // Twin brass reinforcement straps & center clasp
            drawRect(band, Offset(x + w * 0.20f, y), Size((w * 0.12f).coerceAtLeast(1.8f), h))
            drawRect(band, Offset(x + w * 0.68f, y), Size((w * 0.12f).coerceAtLeast(1.8f), h))
            val claspColor = if (locked) Color(0xFFFF7043) else Color(0xFFFFE082)
            drawRect(claspColor, Offset(x + w * 0.42f, y + h * 0.42f), Size(w * 0.16f, h * 0.24f))
        }
        drawRoundRect(band, Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f), style = Stroke(1.3f))
    }

    private fun DrawScope.drawIronSafe(x: Float, y: Float, w: Float, h: Float, opened: Boolean) {
        drawRoundRect(Color(0xFF37474F), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f))
        drawRoundRect(Color(0xFF90A4AE), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f), style = Stroke(1.5f))
        if (opened) {
            drawRect(Color(0xFF10171D), Offset(x + w * 0.18f, y + h * 0.22f), Size(w * 0.64f, h * 0.58f))
        } else {
            // Combination dial wheel
            val r = min(w, h) * 0.24f
            val c = Offset(x + w * 0.52f, y + h * 0.52f)
            drawCircle(Color(0xFFCFD8DC), r, c, style = Stroke(1.5f))
            drawCircle(Color(0xFFFFD54F), r * 0.35f, c)
        }
    }

    private fun DrawScope.drawBed(x: Float, y: Float, w: Float, h: Float) {
        val horizontal = w >= h
        drawRoundRect(Color(0xFF5D3A1A), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        val pad = min(w, h) * 0.10f
        if (horizontal) {
            // Mattress sheet + pillow on left + folded crimson/blue quilt on right
            drawRoundRect(Color(0xFFEFEBE9), Offset(x + pad, y + pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(2f, 2f))
            drawRoundRect(Color(0xFFFFFFFF), Offset(x + pad * 1.4f, y + h * 0.18f), Size(w * 0.22f, h * 0.64f), CornerRadius(3f, 3f))
            drawRoundRect(Color(0xFF8E354A), Offset(x + w * 0.38f, y + pad), Size(w * 0.62f - pad, h - pad * 2f), CornerRadius(2f, 2f))
            drawLine(Color(0xFFD7CCC8), Offset(x + w * 0.38f, y + pad), Offset(x + w * 0.38f, y + h - pad), 2f)
        } else {
            drawRoundRect(Color(0xFFEFEBE9), Offset(x + pad, y + pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(2f, 2f))
            drawRoundRect(Color(0xFFFFFFFF), Offset(x + w * 0.18f, y + pad * 1.4f), Size(w * 0.64f, h * 0.22f), CornerRadius(3f, 3f))
            drawRoundRect(Color(0xFF8E354A), Offset(x + pad, y + h * 0.38f), Size(w - pad * 2f, h * 0.62f - pad), CornerRadius(2f, 2f))
            drawLine(Color(0xFFD7CCC8), Offset(x + pad, y + h * 0.38f), Offset(x + w - pad, y + h * 0.38f), 2f)
        }
        drawRoundRect(Color(0xFFBC8A5F), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.3f))
    }

    private fun DrawScope.drawBookshelf(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF4E342E), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f))
        val spineColors = listOf(Color(0xFFC62828), Color(0xFF1565C0), Color(0xFF2E7D32), Color(0xFFD4A017), Color(0xFF6A1B9A), Color(0xFFD7CCC8))
        val count = 6
        if (w >= h) {
            val bw = (w - 6f) / count
            for (i in 0 until count) {
                drawRect(spineColors[i % spineColors.size], Offset(x + 3f + i * bw, y + h * 0.18f), Size((bw - 1f).coerceAtLeast(1.5f), h * 0.64f))
            }
        } else {
            val bh = (h - 6f) / count
            for (i in 0 until count) {
                drawRect(spineColors[i % spineColors.size], Offset(x + w * 0.18f, y + 3f + i * bh), Size(w * 0.64f, (bh - 1f).coerceAtLeast(1.5f)))
            }
        }
        drawRoundRect(Color(0xFFA1887F), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f), style = Stroke(1.3f))
    }

    private fun DrawScope.drawBarCounter(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF5D2E1E), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        // Brass trim rail
        if (w >= h) {
            drawLine(Color(0xFFD4A359), Offset(x + 3f, y + h * 0.82f), Offset(x + w - 3f, y + h * 0.82f), 1.6f)
            val r = (h * 0.14f).coerceAtLeast(2f)
            drawCircle(Color(0xFF4CAF50), r, Offset(x + w * 0.24f, y + h * 0.42f))
            drawCircle(Color(0xFFFFD54F), r, Offset(x + w * 0.50f, y + h * 0.40f))
            drawCircle(Color(0xFFCFD8DC), r, Offset(x + w * 0.76f, y + h * 0.44f))
        } else {
            drawLine(Color(0xFFD4A359), Offset(x + w * 0.82f, y + 3f), Offset(x + w * 0.82f, y + h - 3f), 1.6f)
            val r = (w * 0.14f).coerceAtLeast(2f)
            drawCircle(Color(0xFF4CAF50), r, Offset(x + w * 0.42f, y + h * 0.25f))
            drawCircle(Color(0xFFFFD54F), r, Offset(x + w * 0.42f, y + h * 0.55f))
            drawCircle(Color(0xFFCFD8DC), r, Offset(x + w * 0.42f, y + h * 0.80f))
        }
        drawRoundRect(Color(0xFFC08A52), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.4f))
    }

    private fun DrawScope.drawCrate(x: Float, y: Float, w: Float, h: Float, opened: Boolean) {
        val fill = if (opened) Color(0xFF4E3B25) else Color(0xFF7D5A36)
        val border = Color(0xFFC9A06B)
        drawRoundRect(fill, Offset(x, y), Size(w, h), CornerRadius(2f, 2f))
        val inset = min(w, h) * 0.16f
        drawRect(border.copy(alpha = 0.7f), Offset(x + inset, y + inset), Size(w - inset * 2f, h - inset * 2f), style = Stroke(1.1f))
        if (!opened) {
            drawLine(border, Offset(x + inset, y + h - inset), Offset(x + w - inset, y + inset), 1.6f)
        } else {
            drawRect(Color(0xFF1E170F), Offset(x + inset * 1.3f, y + inset * 1.3f), Size(w - inset * 2.6f, h - inset * 2.6f))
        }
        drawRoundRect(border, Offset(x, y), Size(w, h), CornerRadius(2f, 2f), style = Stroke(1.2f))
    }

    private fun DrawScope.drawBarrel(x: Float, y: Float, w: Float, h: Float) {
        val cx = x + w * 0.5f
        val cy = y + h * 0.5f
        val r = min(w, h) * 0.46f
        drawCircle(Color(0xFF6D4C2F), r, Offset(cx, cy))
        drawLine(Color(0xFF4E341E), Offset(cx - r * 0.7f, cy - r * 0.35f), Offset(cx + r * 0.7f, cy - r * 0.35f), 1f)
        drawLine(Color(0xFF4E341E), Offset(cx - r * 0.7f, cy + r * 0.35f), Offset(cx + r * 0.7f, cy + r * 0.35f), 1f)
        drawCircle(Color(0xFF90A4AE), r, Offset(cx, cy), style = Stroke(1.8f))
        drawCircle(Color(0xFF3E2723), (r * 0.22f).coerceAtLeast(1.8f), Offset(cx + r * 0.28f, cy - r * 0.12f))
    }

    private fun DrawScope.drawHearth(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF455A64), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        drawRoundRect(Color(0xFF1A1412), Offset(x + w * 0.16f, y + h * 0.20f), Size(w * 0.68f, h * 0.64f), CornerRadius(2f, 2f))
        val cx = x + w * 0.5f
        val cy = y + h * 0.54f
        val r = min(w, h) * 0.26f
        drawCircle(Color(0xFFE65100), r, Offset(cx, cy))
        drawCircle(Color(0xFFFF9800), r * 0.68f, Offset(cx - r * 0.15f, cy))
        drawCircle(Color(0xFFFFEB3B), r * 0.36f, Offset(cx + r * 0.08f, cy - r * 0.08f))
        drawRoundRect(Color(0xFF90A4AE), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.4f))
    }

    private fun DrawScope.drawWardrobe(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF4E342E), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f))
        drawLine(Color(0xFF2B1B17), Offset(x + w * 0.5f, y + 2f), Offset(x + w * 0.5f, y + h - 2f), 1.4f)
        drawCircle(Color(0xFFFFD54F), (min(w, h) * 0.09f).coerceAtLeast(1.6f), Offset(x + w * 0.42f, y + h * 0.52f))
        drawCircle(Color(0xFFFFD54F), (min(w, h) * 0.09f).coerceAtLeast(1.6f), Offset(x + w * 0.58f, y + h * 0.52f))
        drawRoundRect(Color(0xFFA1887F), Offset(x, y), Size(w, h), CornerRadius(2.5f, 2.5f), style = Stroke(1.3f))
    }

    private fun DrawScope.drawPillar(x: Float, y: Float, w: Float, h: Float, arcane: Boolean) {
        drawRoundRect(Color(0xFF37474F), Offset(x, y), Size(w, h), CornerRadius(2f, 2f))
        val cx = x + w * 0.5f
        val cy = y + h * 0.5f
        val r = min(w, h) * 0.42f
        drawCircle(if (arcane) Color(0xFF263238) else Color(0xFF78909C), r, Offset(cx, cy))
        drawCircle(if (arcane) Color(0xFF80DEEA) else Color(0xFFCFD8DC), r * 0.65f, Offset(cx, cy), style = Stroke(1.4f))
        if (arcane) {
            drawCircle(Color(0xFF4DD0E1), r * 0.30f, Offset(cx, cy))
        }
    }

    private fun DrawScope.drawWeaponRack(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF4E342E), Offset(x, y), Size(w, h), CornerRadius(2f, 2f))
        drawLine(Color(0xFFCFD8DC), Offset(x + w * 0.22f, y + h * 0.20f), Offset(x + w * 0.78f, y + h * 0.80f), 2f)
        drawLine(Color(0xFFCFD8DC), Offset(x + w * 0.78f, y + h * 0.20f), Offset(x + w * 0.22f, y + h * 0.80f), 2f)
        drawCircle(Color(0xFFFFD54F), (min(w, h) * 0.10f).coerceAtLeast(1.8f), Offset(x + w * 0.50f, y + h * 0.50f))
        drawRoundRect(Color(0xFFA1887F), Offset(x, y), Size(w, h), CornerRadius(2f, 2f), style = Stroke(1.2f))
    }

    private fun DrawScope.drawAltar(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF607D8B), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        drawRect(Color(0xFF8E243B), Offset(x + w * 0.26f, y + 1f), Size(w * 0.48f, h - 2f))
        drawCircle(Color(0xFFFFD54F), min(w, h) * 0.18f, Offset(x + w * 0.5f, y + h * 0.5f))
        drawRoundRect(Color(0xFFCFD8DC), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.4f))
    }

    private fun DrawScope.drawMarketStall(x: Float, y: Float, w: Float, h: Float) {
        val stripes = 5
        val sw = w / stripes
        for (i in 0 until stripes) {
            val c = if (i % 2 == 0) Color(0xFFB71C1C) else Color(0xFFECE2C6)
            drawRect(c, Offset(x + i * sw, y), Size(sw, h))
        }
        drawRoundRect(Color(0xFF5D4037), Offset(x, y), Size(w, h), CornerRadius(2f, 2f), style = Stroke(1.5f))
    }

    private fun DrawScope.drawShipWheel(x: Float, y: Float, w: Float, h: Float) {
        val cx = x + w * 0.5f
        val cy = y + h * 0.5f
        val r = min(w, h) * 0.42f
        drawCircle(Color(0xFF6D4C2F), r * 0.85f, Offset(cx, cy), style = Stroke(2.2f))
        for (i in 0 until 8) {
            val a = i * (Math.PI / 4.0)
            drawLine(
                Color(0xFFD4A359),
                Offset(cx, cy),
                Offset(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat()),
                1.5f
            )
        }
        drawCircle(Color(0xFFFFD54F), r * 0.22f, Offset(cx, cy))
    }

    private fun DrawScope.drawMusicBox(x: Float, y: Float, w: Float, h: Float, opened: Boolean) {
        drawRoundRect(Color(0xFF6A1B33), Offset(x, y), Size(w, h), CornerRadius(3f, 3f))
        drawRoundRect(Color(0xFFFFD54F), Offset(x, y), Size(w, h), CornerRadius(3f, 3f), style = Stroke(1.4f))
        val cx = x + w * 0.5f
        val cy = y + h * 0.5f
        val r = min(w, h) * 0.22f
        drawCircle(if (opened) Color(0xFFFFF176) else Color(0xFFCFD8DC), r, Offset(cx, cy))
    }

    private fun DrawScope.drawFallenBody(x: Float, y: Float, w: Float, h: Float) {
        val cx = x + w * 0.5f
        val cy = y + h * 0.5f
        drawRoundRect(Color(0xFF2B1C1E), Offset(x, y), Size(w, h), CornerRadius(4f, 4f))
        drawCircle(Color(0xFFD7CCC8), min(w, h) * 0.16f, Offset(cx - w * 0.18f, cy - h * 0.10f))
        drawLine(Color(0xFFB0BEC5), Offset(cx - w * 0.04f, cy - h * 0.04f), Offset(cx + w * 0.24f, cy + h * 0.14f), 2.5f)
        drawRoundRect(Color(0xFFEF9A9A), Offset(x, y), Size(w, h), CornerRadius(4f, 4f), style = Stroke(1.2f))
    }

    private fun DrawScope.drawIronGrate(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(Color(0xFF18222B), Offset(x, y), Size(w, h), CornerRadius(2f, 2f))
        for (i in 1..3) {
            val gx = x + w * (i / 4f)
            drawLine(Color(0xFF78909C), Offset(gx, y + 2f), Offset(gx, y + h - 2f), 1.5f)
        }
        drawRoundRect(Color(0xFF90A4AE), Offset(x, y), Size(w, h), CornerRadius(2f, 2f), style = Stroke(1.3f))
    }
}
