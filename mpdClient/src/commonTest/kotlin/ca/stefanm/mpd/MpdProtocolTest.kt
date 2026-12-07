package ca.stefanm.mpd

import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class MpdProtocolTest {

    @Test
    fun `formatArgument leaves plain tokens unquoted and quotes special characters`() {
        assertEquals("status", MpdProtocol.formatArgument("status"))
        assertEquals("USB/Stick/01.flac", MpdProtocol.formatArgument("USB/Stick/01.flac"))
        assertEquals("\"\"", MpdProtocol.formatArgument(""))
        assertEquals("\"Daft Punk\"", MpdProtocol.formatArgument("Daft Punk"))
        assertEquals("\"Rock 'n' Roll\"", MpdProtocol.formatArgument("Rock 'n' Roll"))
        assertEquals("\"Say \\\"Hi\\\" \\\\ Bye\"", MpdProtocol.formatArgument("Say \"Hi\" \\ Bye"))
    }

    @Test
    fun `formatArgument rejects newlines to prevent command injection`() {
        assertFailsWith<IllegalArgumentException> { MpdProtocol.formatArgument("foo\nplay") }
        assertFailsWith<IllegalArgumentException> { MpdProtocol.formatArgument("foo\rplay") }
    }

    @Test
    fun `MpdCommand formats command and arguments`() {
        assertEquals("status", MpdCommand("status").formatLine())
        assertEquals("add \"My Music/01 Track.flac\"", MpdCommand("add", "My Music/01 Track.flac").formatLine())
        assertEquals("find artist \"Daft Punk\" album Discovery", MpdCommand("find", "artist", "Daft Punk", "album", "Discovery").formatLine())
    }

    @Test
    fun `parseGreeting parses valid version and rejects invalid lines`() {
        assertEquals("0.23.15", MpdProtocol.parseGreeting("OK MPD 0.23.15"))
        assertFailsWith<MpdConnectionException> { MpdProtocol.parseGreeting(null) }
        assertFailsWith<MpdProtocolException> { MpdProtocol.parseGreeting("HELLO") }
        assertFailsWith<MpdProtocolException> { MpdProtocol.parseGreeting("OK MPD ") }
    }

    @Test
    fun `parseAck parses code, command index, command name, and message`() {
        val ack = MpdProtocol.parseAck("ACK [50@3] {add} No such directory")
        assertEquals(50, ack.code)
        assertEquals(MpdErrorCode.NO_EXIST, ack.errorCode)
        assertEquals(3, ack.commandIndex)
        assertEquals("add", ack.command)
        assertEquals("No such directory", ack.errorMessage)
    }

    @Test
    fun `parseKeyValue preserves colons inside values and handles empty values`() {
        assertEquals("Last-Modified" to "2026-12-07T10:15:30Z", MpdProtocol.parseKeyValue("Last-Modified: 2026-12-07T10:15:30Z"))
        assertEquals("file" to "http://stream.example.com:8000/live", MpdProtocol.parseKeyValue("file: http://stream.example.com:8000/live"))
        assertEquals("Artist" to "", MpdProtocol.parseKeyValue("Artist:"))
        assertFailsWith<MpdProtocolException> { MpdProtocol.parseKeyValue("not a key value line") }
    }

    @Test
    fun `readSingleResponse handles UTF-8 text and exact binary chunks containing newlines`() {
        val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0xFF.toByte())
        val buf = Buffer()
            .writeUtf8("size: ${payload.size}\n")
            .writeUtf8("type: image/png\n")
            .writeUtf8("Title: Café Müller\n")
            .writeUtf8("binary: ${payload.size}\n")
            .write(payload)
            .writeUtf8("\nOK\n")

        val response = MpdProtocol.readSingleResponse(buf)
        assertEquals("image/png", response.firstValue("type"))
        assertEquals("Café Müller", response.firstValue("title"))
        assertContentEquals(payload, response.binary)
    }

    @Test
    fun `readSingleResponse rejects binary payload larger than maxBinaryBytes`() {
        val buf = Buffer().writeUtf8("size: 9999\nbinary: 100\n")
        assertFailsWith<MpdProtocolException> {
            MpdProtocol.readSingleResponse(buf, maxBinaryBytes = 50)
        }
    }

    @Test
    fun `readCommandListOkResponses splits on list_OK delimiters`() {
        val buf = Buffer().writeUtf8(
            "Id: 10\n" +
                "list_OK\n" +
                "list_OK\n" +
                "state: play\n" +
                "volume: 75\n" +
                "list_OK\n" +
                "OK\n"
        )
        val responses = MpdProtocol.readCommandListOkResponses(buf, expectedCount = 3)
        assertEquals(3, responses.size)
        assertEquals("10", responses[0].firstValue("Id"))
        assertEquals(emptyList(), responses[1].fields)
        assertEquals("play", responses[2].firstValue("state"))
        assertEquals("75", responses[2].firstValue("volume"))
        assertNull(responses[2].binary)
    }

    @Test
    fun `readCommandListOkResponses throws MpdCommandException on mid-list ACK`() {
        val buf = Buffer().writeUtf8(
            "Id: 1\n" +
                "list_OK\n" +
                "ACK [50@1] {addid} No such file\n"
        )
        val ex = assertFailsWith<MpdCommandException> {
            MpdProtocol.readCommandListOkResponses(buf, expectedCount = 2)
        }
        assertEquals(MpdErrorCode.NO_EXIST, ex.errorCode)
        assertEquals(1, ex.commandIndex)
        assertEquals("addid", ex.command)
    }

    @Test
    fun `chunkCommandsByByteSize splits large batches within maxBytes and keeps oversized singletons`() {
        val commands = (1..10).map { MpdCommand("add", "USB/Album/Track_$it.flac") }
        // Framing is ~39 bytes; each add line is ~30 bytes. maxBytes = 110 fits 2 commands per chunk.
        val chunks = MpdProtocol.chunkCommandsByByteSize(commands, maxBytes = 110)
        assertEquals(5, chunks.size)
        assertEquals(commands, chunks.flatten())

        val huge = listOf(MpdCommand("add", "a".repeat(200)))
        val hugeChunks = MpdProtocol.chunkCommandsByByteSize(huge, maxBytes = 80)
        assertEquals(1, hugeChunks.size)
        assertEquals(huge, hugeChunks.single())
    }
}
