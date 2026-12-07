package com.eventpass

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream

/** Landscape voucher-style ticket, saved as PNG (for WhatsApp/Instagram) and PDF. */
object Ticket {
    const val W = 1000
    const val H = 440

    fun dir(ctx: Context) = File(ctx.filesDir, "tickets").apply { mkdirs() }
    fun png(ctx: Context, ticketId: String) = File(dir(ctx), "$ticketId.png")
    fun pdf(ctx: Context, ticketId: String) = File(dir(ctx), "$ticketId.pdf")
    fun logo(ctx: Context) = File(ctx.filesDir, "logo.png")

    fun qr(text: String, size: Int): Bitmap {
        val hints = mapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun txt(
        c: Canvas, s: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int,
        maxW: Float = 560f, spacing: Float = 0f, align: Paint.Align = Paint.Align.LEFT
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; letterSpacing = spacing; textAlign = align
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        var t = s
        while (t.length > 1 && p.measureText(t) > maxW) t = t.dropLast(1)
        c.drawText(if (t.length < s.length) t.dropLast(1) + "…" else t, x, y, p)
    }

    private fun draw(c: Canvas, ctx: Context, ev: EventCfg, a: Attendee, ticketId: String, payload: String) {
        val w = W.toFloat(); val h = H.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK; c.drawRect(0f, 0f, w, h, p)

        val card = RectF(20f, 20f, w - 20f, h - 20f)
        p.shader = LinearGradient(0f, 0f, w, h, intArrayOf(Color.parseColor("#050507"), Color.parseColor("#1C1C27"), Color.parseColor("#08080C")), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(card, 30f, 30f, p); p.shader = null

        c.save()
        c.clipPath(Path().apply { addRoundRect(card, 30f, 30f, Path.Direction.CW) })
        p.shader = LinearGradient(card.left, 0f, card.right, 0f, Color.parseColor("#7C3AED"), Color.parseColor("#2563EB"), Shader.TileMode.CLAMP)
        c.drawRect(card.left, card.top, card.right, card.top + 10f, p); p.shader = null
        c.restore()

        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Color.parseColor("#33FFFFFF")
        c.drawRoundRect(card, 30f, 30f, p); p.style = Paint.Style.FILL

        val split = 700f
        p.color = Color.BLACK; c.drawCircle(split, card.top, 18f, p); c.drawCircle(split, card.bottom, 18f, p)
        p.color = Color.parseColor("#66FFFFFF"); p.style = Paint.Style.STROKE; p.strokeWidth = 3f
        p.pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
        c.drawLine(split, card.top + 28f, split, card.bottom - 28f, p)
        p.pathEffect = null; p.style = Paint.Style.FILL

        // ---- main section ----
        var x = 64f
        val lf = logo(ctx)
        if (lf.exists()) BitmapFactory.decodeFile(lf.path)?.let { c.drawBitmap(it, null, RectF(64f, 56f, 136f, 128f), p); x = 156f }
        txt(c, "ENTRY PASS", x, 84f, 17f, true, Color.parseColor("#A78BFA"), 400f, 0.25f)
        txt(c, ev.name.ifBlank { "Your Event" }, x, 128f, 42f, true, Color.WHITE, 700f - x - 40f)
        p.color = Color.parseColor("#33FFFFFF"); c.drawRect(64f, 160f, split - 40f, 162f, p)

        txt(c, "GUEST", 64f, 205f, 14f, false, Color.parseColor("#9CA3AF"), 300f, 0.2f)
        txt(c, a.fullName, 64f, 240f, 30f, true, Color.WHITE, 330f)
        txt(c, "PASS", 430f, 205f, 14f, false, Color.parseColor("#9CA3AF"), 200f, 0.2f)
        txt(c, "${a.passCategory} × ${a.passQuantity}", 430f, 240f, 30f, true, Color.parseColor("#C4B5FD"), 230f)

        txt(c, "DATE & TIME", 64f, 292f, 14f, false, Color.parseColor("#9CA3AF"), 300f, 0.2f)
        txt(c, listOf(ev.date, ev.start).filter { it.isNotBlank() }.joinToString("  ·  ").ifBlank { "—" }, 64f, 322f, 22f, true, Color.WHITE, 340f)
        txt(c, "VENUE", 430f, 292f, 14f, false, Color.parseColor("#9CA3AF"), 200f, 0.2f)
        txt(c, ev.venue.ifBlank { "—" }, 430f, 322f, 22f, true, Color.WHITE, 230f)

        txt(c, "TICKET  $ticketId     ID  ${a.id}", 64f, 382f, 15f, false, Color.parseColor("#6B7280"), split - 100f)

        // ---- stub with QR ----
        val cx = (split + card.right) / 2f
        p.color = Color.WHITE
        c.drawRoundRect(RectF(cx - 100f, 70f, cx + 100f, 270f), 18f, 18f, p)
        c.drawBitmap(qr(payload, 600), null, RectF(cx - 88f, 82f, cx + 88f, 258f), p)
        txt(c, "SCAN AT ENTRY", cx, 308f, 17f, true, Color.WHITE, 240f, 0.2f, Paint.Align.CENTER)
        txt(c, "Admit ${a.passQuantity}", cx, 338f, 18f, false, Color.parseColor("#C4B5FD"), 240f, 0f, Paint.Align.CENTER)
        txt(c, "Single-use · do not share", cx, 376f, 13f, false, Color.parseColor("#6B7280"), 240f, 0f, Paint.Align.CENTER)
    }

    fun make(ctx: Context, ev: EventCfg, a: Attendee, ticketId: String, payload: String): File {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), ctx, ev, a, ticketId, payload)
        val png = png(ctx, ticketId)
        FileOutputStream(png).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        draw(page.canvas, ctx, ev, a, ticketId, payload)
        doc.finishPage(page)
        FileOutputStream(pdf(ctx, ticketId)).use { doc.writeTo(it) }
        doc.close()
        return png
    }
}
