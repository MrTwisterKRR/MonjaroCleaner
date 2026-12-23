
package com.monjaro.accelerator.core

/** A process's current cumulative CPU counters; PID reuse is disambiguated by startTicks. */
data class ProcCpuTicks(val pid: Int, val name: String, val ticks: Long, val startTicks: Long, val rssBytes: Long)

object CpuProcessSampler {
    fun parse(raw: String, pageSize: Long): Map<Int, ProcCpuTicks> = raw.lineSequence().mapNotNull { line ->
        val open = line.indexOf('(')
        val close = line.lastIndexOf(')')
        if (open <= 0 || close <= open) return@mapNotNull null
        val pid = line.substring(0, open).trim().toIntOrNull() ?: return@mapNotNull null
        val parts = line.substring(close + 1).trim().split(Regex("\\s+"))
        if (parts.size < 22) return@mapNotNull null
        val user = parts[11].toLongOrNull() ?: return@mapNotNull null
        val system = parts[12].toLongOrNull() ?: return@mapNotNull null
        val start = parts[19].toLongOrNull() ?: return@mapNotNull null
        val rss = parts[21].toLongOrNull()?.coerceAtLeast(0L) ?: return@mapNotNull null
        ProcCpuTicks(pid, line.substring(open + 1, close), user + system, start, rss * pageSize)
    }.associateBy { it.pid }

    /** Percentage of the entire machine over the same /proc/stat interval. */
    fun compute(prev: Map<Int, ProcCpuTicks>, curr: Map<Int, ProcCpuTicks>, totalDelta: Long): List<ProcessStat> {
        if (totalDelta <= 0) return emptyList()
        return curr.values.mapNotNull { now ->
            val old = prev[now.pid] ?: return@mapNotNull null
            if (old.startTicks != now.startTicks || now.ticks < old.ticks) return@mapNotNull null
            val pct = ((now.ticks - old.ticks) * 100.0 / totalDelta).toFloat()
            ProcessStat(now.pid, pct.coerceIn(0f, 100f), now.rssBytes, now.name)
        }.sortedWith(compareByDescending<ProcessStat> { it.cpuPercent }.thenByDescending { it.rssBytes })
    }
}
