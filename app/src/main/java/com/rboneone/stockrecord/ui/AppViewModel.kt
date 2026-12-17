package com.rboneone.stockrecord.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.room.withTransaction
import androidx.lifecycle.viewModelScope
import com.rboneone.stockrecord.StockApp
import com.rboneone.stockrecord.auth.Account
import com.rboneone.stockrecord.auth.AuthMethod
import com.rboneone.stockrecord.data.totalHours
import com.rboneone.stockrecord.data.AssetCategory
import com.rboneone.stockrecord.data.CashFlow
import com.rboneone.stockrecord.data.Dividend
import com.rboneone.stockrecord.data.Loan
import com.rboneone.stockrecord.data.SplitApplier
import com.rboneone.stockrecord.data.backupOnChangeActive
import com.rboneone.stockrecord.data.SplitRepair
import com.rboneone.stockrecord.data.StockSplit
import com.rboneone.stockrecord.data.LookupResult
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.Quote
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.rboneone.stockrecord.network.YahooApi
import com.rboneone.stockrecord.data.Pledge
import com.rboneone.stockrecord.data.PriceAlert
import com.rboneone.stockrecord.data.StockCategory
import com.rboneone.stockrecord.data.SyncConfig
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.WatchItem
import com.rboneone.stockrecord.data.HighWatchItem
import com.rboneone.stockrecord.domain.Accounting
import com.rboneone.stockrecord.domain.Clec
import com.rboneone.stockrecord.domain.HighWatch
import com.rboneone.stockrecord.domain.Allocation
import com.rboneone.stockrecord.domain.AssetPoint
import com.rboneone.stockrecord.domain.AssetTrend
import com.rboneone.stockrecord.domain.AllocationView
import com.rboneone.stockrecord.domain.DailyReturns
import com.rboneone.stockrecord.domain.MonthIncome
import com.rboneone.stockrecord.domain.MonthlyIncome
import com.rboneone.stockrecord.export.ExcelExporter
import com.rboneone.stockrecord.export.XlsxWriter
import com.rboneone.stockrecord.domain.Bar
import com.rboneone.stockrecord.domain.FxRates
import com.rboneone.stockrecord.domain.SplitMath
import com.rboneone.stockrecord.domain.DayReturn
import com.rboneone.stockrecord.domain.LiveClose
import com.rboneone.stockrecord.domain.FeeSettings
import com.rboneone.stockrecord.domain.Holding
import com.rboneone.stockrecord.domain.PeriodReturn
import com.rboneone.stockrecord.domain.PledgeCalculator
import com.rboneone.stockrecord.domain.PledgeCandidate
import com.rboneone.stockrecord.domain.PledgeView
import com.rboneone.stockrecord.domain.Portfolio
import com.rboneone.stockrecord.domain.PortfolioView
import com.rboneone.stockrecord.domain.Valuation
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

data class MonthState(
    val market: Market = Market.TW,
    val month: YearMonth = YearMonth.now(),
    val loading: Boolean = false,
    val days: List<DayReturn> = emptyList(),
    val total: PeriodReturn? = null,
    val error: String? = null,
)

data class AssetTrendState(
    val market: Market = Market.TW,
    val loading: Boolean = false,
    val points: List<AssetPoint> = emptyList(),
    val error: String? = null,
)

