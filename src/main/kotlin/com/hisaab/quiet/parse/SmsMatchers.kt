package com.hisaab.quiet.parse

import java.util.IdentityHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.regex.Matcher

/**
 * Android matchers own native memory. Reuse them only for boolean checks in a
 * synchronous parse batch. A match result that escapes must use a fresh matcher.
 */
object SmsMatchers {
    // Parsing, the rebuild and attention use about 900 distinct rules. A full pool starts over rather than
    // refusing new rules, so the rules in use stay pooled; dropped matchers are freed by the GC.
    private const val MAX_RULES = 2_048
    private class Batch {
        val matchers = IdentityHashMap<Regex, Matcher>()
    }

    private val idle = ArrayBlockingQueue<Batch>(2)
    private val current = ThreadLocal<Batch>()

    fun <T> batch(block: () -> T): T {
        if (current.get() != null) return block()
        val batch = idle.poll() ?: Batch()
        current.set(batch)
        try {
            return block()
        } finally {
            current.remove()
            // Release message references before the next batch or an idle period.
            for (matcher in batch.matchers.values) matcher.reset("")
            idle.offer(batch)
        }
    }

    /** The batch's matcher for [rule], reset to [text]; null outside a batch. */
    private fun pooled(rule: Regex, text: CharSequence): Matcher? {
        val pool = current.get()?.matchers ?: return null
        pool[rule]?.let { return it.reset(text) }
        if (pool.size >= MAX_RULES) pool.clear()
        return rule.toPattern().matcher(text).also { pool[rule] = it }
    }

    /**
     * [Regex.find] on a pooled matcher. The result is a copy (strings and ranges), so it may escape;
     * [MatchResult.next] runs the regex again from where this match ended.
     */
    fun find(rule: Regex, text: String, startIndex: Int = 0): MatchResult? {
        val matcher = pooled(rule, text) ?: return rule.find(text, startIndex)
        if (!matcher.find(startIndex)) return null
        return Snapshot(rule, text, matcher)
    }

    private class Snapshot(private val rule: Regex, private val input: String, m: Matcher) : MatchResult {
        override val range: IntRange = m.start() until m.end()
        override val value: String = m.group()
        private val parts: List<MatchGroup?> = List(m.groupCount() + 1) { i ->
            val start = m.start(i)
            if (start < 0) null else MatchGroup(m.group(i), start until m.end(i))
        }
        override val groupValues: List<String> = parts.map { it?.value ?: "" }
        override val groups: MatchGroupCollection = object : MatchGroupCollection, AbstractCollection<MatchGroup?>() {
            override val size get() = parts.size
            override fun iterator() = parts.iterator()
            override fun get(index: Int) = parts.getOrNull(index)
        }
        override fun next(): MatchResult? {
            val from = range.last + if (range.isEmpty()) 2 else 1
            return if (from <= input.length) find(rule, input, from) else null
        }
    }

    /** How many regexes the current batch holds a matcher for (tests and benchmarks). */
    fun poolSize(): Int = current.get()?.matchers?.size ?: -1

    /** [Regex.replace] with a replacement string (`matcher(text).replaceAll`), on a pooled matcher. */
    fun replace(rule: Regex, text: CharSequence, replacement: String): String {
        val matcher = pooled(rule, text) ?: return rule.replace(text, replacement)
        return matcher.replaceAll(replacement)
    }

    fun contains(rule: Regex, text: String): Boolean {
        val matcher = pooled(rule, text) ?: return rule.containsMatchIn(text)
        return matcher.find()
    }
}

fun Regex.matchesPart(text: String) = SmsMatchers.contains(this, text)
fun CharSequence.replacePart(regex: Regex, replacement: String) = SmsMatchers.replace(regex, this, replacement)
fun Regex.replacePart(text: CharSequence, replacement: String) = SmsMatchers.replace(this, text, replacement)
fun Regex.findPart(text: String, startIndex: Int = 0) = SmsMatchers.find(this, text, startIndex)
