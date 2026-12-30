package com.robert.courtcompanion.game

import com.robert.courtcompanion.model.Player
import kotlinx.serialization.Serializable

/** A game always has four periods. */
const val PERIODS = 4

/** A point in the game where the coach may want certain players on court: the start or the end of a period. */
@Serializable
data class Moment(
    /** 1..[PERIODS]. */
    val period: Int,
    /** False: the start of the period (period 1 start is the tip-off). True: its end (period 4 end finishes the game). */
    val end: Boolean,
) {
    companion object {
        val TIP_OFF = Moment(1, end = false)
        val FINISH = Moment(PERIODS, end = true)

        /** Every moment in game order: period 1 start, period 1 end, period 2 start, ... */
        val ALL = (1..PERIODS).flatMap { listOf(Moment(it, false), Moment(it, true)) }
    }
}

/** A player who must be on court at a [moment]. */
@Serializable
data class Pin(val playerId: String, val moment: Moment)

/** How to plan a game, as set up on the home screen in game mode. Saved so the next game starts from it. */
@Serializable
data class GameRequest(
    /** Players on court per team: 4 or 5. */
    val courtSize: Int = 4,
    val periodMinutes: Int = 10,
    /** How long each player should stay on court before being substituted, in minutes. */
    val rotationMinutes: Int = 4,
    /** Players who must be on court at key moments, e.g. the tip-off or the finish. */
    val pins: List<Pin> = emptyList(),
)

/** A stretch of a period between two substitution points, in seconds from the start of the period. */
@Serializable
data class Segment(val period: Int, val startSecond: Int, val endSecond: Int) {
    val seconds get() = endSecond - startSecond
}

/**
 * A planned game: which players are on court in each segment. Stored, so that the coach can come back to it during
 * the game and re-plan when someone gets injured.
 */
@Serializable
data class GamePlan(
    val request: GameRequest,
    /** Everyone in the game, by id, in the order they are shown. */
    val playerIds: List<String>,
    val segments: List<Segment>,
    /** Per segment, the ids of the players on court. */
    val lineups: List<List<String>>,
    /** Players who can't play any more (injured, fouled out), with the first segment they miss. */
    val outFrom: Map<String, Int> = emptyMap(),
    /** The guests in this game. They aren't in the roster, and the plan outlives the day they were added for. */
    val guests: List<Player> = emptyList(),
) {
    fun secondsPlayed(id: String): Int = segments.indices.sumOf { if (id in lineups[it]) segments[it].seconds else 0 }

    /** The segment indices of each period. */
    fun periodSegments(period: Int): List<Int> = segments.indices.filter { segments[it].period == period }

    /** The segment that is on court at [moment]. */
    fun segmentAt(moment: Moment): Int {
        val inPeriod = periodSegments(moment.period)
        return if (moment.end) inPeriod.last() else inPeriod.first()
    }

    /** The players of this plan, looked up in [players]; unknown ids are skipped. */
    fun players(players: List<Player>): List<Player> {
        val byId = players.associateBy { it.id }
        return playerIds.mapNotNull { byId[it] }
    }
}

/** A substitution point: who comes on and who goes off at the start of a segment. */
data class Substitution(val segment: Int, val playersIn: List<String>, val playersOut: List<String>)

/** The changes between consecutive segments, including period breaks; the first segment is the starting lineup. */
fun GamePlan.substitutions(): List<Substitution> = segments.indices.mapNotNull { i ->
    if (i == 0) return@mapNotNull Substitution(0, lineups[0], emptyList())
    val before = lineups[i - 1].toSet()
    val now = lineups[i].toSet()
    val playersIn = lineups[i].filter { it !in before }
    val playersOut = lineups[i - 1].filter { it !in now }
    if (playersIn.isEmpty() && playersOut.isEmpty()) null else Substitution(i, playersIn, playersOut)
}

/** "7:30": the game clock counting down, [secondsLeft] seconds left of the period. */
fun clock(secondsLeft: Int): String = "${secondsLeft / 60}:${(secondsLeft % 60).toString().padStart(2, '0')}"
