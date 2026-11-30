package com.rboneone.stockrecord.data

import android.content.Context
import android.content.SharedPreferences
import com.rboneone.stockrecord.domain.Clec
import com.rboneone.stockrecord.domain.FeeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 自動備份週期換算成總小時 */
fun SyncConfig.totalHours(): Int = (intervalDays * 24 + intervalHours).coerceAtLeast(1)

/** 資料異動後要不要自動備份：自動備份開啟、已選好備份檔，而且「新增或修改後自動備份」也開著 */
fun SyncConfig.backupOnChangeActive(): Boolean = auto && autoFileUri != null && backupOnChange

data class SyncConfig(
    /** true：依週期自動備份；false：手動 */
    val auto: Boolean = false,
    /** 自動備份週期 = 天數 × 24 + 小時數（預設 0 天 24 小時），至少 1 小時 */
    val intervalDays: Int = 0,
    val intervalHours: Int = 24,
    /** 自動備份寫入的檔案（使用者用系統檔案選擇器選的，可放在 Google 雲端硬碟）；null 表示還沒選 */
    val autoFileUri: String? = null,
    val autoFileName: String? = null,
    /** 新增或修改資料後立刻自動備份；只有自動備份開啟時才有作用，預設關 */
    val backupOnChange: Boolean = false,
    val lastSyncAt: Long = 0,
    val lastResult: String? = null,
)

/** 每個帳號各自一份設定 */
class SettingsRepository(context: Context, userId: String) {
    private val prefs = context.getSharedPreferences(prefsName(userId), Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadFees())
    val settings: StateFlow<FeeSettings> = _settings.asStateFlow()

    private val _refreshSeconds = MutableStateFlow(prefs.getInt(KEY_REFRESH, DEFAULT_REFRESH_SECONDS))
    /** 持股總覽自動刷新股價的秒數 */
    val refreshSeconds: StateFlow<Int> = _refreshSeconds.asStateFlow()

    private val _cash = MutableStateFlow(prefs.double(KEY_CASH, 0.0))
    /** 資產配置用的現金（台幣），由使用者輸入 */
    val cash: StateFlow<Double> = _cash.asStateFlow()

    private val _clecLivingCost = MutableStateFlow(prefs.double(KEY_CLEC_LIVING, 0.0))
    /** CLEC 退休投資策略：一年生活費（元） */
    val clecLivingCost: StateFlow<Double> = _clecLivingCost.asStateFlow()

    private val _clecMethod = MutableStateFlow(prefs.getString(KEY_CLEC_METHOD, null) ?: "433")
    /** CLEC 退休投資策略：配置方式代碼（例如 433） */
    val clecMethod: StateFlow<String> = _clecMethod.asStateFlow()

    private val _addonMethod = MutableStateFlow(prefs.getString(KEY_ADDON_METHOD, null) ?: "433")
    /** 加減碼策略：配置方式代碼 */
    val addonMethod: StateFlow<String> = _addonMethod.asStateFlow()

    private val _addonMonths = MutableStateFlow(prefs.double(KEY_ADDON_MONTHS, 0.0))
    /** 加減碼策略：預留月數 */
    val addonMonths: StateFlow<Double> = _addonMonths.asStateFlow()

    private val _addonMonthly = MutableStateFlow(prefs.double(KEY_ADDON_MONTHLY, 0.0))
    /** 加減碼策略：每月生活費（元） */
    val addonMonthly: StateFlow<Double> = _addonMonthly.asStateFlow()

    private val _addonInvested = MutableStateFlow(prefs.getString(KEY_ADDON_INVESTED, null)?.toDoubleOrNull())
    /** 加減碼策略：手動輸入的投入資金；null 表示自動（持股成本） */
    val addonInvested: StateFlow<Double?> = _addonInvested.asStateFlow()

    private val _addonTranches = MutableStateFlow(prefs.double(KEY_ADDON_TRANCHES, 0.0))
    /** 加減碼策略：加碼等份 */
    val addonTranches: StateFlow<Double> = _addonTranches.asStateFlow()

