package com.rboneone.stockrecord.domain

/** 期間最高價與出現日期（LocalDate.toEpochDay()） */
data class PeriodHigh(val price: Double, val date: Long)

/** 日線：日期、最高價、收盤價、成交量（沒有成交量資料時為 null） */
data class HighBar(val date: Long, val high: Double, val close: Double, val volume: Long?)

object HighWatch {
    /**
     * 找出歷史價格中「沒有調整到」的分割（Yahoo 剛分割完的幾天，歷史價常常只調整一部分），把分界日之前的最高價換成分割後的基準。
     *
     * 判斷：相鄰兩個交易日收盤價差了將近整數倍（≥ 1.8 倍，誤差 6% 內；台股一天最多漲跌 10%，不會這樣），
     * 而且成交量同時往反方向變動將近同樣的倍數（Yahoo 調整後的成交量會 × 倍數）。
     * 下跌＝分割（之前的價格 ÷ 倍數）、上漲＝反向分割（之前的價格 × 倍數）。
     * 回傳調整後的期間最高價（日期與價格）；沒有任何資料時回傳 null。
     */
    fun splitAdjustedHigh(bars: List<HighBar>): PeriodHigh? {
        val sorted = bars.sortedBy { it.date }
        if (sorted.isEmpty()) return null
        val factor = splitFactors(sorted)
        var best: PeriodHigh? = null
        sorted.forEachIndexed { i, bar ->
            val h = bar.high * factor[i]
            if (best == null || h > best!!.price) best = PeriodHigh(h, bar.date)
        }
        return best
    }

    /**
     * 依日期由舊到新排序的日線，回傳每一筆要乘上的調整倍數（分割後的基準為 1；沒調整到的舊價格 ×（1/倍數）；
     * 反向分割則 × 倍數）。判斷方式見 [splitAdjustedHigh]。
     */
    fun splitFactors(sorted: List<HighBar>): DoubleArray {
        val factor = DoubleArray(sorted.size) { 1.0 }
        if (sorted.isEmpty()) return factor
        var acc = 1.0
        for (i in sorted.size - 1 downTo 1) {
            factor[i] = acc
            val n = jumpFactor(sorted[i - 1], sorted[i])
            if (n != null) acc *= n
        }
        factor[0] = acc
        return factor
    }

    /** 前一天 a → 當天 b 之間若是沒調整到的分割，回傳「a 要乘上多少」（分割 1/N、反向分割 N），否則 null */
    private fun jumpFactor(a: HighBar, b: HighBar): Double? {
        if (a.close <= 0 || b.close <= 0) return null
        val down = a.close / b.close
        val up = b.close / a.close
        val isSplit = down >= 1.8
        val ratio = if (isSplit) down else up
        if (ratio < 1.8) return null
        val n = Math.round(ratio).toDouble()
        if (Math.abs(ratio - n) / n > 0.06) return null
        val va = a.volume; val vb = b.volume
        if (va != null && vb != null && va > 0 && vb > 0) {
            val volRatio = if (isSplit) vb.toDouble() / va else va.toDouble() / vb
            if (volRatio < n * 0.7) return null
        }
        return if (isSplit) 1.0 / n else n
    }

    /**
     * 顯示的最高價：網路抓到的期間最高價；盤中現價若更高（創新高）就用現價。
     * 還沒抓到最高價時回傳 null。
     */
    fun effectiveHigh(storedHigh: Double?, price: Double?): Double? =
        storedHigh?.let { if (price != null && price > it) price else it }

    /** 漲跌幅 = 現價 ÷ 最高價 × 100% */
    fun ratio(price: Double?, high: Double?): Double? =
        if (price != null && high != null && high > 0) price / high * 100 else null

    /** 網格通知：到達的技術點，[up] = true 是上漲（賣點）、false 是下跌（買點） */
    data class SpiderSignal(val level: DropLevel, val up: Boolean)

    /** [anchor] 是更新後的基準價（要存起來）；[signal] 不為 null 代表要通知 */
    data class SpiderStep(val anchor: Double?, val signal: SpiderSignal?)

