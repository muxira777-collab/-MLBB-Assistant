package com.mlbbassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class MlbbHero(
    val id: String, val name: String, val roles: List<String>, val lanes: List<String>,
    val specialties: List<String>, val skillsText: String, val counters: List<String>,
    val strongAgainst: List<String>, val weakAgainst: List<String>, val synergies: List<String>
)
data class MlbbItem(
    val id: String, val name: String, val category: String, val summary: String,
    val price: Int, val bonus: String, val passive: String, val bestFor: String
)
data class MlbbTalent(val name: String, val description: String, val tier: Int)
data class MlbbEmblem(val name: String, val role: String, val description: String, val bestFor: String)
data class HeroScore(val hero: MlbbHero, val score: Int, val reasons: List<String>, val evidence: Int)

class MlbbDatabase private constructor(
    val heroes: List<MlbbHero>, val items: List<MlbbItem>, val emblems: List<MlbbEmblem>,
    val talents: List<MlbbTalent>, val snapshot: String, val patch: String
) {
    fun recommend(enemyNames: Set<String>, allyNames: Set<String>, preferredRole: String): List<HeroScore> {
        val enemies = heroes.filter { it.name in enemyNames }
        val allies = heroes.filter { it.name in allyNames }
        if (enemies.isEmpty()) return emptyList()
        val enemyIds = enemies.map { it.id }.toSet()
        val allyIds = allies.map { it.id }.toSet()
        val role = preferredRole.lowercase()
        return heroes.filter { it.name !in enemyNames && it.name !in allyNames }.map { candidate ->
            var score = 0
            var evidence = 0
            val reasons = mutableListOf<String>()
            val direct = candidate.strongAgainst.filter { it in enemyIds }
            if (direct.isNotEmpty()) {
                score += direct.size * 5; evidence += direct.size
                reasons += "Kuchli qarshi turishi qayd etilgan: " + enemies.filter { it.id in direct }.joinToString { it.name }
            }
            val enemyWeak = enemies.filter { candidate.id in it.weakAgainst }
            if (enemyWeak.isNotEmpty()) {
                score += enemyWeak.size * 4; evidence += enemyWeak.size
                reasons += "Raqib bazasida zaif qarshi tanlov sifatida ko‘rsatilgan"
            }
            val directCounter = candidate.counters.filter { it in enemyIds }
            if (directCounter.isNotEmpty()) {
                score += directCounter.size * 3; evidence += directCounter.size
                reasons += "Counter aloqasi bazada mavjud"
            }
            val synergy = candidate.synergies.filter { it in allyIds }
            if (synergy.isNotEmpty()) {
                score += synergy.size * 3; evidence += synergy.size
                reasons += "Jamoangizdagi " + allies.filter { it.id in synergy }.joinToString { it.name } + " bilan sinergiya"
            }
            val roleMatch = when (role) {
                "mage", "mid", "mage / mid" -> candidate.roles.any { it.equals("Mage", true) } || candidate.lanes.any { it.contains("Mid", true) }
                "tank", "roam", "tank / roam" -> candidate.roles.any { it.equals("Tank", true) || it.equals("Support", true) } || candidate.lanes.any { it.contains("Roam", true) }
                else -> true
            }
            if (roleMatch) { score += 2; reasons += "Siz tanlagan rolga mos" }
            HeroScore(candidate, score, reasons.distinct(), evidence)
        }.sortedWith(compareByDescending<HeroScore> { it.score }.thenByDescending { it.evidence }).take(5)
    }

    fun recommendItems(enemyNames: Set<String>, stage: String, heroName: String): List<MlbbItem> {
        val enemies = heroes.filter { it.name in enemyNames }
        val enemyText = enemies.joinToString(" ") { it.roles.joinToString(" ") + " " + it.specialties.joinToString(" ") + " " + it.skillsText }.lowercase()
        val hero = heroes.firstOrNull { it.name == heroName }
        val wanted = mutableListOf<String>()
        if (enemyText.contains("physical") || enemies.any { it.roles.contains("Marksman") || it.roles.contains("Assassin") }) wanted += listOf("physical defense", "physical damage", "attack reduction", "armor")
        if (enemyText.contains("magic") || enemies.any { it.roles.contains("Mage") }) wanted += listOf("magic defense", "magic damage reduction", "magic resistance")
        if (enemyText.contains("heal") || enemyText.contains("regen") || enemyText.contains("spell vamp") || enemyText.contains("lifesteal")) wanted += listOf("anti-heal", "healing reduction", "reduce healing")
        if (enemyText.contains("shield")) wanted += listOf("shield")
        if (hero?.roles?.contains("Mage") == true) wanted += listOf("magic power", "magic penetration", "cooldown reduction")
        if (hero?.roles?.contains("Tank") == true || hero?.roles?.contains("Support") == true) wanted += listOf("hp", "physical defense", "magic defense")
        return items.map { item ->
            val text = (item.name + " " + item.summary + " " + item.category + " " + item.bonus + " " + item.passive + " " + item.bestFor).lowercase()
            val matches = wanted.count { text.contains(it) }
            val stageBonus = when (stage) {
                "Early game" -> if (item.price in 500..1800) 2 else 0
                "Mid game" -> if (item.price in 1500..2300) 2 else 0
                else -> if (item.price >= 2000) 2 else 0
            }
            item to (matches * 3 + stageBonus)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(6).map { it.first }
    }

    fun emblemFor(role: String): MlbbEmblem {
        val target = if (role.contains("mage", true)) "Mage" else "Tank"
        return emblems.firstOrNull { it.name.equals(target, true) } ?: emblems.first()
    }
    fun talentsFor(role: String): List<MlbbTalent> {
        val mage = role.contains("mage", true)
        val priorities = if (mage) listOf("Rupture", "Inspire", "Lethal Ignition", "Impure Rage", "Temporal Reign", "Agility", "Thrill")
            else listOf("Firmness", "Vitality", "Concussive Blast", "Tenacity", "Focusing Mark", "Brave Smite", "Agility")
        return priorities.mapNotNull { name -> talents.firstOrNull { it.name.equals(name, true) } }.distinctBy { it.name }.take(3)
    }

    companion object {
        private const val BASE = "https://raw.githubusercontent.com/nooryoosuf/mlbb-codex/main/src/data/"
        private val files = listOf("heroes.json", "items.json", "builders_data.json", "meta.json")
        fun load(context: Context): MlbbDatabase {
            fun read(name: String): String {
                val saved = File(context.filesDir, "mlbb_db/$name")
                return if (saved.exists()) saved.readText() else context.assets.open(name).bufferedReader().use { it.readText() }
            }
            val heroArray = JSONArray(read("heroes.json"))
            val heroes = (0 until heroArray.length()).map { i ->
                val o = heroArray.getJSONObject(i)
                val skills = o.optJSONArray("skills") ?: JSONArray()
                val skillText = (0 until skills.length()).joinToString(" ") { j -> skills.optJSONObject(j)?.optString("description", "") ?: "" }
                MlbbHero(o.optString("id"), o.optString("name"), strings(o.optJSONArray("roles")), strings(o.optJSONArray("lanes")),
                    strings(o.optJSONArray("specialties")), skillText, strings(o.optJSONArray("counters")),
                    strings(o.optJSONArray("strongAgainst")), strings(o.optJSONArray("weakAgainst")), strings(o.optJSONArray("synergies")))
            }
            val itemArray = JSONArray(read("items.json"))
            val items = (0 until itemArray.length()).map { i ->
                val o = itemArray.getJSONObject(i)
                MlbbItem(o.optString("id"), o.optString("name"), o.optString("category"), o.optString("summary"),
                    o.optInt("price"), o.optString("bonus"), o.optString("passive"), o.optString("bestFor"))
            }
            val builders = JSONObject(read("builders_data.json"))
            val emblemArray = builders.optJSONArray("emblems") ?: JSONArray()
            val emblems = (0 until emblemArray.length()).map { i ->
                val o = emblemArray.getJSONObject(i)
                MlbbEmblem(o.optString("name"), o.optString("role"), o.optString("description"), o.optString("bestFor"))
            }
            val talentArray = builders.optJSONArray("talents") ?: JSONArray()
            val talents = (0 until talentArray.length()).map { i ->
                val o = talentArray.getJSONObject(i)
                MlbbTalent(o.optString("name"), o.optString("description"), o.optInt("tier", 0))
            }
            val meta = JSONObject(read("meta.json"))
            return MlbbDatabase(heroes, items, emblems, talents, meta.optString("snapshot"), meta.optString("patch"))
        }
        private fun strings(array: JSONArray?): List<String> =
            if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }

        fun update(context: Context): String {
            val dir = File(context.filesDir, "mlbb_db")
            if (!dir.exists()) dir.mkdirs()
            val currentFile = File(dir, "meta.json")
            val current = if (currentFile.exists()) currentFile.readText() else context.assets.open("meta.json").bufferedReader().use { it.readText() }
            val latest = download(BASE + "meta.json")
            val currentDate = JSONObject(current).optString("snapshot")
            val latestDate = JSONObject(latest).optString("snapshot")
            if (latestDate <= currentDate) return "Ma’lumot bazasi yangilangan: $currentDate"
            val staged = files.associateWith { name -> if (name == "meta.json") latest else download(BASE + name) }
            require(JSONArray(staged.getValue("heroes.json")).length() >= 100) { "Qahramon bazasi tekshiruvdan o‘tmadi" }
            require(JSONArray(staged.getValue("items.json")).length() >= 50) { "Item bazasi tekshiruvdan o‘tmadi" }
            require(JSONObject(staged.getValue("builders_data.json")).optJSONArray("talents") != null) { "Emblem/talent bazasi tekshiruvdan o‘tmadi" }
            staged.forEach { (name, value) ->
                val temp = File(dir, "$name.tmp")
                temp.writeText(value)
                temp.renameTo(File(dir, name))
            }
            return "Ma’lumotlar yangilandi: $latestDate"
        }
        private fun download(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            connection.setRequestProperty("User-Agent", "MLBB-Assistant-Android/0.6")
            return try { connection.inputStream.bufferedReader().use { it.readText() } }
            finally { connection.disconnect() }
        }
    }
}
