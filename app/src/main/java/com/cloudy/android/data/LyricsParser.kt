package com.cloudy.android.data

import com.cloudy.android.model.LyricLine
import com.cloudy.android.model.LyricWord
import com.cloudy.android.model.LyricsData
import java.io.StringReader
import java.text.Normalizer
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

object LyricsParser {
    private val lrcTime = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
    private val enhancedTime = Regex("<(\\d+):(\\d+)(?:[.:](\\d+))?>")
    private val yrcLine = Regex("^\\[(\\d+),(\\d+)]")
    private val yrcWord = Regex("\\((\\d+),(\\d+),\\d+\\)")
    private val offsetTag = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE)
    private const val TOLERANCE_MS = 150L

    fun parse(
        lrc: String = "",
        yrc: String = "",
        translation: String = "",
        romanization: String = "",
        songId: Long = 0L,
        ttml: String = "",
    ): LyricsData {
        val wordLines = parseYrc(yrc).ifEmpty { parseTtml(ttml) }
        val timedLines = parseLrc(lrc).filter { it.text.isNotBlank() }
        var lines = wordLines.ifEmpty { timedLines }
        lines = mergeAuxiliary(lines, parseLrc(translation), timedLines, false)
        lines = mergeAuxiliary(lines, parseLrc(romanization), timedLines, true)
        val instrumental = lines.any {
            it.text.contains("纯音乐") && (it.text.contains("欣赏") || it.text.contains("请"))
        }
        return LyricsData(
            songId = songId,
            lines = lines,
            isInstrumental = instrumental,
            hasWordTiming = wordLines.any { it.words.isNotEmpty() } || enhancedTime.containsMatchIn(lrc),
            hasTranslation = lines.any { it.translation.isNotBlank() },
            hasRomanization = lines.any { it.romanization.isNotBlank() },
        )
    }

    fun parseYrc(text: String): List<LyricLine> = text.lineSequence().mapNotNull { raw ->
        val line = yrcLine.find(raw.trim()) ?: return@mapNotNull null
        val start = line.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val duration = line.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        val content = raw.trim().substring(line.range.last + 1)
        val matches = yrcWord.findAll(content).toList()
        val words = mutableListOf<LyricWord>()
        matches.forEachIndexed { index, match ->
            val wordStart = match.groupValues[1].toLongOrNull() ?: return@forEachIndexed
            val wordDuration = match.groupValues[2].toLongOrNull() ?: return@forEachIndexed
            val wordText = content.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: content.length)
            if (wordText.isBlank()) {
                if (words.isNotEmpty() && wordText.isNotEmpty()) {
                    words[words.lastIndex] = words.last().copy(text = words.last().text + " ")
                }
            } else {
                words += LyricWord(wordStart, wordDuration, wordText)
            }
        }
        val lineText = words.joinToString("") { it.text }.trim()
        if (lineText.isEmpty()) null else LyricLine(start, duration, lineText, words = words)
    }.sortedBy { it.startMs }.toList()

    fun parseLrc(text: String): List<LyricLine> {
        val offset = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()
        text.lineSequence().forEach { raw ->
            val times = lrcTime.findAll(raw).toList()
            val content = if (times.isEmpty()) raw.trim() else raw.substring(times.last().range.last + 1).trim()
            val markers = enhancedTime.findAll(content).toList()
            val starts = times.mapNotNull { lrcTimestamp(it) }.ifEmpty {
                markers.firstOrNull()?.let { listOfNotNull(lrcTimestamp(it)) } ?: emptyList()
            }
            starts.forEach { originalStart ->
                val shift = originalStart - (starts.firstOrNull() ?: originalStart) + offset
                val words = markers.mapIndexedNotNull { index, marker ->
                    val at = lrcTimestamp(marker) ?: return@mapIndexedNotNull null
                    val end = markers.getOrNull(index + 1)?.let { lrcTimestamp(it) }
                    val wordText = content.substring(marker.range.last + 1, markers.getOrNull(index + 1)?.range?.first ?: content.length)
                    if (wordText.isEmpty()) null else LyricWord(
                        (at + shift).coerceAtLeast(0), (end?.minus(at) ?: 0).coerceAtLeast(0), wordText,
                    )
                }
                val lineText = enhancedTime.replace(content, "").trim()
                lines += LyricLine((originalStart + offset).coerceAtLeast(0), text = lineText, words = words)
            }
        }
        val sorted = lines.sortedBy { it.startMs }
        return sorted.mapIndexed { index, line ->
            val next = (index + 1 until sorted.size).firstOrNull { sorted[it].startMs > line.startMs }?.let { sorted[it].startMs }
            val end = minOf(line.startMs + 6000, next ?: Long.MAX_VALUE)
            val words = if (line.words.isEmpty()) spreadWords(line.text, line.startMs, end) else {
                line.words.mapIndexed { wordIndex, word ->
                    if (wordIndex == line.words.lastIndex && word.durationMs == 0L) {
                        word.copy(durationMs = (end - word.startMs).coerceAtLeast(0))
                    } else word
                }
            }
            line.copy(durationMs = maxOf(end, words.maxOfOrNull { it.endMs } ?: end) - line.startMs, words = words)
        }
    }

    /** Reads AMLL/Apple-style TTML; translation/romanization spans never become sung words. */
    fun parseTtml(text: String): List<LyricLine> {
        if (text.isBlank()) return emptyList()
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                // Android XML providers vary. An entity resolver below also prevents external reads.
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val builder = factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> InputSource(StringReader("")) }
                setErrorHandler(DefaultHandler())
            }
            val document = builder.parse(InputSource(StringReader(text)))
            val paragraphs = document.getElementsByTagNameNS("*", "p")
            buildList {
                for (index in 0 until paragraphs.length) {
                    val paragraph = paragraphs.item(index) as? Element ?: continue
                    val words = mutableListOf<LyricWord>()
                    val plain = StringBuilder()
                    val translation = StringBuilder()
                    val roman = StringBuilder()
                    fun visit(node: Node, activeWord: Int = -1) {
                        if (node is Element) {
                            val role = attribute(node, "role")
                            when (role) {
                                "x-bg" -> return
                                "x-translation" -> { translation.append(node.textContent); return }
                                "x-roman", "x-romanization" -> { roman.append(node.textContent); return }
                            }
                            val begin = ttmlTime(attribute(node, "begin"))
                            val end = ttmlTime(attribute(node, "end"))
                                ?: ttmlTime(attribute(node, "dur"))?.let { (begin ?: 0) + it }
                            var wordIndex = activeWord
                            if (node !== paragraph && begin != null && end != null) {
                                words += LyricWord(begin, (end - begin).coerceAtLeast(0), "")
                                wordIndex = words.lastIndex
                            }
                            val children = node.childNodes
                            for (child in 0 until children.length) visit(children.item(child), wordIndex)
                        } else if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
                            val value = node.nodeValue.orEmpty().replace(Regex("\\s+"), " ")
                            plain.append(value)
                            val target = if (activeWord >= 0) activeWord else words.lastIndex
                            if (target >= 0) words[target] = words[target].copy(text = words[target].text + value)
                        }
                    }
                    visit(paragraph)
                    val keptWords = words.filter { it.text.isNotBlank() }
                    val lineText = plain.toString().trim()
                    if (lineText.isBlank()) continue
                    val begin = ttmlTime(attribute(paragraph, "begin"))
                        ?: keptWords.minOfOrNull { it.startMs } ?: 0L
                    val start = minOf(begin, keptWords.minOfOrNull { it.startMs } ?: begin)
                    val end = ttmlTime(attribute(paragraph, "end"))
                        ?: ttmlTime(attribute(paragraph, "dur"))?.let { begin + it } ?: start
                    add(LyricLine(start, (maxOf(end, keptWords.maxOfOrNull { it.endMs } ?: end) - start).coerceAtLeast(0),
                        lineText, translation.toString().trim(), roman.toString().trim(), keptWords))
                }
            }.sortedBy { it.startMs }
        }.getOrDefault(emptyList())
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (lines[middle].startMs <= positionMs) low = middle + 1 else high = middle
        }
        return low - 1
    }

    fun wordProgress(word: LyricWord, positionMs: Long): Float = when {
        positionMs < word.startMs -> 0f
        word.durationMs <= 0L -> 1f
        else -> ((positionMs - word.startMs).toDouble() / word.durationMs).toFloat().coerceIn(0f, 1f)
    }

    private fun lrcTimestamp(match: MatchResult): Long? {
        val minutes = match.groupValues[1].toLongOrNull() ?: return null
        val seconds = match.groupValues[2].toLongOrNull() ?: return null
        val fraction = match.groupValues[3].take(3).padEnd(3, '0').toLongOrNull() ?: 0L
        if (minutes > (Long.MAX_VALUE - 60_000) / 60_000 || seconds > 59) return null
        return minutes * 60_000 + seconds * 1000 + fraction
    }

    private fun ttmlTime(raw: String): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val total = when {
            value.endsWith("ms") -> value.dropLast(2).toDoubleOrNull()
            value.endsWith("h") -> value.dropLast(1).toDoubleOrNull()?.times(3_600_000)
            value.endsWith("m") -> value.dropLast(1).toDoubleOrNull()?.times(60_000)
            else -> {
                var seconds = 0.0
                for (part in value.removeSuffix("s").split(':')) {
                    seconds = seconds * 60 + (part.toDoubleOrNull() ?: return null)
                }
                seconds * 1000
            }
        } ?: return null
        return if (total.isFinite() && total >= 0 && total < Long.MAX_VALUE.toDouble()) total.toLong() else null
    }

    private fun attribute(element: Element, localName: String): String {
        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            if ((attribute.localName ?: attribute.nodeName) == localName) return attribute.nodeValue.orEmpty()
        }
        return ""
    }

    private fun spreadWords(text: String, start: Long, end: Long): List<LyricWord> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() { if (current.isNotEmpty()) { parts += current.toString(); current.setLength(0) } }
        text.codePoints().forEach { point ->
            when {
                Character.isWhitespace(point) -> { if (current.isNotEmpty()) { current.append(' '); flush() } }
                point in 0x3400..0x9fff || point in 0x20000..0x3134f || point in 0x3040..0x30ff ||
                    point in 0xac00..0xd7af -> { flush(); parts += String(Character.toChars(point)) }
                else -> current.appendCodePoint(point)
            }
        }
        flush()
        val weights = parts.map { it.trim().codePointCount(0, it.trim().length) }
        val total = weights.sum().coerceAtLeast(1)
        val span = ((end - start).coerceAtLeast(0) * 0.85).toLong()
        var at = start
        return parts.mapIndexed { index, part ->
            val duration = span * weights[index] / total
            LyricWord(at, duration, part).also { at += duration }
        }
    }

    private fun nearest(lines: List<LyricLine>, at: Long, allowed: (Int) -> Boolean = { true }): Int =
        lines.indices.filter(allowed).minByOrNull { abs(lines[it].startMs - at) }
            ?.takeIf { abs(lines[it].startMs - at) <= TOLERANCE_MS } ?: -1

    private fun mergeAuxiliary(
        original: List<LyricLine>, auxiliary: List<LyricLine>, lrc: List<LyricLine>, roman: Boolean,
    ): List<LyricLine> {
        val result = original.toMutableList()
        val used = BooleanArray(auxiliary.size)
        fun empty(index: Int): Boolean = if (roman) result[index].romanization.isBlank() else result[index].translation.isBlank()
        fun assign(index: Int, text: String) {
            result[index] = if (roman) result[index].copy(romanization = text) else result[index].copy(translation = text)
        }
        auxiliary.forEachIndexed { index, line ->
            val target = nearest(result, line.startMs, ::empty)
            if (target >= 0 && line.text.isNotBlank()) { assign(target, line.text); used[index] = true }
        }
        // YRC and ordinary LRC may differ by seconds. Pair their original words before moving translations.
        val pairs = align(result, lrc)
        lrc.forEachIndexed { index, line ->
            val target = pairs[index]
            if (target >= 0 && empty(target)) {
                val source = nearest(auxiliary, line.startMs) { !used[it] && auxiliary[it].text.isNotBlank() }
                if (source >= 0) { assign(target, auxiliary[source].text); used[source] = true }
            }
        }
        return result
    }

    private fun textKey(text: String): String = buildString {
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)
            .codePoints().filter { Character.isLetterOrDigit(it) }.forEach { appendCodePoint(it) }
    }

    private fun align(to: List<LyricLine>, from: List<LyricLine>): IntArray {
        val targets = to.map { textKey(it.text) }
        val sources = from.map { textKey(it.text) }
        val targetCounts = targets.groupingBy { it }.eachCount()
        val sourceCounts = sources.groupingBy { it }.eachCount()
        val gaps = sources.indices.filter { sources[it].isNotEmpty() && sourceCounts[sources[it]] == 1 && targetCounts[sources[it]] == 1 }
            .map { to[targets.indexOf(sources[it])].startMs - from[it].startMs }.sorted()
        val offset = gaps.getOrNull(gaps.size / 2) ?: 0L
        val taken = BooleanArray(to.size)
        val pairs = IntArray(from.size) { -1 }
        sources.forEachIndexed { index, key ->
            if (key.isNotEmpty()) {
                val target = targets.indices.filter { !taken[it] && targets[it] == key }
                    .minByOrNull { abs(to[it].startMs - from[index].startMs - offset) }
                if (target != null && abs(to[target].startMs - from[index].startMs - offset) < 5000) {
                    pairs[index] = target
                    taken[target] = true
                }
            }
        }
        from.forEachIndexed { index, line ->
            if (pairs[index] < 0) {
                val target = nearest(to, line.startMs + offset) { !taken[it] }
                if (target >= 0) { pairs[index] = target; taken[target] = true }
            }
        }
        return pairs
    }
}
