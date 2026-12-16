package com.rboneone.stockrecord.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.layout.size
import com.rboneone.stockrecord.ui.stepShares
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rboneone.stockrecord.data.AssetCategory
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.TaxType
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.TradeType
import com.rboneone.stockrecord.domain.FeeCalculator
import com.rboneone.stockrecord.domain.Portfolio
import com.rboneone.stockrecord.domain.Valuation
import com.rboneone.stockrecord.ui.AppViewModel
import com.rboneone.stockrecord.ui.formatDate
import com.rboneone.stockrecord.ui.formatMoney
import com.rboneone.stockrecord.ui.formatShares
import com.rboneone.stockrecord.ui.plainNumber
import com.rboneone.stockrecord.ui.toAmountOrNull
import java.time.LocalDate

private const val DAY_MILLIS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TradeEditScreen(vm: AppViewModel, tradeId: Long, onDone: () -> Unit, initialGrid: Boolean = false) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val trades by vm.trades.collectAsStateWithLifecycle()
    val dividends by vm.dividends.collectAsStateWithLifecycle()
    val sellLots by vm.sellLots.collectAsStateWithLifecycle()
    val pledges by vm.pledges.collectAsStateWithLifecycle()
    val isNew = tradeId == 0L

    var loaded by rememberSaveable { mutableStateOf(isNew) }
    var market by rememberSaveable { mutableStateOf(Market.TW) }
    var type by rememberSaveable { mutableStateOf(TradeType.BUY) }
    // 網格交易：只算在「網格」分頁；賣出時網格與一般持股各自挑自己的買進批次
    var grid by rememberSaveable { mutableStateOf(initialGrid) }
    var symbol by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var sharesText by rememberSaveable { mutableStateOf("") }
    var priceText by rememberSaveable { mutableStateOf("") }
    var taxType by rememberSaveable { mutableStateOf(TaxType.STOCK) }
    var feeText by rememberSaveable { mutableStateOf("") }
    var taxText by rememberSaveable { mutableStateOf("") }
    // 使用者手動改過手續費 / 稅金後，就不再自動覆蓋
    var feeManual by rememberSaveable { mutableStateOf(!isNew) }
    var taxManual by rememberSaveable { mutableStateOf(!isNew) }
    var note by rememberSaveable { mutableStateOf("") }
    // 使用者自己輸入過名稱，就不再自動帶入；改代號時會重新自動查詢
    var nameManual by rememberSaveable { mutableStateOf(!isNew) }
    var error by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Trade?>(null) }
    // 美股：這筆交易當時的美元兌台幣匯率；預設依交易日期自動帶入，可自行修改（帳務管理用它換算台幣）
    var fxText by rememberSaveable { mutableStateOf("") }
    var fxManual by rememberSaveable { mutableStateOf(false) }
    // 賣出：選擇要賣出的買進批次（買進編號 → 這次從該批次賣出的股數）
    val picked = remember { androidx.compose.runtime.mutableStateMapOf<Long, Double>() }
    // 這筆賣出原本有沒有指定批次（有的話改動時一樣要選；舊版本留下的可以先不選）
    var hadLots by remember { mutableStateOf(false) }

    LaunchedEffect(tradeId) {
        if (isNew) return@LaunchedEffect
        val t = vm.getTrade(tradeId) ?: return@LaunchedEffect
        original = t
        if (!loaded) {
            market = t.market; type = t.type; grid = t.grid; symbol = t.symbol; name = t.name; date = t.date
            sharesText = plainNumber(t.shares); priceText = plainNumber(t.price)
            taxType = t.taxType; feeText = plainNumber(t.fee); taxText = plainNumber(t.tax)
            note = t.note
            fxText = t.fxRate?.let { plainNumber(it) }.orEmpty(); fxManual = t.fxRate != null
            vm.getSellLots(tradeId).forEach { picked[it.buyId] = (picked[it.buyId] ?: 0.0) + it.shares }
            hadLots = picked.isNotEmpty()
            loaded = true
        }
    }

    // 分類存在股票上：輸入代號後帶出目前的分類，使用者改過才會在儲存時寫回
    var category by rememberSaveable { mutableStateOf<AssetCategory?>(null) }
    var categoryTouched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(market, symbol, loaded) {
        val sym = symbol.trim().uppercase()
        if (!loaded || categoryTouched || sym.isEmpty()) return@LaunchedEffect
        category = vm.getCategory(market, sym)
    }

    val nameHint = rememberStockNameLookup(vm, market, symbol, enabled = loaded && !nameManual) { name = it }

    // 匯率自動帶入：今天用目前匯率，過去的日期抓當日收盤匯率；抓不到就留空
    LaunchedEffect(market, date, fxManual, loaded) {
        if (market != Market.US || fxManual || !loaded) return@LaunchedEffect
        fxText = vm.fxRateOn(date)?.let { plainNumber(Math.round(it * 10_000) / 10_000.0) }.orEmpty()
    }

    val shares = sharesText.toAmountOrNull()
    val price = priceText.toAmountOrNull()
    val auto = FeeCalculator.calculate(market, type, shares ?: 0.0, price ?: 0.0, taxType, settings)
    LaunchedEffect(auto, feeManual, taxManual) {
        if (!feeManual) feeText = plainNumber(auto.fee)
        if (!taxManual) taxText = plainNumber(auto.tax)
    }

    // 逐日檢查股數：賣出（或改動既有交易）後，任何一天的賣出股數超過當天持有就不能儲存
    val shortageText: String? = run {
        val sym = symbol.trim().uppercase()
        val qty = shares
        if (sym.isEmpty() || qty == null || qty <= 0 || (isNew && type != TradeType.SELL)) return@run null
        val candidate = Trade(
            id = tradeId, market = market, symbol = sym, name = "", type = type, date = date,
            shares = qty, price = price ?: 1.0, fee = 0.0, tax = 0.0, grid = grid,
        )
        val after = trades.filter { it.id != tradeId } + candidate
        val s = Portfolio.firstShortage(after, dividends, market, sym, grid) ?: return@run null
        val action = if (isNew) "新增" else "儲存"
        if (type == TradeType.SELL && s.date == date) {
            "股數不足：${formatDate(date)} 當日可賣 ${formatShares(s.available)} 股，賣出合計 ${formatShares(s.sold)} 股，無法$action"
        } else {
            "$action 後會讓 ${formatDate(s.date)} 的賣出股數不足（當日持有 ${formatShares(s.available)} 股，" +
                "賣出 ${formatShares(s.sold)} 股），無法$action"
        }
    }

    // 賣出：已質押未歸還的股票不能賣（質押只有台股）
    val pledgeText: String? = run {
        val sym = symbol.trim().uppercase()
        val qty = shares
        if (type != TradeType.SELL || market != Market.TW || grid || sym.isEmpty() || qty == null || qty <= 0) return@run null
        val pledged = com.rboneone.stockrecord.domain.PledgeCalculator.pledgedOn(pledges, sym, date)
        val others = trades.filter { it.id != tradeId && it.market == market && it.symbol == sym && !it.grid }
        val held = Portfolio.sharesOn(others, dividends.filter { it.market == market && it.symbol == sym }, date)
        com.rboneone.stockrecord.domain.PledgeCalculator.sellPledgeError(pledged, held, qty)
    }
    val blockText = shortageText ?: pledgeText

    // 賣出：這檔股票還沒賣掉的買進批次（編輯時，這筆自己選的批次算回來），只列賣出日期以前買進的
    val openLots = remember(trades, dividends, sellLots, market, symbol, tradeId, date, type, grid) {
        val sym = symbol.trim().uppercase()
        if (type == TradeType.SELL && sym.isNotEmpty()) {
            Portfolio.openLots(trades, dividends, sellLots, market, sym, excludeSellId = tradeId, grid = grid).filter { it.date <= date }
        } else emptyList()
    }
    val pickedTotal = picked.values.sum()
    val lotsRequired = type == TradeType.SELL && openLots.isNotEmpty() && (isNew || hadLots || picked.isNotEmpty())
    val lotsError: String? = when {
        !lotsRequired -> null
        shares == null || shares <= 0 -> null
        picked.isEmpty() -> "請在下方選擇要賣出的買進批次"
        Math.abs(pickedTotal - shares) > 1e-6 -> "已選 ${formatShares(pickedTotal)} 股，賣出 ${formatShares(shares)} 股，數量要一致"
        else -> null
    }

    fun save() {
        val sym = symbol.trim().uppercase()
        val fee = feeText.toAmountOrNull() ?: 0.0
        val tax = if (market == Market.TW && type == TradeType.SELL) taxText.toAmountOrNull() ?: 0.0 else 0.0
        error = when {
            sym.isEmpty() -> "請輸入股票代號"
            shares == null || shares <= 0 -> "請輸入正確的股數"
            price == null || price <= 0 -> "請輸入正確的價格"
            fee < 0 || tax < 0 -> "手續費和稅金不能是負數"
            market == Market.US && fxText.isNotBlank() && (fxText.toAmountOrNull() ?: 0.0) <= 0 -> "匯率請輸入大於 0 的數字"
            blockText != null -> blockText
            lotsError != null -> lotsError
            else -> null
        }
        if (error != null) return
        if (categoryTouched) vm.setCategory(market, sym, category)
        vm.saveTrade(
            Trade(
                id = tradeId,
                market = market,
                symbol = sym,
                name = name.trim().ifEmpty { sym },
                type = type,
                date = date,
                shares = shares!!,
                price = price!!,
                fee = fee,
                tax = tax,
                taxType = taxType,
                note = note.trim(),
                fxRate = if (market == Market.US) fxText.toAmountOrNull()?.takeIf { it > 0 } else null,
                grid = grid,
            ),
            // 賣出：有選批次就一併存起來；舊版本留下的賣出沒選就不動
            lots = if (type == TradeType.SELL && picked.isNotEmpty()) picked.map { it.key to it.value } else null,
        )
        onDone()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTopBar(
            title = if (isNew) "新增交易" else "編輯交易",
            navigationIcon = {
                IconButton(onClick = onDone) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                if (!isNew) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "刪除")
                    }
                }
            },
        )
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChipRow(Market.entries, market, { it.label }) {
                market = it
                picked.clear()
                taxType = Valuation.defaultTaxType(it, symbol.trim())
                if (symbol.isNotBlank()) nameManual = false
            }
            ChipRow(TradeType.entries, type, { it.label }) { type = it }
            // 網格交易：勾選後這筆只算在「網格」分頁（舊紀錄可以在這裡改成網格）
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("網格交易", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                androidx.compose.material3.Switch(checked = grid, onCheckedChange = { grid = it; picked.clear(); error = null })
            }
            Text(
                if (grid) "這筆算在「網格」分頁；賣出時只能選網格買進的批次。"
                else "這筆算在一般持股；賣出時不能選網格買進的批次。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = symbol,
                onValueChange = {
                    symbol = it
                    picked.clear()
                    nameManual = false
                    taxType = Valuation.defaultTaxType(market, it.trim())
                },
                label = { Text("股票代號") },
                placeholder = { Text(if (market == Market.TW) "例如 2330" else "例如 AAPL") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; nameManual = true },
                label = { Text("股票名稱") },
                supportingText = nameHint?.let { { Text(it) } },
                placeholder = { Text(if (market == Market.TW) "例如 台積電" else "例如 Apple") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("分類", style = MaterialTheme.typography.labelLarge)
            CategoryChips(category) { category = it; categoryTouched = true }
            if (category == null) {
                Text(
                    "尚未分類的持股不會計入資產配置",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = formatDate(date),
                onValueChange = {},
                readOnly = true,
                label = { Text("交易日期") },
                trailingIcon = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Filled.DateRange, contentDescription = "選擇日期")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    priceText, { priceText = it },
                    if (market == Market.TW) "成交價（元）" else "成交價（美元）",
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    sharesText, { sharesText = it }, "股數",
                    supporting = if (market == Market.TW) "1 張 = 1000 股" else null,
                    // 上下箭頭：每按一次增減 1000 股
                    onStep = { dir -> sharesText = plainNumber(stepShares(sharesText.toAmountOrNull(), dir)); error = null },
                    stepDescription = " 1000 股",
                    modifier = Modifier.weight(1f),
                )
            }
            if (shares != null && price != null) {
                Text(
                    "成交金額　${formatMoney(market, shares * price)}",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (market == Market.TW && type == TradeType.SELL) {
                Text("證交稅類別", style = MaterialTheme.typography.labelLarge)
                ChipRow(TaxType.entries, taxType, { it.label }) { taxType = it }
            }

            if (market == Market.US) {
                NumberField(
                    fxText, { fxText = it; fxManual = true; error = null }, "匯率（美元兌台幣）",
                    supporting = when {
                        fxManual -> "已手動輸入；帳務管理用這個匯率換算台幣"
                        fxText.isEmpty() -> "抓不到當日匯率，可手動輸入；留空的話之後由 App 補上"
                        else -> "依交易日期自動帶入（今天為目前匯率，過去為當日收盤匯率）"
                    },
                    onResetAuto = if (fxManual) ({ fxManual = false }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            NumberField(
                feeText, { feeText = it; feeManual = true }, "手續費",
                supporting = if (feeManual) null else autoFeeHint(market, settings.twDiscount),
                onResetAuto = if (feeManual) ({ feeManual = false }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
            if (market == Market.TW && type == TradeType.SELL) {
                NumberField(
                    taxText, { taxText = it; taxManual = true }, "證交稅",
                    supporting = if (taxManual) null else "自動計算",
                    onResetAuto = if (taxManual) ({ taxManual = false }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (type == TradeType.SELL) {
                val pledgedNow = if (market == Market.TW) com.rboneone.stockrecord.domain.PledgeCalculator.pledgedOn(pledges, symbol.trim().uppercase(), date) else 0.0
                if (pledgedNow > 0) {
                    Text(
                        "這檔有 ${formatShares(pledgedNow)} 股已質押未歸還，不能賣出；賣出股數不可超過「持有 − 質押中」。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                LotPicker(
                    market = market, lots = openLots, picked = picked, shares = shares, price = price,
                    unspecifiedHint = !isNew && !hadLots,
                    onPick = { error = null },
                )
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("備註（選填）") },
                modifier = Modifier.fillMaxWidth(),
            )
            (blockText ?: error ?: lotsError.takeIf { picked.isNotEmpty() })?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = ::save, enabled = blockText == null, modifier = Modifier.fillMaxWidth()) { Text("儲存") }
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date * DAY_MILLIS)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = it / DAY_MILLIS }
                    showDatePicker = false
                }) { Text("確定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) { DatePicker(state) }
    }

    if (confirmDelete) {
        // 刪掉買進後，後面的賣出可能股數不足，不能刪
        val deleteShortage = original?.let { o ->
            Portfolio.firstShortage(trades.filter { it.id != tradeId }, dividends, o.market, o.symbol, o.grid)
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("刪除這筆交易？") },
            text = {
                Text(
                    if (deleteShortage != null) {
                        "刪除後會讓 ${formatDate(deleteShortage.date)} 的賣出股數不足（當日持有 ${formatShares(deleteShortage.available)} 股，" +
                            "賣出 ${formatShares(deleteShortage.sold)} 股），無法刪除。請先修改或刪除那筆賣出。"
                    } else "刪除後無法復原。",
                    color = if (deleteShortage != null) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
                )
            },
            confirmButton = {
                TextButton(enabled = deleteShortage == null, onClick = {
                    original?.let { vm.deleteTrade(it) }
                    confirmDelete = false
                    onDone()
                }) { Text("刪除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

private fun autoFeeHint(market: Market, discount: Double): String = when (market) {
    Market.TW -> "自動計算：0.1425% × ${plainNumber(discount)} 折扣"
    Market.US -> "自動帶入設定裡的每筆手續費"
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
            )
        }
    }
}

@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    /** 需要部分文字上色時使用，優先於 supporting */
    supportingAnnotated: AnnotatedString? = null,
    /** 有值時顯示「自動」按鈕，讓使用者恢復自動計算 */
    onResetAuto: (() -> Unit)? = null,
    /** 有值時在欄位右緣顯示上下箭頭；參數為 +1（增加）或 -1（減少） */
    onStep: ((Int) -> Unit)? = null,
    stepDescription: String = "",
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = supportingAnnotated?.let { { Text(it) } } ?: supporting?.let { { Text(it) } },
        trailingIcon = when {
            onResetAuto != null -> ({ TextButton(onClick = onResetAuto) { Text("自動") } })
            onStep != null -> ({
                Column {
                    IconButton(onClick = { onStep(1) }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "增加$stepDescription")
                    }
                    IconButton(onClick = { onStep(-1) }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "減少$stepDescription")
                    }
                }
            })
            else -> null
        },
        modifier = modifier,
    )
}

/**
 * 賣出：列出還沒賣掉的買進批次，點選要賣出的批次（再點一次取消）。
 * 依點選順序分配股數：每批最多拿剩餘股數，湊到賣出股數為止。顯示每批的買價與依成交價估算的損益。
 */
@Composable
private fun LotPicker(
    market: Market,
    lots: List<Portfolio.OpenLot>,
    picked: androidx.compose.runtime.snapshots.SnapshotStateMap<Long, Double>,
    shares: Double?,
    price: Double?,
    unspecifiedHint: Boolean,
    onPick: () -> Unit,
) {
    Text("選擇要賣出的買進批次", style = MaterialTheme.typography.labelLarge)
    if (lots.isEmpty()) {
        Text(
            "這檔股票沒有還沒賣出的買進紀錄（請先輸入股票代號、確認買進日期在賣出日期之前）",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    if (unspecifiedHint) {
        Text(
            "這筆賣出是舊版本留下的，還沒指定賣的是哪一批買進，目前用先進先出暫代。選好批次後儲存，成本與已實現損益就會改用你選的批次。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
        )
    }
    val unit = if (market == Market.TW) "張數 = 股數 ÷ 1000" else ""
    val need = shares ?: 0.0
    Text(
        "已選 ${formatShares(picked.values.sum())} / 賣出 ${formatShares(need)} 股" + if (unit.isNotEmpty()) "（$unit）" else "",
        style = MaterialTheme.typography.bodySmall,
        color = if (picked.isNotEmpty() && Math.abs(picked.values.sum() - need) > 1e-6) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    lots.forEach { lot ->
        val chosen = picked[lot.buyId]
        val selected = chosen != null
        val label = if (lot.buyId < 0) "配股" else "買進"
        androidx.compose.material3.Card(
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth().clickable {
                if (selected) picked.remove(lot.buyId)
                else {
                    val left = need - picked.values.sum()
                    if (left > 1e-9) picked[lot.buyId] = minOf(lot.shares, left)
                }
                onPick()
            },
        ) {
            Column(Modifier.padding(12.dp)) {
                Row {
                    Text(
                        "${if (selected) "✔ " else ""}$label ${formatDate(lot.date)}",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                    Text("剩 ${formatShares(lot.shares)} 股", style = MaterialTheme.typography.bodyMedium)
                }
                val cost = "成本 ${com.rboneone.stockrecord.ui.formatPrice(lot.unitCost)} / 股"
                val take = chosen ?: minOf(lot.shares, if (need > 0) need else lot.shares)
                val est = price?.takeIf { it > 0 }?.let { (it - lot.unitCost) * take }
                Text(
                    cost + (if (selected) "　賣出 ${formatShares(chosen!!)} 股" else "") +
                        (est?.let { "　預估損益 ${formatMoney(market, it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
