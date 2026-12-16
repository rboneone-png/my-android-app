package com.rboneone.stockrecord.sync

import com.rboneone.stockrecord.data.AlertType
import com.rboneone.stockrecord.data.AssetCategory
import com.rboneone.stockrecord.data.CashFlow
import com.rboneone.stockrecord.data.CashFlowType
import com.rboneone.stockrecord.data.Dividend
import com.rboneone.stockrecord.data.HighWatchItem
import com.rboneone.stockrecord.data.Loan
import com.rboneone.stockrecord.data.LoanType
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.Pledge
import com.rboneone.stockrecord.data.PriceAlert
import com.rboneone.stockrecord.data.StockSplit
import com.rboneone.stockrecord.data.StockCategory
import com.rboneone.stockrecord.data.TaxType
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.TradeType
import com.rboneone.stockrecord.data.WatchItem
import com.rboneone.stockrecord.domain.FeeSettings
import org.json.JSONArray
import org.json.JSONObject

/** 備份裡的帳號資料：密碼只存加鹽雜湊值，新安裝時用它驗證密碼 */
data class BackupAccount(val username: String, val salt: String, val passwordHash: String, val method: String)

data class BackupData(
    val exportedAt: Long,
    val trades: List<Trade>,
    val dividends: List<Dividend>,
    val fees: FeeSettings,
    val categories: List<StockCategory> = emptyList(),
    /** 資產配置用的現金（台幣） */
    val cash: Double = 0.0,
    val alerts: List<PriceAlert> = emptyList(),
    val pledges: List<Pledge> = emptyList(),
    /** 庫存股自訂順序 */
    val holdingOrder: Map<Market, List<String>> = emptyMap(),
    val watchlist: List<WatchItem> = emptyList(),
    /** 網格名單清單（不含抓到的最高價，還原後重新抓） */
    val highWatch: List<HighWatchItem> = emptyList(),
    /** 帳務管理的現金存入／領出 */
    val cashFlows: List<CashFlow> = emptyList(),
    /** 舊版備份沒有帳號資料，為 null */
    val account: BackupAccount? = null,
    /** 貸款（舊版備份沒有，還原後為空） */
    val loans: List<Loan> = emptyList(),
    /** CLEC 退休投資策略的設定 */
    val clecLivingCost: Double = 0.0,
    val clecMethod: String = "433",
    /** CLEC 的 F、G、H 手動數值（null 表示自動） */
    val clecOverrides: com.rboneone.stockrecord.domain.Clec.Overrides = com.rboneone.stockrecord.domain.Clec.Overrides(),
    /** 股票分割（舊版備份沒有） */
    val splits: List<StockSplit> = emptyList(),
    /** 加減碼策略的設定（舊版備份沒有） */
    val addonMethod: String = "433",
    val addonMonths: Double = 0.0,
    val addonMonthly: Double = 0.0,
    val addonTranches: Double = 0.0,
    /** 加減碼的手動投入資金（null 表示自動） */
    val addonInvested: Double? = null,
    /** 網格投資通知開關（舊版備份沒有，視為關閉） */
    val spiderNotify: Boolean = false,
    /** 指定賣出批次（舊版備份沒有，賣出用先進先出暫代） */
    val sellLots: List<com.rboneone.stockrecord.data.SellLot> = emptyList(),
)

/** 備份檔格式（JSON），只含密碼的加鹽雜湊值，不含明碼 */
object Backup {
    private const val VERSION = 1

