package id.psychotez.crash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashTextTest {
    @Test fun noWordOfAQuestion() {
        val inner = IllegalArgumentException("JSON input: {\"stem\":\"How many apples?\"}"); val text = crashText(IllegalStateException("could not read: How many apples?", inner), listOf("App" to "1.0.0", "Android" to "16"))
        assertTrue(text.startsWith("App: 1.0.0\nAndroid: 16\n\njava.lang.IllegalStateException\n  at id.psychotez.crash.CrashTextTest.noWordOfAQuestion (CrashTextTest.kt:")); assertTrue("\nCaused by: java.lang.IllegalArgumentException\n" in text); assertFalse("apples" in text)
    }
    @Test fun aCircleEnds() { val a = RuntimeException(); val b = RuntimeException(a); a.initCause(b); assertTrue(crashText(a, emptyList()).length < 100_000) }
}
