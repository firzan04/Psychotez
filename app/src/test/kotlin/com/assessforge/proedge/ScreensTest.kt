package com.assessforge.proedge

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class ScreensTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app) }

    @Test
    fun library() = walk.through {
        picture("home")
        tapButton("More"); tap("Open library")
        waitFor("40 questions ready")
        picture("library")
        tap("questions ready")
        waitFor("Percentages and profit")
        picture("bank")
        tap("Practise this section")
        waitFor("Question 1 of 3")
        picture("practice")
    }

    @Test
    fun demoQuestionsFromStartToEnd() = walk.through {
        tapButton("More"); tap("Open library")
        tap("Try the 40 demo questions")
        for (i in 1..40) {
            waitFor("Question $i of 40")
            answerSomething()
            tap("Check")
            waitFor("Next")
            if (i <= 12) picture("demo$i")
            tap("Next")
        }
        waitFor("of 40 right")
        picture("result")
    }

    @Test
    fun aQuestionFoundBySearch() = walk.through {
        tapButton("More"); tap("Open library")
        waitFor("40 questions ready")
        type("reliable")
        waitFor("Which word is closest")
        picture("search")
        tap("Which word is closest")
        waitFor("Show answer")
        picture("question")
        tap("Show answer")
        waitFor("Dependable")
        picture("question-answer")
        tap("Report a problem")
        waitFor("Undo")
        picture("question-reported")
    }
}

/** The narrowest space: a small phone, Indonesian, the largest text, at night. Nothing may be cut off. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargeTextTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app, "large-") }

    @Test
    fun library() = walk.through {
        picture("home")
        tapButton("Lainnya"); tap("Buka perpustakaan")
        waitFor("40 soal siap")
        picture("library")
        tap("40 soal siap")
        waitFor("Persentase dan laba")
        picture("bank")
        tap("Latihan bagian ini")
        waitFor("Soal 1 dari 3")
        picture("practice")
    }
}
