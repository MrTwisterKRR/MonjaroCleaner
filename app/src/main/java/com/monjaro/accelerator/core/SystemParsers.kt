package com.monjaro.accelerator.core

data class RamSnapshot(
    val totalBytes: Long,
    val availableBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class CpuTicks(
    val name: String,
    val user: Long,
    val nice: Long,
    val system: Long,
    val idle: Long,
    val iowait: Long,
    val irq: Long,
    val softirq: Long,
    val steal: Long,
) {
    val idleTotal: Long get() = idle + iowait
    val total: Long get() = user + nice + system + idle + iowait + irq + softirq + steal
}

data class CpuSnapshot(
    val total: CpuTicks,
    val cores: List<CpuTicks>,
)

data class CpuUsageReport(
    val totalPercent: Int,
    val corePercents: List<Int>,
)

data class ProcessStat(
    val pid: Int,
    val cpuPercent: Float,
    val rssBytes: Long,
    val name: String,
    val isUserApp: Boolean = false,
)

enum class EmmcReserveState(val label: String) {
    NORMAL("Норма (<80%)"),
    WARNING("Внимание (80–90%)"),
    CRITICAL("Критично (>90%)"),
    UNKNOWN("Не отдаётся прошивкой"),
}

data class StorageHealthInfo(
    val lifeTimeA: String? = null,
    val lifeTimeB: String? = null,
    val reserveState: EmmcReserveState = EmmcReserveState.UNKNOWN,
    val rawProbe: String = "",
    val diskStatsSummary: String = "",
    val topWritersSummary: String = "",
)

data class FolderItem(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean = true,
)

data class CrashEntry(
    val timestamp: String,
    val process: String,
    val summary: String,
)

object SystemParsers {
    private val MEM_LINE_REGEX = Regex("^([A-Za-z0-9_()]+):\\s+(\\d+)\\s*kB", RegexOption.IGNORE_CASE)
    private val TOTAL_TIME_REGEX = Regex("TotalTime:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val WAIT_TIME_REGEX = Regex("WaitTime:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val HEX_REGEX = Regex("0x[0-9a-fA-F]+")
    private val DU_LINE_REGEX = Regex("^(\\d+)\\s+(.+)$")
    private val PS_LINE_REGEX = Regex("^\\s*(\\d+)\\s+([0-9]+(?:\\.[0-9]+)?)\\s+(\\d+)\\s+(.+)$")
    private val CRASH_HEADER_REGEX = Regex("^(\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?).*Process:\\s*([^,\\s]+)", RegexOption.IGNORE_CASE)

    fun parseMemInfo(raw: String): RamSnapshot? {
        var totalKb: Long? = null
        var availableKb: Long? = null
        var freeKb = 0L
        var buffersKb = 0L
        var cachedKb = 0L

        for (line in raw.lineSequence()) {
            val m = MEM_LINE_REGEX.find(line.trim()) ?: continue
            val key = m.groupValues[1]
            val value = m.groupValues[2].toLongOrNull() ?: continue
            when (key) {
                "MemTotal" -> totalKb = value
                "MemAvailable" -> availableKb = value
                "MemFree" -> freeKb = value
                "Buffers" -> buffersKb = value
                "Cached" -> cachedKb = value
            }
        }

        val total = totalKb ?: return null
        val avail = availableKb ?: (freeKb + buffersKb + cachedKb)
        return RamSnapshot(
            totalBytes = total * 1024L,
            availableBytes = avail.coerceIn(0L, total) * 1024L,
        )
    }

    fun parseProcStat(raw: String): CpuSnapshot? {
        var total: CpuTicks? = null
        val cores = mutableListOf<CpuTicks>()

        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("cpu")) continue
            val parts = trimmed.split(Regex("\\s+"))
            if (parts.size < 5) continue
            val name = parts[0]
            if (name != "cpu" && !name.removePrefix("cpu").all { it.isDigit() }) continue

            fun tick(idx: Int): Long = parts.getOrNull(idx)?.toLongOrNull() ?: 0L
            val ticks = CpuTicks(
                name = name,
                user = tick(1),
                nice = tick(2),
                system = tick(3),
                idle = tick(4),
                iowait = tick(5),
                irq = tick(6),
                softirq = tick(7),
                steal = tick(8),
            )
            if (name == "cpu") total = ticks else cores.add(ticks)
        }

        return total?.let { CpuSnapshot(it, cores) }
    }

    fun computeCpuDelta(prev: CpuSnapshot, curr: CpuSnapshot): CpuUsageReport {
        fun pct(a: CpuTicks, b: CpuTicks): Int {
            val totalDelta = b.total - a.total
            val idleDelta = b.idleTotal - a.idleTotal
            if (totalDelta <= 0L) return 0
            val busy = (totalDelta - idleDelta).coerceAtLeast(0L)
            return ((busy * 100.0) / totalDelta).toInt().coerceIn(0, 100)
        }

        val prevByCore = prev.cores.associateBy { it.name }
        val corePcts = curr.cores.map { core ->
            val old = prevByCore[core.name]
            if (old != null) pct(old, core) else 0
        }
        return CpuUsageReport(
            totalPercent = pct(prev.total, curr.total),
            corePercents = corePcts,
        )
    }

    fun parseSizeTokenToBytes(token: String): Long {
        val clean = token.trim().uppercase()
        if (clean.isEmpty()) return 0L
        val numPart = clean.takeWhile { it.isDigit() || it == '.' }
        val value = numPart.toDoubleOrNull() ?: return 0L
        val unit = clean.removePrefix(numPart)
        val multiplier = when (unit) {
            "G", "GB", "GIB" -> 1024.0 * 1024.0 * 1024.0
            "M", "MB", "MIB" -> 1024.0 * 1024.0
            "K", "KB", "KIB", "" -> 1024.0
            "B" -> 1.0
            else -> 1024.0
        }
        return (value * multiplier).toLong().coerceAtLeast(0L)
    }

    private val ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[;\\d]*[A-Za-z]")
    private val IGNORED_NOISE_PROCS = setOf("top", "ps", "sh", "grep", "logcat")

    private fun isKernelOrNoiseProcess(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) return true
        val base = trimmed.substringBefore(' ').substringAfterLast('/').lowercase()
        if (base in IGNORED_NOISE_PROCS) return true
        return base.startsWith("kworker") ||
            base.startsWith("ksoftirqd") ||
            base.startsWith("migration") ||
            base.startsWith("rcu_")
    }

    fun parseTopCommandOutput(raw: String, limit: Int = 15): List<ProcessStat> {
        val cleaned = ANSI_ESCAPE_REGEX.replace(raw, "")
        val lines = cleaned.lines()

        // 1. Header-driven Toybox `top -b -n 1` format
        val headerIdx = lines.indexOfFirst { line ->
            val u = line.uppercase()
            u.contains("PID") && (u.contains("%CPU") || u.contains("[CPU"))
        }
        if (headerIdx >= 0) {
            // Toybox often glues state and sorted column together like `S[%CPU]`
            val cols = lines[headerIdx]
                .replace("[", " ")
                .replace("]", " ")
                .trim()
                .split(Regex("\\s+"))
                .map { it.uppercase() }
            val pidIdx = cols.indexOf("PID")
            val cpuIdx = cols.indexOfFirst { it == "%CPU" || it == "CPU" }
            val resIdx = cols.indexOfFirst { it == "RES" || it == "RSS" }
            val nameIdx = cols.indexOfFirst { it == "ARGS" || it == "NAME" || it == "CMD" || it == "COMMAND" }

            if (pidIdx >= 0 && cpuIdx >= 0 && nameIdx >= 0) {
                val parsed = mutableListOf<ProcessStat>()
                for (line in lines.drop(headerIdx + 1)) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    val parts = trimmed.split(Regex("\\s+"), limit = nameIdx + 1)
                    if (parts.size <= nameIdx) continue
                    val pid = parts.getOrNull(pidIdx)?.toIntOrNull() ?: continue
                    val cpu = parts.getOrNull(cpuIdx)?.trimEnd('%')?.toFloatOrNull() ?: 0f
                    val rssBytes = if (resIdx >= 0) {
                        parseSizeTokenToBytes(parts.getOrNull(resIdx).orEmpty())
                    } else {
                        0L
                    }
                    val rawName = parts.getOrNull(nameIdx)?.trim().orEmpty()
                    val displayName = rawName.substringBefore(' ').ifEmpty { rawName }
                    if (isKernelOrNoiseProcess(displayName)) continue
                    if (cpu <= 0f && rssBytes <= 0L) continue
                    parsed.add(ProcessStat(pid, cpu, rssBytes, displayName))
                }
                if (parsed.isNotEmpty()) {
                    return parsed
                        .sortedWith(compareByDescending<ProcessStat> { it.cpuPercent }.thenByDescending { it.rssBytes })
                        .take(limit)
                }
            }
        }

        // 2. Compact 4-column `top -o PID,%CPU,RES,ARGS` (with or without header)
        val compact = mutableListOf<ProcessStat>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) continue
            val pid = parts[0].toIntOrNull() ?: continue
            val cpu = parts[1].trimEnd('%').toFloatOrNull() ?: continue
            val rssBytes = parseSizeTokenToBytes(parts[2])
            val name = parts[3].trim().substringBefore(' ')
            if (isKernelOrNoiseProcess(name)) continue
            if (cpu <= 0f && rssBytes <= 0L) continue
            compact.add(ProcessStat(pid, cpu, rssBytes, name))
        }
        if (compact.isNotEmpty()) {
            return compact
                .sortedWith(compareByDescending<ProcessStat> { it.cpuPercent }.thenByDescending { it.rssBytes })
                .take(limit)
        }

        // 3. Fallback `ps -Ao pid,pcpu,rss,name` (skipping zero-RSS kernel threads)
        return parseTopProcesses(cleaned, limit)
    }

    fun parseTopProcesses(raw: String, limit: Int = 15): List<ProcessStat> {
        val list = mutableListOf<ProcessStat>()
        for (line in raw.lineSequence()) {
            val m = PS_LINE_REGEX.matchEntire(line) ?: continue
            val pid = m.groupValues[1].toIntOrNull() ?: continue
            val cpu = m.groupValues[2].toFloatOrNull() ?: 0f
            val rssKb = m.groupValues[3].toLongOrNull() ?: 0L
            val name = m.groupValues[4].trim()
            if (name.isEmpty() || name.equals("NAME", ignoreCase = true)) continue
            if (isKernelOrNoiseProcess(name)) continue
            if (cpu <= 0f && rssKb <= 0L) continue
            list.add(ProcessStat(pid, cpu, rssKb * 1024L, name))
        }
        return list.sortedWith(compareByDescending<ProcessStat> { it.cpuPercent }.thenByDescending { it.rssBytes })
            .take(limit)
    }

    fun parseEmmcHealth(probeOutput: String): StorageHealthInfo {
        var lifeA: String? = null
        var lifeB: String? = null
        var reserve = EmmcReserveState.UNKNOWN

        for (line in probeOutput.lineSequence()) {
            val lower = line.lowercase()
            val hexes = HEX_REGEX.findAll(lower).map { it.value }.toList()
            if (hexes.isEmpty()) continue

            when {
                lower.contains("life_time_estimation_a") -> lifeA = decodeLifeTimeHex(hexes.first())
                lower.contains("life_time_estimation_b") -> lifeB = decodeLifeTimeHex(hexes.first())
                lower.contains("life_time") -> {
                    lifeA = decodeLifeTimeHex(hexes[0])
                    if (hexes.size >= 2) lifeB = decodeLifeTimeHex(hexes[1])
                }
                lower.contains("pre_eol_info") || lower.contains("eol_info") -> {
                    reserve = decodePreEolHex(hexes.first())
                }
            }
        }

        return StorageHealthInfo(
            lifeTimeA = lifeA,
            lifeTimeB = lifeB,
            reserveState = reserve,
            rawProbe = probeOutput.trim(),
        )
    }

    private fun decodeLifeTimeHex(hex: String): String {
        val v = hex.removePrefix("0x").toIntOrNull(16) ?: return hex
        return when (v) {
            0x01 -> "0–10%"
            0x02 -> "10–20%"
            0x03 -> "20–30%"
            0x04 -> "30–40%"
            0x05 -> "40–50%"
            0x06 -> "50–60%"
            0x07 -> "60–70%"
            0x08 -> "70–80%"
            0x09 -> "80–90%"
            0x0A -> "90–100%"
            0x0B -> ">100%"
            else -> "н/д ($hex)"
        }
    }

    private fun decodePreEolHex(hex: String): EmmcReserveState {
        val v = hex.removePrefix("0x").toIntOrNull(16) ?: return EmmcReserveState.UNKNOWN
        return when (v) {
            0x01 -> EmmcReserveState.NORMAL
            0x02 -> EmmcReserveState.WARNING
            0x03 -> EmmcReserveState.CRITICAL
            else -> EmmcReserveState.UNKNOWN
        }
    }

    fun parseDuFolders(raw: String): List<FolderItem> {
        return raw.lineSequence()
            .mapNotNull { line ->
                val m = DU_LINE_REGEX.matchEntire(line.trim()) ?: return@mapNotNull null
                val kb = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val path = m.groupValues[2].trim().trimEnd('/')
                if (path.isEmpty()) return@mapNotNull null
                val name = path.substringAfterLast('/').ifEmpty { path }
                FolderItem(name = name, path = path, sizeBytes = kb * 1024L, isDirectory = true)
            }
            .sortedByDescending { it.sizeBytes }
            .toList()
    }

    fun parseLaunchTotalTime(raw: String): Long? {
        return TOTAL_TIME_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: WAIT_TIME_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    fun parseVoldTrim(raw: String): List<String> {
        return raw.lineSequence()
            .map { it.trim() }
            .filter {
                val l = it.lowercase()
                l.contains("trimmed") || l.contains("trim failed") || l.contains("starting trim") || l.contains("not supported")
            }
            .take(20)
            .toList()
    }

    fun parseCrashLog(raw: String, limit: Int = 25): List<CrashEntry> {
        val entries = mutableListOf<CrashEntry>()
        val lines = raw.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val match = CRASH_HEADER_REGEX.find(line)
            if (match != null) {
                val ts = match.groupValues[1]
                val proc = match.groupValues[2]
                val detail = lines.drop(i + 1)
                    .firstOrNull { it.contains("Exception") || it.contains("Error") || it.contains("signal ") || it.contains("ANR") }
                    ?.substringAfter("E AndroidRuntime:")
                    ?.substringAfter("F DEBUG")
                    ?.trim()
                    ?.take(180)
                    ?: line.substringAfter("Process:").trim().take(180)
                entries.add(CrashEntry(timestamp = ts, process = proc, summary = detail))
            }
            i++
        }
        return entries.reversed().take(limit)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> "%.2f ГБ".format(bytes / gb)
            bytes >= mb -> "%.1f МБ".format(bytes / mb)
            bytes >= kb -> "%.0f КБ".format(bytes / kb)
            else -> "$bytes Б"
        }
    }
}
