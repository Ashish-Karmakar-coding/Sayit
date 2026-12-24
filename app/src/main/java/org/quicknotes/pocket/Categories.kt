package org.quicknotes.pocket

import kotlin.math.exp
import kotlin.math.sqrt

object Categories {
    const val OTHER = "Uncategorized"
    private val rows = checkNotNull(javaClass.getResourceAsStream("/categories.tsv"))
        .bufferedReader().useLines { lines -> lines.map { it.split('\t') }.toList() }
    val defaults = rows.first()
    private val bias = rows[1].map(String::toDouble)
    private val weights = rows.drop(2).associate { it.first() to it.drop(1).map(String::toDouble) }

    fun predict(text: String): String {
        val counts = Regex("[a-z]+").findAll(text.lowercase()).mapNotNull { weights[it.value] }.groupingBy { it }.eachCount()
        if (counts.isEmpty()) return OTHER
        val norm = sqrt(counts.entries.sumOf { (row, n) -> row[0] * row[0] * n * n })
        val scores = bias.mapIndexed { i, b ->
            b + counts.entries.sumOf { (row, n) -> row[i+1] * row[0] * n / norm }
        }
        val best = scores.indices.maxBy { scores[it] }
        return if (1.0 / scores.sumOf { exp(it - scores[best]) } >= .70) defaults[best] else OTHER
    }
}
