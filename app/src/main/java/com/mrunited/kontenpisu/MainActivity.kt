package com.mrunited.kontenpisu

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrunited.kontenpisu.data.*
import com.mrunited.kontenpisu.model.*
import com.mrunited.kontenpisu.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        BrowserActivity.trimPool(level)
    }
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        BrowserActivity.trimPool(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vault = CookieVault(this)
        val store = ContentStore(this)
        var state = vault.loadState()
        // Samakan kartu tim dan slot akun (mis. sesudah import backup
        // berisi tim 6-10 di versi sebelumnya).
        val teamCount = maxOf(store.teams.size, DefaultCatalog.teamCountOf(state))
        val teamsBefore = store.teams.size
        if (store.ensureTeamCount(teamCount) != teamsBefore) store.save()
        val ensured = DefaultCatalog.ensureTeamSlots(state, teamCount)
        if (ensured !== state) { vault.saveState(ensured); state = ensured }
        AppTheme.init(this, state.darkMode)
        BrowserActivity.setBatterySaver(state.batterySaver)
        if (!state.batterySaver) BrowserActivity.prewarm(this)
        store.scheduleReminders()
        setContent { OnepisuTheme { KontenPisuApp(vault, store) } }
    }
}

private val teamColors = listOf(
    Color(0xFF4A7DE0), Color(0xFF3DBE9B), Color(0xFFE8833A),
    Color(0xFF9B8CF2), Color(0xFFE1306C), Color(0xFF2AA8C9),
    Color(0xFF7CB342), Color(0xFFD4A017), Color(0xFF8E6BC8),
    Color(0xFFC95D8F)
)
private fun teamColor(team: Int): Color =
    teamColors[(team - 1).coerceAtLeast(0) % teamColors.size]
private val platforms = listOf("facebook" to "Facebook", "instagram" to "Instagram",
    "tiktok" to "TikTok", "threads" to "Threads")
private val fmt = SimpleDateFormat("dd-MM-yyyy HH:mm", Locale("id", "ID"))

private fun pinHash(pin: String): String =
    MessageDigest.getInstance("SHA-256").digest("kontenpisu:$pin".toByteArray())
        .joinToString("") { "%02x".format(it) }

