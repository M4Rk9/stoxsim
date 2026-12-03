package com.stoxsim.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stoxsim.app.data.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DerivativesScreen(d: DerivativesState, working: Boolean,
    market: (String, String, Int) -> Unit, ticket: (DerivativeLeg?) -> Unit,
    basket: (List<DerivativeLeg>) -> Unit, review: (Boolean) -> Unit, acknowledge: (Boolean) -> Unit,
    submit: (Boolean) -> Unit, discard: () -> Unit, error: String? = null, model: com.stoxsim.app.AppViewModel? = null, owner: String = "") {
    var section by rememberSaveable { mutableStateOf("chain") }
    var chartContract by remember { mutableStateOf<JSONObject?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("options") }
    var confirmDiscard by remember { mutableStateOf(false) }
    var expiryMenu by remember { mutableStateOf(false) }
    val editable = !working && d.uncertain == null
    val portfolio = d.portfolio
    Muted("NSE · Virtual trading")
    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (d.enabled != true) {
        Panel { Text(if (d.enabled == false) "F&O practice is unavailable on this server." else "Loading F&O availability…") }
        return
    }
    d.error?.let { Message(it) }
    Panel {
        ValueRow("Available funds", money(portfolio?.decimal("cash"), "INR"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Muted("Realized P&L"); Text(money(portfolio?.decimal("realizedPnl"), "INR"), style = MaterialTheme.typography.titleMedium) }
            Column(horizontalAlignment = Alignment.End) { Muted("Margin used"); Text(money(portfolio?.decimal("reservedMargin"), "INR"), style = MaterialTheme.typography.titleMedium) }
        }
    }
    ChoiceRow(listOf("chain" to "Option chain", "positions" to "Positions", "orders" to "Orders", "pnl" to "P&L", "strategy" to "Strategies"), section) { section = it }
    if (section == "chain") {
        ChoiceRow(listOf("NSE_INDEX|Nifty 50" to "Nifty 50", "NSE_INDEX|Nifty Bank" to "Nifty Bank"), d.underlying, editable) { market(it, "", 0) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton({ expiryMenu = true }, enabled = editable && d.expiries.isNotEmpty()) { Text("${expiryLabel(d.expiry)} ▾") }
                DropdownMenu(expanded = expiryMenu, onDismissRequest = { expiryMenu = false }) {
                    d.expiries.forEach { date -> DropdownMenuItem(text = { Text(expiryLabel(date)) }, onClick = { expiryMenu = false; market(d.underlying, date, 0) }) }
                }
            }
            TextButton({ market(d.underlying, d.expiry, d.offset) }, enabled = !working) { Text("Refresh") }
        }
        if (model != null) DerivativeMarketPanel(model, owner, d.underlying, d.expiry, chartContract?.takeIf { it.text("underlyingKey") == d.underlying && it.text("expiry") == d.expiry })
        ChoiceRow(listOf("options" to "Options", "futures" to "Futures"), kind) { kind = it }
        OutlinedTextField(query, { query = it }, label = { Text("Search loaded strikes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val matches = d.chain.filter { quote ->
            val c = quote.getJSONObject("contract")
            (query.isBlank() || c.text("symbol").contains(query, true) || c.text("strike").contains(query))
        }
        val options = matches.filter { it.getJSONObject("contract").text("kind") in listOf("CE", "PE") }
        if (kind == "options") {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("Call price", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text("Strike", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                        Text("Put price", Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                    }
                    options.groupBy { it.getJSONObject("contract").decimal("strike") }.toSortedMap(compareBy { it }).forEach { (strike, quotes) ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ChainPrice(quotes.find { it.getJSONObject("contract").text("kind") == "CE" }, editable, Modifier.weight(1f), ticket) { chartContract = it }
                            Text(number(strike), Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 24.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                            ChainPrice(quotes.find { it.getJSONObject("contract").text("kind") == "PE" }, editable, Modifier.weight(1f), ticket) { chartContract = it }
                        }
                    }
                    if (options.isEmpty()) Text(if (working) "Loading option chain…" else "No options for this selection.", Modifier.padding(20.dp))
                }
            }
        } else {
            val futures = matches.filter { it.getJSONObject("contract").text("kind") == "FUT" }
            if (futures.isEmpty()) Text("No futures for this selection.")
            futures.forEach { quote ->
                val c = quote.getJSONObject("contract")
                Panel {
                    ContractDetails(c, false)
                    ValueRow("Price", money(quote.decimal("last"), "INR"))
                    TextButton({ chartContract = c }) { Text("Chart") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ticket(DerivativeLeg(c, "OPEN_LONG", 1)) }, enabled = editable && quote.optBoolean("fresh")) { Text("Buy") }
                        OutlinedButton({ ticket(DerivativeLeg(c, "OPEN_SHORT", 1)) }, enabled = editable && quote.optBoolean("fresh")) { Text("Sell") }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ market(d.underlying, d.expiry, (d.offset - 25).coerceAtLeast(0)) }, enabled = editable && d.offset > 0) { Text("Previous strikes") }
            TextButton({ market(d.underlying, d.expiry, d.offset + 25) }, enabled = editable && d.chain.filter { it.getJSONObject("contract").decimal("strike") != null }.map { it.getJSONObject("contract").decimal("strike") }.distinct().size >= 25 && d.offset < 1000) { Text("More strikes") }
        }
        Muted("Upstox · Premium per unit · Stale quotes cannot be traded")
    }
    if (section == "positions") {
        Panel(title = "Positions") {
            ValueRow("Portfolio equity", money(portfolio?.decimal("totalEquity"), "INR"))
            if (portfolio == null) Text("Positions could not be loaded. Refresh to try again.")
            else if (portfolio.objects("positions").isEmpty()) Text("Your open F&O positions will appear here.")
            portfolio?.objects("positions")?.forEach { position ->
                val quote = position.getJSONObject("market")
                val c = quote.getJSONObject("contract")
                HorizontalDivider()
                ContractDetails(c, false)
                Muted("${position.text("direction").lowercase()} · ${position.optInt("lots")} lots")
                ValueRow("Average", money(position.decimal("averageEntry"), "INR"))
                ValueRow("Market price", money(quote.decimal("last"), "INR"))
                ValueRow("Unrealized P&L", money(position.decimal("unrealizedPnl"), "INR"))
                if (position.optBoolean("awaitingSettlement")) Muted("Awaiting expiry settlement")
                else OutlinedButton({ ticket(DerivativeLeg(c, "CLOSE", position.optInt("lots").coerceAtMost(100))) }, enabled = editable && quote.optBoolean("fresh")) { Text("Exit position") }
            }
        }
    }
    if (section == "orders" && model != null) DerivativePendingPanel(model, owner)
    if (section == "orders" && model == null) {
        Panel(title = "Executed orders") {
            if (portfolio == null) Text("Orders could not be loaded. Refresh to try again.")
            else if (portfolio.objects("fills").isEmpty()) Text("Your executed virtual orders will appear here.")
            portfolio?.objects("fills")?.forEach { fill ->
                HorizontalDivider()
                Text(fill.text("symbol"), style = MaterialTheme.typography.titleSmall)
                Muted("${actionLabel(fill.text("action"))} · ${fill.optInt("lots")} lots · ${time(fill.text("filledAt"))}")
                ValueRow("Fill price", money(fill.decimal("price"), "INR"))
                ValueRow("Realized P&L", money(fill.decimal("realizedPnl"), "INR"))
            }
        }
    }
    if (section in listOf("orders", "pnl") && model != null) DerivativeReportPanel(model, owner)
    if (section == "pnl" && model == null) DerivativePnl(portfolio)
    if (section == "strategy") {
        Panel(title = "Strategy basket") {
            if (d.basket.isEmpty()) Text("Select a contract in the option chain and add it to a strategy. Combine 2–4 legs with the same index and expiry.")
            d.basket.forEachIndexed { i, leg ->
                TextButton({ ticket(null) }, enabled = editable) { Text("Close ticket") }
                ContractDetails(leg.contract, false)
                Text(actionLabel(leg.action))
                LotInput("Leg ${i + 1} lots", leg.lots, editable) { lots -> basket(d.basket.mapIndexed { j, l -> if (i == j) l.copy(lots = lots) else l }) }
                TextButton({ basket(d.basket.filterIndexed { j, _ -> i != j }) }, enabled = editable) { Text("Remove leg ${i + 1}") }
            }
            Button({ review(true) }, enabled = editable && d.basket.size in 2..4 && d.basket.all { it.valid }) { Text("Review basket risk") }
        }
        if (d.basketReview) d.review?.let { DerivativeRiskReview(it, d.signature(true), true, !editable, acknowledge) { submit(false) } }
    }
    d.uncertain?.let {
        Panel(title = "Confirm your submission") {
            Text("The result is unconfirmed. Check executed orders before retrying. A retry uses the same request to prevent duplicate fills.")
            Button({ submit(true) }, enabled = !working) { Text("Retry unchanged submission") }
            TextButton({ section = "orders" }) { Text("Check orders") }
            TextButton({ confirmDiscard = true }, enabled = !working) { Text("Discard pending draft") }
        }
    }
    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false }, title = { Text("Discard retry information?") },
        text = { Text("Check executed orders first. A new order could add another position.") },
        confirmButton = { TextButton({ confirmDiscard = false; discard() }) { Text("Discard draft") } },
        dismissButton = { TextButton({ confirmDiscard = false }) { Text("Keep draft") } })
    d.ticket?.takeIf { d.uncertain == null }?.let { leg ->
        ModalBottomSheet(onDismissRequest = { if (editable) ticket(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton({ ticket(null) }, enabled = editable) { Text("Close ticket") }
                ContractDetails(leg.contract, false)
                Text(actionLabel(leg.action), style = MaterialTheme.typography.titleLarge)
                val quote = d.chain.find { it.getJSONObject("contract").text("id") == leg.contract.text("id") }
                    ?: portfolio?.objects("positions")?.map { it.getJSONObject("market") }?.find { it.getJSONObject("contract").text("id") == leg.contract.text("id") }
                ValueRow("Market price", money(quote?.decimal("last"), "INR"))
                ValueRow("Bid / ask", "${money(quote?.decimal("bid"), "INR")} / ${money(quote?.decimal("ask"), "INR")}")
                Muted("Quote ${time(quote?.text("lastTradeAt").orEmpty())}")
                ValueRow("Available funds", money(portfolio?.decimal("cash"), "INR"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ ticket(leg.copy(lots = leg.lots - 1)) }, enabled = editable && leg.lots > 1, modifier = Modifier.semantics { contentDescription = "Decrease lots" }) { Text("−") }
                    Column(Modifier.weight(1f)) { LotInput("Lots", leg.lots, editable) { ticket(leg.copy(lots = it)) } }
                    OutlinedButton({ ticket(leg.copy(lots = leg.lots + 1)) }, enabled = editable && leg.lots < 100, modifier = Modifier.semantics { contentDescription = "Increase lots" }) { Text("+") }
                }
                Muted("${leg.lots.toLong() * leg.contract.optInt("lotSize")} units · Market order")
                Button({ review(false) }, enabled = editable && leg.valid, modifier = Modifier.fillMaxWidth()) { Text("Review order") }
                if (leg.action != "CLOSE") TextButton({ basket(d.basket + leg); ticket(null); section = "strategy" }, enabled = editable && leg.valid && d.basket.size < 4 && d.basket.none { it.contract.text("id") == leg.contract.text("id") } && d.basket.all { it.contract.text("underlyingKey") == leg.contract.text("underlyingKey") && it.contract.text("expiry") == leg.contract.text("expiry") }) { Text("Add to strategy") }
                if (!d.basketReview) d.review?.let { DerivativeRiskReview(it, d.signature(false), false, !editable, acknowledge) { submit(false) } }
                if (model != null) DerivativePendingTicket(model, owner, leg, !editable)
                Message(error ?: d.error)

            }
        }
    }
}

