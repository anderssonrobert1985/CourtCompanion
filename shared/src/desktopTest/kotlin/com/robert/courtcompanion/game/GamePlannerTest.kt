package com.robert.courtcompanion.game

import com.robert.courtcompanion.model.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class GamePlannerTest {
    /** 9 players, skills 5,5,4,4,3,3,2,2,1, two of them tall. */
    private val players = listOf(5, 5, 4, 4, 3, 3, 2, 2, 1).mapIndexed { i, skill ->
        Player(id = "p$i", name = "Player ${'A' + i}", skill = skill, tags = if (i == 1 || i == 6) setOf("Tall") else emptySet())
    }
    private val request = GameRequest(courtSize = 4, periodMinutes = 10, rotationMinutes = 4)

    private fun GamePlan.minutes() = playerIds.associateWith { secondsPlayed(it) / 60.0 }

    private fun GamePlan.averageSkill(s: Int) = lineups[s].map { id -> players.first { it.id == id }.skill }.average()

    @Test
    fun segmentsAreHalfRotationsAtHalfMinutes() {
        val segments = GamePlanner.segments(request)
        assertEquals(20, segments.size)
        assertEquals(listOf(0, 120, 240, 360, 480), segments.filter { it.period == 1 }.map { it.startSecond })
        assertTrue(segments.all { it.startSecond % 30 == 0 && it.endSecond % 30 == 0 })
        // 8 min periods, 3 min rotation: 5 segments of 1:30 to 2:00 (rounded to half minutes).
        val odd = GamePlanner.segments(GameRequest(periodMinutes = 8, rotationMinutes = 3)).filter { it.period == 2 }
        assertEquals(480, odd.sumOf { it.seconds })
        assertEquals(5, odd.size)
    }

    @Test
    fun everyLineupIsFullAndMinutesAreEqual() {
        val plan = GamePlanner.plan(players, request, Random(1))
        println(describe(plan))
        assertTrue(plan.lineups.all { it.size == 4 && it.toSet().size == 4 })
        val minutes = plan.minutes().values
        // 160 court minutes over 9 players is 17.8 each; segments are 2 minutes, so 16 or 18.
        assertTrue(minutes.toString(), minutes.max() - minutes.min() <= 2.0)
    }

    @Test
    fun lineupsAreEvenlyStrong() {
        val plan = GamePlanner.plan(players, request, Random(2))
        val mean = players.map { it.skill }.average()
        for (s in plan.segments.indices) assertTrue("segment $s: ${plan.averageSkill(s)}", abs(plan.averageSkill(s) - mean) <= 0.75)
    }

    @Test
    fun stintsAreCloseToTheRotationLength() {
        // 8 players, 8 minute periods: everyone plays 16 minutes, four stints of 4 minutes fit exactly. (10 minute
        // periods or 9 players need some shorter or longer stints.)
        val plan = GamePlanner.plan(players.take(8), request.copy(periodMinutes = 8), Random(3))
        println(describe(plan))
        val stints = ArrayList<Int>()
        for (id in plan.playerIds) for (period in 1..PERIODS) {
            var run = 0
            for (s in plan.periodSegments(period)) {
                if (id in plan.lineups[s]) run += plan.segments[s].seconds else if (run > 0) stints += run.also { run = 0 }
            }
            if (run > 0) stints += run
        }
        val near = stints.count { it == 240 }
        assertTrue("stints $stints", near >= stints.size * 0.8)
    }

    @Test
    fun pinnedPlayersAreOnCourtAtTheirMoments() {
        val pins = listOf(Pin("p8", Moment.TIP_OFF), Pin("p7", Moment.FINISH), Pin("p6", Moment(3, end = false)))
        val plan = GamePlanner.plan(players, request.copy(pins = pins), Random(4))
        assertTrue("p8" in plan.lineups.first())
        assertTrue("p7" in plan.lineups.last())
        assertTrue("p6" in plan.lineups[plan.segmentAt(Moment(3, end = false))])
    }

    @Test
    fun fiveOnCourtWithSevenPlayers() {
        val seven = players.take(7)
        val plan = GamePlanner.plan(seven, request.copy(courtSize = 5, rotationMinutes = 5), Random(5))
        assertTrue(plan.lineups.all { it.size == 5 })
        val minutes = plan.minutes().values
        assertTrue(minutes.toString(), minutes.max() - minutes.min() <= 2.5)
    }

    @Test
    fun fewerPlayersThanCourtSpotsAllPlay() {
        val plan = GamePlanner.plan(players.take(3), request, Random(6))
        assertTrue(plan.lineups.all { it.size == 3 })
    }

    @Test
    fun replanAfterInjuryKeepsThePastAndSharesTheRest() {
        val plan = GamePlanner.plan(players, request, Random(7))
        // The best player gets hurt at the start of the third period.
        val from = plan.segmentAt(Moment(3, end = false))
        val after = GamePlanner.replan(plan, players, mapOf("p0" to from), from, Random(8))
        println(describe(after))
        assertEquals(plan.lineups.take(from), after.lineups.take(from))
        assertTrue(after.lineups.drop(from).all { "p0" !in it && it.size == 4 })
        val others = after.minutes().filterKeys { it != "p0" }.values
        assertTrue(others.toString(), others.max() - others.min() <= 2.0)
        assertEquals(mapOf("p0" to from), after.outFrom)
    }

    @Test
    fun rerollAfterInjuryKeepsTheFixedPart() {
        val plan = GamePlanner.plan(players, request, Random(9))
        val injured = GamePlanner.replan(plan, players, mapOf("p3" to 12), 12, Random(10))
        val again = GamePlanner.reroll(injured, players, Random(11))
        assertEquals(injured.lineups.take(12), again.lineups.take(12))
        assertFalse(again.lineups.drop(12).any { "p3" in it })
    }

    @Test
    fun substitutionsListChanges() {
        val plan = GamePlanner.plan(players, request, Random(12))
        val subs = plan.substitutions()
        assertEquals(0, subs.first().segment)
        assertEquals(4, subs.first().playersIn.size)
        for (sub in subs.drop(1)) assertEquals(sub.playersIn.size, sub.playersOut.size)
    }

    @Test
    fun clockCountsDown() {
        assertEquals("10:00", clock(600))
        assertEquals("7:30", clock(450))
        assertEquals("0:00", clock(0))
    }

    private fun describe(plan: GamePlan): String = buildString {
        for (id in plan.playerIds) {
            val p = players.first { it.id == id }
            append("${p.name} (${p.skill}) ".padEnd(14))
            for (s in plan.segments.indices) {
                if (s > 0 && plan.segments[s].period != plan.segments[s - 1].period) append('|')
                append(if (id in plan.lineups[s]) '#' else if (plan.outFrom[id]?.let { s >= it } == true) 'x' else '.')
            }
            appendLine("  ${plan.secondsPlayed(id) / 60.0}")
        }
        append("avg".padEnd(14))
        appendLine(plan.segments.indices.joinToString(" ") { "%.1f".format(plan.averageSkill(it)) })
    }
}
