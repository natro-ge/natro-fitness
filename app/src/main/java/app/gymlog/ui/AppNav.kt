package app.gymlog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym

sealed interface Route {
    data object Train : Route
    data object Body : Route
    data object Progress : Route
    data object Stats : Route
    data object Settings : Route
    data object Data : Route
    data object Session : Route
    data object PickAdd : Route
    data object PickSwap : Route
    data class Plan(val split: String) : Route
    data class PlanPick(val split: String, val index: Int) : Route
    data class SessionDetail(val id: Long) : Route
    data class Sets(val title: String, val ids: List<Long>) : Route

    val isTab: Boolean get() = this == Train || this == Body || this == Progress || this == Stats
}

/** App-wide back stack. Tabs replace the stack; everything else pushes. */
class Nav(initial: Route = Route.Train) {
    val stack: SnapshotStateList<Route> = mutableStateListOf(initial)
    val top: Route get() = stack.last()

    fun go(r: Route) { if (stack.lastOrNull() != r) stack.add(r) }
    fun tab(r: Route) { stack.clear(); stack.add(r) }
    fun back(): Boolean {
        if (stack.size > 1) { stack.removeAt(stack.lastIndex); return true }
        if (top != Route.Train) { tab(Route.Train); return true }
        return false
    }
    /** Replace the top entry (e.g. picker → session). */
    fun replace(r: Route) { stack.removeAt(stack.lastIndex); stack.add(r) }
    fun popTo(pred: (Route) -> Boolean) { while (stack.size > 1 && !pred(top)) stack.removeAt(stack.lastIndex) }

    /** Opens the live session above whatever tab is showing. */
    fun openSession() {
        stack.removeAll { it == Route.Session || it == Route.PickAdd || it == Route.PickSwap }
        if (stack.isEmpty()) stack.add(Route.Train)
        stack.add(Route.Session)
    }
}

@Composable
fun AppRoot(nav: Nav) {
    val st = SessionController.state
    // The live-session screens only make sense while a session is running.
    val noSession = st.session == null
    LaunchedEffect(noSession, nav.stack.size) {
        if (noSession && nav.stack.any { it == Route.Session || it == Route.PickAdd || it == Route.PickSwap }) {
            nav.stack.removeAll { it == Route.Session || it == Route.PickAdd || it == Route.PickSwap }
            if (nav.stack.isEmpty()) nav.stack.add(Route.Train)
        }
    }
    BackHandler(enabled = nav.stack.size > 1 || nav.top != Route.Train) { nav.back() }

    val top = nav.top
    Column(Modifier.fillMaxSize().background(Gym.colors.chalk)) {
        val insets = if (top.isTab) WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        else WindowInsets.safeDrawing
        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(insets)) {
            when (top) {
                Route.Train -> TrainScreen(nav)
                Route.Body -> BodyScreen(nav)
                Route.Progress -> ProgressScreen(nav)
                Route.Stats -> StatsScreen(nav)
                Route.Settings -> SettingsScreen(nav)
                Route.Data -> DataScreen(nav)
                Route.Session -> SessionScreen(
                    onPick = { swap -> nav.go(if (swap) Route.PickSwap else Route.PickAdd) },
                    onFinished = { nav.tab(Route.Train) },
                )
                Route.PickAdd, Route.PickSwap -> PickerScreen(
                    swap = top == Route.PickSwap,
                    onDone = { nav.back() },
                )
                is Route.Plan -> PlanScreen(nav, top.split)
                is Route.PlanPick -> PickerScreen(
                    swap = true,
                    title = "Swap exercise",
                    groups = app.gymlog.data.Splits.groups[top.split].orEmpty(),
                    onChoose = { id -> PlanStore.swap(top.split, top.index, id) },
                    onDone = { nav.back() },
                )
                is Route.SessionDetail -> SessionDetailScreen(nav, top.id)
                is Route.Sets -> SetsScreen(nav, top.title, top.ids)
            }
        }
        if (top.isTab) BottomBar(top) { nav.tab(it) }
    }
}

@Composable
private fun BottomBar(current: Route, onSelect: (Route) -> Unit) {
    val c = Gym.colors
    Column(Modifier.fillMaxWidth().background(c.surface).windowInsetsPadding(WindowInsets.navigationBars)) {
        HorizontalDivider(color = c.line)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceAround) {
            listOf(Route.Train to (Ico.TRAIN to "Train"), Route.Body to (Ico.BODY to "Body"),
                Route.Progress to (Ico.PROGRESS to "Progress"), Route.Stats to (Ico.STATS to "Stats")).forEach { (r, v) ->
                val on = r == current
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onSelect(r) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.width(56.dp).height(30.dp).clip(RoundedCornerShape(15.dp))
                            .background(if (on) c.plateWash else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) { Icon(v.first, tint = if (on) c.plate else c.dust, size = 22.dp) }
                    Text(
                        v.second, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = if (on) c.iron else c.dust, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

/** Standard padding for scrolling tab content. */
val ScreenPad = Modifier.padding(horizontal = 16.dp)
val Gap = Arrangement.spacedBy(14.dp)
