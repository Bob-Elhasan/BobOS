package com.bobos.shell

import com.bobos.shell.core.WindowParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowParserTest {
    private val sample = """
        RootTask id=12 bounds=[100,200][1500,1100] displayId=0 userId=0
         configuration={1.0 ?mcc?mnc [en_US] ldltr sw1026dp w1561dp h978dp}
          taskId=12: com.android.settings/com.android.settings.Settings bounds=[100,200][1500,1100] userId=0 visible=true topActivity=ComponentInfo{com.android.settings/com.android.settings.Settings}
        RootTask id=1 bounds=[0,0][2800,1840] displayId=0 userId=0
          taskId=3: com.bobos.shell/com.bobos.shell.home.HomeActivity bounds=[0,0][2800,1840] userId=0 visible=false topActivity=ComponentInfo{com.bobos.shell/com.bobos.shell.home.HomeActivity}
    """.trimIndent()

    @Test
    fun readsTasksAndBounds() {
        val tasks = WindowParser.parse(sample)
        assertNotNull(tasks)
        assertEquals(2, tasks!!.size)
        val settings = tasks.first { it.packageName == "com.android.settings" }
        assertEquals(12, settings.taskId)
        assertTrue(settings.visible)
        assertEquals(100, settings.left)
        assertEquals(1100, settings.bottom)
    }

    @Test
    fun garbageIsUnknownNotEmpty() {
        assertNull(WindowParser.parse(null))
        assertNull(WindowParser.parse(""))
        assertNull(WindowParser.parse("Error: java.lang.SecurityException: Permission Denial"))
    }

    @Test
    fun aHeaderWithNoTasksIsAnEmptyDesktop() {
        val tasks = WindowParser.parse("RootTask id=1 bounds=[0,0][2800,1840] displayId=0 userId=0\n")
        assertNotNull(tasks)
        assertTrue(tasks!!.isEmpty())
    }

    @Test
    fun missingFlagsStillParse() {
        val tasks = WindowParser.parse(
            "RootTask id=7 bounds=[0,0][10,10]\n  taskId=7: com.a.b/com.a.b.Main bounds=[1,2][3,4]\n",
        )
        assertEquals(1, tasks!!.size)
        assertTrue(tasks[0].visible)
    }
}
