package com.plusduel.mobile.engine

import com.plusduel.mobile.data.AppLanguage
import com.plusduel.mobile.ui.i18n.AppStrings
import java.math.BigInteger
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

data class LevelSpec(
    val level: Int,
    val minDigits: Int,
    val maxDigits: Int,
    val targetMin: Int,
    val targetMax: Int,
    val timeLimitSec: Int
)

data class GeneratedRound(
    val digits: List<Int>,
    val target: Int,
    val solution: String,
    val timeLimitMs: Long,
    val difficultyCoefficient: Double,
    val level: Int
)

/**
 * Guaranteed-solvable puzzle generator & scoring formulas matching PlusDuel's
 * `shared/src/difficulty.ts` and `shared/src/generator.ts`.
 */
object RoundGenerator {

    val LEVELS: List<LevelSpec> = listOf(
        LevelSpec(level = 1, minDigits = 2, maxDigits = 3, targetMin = 1, targetMax = 30, timeLimitSec = 90),
        LevelSpec(level = 2, minDigits = 3, maxDigits = 3, targetMin = 1, targetMax = 60, timeLimitSec = 90),
        LevelSpec(level = 3, minDigits = 3, maxDigits = 4, targetMin = 1, targetMax = 100, timeLimitSec = 75),
        LevelSpec(level = 4, minDigits = 4, maxDigits = 4, targetMin = 1, targetMax = 150, timeLimitSec = 75),
        LevelSpec(level = 5, minDigits = 4, maxDigits = 5, targetMin = 1, targetMax = 200, timeLimitSec = 75),
        LevelSpec(level = 6, minDigits = 5, maxDigits = 5, targetMin = 1, targetMax = 300, timeLimitSec = 60)
    )

    fun specForLevel(level: Int): LevelSpec {
        val idx = (level - 1).coerceIn(0, LEVELS.lastIndex)
        return LEVELS[idx]
    }

    fun levelForMatchRound(roundIndex: Int): Int {
        return roundIndex.coerceIn(1, LEVELS.size)
    }

    fun difficultyCoefficient(digitCount: Int, targetMax: Int): Double {
        val rangeBand = maxOf(1, ceil(targetMax / 100.0).toInt())
        return round1((digitCount * rangeBand).toDouble())
    }

    fun speedFactor(remainingMs: Long, timeLimitMs: Long): Double {
        if (timeLimitMs <= 0L) return 0.25
        val ratio = remainingMs.toDouble() / timeLimitMs.toDouble()
        return ratio.coerceIn(0.25, 1.0)
    }

    fun roundScore(
        digitCount: Int,
        targetMax: Int,
        remainingMs: Long,
        timeLimitMs: Long
    ): Double {
        return round1(difficultyCoefficient(digitCount, targetMax) * speedFactor(remainingMs, timeLimitMs))
    }

    private fun round1(n: Double): Double = (n * 10.0).roundToInt() / 10.0

    private data class Item(val value: BigFraction, val expr: String)

    fun generate(level: Int, rng: Random = Random.Default): GeneratedRound {
        val spec = specForLevel(level)
        val coeff = difficultyCoefficient(spec.maxDigits, spec.targetMax)

        repeat(40) {
            val count = rng.nextInt(spec.minDigits, spec.maxDigits + 1)
            val digits = mutableListOf(rng.nextInt(1, 10))
            for (i in 1 until count) {
                digits.add(rng.nextInt(0, 10))
            }

            val candidates = enumerateExact(digits, spec.targetMin, spec.targetMax)
            if (candidates.isNotEmpty()) {
                val pick = candidates[rng.nextInt(candidates.size)]
                val expr = stripOuterParens(pick.expr)
                val target = pick.value.toIntOrNull()
                if (target != null && ExpressionValidator.validateExpression(expr, digits, target).valid) {
                    return GeneratedRound(
                        digits = digits,
                        target = target,
                        solution = expr,
                        timeLimitMs = spec.timeLimitSec * 1000L,
                        difficultyCoefficient = difficultyCoefficient(digits.size, spec.targetMax),
                        level = spec.level
                    )
                }
            }
        }

        return GeneratedRound(
            digits = listOf(2, 3, 5),
            target = 25,
            solution = "5*(3+2)",
            timeLimitMs = spec.timeLimitSec * 1000L,
            difficultyCoefficient = coeff,
            level = spec.level
        )
    }

