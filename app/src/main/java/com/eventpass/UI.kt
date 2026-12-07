@file:OptIn(ExperimentalMaterial3Api::class)

package com.eventpass

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Bg = Color(0xFF000000)
val CardBg = Color(0xFF15151C)
val Purple = Color(0xFF8B5CF6)
val Blue = Color(0xFF3B82F6)
val Green = Color(0xFF22C55E)
val Red = Color(0xFFEF4444)
val Amber = Color(0xFFF59E0B)
val Muted = Color(0xFF9CA3AF)
val Brand = Brush.horizontalGradient(listOf(Purple, Blue))
val BgBrush = Brush.verticalGradient(listOf(Color(0xFF000000), Color(0xFF08080D), Color(0xFF16161F)))
val CardBrush = Brush.linearGradient(listOf(Color(0xFF1D1D28), Color(0xFF0C0C12)))
val LineCol = Color(0x22FFFFFF)

@Composable
fun EventPassTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Purple, secondary = Blue, background = Bg, surface = CardBg, surfaceVariant = CardBg,
            onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Muted, error = Red,
            outline = Color(0xFF2A2A35)
        )
    ) { Surface(color = Color.Transparent, modifier = Modifier.fillMaxSize().background(BgBrush), content = content) }
}

fun statusColor(s: String) = when (s) {
    "PAID", "VALID", "ISSUED" -> Green
    "PAYMENT_PENDING" -> Amber
    "REJECTED" -> Red
    "REFUNDED" -> Blue
    else -> Muted
}

fun money(d: Double) = "₹" + String.format(Locale.US, "%,.0f", d)
fun fmt(ms: Long) = if (ms <= 0L) "—" else SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(ms))

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val base = modifier.fillMaxWidth().clip(shape).background(CardBrush).border(1.dp, LineCol, shape)
    val m = if (onClick != null) base.clickable(onClick = onClick) else base
    Box(m) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun Chip(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .18f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text.replace('_', ' '), color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StatCard(label: String, value: String, modifier: Modifier = Modifier, accent: Color = Purple) {
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(CardBrush).border(1.dp, LineCol, RoundedCornerShape(20.dp))) {
        Column(Modifier.padding(16.dp)) {
            Box(Modifier.width(28.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(accent))
            Spacer(Modifier.height(10.dp))
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(label, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun StatGrid(items: List<Triple<String, String, Color>>) {
    items.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { (l, v, c) -> StatCard(l, v, Modifier.weight(1f), c) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun GradButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val on = enabled && !loading
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (on) Brand else Brush.horizontalGradient(listOf(Color(0xFF2A2A35), Color(0xFF2A2A35))))
            .clickable(enabled = on, onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        else Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Title(title: String, sub: String? = null) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
    }
}

@Composable
fun TopRow(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
    singleLine: Boolean = true, keyboard: KeyboardType = KeyboardType.Text, password: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, modifier = modifier, singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(14.dp)
    )
}

sealed interface Ui<out T> {
    object Loading : Ui<Nothing>
    data class Err(val msg: String) : Ui<Nothing>
    data class Data<out T>(val v: T) : Ui<T>
}

@Composable
fun <T> UiBox(s: Ui<T>, content: @Composable (T) -> Unit) {
    when (s) {
        is Ui.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Purple) }
        is Ui.Err -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Couldn't load data.\n${s.msg}", color = Red)
        }
        is Ui.Data -> content(s.v)
    }
}

@Composable
fun BarChart(data: List<Pair<String, Int>>, modifier: Modifier = Modifier) {
    val max = (data.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
    Row(modifier.fillMaxWidth().height(170.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        data.forEach { (label, v) ->
            val h by animateDpAsState((110f * v / max).dp, tween(700), label = "bar")
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v.toString(), fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(h.coerceAtLeast(3.dp)).clip(RoundedCornerShape(8.dp)).background(Brand))
                Spacer(Modifier.height(4.dp))
                Text(label, fontSize = 10.sp, color = Muted, maxLines = 1)
            }
        }
    }
}
