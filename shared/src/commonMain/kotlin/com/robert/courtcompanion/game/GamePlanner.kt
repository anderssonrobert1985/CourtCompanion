package com.robert.courtcompanion.game

import com.robert.courtcompanion.model.Player
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Plans the playing time in a game. Each period is cut into segments of about half the rotation length, and every
 * segment gets a lineup. A plan's cost (lower is better) adds up, in order of weight:
 * - unequal playing time (the sum of squared minutes, so the minutes are shared as evenly as the segments allow;
 *   after an injury, the players who have played less so far get more of what is left),
 * - lineups much stronger or weaker than the team's average (so no very weak lineup is ever on court),
 * - stints on court far from the rotation length (counted within a period, so the rotation starts over after each
 *   break),
 * - lineups with an uneven mix of player types.
 * Players pinned to a key moment are always on court in that segment. Simulated annealing, which swaps two players'
 * time over a stretch of a period, from a few starts finds a good plan.
 */
object GamePlanner {
    private const val MINUTES_WEIGHT = 6.0
    private const val SKILL_WEIGHT = 6.0
    private const val STINT_WEIGHT = 0.5
    private const val TYPE_WEIGHT = 0.6

    /** The segments of every period for [request]: about half a rotation long, at whole half minutes. */
    fun segments(request: GameRequest): List<Segment> {
        val periodSeconds = request.periodMinutes * 60
        val perPeriod = (2.0 * request.periodMinutes / request.rotationMinutes).roundToInt()
            .coerceIn(1, minOf(12, request.periodMinutes * 2))
        val bounds = (0..perPeriod).map { j -> ((periodSeconds.toDouble() * j / perPeriod) / 30).roundToInt() * 30 }
        return (1..PERIODS).flatMap { period -> (0 until perPeriod).map { Segment(period, bounds[it], bounds[it + 1]) } }
    }

    /** A new plan for [players] (everyone in the game). */
    fun plan(players: List<Player>, request: GameRequest, random: Random = Random.Default, restarts: Int = 4): GamePlan {
        val ordered = players.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        val segments = segments(request)
        val empty = GamePlan(request, ordered.map { it.id }, segments, segments.map { emptyList() })
        return optimize(empty, ordered, fixedSegments = 0, random, restarts)
    }

    /**
     * Re-plans [plan] from segment [from] on: earlier segments stay as they were, and players in [outFrom] don't
     * play from the given segment on. Use it when someone gets injured, or to take that back.
     */
    fun replan(plan: GamePlan, players: List<Player>, outFrom: Map<String, Int>, from: Int, random: Random = Random.Default, restarts: Int = 4): GamePlan {
        val ordered = plan.players(players)
        val start = from.coerceIn(0, plan.segments.size)
        return optimize(plan.copy(playerIds = ordered.map { it.id }, outFrom = outFrom), ordered, start, random, restarts)
    }

    /** Another plan as good as [plan], keeping what is fixed by injuries (the segments before the first one). */
    fun reroll(plan: GamePlan, players: List<Player>, random: Random = Random.Default): GamePlan {
        if (plan.outFrom.isEmpty()) return plan(plan.players(players), plan.request, random)
        return replan(plan, players, plan.outFrom, plan.outFrom.values.min(), random)
    }

    private fun optimize(base: GamePlan, players: List<Player>, fixedSegments: Int, random: Random, restarts: Int): GamePlan {
        if (players.isEmpty()) return base.copy(lineups = base.segments.map { emptyList() })
        val problem = Problem(base, players, fixedSegments)
        var best: Array<BooleanArray>? = null
        var bestCost = Double.MAX_VALUE
        repeat(restarts) {
            val state = problem.start(random)
            val cost = problem.anneal(state, random)
            if (cost < bestCost) {
                bestCost = cost
                best = state
            }
        }
        val on = best!!
        return base.copy(
            lineups = base.segments.indices.map { s -> players.indices.filter { on[s][it] }.map { players[it].id } },
        )
    }

