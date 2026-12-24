package com.kralnugames.filebyfile.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val QUIET = 0xFF5B4660
private const val WARN = 0xFFA02A42

private fun appPage(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
private fun Model.openPage(ctx: android.content.Context, vararg i: Intent) { for (x in i) try { ctx.startActivity(x); return } catch (e: Exception) { }; message = "This phone won't open that page from here." }

/** Asks for Usage access by explaining it first. The person flips the switch themselves, in Android's settings. */
@Composable fun UsageCard(title: String, why: String) = Card(fill = SUN) { T(title, 20); UsageText(why) }
@Composable private fun UsageText(why: String) { val m = LocalModel.current; val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { T("Android keeps that behind a switch called Usage access. $why It stays on this phone. Everything else works without it.", 16)
        Btn("Open that setting", "eye", Modifier.fillMaxWidth()) { m.openPage(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        if (android.os.Build.VERSION.SDK_INT >= 33) { T("If Android says it's a restricted setting, open File by File's page, tap the three dots, choose \"Allow restricted settings\", then try again.", 15); Btn("File by File's page", "gear", Modifier.fillMaxWidth(), size = 16) { m.openPage(ctx, appPage(ctx.packageName)) } } } }

/** Apps the person installed, never the system's. Uninstalling has no trash, so it gets its own warning and its own tick box. */
@Composable fun AppsScreen() {
    val m = LocalModel.current; val ctx = LocalContext.current; val all = m.apps; LaunchedEffect(Unit) { m.refreshApps() }
    var ticks by remember { mutableStateOf(emptySet<String>()) }; var by by remember { mutableStateOf(AppSort.BIGGEST) }; var asking by remember { mutableStateOf(false) }; var usage by remember { mutableStateOf(false) }
    val list = remember(all, by) { AppGate.sorted(all.orEmpty(), by) }; val sel = list.filter { it.pkg in ticks }; val used = m.totals.used
    fun size(l: List<AppItem>) = (if (l.all { it.exact }) "" else "at least ") + Fmt.size(l.sumOf { it.size })
    Page("Your apps", scroll = false, foot = if (list.isEmpty()) null else ({
        T(if (sel.isEmpty()) "Tick any you don't want" else "${Fmt.count(sel.size, "app")} · ${size(sel)}", 17)
        Btn(if (sel.isEmpty()) "Uninstall…" else "Uninstall ${sel.size}…", "bin", Modifier.fillMaxWidth(), fill = 0xFFFFB9A8, on = sel.isNotEmpty()) { asking = true }
    })) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item("top") { Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                T(if (all == null) "Looking…" else if (all.isEmpty()) "No apps of your own here. Only the ones that belong to the phone." else "${Fmt.count(all.size, "app")} you installed, ${size(all)}${if (all.all { it.exact }) ", ${Fmt.pct(all.sumOf { it.size }, used)} of used space" else ""}. Apps that came with the phone aren't shown.", 17)
                if (!m.canMeasure) Btn("Full sizes and last opened…", "eye", Modifier.fillMaxWidth(), fill = SUN, size = 16) { usage = true }
                if (list.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { AppSort.entries.filter { it != AppSort.UNUSED || m.canMeasure }.forEach { s -> Btn(s.label, modifier = Modifier.weight(1f).semantics { selected = s == by }, fill = if (s == by) LEAF else CREAM, size = 14) { by = s } } }
            } }
            items(list, { it.pkg }) { a -> val on = a.pkg in ticks
                Row(Modifier.fillMaxWidth().block(if (on) 0xFFFFD9CC else CREAM).padding(10.dp, 9.dp, 8.dp, 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(role = Role.Checkbox) { ticks = if (on) ticks - a.pkg else ticks + a.pkg; m.sound.play(Fx.TAP) }.semantics(true) { toggleableState = androidx.compose.ui.state.ToggleableState(on) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).block(if (on) SUN else CREAM, edge = 2.dp), Alignment.Center) { if (on) Ic("tick", 16.dp) }
                        AppIcon(a.pkg)
                        Column(Modifier.weight(1f)) { T(a.label, 18, lines = 2); T((if (a.exact) "" else "at least ") + Fmt.size(a.size) + if (a.exact) " · ${Fmt.pct(a.size, used)} of used" else "", 15, QUIET)
                            T(if (m.canMeasure) (if (a.lastOpened == null) "No record of opening it" else "Opened ${ago(a.lastOpened!!)}") else "Installed ${ago(a.installed)}", 15, QUIET); if (a.from.isNotEmpty()) T(a.from.replaceFirstChar(Char::uppercase), 14, QUIET) }
                    }
                    Btn("Info", size = 14, say = "Android's page for ${a.label}") { m.openPage(ctx, appPage(a.pkg)) }
                } }
            item("end") { T("Info opens Android's own page for an app, where you can clear its cache without losing the app. Some extras with no icon of their own may not be listed.", 15, QUIET) }
        }
    }
    if (usage) { if (m.canMeasure) usage = false; Sheet("Full sizes", { usage = false }) { UsageText("It would let File by File see how much space each app takes and when you last opened it, and nothing inside them.") } }
    if (asking && sel.isNotEmpty()) { var yes by remember { mutableStateOf(false) }; Sheet("Uninstall ${Fmt.count(sel.size, "app")}?", { asking = false }) {
        sel.take(8).forEach { T("• ${it.label} · ${size(listOf(it))}", 17, lines = 1) }; if (sel.size > 8) T("…and ${sel.size - 8} more.", 16, QUIET)
        T("There's no trash for apps. Anything kept only inside them goes too: game saves, chats, notes, logins.", 17, WARN)
        val odd = sel.filter { it.from != "from the Play Store" }; if (odd.isNotEmpty()) T("${odd.take(3).joinToString(", ") { it.label }}${if (odd.size > 3) " and ${odd.size - 3} more" else ""} didn't come from the Play Store, so make sure you could get ${if (odd.size == 1) "it" else "them"} again.", 16, WARN)
        Toggle("I understand their data goes too", null, yes) { yes = it }
        Btn("Uninstall ${sel.size}", "bin", Modifier.fillMaxWidth(), fill = 0xFFFFB9A8, on = yes) { asking = false; m.uninstall(sel, yes) }
        T("Android asks you about each one. Say no to any and it stops there.", 15, QUIET); Btn("No, leave them", modifier = Modifier.fillMaxWidth()) { asking = false } } }
    m.appReport?.let { r -> Sheet(if (r.gone.isEmpty()) "Nothing uninstalled" else "Done", { m.appReport = null }) {
        if (r.gone.isNotEmpty()) { T("${Fmt.count(r.gone.size, "app")} uninstalled", 22); T(r.gone.joinToString(", ") { it.label }, 16, QUIET); T("Free space went from ${Fmt.size(r.freeBefore)} to ${Fmt.size(r.freeAfter)}, measured. Android may take a moment to finish clearing up.", 16) }
        if (r.failed.isNotEmpty()) T("Still here: ${r.failed.joinToString(", ") { it.label }}. ${if (r.saidNo) "You said no, or Android wouldn't remove it." else "Android wouldn't remove it."}", 16, WARN)
        if (r.untouched.isNotEmpty()) T("Not asked about: ${r.untouched.joinToString(", ") { it.label }}.", 16)
        Btn("OK", "tick", Modifier.fillMaxWidth(), true) { ticks = emptySet(); m.appReport = null } } }
}

@Composable private fun AppIcon(pkg: String) { val m = LocalModel.current
    val img by produceState<ImageBitmap?>(null, pkg) { value = withContext(Dispatchers.IO) { try { m.installed.icon(pkg)?.toBitmap(96, 96)?.asImageBitmap() } catch (e: RuntimeException) { null } } }
    Box(Modifier.size(44.dp), Alignment.Center) { val i = img; if (i != null) Image(i, null, Modifier.fillMaxSize()) else Ic("apps", 28.dp) } }
