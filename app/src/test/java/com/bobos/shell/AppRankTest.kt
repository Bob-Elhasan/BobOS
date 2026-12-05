package com.bobos.shell

import com.bobos.shell.core.AppEntry
import com.bobos.shell.home.AppCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRankTest {
    private fun app(label: String) = AppEntry(label, "pkg.${label.lowercase().replace(' ', '.')}", "Main")

    private val all = listOf(app("Calculator"), app("Calendar"), app("Chrome"), app("Local Files"), app("Notes"))

    @Test
    fun prefixBeatsContains() {
        val r = AppCatalog.rank(all, "cal").map { it.label }
        assertEquals(listOf("Calculator", "Calendar"), r.take(2).sorted())
        assertTrue(r.indexOf("Local Files") > 1)
    }

    @Test
    fun caseAndSpacesDoNotMatter() {
        assertEquals("Chrome", AppCatalog.rank(all, "  CHR ").first().label)
    }

    @Test
    fun noMatchIsEmpty() {
        assertTrue(AppCatalog.rank(all, "zzz").isEmpty())
    }
}
