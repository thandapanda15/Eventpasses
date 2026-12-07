package com.eventpass

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "eventpass.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE attendees(id TEXT PRIMARY KEY, name TEXT, phone TEXT, email TEXT, age TEXT, category TEXT, qty INTEGER, payment TEXT, amount REAL, txn TEXT, notes TEXT, extra TEXT, created INTEGER, approved_at INTEGER, ticket_id TEXT, token_hash TEXT, ticket_status TEXT, used INTEGER, parent_phone TEXT DEFAULT '', emergency_phone TEXT DEFAULT '', address TEXT DEFAULT '')")
        db.execSQL("CREATE TABLE payments(id INTEGER PRIMARY KEY AUTOINCREMENT, attendee_id TEXT, status TEXT, amount REAL, txn TEXT, notes TEXT, at INTEGER)")
        db.execSQL("CREATE TABLE checkins(id INTEGER PRIMARY KEY AUTOINCREMENT, attendee_id TEXT, ticket_id TEXT, at INTEGER, method TEXT)")
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)")
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 2) {
            db.execSQL("ALTER TABLE attendees ADD COLUMN parent_phone TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE attendees ADD COLUMN emergency_phone TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE attendees ADD COLUMN address TEXT DEFAULT ''")
        }
    }

    private fun Cursor.s(n: String) = getString(getColumnIndexOrThrow(n)) ?: ""
    private fun Cursor.l(n: String) = getLong(getColumnIndexOrThrow(n))
    private fun Cursor.d(n: String) = getDouble(getColumnIndexOrThrow(n))
    private fun Cursor.toA() = Attendee(
        id = s("id"), fullName = s("name"), phone = s("phone"), email = s("email"), age = s("age"), passCategory = s("category"),
        passQuantity = l("qty").toInt(), paymentStatus = s("payment"), ticketStatus = s("ticket_status"), ticketId = s("ticket_id"),
        registeredAt = l("created"), approvedAt = l("approved_at"), amountPaid = d("amount"), checkedIn = l("used").toInt(),
        notes = s("notes"), txn = s("txn"), extra = s("extra"),
        parentPhone = s("parent_phone"), emergencyPhone = s("emergency_phone"), address = s("address")
    )

    @Synchronized fun all(): List<Attendee> =
        readableDatabase.rawQuery("SELECT * FROM attendees ORDER BY created DESC", null).use { c -> buildList { while (c.moveToNext()) add(c.toA()) } }

    @Synchronized fun get(id: String): Attendee? =
        readableDatabase.rawQuery("SELECT * FROM attendees WHERE id=?", arrayOf(id)).use { if (it.moveToFirst()) it.toA() else null }

    private fun byTicket(t: String): Attendee? =
        readableDatabase.rawQuery("SELECT * FROM attendees WHERE ticket_id=?", arrayOf(t)).use { if (it.moveToFirst()) it.toA() else null }

    // ---- key/value (event settings + PIN) ----
    private fun kvAll(): Map<String, String> =
        readableDatabase.rawQuery("SELECT k,v FROM kv", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1) ?: "") } }
    private fun kvSet(k: String, v: String) { writableDatabase.execSQL("INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", arrayOf(k, v)) }

    @Synchronized fun event(): EventCfg {
        val m = kvAll()
        val prices = (m["ev_prices"] ?: "").lines().mapNotNull { l -> val p = l.split('=', limit = 2); if (p.size == 2 && p[1].trim().toDoubleOrNull() != null) p[0].trim() to p[1].trim().toDouble() else null }.toMap()
        return EventCfg(m["ev_name"] ?: "", m["ev_desc"] ?: "", m["ev_date"] ?: "", m["ev_start"] ?: "", m["ev_end"] ?: "", m["ev_venue"] ?: "",
            m["ev_maps"] ?: "", m["ev_contact"] ?: "", prices, (m["ev_max"] ?: "0").toIntOrNull() ?: 0, m["ev_deadline"] ?: "", m["ev_terms"] ?: "")
    }
    @Synchronized fun saveEvent(c: EventCfg) {
        kvSet("ev_name", c.name); kvSet("ev_desc", c.description); kvSet("ev_date", c.date); kvSet("ev_start", c.start); kvSet("ev_end", c.end)
        kvSet("ev_venue", c.venue); kvSet("ev_maps", c.maps); kvSet("ev_contact", c.contact); kvSet("ev_max", c.max.toString())
        kvSet("ev_deadline", c.deadline); kvSet("ev_terms", c.terms); kvSet("ev_prices", c.prices.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

    @Synchronized fun hasPin() = kvAll().containsKey("pin_hash")
    @Synchronized fun setPin(pin: String) {
        val salt = Ids.b32(12); kvSet("pin_salt", salt); kvSet("pin_hash", Ids.sha(salt + pin))
    }
    @Synchronized fun checkPin(pin: String): Boolean {
        val m = kvAll(); val salt = m["pin_salt"] ?: return false
        return MessageDigest.isEqual(Ids.sha(salt + pin).toByteArray(), (m["pin_hash"] ?: "").toByteArray())
    }

    // ---- guests ----
    private fun optPhone(raw: String, label: String): String =
        if (raw.isBlank()) "" else (normPhone(raw) ?: throw IllegalArgumentException("$label looks wrong"))

    /** Adds the guest AND issues the ticket in one go. */
    @Synchronized fun add(
        name: String, phoneRaw: String, parentRaw: String, emergencyRaw: String, address: String,
        email: String, age: String, category: String, qty: Int, extra: String
    ): Issued {
        val n = name.trim().replace(Regex("\\s+"), " ")
        require(n.length in 2..100) { "Enter the guest's full name" }
        val phone = normPhone(phoneRaw) ?: throw IllegalArgumentException("Enter a valid contact number")
        val parent = optPhone(parentRaw, "Parent contact number")
        val emergency = optPhone(emergencyRaw, "Emergency number")
        val mail = email.trim().lowercase()
        require(mail.isEmpty() || EMAIL_RE.matches(mail)) { "Email address looks wrong" }
        require(qty in 1..10) { "Passes must be between 1 and 10" }
        val cat = category.trim()
        require(cat.isNotEmpty()) { "Choose a pass category" }
        val ev = event()
        if (ev.prices.isNotEmpty()) require(ev.prices.containsKey(cat)) { "Unknown pass category: $cat" }
        val d = writableDatabase
        d.rawQuery("SELECT id FROM attendees WHERE phone=? OR (email<>'' AND email=?)", arrayOf(phone, mail)).use {
            if (it.moveToFirst()) throw IllegalArgumentException("Already registered as ${it.getString(0)}")
        }
        if (ev.max > 0) d.rawQuery("SELECT COUNT(*) FROM attendees", null).use { it.moveToFirst(); if (it.getInt(0) >= ev.max) throw IllegalArgumentException("Registration limit reached") }
        val id = "EP-" + Ids.b32(10)
        val cv = ContentValues().apply {
            put("id", id); put("name", n); put("phone", phone); put("email", mail); put("age", age.trim()); put("category", cat); put("qty", qty)
            put("payment", "UNPAID"); put("amount", 0.0); put("txn", ""); put("notes", ""); put("extra", extra.trim()); put("created", System.currentTimeMillis())
            put("approved_at", 0); put("ticket_id", ""); put("token_hash", ""); put("ticket_status", "NONE"); put("used", 0)
            put("parent_phone", parent); put("emergency_phone", emergency); put("address", address.trim())
        }
        d.insertOrThrow("attendees", null, cv)
        return issue(id, "", "Added manually", null)
    }

    @Synchronized fun update(
        id: String, name: String, phoneRaw: String, parentRaw: String, emergencyRaw: String, address: String,
        email: String, category: String, qty: Int
    ) {
        val phone = normPhone(phoneRaw) ?: throw IllegalArgumentException("Enter a valid contact number")
        val parent = optPhone(parentRaw, "Parent contact number")
        val emergency = optPhone(emergencyRaw, "Emergency number")
        val mail = email.trim().lowercase()
        require(name.trim().length >= 2) { "Enter the guest's full name" }
        require(mail.isEmpty() || EMAIL_RE.matches(mail)) { "Email address looks wrong" }
        require(qty in 1..10) { "Passes must be between 1 and 10" }
        val a = get(id) ?: throw IllegalArgumentException("Guest not found")
        require(qty >= a.checkedIn) { "Passes can't be less than people already checked in" }
        val d = writableDatabase
        d.rawQuery("SELECT id FROM attendees WHERE id<>? AND (phone=? OR (email<>'' AND email=?))", arrayOf(id, phone, mail)).use {
            if (it.moveToFirst()) throw IllegalArgumentException("Another guest already has this number/email (${it.getString(0)})")
        }
        val cv = ContentValues().apply {
            put("name", name.trim()); put("phone", phone); put("email", mail); put("category", category.trim()); put("qty", qty)
            put("parent_phone", parent); put("emergency_phone", emergency); put("address", address.trim())
        }
        d.update("attendees", cv, "id=?", arrayOf(id))
    }

    @Synchronized fun delete(id: String): String {
        val tid = get(id)?.ticketId ?: ""
        val d = writableDatabase
        d.beginTransaction()
        try {
            d.delete("attendees", "id=?", arrayOf(id)); d.delete("payments", "attendee_id=?", arrayOf(id)); d.delete("checkins", "attendee_id=?", arrayOf(id))
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        return tid
    }

    @Synchronized fun history(id: String): List<PaymentRec> =
        readableDatabase.rawQuery("SELECT * FROM payments WHERE attendee_id=? ORDER BY at DESC", arrayOf(id)).use { c ->
            buildList { while (c.moveToNext()) add(PaymentRec(c.s("status"), c.d("amount"), c.s("txn"), c.l("at"), c.s("notes"))) }
        }

    private fun pay(d: SQLiteDatabase, id: String, status: String, amount: Double, txn: String, notes: String) {
        val cv = ContentValues().apply { put("attendee_id", id); put("status", status); put("amount", amount); put("txn", txn); put("notes", notes); put("at", System.currentTimeMillis()) }
        d.insertOrThrow("payments", null, cv)
    }

    @Synchronized fun issue(id: String, txn: String, notes: String, amountOverride: Double?): Issued {
        val d = writableDatabase
        var out: Issued? = null
        d.beginTransaction()
        try {
            val a = get(id) ?: throw IllegalArgumentException("Guest not found")
            val first = a.paymentStatus != "PAID"
            val ticketId = a.ticketId.ifBlank { "TK-" + Ids.b32(10) }
            val token = Ids.token()
            val amount = if (first) (amountOverride ?: ((event().prices[a.passCategory] ?: 0.0) * a.passQuantity)) else a.amountPaid
            val cv = ContentValues().apply {
                put("payment", "PAID"); put("amount", amount); put("ticket_id", ticketId); put("token_hash", Ids.sha(token))
                put("ticket_status", if (a.checkedIn >= a.passQuantity) "USED" else "ACTIVE")
                if (first) { put("approved_at", System.currentTimeMillis()); put("txn", txn.trim()); put("notes", notes.trim()) }
            }
            d.update("attendees", cv, "id=?", arrayOf(id))
            pay(d, id, if (first) "PAID" else "TICKET_REISSUED", if (first) amount else 0.0, txn.trim(), notes.trim())
            d.setTransactionSuccessful()
            out = Issued(a.copy(paymentStatus = "PAID", amountPaid = amount, ticketId = ticketId), ticketId, "EP1.$ticketId.$token")
        } finally { d.endTransaction() }
        return out!!
    }

    @Synchronized fun setStatus(id: String, status: String, txn: String, notes: String) {
        require(status in listOf("UNPAID", "PAYMENT_PENDING", "REJECTED", "REFUNDED")) { "Bad status" }
        val a = get(id) ?: throw IllegalArgumentException("Guest not found")
        val d = writableDatabase
        d.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("payment", status); if (txn.isNotBlank()) put("txn", txn.trim()); if (notes.isNotBlank()) put("notes", notes.trim())
                if (a.paymentStatus == "PAID") { put("amount", 0.0); put("ticket_status", "CANCELLED") }
            }
            d.update("attendees", cv, "id=?", arrayOf(id))
            pay(d, id, status, 0.0, txn.trim(), notes.trim())
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }

    // ---- entry ----
    @Synchronized fun redeem(payload: String?, manualId: String?): ScanResult {
        val a: Attendee?; var supplied: String? = null; val method: String
        if (payload != null) {
            val m = QR_RE.matchEntire(payload.trim()) ?: return ScanResult("INVALID")
            a = byTicket(m.groupValues[1]); supplied = Ids.sha(m.groupValues[2]); method = "QR"
        } else if (manualId != null) {
            val id = manualId.trim().uppercase()
            a = when { id.startsWith("TK-") -> byTicket(id); id.startsWith("EP-") -> get(id); else -> null }
            method = "MANUAL"
            if (a != null && a.ticketId.isBlank()) return ScanResult("UNPAID", name = a.fullName)
        } else return ScanResult("INVALID")
        if (a == null) return ScanResult("INVALID")
        val d = writableDatabase
        if (supplied != null) {
            val stored = d.rawQuery("SELECT token_hash FROM attendees WHERE id=?", arrayOf(a.id)).use { if (it.moveToFirst()) it.getString(0) ?: "" else "" }
            if (!MessageDigest.isEqual(stored.toByteArray(), supplied.toByteArray())) return ScanResult("INVALID")
        }
        val base = ScanResult("VALID", a.fullName, a.ticketId, a.passCategory, a.passQuantity, a.checkedIn)
        if (a.paymentStatus != "PAID" || a.ticketStatus == "CANCELLED") return base.copy(status = "UNPAID")
        if (a.checkedIn >= a.passQuantity) {
            val prev = d.rawQuery("SELECT MAX(at) FROM checkins WHERE attendee_id=?", arrayOf(a.id)).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            return base.copy(status = "ALREADY_USED", previous = prev)
        }
        val now = System.currentTimeMillis()
        d.beginTransaction()
        try {
            val used = a.checkedIn + 1
            val cv = ContentValues().apply { put("used", used); put("ticket_status", if (used >= a.passQuantity) "USED" else "ACTIVE") }
            val n = d.update("attendees", cv, "id=? AND used<qty", arrayOf(a.id))
            if (n != 1) return base.copy(status = "ALREADY_USED")
            val ci = ContentValues().apply { put("attendee_id", a.id); put("ticket_id", a.ticketId); put("at", now); put("method", method) }
            d.insertOrThrow("checkins", null, ci)
            d.setTransactionSuccessful()
            return base.copy(used = used, checkedInAt = now)
        } finally { d.endTransaction() }
    }
}
