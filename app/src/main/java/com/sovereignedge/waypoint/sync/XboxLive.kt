package com.sovereignedge.waypoint.sync

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Reads the signed-in player's own Xbox achievements for one game.
 *
 * The player signs in on Microsoft's page in their browser (authorization code with PKCE; this app never sees the
 * password). The code is traded for a Microsoft token, that for an Xbox user token, and that for the XSTS token the
 * Xbox services accept. Nothing is kept: the tokens live in memory for one sync and are dropped.
 *
 * It needs an app registration (a client id) made by whoever builds the app; see the README.
 */
class XboxLive(private val clientId: String) {
    class Failure(message: String) : Exception(message)

    class Session(val header: String, val xuid: String, val gamertag: String)

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    val redirectUri get() = redirectUri(clientId)

    /** The Microsoft sign-in page for this app. [verifier] and [state] come from [newVerifier] and must be kept until the redirect. */
    fun authorizeUrl(verifier: String, state: String): Uri = Uri.parse(AUTHORIZE).buildUpon()
        .appendQueryParameter("client_id", clientId)
        .appendQueryParameter("response_type", "code")
        .appendQueryParameter("redirect_uri", redirectUri)
        .appendQueryParameter("scope", SCOPE)
        .appendQueryParameter("state", state)
        .appendQueryParameter("code_challenge", challenge(verifier))
        .appendQueryParameter("code_challenge_method", "S256")
        .appendQueryParameter("prompt", "select_account")
        .build()

    suspend fun signIn(code: String, verifier: String): Session = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("client_id", clientId).add("grant_type", "authorization_code").add("code", code)
            .add("redirect_uri", redirectUri).add("code_verifier", verifier).build()
        val microsoft = call(Request.Builder().url(TOKEN).post(form).build(), "Microsoft sign-in").optString("access_token")
        if (microsoft.isEmpty()) throw Failure("Microsoft sign-in returned no token.")

