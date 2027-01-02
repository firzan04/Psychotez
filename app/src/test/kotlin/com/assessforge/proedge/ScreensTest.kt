package com.assessforge.proedge

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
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
            val on = if (i < 40) "Next" else "See your result"; waitFor(on)
            if (i <= 12) picture("demo$i")
            tap(on)
        }
        // Practice by kind ends with the same analysis as a test.
        waitFor("did not count"); picture("result"); waitFor("Time for each question"); waitFor("Speed and accuracy"); picture("result-time"); waitFor("Kinds of questions"); picture("result-kinds"); waitFor("Session by session"); picture("result-sessions")
        tapButton("Once more"); waitFor("Question 1 of 40"); assertFalse(sees("Finish")); answerSomething(); tap("Check"); waitFor("Your time"); tapButton("Finish"); waitFor("Once more"); waitFor("1 question could be marked"); back(); waitFor("Try the 40 demo questions")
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