/** 每個登入的帳號各自一個 ViewModel，資料彼此分開 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as StockApp
    val account: StateFlow<Account?> = app.session

    /** 配色模式（整個 App 共用）：true＝深色模式，預設淺色 */
    val darkTheme: StateFlow<Boolean> = app.darkTheme
    fun setDarkTheme(dark: Boolean) = app.setDarkTheme(dark)
    val swipeNav: StateFlow<Boolean> = app.swipeNav
    fun setSwipeNav(enabled: Boolean) = app.setSwipeNav(enabled)
    val gridGroupByStock: StateFlow<Boolean> = app.gridGroupByStock
    fun setGridGroupByStock(byStock: Boolean) = app.setGridGroupByStock(byStock)
    val screenRotation: StateFlow<Boolean> = app.screenRotation
    fun setScreenRotation(enabled: Boolean) = app.setScreenRotation(enabled)
    private val userId: String = requireNotNull(app.session.value) { "尚未登入" }.id

    private val db = app.database(userId)
    private val tradeDao = db.tradeDao()
    private val dividendDao = db.dividendDao()
    private val categoryDao = db.categoryDao()
    private val alertDao = db.alertDao()
    private val pledgeDao = db.pledgeDao()
    private val watchDao = db.watchDao()
    private val highWatchDao = db.highWatchDao()
    private val cashFlowDao = db.cashFlowDao()
    private val loanDao = db.loanDao()
    private val splitDao = db.stockSplitDao()
    private val sellLotDao = db.sellLotDao()
    private val settingsRepository = app.settings(userId)
    private val marketRepository = app.marketRepository(userId)

    val trades: StateFlow<List<Trade>> = tradeDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dividends: StateFlow<List<Dividend>> = dividendDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 指定賣出批次（哪一筆賣出賣掉哪一筆買進的幾股） */
    val sellLots: StateFlow<List<com.rboneone.stockrecord.data.SellLot>> = sellLotDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 還沒指定買進批次的賣出（舊版本留下的），用先進先出暫代 */
    val unspecifiedSells: StateFlow<Set<Long>> = combine(trades, dividends, sellLots) { t, d, l -> Portfolio.unspecifiedSells(t, d, l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val holdings: StateFlow<List<Holding>> = combine(trades, dividends, sellLots) { t, d, l -> Portfolio.build(t, d, l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<FeeSettings> = settingsRepository.settings
    val refreshSeconds: StateFlow<Int> = settingsRepository.refreshSeconds
    val sync: StateFlow<SyncConfig> = settingsRepository.sync

    val portfolio: StateFlow<PortfolioView?> = combine(
        holdings,
        marketRepository.observeQuotes(),
        marketRepository.observeInfo(),
        settings,
        combine(trades, dividends) { t, d -> t to d },
    ) { holdings, quotes, infos, settings, (trades, dividends) ->
        Valuation.build(
            holdings = holdings,
            quotes = quotes.associateBy { it.market to it.symbol },
            names = infos.associate { (it.market to it.symbol) to it.name },
            settings = settings,
            // 持股日損益與月報酬同一算法：含當天買賣與股利
            trades = trades,
            dividends = dividends,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 網格分頁：只含網格買賣的持股（沒有股利），報價與估值方式同持股 */
    val gridPortfolio: StateFlow<PortfolioView?> = combine(
        trades, sellLots,
        marketRepository.observeQuotes(),
        marketRepository.observeInfo(),
        settings,
    ) { allTrades, lots, quotes, infos, settings ->
        val gridTrades = allTrades.filter { it.grid }
        Valuation.build(
            holdings = Portfolio.build(gridTrades, emptyList(), lots),
            quotes = quotes.associateBy { it.market to it.symbol },
            names = infos.associate { (it.market to it.symbol) to it.name },
            settings = settings,
            trades = gridTrades,
            dividends = emptyList(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // ---- 資產配置 ----

    val categories: StateFlow<Map<Pair<Market, String>, AssetCategory>> = categoryDao.observeAll()
        .map { list -> list.associate { (it.market to it.symbol) to it.category } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val holdingOrder: StateFlow<Map<Market, List<String>>> = settingsRepository.holdingOrder

    // ---- CLEC 退休投資策略 ----
    val clecLivingCost: StateFlow<Double> = settingsRepository.clecLivingCost
    val clecMethod: StateFlow<String> = settingsRepository.clecMethod
    fun setClecLivingCost(amount: Double) = settingsRepository.setClecLivingCost(amount)
    fun setClecMethod(code: String) = settingsRepository.setClecMethod(code)
    // ---- 加減碼策略 ----
    val addonMethod: StateFlow<String> = settingsRepository.addonMethod
    val addonMonths: StateFlow<Double> = settingsRepository.addonMonths
    val addonMonthly: StateFlow<Double> = settingsRepository.addonMonthly
    val addonInvested: StateFlow<Double?> = settingsRepository.addonInvested
    val addonTranches: StateFlow<Double> = settingsRepository.addonTranches
    fun setAddonMethod(code: String) = settingsRepository.setAddonMethod(code)
    fun setAddonMonths(n: Double) = settingsRepository.setAddonMonths(n)
    fun setAddonMonthly(amount: Double) = settingsRepository.setAddonMonthly(amount)
    fun setAddonInvested(amount: Double?) = settingsRepository.setAddonInvested(amount)
    fun setAddonTranches(n: Double) = settingsRepository.setAddonTranches(n)
    val clecOverrides: StateFlow<Clec.Overrides> = settingsRepository.clecOverrides
    fun setClecOverrides(o: Clec.Overrides) = settingsRepository.setClecOverrides(o)

    fun setHoldingOrder(market: Market, symbols: List<String>) = settingsRepository.setHoldingOrder(market, symbols)

    /**
     * 帳務管理的當日可用餘額（台幣），資產配置的「現金」就是它。
     * 用到後面才宣告的資料流，所以用 lazy，第一次使用時才建立。
     */
    private val accountAvailable: Flow<Double> by lazy {
        combine(cashFlows, trades, pledges, dividends, combine(quotes, loans) { q, l -> q to l }) { cashFlows, trades, pledges, dividends, ql ->
            val (quotes, loans) = ql
            val usdTwd = quotes[Market.US to Quote.USD_TWD]?.price
            Accounting.dayAccount(cashFlows, trades, pledges, usdTwd, LocalDate.now().toEpochDay(), dividends, loans)
                .available.toDouble()
        }
    }

    val allocation: StateFlow<AllocationView?> by lazy {
        combine(
            portfolio.filterNotNull(),
            categories,
            accountAvailable,
        ) { view, categories, cash -> Allocation.build(view, categories, cash) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /** 尚未分類的持股數量，持股用來提醒 */
    val uncategorizedCount: StateFlow<Int> = combine(holdings, categories) { holdings, categories ->
        holdings.count { it.isOpen && (it.market to it.symbol) !in categories }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** category 為 null 時清除分類 */
    fun setCategory(market: Market, symbol: String, category: AssetCategory?) {
        viewModelScope.launch {
            if (category == null) categoryDao.delete(market, symbol)
            else categoryDao.upsert(StockCategory(market, symbol, category))
        }
    }

    suspend fun getCategory(market: Market, symbol: String): AssetCategory? = categoryDao.get(market, symbol)?.category

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** 給畫面顯示一次的提示訊息 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var lastRefresh = 0L

    init {
        viewModelScope.launch { applyDueSplits() }
        watchDataChanges()
        // 舊紀錄（升級前、匯入的）補上當時的美元匯率
        viewModelScope.launch { runCatching { backfillFxRates() } }
        val s = sync.value
        if (s.auto && s.autoFileUri != null) app.syncManager.schedule(userId, s.totalHours(), replace = false)
    }

    /** force = false 時，10 秒內不重複更新 */
    fun refreshQuotes(force: Boolean = true, quiet: Boolean = false) {
        if (_refreshing.value) return
        if (!force && System.currentTimeMillis() - lastRefresh < 10_000) return
        viewModelScope.launch {
            _refreshing.value = !quiet
            try {
                applyDueSplits()
                val open = Portfolio.build(tradeDao.getAll(), dividendDao.getAll())
                    .filter { it.isOpen }
                    .map { it.market to it.symbol }
                // 通知清單裡的股票不一定有持有，也一起更新
                val alertStocks = alertDao.getEnabled().map { it.market to it.symbol }
                val pledgeStocks = pledgeDao.getAll().map { Market.TW to it.symbol }
                val watchStocks = watchDao.getAll().map { it.market to it.symbol } +
                    highWatchDao.getAll().map { it.market to it.symbol }
                val result = marketRepository.refreshQuotes((open + alertStocks + pledgeStocks + watchStocks).distinct())
                lastRefresh = System.currentTimeMillis()
                app.alertChecker.check(userId, refresh = false)
                // 自動刷新時不重複跳出錯誤訊息
                if (!quiet) {
                    _message.value = when {
                        result.offline -> "無法連線，顯示的是上次的報價"
                        result.failed.isNotEmpty() -> "部分報價更新失敗：${result.failed.joinToString("、")}"
                        else -> null
                    }
                }
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    // ---- 月報酬 ----

    private val _month = MutableStateFlow(MonthState())
    val month: StateFlow<MonthState> = _month.asStateFlow()
    private var monthJob: Job? = null

    /** 本月資料（交易、歷史日線）；報酬更新時只重算，不重新下載 */
    private class MonthCtx(
        val market: Market,
        val month: YearMonth,
        val trades: List<Trade>,
        val dividends: List<Dividend>,
        val bars: Map<String, List<Bar>>,
        val from: Long,
        val to: Long,
        val error: String?,
    )

    private var monthCtx: MonthCtx? = null

    /** 用最新的即時報價重算本月報酬（歷史日線有延遲，最新一天以即時報價為準） */
    private suspend fun publishMonth() {
        val c = monthCtx ?: return
        val today = LocalDate.now().toEpochDay()
        val live = if (c.to >= today) {
            LiveClose.from(
                db.marketDao().getQuotes().filter { it.market == c.market },
                (c.trades.map { it.symbol } + c.dividends.map { it.symbol }).toSet(),
            )
        } else emptyMap()
        val days = DailyReturns.compute(c.trades, c.dividends, c.bars, c.from, c.to, live)
        // 切換月份期間，不要用舊月份的結果蓋掉畫面
        if (monthCtx !== c) return
        _month.value = MonthState(
            market = c.market,
            month = c.month,
            days = days,
            total = DailyReturns.combine(days),
            error = c.error,
        )
    }

    /** 報價更新後呼叫：重算本月（只有包含今天的月份才需要） */
    fun refreshMonthLive() {
        val c = monthCtx ?: return
        if (c.to < LocalDate.now().toEpochDay()) return
        viewModelScope.launch { publishMonth() }
    }

    fun loadMonth(market: Market, month: YearMonth) {
        monthJob?.cancel()
        monthCtx = null
        _month.value = MonthState(market, month, loading = true)
        monthJob = viewModelScope.launch {
            val trades = tradeDao.getAll().filter { it.market == market }
            val dividends = dividendDao.getAll().filter { it.market == market }
            val today = LocalDate.now().toEpochDay()
            val from = month.atDay(1).toEpochDay()
            val to = minOf(month.atEndOfMonth().toEpochDay(), today)
            if (from > today) {
                _month.value = MonthState(market, month)
                return@launch
            }
            // 往前多抓幾天，才能算出月初第一天的損益
            val windowStart = from - 15
            val symbols = (trades.map { it.symbol } + dividends.map { it.symbol }).distinct().filter { s ->
                val t = trades.filter { it.symbol == s }
                val d = dividends.filter { it.symbol == s }
                Portfolio.sharesOn(t, d, windowStart) > 1e-9 ||
                    t.any { it.date in windowStart..to } || d.any { it.date in windowStart..to }
            }
            val cacheable = month.atEndOfMonth().toEpochDay() < today
            val rawBars = symbols.map { s ->
                async { s to runCatching { marketRepository.history(market, s, windowStart, to, cacheable) }.getOrNull() }
            }.awaitAll()
            // 做過股票分割的股票：歷史價換成和（已調整的）股數同一個基準
            val bars = alignWithSplits(market, rawBars.mapNotNull { (s, b) -> b?.let { s to it } }.toMap())
                .let { aligned -> rawBars.map { (s, b) -> s to (b?.let { aligned[s] }) } }
            val failed = bars.filter { it.second == null }.map { it.first }
            monthCtx = MonthCtx(
                market = market,
                month = month,
                trades = trades.filter { it.symbol in symbols },
                dividends = dividends.filter { it.symbol in symbols },
                bars = bars.mapNotNull { (s, b) -> b?.let { s to it } }.toMap(),
                from = from,
                to = to,
                error = if (failed.isEmpty()) null else "無法取得歷史股價：${failed.joinToString("、")}",
            )
            publishMonth()
        }
    }

    // ---- 股票分割與歷史價格 ----

    /** 已確認 Yahoo 歷史價已經完整依這次分割調整過的分割（不會再變回沒調整，之後不用再查） */
    private val splitAdjustedConfirmed = HashSet<Long>()

    /**
     * 已執行分割的股票，股數已經 × 倍數；但剛分割的前幾天，Yahoo 的歷史價常常只調整了一部分（甚至完全沒調整），
     * 市值（股數 × 歷史價）會被放大成倍數。這裡找出 Yahoo 沒調整到的分界日，自己把那之前的價格 ÷ 倍數。
     */
    private suspend fun alignWithSplits(market: Market, bars: Map<String, List<Bar>>): Map<String, List<Bar>> {
        val applied = splitDao.getAll().filter { it.applied && it.market == market && it.symbol in bars }
        if (applied.isEmpty()) return bars
        val out = bars.toMutableMap()
        for (sp in applied.sortedBy { it.resumeDate }) {
            if (sp.id in splitAdjustedConfirmed) continue
            val ref = splitReferenceBars(sp) ?: continue        // 抓不到比較基準：照 Yahoo 的資料
            val jump = SplitMath.unadjustedBefore(ref, sp)
            if (jump != null) {
                out[sp.symbol] = SplitMath.alignBars(out.getValue(sp.symbol), sp.ratio, jump)
            } else if (ref.any { it.date < sp.resumeDate } && ref.any { it.date >= sp.resumeDate }) {
                splitAdjustedConfirmed += sp.id                 // 前後都有價格、中間沒有斷層：Yahoo 已完整調整
            }
        }
        return out
    }

    /** 恢復交易日前後的日線（用來找 Yahoo 歷史價的斷層）；抓不到回傳 null */
    private suspend fun splitReferenceBars(sp: StockSplit): List<Bar>? {
        val today = LocalDate.now().toEpochDay()
        val bars = runCatching {
            marketRepository.history(sp.market, sp.symbol, sp.resumeDate - 30, minOf(today, sp.resumeDate + 7), cacheable = false)
        }.getOrNull() ?: return null
        if (bars.any { it.date >= sp.resumeDate }) return bars
        // 恢復交易日當天還沒有日線：用即時報價補一筆
        val quote = db.marketDao().getQuotes()
            .firstOrNull { it.market == sp.market && it.symbol == sp.symbol && it.price > 0 && it.tradingDay() >= sp.resumeDate }
            ?: return bars
        return bars + Bar(quote.tradingDay(), quote.price)
    }

    // ---- 資產走勢 ----

    private val _assetTrend = MutableStateFlow(AssetTrendState())
    val assetTrend: StateFlow<AssetTrendState> = _assetTrend.asStateFlow()
    private var trendJob: Job? = null

    /** 計算從第一筆紀錄到本月，每個月底的持股市值與成本 */
    fun loadAssetTrend(market: Market) {
        trendJob?.cancel()
        _assetTrend.value = AssetTrendState(market, loading = true)
        trendJob = viewModelScope.launch {
            val trades = tradeDao.getAll().filter { it.market == market }
            val dividends = dividendDao.getAll().filter { it.market == market }
            val first = (trades.map { it.date } + dividends.map { it.date }).minOrNull()
            if (first == null) {
                _assetTrend.value = AssetTrendState(market)
                return@launch
            }
            val today = LocalDate.now().toEpochDay()
            val months = AssetTrend.monthsFrom(AssetTrend.monthOf(first), YearMonth.now())
            // 只需要月底有持股的股票的歷史價格
            val monthEnds = months.map { minOf(it.atEndOfMonth().toEpochDay(), today) }
            val symbols = (trades.map { it.symbol } + dividends.map { it.symbol }).distinct().filter { sym ->
                val t = trades.filter { it.symbol == sym }
                val d = dividends.filter { it.symbol == sym }
                monthEnds.any { Portfolio.sharesOn(t, d, it) > 1e-9 }
            }
            val rawBars = symbols.map { sym ->
                async {
                    val from = trades.filter { it.symbol == sym }.minOf { it.date } - 15
                    sym to runCatching { marketRepository.history(market, sym, from, today, cacheable = false) }.getOrNull()
                }
            }.awaitAll()
            val bars = alignWithSplits(market, rawBars.mapNotNull { (s, b) -> b?.let { s to it } }.toMap())
                .let { aligned -> rawBars.map { (s, b) -> s to (b?.let { aligned[s] }) } }
            val failed = bars.filter { it.second == null }.map { it.first }
            val latest = db.marketDao().getQuotes()
                .filter { it.market == market && it.price > 0 }
                .associate { it.symbol to it.price }
            val points = AssetTrend.compute(
                trades, dividends,
                bars.mapNotNull { (sym, b) -> b?.let { sym to it } }.toMap(),
                months, today, latest, sellLotDao.getAll(),
            )
            _assetTrend.value = AssetTrendState(
                market, points = points,
                error = if (failed.isEmpty()) null else "無法取得歷史股價：${failed.joinToString("、")}，該股票以最近成交價估算",
            )
        }
    }

    /** 最早一筆紀錄的月份，用來限制往前翻的範圍 */
    fun earliestMonth(): YearMonth {
        val first = (trades.value.map { it.date } + dividends.value.map { it.date }).minOrNull()
        return first?.let { YearMonth.from(LocalDate.ofEpochDay(it)) } ?: YearMonth.now()
    }

    // ---- 股價通知 ----

    val alerts: StateFlow<List<PriceAlert>> = alertDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 給通知列表顯示目前漲跌用 */
    val quotes = marketRepository.observeQuotes()
        .map { list -> list.associateBy { it.market to it.symbol } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    suspend fun getAlert(id: Long): PriceAlert? = alertDao.get(id)

    fun saveAlert(alert: PriceAlert) {
        viewModelScope.launch {
            alertDao.upsert(alert)
            // 新增後馬上抓一次報價並檢查
            marketRepository.refreshQuotes(listOf(alert.market to alert.symbol))
            app.alertChecker.check(userId, refresh = false)
        }
    }

    fun setAlertEnabled(alert: PriceAlert, enabled: Boolean) {
        viewModelScope.launch { alertDao.upsert(alert.copy(enabled = enabled)) }
    }

    fun deleteAlert(alert: PriceAlert) {
        viewModelScope.launch { alertDao.delete(alert) }
    }

    // ---- 質押 ----

    val pledges: StateFlow<List<Pledge>> = pledgeDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pledgeIncludeLeveraged: StateFlow<Boolean> = settingsRepository.pledgeIncludeLeveraged

    val spiderNotify: StateFlow<Boolean> = settingsRepository.spiderNotify
    val spiderAnchors: StateFlow<Map<Long, Double>> = settingsRepository.spiderAnchors
    fun setSpiderNotify(on: Boolean) {
        settingsRepository.setSpiderNotify(on)
        // 開啟後馬上檢查一次
        if (on) viewModelScope.launch { runCatching { app.alertChecker.check(userId, refresh = false) } }
    }

    fun setPledgeIncludeLeveraged(include: Boolean) = settingsRepository.setPledgeIncludeLeveraged(include)

    val pledgeView: StateFlow<PledgeView?> = combine(
        pledges, quotes, portfolio, categories, pledgeIncludeLeveraged,
    ) { pledges, quotes, portfolio, categories, includeLev ->
        PledgeCalculator.build(pledges, quotes, portfolio, categories, includeLev)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 質押選擇清單（含正二；是否顯示由畫面依「包含正二」開關決定） */
    val pledgeCandidates: StateFlow<List<PledgeCandidate>> = combine(
        pledges, quotes, portfolio, categories,
    ) { pledges, quotes, portfolio, categories ->
        PledgeCalculator.candidates(pledges, quotes, portfolio, categories)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun getPledge(id: Long): Pledge? = pledgeDao.get(id)

    fun savePledge(pledge: Pledge) {
        viewModelScope.launch {
            pledgeDao.upsert(pledge)
            // 新增後馬上抓股價，維持率才會立即顯示
            marketRepository.refreshQuotes(listOf(Market.TW to pledge.symbol))
            app.alertChecker.check(userId, refresh = false)
        }
    }

    fun deletePledge(pledge: Pledge) {
        viewModelScope.launch { pledgeDao.delete(pledge) }
    }

    // ---- 觀察股票 ----

    val watchlist: StateFlow<List<WatchItem>> = watchDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 回傳 false 表示已經在觀察清單中 */
    suspend fun addWatch(market: Market, symbol: String, name: String): Boolean {
        if (watchDao.count(market, symbol) > 0) return false
        watchDao.insert(WatchItem(market = market, symbol = symbol, name = name, position = watchDao.maxPosition() + 1))
        viewModelScope.launch { marketRepository.refreshQuotes(listOf(market to symbol)) }
        return true
    }

    fun removeWatch(item: WatchItem) {
        viewModelScope.launch { watchDao.delete(item) }
    }

    fun reorderWatch(ids: List<Long>) {
        viewModelScope.launch { watchDao.reorder(ids) }
    }

    // ---- 網格名單（現價與近 2 年最高價） ----

    val highWatch: StateFlow<List<HighWatchItem>> = highWatchDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var highJob: Job? = null

    /**
     * 抓近 2 年最高價。最高價一天抓一次就夠（盤中創新高由現價補上）；force = true 時全部重抓。
     */
    fun refreshHighs(force: Boolean = false) {
        if (highJob?.isActive == true) return
        highJob = viewModelScope.launch {
            val today = LocalDate.now()
            val zone = java.time.ZoneId.systemDefault()
            val stale = highWatchDao.getAll().filter {
                force || it.highPrice == null ||
                    java.time.Instant.ofEpochMilli(it.highUpdatedAt).atZone(zone).toLocalDate() != today
            }
            val failed = coroutineScope {
                stale.map { item ->
                    async {
                        val high = marketRepository.periodHigh(item.market, item.symbol, HighWatchItem.PERIOD_YEARS)
                        if (high != null) highWatchDao.updateHigh(item.id, high.price, high.date, System.currentTimeMillis())
                        item.takeIf { high == null }
                    }
                }.awaitAll().filterNotNull()
            }
            if (force && failed.isNotEmpty()) {
                _message.value = "最高價更新失敗：${failed.joinToString("、") { it.symbol }}"
            }
        }
    }

    /** 回傳 false 表示已經在清單中 */
    suspend fun addHighWatch(
        market: Market, symbol: String, name: String,
        levelCount: Int = HighWatch.DEFAULT_LEVEL_COUNT, stepPct: Double = HighWatch.DEFAULT_STEP_PCT,
    ): Boolean {
        if (highWatchDao.count(market, symbol) > 0) return false
        val id = highWatchDao.insert(
            HighWatchItem(
                market = market, symbol = symbol, name = name,
                position = highWatchDao.maxPosition() + 1,
                levelCount = levelCount, stepPct = stepPct,
            )
        )
        viewModelScope.launch {
            marketRepository.refreshQuotes(listOf(market to symbol))
            marketRepository.periodHigh(market, symbol, HighWatchItem.PERIOD_YEARS)?.let {
                highWatchDao.updateHigh(id, it.price, it.date, System.currentTimeMillis())
            }
        }
        return true
    }

    /** 調整某一檔的技術點格數與每格下跌百分比；基準價重新從最近的技術點開始 */
    fun updateHighLevels(item: HighWatchItem, count: Int, stepPct: Double) {
        viewModelScope.launch {
            highWatchDao.updateLevels(item.id, count, stepPct)
            settingsRepository.setSpiderAnchor(item.id, null)
        }
    }

    fun removeHighWatch(item: HighWatchItem) {
        viewModelScope.launch { highWatchDao.delete(item) }
    }

    fun reorderHighWatch(ids: List<Long>) {
        viewModelScope.launch { highWatchDao.reorder(ids) }
    }

    // ---- 帳務管理（現金存入／領出） ----

    val cashFlows: StateFlow<List<CashFlow>> = cashFlowDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun getCashFlow(id: Long): CashFlow? = cashFlowDao.get(id)

    fun saveCashFlow(flow: CashFlow) {
        viewModelScope.launch { cashFlowDao.upsert(flow) }
    }

    fun deleteCashFlow(flow: CashFlow) {
        viewModelScope.launch { cashFlowDao.delete(flow) }
    }

    // ---- 股票分割 ----

    val splits: StateFlow<List<StockSplit>> = splitDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun getSplit(id: Long): StockSplit? = splitDao.get(id)

    /** 到了恢復交易日的分割，自動調整股數與價格 */
    private suspend fun applyDueSplits() {
        runCatching { SplitApplier.applyDue(db, LocalDate.now().toEpochDay()) }
        // 已執行的分割若買賣還是分割前的數字（例如還原備份之後），自動修復
        repairSplitData()
    }

    /** 自動修復「分割已執行、但買賣沒調整到」；需要網路抓歷史價，抓不到就下次再檢查 */
    private suspend fun repairSplitData() {
        runCatching { SplitRepair.run(db, LocalDate.now().toEpochDay()) }
    }

    /** 儲存分割設定；恢復交易日已經到了的話，馬上就會調整 */
    fun saveSplit(split: StockSplit) {
        viewModelScope.launch {
            splitDao.upsert(split.copy(applied = false))
            applyDueSplits()
        }
    }

    /** 刪除尚未執行的分割，或還原已執行的分割 */
    fun undoSplit(split: StockSplit) {
        viewModelScope.launch { SplitApplier.undo(db, split) }
    }

    // ---- 貸款 ----

    val loans: StateFlow<List<Loan>> = loanDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun getLoan(id: Long): Loan? = loanDao.get(id)

    fun saveLoan(loan: Loan) {
        viewModelScope.launch { loanDao.upsert(loan) }
    }

    fun deleteLoan(loan: Loan) {
        viewModelScope.launch { loanDao.delete(loan) }
    }

    // ---- 圖表與匯出 ----

    /** 最近 12 個月的已實現損益與股利（依市場） */
    val monthlyIncome: StateFlow<Map<Market, List<MonthIncome>>> = combine(trades, dividends, sellLots) { t, d, l ->
        val events = Portfolio.realizedEvents(t, d, l)
        Market.entries.associateWith { MonthlyIncome.build(it, events, d) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 網格分頁的圖表：只算網格買賣的已實現損益（沒有股利） */
    val gridMonthlyIncome: StateFlow<Map<Market, List<MonthIncome>>> = combine(trades, sellLots) { t, l ->
        val events = Portfolio.realizedEvents(t.filter { it.grid }, emptyList(), l)
        Market.entries.associateWith { MonthlyIncome.build(it, events, emptyList()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun exportFileName(): String {
        val username = account.value?.username ?: "export"
        val day = LocalDate.now().toString().replace("-", "")
        return "股票記帳_${username}_$day.xlsx"
    }

    /** 直接從資料庫讀最新資料產生 Excel，不依賴畫面是否開著 */
    fun exportExcel(uri: android.net.Uri) {
        viewModelScope.launch {
            _message.value = runCatching {
                val trades = tradeDao.getAll()
                val dividends = dividendDao.getAll()
                val quotes = db.marketDao().getQuotes().associateBy { it.market to it.symbol }
                val names = marketRepository.observeInfo().first().associate { (it.market to it.symbol) to it.name }
                val portfolio = Valuation.build(Portfolio.build(trades, dividends, sellLotDao.getAll()), quotes, names, settings.value)
                val categories = categoryDao.getAll().associate { (it.market to it.symbol) to it.category }
                val pledges = PledgeCalculator.build(
                    pledgeDao.getAll(), quotes, portfolio, categories, pledgeIncludeLeveraged.value,
                )
                val sheets = ExcelExporter.buildSheets(trades, dividends, portfolio, categories, pledges, sellLotDao.getAll())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val out = app.contentResolver.openOutputStream(uri, "wt") ?: error("無法寫入檔案")
                    out.use { XlsxWriter.write(sheets, it) }
                }
                "已匯出 Excel（${sheets.size} 個工作表）"
            }.getOrElse { "匯出失敗：${it.message}" }
        }
    }

    // ---- 匯入 Excel ----

    /** 讀取使用者選的 Excel 檔（IO 執行緒）；失敗回傳說明 */
    suspend fun readExcel(uri: android.net.Uri): Result<com.rboneone.stockrecord.export.ImportResult> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val sheets = (app.contentResolver.openInputStream(uri) ?: error("無法讀取檔案")).use {
                    com.rboneone.stockrecord.export.XlsxReader.read(it)
                }
                val parsed = com.rboneone.stockrecord.export.ExcelImporter.parse(sheets, settings.value)
                if (parsed.sheetsFound.isEmpty()) error("找不到「交易紀錄」或「股利」工作表（請用本 App 匯出的格式）")
                parsed
            }.recoverCatching { e ->
                throw IllegalStateException(
                    if (e is java.io.IOException || e is org.xml.sax.SAXException) "這不是有效的 Excel 檔（.xlsx）" else (e.message ?: "讀取失敗")
                )
            }
        }

    /** 套用匯入：算好計畫後在同一個交易裡寫入；股數對不起來時不匯入 */
    fun applyImport(parsed: com.rboneone.stockrecord.export.ImportResult, mode: com.rboneone.stockrecord.export.ImportMode) {
        viewModelScope.launch {
            _message.value = runCatching {
                db.withTransaction {
                    val plan = com.rboneone.stockrecord.export.ExcelImporter.plan(
                        tradeDao.getAll(), dividendDao.getAll(), parsed, mode,
                    )
                    plan.shortage?.let { error(it) }
                    if (mode == com.rboneone.stockrecord.export.ImportMode.REPLACE) {
                        tradeDao.deleteAll(); dividendDao.deleteAll()
                    }
                    tradeDao.insertAll(plan.newTrades)
                    dividendDao.insertAll(plan.newDividends)
                    buildString {
                        append("已匯入 ${plan.newTrades.size} 筆買賣、${plan.newDividends.size} 筆股利")
                        if (plan.duplicatesSkipped > 0) append("（略過重複 ${plan.duplicatesSkipped} 筆）")
                    }
                }
            }.getOrElse { "匯入失敗：${it.message}" }
            refreshQuotes(force = true, quiet = true)
            runCatching { backfillFxRates() }
            repairSplitData()
        }
    }

    // ---- 交易與股利 ----

    /** 走勢圖用的日 K；查不到回傳 null */
    suspend fun candles(market: Market, symbol: String): List<com.rboneone.stockrecord.domain.Candle>? =
        marketRepository.candles(market, symbol)

    suspend fun lookupStock(market: Market, symbol: String): LookupResult =
        marketRepository.lookup(market, symbol)

    suspend fun getTrade(id: Long): Trade? = tradeDao.get(id)

    /** 這筆賣出指定的買進批次 */
    suspend fun getSellLots(sellId: Long): List<com.rboneone.stockrecord.data.SellLot> =
        sellLotDao.getAll().filter { it.sellId == sellId }

    /**
     * [lots]：這筆賣出指定的買進批次（買進編號 → 股數）；null 表示不更動（例如舊的賣出沒有重新指定）。
     * 買進則會清掉它原本可能留下的賣出批次。
     */
    fun saveTrade(trade: Trade, lots: List<Pair<Long, Double>>? = null) {
        viewModelScope.launch {
            val newId = tradeDao.upsert(trade)
            val id = if (newId > 0) newId else trade.id
            if (trade.type == com.rboneone.stockrecord.data.TradeType.BUY) sellLotDao.deleteForSell(id)
            else if (lots != null) sellLotDao.replaceForSell(id, lots.map { com.rboneone.stockrecord.data.SellLot(0, id, it.first, it.second) })
            if (trade.market == Market.US && trade.fxRate == null) backfillFxRates()
            // 補登分割前的買賣（用原股數與原價格）時，自動調整成分割後
            repairSplitData()
        }
    }

    fun deleteTrade(trade: Trade) {
        viewModelScope.launch {
            tradeDao.delete(trade)
            sellLotDao.deleteForSell(trade.id)
            sellLotDao.deleteForBuy(trade.id)
        }
    }

    suspend fun getDividend(id: Long): Dividend? = dividendDao.get(id)

    fun saveDividend(dividend: Dividend) {
        viewModelScope.launch {
            dividendDao.upsert(dividend)
            if (dividend.market == Market.US && dividend.fxRate == null) backfillFxRates()
        }
    }

    // ---- 美股匯率：每筆交易／股利記下當時的美元兌台幣匯率 ----

    private val fxCache = HashMap<Long, Double>()

    /**
     * 某一天的美元兌台幣匯率：今天（或之後）用目前匯率；過去的抓日線收盤價（遇到假日用前一個交易日）。
     * 抓不到回傳 null（呼叫的人可以讓使用者手動輸入，或留空由 [backfillFxRates] 之後補上）。
     */
    suspend fun fxRateOn(date: Long): Double? {
        if (date >= LocalDate.now().toEpochDay()) {
            // 直接讀資料庫裡的匯率（畫面沒在收集 quotes 時 StateFlow 的值可能是空的）
            return db.marketDao().getQuotes().firstOrNull { it.market == Market.US && it.symbol == Quote.USD_TWD }?.price
        }
        fxCache[date]?.let { return it }
        val bars = YahooApi.fxHistory(date - FxRates.LOOKBACK_DAYS, date) ?: return null
        return FxRates.rateOn(bars, date)?.also { fxCache[date] = it }
    }

    /**
     * 幫還沒有匯率的美股買賣與股利（舊版留下的、匯入的、當時抓不到匯率的）補上「當天」的歷史匯率。
     * 一次只下載涵蓋所有缺漏日期的一段日線；抓不到的保持空白，帳務暫用目前匯率，下次再補。
     */
    suspend fun backfillFxRates() = withContext(Dispatchers.IO) {
        val trades = tradeDao.getAll().filter { it.market == Market.US && it.fxRate == null }
        val dividends = dividendDao.getAll().filter { it.market == Market.US && it.fxRate == null }
        val dates = trades.map { it.date } + dividends.map { it.date }
        if (dates.isEmpty()) return@withContext
        val bars = YahooApi.fxHistory(dates.min() - FxRates.LOOKBACK_DAYS, dates.max()) ?: return@withContext
        trades.forEach { t ->
            val rate = FxRates.rateOn(bars, t.date) ?: return@forEach
            // 重新讀一次：補的這一瞬間使用者若剛改過，就不覆蓋
            tradeDao.get(t.id)?.takeIf { it.fxRate == null }?.let { tradeDao.upsert(it.copy(fxRate = rate)) }
        }
        dividends.forEach { d ->
            val rate = FxRates.rateOn(bars, d.date) ?: return@forEach
            dividendDao.get(d.id)?.takeIf { it.fxRate == null }?.let { dividendDao.upsert(it.copy(fxRate = rate)) }
        }
    }

    fun deleteDividend(dividend: Dividend) {
        viewModelScope.launch { dividendDao.delete(dividend) }
    }

    // ---- 設定 ----

    fun updateSettings(settings: FeeSettings) = settingsRepository.update(settings)

    fun setRefreshSeconds(seconds: Int) = settingsRepository.setRefreshSeconds(seconds)

    fun setAuthMethod(method: AuthMethod) {
        account.value?.let { app.updateSessionAccount(it.copy(method = method)) }
    }

    fun logout() = app.logout()

    // ---- 雲端備份（檔案） ----

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** 選好自動備份檔案：先寫一次確認可以寫入，成功才開始排程 */
    fun setAutoFile(uri: android.net.Uri, name: String) {
        settingsRepository.updateSync { it.copy(autoFileUri = uri.toString(), autoFileName = name, auto = true, lastResult = null) }
        runSync {
            app.syncManager.backupToFile(userId, uri).map {
                app.syncManager.schedule(userId, sync.value.totalHours(), replace = true)
                "已建立自動備份：$name"
            }
        }
    }

    /** 取消自動備份並忘記檔案（檔案本身不會被刪除） */
    fun clearAutoFile() {
        app.syncManager.cancel(userId)
        settingsRepository.updateSync { it.copy(auto = false, backupOnChange = false, autoFileUri = null, autoFileName = null, lastResult = null) }
    }

    /** 「新增或修改資料後自動備份」開關；只有自動備份開啟（且已選好備份檔）時才能開 */
    fun setBackupOnChange(on: Boolean) {
        val s = sync.value
        if (on && !(s.auto && s.autoFileUri != null)) return
        settingsRepository.updateSync { it.copy(backupOnChange = on) }
    }

    /**
     * 資料有新增或修改（買賣、股利、質押、現金、貸款、通知、分類、分割、觀察清單）後，等 5 秒（連續修改只備份一次）再自動備份。
     * 只在「自動備份」與「新增或修改後自動備份」都開著時才備份；啟動時的第一次讀取不算。
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun watchDataChanges() {
        viewModelScope.launch {
            combine(
                listOf<Flow<Any>>(
                    tradeDao.observeAll(), dividendDao.observeAll(), categoryDao.observeAll(), alertDao.observeAll(),
                    pledgeDao.observeAll(), watchDao.observeAll(), highWatchDao.observeAll(), cashFlowDao.observeAll(),
                    loanDao.observeAll(), splitDao.observeAll(),
                )
            ) { it.toList() }
                .distinctUntilChanged()
                .drop(1)
                .debounce(5_000)
                .collect {
                    val s = sync.value
                    if (s.backupOnChangeActive()) {
                        runCatching { app.syncManager.backupAuto(userId) }
                    }
                }
        }
    }

    fun setAutoSync(auto: Boolean) {
        settingsRepository.updateSync { it.copy(auto = auto, backupOnChange = if (auto) it.backupOnChange else false) }
        if (auto && sync.value.autoFileUri != null) app.syncManager.schedule(userId, sync.value.totalHours(), replace = true)
        else app.syncManager.cancel(userId)
    }

    /** 自訂自動備份週期（天、小時）；合計至少 1 小時，回傳 false 表示不合法 */
    fun setAutoInterval(days: Int, hours: Int): Boolean {
        if (days < 0 || hours < 0 || days * 24 + hours < 1 || days > 365) return false
        settingsRepository.updateSync { it.copy(intervalDays = days, intervalHours = hours) }
        if (sync.value.auto && sync.value.autoFileUri != null) {
            app.syncManager.schedule(userId, sync.value.totalHours(), replace = true)
        }
        return true
    }

    fun backupNow() = runSync { app.syncManager.backupAuto(userId).map { "已備份到「${sync.value.autoFileName ?: "備份檔"}」" } }

    fun restoreNow() = runSync { app.syncManager.restoreAuto(userId).map { "已從備份檔還原 $it 筆紀錄" } }

    fun autoBackupFileName(): String = app.syncManager.autoFileName(userId)

    fun backupFileName(): String = app.syncManager.suggestedFileName(userId)

    fun backupToFile(uri: android.net.Uri) =
        runSync { app.syncManager.backupToFile(userId, uri).map { "備份完成" } }

    fun restoreFromFile(uri: android.net.Uri) =
        runSync { app.syncManager.restoreFromFile(userId, uri).map { "已還原 $it 筆紀錄" } }

    private fun runSync(block: suspend () -> Result<String>) {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            try {
                _message.value = block().getOrElse { "同步失敗：${it.message}" }
            } finally {
                _syncing.value = false
            }
        }
    }
}
