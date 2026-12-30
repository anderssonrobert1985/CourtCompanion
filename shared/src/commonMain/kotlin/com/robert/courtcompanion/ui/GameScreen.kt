package com.robert.courtcompanion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.robert.courtcompanion.game.GamePlan
import com.robert.courtcompanion.game.PERIODS
import com.robert.courtcompanion.game.clock
import com.robert.courtcompanion.game.substitutions
import com.robert.courtcompanion.model.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The game plan: a timeline of who is on court, minutes per player, and the substitutions period by period. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(vm: GameViewModel, onBack: () -> Unit) {
    val s = LocalStrings.current
    val current by vm.plan.collectAsState()
    val roster by vm.roster.collectAsState()
    val session by vm.session.collectAsState()
    val plan = current
    if (plan == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val players = GameViewModel.names(plan, session.everyone(roster))
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var playerOut by remember { mutableStateOf(false) }
    /** Runs a re-plan with a spinner: the planner takes the thread for a moment. */
    fun work(action: () -> Unit) {
        busy = true
        scope.launch {
            delay(50)
            action()
            busy = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.gamePlan) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s.back) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val pad = PaddingValues(horizontal = 6.dp)
                    OutlinedButton(onClick = onBack, contentPadding = pad, modifier = Modifier.weight(0.8f).height(52.dp)) {
                        Text(s.newRequest, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { work(vm::reroll) },
                        enabled = !busy,
                        contentPadding = pad,
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                            Text(" " + s.reroll, maxLines = 1)
                        }
                    }
                    Button(
                        onClick = { playerOut = true },
                        enabled = !busy,
                        contentPadding = pad,
                        modifier = Modifier.weight(1.2f).height(52.dp),
                    ) { Text(s.playerOut, maxLines = 1) }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val column = Modifier.widthIn(max = 720.dp)
            if (plan.outFrom.isNotEmpty()) {
                val names = plan.outFrom.entries.joinToString(", ") { (id, from) ->
                    "${players[id]?.name} (${segmentLabel(plan, from, s)})"
                }
                Text(s.outFrom(names), column.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            SectionCard(s.planPlayers(plan.playerIds.size, plan.request.courtSize), column) {
                Timeline(plan, players)
            }
            for (period in 1..PERIODS) PeriodCard(plan, players, period, column)
        }
    }

    if (playerOut) {
        PlayerOutDialog(
            plan = plan,
            players = players,
            onOut = { id, from -> work { vm.playerOut(id, from) } },
            onBack = { id, from -> work { vm.playerBack(id, from) } },
            onDismiss = { playerOut = false },
        )
    }
}

/** "Q2 8:00": the period and the game clock at the start of a segment. */
private fun segmentLabel(plan: GamePlan, segment: Int, s: Strings): String {
    val seg = plan.segments[segment]
    return "${s.periodShort(seg.period)} ${clock(plan.request.periodMinutes * 60 - seg.startSecond)}"
}

private val NAME_WIDTH = 88.dp
private val TOTAL_WIDTH = 44.dp
private val PERIOD_GAP = 4.dp

/** One row per player, one cell per segment (as wide as it is long), filled when the player is on court. */
@Composable
private fun Timeline(plan: GamePlan, players: Map<String, Player>) {
    val s = LocalStrings.current
    val pinnedAt = plan.request.pins.groupBy({ plan.segmentAt(it.moment) }, { it.playerId })
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(NAME_WIDTH))
            for (period in 1..PERIODS) {
                if (period > 1) Box(Modifier.width(PERIOD_GAP))
                Text(
                    s.periodShort(period),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(s.minutesTotal, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.width(TOTAL_WIDTH))
        }
        for (id in plan.playerIds) {
            val player = players[id] ?: continue
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    player.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(NAME_WIDTH).padding(end = 6.dp),
                )
                for (period in 1..PERIODS) {
                    if (period > 1) Box(Modifier.width(PERIOD_GAP))
                    // No gaps inside a period, so a stint over several segments reads as one bar.
                    Row(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        for (seg in plan.periodSegments(period)) {
                            val on = id in plan.lineups[seg]
                            val out = plan.outFrom[id]?.let { seg >= it } == true
                            val color = when {
                                on -> MaterialTheme.colorScheme.primary
                                out -> MaterialTheme.colorScheme.errorContainer
                                else -> Color.Transparent
                            }
                            Box(
                                Modifier.weight(plan.segments[seg].seconds.toFloat()).fillMaxHeight().background(color),
                                contentAlignment = Alignment.Center,
                            ) {
                                // A dot where the player was pinned to a key moment.
                                if (on && id in pinnedAt[seg].orEmpty()) {
                                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.onPrimary))
                                }
                            }
                        }
                    }
                }
                Text(
                    clock(plan.secondsPlayed(id)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(TOTAL_WIDTH),
                )
            }
        }
    }
}

