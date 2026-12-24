package dev.parallax.app

import dev.parallax.app.account.SignInPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AnalysisQueueTest {
    private val settings = ReaderSettings(automatic = AutoAnalysis(enabled = true))
    private val original = Story(Article("https://public.org/a", "Report", "public.org", "", listOf("A story.")))
    private val another = Story(original.seed.copy(url = "https://public.org/b"))
    private val state = MutableStateFlow(State(settings = settings, connected = true))

    @Test fun onlyANewExplicitLinkWithUnchangedPermissionCanRun() = runTest {
        val calls = mutableListOf<Story>()
        val queue = AnalysisQueue(this, state) { story, _, _ -> calls.add(story); "Complete" }
        for (action in listOf(Action.Url("x"), Action.ReadWithoutAnalysis, Action.Open(original),
            Action.Paste("title", "body"), Action.PastePost("text"), Action.Demo, Action.CheckDevelopments(false))) {
            queue.submit(action, null, original, settings)
        }
        queue.submit(Action.Read, original, original, settings)
        queue.submit(Action.Read, null, original.copy(demo = true), settings)
        queue.submit(Action.Read, null, original.copy(seed = original.seed.copy(pasted = true)), settings)
        queue.submit(Action.Read, null, original, ReaderSettings())
        queue.submit(Action.Read, null, original, settings.copy(preferredModel = "different"))
        state.value = state.value.copy(settings = ReaderSettings())
        queue.submit(Action.Read, null, original, settings)
        testScheduler.advanceUntilIdle()
        assertTrue(calls.isEmpty())
        assertTrue(state.value.analysis.isEmpty())
    }

    @Test fun worksAcrossNavigationAvoidsDuplicatesAndNeverRunsTwoLinksAtOnce() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        val queue = AnalysisQueue(this, state) { story, _, progress ->
            started.add(story.seed.url)
            progress("Comparing")
            gate.await()
            "Done"
        }
        for (story in listOf(original, original, another)) queue.submit(Action.Read, null, story, settings)
        state.value = state.value.copy(story = another)
        testScheduler.runCurrent()
        assertEquals(listOf(original.seed.url), started)
        assertEquals("Comparing", state.value.analysis.getValue(original.seed.url).message)
        assertTrue(state.value.analysis.getValue(another.seed.url).active)
        state.value = state.value.copy(story = null)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(original.seed.url, another.seed.url), started)
        assertTrue(state.value.analysis.values.all { !it.active && it.message == "Done" })
        assertNull(state.value.story)
    }

    @Test fun cancelledAndForgottenJobsCannotBringBackStaleProgress() = runTest {
        val calls = mutableListOf<Story>()
        val queue = AnalysisQueue(this, state) { story, _, progress ->
            calls.add(story)
            try { awaitCancellation() } finally { progress("late") }
        }
        queue.submit(Action.Read, null, original, settings)
        queue.submit(Action.Read, null, another, settings)
        testScheduler.runCurrent()
        queue.forget(another.seed.url)
        queue.cancelAll()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(original), calls)
        assertFalse(another.seed.url in state.value.analysis)
        val stopped = state.value.analysis.getValue(original.seed.url)
        assertFalse(stopped.active)
        assertTrue(stopped.message.contains("stopped"))
    }

    @Test fun signedOutImportNeverRunsLaterButStartupCanFinishLoading() = runTest {
        val calls = mutableListOf<Story>()
        val queue = AnalysisQueue(this, state) { story, _, _ -> calls.add(story); "Complete" }
        state.value = state.value.copy(connected = false)
        queue.submit(Action.Read, null, original, settings)
        assertTrue(state.value.analysis.getValue(original.seed.url).message.contains("Connect"))
        state.value = state.value.copy(signInPhase = SignInPhase.STARTING)
        queue.submit(Action.Read, null, another, settings)
        testScheduler.runCurrent()
        assertTrue(calls.isEmpty())
        state.value = state.value.copy(connected = true, signInPhase = SignInPhase.READY)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(another), calls)
    }
}
