package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.CharacterCard
import com.trueflywood.ligmaraquilum.ligmar.model.EquippedItem
import com.trueflywood.ligmaraquilum.ligmar.model.LigmarClassMatcher
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind

/**
 * Профиль советов Deathwhisper: веса статов и предпочтения шеи/пояса/оружия.
 * Источник: docs/character-advice-profiles.md (Project store).
 */
enum class AdviceProfileId(val id: String, val displayName: String) {
    WARRIOR_SWORD("warrior_sword", "Воин · Меч"),
    WARRIOR_FISTS("warrior_fists", "Воин · Кастеты"),
    WARRIOR_AXE("warrior_axe", "Воин · Топор"),
    ASSASSIN_PAUSE("assassin_pause", "Убийца · Пауза"),
    ASSASSIN_ACTIVATION("assassin_activation", "Убийца · Активация"),
    MAGE_PVE("mage_pve", "Маг · PvE"),
    MAGE_PVP("mage_pvp", "Маг · PvP"),
    PRIEST_PVE("priest_pve", "Жрец · PvE"),
    PRIEST_PVP("priest_pvp", "Жрец · PvP"),
    ARCHER("archer", "Лучник"),
    GUARDIAN("guardian", "Страж");

    companion object {
        fun fromId(raw: String?): AdviceProfileId? =
            entries.firstOrNull { it.id == raw }
    }
}

/**
 * Выбор профиля для класса.
 * [autoFromWeapon] — Воин/Убийца: ветка по надетому оружию.
 * Иначе [profileId] (Маг/Жрец: PvE по умолчанию).
 */
data class ProfileSelection(
    val autoFromWeapon: Boolean = false,
    val profileId: AdviceProfileId? = null,
)

data class AdviceProfile(
    val id: AdviceProfileId,
    /** Канонический класс Aquilum: Воин, Маг, … */
    val characterClass: String,
    val shortLabel: String,
    /** Ключи ParsedStat → вес присутствия (1…12). */
    val valuedStats: Map<String, Int>,
    val preferredNeck: List<String>,
    val preferredBelt: List<String>,
    val preferredWeapon: List<String>,
    /** Для брони: «волшебн» (PvE маг/жрец) / «лат» (PvP). */
    val preferredArmor: List<String> = emptyList(),
    val primaryAttrKeys: List<String> = emptyList(),
) {
    fun statWeight(key: String): Int = valuedStats[key] ?: 0
}

object AdviceProfiles {
    val WARRIOR_SWORD = AdviceProfile(
        id = AdviceProfileId.WARRIOR_SWORD,
        characterClass = "Воин",
        shortLabel = "Меч",
        valuedStats = mapOf(
            // Калибровка 2026-12-28: основа Защита + Сопротивление, доп Сила/Ловкость/Крит/Меткость.
            "strength" to 10,
            "defense" to 11,
            "resistance" to 11,
            "health" to 7,
            "physicalAttack" to 8,
            "accuracy" to 8,
            "agility" to 8,
            "critChance" to 8,
            "maxDamage" to 7,
            "vitality" to 3,
        ),
        preferredNeck = listOf("подвеска защиты", "подвеск"),
        preferredBelt = listOf("тяжёл", "тяжел", "ремень"),
        preferredWeapon = listOf("меч"),
        primaryAttrKeys = listOf("strength"),
    )

    val WARRIOR_FISTS = AdviceProfile(
        id = AdviceProfileId.WARRIOR_FISTS,
        characterClass = "Воин",
        shortLabel = "Кастеты",
        valuedStats = mapOf(
            "strength" to 10,
            "attackPause" to 12,
            "maxDamage" to 8,
            "physicalAttack" to 8,
            // Лёгкий пояс: Уклонение 25 не хуже Сопротивления 38 сумки того же качества и уровня.
            // Вес 12 даёт вклад 14 против 14 при Сопротивлении 8.
            "evasion" to 12,
            // Калибровка 2026-12-28: основа Защита + Сопротивление, доп Сила/Ловкость/Крит/Меткость.
            "defense" to 8,
            "resistance" to 8,
            "agility" to 7,
            "critChance" to 7,
            "accuracy" to 7,
            "health" to 6,
            "vitality" to 3,
        ),
        preferredNeck = listOf("амулет уклонения", "уклонен"),
        preferredBelt = listOf("лёгк", "легк", "пояс"),
        preferredWeapon = listOf("кастет"),
        primaryAttrKeys = listOf("strength"),
    )

