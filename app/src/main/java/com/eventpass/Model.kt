package com.eventpass

import java.security.MessageDigest
import java.security.SecureRandom

data class Attendee(
    val id: String, val fullName: String, val phone: String, val email: String, val age: String,
    val passCategory: String, val passQuantity: Int, val paymentStatus: String, val ticketStatus: String,
    val ticketId: String, val registeredAt: Long, val approvedAt: Long, val amountPaid: Double,
    val checkedIn: Int, val notes: String, val txn: String, val extra: String,
    val parentPhone: String = "", val emergencyPhone: String = "", val address: String = ""
) { val registrationId get() = id }

data class EventCfg(
    val name: String = "", val description: String = "", val date: String = "", val start: String = "", val end: String = "",
    val venue: String = "", val maps: String = "", val contact: String = "", val prices: Map<String, Double> = emptyMap(),
    val max: Int = 0, val deadline: String = "", val terms: String = ""
)

data class PaymentRec(val status: String, val amount: Double, val txn: String, val at: Long, val notes: String)
data class ScanResult(
    val status: String, val name: String = "", val ticketId: String = "", val category: String = "",
    val allowed: Int = 0, val used: Int = 0, val checkedInAt: Long = 0, val previous: Long = 0, val message: String = ""
)
class Issued(val attendee: Attendee, val ticketId: String, val payload: String)
data class Stats(
    val total: Int, val pending: Int, val unpaid: Int, val paid: Int, val rejected: Int, val refunded: Int, val issued: Int,
    val checkedIn: Int, val remaining: Int, val revenue: Double, val byCategory: Map<String, Int>
)

fun computeStats(l: List<Attendee>): Stats {
    val paid = l.filter { it.paymentStatus == "PAID" }
    val checked = l.sumOf { it.checkedIn }
    return Stats(
        total = l.size,
        pending = l.count { it.paymentStatus == "UNPAID" || it.paymentStatus == "PAYMENT_PENDING" },
        unpaid = l.count { it.paymentStatus == "UNPAID" },
        paid = paid.size,
        rejected = l.count { it.paymentStatus == "REJECTED" },
        refunded = l.count { it.paymentStatus == "REFUNDED" },
        issued = l.count { it.ticketStatus == "ACTIVE" || it.ticketStatus == "USED" },
        checkedIn = checked,
        remaining = (paid.sumOf { it.passQuantity } - checked).coerceAtLeast(0),
        revenue = paid.sumOf { it.amountPaid },
        byCategory = l.groupBy { it.passCategory }.mapValues { it.value.size }
    )
}

object Ids {
    private val rnd = SecureRandom()
    private const val ALPHA = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    fun b32(n: Int): String { val sb = StringBuilder(); repeat(n) { sb.append(ALPHA[rnd.nextInt(32)]) }; return sb.toString() }
    fun token(): String {
        val b = ByteArray(32); rnd.nextBytes(b)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }
    fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
val QR_RE = Regex("^EP1\\.(TK-[0-9A-Z]{10})\\.([A-Za-z0-9_-]{43})$")

fun normPhone(raw: String): String? {
    var d = raw.filter { it.isDigit() }
    if (d.length == 11 && d.startsWith("0")) d = d.substring(1)
    if (d.length == 10) d = "91$d"
    return if (d.length in 11..15) "+$d" else null
}

fun parseCsv(t: String): List<List<String>> {
    val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
    val s = t.removePrefix("\uFEFF")
    while (i < s.length) {
        val c = s[i]
        if (q) {
            if (c == '"') { if (i + 1 < s.length && s[i + 1] == '"') { sb.append('"'); i++ } else q = false } else sb.append(c)
        } else when (c) {
            '"' -> q = true
            ',' -> { row.add(sb.toString()); sb.clear() }
            '\n' -> { row.add(sb.toString()); sb.clear(); rows.add(row); row = ArrayList() }
            '\r' -> {}
            else -> sb.append(c)
        }
        i++
    }
    if (sb.isNotEmpty() || row.isNotEmpty()) { row.add(sb.toString()); rows.add(row) }
    return rows.filter { r -> r.any { it.isNotBlank() } }
}
