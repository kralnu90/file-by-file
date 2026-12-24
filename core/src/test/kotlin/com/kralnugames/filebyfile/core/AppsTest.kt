package com.kralnugames.filebyfile.core

import org.junit.Assert.*
import org.junit.Test

class AppsTest {
    private fun app(p: String, system: Boolean = false, size: Long = 1, installed: Long = 100, opened: Long? = null, label: String = p) = AppItem(p, label, system, "", installed, size, true, opened)
    private val me = "me"
    @Test fun systemAppsAndThisAppAreNeverOffered() = assertEquals(listOf("game"), AppGate.offered(listOf(app("phone", true), app("me"), app("game")), me).map { it.pkg })
    @Test fun nothingGoesWithoutTheWarningAccepted() = assertNull(AppGate.approve(listOf(app("game")), listOf(app("game")), me, false))
    @Test fun theGateLooksAgainAtWhatIsInstalledNow() {
        val ticked = listOf(app("gone"), app("became-system"), app("me"), app("game"), app("game"))
        assertEquals(listOf("game"), AppGate.approve(ticked, listOf(app("became-system", true), app("me"), app("game"), app("not-ticked")), me, true)!!.apps.map { it.pkg })
        assertNull(AppGate.approve(listOf(app("phone")), listOf(app("phone", true)), me, true))
    }
    @Test fun sorting() {
        val l = listOf(app("b", size = 5, installed = 900), app("a", size = 9, opened = 500), app("c", size = 5, installed = 1, opened = 700))
        assertEquals("abc", AppGate.sorted(l, AppSort.BIGGEST).joinToString("") { it.pkg }); assertEquals("abc", AppGate.sorted(l, AppSort.NAME).joinToString("") { it.pkg })
        assertEquals("never opened counts from its install day", "acb", AppGate.sorted(l, AppSort.UNUSED).joinToString("") { it.pkg })
    }
}
