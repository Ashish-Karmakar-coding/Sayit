package org.quicknotes.pocket

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*

internal enum class Mark(val label:String, val glyph:String, val bit:Int) {
    Heading("Heading","H",1), Bold("Bold","B",2), Italic("Italic","I",4), Underline("Underline","U",8)
}

// Compose selections use UTF-16 offsets. Each code unit has a four-bit mask
// encoded as A..P. Plain notes use the empty string and need no extra storage.
internal fun validFormatting(body:String, marks:String) =
    marks.isEmpty() || (marks.length==body.length && marks.all { it in 'A'..'P' })

internal fun String.trimPlain() = if (all { it=='A' }) "" else this
private fun String.maskAt(i:Int) = (getOrNull(i) ?: 'A') - 'A'
private fun Int.has(mark:Mark) = this and mark.bit != 0

internal fun formattedNote(body:String, marks:String):AnnotatedString {
    if (marks.isEmpty() || marks.length!=body.length) return AnnotatedString(body)
    return buildAnnotatedString {
        append(body)
        var start=0
        while (start<body.length) {
            var end=start+1
            while (end<body.length && marks[start]==marks[end]) end++
            val mask=marks.maskAt(start)
            if (mask!=0) addStyle(SpanStyle(
                fontSize=if(mask.has(Mark.Heading)) 1.28.em else TextUnit.Unspecified,
                fontWeight=if(mask.has(Mark.Bold) || mask.has(Mark.Heading)) FontWeight.Bold else null,
                fontStyle=if(mask.has(Mark.Italic)) FontStyle.Italic else null,
                textDecoration=if(mask.has(Mark.Underline)) TextDecoration.Underline else null
            ),start,end)
            start=end
        }
    }
}

internal data class NoteStyles(val marks:String="", val typing:Int?=null):java.io.Serializable {
    private fun target(field:TextFieldValue,mark:Mark):TextRange {
        val selection=field.selection
        if(!selection.collapsed || mark!=Mark.Heading) return selection
        val cursor=selection.start
        val start=field.text.lastIndexOf('\n',cursor-1)+1
        val end=field.text.indexOf('\n',cursor).let { if(it<0) field.text.length else it }
        return TextRange(start,end)
    }

    private fun insertionMask(text:String, index:Int):Int {
        typing?.let { return it }
        if(index==0 || text[index-1]=='\n') return marks.maskAt(index)
        return marks.maskAt(index-1)
    }

    fun active(field:TextFieldValue,mark:Mark):Boolean {
        val range=target(field,mark)
        if(range.collapsed) return insertionMask(field.text,range.start).has(mark)
        return marks.isNotEmpty() && (range.min until range.max).all { marks.maskAt(it).has(mark) }
    }

    fun toggle(field:TextFieldValue,mark:Mark):NoteStyles {
        val range=target(field,mark)
        if(range.collapsed) return copy(typing=insertionMask(field.text,range.start) xor mark.bit)
        val remove=active(field,mark)
        val updated=marks.padEnd(field.text.length,'A').toCharArray()
        for(i in range.min until range.max) {
            val mask=updated[i]-'A'
            updated[i]='A'+(if(remove) mask and mark.bit.inv() else mask or mark.bit)
        }
        val nextTyping = if (!field.selection.collapsed) null else typing?.let {
            if (remove) it and mark.bit.inv() else it or mark.bit
        }
        return NoteStyles(updated.concatToString().trimPlain(),nextTyping)
    }

    fun edit(old:TextFieldValue, next:TextFieldValue):NoteStyles {
        val before=old.text
        val after=next.text
        if(before==after) return if(old.selection==next.selection) this else copy(typing=null)
        if(marks.isEmpty() && typing==null) return this
        // Anchor the diff at the selection so inserting a repeated letter or
        // deleting one of two identical words keeps the right word styled.
        var start=0
        val limit=minOf(old.selection.min,next.selection.min,before.length,after.length)
        while(start<limit && before[start]==after[start]) start++
        var left=before.length
        var right=after.length
        while(left>start && right>start && before[left-1]==after[right-1]) { left--; right-- }
        while(start<left && start<right && before[start]==after[start]) start++
        var mask=if(left>start && typing==null) marks.maskAt(start) else insertionMask(before,start)
        val updated=buildString(after.length) {
            if(marks.isEmpty()) repeat(start) { append('A') } else append(marks,0,start)
            for(i in start until right) {
                if(after[i]=='\n') mask=mask and Mark.Heading.bit.inv()
                append('A'+mask)
            }
            if(marks.isEmpty()) repeat(before.length-left) { append('A') } else append(marks,left,before.length)
        }
        return NoteStyles(updated.trimPlain(), if(typing!=null && right>start) mask else null)
    }
}

@Composable
internal fun NoteToolbar(field:TextFieldValue, styles:NoteStyles, apply:(Mark)->Unit) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.padding(vertical=6.dp).clip(CircleShape).background(colors.surface)
        .border(.8.dp,colors.outlineVariant,CircleShape).padding(horizontal=5.dp,vertical=3.dp)) {
        Mark.entries.forEach { mark ->
            val selected=styles.active(field,mark)
            val fill by animateColorAsState(if(selected) colors.primary else colors.surface,label="Format fill")
            val ink by animateColorAsState(if(selected) colors.onPrimary else colors.onSurface,label="Format ink")
            Box(Modifier.size(48.dp).pressSpring().clip(CircleShape)
                .semantics { contentDescription=mark.label }
                .toggleable(selected,role=Role.Checkbox) { apply(mark) }.padding(3.dp)
                .background(fill,CircleShape),contentAlignment=Alignment.Center) {
                Text(mark.glyph,color=ink,fontSize=if(mark==Mark.Heading) 24.sp else 20.sp,
                    fontWeight=if(mark==Mark.Bold) FontWeight.Black else FontWeight.Medium,
                    fontStyle=if(mark==Mark.Italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration=if(mark==Mark.Underline) TextDecoration.Underline else null)
            }
        }
    }
}