    val WARRIOR_AXE = AdviceProfile(
        id = AdviceProfileId.WARRIOR_AXE,
        characterClass = "Воин",
        shortLabel = "Топор",
        valuedStats = mapOf(
            // Калибровка 2026-12-28: основа Защита + Сопротивление, доп Сила/Ловкость/Крит/Меткость.
            "strength" to 10,
            "defense" to 11,
            "resistance" to 11,
            "health" to 7,
            "physicalAttack" to 8,
            "accuracy" to 9,
            "agility" to 8,
            "critChance" to 8,
            "maxDamage" to 7,
            "vitality" to 3,
        ),
        preferredNeck = listOf("подвеска защиты", "подвеск"),
        preferredBelt = listOf("тяжёл", "тяжел", "ремень"),
        preferredWeapon = listOf("топор"),
        primaryAttrKeys = listOf("strength"),
    )

    val ASSASSIN_PAUSE = AdviceProfile(
        id = AdviceProfileId.ASSASSIN_PAUSE,
        characterClass = "Убийца",
        shortLabel = "Пауза",
        valuedStats = mapOf(
            "agility" to 10,
            "attackPause" to 12,
            "accuracy" to 8,
            "evasion" to 8,
            "resistance" to 7,
            "defense" to 6,
            "physicalAttack" to 7,
            "maxDamage" to 7,
            "vitality" to 2,
        ),
        preferredNeck = listOf("амулет уклонения", "уклонен"),
        preferredBelt = listOf("лёгк", "легк", "пояс"),
        preferredWeapon = listOf("кинжал"),
        primaryAttrKeys = listOf("agility"),
    )

