@file:OptIn(ExperimentalMaterial3Api::class)

package com.eventpass

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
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

@Composable
fun MiniRow(title: String, sub: String, status: String?, right: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(sub, color = Muted, fontSize = 12.sp) }
        Column(horizontalAlignment = Alignment.End) {
            if (status != null) Chip(status, statusColor(status))
            Text(right, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun DashboardScreen(vm: AppVM) {
    val list by vm.attendees.collectAsStateWithLifecycle()
    val ev by vm.event.collectAsStateWithLifecycle()
    val s = remember(list) { computeStats(list) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Title(ev.name.ifBlank { "Dashboard" }, listOf(ev.date, ev.venue).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Set your event in More > Event settings" })
        StatGrid(
            listOf(
                Triple("Guests", s.total.toString(), Purple), Triple("Pending payments", s.pending.toString(), Amber),
                Triple("Approved", s.paid.toString(), Green), Triple("Rejected", s.rejected.toString(), Red),
                Triple("Tickets generated", s.issued.toString(), Blue), Triple("Checked in", s.checkedIn.toString(), Green),
                Triple("Remaining", s.remaining.toString(), Purple), Triple("Revenue", money(s.revenue), Blue)
            )
        )
        Panel {
            Text("Guests by status", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            BarChart(listOf("Unpaid" to s.unpaid, "Pending" to (s.pending - s.unpaid), "Paid" to s.paid, "Rejected" to s.rejected, "Refunded" to s.refunded))
        }
        Spacer(Modifier.height(12.dp))
        Panel {
            Text("Recently added", fontWeight = FontWeight.SemiBold)
            val recent = list.take(5)
            if (recent.isEmpty()) Text("No guests yet. Add some in the Guests tab.", color = Muted)
            recent.forEach { MiniRow(it.fullName, "${it.passQuantity}× ${it.passCategory}", it.paymentStatus, fmt(it.registeredAt)) }
        }
    }
}

@Composable
fun GuestsScreen(vm: AppVM, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val list by vm.attendees.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var f by remember { mutableStateOf("ALL") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Guests", "${list.size} registered") }
            Button(onClick = onAdd) { Text("+ Add guest") }
        }
        Field("Search name, phone, email or ID", q, { q = it })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ALL", "UNPAID", "PAYMENT_PENDING", "PAID", "REJECTED", "REFUNDED").forEach {
                FilterChip(selected = f == it, onClick = { f = it }, label = { Text(it.replace('_', ' ')) })
            }
        }
        val key = q.trim()
        val shown = list.filter { a ->
            (f == "ALL" || a.paymentStatus == f) &&
                (key.isEmpty() || listOf(a.fullName, a.phone, a.parentPhone, a.emergencyPhone, a.email, a.id).any { it.contains(key, ignoreCase = true) })
        }
        if (shown.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(if (list.isEmpty()) "No guests yet. Tap + Add guest." else "No guests found.", color = Muted) }
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.id }) { a ->
                Panel(onClick = { onOpen(a.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.fullName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text("${a.passQuantity}× ${a.passCategory} · ${a.phone}", color = Muted, fontSize = 12.sp)
                            Text(a.id, color = Muted, fontSize = 11.sp)
                        }
                        Chip(a.paymentStatus, statusColor(a.paymentStatus))
                    }
                }
            }
        }
    }
}

@Composable
fun AddGuestScreen(vm: AppVM, onBack: () -> Unit, onDone: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val ev by vm.event.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var parent by remember { mutableStateOf("") }
    var emergency by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf(ev.prices.keys.firstOrNull() ?: "General") }
    var qty by remember { mutableStateOf("1") }
    var extra by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopRow("Add guest", onBack)
        Text("A unique QR ticket is created as soon as you save.", color = Muted, fontSize = 13.sp)
        Field("Full name *", name, { name = it })
        Field("Contact number *", phone, { phone = it }, keyboard = KeyboardType.Phone)
        Field("Parent / guardian contact number", parent, { parent = it }, keyboard = KeyboardType.Phone)
        Field("Emergency contact number", emergency, { emergency = it }, keyboard = KeyboardType.Phone)
        Field("Address", address, { address = it }, singleLine = false)
        Field("Age", age, { age = it }, keyboard = KeyboardType.Number)
        Field("Email (optional)", email, { email = it }, keyboard = KeyboardType.Email)
        if (ev.prices.isNotEmpty()) {
            Text("Pass category", color = Muted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ev.prices.forEach { (k, v) -> FilterChip(selected = cat == k, onClick = { cat = k }, label = { Text("$k · ${money(v)}") }) }
            }
        } else Field("Pass category", cat, { cat = it })
        Field("Number of passes (1-10)", qty, { qty = it }, keyboard = KeyboardType.Number)
        Field("Notes (allergies, special info…)", extra, { extra = it }, singleLine = false)
        err?.let { Text(it, color = Red, fontSize = 13.sp) }
        GradButton("Save guest and create ticket", {
            scope.launch {
                busy = true; err = null
                try { onDone(vm.addGuest(name, phone, parent, emergency, address, email, age, cat, qty.toIntOrNull() ?: 0, extra)) }
                catch (e: Exception) { err = e.message ?: "Couldn't save"; busy = false }
            }
        }, loading = busy)
        Spacer(Modifier.height(24.dp))
    }
}

