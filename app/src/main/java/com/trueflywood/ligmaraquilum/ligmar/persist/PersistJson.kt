package com.trueflywood.ligmaraquilum.ligmar.persist

import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceKind
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewAdvice
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewBaseline
import com.trueflywood.ligmaraquilum.ligmar.advice.ReviewFollowUp
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsChangeAdvisor
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.advice.Verdict
import com.trueflywood.ligmaraquilum.ligmar.inventory.ItemRef
import com.trueflywood.ligmaraquilum.ligmar.inventory.Move
import com.trueflywood.ligmaraquilum.ligmar.inventory.MoveKind
import com.trueflywood.ligmaraquilum.ligmar.inventory.Place
import com.trueflywood.ligmaraquilum.ligmar.model.GemSockets
import com.trueflywood.ligmaraquilum.ligmar.model.IntRect
import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedEffect
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedRequirements
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedStat
import com.trueflywood.ligmaraquilum.ligmar.model.Slot
import com.trueflywood.ligmaraquilum.ligmar.model.StatKind
import org.json.JSONArray
import org.json.JSONObject

/** JSON для сохранения экранов между запусками. Только поля, которые показывает UI. */
object PersistJson {
    fun item(i: ParsedItem): JSONObject = JSONObject()
        .putOpt("name", i.name)
        .putOpt("power", i.power)
        .putOpt("slotLabel", i.slotLabel)
        .put("slot", i.slot.name)
        .put("tier", i.tier.name)
        .put("quality", i.quality.name)
        .putOpt("enchant", i.enchant)
        .put("stats", JSONArray(i.stats.map(::stat)))
        .put("socketsTotal", i.gemSockets.total)
        .put("socketsEmpty", i.gemSockets.empty)
        .put("requirements", requirements(i.requirements))
        .putOpt("kind", i.kind)
        .putOpt("effect", i.effect?.let(::effect))
        .putOpt("activationNote", i.activationNote)
        .putOpt("iconBounds", i.iconBounds?.let { JSONArray(listOf(it.x, it.y, it.width, it.height)) })
        .put("rawOcrText", i.rawOcrText)
        .put("confidence", i.confidence.toDouble())
        .putOpt("aquilumNotePath", i.aquilumNotePath)

    fun item(o: JSONObject): ParsedItem = ParsedItem(
        name = o.str("name"),
        power = o.int("power"),
        slotLabel = o.str("slotLabel"),
        slot = enum(o.str("slot"), Slot.UNKNOWN),
        tier = enum(o.str("tier"), ItemRank.UNKNOWN),
        quality = enum(o.str("quality"), ItemQuality.UNKNOWN),
        enchant = o.int("enchant"),
        stats = o.array("stats").map { stat(it) },
        gemSockets = GemSockets.of(o.optInt("socketsTotal"), o.optInt("socketsEmpty")),
        requirements = o.optJSONObject("requirements")?.let(::requirements) ?: ParsedRequirements(),
        kind = o.str("kind"),
        effect = o.optJSONObject("effect")?.let(::effect),
        activationNote = o.str("activationNote"),
        iconBounds = o.optJSONArray("iconBounds")?.takeIf { it.length() == 4 }
            ?.let { IntRect(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) },
        rawOcrText = o.optString("rawOcrText"),
        confidence = o.optDouble("confidence", 0.0).toFloat(),
        aquilumNotePath = o.str("aquilumNotePath"),
    )

    fun statJson(s: ParsedStat): JSONObject = stat(s)

    fun statFromJson(o: JSONObject): ParsedStat = stat(o)

    private fun stat(s: ParsedStat): JSONObject = JSONObject()
        .put("key", s.key)
        .put("label", s.label)
        .putOpt("value", s.value)
        .putOpt("min", s.min)
        .putOpt("max", s.max)
        .putOpt("rangeMin", s.rangeMin)
        .putOpt("rangeMax", s.rangeMax)
        .putOpt("unit", s.unit)
        .put("fromEnchant", s.fromEnchant)
        .putOpt("bonus", s.bonus)
        .put("kind", s.kind.name)

    private fun stat(o: JSONObject) = ParsedStat(
        key = o.optString("key"),
        label = o.optString("label"),
        value = o.dbl("value"),
        min = o.dbl("min"),
        max = o.dbl("max"),
        rangeMin = o.dbl("rangeMin"),
        rangeMax = o.dbl("rangeMax"),
        unit = o.str("unit"),
        fromEnchant = o.optBoolean("fromEnchant"),
        bonus = o.dbl("bonus"),
        kind = enum(o.str("kind"), StatKind.BASE),
    )