    private fun stripOuterParens(expr: String): String {
        if (expr.length >= 2 && expr.first() == '(' && expr.last() == ')') {
            var depth = 0
            for (i in 0 until expr.length - 1) {
                when (expr[i]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) return expr
                    }
                }
            }
            return expr.substring(1, expr.length - 1)
        }
        return expr
    }

    private fun compositions(digits: List<Int>): List<List<List<Int>>> {
        val n = digits.size
        val out = mutableListOf<List<List<Int>>>()
        val totalMasks = 1 shl (n - 1)
        for (mask in 0 until totalMasks) {
            val groups = mutableListOf<List<Int>>()
            var current = mutableListOf(digits[0])
            for (i in 1 until n) {
                if ((mask and (1 shl (i - 1))) != 0) {
                    groups.add(current)
                    current = mutableListOf(digits[i])
                } else {
                    current.add(digits[i])
                }
            }
            groups.add(current)
            out.add(groups)
        }
        return out
    }

    private fun groupValue(group: List<Int>): Item? {
        if (group.size > 1 && group[0] == 0) return null
        val s = group.joinToString("")
        val v = s.toLongOrNull() ?: return null
        return Item(BigFraction.of(v), s)
    }

    private fun combine(a: Item, b: Item): List<Item> {
        val out = mutableListOf<Item>()
        val x = a.value
        val y = b.value

        x.add(y)?.let { out.add(Item(it, "(${a.expr}+${b.expr})")) }
        x.mul(y)?.let { out.add(Item(it, "(${a.expr}*${b.expr})")) }
        x.div(y)?.let { out.add(Item(it, "(${a.expr}/${b.expr})")) }
        y.div(x)?.let { out.add(Item(it, "(${b.expr}/${a.expr})")) }
        x.sub(y)?.let { out.add(Item(it, "(${a.expr}-${b.expr})")) }
        y.sub(x)?.let { out.add(Item(it, "(${b.expr}-${a.expr})")) }

        for ((base, exp, expr) in listOf(
            Triple(x, y, "${a.expr}^${b.expr}"),
            Triple(y, x, "${b.expr}^${a.expr}")
        )) {
            val eInt = exp.toIntOrNull()
            val bInt = base.toIntOrNull()
            if (eInt != null && eInt in 0..6 && bInt != null && bInt in -50..50) {
                base.pow(exp)?.let { out.add(Item(it, "($expr)")) }
            }
        }
        return out
    }

    private fun enumerateExact(digits: List<Int>, targetMin: Int, targetMax: Int): List<Item> {
        val found = mutableListOf<Item>()
        val seen = HashSet<BigInteger>()
        var budget = 35_000

        fun go(items: List<Item>) {
            if (budget <= 0 || found.size >= 120) return
            if (items.size == 1) {
                budget--
                val v = items[0]
                if (v.value.isExactInteger) {
                    val intV = v.value.toIntOrNull()
                    if (intV != null && intV in targetMin..targetMax && seen.add(v.value.num)) {
                        found.add(v)
                    }
                }
                return
            }
            for (i in items.indices) {
                for (j in i + 1 until items.size) {
                    val rest = mutableListOf<Item>()
                    for (k in items.indices) {
                        if (k != i && k != j) rest.add(items[k])
                    }
                    for (combo in combine(items[i], items[j])) {
                        val next = ArrayList<Item>(rest.size + 1)
                        next.addAll(rest)
                        next.add(combo)
                        go(next)
                        if (budget <= 0 || found.size >= 120) return
                    }
                }
            }
        }

        for (groups in compositions(digits)) {
            val leaves = mutableListOf<Item>()
            var valid = true
            for (g in groups) {
                val gv = groupValue(g)
                if (gv == null) {
                    valid = false
                    break
                }
                leaves.add(gv)
            }
            if (valid) go(leaves)
            if (budget <= 0 || found.size >= 120) break
        }

        return found
    }

    /**
     * Thread-safe on-demand puzzle solver for hint generation (e.g. online duels where the
     * server withholds `sampleSolution` until round end). Supports `+`, `-`, `*`, `/`, `^`,
     * digit concatenation, and unary `√` / `!`. Always validates matches via [ExpressionValidator].
     */
    fun solveForHint(
        digits: List<Int>,
        target: Int,
        isCancelled: () -> Boolean = { false }
    ): String? {
        if (digits.isEmpty() || digits.any { it !in 0..9 }) return null

        val allCompositions = compositions(digits)
        val leafSets = buildList {
            for (groups in allCompositions) {
                val leaves = mutableListOf<Item>()
                var valid = true
                for (g in groups) {
                    val gv = groupValue(g)
                    if (gv == null) {
                        valid = false
                        break
                    }
                    leaves.add(gv)
                }
                if (valid) add(leaves)
            }
        }
        if (leafSets.isEmpty()) return null

        fun searchFirst(
            leaves: List<Item>,
            budgetLimit: Int,
            allowIntermediateUnary: Boolean
        ): String? {
            var budget = budgetLimit
            var checkCounter = 0

            fun checkCandidate(item: Item): String? {
                if (!item.value.isExactInteger) return null
                if (item.value.toIntOrNull() != target) return null
                val clean = stripOuterParens(item.expr)
                return if (ExpressionValidator.validateExpression(clean, digits, target).valid) {
                    clean
                } else {
                    null
                }
            }

            fun go(items: List<Item>, intermediateUnaryRemaining: Int): String? {
                if (budget <= 0) return null
                if ((++checkCounter and 0xFF) == 0 && isCancelled()) return null

                if (items.size == 1) {
                    budget--
                    val item = items[0]
                    checkCandidate(item)?.let { return it }
                    if (allowIntermediateUnary && intermediateUnaryRemaining > 0 && item.value.isExactInteger) {
                        val vLong = item.value.toLongOrNull()
                        if (vLong != null && vLong >= 4L) {
                            item.value.sqrtExact()?.let { sq ->
                                checkCandidate(Item(sq, "√${wrapIfNeeded(item.expr)}"))?.let { return it }
                            }
                        }
                        if (vLong != null && vLong in 3L..5L) {
                            item.value.factorialExact()?.let { fact ->
                                checkCandidate(Item(fact, "${wrapIfNeeded(item.expr)}!"))?.let { return it }
                            }
                        }
                    }
                    return null
                }

                for (i in items.indices) {
                    for (j in i + 1 until items.size) {
                        val rest = ArrayList<Item>(items.size - 1)
                        for (k in items.indices) {
                            if (k != i && k != j) rest.add(items[k])
                        }
                        for (combo in combineForSolve(items[i], items[j])) {
                            val next = ArrayList<Item>(rest.size + 1)
                            next.addAll(rest)
                            next.add(combo)
                            go(next, intermediateUnaryRemaining)?.let { return it }
                            if (budget <= 0 || isCancelled()) return null

                            if (allowIntermediateUnary && intermediateUnaryRemaining > 0 && combo.value.isExactInteger) {
                                val vLong = combo.value.toLongOrNull()
                                if (vLong != null && vLong >= 4L) {
                                    combo.value.sqrtExact()?.let { sq ->
                                        val nextSq = ArrayList<Item>(rest.size + 1)
                                        nextSq.addAll(rest)
                                        nextSq.add(Item(sq, "√${combo.expr}"))
                                        go(nextSq, intermediateUnaryRemaining - 1)?.let { return it }
                                        if (budget <= 0 || isCancelled()) return null
                                    }
                                }
                                if (vLong != null && vLong in 3L..5L) {
                                    combo.value.factorialExact()?.let { fact ->
                                        val nextFact = ArrayList<Item>(rest.size + 1)
                                        nextFact.addAll(rest)
                                        nextFact.add(Item(fact, "${combo.expr}!"))
                                        go(nextFact, intermediateUnaryRemaining - 1)?.let { return it }
                                        if (budget <= 0 || isCancelled()) return null
                                    }
                                }
                            }
                        }
                    }
                }
                return null
            }

            return go(leaves, if (allowIntermediateUnary) 2 else 0)
        }

        // Pass 1: fast binary-only search (prefers clean arithmetic without √/!)
        val pass1BudgetPerComp = (60_000 / leafSets.size).coerceAtLeast(3_000)
        for (leaves in leafSets) {
            if (isCancelled()) return null
            searchFirst(leaves, pass1BudgetPerComp, allowIntermediateUnary = false)?.let { return it }
        }

        // Pass 2: unary leaf expansions (√ and !) matching shared/src/generator.ts
        val pass2BudgetPerVariant = (180_000 / (leafSets.size * 4)).coerceAtLeast(2_500)
        for (leaves in leafSets) {
            if (isCancelled()) return null
            for (variant in expandLeafVariants(leaves)) {
                if (isCancelled()) return null
                searchFirst(variant, pass2BudgetPerVariant, allowIntermediateUnary = false)?.let { return it }
            }
        }

        // Pass 3: nested unary fallback on intermediate sub-expressions (e.g. √(4+5), (1+3)!)
        val pass3BudgetPerComp = (40_000 / leafSets.size).coerceAtLeast(2_000)
        for (leaves in leafSets) {
            if (isCancelled()) return null
            searchFirst(leaves, pass3BudgetPerComp, allowIntermediateUnary = true)?.let { return it }
        }

        return null
    }

    private fun wrapIfNeeded(expr: String): String {
        val isSimple = expr.all { it in '0'..'9' } || (expr.startsWith("(") && expr.endsWith(")"))
        return if (isSimple) expr else "($expr)"
    }

    private fun combineForSolve(a: Item, b: Item): List<Item> {
        val out = ArrayList<Item>(8)
        val x = a.value
        val y = b.value

        x.add(y)?.let { out.add(Item(it, "(${a.expr}+${b.expr})")) }
        x.mul(y)?.let { out.add(Item(it, "(${a.expr}*${b.expr})")) }
        x.div(y)?.let { out.add(Item(it, "(${a.expr}/${b.expr})")) }
        y.div(x)?.let { out.add(Item(it, "(${b.expr}/${a.expr})")) }
        x.sub(y)?.let { out.add(Item(it, "(${a.expr}-${b.expr})")) }
        y.sub(x)?.let { out.add(Item(it, "(${b.expr}-${a.expr})")) }

        for ((base, exp, expr) in listOf(
            Triple(x, y, "${a.expr}^${b.expr}"),
            Triple(y, x, "${b.expr}^${a.expr}")
        )) {
            val eInt = exp.toIntOrNull()
            val bInt = base.toIntOrNull()
            if (eInt != null && eInt in 0..6 && bInt != null && bInt in -100..100) {
                base.pow(exp)?.let { out.add(Item(it, "($expr)")) }
            }
        }
        return out
    }

    private fun expandLeafVariants(leaves: List<Item>): List<List<Item>> {
        var acc: List<List<Item>> = listOf(emptyList())
        for (leaf in leaves) {
            val options = ArrayList<Item>(4)
            options.add(leaf)
            if (leaf.value.isExactInteger) {
                val vLong = leaf.value.toLongOrNull()
                if (vLong != null && vLong >= 4L) {
                    leaf.value.sqrtExact()?.let { sq ->
                        options.add(Item(sq, "√${leaf.expr}"))
                    }
                }
                if (vLong != null && vLong in 3L..5L) {
                    leaf.value.factorialExact()?.let { fact ->
                        options.add(Item(fact, "${leaf.expr}!"))
                    }
                }
                if (vLong != null && (vLong == 9L || vLong == 16L || vLong == 25L)) {
                    leaf.value.sqrtExact()?.factorialExact()?.let { sqFact ->
                        options.add(Item(sqFact, "√${leaf.expr}!"))
                    }
                }
            }
            val next = ArrayList<List<Item>>(16)
            for (prefix in acc) {
                for (opt in options) {
                    if (next.size < 16) {
                        val combined = ArrayList<Item>(prefix.size + 1)
                        combined.addAll(prefix)
                        combined.add(opt)
                        next.add(combined)
                    }
                }
            }
            acc = next
        }
        return acc
    }

    /**
     * Progressive 2-step masked pattern from a canonical solution without immediately spoiling it:
     * - Step 1: reveals operator/parenthesis structure (and first literal when 3+ literals exist, e.g. `5×(?+?)`).
     * - Step 2: reveals all literals except the final one (e.g. `5×(3+?)`).
     */
    fun buildSmartHint(solution: String, step: Int): String {
        val cleanStep = step.coerceIn(1, 2)
        val pretty = ExpressionValidator.normalizePretty(stripOuterParens(solution.trim()))
        if (pretty.isEmpty()) return pretty

        val spans = mutableListOf<IntRange>()
        var i = 0
        while (i < pretty.length) {
            if (pretty[i] in '0'..'9') {
                var j = i
                while (j < pretty.length && pretty[j] in '0'..'9') j++
                spans.add(i until j)
                i = j
            } else {
                i++
            }
        }

        if (spans.isEmpty()) return pretty
        if (spans.size == 1) {
            val s = spans[0]
            val len = s.last - s.first + 1
            return if (cleanStep == 1) {
                pretty.substring(0, s.first) + "?".repeat(len) + pretty.substring(s.last + 1)
            } else if (len >= 2) {
                pretty.substring(0, s.first + 1) + "?".repeat(len - 1) + pretty.substring(s.last + 1)
            } else {
                pretty
            }
        }

        val sb = StringBuilder(pretty.length)
        var cursor = 0
        for (idx in spans.indices) {
            val sp = spans[idx]
            sb.append(pretty, cursor, sp.first)
            val len = sp.last - sp.first + 1
            val shouldMask = when {
                spans.size == 2 -> if (cleanStep == 1) true else idx == spans.lastIndex
                else -> if (cleanStep == 1) idx >= 1 else idx == spans.lastIndex
            }
            if (shouldMask) {
                repeat(len) { sb.append('?') }
            } else {
                sb.append(pretty, sp.first, sp.last + 1)
            }
            cursor = sp.last + 1
        }
        sb.append(pretty, cursor, pretty.length)
        return sb.toString()
    }

    /**
     * Localized progressive 2-step hint text formatted via [AppStrings] for RU/EN/ES/ZH/AR.
     */
    fun buildSmartHint(
        solution: String,
        step: Int,
        lang: AppLanguage,
        target: Int? = null
    ): String {
        val cleanStep = step.coerceIn(1, 2)
        val pattern = buildSmartHint(solution, cleanStep)
        return AppStrings.smartHintLabel(lang, cleanStep, pattern, target)
    }
}
