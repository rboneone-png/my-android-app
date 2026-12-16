package com.rboneone.stockrecord.domain

import com.rboneone.stockrecord.data.Dividend
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.SellLot
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.TradeType

data class Holding(
    val market: Market,
    val symbol: String,
    val name: String,
    val shares: Double,
    /** 目前持股的總成本（含買進手續費） */
    val totalCost: Double,
    /** 已實現損益（扣除手續費與交易稅） */
    val realizedPnl: Double,
    /** 這次持有期間（上次出清之後）領到的現金股利，用來計算成本均 */
    val dividendsSinceOpen: Double = 0.0,
    /** 這檔股票歷來所有現金股利（實際入帳） */
    val dividendIncome: Double = 0.0,
) {
    /** 買均：每股買進成本（含手續費） */
    val avgCost: Double get() = if (shares > 0) totalCost / shares else 0.0
    /** 成本均：扣除持有期間股息後的每股成本 */
    val adjustedAvgCost: Double get() = if (shares > 0) (totalCost - dividendsSinceOpen) / shares else 0.0
    val isOpen: Boolean get() = shares > 0
}

/**
 * 以「買進批次」計算持股成本與已實現損益：每一筆買進是一個批次，賣出時從指定的批次扣除，成本用該批次的買價（含買進手續費）。
 * 沒有指定批次的賣出（舊版本留下的）用先進先出暫代；配股視為成本 0 的批次。
 */
object Portfolio {
    private const val EPSILON = 1e-9

    private sealed interface Event {
        val date: Long
        val order: Int
        val id: Long
    }

    // 同一天：先股利、再買進、最後賣出（當沖或當天買了又賣不會被算成股數不足）
    private data class TradeEvent(val trade: Trade) : Event {
        override val date get() = trade.date
        override val order get() = if (trade.type == TradeType.BUY) 1 else 2
        override val id get() = trade.id
    }

    // 同一天先算股利再算買賣：發放日當天出清，股利仍屬於這次持有
    private data class DividendEvent(val dividend: Dividend) : Event {
        override val date get() = dividend.date
        override val order get() = 0
        override val id get() = dividend.id
    }

    fun build(trades: List<Trade>, dividends: List<Dividend> = emptyList(), sellLots: List<SellLot> = emptyList()): List<Holding> {
        val keys = (trades.map { it.market to it.symbol } + dividends.map { it.market to it.symbol }).distinct()
        return keys.map { (market, symbol) ->
            buildOne(
                market,
                symbol,
                trades.filter { it.market == market && it.symbol == symbol },
                dividends.filter { it.market == market && it.symbol == symbol },
                sellLots,
            ).holding
        }.sortedWith(compareBy({ it.market }, { it.symbol }))
    }

    /** 列出每一筆賣出實現的損益（依買進批次的成本），依日期排序 */
    fun realizedEvents(trades: List<Trade>, dividends: List<Dividend> = emptyList(), sellLots: List<SellLot> = emptyList()): List<RealizedEvent> {
        val events = mutableListOf<RealizedEvent>()
        val keys = trades.map { it.market to it.symbol }.distinct()
        for ((market, symbol) in keys) {
            events += buildOne(
                market,
                symbol,
                trades.filter { it.market == market && it.symbol == symbol },
                dividends.filter { it.market == market && it.symbol == symbol },
                sellLots,
            ).events
        }
        return events.sortedWith(compareBy({ it.date }, { it.symbol }))
    }

    /** 還沒指定買進批次的賣出（舊版本留下的，或指定的批次已經對不上），回傳賣出交易的編號 */
    fun unspecifiedSells(trades: List<Trade>, dividends: List<Dividend>, sellLots: List<SellLot>): Set<Long> =
        realizedEvents(trades, dividends, sellLots).filter { !it.specified }.map { it.sellId }.toSet()

    /** 一個還沒賣掉的買進批次（[buyId] 為負數代表配股） */
    data class OpenLot(val buyId: Long, val date: Long, val price: Double, val shares: Double, val unitCost: Double)

