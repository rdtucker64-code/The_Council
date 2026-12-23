package com.dmgallery.campfire

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign
import kotlin.random.Random

enum class ScpAnomalyType(
    val code: String,
    val title: String,
    val emoji: String,
    val shortRule: String,
    val badgeColorHex: Long
) {
    SCP_173(
        code = "SCP-173",
        title = "The Sculpture",
        emoji = "🗿",
        shortRule = "Freezes when looked at; teleports & snaps unobserved pieces.",
        badgeColorHex = 0xFFD7CCC8
    ),
    SCP_096(
        code = "SCP-096",
        title = "The Shy Guy",
        emoji = "😱",
        shortRule = "Never aim line-of-sight at it or it rages & obliterates your pieces!",
        badgeColorHex = 0xFFEF5350
    ),
    SCP_049(
        code = "SCP-049",
        title = "Plague Doctor",
        emoji = "🐦‍⬛",
        shortRule = "Roams & 'cures' pieces into enemy zombie pawns.",
        badgeColorHex = 0xFF66BB6A
    ),
    SCP_106(
        code = "SCP-106",
        title = "The Old Man",
        emoji = "🕳️",
        shortRule = "Leaves corrosive portals that trap pieces in his Pocket Dimension.",
        badgeColorHex = 0xFF7E57C2
    ),
    SCP_939(
        code = "SCP-939",
        title = "With Many Voices",
        emoji = "🐺",
        shortRule = "Hunts loud heavy pieces; quiet pawn moves stay stealthy.",
        badgeColorHex = 0xFFFF7043
    ),
    SCP_4975(
        code = "SCP-4975",
        title = "Time's Up",
        emoji = "⏳",
        shortRule = "3-turn ticking curse on a piece. Move it before it cracks!",
        badgeColorHex = 0xFFFFCA28
    ),
    SCP_409(
        code = "SCP-409",
        title = "Contagious Crystal",
        emoji = "💎",
        shortRule = "Spreads crystal infection to adjacent pieces; shatters in 2 turns.",
        badgeColorHex = 0xFF26C6DA
    )
}

data class ScpEntity(
    val type: ScpAnomalyType,
    val square: Square,
    val isObserved: Boolean = false,
    val isEnraged: Boolean = false,
    val rageTurnsLeft: Int = 0,
    val rageTargetColor: ChessColor? = null,
    val rageTargetSquare: Square? = null,
    val lastHeardSquare: Square? = null
)

data class PocketTrappedPiece(
    val piece: Piece,
    val turnsRemaining: Int
)

data class ScpBoardState(
    val activeAnomalies: Set<ScpAnomalyType> = emptySet(),
    val entities: List<ScpEntity> = emptyList(),
    val corrodedSquares: Set<Square> = emptySet(), // SCP-106 portals
    val pocketDimension: List<PocketTrappedPiece> = emptyList(), // SCP-106 trapped pieces
    val zombieSquares: Set<Square> = emptySet(), // SCP-049-2 converted thralls
    val crackedSquare: Square? = null, // SCP-4975 targeted piece
    val crackCountdown: Int = 0, // SCP-4975 turns left
    val crystalInfected: Map<Square, Int> = emptyMap(), // SCP-409 piece -> turns until shatter
    val crystalHazardSquares: Map<Square, Int> = emptyMap(), // SCP-409 lingering shards
    val lastNoiseLevel: Int = 0,
    val lastEvents: List<String> = emptyList(),
    val eventLog: List<String> = emptyList()
) {
    fun entityAt(square: Square): ScpEntity? = entities.firstOrNull { it.square == square }
    fun occupiedScpSquares(): Set<Square> = entities.map { it.square }.toSet()
}

data class ScpTurnResolution(
    val board: BoardState,
    val scpState: ScpBoardState,
    val events: List<String>
)

object ScpChessEngine {

