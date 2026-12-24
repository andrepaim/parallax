package dev.parallax.app

import dev.parallax.app.account.AiFailure
import dev.parallax.app.account.AiProblem
import dev.parallax.app.discovery.Discovery
import dev.parallax.app.discovery.PublicWeb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

// The caller checks for a new URL in history and saves the original before starting this work.
internal suspend fun analyzeNewLink(
    story: Story,
    options: AutoAnalysis,
    discovery: Discovery,
    search: suspend (String) -> List<String>,
    complete: suspend (String, String) -> String,
    progress: (String) -> Unit,
    save: suspend (Story) -> Unit,
): String {
    val seed = story.seed
    if (!options.enabled || !options.hasSteps || story.demo || seed.pasted || seed.pageNumbers != null) return ""
    if (seed.title.isBlank() || (seed.restricted && seed.postAuthor != null) ||
        (!seed.restricted && seed.sentences.none { it.isNotBlank() })) {
        return "Automatic analysis skipped. No readable article or public headline."
    }
    try {
        if (PublicWeb.publisher(seed.url) != seed.publisher) return ""
    } catch (_: IOException) {
        return ""
    }

    var current = story
    val issues = linkedSetOf<String>()
    var stopped = false

    suspend fun step(name: String, request: suspend () -> Story?) {
        coroutineContext.ensureActive()
        val result = try {
            request()
        } catch (error: Exception) {
            coroutineContext.ensureActive()
            when (error) {
                is TimeoutCancellationException -> issues.add("$name timed out.")
                is CancellationException -> throw error
                is IOException -> issues.add("$name unavailable.")
                is AiFailure -> {
                    // A refusal applies to one request. Do not keep spending requests on a broken connection.
                    stopped = error.problem != AiProblem.Declined
                    issues.add(when (error.problem) {
                        AiProblem.Declined -> "ChatGPT declined $name."
                        AiProblem.AllowanceUsedUp -> "ChatGPT usage limit reached."
                        AiProblem.NeedsReconnecting -> "Reconnect ChatGPT."
                        AiProblem.NoAccess -> "Your ChatGPT subscription does not allow this request."
                        AiProblem.NoNetwork -> "Could not reach ChatGPT."
                        AiProblem.ServiceUnavailable -> "ChatGPT is unavailable."
                        else -> "ChatGPT request failed."
                    })
                }
                else -> throw error
            }
            return
        }
        coroutineContext.ensureActive()
        if (result != null) {
            // A failed write must stop the run. Never issue the next request against unsaved data.
            save(result)
            current = result
        }
    }

    if (options.compare) step("Comparison") {
        val compared = discovery.compare(seed, emptyList(), progress = progress)
        when {
            compared.sources.isEmpty() -> issues.add("No matching reports.")
            !seed.restricted && compared.claims.isEmpty() -> issues.add("No matching claims.")
        }
        // All stages belong to the first read, even when comparison adds new sources.
        current.recordComparison(compared, current.savedAt ?: System.currentTimeMillis()).story
    }

    if (!stopped && options.compare && options.perspectives) {
        if (current.perspectiveArticles().size < 2) {
            issues.add("Perspectives needs two readable reports.")
        } else step("Perspectives") {
            progress("Analyzing perspectives…")
            current.copy(perspectives = analyzePerspectives(current, complete))
        }
    }

    if (!stopped && options.documents) {
        if (current.documentClaims(null).isEmpty()) {
            issues.add("Primary sources need readable claims.")
        } else step("Primary source search") {
            progress("Looking for primary sources…")
            val found = findDocuments(current, null, search, discovery::read, complete)
            when {
                found.records.isNotEmpty() -> current.addDocuments(found)
                found.leads.isNotEmpty() -> {
                    issues.add("Only unverified document links found.")
                    current.addDocuments(found)
                }
                else -> {
                    issues.add("No matching primary sources.")
                    null
                }
            }
        }
    }

    if (!stopped && options.publishers) {
        val publishers = current.researchPublishers()
        for ((index, publisher) in publishers.withIndex()) {
            if (stopped) break
            step("Publisher research") {
                progress("Researching publisher ${index + 1} of ${publishers.size}…")
                val profile = researchPublisher(publisher, search, discovery::read, complete)
                current.copy(profiles = current.profiles.orEmpty().filterNot { it.publisher == publisher } + profile)
            }
        }
    }
    coroutineContext.ensureActive()
    return when {
        stopped -> "Automatic analysis stopped. "
        issues.isNotEmpty() -> "Automatic analysis incomplete. "
        else -> "Automatic analysis complete."
    } + issues.joinToString(" ")
}