    private val _clecOverrides = MutableStateFlow(
        Clec.Overrides(
            prefs.getString(KEY_CLEC_F, null)?.toDoubleOrNull(),
            prefs.getString(KEY_CLEC_G, null)?.toDoubleOrNull(),
            prefs.getString(KEY_CLEC_H, null)?.toDoubleOrNull(),
        )
    )
    /** CLEC 退休投資策略：F 指數ETF、G 正二ETF、H 類現金 的手動數值；null 表示自動 */
    val clecOverrides: StateFlow<Clec.Overrides> = _clecOverrides.asStateFlow()

    private val _holdingOrder = MutableStateFlow(
        Market.entries.associateWith { m -> prefs.getString(orderKey(m), null).orEmpty().split(',').filter { it.isNotEmpty() } }
    )
    /** 使用者自訂的庫存股順序（股票代號），依市場分開 */
    val holdingOrder: StateFlow<Map<Market, List<String>>> = _holdingOrder.asStateFlow()

    fun setHoldingOrder(market: Market, symbols: List<String>) {
        prefs.edit().putString(orderKey(market), symbols.joinToString(",")).apply()
        _holdingOrder.value = _holdingOrder.value + (market to symbols)
    }

    private fun orderKey(market: Market) = "holding_order_${market.name}"

    private val _sync = MutableStateFlow(loadSync())
    val sync: StateFlow<SyncConfig> = _sync.asStateFlow()

    private fun SharedPreferences.double(key: String, default: Double) =
        getString(key, null)?.toDoubleOrNull() ?: default

    private fun loadFees(): FeeSettings {
        val d = FeeSettings()
        return FeeSettings(
            twDiscount = prefs.double(KEY_TW_DISCOUNT, d.twDiscount),
            twMinFee = prefs.double(KEY_TW_MIN_FEE, d.twMinFee),
            usCommission = prefs.double(KEY_US_COMMISSION, d.usCommission),
            usDividendTaxRate = prefs.double(KEY_US_DIV_TAX, d.usDividendTaxRate),
        )
    }

