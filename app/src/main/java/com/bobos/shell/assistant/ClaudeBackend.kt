package com.bobos.shell.assistant

import android.content.Context
import android.util.Base64
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.http.StreamResponse
import com.anthropic.helpers.MessageAccumulator
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.RawMessageStreamEvent
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.Tool
import com.anthropic.models.messages.ToolResultBlockParam
import com.anthropic.models.messages.WebSearchTool20260209

/** Claude through the official Anthropic Java SDK, with the user's own API key. */
class ClaudeBackend(private val context: Context, apiKey: String, private val model: String) : AssistantBackend {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()

    @Volatile
    private var stream: StreamResponse<RawMessageStreamEvent>? = null

    @Volatile
    private var cancelled = false

    override fun cancel() {
        cancelled = true
        runCatching { stream?.close() }
    }

    private fun tools(): List<Tool> = AssistantTools.specs.map { spec ->
        val props = Tool.InputSchema.Properties.builder()
        spec.properties.forEach { (k, v) -> props.putAdditionalProperty(k, JsonValue.from(v)) }
        Tool.builder()
            .name(spec.name)
            .description(spec.description)
            .inputSchema(Tool.InputSchema.builder().properties(props.build()).required(spec.required).build())
            // Stream tool input as it is written; inputs are checked in AssistantTools.run.
            .putAdditionalProperty("eager_input_streaming", JsonValue.from(true))
            .build()
    }

    override fun reply(history: List<ChatMessage>, onText: (String) -> Unit, onTool: (String) -> Unit): String {
        cancelled = false
        val control = AssistantStore.allowControl(context)
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(64000L)
            .system(AssistantTools.systemPrompt(context, control))
            .addTool(WebSearchTool20260209.builder().maxUses(5L).build())
        if (control) tools().forEach { params.addTool(it) }
        if (!model.startsWith("claude-haiku")) {
            // If a safety check declines, let the API retry on a suitable model.
            params.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            params.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }
        history.forEach { m ->
            when {
                !m.fromUser -> params.addAssistantMessage(m.text.ifBlank { "…" })
                m.imageJpeg != null -> params.addUserMessageOfContentBlockParams(
                    listOf(
                        ContentBlockParam.ofImage(
                            ImageBlockParam.builder().source(
                                Base64ImageSource.builder()
                                    .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                                    .data(Base64.encodeToString(m.imageJpeg, Base64.NO_WRAP))
                                    .build(),
                            ).build(),
                        ),
                        ContentBlockParam.ofText(TextBlockParam.builder().text(m.text).build()),
                    ),
                )
                else -> params.addUserMessage(m.text)
            }
        }

        val full = StringBuilder()
        repeat(12) {
            if (cancelled) return full.toString()
            val acc = MessageAccumulator.create()
            client.messages().createStreaming(params.build()).also { stream = it }.use { s ->
                s.stream().forEach { event ->
                    acc.accumulate(event)
                    event.contentBlockDelta().flatMap { it.delta().text() }.ifPresent {
                        full.append(it.text())
                        onText(it.text())
                    }
                }
            }
            val message = acc.message()
            val stop = message.stopReason().map { it.toString() }.orElse("")
            if (stop == "refusal") {
                val note = "\n\nClaude declined to answer this."
                full.append(note)
                onText(note)
                return full.toString()
            }
            if (stop == "max_tokens") {
                val note = "\n\n(The answer was cut off at the length limit. Say \"continue\" for the rest.)"
                full.append(note)
                onText(note)
                return full.toString()
            }
            if (stop == "pause_turn") {
                // A server tool (web search) is still running: hand the turn back as it is.
                params.addMessage(message)
                return@repeat
            }
            if (stop != "tool_use") return full.toString()

            params.addMessage(message)
            val results = message.content().mapNotNull { block -> block.toolUse().orElse(null) }.map { use ->
                @Suppress("UNCHECKED_CAST")
                val args = runCatching { use._input().convert(Map::class.java) as Map<String, Any?> }.getOrNull()
                val out = if (args == null) {
                    "error: the tool input could not be read; call the tool again"
                } else {
                    onTool(describeTool(use.name(), args))
                    AssistantTools.run(context, use.name(), args)
                }
                ContentBlockParam.ofToolResult(
                    ToolResultBlockParam.builder().toolUseId(use.id()).content(out).isError(out.startsWith("error")).build(),
                )
            }
            params.addUserMessageOfContentBlockParams(results)
            if (full.isNotEmpty() && !full.endsWith("\n")) {
                full.append("\n\n")
                onText("\n\n")
            }
        }
        return full.toString()
    }
}