    private fun requirements(r: ParsedRequirements): JSONObject = JSONObject()
        .putOpt("world", r.world?.name)
        .putOpt("level", r.level)
        .putOpt("strength", r.strength)
        .putOpt("agility", r.agility)
        .putOpt("intellect", r.intellect)
        .put("classes", JSONArray(r.classes))
        .putOpt("healthPowder", r.healthPowder)
        .putOpt("manaPowder", r.manaPowder)

    private fun requirements(o: JSONObject) = ParsedRequirements(
        world = o.str("world")?.let { enum<ItemRank>(it, ItemRank.UNKNOWN) },
        level = o.int("level"),
        strength = o.int("strength"),
        agility = o.int("agility"),
        intellect = o.int("intellect"),
        classes = o.optJSONArray("classes")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
        healthPowder = o.int("healthPowder"),
        manaPowder = o.int("manaPowder"),
    )

    private fun effect(e: ParsedEffect): JSONObject = JSONObject()
        .putOpt("restores", e.restores)
        .putOpt("amount", e.amount)
        .putOpt("durationSec", e.durationSec)
        .putOpt("text", e.text)

    private fun effect(o: JSONObject) = ParsedEffect(
        restores = o.str("restores"),
        amount = o.int("amount"),
        durationSec = o.int("durationSec"),
        text = o.str("text"),
    )

    fun outcome(x: AdviceOutcome): JSONObject = JSONObject()
        .put("advice", JSONArray(x.advice.map(::advice)))
        .put("places", JSONArray(x.placeDecisions.map(::place)))
        .putOpt("dismantleWhy", x.dismantleWhy?.let(::place))
        .putOpt("comparisonHint", x.comparisonHint)
        .putOpt("comparisonHintPeerName", x.comparisonHintPeerName)
        .putOpt("comparisonHintPeerLocation", x.comparisonHintPeerLocation)
        .putOpt("equipFor", x.equipFor?.let { JSONArray(it) })

    fun outcome(o: JSONObject) = AdviceOutcome(
        advice = o.array("advice").map(::advice),
        placeDecisions = o.array("places").map(::place),
        dismantleWhy = o.optJSONObject("dismantleWhy")?.let(::place),
        comparisonHint = o.str("comparisonHint"),
        comparisonHintPeerName = o.str("comparisonHintPeerName"),
        comparisonHintPeerLocation = o.str("comparisonHintPeerLocation"),
        equipFor = if (o.has("equipFor") && !o.isNull("equipFor")) o.strings("equipFor") else null,
    )

    private fun advice(a: Advice): JSONObject = JSONObject()
        .put("verdict", a.verdict.name)
        .put("title", a.title)
        .put("why", a.why)
        .putOpt("whomOrWhere", a.whomOrWhere)
        .putOpt("itemName", a.itemName)
        .put("priority", a.priority)

    private fun advice(o: JSONObject) = Advice(
        verdict = enum(o.str("verdict"), Verdict.KEEP),
        title = o.optString("title"),
        why = o.optString("why"),
        whomOrWhere = o.str("whomOrWhere"),
        itemName = o.str("itemName"),
        priority = o.optInt("priority"),
    )

    private fun place(p: PlaceDecision): JSONObject = JSONObject()
        .put("title", p.title)
        .put("kind", p.kind.name)
        .put("summary", p.summary)
        .put("detail", p.detail)

    private fun place(o: JSONObject) = PlaceDecision(
        title = o.optString("title"),
        kind = enum(o.str("kind"), PlaceKind.CHARACTER),
        summary = o.optString("summary"),
        detail = o.optString("detail"),
    )

    fun review(r: StatsReview): JSONObject = JSONObject()
        .put("character", r.character)
        .put("changes", JSONArray(r.changes))
        .put("advice", JSONArray(r.advice.map(::reviewAdvice)))
        .put("waiting", JSONArray(r.waiting))
        .put("flasksReviewed", r.flasksReviewed)
        .put("empty", r.empty)
        .put("followUp", followUp(r.followUp))

