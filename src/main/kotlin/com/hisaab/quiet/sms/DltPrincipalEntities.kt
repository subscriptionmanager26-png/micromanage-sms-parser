package com.hisaab.quiet.sms

import java.util.Locale

/**
 * TRAI DLT principal entity names keyed by header middle segment (e.g. HDFCBK → HDFC BANK LIMITED).
 * The parser only looks names up; whoever runs it supplies the table with [load] (the Android app reads
 * it from its bundled JSON asset). Empty until then, and the parser still works without it.
 */
object DltPrincipalEntities {
    @Volatile
    private var byHeaderKey: Map<String, String> = emptyMap()

    val isLoaded: Boolean get() = byHeaderKey.isNotEmpty()

    /** Loads the table once; [read] runs only when nothing is loaded yet. Keys are matched case-insensitively. */
    fun ensureLoaded(read: () -> Map<String, String>) {
        if (isLoaded) return
        synchronized(this) {
            if (isLoaded) return
            byHeaderKey = normalize(read())
        }
    }

    fun setForTests(mapping: Map<String, String>) {
        byHeaderKey = mapping
    }

    fun principalName(senderKey: String): String? =
        byHeaderKey[senderKey.uppercase(Locale.ENGLISH)]

    private fun normalize(raw: Map<String, String>): Map<String, String> = buildMap {
        for ((key, value) in raw) {
            val name = value.trim()
            if (name.isNotEmpty()) put(key.uppercase(Locale.ENGLISH), name)
        }
    }
}
