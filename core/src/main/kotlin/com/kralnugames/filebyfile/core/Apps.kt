package com.kralnugames.filebyfile.core

/** An installed app. [size] is app plus its data when Android will say, otherwise just the installed package, which [exact] admits. */
data class AppItem(
    val pkg: String, val label: String, val system: Boolean, val from: String, val installed: Long,
    val size: Long, val exact: Boolean, val lastOpened: Long? = null,
)

enum class AppSort(val label: String) { BIGGEST("Biggest"), UNUSED("Longest unused"), NAME("A to Z") }

/** One go at uninstalling. Only [AppGate.approve] can make one, and the uninstaller accepts nothing else. */
class UninstallPlan internal constructor(val apps: List<AppItem>)

/** Uninstalling can't be undone, so everything has to get past here first. */
object AppGate {
    /** What may be offered at all: never part of the system, never this app itself. */
    fun offered(all: List<AppItem>, self: String) = all.filter { !it.system && it.pkg != self }
    fun sorted(l: List<AppItem>, by: AppSort) = when (by) {
        AppSort.BIGGEST -> l.sortedWith(compareByDescending<AppItem> { it.size }.thenBy { it.label.lowercase() })
        // Never opened counts from the day it was installed, so a brand new app isn't called neglected.
        AppSort.UNUSED -> l.sortedWith(compareBy<AppItem> { it.lastOpened ?: it.installed }.thenBy { it.label.lowercase() })
        AppSort.NAME -> l.sortedBy { it.label.lowercase() }
    }
    /** [fresh] is what's installed right now. Null if there's nothing left that may go, or the warning wasn't accepted. */
    fun approve(ticked: List<AppItem>, fresh: List<AppItem>, self: String, understood: Boolean): UninstallPlan? {
        if (!understood) return null
        val now = offered(fresh, self).associateBy { it.pkg }
        return ticked.mapNotNull { now[it.pkg] }.distinctBy { it.pkg }.takeIf { it.isNotEmpty() }?.let(::UninstallPlan)
    }
}