    /**
     * 某檔股票目前還沒賣掉的買進批次（依日期由舊到新），可排除一筆賣出（編輯那筆賣出時，它自己選的批次要算回來）。
     * 用來讓使用者選擇「要賣哪一批」。
     */
    fun openLots(
        trades: List<Trade>,
        dividends: List<Dividend>,
        sellLots: List<SellLot>,
        market: Market,
        symbol: String,
        excludeSellId: Long = 0,
        /** true＝網格買進的批次；false＝一般持股（賣出只能賣同一邊的批次） */
        grid: Boolean = false,
    ): List<OpenLot> =
        buildOne(
            market, symbol,
            trades.filter { it.market == market && it.symbol == symbol && it.id != excludeSellId },
            dividends.filter { it.market == market && it.symbol == symbol },
            sellLots.filter { it.sellId != excludeSellId },
        ).lots.filter { it.shares > EPSILON && it.grid == grid }
            .map { OpenLot(it.id, it.date, it.price, it.shares, it.unitCost) }
            .sortedWith(compareBy({ it.date }, { it.buyId }))

    private class Lot(val id: Long, val date: Long, val price: Double, var shares: Double, val unitCost: Double, val grid: Boolean = false)

    private class Built(val holding: Holding, val events: List<RealizedEvent>, val lots: List<Lot>)

    private fun buildOne(
        market: Market,
        symbol: String,
        trades: List<Trade>,
        dividends: List<Dividend>,
        sellLots: List<SellLot>,
    ): Built {
        var shares = 0.0
        var realized = 0.0
        var dividendsSinceOpen = 0.0
        var dividendIncome = 0.0
        val lots = mutableListOf<Lot>()
        val realizedOut = mutableListOf<RealizedEvent>()
        val bySell = sellLots.groupBy { it.sellId }
        val events = (trades.map { TradeEvent(it) } + dividends.map { DividendEvent(it) })
            .sortedWith(compareBy({ it.date }, { it.order }, { it.id }))
        for (e in events) {
            when (e) {
                is DividendEvent -> {
                    val d = e.dividend
                    dividendIncome += d.netCash
                    if (shares > EPSILON) dividendsSinceOpen += d.netCash
                    // 股票股利：股數增加、成本 0 的批次（總成本不變）
                    if (d.stockShares > EPSILON) lots += Lot(-d.id, d.date, 0.0, d.stockShares, 0.0)
                    shares += d.stockShares
                }
                is TradeEvent -> {
                    val t = e.trade
                    when (t.type) {
                        TradeType.BUY -> {
                            shares += t.shares
                            lots += Lot(t.id, t.date, t.price, t.shares, if (t.shares > 0) (t.amount + t.fee) / t.shares else 0.0, t.grid)
                        }
                        TradeType.SELL -> {
                            // 指定的批次要全部對得上（批次存在、剩餘股數夠、合計等於賣出股數）才採用，否則先進先出
                            val picked = bySell[t.id].orEmpty()
                            val specified = picked.isNotEmpty() && run {
                                val sum = picked.sumOf { it.shares }
                                Math.abs(sum - t.shares) < 1e-6 &&
                                    picked.groupBy { it.buyId }.all { (id, list) ->
                                        val lot = lots.firstOrNull { it.id == id }
                                        lot != null && lot.date <= t.date && lot.grid == t.grid && list.sumOf { it.shares } <= lot.shares + 1e-6
                                    }
                            }
                            var costOut = 0.0
                            if (specified) {
                                for (p in picked) {
                                    val lot = lots.first { it.id == p.buyId }
                                    lot.shares -= p.shares
                                    costOut += p.shares * lot.unitCost
                                }
                            } else {
                                var need = t.shares
                                // 網格與一般持股各自一個池子：先賣同一池子最早的批次，不夠才動用另一池
                                for (lot in lots.sortedWith(compareBy({ it.grid != t.grid }, { it.date }, { it.id }))) {
                                    if (need <= EPSILON) break
                                    if (lot.shares <= EPSILON) continue
                                    val take = minOf(lot.shares, need)
                                    lot.shares -= take
                                    costOut += take * lot.unitCost
                                    need -= take
                                }
                            }
                            val pnl = t.amount - t.fee - t.tax - costOut
                            realized += pnl
                            realizedOut += RealizedEvent(t.date, market, symbol, t.name, t.shares, t.price, costOut, pnl, t.id, specified)
                            shares -= t.shares
                            if (shares < EPSILON) {
                                shares = 0.0
                                lots.clear()
                                dividendsSinceOpen = 0.0
                            }
                        }
                    }
                }
            }
        }
        val cost = lots.sumOf { it.shares * it.unitCost }
        val name = (trades.map { it.date to it.name } + dividends.map { it.date to it.name })
            .sortedBy { it.first }
            .lastOrNull { it.second.isNotBlank() }?.second ?: symbol
        return Built(Holding(market, symbol, name, shares, cost, realized, dividendsSinceOpen, dividendIncome), realizedOut, lots)
    }

