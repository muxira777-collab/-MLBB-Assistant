package com.mlbbassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF0B1020)
private val Panel = Color(0xFF151D32)
private val PanelAlt = Color(0xFF1E2942)
private val Accent = Color(0xFF8B6CFF)
private val Mint = Color(0xFF4DE0C1)
private val Gold = Color(0xFFFFD36E)
private val Danger = Color(0xFFFF7B7B)
private val Sky = Color(0xFF7DD3FC)

class MainActivity : ComponentActivity() {
    private lateinit var captureLauncher: ActivityResultLauncher<Intent>
    private lateinit var notificationLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
        captureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val service = Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", result.resultCode)
                    .putExtra("data", result.data)
                ContextCompat.startForegroundService(this, service)
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            AssistantApp(
                onStartCapture = {
                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    captureLauncher.launch(manager.createScreenCaptureIntent())
                }
            )
        }
    }
}

private fun launchMlbb(context: Context) {
    val candidates = listOf("com.mobile.legends", "com.mobile.legends.usa")
    val pm = context.packageManager
    val launchIntent = candidates.firstNotNullOfOrNull { pkg -> pm.getLaunchIntentForPackage(pkg) }
    if (launchIntent != null) {
        context.startActivity(launchIntent)
    } else {
        Toast.makeText(context, "Mobile Legends ilovasi topilmadi", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun AssistantApp(onStartCapture: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AssistantPrefs.prefs(context) }

    var database by remember { mutableStateOf(MlbbDatabase.load(context)) }
    var tab by remember { mutableIntStateOf(0) }
    var role by remember { mutableStateOf(AssistantPrefs.normalizeRole(prefs.getString(AssistantPrefs.KEY_PREFERRED_ROLE, "Barchasi"))) }
    var localSide by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_LOCAL_SIDE, AssistantPrefs.SIDE_LEFT) ?: AssistantPrefs.SIDE_LEFT) }
    var selectedEnemies by remember { mutableStateOf(AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_MANUAL_ENEMIES, "").orEmpty())) }
    var selectedAllies by remember { mutableStateOf(AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_MANUAL_ALLIES, "").orEmpty())) }
    var hero by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_SELECTED_HERO, "Tigreal").orEmpty().ifBlank { "Tigreal" }) }
    var updateStatus by remember { mutableStateOf("Offline baza tayyor") }
    var updating by remember { mutableStateOf(false) }

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var captureActive by remember { mutableStateOf(prefs.getBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)) }
    var aiReady by remember { mutableStateOf(prefs.getBoolean(AssistantPrefs.KEY_AI_READY, false)) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiStatus by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_AI_STATUS, "Portret AI hali tayyorlanmagan").orEmpty()) }
    var captureStatus by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_STATUS, "Ekran tahlili boshlanmagan").orEmpty()) }
    var frameInfo by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_FRAME_INFO, "").orEmpty()) }
    var ocrText by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_OCR_TEXT, "").orEmpty()) }
    var ocrPhase by remember { mutableStateOf(prefs.getString(AssistantPrefs.KEY_OCR_PHASE, "").orEmpty()) }
    var detectedOcr by remember { mutableStateOf(emptyList<String>()) }
    var leftVision by remember { mutableStateOf(emptyList<Pair<String, Float>>()) }
    var rightVision by remember { mutableStateOf(emptyList<Pair<String, Float>>()) }

    fun triggerAiPrepare() {
        if (aiBusy) return
        aiBusy = true
        scope.launch {
            OfflineHeroVision.ensureDownloaded(context) { msg ->
                aiStatus = msg
            }
            aiReady = prefs.getBoolean(AssistantPrefs.KEY_AI_READY, false)
            aiBusy = false
        }
    }

    // Automatically download/verify the compact 6.6 MB portrait AI model when app starts.
    LaunchedEffect(Unit) {
        if (!aiReady) triggerAiPrepare()
    }

    // Keep UI synced with ScreenCaptureService and FloatingAssistantService.
    LaunchedEffect(Unit) {
        while (true) {
            overlayGranted = Settings.canDrawOverlays(context)
            captureActive = prefs.getBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
            aiReady = prefs.getBoolean(AssistantPrefs.KEY_AI_READY, false)
            aiStatus = prefs.getString(AssistantPrefs.KEY_AI_STATUS, "Portret AI hali tayyorlanmagan").orEmpty()
            captureStatus = prefs.getString(AssistantPrefs.KEY_STATUS, "Ekran tahlili boshlanmagan").orEmpty()
            frameInfo = prefs.getString(AssistantPrefs.KEY_FRAME_INFO, "").orEmpty()
            ocrText = prefs.getString(AssistantPrefs.KEY_OCR_TEXT, "").orEmpty()
            ocrPhase = prefs.getString(AssistantPrefs.KEY_OCR_PHASE, "").orEmpty()
            detectedOcr = AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_DETECTED_OCR, "").orEmpty()).toList()
            leftVision = AssistantPrefs.parseVision(prefs.getString(AssistantPrefs.KEY_VISION_LEFT, "").orEmpty(), 0.50f)
            rightVision = AssistantPrefs.parseVision(prefs.getString(AssistantPrefs.KEY_VISION_RIGHT, "").orEmpty(), 0.50f)
            role = AssistantPrefs.normalizeRole(prefs.getString(AssistantPrefs.KEY_PREFERRED_ROLE, role))
            localSide = prefs.getString(AssistantPrefs.KEY_LOCAL_SIDE, localSide) ?: localSide
            selectedEnemies = AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_MANUAL_ENEMIES, "").orEmpty())
            selectedAllies = AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_MANUAL_ALLIES, "").orEmpty())
            delay(1000L)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Mint, background = Bg, surface = Panel)) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    val labels = listOf("Bosh sahifa", "Draft", "Build", "Baza")
                    val icons = listOf(Icons.Default.Home, Icons.Default.Groups, Icons.Default.ShoppingBag, Icons.Default.Storage)
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    0 -> HomeScreen(
                        overlayGranted = overlayGranted,
                        captureActive = captureActive,
                        aiReady = aiReady,
                        aiBusy = aiBusy,
                        aiStatus = aiStatus,
                        captureStatus = captureStatus,
                        frameInfo = frameInfo,
                        role = role,
                        localSide = localSide,
                        snapshot = database.snapshot,
                        patch = database.patch,
                        heroCount = database.heroes.size,
                        itemCount = database.items.size,
                        onRole = {
                            role = it
                            prefs.edit().putString(AssistantPrefs.KEY_PREFERRED_ROLE, it).apply()
                        },
                        onSide = {
                            localSide = it
                            prefs.edit().putString(AssistantPrefs.KEY_LOCAL_SIDE, it).apply()
                        },
                        onOverlay = {
                            if (Settings.canDrawOverlays(context)) {
                                ContextCompat.startForegroundService(context, Intent(context, FloatingAssistantService::class.java))
                                Toast.makeText(context, "Suzuvchi panel yoqildi", Toast.LENGTH_SHORT).show()
                            } else {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                            }
                        },
                        onCapture = onStartCapture,
                        onRetryAi = { triggerAiPrepare() },
                        onLaunchMlbb = {
                            if (Settings.canDrawOverlays(context)) {
                                ContextCompat.startForegroundService(context, Intent(context, FloatingAssistantService::class.java))
                            }
                            launchMlbb(context)
                        },
                        onDraft = { tab = 1 }
                    )
                    1 -> DraftScreen(
                        db = database,
                        enemies = selectedEnemies,
                        allies = selectedAllies,
                        detectedOcr = detectedOcr,
                        ocrPhase = ocrPhase,
                        captureStatus = captureStatus,
                        frameInfo = frameInfo,
                        ocrText = ocrText,
                        aiReady = aiReady,
                        aiStatus = aiStatus,
                        leftVision = leftVision,
                        rightVision = rightVision,
                        localSide = localSide,
                        role = role,
                        onSide = {
                            localSide = it
                            prefs.edit().putString(AssistantPrefs.KEY_LOCAL_SIDE, it).apply()
                        },
                        onRole = {
                            role = it
                            prefs.edit().putString(AssistantPrefs.KEY_PREFERRED_ROLE, it).apply()
                        },
                        onEnemies = {
                            selectedEnemies = it
                            prefs.edit().putString(AssistantPrefs.KEY_MANUAL_ENEMIES, AssistantPrefs.encodeNameSet(it)).apply()
                        },
                        onAllies = {
                            selectedAllies = it
                            prefs.edit().putString(AssistantPrefs.KEY_MANUAL_ALLIES, AssistantPrefs.encodeNameSet(it)).apply()
                        },
                        onResetDraft = {
                            AssistantPrefs.clearDraftState(context)
                            selectedEnemies = emptySet()
                            selectedAllies = emptySet()
                        },
                        onOpenBuild = { pickedHero ->
                            hero = pickedHero
                            prefs.edit().putString(AssistantPrefs.KEY_SELECTED_HERO, pickedHero).apply()
                            tab = 2
                        }
                    )
                    2 -> BuildScreen(
                        db = database,
                        hero = hero,
                        role = role,
                        enemies = AssistantPrefs.mergedEnemies(context, 0.55f).ifEmpty { selectedEnemies },
                        onHero = {
                            hero = it
                            prefs.edit().putString(AssistantPrefs.KEY_SELECTED_HERO, it).apply()
                        },
                        onRole = {
                            role = it
                            prefs.edit().putString(AssistantPrefs.KEY_PREFERRED_ROLE, it).apply()
                        }
                    )
                    else -> DataScreen(
                        db = database,
                        status = updateStatus,
                        updating = updating,
                        aiReady = aiReady,
                        aiStatus = aiStatus,
                        onUpdate = {
                            if (!updating) {
                                updating = true
                                scope.launch {
                                    updateStatus = try {
                                        withContext(Dispatchers.IO) { MlbbDatabase.update(context) }
                                    } catch (e: Exception) {
                                        "Yangilash bajarilmadi: ${e.message ?: "internet yoki manba xatosi"}. Eski offline baza saqlanib qoldi."
                                    }
                                    database = withContext(Dispatchers.IO) { MlbbDatabase.load(context) }
                                    updating = false
                                }
                            }
                        },
                        onRetryAi = { triggerAiPrepare() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
private fun Header(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(subtitle, color = Color.LightGray, fontSize = 12.sp)
    }
}

@Composable
private fun CardPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Mint, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            content()
        }
    }
}