    val ASSASSIN_ACTIVATION = AdviceProfile(
        id = AdviceProfileId.ASSASSIN_ACTIVATION,
        characterClass = "Убийца",
        shortLabel = "Активация",
        valuedStats = mapOf(
            "agility" to 10,
            "castTimeReduction" to 12,
            "critChance" to 9,
            "resistance" to 8,
            "evasion" to 7,
            "defense" to 6,
            "physicalAttack" to 7,
            "maxDamage" to 7,
            "accuracy" to 6,
            "vitality" to 2,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("стилет"),
        primaryAttrKeys = listOf("agility"),
    )

    val MAGE_PVE = AdviceProfile(
        id = AdviceProfileId.MAGE_PVE,
        characterClass = "Маг",
        shortLabel = "PvE",
        valuedStats = mapOf(
            "intellect" to 10,
            "castTimeReduction" to 11,
            "resistance" to 8,
            "health" to 6,
            "magicAttack" to 9,
            "magicDamage" to 9,
            "vitality" to 5,
            "requirementsReduction" to 3,
            // Калибровка по паре капюшонов Эпический IV: нижний с Маной и Защитой лучше.
            "mana" to 2,
            // Калибровка по подвескам Редкий III: нижняя с Защитой и Сопротивлением лучше.
            "defense" to 3,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("посох"),
        preferredArmor = listOf("волшебн"),
        primaryAttrKeys = listOf("intellect"),
    )

    val MAGE_PVP = AdviceProfile(
        id = AdviceProfileId.MAGE_PVP,
        characterClass = "Маг",
        shortLabel = "PvP",
        valuedStats = mapOf(
            "intellect" to 9,
            "castTimeReduction" to 10,
            "requirementsReduction" to 10,
            "defense" to 8,
            "resistance" to 8,
            "magicAttack" to 8,
            "magicDamage" to 8,
            "vitality" to 4,
            "health" to 5,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("посох"),
        preferredArmor = listOf("лат"),
        primaryAttrKeys = listOf("intellect"),
    )

    val PRIEST_PVE = AdviceProfile(
        id = AdviceProfileId.PRIEST_PVE,
        characterClass = "Жрец",
        shortLabel = "PvE",
        valuedStats = mapOf(
            "intellect" to 10,
            "castTimeReduction" to 11,
            "resistance" to 8,
            "health" to 7,
            "magicAttack" to 8,
            "maxDamage" to 7,
            "vitality" to 6,
            "requirementsReduction" to 3,
            // Калибровка по подвескам Редкий III: нижняя с Защитой и Сопротивлением лучше.
            "defense" to 4,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("посох"),
        preferredArmor = listOf("волшебн"),
        primaryAttrKeys = listOf("intellect"),
    )

    val PRIEST_PVP = AdviceProfile(
        id = AdviceProfileId.PRIEST_PVP,
        characterClass = "Жрец",
        shortLabel = "PvP",
        valuedStats = mapOf(
            "vitality" to 11,
            "requirementsReduction" to 11,
            "castTimeReduction" to 9,
            "defense" to 8,
            "resistance" to 8,
            "magicAttack" to 7,
            "magicDamage" to 7,
            "health" to 7,
            "intellect" to 4,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("посох"),
        preferredArmor = listOf("лат"),
        primaryAttrKeys = listOf("vitality"),
    )

    val ARCHER = AdviceProfile(
        id = AdviceProfileId.ARCHER,
        characterClass = "Лучник",
        shortLabel = "Активация",
        valuedStats = mapOf(
            "agility" to 10,
            "castTimeReduction" to 11,
            "resistance" to 8,
            "critChance" to 8,
            "evasion" to 7,
            "defense" to 6,
            "physicalAttack" to 8,
            "maxDamage" to 8,
            "accuracy" to 7,
            "vitality" to 2,
        ),
        preferredNeck = listOf("кулон сопротивления", "сопротивлен"),
        preferredBelt = listOf("волшебн", "сумк"),
        preferredWeapon = listOf("арбалет", "лук"),
        primaryAttrKeys = listOf("agility"),
    )

    val GUARDIAN = AdviceProfile(
        id = AdviceProfileId.GUARDIAN,
        characterClass = "Страж",
        shortLabel = "Танк",
        valuedStats = mapOf(
            "vitality" to 11,
            "defense" to 10,
            "resistance" to 10,
            "health" to 10,
            "requirementsReduction" to 8,
            "strength" to 3,
            "agility" to 2,
        ),
        preferredNeck = listOf("подвеск", "ожерел", "защит", "сопротивлен"),
        preferredBelt = listOf("тяжёл", "тяжел", "ремень", "волшебн", "сумк"),
        preferredWeapon = listOf("топор"),
        primaryAttrKeys = listOf("vitality"),
    )

    val ALL: List<AdviceProfile> = listOf(
        WARRIOR_SWORD, WARRIOR_FISTS, WARRIOR_AXE,
        ASSASSIN_PAUSE, ASSASSIN_ACTIVATION,
        MAGE_PVE, MAGE_PVP,
        PRIEST_PVE, PRIEST_PVP,
        ARCHER, GUARDIAN,
    )

    private val BY_ID = ALL.associateBy { it.id }

    fun byId(id: AdviceProfileId?): AdviceProfile? = id?.let { BY_ID[it] }

    fun defaultForClass(characterClass: String): AdviceProfile = when (characterClass) {
        "Воин" -> WARRIOR_SWORD
        "Убийца" -> ASSASSIN_PAUSE
        "Маг" -> MAGE_PVE
        "Жрец" -> PRIEST_PVE
        "Лучник" -> ARCHER
        "Страж" -> GUARDIAN
        else -> WARRIOR_SWORD
    }

    fun defaultSelection(characterClass: String): ProfileSelection = when (characterClass) {
        "Воин", "Убийца" -> ProfileSelection(autoFromWeapon = true, profileId = null)
        "Маг" -> ProfileSelection(autoFromWeapon = false, profileId = AdviceProfileId.MAGE_PVE)
        "Жрец" -> ProfileSelection(autoFromWeapon = false, profileId = AdviceProfileId.PRIEST_PVE)
        "Лучник" -> ProfileSelection(autoFromWeapon = false, profileId = AdviceProfileId.ARCHER)
        "Страж" -> ProfileSelection(autoFromWeapon = false, profileId = AdviceProfileId.GUARDIAN)
        else -> ProfileSelection(autoFromWeapon = false, profileId = null)
    }

    fun forClass(characterClass: String): List<AdviceProfile> =
        ALL.filter { it.characterClass == characterClass }

    /**
     * Разрешает активный профиль: настройки → авто по оружию → дефолт класса.
     */
    fun resolve(card: CharacterCard, selections: Map<String, ProfileSelection>): AdviceProfile {
        val klass = LigmarClassMatcher.characterClass(card)
            ?: LigmarClassMatcher.normalizeClassToken(card.name)
            ?: return WARRIOR_SWORD
        val selection = selections[klass] ?: defaultSelection(klass)
        if (selection.autoFromWeapon) {
            inferFromEquippedWeapon(klass, card)?.let { return it }
        }
        selection.profileId?.let { byId(it) }?.let { return it }
        return defaultForClass(klass)
    }

    fun inferFromEquippedWeapon(characterClass: String, card: CharacterCard): AdviceProfile? {
        val weapon = card.equipped.firstOrNull { it.slot == Slot.WEAPON } ?: return null
        return inferFromWeaponName(characterClass, weapon.name)
    }

    fun inferFromWeaponName(characterClass: String, weaponName: String): AdviceProfile? {
        val name = weaponName.lowercase()
        return when (characterClass) {
            "Воин" -> when {
                name.contains("кастет") -> WARRIOR_FISTS
                name.contains("топор") -> WARRIOR_AXE
                name.contains("меч") -> WARRIOR_SWORD
                else -> null
            }
            "Убийца" -> when {
                name.contains("стилет") -> ASSASSIN_ACTIVATION
                name.contains("кинжал") -> ASSASSIN_PAUSE
                else -> null
            }
            else -> null
        }
    }

    /** Ключ стата для профиля: ParsedStat.key или эвристика по label. */
    fun resolveStatKey(stat: ParsedStat): String {
        val key = stat.key.trim()
        if (key.isNotEmpty() && key != "unknown") {
            when (key) {
                "physicalAttack", "magicAttack", "attackSpeed", "maxDamage",
                "mana", "manaRegen", "health", "healthRegen", "defense", "evasion",
                "resistance", "accuracy", "strength", "agility", "intellect",
                "stealth", "vitality", "visibility", "physicalDamageTaken",
                "requirementsReduction", "attackPause", "castTimeReduction",
                "critChance", "magicDamage",
                -> return key
            }
        }
        val l = stat.label.lowercase()
        return when {
            l.contains("пауз") -> "attackPause"
            l.contains("снижен") && l.contains("активац") -> "castTimeReduction"
            l.contains("время активац") || l.contains("скор") && l.contains("активац") ->
                "castTimeReduction"
            l.contains("активац") && (l.contains("сниж") || l.contains("%") || l.contains("-")) ->
                "castTimeReduction"
            l.contains("крит") -> "critChance"
            l.contains("маг") && l.contains("урон") -> "magicDamage"
            l.contains("физ") && l.contains("атак") -> "physicalAttack"
            l.contains("маг") && l.contains("атак") -> "magicAttack"
            l.contains("максимальн") && l.contains("урон") -> "maxDamage"
            l.startsWith("защит") -> "defense"
            l.startsWith("уклон") -> "evasion"
            l.startsWith("сопрот") -> "resistance"
            l.startsWith("точн") || l.startsWith("метк") -> "accuracy"
            l.startsWith("сила") -> "strength"
            l.startsWith("ловкост") -> "agility"
            l.startsWith("интеллект") -> "intellect"
            l.startsWith("живуч") -> "vitality"
            l.startsWith("здоров") -> "health"
            l.contains("требован") -> "requirementsReduction"
            else -> key.ifBlank { "unknown" }
        }
    }

    fun itemNameBlob(item: ParsedItem): String =
        listOfNotNull(item.name, item.slotLabel, item.kind).joinToString(" ").lowercase()

    /**
     * Предпочтение пояса смотрит имя и тип вещи.
     * Ярлык слота «Пояс» не должен делать сумку совпадением с ключевым словом «пояс».
     */
    fun beltPreferenceBlob(item: ParsedItem): String =
        listOfNotNull(item.name, item.kind).joinToString(" ").lowercase()

    fun equippedNameBlob(item: EquippedItem): String = item.name.lowercase()

    fun matchesAny(blob: String, keywords: List<String>): Boolean =
        keywords.any { kw -> kw.isNotBlank() && blob.contains(kw.lowercase()) }

    /** BASE слабее аффикса; заточка — короткий тай-брейк, не постоянный ролл. */
    fun kindFactor(kind: StatKind): Double = when (kind) {
        StatKind.AFFIX -> 1.0
        StatKind.BASE -> 0.55
        StatKind.ENCHANT -> 0.25
    }

    /**
     * Бонус роли/профиля для кандидата: присутствие статов + предпочтения слота.
     * Числовое сравнение с пиром — [StatBlend], когда у обеих сторон есть строки.
     */
    fun fitBonus(item: ParsedItem, slot: Slot, profile: AdviceProfile): Int {
        var bonus = 0
        for (stat in item.stats) {
            val key = resolveStatKey(stat)
            val weight = profile.statWeight(key)
            if (weight <= 0) continue
            val factor = kindFactor(stat.kind)
            bonus += (weight * factor).toInt().coerceAtLeast(1)
        }
        val blob = itemNameBlob(item)
        when (slot) {
            Slot.AMULET -> if (matchesAny(blob, profile.preferredNeck)) bonus += 35
            Slot.BELT -> if (matchesAny(beltPreferenceBlob(item), profile.preferredBelt)) bonus += 35
            Slot.WEAPON -> if (matchesAny(blob, profile.preferredWeapon)) bonus += 40
            Slot.HELMET, Slot.ARMOR, Slot.PANTS, Slot.BOOTS, Slot.GLOVES, Slot.CLOAK -> {
                if (profile.preferredArmor.isNotEmpty() &&
                    matchesAny(blob, profile.preferredArmor)
                ) {
                    bonus += 22
                }
            }
            else -> Unit
        }
        // Перчатки: пауза / активация по гайдам часто на руках.
        if (slot == Slot.GLOVES) {
            val glovePause = profile.statWeight("attackPause") >= 10
            val gloveCast = profile.statWeight("castTimeReduction") >= 10
            if (glovePause && item.stats.any { resolveStatKey(it) == "attackPause" }) bonus += 12
            if (gloveCast && item.stats.any { resolveStatKey(it) == "castTimeReduction" }) bonus += 12
        }
        return bonus
    }
}