    /**
     * 逐日檢查股數：任何一天的賣出股數超過當天可賣的股數（之前持有 + 當天買進 + 配股），
     * 回傳第一個不足的日子；沒有問題回傳 null。補登過去日期的賣出時，只看「總持股夠不夠」會漏掉。
     */
    fun firstShortage(
        trades: List<Trade>,
        dividends: List<Dividend>,
        market: Market,
        symbol: String,
        /** 網格與一般持股各自檢查：網格賣出只和網格買進比；配股算在一般持股 */
        grid: Boolean = false,
    ): ShareShortage? {
        val ts = trades.filter { it.market == market && it.symbol == symbol && it.grid == grid }
        val ds = if (grid) emptyList() else dividends.filter { it.market == market && it.symbol == symbol }
        var balance = 0.0
        for (day in (ts.map { it.date } + ds.map { it.date }).distinct().sorted()) {
            val bought = ts.filter { it.date == day && it.type == TradeType.BUY }.sumOf { it.shares }
            val stock = ds.filter { it.date == day }.sumOf { it.stockShares }
            val sold = ts.filter { it.date == day && it.type == TradeType.SELL }.sumOf { it.shares }
            val available = balance + bought + stock
            if (sold > available + EPSILON) return ShareShortage(day, maxOf(available, 0.0), sold)
            balance = available - sold
        }
        return null
    }

    /** 計算某檔股票目前持有股數（含配股），可排除正在編輯的那筆交易 */
    fun sharesHeld(
        trades: List<Trade>,
        market: Market,
        symbol: String,
        excludeId: Long = 0,
        dividends: List<Dividend> = emptyList(),
    ): Double =
        trades.filter { it.market == market && it.symbol == symbol && it.id != excludeId }
            .sumOf { if (it.type == TradeType.BUY) it.shares else -it.shares } +
            dividends.filter { it.market == market && it.symbol == symbol }.sumOf { it.stockShares }

    /** 某一天收盤後持有的股數 */
    fun sharesOn(trades: List<Trade>, dividends: List<Dividend>, date: Long): Double =
        trades.filter { it.date <= date }.sumOf { if (it.type == TradeType.BUY) it.shares else -it.shares } +
            dividends.filter { it.date <= date }.sumOf { it.stockShares }
}

/** 某一天賣出的股數超過當天可賣的股數 */
data class ShareShortage(
    /** LocalDate.toEpochDay() */
    val date: Long,
    /** 當天可賣的股數（之前持有 + 當天買進 + 配股） */
    val available: Double,
    /** 當天賣出的股數合計 */
    val sold: Double,
)

/** 一筆賣出的已實現損益 */
data class RealizedEvent(
    val date: Long,
    val market: Market,
    val symbol: String,
    val name: String,
    val shares: Double,
    val price: Double,
    /** 賣出部分的成本（依賣掉的買進批次） */
    val cost: Double,
    /** 已實現損益（扣除手續費與交易稅） */
    val pnl: Double,
    /** 這筆賣出的交易編號 */
    val sellId: Long = 0,
    /** 是否已指定買進批次（false = 先進先出暫代） */
    val specified: Boolean = true,
)
