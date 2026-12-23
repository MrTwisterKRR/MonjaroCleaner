package com.monjaro.accelerator.core

object DexoptParser {
    private val PACKAGE_HEADER_REGEX = Regex("^\\s*\\[([a-zA-Z0-9._]+)]\\s*$")
    private val STATUS_BRACKET_REGEX = Regex("\\[status=([^\\]]+)]", RegexOption.IGNORE_CASE)
    private val REASON_BRACKET_REGEX = Regex("\\[reason=([^\\]]+)]", RegexOption.IGNORE_CASE)
    private val STATUS_KV_REGEX = Regex("status=([a-zA-Z0-9_-]+)", RegexOption.IGNORE_CASE)
    private val REASON_KV_REGEX = Regex("reason=([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
    private val ABI_LINE_REGEX = Regex("^\\s*([a-zA-Z0-9_-]+):\\s*(.+)$")

    fun parseBulkDexopt(raw: String): Map<String, DexoptInfo> {
        val result = LinkedHashMap<String, DexoptInfo>()
        var currentPkg: String? = null
        var currentLines = mutableListOf<String>()

        fun flush() {
            val pkg = currentPkg ?: return
            if (currentLines.isNotEmpty()) {
                val parsed = parsePackageBlock(pkg, currentLines)
                if (parsed.status != DexoptStatus.UNKNOWN) {
                    result[pkg] = parsed
                }
            }
            currentLines = mutableListOf()
        }

        for (line in raw.lineSequence()) {
            val headerMatch = PACKAGE_HEADER_REGEX.matchEntire(line)
            if (headerMatch != null) {
                flush()
                currentPkg = headerMatch.groupValues[1]
            } else if (currentPkg != null) {
                currentLines.add(line)
            }
        }
        flush()
        return result
    }

    fun parseSinglePackage(raw: String, packageName: String): DexoptInfo {
        val lines = raw.lines()
        val dexoptHeaderIdx = lines.indexOfFirst {
            it.trim().startsWith("Dexopt state:", ignoreCase = true)
        }

        val relevantLines = if (dexoptHeaderIdx >= 0) {
            val end = lines.drop(dexoptHeaderIdx + 1)
                .indexOfFirst { line ->
                    val trimmed = line.trim()
                    trimmed.isNotEmpty() &&
                        !line.startsWith(" ") &&
                        !line.startsWith("\t") &&
                        trimmed.endsWith(":")
                }
            if (end >= 0) {
                lines.subList(dexoptHeaderIdx, dexoptHeaderIdx + 1 + end)
            } else {
                lines.subList(dexoptHeaderIdx, minOf(lines.size, dexoptHeaderIdx + 30))
            }
        } else {
            // Handles already-grepped `dumpsys package <pkg> | grep -i -A 3 Dexopt`
            lines.filter { it.isNotBlank() }.take(20)
        }

        if (relevantLines.isEmpty()) {
            return DexoptInfo(
                packageName = packageName,
                status = DexoptStatus.UNKNOWN,
                rawFilter = null,
                reason = null,
                abi = null,
                rawSnippet = "",
            )
        }

        return parsePackageBlock(packageName, relevantLines)
    }

    fun parseAllFilters(raw: String): List<String> {
        val lines = raw.lines()
        val start = lines.indexOfFirst { it.trim().startsWith("Dexopt state:", ignoreCase = true) }
        if (start < 0) return emptyList()
        return lines.drop(start + 1).takeWhile { it.isBlank() || it.startsWith(" ") || it.startsWith("\t") }
            .mapNotNull { STATUS_BRACKET_REGEX.find(it)?.groupValues?.getOrNull(1) ?: STATUS_KV_REGEX.find(it)?.groupValues?.getOrNull(1) }
    }

    fun isDex2OatRunning(psOutput: String): Boolean {
        return psOutput.lineSequence().any { line ->
            val lower = line.lowercase()
            (lower.contains("dex2oat") || lower.contains("dex2oat32") || lower.contains("dex2oat64")) &&
                !lower.contains("grep")
        }
    }

    fun mapFilterToStatus(rawFilter: String?): DexoptStatus {
        return when (rawFilter?.trim()?.lowercase()) {
            "speed", "everything", "everything-profile" -> DexoptStatus.SPEED
            "speed-profile" -> DexoptStatus.SPEED_PROFILE
            "quicken", "verify", "extract", "space", "space-profile" -> DexoptStatus.STANDARD
            "run-from-apk", "assume-verified", "uncompiled", "error", "unknown" -> DexoptStatus.NOT_COMPILED
            null, "" -> DexoptStatus.UNKNOWN
            else -> DexoptStatus.STANDARD
        }
    }

    private fun parsePackageBlock(packageName: String, lines: List<String>): DexoptInfo {
        data class Candidate(
            val abi: String?,
            val filter: String,
            val reason: String?,
            val isPrimary: Boolean,
            val priority: Int,
        )

        val candidates = mutableListOf<Candidate>()

        for (line in lines) {
            val status = STATUS_BRACKET_REGEX.find(line)?.groupValues?.getOrNull(1)
                ?: STATUS_KV_REGEX.find(line)?.groupValues?.getOrNull(1)
                ?: continue

            val reason = REASON_BRACKET_REGEX.find(line)?.groupValues?.getOrNull(1)
                ?: REASON_KV_REGEX.find(line)?.groupValues?.getOrNull(1)

            val abiMatch = ABI_LINE_REGEX.matchEntire(line)
            val abi = abiMatch?.groupValues?.getOrNull(1)
                ?.takeUnless { it.equals("status", ignoreCase = true) }

            val isPrimary = line.contains("[primary-abi]", ignoreCase = true)
            val priority = when {
                isPrimary -> 0
                abi?.contains("arm64", ignoreCase = true) == true -> 1
                abi?.contains("arm", ignoreCase = true) == true -> 2
                else -> 3
            }

            candidates.add(Candidate(abi, status.trim(), reason?.trim(), isPrimary, priority))
        }

        val best = candidates.minByOrNull { it.priority }
        val snippet = lines.joinToString("\n") { it.trimEnd() }.trim().take(600)

        return if (best != null) {
            DexoptInfo(
                packageName = packageName,
                status = mapFilterToStatus(best.filter),
                rawFilter = best.filter,
                reason = best.reason,
                abi = best.abi,
                rawSnippet = snippet,
            )
        } else {
            DexoptInfo(
                packageName = packageName,
                status = DexoptStatus.UNKNOWN,
                rawFilter = null,
                reason = null,
                abi = null,
                rawSnippet = snippet,
            )
        }
    }
}
