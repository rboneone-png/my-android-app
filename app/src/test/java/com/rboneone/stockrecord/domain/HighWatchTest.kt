package com.rboneone.stockrecord.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighWatchTest {
    @Test
    fun ratio_isPriceOverHigh() {
        assertEquals(80.0, HighWatch.ratio(160.0, 200.0)!!, 1e-9)
        assertNull(HighWatch.ratio(null, 200.0))
        assertNull(HighWatch.ratio(160.0, null))
        assertNull(HighWatch.ratio(160.0, 0.0))
    }

    @Test
    fun effectiveHigh_usesPriceWhenNewHigh() {
        assertEquals(200.0, HighWatch.effectiveHigh(200.0, 150.0)!!, 0.0)
        assertEquals(210.0, HighWatch.effectiveHigh(200.0, 210.0)!!, 0.0)
        assertEquals(200.0, HighWatch.effectiveHigh(200.0, null)!!, 0.0)
        // 還沒抓到最高價時不用現價代替
        assertNull(HighWatch.effectiveHigh(null, 150.0))
        assertEquals(100.0, HighWatch.ratio(210.0, HighWatch.effectiveHigh(200.0, 210.0))!!, 1e-9)
    }

    @Test fun dropLevelsAreHighTimesOneMinusDrop() {
        val levels = HighWatch.dropLevels(200.0)
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5"), levels.map { it.label })
        assertEquals(listOf(10, 20, 30, 40, 50), levels.map { it.dropPct })
        assertEquals(listOf(180.0, 160.0, 140.0, 120.0, 100.0), levels.map { it.price })
    }

    @Test fun dropLevelsUseEffectiveHighWhenPriceMakesNewHigh() {
        // 現價 250 創新高，技術點以 250 計
        val levels = HighWatch.dropLevels(HighWatch.effectiveHigh(200.0, 250.0))
        assertEquals(225.0, levels.first().price, 1e-9)
        assertEquals(125.0, levels.last().price, 1e-9)
    }

    @Test fun dropLevelsEmptyWithoutHigh() {
        assertEquals(emptyList<HighWatch.DropLevel>(), HighWatch.dropLevels(null))
        assertEquals(emptyList<HighWatch.DropLevel>(), HighWatch.dropLevels(0.0))
    }

    @Test fun splitAdjustedHigh_dividesUnadjustedBars() {
        // 1:5 分割，Yahoo 只調整了 11/9 之後；之前的最高價 120 還是分割前的價格
        val bars = listOf(
            HighBar(1, 118.0, 115.0, 1_000), HighBar(2, 120.0, 118.0, 1_200), HighBar(3, 119.0, 116.0, 900),
            HighBar(4, 24.0, 23.0, 5_000), HighBar(5, 24.4, 23.5, 5_200),
        )
        val h = HighWatch.splitAdjustedHigh(bars)!!
        assertEquals(24.4, h.price, 1e-9)
        assertEquals(5L, h.date)
    }

    @Test fun splitAdjustedHigh_keepsRealCrashAndAdjustedData() {
        // 一天跌 50% 但成交量沒有跟著放大成倍數 → 不是分割
        val crash = listOf(HighBar(1, 100.0, 98.0, 1_000), HighBar(2, 50.0, 49.0, 1_100))
        assertEquals(100.0, HighWatch.splitAdjustedHigh(crash)!!.price, 1e-9)
        // 整份都已調整：沒有斷層
        val ok = listOf(HighBar(1, 24.0, 23.0, 5_000), HighBar(2, 25.0, 24.0, 5_100))
        assertEquals(25.0, HighWatch.splitAdjustedHigh(ok)!!.price, 1e-9)
        assertNull(HighWatch.splitAdjustedHigh(emptyList()))
    }

    @Test fun splitAdjustedHigh_multipleAndReverse() {
        // 兩次分割（2 倍、5 倍）：最早的價格要 ÷ 10
        val two = listOf(
            HighBar(1, 500.0, 490.0, 100), HighBar(2, 250.0, 245.0, 200), HighBar(3, 50.0, 49.0, 1_000),
        )
        assertEquals(50.0, HighWatch.splitAdjustedHigh(two)!!.price, 1e-9)
        // 反向分割 5:1，之前的價格 × 5
        val rev = listOf(HighBar(1, 10.0, 9.8, 5_000), HighBar(2, 50.0, 49.0, 1_000))
        assertEquals(50.0, HighWatch.splitAdjustedHigh(rev)!!.price, 1e-9)
    }

    private val L = 80.0
    private val B = 0.02   // 緩衝 2%：上線 81.6、下線 78.4

    @Test fun spider_firstTime_notifiesOnlyWhenCrossedToday() {
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.ABOVE, true), HighWatch.spiderStep(null, 83.0, 78.0, L, B))
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.ABOVE, null), HighWatch.spiderStep(null, 83.0, 85.0, L, B))
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.BELOW, false), HighWatch.spiderStep(null, 77.0, 82.0, L, B))
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.BELOW, null), HighWatch.spiderStep(null, 77.0, 75.0, L, B))
    }

    @Test fun spider_insideBuffer_doesNothing() {
        for (p in listOf(80.1, 79.9, 81.0, 79.0)) {
            assertEquals(HighWatch.SpiderStep(HighWatch.Zone.ABOVE, null), HighWatch.spiderStep(HighWatch.Zone.ABOVE, p, 82.0, L, B))
            assertEquals(HighWatch.SpiderStep(null, null), HighWatch.spiderStep(null, p, 78.0, L, B))
        }
    }

    @Test fun spider_hysteresis_noRepeatNearLevel() {
        var s = HighWatch.spiderStep(HighWatch.Zone.BELOW, 82.0, 78.0, L, B)
        assertEquals(true, s.notifyUp)
        s = HighWatch.spiderStep(s.zone, 79.9, 82.0, L, B)
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.ABOVE, null), s)
        s = HighWatch.spiderStep(s.zone, 82.5, 79.9, L, B)
        assertEquals(null, s.notifyUp)
        s = HighWatch.spiderStep(s.zone, 77.0, 82.5, L, B)
        assertEquals(false, s.notifyUp); assertEquals(HighWatch.Zone.BELOW, s.zone)
        assertEquals(null, HighWatch.spiderStep(s.zone, 76.0, 77.0, L, B).notifyUp)
    }

    @Test fun spider_gapAcrossBothLines_andZeroBuffer() {
        assertEquals(true, HighWatch.spiderStep(HighWatch.Zone.BELOW, 90.0, 70.0, L, B).notifyUp)
        assertEquals(true, HighWatch.spiderStep(HighWatch.Zone.BELOW, 80.1, 79.9, L, 0.0).notifyUp)
        assertEquals(false, HighWatch.spiderStep(HighWatch.Zone.ABOVE, 79.9, 80.1, L, 0.0).notifyUp)
        assertEquals(HighWatch.SpiderStep(HighWatch.Zone.ABOVE, null), HighWatch.spiderStep(HighWatch.Zone.ABOVE, null, 80.0, L, B))
    }
}
