package org.quicknotes.pocket

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class NoteFormattingTest {
    private fun field(text:String,start:Int=text.length,end:Int=start)=TextFieldValue(text,TextRange(start,end))

    @Test fun headingStopsAtLineBreakAndWorksOnEmptyLine() {
        val empty=field("")
        val styled=NoteStyles().toggle(empty,Mark.Heading)
        val title=field("Hello")
        val withTitle=styled.edit(empty,title)
        assertEquals("BBBBB",withTitle.marks)
        val next=field("Hello\nWorld")
        val result=withTitle.edit(title,next)
        assertEquals("BBBBBAAAAAA",result.marks)
        assertFalse(result.active(next,Mark.Heading))
        assertEquals("BBBBB"+"A"+"BBBBB",result.toggle(next,Mark.Heading).marks)
    }

    @Test fun selectedWordsCanCombineAndRemoveMarksInEitherDirection() {
        val selection=field("abc xyz",3,0)
        val bold=NoteStyles().toggle(selection,Mark.Bold)
        val both=bold.toggle(selection,Mark.Italic)
        assertTrue(both.active(selection,Mark.Bold))
        assertTrue(both.active(selection,Mark.Italic))
        assertEquals(bold,both.toggle(selection,Mark.Italic))
        assertEquals("",bold.toggle(selection,Mark.Bold).marks)
        assertEquals(1,formattedNote(selection.text,both.marks).spanStyles.size)
    }

    @Test fun repeatedCharactersAndEmojiKeepTheirPositions() {
        val original=field("xx🙂",1)
        val marks=NoteStyles("ACII")
        assertEquals("AACII",marks.edit(original,field("xxx🙂",2)).marks)
        assertEquals("CII",marks.edit(original,field("x🙂",0)).marks)
        assertEquals("AC",marks.edit(field("xx🙂",4),field("xx")).marks)
    }

    @Test fun styleCanBeSwitchedOffBeforeTyping() {
        val text=field("red")
        val plain=NoteStyles("CCC").toggle(text,Mark.Bold)
        assertEquals("CCCAAAA",plain.edit(text,field("red fox")).marks)
        assertFalse(validFormatting("bad","AA"))
        assertFalse(validFormatting("bad","AAZ"))
    }
}