    private val CENTER_SPAWN_CANDIDATES = listOf(
        Square(3, 3), // d4
        Square(4, 4), // e5
        Square(4, 3), // e4
        Square(3, 4), // d5
        Square(2, 3), // c4
        Square(5, 4), // f5
        Square(2, 4), // c5
        Square(5, 3)  // f4
    )

    fun createInitialState(anomalies: Set<ScpAnomalyType>, initialBoard: BoardState): ScpBoardState {
        val entities = mutableListOf<ScpEntity>()
        val usedSquares = mutableSetOf<Square>()
        val initEvents = mutableListOf<String>()

        fun pickSpawn(preferred: Square): Square {
            if (preferred !in usedSquares && initialBoard.pieceAt(preferred) == null) {
                usedSquares.add(preferred)
                return preferred
            }
            for (sq in CENTER_SPAWN_CANDIDATES) {
                if (sq !in usedSquares && initialBoard.pieceAt(sq) == null) {
                    usedSquares.add(sq)
                    return sq
                }
            }
            return preferred
        }

        if (ScpAnomalyType.SCP_173 in anomalies) {
            val sq = pickSpawn(Square(3, 3))
            entities.add(ScpEntity(ScpAnomalyType.SCP_173, sq, isObserved = isSquareObservedByAny(initialBoard, sq, usedSquares)))
            initEvents.add("🗿 SCP-173 breached at ${sq.name}. Keep a piece watching it!")
        }
        if (ScpAnomalyType.SCP_096 in anomalies) {
            val sq = pickSpawn(Square(4, 4))
            entities.add(ScpEntity(ScpAnomalyType.SCP_096, sq))
            initEvents.add("😱 SCP-096 is weeping at ${sq.name}. Do NOT aim a piece at it!")
        }
        if (ScpAnomalyType.SCP_049 in anomalies) {
            val sq = pickSpawn(Square(4, 3))
            entities.add(ScpEntity(ScpAnomalyType.SCP_049, sq))
            initEvents.add("🐦‍⬛ SCP-049 stalks the board from ${sq.name}.")
        }
        if (ScpAnomalyType.SCP_106 in anomalies) {
            val sq = pickSpawn(Square(3, 4))
            entities.add(ScpEntity(ScpAnomalyType.SCP_106, sq))
            initEvents.add("🕳️ SCP-106 emerged at ${sq.name}, corroding the board.")
        }
        if (ScpAnomalyType.SCP_939 in anomalies) {
            val sq = pickSpawn(Square(2, 3))
            entities.add(ScpEntity(ScpAnomalyType.SCP_939, sq))
            initEvents.add("🐺 SCP-939 is listening from ${sq.name}. Heavy moves attract it!")
        }

        var crackedSq: Square? = null
        var crackTurns = 0
        if (ScpAnomalyType.SCP_4975 in anomalies) {
            crackedSq = pickRandomNonKingPiece(initialBoard, null)
            crackTurns = 3
            if (crackedSq != null) {
                initEvents.add("⏳ SCP-4975 ticks above ${crackedSq.name} (3 turns to move it!).")
            }
        }

        val crystalHazards = mutableMapOf<Square, Int>()
        if (ScpAnomalyType.SCP_409 in anomalies) {
            val sq = pickSpawn(Square(5, 3))
            crystalHazards[sq] = 99 // Persistent crystal origin
            initEvents.add("💎 SCP-409 crystal formed at ${sq.name}. Touching it infects pieces!")
        }

        return ScpBoardState(
            activeAnomalies = anomalies,
            entities = entities,
            corrodedSquares = if (ScpAnomalyType.SCP_106 in anomalies) {
                entities.firstOrNull { it.type == ScpAnomalyType.SCP_106 }?.let { setOf(it.square) } ?: emptySet()
            } else emptySet(),
            crackedSquare = crackedSq,
            crackCountdown = crackTurns,
            crystalHazardSquares = crystalHazards,
            lastEvents = initEvents,
            eventLog = initEvents
        )
    }

