package dev.parallax.app

import dev.parallax.app.account.SignInPhase

data class Article(val url: String, val title: String, val publisher: String, val publishedAt: String, val sentences: List<String>, val pasted: Boolean = false)
enum class Relation { AGREES, QUALIFIES, DISAGREES, NOT_FOUND, UNCLEAR }
data class Evidence(val articleIndex: Int, val sentenceIndex: Int?, val relation: Relation)
data class Claim(val sentenceIndex: Int, val evidence: List<Evidence>)
data class Story(val seed: Article, val sources: List<Article> = emptyList(), val claims: List<Claim> = emptyList(), val summary: String = "", val notes: List<String> = emptyList(), val demo: Boolean = false)
data class Answer(val question: String, val text: String, val evidence: List<Evidence>)
data class State(val connected: Boolean = false, val accountMessage: String = "", val signInPhase: SignInPhase = SignInPhase.READY, val url: String = "", val story: Story? = null, val history: List<Story> = emptyList(), val progress: String = "", val error: String = "", val answer: Answer? = null)
sealed interface Action {
    data class Url(val value: String) : Action
    data object Read : Action
    data class Paste(val headline: String, val body: String) : Action
    data object Connect : Action
    data object Disconnect : Action
    data object CancelSignIn : Action
    data object Demo : Action
    data object Home : Action
    data object Cancel : Action
    data class Open(val story: Story) : Action
    data class Delete(val story: Story) : Action
    data class Compare(val extraUrls: List<String> = emptyList()) : Action
    data class Ask(val question: String) : Action
    data class Browse(val url: String) : Action
}
