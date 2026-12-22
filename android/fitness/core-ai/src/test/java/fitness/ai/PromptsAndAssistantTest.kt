package fitness.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PromptsAndAssistantTest {
    @Test
    fun everyShippedPromptLoadsAndFillsCompletely() {
        val identify = Prompts.load(Prompts.IDENTIFY_FOODS)
        assertTrue(identify.system.contains("JSON"))
        assertEquals("Which foods are in this photo?", identify.user())

        val week = Prompts.load(Prompts.SUMMARIZE_WEEK).user(mapOf("week" to "Mon: recovery 70"))
        assertTrue(week.endsWith("Mon: recovery 70"))
        // The review explains the effects' figures and computes none (spec, Phase 8 "Rules"; D-054).
        val rules = Prompts.load(Prompts.SUMMARIZE_WEEK).system
        assertTrue(rules.contains("Do not calculate new numbers"))
        assertTrue(rules.contains("\"linked with\", never \"causes\""))
        assertTrue(rules.contains("Not enough evidence yet"))
        // The older version stays shipped, so an earlier answer can still be traced to its words.
        assertTrue(Prompts.load("summarize_week.v1.txt").system.isNotEmpty())

        val program = Prompts.load(Prompts.DRAFT_PROGRAM)
            .user(mapOf("days" to "4", "minutes" to "60", "equipment" to "barbell", "goal" to "muscle", "notes" to "none"))
        assertTrue(program.contains("Days per week: 4"))
        // Notes for people above [system] are never sent.
        assertFalse(Prompts.load(Prompts.DRAFT_PROGRAM).system.contains("draftProgram"))
    }

    @Test
    fun aMissingValueIsAnError() {
        try {
            Prompts.load(Prompts.SUMMARIZE_WEEK).user()
            fail("expected an error")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("{{week}}"))
        }
    }

    @Test
    fun parseNeedsBothSectionsAndNothingElse() {
        val prompt = Prompts.parse("t", "# note\n\n[system]\nBe brief.\n[user]\nHi {{name}}\n")
        assertEquals("Be brief.", prompt.system)
        assertEquals("Hi you", prompt.user(mapOf("name" to "you")))
        listOf("[system]\nx", "[user]\nx", "stray\n[system]\nx\n[user]\ny", "[system]\nx\n[user]\ny\n[extra]\nz").forEach { text ->
            try {
                Prompts.parse("t", text)
                fail("accepted: $text")
            } catch (e: IllegalStateException) {
                // expected
            } catch (e: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun identifyFoodsSendsThePhotoAtLowEffortAndReadsTheList() = runTest {
        var sent: AiRequest? = null
        val assistant = Assistant(AiProviderKind.CLAUDE) { request ->
            sent = request
            AiResult.Ok("""{"foods": [{"name": "egg"}]}""")
        }
        val photo = byteArrayOf(1, 2, 3)
        val result = assistant.identifyFoods(photo)
        assertEquals(AiResult.Ok(listOf(FoodGuess("Egg"))), result)
        assertTrue(sent!!.jpeg.contentEquals(photo))
        assertEquals(Effort.LOW, sent!!.effort)
        assertEquals(Prompts.load(Prompts.IDENTIFY_FOODS).system, sent!!.system)
    }

    @Test
    fun anUnreadableFoodAnswerIsBadReplyAndFailuresPassThrough() = runTest {
        assertEquals(AiResult.Failed(AiFailure.BAD_REPLY), Assistant(AiProviderKind.LOCAL_SERVER) { AiResult.Ok("no idea") }.identifyFoods(byteArrayOf()))
        val refused = AiResult.Failed(AiFailure.REFUSED)
        assertEquals(refused, Assistant(AiProviderKind.CLAUDE) { refused }.summarizeWeek("week"))
    }

    @Test
    fun summaryAndDraftAreTextWithoutAPhoto() = runTest {
        val requests = mutableListOf<AiRequest>()
        val assistant = Assistant(AiProviderKind.LOCAL_SERVER) { request ->
            requests += request
            AiResult.Ok("<think>hmm</think>\n  A good week.  ")
        }
        assertEquals(AiResult.Ok("A good week."), assistant.summarizeWeek("Mon: 7 h sleep"))
        assertEquals(AiResult.Ok("A good week."), assistant.draftProgram(ProgramRequest(3, 45, emptyList(), "muscle")))
        assertTrue(requests.all { it.jpeg == null && it.effort == Effort.MEDIUM })
        assertTrue(requests[0].text.contains("Mon: 7 h sleep"))
        assertTrue(requests[1].text.contains("Equipment: bodyweight only"))
        assertTrue(requests[1].text.contains("Notes: none"))
    }

    @Test
    fun theOnDeviceModelDoesNotDraftPrograms() = runTest {
        var called = false
        val assistant = Assistant(AiProviderKind.ON_DEVICE) {
            called = true
            AiResult.Ok("x")
        }
        assertEquals(AiResult.Failed(AiFailure.NOT_SUPPORTED), assistant.draftProgram(ProgramRequest(3, 45, emptyList(), "muscle")))
        assertFalse(called)
        assertFalse(AiProviderKind.ON_DEVICE.supports(AiTask.PROGRAM_DRAFT))
        assertTrue(AiProviderKind.ON_DEVICE.supports(AiTask.FOOD_PHOTO))
        assertTrue(AiProviderKind.entries.all { it.supports(AiTask.WEEK_SUMMARY) })
    }

    @Test
    fun copyForClaudeAsksTheSameQuestion() {
        val week = Prompts.load(Prompts.SUMMARIZE_WEEK)
        val paste = Pastes.weekReview("Mon: 7 h sleep")
        assertTrue(paste.startsWith(week.system))
        assertTrue(paste.endsWith(week.user(mapOf("week" to "Mon: 7 h sleep"))))
        val program = Pastes.programDraft(ProgramRequest(4, 60, listOf("barbell", "bodyweight"), "strength", "sore knee"))
        assertTrue(program.contains("Days per week: 4"))
        assertTrue(program.contains("Equipment: barbell, bodyweight"))
        assertTrue(program.contains("Notes: sore knee"))
        assertFalse(program.contains("{{"))
    }

    @Test
    fun onlyClaudeIsACloudProvider() {
        assertEquals(listOf(AiProviderKind.CLAUDE), AiProviderKind.entries.filter { it.cloud })
        assertEquals(AiProviderKind.LOCAL_SERVER, AiProviderKind.fromKey("local_server"))
        assertNull(AiProviderKind.fromKey("gemini"))
    }
}
