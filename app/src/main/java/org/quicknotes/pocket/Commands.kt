package org.quicknotes.pocket

enum class Kind(val label: String) { NOTE("Note"), TASK("To-do") }

sealed interface Action {
    data class Ask(val kind: Kind) : Action
    data class Save(val kind: Kind, val text: String) : Action
    data class Screenshot(val caption: String) : Action
    data object Cancel : Action
    data object Clarify : Action
}

/** Model weights and training data generator live in the repository. */
private class LinearModel(name: String) {
    private val rows = checkNotNull(javaClass.getResourceAsStream("/$name.tsv"))
        .bufferedReader().useLines { lines ->
            lines.associate { line ->
                val fields = line.split('\t')
                fields.first() to fields.drop(1).map(String::toDouble).toDoubleArray()
            }
        }

    fun score(features: Set<String>): DoubleArray {
        val scores = rows.getValue("bias").copyOf()
        for (key in features) {
            val row = rows[key] ?: continue
            for (i in scores.indices) scores[i] += row[i]
        }
        return scores
    }
}

object Commands {
    private val model by lazy { LinearModel("intent") }
    private val boundary by lazy { LinearModel("boundary") }
    private val token = Regex("[a-zA-Z0-9']+")
    private val repeated = Regex("""\b(\w+)(?:[,.!?\s]+\1\b){4,}""", RegexOption.IGNORE_CASE)
    private val destination = Regex("""^(?:add|put)\s+(.+?)\s+(?:to|on)\s+(?:(?:my|the|our|a)\s+)?(?:(?:to[\s-]?do|task)\s+)?list[.?!]*$""", RegexOption.IGNORE_CASE)
    private val negative = Regex("""\b(no|don't|dont|not|never|without|avoid|cancel|stop|how|why|when|where|what is)\b""")
    const val polite = """(?:(?:please|(?:can|could|would) you)[, ]+\s*){0,2}"""
    private const val listName = """(?:(?:my|the|our|a) )?(?:(?:to[ -]?do|task) )?list"""
    private val taskStart = Regex("""(?i)^$polite(?:(?:add|put) (?:this |it )?(?:to|on) $listName|(?:add|make|write|create|start|new) (?:(?:a|my|the) )?(?:new )?(?:task(?: list)?|to[ -]?do(?: list| item)?|list))\b""")
    private val noteStart = Regex("""(?i)^$polite(?:(?:add|make|write|create|take|new) (?:a )?(?:quick |new )?note|jot down|note down|write down)\b""")
    private val joiner = Regex("""(?i)^(?:and (?:then )?(?:add|write)|named|called|saying|that says)\b""")
    private fun content(words: String, start: MatchResult) = words.drop(start.value.length)
        .trimStart(' ', ':', ',', '-').replaceFirst(joiner, "").trimStart(' ', ':', ',', '-')

    fun taskBody(words: String): String? {
        taskStart.find(words)?.let {
            return content(words, it).replaceFirst(Regex("""(?i)^to +"""), "")
        }
        val reversed = destination.matchEntire(words.replaceFirst(Regex("(?i)^$polite"), "")) ?: return null
        return reversed.groupValues[1].trim().takeUnless { it.lowercase() in setOf("this","it") } ?: ""
    }

    fun explicitCreation(words: String) = noteStart.containsMatchIn(words) || taskBody(words) != null

    fun parse(speech: String, pending: Kind? = null): Action {
        val words = speech.trim().trim('“', '”', '"').trim()
        if (words.none { it.isLetterOrDigit() } || repeated.containsMatchIn(words)) return Action.Clarify
        val parts = token.findAll(words.replace('’','\'')).toList()
        val ws = parts.map { it.value.lowercase() }
        val normalized = ws.joinToString(" ")
        if (normalized.removePrefix("please ") in setOf("cancel","never mind","nevermind","stop","discard"))
            return Action.Cancel
        // Follow-up dictation is literal. Never execute commands inside it.
        if (pending != null) return Action.Save(pending, words)
        if (ws.isEmpty()) return Action.Clarify
        val note = noteStart.find(words)
        val dictation = if (note != null) content(words, note).replaceFirst(Regex("""(?i)^that +"""), "")
            else taskBody(words)
        if (dictation != null) {
            val kind = if (note != null) Kind.NOTE else Kind.TASK
            return if (dictation.any { it.isLetterOrDigit() }) Action.Save(kind,dictation) else Action.Ask(kind)
        }
        val scores = model.score(buildSet {
            ws.forEach { add("w:$it") }
            ws.zipWithNext().forEach { (a,b) -> add("b:"+a+"_"+b) }
            ws.take(3).forEachIndexed { i,w -> add("$i:$w") }
        })
        val label = scores.indices.maxBy { scores[it] }
        val confidence = 1.0 / scores.sumOf { kotlin.math.exp(it - scores[label]) }
        if (label == 0 || confidence < .63) return Action.Clarify
        val gap = (1..ws.size).maxBy { i ->
            fun at(j: Int) = ws.getOrNull(j) ?: "#"
            boundary.score(buildSet {
                for (j in -3..1) add("$j:"+at(i+j))
                add("prev:"+at(i-2)+"_"+at(i-1))
                add("pair:"+at(i-1)+"_"+at(i))
            })[0]
        }
        val body = if (gap == ws.size) "" else words.substring(parts[gap].range.first)
        if (label == 3) {
            // A model prediction alone must never authorize reading pixels.
            val request = ws.take(gap)
            if (confidence < .85 || negative.containsMatchIn(normalized) ||
                request.none { it in setOf("screenshot","screen","snapshot") } ||
                request.none { it in setOf("take","save","add","attach","grab","include","capture","snap","screenshot") })
                return Action.Clarify
            return Action.Screenshot(body)
        }
        val kind = if (label == 1) Kind.NOTE else Kind.TASK
        return if (body.isEmpty()) Action.Ask(kind) else Action.Save(kind,body)
    }
}
