package ca.stefanm.mpd

import okio.BufferedSink
import okio.BufferedSource
import okio.IOException

/**
 * A single MPD command and its arguments.
 */
data class MpdCommand(
    val name: String,
    val args: List<String> = emptyList(),
) {
    constructor(name: String, vararg args: String) : this(name, args.toList())

    /** Formats the command line (without trailing `\n`) using MPD's quoting rules. */
    fun formatLine(): String {
        require(name.isNotBlank()) { "MPD command name must not be blank" }
        require(name.none { it == ' ' || it == '\t' || it == '\r' || it == '\n' }) {
            "MPD command name must not contain whitespace or newlines: '$name'"
        }
        if (args.isEmpty()) return name
        return buildString {
            append(name)
            for (arg in args) {
                append(' ')
                append(MpdProtocol.formatArgument(arg))
            }
        }
    }
}

/**
 * Raw key-value lines (and optional binary payload) from one MPD response.
 */
data class MpdResponse(
    val fields: List<Pair<String, String>> = emptyList(),
    val binary: ByteArray? = null,
) {
    /** Returns the first value whose key matches [key] (case-insensitive). */
    fun firstValue(key: String): String? =
        fields.firstOrNull { it.first.equals(key, ignoreCase = true) }?.second

    /** Returns all values whose key matches [key] (case-insensitive). */
    fun allValues(key: String): List<String> =
        fields.filter { it.first.equals(key, ignoreCase = true) }.map { it.second }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MpdResponse) return false
        if (fields != other.fields) return false
        return when {
            binary == null && other.binary == null -> true
            binary != null && other.binary != null -> binary.contentEquals(other.binary)
            else -> false
        }
    }

    override fun hashCode(): Int {
        var result = fields.hashCode()
        result = 31 * result + (binary?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * Pure wire-level formatting and Okio framing for the MPD protocol.
 *
 * Deliberately avoids regexes: MPD's protocol is simple prefix/delimiter lines.
 */
object MpdProtocol {

    const val GREETING_PREFIX = "OK MPD "
    const val OK_LINE = "OK"
    const val LIST_OK_LINE = "list_OK"
    const val ACK_PREFIX = "ACK "
    const val BINARY_PREFIX = "binary: "

    const val COMMAND_LIST_BEGIN = "command_list_begin"
    const val COMMAND_LIST_OK_BEGIN = "command_list_ok_begin"
    const val COMMAND_LIST_END = "command_list_end"

    /** Default cap per binary chunk response (5 MiB). */
    const val DEFAULT_MAX_BINARY_BYTES = 5 * 1024 * 1024

    /**
     * Default maximum serialized byte size for a single command list batch (1 MiB).
     * MPD's default `max_command_list_size` is 2048 KiB; 1 MiB leaves generous headroom.
     */
    const val DEFAULT_MAX_COMMAND_LIST_BYTES = 1024 * 1024

    /**
     * Formats one MPD command argument:
     * - Rejects `\r` and `\n` to prevent command injection.
     * - Quotes arguments that are empty or contain whitespace, `'`, `"`, or `\`.
     * - Escapes `\` as `\\` and `"` as `\"` inside double quotes.
     */
    fun formatArgument(arg: String): String {
        for (ch in arg) {
            if (ch == '\n' || ch == '\r') {
                throw IllegalArgumentException("MPD argument must not contain newlines")
            }
        }
        val needsQuotes = arg.isEmpty() || arg.any {
            it == ' ' || it == '\t' || it == '"' || it == '\'' || it == '\\'
        }
        if (!needsQuotes) return arg
        return buildString(arg.length + 2) {
            append('"')
            for (ch in arg) {
                if (ch == '\\' || ch == '"') append('\\')
                append(ch)
            }
            append('"')
        }
    }

    /** Parses the initial `OK MPD <version>` greeting line and returns `<version>`. */
    fun parseGreeting(line: String?): String {
        if (line == null) {
            throw MpdConnectionException("Connection closed before MPD greeting")
        }
        if (!line.startsWith(GREETING_PREFIX)) {
            throw MpdProtocolException("Invalid MPD greeting: '$line'")
        }
        val version = line.removePrefix(GREETING_PREFIX).trim()
        if (version.isEmpty()) {
            throw MpdProtocolException("Missing version in MPD greeting: '$line'")
        }
        return version
    }

    /**
     * Parses `ACK [<code>@<pos>] {<cmd>} <msg>` without regexes.
     */
    fun parseAck(line: String): MpdCommandException {
        if (!line.startsWith("ACK [")) {
            return MpdCommandException(
                code = -1,
                errorCode = MpdErrorCode.OTHER,
                commandIndex = 0,
                command = "",
                errorMessage = line.removePrefix(ACK_PREFIX).trim(),
            )
        }
        val afterBracket = 5 // length of "ACK ["
        val atIdx = line.indexOf('@', startIndex = afterBracket)
        val closeBracketIdx = if (atIdx >= 0) line.indexOf(']', startIndex = atIdx + 1) else -1
        val openBraceIdx = if (closeBracketIdx >= 0) line.indexOf('{', startIndex = closeBracketIdx + 1) else -1
        val closeBraceIdx = if (openBraceIdx >= 0) line.indexOf('}', startIndex = openBraceIdx + 1) else -1

        if (atIdx < 0 || closeBracketIdx < 0 || openBraceIdx < 0 || closeBraceIdx < 0) {
            return MpdCommandException(
                code = -1,
                errorCode = MpdErrorCode.OTHER,
                commandIndex = 0,
                command = "",
                errorMessage = line.removePrefix(ACK_PREFIX).trim(),
            )
        }

        val code = line.substring(afterBracket, atIdx).toIntOrNull() ?: -1
        val cmdIndex = line.substring(atIdx + 1, closeBracketIdx).toIntOrNull() ?: 0
        val cmdName = line.substring(openBraceIdx + 1, closeBraceIdx)
        val msg = line.substring(closeBraceIdx + 1).trim()
        return MpdCommandException(
            code = code,
            errorCode = MpdErrorCode.fromCode(code),
            commandIndex = cmdIndex,
            command = cmdName,
            errorMessage = msg,
        )
    }

    /** Parses a single `key: value` (or `key:`) response line. */
    fun parseKeyValue(line: String): Pair<String, String> {
        val colonSpace = line.indexOf(": ")
        if (colonSpace >= 0) {
            return line.substring(0, colonSpace) to line.substring(colonSpace + 2)
        }
        val colon = line.indexOf(':')
        if (colon >= 0) {
            return line.substring(0, colon) to line.substring(colon + 1).trimStart()
        }
        throw MpdProtocolException("Expected 'key: value' line from MPD, got: '$line'")
    }

    fun writeCommand(sink: BufferedSink, command: MpdCommand) {
        try {
            sink.writeUtf8(command.formatLine())
            sink.writeUtf8("\n")
            sink.flush()
        } catch (e: IOException) {
            throw MpdConnectionException("Failed to write MPD command '${command.name}'", e)
        }
    }

    fun writeCommandList(
        sink: BufferedSink,
        commands: List<MpdCommand>,
        okPerCommand: Boolean,
    ) {
        require(commands.isNotEmpty()) { "Command list must not be empty" }
        try {
            sink.writeUtf8(if (okPerCommand) COMMAND_LIST_OK_BEGIN else COMMAND_LIST_BEGIN)
            sink.writeUtf8("\n")
            for (cmd in commands) {
                sink.writeUtf8(cmd.formatLine())
                sink.writeUtf8("\n")
            }
            sink.writeUtf8(COMMAND_LIST_END)
            sink.writeUtf8("\n")
            sink.flush()
        } catch (e: IOException) {
            throw MpdConnectionException("Failed to write MPD command list (${commands.size} commands)", e)
        }
    }

    /**
     * Reads one MPD response up to `OK`, handling optional `binary: <n>` payloads cleanly
     * via Okio's unified byte buffer.
     */
    fun readSingleResponse(
        source: BufferedSource,
        maxBinaryBytes: Int = DEFAULT_MAX_BINARY_BYTES,
    ): MpdResponse {
        val fields = mutableListOf<Pair<String, String>>()
        var binary: ByteArray? = null
        while (true) {
            val line = readLineOrThrow(source)
            when {
                line == OK_LINE -> return MpdResponse(fields, binary)
                line.startsWith(ACK_PREFIX) -> throw parseAck(line)
                line.startsWith(BINARY_PREFIX) -> {
                    val lengthStr = line.removePrefix(BINARY_PREFIX).trim()
                    val length = lengthStr.toIntOrNull()
                        ?: throw MpdProtocolException("Invalid binary length: '$line'")
                    if (length < 0 || length > maxBinaryBytes) {
                        throw MpdProtocolException("Binary payload size $length exceeds limit $maxBinaryBytes")
                    }
                    binary = try {
                        val bytes = source.readByteArray(length.toLong())
                        // MPD writes a trailing '\n' immediately after the raw binary bytes.
                        val trailing = source.readUtf8Line()
                            ?: throw MpdConnectionException("Unexpected EOF after binary payload")
                        if (trailing.isNotEmpty()) {
                            throw MpdProtocolException("Expected empty line after binary payload, got: '$trailing'")
                        }
                        bytes
                    } catch (e: IOException) {
                        throw MpdConnectionException("Failed while reading $length binary bytes from MPD", e)
                    }
                }
                else -> fields.add(parseKeyValue(line))
            }
        }
    }

    /**
     * Reads a `command_list_ok_begin` response, splitting into one [MpdResponse] per `list_OK`.
     */
    fun readCommandListOkResponses(
        source: BufferedSource,
        expectedCount: Int? = null,
    ): List<MpdResponse> {
        val responses = mutableListOf<MpdResponse>()
        var currentFields = mutableListOf<Pair<String, String>>()
        while (true) {
            val line = readLineOrThrow(source)
            when {
                line == LIST_OK_LINE -> {
                    responses.add(MpdResponse(currentFields))
                    currentFields = mutableListOf()
                }
                line == OK_LINE -> {
                    if (currentFields.isNotEmpty()) {
                        throw MpdProtocolException("Unexpected trailing fields before OK in command_list_ok")
                    }
                    if (expectedCount != null && responses.size != expectedCount) {
                        throw MpdProtocolException(
                            "Expected $expectedCount list_OK responses, received ${responses.size}"
                        )
                    }
                    return responses
                }
                line.startsWith(ACK_PREFIX) -> throw parseAck(line)
                else -> currentFields.add(parseKeyValue(line))
            }
        }
    }

    /**
     * Splits [commands] into chunks whose serialized wire size stays within [maxBytes]
     * (including `command_list_ok_begin\n` and `command_list_end\n` framing).
     *
     * A single command larger than [maxBytes] is placed in its own single-element chunk.
     */
    fun chunkCommandsByByteSize(
        commands: List<MpdCommand>,
        maxBytes: Int = DEFAULT_MAX_COMMAND_LIST_BYTES,
    ): List<List<MpdCommand>> {
        if (commands.isEmpty()) return emptyList()
        val framingBytes = COMMAND_LIST_OK_BEGIN.length + 1 + COMMAND_LIST_END.length + 1
        val chunks = mutableListOf<List<MpdCommand>>()
        var current = mutableListOf<MpdCommand>()
        var currentBytes = framingBytes

        for (cmd in commands) {
            val cmdBytes = cmd.formatLine().encodeToByteArray().size + 1
            if (current.isNotEmpty() && currentBytes + cmdBytes > maxBytes) {
                chunks.add(current)
                current = mutableListOf()
                currentBytes = framingBytes
            }
            current.add(cmd)
            currentBytes += cmdBytes
        }
        if (current.isNotEmpty()) {
            chunks.add(current)
        }
        return chunks
    }

    private fun readLineOrThrow(source: BufferedSource): String {
        val line = try {
            source.readUtf8Line()
        } catch (e: IOException) {
            throw MpdConnectionException("Connection error reading from MPD", e)
        }
        return line ?: throw MpdConnectionException("Unexpected EOF from MPD")
    }
}
