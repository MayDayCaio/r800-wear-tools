package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

class RootShellParsingTest {

    @Test
    fun filterPassesPlainText() {
        val f = TelnetFilter()
        val r = f.feed("hello\r\n".toByteArray())
        assertEquals("hello\r\n", String(r.data))
        assertEquals(0, r.replies.size)
    }

    @Test
    fun filterAnswersDoWithWontAndWillWithDont() {
        val f = TelnetFilter()
        val input = bytes(255, 253, 1, 255, 251, 3, 97)
        val r = f.feed(input)
        assertEquals("a", String(r.data))
        assertEquals(listOf(255, 252, 1, 255, 254, 3), r.replies.map { it.toInt() and 0xFF })
    }

    @Test
    fun filterSkipsSubnegotiation() {
        val f = TelnetFilter()
        val input = bytes(255, 250, 24, 1, 120, 255, 240, 111, 107)
        val r = f.feed(input)
        assertEquals("ok", String(r.data))
        assertEquals(0, r.replies.size)
    }

    @Test
    fun filterHandlesSequenceSplitAcrossChunks() {
        val f = TelnetFilter()
        val a = f.feed(bytes(97, 255))
        val b = f.feed(bytes(253, 1, 98))
        assertEquals("a", String(a.data))
        assertEquals("b", String(b.data))
        assertEquals(3, b.replies.size)
        assertEquals(252, b.replies[1].toInt() and 0xFF)
    }

    @Test
    fun filterUnescapesDoubledIac() {
        val f = TelnetFilter()
        val r = f.feed(bytes(255, 255))
        assertEquals(1, r.data.size)
        assertEquals(255, r.data[0].toInt() and 0xFF)
    }

    @Test
    fun parseIgnoresEchoedCommand() {
        val echoed = ":/ # echo __B\"\"EGIN__; ls; echo __E\"\"ND__\$?\r\n"
        assertNull(parseMarkedOutput(echoed))
    }

    @Test
    fun parseExtractsOutputAndExitCode() {
        val text = ":/ # echo __B\"\"EGIN__; ls; echo __E\"\"ND__\$?\r\n__BEGIN__\r\nfoo\r\nbar\r\n__END__0\r\n:/ # "
        val r = parseMarkedOutput(text)!!
        assertEquals(0, r.exitCode)
        assertEquals("foo\nbar", r.stdout)
    }

    @Test
    fun parseNonZeroExitAndEmptyOutput() {
        val r = parseMarkedOutput("__BEGIN__\r\n__END__1\r\n")!!
        assertEquals(1, r.exitCode)
        assertEquals("", r.stdout)
    }

    @Test
    fun parseOutputWithoutTrailingNewline() {
        val r = parseMarkedOutput("__BEGIN__\r\nabc__END__0\r\n")!!
        assertEquals("abc", r.stdout)
        assertEquals(0, r.exitCode)
    }

    @Test
    fun parseReturnsNullUntilEndArrives() {
        assertNull(parseMarkedOutput("__BEGIN__\r\npartial"))
        assertNull(parseMarkedOutput("__BEGIN__\r\nx\r\n__END__"))
    }

    @Test
    fun buildCommandHidesMarkersFromEcho() {
        val c = buildMarkedCommand("ls /")
        assertEquals("echo __B\"\"EGIN__; ls /; echo __E\"\"ND__\$?\n", c)
    }
}