/** The substitutions of one period: the time on the game clock, who comes in and who goes out. */
@Composable
private fun PeriodCard(plan: GamePlan, players: Map<String, Player>, period: Int, modifier: Modifier) {
    val s = LocalStrings.current
    val segments = plan.periodSegments(period)
    val subs = plan.substitutions().filter { it.segment in segments }
    fun names(ids: List<String>) = ids.mapNotNull { players[it]?.name }.joinToString(", ")
    SectionCard(s.periodLong(period), modifier) {
        if (subs.isEmpty() || subs.first().segment != segments.first()) {
            // The same five as at the end of the last period: show who starts anyway.
            SubRow(clock(plan.request.periodMinutes * 60), s.start, names(plan.lineups[segments.first()]), null, null)
        }
        for (sub in subs) {
            val lineup = plan.lineups[sub.segment]
            val avg = lineup.mapNotNull { players[it]?.skill }.average()
            val time = clock(plan.request.periodMinutes * 60 - plan.segments[sub.segment].startSecond)
            if (sub.segment == 0) {
                SubRow(time, s.start, names(lineup), null, s.average(avg))
            } else {
                SubRow(
                    time,
                    null,
                    names(lineup),
                    "${s.playersIn}: ${names(sub.playersIn)}   ${s.playersOut}: ${names(sub.playersOut)}",
                    s.average(avg),
                )
            }
        }
    }
}

@Composable
private fun SubRow(time: String, label: String?, lineup: String, change: String?, average: String?) {
    Row(verticalAlignment = Alignment.Top) {
        Text(time, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
        Column(Modifier.weight(1f)) {
            if (change != null) Text(change, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (label != null) "$label: $lineup" else lineup,
                    style = if (change != null) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = if (change != null) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                    modifier = Modifier.weight(1f),
                )
                if (average != null) {
                    Text(average, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Pick a player who can't play any more (or one who is back) and from which substitution point, then re-plan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerOutDialog(
    plan: GamePlan,
    players: Map<String, Player>,
    onOut: (String, Int) -> Unit,
    onBack: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    var player by remember { mutableStateOf<String?>(null) }
    var from by remember { mutableStateOf<Int?>(null) }
    val returning = player?.let { it in plan.outFrom } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.playerOutTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.whoIsOut, style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (id in plan.playerIds.filter { it !in plan.outFrom }) {
                        FilterChip(selected = player == id, onClick = { player = id; from = null }, label = { Text(players[id]?.name ?: id) })
                    }
                }
                if (plan.outFrom.isNotEmpty()) {
                    Text(s.backInGame, style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (id in plan.outFrom.keys) {
                            FilterChip(selected = player == id, onClick = { player = id; from = null }, label = { Text(players[id]?.name ?: id) })
                        }
                    }
                }
                Text(s.fromWhen, style = MaterialTheme.typography.titleSmall)
                val earliest = if (returning) plan.outFrom.getValue(player!!) + 1 else 0
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (seg in plan.segments.indices.filter { it >= earliest }) {
                        FilterChip(
                            selected = from == seg,
                            onClick = { from = seg },
                            enabled = player != null,
                            label = { Text(segmentLabel(plan, seg, s)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = player != null && from != null,
                onClick = {
                    if (returning) onBack(player!!, from!!) else onOut(player!!, from!!)
                    onDismiss()
                },
            ) { Text(s.replan) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}
