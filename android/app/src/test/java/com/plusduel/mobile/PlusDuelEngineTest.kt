package com.plusduel.mobile

import com.plusduel.mobile.data.AppLanguage
import com.plusduel.mobile.engine.BigFraction
import com.plusduel.mobile.engine.BotDifficulty
import com.plusduel.mobile.engine.EloCalculator
import com.plusduel.mobile.engine.ExpressionValidator
import com.plusduel.mobile.engine.RoundGenerator
import com.plusduel.mobile.engine.ValidationErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import kotlin.random.Random

class PlusDuelEngineTest {

    @Test
    fun bigFraction_exactRationalArithmetic() {
        val oneThird = BigFraction.of(1).div(BigFraction.of(3))
        assertNotNull(oneThird)
        val sum = oneThird!!.add(oneThird)?.add(oneThird)
        assertNotNull(sum)
        assertTrue(sum!!.isExactInteger)
        assertEquals(1, sum.toIntOrNull())
    }

    @Test
    fun bigFraction_exactBoundsAndSqrtCompatibility() {
        val maxInt = BigFraction.ofBigInteger(BigInteger.valueOf(Int.MAX_VALUE.toLong()))!!
        assertEquals(Int.MAX_VALUE, maxInt.toIntOrNull())
        val overInt = BigFraction.ofBigInteger(BigInteger.valueOf(Int.MAX_VALUE.toLong() + 1L))!!
        assertNull(overInt.toIntOrNull())
        assertEquals(Int.MAX_VALUE.toLong() + 1L, overInt.toLongOrNull())

        val maxLong = BigFraction.ofBigInteger(BigInteger.valueOf(Long.MAX_VALUE))!!
        assertEquals(Long.MAX_VALUE, maxLong.toLongOrNull())
        val overLong = BigFraction.ofBigInteger(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE))!!
        assertNull(overLong.toLongOrNull())