@Composable
fun KontenPisuApp(vault: CookieVault, store: ContentStore) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("kontenpisu_settings", Context.MODE_PRIVATE) }
    var appState by remember { mutableStateOf(vault.loadState()) }
    var refresh by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var unlocked by remember { mutableStateOf(prefs.getString("pin_hash", null) == null) }
    var pinInput by remember { mutableStateOf("") }

    fun bump() { refresh++ }
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    if (!unlocked) {
        Column(
            Modifier.fillMaxSize().background(BgPastel).padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("KontenPisu", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Masukkan PIN", color = TextSecondary)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(pinInput, { pinInput = it.filter { c -> c.isDigit() }.take(8) },
                label = { Text("PIN") }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                if (pinHash(pinInput) == prefs.getString("pin_hash", null)) unlocked = true
                else toast("PIN salah")
            }, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Buka") }
        }
        return
    }

    fun addTeam() {
        val team = store.addTeam()
        if (team == null) {
            toast("Sudah maksimal ${DefaultCatalog.MAX_TEAMS} tim")
            return
        }
        // Slot 5 layanan tim baru dibuat sekarang; login tim lama
        // tidak disentuh.
        val next = DefaultCatalog.ensureTeamSlots(appState, store.teams.size)
        vault.saveState(next); appState = next
        bump()
        toast("Tim ${team.team} ditambah. Isi nama/niche lewat Ubah, lalu login 5 akunnya.")
    }

    fun openAccount(account: AccountSlot) {
        val svc = appState.services.find { it.id == account.serviceId } ?: return
        // Tab melayang otomatis per tim di BrowserActivity (tanpa
        // centang/pin): membuka akun apa pun menampilkan tepat 5
        // akun tim itu. Di sini tidak ada state tab yang ditulis.
        scope.launch {
            try { vault.prepareWebViewForAccount(account.id, emptyList()) } catch (_: Exception) {}
            context.startActivity(Intent(context, BrowserActivity::class.java).apply {
                putExtra("slot_id", account.id)
                putExtra("slot_name", account.label)
                putExtra("service_url", svc.url)
            })
        }
    }

    // ---- Backup ----
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingImportRaw by remember { mutableStateOf<String?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val password = pendingExportPassword; pendingExportPassword = null
        if (uri != null && password != null) scope.launch {
            try {
                val plain = vault.exportSyncJsonFresh(null)
                val root = JSONObject(plain)
                root.put("kontenpisuContent", store.toJson())
                val encrypted = withContext(Dispatchers.Default) {
                    SyncCrypto.encrypt(root.toString(), password, SyncCrypto.FORMAT_MUSEPISU)
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(encrypted.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("file tujuan tidak bisa dibuka")
                }
                appState = vault.loadState()
                toast("Backup KontenPisu tersimpan. Isinya sesi ${store.teams.size * 5} akun (${store.teams.size} tim) + antrean/caption. Ingat password-nya.")
            } catch (e: Exception) { toast("Export gagal: ${e.message}") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: throw IllegalStateException("file tidak bisa dibaca")
                }
                pendingImportRaw = raw; showImportDialog = true
            } catch (e: Exception) { toast("Import gagal: ${e.message}") }
        }
    }

    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("KontenPisu", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    val teamCount = remember(refresh) { store.teams.size }
                    Text("$teamCount tim konten • Muse + 4 medsos (maks ${DefaultCatalog.MAX_TEAMS})",
                        fontSize = 12.sp, color = TextSecondary)
                }
                TextButton(onClick = { showSettings = true }) { Text("Pengaturan") }
            }
        },
        bottomBar = {
            NavigationBar {
                listOf("Tim", "Antrean", "Jadwal", "Hasil").forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(label.take(1), fontWeight = FontWeight.Bold) },
                        label = { Text(label) })
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(BgPastel)) {
            when (tab) {
                0 -> TimScreen(appState, store, refresh, ::openAccount, ::addTeam) { bump() }
                1 -> AntreanScreen(store, refresh, clipboard, ::toast) { bump() }
                2 -> JadwalScreen(store, refresh, context, ::toast) { bump() }
                else -> HasilScreen(store, refresh, context, clipboard)
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = prefs, appState = appState, teamCount = store.teams.size,
            onDark = { on ->
                val next = appState.copy(darkMode = on, darkModeSet = true)
                vault.saveState(next); appState = next; AppTheme.set(context, on)
            },
            onBattery = { on ->
                val next = appState.copy(batterySaver = on)
                vault.saveState(next); appState = next; BrowserActivity.setBatterySaver(on)
            },
            onExport = { showSettings = false; showExportDialog = true },
            onImport = { showSettings = false; importLauncher.launch(arrayOf("application/json", "*/*")) },
            onDismiss = { showSettings = false },
            toast = ::toast
        )
    }
    if (showExportDialog) {
        PasswordDialog("Export Backup", "Password untuk mengenkripsi backup. File + password = akses semua akun, simpan aman.",
            onDismiss = { showExportDialog = false }) { password ->
            showExportDialog = false; pendingExportPassword = password
            exportLauncher.launch("kontenpisu-backup.json")
        }
    }
    if (showImportDialog) {
        val raw = pendingImportRaw ?: ""
        val encrypted = SyncCrypto.isEncrypted(raw)
        PasswordDialog("Import Backup",
            if (encrypted) "Masukkan password backup. Login yang sudah ada di HP dipertahankan, file hanya mengisi yang kosong. Akun Muse dari backup Musepisu lama masuk ke Tim 1-5."
            else "File lama tidak terenkripsi. Login di HP dipertahankan. Tekan Lanjut untuk import.",
            needPassword = encrypted,
            onDismiss = { showImportDialog = false; pendingImportRaw = null }) { password ->
            showImportDialog = false
            scope.launch {
                try {
                    val plain = if (encrypted) withContext(Dispatchers.Default) {
                        SyncCrypto.decrypt(raw, password)
                    } else raw
                    val result = vault.importSyncFresh(plain, false)
                    appState = result.state
                    // Gabung data konten tanpa menimpa yang ada.
                    JSONObject(plain).optJSONObject("kontenpisuContent")?.let { content ->
                        val imported = ContentStore(context).apply { parse(content) }
                        // Backup berisi tim 6-10: kartu timnya ikut
                        // ditambah di HP ini (maks 10), data lama utuh.
                        store.ensureTeamCount(imported.teams.size)
                        imported.teams.forEach { t ->
                            val local = store.teams.find { it.team == t.team }
                            if (local != null && local.name == "Tim ${t.team}" && t.name.isNotBlank()) {
                                local.name = t.name; local.niche = t.niche
                            }
                        }
                        imported.queue.forEach { q -> if (store.queue.none { it.id == q.id }) store.queue.add(q) }
                        imported.captions.forEach { c -> if (store.captions.none { it.id == c.id }) store.captions.add(c) }
                        store.save()
                    }
                    // Samakan jumlah tim kartu dan slot akun sesudah
                    // import (tim dari file maupun slot dari file).
                    val teamCount = maxOf(store.teams.size, DefaultCatalog.teamCountOf(appState))
                    store.ensureTeamCount(teamCount); store.save()
                    val ensured = DefaultCatalog.ensureTeamSlots(appState, teamCount)
                    if (ensured !== appState) { vault.saveState(ensured); appState = ensured }
                    BrowserActivity.poolClear()
                    bump()
                    toast("Import selesai. Login HP dipertahankan, slot kosong diisi dari file.")
                } catch (e: Exception) { toast("Import gagal: ${e.message}") }
                pendingImportRaw = null
            }
        }
    }
}

