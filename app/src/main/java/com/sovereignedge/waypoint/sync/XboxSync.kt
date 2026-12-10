package com.sovereignedge.waypoint.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sovereignedge.waypoint.BuildConfig
import com.sovereignedge.waypoint.SecretStore
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Catching a playthrough up from the player's Xbox achievements: sign in, read what is unlocked, show what that
 * proves, and tick it only once the player agrees. Nothing from the account is stored.
 */
class XboxSync(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repo: Repo,
    private val secrets: SecretStore,
) {
    sealed interface State {
        data object Idle : State
        /** The player is on Microsoft's page in their browser. */
        data object SigningIn : State
        data class Working(val what: String) : State
        /** [items] is what a sync would tick; [unlocked] of [known] achievements are unlocked on the account. */
        data class Review(val playthrough: Long, val gamertag: String, val unlocked: Int, val known: Int, val items: List<CatchupItem>) : State
        data class Done(val ticked: Int) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** False in a build made without an app registration: the feature then explains itself instead of failing. */
    val available get() = BuildConfig.XBOX_CLIENT_ID.isNotBlank()
    private val live by lazy { XboxLive(BuildConfig.XBOX_CLIENT_ID) }

    val rules: List<AchievementRule> by lazy {
        runCatching { context.assets.open("content/achievements.json").bufferedReader().use { it.readText() } }
            .map(AchievementRule::parse).getOrDefault(emptyList())
    }

    /** Opens Microsoft's sign-in in the browser. The answer comes back through [onRedirect]. */
    fun start(playthrough: Long) {
        if (!available || playthrough == 0L) return
        val verifier = XboxLive.newVerifier()
        val state = XboxLive.newVerifier().take(24)
        // Kept (encrypted) across the trip to the browser, in case Android stops the app meanwhile.
        secrets.putSecret(PENDING, "$state|$verifier|$playthrough")
        _state.value = State.SigningIn
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, live.authorizeUrl(verifier, state)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            secrets.removeSecret(PENDING)
            _state.value = State.Failed("No browser could open the Microsoft sign-in page.")
        }
    }

    /** True if [uri] was this app's sign-in redirect (handled here), false if it is someone else's link. */
    fun onRedirect(uri: Uri?): Boolean {
        if (uri == null || !available || uri.scheme != XboxLive.redirectScheme(BuildConfig.XBOX_CLIENT_ID)) return false
        val pending = secrets.secret(PENDING)?.split('|')
        // A redirect nobody asked for, or one whose state does not match, is ignored: it is not this sign-in, and
        // a sign-in in progress carries on.
        if (pending == null || pending.size != 3 || uri.getQueryParameter("state") != pending[0]) return true
        secrets.removeSecret(PENDING)
        val code = uri.getQueryParameter("code")
        when {
            uri.getQueryParameter("error") == "access_denied" -> _state.value = State.Idle
            code.isNullOrEmpty() -> _state.value = State.Failed(uri.getQueryParameter("error_description")?.substringBefore('\n') ?: "Microsoft sign-in did not finish.")
            else -> scope.launch { fetch(code, pending[1], pending[2].toLongOrNull() ?: 0L) }
        }
        return true
    }

    private suspend fun fetch(code: String, verifier: String, playthrough: Long) {
        try {
            _state.value = State.Working("Signing in to Xbox…")
            val session = live.signIn(code, verifier)
            _state.value = State.Working("Looking for $GAME…")
            val title = live.findTitle(session, GAME_ALIASES)
            if (title == null) {
                _state.value = State.Failed("${session.gamertag.ifBlank { "This account" }} has no $GAME in its Xbox history. Is this the account you play on?")
                return
            }
            _state.value = State.Working("Reading achievements…")
            val unlocked = live.unlocked(session, title)
            val placed = withContext(Dispatchers.IO) { Kind.entries.filter { it != Kind.REFERENCE }.flatMap { repo.entriesNow(it, playthrough) } }
            _state.value = State.Review(playthrough, session.gamertag, unlocked.size, rules.size, Catchup.plan(unlocked, rules, placed))
        } catch (e: XboxLive.Failure) {
            _state.value = State.Failed(e.message ?: "Xbox sync failed.")
        } catch (e: Exception) {
            android.util.Log.e("Waypoint", "Xbox sync failed", e)
            _state.value = State.Failed("Xbox sync failed unexpectedly.")
        }
    }

    /** Debug builds: the review screen for a made-up set of unlocked achievements, with no sign-in. */
    fun demo(playthrough: Long, unlocked: List<String>) {
        scope.launch {
            val placed = withContext(Dispatchers.IO) { Kind.entries.filter { it != Kind.REFERENCE }.flatMap { repo.entriesNow(it, playthrough) } }
            _state.value = State.Review(playthrough, "DemoPlayer", unlocked.size, rules.size, Catchup.plan(unlocked, rules, placed))
        }
    }

    /** Ticks the entries the player left selected. */
    fun apply(review: State.Review, chosen: Set<Long>) {
        scope.launch {
            val picked = review.items.filter { it.entry.id in chosen }
            picked.forEach { repo.setEntryDone(review.playthrough, it.entry.id, true) }
            _state.value = State.Done(picked.size)
        }
    }

    fun reset() {
        secrets.removeSecret(PENDING)
        _state.value = State.Idle
    }

    internal companion object {
        const val PENDING = "xbox_pending"
        const val GAME = "Grand Theft Auto VI"
        val GAME_ALIASES = listOf(
            GAME,
            "Grand Theft Auto 6",
            "GTA VI",
            "GTA 6",
            "Grand Theft Auto VI (Xbox Series X|S)",
        )
    }
}
