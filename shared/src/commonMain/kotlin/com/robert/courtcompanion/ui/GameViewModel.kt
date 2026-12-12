package com.robert.courtcompanion.ui

import androidx.lifecycle.ViewModel
import com.robert.courtcompanion.data.AppRepository
import com.robert.courtcompanion.data.Mode
import com.robert.courtcompanion.game.GamePlan
import com.robert.courtcompanion.game.GamePlanner
import com.robert.courtcompanion.game.GameRequest
import com.robert.courtcompanion.game.Moment
import com.robert.courtcompanion.game.Pin
import com.robert.courtcompanion.model.Player
import kotlin.random.Random

/**
 * Game mode: the game setup, planning the playing time of the players who are here, and re-planning during the game.
 * Who is here is the same attendance as at practice; the plan is stored in [repository].
 */
class GameViewModel(
    val repository: AppRepository,
    private val random: Random = Random.Default,
) : ViewModel() {
    val roster = repository.roster
    val session = repository.session
    val settings = repository.settings
    val plan = repository.gamePlan

    fun setMode(mode: Mode) = repository.updateSettings { it.copy(mode = mode) }

    fun updateGame(change: (GameRequest) -> GameRequest) = repository.updateSettings { s ->
        val next = change(s.game)
        s.copy(game = next.copy(rotationMinutes = next.rotationMinutes.coerceIn(1, next.periodMinutes)))
    }

    /** The players who must be on court at [moment] (only those here today). */
    fun pinned(moment: Moment): List<Player> {
        val ids = settings.value.game.pins.filter { it.moment == moment }.map { it.playerId }.toSet()
        return presentPlayers().filter { it.id in ids }
    }

    /** Sets who must be on court at [moment]. */
    fun setPinned(moment: Moment, ids: Collection<String>) = updateGame { g ->
        g.copy(pins = g.pins.filter { it.moment != moment } + ids.map { Pin(it, moment) })
    }

    fun presentPlayers(): List<Player> {
        val absent = session.value.absent
        return roster.value.players.filter { it.id !in absent }
    }

    /** Plans the game for the players who are here. Returns false if nobody is. */
    fun makePlan(): Boolean {
        repository.refreshDay()
        val players = presentPlayers()
        if (players.isEmpty()) return false
        repository.saveGamePlan(GamePlanner.plan(players, settings.value.game, random))
        return true
    }

    /** Another plan as good as the current one (keeping what injuries fixed). */
    fun reroll() {
        val current = plan.value ?: return
        repository.saveGamePlan(GamePlanner.reroll(current, roster.value.players, random))
    }

    /** [id] can't play from segment [from] on: keep the plan before it and share the rest among the others. */
    fun playerOut(id: String, from: Int) {
        val current = plan.value ?: return
        val outFrom = current.outFrom + (id to from)
        repository.saveGamePlan(GamePlanner.replan(current, roster.value.players, outFrom, from, random))
    }

    /** [id] can play again from segment [from] on. */
    fun playerBack(id: String, from: Int) {
        val current = plan.value ?: return
        val start = maxOf(from, current.outFrom[id] ?: from)
        repository.saveGamePlan(GamePlanner.replan(current, roster.value.players, current.outFrom - id, start, random))
    }

    companion object {
        /** The players of [plan], by id, including ones since deleted from the roster (shown by id). */
        fun names(plan: GamePlan, players: List<Player>): Map<String, Player> {
            val byId = players.associateBy { it.id }
            return plan.playerIds.associateWith { byId[it] ?: Player(id = it, name = "?") }
        }
    }
}
