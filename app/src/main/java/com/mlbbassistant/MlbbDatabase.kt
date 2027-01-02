package com.mlbbassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class MlbbMeta(
    val slug: String,
    val lane: String,
    val tier: String,
    val winRate: Double,
    val pickRate: Double,
    val banRate: Double
)

data class MlbbHero(
    val id: String,
    val name: String,
    val roles: List<String>,
    val lanes: List<String>,
    val specialties: List<String>,
    val damageType: String,
    val skillsText: String,
    val counters: List<String>,
    val strongAgainst: List<String>,
    val weakAgainst: List<String>,
    val synergies: List<String>,
    val meta: MlbbMeta? = null
)

data class MlbbItem(
    val id: String,
    val name: String,
    val category: String,
    val summary: String,
    val price: Int,
    val bonus: String,
    val passive: String,
    val bestFor: String
)

data class MlbbTalent(val name: String, val description: String, val tier: Int)
data class MlbbEmblem(val name: String, val role: String, val description: String, val bestFor: String)

data class HeroScore(
    val hero: MlbbHero,
    val score: Int,
    val badge: String,
    val counteredEnemies: List<String>,
    val synergyAllies: List<String>,
    val reasons: List<String>,
    val evidence: Int
)

data class EnemyThreats(
    val needsAntiHeal: Boolean,
    val needsMagicDef: Boolean,
    val needsPhysicalDef: Boolean,
    val needsTankKiller: Boolean,
    val needsAntiCC: Boolean,
    val needsAttackSpeedSlow: Boolean,
    val tags: List<String>
)

data class BuildPlan(
    val boots: MlbbItem?,
    val early: List<MlbbItem>,
    val mid: List<MlbbItem>,
    val late: List<MlbbItem>,
    val threats: EnemyThreats,
    val notes: List<String>
)

