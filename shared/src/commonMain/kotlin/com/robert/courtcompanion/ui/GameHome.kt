package com.robert.courtcompanion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.robert.courtcompanion.game.GamePlanner
import com.robert.courtcompanion.game.GameRequest
import com.robert.courtcompanion.game.Moment
import com.robert.courtcompanion.game.PERIODS
import com.robert.courtcompanion.game.clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Game mode's cards on the home screen: the game setup and the key moments. */
@Composable
fun GameSetupCards(vm: GameViewModel, modifier: Modifier) {
    val settings by vm.settings.collectAsState()
    GameSetupCard(settings.game, modifier) { change -> vm.updateGame(change) }
    KeyMomentsCard(vm, settings.game, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameSetupCard(game: GameRequest, modifier: Modifier, update: ((GameRequest) -> GameRequest) -> Unit) {
    val s = LocalStrings.current
    SectionCard(s.gameSetup, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.onCourt, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 200.dp)) {
                val options = listOf(4, 5)
                options.forEachIndexed { i, n ->
                    SegmentedButton(
                        selected = game.courtSize == n,
                        onClick = { update { it.copy(courtSize = n) } },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text(n.toString()) }
                }
            }
        }
        Stepper(s.periodLength, null, game.periodMinutes, 1..20) { v -> update { it.copy(periodMinutes = v) } }
        Stepper(s.rotationLength, s.rotationHelp, game.rotationMinutes, 1..game.periodMinutes) { v ->
            update { it.copy(rotationMinutes = v) }
        }
        val first = GamePlanner.segments(game).first()
        Text(
            s.subPoints(clock(first.seconds)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A labelled number with − and + buttons, in minutes. */
@Composable
private fun Stepper(title: String, help: String?, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val s = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (help != null) {
                Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalIconButton(onClick = { onChange(value - 1) }, enabled = value > range.first, modifier = Modifier.size(44.dp)) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "$value ${s.minutes(value)}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        FilledTonalIconButton(onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Default.Add, null)
        }
    }
}

@Composable
private fun KeyMomentsCard(vm: GameViewModel, game: GameRequest, modifier: Modifier) {
    val s = LocalStrings.current
    // Recompose when attendance or the roster changes, since only players who are here are shown.
    vm.session.collectAsState().value
    vm.roster.collectAsState().value
    var more by rememberSaveable { mutableStateOf(game.pins.any { it.moment != Moment.TIP_OFF && it.moment != Moment.FINISH }) }
    var editing by remember { mutableStateOf<Moment?>(null) }
    val moments = if (more) Moment.ALL else listOf(Moment.TIP_OFF, Moment.FINISH)
    SectionCard(
        s.keyMoments,
        modifier,
        trailing = { TextButton(onClick = { more = !more }) { Text(if (more) s.fewerMoments else s.moreMoments) } },
    ) {
        Text(s.keyMomentsHelp, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (moment in moments) {
            val pinned = vm.pinned(moment)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.momentName(moment), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        pinned.joinToString(", ") { it.name }.ifEmpty { s.nobody },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (pinned.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = { editing = moment }) { Icon(Icons.Default.Edit, s.momentName(moment)) }
            }
        }
    }
    editing?.let { moment ->
        PickPlayersDialog(
            title = s.pickForMoment(s.momentName(moment), game.courtSize),
            players = vm.presentPlayers(),
            initial = vm.pinned(moment).map { it.id }.toSet(),
            max = game.courtSize,
            onSave = { vm.setPinned(moment, it) },
            onDismiss = { editing = null },
        )
    }
}

/** Tap players to select up to [max] of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickPlayersDialog(
    title: String,
    players: List<com.robert.courtcompanion.model.Player>,
    initial: Set<String>,
    max: Int,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    var selected by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in players.sortedBy { it.name.lowercase() }) {
                    val on = p.id in selected
                    FilterChip(
                        selected = on,
                        enabled = on || selected.size < max,
                        onClick = { selected = if (on) selected - p.id else selected + p.id },
                        label = { Text(p.name) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected); onDismiss() }) { Text(s.save) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}

/** Game mode's bottom bar: the expected minutes per player and the Make plan button. */
@Composable
fun GameBottomBar(vm: GameViewModel, presentCount: Int, onPlanned: () -> Unit) {
    val s = LocalStrings.current
    val settings by vm.settings.collectAsState()
    val plan by vm.plan.collectAsState()
    val game = settings.game
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp)) {
            val each = if (presentCount == 0) 0 else PERIODS * game.periodMinutes * 60 * minOf(game.courtSize, presentCount) / presentCount
            Text(
                if (presentCount == 0) s.notEnoughPlayers else s.gamePreview(presentCount, clock(each)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
            if (plan != null) {
                TextButton(onClick = onPlanned, modifier = Modifier.fillMaxWidth()) { Text(s.openPlan) }
            }
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        // Let the spinner show before the planner takes the thread for a moment.
                        delay(50)
                        val planned = vm.makePlan()
                        busy = false
                        if (planned) onPlanned()
                    }
                },
                enabled = presentCount > 0 && !busy,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                else Text(s.makePlan, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
