package com.mlbbassistant

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF0B1020)
private val Panel = Color(0xFF151D32)
private val Accent = Color(0xFF8B6CFF)
private val Mint = Color(0xFF4DE0C1)

data class Hero(
    val name: String,
    val role: String,
    val tags: Set<String>,
    val note: String
)

private val heroData = listOf(
    Hero("Tigreal", "Tank / Roam", setOf("engage", "crowd-control", "tank"), "Jamoani boshlash va dushmanlarni bir joyga yig‘ish."),
    Hero("Atlas", "Tank / Roam", setOf("engage", "crowd-control", "tank"), "Jamoaviy jangda bir nechta raqibni ushlash."),
    Hero("Diggie", "Support / Roam", setOf("anti-cc", "support", "save"), "Jamoani ayrim nazorat effektlaridan himoya qilish."),
    Hero("Valir", "Mage", setOf("anti-engage", "poke", "magic"), "Yaqinlashayotgan raqibni qaytarish va masofadan zarar."),
    Hero("Karrie", "Marksman", setOf("anti-tank", "true-damage", "damage"), "Chidamli tanklarga qarshi uzoq jangda foydali."),
    Hero("Baxia", "Tank / Jungle", setOf("anti-heal", "tank", "anti-sustain"), "Tiklanishga tayanadigan tarkiblarga qarshi bosim."),
    Hero("Lunox", "Mage", setOf("anti-tank", "magic", "burst"), "Sehrli zarar bilan chidamli raqiblarga tahdid."),
    Hero("Chou", "Fighter / Roam", setOf("pickoff", "mobility", "crowd-control"), "Muhim raqibni ajratib olish.")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AssistantApp() }
    }
}

@Composable
fun AssistantApp() {
    var tab by remember { mutableStateOf(0) }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            secondary = Mint,
            background = Bg,
            surface = Panel
        )
    ) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    val labels = listOf("Bosh sahifa", "Draft", "Build", "Ma’lumot")
                    val icons = listOf(Icons.Default.Home, Icons.Default.Groups, Icons.Default.ShoppingBag, Icons.Default.Info)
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
                    0 -> HomeScreen(onDraft = { tab = 1 })
                    1 -> DraftScreen()
                    2 -> BuildScreen()
                    else -> AboutScreen()
                }
            }
        }
    }
}

@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}

@Composable
fun Header(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(subtitle, color = Color.LightGray, fontSize = 13.sp)
    }
}

@Composable
fun PanelCard(title: String, body: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Mint, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            body()
        }
    }
}

