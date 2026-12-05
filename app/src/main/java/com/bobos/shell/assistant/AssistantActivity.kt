package com.bobos.shell.assistant

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobPanel
import com.bobos.shell.ui.BobTheme
import com.bobos.shell.ui.matchSystemBars
import java.util.concurrent.Executors

/** One line in the panel: a message, or a note that the assistant used a tool. */
private data class Line(val fromUser: Boolean, val text: String, val image: ByteArray? = null, val tool: Boolean = false)

/**
 * The Bob OS assistant: a side sheet over whatever is open. Claude or Gemini,
 * with the screen attached and tools to open apps, place windows and open
 * Bob OS panels.
 */
class AssistantActivity : ComponentActivity() {

    companion object {
        /** Kept while Bob OS runs, so closing and reopening continues the chat. */
        private val lines = mutableStateListOf<Line>()
        private val worker = Executors.newSingleThreadExecutor()

        @Volatile
        private var backend: AssistantBackend? = null

        private var current: AssistantActivity? = null

        /** Is the assistant on screen? Lets the same key or pen gesture open and close it. */
        val showing: Boolean get() = current != null

        fun dismiss() {
            current?.finish()
        }

        /** Opens the assistant. [prompt] is asked right away when given. */
        fun open(context: Context, prompt: String? = null) {
            context.startActivity(
                Intent(context, AssistantActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .apply { prompt?.let { putExtra("prompt", it) } },
            )
        }
    }

    private var busy by mutableStateOf(false)
    private var attachScreen by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var asking by mutableStateOf<Pair<String, (Boolean) -> Unit>?>(null)

    /** Called from the worker thread by a tool; waits for the user's answer. */
    private fun confirm(question: String): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        var answer = false
        runOnUiThread {
            asking = question to { yes ->
                answer = yes
                asking = null
                latch.countDown()
            }
        }
        latch.await(60, java.util.concurrent.TimeUnit.SECONDS)
        runOnUiThread { asking = null }
        return answer
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        matchSystemBars()
        attachScreen = ScreenGrab.last != null && AssistantStore.shareScreen(this)
        setContent { BobTheme { Panel(onClose = { finish() }) } }
        intent.getStringExtra("prompt")?.takeIf { it.isNotBlank() }?.let { send(it) }
    }

    override fun onResume() {
        super.onResume()
        current = this
        AssistantTools.confirm = ::confirm
    }

