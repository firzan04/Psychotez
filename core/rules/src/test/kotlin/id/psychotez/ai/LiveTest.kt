package id.psychotez.ai

import id.psychotez.content.model.Lang
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTest {
    private val questions = listOf("Tell me about a problem at work that you solved.", "Why do you want this job?", "Describe a time when you had to learn something quickly.")

    @Test fun theFirstMessage() {
        val s = LiveWire.setup("m", LiveWire.interviewer(questions, Lang.ID)).getValue("setup").jsonObject; assertEquals("models/m", s.getValue("model").jsonPrimitive.content); assertEquals("AUDIO", s.getValue("generationConfig").jsonObject.getValue("responseModalities").jsonArray.single().jsonPrimitive.content)
        assertTrue("both sides as text", "inputAudioTranscription" in s && "outputAudioTranscription" in s); val told = s.getValue("systemInstruction").toString(); assertTrue(questions.all { it in told } && "Indonesian" in told)
        assertEquals("wss://x.test${LiveWire.PATH}?key=k", LiveWire.address(AiProviderInfo("https://x.test", "v1beta"), "k"))
    }
    @Test fun whatTheServerSays() {
        assertEquals(listOf(LiveEvent.Ready), LiveWire.read("""{"setupComplete":{}}""")); assertEquals(listOf(LiveEvent.GoingAway), LiveWire.read("""{"goAway":{"timeLeft":"5s"}}""")); assertEquals(emptyList<LiveEvent>(), LiveWire.read("hello")); assertEquals(emptyList<LiveEvent>(), LiveWire.read("""{"usageMetadata":{"totalTokenCount":4}}"""))
        val all = LiveWire.read("""{"serverContent":{"interrupted":false,"inputTranscription":{"text":"I "},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"AAA="}},{"text":"x"}]},"outputTranscription":{"text":"Why?"},"turnComplete":true}}""")
        assertEquals(LiveEvent.Heard("I "), all[0]); assertEquals("AAA=", (all[1] as LiveEvent.Sound).base64); assertEquals(listOf(LiveEvent.Said("Why?"), LiveEvent.TurnOver), all.drop(2)); assertEquals(listOf(LiveEvent.Interrupted), LiveWire.read("""{"serverContent":{"interrupted":true}}"""))
    }
    @Test fun whereTheInterviewIs() {
        val p = LivePlan(questions); assertEquals(LivePlan.Place(0, 0), p.asked("Good morning. Tell me about a problem at work that you solved.")); assertEquals(LivePlan.Place(0, 1), p.asked("What was your own part in it?"))
        assertEquals("two follow-ups", LivePlan.Place(0, 2), p.asked("And how long did it take?")); assertEquals("one was left out", LivePlan.Place(2, 0), p.asked("Thank you. Describe a time when you had to learn something very quickly.")); assertFalse(p.last); p.asked("Who helped you?"); assertTrue(p.last)
        assertEquals("another greeting", LivePlan.Place(0, 0), LivePlan(questions).asked("Hello, shall we begin?"))
    }
}
