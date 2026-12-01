package com.rboneone.stockrecord.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rboneone.stockrecord.data.HighWatchItem
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.MarketIndex
import com.rboneone.stockrecord.data.MarketIndices
import com.rboneone.stockrecord.data.Quote
import com.rboneone.stockrecord.domain.HighWatch
import com.rboneone.stockrecord.ui.AppViewModel
import com.rboneone.stockrecord.ui.formatPrice
import com.rboneone.stockrecord.ui.toAmountOrNull
import com.rboneone.stockrecord.ui.plainNumber
import com.rboneone.stockrecord.ui.theme.ProfitRed
import com.rboneone.stockrecord.ui.theme.pnlColor
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val HIGH_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd")

/** 「網格名單」：現價與近 2 年最高價的比較，漲跌幅 = 現價 ÷ 最高價 × 100% */
@Composable
fun HighWatchTab(vm: AppViewModel, refreshSeconds: Int) {
    val list by vm.highWatch.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val spiderOn by vm.spiderNotify.collectAsStateWithLifecycle()
    val anchors by vm.spiderAnchors.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<HighWatchItem?>(null) }
    // 展開的股票（顯示技術點 P1～P5），預設全部收合
    var expanded by rememberSaveable { mutableStateOf(setOf<Long>()) }

    // 最高價一天抓一次
    LaunchedEffect(Unit) { vm.refreshHighs(force = false) }

    var order by remember(list) { mutableStateOf(list) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex < 0 || toIndex < 0) return@rememberReorderableLazyListState
        order = order.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (order.isEmpty()) {
                EmptyHint("還沒有設定股票\n按右下角「新增設定」\n比較現價與近 2 年最高價")
                return@Column
            }
            HighHeader()
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                items(order, key = { it.id }) { item ->
                    ReorderableItem(reorderState, key = item.id) { dragging ->
                        Surface(
                            shadowElevation = if (dragging) 8.dp else 0.dp,
                            color = if (dragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                        ) {
                            Column {
                                val quote = quotes[item.market to item.symbol]
                                val open = item.id in expanded
                                // 網格通知開啟時，用通知的基準價標示位置（還沒有基準價時用開啟時會取的最近技術點）
                                val anchor = if (!spiderOn) null else anchors[item.id]
                                    ?: HighWatch.spiderStep(null, quote?.price, HighWatch.effectiveHigh(item.highPrice, quote?.price), item.levelCount, item.stepPct).anchor
                                HighRow(
                                    item,
                                    quote,
                                    open,
                                    anchor,
                                    Modifier
                                        .longPressDraggableHandle(
                                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                            onDragStopped = { vm.reorderHighWatch(order.map { it.id }) },
                                        )
                                        .clickable(onClickLabel = if (open) "收合" else "展開") {
                                            expanded = if (open) expanded - item.id else expanded + item.id
                                        },
                                )
                                if (open) {
                                    DropLevelsPanel(
                                        item,
                                        HighWatch.effectiveHigh(item.highPrice, quote?.price),
                                        quote?.price,
                                        anchor,
                                        onApply = { c, p -> vm.updateHighLevels(item, c, p) },
                                        onRemove = { removing = item },
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
                item(key = "hint") {
                    Text(
                        "漲跌幅 = 現價 ÷ 最高價 × 100%\n" +
                            "最高價為近 2 年的最高股價，每天更新一次；現價每 $refreshSeconds 秒更新。\n" +
                            "點一下股票展開技術點（預設 P1～P5：從 2 年最高價每格下跌 10% 的價位），展開後可調整格數與每格百分比，再點收合。\n" +
                            "長按可拖曳調整順序；要移除請展開後按「移除這檔」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
        ExtendedFloatingActionButton(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            onClick = { adding = true },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("新增設定") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (adding) AddHighDialog(vm, onDismiss = { adding = false })
    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("${item.name} ${item.symbol}") },
            text = { Text("要從網格名單清單中移除嗎？") },
            confirmButton = {
                TextButton(onClick = { vm.removeHighWatch(item); removing = null }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

private const val W_STOCK = 1.3f
private const val W_NUM = 1f

@Composable
private fun HighHeader() {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("股票", Modifier.weight(W_STOCK), style = style, color = color)
        Text("2年最高價", Modifier.weight(W_NUM), style = style, color = color, textAlign = TextAlign.End)
        Text("現價", Modifier.weight(W_NUM), style = style, color = color, textAlign = TextAlign.End)
        Text("漲跌幅", Modifier.weight(W_NUM), style = style, color = color, textAlign = TextAlign.End)
    }
    HorizontalDivider()
}

@Composable
private fun HighRow(item: HighWatchItem, quote: Quote?, expanded: Boolean, anchor: Double?, modifier: Modifier) {
    val price = quote?.price
    val high = HighWatch.effectiveHigh(item.highPrice, price)
    val ratio = HighWatch.ratio(price, high)
    val newHigh = price != null && item.highPrice != null && price >= item.highPrice
    val sub = MaterialTheme.typography.bodySmall
    val subColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(W_STOCK)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(watchSubtitle(item.market, item.symbol), style = sub, color = subColor)
        }
        Column(Modifier.weight(W_NUM), horizontalAlignment = Alignment.End) {
            Text(high?.let { formatPrice(it) } ?: "--", style = MaterialTheme.typography.bodyLarge)
            val date = when {
                newHigh -> "今天"
                item.highDate != null -> LocalDate.ofEpochDay(item.highDate).format(HIGH_DATE)
                else -> "抓取中"
            }
            Text(date, style = sub, color = subColor)
        }
        Column(Modifier.weight(W_NUM), horizontalAlignment = Alignment.End) {
            val change = quote?.let { it.price - it.previousClose } ?: 0.0
            Text(
                price?.let { formatPrice(it) } ?: "--",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = pnlColor(change),
            )
        }
        Column(Modifier.weight(W_NUM), horizontalAlignment = Alignment.End) {
            Text(
                ratio?.let { "%.2f%%".format(it) } ?: "--",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (newHigh) ProfitRed else Color.Unspecified,
            )
            if (newHigh) Text("創新高", style = sub, color = ProfitRed)
            else {
                val levels = HighWatch.dropLevels(high, item.levelCount, item.stepPct)
                val view = HighWatch.spiderView(anchor, levels)
                val here = view?.here ?: HighWatch.currentLevel(price, levels)
                here?.let {
                    // 目前所在的技術點：用醒目的底色標示（網格通知開啟時是通知的基準價）
                    Text(
                        "在 ${it.label}", style = sub, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    )
                    if (view != null) {
                        val next = listOfNotNull(view.sell?.let { s -> "賣 ${s.label}" }, view.buy?.let { s -> "買 ${s.label}" }).joinToString("／")
                        if (next.isNotEmpty()) Text(next, style = sub, color = subColor)
                    }
                }
            }
        }
        }
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/** 展開內容：技術點，股價 = 2 年最高點 × (1 − 下跌百分比)；可調整技術點格數與每格下跌百分比 */
@Composable
private fun DropLevelsPanel(item: HighWatchItem, high: Double?, price: Double?, anchor: Double?, onApply: (Int, Double) -> Unit, onRemove: () -> Unit) {
    val style = MaterialTheme.typography.bodyMedium
    val head = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    var countText by remember(item.id, item.levelCount) { mutableStateOf(item.levelCount.toString()) }
    var stepText by remember(item.id, item.stepPct) { mutableStateOf(plainNumber(item.stepPct)) }
    val error = HighWatch.levelSettingsError(countText.trim().toIntOrNull(), stepText.toAmountOrNull())
    val changed = countText.trim() != item.levelCount.toString() || stepText.toAmountOrNull() != item.stepPct
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("技術點", Modifier.weight(1f), style = head, color = color)
            Text("下跌百分比", Modifier.weight(1f), style = head, color = color, textAlign = TextAlign.End)
            Text("股價", Modifier.weight(1f), style = head, color = color, textAlign = TextAlign.End)
        }
        val levels = HighWatch.dropLevels(high, item.levelCount, item.stepPct)
        if (levels.isEmpty()) {
            Text("還沒有 2 年最高價，抓到後才能計算", style = head, color = color, modifier = Modifier.padding(vertical = 8.dp))
        } else {
            // 網格通知開啟時用通知的基準價標示位置，並標出下一個賣點、買點；沒開啟時標示現價已跌到的技術點
            val view = HighWatch.spiderView(anchor, levels)
            val current = view?.here ?: HighWatch.currentLevel(price, levels)
            levels.forEach { l ->
                val here = l == current
                val bg = if (here) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent
                val fg = if (here) MaterialTheme.colorScheme.onTertiaryContainer else Color.Unspecified
                val tag = when {
                    here -> "（目前）"
                    view?.sell == l -> "（賣點）"
                    view?.buy == l -> "（買點）"
                    else -> ""
                }
                Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text("${l.label}$tag", Modifier.weight(1f), style = style, fontWeight = FontWeight.Bold, color = fg)
                    Text("${plainNumber(l.dropPct)}%", Modifier.weight(1f), style = style, textAlign = TextAlign.End, color = fg)
                    Text(formatPrice(l.price), Modifier.weight(1f), style = style, textAlign = TextAlign.End, color = fg)
                }
            }
            Text(
                when {
                    view != null -> "網格通知基準價在 ${view.here.label}：現價漲到 ${view.sell?.label ?: "（已無更高的技術點）"} 通知賣點、跌到 ${view.buy?.label ?: "（已無更低的技術點）"} 通知買點"
                    current == null -> "現價高於 ${levels.first().label}，還沒跌到任何技術點"
                    else -> "現價在 ${current.label}：已跌到 ${current.label}，還沒到下一個技術點"
                },
                style = head, color = color, modifier = Modifier.padding(top = 4.dp),
            )
        }
        // 調整這一檔的技術點格數與每格下跌百分比
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = countText, onValueChange = { countText = it },
                label = { Text("技術點格數") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = stepText, onValueChange = { stepText = it },
                label = { Text("每格下跌（%）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
        }
        if (changed && error != null) Text(error, style = head, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onRemove) { Text("移除這檔", color = MaterialTheme.colorScheme.error) }
            TextButton(
                onClick = { onApply(countText.trim().toInt(), stepText.toAmountOrNull()!!) },
                enabled = changed && error == null,
            ) { Text("套用") }
        }
    }
}

@Composable
private fun AddHighDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var market by remember { mutableStateOf(Market.TW) }
    var symbol by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var nameManual by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var indexMode by remember { mutableStateOf(false) }
    var index by remember { mutableStateOf<MarketIndex?>(null) }
    var countText by remember { mutableStateOf(HighWatch.DEFAULT_LEVEL_COUNT.toString()) }
    var stepText by remember { mutableStateOf(plainNumber(HighWatch.DEFAULT_STEP_PCT)) }
    val nameHint = rememberStockNameLookup(vm, market, symbol, enabled = !nameManual) { name = it }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增網格名單設定") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Market.entries.forEach { m ->
                        FilterChip(
                            selected = !indexMode && market == m,
                            onClick = { market = m; nameManual = false; indexMode = false; error = null },
                            label = { Text(m.label) },
                        )
                    }
                    FilterChip(
                        selected = indexMode,
                        onClick = { indexMode = true; error = null },
                        label = { Text("指數") },
                    )
                }
                if (indexMode) {
                    IndexPicker(index, { index = it; error = null }, MarketIndices.ALL.filter { it.hasHistory })
                } else {
                    OutlinedTextField(
                        value = symbol,
                        onValueChange = { symbol = it; nameManual = false; error = null },
                        label = { Text("股票代號") },
                        placeholder = { Text(if (market == Market.TW) "例如 0050" else "例如 QQQ") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; nameManual = true },
                        label = { Text("股票名稱") },
                        supportingText = nameHint?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countText, onValueChange = { countText = it; error = null },
                        label = { Text("技術點格數") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = stepText, onValueChange = { stepText = it; error = null },
                        label = { Text("每格下跌（%）") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "最高價自動抓取近 2 年的最高股價；預設 5 格、每格下跌 10%（P1～P5 = 下跌 10%～50%）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val levelCount = countText.trim().toIntOrNull()
                val stepPct = stepText.toAmountOrNull()
                HighWatch.levelSettingsError(levelCount, stepPct)?.let { error = it; return@TextButton }
                if (indexMode) {
                    val idx = index ?: run { error = "請選擇指數"; return@TextButton }
                    scope.launch {
                        if (vm.addHighWatch(idx.market, idx.symbol, idx.name, levelCount!!, stepPct!!)) onDismiss()
                        else error = "這檔股票已經在清單中"
                    }
                    return@TextButton
                }
                val sym = symbol.trim().uppercase()
                if (sym.isEmpty()) {
                    error = "請輸入股票代號"
                    return@TextButton
                }
                scope.launch {
                    if (vm.addHighWatch(market, sym, name.trim().ifEmpty { sym }, levelCount!!, stepPct!!)) onDismiss()
                    else error = "這檔股票已經在清單中"
                }
            }) { Text("新增") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