    /**
     * Generates legal chess moves while treating SCP entities as impassable neutral obstacles
     * (pieces cannot land on or slide through an SCP entity).
     */
    fun generateLegalMoves(state: BoardState, scpState: ScpBoardState): List<Move> {
        val scpSquares = scpState.occupiedScpSquares()
        val standardMoves = ChessRulesEngine.generateLegalMoves(state)
        if (scpSquares.isEmpty()) return standardMoves

        return standardMoves.filter { move ->
            // Cannot land directly on an SCP entity
            if (move.to in scpSquares) return@filter false

            // Sliding pieces cannot pass through an SCP entity
            val piece = state.pieceAt(move.from)
            if (piece != null && piece.type in setOf(PieceType.BISHOP, PieceType.ROOK, PieceType.QUEEN, PieceType.PAWN)) {
                val df = (move.to.file - move.from.file).sign
                val dr = (move.to.rank - move.from.rank).sign
                var f = move.from.file + df
                var r = move.from.rank + dr
                while (f != move.to.file || r != move.to.rank) {
                    if (Square(f, r) in scpSquares) return@filter false
                    f += df
                    r += dr
                }
            }
            true
        }
    }

    /**
     * Resolves all active SCP anomaly effects right after a player executes [move]
     * (producing [boardAfterMove] from [boardBeforeMove]).
     */
    fun resolveAfterMove(
        boardBeforeMove: BoardState,
        boardAfterMove: BoardState,
        move: Move,
        scpState: ScpBoardState
    ): ScpTurnResolution {
        val moverColor = boardBeforeMove.sideToMove
        val movedPiece = boardBeforeMove.pieceAt(move.from)
        val wasCapture = boardBeforeMove.pieceAt(move.to) != null || move.isEnPassant

        var board = boardAfterMove
        val newBoardArr = board.copyBoard()
        val events = mutableListOf<String>()

        var entities = scpState.entities.toMutableList()
        val corroded = scpState.corrodedSquares.toMutableSet()
        val pocket = scpState.pocketDimension.toMutableList()
        val zombies = scpState.zombieSquares.toMutableSet()
        var crackedSq = scpState.crackedSquare
        var crackTurns = scpState.crackCountdown
        val crystalInfected = scpState.crystalInfected.toMutableMap()
        val crystalHazards = scpState.crystalHazardSquares.toMutableMap()

        // Track piece movement for status-bearing squares (zombies, crystal, 4975)
        if (move.from in zombies) {
            zombies.remove(move.from)
            zombies.add(move.to)
        } else {
            zombies.remove(move.to)
        }
        val movedInfection = crystalInfected.remove(move.from)
        if (movedInfection != null) {
            crystalInfected[move.to] = movedInfection
        } else {
            crystalInfected.remove(move.to)
        }

        // Compute noise for SCP-939
        val moveDist = max(abs(move.to.file - move.from.file), abs(move.to.rank - move.from.rank))
        val baseWeight = when (movedPiece?.type) {
            PieceType.PAWN -> 1
            PieceType.KNIGHT, PieceType.BISHOP -> 2
            PieceType.ROOK -> 3
            PieceType.QUEEN -> 4
            PieceType.KING -> 2
            null -> 1
        }
        val noiseLevel = baseWeight + (if (moveDist >= 3) 1 else 0) + (if (wasCapture) 1 else 0)

        fun syncBoard() {
            board = board.copy(board = newBoardArr)
        }

        // ---- 1. SCP-106: Pocket Dimension & Corrosion ----
        if (ScpAnomalyType.SCP_106 in scpState.activeAnomalies) {
            // Check if moved piece stepped onto a corroded portal
            val destPiece = newBoardArr[move.to.file][move.to.rank]
            if (destPiece != null && destPiece.type != PieceType.KING && move.to in corroded) {
                newBoardArr[move.to.file][move.to.rank] = null
                pocket.add(PocketTrappedPiece(destPiece, turnsRemaining = 4))
                events.add("🕳️ ${destPiece.unicodeSymbol} at ${move.to.name} fell into SCP-106's Pocket Dimension!")
            }

            // Capture rescues your trapped piece from Pocket Dimension
            if (wasCapture) {
                val trappedIdx = pocket.indexOfFirst { it.piece.color == moverColor }
                if (trappedIdx >= 0) {
                    val rescued = pocket.removeAt(trappedIdx)
                    val returnSq = findOpenReturnSquare(newBoardArr, entities, moverColor)
                    if (returnSq != null) {
                        newBoardArr[returnSq.file][returnSq.rank] = rescued.piece
                        events.add("✨ ${rescued.piece.unicodeSymbol} escaped the Pocket Dimension to ${returnSq.name}!")
                    }
                }
            }

            // Tick down pocket dimension timers
            val iter = pocket.listIterator()
            while (iter.hasNext()) {
                val item = iter.next()
                val nextTurns = item.turnsRemaining - 1
                if (nextTurns <= 0) {
                    iter.remove()
                    events.add("💀 ${item.piece.unicodeSymbol} was lost forever in SCP-106's Pocket Dimension!")
                } else {
                    iter.set(item.copy(turnsRemaining = nextTurns))
                }
            }

            // Move SCP-106 1 step toward nearest non-King piece
            val idx106 = entities.indexOfFirst { it.type == ScpAnomalyType.SCP_106 }
            if (idx106 >= 0) {
                val e106 = entities[idx106]
                val target = findNearestPiece(newBoardArr, e106.square, excludeKings = true)
                if (target != null && Random.nextFloat() < 0.65f) {
                    val nextSq = stepToward(e106.square, target, 1, entities.map { it.square }.toSet() - e106.square)
                    if (nextSq != e106.square) {
                        corroded.add(e106.square)
                        while (corroded.size > 3) {
                            corroded.remove(corroded.first())
                        }
                        val victim = newBoardArr[nextSq.file][nextSq.rank]
                        if (victim != null && victim.type != PieceType.KING) {
                            newBoardArr[nextSq.file][nextSq.rank] = null
                            pocket.add(PocketTrappedPiece(victim, turnsRemaining = 4))
                            events.add("🕳️ SCP-106 dragged ${victim.unicodeSymbol} at ${nextSq.name} into the Pocket Dimension!")
                        }
                        entities[idx106] = e106.copy(square = nextSq)
                    }
                }
            }
        }

        // ---- 2. SCP-096: The Shy Guy (Don't Look!) ----
        if (ScpAnomalyType.SCP_096 in scpState.activeAnomalies) {
            syncBoard()
            val idx096 = entities.indexOfFirst { it.type == ScpAnomalyType.SCP_096 }
            if (idx096 >= 0) {
                var e096 = entities[idx096]
                val scpObstacles = entities.map { it.square }.toSet() - e096.square

                // Did the just-moved piece look directly at SCP-096?
                if (!e096.isEnraged && doesPieceSeeSquare(board, move.to, e096.square, scpObstacles)) {
                    e096 = e096.copy(
                        isEnraged = true,
                        rageTurnsLeft = 3,
                        rageTargetColor = moverColor,
                        rageTargetSquare = move.to
                    )
                    events.add("😱 ${movedPiece?.unicodeSymbol ?: "Piece"} looked at SCP-096! IT IS ENRAGED!")
                }

                // If enraged, charge toward target square / nearest piece of offending color
                if (e096.isEnraged) {
                    val targetSq = e096.rageTargetSquare?.takeIf { newBoardArr[it.file][it.rank]?.color == e096.rageTargetColor }
                        ?: findNearestPieceOfColor(newBoardArr, e096.square, e096.rageTargetColor ?: moverColor)

                    if (targetSq != null) {
                        // Charge up to 3 squares in a straight/diagonal path, obliterating non-King pieces in the way
                        var curr = e096.square
                        for (step in 1..3) {
                            val nextSq = stepToward(curr, targetSq, 1, scpObstacles)
                            if (nextSq == curr) break
                            val victim = newBoardArr[nextSq.file][nextSq.rank]
                            if (victim != null) {
                                newBoardArr[nextSq.file][nextSq.rank] = null
                                zombies.remove(nextSq)
                                crystalInfected.remove(nextSq)
                                events.add("🩸 ENRAGED SCP-096 obliterated ${victim.unicodeSymbol} at ${nextSq.name}!")
                                curr = nextSq
                                if (nextSq == targetSq || victim.type == PieceType.KING) break
                            } else {
                                curr = nextSq
                            }
                        }
                        val left = e096.rageTurnsLeft - 1
                        val stillEnraged = left > 0 && newBoardArr[targetSq.file][targetSq.rank] != null
                        e096 = e096.copy(
                            square = curr,
                            isEnraged = stillEnraged,
                            rageTurnsLeft = if (stillEnraged) left else 0,
                            rageTargetSquare = if (stillEnraged) targetSq else null
                        )
                        if (!stillEnraged) {
                            events.add("😱 SCP-096 calmed down at ${curr.name}.")
                        }
                    } else {
                        e096 = e096.copy(isEnraged = false, rageTurnsLeft = 0, rageTargetSquare = null)
                    }
                }
                entities[idx096] = e096
            }
        }

        // ---- 3. SCP-173: The Sculpture (Don't Blink!) ----
        if (ScpAnomalyType.SCP_173 in scpState.activeAnomalies) {
            syncBoard()
            val idx173 = entities.indexOfFirst { it.type == ScpAnomalyType.SCP_173 }
            if (idx173 >= 0) {
                var e173 = entities[idx173]
                val scpObstacles = entities.map { it.square }.toSet() - e173.square
                val observed = isSquareObservedByAny(board, e173.square, scpObstacles)
                if (!observed) {
                    // Nobody is looking! SCP-173 teleports up to 2 squares toward nearest piece and snaps!
                    val target = findNearestPiece(newBoardArr, e173.square, excludeKings = false)
                    if (target != null) {
                        val nextSq = stepToward(e173.square, target, 2, scpObstacles)
                        if (nextSq != e173.square) {
                            val victim = newBoardArr[nextSq.file][nextSq.rank]
                            if (victim != null) {
                                newBoardArr[nextSq.file][nextSq.rank] = null
                                zombies.remove(nextSq)
                                events.add("🗿 *CRACK!* Unobserved SCP-173 snapped ${victim.unicodeSymbol} at ${nextSq.name}!")
                            } else {
                                events.add("🗿 Nobody watched SCP-173 — it crept to ${nextSq.name}!")
                            }
                            e173 = e173.copy(square = nextSq)
                        }
                    }
                }
                syncBoard()
                e173 = e173.copy(isObserved = isSquareObservedByAny(board, e173.square, scpObstacles))
                entities[idx173] = e173
            }
        }

        // ---- 4. SCP-049: Plague Doctor (Cures pieces into enemy zombies) ----
        if (ScpAnomalyType.SCP_049 in scpState.activeAnomalies) {
            val idx049 = entities.indexOfFirst { it.type == ScpAnomalyType.SCP_049 }
            if (idx049 >= 0) {
                val e049 = entities[idx049]
                val scpObstacles = entities.map { it.square }.toSet() - e049.square
                val target = findNearestPiece(newBoardArr, e049.square, excludeKings = true, excludeSquares = zombies)
                if (target != null) {
                    val dist = max(abs(target.file - e049.square.file), abs(target.rank - e049.square.rank))
                    if (dist == 1) {
                        // Adjacent! Cure the piece -> converts into an opponent zombie pawn!
                        val victim = newBoardArr[target.file][target.rank]
                        if (victim != null && victim.type != PieceType.KING) {
                            val cured = Piece(victim.color.opposite, PieceType.PAWN)
                            newBoardArr[target.file][target.rank] = cured
                            zombies.add(target)
                            events.add("🐦‍⬛ SCP-049 'cured' ${victim.unicodeSymbol} at ${target.name} into a zombie ${cured.unicodeSymbol}!")
                        }
                    } else {
                        val nextSq = stepToward(e049.square, target, 1, scpObstacles)
                        if (newBoardArr[nextSq.file][nextSq.rank] == null) {
                            entities[idx049] = e049.copy(square = nextSq)
                        }
                    }
                }
            }
        }

        // ---- 5. SCP-939: With Many Voices (Hunts loud moves) ----
        if (ScpAnomalyType.SCP_939 in scpState.activeAnomalies) {
            val idx939 = entities.indexOfFirst { it.type == ScpAnomalyType.SCP_939 }
            if (idx939 >= 0) {
                val e939 = entities[idx939]
                val scpObstacles = entities.map { it.square }.toSet() - e939.square
                if (noiseLevel >= 3) {
                    val steps = if (noiseLevel >= 5) 2 else 1
                    var curr = e939.square
                    for (s in 1..steps) {
                        val nextSq = stepToward(curr, move.to, 1, scpObstacles)
                        if (nextSq == curr) break
                        val victim = newBoardArr[nextSq.file][nextSq.rank]
                        if (victim != null && victim.type != PieceType.KING) {
                            newBoardArr[nextSq.file][nextSq.rank] = null
                            events.add("🐺 SCP-939 heard noise ($noiseLevel) and devoured ${victim.unicodeSymbol} at ${nextSq.name}!")
                            curr = nextSq
                            break
                        } else if (victim == null) {
                            curr = nextSq
                        } else {
                            break
                        }
                    }
                    if (curr != e939.square && events.none { it.contains("SCP-939") }) {
                        events.add("🐺 SCP-939 heard loud move (noise $noiseLevel) and lunged to ${curr.name}!")
                    }
                    entities[idx939] = e939.copy(square = curr, lastHeardSquare = move.to)
                }
            }
        }

        // ---- 6. SCP-4975: Time's Up (Cracks unmoved pieces) ----
        if (ScpAnomalyType.SCP_4975 in scpState.activeAnomalies) {
            if (crackedSq != null) {
                if (move.from == crackedSq || newBoardArr[crackedSq.file][crackedSq.rank] == null) {
                    // Saved! Pick a new victim
                    val nextVictim = pickRandomNonKingPiece(board.copy(board = newBoardArr), move.to)
                    crackedSq = nextVictim
                    crackTurns = 3
                    if (nextVictim != null) {
                        events.add("⏳ Saved! SCP-4975 now ticks above ${nextVictim.name} (3 turns).")
                    }
                } else {
                    crackTurns -= 1
                    if (crackTurns <= 0) {
                        val victim = newBoardArr[crackedSq.file][crackedSq.rank]
                        if (victim != null && victim.type != PieceType.KING) {
                            newBoardArr[crackedSq.file][crackedSq.rank] = null
                            events.add("⏳ *SNAP!* SCP-4975 cracked ${victim.unicodeSymbol} at ${crackedSq.name}!")
                        }
                        crackedSq = pickRandomNonKingPiece(board.copy(board = newBoardArr), null)
                        crackTurns = 3
                    }
                }
            } else {
                crackedSq = pickRandomNonKingPiece(board.copy(board = newBoardArr), null)
                crackTurns = 3
            }
        }

        // ---- 7. SCP-409: Contagious Crystal ----
        if (ScpAnomalyType.SCP_409 in scpState.activeAnomalies) {
            // Check if moved piece stepped onto or adjacent to a crystal hazard
            val touchedCrystal = crystalHazards.keys.any { h ->
                abs(h.file - move.to.file) <= 1 && abs(h.rank - move.to.rank) <= 1
            }
            val destPiece = newBoardArr[move.to.file][move.to.rank]
            if (touchedCrystal && destPiece != null && destPiece.type != PieceType.KING && move.to !in crystalInfected) {
                crystalInfected[move.to] = 3
                events.add("💎 ${destPiece.unicodeSymbol} at ${move.to.name} caught SCP-409 crystal contagion!")
            }

            // Spread from currently infected pieces to adjacent non-King pieces, then tick timers
            val newlyInfected = mutableListOf<Square>()
            val toShatter = mutableListOf<Square>()
            for ((sq, turns) in crystalInfected.toMap()) {
                val p = newBoardArr[sq.file][sq.rank]
                if (p == null) {
                    crystalInfected.remove(sq)
                    continue
                }
                // Spread to 1 adjacent piece if timer == 1
                if (turns <= 1) {
                    for (df in -1..1) {
                        for (dr in -1..1) {
                            if (df == 0 && dr == 0) continue
                            val nf = sq.file + df
                            val nr = sq.rank + dr
                            if (nf in 0..7 && nr in 0..7) {
                                val adj = Square(nf, nr)
                                val adjP = newBoardArr[nf][nr]
                                if (adjP != null && adjP.type != PieceType.KING && adj !in crystalInfected) {
                                    newlyInfected.add(adj)
                                }
                            }
                        }
                    }
                    toShatter.add(sq)
                } else {
                    crystalInfected[sq] = turns - 1
                }
            }
            for (sq in toShatter) {
                val victim = newBoardArr[sq.file][sq.rank]
                newBoardArr[sq.file][sq.rank] = null
                crystalInfected.remove(sq)
                crystalHazards[sq] = 2
                if (victim != null) {
                    events.add("💎 *SHATTER!* ${victim.unicodeSymbol} at ${sq.name} crystallized completely!")
                }
            }
            for (sq in newlyInfected.distinct().take(2)) {
                if (newBoardArr[sq.file][sq.rank] != null) {
                    crystalInfected[sq] = 2
                }
            }

            // Decay temporary crystal shards
            val decayed = crystalHazards.filter { it.value < 50 }.mapValues { it.value - 1 }
            for ((sq, left) in decayed) {
                if (left <= 0) crystalHazards.remove(sq) else crystalHazards[sq] = left
            }
        }

        syncBoard()
        val updatedLog = (events + scpState.eventLog).take(12)
        val nextScp = scpState.copy(
            entities = entities,
            corrodedSquares = corroded,
            pocketDimension = pocket,
            zombieSquares = zombies,
            crackedSquare = crackedSq,
            crackCountdown = crackTurns,
            crystalInfected = crystalInfected,
            crystalHazardSquares = crystalHazards,
            lastNoiseLevel = noiseLevel,
            lastEvents = events,
            eventLog = updatedLog
        )

        return ScpTurnResolution(board = board, scpState = nextScp, events = events)
    }