@Composable
private fun StatusBadge(ok: Boolean, label: String) {
    val bg = if (ok) Color(0xFF123C35) else Color(0xFF3B2C16)
    val fg = if (ok) Mint else Gold
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RoleChipRow(selectedRole: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AssistantPrefs.ALL_ROLES.forEach { value ->
            FilterChip(
                selected = selectedRole == value,
                onClick = { onSelect(value) },
                label = { Text(value, fontSize = 11.sp) }
            )
        }
    }
}

@Composable
private fun HomeScreen(
    overlayGranted: Boolean,
    captureActive: Boolean,
    aiReady: Boolean,
    aiBusy: Boolean,
    aiStatus: String,
    captureStatus: String,
    frameInfo: String,
    role: String,
    localSide: String,
    snapshot: String,
    patch: String,
    heroCount: Int,
    itemCount: Int,
    onRole: (String) -> Unit,
    onSide: (String) -> Unit,
    onOverlay: () -> Unit,
    onCapture: () -> Unit,
    onRetryAi: () -> Unit,
    onLaunchMlbb: () -> Unit,
    onDraft: () -> Unit
) {
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painter = painterResource(R.drawable.mlbb_logo),
                contentDescription = "MLBB Assistant logo",
                modifier = Modifier.size(68.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("MLBB ASSISTANT v1.3", color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, fontSize = 12.sp)
                Text("Ranked Draft & Build AI", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("$heroCount hero • $itemCount item • Patch $patch ($snapshot)", color = Color.LightGray, fontSize = 11.sp)
            }
        }

        CardPanel("1. Tezkor tayyorgarlik") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Suzuvchi panel (Overlay)", color = Color.White, fontSize = 13.sp)
                StatusBadge(overlayGranted, if (overlayGranted) "TAYYOR" else "RUXSAT KERAK")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Ekran tahlili (Capture)", color = Color.White, fontSize = 13.sp)
                StatusBadge(captureActive, if (captureActive) "FAOL" else "O‘CHIQ")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Portret AI (6.6 MB)", color = Color.White, fontSize = 13.sp)
                StatusBadge(aiReady, if (aiReady) "TAYYOR" else if (aiBusy) "YUKLANMOQDA" else "KUTILMOQDA")
            }
            Text(aiStatus, color = if (aiReady) Mint else Gold, fontSize = 11.sp)
            if (frameInfo.isNotBlank()) {
                Text("Kadr: $frameInfo", color = Color.LightGray, fontSize = 11.sp)
            }
            if (captureStatus.isNotBlank()) {
                Text(captureStatus, color = if (captureStatus.contains("XATO")) Danger else Color.LightGray, fontSize = 11.sp)
            }
        }

        CardPanel("2. Lina va jamoa tomoni") {
            RoleChipRow(role, onRole)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = localSide == AssistantPrefs.SIDE_LEFT, onClick = { onSide(AssistantPrefs.SIDE_LEFT) }, label = { Text("Chap = biz") })
                FilterChip(selected = localSide == AssistantPrefs.SIDE_RIGHT, onClick = { onSide(AssistantPrefs.SIDE_RIGHT) }, label = { Text("O‘ng = biz") })
            }
        }

        Button(onClick = onOverlay, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PictureInPictureAlt, null)
            Spacer(Modifier.width(8.dp))
            Text(if (overlayGranted) "Suzuvchi panelni yoqish" else "Overlay ruxsatini berish")
        }
        Button(
            onClick = onCapture,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
        ) {
            Icon(Icons.Default.ScreenShare, null)
            Spacer(Modifier.width(8.dp))
            Text(if (captureActive) "Ekran tahlilini qayta boshlash" else "Ekranni tanishni boshlash")
        }
        if (!aiReady) {
            OutlinedButton(onClick = onRetryAi, enabled = !aiBusy, modifier = Modifier.fillMaxWidth()) {
                if (aiBusy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Download, null)
                Spacer(Modifier.width(8.dp))
                Text(if (aiBusy) "AI modeli yuklanmoqda..." else "Portret AI modelini yuklash / qayta urinish")
            }
        }
        Button(
            onClick = onLaunchMlbb,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
        ) {
            Icon(Icons.Default.SportsEsports, null)
            Spacer(Modifier.width(8.dp))
            Text("Mobile Legends ni ochish")
        }
        OutlinedButton(onClick = onDraft, modifier = Modifier.fillMaxWidth()) {
            Text("Qo‘lda Draft / Counter ko‘rish")
        }

        CardPanel("Ishlash tartibi (Ranked)") {
            Text(
                "1. Yuqorida Overlay va Ekran tahlilini yoqing.\n" +
                    "2. Portret AI «TAYYOR» bo‘lishini kuting (1 marta 6.6 MB).\n" +
                    "3. «Mobile Legends ni ochish» ni bosing va Ranked ga kiring.\n" +
                    "4. Ekran avtomatik landscape ga moslashadi va suzuvchi panelda ★ TOP / ▲ KUCHLI ishora bilan counter-pick + Early/Mid/Late itemlarni ko‘rsatadi.",
                color = Color.LightGray,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun DraftScreen(
    db: MlbbDatabase,
    enemies: Set<String>,
    allies: Set<String>,
    detectedOcr: List<String>,
    ocrPhase: String,
    captureStatus: String,
    frameInfo: String,
    ocrText: String,
    aiReady: Boolean,
    aiStatus: String,
    leftVision: List<Pair<String, Float>>,
    rightVision: List<Pair<String, Float>>,
    localSide: String,
    role: String,
    onSide: (String) -> Unit,
    onRole: (String) -> Unit,
    onEnemies: (Set<String>) -> Unit,
    onAllies: (Set<String>) -> Unit,
    onResetDraft: () -> Unit,
    onOpenBuild: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var targetTeam by remember { mutableStateOf("Raqib") }
    val allyAi = if (localSide == AssistantPrefs.SIDE_LEFT) leftVision else rightVision
    val enemyAi = if (localSide == AssistantPrefs.SIDE_LEFT) rightVision else leftVision

    val effectiveEnemies = (enemies + enemyAi.map { it.first }.filter { it !in allies }).take(5).toSet()
    val effectiveAllies = (allies + allyAi.map { it.first }.filter { it !in enemies }).take(5).toSet()
    val threats = remember(db, effectiveEnemies) { db.analyzeThreats(effectiveEnemies) }
    val recommendations = remember(db, effectiveEnemies, effectiveAllies, role) {
        db.recommend(effectiveEnemies, effectiveAllies, role, limit = 6)
    }

    ScreenColumn {
        Header("Draft va Counter-pick", "Barcha 5 lina bo‘yicha aqlli counter va meta tavsiyalar.")

        CardPanel("Siz o‘ynaydigan lina") {
            RoleChipRow(role, onRole)
        }

        CardPanel("Jonli AI va ekran holati") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("AI holati", color = Color.LightGray, fontSize = 12.sp)
                StatusBadge(aiReady, if (aiReady) "TAYYOR" else "TAYYOR EMAS")
            }
            Text(aiStatus, color = if (aiReady) Mint else Gold, fontSize = 11.sp)
            Text(captureStatus, color = if (captureStatus.contains("XATO")) Danger else Color.White, fontSize = 11.sp)
            if (frameInfo.isNotBlank()) Text("Diagnostika: $frameInfo", color = Sky, fontSize = 11.sp)
            if (ocrPhase.isNotBlank()) Text("Bosqich: $ocrPhase", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = localSide == AssistantPrefs.SIDE_LEFT, onClick = { onSide(AssistantPrefs.SIDE_LEFT) }, label = { Text("Chap = biz") })
                FilterChip(selected = localSide == AssistantPrefs.SIDE_RIGHT, onClick = { onSide(AssistantPrefs.SIDE_RIGHT) }, label = { Text("O‘ng = biz") })
            }
            Text(
                "AI Biz: " + allyAi.joinToString { "${it.first} ${(it.second * 100).toInt()}%" }.ifBlank { "aniqlanmadi" },
                color = Mint, fontSize = 11.sp
            )
            Text(
                "AI Raqib: " + enemyAi.joinToString { "${it.first} ${(it.second * 100).toInt()}%" }.ifBlank { "aniqlanmadi" },
                color = Danger, fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        onAllies(allyAi.map { it.first }.filter { db.findHero(it) != null }.take(5).toSet())
                        onEnemies(enemyAi.map { it.first }.filter { db.findHero(it) != null }.take(5).toSet())
                    },
                    enabled = allyAi.isNotEmpty() || enemyAi.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) { Text("AI ni qo‘llash", fontSize = 12.sp) }
                OutlinedButton(onClick = onResetDraft, modifier = Modifier.weight(1f)) {
                    Text("Tozalash", fontSize = 12.sp)
                }
            }
            if (detectedOcr.isNotEmpty()) {
                Text("OCR hero: ${detectedOcr.joinToString()}", color = Gold, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onEnemies((enemies + detectedOcr.filter { db.findHero(it) != null }).take(5).toSet()) }, modifier = Modifier.weight(1f)) {
                        Text("+ Raqib (OCR)", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { onAllies((allies + detectedOcr.filter { db.findHero(it) != null }).take(5).toSet()) }, modifier = Modifier.weight(1f)) {
                        Text("+ Biz (OCR)", fontSize = 11.sp)
                    }
                }
            }
            if (ocrText.isNotBlank()) {
                Text("OCR: ${ocrText.take(140)}", color = Color.Gray, fontSize = 10.sp)
            }
        }

        CardPanel(if (effectiveEnemies.isEmpty()) "Meta tavsiyalar (${AssistantPrefs.roleShortLabel(role)})" else "Tavsiya qilingan Counter-picklar") {
            Text(
                "Raqib (${effectiveEnemies.size}/5): ${effectiveEnemies.joinToString().ifBlank { "tanlanmagan" }}",
                color = Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            if (threats.tags.isNotEmpty()) {
                Text("⚠ Xavf belgilari: ${threats.tags.joinToString(" • ")}", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            recommendations.forEach { item ->
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelAlt)
                        .clickable { onOpenBuild(item.hero.name) }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${item.badge} ${item.hero.name}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        val metaLabel = item.hero.meta?.let { "${it.tier} • ${String.format(java.util.Locale.US, "%.1f", it.winRate)}%" } ?: "${item.score} ball"
                        Text(metaLabel, color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text((item.hero.lanes + item.hero.roles).distinct().joinToString(" • "), color = Color.LightGray, fontSize = 11.sp)
                    if (item.reasons.isNotEmpty()) {
                        Text(item.reasons.joinToString(" • "), color = Gold, fontSize = 11.sp)
                    }
                    Text("Build va itemlarni ko‘rish uchun bosing →", color = Sky, fontSize = 10.sp)
                }
            }
        }

        CardPanel("Qo‘lda qahramon belgilash (Overlay bilan sinxron)") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = targetTeam == "Raqib", onClick = { targetTeam = "Raqib" }, label = { Text("Raqib (${enemies.size}/5)") })
                FilterChip(selected = targetTeam == "Biz", onClick = { targetTeam = "Biz" }, label = { Text("Biz (${allies.size}/5)") })
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Hero qidirish") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(Modifier.fillMaxWidth().height(250.dp)) {
                items(db.heroes.filter { it.name.contains(query, true) }, key = { it.id }) { h ->
                    val selected = if (targetTeam == "Raqib") h.name in enemies else h.name in allies
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (targetTeam == "Raqib") {
                                onEnemies(if (selected) enemies - h.name else if (enemies.size < 5) enemies + h.name else enemies)
                            } else {
                                onAllies(if (selected) allies - h.name else if (allies.size < 5) allies + h.name else allies)
                            }
                        }.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = {
                                if (targetTeam == "Raqib") onEnemies(if (it && enemies.size < 5) enemies + h.name else enemies - h.name)
                                else onAllies(if (it && allies.size < 5) allies + h.name else allies - h.name)
                            }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(h.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text((h.roles + h.lanes).distinct().joinToString(" • "), color = Color.LightGray, fontSize = 11.sp)
                        }
                        h.meta?.let { m ->
                            Text(m.tier, color = if (m.tier == "S+") Gold else Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildScreen(
    db: MlbbDatabase,
    hero: String,
    role: String,
    enemies: Set<String>,
    onHero: (String) -> Unit,
    onRole: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedHero = db.findHero(hero) ?: db.heroes.first()
    val plan = remember(db, enemies, selectedHero.name, role) {
        db.recommendBuildPlan(enemies, selectedHero.name, role)
    }
    val emblem = remember(db, role, selectedHero.name) { db.emblemFor(role, selectedHero.name) }
    val talents = remember(db, role, selectedHero.name) { db.talentsFor(role, selectedHero.name) }

    ScreenColumn {
        Header("Build: Early → Mid → Late", "O‘yin boshida va oxirida nima yig‘ish kerakligini ko‘ring.")

        CardPanel("Qahramon va lina") {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = selectedHero.name,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Qahramon") },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    db.heroes.forEach { h ->
                        DropdownMenuItem(text = { Text("${h.name} (${h.lanes.joinToString()})") }, onClick = { onHero(h.name); expanded = false })
                    }
                }
            }
            Text((selectedHero.roles + selectedHero.lanes + listOf(selectedHero.damageType)).filter { it.isNotBlank() }.distinct().joinToString(" • "), color = Color.LightGray, fontSize = 12.sp)
            RoleChipRow(role, onRole)
            Text("Raqiblar: ${enemies.joinToString().ifBlank { "hali tanlanmagan (umumiy optimal build)" }}", color = if (enemies.isNotEmpty()) Danger else Color.LightGray, fontSize = 11.sp)
            if (plan.threats.tags.isNotEmpty()) {
                Text("⚠ Hisobga olindi: ${plan.threats.tags.joinToString(" • ")}", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            plan.notes.forEach { note ->
                Text("💡 $note", color = Mint, fontSize = 11.sp)
            }
        }

        StageItemsCard("🥾 Oyoq kiyim (1-chi)", listOfNotNull(plan.boots), Gold)
        StageItemsCard("🟡 Boshlanish (Early game)", plan.early, Gold)
        StageItemsCard("🟣 O‘rta bosqich (Mid game)", plan.mid, Accent)
        StageItemsCard("🔵 Oxiri (Late game)", plan.late, Sky)

        CardPanel("Emblem va 3 ta talent") {
            Text("${emblem.name} Emblem — ${emblem.role}", color = Color.White, fontWeight = FontWeight.Bold)
            Text(emblem.description, color = Color.LightGray, fontSize = 12.sp)
            talents.forEachIndexed { i, talent ->
                Text("${i + 1}-talent: ${talent.name}", color = Mint, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(talent.description, color = Color.White, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StageItemsCard(title: String, items: List<MlbbItem>, accent: Color) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (items.isEmpty()) {
                Text("—", color = Color.LightGray)
            } else {
                items.forEach { item ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(PanelAlt).padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${item.price} gold", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (item.summary.isNotBlank()) Text(item.summary, color = Mint, fontSize = 11.sp)
                        if (item.bonus.isNotBlank()) Text(item.bonus, color = Color.LightGray, fontSize = 11.sp)
                        if (item.passive.isNotBlank()) Text(item.passive.take(160), color = Color.Gray, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DataScreen(
    db: MlbbDatabase,
    status: String,
    updating: Boolean,
    aiReady: Boolean,
    aiStatus: String,
    onUpdate: () -> Unit,
    onRetryAi: () -> Unit
) {
    ScreenColumn {
        Header("Baza va AI modeli", "Offline ishlaydi — internet faqat yangilash va birinchi AI yuklash uchun kerak.")
        CardPanel("O‘rnatilgan ma’lumotlar") {
            Text("Qahramonlar: ${db.heroes.size} (meta tier va WR bilan)", color = Color.White)
            Text("Itemlar: ${db.items.size}", color = Color.White)
            Text("Emblemlar: ${db.emblems.size} • Talentlar: ${db.talents.size}", color = Color.White)
            Text("Snapshot: ${db.snapshot} • Patch: ${db.patch}", color = Mint, fontSize = 12.sp)
        }
        CardPanel("Portret AI modeli (ONNX)") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SHAYYZ MobileNetV3-Small", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                StatusBadge(aiReady, if (aiReady) "TAYYOR" else "YUKLANMAGAN")
            }
            Text(aiStatus, color = Color.LightGray, fontSize = 11.sp)
            Text("Telefonda local ishlaydi, rasmlar hech qayerga yuborilmaydi. Litsenziya: CC BY 4.0 (Aung Min Khant).", color = Color.Gray, fontSize = 10.sp)
            OutlinedButton(onClick = onRetryAi, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text("AI modelini tekshirish / yuklash")
            }
        }
        CardPanel("Meta bazani yangilash") {
            Text(status, color = Color.White, fontSize = 12.sp)
            Button(onClick = onUpdate, enabled = !updating, modifier = Modifier.fillMaxWidth()) {
                if (updating) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Sync, null)
                Spacer(Modifier.width(8.dp))
                Text(if (updating) "Tekshirilmoqda..." else "Yangilanishni tekshirish")
            }
        }
        CardPanel("Eslatma") {
            Text(
                "Bu mustaqil yordamchi ilova (Moonton bilan rasmiy aloqasi yo‘q). O‘yin fayllarini o‘zgartirmaydi, xotirani o‘qimaydi va avtomatik bosmaydi — faqat ekrandagi draft va build tavsiyalarini ko‘rsatadi.",
                color = Gold,
                fontSize = 11.sp
            )
        }
    }
}
