package com.cloudy.android.ui.nowplaying

import com.cloudy.android.model.LyricWord
import kotlin.math.*

internal data class PartitaRow(val words: List<LyricWord>, val x: Float, val y: Float, val scale: Float, val left: Boolean)
internal data class TiltPart(val words: List<LyricWord>, var lean: Boolean = false, var tail: Boolean = false)

private fun isMark(ch: Int) = Character.isWhitespace(ch) || Character.getType(ch) in setOf(
    Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
    Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
    Character.OTHER_PUNCTUATION.toInt())

internal fun stageUnits(words: List<LyricWord>): List<List<LyricWord>> {
    val units = mutableListOf<List<LyricWord>>()
    var from = 0
    for ((i, word) in words.withIndex()) {
        if (i == from && units.isNotEmpty() && word.text.codePoints().allMatch(::isMark)) {
            units[units.lastIndex] = units.last() + word
            from = i + 1
            continue
        }
        val last = word.text.takeIf { it.isNotEmpty() }?.let { it.codePointBefore(it.length) }
        if (i == words.lastIndex || last != null && isMark(last) && last !in intArrayOf(39, 0x2019, 45)) {
            val length = i + 1 - from
            val count = if (length <= 6) 1 else (length + 3) / 4
            repeat(count) { k -> units.add(words.subList(from + length * k / count, from + length * (k + 1) / count)) }
            from = i + 1
        }
    }
    return units
}

internal fun wordsLength(words: List<LyricWord>) = words.sumOf { it.text.trim().codePointCount(0, it.text.trim().length) }

/** ui_stage_styles.go: partitaRows, including the same random call sequence. */
internal fun partitaRows(words: List<LyricWord>, startMs: Long, height: Float): List<PartitaRow> {
    val units = stageUnits(words)
    if (units.isEmpty()) return emptyList()
    val seed = startMs / 1000.0
    var offset = 0.0
    fun random(): Float { offset++; return StageMotion.random(seed, offset) }
    val count = min(units.size, max(1, (height * .65f / 100f).toInt()))
    var left = units.size; var unit = 0
    return List(count) { i ->
        var n = left
        if (i < count - 1) {
            val average = left.toFloat() / (count - i)
            n = min(ceil(average * 1.5f).toInt(), max(1, floor(average + (random() - .5f) * average + .5f).toInt()))
        }
        n = max(1, min(n, left - (count - i - 1)))
        val stagger = 20f + random() * 80f
        val row = PartitaRow(units.subList(unit, unit + n).flatten(), if (i % 2 == 0) -stagger else stagger,
            (i - (count - 1) / 2f) * 2.5f, .8f + random() * .9f, i % 2 == 0)
        unit += n; left -= n
        row
    }
}

private fun splitParts(units: List<List<LyricWord>>, count: Int): List<TiltPart> {
    val before = IntArray(units.size + 1)
    units.forEachIndexed { i, words -> before[i + 1] = before[i] + wordsLength(words) }
    val total = before.last().toFloat()
    val parts = mutableListOf<TiltPart>()
    var from = 0
    for (k in 1 until count) {
        var at = -1; var best = 0f
        for (cut in from + 1..units.size - (count - k)) {
            var distance = abs(before[cut] - total * k / count)
            val last = units[cut - 1].last().text.trim().takeIf { it.isNotEmpty() }?.let { it.codePointBefore(it.length) }
            if (last != null && !Character.isWhitespace(last) && isMark(last)) distance -= total * .15f
            if (at < 0 || distance < best) { at = cut; best = distance }
        }
        parts.add(TiltPart(units.subList(from, at).flatten()))
        from = at
    }
    parts.add(TiltPart(units.subList(from, units.size).flatten()))
    return parts
}

internal fun tiltParts(words: List<LyricWord>, startMs: Long, fits: (List<TiltPart>) -> Boolean): List<TiltPart> {
    val units = stageUnits(words)
    if (units.isEmpty()) return emptyList()
    val seed = startMs / 1000.0
    val score = ln(wordsLength(words) + 4.0) / ln(24.0) * (StageMotion.random(seed, 1.0) * .6f + .7f) * .75
    var count = listOf(.45, 1.05, 1.7).indexOfFirst { score < it }.let { if (it < 0) 4 else it + 1 }
    while (true) {
        val parts = splitParts(units, min(count, units.size))
        val lean = parts.indices.filter { StageMotion.random(seed, 100.0 + it) < .35f }
        if (lean.isNotEmpty()) parts[lean[(StageMotion.random(seed, 200.0) * lean.size).toInt()]].lean = true
        if (count >= 4 || count >= units.size || fits(parts)) {
            if (parts.size > 1 && !parts.last().lean) {
                val last = wordsLength(parts.last().words); val previous = wordsLength(parts[parts.lastIndex - 1].words)
                parts.last().tail = last <= 2 && last * 2 <= previous
            }
            return parts
        }
        count++
    }
}
