package org.quicknotes.pocket

import java.time.*
import java.time.temporal.TemporalAdjusters

data class ReminderPlan(val body: String, val due: Long, val days: Int, val date: LocalDate, val alarm: Boolean)

object SpokenTime {
    private val names = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty".split(" ")
    private val numbers = names.withIndex().associate { it.value to it.index } + mapOf("thirty" to 30,"forty" to 40,"fifty" to 50,"an" to 1,"a" to 1)
    private val number = "(?:[0-9]{1,3}|${numbers.keys.joinToString("|")})"
    private fun num(s:String) = numbers[s] ?: s.toIntOrNull()
    private val relative = Regex("""\bin ($number) (minutes?|hours?|days?)\b""")
    private val day = Regex("""\b(today|tomorrow|daily|weekly|every day|every week|(?:(?:next|every) )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))\b""")
    private val clock = Regex("""\b(?:(?:at|around) )?($number)(?::([0-9]{2})| (thirty|fifteen|forty five))? *(am|pm)\b|\b(?:at|around) ([0-9]{1,2}):([0-9]{2})\b|\b(noon|midnight)\b""")
    private fun normalize(s:String) = s.lowercase().replace(Regex("""\b([ap])\.? *m\.?"""),"$1m")
        .replace(Regex("[,!?]")," ").trim(' ','.').replace(Regex(" +")," ")

    fun parse(raw: String, previous: ReminderPlan? = null, now: ZonedDateTime = ZonedDateTime.now()): ReminderPlan? {
        val sentence = normalize(raw)
        val prefix = Regex("""^(?:please )?(remind me|set (?:a |an )?(?:reminder|alarm))(?: for)?\b *""").find(sentence)
        if (previous == null && prefix == null) return null
        var body = sentence.removePrefix(prefix?.value.orEmpty())
        val offset = relative.find(body)
        val dateWord = day.find(body)?.value.orEmpty()
        val repeat = when {
            dateWord == "daily" || dateWord == "every day" -> 1
            dateWord.startsWith("every") || dateWord == "weekly" -> 7
            else -> previous?.days ?: 0
        }
        val weekday = DayOfWeek.entries.find { dateWord.endsWith(it.name.lowercase()) }
        var date = when {
            weekday != null -> now.toLocalDate().with(if (dateWord.startsWith("next")) TemporalAdjusters.next(weekday) else TemporalAdjusters.nextOrSame(weekday))
            dateWord == "tomorrow" -> now.toLocalDate().plusDays(1)
            dateWord.isNotBlank() -> now.toLocalDate()
            else -> previous?.date ?: now.toLocalDate()
        }
        val time = clock.find(body)
        var due = 0L
        if (offset != null) {
            val amount = num(offset.groupValues[1])!!.toLong()
            val unit = offset.groupValues[2]
            due = when (unit.first()) {
                'm' -> now.plusMinutes(amount)
                'h' -> now.plusHours(amount)
                else -> now.plusDays(amount)
            }.toInstant().toEpochMilli()
            body = body.removeRange(offset.range)
        } else if (time != null) {
            val g = time.groupValues
            val twelve = g[4].isNotEmpty()
            val h = if (twelve) num(g[1])!! else g[5].toIntOrNull() ?: if (g[7]=="noon") 12 else 0
            val m = if (g[3]=="forty five") 45 else num(g[2]+g[3]+g[6]) ?: 0
            if (h in (if (twelve) 1..12 else 0..23) && m in 0..59) {
                val hour = if (twelve) h % 12 + if (g[4]=="pm") 12 else 0 else h
                var target = date.atTime(hour,m).atZone(now.zone)
                if (!target.isAfter(now) && dateWord!="today" && date == now.toLocalDate()) {
                    target = target.plusDays(if (weekday != null || repeat == 7) 7 else 1)
                    date = target.toLocalDate()
                }
                if (target.isAfter(now)) due = target.toInstant().toEpochMilli()
            }
            body = body.removeRange(time.range)
        } else body = body.replace(Regex("""\b(?:around|at) $number\b"""),"")
        body = body.replace(day,"").trim().removePrefix("to ").trim().replace(Regex(" +")," ")
        if (previous==null && body.isBlank()) body = "Reminder"
        return ReminderPlan(previous?.body ?: body,due,repeat,date,previous?.alarm ?: (prefix?.value?.contains("alarm")==true))
    }
}

internal data class PictureRequest(val name:String="", val create:Boolean=false, val current:Boolean=false)

