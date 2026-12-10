package app.sakin.launcher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorTest {
    private fun ok(expected: Double, input: String) {
        val v = Calculator.evaluate(input)
        assertNotNull("'$input' should evaluate", v)
        assertEquals("'$input'", expected, v!!, 1e-9)
    }

    private fun no(input: String) = assertNull("'$input' should give no answer", Calculator.evaluate(input))

    @Test fun basicOperators() {
        ok(5.0, "2+3"); ok(-1.0, "2 - 3"); ok(6.0, "2*3"); ok(2.5, "5/2"); ok(8.0, "2^3")
        ok(14.0, "2 + 3 * 4"); ok(20.0, "(2 + 3) * 4"); ok(1.0, "7 % 3"); ok(1.0, "10 % 3")
    }

    @Test fun precedenceAndAssociativity() {
        ok(512.0, "2^3^2")          // right-associative: 2^(3^2)
        ok(-4.0, "-2^2")            // unary minus is below ^
        ok(0.25, "2^-2")
        ok(4.0, "2*3-2")
        ok(1.0, "10-5-4")          // left-associative
        ok(2.0, "16/4/2")
        ok(9.0, "3+3*2")
    }

    @Test fun unaryAndNesting() {
        ok(1.0, "3 + -2"); ok(5.0, "3 - -2"); ok(5.0, "3 + +2"); ok(-6.0, "-(2*3)"); ok(25.0, "((2+3))^2")
        ok(20.0, "2*(3+(4*(1+1)))-2")
    }

    @Test fun implicitMultiplication() {
        ok(8.0, "2(3+1)"); ok(9.0, "(1+2)(3)"); ok(8.0, "2 (4)")
    }

    @Test fun percent() {
        ok(0.5, "50%")
        ok(20.0, "200 * 10%")
        ok(110.0, "100 + 10%")       // a share of the left side
        ok(90.0, "100 - 10%")
        ok(2.0, "200 % 3 - 0")        // modulo when an operand follows
        ok(55.0, "50 + 10%")
        ok(1.0, "100% * 1")
    }

    @Test fun decimals() {
        ok(0.3, "0.1+0.2"); ok(0.5, ".5*1"); ok(3.0, "1.5*2"); ok(7.5, "15/2.0")
    }

    @Test fun multiplicationAndDivisionSigns() {
        ok(6.0, "2×3"); ok(3.0, "6÷2"); ok(6.0, "2x3"); ok(6.0, "2 X 3"); ok(1.0, "3 − 2"); ok(1.0, "3 – 2")
    }

    @Test fun arabicIndicDigitsAndSeparators() {
        ok(5.0, "٢+٣"); ok(12.0, "٣×٤"); ok(2.5, "٥÷٢"); ok(3.75, "١٫٥*٢٫٥"); ok(1500.0, "١٬٥٠٠+٠٠٠")
        ok(0.5, "٥٠٪"); ok(15.0, "۱۰+۵") // Persian digits too
        ok(3.0, "١،٥*٢")                  // Arabic comma as the decimal comma
    }

    @Test fun thousandsAndDecimalCommas() {
        ok(3000.0, "1,000+2,000"); ok(1500.5, "1,500.5*1"); ok(2.5, "1,5+1"); ok(1234567.0, "1,234,567+0")
    }

    @Test fun spacesAreFlexible() { ok(5.0, "  2   +   3  "); ok(6.0, "2*  3") }

    @Test fun divisionByZeroGivesNoAnswer() {
        no("1/0"); no("0/0"); no("5 / (3-3)"); no("5 % 0"); no("1 ÷ ٠")
    }

    @Test fun notFiniteGivesNoAnswer() {
        no("0^-1"); no("(-8)^(1/3)"); no("10^400"); no("9^9^9")
    }

    @Test fun badInputGivesNoAnswer() {
        no(""); no("   "); no("abc"); no("2+"); no("+"); no("*3"); no("(2+3"); no("2+3)"); no("()"); no("2 3"); no("1.2.3")
        no("."); no("2++"); no("2**3"); no("2 ^"); no("$5"); no("5 apples + 2"); no("2+x"); no("x")
    }

    @Test fun aBareNumberOrSignIsNotAnExpression() {
        no("5"); no("-5"); no("+5"); no("(5)"); no("3.14"); no("١٢٣")
    }

    @Test fun datesAndPhoneNumbersAreNotSums() {
        no("2024-12-10"); no("0100-123-4567"); no("010-1234-5678")
        ok(5.0, "10 - 5")               // spaced subtraction is still maths
        ok(1.0, "10-5-4")
    }

    @Test fun veryLongOrDeepInputIsRejectedSafely() {
        no("1+".repeat(200) + "1")                       // over the length limit
        no("(".repeat(90) + "1+1" + ")".repeat(90))      // nested deeper than the parser allows
        no("-".repeat(150) + "1")
        no("2^".repeat(90) + "2")                        // deep right recursion is cut off, not a crash
        ok(2.0, "(".repeat(30) + "1+1" + ")".repeat(30))
    }

    @Test fun formatting() {
        assertEquals("1,234,567", Numbers.format(1234567.0))
        assertEquals("0.3", Numbers.format(0.1 + 0.2))
        assertEquals("-1,000.5", Numbers.format(-1000.5))
        assertEquals("0", Numbers.format(-0.0))
        assertEquals("0", Numbers.format(1e-12 * 0))
        assertEquals("0.3333333333", Numbers.format(1.0 / 3))
        assertEquals("5,407.00", Numbers.format(5407.0, 2, 2))
        assertEquals("5407.00", Numbers.format(5407.0, 2, 2, grouped = false))
        assertEquals("2.5", Numbers.format(2.5, 4))
        assertEquals("100", Numbers.format(100.0))
        assertEquals("1.000000e+20", Numbers.format(1e20))
    }

    @Test fun answersPreferTheCalculatorAndCopyWithoutSeparators() {
        val a = Answers.of("1000*1000", Rate(54.0, null))!!
        assertEquals("1,000,000", a.title); assertEquals("1000000", a.copy); assertEquals("1000*1000", a.subtitle)
        assertNull(Answers.of("hello", Rate(54.0, null)))
    }

    @Test fun phoneLikeInputIsNotMaths() {
        no("0123+4"); no("01001234567"); no("0100 123 4567"); no("0100-123-4567"); no("05+3"); no("00201001234567+1")
        no("12-10"); no("1-2"); no("12-3"); no("2024-12-10")
        ok(-1.0, "2 - 3"); ok(2.0, "12 - 10"); ok(0.5, "0.5+0"); ok(0.0, "0*5"); ok(95.0, "100-5")
    }

    @Test fun precisionKeepsFifteenDigits() {
        val a = Answers.of("123456789012345*1", Rate(54.0, null))!!
        assertEquals("123,456,789,012,345", a.title)
        assertEquals("123456789012345", a.copy)
        assertEquals("0.3", Answers.of("0.1+0.2", Rate(54.0, null))!!.copy)
        assertEquals("123,456,789,012.345", Numbers.format(123456789012.345))
    }

    @Test fun directionMarksAndTatweelAreIgnored() {
        ok(5.0, "\u200F٢\u200E+\u061C٣")
        ok(5.0, "2\u0640+3")
    }
}