        val user = call(xblPost("https://user.auth.xboxlive.com/user/authenticate", userTokenRequest(microsoft)), "Xbox sign-in").optString("Token")
        val xsts = call(xblPost("https://xsts.auth.xboxlive.com/xsts/authorize", xstsRequest(user)), "Xbox sign-in")
        session(xsts) ?: throw Failure("Xbox sign-in returned no profile. Does this Microsoft account have an Xbox profile?")
    }

    /** The titleId of the first game in the player's history whose normalized name matches one of [names], or null if they have not played it. */
    suspend fun findTitle(session: Session, names: Collection<String>): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://titlehub.xboxlive.com/users/xuid(${session.xuid})/titles/titlehistory/decoration/achievement?maxItems=2000")
            .header("Authorization", session.header).header("x-xbl-contract-version", "2").header("Accept-Language", "en-US").build()
        titleId(call(request, "Xbox game list"), names)
    }

    /** Convenience overload for a single exact game title. */
    suspend fun findTitle(session: Session, name: String): String? = findTitle(session, listOf(name))

    /** Names of the achievements the player has unlocked in one game. */
    suspend fun unlocked(session: Session, titleId: String): List<String> = withContext(Dispatchers.IO) {
        val names = mutableListOf<String>()
        var token = ""
        // A page cap far above any real list: a service that keeps handing back a token must not loop forever.
        repeat(20) {
            val url = "https://achievements.xboxlive.com/users/xuid(${session.xuid})/achievements?titleId=$titleId&maxItems=200&unlockedOnly=true" +
                if (token.isNotEmpty()) "&continuationToken=${Uri.encode(token)}" else ""
            val page = call(
                Request.Builder().url(url).header("Authorization", session.header).header("x-xbl-contract-version", "2").header("Accept-Language", "en-US").build(),
                "Xbox achievements",
            )
            names += unlockedNames(page)
            token = page.optJSONObject("pagingInfo")?.optString("continuationToken").orEmpty().takeIf { it != "null" }.orEmpty()
            if (token.isEmpty()) return@withContext names
        }
        names
    }

    private fun xblPost(url: String, body: JSONObject) = Request.Builder().url(url)
        .header("x-xbl-contract-version", "1").header("Accept", "application/json")
        .post(body.toString().toRequestBody("application/json".toMediaType())).build()

    private fun call(request: Request, what: String): JSONObject {
        val response = try {
            http.newCall(request).execute()
        } catch (e: java.io.IOException) {
            throw Failure("$what could not be reached. Check the connection and try again.")
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw Failure(describe(what, it.code, text))
            return runCatching { JSONObject(text) }.getOrElse { throw Failure("$what sent an answer this app could not read.") }
        }
    }

    companion object {
        private const val AUTHORIZE = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize"
        private const val TOKEN = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        private const val SCOPE = "XboxLive.signin"

        /** Microsoft's convention for a mobile app's redirect: the scheme carries the client id. */
        fun redirectScheme(clientId: String) = "msal$clientId"
        fun redirectUri(clientId: String) = "${redirectScheme(clientId)}://auth"

        fun newVerifier(): String = ByteArray(48).also { SecureRandom().nextBytes(it) }.let(::b64)
        fun challenge(verifier: String): String = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

        fun userTokenRequest(microsoftToken: String): JSONObject = JSONObject()
            .put("RelyingParty", "http://auth.xboxlive.com").put("TokenType", "JWT")
            .put("Properties", JSONObject().put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com").put("RpsTicket", "d=$microsoftToken"))

        fun xstsRequest(userToken: String): JSONObject = JSONObject()
            .put("RelyingParty", "http://xboxlive.com").put("TokenType", "JWT")
            .put("Properties", JSONObject().put("UserTokens", JSONArray().put(userToken)).put("SandboxId", "RETAIL"))

        fun session(xsts: JSONObject): Session? {
            val token = xsts.optString("Token")
            val claims = xsts.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0) ?: return null
            val hash = claims.optString("uhs")
            val xuid = claims.optString("xid")
            if (token.isEmpty() || hash.isEmpty() || xuid.isEmpty()) return null
            return Session("XBL3.0 x=$hash;$token", xuid, claims.optString("gtg"))
        }

        fun normalizeTitle(raw: String): String = raw
            .replace("™", "")
            .replace("®", "")
            .replace("©", "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .lowercase(java.util.Locale.ROOT)

        fun titleId(history: JSONObject, names: Collection<String>): String? {
            val wanted = names.map(::normalizeTitle).filter { it.isNotEmpty() }.toSet()
            if (wanted.isEmpty()) return null
            val titles = history.optJSONArray("titles") ?: return null
            return (0 until titles.length()).mapNotNull { titles.optJSONObject(it) }
                .firstOrNull { entry ->
                    val normalized = normalizeTitle(entry.optString("name"))
                    wanted.any { alias -> normalized == alias || normalized.startsWith("$alias ") }
                }?.optString("titleId")?.takeIf { it.isNotEmpty() }
        }

        fun titleId(history: JSONObject, name: String): String? = titleId(history, listOf(name))

        fun unlockedNames(page: JSONObject): List<String> {
            val list = page.optJSONArray("achievements") ?: return emptyList()
            return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                .filter { it.optString("progressState").equals("Achieved", ignoreCase = true) }
                .map { it.optString("name") }.filter { it.isNotBlank() }
        }

        /** Xbox sign-in refuses some accounts with a numeric reason; say what the player can do about it. */
        fun describe(what: String, code: Int, body: String): String {
            val xerr = runCatching { JSONObject(body).optLong("XErr") }.getOrDefault(0L)
            return when {
                xerr == 2148916233L -> "This Microsoft account has no Xbox profile yet. Sign in once on an Xbox or at xbox.com, then try again."
                xerr == 2148916238L -> "This is a child account. It has to be added to a family by an adult before apps can read its achievements."
                xerr == 2148916235L -> "Xbox Live is not available in this account's country."
                code == 400 && body.contains("invalid_grant") -> "The sign-in expired before it finished. Try again."
                code == 401 || code == 403 -> "$what was refused ($code). Sign in again, and check the account's privacy settings allow apps to see achievements."
                code == 429 -> "$what is busy. Wait a minute and try again."
                else -> "$what failed ($code)."
            }
        }
    }
}
