package com.mlbbassistant

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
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
private val Accent = Color(0xFF8B6CFF)
private val Mint = Color(0xFF4DE0C1)

class MainActivity : ComponentActivity() {
    private lateinit var captureLauncher: ActivityResultLauncher<Intent>
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val service = Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", result.resultCode).putExtra("data", result.data)
                ContextCompat.startForegroundService(this, service)
            }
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

@Composable
fun AssistantApp(onStartCapture: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var database by remember { mutableStateOf(MlbbDatabase.load(context)) }
    var tab by remember { mutableIntStateOf(0) }
    var selectedEnemies by remember { mutableStateOf(setOf<String>()) }
    var selectedAllies by remember { mutableStateOf(setOf<String>()) }
    var role by remember { mutableStateOf("Tank / Roam") }
    var hero by remember { mutableStateOf("Tigreal") }
    var stage by remember { mutableStateOf("Early game") }
    var updateStatus by remember { mutableStateOf("Offline baza tayyor") }
    var updating by remember { mutableStateOf(false) }
    var detected by remember { mutableStateOf(emptyList<String>()) }
    var captureStatus by remember { mutableStateOf("Ekran tahlili hali boshlanmagan") }
    var ocrText by remember { mutableStateOf("") }
    var aiStatus by remember { mutableStateOf("Portret AI hali tayyor emas") }
    var leftVision by remember { mutableStateOf(emptyList<String>()) }
    var rightVision by remember { mutableStateOf(emptyList<String>()) }
    var localSide by remember { mutableStateOf("Chap") }

    LaunchedEffect(Unit) {
        while (true) {
            val names = context.getSharedPreferences("capture_state", 0).getString("detected", "").orEmpty()
            detected = names.split(",").map { it.trim() }.filter { it.isNotBlank() }
            captureStatus = context.getSharedPreferences("capture_state", 0).getString("status", "Ekran tahlili hali boshlanmagan").orEmpty()
            ocrText = context.getSharedPreferences("capture_state", 0).getString("ocr_text", "").orEmpty()
            aiStatus = context.getSharedPreferences("capture_state", 0).getString("ai_status", "Portret AI hali tayyor emas").orEmpty()
            leftVision = context.getSharedPreferences("capture_state", 0).getString("vision_left", "").orEmpty().split(",").filter { it.contains("|") }
            rightVision = context.getSharedPreferences("capture_state", 0).getString("vision_right", "").orEmpty().split(",").filter { it.contains("|") }
            delay(1200)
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
                        NavigationBarItem(selected = tab == index, onClick = { tab = index },
                            icon = { Icon(icons[index], contentDescription = label) }, label = { Text(label, fontSize = 10.sp) })
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    0 -> HomeScreen(
                        onDraft = { tab = 1 },
                        onOverlay = {
                            if (Settings.canDrawOverlays(context)) {
                                ContextCompat.startForegroundService(context, Intent(context, FloatingAssistantService::class.java))
                            } else context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                        },
                        onCapture = onStartCapture,
                        snapshot = database.snapshot,
                        heroCount = database.heroes.size,
                        itemCount = database.items.size
                    )
                    1 -> DraftScreen(database, selectedEnemies, selectedAllies, detected, captureStatus, ocrText, aiStatus, leftVision, rightVision, localSide, role,
                        onSide = { localSide = it; context.getSharedPreferences("capture_state", 0).edit().putString("local_side", it).apply() }, onRole = { role = it; context.getSharedPreferences("capture_state", 0).edit().putString("preferred_role", it).apply() }, onEnemies = { selectedEnemies = it }, onAllies = { selectedAllies = it })
                    2 -> BuildScreen(database, hero, stage, role, selectedEnemies,
                        onHero = { hero = it }, onStage = { stage = it }, onRole = { role = it })
                    else -> DataScreen(database, updateStatus, updating, onUpdate = {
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
                    })
                }
            }
        }
    }
}

