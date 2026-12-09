package com.robert.courtcompanion.grouping

object GroupSizes {
    /**
     * The group sizes for [players] players, largest first and never differing by more than one.
     * 19 players in groups of 4 gives 4, 4, 4, 4, 3 ([Leftover.SMALLER_GROUP]) or 5, 5, 5, 4 ([Leftover.BIGGER_GROUPS]).
     * With [Goal.HALVES]: the first half court's groups followed by the second's, as given by [halves].
     */
    fun of(players: Int, request: GroupRequest): List<Int> {
        if (request.goal == Goal.HALVES) return halves(players, request).let { (first, second) -> first + second }
        if (players <= 0) return emptyList()
        val n = request.number.coerceAtLeast(1)
        val groups = when (request.sizing) {
            Sizing.GROUP_COUNT -> n
            Sizing.GROUP_SIZE -> when (request.leftover) {
                Leftover.SMALLER_GROUP -> (players + n - 1) / n
                Leftover.BIGGER_GROUPS -> players / n
            }
        }.coerceIn(1, players)
        return even(players, groups)
    }

    /**
     * The group sizes on each half court for [Goal.HALVES]: the same number of groups on both halves, and the
     * players split as evenly as possible. [Sizing.GROUP_COUNT] counts the groups per half; with [Sizing.GROUP_SIZE]
     * the groups hold at most ([Leftover.SMALLER_GROUP]) or at least ([Leftover.BIGGER_GROUPS]) that many players.
     * 20 players in groups of 5 gives 5, 5 and 5, 5; 18 players gives 5, 4 and 5, 4.
     */
    fun halves(players: Int, request: GroupRequest): Pair<List<Int>, List<Int>> {
        if (players <= 0) return emptyList<Int>() to emptyList()
        if (players == 1) return listOf(1) to emptyList()
        val n = request.number.coerceAtLeast(1)
        val perHalf = when (request.sizing) {
            Sizing.GROUP_COUNT -> n
            Sizing.GROUP_SIZE -> when (request.leftover) {
                Leftover.SMALLER_GROUP -> (players + 2 * n - 1) / (2 * n)
                Leftover.BIGGER_GROUPS -> players / (2 * n)
            }
        }.coerceIn(1, players / 2)
        // Alternate the (largest first) sizes between the halves, so both get the same number of players or one more.
        val sizes = even(players, 2 * perHalf)
        return sizes.filterIndexed { i, _ -> i % 2 == 0 } to sizes.filterIndexed { i, _ -> i % 2 == 1 }
    }

    private fun even(players: Int, groups: Int): List<Int> {
        val base = players / groups
        val extra = players % groups
        return List(groups) { if (it < extra) base + 1 else base }
    }
}