// Require both a capture command and a folder destination. Ordinary note dictation
// and captions that happen to mention folders must never trigger a second action.
internal fun pictureRequest(speech:String):PictureRequest? {
    val words=speech.trim().trimEnd('.','!','?').replace(Regex("[,:;]+")," ")
        .replace(Regex("""\s+""")," ").trim()
    val start=Regex("""(?i)^(?:please )?(?:(?:take|capture|grab|save|snap|add|attach) (?:a |another |the |this )?)?screen[ -]?shot(?: (?:of )?(?:this screen|the screen|this))?\.? (?:and then |and |then )?""")
    val rest=words.removePrefix(start.find(words)?.value ?: return null)
    val destination=rest.replaceFirst(Regex("""(?i)^(?:(?:save|store|put|add|move|file) (?:it |this |that |the (?:picture|screenshot|photo) )?)?(?:to|in|into|under) """),"")
    val make=Regex("""(?i)^(?:make|create|start) (?:me )?(?:a |the )?(?:new )?(?:picture |photo )?folder\b""").find(rest)
    if(make==null && rest==destination) return null
    if(Regex("""(?i)^(?:my |the )?(?:note|notes|collection)\b""").containsMatchIn(destination)) return null
    if(destination.matches(Regex("""(?i)(?:the )?(?:same|this|that|current|last|active|open) folder""")))
        return PictureRequest(current=true)
    val target=if(make!=null) rest.removePrefix(make.value).trim() else destination
    val prefix=Regex("""(?i)^(?:the |my |a )?(new )?(?:picture |photo )?folder\b""").find(target)
    val suffix=Regex("""(?i)^(?:the |my |a )?(new )?(.+?) folder$""").matchEntire(target)
    if(make==null && prefix==null && suffix==null) return null
    if(Regex("""(?i)\b(no|don't|don’t|dont|not|never|without|avoid|cancel|stop|discard)\b""").containsMatchIn(words))
        return PictureRequest()
    val create=make!=null || (prefix ?: suffix)?.groupValues?.get(1)?.isNotEmpty()==true
    val raw=when {
        make!=null -> target
        prefix!=null -> target.removePrefix(prefix.value).trim()
        else -> checkNotNull(suffix).groupValues[2]
    }
    val name=raw.replaceFirst(Regex("""(?i)^(?:called|named|titled|by the name of)(?: |$)"""),"")
        .replace(Regex("""(?i) (?:and then |and |then )?(?:save|store|put|add) (?:it|this|the (?:screenshot|picture|photo))(?: there| here| in it| (?:in|to) (?:this|that|the) folder| to it)?$"""),"")
        .replace(Regex("(?i) please$"),"").trim(' ','"','“','”')
    return PictureRequest(name,create)
}

data class CollectionPlan(val name: String = "", val body: String = "", val shot: Boolean = false,
                          val create: Boolean = false, val finish: Boolean = false, val select: Boolean = false)

fun collectionPlan(speech: String): CollectionPlan? {
    val s = speech.trim().replace(Regex("(?i)screen shot"),"screenshot").trimEnd('.','!').removePrefix("Please ").removePrefix("please ")
    fun match(pattern:String) = Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(s)?.groupValues
    match("(?:finish|close|end) (?:this |the )?(?:note|collection)")?.let { return CollectionPlan(finish=true) }
    match("(?:make|create|take|start|add) (?:a )?(?:new )?note (?:called|named|titled) (.+)")?.let {
        return CollectionPlan(name=it[1],create=true)
    }
    match("(?:switch to|use|select) (?:the )?note (?:called |named )?(.+)")?.let {
        return CollectionPlan(name=it[1],select=true)
    }
    match("(?:append|add) (?:this|text) to (?:the )?(?:same|current|last) note[,:] (.+)")?.let {
        return CollectionPlan(body=it[1])
    }
    match("(?:append|add) (.+?) to (?:the |my )?(?:same note|this note|that note|note (.+))")?.let {
        if (!it[1].contains("screenshot",true)) return CollectionPlan(name=it[2],body=it[1])
    }
    match("(?:take|save|add|attach|capture|grab) (?:this |a |another |the )?screen ?shot(?: of this)?(?: and (?:add|save|attach) (?:it |this )?)?(?: ?(?:to|in|into) (.+?))?(?: with (?:the |a )?(?:text|caption) (.+))?")?.let {
        val name = it[1].removeSuffix(" with a text").replace(Regex("^(?:my |the )?(?:note (?:called |named )?)?",RegexOption.IGNORE_CASE),"")
        if (Regex("""\b(don't|not|never|avoid|without|cancel)\b""",RegexOption.IGNORE_CASE).containsMatchIn(s)) return null
        return CollectionPlan(if (name.lowercase() in listOf("notes","same note","this note","that note")) "" else name,
            it[2],shot=true)
    }
    return null
}