private fun expiryLabel(value: String): String = runCatching {
    LocalDate.parse(value).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
}.getOrDefault("Select expiry")

@Composable private fun ChainPrice(quote: JSONObject?, enabled: Boolean, modifier: Modifier, ticket: (DerivativeLeg?) -> Unit, chart: (JSONObject) -> Unit) {
    if (quote == null) { Text("—", modifier.padding(16.dp), textAlign = TextAlign.Center); return }
    val contract = quote.getJSONObject("contract")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    TextButton({ ticket(DerivativeLeg(contract, "OPEN_LONG", 1)) }, enabled = enabled && quote.optBoolean("fresh"),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { contentDescription = "Buy ${contract.text("symbol")}" }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(money(quote.decimal("last"), "INR"), style = MaterialTheme.typography.titleSmall)
            if (!quote.optBoolean("fresh")) Text("Stale", style = MaterialTheme.typography.labelSmall)
        }
    }
    TextButton({ chart(contract) }) { Text("Chart", style = MaterialTheme.typography.labelSmall) }
    }
}

private fun actionLabel(action: String) = when (action) { "OPEN_LONG" -> "Open long"; "OPEN_SHORT" -> "Open short"; "CLOSE" -> "Close position"; "EXPIRY" -> "Expiry settlement"; else -> "Virtual fill" }
@Composable private fun ContractDetails(c: JSONObject, exact: Boolean) {
    Text(c.text("symbol"), style = MaterialTheme.typography.titleSmall)
    val kind = when (c.text("kind")) { "CE" -> "Call option"; "PE" -> "Put option"; "FUT" -> "Future"; else -> "Contract" }
    Text("${c.text("underlyingKey").substringAfter("|").ifBlank { "Index unavailable" }} · NSE · $kind")
    Text("Expiry ${c.text("expiry")} · Lot ${c.optInt("lotSize")}")
    if (c.decimal("strike") != null) Text("Strike ${number(c.decimal("strike"))}")

}
@Composable private fun LotInput(label: String, lots: Int, enabled: Boolean, change: (Int) -> Unit) {
    OutlinedTextField(if (lots == 0) "" else lots.toString(), { change(it.toIntOrNull() ?: 0) }, enabled = enabled,
        label = { Text(label) }, supportingText = { Text("1–100 whole lots") }, isError = lots !in 1..100,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
}
@Composable internal fun DerivativeRiskReview(r: DerivativeReview, signature: String, basket: Boolean, working: Boolean,
    acknowledge: (Boolean) -> Unit, submit: () -> Unit) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(r) { while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) } }
    val valid = r.valid(signature, now)
    val v = r.result
    Panel(title = if (basket) "Combined expiry outcome" else "Review virtual order") {
        val legs = if (basket) v.objects("legs") else listOf(v)
        legs.forEach { leg ->
            ContractDetails(leg.getJSONObject("contract"), true)
            Text("${actionLabel(leg.text("action"))} · ${leg.optInt("lots")} lots · ${leg.optLong("quantity")} units")
            ValueRow("Estimated price / premium", money(leg.decimal("price"), "INR"))
            Text("Quote ${time(leg.text("quoteAt"))}")
        }
        ValueRow("Required virtual funds", money(v.decimal("requiredFunds"), "INR"))
        ValueRow("Cash after fill", money(v.decimal("cashAfter"), "INR"))
        val payoff = if (basket) v.getJSONObject("payoff") else v
        ValueRow("Maximum expiry loss", if (payoff.optBoolean("unlimitedLoss")) "Unbounded" else money(payoff.decimal("maximumLoss"), "INR"))
        if (basket) {
            ValueRow("Maximum expiry profit", if (payoff.optBoolean("unlimitedProfit")) "Unbounded" else money(payoff.decimal("maximumProfit"), "INR"))
            val roots = payoff.optJSONArray("breakevens")
            Text("Approximate breakeven index levels: " + (if (roots == null || roots.length() == 0) "None" else (0 until roots.length()).joinToString { roots.get(it).toString() }))
            payoff.objects("zeroRanges").forEach { Text("Zero P&L from ${it.text("from")} to ${it.text("to").ifBlank { "infinity" }}") }
            ExpiryPayoff(payoff.objects("points"))
        } else {
            ValueRow("Expiry breakeven", number(v.decimal("breakeven")))
            ValueRow("Cash change", money(v.decimal("cashChange"), "INR"))
            if (v.text("action") == "CLOSE") ValueRow("Realized P&L on close", money(v.decimal("realizedPnl"), "INR"))
        }
        Text("Calculated expiry outcomes, not forecasts. New opening legs only, held to the same expiry with a nonnegative index. Closing orders do not have opening-leg payoff bounds.")
        Text("Simulated fees ₹0; taxes and additional slippage excluded. Futures reserve 20% margin per leg, with no hedge discount, daily cash mark-to-market or forced liquidation. Loss can exceed margin. Options are buy-only.")
        Text("Quotes can change after review. Execution rechecks data, session, positions and funds. Baskets commit all legs or none; quotes may have different observation times. Positions merge by contract and close individually.")
        Text("Expiry uses verified index-close data; missing data delays per-position cash settlement. No physical delivery or early exercise. This is simulated practice, not real trading.")
        Row { Checkbox(r.accepted, acknowledge, enabled = !working && valid, modifier = Modifier.semantics { contentDescription = "I understand the risk and simulation assumptions" }); Text("I understand the risk and simulation assumptions.", Modifier.weight(1f)) }
        if (!valid) Text("Review expired or changed. Request a fresh risk review.")
        Button(submit, enabled = !working && valid && r.accepted) { Text(if (basket) "Place virtual basket" else "Place virtual order") }
    }
}
@Composable private fun ExpiryPayoff(points: List<JSONObject>) {
    val values = points.mapNotNull { p -> val x = p.decimal("underlying")?.toFloat(); val y = p.decimal("pnl")?.toFloat(); if (x == null || y == null) null else x to y }
    val color = MaterialTheme.colorScheme.primary
    val zeroColor = MaterialTheme.colorScheme.outline
    if (values.size >= 2) {
        val maxX = values.maxOf { it.first }.coerceAtLeast(1f)
        val minY = minOf(0f, values.minOf { it.second }); val maxY = maxOf(1f, values.maxOf { it.second })
        Text("Expiry P&L (INR) versus underlying index")
        Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = "Calculated expiry payoff. Exact index and profit or loss values follow." }) {
            fun xy(p: Pair<Float, Float>) = Offset(p.first / maxX * size.width, size.height - (p.second - minY) / (maxY - minY) * size.height)
            drawLine(zeroColor, xy(0f to 0f), xy(maxX to 0f))
            val path = Path(); values.forEachIndexed { i, p -> val q = xy(p); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }; drawPath(path, color, style = Stroke(3.dp.toPx()))
        }
        Text("Chart index range: 0–$maxX. Bounds also account for outcomes beyond this range.")
    }
    Text("Payoff values · Calculated scenarios")
    points.forEach { ValueRow("Index ${number(it.decimal("underlying"))}", money(it.decimal("pnl"), "INR")) }
}

