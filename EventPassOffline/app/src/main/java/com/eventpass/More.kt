@file:OptIn(ExperimentalMaterial3Api::class)

package com.eventpass

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MoreScreen(vm: AppVM, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var changePin by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            info = try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: "" }
                val (added, skipped) = vm.importCsv(text)
                "Added $added guest(s). Skipped $skipped (duplicates or invalid rows)."
            } catch (e: Exception) { e.message ?: "Import failed" }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("More")
        Panel(onClick = { go("event") }) { Text("Event settings", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Name, date, venue, prices, logo", color = Muted, fontSize = 12.sp) }
        Panel(onClick = { picker.launch(arrayOf("*/*")) }) {
            Text("Import guests from CSV", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("Columns: Name, Phone, Parent phone, Emergency phone, Address, Email, Category, Passes. Download your Google Sheet as CSV.", color = Muted, fontSize = 12.sp)
        }
        Panel(onClick = { changePin = true }) { Text("Change PIN", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        Panel(onClick = { vm.lock() }) { Text("Lock app", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Red) }
        Panel { Text("EventPass 1.0 (offline)", fontWeight = FontWeight.SemiBold); Text("All data stays on this phone. Tickets are verified on this phone, so scan with the same device. Export a CSV from Stats to back up.", color = Muted, fontSize = 12.sp) }
    }
    info?.let { AlertDialog(onDismissRequest = { info = null }, title = { Text("Import") }, text = { Text(it) }, confirmButton = { TextButton(onClick = { info = null }) { Text("OK") } }) }
    if (changePin) {
        var p by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { changePin = false }, title = { Text("New PIN") },
            text = { Field("4 to 8 digits", p, { p = it.filter { c -> c.isDigit() }.take(8) }, password = true, keyboard = KeyboardType.NumberPassword) },
            confirmButton = { TextButton(enabled = p.length >= 4, onClick = { scope.launch { vm.changePin(p); changePin = false } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { changePin = false }) { Text("Cancel") } }
        )
    }
}

private fun csvCell(s: String): String {
    val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
    return "\"" + safe.replace("\"", "\"\"") + "\""
}

private fun exportCsv(ctx: Context, list: List<Attendee>) {
    val sb = StringBuilder("\uFEFF")
    sb.append("Registration ID,Name,Phone,Parent Phone,Emergency Phone,Address,Email,Age,Category,Passes,Payment,Ticket,Amount Paid,Checked In,Added,Transaction Ref\n")
    val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    list.sortedBy { it.registeredAt }.forEach {
        sb.append(listOf(it.id, it.fullName, it.phone, it.parentPhone, it.emergencyPhone, it.address, it.email, it.age, it.passCategory, it.passQuantity.toString(), it.paymentStatus, it.ticketStatus,
            it.amountPaid.toInt().toString(), it.checkedIn.toString(), if (it.registeredAt > 0) df.format(Date(it.registeredAt)) else "", it.txn)
            .joinToString(",") { c -> csvCell(c) }).append('\n')
    }
    val f = File(ctx.cacheDir, "attendees.csv").also { it.writeText(sb.toString()) }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
    val i = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Export guests (opens in Excel)"))
}

@Composable
fun AnalyticsScreen(vm: AppVM) {
    val ctx = LocalContext.current
    val list by vm.attendees.collectAsStateWithLifecycle()
    val s = remember(list) { computeStats(list) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Title("Analytics", "Real-time event numbers")
        StatGrid(
            listOf(
                Triple("Total registrations", s.total.toString(), Purple), Triple("Paid", s.paid.toString(), Green),
                Triple("Pending", s.pending.toString(), Amber), Triple("Rejected", s.rejected.toString(), Red),
                Triple("Tickets issued", s.issued.toString(), Blue), Triple("Tickets scanned", s.checkedIn.toString(), Green),
                Triple("Valid entries left", s.remaining.toString(), Purple), Triple("Confirmed revenue", money(s.revenue), Blue)
            )
        )
        Panel {
            Text("Pass category breakdown", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            if (s.byCategory.isEmpty()) Text("No data yet.", color = Muted) else BarChart(s.byCategory.entries.sortedByDescending { it.value }.map { it.key to it.value })
        }
        Spacer(Modifier.height(16.dp))
        GradButton("Export guests (CSV / Excel)", { exportCsv(ctx, list) }, enabled = list.isNotEmpty())
    }
}

@Composable
fun EventSettingsScreen(vm: AppVM, onBack: () -> Unit) {
    val cfg by vm.event.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(cfg.name) }
    var desc by remember { mutableStateOf(cfg.description) }
    var date by remember { mutableStateOf(cfg.date) }
    var start by remember { mutableStateOf(cfg.start) }
    var end by remember { mutableStateOf(cfg.end) }
    var venue by remember { mutableStateOf(cfg.venue) }
    var maps by remember { mutableStateOf(cfg.maps) }
    var contact by remember { mutableStateOf(cfg.contact) }
    var prices by remember { mutableStateOf(cfg.prices.entries.joinToString("\n") { "${it.key}=${it.value.toInt()}" }) }
    var max by remember { mutableStateOf(cfg.max.toString()) }
    var deadline by remember { mutableStateOf(cfg.deadline) }
    var terms by remember { mutableStateOf(cfg.terms) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var logoTick by remember { mutableStateOf(0) }
    val logoPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch { try { vm.setLogo(uri); logoTick++; msg = "Logo updated ✓" } catch (e: Exception) { msg = e.message } }
    }
    val hasLogo = remember(logoTick) { Ticket.logo(ctx).exists() }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TopRow("Event settings", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Event name", name, { name = it })
            Field("Description", desc, { desc = it }, singleLine = false)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { logoPick.launch("image/*") }) { Text(if (hasLogo) "Change logo" else "Pick logo") }
                if (hasLogo) TextButton(onClick = { vm.removeLogo(); logoTick++ }) { Text("Remove", color = Red) }
            }
            Field("Date (YYYY-MM-DD)", date, { date = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Start (e.g. 7:00 PM)", start, { start = it }, Modifier.weight(1f))
                Field("End", end, { end = it }, Modifier.weight(1f))
            }
            Field("Venue", venue, { venue = it })
            Field("Google Maps link", maps, { maps = it }, keyboard = KeyboardType.Uri)
            Field("Contact info", contact, { contact = it })
            Field("Pass categories & prices (one per line: Name=Price)", prices, { prices = it }, singleLine = false)
            Field("Maximum registrations (0 = unlimited)", max, { max = it }, keyboard = KeyboardType.Number)
            Field("Registration deadline (YYYY-MM-DD)", deadline, { deadline = it })
            Field("Terms and conditions", terms, { terms = it }, singleLine = false)
            msg?.let { Text(it, color = if (it.endsWith("✓")) Green else Red) }
            GradButton("Save event", {
                val parsed = prices.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split('=', limit = 2) }
                if (parsed.any { it.size != 2 || it[0].isBlank() || it[1].trim().toDoubleOrNull() == null }) { msg = "Prices must look like General=500"; return@GradButton }
                scope.launch {
                    busy = true; msg = null
                    try {
                        vm.saveEvent(EventCfg(name.trim(), desc.trim(), date.trim(), start.trim(), end.trim(), venue.trim(), maps.trim(), contact.trim(),
                            parsed.associate { it[0].trim() to it[1].trim().toDouble() }, max.toIntOrNull() ?: 0, deadline.trim(), terms.trim()))
                        msg = "Saved ✓"
                    } catch (e: Exception) { msg = e.message ?: "Couldn't save" }
                    busy = false
                }
            }, loading = busy, enabled = name.isNotBlank())
            Spacer(Modifier.height(24.dp))
        }
    }
}