private fun launchIntent(ctx: Context, i: Intent) { try { ctx.startActivity(i) } catch (_: Exception) {} }

@Composable
fun GuestDetailScreen(vm: AppVM, id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by vm.attendees.collectAsStateWithLifecycle()
    val ev by vm.event.collectAsStateWithLifecycle()
    val a = list.firstOrNull { it.id == id }
    val eventName = ev.name.ifBlank { "the event" }

    var txn by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<PaymentRec>>(emptyList()) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var previewing by remember { mutableStateOf(true) }
    val ticketFile = if (a != null && a.ticketId.isNotBlank() && a.paymentStatus == "PAID") Ticket.png(ctx, a.ticketId) else null
    val stamp = ticketFile?.lastModified() ?: 0L

    LaunchedEffect(a?.id, a?.paymentStatus, a?.ticketStatus, a?.checkedIn) { if (a != null) history = runCatching { vm.history(a.id) }.getOrDefault(emptyList()) }
    LaunchedEffect(previewing, stamp) {
        preview = if (previewing && ticketFile != null && ticketFile.exists()) withContext(Dispatchers.IO) { BitmapFactory.decodeFile(ticketFile.path) } else null
    }

    fun run(label: String, block: suspend () -> Unit) {
        scope.launch {
            busy = true; msg = null
            try { block(); msg = "$label ✓" } catch (e: Exception) { msg = e.message ?: "Failed" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopRow("Guest", onBack)
        if (a == null) { Text("Not found.", color = Muted); return@Column }

        if (ticketFile != null && ticketFile.exists()) Panel {
            Text("Ticket", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val bmp = preview
            if (previewing) {
                if (bmp == null) CircularProgressIndicator(color = Purple)
                else Image(bmp.asImageBitmap(), contentDescription = "Ticket", modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.height(10.dp))
            }
            val text = "Your registration for $eventName is confirmed!\n\nYour digital event ticket is attached.\n\nPlease bring this QR ticket to the entrance.\n\nSee you at the event!"
            fun send(file: File, mime: String, pkg: String?) {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (pkg != null) { try { ctx.startActivity(i.setPackage(pkg)); return } catch (_: Exception) { i.setPackage(null) } }
                launchIntent(ctx, Intent.createChooser(i, "Send ticket"))
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { send(ticketFile, "image/png", "com.whatsapp") }) { Text("WhatsApp") }
                Button(onClick = { send(ticketFile, "image/png", "com.instagram.android") }) { Text("Instagram") }
                OutlinedButton(onClick = { send(ticketFile, "image/png", null) }) { Text("Share") }
                OutlinedButton(onClick = { send(Ticket.pdf(ctx, a.ticketId), "application/pdf", null) }) { Text("PDF") }
                OutlinedButton(onClick = { previewing = !previewing }) { Text(if (previewing) "Hide" else "Show") }
            }
            Text("WhatsApp/Instagram open their own chat picker. Choose ${a.fullName} (${a.phone}).", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(a.fullName, fontSize = 22.sp, fontWeight = FontWeight.Bold); Text(a.id, color = Muted, fontSize = 12.sp) }
                Chip(a.paymentStatus, statusColor(a.paymentStatus))
            }
            Spacer(Modifier.height(12.dp))
            listOf(
                "Contact" to a.phone, "Parent contact" to a.parentPhone.ifBlank { "—" }, "Emergency" to a.emergencyPhone.ifBlank { "—" },
                "Address" to a.address.ifBlank { "—" }, "Email" to a.email.ifBlank { "—" }, "Age" to a.age.ifBlank { "—" },
                "Pass" to "${a.passQuantity}× ${a.passCategory}", "Added" to fmt(a.registeredAt), "Notes" to a.extra.ifBlank { "—" },
                "Ticket" to a.ticketStatus, "Checked in" to "${a.checkedIn} / ${a.passQuantity}"
            ).forEach { (k, v) ->
                Row(Modifier.padding(vertical = 3.dp)) { Text(k, color = Muted, modifier = Modifier.width(110.dp), fontSize = 13.sp); Text(v, fontSize = 13.sp, modifier = Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { editing = true }) { Text("Edit details") }
        }

        Panel {
            Text("Payment and ticket status", fontWeight = FontWeight.SemiBold)
            Text("Tickets are created when you add a guest. Use these if you need to cancel or re-approve one.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Field("Transaction reference (optional)", txn, { txn = it })
            Spacer(Modifier.height(8.dp))
            Field("Notes (optional)", notes, { notes = it }, singleLine = false)
            Spacer(Modifier.height(12.dp))
            if (a.paymentStatus != "PAID") GradButton("APPROVE AND CREATE TICKET", { confirm = "APPROVE" }, loading = busy)
            else OutlinedButton(onClick = { confirm = "REGEN" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Regenerate ticket (new QR)") }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirm = "PAYMENT_PENDING" }, enabled = !busy) { Text("Mark pending") }
                OutlinedButton(onClick = { confirm = "REJECTED" }, enabled = !busy) { Text("Reject") }
                OutlinedButton(onClick = { confirm = "REFUNDED" }, enabled = !busy) { Text("Refund") }
            }
            msg?.let { Text(it, color = if (it.endsWith("✓")) Green else Red, modifier = Modifier.padding(top = 8.dp)) }
            if (a.paymentStatus == "PAID") Text("Amount recorded: ${money(a.amountPaid)}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }

        Panel {
            Text("History", fontWeight = FontWeight.SemiBold)
            if (history.isEmpty()) Text("Nothing yet.", color = Muted)
            history.forEach { h ->
                MiniRow(h.status.replace('_', ' '), listOfNotNull(h.txn.ifBlank { null }, h.notes.ifBlank { null }).joinToString(" · ").ifBlank { "—" }, null, fmt(h.at))
            }
        }
        OutlinedButton(onClick = { confirm = "DELETE" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Delete guest", color = Red) }
        Spacer(Modifier.height(24.dp))
    }

    if (a != null && confirm != null) {
        val c = confirm!!
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(when (c) { "APPROVE" -> "Approve and create ticket?"; "DELETE" -> "Delete guest?"; "REGEN" -> "Regenerate ticket?"; else -> "Set status to ${c.replace('_', ' ')}?" }) },
            text = {
                Text(when (c) {
                    "APPROVE" -> "A new QR ticket will be generated for ${a.fullName}."
                    "DELETE" -> "This permanently removes ${a.fullName} and their ticket."
                    "REGEN" -> "A new QR is created. The old ticket image stops working."
                    else -> "The ticket will stop working at the entrance."
                })
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    when (c) {
                        "APPROVE" -> run("Approved") { vm.approve(a.id, txn, notes) }
                        "REGEN" -> run("New ticket created") { vm.regenerate(a.id) }
                        "DELETE" -> run("Deleted") { vm.deleteGuest(a.id); onBack() }
                        else -> run("Updated") { vm.setStatus(a.id, c, txn, notes) }
                    }
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }

    if (a != null && editing) {
        var name by remember { mutableStateOf(a.fullName) }
        var phone by remember { mutableStateOf(a.phone) }
        var parent by remember { mutableStateOf(a.parentPhone) }
        var emergency by remember { mutableStateOf(a.emergencyPhone) }
        var address by remember { mutableStateOf(a.address) }
        var email by remember { mutableStateOf(a.email) }
        var cat by remember { mutableStateOf(a.passCategory) }
        var qty by remember { mutableStateOf(a.passQuantity.toString()) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editing = false }, title = { Text("Edit details") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Full name", name, { name = it })
                    Field("Contact number", phone, { phone = it }, keyboard = KeyboardType.Phone)
                    Field("Parent contact number", parent, { parent = it }, keyboard = KeyboardType.Phone)
                    Field("Emergency number", emergency, { emergency = it }, keyboard = KeyboardType.Phone)
                    Field("Address", address, { address = it }, singleLine = false)
                    Field("Email", email, { email = it }, keyboard = KeyboardType.Email)
                    Field("Pass category", cat, { cat = it })
                    Field("Passes (1-10)", qty, { qty = it }, keyboard = KeyboardType.Number)
                    Text("Name/category changes show on the ticket after you press Regenerate ticket.", color = Muted, fontSize = 11.sp)
                    err?.let { Text(it, color = Red, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { try { vm.updateGuest(a.id, name, phone, parent, emergency, address, email, cat, qty.toIntOrNull() ?: 0); editing = false } catch (e: Exception) { err = e.message } }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }
}
