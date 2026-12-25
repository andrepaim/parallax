package dev.parallax.app

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.account.Account
import dev.parallax.app.account.SignInPhase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/** Explicitly opted-in benchmark only. Normal device suites never send requests. */
class RetrievalDeviceTest {
    @Test fun captureGatewayCitations() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("parallaxRetrieval") == "paired")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "dev.parallax.app.debug")
        val nonce = requireNotNull(args.getString("nonce"))
        require(nonce.matches(Regex("[0-9a-f]{16}")))
        val topic = JSONObject(String(Base64.decode(args.getString("topic"), Base64.URL_SAFE), Charsets.UTF_8))
        val preferences = SettingsStore(app.getSharedPreferences("parallax-settings", Context.MODE_PRIVATE))
        val preferred = preferences.load().preferredModel
        val account = Account(app) { preferred }
        val query = topic.getString("query")
        val scope = listOf("country", "language", "start", "end").joinToString(" ") { topic.getString(it) }
        val output = File(app.cacheDir, "retrieval-$nonce")
        check(output.mkdir())
        runBlocking {
            val model = withTimeout(30_000) {
                check(account.connection.first { it.phase == SignInPhase.READY }.connected)
                account.refreshModels()
                val ready = account.connection.first { !it.catalog.refreshing && it.catalog.models.isNotEmpty() }
                checkNotNull(ready.catalog.resolve(preferred))
            }
            repeat(2) { page ->
                check(account.connection.value.catalog.resolve(preferred) == model)
                val prompt = if (topic.getString("language") == "pt") {
                    "Encontre até 20 reportagens distintas com links citados. Inclua fontes primárias."
                } else {
                    "Find up to 20 distinct reports with cited links. Include primary records."
                }
                val start = Instant.now()
                val before = SystemClock.elapsedRealtime()
                val answer = withTimeout(180_000) { account.research("$query\n$scope\n$prompt") }
                val data = JSONObject().put("status", "ok").put("topic", topic)
                    .put("start", start.toString()).put("model", model)
                    .put("seconds", (SystemClock.elapsedRealtime() - before) / 1000.0)
                    .put("webLinks", answer.metadata(0).getJSONArray("webLinks"))
                File(output, "$page.json").writeText(data.toString())
            }
        }
    }
}
