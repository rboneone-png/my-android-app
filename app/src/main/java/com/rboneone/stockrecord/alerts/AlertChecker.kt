package com.rboneone.stockrecord.alerts

import com.rboneone.stockrecord.StockApp
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.Pledge
import com.rboneone.stockrecord.data.Quote
import com.rboneone.stockrecord.domain.PledgeCalculator
import com.rboneone.stockrecord.domain.PledgeLevel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 檢查股價通知條件，符合時發出通知；同一條件每個交易日只通知一次 */
class AlertChecker(private val app: StockApp) {

    /** refresh = true 時先抓最新報價（背景檢查用）；App 內已經刷新過時傳 false */
    suspend fun check(userId: String, refresh: Boolean): Int {
        val db = app.database(userId)
        // 先做到期的股票分割調整，通知與質押維持率才用得到分割後的股數與價格
        com.rboneone.stockrecord.data.SplitApplier.applyDue(db, LocalDate.now().toEpochDay())
        val alerts = db.alertDao().getEnabled()
        val pledges = db.pledgeDao().getAll()
        val spider = app.settings(userId).spiderNotify.value
        val highs = if (spider) db.highWatchDao().getAll() else emptyList()
        if (alerts.isEmpty() && pledges.isEmpty() && highs.isEmpty()) return 0
        if (refresh) {
            val stocks = alerts.map { it.market to it.symbol } + pledges.map { Market.TW to it.symbol } +
                highs.map { it.market to it.symbol }
            app.marketRepository(userId).refreshQuotes(stocks.distinct())
        }
        val quotes = db.marketDao().getQuotes().associateBy { it.market to it.symbol }
        val multiUser = app.accountStore.accounts.value.size > 1
        val username = app.accountStore.find(userId)?.username
        var count = 0
        for (alert in alerts) {
            val q = quotes[alert.market to alert.symbol] ?: continue
            val day = tradingDay(q)
            if (alert.lastTriggeredDay == day) continue
            if (!alert.isTriggered(q.price, q.previousClose)) continue
            val change = q.price - q.previousClose
            val pct = change / q.previousClose * 100
            val sign = if (change > 0) "+" else ""
            val title = "${alert.name} ${alert.symbol} ${alert.conditionText()}"
            val text = buildString {
                append("現價 ${"%,.2f".format(q.price)}，漲跌 $sign${"%,.2f".format(change)}（$sign${"%.2f".format(pct)}%）")
                if (multiUser && username != null) append("\n帳號：$username")
            }
            AlertNotifier.notify(app, "$userId/${alert.id}".hashCode(), title, text)
            db.alertDao().markTriggered(alert.id, day)
            count++
        }
        if (checkPledges(userId, pledges, quotes, if (multiUser) username else null)) count++
        count += checkSpider(userId, highs, quotes, if (multiUser) username else null)
        return count
    }

    /**
     * 蛛網投資通知：股票漲跌清單裡，今天上漲且剛高於某個技術點、或今天下跌且剛低於某個技術點時，即時通知一次
     * （同一檔、同一技術點、同一方向，每個交易日只通知一次）。還沒抓到 2 年最高價的股票略過。
     */
    private fun checkSpider(
        userId: String,
        items: List<com.rboneone.stockrecord.data.HighWatchItem>,
        quotes: Map<Pair<Market, String>, Quote>,
        username: String?,
    ): Int {
        var count = 0
        val settings = app.settings(userId)
        for (item in items) {
            val q = quotes[item.market to item.symbol] ?: continue
            val high = com.rboneone.stockrecord.domain.HighWatch.effectiveHigh(item.highPrice, q.price)
            val day = tradingDay(q)
            for (c in com.rboneone.stockrecord.domain.HighWatch.crossings(high, q.price, q.previousClose)) {
                val key = "${item.id}|${c.level.label}|${if (c.up) "U" else "D"}|$day"
                if (key in settings.spiderSent(day)) continue
                val change = q.price - q.previousClose
                val pct = change / q.previousClose * 100
                val sign = if (change > 0) "+" else ""
                val title = "蛛網通知：${item.name} ${item.symbol} ${if (c.up) "上漲，剛高於" else "下跌，剛低於"}${c.level.label}"
                val text = buildString {
                    append("${c.level.label}（2 年最高點下跌 ${c.level.dropPct}%）股價 ${"%,.2f".format(c.level.price)}，")
                    append("現價 ${"%,.2f".format(q.price)}，今日 $sign${"%,.2f".format(change)}（$sign${"%.2f".format(pct)}%）")
                    if (username != null) append("\n帳號：$username")
                }
                AlertNotifier.notify(app, key.hashCode(), title, text)
                settings.addSpiderSent(key, day)
                count++
            }
        }
        return count
    }

    /** 質押維持率低於 175% 時通知，每個交易日最多一次 */
    private fun checkPledges(
        userId: String,
        pledges: List<Pledge>,
        quotes: Map<Pair<Market, String>, Quote>,
        username: String?,
    ): Boolean {
        if (pledges.isEmpty()) return false
        val view = PledgeCalculator.build(pledges, quotes, portfolio = null)
        val ratio = view.ratio ?: return false
        if (PledgeCalculator.level(ratio) != PledgeLevel.DANGER) return false
        val day = pledges.mapNotNull { quotes[Market.TW to it.symbol] }.maxOfOrNull { tradingDay(it) } ?: return false
        val settings = app.settings(userId)
        if (settings.pledgeAlertDay == day) return false
        val text = buildString {
            append("目前質押維持率 ${"%.1f".format(ratio)}%，")
            append("質押總市值 ${"%,.0f".format(view.totalMarketValue)}，質借總金額 ${"%,.0f".format(view.totalAmount)}")
            if (username != null) append("\n帳號：$username")
        }
        AlertNotifier.notify(app, "$userId/pledge".hashCode(), "質押維持率低於 ${PledgeCalculator.DANGER_RATIO.toInt()}%", text)
        settings.pledgeAlertDay = day
        return true
    }

    /** 背景工作：檢查所有帳號 */
    suspend fun checkAll() {
        app.accountStore.accounts.value.forEach { runCatching { check(it.id, refresh = true) } }
    }

    companion object {
        fun zone(market: Market): ZoneId = Quote.zone(market)

        /** 報價所屬的交易日（交易所當地日期） */
        fun tradingDay(q: Quote): Long = q.tradingDay()
    }
}
