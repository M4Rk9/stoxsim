package com.stoxsim.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.stoxsim.app.AppViewModel
import com.stoxsim.app.data.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun DerivativeMarketPanel(
    model: AppViewModel,
    owner: String,
    underlying: String,
    expiry: String,
    contract: JSONObject?,
) {
    var interval by rememberSaveable { mutableStateOf("5m") }
    var index by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var analytics by remember(owner, underlying, expiry) { mutableStateOf<JSONObject?>(null) }
    var bars by
        remember(owner, contract?.text("id"), interval, index) {
            mutableStateOf<List<JSONObject>>(emptyList())
        }
    var error by remember { mutableStateOf<String?>(null) }
    var chartError by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(owner, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(15000)
                revision++
                try {
                    model.derivativeRefreshQuotes(owner)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    /* Keep the previous timestamped quote until a successful refresh. */
                }
            }
        }
    }
    LaunchedEffect(owner, underlying, expiry, revision) {
        if (expiry.isBlank()) return@LaunchedEffect
        error = null
        try {
            analytics =
                model.derivativeRead(
                    owner,
                    "analytics",
                    mapOf("underlying" to underlying, "expiry" to expiry),
                )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            analytics = null
            error = e.message ?: "Market analytics unavailable"
        }
    }
    LaunchedEffect(owner, contract?.text("id"), interval, index, revision) {
        if (contract == null) return@LaunchedEffect
        chartError = null
        try {
            bars =
                model
                    .derivativeRead(
                        owner,
                        "candles",
                        mapOf(
                            "contractId" to contract.text("id"),
                            "underlying" to index.toString(),
                            "interval" to interval,
                        ),
                    )
                    .objects("candles")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            bars = emptyList()
            chartError = e.message ?: "Chart unavailable"
        }
    }
    Panel {
        ValueRow("Index spot", number(analytics?.decimal("spot")))
        analytics?.let { Muted("Upstox · Retrieved ${time(it.text("retrievedAt"))}") }
        error?.let { Muted(it) }
        TextButton({ revision++ }) { Text("Refresh market data") }
        if (contract != null) {
            Text(contract.text("symbol"), style = MaterialTheme.typography.titleSmall)
            ChoiceRow(
                listOf("contract" to "Contract", "index" to "Index"),
                if (index) "index" else "contract",
            ) {
                index = it == "index"
            }
            ChoiceRow(listOf("1m", "5m", "15m", "1h", "1d").map { it to it }, interval) {
                interval = it
            }
            DerivativeCandles(bars)
            chartError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val metrics =
                analytics?.optJSONObject("contracts")?.optJSONObject(contract.text("providerKey"))
            if (metrics != null) {
                listOf(
                        "openInterest" to "Open interest",
                        "delta" to "Delta",
                        "gamma" to "Gamma",
                        "theta" to "Theta",
                        "vega" to "Vega",
                        "iv" to "IV",
                    )
                    .forEach { (key, label) -> ValueRow(label, number(metrics.decimal(key))) }
            }
        }
    }
}