    fun serialize(data: BackupData): String {
        val trades = JSONArray()
        data.trades.forEach {
            trades.put(
                JSONObject()
                    .put("id", it.id).put("market", it.market.name).put("symbol", it.symbol).put("name", it.name)
                    .put("type", it.type.name).put("date", it.date).put("shares", it.shares).put("price", it.price)
                    .put("fee", it.fee).put("tax", it.tax).put("taxType", it.taxType.name).put("note", it.note)
                    .also { o -> it.fxRate?.let { r -> o.put("fxRate", r) } }
                    .also { o -> if (it.grid) o.put("grid", true) }
            )
        }
        val dividends = JSONArray()
        data.dividends.forEach {
            dividends.put(
                JSONObject()
                    .put("id", it.id).put("market", it.market.name).put("symbol", it.symbol).put("name", it.name)
                    .put("date", it.date).put("cashAmount", it.cashAmount).put("tax", it.tax).put("fee", it.fee)
                    .put("stockShares", it.stockShares).put("note", it.note)
                    .also { o -> it.perShare?.let { p -> o.put("perShare", p) } }
                    .also { o -> it.fxRate?.let { r -> o.put("fxRate", r) } }
            )
        }
        val fees = JSONObject()
            .put("twDiscount", data.fees.twDiscount)
            .put("twMinFee", data.fees.twMinFee)
            .put("usCommission", data.fees.usCommission)
            .put("usDividendTaxRate", data.fees.usDividendTaxRate)
        val categories = JSONArray()
        data.categories.forEach {
            categories.put(
                JSONObject().put("market", it.market.name).put("symbol", it.symbol).put("category", it.category.name)
            )
        }
        val alerts = JSONArray()
        data.alerts.forEach {
            alerts.put(
                JSONObject()
                    .put("id", it.id).put("market", it.market.name).put("symbol", it.symbol).put("name", it.name)
                    .put("type", it.type.name).put("threshold", it.threshold).put("enabled", it.enabled)
            )
        }
        val pledges = JSONArray()
        data.pledges.forEach {
            pledges.put(
                JSONObject()
                    .put("id", it.id).put("symbol", it.symbol).put("name", it.name).put("shares", it.shares)
                    .put("amount", it.amount).put("ratePct", it.ratePct).put("date", it.date).put("note", it.note)
                    .also { o -> it.returnDate?.let { r -> o.put("returnDate", r) } }
            )
        }
        val order = JSONObject()
        data.holdingOrder.forEach { (market, symbols) -> order.put(market.name, JSONArray(symbols)) }
        val watch = JSONArray()
        data.watchlist.forEach {
            watch.put(
                JSONObject().put("id", it.id).put("market", it.market.name).put("symbol", it.symbol)
                    .put("name", it.name).put("position", it.position)
            )
        }
        val highWatch = JSONArray()
        data.highWatch.forEach {
            highWatch.put(
                JSONObject().put("id", it.id).put("market", it.market.name).put("symbol", it.symbol)
                    .put("name", it.name).put("position", it.position)
                    .put("levelCount", it.levelCount).put("stepPct", it.stepPct)
            )
        }
        val cashFlows = JSONArray()
        data.cashFlows.forEach {
            cashFlows.put(
                JSONObject().put("id", it.id).put("market", it.market.name).put("type", it.type.name)
                    .put("date", it.date).put("amount", it.amount).put("note", it.note)
            )
        }
        val loans = JSONArray()
        data.loans.forEach {
            loans.put(
                JSONObject().put("id", it.id).put("type", it.type.name).put("principal", it.principal)
                    .put("annualRatePct", it.annualRatePct).put("totalPeriods", it.totalPeriods)
                    .put("paidPeriods", it.paidPeriods).put("payDay", it.payDay)
                    .put("startDate", it.startDate).put("note", it.note)
            )
        }
        val splits = JSONArray()
        data.splits.forEach {
            splits.put(
                JSONObject().put("id", it.id).put("market", it.market.name).put("symbol", it.symbol).put("name", it.name)
                    .put("suspendDate", it.suspendDate).put("resumeDate", it.resumeDate).put("ratio", it.ratio)
                    .put("applied", it.applied)
            )
        }
        val sellLots = JSONArray()
        data.sellLots.forEach {
            sellLots.put(JSONObject().put("sellId", it.sellId).put("buyId", it.buyId).put("shares", it.shares))
        }
        return JSONObject()
            .put("version", VERSION)
            .put("splits", splits)
            .put("sellLots", sellLots)
            .put("loans", loans)
            .put("clecLivingCost", data.clecLivingCost)
            .put("clecMethod", data.clecMethod)
            .put("addonMethod", data.addonMethod)
            .put("addonMonths", data.addonMonths)
            .put("addonMonthly", data.addonMonthly)
            .put("addonTranches", data.addonTranches)
            .put("spiderNotify", data.spiderNotify)
            .also { o -> data.addonInvested?.let { o.put("addonInvested", it) } }
            .also { o ->
                data.clecOverrides.indexEtf?.let { o.put("clecF", it) }
                data.clecOverrides.leveragedEtf?.let { o.put("clecG", it) }
                data.clecOverrides.cashLike?.let { o.put("clecH", it) }
            }
            .also { o ->
                data.account?.let {
                    o.put("account", JSONObject().put("username", it.username).put("salt", it.salt)
                        .put("hash", it.passwordHash).put("method", it.method))
                }
            }
            .put("cashFlows", cashFlows)
            .put("highWatch", highWatch)
            .put("watchlist", watch)
            .put("holdingOrder", order)
            .put("pledges", pledges)
            .put("alerts", alerts)
            .put("categories", categories)
            .put("cash", data.cash)
            .put("exportedAt", data.exportedAt)
            .put("fees", fees)
            .put("trades", trades)
            .put("dividends", dividends)
            .toString()
    }

