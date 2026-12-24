package dev.parallax.app

import dev.parallax.app.account.AiFailure
import dev.parallax.app.account.AiProblem
import dev.parallax.app.discovery.Discovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AutomaticAnalysisTest {
    private val seed = Article("https://paper.example/vote?token=secret", "Bridge repair funding",
        "paper.example", "2025-05-01", listOf(
            "The council approved repairs on Monday.",
            "Harbor bridge repairs will cost 12 million dollars."
        ))
    private val original = Story(seed, savedAt = 42L)
    private val all = AutoAnalysis(enabled = true)
    private val report = "https://local.example/bridge"
    private val minutes = "https://council.gov/minutes"
    private val compared = """{"matches":[{"sourceIndex":0,"exactEvent":true,"independent":true,
        "seedSentence":0,"sourceSentence":0}],"claims":[{"seedSentence":1,
        "evidence":[{"sourceIndex":0,"sentenceIndex":1,"relation":"QUALIFIES"}]}]}"""
    private val saved = mutableListOf<Story>()
    private val progress = mutableListOf<String>()
    private val requests = mutableListOf<String>()

    private fun page(url: String): Pair<String, String> {
        val body = when (url) {
            report -> """
                <h1>Bridge work approved</h1><p>On Monday councillors agreed to fund the new bridge project.</p>
                <p>The budget is capped at 12 million dollars.</p>
                <p>Construction is expected to begin next spring, when officials hope to reopen the older crossing
                upstream so pedestrians and cyclists can get to work without driving.</p>"""
            minutes -> """
                <h1>Council meeting minutes</h1><p>The City Council adopts the following resolution.</p>
                <p>Funding for Harbor bridge repairs is capped at 12 million dollars.</p>
                <p>The public works department shall publish its schedule before the end of this month and
                notify residents of any potential delays caused by particularly bad weather.</p>"""
            else -> {
                assertTrue(url.endsWith("/about"))
                """<h1>About us</h1><p>We are owned by Local Media.</p>
                <p>Our newsroom covers the neighborhoods around the waterfront and the surrounding countryside.</p>
                <p>We report on transportation, healthcare, science, politics and education, with an emphasis
                on the lives of working families and community organizations.</p>"""
            }
        }
        return url to "<article>$body</article>"
    }

    private fun fixtureSearch(query: String): List<String> {
        assertFalse("secret" in query)
        return when {
            query.startsWith("Find current disclosures") -> {
                val domain = query.substringAfter("for ").substringBefore(" ")
                requests.add("search $domain")
                listOf("https://$domain/about")
            }
            query.startsWith("Cite up to") -> {
                requests.add("search documents")
                listOf(minutes)
            }
            else -> {
                requests.add("search reports")
                listOf(report, report, seed.url)
            }
        }
    }

    private fun fixtureCompletion(input: String): String {
        assertFalse("secret" in input)
        val json = JSONObject(input)
        return when {
            json.has("candidates") -> {
                requests.add("compare")
                compared
            }
            json.has("articles") -> {
                requests.add("perspectives")
                """{"frames":[{"articleIndex":0,"sentenceIndex":1,"angle":"ECONOMIC"}]}"""
            }
            json.has("documents") -> {
                requests.add("documents")
                """{"records":[{"documentIndex":0,"kind":"GOVERNMENT","originIndex":0,
                    "matches":[{"claimIndex":1,"sentenceIndex":1,"relation":"QUALIFIES"}]}]}"""
            }
            else -> {
                requests.add("profile " + json.getString("publisher"))
                """{"findings":[{"field":"OWNER","value":"Local Media","page":0,"sentence":0}]}"""
            }
        }
    }

    private suspend fun analyze(
        story: Story = original,
        options: AutoAnalysis = all,
        search: suspend (String) -> List<String> = { fixtureSearch(it) },
        complete: suspend (String, String) -> String = { _, input -> fixtureCompletion(input) },
        save: suspend (Story) -> Unit = { saved.add(it) }
    ) = analyzeNewLink(story, options, Discovery(search, complete) { page(it) },
        search, complete, { progress.add(it) }, save)

    @Test fun eachValidatedStepBuildsOnTheLastSavedResult() = runTest {
        val message = analyze(complete = { _, input ->
            val payload = JSONObject(input)
            if (payload.has("documents")) {
                assertEquals(2, saved.size)
                assertEquals(1, payload.getJSONArray("claims").length())
                assertEquals(1, payload.getJSONArray("claims").getJSONObject(0).getInt("claimIndex"))
            }
            fixtureCompletion(input)
        })
        assertEquals("Automatic analysis complete.", message)
        assertEquals(listOf("search reports", "compare", "perspectives", "search documents", "documents",
            "search paper.example", "profile paper.example", "search local.example", "profile local.example"), requests)
        assertEquals(5, saved.size)
        assertTrue(saved.all { it.seed == seed && it.savedAt == 42L && it.summary.isNotBlank() })
        assertEquals(Relation.QUALIFIES, saved[0].claims.single().evidence.single().relation)
        assertNull(saved[0].perspectives)
        assertEquals(PassageRef(0, 1), saved[1].perspectives!!.frames.single().ref)
        assertNull(saved[1].documents)
        assertEquals(minutes, saved[2].documentsFor(1).single().first.article.url)
        assertNull(saved[2].profiles)
        assertEquals(seed.publisher, saved[3].profiles!!.single().publisher)
        val final = decodeStory(encodeStory(saved.last()))
        assertEquals("Local Media", final.sharedOwner(seed.publisher, "local.example"))
        assertEquals(saved[2], final.copy(profiles = null))
        assertTrue(progress.last().contains("2 of 2"))
    }

    @Test fun optOutAndIneligibleInputsNeverStartRequests() = runTest {
        analyze(options = AutoAnalysis())
        analyze(options = all.copy(compare = false, documents = false, publishers = false))
        analyze(original.copy(demo = true))
        for (article in listOf(
            seed.copy(pasted = true), seed.copy(pageNumbers = listOf(1, 2)),
            seed.copy(url = "content://downloads/42"), seed.copy(url = "https://127.0.0.1"),
            seed.copy(restricted = true, postAuthor = "@person"),
            seed.copy(restricted = true, title = " "), seed.copy(sentences = emptyList())
        )) analyze(Story(article))
        assertTrue(requests.isEmpty())
        assertTrue(saved.isEmpty())
        assertTrue(progress.isEmpty())
    }

    @Test fun optionalResearchCanRunIndependentlyWithoutComparing() = runTest {
        analyze(options = all.copy(compare = false, publishers = false))
        assertEquals(listOf("search documents", "documents"), requests)
        assertEquals(minutes, saved.single().documents!!.records.single().article.url)
        requests.clear()
        analyze(options = all.copy(compare = false, documents = false))
        assertEquals(listOf("search paper.example", "profile paper.example"), requests)
        assertEquals(seed.publisher, saved.last().profiles!!.single().publisher)
        requests.clear()
        analyze(options = all.copy(perspectives = false, documents = false, publishers = false))
        assertEquals(listOf("search reports", "compare"), requests)
        assertTrue(saved.last().hasComparison)
    }

    @Test fun restrictedHeadlineFindsCoverageWithoutSendingBodyOrSearchingForDocuments() = runTest {
        val restricted = seed.copy(url = "https://paper.example/secret", restricted = true,
            sentences = listOf("secret"), description = "The council voted.")
        val message = analyze(Story(restricted))
        assertEquals(listOf("search reports", "compare", "search paper.example", "profile paper.example",
            "search local.example", "profile local.example"), requests)
        assertTrue("two readable reports" in message)
        assertTrue("readable claims" in message)
        assertEquals(listOf(Detail(0, 0)), saved.last().overviewEvidence)
        assertTrue(saved.last().seed.sentences.isEmpty())
    }

    @Test fun emptyCoverageStillSavesNotesAndUnverifiedLeadsWithoutOpeningPdfs() = runTest {
        val pdf = "https://council.gov/record.pdf"
        val message = analyze(options = all.copy(publishers = false), search = { query ->
            if (query.startsWith("Cite up to")) listOf(pdf) else emptyList()
        })
        assertTrue(requests.isEmpty())
        assertTrue("No matching reports" in message)
        assertTrue("unverified" in message)
        assertTrue(saved.first().notes.isNotEmpty())
        assertEquals(pdf, saved.last().documents!!.leads.single().url)
    }

    @Test fun malformedComparisonDoesNotBlockIndependentResearchOrExposeErrors() = runTest {
        val message = analyze(complete = { _, input ->
            if (JSONObject(input).has("candidates")) "invalid secret" else fixtureCompletion(input)
        })
        assertTrue("Comparison unavailable" in message)
        assertFalse("secret" in message)
        assertEquals(listOf("search reports", "search documents", "documents",
            "search paper.example", "profile paper.example"), requests)
        assertTrue(saved.last().sources.isEmpty())
        assertNotNull(saved.last().documents)
        assertNotNull(saved.last().profiles)
    }

    @Test fun refusalTimeoutAndOneMissingProfileLeaveOtherResultsIntact() = runTest {
        val message = analyze(complete = { _, input ->
            val payload = JSONObject(input)
            when {
                payload.has("articles") -> throw AiFailure(AiProblem.Declined)
                payload.has("documents") -> delay(150_000)
                payload.optString("publisher") == seed.publisher -> throw IOException("secret")
            }
            fixtureCompletion(input)
        })
        assertTrue("declined" in message)
        assertTrue("timed out" in message)
        assertTrue("Publisher research unavailable" in message)
        assertFalse("secret" in message)
        assertEquals(2, saved.size)
        assertEquals(saved.first(), saved.last().copy(profiles = null))
        assertEquals("local.example", saved.last().profiles!!.single().publisher)
    }

    @Test fun accountAndServiceProblemsStopFurtherRequestsWithoutRetrying() = runTest {
        for (problem in listOf(AiProblem.AllowanceUsedUp, AiProblem.NoAccess, AiProblem.NeedsReconnecting,
            AiProblem.NoNetwork, AiProblem.ServiceUnavailable, AiProblem.Failed)) {
            requests.clear()
            saved.clear()
            val message = analyze(complete = { _, input ->
                if (JSONObject(input).has("articles")) throw AiFailure(problem)
                fixtureCompletion(input)
            })
            assertTrue("stopped" in message)
            if (problem == AiProblem.AllowanceUsedUp) assertTrue("usage limit" in message)
            assertEquals(listOf("search reports", "compare"), requests)
            assertTrue(saved.single().hasComparison)
        }
    }

    @Test fun cancellingAnActiveRequestLeavesCompletedStepsSaved() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = launch {
            analyze(complete = { _, input ->
                if (JSONObject(input).has("articles")) {
                    started.complete(Unit)
                    awaitCancellation()
                }
                fixtureCompletion(input)
            })
        }
        started.await()
        job.cancelAndJoin()
        assertEquals(listOf("search reports", "compare"), requests)
        assertTrue(saved.single().hasComparison)
        assertNull(saved.single().perspectives)
    }

    @Test fun cancellationAndPersistenceFailurePropagateBeforeMoreWorkCanStart() = runTest {
        for (failure in listOf(CancellationException("cancelled"), IOException("storage"))) {
            requests.clear()
            try {
                analyze(save = { throw failure })
                fail("Expected interruption")
            } catch (error: Exception) {
                assertSame(failure, error)
            }
            assertEquals(listOf("search reports", "compare"), requests)
        }
    }
}