@Composable private fun DerivativePnl(portfolio: JSONObject?) {
    var monthText by rememberSaveable { mutableStateOf(java.time.YearMonth.now(java.time.ZoneId.of("Asia/Kolkata")).toString()) }
    var selectedDay by rememberSaveable { mutableStateOf("") }
    val month = java.time.YearMonth.parse(monthText)
    val fills = portfolio?.objects("fills").orEmpty()
    val dated = fills.mapNotNull { fill ->
        val day = runCatching { java.time.Instant.parse(fill.text("filledAt")).atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate() }.getOrNull()
        day?.let { it to fill }
    }.groupBy({ it.first }, { it.second })
    val monthFills = dated.filterKeys { java.time.YearMonth.from(it) == month }.values.flatten()
    Panel(title = "Realized P&L") {
        ValueRow("All time", money(portfolio?.decimal("realizedPnl"), "INR"))
        Muted("Calendar uses the recent executed orders returned by your account. Simulated charges ₹0.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton({ monthText = month.minusMonths(1).toString(); selectedDay = "" }) { Text("Previous") }
            Text(month.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)), style = MaterialTheme.typography.titleSmall)
            TextButton({ monthText = month.plusMonths(1).toString(); selectedDay = "" }) { Text("Next") }
        }
        ValueRow("Loaded month P&L", money(if (portfolio == null) null else monthFills.fold(java.math.BigDecimal.ZERO) { sum, fill -> sum + (fill.decimal("realizedPnl") ?: java.math.BigDecimal.ZERO) }, "INR"))
        Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
        val leading = month.atDay(1).dayOfWeek.value - 1
        (0 until (leading + month.lengthOfMonth() + 6) / 7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0..6).forEach { weekday ->
                    val day = week * 7 + weekday - leading + 1
                    if (day !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val date = month.atDay(day)
                        val daily = dated[date].orEmpty()
                        val pnl = daily.fold(java.math.BigDecimal.ZERO) { sum, fill -> sum + (fill.decimal("realizedPnl") ?: java.math.BigDecimal.ZERO) }
                        TextButton({ selectedDay = date.toString() }, enabled = daily.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.textButtonColors(containerColor = when { pnl.signum() > 0 -> MaterialTheme.colorScheme.primaryContainer; pnl.signum() < 0 -> MaterialTheme.colorScheme.errorContainer; else -> MaterialTheme.colorScheme.surface },
                                contentColor = if (pnl.signum() < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)) { Text(day.toString()) }
                    }
                }
            }
        }
        if (selectedDay.isNotEmpty()) {
            Text(expiryLabel(selectedDay), style = MaterialTheme.typography.titleMedium)
            dated[LocalDate.parse(selectedDay)].orEmpty().forEach { fill -> ValueRow(fill.text("symbol"), money(fill.decimal("realizedPnl"), "INR")) }
        }
        if (portfolio == null) Text("P&L unavailable. Refresh to try again.")
        else if (monthFills.isEmpty()) Text("No loaded orders for this month.")
    }
}
