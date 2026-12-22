package com.rboneone.stockrecord.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatPriceTest {
    @Test fun belowThousandKeepsTwoDecimals() {
        assertEquals("999.50", formatPrice(999.5))
        assertEquals("12.30", formatPrice(12.3))
    }

    @Test fun thousandOrMoreIsWholeNumber() {
        assertEquals("1,000", formatPrice(1000.0))
        assertEquals("2,345", formatPrice(2345.4))
        assertEquals("+1,200", formatSignedPrice(1200.0))
    }
}