@Composable
private fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp), content = content)
}
@Composable
private fun Header(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(subtitle, color = Color.LightGray, fontSize = 12.sp)
    }
}
@Composable
private fun CardPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, color = Mint, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            content()
        }
    }
}
@Composable
private fun HomeScreen(onDraft: () -> Unit, onOverlay: () -> Unit, onCapture: () -> Unit, snapshot: String, heroCount: Int, itemCount: Int) {
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painter = painterResource(R.drawable.mlbb_logo), contentDescription = "MLBB Assistant logo",
                modifier = Modifier.size(76.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("MLBB ASSISTANT", color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Ranked strategiya yordamchisi", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Draft • Counter-pick • Build", color = Color.LightGray, fontSize = 11.sp)
            }
        }
        CardPanel("Mahalliy baza tayyor") {
            Text("$heroCount qahramon • $itemCount item • emblem va talentlar", color = Color.White)
            Text("Ma’lumot snapshot: $snapshot", color = Color.LightGray, fontSize = 12.sp)
        }
        Button(onClick = onOverlay, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PictureInPictureAlt, null); Spacer(Modifier.width(8.dp)); Text("Suzuvchi panelni yoqish")
        }
        Button(onClick = onCapture, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
            Icon(Icons.Default.ScreenShare, null); Spacer(Modifier.width(8.dp)); Text("Ekranni tanishni boshlash")
        }
        Button(onClick = onDraft, modifier = Modifier.fillMaxWidth()) { Text("Draft tahliliga o‘tish") }
        CardPanel("Ishlash tartibi") {
            Text("1. Ekran tahliliga ruxsat bering.\n2. Draft sahifasida raqib va ittifoqchi picklarini belgilang.\n3. Counter-pick hisoblash tugmasini bosing.\n4. Build bo‘limida hero, o‘yin bosqichi, item va 3 talentni ko‘ring.", color = Color.White)
            Text("Portret AI modeli birinchi ekran tahlilida internet orqali yuklanadi; yuklangach portret tahlili telefonda offline ishlaydi. Draft bo‘limida model holati va topilgan jamoalarni ko‘rasiz. Ekran slotlari hali telefoningizdagi draft ko‘rinishiga moslab tekshirilishi kerak.", color = Color(0xFFFFD38A), fontSize = 12.sp)
        }
    }
}