class MlbbDatabase private constructor(
    val heroes: List<MlbbHero>,
    val items: List<MlbbItem>,
    val emblems: List<MlbbEmblem>,
    val talents: List<MlbbTalent>,
    val snapshot: String,
    val patch: String
) {
    private val heroesByName = heroes.associateBy { it.name }
    private val heroesById = heroes.associateBy { it.id }
    private val itemsByName = items.associateBy { it.name.lowercase() }

    fun findHero(name: String): MlbbHero? =
        heroesByName[name] ?: heroes.firstOrNull { it.name.equals(name, true) }

    fun analyzeThreats(enemyNames: Set<String>): EnemyThreats {
        val enemies = enemyNames.mapNotNull { findHero(it) }
        if (enemies.isEmpty()) {
            return EnemyThreats(false, false, false, false, false, false, emptyList())
        }
        val knownHealers = setOf(
            "estes", "angela", "floryn", "rafaela", "uranus", "esmeralda",
            "ruby", "yu-zhong", "alpha", "terizla", "alucard", "alice",
            "fredrinn", "barats", "cici", "lukas", "minotaur", "balmond", "hilda"
        )
        val healCount = enemies.count { h ->
            h.id in knownHealers ||
                h.specialties.any { it.contains("Regen", true) || it.contains("Support", true) } ||
                h.skillsText.contains("restore", true) && h.skillsText.contains("hp", true) &&
                (h.roles.contains("Support") || h.roles.contains("Fighter") || h.roles.contains("Tank"))
        }
        val magicCount = enemies.count { h ->
            h.damageType.equals("Magic", true) || h.roles.contains("Mage")
        }
        val physicalCount = enemies.count { h ->
            h.damageType.equals("Physical", true) ||
                h.roles.any { it in listOf("Marksman", "Assassin", "Fighter") }
        }
        val tankyCount = enemies.count { h ->
            h.roles.contains("Tank") || h.lanes.contains("Roam") ||
                h.specialties.any { it.contains("Guard", true) || it.contains("Regen", true) }
        }
        val ccCount = enemies.count { h ->
            h.specialties.any { it.contains("Crowd Control", true) || it.contains("Control", true) || it.contains("Initiator", true) }
        }
        val atkSpdHeroes = setOf(
            "miya", "moskov", "claude", "karrie", "wanwan", "hanabi", "melissa",
            "bruno", "irithel", "natan", "sun", "zilong", "argus", "aulus", "badang", "popol-and-kupa"
        )
        val dpsCount = enemies.count { it.id in atkSpdHeroes || it.roles.contains("Marksman") }

        val tags = mutableListOf<String>()
        val antiHeal = healCount >= 1
        val magicDef = magicCount >= 2 || enemies.any { it.roles.contains("Mage") }
        val physDef = physicalCount >= 2
        val tankKill = tankyCount >= 2
        val antiCC = ccCount >= 2
        val slowAtk = dpsCount >= 1

        if (antiHeal) tags += "Anti-heal (Lifebane)"
        if (magicDef) tags += "Magic himoya"
        if (physDef) tags += "Fizik himoya"
        if (tankKill) tags += "Tank yorish"
        if (antiCC) tags += "CC kamaytirish"
        if (slowAtk) tags += "AtkSpd qarshi"
        return EnemyThreats(antiHeal, magicDef, physDef, tankKill, antiCC, slowAtk, tags)
    }

    fun matchesRole(hero: MlbbHero, preferredRole: String): Boolean {
        val role = AssistantPrefs.normalizeRole(preferredRole)
        if (role == "Barchasi") return true
        val metaLane = hero.meta?.lane.orEmpty()
        return when (role) {
            "Roam / Tank" -> hero.lanes.any { it.contains("Roam", true) } ||
                metaLane.contains("Roam", true) ||
                hero.roles.any { it.equals("Tank", true) || it.equals("Support", true) }
            "Mid / Mage" -> hero.lanes.any { it.contains("Mid", true) } ||
                metaLane.contains("Mid", true) ||
                hero.roles.any { it.equals("Mage", true) }
            "Gold / MM" -> hero.lanes.any { it.contains("Gold", true) } ||
                metaLane.contains("Gold", true) ||
                hero.roles.any { it.equals("Marksman", true) }
            "EXP / Fighter" -> hero.lanes.any { it.contains("Exp", true) } ||
                metaLane.contains("Exp", true) ||
                hero.roles.any { it.equals("Fighter", true) }
            "Jungle / Assassin" -> hero.lanes.any { it.contains("Jungle", true) } ||
                metaLane.contains("Jungle", true) ||
                hero.roles.any { it.equals("Assassin", true) }
            else -> true
        }
    }

    private fun tierBonus(hero: MlbbHero): Int = when (hero.meta?.tier) {
        "S+" -> 4
        "S" -> 3
        "A" -> 2
        "B" -> 1
        else -> 0
    }

    fun recommend(
        enemyNames: Set<String>,
        allyNames: Set<String>,
        preferredRole: String,
        limit: Int = 6
    ): List<HeroScore> {
        val enemies = enemyNames.mapNotNull { findHero(it) }
        val allies = allyNames.mapNotNull { findHero(it) }
        val normalizedRole = AssistantPrefs.normalizeRole(preferredRole)
        val enemyIds = enemies.map { it.id }.toSet()
        val allyIds = allies.map { it.id }.toSet()
        val enemyNamesLower = enemyNames.map { it.lowercase() }.toSet()
        val allyNamesLower = allyNames.map { it.lowercase() }.toSet()

        val pool = heroes.filter {
            it.name.lowercase() !in enemyNamesLower && it.name.lowercase() !in allyNamesLower
        }
        val filteredPool = if (normalizedRole == "Barchasi") pool else pool.filter { matchesRole(it, normalizedRole) }
        val activePool = if (filteredPool.isNotEmpty()) filteredPool else pool

        return activePool.map { candidate ->
            var score = 0
            var evidence = 0
            val reasons = mutableListOf<String>()
            val counteredNames = mutableSetOf<String>()
            val synergyNames = mutableSetOf<String>()

            if (enemies.isNotEmpty()) {
                // Direct strongAgainst
                val direct = candidate.strongAgainst.filter { it in enemyIds }
                if (direct.isNotEmpty()) {
                    val names = direct.mapNotNull { heroesById[it]?.name }
                    score += names.size * 6
                    evidence += names.size
                    counteredNames += names
                    reasons += "Kuchli qarshi: ${names.joinToString()}"
                }
                // Enemy lists candidate in weakAgainst
                val enemyWeak = enemies.filter { candidate.id in it.weakAgainst }
                if (enemyWeak.isNotEmpty()) {
                    val names = enemyWeak.map { it.name }
                    val newHits = names.count { it !in counteredNames }
                    score += (newHits * 5) + ((names.size - newHits) * 2)
                    evidence += names.size
                    counteredNames += names
                    if (newHits > 0) reasons += "Raqib bunga zaif: ${names.joinToString()}"
                }
                // Enemy lists candidate in counters
                val enemyCounters = enemies.filter { candidate.id in it.counters }
                if (enemyCounters.isNotEmpty()) {
                    val names = enemyCounters.map { it.name }
                    val newHits = names.count { it !in counteredNames }
                    score += (newHits * 4) + ((names.size - newHits) * 1)
                    evidence += names.size
                    counteredNames += names
                    if (newHits > 0) reasons += "Qarshi pick: ${names.joinToString()}"
                }
                // Penalty if enemy counters candidate
                val counteredBy = enemies.filter {
                    it.id in candidate.weakAgainst || it.id in candidate.counters || candidate.id in it.strongAgainst
                }
                if (counteredBy.isNotEmpty()) {
                    score -= counteredBy.size * 3
                    reasons += "Ehtiyot: ${counteredBy.joinToString { it.name }} bunga qarshi"
                }
            }

            // Team synergies
            if (allies.isNotEmpty()) {
                val syn = candidate.synergies.filter { it in allyIds }.mapNotNull { heroesById[it]?.name }
                val reverseSyn = allies.filter { candidate.id in it.synergies }.map { it.name }
                val allSyn = (syn + reverseSyn).distinct()
                if (allSyn.isNotEmpty()) {
                    score += allSyn.size * 3
                    evidence += allSyn.size
                    synergyNames += allSyn
                    reasons += "Sinergiya: ${allSyn.joinToString()}"
                }
            }

            // Meta strength bonus (patch 2.2.38)
            val tBonus = tierBonus(candidate)
            score += tBonus
            val wr = candidate.meta?.winRate ?: 0.0
            if (wr >= 53.0) score += 2
            else if (wr >= 51.0) score += 1
            candidate.meta?.let { m ->
                if (m.tier in listOf("S+", "S")) {
                    reasons += "Meta ${m.tier} (WR ${String.format(java.util.Locale.US, "%.1f", m.winRate)}%)"
                }
            }

            val badge = when {
                counteredNames.size >= 2 || (counteredNames.isNotEmpty() && score >= 12) -> "★ TOP"
                counteredNames.isNotEmpty() -> "▲ KUCHLI"
                candidate.meta?.tier == "S+" -> "🔥 S+"
                synergyNames.isNotEmpty() || candidate.meta?.tier == "S" -> "◆ MOS"
                else -> "• PICK"
            }

            HeroScore(
                hero = candidate,
                score = score,
                badge = badge,
                counteredEnemies = counteredNames.toList(),
                synergyAllies = synergyNames.toList(),
                reasons = reasons.distinct(),
                evidence = evidence
            )
        }.sortedWith(
            compareByDescending<HeroScore> { it.counteredEnemies.isNotEmpty() }
                .thenByDescending { it.score }
                .thenByDescending { it.evidence }
                .thenByDescending { it.hero.meta?.winRate ?: 0.0 }
        ).take(limit)
    }

    private fun itemByName(name: String): MlbbItem? = itemsByName[name.lowercase()]

    private fun inferRoleKey(hero: MlbbHero?, role: String): String {
        val norm = AssistantPrefs.normalizeRole(role)
        return when {
            hero?.roles?.contains("Marksman") == true || norm == "Gold / MM" -> "GOLD"
            hero?.roles?.contains("Mage") == true || norm == "Mid / Mage" -> "MID"
            hero?.roles?.contains("Tank") == true || hero?.roles?.contains("Support") == true || norm == "Roam / Tank" -> "ROAM"
            hero?.roles?.contains("Assassin") == true || norm == "Jungle / Assassin" -> "JUNGLE"
            hero?.roles?.contains("Fighter") == true || norm == "EXP / Fighter" -> "EXP"
            hero?.damageType.equals("Magic", true) -> "MID"
            else -> "EXP"
        }
    }

    fun recommendBuildPlan(enemyNames: Set<String>, heroName: String, role: String = "Barchasi"): BuildPlan {
        val hero = findHero(heroName)
        val threats = analyzeThreats(enemyNames)
        val key = inferRoleKey(hero, role)
        val isMagic = hero?.damageType.equals("Magic", true) || key == "MID"
        val isSupportHealer = hero?.roles?.contains("Support") == true &&
            (hero.id in setOf("estes", "angela", "floryn", "rafaela", "mathilda"))

        // 1. Boots (Early #1)
        val bootsName = when {
            threats.needsAntiCC && (key == "ROAM" || key == "EXP" || key == "JUNGLE") -> "Tough Boots"
            threats.needsMagicDef && !threats.needsPhysicalDef -> "Tough Boots"
            key == "ROAM" || key == "EXP" -> if (threats.needsPhysicalDef) "Warrior Boots" else "Tough Boots"
            key == "MID" -> if (isSupportHealer) "Magic Shoes" else "Arcane Boots"
            key == "GOLD" -> "Swift Boots"
            key == "JUNGLE" -> if (isMagic) "Arcane Boots" else if (threats.needsAntiCC) "Tough Boots" else "Magic Shoes"
            else -> "Tough Boots"
        }
        val boots = itemByName(bootsName) ?: itemByName("Tough Boots")

        // 2. Early, Mid, Late curated core + reactive counter slots (using real items.json names)
        val earlyList = mutableListOf<String>()
        val midList = mutableListOf<String>()
        val lateList = mutableListOf<String>()
        val notes = mutableListOf<String>()

        when (key) {
            "ROAM" -> {
                if (isSupportHealer) {
                    earlyList += "Flask of the Oasis"
                    if (threats.needsAntiHeal) { earlyList += "Glowing Wand"; notes += "Anti-heal: Glowing Wand / Dominance Ice" }
                    else earlyList += "Enchanted Talisman"
                    midList += listOf("Fleeting Time", if (threats.needsMagicDef) "Athena's Shield" else "Antique Cuirass")
                    lateList += listOf("Immortality", "Winter Crown")
                } else {
                    if (threats.needsAntiHeal) {
                        earlyList += "Dominance Ice"
                        notes += "Raqibda heal/regen bor → boshida Dominance Ice!"
                    } else {
                        earlyList += "Thunder Belt"
                    }
                    earlyList += if (threats.needsMagicDef) "Radiant Armor" else "Antique Cuirass"
                    midList += if (threats.needsMagicDef) "Athena's Shield" else "Blade Armor"
                    midList += if (threats.needsAttackSpeedSlow) "Chastise Pauldron" else "Oracle"
                    lateList += listOf("Immortality", if (threats.needsPhysicalDef) "Twilight Armor" else "Guardian Helmet")
                }
            }
            "MID" -> {
                earlyList += if (threats.needsAntiHeal) "Glowing Wand" else "Enchanted Talisman"
                earlyList += "Genius Wand"
                if (threats.needsAntiHeal) notes += "Raqibda heal/regen bor → Glowing Wand (Lifebane)!"
                midList += listOf("Lightning Truncheon", "Wishing Lantern")
                lateList += listOf(
                    if (threats.needsTankKiller) "Divine Glaive" else "Holy Crystal",
                    if (threats.needsPhysicalDef || threats.needsMagicDef) "Winter Crown" else "Blood Wings"
                )
            }
            "GOLD" -> {
                earlyList += if (threats.needsTankKiller) "Demon Hunter Sword" else "Windtalker"
                earlyList += if (threats.needsAntiHeal) "Sea Halberd" else "Berserker's Fury"
                if (threats.needsAntiHeal) notes += "Raqibda heal/regen bor → Sea Halberd (Lifebane)!"
                midList += listOf(
                    if (threats.needsTankKiller) "Golden Staff" else "Haas' Claws",
                    "Malefic Gun"
                )
                lateList += listOf(
                    if (threats.needsPhysicalDef) "Wind of Nature" else "Blade of Despair",
                    if (threats.needsMagicDef) "Rose Gold Meteor" else "Immortality"
                )
            }
            "JUNGLE" -> {
                if (isMagic) {
                    earlyList += listOf("Sky Piercer", "Genius Wand")
                    midList += listOf(if (threats.needsAntiHeal) "Glowing Wand" else "Starlium Scythe", "Holy Crystal")
                    lateList += listOf("Divine Glaive", "Winter Crown")
                } else {
                    earlyList += listOf("Blade of the Heptaseas", "Hunter Strike")
                    midList += listOf(
                        if (threats.needsAntiHeal) "Sea Halberd" else "Endless Battle",
                        if (threats.needsTankKiller) "Malefic Roar" else "Blade of Despair"
                    )
                    lateList += listOf(
                        if (threats.needsMagicDef) "Rose Gold Meteor" else "Immortality",
                        "Queen's Wings"
                    )
                }
                if (threats.needsAntiHeal) notes += "Anti-heal uchun Lifebane item qo‘shildi"
            }
            else -> { // EXP / Fighter
                if (isMagic) {
                    earlyList += listOf("Clock of Destiny", if (threats.needsAntiHeal) "Glowing Wand" else "Concentrated Energy")
                    midList += listOf("Oracle", if (threats.needsMagicDef) "Athena's Shield" else "Antique Cuirass")
                    lateList += listOf("Immortality", "Winter Crown")
                } else {
                    earlyList += listOf("War Axe", if (threats.needsAntiHeal) "Dominance Ice" else "Brute Force Breastplate")
                    midList += listOf(
                        if (threats.needsMagicDef) "Oracle" else "Queen's Wings",
                        if (threats.needsPhysicalDef) "Antique Cuirass" else "Endless Battle"
                    )
                    lateList += listOf(
                        if (threats.needsMagicDef) "Athena's Shield" else "Blade of Despair",
                        "Immortality"
                    )
                }
                if (threats.needsAntiHeal) notes += "Sustain raqiblarga qarshi Anti-heal qo‘shildi"
            }
        }

        val used = mutableSetOf<String>()
        boots?.let { used += it.name.lowercase() }
        fun resolve(names: List<String>): List<MlbbItem> = names.mapNotNull { n ->
            val it = itemByName(n)
            if (it != null && used.add(it.name.lowercase())) it else null
        }

        return BuildPlan(
            boots = boots,
            early = resolve(earlyList),
            mid = resolve(midList),
            late = resolve(lateList),
            threats = threats,
            notes = notes
        )
    }

    fun recommendItems(enemyNames: Set<String>, stage: String, heroName: String): List<MlbbItem> {
        val plan = recommendBuildPlan(enemyNames, heroName)
        return when (stage) {
            "Early game" -> listOfNotNull(plan.boots) + plan.early
            "Mid game" -> plan.mid
            else -> plan.late
        }
    }

    fun emblemFor(role: String, heroName: String = ""): MlbbEmblem {
        val key = inferRoleKey(findHero(heroName), role)
        val target = when (key) {
            "MID" -> "Mage"
            "GOLD" -> "Marksman"
            "JUNGLE" -> "Assassin"
            "EXP" -> "Fighter"
            "ROAM" -> if (findHero(heroName)?.roles?.contains("Support") == true) "Support" else "Tank"
            else -> "Tank"
        }
        return emblems.firstOrNull { it.name.equals(target, true) } ?: emblems.first()
    }

    fun talentsFor(role: String, heroName: String = ""): List<MlbbTalent> {
        val hero = findHero(heroName)
        val key = inferRoleKey(hero, role)
        val priorities = when (key) {
            "MID" -> listOf("Rupture", "Weapon Master", "Lethal Ignition")
            "GOLD" -> listOf("Swift", "Weapon Master", "Weakness Finder")
            "JUNGLE" -> listOf("Thrill", "Seasoned Hunter", "Killing Spree")
            "EXP" -> listOf("Firmness", "Festival of Blood", "Brave Smite")
            "ROAM" -> if (hero?.roles?.contains("Support") == true) {
                listOf("Agility", "Pull Yourself Together", "Focusing Mark")
            } else {
                listOf("Firmness", "Tenacity", "Concussive Blast")
            }
            else -> listOf("Firmness", "Tenacity", "Concussive Blast")
        }
        return priorities.mapNotNull { name -> talents.firstOrNull { it.name.equals(name, true) } }.distinctBy { it.name }.take(3)
    }

    companion object {
        private const val BASE = "https://raw.githubusercontent.com/nooryoosuf/mlbb-codex/main/src/data/"
        private val files = listOf("heroes.json", "items.json", "builders_data.json", "meta.json")

        fun load(context: Context): MlbbDatabase {
            fun read(name: String): String {
                val saved = File(context.applicationContext.filesDir, "mlbb_db/$name")
                return if (saved.exists()) saved.readText()
                else context.applicationContext.assets.open(name).bufferedReader().use { it.readText() }
            }
            val meta = JSONObject(read("meta.json"))
            val metaArray = meta.optJSONArray("heroes") ?: JSONArray()
            val metaBySlug = mutableMapOf<String, MlbbMeta>()
            for (i in 0 until metaArray.length()) {
                val o = metaArray.getJSONObject(i)
                val slug = o.optString("slug")
                if (slug.isNotBlank()) {
                    metaBySlug[slug] = MlbbMeta(
                        slug = slug,
                        lane = o.optString("lane"),
                        tier = o.optString("tier"),
                        winRate = o.optDouble("winRate", 0.0),
                        pickRate = o.optDouble("pickRate", 0.0),
                        banRate = o.optDouble("banRate", 0.0)
                    )
                }
            }

            val heroArray = JSONArray(read("heroes.json"))
            val heroes = (0 until heroArray.length()).map { i ->
                val o = heroArray.getJSONObject(i)
                val id = o.optString("id")
                val slug = o.optString("slug", id)
                val skills = o.optJSONArray("skills") ?: JSONArray()
                val skillText = (0 until skills.length()).joinToString(" ") { j ->
                    skills.optJSONObject(j)?.optString("description", "") ?: ""
                }
                MlbbHero(
                    id = id,
                    name = o.optString("name"),
                    roles = strings(o.optJSONArray("roles")),
                    lanes = strings(o.optJSONArray("lanes")),
                    specialties = strings(o.optJSONArray("specialties")),
                    damageType = o.optString("damageType"),
                    skillsText = skillText,
                    counters = strings(o.optJSONArray("counters")),
                    strongAgainst = strings(o.optJSONArray("strongAgainst")),
                    weakAgainst = strings(o.optJSONArray("weakAgainst")),
                    synergies = strings(o.optJSONArray("synergies")),
                    meta = metaBySlug[slug] ?: metaBySlug[id]
                )
            }

            val itemArray = JSONArray(read("items.json"))
            val items = (0 until itemArray.length()).map { i ->
                val o = itemArray.getJSONObject(i)
                MlbbItem(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    category = o.optString("category"),
                    summary = o.optString("summary"),
                    price = if (o.isNull("price")) 0 else o.optInt("price"),
                    bonus = o.optString("bonus"),
                    passive = o.optString("passive"),
                    bestFor = o.optString("bestFor")
                )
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
            return MlbbDatabase(heroes, items, emblems, talents, meta.optString("snapshot"), meta.optString("patch"))
        }

        private fun strings(array: JSONArray?): List<String> =
            if (array == null) emptyList()
            else (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }

        fun update(context: Context): String {
            val dir = File(context.applicationContext.filesDir, "mlbb_db")
            if (!dir.exists()) dir.mkdirs()
            val currentFile = File(dir, "meta.json")
            val current = if (currentFile.exists()) currentFile.readText()
            else context.applicationContext.assets.open("meta.json").bufferedReader().use { it.readText() }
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
            connection.setRequestProperty("User-Agent", "MLBB-Assistant-Android/1.3.0")
            return try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
