package com.sovereignedge.waypoint.ui.ask

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sovereignedge.waypoint.GuideApp
import com.sovereignedge.waypoint.R
import com.sovereignedge.waypoint.ai.ChatMessage
import com.sovereignedge.waypoint.ai.Generator
import com.sovereignedge.waypoint.ui.common.AppIcon
import com.sovereignedge.waypoint.ui.common.AppIconButton
import com.sovereignedge.waypoint.ui.common.EmptyState
import com.sovereignedge.waypoint.ui.common.Markdown

private val STARTERS = listOf("What should I do first?", "Good ways to earn money early on", "How do I lose a wanted level?")

/**
 * The AI tab. Without an API key it leads to the player's own assistant; with one it is also a built-in chat, whose
 * conversation lives in memory only and is gone when the app closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(app: GuideApp, modifier: Modifier, onOpenSettings: () -> Unit, onOpenAi: () -> Unit, onBack: (() -> Unit)? = null) {
    val chat by app.generator.chat.collectAsStateWithLifecycle()
    val running by app.generator.running.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val job = running[Generator.ASK]
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(chat.size, chat.lastOrNull()?.text?.length) {
        if (chat.isNotEmpty()) listState.scrollToItem(chat.lastIndex, Int.MAX_VALUE)
    }
    val send = { text: String ->
        if (text.isNotBlank() && job == null) {
            app.generator.send(text.trim())
            draft = ""
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("AI CHAT") },
                navigationIcon = { if (onBack != null) AppIconButton(R.drawable.ic_arrow_back, "Back", onClick = onBack) },
                actions = {
                    if (settings.hasApiKey) AppIconButton(R.drawable.ic_sparkle, "Ask your own AI", onClick = onOpenAi)
                    if (chat.isNotEmpty()) AppIconButton(R.drawable.ic_delete, "Clear conversation") { app.generator.clearChat() }
                    AppIconButton(R.drawable.ic_settings, "Settings", onClick = onOpenSettings)
                },
            )
        },
    ) { padding ->
        // Without an API key this tab is the way into the player's own assistant; the built-in chat is an optional extra.
        if (!settings.hasApiKey) {
            Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    icon = R.drawable.ic_sparkle,
                    title = "An extra, not a requirement",
                    body = "The guide works on its own. If you already pay for Claude or ChatGPT, you can open it here with your playthrough filled in and ask it anything about the game.",
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                )
                Button(onClick = onOpenAi) { Text("Ask your own AI") }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Optional: a Claude API key in Settings adds a built-in chat and AI drafts for pages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
                TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
            return@Scaffold
        }
        Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                if (chat.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyState(
                            icon = R.drawable.ic_chat,
                            title = "Stuck on something?",
                            body = if (settings.hasApiKey) {
                                "Ask about a mission, an item or a mechanic. Answers take your active playthrough into account: how you want to play, your build and how far you are." + if (settings.webSearch) " Claude checks the web before answering." else " Web search is off, so answers come from memory."
                            } else {
                                "Answers come from Claude with your own API key. Add it in Settings to start."
                            },
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                        )
                        if (settings.hasApiKey) STARTERS.forEach { SuggestionChip(onClick = { send(it) }, label = { Text(it) }) }
                        else SuggestionChip(onClick = onOpenSettings, label = { Text("Add API key") })
                    }
                } else {
                    LazyColumn(state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(chat) { _, message -> Bubble(message) }
                        if (job != null) item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(job.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Ask about the game") },
                    enabled = settings.hasApiKey,
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (job != null) {
                    FilledIconButton(onClick = { app.generator.cancel(Generator.ASK) }) { AppIcon(R.drawable.ic_stop, "Stop") }
                } else {
                    FilledIconButton(onClick = { send(draft) }, enabled = draft.isNotBlank() && settings.hasApiKey) { AppIcon(R.drawable.ic_send, "Send") }
                }
            }
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage) {
    when {
        message.notice -> Text(message.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        message.isUser -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.widthIn(max = 320.dp)) {
                Text(message.text, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        message.text.isNotBlank() -> Column(Modifier.fillMaxWidth()) {
            Markdown(message.text, Modifier.fillMaxWidth())
            if (message.sources.isNotEmpty()) {
                val uriHandler = LocalUriHandler.current
                Text("Sources", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                message.sources.forEach { source ->
                    TextButton(
                        onClick = { runCatching { uriHandler.openUri(source.url) } },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                    ) { Text(source.title, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                }
            }
        }
    }
}
