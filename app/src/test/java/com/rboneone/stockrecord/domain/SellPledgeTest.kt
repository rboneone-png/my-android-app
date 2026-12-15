package com.rboneone.stockrecord.domain

import com.rboneone.stockrecord.data.Pledge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SellPledgeTest {
    private fun p(shares: Double, date: Long, ret: Long? = null) =
        Pledge(0, "2330", "台積電", shares, 100_000.0, 2.0, date, returnDate = ret)

    @Test fun pledgedOn_countsOnlyPledgesInEffect() {
        val list = listOf(p(2000.0, 10), p(1000.0, 10, ret = 20), p(500.0, 30))
        assertEquals(3000.0, PledgeCalculator.pledgedOn(list, "2330", 15), 0.0)   // 兩筆都在質押中
        assertEquals(2000.0, PledgeCalculator.pledgedOn(list, "2330", 20), 0.0)   // 第二筆歸還日當天已歸還
        assertEquals(2500.0, PledgeCalculator.pledgedOn(list, "2330", 31), 0.0)
        assertEquals(0.0, PledgeCalculator.pledgedOn(list, "2330", 5), 0.0)       // 質押之前
        assertEquals(0.0, PledgeCalculator.pledgedOn(list, "2317", 15), 0.0)
    }

    @Test fun sellPledgeError_blocksPledgedShares() {
        assertNull(PledgeCalculator.sellPledgeError(0.0, 5000.0, 5000.0))
        assertNull(PledgeCalculator.sellPledgeError(2000.0, 5000.0, 3000.0))
        assertEquals(true, PledgeCalculator.sellPledgeError(2000.0, 5000.0, 3001.0) != null)
        assertEquals(true, PledgeCalculator.sellPledgeError(5000.0, 5000.0, 1.0) != null)
    }
}
