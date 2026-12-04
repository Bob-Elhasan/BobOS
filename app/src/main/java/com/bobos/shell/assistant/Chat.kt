package com.bobos.shell.assistant

/** One message in the conversation, the same for both assistants. */
data class ChatMessage(val fromUser: Boolean, val text: String, val imageJpeg: ByteArray? = null)

/** Something that answers a conversation. Blocking: run on a background thread. */
interface AssistantBackend {
    /**
     * Sends [history] (ending with the user's new message), streams the reply
     * through [onText], reports tool use through [onTool], and returns the
     * full reply text.
     */
    fun reply(history: List<ChatMessage>, onText: (String) -> Unit, onTool: (String) -> Unit): String

    /** Stops the reply in progress, if any. */
    fun cancel()
}

/** A readable one-liner for a tool call, shown in the conversation. */
fun describeTool(name: String, args: Map<String, Any?>): String = when (name) {
    "open_app" -> "Opening ${args["app"]}" + ((args["position"] as? String)?.let { " · ${it.replace('_', ' ')}" } ?: "")
    "list_apps" -> "Looking at your apps"
    "list_open_windows" -> "Checking open windows"
    "move_window" -> "Moving ${args["app"]} · ${(args["position"] as? String)?.replace('_', ' ')}"
    "close_window" -> "Closing ${args["app"]}"
    "shell" -> "Bob OS · ${(args["action"] as? String)?.replace('_', ' ')}"
    "open_url" -> "Opening ${args["url"]}"
    else -> name
}