    private class Problem(val base: GamePlan, val players: List<Player>, val fixed: Int) {
        val n = players.size
        val segs = base.segments
        val count = segs.size
        val minutes = DoubleArray(count) { segs[it].seconds / 60.0 }
        val rotation = base.request.rotationMinutes.toDouble()
        val index = players.withIndex().associate { (i, p) -> p.id to i }
        val skill = IntArray(n) { players[it].skill }
        val tagNames = players.flatMap { it.tags }.distinct()
        val hasTag = Array(tagNames.size) { t -> BooleanArray(n) { tagNames[t] in players[it].tags } }

        /** Whether a player may play in a segment (not injured yet). */
        val available = Array(count) { s -> BooleanArray(n) { p -> base.outFrom[players[p].id]?.let { s < it } ?: true } }

        /** Players who must be on court in a segment. */
        val pinned = Array(count) { BooleanArray(n) }

        /** Players on court per segment. */
        val size = IntArray(count)

        /** The average skill and type shares of the players available in a segment, which a lineup should match. */
        val targetSkill = DoubleArray(count)
        val tagShare = Array(count) { DoubleArray(tagNames.size) }

        /** The segment indices of each period, which [base] has in game order. */
        val periodOf = IntArray(count) { segs[it].period }
        val periodRange = (1..PERIODS).map { p -> segs.indices.filter { segs[it].period == p } }.filter { it.isNotEmpty() }

        init {
            for (s in 0 until count) {
                val free = (0 until n).filter { available[s][it] }
                size[s] = minOf(base.request.courtSize, free.size)
                targetSkill[s] = if (free.isEmpty()) 0.0 else free.sumOf { skill[it] }.toDouble() / free.size
                for (t in tagNames.indices) tagShare[s][t] = if (free.isEmpty()) 0.0 else free.count { hasTag[t][it] }.toDouble() / free.size
            }
            for (pin in base.request.pins) {
                val p = index[pin.playerId] ?: continue
                val s = base.segmentAt(pin.moment)
                if (s < fixed || !available[s][p]) continue
                // With more pins than places on court, the first ones win.
                if (pinned[s].count { it } < size[s]) pinned[s][p] = true
            }
        }

        // region Cost

        fun segmentCost(on: Array<BooleanArray>, s: Int): Double {
            if (size[s] == 0) return 0.0
            var total = 0
            val tags = IntArray(tagNames.size)
            for (p in 0 until n) if (on[s][p]) {
                total += skill[p]
                for (t in tagNames.indices) if (hasTag[t][p]) tags[t]++
            }
            val off = total.toDouble() / size[s] - targetSkill[s]
            var c = SKILL_WEIGHT * off * off
            for (t in tagNames.indices) {
                val d = tags[t] - size[s] * tagShare[s][t]
                c += TYPE_WEIGHT * d * d
            }
            return c * minutes[s]
        }

        fun stintCost(on: Array<BooleanArray>, p: Int, period: Int): Double {
            var c = 0.0
            var run = 0.0
            for (s in periodRange[period]) {
                if (on[s][p]) {
                    run += minutes[s]
                } else if (run > 0) {
                    c += (run - rotation) * (run - rotation)
                    run = 0.0
                }
            }
            if (run > 0) c += (run - rotation) * (run - rotation)
            return STINT_WEIGHT * c
        }

        fun played(on: Array<BooleanArray>, p: Int): Double = (0 until count).sumOf { if (on[it][p]) minutes[it] else 0.0 }

        fun minutesCost(played: Double) = MINUTES_WEIGHT * played * played

        // endregion

        /** Fills the open segments in order, each time with the players who have played least (pinned ones first). */
        fun start(random: Random): Array<BooleanArray> {
            val on = Array(count) { s -> BooleanArray(n) { p -> s < fixed && p.let { base.lineups[s].contains(players[it].id) } } }
            val played = DoubleArray(n) { p -> (0 until fixed).sumOf { if (on[it][p]) minutes[it] else 0.0 } }
            val tieBreak = DoubleArray(n) { random.nextDouble() }
            for (s in fixed until count) {
                val chosen = (0 until n).filter { pinned[s][it] }.toMutableList()
                val rest = (0 until n).filter { available[s][it] && !pinned[s][it] }
                    .sortedWith(compareBy<Int> { played[it] }.thenBy { tieBreak[it] })
                chosen += rest.take(size[s] - chosen.size)
                for (p in chosen) {
                    on[s][p] = true
                    played[p] += minutes[s]
                }
            }
            return on
        }

