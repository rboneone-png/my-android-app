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
        assertEquals(listOf(10.0, 20.0, 30.0, 40.0, 50.0), levels.map { it.dropPct })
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

    // 高點 100：P1=90 P2=80 P3=70 P4=60 P5=50
    @Test fun spider_firstTime_anchorsToNearestLevel() {
        // 現價 85 離 P1(90) 與 P2(80) 一樣近 → 取較近者；84 較近 P2(80)? 84→80 差 4、→90 差 6 → P2
        assertEquals(HighWatch.SpiderStep(80.0, null), HighWatch.spiderStep(null, 84.0, 100.0))
        assertEquals(HighWatch.SpiderStep(90.0, null), HighWatch.spiderStep(null, 88.0, 100.0))
        // 高於 P1、低於 P5 也取最近的
        assertEquals(HighWatch.SpiderStep(90.0, null), HighWatch.spiderStep(null, 99.0, 100.0))
        assertEquals(HighWatch.SpiderStep(50.0, null), HighWatch.spiderStep(null, 30.0, 100.0))
        // 缺資料：還沒有基準價
        assertEquals(HighWatch.SpiderStep(null, null), HighWatch.spiderStep(null, null, 100.0))
        assertEquals(HighWatch.SpiderStep(null, null), HighWatch.spiderStep(null, 85.0, null))
    }

    @Test fun spider_walksLadderAndResetsAnchor() {
        // 基準 P3(70)：漲到 80.5 → 到達 P2（賣點），基準換成 80
        var s = HighWatch.spiderStep(70.0, 80.5, 100.0)
        assertEquals(80.0, s.anchor!!, 1e-9)
        assertEquals("P2", s.signal!!.level.label); assertEquals(true, s.signal!!.up)
        // 在 P2 附近來回（79、80.5）都不再通知
        assertEquals(null, HighWatch.spiderStep(s.anchor, 79.0, 100.0).signal)
        assertEquals(null, HighWatch.spiderStep(s.anchor, 80.5, 100.0).signal)
        // 繼續漲到 90 → 通知 P1，基準換成 90
        s = HighWatch.spiderStep(s.anchor, 90.2, 100.0)
        assertEquals("P1", s.signal!!.level.label); assertEquals(90.0, s.anchor!!, 1e-9)
        // 回頭下跌：到 80 才通知 P2（買點），在 85 不通知
        assertEquals(null, HighWatch.spiderStep(s.anchor, 85.0, 100.0).signal)
        val d = HighWatch.spiderStep(s.anchor, 79.9, 100.0)
        assertEquals("P2", d.signal!!.level.label); assertEquals(false, d.signal!!.up)
    }

    @Test fun spider_gapSkipsToFarthestLevel() {
        // 基準 P1(90)，一次跌到 58（穿過 P2、P3、P4）→ 只通知最遠的 P4
        val s = HighWatch.spiderStep(90.0, 58.0, 100.0)
        assertEquals("P4", s.signal!!.level.label); assertEquals(false, s.signal!!.up)
        assertEquals(60.0, s.anchor!!, 1e-9)
        // 沒有最高價：不動作
        assertEquals(HighWatch.SpiderStep(90.0, null), HighWatch.spiderStep(90.0, 58.0, null))
    }

    @Test fun dropLevels_customCountAndStep() {
        val l = HighWatch.dropLevels(200.0, 3, 15.0)
        assertEquals(listOf("P1", "P2", "P3"), l.map { it.label })
        assertEquals(listOf(15.0, 30.0, 45.0), l.map { it.dropPct })
        assertEquals(170.0, l[0].price, 1e-9); assertEquals(110.0, l[2].price, 1e-9)
        // 小數百分比；格數太多時價格 ≤ 0 的略過
        assertEquals(97.5, HighWatch.dropLevels(100.0, 1, 2.5)[0].price, 1e-9)
        assertEquals(9, HighWatch.dropLevels(100.0, 10, 10.0).size)
    }

    @Test fun levelSettingsError_validatesInput() {
        assertNull(HighWatch.levelSettingsError(5, 10.0))
        assertNull(HighWatch.levelSettingsError(20, 4.0))
        assertEquals(true, HighWatch.levelSettingsError(0, 10.0) != null)
        assertEquals(true, HighWatch.levelSettingsError(21, 1.0) != null)
        assertEquals(true, HighWatch.levelSettingsError(5, 0.0) != null)
        assertEquals(true, HighWatch.levelSettingsError(5, 51.0) != null)
        assertEquals(true, HighWatch.levelSettingsError(10, 10.0) != null)   // 最後一格 100%
        assertEquals(true, HighWatch.levelSettingsError(null, 10.0) != null)
    }

    @Test fun spider_usesCustomLevels() {
        // 高點 100、3 格、每格 20%：P1=80 P2=60 P3=40；基準 60，漲到 81 → 到達 P1
        val s = HighWatch.spiderStep(60.0, 81.0, 100.0, 3, 20.0)
        assertEquals("P1", s.signal!!.level.label); assertEquals(80.0, s.anchor!!, 1e-9)
        assertEquals(60.0, HighWatch.spiderStep(null, 58.0, 100.0, 3, 20.0).anchor!!, 1e-9)
    }

    @Test fun currentLevel_isDeepestReachedLevel() {
        val levels = HighWatch.dropLevels(100.0)   // 90 80 70 60 50
        assertEquals(null, HighWatch.currentLevel(95.0, levels))
        assertEquals("P1", HighWatch.currentLevel(90.0, levels)!!.label)
        assertEquals("P1", HighWatch.currentLevel(85.0, levels)!!.label)
        assertEquals("P2", HighWatch.currentLevel(79.0, levels)!!.label)
        assertEquals("P5", HighWatch.currentLevel(10.0, levels)!!.label)
        assertEquals(null, HighWatch.currentLevel(null, levels))
    }

    @Test fun spiderView_matchesNotificationLogic() {
        val levels = HighWatch.dropLevels(100.0)   // 90 80 70 60 50
        val v = HighWatch.spiderView(80.0, levels)!!
        assertEquals("P2", v.here.label); assertEquals("P1", v.sell!!.label); assertEquals("P3", v.buy!!.label)
        // 最上、最下沒有更遠的技術點
        assertEquals(null, HighWatch.spiderView(90.0, levels)!!.sell)
        assertEquals(null, HighWatch.spiderView(50.0, levels)!!.buy)
        // 基準價與通知的下一步一致：往上到賣點、往下到買點都會通知
        assertEquals("P1", HighWatch.spiderStep(80.0, 90.5, 100.0).signal!!.level.label)
        assertEquals("P3", HighWatch.spiderStep(80.0, 69.5, 100.0).signal!!.level.label)
        assertEquals(null, HighWatch.spiderView(null, levels))
    }
}
