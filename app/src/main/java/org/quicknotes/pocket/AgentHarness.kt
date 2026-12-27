package org.quicknotes.pocket

/** No SQL, system API, screenshot, or deletion capability is exposed to the model. */
internal enum class Tool { NOTE, TASK, COMPLETE, REOPEN, RESCHEDULE, FOLDER, RENAME_FOLDER, APPEND, SEARCH }
internal data class Request(val tool: Tool, val target: String, val value: String)

internal object AgentHarness {
    private val unsupported = Regex("""(?i)\b(?:no|not|never|don['’]?t|do not|without|cancel|stop|delete|erase|remove|discard|screenshot|screen shot|capture|backup|restore|instead|then|and also|and (?:mark|set|add|make|create|move|change|rename|complete|remind|write|append))\b""")
    private val extended = Regex("""(?i)\b(?:folder|album|directory|finished|completed?|done|pending|unchecked?|unfinished|reopen|reschedule|mark|tick off|check off|rename|find|search|look up|append|reminder)\b""")
    private val wire = Regex("""\["([a-z_]+)","([^"\\\p{Cc}]{0,200})","([^"\\\p{Cc}]{0,320})"]""")
    private val cues = listOf(
        Tool.REOPEN to Regex("""(?i)\b(?:reopen|unfinished|pending|incomplete|undo completion|uncheck)\b"""),
        Tool.COMPLETE to Regex("""(?i)\b(?:done|finished|completed?|tick off|check off)\b"""),
        Tool.RESCHEDULE to Regex("""(?i)\b(?:reschedule|move|change|postpone|push back)\b.*\breminder\b"""),
        Tool.RENAME_FOLDER to Regex("""(?i)\b(?:rename|change the name)\b.*\b(?:folder|album|directory)\b"""),
        Tool.SEARCH to Regex("""(?i)^(?:please )?(?:search|find|look up)\b""")
    )
    fun supported(text: String) = text.length in 2..420 && !unsupported.containsMatchIn(text)
    fun candidate(text: String, fallback: Action) =
        fallback == Action.Clarify || extended.containsMatchIn(text)

    // Only accept exact transcript spans. An example copied out of the prompt is invalid.
    fun decode(text: String, output: String): Request? {
        if (!supported(text)) return null
        val (name,target,value) = wire.matchEntire(output)?.destructured ?: return null
        val tool = Tool.entries.firstOrNull { it.name.lowercase() == name } ?: return null
        val cue = cues.firstOrNull { it.second.containsMatchIn(text) }?.first
        if (cue != null && tool != cue) return null
        // Avoid selecting a different, shorter task when the model drops a verb.
        if (tool == Tool.COMPLETE) {
            val finished = Regex("""(?i)^(?:i (?:have )?|i['’]ve )?(?:finished|completed) (.+)$""")
                .matchEntire(text.trimEnd('.','!'))?.groupValues?.get(1)
            if (finished != null && !finished.equals(target.trimEnd('.','!'),true)) return null
        }
        if (listOf(target,value).any { it != it.trim() || !text.contains(it,true) }) return null
        val valid = when (tool) {
            Tool.NOTE, Tool.TASK, Tool.SEARCH, Tool.FOLDER -> target.isEmpty() && value.isNotBlank()
            Tool.COMPLETE, Tool.REOPEN -> target.isNotBlank() && value.isEmpty()
            else -> target.isNotBlank() && value.isNotBlank()
        }
        if (!valid || (tool in setOf(Tool.FOLDER,Tool.RENAME_FOLDER) && value.length > 64)) return null
        return Request(tool,target,value)
    }

    class Preview(val description: String, val apply: suspend () -> Unit)

    fun preview(book: Notebook, request: Request): Preview? {
        val (tool,target,value) = request
        val entries = book.entries.value
        val folders = book.folders.value
        fun matches(s: String) = s.trim().trimEnd('.').equals(target.trimEnd('.'),true)
        return when (tool) {
            Tool.NOTE, Tool.TASK -> {
                val kind = if (tool == Tool.NOTE) Kind.NOTE else Kind.TASK
                Preview("Create " + kind.label.lowercase() + " “$value”") {
                    val id = book.save(Entry(kind=kind,text=value))
                    if (kind == Kind.NOTE) book.activate(id)
                }
            }
            Tool.FOLDER, Tool.RENAME_FOLDER -> {
                if (folders.any { it.name.equals(value,true) }) return null
                if (tool == Tool.FOLDER) Preview("Create folder “$value”") { book.createAlbum(value) }
                else {
                    val old = folders.singleOrNull { matches(it.name) } ?: return null
                    Preview("Rename folder “${old.name}” to “$value”") { book.renameAlbum(old,value) }
                }
            }
            Tool.APPEND -> {
                val note = entries.singleOrNull { it.kind == Kind.NOTE && matches(it.text.substringBefore('\n')) } ?: return null
                Preview("Append “$value” to “$target”") {
                    check(note in book.entries.value)
                    book.append(note.id,value)
                }
            }
            Tool.SEARCH -> null // Read-only result, never executed as a mutation.
            Tool.COMPLETE, Tool.REOPEN, Tool.RESCHEDULE -> {
                val task = entries.singleOrNull { it.kind == Kind.TASK && matches(it.text) } ?: return null
                val next: Entry
                val summary: String
                if (tool == Tool.RESCHEDULE) {
                    if (task.done || task.due == 0L || task.repeatDays != 0) return null
                    val time = SpokenTime.parse("remind me $value") ?: return null
                    if (time.due <= System.currentTimeMillis() || time.days != 0) return null
                    next = task.copy(due=time.due,snooze=0,fired=false)
                    summary = "Move “$target” to " + reminderLabel(time.due)
                } else {
                    if (task.done != (tool == Tool.REOPEN) || task.repeatDays != 0) return null
                    next = task.toggle()
                    summary = if (next.done) "Complete “$target”" else "Reopen “$target”"
                }
                Preview(summary) {
                    if (tool == Tool.RESCHEDULE) check(next.due > System.currentTimeMillis())
                    book.save(next, expected=task)
                }
            }
        }
    }
}
