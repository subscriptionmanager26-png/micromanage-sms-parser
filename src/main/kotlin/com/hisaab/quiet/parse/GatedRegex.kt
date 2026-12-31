package com.hisaab.quiet.parse

/**
 * A regex plus a cheap pre-check: the longest piece of plain text every match must contain.
 * When the SMS doesn't contain that text the regex can't match, so it isn't run at all.
 * Gives exactly the same answers as the regex alone; only skips work.
 */
class GatedRegex(val regex: Regex) {
    private val ignoreCase: Boolean = regex.pattern.startsWith("(?i)") || RegexOption.IGNORE_CASE in regex.options
    /** Required literal (lower-case when the regex ignores case), or null when none could be proven. */
    val gate: String? = requiredLiteral(regex.pattern)?.let { if (ignoreCase) it.lowercase() else it }

    /** [lower] must be `body.lowercase()`; pass it in so a list of regexes lower-cases the SMS once. */
    fun containsMatchIn(body: String, lower: String): Boolean {
        val g = gate
        if (g != null && !(if (ignoreCase) lower else body).contains(g)) return false
        return regex.matchesPart(body)
    }

    companion object {
        private const val MIN_GATE = 3

        /**
         * Longest run of plain characters at the top level of [pattern] (outside groups and classes),
         * when the pattern has no top-level alternation. Characters made optional by a following
         * quantifier are dropped. Returns null when nothing safe is found.
         */
        fun requiredLiteral(pattern: String): String? {
            var p = pattern
            if (p.startsWith("(?i)")) p = p.substring(4)
            if (p.startsWith("(?") && !p.startsWith("(?:")) {
                // Other leading flag groups: give up rather than reason about them.
                if (Regex("""^\(\?[a-zA-Z-]+\)""").containsMatchIn(p)) return null
            }
            var best = ""
            val run = StringBuilder()
            var depth = 0
            var i = 0
            fun endRun(dropLast: Boolean) {
                if (dropLast && run.isNotEmpty()) run.setLength(run.length - 1)
                if (run.length > best.length) best = run.toString()
                run.setLength(0)
            }
            while (i < p.length) {
                val c = p[i]
                when {
                    c == '\\' -> {
                        // An escape (\b, \s, \d, \., \Q…): never part of a run. A following quantifier
                        // applies to the escape itself, so the run before it stays whole.
                        endRun(false)
                        i += 2
                        continue
                    }
                    c == '[' -> {
                        endRun(false)
                        i++
                        if (i < p.length && p[i] == '^') i++
                        if (i < p.length && p[i] == ']') i++
                        while (i < p.length && p[i] != ']') {
                            if (p[i] == '\\') i++
                            i++
                        }
                        i++
                        continue
                    }
                    c == '(' -> { endRun(false); depth++ }
                    c == ')' -> { endRun(false); depth-- }
                    c == '|' -> if (depth == 0) return null else endRun(false)
                    depth > 0 -> {}
                    c == '?' || c == '*' || c == '{' -> endRun(true)
                    c == '+' || c == '.' || c == '^' || c == '$' || c == '}' -> endRun(false)
                    c.isLetterOrDigit() || c == ' ' || c == '-' || c == ',' || c == ':' || c == '/' || c == '\'' -> run.append(c)
                    else -> endRun(false)
                }
                i++
            }
            endRun(false)
            if (depth != 0) return null
            val trimmed = best
            return trimmed.takeIf { it.trim().length >= MIN_GATE }
        }
    }
}
