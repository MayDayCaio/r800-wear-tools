package dev.caio.claudewatch

import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Test

class RootShellSocketTest {

    // Fake telnetd: sends IAC DO, echoes the input line, then prints marked output.
    @Test
    fun runsCommandAgainstFakeTelnetServer() {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val t = Thread {
                server.accept().use { s ->
                    s.getOutputStream().write(byteArrayOf(-1, 253.toByte(), 1))
                    val line = s.getInputStream().bufferedReader().readLine()
                    val out = ":/ # $line\r\n__BEGIN__\r\nhi\r\n__END__3\r\n:/ # "
                    s.getOutputStream().write(out.toByteArray())
                    s.getOutputStream().flush()
                    Thread.sleep(300)
                }
            }
            t.start()
            val r = RootShell("127.0.0.1", server.localPort, overallTimeoutMs = 5_000).run("exit 3")
            assertEquals(3, r.exitCode)
            assertEquals("hi", r.stdout)
            t.join()
        }
    }
}
