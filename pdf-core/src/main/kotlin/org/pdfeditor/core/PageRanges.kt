package org.pdfeditor.core

/** Page lists typed by the user: "1-3, 5, 8-" (1-based, as printed) to 0-based page numbers. */
object PageRanges {
    /** The pages in [text] for a document of [count] pages, in the order typed; "all" or empty = every page. */
    fun parse(text: String, count: Int): List<Int> {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t == "all") return (0 until count).toList()
        val out = ArrayList<Int>()
        for (part in t.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }) {
            val m = Regex("(\\d*)\\s*-\\s*(\\d*)").matchEntire(part)
            if (m != null) {
                val a = m.groupValues[1].ifEmpty { "1" }.toInt()
                val b = m.groupValues[2].ifEmpty { "$count" }.toInt()
                require(a in 1..count && b in 1..count) { "\"$part\": pages go from 1 to $count" }
                if (a <= b) for (p in a..b) out.add(p - 1) else for (p in a downTo b) out.add(p - 1)
            } else {
                val n = part.toIntOrNull() ?: throw IllegalArgumentException("\"$part\" is not a page number")
                require(n in 1..count) { "Page $n: pages go from 1 to $count" }
                out.add(n - 1)
            }
        }
        return out
    }
}
