package com.hisaab.quiet.parse

import java.util.concurrent.ConcurrentHashMap

/**
 * Only rule literals go in this table, never message text. Compile on first use so
 * one bank's parser does not pay to compile every other bank's extraction rules.
 */
object SmsRules {
    /** Distinct rule literals in the app are about 1,000; past this, rules still work but recompile on every use. */
    const val LIMIT = 4096
    private val rules = ConcurrentHashMap<String, Rule>()

    private class Rule(pattern: String, val index: Int) {
        val regex = Regex(pattern)
        // A leading ASCII word is necessary only when there is no alternative.
        // Drop the last letter for quantifiers that can make it optional.
        val prefix: String? = if (pattern.startsWith("(?i)") && '|' !in pattern) {
            val rest = pattern.substring(4).removePrefix("^").removePrefix("\\b")
            val word = rest.takeWhile { it in 'a'..'z' || it in 'A'..'Z' || it == ' ' }
            val required = when (rest.getOrNull(word.length)) {
                '?', '*', '{' -> word.dropLast(1)
                else -> word
            }
            required.takeIf { it.trim().length >= 3 }?.lowercase()
        } else null
    }

    private fun rule(pattern: String): Rule = rules[pattern] ?: synchronized(rules) {
        rules[pattern] ?: if (rules.size < LIMIT) {
            Rule(pattern, rules.size).also { rules[pattern] = it }
        } else Rule(pattern, -1)
    }

    fun regex(pattern: String): Regex = rule(pattern).regex

    /** Number of cached rule literals, for tests that guard the table size. */
    fun size(): Int = rules.size

    // Per worker, only the most recently checked text and a fixed-size result table.
    private class Checks {
        var input: String? = null
        var lower: String? = null
        val answers = ByteArray(LIMIT)
        fun check(text: String, rule: Rule): Boolean {
            if (rule.index < 0) return rule.regex.matchesPart(text)
            if (input !== text) {
                input = text
                answers.fill(0)
                // Fall back to the regex for Unicode case folding outside ASCII.
                lower = if (text.all { it.code < 128 || it == '₹' }) text.lowercase() else null
            }
            when (answers[rule.index].toInt()) {
                1 -> return true
                2 -> return false
            }
            val match = (rule.prefix == null || lower?.contains(rule.prefix) != false) &&
                rule.regex.matchesPart(text)
            answers[rule.index] = if (match) 1 else 2
            return match
        }
    }
    private val checks = ThreadLocal.withInitial { Checks() }
    fun contains(pattern: String, body: String) = checks.get().check(body, rule(pattern))
}