@Composable
fun PasswordDialog(title: String, message: String, needPassword: Boolean = true,
                   onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column {
            Text(message)
            if (needPassword) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(password, { password = it }, label = { Text("Password backup") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
            }
        }
    }, confirmButton = {
        Button(onClick = { if (!needPassword || password.length >= 4) onConfirm(password) },
            enabled = !needPassword || password.length >= 4) { Text("Lanjut") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
}

@Composable
fun TimScreen(appState: AppState, store: ContentStore, refresh: Int,
              openAccount: (AccountSlot) -> Unit, addTeam: () -> Unit, bump: () -> Unit) {
    var editTeam by remember { mutableStateOf<TeamInfo?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(store.teams) { team ->
            val queueCount = store.queue.count { it.team == team.team && it.status != "Sudah posting" }
            val next = store.queue.filter { it.team == team.team && it.scheduleMillis > System.currentTimeMillis() }
                .minByOrNull { it.scheduleMillis }
            Card(shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CardWhite)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).background(teamColor(team.team), RoundedCornerShape(4.dp)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(team.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
                            Text(team.niche.ifBlank { "Niche belum diisi" }, fontSize = 12.sp, color = TextSecondary)
                        }
                        TextButton(onClick = { editTeam = team }) { Text("Ubah") }
                    }
                    Text("Antre: $queueCount" + (next?.let { " • Berikutnya ${fmt.format(Date(it.scheduleMillis))}" } ?: ""),
                        fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    DefaultCatalog.defaultServices.forEach { svc ->
                        val slotId = DefaultCatalog.slotId(team.team, svc.id)
                        val account = appState.accounts.find { it.id == slotId }
                        val manual = team.slotStatus[slotId]
                        val status = manual ?: if ((account?.cookies?.size ?: 0) > 0) "Siap (ada sesi)" else "Belum login"
                        Row(Modifier.fillMaxWidth().clickable { account?.let(openAccount) }
                            .padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).background(Color(svc.badgeColorHex), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center) {
                                Text(svc.name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(svc.name, Modifier.weight(1f), color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            AssistChip(onClick = {
                                team.slotStatus[slotId] = when (manual) {
                                    null, "Belum login" -> "Siap"
                                    "Siap" -> "Perlu login lagi"
                                    else -> "Belum login"
                                }
                                store.save(); bump()
                            }, label = { Text(status, fontSize = 11.sp) })
                        }
                    }
                }
            }
        }
        item {
            if (store.teams.size < DefaultCatalog.MAX_TEAMS) {
                Button(onClick = addTeam, Modifier.fillMaxWidth().height(54.dp)) {
                    Text("+ Tambah Tim ${store.teams.size + 1}")
                }
                Spacer(Modifier.height(6.dp))
                Text("Sekarang ${store.teams.size} tim, maksimal ${DefaultCatalog.MAX_TEAMS}. " +
                    "Tim baru langsung dapat 5 slot: Muse, Facebook, Instagram, TikTok, Threads.",
                    fontSize = 12.sp, color = TextSecondary)
            } else {
                Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Text("Sudah maksimal ${DefaultCatalog.MAX_TEAMS} tim")
                }
            }
        }
        item {
            Text("Ketuk layanan untuk membuka akunnya. Ketuk label status untuk mengubah status manual. " +
                "Upload/download, kamera, mikrofon, dan lokasi bisa dipakai di semua slot untuk origin resmi platform; " +
                "sebagian fitur upload/live tetap bisa dibatasi situsnya sendiri di WebView.",
                fontSize = 12.sp, color = TextSecondary)
        }
    }
    editTeam?.let { team ->
        var name by remember(team.team) { mutableStateOf(team.name) }
        var niche by remember(team.team) { mutableStateOf(team.niche) }
        AlertDialog(onDismissRequest = { editTeam = null }, title = { Text("Ubah Tim ${team.team}") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nama tim/brand") }, singleLine = true)
                OutlinedTextField(niche, { niche = it }, label = { Text("Niche konten") }, singleLine = true)
            }
        }, confirmButton = {
            Button(onClick = {
                team.name = name.ifBlank { "Tim ${team.team}" }; team.niche = niche
                store.save(); editTeam = null; bump()
            }) { Text("Simpan") }
        }, dismissButton = { TextButton(onClick = { editTeam = null }) { Text("Batal") } })
    }
}

