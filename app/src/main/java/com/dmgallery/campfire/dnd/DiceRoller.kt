package com.dmgallery.campfire

import kotlin.random.Random

enum class RollMode {
    NORMAL, ADVANTAGE, DISADVANTAGE
}

data class DiceTerm(val count: Int, val sides: Int)
data class ParsedRoll(val terms: List<DiceTerm>, val flatModifier: Int, val damageType: String)

data class D20Result(
    val raw1: Int,
    val raw2: Int?,
    val kept: Int,
    val mod: Int,
    val total: Int,
    val isNat20: Boolean,
    val isNat1: Boolean,
    val mode: RollMode
) {
    override fun toString(): String {
        return when (mode) {
            RollMode.NORMAL -> "d20 ($raw1)${if (mod != 0) " ${signed(mod)}" else ""} = $total"
            RollMode.ADVANTAGE -> "d20 ($raw1, $raw2) -> $kept${if (mod != 0) " ${signed(mod)}" else ""} = $total"
            RollMode.DISADVANTAGE -> "d20 ($raw1, $raw2) -> $kept${if (mod != 0) " ${signed(mod)}" else ""} = $total"
        }
    }
}

data class DamageResult(
    val rolls: List<Int>,
    val modifier: Int,
    val total: Int,
    val damageType: String,
    val isCrit: Boolean,
    val expr: String
)

object DiceRoller {
    fun parseDice(expr: String): ParsedRoll? {
        val clean = expr.trim()
        if (clean.isEmpty()) return null

        val parts = clean.split(Regex("\\s+"), 2)
        val mathPart = parts[0].replace(" ", "")
        val damageType = if (parts.size > 1) parts[1].trim() else ""

        val terms = mutableListOf<DiceTerm>()
        var flatMod = 0

        val tokenRegex = Regex("([+-]?\\s*\\d*d\\d+)|([+-]?\\s*\\d+)")
        val matches = tokenRegex.findAll(mathPart)
        var foundAny = false

        for (m in matches) {
            val token = m.value.replace(" ", "")
            if (token.isEmpty()) continue
            foundAny = true
            if (token.contains('d', ignoreCase = true)) {
                val dIndex = token.indexOf('d', ignoreCase = true)
                val countStr = token.substring(0, dIndex).removePrefix("+")
                val count = if (countStr.isEmpty() || countStr == "+") 1 else if (countStr == "-") -1 else countStr.toIntOrNull() ?: 1
                val sidesStr = token.substring(dIndex + 1)
                val sides = sidesStr.toIntOrNull() ?: 6
                val absCount = count.coerceIn(1, 100)
                val absSides = sides.coerceIn(2, 1000)
                val signMultiplier = if (count < 0) -1 else 1
                terms.add(DiceTerm(absCount * signMultiplier, absSides))
            } else {
                val modVal = token.toIntOrNull() ?: 0
                flatMod += modVal
            }
        }

        if (!foundAny && mathPart.toIntOrNull() != null) {
            flatMod = mathPart.toInt()
            foundAny = true
        }

        if (!foundAny) return null
        return ParsedRoll(terms, flatMod, damageType)
    }

    fun rollD20(mod: Int, mode: RollMode, random: Random = Random.Default): D20Result {
        val r1 = random.nextInt(1, 21)
        var r2: Int? = null
        val kept: Int = when (mode) {
            RollMode.NORMAL -> r1
            RollMode.ADVANTAGE -> {
                val second = random.nextInt(1, 21)
                r2 = second
                maxOf(r1, second)
            }
            RollMode.DISADVANTAGE -> {
                val second = random.nextInt(1, 21)
                r2 = second
                minOf(r1, second)
            }
        }
        val total = kept + mod
        return D20Result(
            raw1 = r1,
            raw2 = r2,
            kept = kept,
            mod = mod,
            total = total,
            isNat20 = kept == 20,
            isNat1 = kept == 1,
            mode = mode
        )
    }

    fun rollDamage(expr: String, crit: Boolean, random: Random = Random.Default): DamageResult? {
        val parsed = parseDice(expr) ?: return null
        val allRolls = mutableListOf<Int>()

        for (term in parsed.terms) {
            val diceCount = if (crit) term.count * 2 else term.count
            val absCount = abs(diceCount)
            repeat(absCount) {
                val r = random.nextInt(1, term.sides + 1)
                allRolls.add(r * if (term.count < 0) -1 else 1)
            }
        }

        val diceSum = allRolls.sum()
        val total = diceSum + parsed.flatModifier
        return DamageResult(
            rolls = allRolls,
            modifier = parsed.flatModifier,
            total = total,
            damageType = parsed.damageType,
            isCrit = crit,
            expr = expr
        )
    }

    private fun abs(n: Int): Int = if (n < 0) -n else n
}