    fun parse(json: String): BackupData {
        val root = JSONObject(json)
        val trades = root.getJSONArray("trades").let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Trade(
                    id = o.getLong("id"),
                    market = Market.valueOf(o.getString("market")),
                    symbol = o.getString("symbol"),
                    name = o.getString("name"),
                    type = TradeType.valueOf(o.getString("type")),
                    date = o.getLong("date"),
                    shares = o.getDouble("shares"),
                    price = o.getDouble("price"),
                    fee = o.getDouble("fee"),
                    tax = o.getDouble("tax"),
                    taxType = TaxType.valueOf(o.getString("taxType")),
                    note = o.optString("note"),
                    fxRate = if (o.has("fxRate") && !o.isNull("fxRate")) o.getDouble("fxRate") else null,
                    grid = o.optBoolean("grid", false),
                )
            }
        }
        val dividends = root.optJSONArray("dividends")?.let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Dividend(
                    id = o.getLong("id"),
                    market = Market.valueOf(o.getString("market")),
                    symbol = o.getString("symbol"),
                    name = o.getString("name"),
                    date = o.getLong("date"),
                    cashAmount = o.getDouble("cashAmount"),
                    tax = o.getDouble("tax"),
                    fee = o.getDouble("fee"),
                    stockShares = o.getDouble("stockShares"),
                    note = o.optString("note"),
                    perShare = if (o.has("perShare") && !o.isNull("perShare")) o.getDouble("perShare") else null,
                    fxRate = if (o.has("fxRate") && !o.isNull("fxRate")) o.getDouble("fxRate") else null,
                )
            }
        } ?: emptyList()
        val defaults = FeeSettings()
        val fees = root.optJSONObject("fees")?.let {
            FeeSettings(
                twDiscount = it.optDouble("twDiscount", defaults.twDiscount),
                twMinFee = it.optDouble("twMinFee", defaults.twMinFee),
                usCommission = it.optDouble("usCommission", defaults.usCommission),
                usDividendTaxRate = it.optDouble("usDividendTaxRate", defaults.usDividendTaxRate),
            )
        } ?: defaults
        // 舊版備份沒有分類與現金，視為空白
        val categories = root.optJSONArray("categories")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    StockCategory(
                        Market.valueOf(o.getString("market")),
                        o.getString("symbol"),
                        AssetCategory.valueOf(o.getString("category")),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val alerts = root.optJSONArray("alerts")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    PriceAlert(
                        id = o.getLong("id"),
                        market = Market.valueOf(o.getString("market")),
                        symbol = o.getString("symbol"),
                        name = o.getString("name"),
                        type = AlertType.valueOf(o.getString("type")),
                        threshold = o.getDouble("threshold"),
                        enabled = o.optBoolean("enabled", true),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val pledges = root.optJSONArray("pledges")?.let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Pledge(
                    id = o.getLong("id"),
                    symbol = o.getString("symbol"),
                    name = o.getString("name"),
                    shares = o.getDouble("shares"),
                    amount = o.getDouble("amount"),
                    ratePct = o.getDouble("ratePct"),
                    date = o.getLong("date"),
                    note = o.optString("note"),
                    returnDate = if (o.has("returnDate") && !o.isNull("returnDate")) o.getLong("returnDate") else null,
                )
            }
        } ?: emptyList()
        val holdingOrder = root.optJSONObject("holdingOrder")?.let { o ->
            Market.entries.mapNotNull { m ->
                o.optJSONArray(m.name)?.let { a -> m to (0 until a.length()).map { a.getString(it) } }
            }.toMap()
        } ?: emptyMap()
        val watchlist = root.optJSONArray("watchlist")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    WatchItem(
                        id = o.getLong("id"),
                        market = Market.valueOf(o.getString("market")),
                        symbol = o.getString("symbol"),
                        name = o.getString("name"),
                        position = o.getInt("position"),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val highWatch = root.optJSONArray("highWatch")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    HighWatchItem(
                        id = o.getLong("id"),
                        market = Market.valueOf(o.getString("market")),
                        symbol = o.getString("symbol"),
                        name = o.getString("name"),
                        position = o.getInt("position"),
                        levelCount = o.optInt("levelCount", 5).coerceIn(1, 20),
                        stepPct = o.optDouble("stepPct", 10.0).takeUnless { it.isNaN() || it <= 0 } ?: 10.0,
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val cashFlows = root.optJSONArray("cashFlows")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    CashFlow(
                        id = o.getLong("id"),
                        market = Market.valueOf(o.getString("market")),
                        type = CashFlowType.valueOf(o.getString("type")),
                        date = o.getLong("date"),
                        amount = o.getDouble("amount"),
                        note = o.optString("note"),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val loans = root.optJSONArray("loans")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    Loan(
                        id = o.getLong("id"),
                        type = LoanType.valueOf(o.getString("type")),
                        principal = o.getDouble("principal"),
                        annualRatePct = o.getDouble("annualRatePct"),
                        totalPeriods = o.getInt("totalPeriods"),
                        paidPeriods = o.optInt("paidPeriods", 0),
                        payDay = o.getInt("payDay"),
                        startDate = o.getLong("startDate"),
                        note = o.optString("note"),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        val sellLots = root.optJSONArray("sellLots")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    com.rboneone.stockrecord.data.SellLot(0, o.getLong("sellId"), o.getLong("buyId"), o.getDouble("shares"))
                }.getOrNull()
            }
        } ?: emptyList()
        val splits = root.optJSONArray("splits")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    StockSplit(
                        id = o.getLong("id"),
                        market = Market.valueOf(o.getString("market")),
                        symbol = o.getString("symbol"),
                        name = o.getString("name"),
                        suspendDate = o.getLong("suspendDate"),
                        resumeDate = o.getLong("resumeDate"),
                        ratio = o.getInt("ratio"),
                        applied = o.optBoolean("applied", false),
                    )
                }.getOrNull()
            }
        } ?: emptyList()
        return BackupData(
            root.optLong("exportedAt"), trades, dividends, fees, categories, root.optDouble("cash", 0.0), alerts, pledges,
            holdingOrder, watchlist, highWatch, cashFlows,
            root.optJSONObject("account")?.let {
                BackupAccount(it.getString("username"), it.getString("salt"), it.getString("hash"), it.optString("method", "PASSWORD"))
            },
            loans,
            root.optDouble("clecLivingCost", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            root.optString("clecMethod", "433").ifEmpty { "433" },
            com.rboneone.stockrecord.domain.Clec.Overrides(
                if (root.has("clecF")) root.optDouble("clecF") else null,
                if (root.has("clecG")) root.optDouble("clecG") else null,
                if (root.has("clecH")) root.optDouble("clecH") else null,
            ),
            splits,
            root.optString("addonMethod", "433").ifEmpty { "433" },
            root.optDouble("addonMonths", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            root.optDouble("addonMonthly", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            root.optDouble("addonTranches", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            if (root.has("addonInvested")) root.optDouble("addonInvested") else null,
            root.optBoolean("spiderNotify", false),
            sellLots,
        )
    }
}