@Composable
fun AntreanScreen(store: ContentStore, refresh: Int, clipboard: androidx.compose.ui.platform.ClipboardManager,
                  toast: (String) -> Unit, bump: () -> Unit) {
    var filterTeam by remember { mutableIntStateOf(0) }
    var editItem by remember { mutableStateOf<QueueItem?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    val queueItems = store.queue.filter { filterTeam == 0 || it.team == filterTeam }
        .sortedWith(compareBy({ it.scheduleMillis == 0L }, { it.scheduleMillis }))
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filterTeam == 0, { filterTeam = 0 }, label = { Text("Semua") })
                store.teams.forEach { t -> FilterChip(filterTeam == t.team, { filterTeam = t.team }, label = { Text("${t.team}") }) }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { editItem = QueueItem(team = if (filterTeam == 0) 1 else filterTeam) },
                Modifier.fillMaxWidth().height(50.dp)) { Text("+ Tambah Konten") }
        }
        if (queueItems.isEmpty()) item { Text("Belum ada antrean.", color = TextSecondary) }
        items(queueItems) { q ->
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(teamColor(q.team), RoundedCornerShape(3.dp)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(q.title.ifBlank { "(tanpa judul)" }, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text("Tim ${q.team} • ${q.status}" +
                                (if (q.scheduleMillis > 0) " • ${fmt.format(Date(q.scheduleMillis))}" else "") +
                                (if (q.fileName.isNotBlank()) " • ${q.fileName}" else ""),
                                fontSize = 12.sp, color = TextSecondary)
                        }
                        TextButton(onClick = { editItem = q }) { Text("Ubah") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = {
                            q.status = when (q.status) {
                                "Antre" -> "Siap"; "Siap" -> "Sudah posting"; else -> "Antre"
                            }
                            store.save(); bump()
                        }, label = { Text(q.status) })
                        AssistChip(onClick = { expandedId = if (expandedId == q.id) null else q.id },
                            label = { Text("Checklist upload") })
                        if (q.caption.isNotBlank()) AssistChip(onClick = {
                            clipboard.setText(AnnotatedString(q.caption)); toast("Caption disalin")
                        }, label = { Text("Salin caption") })
                    }
                    if (expandedId == q.id) {
                        Spacer(Modifier.height(8.dp))
                        Text("Centang sesudah benar-benar terposting. Aplikasi tidak posting otomatis.",
                            fontSize = 12.sp, color = TextSecondary)
                        platforms.forEach { (key, label) ->
                            var link by remember(q.id, key) { mutableStateOf(q.links[key] ?: "") }
                            val cap = when (key) {
                                "facebook" -> q.capFacebook; "instagram" -> q.capInstagram
                                "tiktok" -> q.capTiktok; else -> q.capThreads
                            }.ifBlank { q.caption }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(q.checks[key] == true, { checked ->
                                    q.checks[key] = checked; store.save(); bump()
                                })
                                Text(label, Modifier.weight(1f), color = TextPrimary)
                                if (cap.isNotBlank()) TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(cap)); toast("Caption $label disalin")
                                }) { Text("Caption") }
                            }
                            OutlinedTextField(link, { link = it; q.links[key] = it },
                                label = { Text("Link hasil $label") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                        }
                        Button(onClick = { store.save(); bump(); toast("Checklist tersimpan") }) { Text("Simpan Checklist") }
                    }
                }
            }
        }
        item { CaptionBank(store, clipboard, toast, bump) }
    }
    editItem?.let { item ->
        QueueEditor(store, item, onDismiss = { editItem = null }, toast = toast) {
            editItem = null; bump()
        }
    }
}

