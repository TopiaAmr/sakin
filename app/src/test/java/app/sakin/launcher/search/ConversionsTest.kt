package app.sakin.launcher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConversionsTest {
    private val rate = Rate(54.0, "2026-12-10")

    private fun conv(q: String) = Conversions.convert(q, rate)
    private fun title(q: String) = conv(q)?.title

    @Test fun currencyBothWays() {
        assertEquals("5,400.00 EGP", title("100 usd"))
        assertEquals("5,400.00 EGP", title("100 usd to egp"))
        assertEquals("5,400.00 EGP", title("100 USD IN EGP"))
        assertEquals("5,400.00 EGP", title("100usd"))
        assertEquals("5,400.00 EGP", title("100$"))
        assertEquals("100.00 USD", title("5400 egp"))
        assertEquals("100.00 USD", title("5400 egp to usd"))
        assertEquals("0.02 USD", title("1 egp"))
    }

    @Test fun noNumberMeansOneButNeedsATarget() {
        assertEquals("54.00 EGP", title("usd to egp"))
        assertEquals("0.02 USD", title("egp to usd"))
        assertNull(conv("usd")); assertNull(conv("egp"))
    }

    @Test fun otherCurrenciesHaveNoRateSoNoAnswer() {
        assertNull(conv("50 eur in egp")); assertNull(conv("100 gbp")); assertNull(conv("10 sar to egp")); assertNull(conv("10 aed"))
    }

    @Test fun noRateNoCurrencyAnswer() {
        assertNull(Conversions.convert("100 usd", Rate(0.0, null))); assertNull(Conversions.convert("100 usd", Rate(-1.0, null)))
        assertNull(Conversions.convert("100 usd", Rate(Double.NaN, null)))
        assertEquals("62.1371 mi", Conversions.convert("100 km", Rate(0.0, null))?.title) // units do not need it
    }

    @Test fun lengths() {
        assertEquals("62.1371 mi", title("100 km"))
        assertEquals("3.2808 ft", title("1 m"))
        assertEquals("0.3048 m", title("1 ft"))
        assertEquals("1.6093 km", title("1 mi"))
        assertEquals("2.54 cm", title("1 in"))
        assertEquals("1 in", title("2.54 cm"))
        assertEquals("39.3701 in", title("100 cm to in"))
        assertEquals("0.6214 mi", title("1 km to mi"))
        assertEquals("1,000 m", title("1 km to m"))
        assertEquals("30.48 cm", title("1 ft to cm"))
        assertEquals("12 in", title("1 foot in inches"))
    }

    @Test fun weights() {
        assertEquals("2.2046 lb", title("1 kg"))
        assertEquals("0.4536 kg", title("1 lb"))
        assertEquals("1,000 g", title("1 kg to g"))
        assertEquals("0.0353 oz", title("1 g"))
        assertEquals("28.3495 g", title("1 oz"))
        assertEquals("16 oz", title("1 lb to oz"))
        assertEquals("2.2046 lb", title("1 kilogram"))
    }

    @Test fun temperature() {
        assertEquals("212 °F", title("100 c"))
        assertEquals("100 °C", title("212 f"))
        assertEquals("32 °F", title("0 c to f"))
        assertEquals("-40 °C", title("-40 f"))
        assertEquals("-22.2222 °C", title("-8 f"))
        assertEquals("98.6 °F", title("37°c"))
        assertEquals("68 °F", title("20 celsius to fahrenheit"))
    }

    @Test fun arabicWordsAndDigits() {
        assertEquals("5,400.00 EGP", title("١٠٠ دولار"))
        assertEquals("5,400.00 EGP", title("100 دولار الى جنيه"))
        assertEquals("5,400.00 EGP", title("100 دولار إلى جنيه"))
        assertEquals("100.00 USD", title("5400 جنيه"))
        assertEquals("100.00 USD", title("5400 جنية"))
        assertEquals("2.2046 lb", title("1 كيلو"))
        assertEquals("1,000 g", title("1 كيلو الى جرام"))
        assertEquals("0.6214 mi", title("1 كيلومتر"))
        assertEquals("3.2808 ft", title("١ متر"))
        assertEquals("54.00 EGP", title("دولار الى جنيه"))
    }

    @Test fun decimalAndThousandsInput() {
        assertEquals("0.03 USD", title("1.5 egp"))                        // 1.5 / 54
        assertEquals("54,000.00 EGP", title("1,000 usd"))
        assertEquals("81.00 EGP", title("1,5 usd"))                        // decimal comma
        assertEquals("5,400.00 EGP", title("١٠٠٫٠ دولار"))
    }

    @Test fun arrowAndEqualsAsConnectors() {
        assertEquals("5,400.00 EGP", title("100 usd -> egp")); assertEquals("5,400.00 EGP", title("100 usd = egp"))
        assertEquals("5,400.00 EGP", title("100 usd → egp"))
    }

    @Test fun answerTextsAreUseful() {
        val a = conv("100 usd")!!
        assertEquals("5,400.00 EGP", a.title)
        assertEquals("5400.00", a.copy)
        assertEquals("100 USD to EGP  ·  1 USD = 54.00 EGP · 2026-12-10", a.subtitle)
        assertEquals("62.1371", conv("100 km")!!.copy)
    }

    @Test fun mismatchedOrUnknownUnitsGiveNothing() {
        assertNull(conv("100 km to kg")); assertNull(conv("5 usd to kg")); assertNull(conv("5 c to m"))
        assertNull(conv("100 km to km")); assertNull(conv("100 usd to usd"))
        assertNull(conv("100 foo")); assertNull(conv("100 usd to foo")); assertNull(conv("100 foo to usd"))
    }

    @Test fun badInputGivesNothing() {
        assertNull(conv("")); assertNull(conv("   ")); assertNull(conv("100")); assertNull(conv("km")); assertNull(conv("m"))
        assertNull(conv("100 usd egp")); assertNull(conv("100 usd to")); assertNull(conv("to egp")); assertNull(conv("hello world"))
        assertNull(conv("1.2.3 km")); assertNull(conv("100 usd to egp please")); assertNull(conv("x".repeat(200)))
        assertNull(conv("1e999 km"))
    }

    @Test fun anInchAndTheWordInCoexist() {
        assertEquals("12.7 cm", title("5 in"))
        assertEquals("12.7 cm", title("5 in to cm"))
        assertNotNull(conv("5 cm in in"))
    }

    @Test fun overflowGivesNothing() {
        assertNull(Conversions.convert("1" + "0".repeat(400) + " usd", rate))
    }

    @Test fun rateNoteSaysWhenItWasFetchedOrApprox() {
        assertEquals("1 USD = 54.07 EGP · 2026-12-10", Rate(54.07, "2026-12-10").label)
        assertEquals("100 USD to EGP  ·  1 USD = 54.00 EGP · approx.", Conversions.convert("100 usd", Rate(54.0, null))!!.subtitle)
        assertEquals("5,400.00 EGP", Conversions.convert("100 usd", Rate(54.0, null))!!.title)
    }

    @Test fun poundMeansEgyptianPoundAndLbIsTheWeight() {
        assertEquals("1.85 USD", title("100 pound"))
        assertEquals("1.85 USD", title("100 pounds"))
        assertEquals("1.85 USD", title("100 pounds to usd"))
        assertEquals("5,400.00 EGP", title("100 usd to pounds"))
        assertEquals("0.4536 kg", title("1 lb"))
        assertEquals("0.4536 kg", title("1 lbs"))
        assertNull(title("1 pound to kg"))
    }
}