    private fun followUp(f: ReviewFollowUp): JSONObject = JSONObject()
        .put("slots", JSONArray(f.slots.map { it.name }))
        .put("before", JSONArray(f.before.map { (path, b) ->
            JSONObject()
                .put("path", path)
                .putOpt("level", b.level)
                .put("totals", JSONObject(b.totals))
                .put("dropped", b.dropped)
        }))

    private fun followUp(o: JSONObject) = ReviewFollowUp(
        slots = o.strings("slots").map { enum(it, Slot.UNKNOWN) }.filter { it != Slot.UNKNOWN }.toSet(),
        before = o.array("before").associate { b ->
            val totals = b.optJSONObject("totals") ?: JSONObject()
            b.optString("path") to ReviewBaseline(
                level = b.int("level"),
                totals = totals.keys().asSequence().associateWith { totals.getInt(it) },
                dropped = b.optBoolean("dropped"),
            )
        },
    )

    /**
     * Списки без `followUp` сохранены до v0.1.94 и могут содержать цепочки шагов.
     * Любой сохранённый список сворачивается до одного совета.
     */
    fun review(o: JSONObject): StatsReview {
        val saved = o.optJSONObject("followUp")
        val review = if (saved == null) StatsChangeAdvisor.withoutChains(savedReview(o))
        else savedReview(o).copy(followUp = followUp(saved))
        return StatsChangeAdvisor.restored(review)
    }

    private fun savedReview(o: JSONObject) = StatsReview(
        character = o.optString("character"),
        changes = o.strings("changes"),
        advice = o.array("advice").map(::reviewAdvice),
        waiting = o.strings("waiting"),
        flasksReviewed = o.optBoolean("flasksReviewed"),
        empty = o.optString("empty", StatsReview.EMPTY),
    )

    private fun reviewAdvice(a: ReviewAdvice): JSONObject = JSONObject()
        .put("verdict", a.verdict.name)
        .put("action", a.action)
        .put("item", a.item)
        .putOpt("whom", a.whom)
        .put("slot", a.slot)
        .put("where", a.where)
        .putOpt("current", a.current)
        .putOpt("access", a.access)
        .put("why", a.why)
        .put("warning", a.warning)
        .putOpt("move", a.move?.let(::move))
        .putOpt("instance", a.instance)

    private fun reviewAdvice(o: JSONObject) = ReviewAdvice(
        verdict = enum(o.str("verdict"), Verdict.KEEP),
        action = o.optString("action"),
        item = o.optString("item"),
        whom = o.str("whom"),
        slot = o.optString("slot"),
        where = o.optString("where"),
        current = o.str("current"),
        access = o.str("access"),
        why = o.optString("why"),
        warning = o.optBoolean("warning"),
        move = o.optJSONObject("move")?.let(::move),
        instance = o.str("instance"),
    )

    private fun move(m: Move): JSONObject = JSONObject()
        .put("kind", m.kind.name)
        .put("item", ref(m.item))
        .putOpt("target", m.target)
        .put("thenEquip", m.thenEquip)
        .put("afterReplacement", m.afterReplacement)
        .putOpt("number", m.number)
        .putOpt("replacement", m.replacement?.let(::ref))

    private fun move(o: JSONObject) = Move(
        kind = enum(o.str("kind"), MoveKind.STASH),
        item = ref(o.getJSONObject("item")),
        target = o.str("target"),
        thenEquip = o.optBoolean("thenEquip"),
        afterReplacement = o.optBoolean("afterReplacement"),
        number = o.int("number"),
        replacement = o.optJSONObject("replacement")?.let(::ref),
    )

    private fun ref(r: ItemRef): JSONObject = JSONObject()
        .put("place", r.place.name)
        .put("path", r.path)
        .put("name", r.name)
        .put("quality", r.quality)
        .put("params", r.params)
        .putOpt("row", r.row)

    private fun ref(o: JSONObject) = ItemRef(
        place = enum(o.str("place"), Place.BACKPACK),
        path = o.optString("path"),
        name = o.optString("name"),
        quality = o.optString("quality"),
        params = o.optString("params"),
        row = o.int("row"),
    )

    private inline fun <reified E : Enum<E>> enum(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.int(key: String): Int? =
        if (has(key) && !isNull(key)) getInt(key) else null

    private fun JSONObject.dbl(key: String): Double? =
        if (has(key) && !isNull(key)) getDouble(key) else null

    private fun JSONObject.array(key: String): List<JSONObject> =
        optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    private fun JSONObject.strings(key: String): List<String> =
        optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
}
