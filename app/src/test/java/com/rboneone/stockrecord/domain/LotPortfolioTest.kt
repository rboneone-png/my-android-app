package com.rboneone.stockrecord.domain

import com.rboneone.stockrecord.data.Dividend
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.SellLot
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.TradeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LotPortfolioTest {
    private fun t(id: Long, type: TradeType, date: Long, shares: Double, price: Double, fee: Double = 0.0, tax: Double = 0.0) =
        Trade(id, Market.TW, "2330", "台積電", type, date, shares, price, fee, tax)

    // 三批買進：1 號 1000 股 @100、2 號 1000 股 @120、3 號 1000 股 @80（都沒手續費）
    private val buys = listOf(
        t(1, TradeType.BUY, 1, 1000.0, 100.0),
        t(2, TradeType.BUY, 2, 1000.0, 120.0),
        t(3, TradeType.BUY, 3, 1000.0, 80.0),
    )

    @Test fun specifiedLot_usesThatLotsCost() {
        val sell = t(10, TradeType.SELL, 5, 1000.0, 110.0)
        // 指定賣掉 2 號批次（買價 120）→ 虧 10,000；剩下 1、3 號批次成本 180,000
        val lots = listOf(SellLot(1, 10, 2, 1000.0))
        val h = Portfolio.build(buys + sell, emptyList(), lots).single()
        assertEquals(-10_000.0, h.realizedPnl, 1e-6)
        assertEquals(2000.0, h.shares, 0.0)
        assertEquals(180_000.0, h.totalCost, 1e-6)
        val e = Portfolio.realizedEvents(buys + sell, emptyList(), lots).single()
        assertTrue(e.specified)
        assertEquals(120_000.0, e.cost, 1e-6)
    }

    @Test fun unspecifiedSell_fallsBackToFifo_andIsFlagged() {
        val sell = t(10, TradeType.SELL, 5, 1000.0, 110.0)
        val e = Portfolio.realizedEvents(buys + sell).single()
        assertEquals(false, e.specified)
        assertEquals(100_000.0, e.cost, 1e-6)             // 最早的 1 號批次
        assertEquals(setOf(10L), Portfolio.unspecifiedSells(buys + sell, emptyList(), emptyList()))
    }

    @Test fun multipleLots_andPartialLot() {
        val sell = t(10, TradeType.SELL, 5, 1500.0, 100.0)
        // 3 號批次全部（1000 股 @80）＋ 1 號批次 500 股（@100）
        val lots = listOf(SellLot(1, 10, 3, 1000.0), SellLot(2, 10, 1, 500.0))
        val h = Portfolio.build(buys + sell, emptyList(), lots).single()
        // 成本 80,000 + 50,000 = 130,000；收入 150,000 → 賺 20,000
        assertEquals(20_000.0, h.realizedPnl, 1e-6)
        // 剩 1 號 500 股（50,000）＋ 2 號 1000 股（120,000）
        assertEquals(1500.0, h.shares, 0.0)
        assertEquals(170_000.0, h.totalCost, 1e-6)
    }

    @Test fun invalidAllocation_fallsBackToFifo() {
        val sell = t(10, TradeType.SELL, 5, 1000.0, 110.0)
        // 合計 500 股，和賣出的 1000 股對不上；批次 99 不存在
        assertEquals(false, Portfolio.realizedEvents(buys + sell, emptyList(), listOf(SellLot(1, 10, 2, 500.0))).single().specified)
        assertEquals(false, Portfolio.realizedEvents(buys + sell, emptyList(), listOf(SellLot(1, 10, 99, 1000.0))).single().specified)
    }

    @Test fun openLots_listUnsoldBatches_andExcludeEditedSell() {
        val sell = t(10, TradeType.SELL, 5, 1000.0, 110.0)
        val lots = listOf(SellLot(1, 10, 2, 1000.0))
        val open = Portfolio.openLots(buys + sell, emptyList(), lots, Market.TW, "2330")
        assertEquals(listOf(1L, 3L), open.map { it.buyId })
        // 編輯這筆賣出時，它自己選的 2 號批次要算回來
        val editing = Portfolio.openLots(buys + sell, emptyList(), lots, Market.TW, "2330", excludeSellId = 10)
        assertEquals(listOf(1L, 2L, 3L), editing.map { it.buyId })
        assertEquals(120.0, editing[1].unitCost, 1e-9)
    }

    @Test fun stockDividend_isZeroCostLot() {
        val d = Dividend(7, Market.TW, "2330", "台積電", 4, 0.0, 0.0, 0.0, 100.0, "")
        val h = Portfolio.build(listOf(t(1, TradeType.BUY, 1, 1000.0, 100.0)), listOf(d)).single()
        assertEquals(1100.0, h.shares, 0.0)
        assertEquals(100_000.0, h.totalCost, 1e-6)
        // 指定賣掉配股那一批：成本 0
        val sell = t(10, TradeType.SELL, 6, 100.0, 50.0)
        val e = Portfolio.realizedEvents(listOf(t(1, TradeType.BUY, 1, 1000.0, 100.0), sell), listOf(d), listOf(SellLot(1, 10, -7, 100.0))).single()
        assertTrue(e.specified); assertEquals(0.0, e.cost, 1e-9)
    }

    // 網格與一般持股各自一個池子
    private fun g(id: Long, type: TradeType, date: Long, shares: Double, price: Double) =
        t(id, type, date, shares, price).copy(grid = true)

    @Test fun gridSell_usesGridLots_andNormalSellUsesNormalLots() {
        val all = listOf(
            t(1, TradeType.BUY, 1, 1000.0, 100.0),       // 一般
            g(2, TradeType.BUY, 2, 1000.0, 80.0),        // 網格
            g(3, TradeType.SELL, 5, 1000.0, 90.0),       // 網格賣出：只賣網格那批（成本 80,000）
            t(4, TradeType.SELL, 6, 500.0, 110.0),       // 一般賣出：賣一般那批（成本 @100）
        )
        val events = Portfolio.realizedEvents(all).associateBy { it.sellId }
        assertEquals(10_000.0, events.getValue(3).pnl, 1e-6)
        assertEquals(5_000.0, events.getValue(4).pnl, 1e-6)
        val h = Portfolio.build(all).single()
        assertEquals(500.0, h.shares, 0.0)
        assertEquals(50_000.0, h.totalCost, 1e-6)
        // 網格分頁只看網格買賣
        val grid = Portfolio.build(all.filter { it.grid }).single()
        assertEquals(0.0, grid.shares, 0.0)
        assertEquals(10_000.0, grid.realizedPnl, 1e-6)
    }

    @Test fun openLots_andShortage_arePerPool() {
        val all = listOf(t(1, TradeType.BUY, 1, 1000.0, 100.0), g(2, TradeType.BUY, 2, 1000.0, 80.0))
        assertEquals(listOf(1L), Portfolio.openLots(all, emptyList(), emptyList(), Market.TW, "2330", grid = false).map { it.buyId })
        assertEquals(listOf(2L), Portfolio.openLots(all, emptyList(), emptyList(), Market.TW, "2330", grid = true).map { it.buyId })
        // 一般賣出 1500 股：一般池只有 1000 股 → 不足；網格池一樣只有 1000 股
        val sell = t(3, TradeType.SELL, 5, 1500.0, 90.0)
        assertEquals(true, Portfolio.firstShortage(all + sell, emptyList(), Market.TW, "2330", grid = false) != null)
        assertEquals(null, Portfolio.firstShortage(all + sell.copy(grid = true, shares = 1000.0), emptyList(), Market.TW, "2330", grid = true))
    }
}
