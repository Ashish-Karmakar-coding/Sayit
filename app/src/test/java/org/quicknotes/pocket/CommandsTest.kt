package org.quicknotes.pocket

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandsTest {
    @Test fun pictureCommands() {
        for (phrase in listOf("Take a screenshot of this and make a folder named Road Trips.",
            "Take a screen shot and then create a new folder called Road Trips and save it there.",
            "Screenshot this and make a folder named Road Trips",
            "Please, take a screenshot of this screen and save it in a new folder called Road Trips!")) {
            assertEquals(phrase,PictureRequest("Road Trips"),pictureRequest(phrase))
        }
        for (phrase in listOf("Grab a screenshot and store it in my Road Trips folder",
            "Save this screenshot to the folder named Road Trips","Take a screenshot of this, save it to folder Road Trips.")) {
            assertEquals(phrase,PictureRequest("Road Trips"),pictureRequest(phrase))
        }
        assertEquals(PictureRequest(current=true),pictureRequest("Take another screenshot and put it in the same folder"))
        assertEquals(null,pictureRequest("Take a screenshot and add it to note Folder Ideas"))
        assertEquals(null,pictureRequest("Don't take a screenshot and make a folder called Work"))
        assertEquals(null,pictureRequest("Write a note take a screenshot and make a folder called Work"))
    }
    @Test fun taskAndNotePhrasesSaveOnlyDictation() {
        for (prefix in listOf("Make a to-do list and add","Make a to do list, and add","Add a task","Write a task")) {
            val phrase="$prefix call Alex"
            assertEquals(phrase,Action.Save(Kind.TASK,"call Alex"),Commands.parse(phrase))
        }
        for (prefix in listOf("Make a note","Write a note","Create a note and write")) {
            val phrase="$prefix call Alex"
            assertEquals(phrase,Action.Save(Kind.NOTE,"call Alex"),Commands.parse(phrase))
        }
        assertEquals(Action.Ask(Kind.TASK),Commands.parse("Make a to-do list and add"))
        assertEquals(Action.Ask(Kind.NOTE),Commands.parse("Create a note and write"))
    }

    @Test fun moreTaskAndNoteForms() {
        for (phrase in listOf("Can you please add a new task to call Alex", "Put call Alex on my task list",
            "Add to my list, call Alex", "Create a to-do item called call Alex", "Start a task list and add call Alex",
            "Please, write a todo list and add call Alex", "New task: call Alex")) {
            assertEquals(phrase, Action.Save(Kind.TASK,"call Alex"),Commands.parse(phrase))
        }
        for (prefix in listOf("Please jot down", "Write down", "Note down", "Take a quick note that",
            "Could you add a note saying", "Create a note and write", "New note:")) {
            val body = "remind me to call Alex at eight fifty PM"
            val phrase = "$prefix $body"
            assertEquals(phrase,Action.Save(Kind.NOTE,body),Commands.parse(phrase))
            assertEquals(phrase,null,SpokenTime.parse(phrase))
        }
    }

    @Test fun shortCommandsAndRecognitionErrors() {
        for (phrase in listOf("Add a note.", "And note.", "At a note!", "Taken note", "please, add a note.")) {
            assertEquals(phrase, Action.Ask(Kind.NOTE), Commands.parse(phrase))
        }
        for (phrase in listOf("Add a task.", "Added task", "at a task", "“Add a task.”")) {
            assertEquals(phrase, Action.Ask(Kind.TASK), Commands.parse(phrase))
        }
        assertEquals(Action.Clarify, Commands.parse("Take Take Take Take Take Take", Kind.NOTE))
        assertEquals(Action.Clarify, Commands.parse("..."))
        assertEquals(Action.Save(Kind.NOTE, "Add a task."), Commands.parse("Add a task.", Kind.NOTE))
    }

    @Test fun naturalCommands() {
        for (phrase in listOf("write a note", "could you jot this down for me", "make a quick note"))
            assertEquals(phrase, Action.Ask(Kind.NOTE), Commands.parse(phrase))
        for (phrase in listOf("write a list", "write a to-do list", "please make a shopping list"))
            assertEquals(phrase, Action.Ask(Kind.TASK), Commands.parse(phrase))
        assertEquals(Action.Save(Kind.TASK,"buy milk"), Commands.parse("remind me to buy milk"))
        assertEquals(Action.Save(Kind.NOTE,"the battery is full"), Commands.parse("write a note the battery is full"))
        for (phrase in listOf("take a screenshot", "take a screenshot of this and add to my notes", "take a screenshot and add it to that note with a text",
            "capture this screen", "take a screen shot and write a note"))
            assertEquals(phrase, Action.Screenshot(""), Commands.parse(phrase))
        assertEquals(Action.Screenshot("watch this later"), Commands.parse("Take a screenshot with the text watch this later"))
        assertEquals(Action.Save(Kind.TASK,"take a screenshot"), Commands.parse("Remind me to take a screenshot"))
        assertEquals(Action.Clarify, Commands.parse("Do not take a screenshot"))
        assertEquals(Action.Clarify, Commands.parse("How do I take a screenshot?"))
        assertEquals(Action.Save(Kind.NOTE,"take a screenshot"), Commands.parse("take a screenshot",Kind.NOTE))
    }

    @Test fun twoTurns() {
        listOf("Take a note.", "make a note", "please take a note", "note").forEach {
            assertEquals(Action.Ask(Kind.NOTE), Commands.parse(it))
        }
        listOf("add this to my to-do list", "Add to my todo list", "add a task",
            "this to my to do list", "add to my list", "to do list").forEach {
            assertEquals(it, Action.Ask(Kind.TASK), Commands.parse(it))
        }
        val first = Commands.parse("take a note") as Action.Ask
        assertEquals(Action.Save(Kind.NOTE, "add a task tomorrow"), Commands.parse("add a task tomorrow", first.kind))
        assertEquals(Action.Save(Kind.TASK, "buy groceries tomorrow"), Commands.parse("buy groceries tomorrow", Kind.TASK))
    }

    @Test fun inlineCommands() {
        listOf("Add to my to-do list, call my brother", "Add a task call my brother",
            "add call my brother to my list", "the task call my brother", "to do call my brother").forEach {
            assertEquals(it, Action.Save(Kind.TASK, "call my brother"), Commands.parse(it))
        }
        assertEquals(Action.Save(Kind.NOTE, "Meeting at eight."), Commands.parse("Take a note: Meeting at eight."))
        assertEquals(Action.Save(Kind.NOTE, "the meeting starts at eight"), Commands.parse("take a note the meeting starts at eight"))
    }

    @Test fun neverSaveSilenceOrCancellation() {
        for (kind in listOf(Kind.NOTE, Kind.TASK, null)) {
            assertEquals(Action.Cancel, Commands.parse("cancel", kind))
            assertEquals(Action.Cancel, Commands.parse("Never mind.", kind))
            assertEquals(Action.Clarify, Commands.parse(" ", kind))
        }
        assertEquals(Action.Clarify, Commands.parse("something unrelated"))
        assertEquals(Action.Clarify, Commands.parse("notebook"))
    }
}