    /**
     * 網格投資通知（逐級追蹤基準價）：
     * - 基準價一開始是「離現價最近的技術點」；之後每次通知，基準價就換成剛到達的技術點。
     * - 現價往上到達基準價上方的技術點（賣點）、或往下到達基準價下方的技術點（買點）時通知一次；
     *   一次跳過好幾個技術點時，只通知最遠的那一個，基準價換成它。
     * - 通知後要繼續走到下一個技術點才會再提醒；在同一個技術點附近來回不會再通知。
     * 還沒有基準價（[anchor] 為 null）時，只把離現價最近的技術點記成基準價，不通知。沒有最高價或現價時不動作。
     */
    fun spiderStep(
        anchor: Double?, price: Double?, high: Double?,
        levelCount: Int = DEFAULT_LEVEL_COUNT, stepPct: Double = DEFAULT_STEP_PCT,
    ): SpiderStep {
        if (price == null || price <= 0) return SpiderStep(anchor, null)
        val levels = dropLevels(high, levelCount, stepPct)
        if (anchor == null) {
            val nearest = levels.minByOrNull { Math.abs(it.price - price) } ?: return SpiderStep(null, null)
            return SpiderStep(nearest.price, null)
        }
        val up = levels.filter { it.price > anchor && it.price <= price }.maxByOrNull { it.price }
        if (up != null) return SpiderStep(up.price, SpiderSignal(up, true))
        val down = levels.filter { it.price < anchor && it.price >= price }.minByOrNull { it.price }
        if (down != null) return SpiderStep(down.price, SpiderSignal(down, false))
        return SpiderStep(anchor, null)
    }

    /** 技術點：P1、P2…依序是從最高點每格下跌 [stepPct]% 的價位（預設 5 格、每格 10% → P1～P5 = 下跌 10%～50%） */
    data class DropLevel(val label: String, val dropPct: Double, val price: Double)

    const val DEFAULT_LEVEL_COUNT = 5
    const val DEFAULT_STEP_PCT = 10.0
    const val MAX_LEVEL_COUNT = 20
    const val MAX_STEP_PCT = 50.0

    /** 技術點格數與每格下跌百分比是否合法；合法時回傳 null，否則回傳說明（最後一格的下跌百分比要小於 100%，股價才大於 0） */
    fun levelSettingsError(count: Int?, stepPct: Double?): String? = when {
        count == null || count < 1 || count > MAX_LEVEL_COUNT -> "技術點格數請輸入 1～$MAX_LEVEL_COUNT 的整數"
        stepPct == null || stepPct <= 0 || stepPct > MAX_STEP_PCT -> "每格下跌百分比請輸入大於 0、最多 ${MAX_STEP_PCT.toInt()} 的數字"
        count * stepPct >= 100 -> "格數 × 每格百分比必須小於 100%（最後一格的股價才會大於 0）"
        else -> null
    }

    /**
     * 現價目前在哪個技術點：已跌到（價格 ≤ 技術點股價）的最深一個技術點；
     * 還沒跌到 P1（現價高於 P1）、或沒有現價時為 null。例：P1=90、P2=80、現價 85 → P1；現價 79 → P2。
     */
    fun currentLevel(price: Double?, levels: List<DropLevel>): DropLevel? =
        if (price == null) null else levels.lastOrNull { it.price >= price }

    /** 網格通知的目前位置：[here] 基準價所在的技術點，[sell] 往上的下一個賣點，[buy] 往下的下一個買點（沒有就是 null） */
    data class SpiderView(val here: DropLevel, val sell: DropLevel?, val buy: DropLevel?)

    /** 依網格通知的基準價，算出目前所在的技術點與下一個賣點、買點（和 [spiderStep] 的判斷一致） */
    fun spiderView(anchor: Double?, levels: List<DropLevel>): SpiderView? {
        if (anchor == null || levels.isEmpty()) return null
        val here = levels.minByOrNull { Math.abs(it.price - anchor) } ?: return null
        return SpiderView(
            here,
            levels.filter { it.price > anchor }.minByOrNull { it.price },
            levels.filter { it.price < anchor }.maxByOrNull { it.price },
        )
    }

    /** 股價 = 最高點 × (1 − 下跌百分比)；還沒有最高價時回傳空清單；價格 ≤ 0 的格子略過 */
    fun dropLevels(high: Double?, count: Int = DEFAULT_LEVEL_COUNT, stepPct: Double = DEFAULT_STEP_PCT): List<DropLevel> =
        if (high == null || high <= 0 || count < 1 || stepPct <= 0) emptyList()
        else (1..count).mapNotNull { i ->
            val pct = Math.round(stepPct * i * 1_000_000) / 1_000_000.0
            val price = high * (100 - pct) / 100.0
            if (price > 0) DropLevel("P$i", pct, price) else null
        }
}
