package com.bobos.shell.core

/** One task line of `am stack list`, as plain numbers (no Android types, so it can be unit tested). */
data class ParsedTask(
    val taskId: Int,
    val rootTaskId: Int,
    val packageName: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val visible: Boolean,
    val freeform: Boolean,
)

/**
 * Reads the window list the shell user gets from `am stack list` (Android 12).
 *
 * The result is null when the text is not a window list at all (the command
 * failed, was denied, or the firmware prints another format). Callers must
 * treat null as "unknown" and never as "no windows": acting on a failed read
 * as if every window had closed is how saved desktops used to get wiped.
 */
object WindowParser {
    private val rootRe = Regex("""RootTask id=(\d+)""")
    private val taskRe = Regex(
        """taskId=(\d+): ([\w.]+)/\S+ bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)](?: userId=\d+)?(?: visible=(true|false))?""",
    )

    fun parse(output: String?): List<ParsedTask>? {
        if (output.isNullOrBlank()) return null
        val result = ArrayList<ParsedTask>()
        var root = -1
        var freeform = false
        var sawRoot = false
        output.lineSequence().forEach { line ->
            rootRe.find(line)?.let {
                root = it.groupValues[1].toInt()
                freeform = false
                sawRoot = true
                return@forEach
            }
            if (line.contains("mWindowingMode=freeform")) freeform = true
            taskRe.find(line)?.let { m ->
                val g = m.groupValues
                result += ParsedTask(
                    taskId = g[1].toInt(),
                    rootTaskId = root,
                    packageName = g[2],
                    left = g[3].toInt(),
                    top = g[4].toInt(),
                    right = g[5].toInt(),
                    bottom = g[6].toInt(),
                    // Firmware that leaves the flag out: assume shown, the safe reading.
                    visible = g[7] != "false",
                    freeform = freeform,
                )
            }
        }
        // No "RootTask" header and no task: this was an error message, not a list.
        return if (sawRoot || result.isNotEmpty()) result else null
    }
}
