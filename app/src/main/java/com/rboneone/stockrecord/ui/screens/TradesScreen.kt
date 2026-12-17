package com.rboneone.stockrecord.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.rboneone.stockrecord.ui.theme.AppCard as Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rboneone.stockrecord.data.Dividend
import com.rboneone.stockrecord.data.Market
import com.rboneone.stockrecord.data.Trade
import com.rboneone.stockrecord.data.TradeType
import com.rboneone.stockrecord.ui.AppViewModel
import com.rboneone.stockrecord.ui.formatDate
import com.rboneone.stockrecord.ui.formatMoney
import com.rboneone.stockrecord.ui.formatPrice
import com.rboneone.stockrecord.ui.formatShares
import com.rboneone.stockrecord.ui.theme.LossGreen
import com.rboneone.stockrecord.ui.theme.ProfitRed

@Composable
fun TradesScreen(
    vm: AppViewModel,
    /** true＝網格分頁的紀錄：只列網格的買賣，沒有股利 */
    gridOnly: Boolean = false,
    showDividends: Boolean,
    onShowDividendsChange: (Boolean) -> Unit,
    onTradeClick: (Trade) -> Unit,
    onDividendClick: (Dividend) -> Unit,
    onBack: () -> Unit,
    onAddTrade: () -> Unit,
    onAddDividend: () -> Unit,
) {
    val swipe by vm.swipeNav.collectAsStateWithLifecycle()
    var addMenu by remember { mutableStateOf(false) }
    val allTrades by vm.trades.collectAsStateWithLifecycle()
    val trades = if (gridOnly) allTrades.filter { it.grid } else allTrades
    val sellLots by vm.sellLots.collectAsStateWithLifecycle()
    val byStock = gridOnly && vm.gridGroupByStock.collectAsStateWithLifecycle().value
    var openedStocks by rememberSaveable { mutableStateOf(setOf<String>()) }
    val unspecified by vm.unspecifiedSells.collectAsStateWithLifecycle()
    val dividends by vm.dividends.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<Market?>(null) }
    // 已展開的日期（買賣、股利各自記錄），預設全部收合
    var openedTrades by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var openedDividends by rememberSaveable { mutableStateOf(setOf<Long>()) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(
            if (gridOnly) "網格紀錄" else "紀錄",
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
            },
            actions = {
                if (gridOnly) {
                    TextButton(onClick = onAddTrade) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text("新增")
                    }
                } else Box {
                    TextButton(onClick = { addMenu = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text("新增")
                    }
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text("新增買賣") }, onClick = { addMenu = false; onAddTrade() })
                        DropdownMenuItem(text = { Text("新增股利") }, onClick = { addMenu = false; onAddDividend() })
                    }
                }
            },
        )
        // 網格紀錄沒有股利
        val showDividends = showDividends && !gridOnly
        if (!gridOnly) TabRow(selectedTabIndex = if (showDividends) 1 else 0) {
            Tab(selected = !showDividends, onClick = { onShowDividendsChange(false) }, text = { Text("買賣紀錄") })
            Tab(selected = showDividends, onClick = { onShowDividendsChange(true) }, text = { Text("股利紀錄") })
        }
        // 左滑／右滑切換買賣紀錄、股利紀錄（設定可關閉）；裡面的 return@Column 只結束這一塊內容
        Column(
            Modifier.fillMaxSize().swipeToSwitch(swipe && !gridOnly) { d -> onShowDividendsChange(d > 0) },
        ) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("全部") })
            Market.entries.forEach { m ->
                FilterChip(selected = filter == m, onClick = { filter = m }, label = { Text(m.label) })
            }
        }
        if (showDividends) {
            val shown = dividends.filter { filter == null || it.market == filter }
            if (shown.isEmpty()) {
                EmptyHint("沒有股利紀錄\n按右下角的 + 新增")
                return@Column
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                shown.sortedByDescending { it.date }.groupBy { it.date }.forEach { (date, list) ->
                    val open = date in openedDividends
                    item(key = "dh$date") {
                        DateHeader(date, list.size, open) {
                            openedDividends = if (open) openedDividends - date else openedDividends + date
                        }
                    }
                    if (open) items(list, key = { "d${it.id}" }) { DividendRow(it, onClick = { onDividendClick(it) }) }
                }
            }
        } else {
            val shown = trades.filter { filter == null || it.market == filter }
            if (byStock) {
                // 依股票群組：只列還持有的網格股票；裡面是尚未賣掉的買進紀錄，買進價由低到高
                val dividendsAll = dividends
                val groups = shown.groupBy { it.market to it.symbol }.mapNotNull { (key, list) ->
                    val open = com.rboneone.stockrecord.domain.Portfolio
                        .openLots(allTrades, dividendsAll, sellLots, key.first, key.second, grid = true)
                        .map { it.buyId }.toSet()
                    val buys = list.filter { it.type == TradeType.BUY && it.id in open }.sortedWith(compareBy({ it.price }, { it.date }, { it.id }))
                    if (buys.isEmpty()) null else key to buys
                }.sortedBy { it.first.second }
                if (groups.isEmpty()) {
                    EmptyHint("沒有持有中的網格股票")
                    return@Column
                }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    groups.forEach { (key, buys) ->
                        val id = "${key.first.name}:${key.second}"
                        val open = id in openedStocks
                        val title = buys.first().let { "${it.symbol} ${it.name.takeIf { n -> n != it.symbol } ?: ""}".trim() }
                        item(key = "sh$id") {
                            TextHeader(title, buys.size, open) {
                                openedStocks = if (open) openedStocks - id else openedStocks + id
                            }
                        }
                        if (open) items(buys, key = { it.id }) { TradeRow(it, it.id in unspecified, onClick = { onTradeClick(it) }) }
                    }
                }
                return@Column
            }
            if (shown.isEmpty()) {
                EmptyHint("沒有交易紀錄")
                return@Column
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                shown.sortedByDescending { it.date }.groupBy { it.date }.forEach { (date, list) ->
                    val open = date in openedTrades
                    item(key = "th$date") {
                        DateHeader(date, list.size, open) {
                            openedTrades = if (open) openedTrades - date else openedTrades + date
                        }
                    }
                    if (open) items(list, key = { it.id }) { TradeRow(it, it.id in unspecified, onClick = { onTradeClick(it) }) }
                }
            }
        }
        }
    }
}

