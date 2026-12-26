package dev.parallax.app

import dev.parallax.app.discovery.topic.*
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.account.SignInPhase
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.companion.Entity

data class Article(val url: String, val title: String, val publisher: String, val publishedAt: String, val sentences: List<String>, val pasted: Boolean = false,
    val restricted: Boolean = false, val description: String? = null, val pageNumbers: List<Int>? = null, val postAuthor: String? = null)
internal fun Article.pageLabel(sentenceIndex: Int): String? =
    pageNumbers?.getOrNull(sentenceIndex)?.takeIf { it > 0 }?.let { "Page $it" }
enum class Relation { AGREES, QUALIFIES, DISAGREES, NOT_FOUND, UNCLEAR }
internal fun Relation?.acceptsReference(sentenceIndex: Int?) = when (this) {
    Relation.AGREES, Relation.QUALIFIES, Relation.DISAGREES -> sentenceIndex != null
    Relation.NOT_FOUND -> sentenceIndex == null
    Relation.UNCLEAR -> true
    null -> false
}

data class Evidence(val articleIndex: Int, val sentenceIndex: Int?, val relation: Relation)
data class Claim(val sentenceIndex: Int, val evidence: List<Evidence>, val exampleExplanation: String? = null)
data class Detail(
    val articleIndex: Int,
    val sentenceIndex: Int,
    val evidence: List<Evidence>? = null,
    val seedNotFound: Boolean? = null,
)
data class EntityHint(val name: String, val aliases: List<String>, val kind: String)
/** Attribution only. Never feed excluded reports into claim evidence or AI requests. */
enum class RelatedReason { SAME_PUBLISHER, OVERLAP, DEPENDENT }
data class RelatedReport(val url: String, val title: String, val publisher: String, val reason: RelatedReason,
    val overlaps: String? = null)
internal fun Article.related(reason: RelatedReason, overlaps: String? = null) =
    RelatedReport(url, title, publisher, reason, overlaps)

data class Story(val seed: Article, val sources: List<Article> = emptyList(), val claims: List<Claim> = emptyList(), val summary: String = "", val notes: List<String> = emptyList(), val demo: Boolean = false,
    val additions: List<Detail>? = null, val overviewEvidence: List<Detail>? = null,
    val entities: List<EntityHint>? = null, val perspectives: Perspectives? = null,
    val documents: DocumentResearch? = null, val profiles: List<PublisherProfile>? = null,
    val savedAt: Long? = null, val checkedAt: Long? = null, val followed: Boolean = false, val unread: Boolean = false,
    val relatedReports: List<RelatedReport>? = null) {
    val hasComparison get() = perspectives != null || claims.isNotEmpty() || !overviewEvidence.isNullOrEmpty() || !additions.isNullOrEmpty()
}
data class Background(val entity: Entity, val answer: WebAnswer)
data class Explanation(val request: Action.Explain, val text: String)
data class Answer(val question: String, val text: String, val evidence: List<Evidence>, val dated: List<DatedPassage> = emptyList(), val acrossTime: Boolean = false)
data class State(
    val connected: Boolean = false,
    val accountMessage: String = "",
    val signInPhase: SignInPhase = SignInPhase.READY,
    val url: String = "",
    val shareId: Long = 0,
    val story: Story? = null,
    val openHighlight: Highlight? = null,
    val analysis: Map<String, AnalysisStatus> = emptyMap(),
    val checks: Map<String, CheckOutcome> = emptyMap(),
    val history: List<Story> = emptyList(),
    val previousVersions: List<Story> = emptyList(),
    val checkMessage: String = "",
    val documentMessage: String = "",
    val documentTarget: Int? = null,
    val progress: String = "",
    val error: String = "",
    val answer: Answer? = null,
    val explanation: Explanation? = null,
    val lookup: Action.Lookup? = null,
    val background: Background? = null,
    val settings: ReaderSettings = ReaderSettings(),
    val library: Library = Library(),
    val search: LibraryResults? = null,
    val collectionAnswer: CollectionAnswer? = null,
    val catalog: ModelCatalog = ModelCatalog(),
    val journalProblem: Boolean = false,
    val follows: List<FollowedTopic> = emptyList(),
    val explore: Explore? = null
)
sealed interface Action {
    data object ExploreTopics : Action
    data class RecoverTopics(val reset: Boolean) : Action
    data class SaveTopic(val revision: Long, val previous: FollowedTopic?) : Action
    data class RevisitTopic(val id: String, val nextWindow: Boolean = false) : Action
    data class PauseTopic(val id: String, val paused: Boolean) : Action
    data class WatchTopic(val topicId: String, val url: String?, val alerts: Boolean = false) : Action
    data class MarkTopicRead(val item: TopicItem, val read: Boolean) : Action
    data class MuteTopic(val id: String, val muted: Boolean) : Action
    data class RemoveTopic(val id: String) : Action
    data object CloseTopics : Action
    data class EditTopic(val draft: TopicDraft) : Action
    data class SelectTopic(val revision: Long, val urls: Set<String>) : Action
    data class SearchTopic(val query: TopicQuery, val session: Long) : Action
    data object CancelTopic : Action
    data class GroupReports(val revision: Long) : Action
    data object CancelGroups : Action
    data class SeparateReport(val match: EventMatch) : Action
    data object UndoSeparation : Action
    data class ReadTopic(val revision: Long, val url: String, val also: List<String>) : Action
    data class CompareTopic(val revision: Long) : Action
    data class Url(val value: String) : Action
    data object Read : Action
    data object ReadWithoutAnalysis : Action
    data class CancelAnalysis(val url: String) : Action
    data class PastePost(val text: String) : Action
    data class Paste(val headline: String, val body: String) : Action
    data class UpdateSettings(val settings: ReaderSettings) : Action
    data object RefreshModels : Action
    data object Connect : Action
    data object Disconnect : Action
    data object CancelSignIn : Action
    data object Demo : Action
    data object AnalyzePerspectives : Action
    data class FindDocuments(val claimIndex: Int? = null) : Action
    data class ResearchPublisher(val publisher: String) : Action
    data object ToggleFollow : Action
    data object MarkReviewed : Action
    data class CheckDevelopments(val compare: Boolean) : Action
    data class ViewVersion(val story: Story) : Action
    data object Home : Action
    data class Organize(val edit: LibraryEdit) : Action
    data class SearchLibrary(val query: LibraryQuery?) : Action
    data class AskCollection(val stories: List<Story>, val question: String) : Action
    data object CloseCollectionAsk : Action
    data class ImportPdf(val uri: android.net.Uri) : Action
    data class RemovePdf(val record: PrimaryRecord) : Action
    data class ComparePdf(val record: PrimaryRecord) : Action
    data object Cancel : Action
    data class Open(val story: Story, val highlight: Highlight? = null) : Action
    data class CheckFollowing(val urls: List<String>) : Action
    data class Delete(val story: Story) : Action
    data class Compare(val extraUrls: List<String> = emptyList(), val headline: String? = null, val selectedOnly: Boolean = false) : Action
    data class Lookup(val entity: Entity) : Action
    data class Explain(val index: Int, val portuguese: Boolean, val simple: Boolean) : Action
    data class Ask(val question: String, val acrossTime: Boolean = false) : Action
    data class Browse(val url: String) : Action
}

// Oldest first. Previous versions are loaded only for the current reader, never nested in a Story.
internal fun State.versions(): List<Story> = previousVersions + listOfNotNull(story)