@Composable
private fun DerivativeCandles(bars: List<JSONObject>) {
    val visible = bars.takeLast(120)
    var selected by remember(visible) { mutableIntStateOf((visible.size - 1).coerceAtLeast(0)) }
    if (visible.isEmpty()) {
        Muted("No candles available for this interval.")
        return
    }
    val up = MaterialTheme.colorScheme.primary
    val down = MaterialTheme.colorScheme.error
    val low = visible.minOf { it.getDouble("low") }.toFloat()
    val high = visible.maxOf { it.getDouble("high") }.toFloat()
    val range = (high - low).coerceAtLeast(0.01f)
    Canvas(
        Modifier.fillMaxWidth().height(210.dp).semantics {
            contentDescription = "Candlestick chart. Use the slider to inspect individual candles."
        }
    ) {
        val width = size.width / visible.size
        fun y(value: Double) =
            size.height -
                8.dp.toPx() -
                ((value.toFloat() - low) / range) * (size.height - 16.dp.toPx())
        visible.forEachIndexed { i, bar ->
            val open = bar.getDouble("open")
            val close = bar.getDouble("close")
            val color = if (close >= open) up else down
            val x = width * (i + 0.5f)
            drawLine(
                color,
                Offset(x, y(bar.getDouble("high"))),
                Offset(x, y(bar.getDouble("low"))),
                1.dp.toPx(),
            )
            drawRect(
                color,
                Offset(x - width * .3f, minOf(y(open), y(close))),
                Size(width * .6f, kotlin.math.abs(y(close) - y(open)).coerceAtLeast(1.dp.toPx())),
            )
        }
    }
    if (visible.size > 1)
        Slider(
            selected.toFloat(),
            { selected = it.toInt() },
            valueRange = 0f..visible.lastIndex.toFloat(),
            modifier = Modifier.semantics { contentDescription = "Inspect candle" },
        )
    val candle = visible[selected.coerceIn(visible.indices)]
    Muted(time(candle.text("timestamp")))
    Text(
        "O ${number(candle.decimal("open"))} · H ${number(candle.decimal("high"))} · L ${number(candle.decimal("low"))} · C ${number(candle.decimal("close"))}",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun DerivativePendingTicket(
    model: AppViewModel,
    owner: String,
    leg: DerivativeLeg,
    disabled: Boolean,
) {
    var kind by rememberSaveable { mutableStateOf("LIMIT") }
    var price by rememberSaveable { mutableStateOf("") }
    val signature = "${leg.signature}:$kind:$price"
    var accepted by remember(signature) { mutableStateOf(false) }
    var key by rememberSaveable(signature) { mutableStateOf(UUID.randomUUID().toString()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    HorizontalDivider()
    Text("Pending order", style = MaterialTheme.typography.titleMedium)
    ChoiceRow(
        listOf("LIMIT" to "Limit", "STOP" to "Stop") +
            if (leg.action == "CLOSE") listOf("TARGET" to "Target") else emptyList(),
        kind,
        !disabled && !busy,
    ) {
        kind = it
    }
    OutlinedTextField(
        price,
        { price = it },
        label = { Text("Trigger / limit price") },
        enabled = !disabled && !busy,
        modifier = Modifier.fillMaxWidth(),
    )
    Muted(
        "${leg.lots} lots · Funds checked at execution. Valid until expiry or cancellation. Stops fill at the available market price after triggering. Orders are monitored using periodic fresh quotes during regular sessions."
    )
    if (leg.action == "CLOSE")
        Muted(
            "A position change cancels its pending closing orders, including the companion stop or target."
        )
    Row {
        Checkbox(accepted, { accepted = it }, enabled = !disabled && !busy)
        Text("I reviewed these execution conditions.", Modifier.weight(1f))
    }
    Button(
        {
            busy = true
            message = null
            scope.launch {
                try {
                    model.derivativeWrite(
                        owner,
                        "pending",
                        "POST",
                        leg.payload()
                            .put("kind", kind)
                            .put("threshold", price.toBigDecimal())
                            .put("requestKey", key),
                    )
                    message = "Order accepted. Open Orders to track it."
                    accepted = false
                    key = UUID.randomUUID().toString()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = e.message ?: "Unconfirmed. Retry unchanged to avoid a duplicate."
                } finally {
                    busy = false
                }
            }
        },
        enabled =
            !disabled &&
                !busy &&
                accepted &&
                leg.valid &&
                (price.toBigDecimalOrNull()?.signum() ?: 0) > 0,
    ) {
        Text("Place pending order")
    }
    message?.let { Text(it) }
}

@Composable
internal fun DerivativePendingPanel(model: AppViewModel, owner: String) {
    var rows by remember(owner) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var lots by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, revision) {
        try {
            rows = model.derivativePending(owner)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
    }
    fun change(row: JSONObject, cancel: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                model.derivativeWrite(
                    owner,
                    "pending/${row.text("id")}" +
                        if (cancel) "?version=${row.optInt("version")}" else "",
                    if (cancel) "DELETE" else "PATCH",
                    if (cancel) JSONObject()
                    else
                        JSONObject()
                            .put("version", row.optInt("version"))
                            .put("lots", lots.toInt())
                            .put("threshold", price.toBigDecimal()),
                )
                edit = null
                revision++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    Panel(title = "Pending orders and recent updates") {
        TextButton({ revision++ }, enabled = !busy) { Text("Refresh orders") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (rows.isEmpty()) Muted("No pending orders.")
        rows.forEach { row ->
            HorizontalDivider()
            Text(row.text("symbol"), style = MaterialTheme.typography.titleSmall)
            Muted(
                "${row.text("action")} · ${row.text("kind")} · ${row.optInt("lots")} lots · ${row.text("status")}"
            )
            ValueRow("Trigger / limit", money(row.decimal("threshold"), "INR"))
            if (row.text("status") == "PENDING")
                Row {
                    TextButton(
                        {
                            edit = row
                            lots = row.optInt("lots").toString()
                            price = row.text("threshold")
                        },
                        enabled = !busy,
                    ) {
                        Text("Modify")
                    }
                    TextButton({ change(row, true) }, enabled = !busy) { Text("Cancel order") }
                }
        }
    }
    edit?.let { row ->
        AlertDialog(
            onDismissRequest = { if (!busy) edit = null },
            title = { Text("Modify pending order") },
            text = {
                Column {
                    OutlinedTextField(lots, { lots = it }, label = { Text("Lots") })
                    OutlinedTextField(
                        price,
                        { price = it },
                        label = { Text("Trigger / limit price") },
                    )
                    error?.let { Text(it) }
                }
            },
            confirmButton = {
                TextButton(
                    { change(row, false) },
                    enabled =
                        !busy &&
                            (lots.toIntOrNull() ?: 0) in 1..100 &&
                            (price.toBigDecimalOrNull()?.signum() ?: 0) > 0,
                ) {
                    Text("Save changes")
                }
            },
            dismissButton = {
                TextButton({ edit = null }, enabled = !busy) { Text("Discard edit") }
            },
        )
    }
}

@Composable
internal fun DerivativeReportPanel(model: AppViewModel, owner: String) {
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    var from by rememberSaveable { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var to by rememberSaveable { mutableStateOf(today.toString()) }
    var page by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var report by remember(owner) { mutableStateOf<JSONObject?>(null) }
    var history by remember(owner) { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var csv by remember { mutableStateOf("") }
    val context = LocalContext.current
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri
            ->
            if (uri != null)
                try {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Cannot open file")
                } catch (e: Exception) {
                    error = "Could not save CSV. Try another location."
                }
        }
    LaunchedEffect(owner, revision, page) {
        error = null
        history = null
        report = null
        try {
            val params = mapOf("from" to from, "to" to to)
            report = model.derivativeRead(owner, "pnl", params)
            history = model.derivativeRead(owner, "history", params + ("page" to page.toString()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
    }
    Panel(title = "History and realized P&L") {
        OutlinedTextField(
            from,
            { from = it },
            label = { Text("From · YYYY-MM-DD") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            to,
            { to = it },
            label = { Text("To · YYYY-MM-DD") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button({
            page = 0
            revision++
        }) {
            Text("Load date range")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        report?.let { r ->
            ValueRow("Realized P&L", money(r.decimal("realizedPnl"), "INR"))
            Muted("All fills in selected dates · Asia/Kolkata · Simulated charges ₹0")
            TextButton({
                csv =
                    "Date,Realized P&L INR,Executed fills\r\n" +
                        r.objects("days").joinToString("\r\n") {
                            "${it.text("date")},${it.text("realizedPnl")},${it.optLong("fills")}"
                        }
                save.launch("stoxsim-fno-pnl.csv")
            }) {
                Text("Export daily P&L CSV")
            }
            r.objects("days").forEach { day ->
                TextButton({
                    from = day.text("date")
                    to = from
                    page = 0
                    revision++
                }) {
                    Text(
                        "${day.text("date")} · ${money(day.decimal("realizedPnl"), "INR")} · ${day.optLong("fills")} fills"
                    )
                }
            }
        }
        history?.objects("items")?.forEach { fill ->
            HorizontalDivider()
            Text(fill.text("symbol"), style = MaterialTheme.typography.titleSmall)
            Muted(
                "${fill.text("action")} · ${fill.optInt("lots")} lots · ${time(fill.text("filledAt"))}"
            )
            ValueRow("Fill price", money(fill.decimal("price"), "INR"))
            ValueRow("Realized P&L", money(fill.decimal("realizedPnl"), "INR"))
        }
        if (history?.optLong("total") == 0L) Text("No fills in this date range.")
        Row {
            TextButton({ page-- }, enabled = page > 0 && history != null) { Text("Previous page") }
            TextButton(
                { page++ },
                enabled = history != null && (page + 1L) * 50 < history!!.optLong("total"),
            ) {
                Text("Next page")
            }
        }
        Muted("Page ${page + 1} · ${history?.optLong("total") ?: 0} fills")
    }
}