@Composable
private fun DraftScreen(
    db: MlbbDatabase, enemies: Set<String>, allies: Set<String>, detected: List<String>, captureStatus: String, ocrText: String,
    aiStatus: String, leftVision: List<String>, rightVision: List<String>, localSide: String, role: String,
    onSide: (String) -> Unit, onRole: (String) -> Unit, onEnemies: (Set<String>) -> Unit, onAllies: (Set<String>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var targetTeam by remember { mutableStateOf("Raqib") }
    var analyzed by remember { mutableStateOf(false) }
    val recommendations = remember(enemies, allies, role, analyzed) { if (analyzed) db.recommend(enemies, allies, role) else emptyList() }
    ScreenColumn {
        Header("Draft va counter-pick", "Raqib va o‘z jamoangiz tanlovlarini belgilang.")
        CardPanel("Siz o‘ynaydigan rol") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Tank / Roam", "Mage / Mid").forEach { value ->
                    FilterChip(selected = role == value, onClick = { onRole(value); analyzed = false }, label = { Text(value) })
                }
            }
        }
        CardPanel("Ekran tahlili holati") {
            Text(captureStatus, color = if (captureStatus.contains("XATO")) Color(0xFFFF8A80) else Mint)
            Text("OCR o‘qigan matn: " + if (ocrText.isBlank()) "Hozircha matn olinmagan" else ocrText, color = Color.LightGray, fontSize = 11.sp)
            Text("OCR faqat ko‘rinadigan yozuvni o‘qiydi. Portret va jamoa tomonini avtomatik aniqlash hali qo‘shilmagan.", color = Color(0xFFFFD38A), fontSize = 11.sp)
        }
        CardPanel("Offline portret AI va 5 ga 5") {
            Text(aiStatus, color = if (aiStatus.contains("xato", true) || aiStatus.contains("tayyor emas")) Color(0xFFFFD38A) else Mint, fontSize = 12.sp)
            Text("AI modeli birinchi ishga tushishda internet orqali taxminan 47 MB yuklanadi. Keyingi tahlil telefonda offline bajariladi.", color = Color.LightGray, fontSize = 11.sp)
            Text("Qaysi tomon sizning jamoangiz?", color = Color.White, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = localSide == "Chap", onClick = { onSide("Chap") }, label = { Text("Chap = biz") })
                FilterChip(selected = localSide == "O‘ng", onClick = { onSide("O‘ng") }, label = { Text("O‘ng = biz") })
            }
            val allyCandidates = if (localSide == "Chap") leftVision else rightVision
            val enemyCandidates = if (localSide == "Chap") rightVision else leftVision
            Text("Bizning tomon: " + allyCandidates.joinToString { it.substringBefore("|") }.ifBlank { "aniqlanmadi" }, color = Mint, fontSize = 12.sp)
            Text("Raqib tomon: " + enemyCandidates.joinToString { it.substringBefore("|") }.ifBlank { "aniqlanmadi" }, color = Color.White, fontSize = 12.sp)
            Button(onClick = {
                val allyNames = allyCandidates.map { it.substringBefore("|") }.filter { n -> db.heroes.any { it.name.equals(n, true) } }.toSet()
                val enemyNames = enemyCandidates.map { it.substringBefore("|") }.filter { n -> db.heroes.any { it.name.equals(n, true) } }.toSet()
                onAllies(allyNames.take(5).toSet())
                onEnemies(enemyNames.take(5).toSet())
            }, enabled = allyCandidates.isNotEmpty() || enemyCandidates.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("AI topgan 5 ga 5 ni Draftga qo‘llash")
            }
            Text("Eslatma: hozirgi avtomatik slot joylashuvi ekran chetlaridagi 5 tadan vertikal katakni taxmin qiladi. O‘yin interfeysi joylashuvi boshqacha bo‘lsa, natija xato bo‘lishi mumkin; past ishonchli portretlar chiqarib tashlanadi.", color = Color(0xFFFFD38A), fontSize = 11.sp)
        }
        CardPanel("OCR orqali aniqlangan qahramonlar") {
            Text(if (detected.isEmpty()) "Hozircha hero nomlari topilmadi." else detected.joinToString(", "), color = Color.White)
            if (detected.isNotEmpty()) {
                Text("OCR nomni topdi, lekin jamoa tomonini koordinatalardan ishonchli ajratmaydi. Noto‘g‘ri raqib deb belgilamaslik uchun tasdiqlang.", color = Color(0xFFFFD38A), fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onEnemies((enemies + detected.filter { name -> db.heroes.any { it.name.equals(name, true) } }).take(5).toSet()); analyzed = false }, modifier = Modifier.weight(1f)) {
                        Text("Raqibga qo‘shish")
                    }
                    Button(onClick = { onAllies((allies + detected.filter { name -> db.heroes.any { it.name.equals(name, true) } }).take(5).toSet()); analyzed = false }, modifier = Modifier.weight(1f)) {
                        Text("Bizga qo‘shish")
                    }
                }
            }
        }
        CardPanel("Qahramon tanlash") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = targetTeam == "Raqib", onClick = { targetTeam = "Raqib" }, label = { Text("Raqib") })
                FilterChip(selected = targetTeam == "Biz", onClick = { targetTeam = "Biz" }, label = { Text("Bizning jamoa") })
            }
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Hero qidirish") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Raqib: ${enemies.size}/5   •   Biz: ${allies.size}/5", color = Mint)
            LazyColumn(Modifier.fillMaxWidth().height(260.dp)) {
                items(db.heroes.filter { it.name.contains(query, true) }, key = { it.id }) { h ->
                    val selected = if (targetTeam == "Raqib") h.name in enemies else h.name in allies
                    Row(Modifier.fillMaxWidth().clickable {
                        if (targetTeam == "Raqib") onEnemies(if (selected) enemies - h.name else if (enemies.size < 5) enemies + h.name else enemies)
                        else onAllies(if (selected) allies - h.name else if (allies.size < 5) allies + h.name else allies)
                        analyzed = false
                    }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = selected, onCheckedChange = {
                            if (targetTeam == "Raqib") onEnemies(if (it && enemies.size < 5) enemies + h.name else enemies - h.name)
                            else onAllies(if (it && allies.size < 5) allies + h.name else allies - h.name)
                            analyzed = false
                        })
                        Column {
                            Text(h.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text((h.roles + h.lanes).distinct().joinToString(" • "), color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                }
            }
            Button(onClick = { analyzed = true }, enabled = enemies.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Counter-pick hisoblash") }
        }
        if (analyzed) {
            CardPanel("Tavsiya qilingan qahramonlar") {
                if (recommendations.isEmpty()) Text("Tahlil uchun raqib picklarini kiriting.", color = Color.White)
                recommendations.forEachIndexed { index, item ->
                    Text("${index + 1}. ${item.hero.name} — ${item.score} ball", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(if (item.reasons.isEmpty()) "Aniq matchup aloqasi topilmadi; rol mosligi va qolgan tarkib asosida ko‘rib chiqing." else item.reasons.joinToString(" • "), color = Color.LightGray, fontSize = 12.sp)
                    Text("Matchup dalillari: ${item.evidence}. Ball g‘alaba foizi emas.", color = Color(0xFFFFD38A), fontSize = 11.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildScreen(db: MlbbDatabase, hero: String, stage: String, role: String, enemies: Set<String>,
                        onHero: (String) -> Unit, onStage: (String) -> Unit, onRole: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedHero = db.heroes.firstOrNull { it.name == hero } ?: db.heroes.first()
    val items = remember(db, enemies, stage, hero) { db.recommendItems(enemies, stage, hero) }
    val emblem = db.emblemFor(role)
    val talents = db.talentsFor(role)
    ScreenColumn {
        Header("Build, item va Emblem", "O‘yin bosqichi va raqib tarkibiga mos tavsiyalar.")
        CardPanel("Qahramon") {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(value = hero, onValueChange = {}, readOnly = true, label = { Text("Qahramon") },
                    modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    db.heroes.forEach { h -> DropdownMenuItem(text = { Text(h.name) }, onClick = { onHero(h.name); expanded = false }) }
                }
            }
            Text((selectedHero.roles + selectedHero.lanes).distinct().joinToString(" • "), color = Color.LightGray, fontSize = 12.sp)
        }
        CardPanel("Rol va o‘yin bosqichi") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Tank / Roam", "Mage / Mid").forEach { value ->
                    FilterChip(selected = role == value, onClick = { onRole(value) }, label = { Text(value, fontSize = 11.sp) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Early game", "Mid game", "Late game").forEach { value ->
                    FilterChip(selected = stage == value, onClick = { onStage(value) }, label = { Text(value, fontSize = 10.sp) })
                }
            }
            Text("Raqib picklari: ${enemies.joinToString().ifBlank { "hali belgilanmagan" }}", color = Color.LightGray, fontSize = 11.sp)
        }
        CardPanel("Tavsiya etilgan itemlar") {
            if (items.isEmpty()) Text("Hozirgi tanlov uchun maxsus item filtri topilmadi. Bazadagi itemlarni qo‘lda tanlang.", color = Color.White)
            items.forEach { item ->
                Text("${item.name} • ${item.price} gold", color = Color.White, fontWeight = FontWeight.Bold)
                Text("${item.summary}. ${item.bonus}. ${item.passive}", color = Color.LightGray, fontSize = 11.sp)
            }
            Text("Bu itemlar tavsiya filtri; to‘liq professional build ketma-ketligi yoki jonli match statistikasi emas.", color = Color(0xFFFFD38A), fontSize = 11.sp)
        }
        CardPanel("Emblem va 3 ta talent") {
            Text("${emblem.name} Emblem — ${emblem.role}", color = Color.White, fontWeight = FontWeight.Bold)
            Text(emblem.description, color = Color.LightGray, fontSize = 12.sp)
            talents.forEachIndexed { i, talent ->
                Text("${i + 1}-talent: ${talent.name}", color = Mint, fontWeight = FontWeight.Bold)
                Text(talent.description, color = Color.White, fontSize = 12.sp)
            }
            Text("Bu avtomatik boshlang‘ich tavsiya. O‘yin ichidagi joriy patch va sizning build uslubingiz bilan solishtiring.", color = Color(0xFFFFD38A), fontSize = 11.sp)
        }
    }
}

@Composable
private fun DataScreen(db: MlbbDatabase, status: String, updating: Boolean, onUpdate: () -> Unit) {
    ScreenColumn {
        Header("Offline baza va yangilash", "Internet bo‘lmasa ham saqlangan ma’lumot ishlaydi.")
        CardPanel("O‘rnatilgan ma’lumotlar") {
            Text("Qahramonlar: ${db.heroes.size}", color = Color.White)
            Text("Itemlar: ${db.items.size}", color = Color.White)
            Text("Emblemlar: ${db.emblems.size}", color = Color.White)
            Text("Talentlar: ${db.talents.size}", color = Color.White)
            Text("Snapshot: ${db.snapshot} • Patch: ${db.patch}", color = Color.LightGray, fontSize = 12.sp)
        }
        CardPanel("Ma’lumotni yangilash") {
            Text(status, color = Color.White, fontSize = 12.sp)
            Button(onClick = onUpdate, enabled = !updating, modifier = Modifier.fillMaxWidth()) {
                if (updating) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Sync, null)
                Spacer(Modifier.width(8.dp)); Text(if (updating) "Tekshirilmoqda..." else "Yangilanishni tekshirish")
            }
            Text("Yangilash faqat yangi snapshot mavjud bo‘lsa fayllarni almashtiradi. Yuklash muvaffaqiyatsiz bo‘lsa oldingi offline baza saqlanadi.", color = Color.LightGray, fontSize = 11.sp)
        }
        CardPanel("Manba va cheklovlar") {
            Text("MLBBDex ma’lumotlari va MLBB Wiki asosidagi fan ma’lumotlar to‘plami. Moonton bilan rasmiy aloqasi yo‘q. Meta statistikasi snapshot sanasiga bog‘liq.", color = Color.White, fontSize = 12.sp)
            Text("Counter-pick faqat bazadagi counter/weak-against/synergy aloqalarini baholaydi. OCR esa faqat ekranda ko‘rinadigan matnni o‘qiydi; portretlarni alohida AI model bilan aniqlash hozircha yo‘q.", color = Color(0xFFFFD38A), fontSize = 12.sp)
        }
    }
}
