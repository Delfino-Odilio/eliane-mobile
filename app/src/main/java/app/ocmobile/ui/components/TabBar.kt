package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/**
 * Tabs at the bottom of the main screens, as in the new Claude app, but yours: which ones and in what
 * order is picked in Settings → Layout, a chat can keep them or take the whole screen, and the whole bar
 * can be turned off (the side menu still opens every section).
 */
object Tabs {
    class Tab(val key: String, val label: String, val icon: ImageVector, val route: Route)

    val all get() = listOf(
        Tab("chats", "Chats", Ic.Chat, Route.Home),
        Tab("projects", "Projects", Ic.Folder, Route.Projects),
        Tab("code", "Code", Ic.Code, Route.Code),
        Tab("files", "Files", Ic.Puzzle, Route.Artifacts),
        Tab("search", "Search", Ic.Search, Route.Recents),
        Tab("scheduled", "Scheduled", Ic.Clock2, Route.Scheduled),
        Tab("memory", "Memory", Ic.Sparkle, Route.Memory),
    )

    private fun order() = Graph.prefs.tabs.split(',').filter { k -> all.any { it.key == k } }
    fun shown(): List<Tab> { val byKey = all.associateBy { it.key }; return order().mapNotNull { byKey[it] } }
    fun toggle(key: String) { val o = order(); Graph.prefs.tabs = (if (key in o) o - key else o + key).joinToString(",") }
    fun move(key: String, by: Int) {
        val o = order().toMutableList(); val i = o.indexOf(key); val j = i + by
        if (i < 0 || j !in o.indices) return
        o.removeAt(i); o.add(j, key); Graph.prefs.tabs = o.joinToString(",")
    }

    /** The tab this screen belongs to: a chat and a new code chat count as Chats and Code. */
    fun of(r: Route): Tab? = shown().firstOrNull { it.route == r } ?: when (r) {
        is Route.Chat -> shown().firstOrNull { it.key == "chats" }
        Route.NewCode -> shown().firstOrNull { it.key == "code" }
        else -> null
    }

    fun showOn(r: Route): Boolean {
        val p = Graph.prefs
        if (!p.tabBar || shown().size < 2) return false
        if (r is Route.Chat) return p.tabsInChat
        return of(r) != null
    }
}

/** How much room the floating tabs take over the navigation bar: screens lift their input by it. */
val FLOAT_TABS = 64.dp
val LocalFloatBar = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** The navigation bar's padding plus the floating tabs, for whatever sits at the bottom of a screen. */
@Composable
fun Modifier.bottomBarPadding(): Modifier = navigationBarsPadding().padding(bottom = LocalFloatBar.current)

@Composable
fun TabBar(nav: Nav, floating: Boolean = false) {
    val c = Oc.c
    val haptic = rememberHaptic()
    val active = Tabs.of(nav.current)?.key
    Row(
        // floating: a pill like the input, a little see-through, the chat showing round it; standing: a band
        if (floating) Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth().height(FLOAT_TABS - 8.dp)
            .clip(Oc.round(28.dp)).background(androidx.compose.ui.graphics.lerp(c.surface, c.surfaceHigh, 0.5f).copy(alpha = 0.95f))
            .border(1.dp, c.border, Oc.round(28.dp)).padding(horizontal = 8.dp)
        else Modifier.fillMaxWidth().background(c.bg).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        Tabs.shown().forEach { t ->
            val on = t.key == active
            val bg by animateColorAsState(if (on) c.surfaceHigh else Color.Transparent, tween(Mo.SMALL, easing = Mo.Out), label = "tab")
            Box(
                Modifier.width(64.dp).height(44.dp).clip(Oc.pill).background(bg)
                    .tap(scale = 0.94f) { haptic(); if (!on || nav.current != t.route) nav.root(t.route) },
                contentAlignment = Alignment.Center,
            ) { Ico(t.icon, tint = if (on) c.text else c.textDim, size = 22.dp, contentDescription = t.label) }
        }
    }
}