    /**
     * Checks if a specific piece at [fromSq] has line-of-sight / attack onto [targetSq].
     */
    fun doesPieceSeeSquare(board: BoardState, fromSq: Square, targetSq: Square, scpObstacles: Set<Square>): Boolean {
        val piece = board.pieceAt(fromSq) ?: return false
        val df = targetSq.file - fromSq.file
        val dr = targetSq.rank - fromSq.rank
        if (df == 0 && dr == 0) return false

        return when (piece.type) {
            PieceType.PAWN -> {
                val dir = if (piece.color == ChessColor.WHITE) 1 else -1
                dr == dir && abs(df) == 1
            }
            PieceType.KNIGHT -> (abs(df) == 2 && abs(dr) == 1) || (abs(df) == 1 && abs(dr) == 2)
            PieceType.KING -> abs(df) <= 1 && abs(dr) <= 1
            PieceType.ROOK -> (df == 0 || dr == 0) && isRayClear(board, fromSq, targetSq, scpObstacles)
            PieceType.BISHOP -> (abs(df) == abs(dr)) && isRayClear(board, fromSq, targetSq, scpObstacles)
            PieceType.QUEEN -> (df == 0 || dr == 0 || abs(df) == abs(dr)) && isRayClear(board, fromSq, targetSq, scpObstacles)
        }
    }