    private fun loadSync() = SyncConfig(
        auto = prefs.getBoolean(KEY_SYNC_AUTO, false),
        intervalDays = prefs.getInt(KEY_SYNC_DAYS, 0),
        intervalHours = prefs.getInt(KEY_SYNC_HOURS, 24),
        autoFileUri = prefs.getString(KEY_AUTO_URI, null),
        autoFileName = prefs.getString(KEY_AUTO_NAME, null),
        backupOnChange = prefs.getBoolean(KEY_SYNC_ON_CHANGE, false),
        lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0),
        lastResult = prefs.getString(KEY_LAST_RESULT, null),
    )

    fun update(settings: FeeSettings) {
        prefs.edit()
            .putString(KEY_TW_DISCOUNT, settings.twDiscount.toString())
            .putString(KEY_TW_MIN_FEE, settings.twMinFee.toString())
            .putString(KEY_US_COMMISSION, settings.usCommission.toString())
            .putString(KEY_US_DIV_TAX, settings.usDividendTaxRate.toString())
            .apply()
        _settings.value = settings
    }

    /** 上次發出「質押維持率過低」通知的交易日，同一天只通知一次 */
    var pledgeAlertDay: Long
        get() = prefs.getLong(KEY_PLEDGE_ALERT_DAY, -1)
        set(value) = prefs.edit().putLong(KEY_PLEDGE_ALERT_DAY, value).apply()

    private val _spiderNotify = MutableStateFlow(prefs.getBoolean(KEY_SPIDER_NOTIFY, false))
    /** 蛛網投資通知：股票漲跌清單的股票穿越技術點時通知；預設關閉 */
    val spiderNotify: StateFlow<Boolean> = _spiderNotify.asStateFlow()

    fun setSpiderNotify(on: Boolean) {
        prefs.edit().putBoolean(KEY_SPIDER_NOTIFY, on).apply()
        if (on && !_spiderNotify.value) clearSpiderZones()
        _spiderNotify.value = on
    }

    private val _spiderBuffer = MutableStateFlow(prefs.double(KEY_SPIDER_BUFFER, DEFAULT_SPIDER_BUFFER_PCT))
    /** 蛛網投資通知的緩衝（%）：現價要超過技術點這麼多才算穿越，預設 2% */
    val spiderBuffer: StateFlow<Double> = _spiderBuffer.asStateFlow()

    fun setSpiderBuffer(pct: Double) {
        val v = pct.coerceIn(0.0, MAX_SPIDER_BUFFER_PCT)
        prefs.edit().putString(KEY_SPIDER_BUFFER, v.toString()).apply()
        _spiderBuffer.value = v
    }

    /** 每檔股票、每個技術點目前在上方（U）或下方（D）：存成「股票id|技術點|U」 */
    fun spiderZone(itemId: Long, label: String): com.rboneone.stockrecord.domain.HighWatch.Zone? {
        val prefix = "$itemId|$label|"
        val e = (prefs.getStringSet(KEY_SPIDER_ZONES, emptySet()) ?: emptySet()).firstOrNull { it.startsWith(prefix) } ?: return null
        return when (e.removePrefix(prefix)) {
            "U" -> com.rboneone.stockrecord.domain.HighWatch.Zone.ABOVE
            "D" -> com.rboneone.stockrecord.domain.HighWatch.Zone.BELOW
            else -> null
        }
    }

    fun setSpiderZone(itemId: Long, label: String, zone: com.rboneone.stockrecord.domain.HighWatch.Zone?) {
        val prefix = "$itemId|$label|"
        val rest = (prefs.getStringSet(KEY_SPIDER_ZONES, emptySet()) ?: emptySet()).filterNot { it.startsWith(prefix) }.toSet()
        val next = when (zone) {
            com.rboneone.stockrecord.domain.HighWatch.Zone.ABOVE -> rest + (prefix + "U")
            com.rboneone.stockrecord.domain.HighWatch.Zone.BELOW -> rest + (prefix + "D")
            null -> rest
        }
        prefs.edit().putStringSet(KEY_SPIDER_ZONES, next).apply()
    }

    /** 重新開啟蛛網通知時清掉記錄的位置，從目前價格重新開始 */
    fun clearSpiderZones() { prefs.edit().remove(KEY_SPIDER_ZONES).apply() }

    /** 已通知過的蛛網條件（股票、技術點、方向、交易日），同一條件每天只通知一次；只保留當天的 */
    fun spiderSent(day: Long): Set<String> =
        (prefs.getStringSet(KEY_SPIDER_SENT, emptySet()) ?: emptySet()).filter { it.endsWith("|$day") }.toSet()

    fun addSpiderSent(key: String, day: Long) {
        prefs.edit().putStringSet(KEY_SPIDER_SENT, spiderSent(day) + key).apply()
    }

    private val _pledgeIncludeLeveraged = MutableStateFlow(prefs.getBoolean(KEY_PLEDGE_INCLUDE_LEV, true))
    /** 可質押股票總市值是否包含「正二」分類 */
    val pledgeIncludeLeveraged: StateFlow<Boolean> = _pledgeIncludeLeveraged.asStateFlow()

    fun setPledgeIncludeLeveraged(include: Boolean) {
        prefs.edit().putBoolean(KEY_PLEDGE_INCLUDE_LEV, include).apply()
        _pledgeIncludeLeveraged.value = include
    }

    fun setClecLivingCost(amount: Double) {
        prefs.edit().putString(KEY_CLEC_LIVING, amount.toString()).apply()
        _clecLivingCost.value = amount
    }

    fun setClecOverrides(o: Clec.Overrides) {
        prefs.edit().apply {
            fun put(key: String, v: Double?) = if (v == null) remove(key) else putString(key, v.toString())
            put(KEY_CLEC_F, o.indexEtf); put(KEY_CLEC_G, o.leveragedEtf); put(KEY_CLEC_H, o.cashLike)
        }.apply()
        _clecOverrides.value = o
    }

    fun setAddonMethod(code: String) {
        prefs.edit().putString(KEY_ADDON_METHOD, code).apply()
        _addonMethod.value = code
    }

    fun setAddonMonths(n: Double) {
        prefs.edit().putString(KEY_ADDON_MONTHS, n.toString()).apply()
        _addonMonths.value = n
    }

    fun setAddonMonthly(amount: Double) {
        prefs.edit().putString(KEY_ADDON_MONTHLY, amount.toString()).apply()
        _addonMonthly.value = amount
    }

    fun setAddonInvested(amount: Double?) {
        prefs.edit().apply { if (amount == null) remove(KEY_ADDON_INVESTED) else putString(KEY_ADDON_INVESTED, amount.toString()) }.apply()
        _addonInvested.value = amount
    }

    fun setAddonTranches(n: Double) {
        prefs.edit().putString(KEY_ADDON_TRANCHES, n.toString()).apply()
        _addonTranches.value = n
    }

    fun setClecMethod(code: String) {
        prefs.edit().putString(KEY_CLEC_METHOD, code).apply()
        _clecMethod.value = code
    }

    fun setCash(amount: Double) {
        prefs.edit().putString(KEY_CASH, amount.toString()).apply()
        _cash.value = amount
    }

    fun setRefreshSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_REFRESH, seconds).apply()
        _refreshSeconds.value = seconds
    }

    fun updateSync(transform: (SyncConfig) -> SyncConfig) {
        val s = transform(_sync.value)
        prefs.edit()
            .putBoolean(KEY_SYNC_AUTO, s.auto)
            .putInt(KEY_SYNC_DAYS, s.intervalDays)
            .putInt(KEY_SYNC_HOURS, s.intervalHours)
            .putString(KEY_AUTO_URI, s.autoFileUri)
            .putString(KEY_AUTO_NAME, s.autoFileName)
            .putBoolean(KEY_SYNC_ON_CHANGE, s.backupOnChange)
            .putLong(KEY_LAST_SYNC, s.lastSyncAt)
            .putString(KEY_LAST_RESULT, s.lastResult)
            .apply()
        _sync.value = s
    }

    companion object {
        const val DEFAULT_REFRESH_SECONDS = 30
        const val MIN_REFRESH_SECONDS = 10

        fun prefsName(userId: String) = "settings_$userId"

        /** 舊版（單人）設定檔名稱 */
        const val LEGACY_PREFS = "settings"

        private const val KEY_TW_DISCOUNT = "tw_discount"
        private const val KEY_TW_MIN_FEE = "tw_min_fee"
        private const val KEY_US_COMMISSION = "us_commission"
        private const val KEY_US_DIV_TAX = "us_dividend_tax"
        private const val KEY_REFRESH = "refresh_seconds"
        private const val KEY_CASH = "cash_twd"
        private const val KEY_ADDON_METHOD = "addon_method"
        private const val KEY_ADDON_MONTHS = "addon_months"
        private const val KEY_ADDON_MONTHLY = "addon_monthly"
        private const val KEY_ADDON_INVESTED = "addon_invested"
        private const val KEY_ADDON_TRANCHES = "addon_tranches"
        private const val KEY_CLEC_LIVING = "clec_living_cost"
        private const val KEY_CLEC_METHOD = "clec_method"
        private const val KEY_CLEC_F = "clec_f"
        private const val KEY_CLEC_G = "clec_g"
        private const val KEY_CLEC_H = "clec_h"
        private const val KEY_PLEDGE_ALERT_DAY = "pledge_alert_day"
        private const val KEY_PLEDGE_INCLUDE_LEV = "pledge_include_leveraged"
        private const val KEY_SYNC_AUTO = "sync_auto"
        private const val KEY_SYNC_HOURS = "sync_hours"
        private const val KEY_SYNC_DAYS = "sync_days"
        private const val KEY_AUTO_URI = "sync_auto_uri"
        private const val KEY_AUTO_NAME = "sync_auto_name"
        private const val KEY_SPIDER_NOTIFY = "spider_notify"
        private const val KEY_SPIDER_SENT = "spider_sent"
        private const val KEY_SPIDER_BUFFER = "spider_buffer"
        private const val KEY_SPIDER_ZONES = "spider_zones"
        const val DEFAULT_SPIDER_BUFFER_PCT = 2.0
        const val MAX_SPIDER_BUFFER_PCT = 20.0
        private const val KEY_SYNC_ON_CHANGE = "sync_on_change"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_RESULT = "last_sync_result"
    }
}