@Composable
fun QueueEditor(store: ContentStore, original: QueueItem, onDismiss: () -> Unit,
                toast: (String) -> Unit, onSaved: () -> Unit) {
    var team by remember { mutableIntStateOf(original.team) }
    var title by remember { mutableStateOf(original.title) }
    var fileName by remember { mutableStateOf(original.fileName) }
    var caption by remember { mutableStateOf(original.caption) }
    var capFb by remember { mutableStateOf(original.capFacebook) }
    var capIg by remember { mutableStateOf(original.capInstagram) }
    var capTt by remember { mutableStateOf(original.capTiktok) }
    var capTh by remember { mutableStateOf(original.capThreads) }
    var schedule by remember {
        mutableStateOf(if (original.scheduleMillis > 0) fmt.format(Date(original.scheduleMillis)) else "")
    }
    var duplicateWarn by remember { mutableStateOf(false) }
    fun doSave() {
        val millis = if (schedule.isBlank()) 0L else try { fmt.parse(schedule.trim())?.time ?: 0L } catch (_: Exception) { -1L }
        if (millis < 0) { toast("Format jadwal: dd-MM-yyyy HH:mm, contoh 31-12-2026 19:30"); return }
        val target = store.queue.find { it.id == original.id } ?: original.also { store.queue.add(it) }
        target.team = team; target.title = title; target.fileName = fileName; target.caption = caption
        target.capFacebook = capFb; target.capInstagram = capIg; target.capTiktok = capTt; target.capThreads = capTh
        target.scheduleMillis = millis
        store.save(); onSaved()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Konten Antrean") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            run {
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    store.teams.forEach { t -> FilterChip(team == t.team, { team = t.team }, label = { Text("Tim ${t.team}") }) }
                }
            }
            run { OutlinedTextField(title, { title = it }, label = { Text("Judul") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(fileName, { fileName = it }, label = { Text("Nama file video/foto") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(schedule, { schedule = it }, label = { Text("Jadwal dd-MM-yyyy HH:mm") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(caption, { caption = it }, label = { Text("Caption utama") }, modifier = Modifier.fillMaxWidth(), minLines = 2) }
            run { OutlinedTextField(capFb, { capFb = it }, label = { Text("Caption Facebook (opsional)") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(capIg, { capIg = it }, label = { Text("Caption Instagram (opsional)") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(capTt, { capTt = it }, label = { Text("Caption TikTok (opsional)") }, modifier = Modifier.fillMaxWidth()) }
            run { OutlinedTextField(capTh, { capTh = it }, label = { Text("Caption Threads (opsional)") }, modifier = Modifier.fillMaxWidth()) }
            if (store.queue.any { it.id == original.id }) run {
                TextButton(onClick = {
                    store.queue.removeAll { it.id == original.id }; store.save(); onSaved()
                }) { Text("Hapus konten ini", color = MaterialTheme.colorScheme.error) }
            }
        }
    }, confirmButton = {
        Button(onClick = {
            val normTitle = title.trim().lowercase(); val normFile = fileName.trim().lowercase()
            val dup = store.queue.any { other ->
                other.id != original.id && other.team != team &&
                    ((normTitle.isNotBlank() && other.title.trim().lowercase() == normTitle) ||
                     (normFile.isNotBlank() && other.fileName.trim().lowercase() == normFile))
            }
            if (dup && !duplicateWarn) duplicateWarn = true else doSave()
        }) { Text(if (duplicateWarn) "Tetap Simpan" else "Simpan") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
    if (duplicateWarn) {
        AlertDialog(onDismissRequest = { duplicateWarn = false }, title = { Text("Konten dobel?") },
            text = { Text("Judul atau nama file yang sama sudah dipakai tim lain. Konten yang sama persis ke banyak brand bisa dianggap spam. Tetap simpan?") },
            confirmButton = { Button(onClick = { duplicateWarn = false; doSave() }) { Text("Tetap Simpan") } },
            dismissButton = { TextButton(onClick = { duplicateWarn = false }) { Text("Periksa Lagi") } })
    }
}

@Composable
fun CaptionBank(store: ContentStore, clipboard: androidx.compose.ui.platform.ClipboardManager,
                toast: (String) -> Unit, bump: () -> Unit) {
    var team by remember { mutableIntStateOf(1) }
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bank Caption & Hashtag", fontWeight = FontWeight.Bold, color = TextPrimary)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                store.teams.forEach { t -> FilterChip(team == t.team, { team = t.team }, label = { Text("${t.team}") }) }
            }
            store.captions.filter { it.team == team }.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(c.text, fontSize = 12.sp, color = TextSecondary, maxLines = 2)
                    }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(c.text)); toast("Disalin") }) { Text("Salin") }
                    TextButton(onClick = { store.captions.removeAll { it.id == c.id }; store.save(); bump() }) { Text("Hapus") }
                }
            }
            OutlinedTextField(title, { title = it }, label = { Text("Judul caption") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(text, { text = it }, label = { Text("Caption + hashtag") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Button(onClick = {
                if (text.isNotBlank()) {
                    store.captions.add(CaptionItem(team = team, title = title.ifBlank { "Caption" }, text = text))
                    title = ""; text = ""; store.save(); bump()
                }
            }) { Text("Simpan ke Bank") }
        }
    }
}

@Composable
fun JadwalScreen(store: ContentStore, refresh: Int, context: Context, toast: (String) -> Unit, bump: () -> Unit) {
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> toast(if (granted) "Notifikasi pengingat aktif" else "Notifikasi ditolak, pengingat tidak tampil") }
    val scheduled = store.queue.filter { it.scheduleMillis > 0 }
        .sortedBy { it.scheduleMillis }
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Jadwal Posting", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Pengingat tampil 15 menit sebelum jadwal. Jadwal diisi di menu Antrean.",
                fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                Button(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Aktifkan Notifikasi Pengingat")
                }
            }
        }
        if (scheduled.isEmpty()) item { Text("Belum ada jadwal.", color = TextSecondary) }
        items(scheduled) { q ->
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(teamColor(q.team), RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.title.ifBlank { "(tanpa judul)" }, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("Tim ${q.team} • ${fmt.format(Date(q.scheduleMillis))} • ${q.status}",
                            fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun HasilScreen(store: ContentStore, refresh: Int, context: Context,
                clipboard: androidx.compose.ui.platform.ClipboardManager) {
    val rows = store.queue.flatMap { q ->
        platforms.mapNotNull { (key, label) ->
            val link = q.links[key]?.trim().orEmpty()
            if (link.isBlank()) null else Triple(q, label, link)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Hasil Posting", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Link yang diisi di checklist antrean.", fontSize = 12.sp, color = TextSecondary)
        }
        if (rows.isEmpty()) item { Text("Belum ada link hasil.", color = TextSecondary) }
        items(rows) { (q, label, link) ->
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardWhite)) {
                Column(Modifier.padding(14.dp)) {
                    Text("${q.title} • $label • Tim ${q.team}", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(link, fontSize = 12.sp, color = TextSecondary)
                    Row {
                        TextButton(onClick = {
                            try {
                                val url = if (link.startsWith("http")) link else "https://$link"
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (_: Exception) {}
                        }) { Text("Buka") }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(link)) }) { Text("Salin") }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(prefs: android.content.SharedPreferences, appState: AppState, teamCount: Int,
                   onDark: (Boolean) -> Unit, onBattery: (Boolean) -> Unit,
                   onExport: () -> Unit, onImport: () -> Unit,
                   onDismiss: () -> Unit, toast: (String) -> Unit) {
    var mic by remember { mutableStateOf(prefs.getBoolean("mic_enabled", true)) }
    var camera by remember { mutableStateOf(prefs.getBoolean("camera_enabled", true)) }
    var dark by remember { mutableStateOf(appState.darkMode) }
    var battery by remember { mutableStateOf(appState.batterySaver) }
    var pin by remember { mutableStateOf("") }
    val hasPin = prefs.getString("pin_hash", null) != null
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Pengaturan") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            run {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mikrofon", fontWeight = FontWeight.SemiBold)
                        Text("Hanya origin resmi Muse/Facebook/Instagram/TikTok/Threads/Google", fontSize = 12.sp)
                    }
                    Switch(mic, { mic = it; prefs.edit().putBoolean("mic_enabled", it).apply() })
                }
            }
            run {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kamera", fontWeight = FontWeight.SemiBold)
                        Text("Hanya origin resmi, ditanya izin Android saat dipakai", fontSize = 12.sp)
                    }
                    Switch(camera, { camera = it; prefs.edit().putBoolean("camera_enabled", it).apply() })
                }
            }
            run {
                TextButton(onClick = {
                    val editor = prefs.edit()
                    prefs.all.keys.filter { it.startsWith("geo_") }.forEach { editor.remove(it) }
                    editor.apply(); toast("Pilihan lokasi direset, akan ditanya lagi")
                }) { Text("Reset Pilihan Izin Lokasi") }
            }
            run {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mode Gelap", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Switch(dark, { dark = it; onDark(it) })
                }
            }
            run {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Hemat Baterai", fontWeight = FontWeight.SemiBold)
                        Text("Hanya 1 akun WebView hidup", fontSize = 12.sp)
                    }
                    Switch(battery, { battery = it; onBattery(it) })
                }
            }
            run { HorizontalDivider() }
            run {
                Text(if (hasPin) "PIN aktif" else "PIN belum dipasang", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(8) },
                        label = { Text("PIN baru 4-8 angka") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        if (pin.length >= 4) {
                            prefs.edit().putString("pin_hash", pinHash(pin)).apply()
                            pin = ""; toast("PIN tersimpan")
                        } else toast("PIN minimal 4 angka")
                    }) { Text("Pasang") }
                    if (hasPin) TextButton(onClick = {
                        prefs.edit().remove("pin_hash").apply(); toast("PIN dihapus")
                    }) { Text("Hapus") }
                }
            }
            run { HorizontalDivider() }
            run {
                Text("Backup membawa sesi ${teamCount * 5} akun ($teamCount tim) + antrean/caption, terenkripsi password. " +
                    "Backup Musepisu lama bisa diimport, akun Muse 1-5 masuk Tim 1-5.", fontSize = 12.sp)
                Row {
                    Button(onClick = onExport) { Text("Export") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onImport) { Text("Import") }
                }
            }
            run {
                Text("KontenPisu v1.0.0. Split Muse+medsos belum ada di versi ini supaya sesi antar-akun tidak tercampur. " +
                    "Posting tetap manual/lewat Muse masing-masing sesudah kamu setujui clip+caption.",
                    fontSize = 12.sp)
            }
        }
    }, confirmButton = { Button(onClick = onDismiss) { Text("Tutup") } })
}