/** 日期分組列：點一下展開／收合，右側顯示當天筆數 */
@Composable
private fun DateHeader(date: Long, count: Int, expanded: Boolean, onToggle: () -> Unit) =
    TextHeader(formatDate(date), count, expanded, onToggle)

/** 分組列（日期或股票）：點一下展開／收合，右側顯示筆數 */
@Composable
private fun TextHeader(title: String, count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
            .clickable(onClickLabel = if (expanded) "收合" else "展開", onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
        )
        Text(
            title,
            Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Text("$count 筆", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DividendRow(d: Dividend, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("股利", color = ProfitRed, fontWeight = FontWeight.Bold)
                Text(
                    "  ${d.symbol} ${d.name.takeIf { it != d.symbol } ?: ""}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(d.market.label, style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.padding(top = 4.dp)) {
                Text(formatDate(d.date), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (d.cashAmount > 0) {
                    Text("入帳 ${formatMoney(d.market, d.netCash)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            val extra = buildList {
                if (d.cashAmount > 0) add("現金股利 ${formatMoney(d.market, d.cashAmount)}")
                if (d.tax > 0) add("扣稅 ${formatMoney(d.market, d.tax)}")
                if (d.fee > 0) add("匯費 ${formatMoney(d.market, d.fee)}")
                if (d.stockShares > 0) add("配股 ${formatShares(d.stockShares)} 股")
            }.joinToString("　")
            Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (d.note.isNotBlank()) {
                Text(d.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TradeRow(t: Trade, unspecifiedLot: Boolean, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t.type.label,
                    color = if (t.type == TradeType.BUY) ProfitRed else LossGreen,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "  ${t.symbol} ${t.name.takeIf { it != t.symbol } ?: ""}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (t.grid) {
                    Text(
                        "網格", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(end = 6.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp),
                    )
                }
                if (unspecifiedLot) {
                    // 舊版本留下的賣出：還沒指定賣的是哪一批買進，點進去可以選
                    Text(
                        "未指定批次", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(end = 6.dp)
                            .background(MaterialTheme.colorScheme.tertiaryContainer, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp),
                    )
                }
                Text(t.market.label, style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.padding(top = 4.dp)) {
                Text(
                    "${formatDate(t.date)}　${formatShares(t.shares)} 股 × ${formatPrice(t.price)}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(formatMoney(t.market, t.amount), style = MaterialTheme.typography.bodyMedium)
            }
            val extra = buildString {
                append("手續費 ${formatMoney(t.market, t.fee)}")
                if (t.tax > 0) append("　交易稅 ${formatMoney(t.market, t.tax)}")
            }
            Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.note.isNotBlank()) {
                Text(t.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
