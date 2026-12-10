package com.sovereignedge.waypoint.ai

import com.sovereignedge.waypoint.Settings
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Repo
import com.sovereignedge.waypoint.data.Source
import kotlinx.coroutines.CancellationException
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a running job is doing, for the progress line under a list or page. */
data class Progress(val status: String, val partial: String = "")

/** [id] ties a streamed answer to the request that created it; 0 for everything else. */
data class ChatMessage(
    val isUser: Boolean,
    val text: String,
    val notice: Boolean = false,
    val id: Long = 0,
    val sources: List<SourceLink> = emptyList(),
)

/**
 * Runs the Claude jobs on the application scope, so a list or a walkthrough keeps being written while the player
 * switches tabs. Screens watch [running] by key: "list:MISSION", "list:REFERENCE:Vehicles", "body:42", "ask".
 */
class Generator(
    private val scope: CoroutineScope,
    private val repo: Repo,
    private val settings: Settings,
    private val claude: ClaudeService,
) {
    private val jobs = mutableMapOf<String, Job>()
    private val _running = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val running: StateFlow<Map<String, Progress>> = _running

    /** The outcome of the last finished job, shown once as a snackbar. */
    val message = MutableStateFlow<String?>(null)

    private var nextAnswerId = 1L
    private val _chat = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chat: StateFlow<List<ChatMessage>> = _chat

    fun cancel(key: String) {
        jobs[key]?.cancel()
    }

    /**
     * Writes or tops up a list. [region] limits it to one region of the map; [category] to one Reference section.
     * The story list is always written whole, whatever region it was asked from, so that its order stays intact.
     */
    fun generateList(kind: Kind, region: String? = null, category: String? = null) {
        val scope = region.takeIf { kind != Kind.MISSION }
        run(listKey(kind, scope, category), "Asking Claude…") { report ->
            val existing = withContext(Dispatchers.IO) { repo.entriesNow(kind) }
                .filter { (scope == null || it.region == scope) && (category == null || it.category == category) }.map { it.title }
            val reply = ask(Prompts.list(kind, scope, category, existing), report, keepPartial = false)
            if (!reply.complete) return@run
            val drafts = parseDrafts(reply.text, category ?: "General").map {
                it.copy(category = category ?: it.category, region = scope ?: it.region)
            }
            val added = repo.addDrafts(kind, drafts)
            message.value = when {
                added > 0 -> "Added $added ${if (added == 1) "entry" else "entries"}."
                drafts.isNotEmpty() -> "Nothing new: everything Claude found is already listed."
                else -> "Claude couldn't confirm anything to list. Try again later or with web search on."
            }
        }
    }

    fun writeBody(entryId: Long) {
        run(bodyKey(entryId), "Asking Claude…") { report ->
            val entry = withContext(Dispatchers.IO) { repo.entryNow(entryId) } ?: return@run
            val reply = ask(Prompts.body(entry), report, keepPartial = true)
            if (reply.complete && reply.text.isNotBlank()) {
                repo.setBody(entryId, reply.text.trim(), Source.AI)
            }
        }
    }

    fun send(question: String) {
        // One answer at a time: a second question while one is streaming would have the old stream fill its bubble.
        if (jobs[ASK]?.isActive == true) return
        // A stopped answer may still be closing its stream: its empty bubble goes now, so the new one is the only one.
        _chat.update { list -> list.filterNot { it.isEmptyAnswer() } }
        val history = _chat.value.filterNot { it.notice }
        val answerId = nextAnswerId++
        _chat.update { it + ChatMessage(true, question) + ChatMessage(false, "", id = answerId) }
        run(ASK, "Thinking…") { report ->
            val mine = currentCoroutineContext()[Job]
            val turns = history.map { Turn(it.isUser, it.text) } + Turn(true, question)
            val snapshot = settings.current
            // Questions are answered for the active playthrough: its play style, build and how far the player is.
            val brief = withContext(Dispatchers.IO) {
                repo.playthroughNow(snapshot.activePlaythrough)?.let {
                    Prompts.playthroughBrief(it, repo.entriesNow(Kind.MISSION, it.id), repo.entriesNow(Kind.COLLECTIBLE, it.id))
                }
            }
            try {
                val reply = claude.stream(Prompts.system(snapshot.webSearch, snapshot.spoilerFree, brief), turns) { event ->
                    // Deliver chat mutations on Main and recheck ownership there so a stopped job can never touch a newer answer.
                    withContext(Dispatchers.Main.immediate) {
                        if (!isActive || jobs[ASK] !== mine) return@withContext
                        when (event) {
                            is ClaudeService.Event.Text -> replaceAnswer(answerId) { it + event.delta }
                            ClaudeService.Event.Searching -> report(Progress("Searching the web…"))
                            is ClaudeService.Event.Notice -> _chat.update { list ->
                                if (list.none { it.id == answerId }) list else list + ChatMessage(false, event.text, notice = true)
                            }
                        }
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    if (jobs[ASK] !== mine) return@withContext
                    // Discard any partial text streamed before a terminal refusal.
                    if (reply.refused) _chat.update { list -> list.filterNot { it.id == answerId } }
                    else if (reply.sources.isNotEmpty()) _chat.update { list -> list.map { if (it.id == answerId) it.copy(sources = reply.sources) else it } }
                }
            } finally {
                // An answer that never got any text (an error or an early stop) shouldn't stay as an empty bubble.
                _chat.update { list -> list.filterNot { it.id == answerId && it.isEmptyAnswer() } }
            }
        }
    }

    fun clearChat() {
        cancel(ASK)
        _chat.value = emptyList()
    }

    private fun ChatMessage.isEmptyAnswer() = !isUser && !notice && text.isBlank()

    private fun replaceAnswer(answerId: Long, change: (String) -> String) = _chat.update { list ->
        val index = list.indexOfFirst { it.id == answerId }
        if (index < 0) list else list.toMutableList().also { it[index] = it[index].copy(text = change(it[index].text)) }
    }

    private suspend fun ask(prompt: String, report: (Progress) -> Unit, keepPartial: Boolean): ClaudeService.Reply {
        val snapshot = settings.current
        val partial = StringBuilder()
        var status = "Asking Claude…"
        var lastReport = 0L
        return claude.stream(Prompts.system(snapshot.webSearch, snapshot.spoilerFree), listOf(Turn(true, prompt))) { event ->
            currentCoroutineContext().ensureActive()
            val before = status
            when (event) {
                is ClaudeService.Event.Text -> {
                    partial.append(event.delta)
                    status = "Writing…"
                }
                ClaudeService.Event.Searching -> status = "Searching the web…"
                is ClaudeService.Event.Notice -> message.value = event.text
            }
            // The text arrives in thousands of small pieces; copying it out for the screen on each one would be
            // quadratic, so the preview is refreshed a few times a second. The finished text is saved separately.
            val now = SystemClock.elapsedRealtime()
            if (status != before || now - lastReport >= PARTIAL_INTERVAL_MS) {
                lastReport = now
                report(Progress(status, if (keepPartial) partial.toString() else ""))
            }
        }
    }

    private fun run(key: String, firstStatus: String, block: suspend (report: (Progress) -> Unit) -> Unit) {
        if (jobs[key]?.isActive == true) return
        // Started lazily so the job is registered before its body can run. A stopped job only finishes once its
        // stream closes, by which time a retry may own the key: it then leaves the newer job's entry alone.
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block { progress -> if (jobs[key] === job) _running.update { it + (key to progress) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = ClaudeService.describe(e)
            } finally {
                if (jobs[key] === job) {
                    jobs.remove(key)
                    _running.update { it - key }
                }
            }
        }
        jobs[key] = job
        _running.update { it + (key to Progress(firstStatus)) }
        job.start()
    }

    companion object {
        const val ASK = "ask"
        private const val PARTIAL_INTERVAL_MS = 150L
        fun listKey(kind: Kind, region: String? = null, category: String? = null) =
            "list:${kind.name}:${region.takeIf { kind != Kind.MISSION } ?: ""}:${category ?: ""}"
        fun bodyKey(entryId: Long) = "body:$entryId"
    }
}