        /** Improves [on] in place; returns its cost. */
        fun anneal(on: Array<BooleanArray>, random: Random): Double {
            val periods = periodRange.indices.filter { periodRange[it].last() >= fixed }
            val played = DoubleArray(n) { played(on, it) }
            val stints = Array(n) { p -> DoubleArray(periodRange.size) { stintCost(on, p, it) } }
            val segCost = DoubleArray(count) { segmentCost(on, it) }
            var cost = played.sumOf { minutesCost(it) } + stints.sumOf { it.sum() } + segCost.sum()
            if (periods.isEmpty() || n < 2) return cost

            val iterations = 6000 + 400 * (count - fixed) * n / 2
            val hot = 8.0
            val cold = 0.01
            val changed = ArrayList<Int>()
            val touched = ArrayList<Int>()
            val open = periods.associateWith { p -> periodRange[p].filter { it >= fixed } }

            /** Swaps a's and b's time over a stretch of [period]: mostly short ones, sometimes the whole rest of it. */
            fun swapStretch(period: Int, a: Int, b: Int) {
                val range = open.getValue(period)
                val length = if (random.nextInt(4) == 0) range.size else 1 + random.nextInt(minOf(3, range.size))
                val first = range[random.nextInt(range.size - length + 1)]
                for (s in first until first + length) {
                    if (on[s][a] == on[s][b]) continue
                    val leaving = if (on[s][a]) a else b
                    val coming = if (on[s][a]) b else a
                    if (pinned[s][leaving] || !available[s][coming]) continue
                    on[s][a] = !on[s][a]
                    on[s][b] = !on[s][b]
                    changed += s
                }
                if (period !in touched) touched += period
            }

            for (i in 0 until iterations) {
                val temperature = hot * exp(kotlin.math.ln(cold / hot) * i / iterations)
                val a = random.nextInt(n)
                var b = random.nextInt(n - 1)
                if (b >= a) b++
                changed.clear()
                touched.clear()
                swapStretch(periods[random.nextInt(periods.size)], a, b)
                // Half the time, a second stretch somewhere else: together they can move a stint without changing
                // anyone's minutes, which a single stretch can't do without passing through unequal minutes.
                if (random.nextBoolean()) swapStretch(periods[random.nextInt(periods.size)], a, b)
                if (changed.isEmpty()) continue
                // A segment swapped twice (both stretches in the same period) is back as it was.
                val segments = changed.groupingBy { it }.eachCount().filterValues { it % 2 == 1 }.keys.toList()

                var delta = 0.0
                var playedA = played[a]
                var playedB = played[b]
                for (s in segments) {
                    val sign = if (on[s][a]) 1 else -1
                    playedA += sign * minutes[s]
                    playedB -= sign * minutes[s]
                }
                delta += minutesCost(playedA) - minutesCost(played[a]) + minutesCost(playedB) - minutesCost(played[b])
                val stintA = DoubleArray(touched.size) { stintCost(on, a, touched[it]) }
                val stintB = DoubleArray(touched.size) { stintCost(on, b, touched[it]) }
                for (k in touched.indices) delta += stintA[k] - stints[a][touched[k]] + stintB[k] - stints[b][touched[k]]
                val newSeg = DoubleArray(segments.size) { segmentCost(on, segments[it]) }
                for (k in segments.indices) delta += newSeg[k] - segCost[segments[k]]

                if (delta <= 0 || random.nextDouble() < exp(-delta / temperature)) {
                    cost += delta
                    played[a] = playedA
                    played[b] = playedB
                    for (k in touched.indices) {
                        stints[a][touched[k]] = stintA[k]
                        stints[b][touched[k]] = stintB[k]
                    }
                    for (k in segments.indices) segCost[segments[k]] = newSeg[k]
                } else {
                    for (s in changed) {
                        on[s][a] = !on[s][a]
                        on[s][b] = !on[s][b]
                    }
                }
            }
            return cost
        }
    }
}
