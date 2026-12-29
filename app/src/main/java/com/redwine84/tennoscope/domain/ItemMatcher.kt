package com.redwine84.tennoscope.domain

object ItemMatcher {
    private fun normalize(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+"), " ")
    fun match(ocrText: String, dictionary: Collection<String>): Pair<String, Double>? {
        val query = normalize(ocrText)
        if (query.isBlank()) return null
        return dictionary.map { candidate ->
            val target = normalize(candidate)
            val score = when {
                query == target -> 1.0
                query.contains(target) || target.contains(query) -> minOf(query.length, target.length).toDouble() / maxOf(query.length, target.length)
                else -> similarity(query, target)
            }
            candidate to score
        }.maxByOrNull { it.second }?.takeIf { it.second >= 0.62 }
    }
    private fun similarity(a: String, b: String): Double {
        val previous = IntArray(b.length + 1) { it }
        var old = previous.copyOf()
        for (i in a.indices) {
            old[0] = i + 1
            for (j in b.indices) old[j + 1] = minOf(old[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            for (j in previous.indices) previous[j] = old[j]
        }
        return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length, 1)
    }
}