        assertEquals(BigFraction.of(0), BigFraction.of(0).sqrtExact())
        assertEquals(BigFraction.of(1), BigFraction.of(1).sqrtExact())
        assertNull(BigFraction.of(2).sqrtExact())
        assertEquals(BigFraction.of(12), BigFraction.of(144).sqrtExact())
    }

    @Test
    fun validator_acceptsValidConcatenationAndOperators() {
        val res = ExpressionValidator.validateExpression("23 + 4!", listOf(2, 3, 4), 47)
        assertTrue(res.valid)
        assertEquals(47, res.value)
    }

    @Test
    fun validator_rejectsLeadingZero() {
        val res = ExpressionValidator.validateExpression("03 + 5", listOf(0, 3, 5), 8)
        assertFalse(res.valid)
        assertEquals(ValidationErrorCode.LEADING_ZERO, res.errorCode)
    }

    @Test
    fun validator_enforcesDigitMultiset() {
        val missing = ExpressionValidator.validateExpression("2 + 3", listOf(2, 3, 5), 5)
        assertFalse(missing.valid)
        assertEquals(ValidationErrorCode.UNUSED_DIGITS, missing.errorCode)

        val extra = ExpressionValidator.validateExpression("2 + 3 + 9", listOf(2, 3), 14)
        assertFalse(extra.valid)
        assertEquals(ValidationErrorCode.EXTRA_DIGITS, extra.errorCode)
    }

    @Test
    fun validator_sqrtPrecedenceMatchesPlusDuel() {
        // √9! -> (√9)! = 3! = 6
        val res = ExpressionValidator.validateExpression("√9!", listOf(9), 6)
        assertTrue(res.valid)
        assertEquals(6, res.value)
    }

    @Test
    fun roundGenerator_producesSolvableRoundsAcrossAllSixLevels() {
        val rng = Random(42)
        for (level in 1..6) {
            repeat(5) {
                val round = RoundGenerator.generate(level, rng)
                val check = ExpressionValidator.validateExpression(
                    round.solution,
                    round.digits,
                    round.target
                )
                assertTrue(
                    "Generated solution '${round.solution}' for digits=${round.digits} target=${round.target} must be valid",
                    check.valid
                )
            }
        }
    }

    @Test
    fun eloCalculator_updatesRatingsAndTitlesCorrectly() {
        val newRating = EloCalculator.eloUpdate(1000, 1000, 1.0, EloCalculator.K_PROVISIONAL)
        assertEquals(1020, newRating)
        assertEquals("Gold", EloCalculator.titleFor(1020))
        assertEquals("Grandmaster", EloCalculator.titleFor(1820))
        assertEquals("Novice", EloCalculator.titleFor(750))
    }

    @Test
    fun botDifficulty_rollsRealisticDelays() {
        val rng = Random(123)
        for (bot in BotDifficulty.entries) {
            assertTrue(bot.pickBotName(rng).isNotBlank())
            val delay = bot.rollBotSolveDelayMs(1, 90_000L, rng)
            if (delay != null) {
                assertTrue(delay in 5_000L..89_200L)
            }
        }
    }

    @Test
    fun roundGenerator_solveForHint_handlesArithmeticConcatSqrtAndFactorial() {
        // Basic arithmetic + concatenation
        val concatDigits = listOf(1, 2, 3)
        val concatSol = RoundGenerator.solveForHint(concatDigits, 15)
        assertNotNull(concatSol)
        assertTrue(ExpressionValidator.validateExpression(concatSol!!, concatDigits, 15).valid)

        // Unary factorial puzzle: 4! + 3 = 27 (impossible without ! or concatenation -> wait 43 or 34; 4!+5 = 29 where 45/54/4+5=9/4*5=20/5-4=1)
        val factDigits = listOf(4, 5)
        val factSol = RoundGenerator.solveForHint(factDigits, 29)
        assertNotNull(factSol)
        assertTrue(ExpressionValidator.validateExpression(factSol!!, factDigits, 29).valid)

        // Unary sqrt puzzle: √9! = 6
        val sqrtFactDigits = listOf(9)
        val sqrtFactSol = RoundGenerator.solveForHint(sqrtFactDigits, 6)
        assertNotNull(sqrtFactSol)
        assertTrue(ExpressionValidator.validateExpression(sqrtFactSol!!, sqrtFactDigits, 6).valid)

        // Unary puzzle requiring √9! + 5 = 11 (unsolvable with binary ops alone)
        val unaryOnlyDigits = listOf(9, 5)
        val unaryOnlySol = RoundGenerator.solveForHint(unaryOnlyDigits, 11)
        assertNotNull(unaryOnlySol)
        assertTrue(ExpressionValidator.validateExpression(unaryOnlySol!!, unaryOnlyDigits, 11).valid)

        // Nested intermediate unary puzzle: (1+3)! + 2 = 26 -> wait 13*2=26; try √(4+5) + 7 = 10 -> 4+5+7=16;
        // (2+3)! - 1 = 119 (impossible via leaf-only factorial since 2!=2, 3!=6)
        val nestedDigits = listOf(2, 3, 1)
        val nestedSol = RoundGenerator.solveForHint(nestedDigits, 119)
        assertNotNull(nestedSol)
        assertTrue(ExpressionValidator.validateExpression(nestedSol!!, nestedDigits, 119).valid)
    }

    @Test
    fun roundGenerator_buildSmartHint_progressesAcrossStepsAndLanguages() {
        // 3-literal expression matches shared/src/generator.ts progressive masking
        val step1 = RoundGenerator.buildSmartHint("5*(3+2)", 1)
        val step2 = RoundGenerator.buildSmartHint("5*(3+2)", 2)
        assertEquals("5×(?+?)", step1)
        assertEquals("5×(3+?)", step2)
        assertNotEquals(step1, step2)

        // 2-literal expression stays distinct between step 1 and step 2
        val twoLit1 = RoundGenerator.buildSmartHint("23+4!", 1)
        val twoLit2 = RoundGenerator.buildSmartHint("23+4!", 2)
        assertEquals("??+?!", twoLit1)
        assertEquals("23+?!", twoLit2)
        assertNotEquals(twoLit1, twoLit2)

        // 1-literal expression masks in step 1
        val oneLit1 = RoundGenerator.buildSmartHint("√9!", 1)
        assertEquals("√?!", oneLit1)

        // All 5 languages format cleanly
        for (lang in AppLanguage.entries) {
            val localized1 = RoundGenerator.buildSmartHint("5*(3+2)", 1, lang, 25)
            val localized2 = RoundGenerator.buildSmartHint("5*(3+2)", 2, lang, 25)
            assertTrue(localized1.contains("5×(?+?)"))
            assertTrue(localized2.contains("5×(3+?)"))
            assertTrue(localized2.contains("= 25"))
        }
    }
}
