
package com.monjaro.accelerator.core

import org.junit.Assert.*
import org.junit.Test

class CpuProcessSamplerTest {
    private fun stat(pid: Int, name: String, utime: Long, stime: Long, start: Long, rss: Long): String {
        val fields = MutableList(22) { "0" }
        fields[0] = "S"; fields[11] = utime.toString(); fields[12] = stime.toString()
        fields[19] = start.toString(); fields[21] = rss.toString()
        return "$pid ($name) " + fields.joinToString(" ")
    }
    @Test fun eightCorePercentageAndPidReuse() {
        val before = CpuProcessSampler.parse(listOf(stat(1,"dex2oat)a",10,10,7,256),stat(2,"old",10,0,8,2)).joinToString("\n"),4096)
        val after = CpuProcessSampler.parse(listOf(stat(1,"dex2oat)a",141,20,7,256),stat(2,"new",1000,0,9,2)).joinToString("\n"),4096)
        val result = CpuProcessSampler.compute(before,after,800)
        assertEquals(1,result.size)
        assertEquals(17.625f,result[0].cpuPercent,.001f)
        assertEquals(1048576L,result[0].rssBytes)
        assertEquals("dex2oat)a",result[0].name)
    }
    @Test fun noDeltaAndMalformedDataAreNotReportedAsProcesses() {
        assertTrue(CpuProcessSampler.parse("denied\n__END__",4096).isEmpty())
        assertTrue(CpuProcessSampler.compute(emptyMap(), emptyMap(),0).isEmpty())
    }
    @Test fun dexoptAllSplitsAndAbisMustBeVisible() {
        val output = "Dexopt state:\n  [ru.test]\n    path: /data/app/base.apk\n      arm64: [status=speed] [reason=cmdline]\n    path: /data/app/split.apk\n      arm64: [status=run-from-apk] [reason=unknown]\nOther:\n  status=ignored"
        assertEquals(listOf("speed","run-from-apk"),DexoptParser.parseAllFilters(output))
    }
}
