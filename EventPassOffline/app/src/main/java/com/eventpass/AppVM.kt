package com.eventpass

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class AppVM(app: Application) : AndroidViewModel(app) {
    private val db = Db(app)
    val attendees = MutableStateFlow<List<Attendee>>(emptyList())
    val event = MutableStateFlow(EventCfg())
    val unlocked = MutableStateFlow(false)
    val hasPin = MutableStateFlow<Boolean?>(null)

    init { viewModelScope.launch(Dispatchers.IO) { refresh(); hasPin.value = db.hasPin() } }

    private fun refresh() { attendees.value = db.all(); event.value = db.event() }
    private suspend fun <T> op(block: (Db) -> T): T = withContext(Dispatchers.IO) { try { block(db) } finally { refresh() } }

    suspend fun createPin(pin: String) { op { it.setPin(pin) }; hasPin.value = true; unlocked.value = true }
    suspend fun unlock(pin: String): Boolean { val ok = op { it.checkPin(pin) }; if (ok) unlocked.value = true; return ok }
    suspend fun changePin(pin: String) { op { it.setPin(pin) } }
    fun lock() { unlocked.value = false }

    /** Creates the guest + ticket (PNG and PDF). Returns the new guest id. */
    suspend fun addGuest(
        name: String, phone: String, parent: String, emergency: String, address: String,
        email: String, age: String, cat: String, qty: Int, extra: String
    ): String {
        val app = getApplication<Application>()
        return op { d ->
            val i = d.add(name, phone, parent, emergency, address, email, age, cat, qty, extra)
            Ticket.make(app, d.event(), i.attendee, i.ticketId, i.payload)
            i.attendee.id
        }
    }
    suspend fun updateGuest(id: String, name: String, phone: String, parent: String, emergency: String, address: String, email: String, cat: String, qty: Int) =
        op { it.update(id, name, phone, parent, emergency, address, email, cat, qty) }
    suspend fun deleteGuest(id: String) {
        val app = getApplication<Application>()
        op { val tid = it.delete(id); if (tid.isNotBlank()) { Ticket.png(app, tid).delete(); Ticket.pdf(app, tid).delete() }; Unit }
    }
    suspend fun history(id: String) = op { it.history(id) }
    suspend fun setStatus(id: String, status: String, txn: String, notes: String) = op { it.setStatus(id, status, txn, notes) }

    suspend fun approve(id: String, txn: String, notes: String) {
        val app = getApplication<Application>()
        op { d -> val i = d.issue(id, txn, notes, null); Ticket.make(app, d.event(), i.attendee, i.ticketId, i.payload) }
    }
    suspend fun regenerate(id: String) {
        val app = getApplication<Application>()
        op { d -> val a = d.get(id) ?: throw IllegalArgumentException("Guest not found"); val i = d.issue(id, a.txn, a.notes, null); Ticket.make(app, d.event(), i.attendee, i.ticketId, i.payload) }
    }

    suspend fun redeem(payload: String?, manualId: String?): ScanResult = try { op { it.redeem(payload, manualId) } } catch (e: Exception) { ScanResult("ERROR", message = e.message ?: "Error") }

    suspend fun saveEvent(c: EventCfg) { op { it.saveEvent(c) } }

    suspend fun setLogo(uri: Uri) {
        val app = getApplication<Application>()
        withContext(Dispatchers.IO) {
            val bmp = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: throw IllegalArgumentException("Couldn't read image")
            val s = 256f / maxOf(bmp.width, bmp.height)
            val out = if (s < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
            FileOutputStream(Ticket.logo(app)).use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    fun removeLogo() { Ticket.logo(getApplication()).delete() }

    /** Returns (added, skipped) */
    suspend fun importCsv(text: String): Pair<Int, Int> { val app = getApplication<Application>(); return op { d ->
        val rows = parseCsv(text)
        if (rows.size < 2) throw IllegalArgumentException("The file has no rows")
        val h = rows[0].map { it.trim().lowercase() }
        fun col(vararg k: String) = h.indexOfFirst { x -> k.any { x.contains(it) } && !x.contains("parent") && !x.contains("emergency") && !x.contains("guardian") }
        fun colHas(vararg k: String) = h.indexOfFirst { x -> k.all { x.contains(it) } }
        val iName = col("full name", "name"); val iPhone = col("phone", "mobile", "whatsapp", "contact"); val iMail = col("email")
        val iParent = h.indexOfFirst { it.contains("parent") || it.contains("guardian") }
        val iEmerg = h.indexOfFirst { it.contains("emergency") }
        val iAddr = h.indexOfFirst { it.contains("address") }
        val iAge = col("age"); val iCat = col("category", "pass type", "ticket type"); val iQty = col("number of", "passes", "quantity", "tickets")
        if (iName < 0 || iPhone < 0) throw IllegalArgumentException("Need at least 'Name' and 'Phone' columns")
        val defCat = d.event().prices.keys.firstOrNull() ?: "General"
        var added = 0; var skipped = 0
        for (r in rows.drop(1)) {
            fun v(i: Int) = if (i >= 0 && i < r.size) r[i].trim() else ""
            try {
                val i = d.add(v(iName), v(iPhone), v(iParent), v(iEmerg), v(iAddr), v(iMail), v(iAge), v(iCat).ifBlank { defCat }, v(iQty).toIntOrNull() ?: 1, "")
                Ticket.make(app, d.event(), i.attendee, i.ticketId, i.payload)
                added++
            } catch (e: Exception) { skipped++ }
        }
        added to skipped
    } }
}