    override fun onPause() {
        super.onPause()
        if (current === this) {
            current = null
            AssistantTools.confirm = null
        }
        // Nobody is left to answer: treat an open question as no.
        asking?.second?.invoke(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        attachScreen = ScreenGrab.last != null && AssistantStore.shareScreen(this)
        intent.getStringExtra("prompt")?.takeIf { it.isNotBlank() }?.let { send(it) }
    }

    private fun backendFor(p: Provider): AssistantBackend? {
        val key = AssistantStore.apiKey(this, p) ?: return null
        return when (p) {
            Provider.CLAUDE -> ClaudeBackend(applicationContext, key, AssistantStore.claudeModel(this))
            Provider.GEMINI -> GeminiBackend(applicationContext, key, AssistantStore.geminiModel(this))
        }
    }

    private fun send(text: String) {
        if (busy || text.isBlank()) return
        val p = AssistantStore.provider(this)
        val b = backendFor(p) ?: run {
            error = "Add your ${p.label} API key first, then ask again."
            return
        }
        backend = b
        error = null
        val image = if (attachScreen) ScreenGrab.last?.let { ScreenGrab.jpeg(it) } else null
        attachScreen = false
        ScreenGrab.clear()
        lines += Line(true, text.trim(), image)
        val history = lines.filter { !it.tool }.map { ChatMessage(it.fromUser, it.text, it.image) }
        lines += Line(false, "")
        busy = true
        worker.execute {
            val result = runCatching {
                b.reply(
                    history,
                    onText = { t -> runOnUiThread { appendToLast(t) } },
                    onTool = { note ->
                        runOnUiThread {
                            val last = lines.lastIndex
                            lines.add(last, Line(false, note, tool = true))
                        }
                    },
                )
            }
            runOnUiThread {
                busy = false
                result.exceptionOrNull()?.let { error = friendly(it) }
                if (lines.lastOrNull()?.let { !it.fromUser && !it.tool && it.text.isBlank() } == true) lines.removeAt(lines.lastIndex)
            }
        }
    }

    private fun appendToLast(t: String) {
        val i = lines.lastIndex
        if (i >= 0) lines[i] = lines[i].copy(text = lines[i].text + t)
    }

    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("401") || m.contains("authentication", true) || m.contains("API key not valid", true) -> "The API key was rejected. Check it in the key box (tap the provider name)."
            m.contains("429") || m.contains("rate", true) || m.contains("quota", true) -> "Too many requests or out of credit for this key. Try again shortly."
            m.contains("Unable to resolve host") || m.contains("timeout", true) -> "No connection to the assistant. Check Wi-Fi."
            else -> m.ifBlank { e.javaClass.simpleName }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Panel(onClose: () -> Unit) {
        val c = MaterialTheme.colorScheme
        var provider by remember { mutableStateOf(AssistantStore.provider(this)) }
        var hasKey by remember(provider) { mutableStateOf(AssistantStore.apiKey(this, provider) != null) }
        var editingKey by remember { mutableStateOf(false) }
        var input by remember { mutableStateOf("") }
        val list = rememberLazyListState()

        Confirm()
        LaunchedEffect(lines.size, lines.lastOrNull()?.text?.length) {
            if (lines.isNotEmpty()) list.animateScrollToItem(lines.lastIndex)
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(c.scrim.copy(alpha = Bob.SCRIM_ALPHA))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        ) {
            BobPanel(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .systemBarsPadding()
                    .imePadding()
                    .padding(bottom = com.bobos.shell.shell.TaskbarStrip.covered.value)
                    .padding(Bob.Space.md)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    // Taps inside the sheet don't close it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(Modifier.padding(Bob.Space.lg)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                            Provider.entries.forEachIndexed { i, p ->
                                SegmentedButton(
                                    selected = provider == p,
                                    onClick = {
                                        if (provider == p) {
                                            editingKey = !editingKey
                                        } else {
                                            backend?.cancel()
                                            provider = p
                                            AssistantStore.setProvider(this@AssistantActivity, p)
                                            editingKey = false
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(i, Provider.entries.size),
                                ) { Text(p.label) }
                            }
                        }
                        IconButton(onClick = {
                            backend?.cancel()
                            lines.clear()
                            error = null
                        }) { Icon(Icons.Filled.AddComment, "New chat") }
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
                    }
                    Spacer(Modifier.height(Bob.Space.md))

                    if (!hasKey || editingKey) {
                        error?.let { e -> Text(e, color = c.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = Bob.Space.md)) }
                        KeySetup(provider) {
                            error = null
                            hasKey = AssistantStore.apiKey(this@AssistantActivity, provider) != null
                            editingKey = false
                        }
                        return@Column
                    }

                    LazyColumn(
                        state = list,
                        verticalArrangement = Arrangement.spacedBy(Bob.Space.md),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        if (lines.isEmpty()) {
                            item { EmptyState(provider) { input = it } }
                        }
                        itemsIndexed(lines) { _, line -> Bubble(line, busy && line === lines.lastOrNull()) }
                        error?.let { e -> item { Text(e, color = c.error, style = MaterialTheme.typography.bodyMedium) } }
                    }

                    Spacer(Modifier.height(Bob.Space.sm))
                    if (ScreenGrab.last != null) {
                        FilterChip(
                            selected = attachScreen,
                            onClick = { attachScreen = !attachScreen },
                            label = { Text(if (attachScreen) "Screen attached" else "Attach screen") },
                            leadingIcon = { Icon(Icons.Filled.Screenshot, null, Modifier.size(FilterChipDefaults.IconSize)) },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text("Ask ${provider.label} or tell it what to do") },
                            shape = Bob.Shape.xl,
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                send(input)
                                input = ""
                            }),
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { e ->
                                    // Enter sends, Shift+Enter adds a line (physical keyboard).
                                    if (e.key == Key.Enter && !e.isShiftPressed) {
                                        if (e.type == KeyEventType.KeyDown) {
                                            send(input)
                                            input = ""
                                        }
                                        true
                                    } else false
                                },
                        )
                        Spacer(Modifier.size(Bob.Space.sm))
                        if (busy) {
                            FilledIconButton(onClick = { backend?.cancel() }) { Icon(Icons.Filled.Stop, "Stop") }
                        } else {
                            FilledIconButton(onClick = {
                                send(input)
                                input = ""
                            }, enabled = input.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Confirm() {
        val (question, answer) = asking ?: return
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { answer(false) },
            title = { Text("Let the assistant do this?") },
            text = { Text(question) },
            confirmButton = { Button(onClick = { answer(true) }) { Text("Allow") } },
            dismissButton = { OutlinedButton(onClick = { answer(false) }) { Text("Don't allow") } },
        )
    }

    @Composable
    private fun EmptyState(provider: Provider, onPick: (String) -> Unit) {
        val c = MaterialTheme.colorScheme
        Column(Modifier.padding(vertical = Bob.Space.xl)) {
            Icon(Icons.Filled.AutoAwesome, null, tint = c.primary, modifier = Modifier.size(Bob.Size.iconLarge))
            Spacer(Modifier.height(Bob.Space.md))
            Text("How can ${provider.label} help?", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(Bob.Space.sm))
            Text(
                "It can see your screen when you attach it, and it can open apps, arrange windows and open Bob OS panels for you.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(Bob.Space.lg))
            listOf(
                "What's on my screen?",
                "Put Brave on the left and Notes on the right",
                "Summarize this page",
                "Close all my windows",
            ).forEach { s ->
                AssistChip(onClick = { onPick(s) }, label = { Text(s) }, modifier = Modifier.padding(bottom = Bob.Space.xs))
            }
        }
    }

    @Composable
    private fun Bubble(line: Line, streaming: Boolean) {
        val c = MaterialTheme.colorScheme
        when {
            line.tool -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Bolt, null, tint = c.tertiary, modifier = Modifier.size(Bob.Size.iconSmall))
                Spacer(Modifier.size(Bob.Space.xs))
                Text(line.text, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            }
            line.fromUser -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .clip(RoundedCornerShape(topStart = Bob.Radius.lg, topEnd = Bob.Radius.lg, bottomEnd = Bob.Radius.xs, bottomStart = Bob.Radius.lg))
                        .background(c.primaryContainer)
                        .padding(horizontal = Bob.Space.lg, vertical = Bob.Space.md),
                ) {
                    line.image?.let { bytes ->
                        val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                        bmp?.let {
                            Image(
                                it,
                                "Attached screen",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(160.dp, 100.dp).clip(Bob.Shape.md),
                            )
                            Spacer(Modifier.height(Bob.Space.sm))
                        }
                    }
                    Text(line.text, color = c.onPrimaryContainer, style = MaterialTheme.typography.bodyLarge)
                }
            }
            else -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Text(
                    if (line.text.isEmpty() && streaming) AnnotatedString("…") else markdown(line.text, c.surfaceContainerHighest),
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.onSurface,
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .clip(RoundedCornerShape(topStart = Bob.Radius.lg, topEnd = Bob.Radius.lg, bottomEnd = Bob.Radius.lg, bottomStart = Bob.Radius.xs))
                        .background(c.surfaceContainerHigh)
                        .padding(horizontal = Bob.Space.lg, vertical = Bob.Space.md),
                )
            }
        }
    }

    /** Bold and inline code from the reply's Markdown; everything else stays plain. */
    private fun markdown(s: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
        val re = Regex("""\*\*(.+?)\*\*|`([^`]+)`""")
        var at = 0
        re.findAll(s).forEach { m ->
            append(s.substring(at, m.range.first))
            if (m.groupValues[1].isNotEmpty()) {
                pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(m.groupValues[1]); pop()
            } else {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)); append(m.groupValues[2]); pop()
            }
            at = m.range.last + 1
        }
        append(s.substring(at))
    }

    @Composable
    private fun KeySetup(provider: Provider, onDone: () -> Unit) {
        val c = MaterialTheme.colorScheme
        val context = LocalContext.current
        var key by remember(provider) { mutableStateOf("") }
        val (where, url) = when (provider) {
            Provider.CLAUDE -> "the Claude Console (console.anthropic.com)" to "https://console.anthropic.com/settings/keys"
            Provider.GEMINI -> "Google AI Studio (aistudio.google.com)" to "https://aistudio.google.com/apikey"
        }
        Column {
            Text("Connect ${provider.label}", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(Bob.Space.sm))
            Text(
                "Paste your own API key from $where. It's encrypted on this tablet and only sent to ${provider.label}. " +
                    "Usage is billed to that account.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(Bob.Space.lg))
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Bob.Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Bob.Space.sm)) {
                Button(onClick = {
                    AssistantStore.setApiKey(context, provider, key)
                    onDone()
                }, enabled = key.isNotBlank()) { Text("Save") }
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Get a key") }
                if (AssistantStore.apiKey(context, provider) != null) {
                    OutlinedButton(onClick = {
                        AssistantStore.setApiKey(context, provider, null)
                        onDone()
                    }) { Text("Remove key") }
                }
            }
        }
    }
}