@Composable
fun HomeScreen(onDraft: () -> Unit) {
    val context = LocalContext.current
    ScreenColumn {
        Text("MLBB ASSISTANT", color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Header("Aqlli strategik yordamchi", "v0.4.0 • Dastlabki ishlaydigan prototip")
        PanelCard("Xush kelibsiz!", {
            Text("O‘yin oldidan raqib tarkibini tahlil qiling, qahramon va build bo‘yicha tavsiya oling.", color = Color.White)
        })
        Button(onClick = {
            if (Settings.canDrawOverlays(context)) {
                context.startForegroundService(Intent(context, FloatingAssistantService::class.java))
            } else {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            }
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)) {
            Icon(Icons.Default.PictureInPictureAlt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("MLBB ustida yordamchi oynani yoqish")
        }
        Button(onClick = onDraft, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Groups, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Draft tahlilini boshlash")
        }
        PanelCard("Hozir mavjud", {
            FeatureLine("✓", "Qahramonlar bo‘yicha mahalliy namuna baza")
            FeatureLine("✓", "Raqib teglariga qarab tavsiya")
            FeatureLine("✓", "Item, emblem va talentlar uchun boshlang‘ich sahifalar")
            FeatureLine("!", "Haqiqiy MLBB statistikasi keyingi bazaga qo‘shiladi")
        })
        PanelCard("Ishlash tartibi", {
            Text("1. Raqib qahramonlarini belgilang.\n2. Tahlil tugmasini bosing.\n3. Tavsiya qilingan qahramonlarni ko‘ring.\n4. Build va emblemni moslang.", color = Color.White)
        })
    }
}

@Composable
fun FeatureLine(mark: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(mark, color = Mint, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
fun DraftScreen() {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var analyzed by remember { mutableStateOf(false) }
    ScreenColumn {
        Header("Draft tahlili", "Raqib jamoasidan ma’lum bo‘lgan qahramonlarni belgilang.")
        Text("Tanlangan: ${selected.size}/5", color = Mint)
        heroData.forEach { hero ->
            Row(
                Modifier.fillMaxWidth().background(Panel, MaterialTheme.shapes.medium)
                    .clickable {
                        selected = if (hero.name in selected) selected - hero.name
                        else if (selected.size < 5) selected + hero.name else selected
                        analyzed = false
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = hero.name in selected, onCheckedChange = {
                    selected = if (it && selected.size < 5) selected + hero.name else selected - hero.name
                    analyzed = false
                })
                Column(Modifier.weight(1f)) {
                    Text(hero.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(hero.role, color = Color.LightGray, fontSize = 12.sp)
                }
            }
        }
        Button(onClick = { analyzed = true }, modifier = Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()) {
            Text("Raqib tarkibini tahlil qilish")
        }
        if (analyzed) {
            val enemies = heroData.filter { it.name in selected }
            val enemyTags = enemies.flatMap { it.tags }.toSet()
            val recommendations = heroData.filter { it.name !in selected }.map { hero ->
                val score = hero.tags.intersect(enemyTags).size
                hero to score
            }.sortedByDescending { it.second }.take(3)
            PanelCard("Boshlang‘ich tavsiyalar", {
                Text("Bu prototipdagi teglar asosida hisoblangan. Hali to‘liq balans statistikasi emas.", color = Color.LightGray, fontSize = 12.sp)
                recommendations.forEachIndexed { i, pair ->
                    Text("${i + 1}. ${pair.first.name} — moslik balli: ${pair.second}", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(pair.first.note, color = Color.LightGray, fontSize = 12.sp)
                }
            })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildScreen() {
    var hero by remember { mutableStateOf("Karrie") }
    var stage by remember { mutableStateOf("Early game") }
    var emblem by remember { mutableStateOf("Marksman") }
    ScreenColumn {
        Header("Build va Emblem", "Qahramon, o‘yin bosqichi va uchta talentni sozlash.")
        PanelCard("Qahramon", {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(value = hero, onValueChange = {}, readOnly = true, label = { Text("Qahramon") }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    heroData.forEach { item ->
                        DropdownMenuItem(text = { Text(item.name) }, onClick = { hero = item.name; expanded = false })
                    }
                }
            }
        })
        PanelCard("O‘yin bosqichi", {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Early game", "Mid game", "Late game").forEach {
                    FilterChip(selected = stage == it, onClick = { stage = it }, label = { Text(it, fontSize = 10.sp) })
                }
            }
            Text("Tanlangan bosqich: $stage", color = Color.White)
        })
        PanelCard("Emblem va 3 ta talent", {
            var t1 by remember { mutableStateOf("Ruxsat / moslashuv") }
            var t2 by remember { mutableStateOf("Zarar / foyda") }
            var t3 by remember { mutableStateOf("Asosiy talent") }
            listOf("Emblem turi" to emblem).forEach { Text("${it.first}: ${it.second}", color = Color.White) }
            Text("1-talent: $t1", color = Color.White)
            Text("2-talent: $t2", color = Color.White)
            Text("3-talent: $t3", color = Color.White)
            Text("Hozircha sozlama namunasi. Keyingi bosqichda MLBB dagi aniq talent nomlari va mos kombinatsiyalar kiritiladi.", color = Color.LightGray, fontSize = 12.sp)
        })
        PanelCard("Build eslatmasi", {
            Text("$hero uchun $stage build ma’lumotlar bazasi hali to‘ldirilmoqda. Haqiqiy buyumlar va tartiblar tekshirilgan MLBB ma’lumotlari bilan qo‘shiladi.", color = Color.White)
        })
    }
}

@Composable
fun AboutScreen() {
    ScreenColumn {
        Header("Loyiha haqida", "MLBB Assistant v0.4.0")
        PanelCard("Offline ishlash", {
            Text("Ushbu dastlabki prototipning namuna qahramon ma’lumotlari ilova ichida saqlangan. Shu sababli Draft namoyishi internet talab qilmaydi.", color = Color.White)
        })
        PanelCard("Muhim eslatma", {
            Text("Hozircha bu to‘liq MLBB ma’lumotlar bazasi yoki real vaqt o‘yin tahlili emas. Keyingi versiyalarda qahramonlar, buyumlar, emblem talentlari va yangilanish mexanizmi tekshirilgan ma’lumotlar bilan kengaytiriladi.", color = Color.White)
        })
        Text("Mustaqil fan-loyiha. Mobile Legends: Bang Bang va uning qahramonlari tegishli huquq egalariga tegishli.", color = Color.LightGray, fontSize = 11.sp)
    }
}
