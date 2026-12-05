package com.bobos.shell.assistant

import android.util.Log
import com.anthropic.core.JsonValue
import com.anthropic.core.jsonMapper
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.Tool

/**
 * Offline check that the Claude SDK still works after the release build is shrunk:
 * it builds a request and reads a canned answer, which is where reflection breaks first.
 * Nothing is sent anywhere. The result goes to logcat under "BobSelfTest".
 */
object AssistantSelfTest {
    private const val TAG = "BobSelfTest"

    private const val ANSWER = """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
        "content":[{"type":"text","text":"hi"},{"type":"tool_use","id":"toolu_1","name":"open_app","input":{"name":"Files"}}],
        "stop_reason":"tool_use","stop_sequence":null,
        "usage":{"input_tokens":3,"output_tokens":5}}"""

    fun run(): Boolean = try {
        val tool = Tool.builder()
            .name("open_app")
            .description("Open an app")
            .inputSchema(
                Tool.InputSchema.builder()
                    .properties(
                        Tool.InputSchema.Properties.builder()
                            .putAdditionalProperty("name", JsonValue.from(mapOf("type" to "string")))
                            .build(),
                    )
                    .required(listOf("name"))
                    .build(),
            )
            .build()
        val params = MessageCreateParams.builder()
            .model("claude-opus-5-5")
            .maxTokens(64L)
            .system("test")
            .addTool(tool)
            .addUserMessage("hello")
            .build()
        val body = jsonMapper().writeValueAsString(params._body())
        check(body.contains("\"open_app\"") && body.contains("\"max_tokens\"")) { "request body: $body" }

        val message = jsonMapper().readValue(ANSWER, Message::class.java)
        val use = message.content().firstNotNullOf { it.toolUse().orElse(null) }
        val args = use._input().convert(Map::class.java)
        check(use.name() == "open_app" && args?.get("name") == "Files") { "tool input: $args" }
        check(message.stopReason().map { it.toString() }.orElse("") == "tool_use") { "stop reason" }
        Log.i(TAG, "OK")
        true
    } catch (t: Throwable) {
        Log.e(TAG, "FAIL ${t.javaClass.simpleName}: ${t.message}", t)
        false
    }
}
