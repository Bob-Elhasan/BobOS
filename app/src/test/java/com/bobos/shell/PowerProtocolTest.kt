package com.bobos.shell

import com.bobos.shell.power.PowerProtocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerProtocolTest {
    @Test
    fun allowsOnlyTheCommandsBobOsUses() {
        listOf(
            "am stack list",
            "am task resize 12 0 0 1400 1840",
            "am stack remove 12",
            "cmd statusbar send-disable-flag none",
            "settings put global enable_freeform_support 1",
            "dumpsys activity recents",
            "id",
        ).forEach { assertTrue(it, PowerProtocol.isAllowed(it)) }
    }

    @Test
    fun refusesEverythingElse() {
        listOf(
            "rm -rf /sdcard",
            "am stack list; rm -rf /sdcard",
            "am task resize 12 0 0 1400 1840 && id",
            "am stack remove 12\nid",
            "settings put global adb_enabled 0",
            "settings put secure enable_freeform_support 1",
            "pm uninstall com.android.settings",
            "am stack list | sh",
            "id `reboot`",
            "",
        ).forEach { assertFalse(it, PowerProtocol.isAllowed(it)) }
    }

    @Test
    fun proofsDependOnKeyNoncesAndDirection() {
        val key = PowerProtocol.newKey()
        val a = PowerProtocol.nonce()
        val h = PowerProtocol.nonce()
        assertTrue(PowerProtocol.same(PowerProtocol.helperProof(key, a), PowerProtocol.helperProof(key, a)))
        assertNotEquals(PowerProtocol.helperProof(key, a), PowerProtocol.helperProof(PowerProtocol.newKey(), a))
        assertNotEquals(PowerProtocol.helperProof(key, a), PowerProtocol.helperProof(key, h))
        // A helper proof can not be replayed as an app proof.
        assertNotEquals(PowerProtocol.helperProof(key, a), PowerProtocol.appProof(key, a, a))
        assertFalse(PowerProtocol.same("abc", "abd"))
    }
}
