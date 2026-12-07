@file:OptIn(ExperimentalMaterial3Api::class)

package com.eventpass

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppVM by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { EventPassTheme { Root(vm) } }
    }
}

@Composable
fun Root(vm: AppVM) {
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val hasPin by vm.hasPin.collectAsStateWithLifecycle()
    var splash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(900); splash = false }
    when {
        splash || hasPin == null -> Splash()
        !unlocked -> PinScreen(vm, hasPin == true)
        else -> MainShell(vm)
    }
}

@Composable
fun Splash() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(700), label = "splash")
    Box(Modifier.fillMaxSize().background(BgBrush), contentAlignment = Alignment.Center) {
        Column(Modifier.alpha(a), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(Brand), contentAlignment = Alignment.Center) {
                Text("EP", fontSize = 32.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(16.dp))
            Text("EventPass", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Entry. Verified.", color = Muted)
        }
    }
}

@Composable
fun PinScreen(vm: AppVM, exists: Boolean) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Brand), contentAlignment = Alignment.Center) { Text("EP", fontSize = 24.sp, fontWeight = FontWeight.Black) }
        Spacer(Modifier.height(20.dp))
        Text(if (exists) "Enter PIN" else "Create a PIN", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(if (exists) "Unlock EventPass" else "4 to 8 digits. You'll need it every time you open the app.", color = Muted)
        Spacer(Modifier.height(24.dp))
        Field("PIN", pin, { pin = it.filter { c -> c.isDigit() }.take(8) }, password = true, keyboard = KeyboardType.NumberPassword)
        if (!exists) { Spacer(Modifier.height(12.dp)); Field("Confirm PIN", confirm, { confirm = it.filter { c -> c.isDigit() }.take(8) }, password = true, keyboard = KeyboardType.NumberPassword) }
        err?.let { Text(it, color = Red, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(20.dp))
        GradButton(if (exists) "Unlock" else "Save and continue", {
            scope.launch {
                if (exists) { if (!vm.unlock(pin)) { err = "Wrong PIN"; pin = "" } }
                else if (pin.length < 4) err = "PIN must be at least 4 digits"
                else if (pin != confirm) err = "PINs don't match"
                else vm.createPin(pin)
            }
        }, enabled = pin.length >= 4)
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

@Composable
fun MainShell(vm: AppVM) {
    val nav = rememberNavController()
    val tabs = listOf(
        Tab("dashboard", "Home", Icons.Filled.Dashboard), Tab("guests", "Guests", Icons.Filled.People),
        Tab("scan", "Scan", Icons.Filled.QrCodeScanner), Tab("stats", "Stats", Icons.Filled.BarChart), Tab("more", "More", Icons.Filled.MoreHoriz)
    )
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val go: (String) -> Unit = { r -> nav.navigate(r) }
    val back: () -> Unit = { nav.popBackStack() }
    Scaffold(containerColor = Color.Transparent, bottomBar = {
        if (tabs.any { it.route == route }) NavigationBar(containerColor = Color(0xFF0B0B10)) {
            tabs.forEach { t ->
                NavigationBarItem(
                    selected = route == t.route,
                    onClick = {
                        nav.navigate(t.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true; restoreState = true
                        }
                    },
                    icon = { Icon(t.icon, contentDescription = t.label) }, label = { Text(t.label) }
                )
            }
        }
    }) { pad ->
        NavHost(nav, startDestination = "dashboard", modifier = Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(vm) }
            composable("guests") { GuestsScreen(vm, { id -> go("guest/$id") }, { go("add") }) }
            composable("add") { AddGuestScreen(vm, back) { id -> nav.popBackStack(); nav.navigate("guest/$id") } }
            composable("guest/{id}") { e -> GuestDetailScreen(vm, e.arguments?.getString("id") ?: "", back) }
            composable("scan") { ScanScreen(vm) }
            composable("stats") { AnalyticsScreen(vm) }
            composable("more") { MoreScreen(vm, go) }
            composable("event") { EventSettingsScreen(vm, back) }
        }
    }
}
