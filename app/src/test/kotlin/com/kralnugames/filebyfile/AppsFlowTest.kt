package com.kralnugames.filebyfile

import android.app.Application
import android.content.Context
import android.os.Looper
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.Apps
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

/** A made-up set of installed apps. */
class PretendApps(ctx: Context, val on: MutableList<AppItem>, var measure: Boolean = true) : Apps(ctx) {
    override fun canMeasure() = measure
    override fun list() = on.map { if (measure) it else it.copy(exact = false, lastOpened = null) }
    override fun measure(yours: List<AppItem>) = if (measure) Measured(yours.sumOf { it.size }, 31 * GB, 24 * GB) else null
    override fun isInstalled(pkg: String) = on.any { it.pkg == pkg }
}

/** Only what was ticked is asked about, one at a time, and only what has really gone is called gone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppsFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var m: Model; private lateinit var phone: PretendApps; private val asked = ArrayList<String>()
    private fun a(p: String, system: Boolean = false) = AppItem(p, p, system, "from the Play Store", 1, 1000, true)
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never happened: $what; message=${m.message}" }; Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(5) } }
    @Before fun start() { com.kralnugames.filebyfile.data.Scanner.everything = { false }; m = Model(app); phone = PretendApps(app, mutableListOf(a("one"), a("two"), a("three"), a("dialler", true), a(app.packageName))); m.installed = phone; m.refreshApps(); until("listed") { m.apps != null } }
    private fun android(answer: (String) -> Boolean) { m.askApp = { val p = it.data!!.schemeSpecificPart; asked += p; m.answered(answer(p)) } }
    private fun go(vararg p: String, ok: Boolean = true) { m.uninstall(phone.on.filter { it.pkg in p }, ok); until("finished") { m.busy == null && (m.appReport != null || m.message != null) } }
    private fun List<AppItem>.names() = map { it.pkg }

    @Test fun `system apps and this app aren't listed`() = assertEquals(listOf("one", "two", "three"), m.apps!!.names())
    @Test fun `ticked apps go and the rest stay`() { android { p -> phone.on.removeAll { it.pkg == p } }; go("one", "three"); assertEquals(listOf("one", "three"), asked); assertEquals(listOf("one", "three"), m.appReport!!.gone.names()); until("list") { m.apps!!.names() == listOf("two") } }
    @Test fun `saying no stops there`() { android { false }; go("one", "two"); val r = m.appReport!!; assertEquals(listOf("one"), asked); assertTrue(r.gone.isEmpty() && r.saidNo); assertEquals(listOf("one"), r.failed.names()); assertEquals(listOf("two"), r.untouched.names()) }
    @Test fun `a yes that removed nothing isn't called gone`() { android { true }; go("one"); assertTrue(m.appReport!!.gone.isEmpty()); assertEquals(listOf("one"), m.appReport!!.failed.names()); assertFalse(m.appReport!!.saidNo) }
    @Test fun `system apps and this app can't be asked for`() { android { true }; go("dialler", app.packageName); assertTrue(asked.isEmpty()); assertNull(m.appReport) }
    @Test fun `nothing is asked without the tick`() { android { true }; go("one", ok = false); assertTrue(asked.isEmpty()) }
    /** Android's question comes and goes, and no answer ever arrives. */
    private fun lost(then: (String) -> Unit) { m.askApp = { val p = it.data!!.schemeSpecificPart; asked += p; m.inFront(false); then(p); m.inFront(true) } }
    @Test fun `a lost answer doesn't leave it waiting, and what went is still counted`() { lost { p -> phone.on.removeAll { it.pkg == p } }; go("one", "two"); assertEquals(listOf("one", "two"), m.appReport!!.gone.names()) }
    @Test fun `a lost answer isn't taken as gone or as a no`() { lost {}; go("one", "two"); val r = m.appReport!!; assertEquals(listOf("one"), asked); assertTrue(r.gone.isEmpty() && !r.saidNo); assertEquals(listOf("two"), r.untouched.names()) }
    @Test fun `it keeps waiting while Android's question is up`() { m.askApp = { asked += "one"; m.inFront(false) }; m.uninstall(phone.on.filter { it.pkg == "one" }, true); until("asked") { asked.isNotEmpty() }; repeat(200) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }; assertNotNull(m.busy); m.answered(false); until("finished") { m.busy == null }; assertTrue(m.appReport!!.saidNo) }
}