    fun isSquareObservedByAny(board: BoardState, targetSq: Square, scpObstacles: Set<Square>): Boolean {
        for (f in 0..7) {
            for (r in 0..7) {
                if (board.board[f][r] != null) {
                    if (doesPieceSeeSquare(board, Square(f, r), targetSq, scpObstacles)) return true
                }
            }
        }
        return false
    }

    private fun isRayClear(board: BoardState, from: Square, to: Square, scpObstacles: Set<Square>): Boolean {
        val stepF = (to.file - from.file).sign
        val stepR = (to.rank - from.rank).sign
        var f = from.file + stepF
        var r = from.rank + stepR
        while (f != to.file || r != to.rank) {
            if (board.board[f][r] != null || Square(f, r) in scpObstacles) return false
            f += stepF
            r += stepR
        }
        return true
    }

    private fun findNearestPiece(
        board: Array<Array<Piece?>>,
        from: Square,
        excludeKings: Boolean,
        excludeSquares: Set<Square> = emptySet()
    ): Square? {
        var best: Square? = null
        var bestDist = Int.MAX_VALUE
        for (f in 0..7) {
            for (r in 0..7) {
                val p = board[f][r] ?: continue
                if (excludeKings && p.type == PieceType.KING) continue
                val sq = Square(f, r)
                if (sq in excludeSquares) continue
                val d = abs(f - from.file) + abs(r - from.rank)
                if (d < bestDist) {
                    bestDist = d
                    best = sq
                }
            }
        }
        return best
    }

