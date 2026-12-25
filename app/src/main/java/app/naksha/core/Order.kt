package app.naksha.core

/** The order in which a few places are visited with the least travelling. */
object Order {
    /**
     * [cost] holds the time from each place to each other. The first place is where the day starts.
     * With [end] the last place stays the last; without it the day may end anywhere. Exact for up to 13 places.
     */
    fun best(cost: Array<DoubleArray>, end: Boolean): List<Int> {
        val n = cost.size
        if (n < 3) return cost.indices.toList()
        require(n <= 13) { "too many places" }
        val full = 1 shl n
        val t = Array(full) { DoubleArray(n) { Double.MAX_VALUE } }
        val from = Array(full) { IntArray(n) { -1 } }
        t[1][0] = 0.0
        for (m in 1 until full) for (i in 0 until n) {
            val c = t[m][i]
            if (c == Double.MAX_VALUE) continue
            for (j in 1 until n) {
                if (m shr j and 1 != 0) continue
                val k = m or (1 shl j)
                if (end && j == n - 1 && k != full - 1) continue
                val x = c + cost[i][j]
                if (x < t[k][j]) { t[k][j] = x; from[k][j] = i }
            }
        }
        var m = full - 1
        var i = if (end) n - 1 else (1 until n).minByOrNull { t[m][it] }!!
        val out = ArrayList<Int>()
        while (i >= 0) { out += i; val p = from[m][i]; m = m xor (1 shl i); i = p }
        return out.reversed()
    }
}
