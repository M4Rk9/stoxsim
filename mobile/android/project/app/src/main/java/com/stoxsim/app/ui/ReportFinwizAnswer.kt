package com.stoxsim.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal typealias FinwizReportSender = suspend (owner: String, receipt: String, answer: String, reason: String) -> Unit

@Composable
internal fun ReportFinwizAnswer(owner: String?, receipt: String, answer: String, send: FinwizReportSender?) {
    if (owner == null || receipt.isBlank() || send == null) return
    var open by remember(owner, receipt) { mutableStateOf(false) }
    var sent by remember(owner, receipt) { mutableStateOf(false) }
    var busy by remember(owner, receipt) { mutableStateOf(false) }
    var reason by remember(owner, receipt) { mutableStateOf("HARMFUL") }
    var error by remember(owner, receipt) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    if (sent) {
        Muted("Answer reported. Thank you.")
    } else {
        TextButton({ open = true }) { Text("Report answer") }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { if (!busy) open = false },
            title = { Text("Report this Finwiz answer") },
            text = {
                Column {
                    Text("This sends the answer and your selected reason for review.")
                    ReportReason("Harmful or offensive", reason == "HARMFUL", !busy) { reason = "HARMFUL" }
                    ReportReason("Misleading information", reason == "MISLEADING", !busy) { reason = "MISLEADING" }
                    ReportReason("Other", reason == "OTHER", !busy) { reason = "OTHER" }
                    error?.let { Text(it) }
                }
            },
            confirmButton = {
                TextButton({
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            send(owner, receipt, answer, reason)
                            sent = true
                            open = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Could not send the report. Try again."
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy) {
                    Text(if (busy) "Sending…" else "Send report")
                }
            },
            dismissButton = {
                TextButton({ open = false; error = null }, enabled = !busy) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ReportReason(label: String, selected: Boolean, enabled: Boolean, select: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = select, enabled = enabled)
        TextButton(select, enabled = enabled) { Text(label) }
    }
}