    private fun findNearestPieceOfColor(
        board: Array<Array<Piece?>>,
        from: Square,
        color: ChessColor
    ): Square? {
        var best: Square? = null
        var bestDist = Int.MAX_VALUE
        for (f in 0..7) {
            for (r in 0..7) {
                val p = board[f][r] ?: continue
                if (p.color != color) continue
                val d = abs(f - from.file) + abs(r - from.rank)
                if (d < bestDist) {
                    bestDist = d
                    best = Square(f, r)
                }
            }
        }
        return best
    }

    private fun stepToward(from: Square, target: Square, maxSteps: Int, blocked: Set<Square>): Square {
        var curr = from
        for (i in 0 until maxSteps) {
            if (curr == target) break
            val df = (target.file - curr.file).sign
            val dr = (target.rank - curr.rank).sign
            val candidate = Square((curr.file + df).coerceIn(0, 7), (curr.rank + dr).coerceIn(0, 7))
            if (candidate in blocked) break
            curr = candidate
        }
        return curr
    }

    private fun pickRandomNonKingPiece(board: BoardState, exclude: Square?): Square? {
        val candidates = mutableListOf<Square>()
        for (f in 0..7) {
            for (r in 0..7) {
                val p = board.board[f][r] ?: continue
                val sq = Square(f, r)
                if (p.type != PieceType.KING && sq != exclude) {
                    candidates.add(sq)
                }
            }
        }
        return candidates.randomOrNull()
    }

    private fun findOpenReturnSquare(
        board: Array<Array<Piece?>>,
        entities: List<ScpEntity>,
        color: ChessColor
    ): Square? {
        val occupied = entities.map { it.square }.toSet()
        val preferredRanks = if (color == ChessColor.WHITE) listOf(0, 1, 2) else listOf(7, 6, 5)
        for (r in preferredRanks) {
            for (f in 0..7) {
                val sq = Square(f, r)
                if (board[f][r] == null && sq !in occupied) return sq
            }
        }
        return null
    }
}
