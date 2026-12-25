package ai.antigem.domain.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapBuilderTest {
    private fun user(text: String) = RecapTurn(true, text)
    private fun reply(text: String) = RecapTurn(false, text)

    @Test fun keepsTheFirstRequestAndTheNewestTurnsWithinTheLimit() {
        val turns = listOf(user("Build the login page")) + (1..60).flatMap { listOf(reply("reply $it " + "x".repeat(900)), user("question $it")) }
        val recap = RecapBuilder.build("Codex", "Build the login page", turns, partial = "y".repeat(20_000), earlier = "z".repeat(20_000))
        assertTrue(recap.length <= RecapBuilder.MAX_CHARS)
        assertTrue("Build the login page" in recap)
        assertTrue("question 60" in recap)
        assertFalse("question 1\n" in recap)
        assertTrue("messages left out" in recap)
        assertTrue("before it stopped" in recap)
    }

    @Test fun theTaskIsAddedOnlyWhenTheTurnsStartLater() {
        val task = "Build the login page"
        assertTrue("first request" in RecapBuilder.build("Codex", task, listOf(reply("done"), user("and now the tests"))))
        assertFalse("first request" in RecapBuilder.build("Codex", task, listOf(user(task), reply("done"))))
    }

    @Test fun aSecondMoveKeepsWhatWasSaidBeforeTheFirst() {
        val first = RecapBuilder.build("Claude Code", "", listOf(user("fix the crash"), reply("found it")))
        val earlier = RecapBuilder.earlierIn("hidden\n$first\nvisible text")
        assertTrue("fix the crash" in earlier)
        val second = RecapBuilder.build("Codex", "", listOf(user("go on")), earlier = earlier)
        assertTrue("fix the crash" in second && "Before Codex" in second)
        assertEquals("", RecapBuilder.earlierIn("a message without a recap"))
    }

    @Test fun shorteningKeepsBothEnds() {
        val recap = RecapBuilder.build("Codex", "", emptyList(), partial = "start " + "m".repeat(50_000) + " end")
        assertTrue(recap.length < 10_000)
        assertTrue("start mmm" in recap && "[…]" in recap && "mmm end" in recap)
    }
}
