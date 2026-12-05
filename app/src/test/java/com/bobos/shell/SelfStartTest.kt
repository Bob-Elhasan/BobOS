package com.bobos.shell

import com.bobos.shell.power.BobPower
import com.bobos.shell.power.SelfStart
import dadb.AdbAuthException
import dadb.AdbConnectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException

class SelfStartTest {
    @Test
    fun portClosedMeansTheComputerIsNeeded() {
        val e = AdbConnectException("Failed to connect to 127.0.0.1:5555", ConnectException("Connection refused"))
        assertEquals(SelfStart.Outcome.NEEDS_COMPUTER, SelfStart.classify(e))
    }

    @Test
    fun declinedOrUnansweredPromptMeansNotAllowed() {
        assertEquals(SelfStart.Outcome.NOT_ALLOWED, SelfStart.classify(AdbAuthException("Device rejected authentication (unauthorized)")))
        assertEquals(SelfStart.Outcome.NOT_ALLOWED, SelfStart.classify(AdbConnectException("Connection handshake failed", SocketTimeoutException("Read timed out"))))
        assertEquals(SelfStart.Outcome.NOT_ALLOWED, SelfStart.classify(AdbConnectException("Connection handshake failed", java.io.EOFException())))
    }

    @Test
    fun anythingElseIsNoAnswer() {
        assertEquals(SelfStart.Outcome.NO_ANSWER, SelfStart.classify(IllegalStateException("boom")))
    }

    /** The computer scripts carry a copy of the start command: it must match the app's. */
    @Test
    fun computerScriptsUseTheSameStartCommand() {
        val dir = listOf(File("../tools/bob-power"), File("tools/bob-power")).first { it.isDirectory }
        listOf("Start Bob Power (Windows).bat", "start-bob-power-mac.command").forEach { name ->
            val text = File(dir, name).readText()
            assertTrue("$name is out of date with BobPower.START_COMMAND", text.contains(BobPower.START_COMMAND))
            assertTrue(name, text.contains("tcpip 5555"))
        }
    }

    @Test
    fun noEmDashesInTheComputerFiles() {
        val dir = listOf(File("../tools/bob-power"), File("tools/bob-power")).first { it.isDirectory }
        dir.listFiles()!!.filter { it.isFile && it.length() < 100_000 }.forEach { f ->
            assertFalse(f.name, f.readText().contains('\u2014'))
        }
    }
}
