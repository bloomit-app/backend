package admin.metrics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Load of the server and of the API process.
 * /proc/loadavg, /proc/meminfo, /proc/stat and /proc/uptime are not isolated by Docker,
 * so read from the container they describe the whole VPS (Escapin included).
 */

@Serializable
data class HostSample(val at: Long, val cpuPercent: Double?, val load1: Double?, val memoryPercent: Double?, val heapMb: Double)

@Serializable
data class ServerSnapshot(
    val hostCpuPercent: Double?,
    val hostCores: Int?,
    val load1: Double?,
    val load5: Double?,
    val load15: Double?,
    val memoryTotalBytes: Long?,
    val memoryAvailableBytes: Long?,
    val swapTotalBytes: Long?,
    val swapFreeBytes: Long?,
    val hostUptimeSeconds: Long?,
    val diskTotalBytes: Long,
    val diskFreeBytes: Long,
    val containerMemoryBytes: Long?,
    val containerMemoryLimitBytes: Long?,
    val processCpuPercent: Double?,
    val containerCores: Int,
    val heapUsedBytes: Long,
    val heapMaxBytes: Long,
    val nonHeapUsedBytes: Long,
    val threads: Int,
    val gcCount: Long,
    val gcTimeMs: Long,
    val jvmUptimeSeconds: Long,
    val javaVersion: String,
    val history: List<HostSample>,
)

class HostMetrics {
    private val history = ConcurrentLinkedDeque<HostSample>()
    @Volatile private var lastCpu: Pair<Long, Long>? = null
    @Volatile private var hostCpuPercent: Double? = null

    /** One sample every 15 seconds, one hour kept */
    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching { sample() }
                delay(SAMPLE_MS)
            }
        }
    }

    fun snapshot(): ServerSnapshot {
        val load = readLoad()
        val memory = readMeminfo()
        val runtime = Runtime.getRuntime()
        val memoryBean = ManagementFactory.getMemoryMXBean()
        val gcs = ManagementFactory.getGarbageCollectorMXBeans()
        val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
        val root = File("/")
        return ServerSnapshot(
            hostCpuPercent = hostCpuPercent,
            hostCores = readHostCores(),
            load1 = load?.getOrNull(0),
            load5 = load?.getOrNull(1),
            load15 = load?.getOrNull(2),
            memoryTotalBytes = memory["MemTotal"],
            memoryAvailableBytes = memory["MemAvailable"],
            swapTotalBytes = memory["SwapTotal"],
            swapFreeBytes = memory["SwapFree"],
            hostUptimeSeconds = readText("/proc/uptime")?.substringBefore(' ')?.toDoubleOrNull()?.toLong(),
            diskTotalBytes = root.totalSpace,
            diskFreeBytes = root.usableSpace,
            containerMemoryBytes = readCgroupLong("/sys/fs/cgroup/memory.current", "/sys/fs/cgroup/memory/memory.usage_in_bytes"),
            containerMemoryLimitBytes = readCgroupLong("/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes")
                ?.takeIf { it < (1L shl 50) },
            processCpuPercent = os?.processCpuLoad?.takeIf { it >= 0 }?.times(100),
            containerCores = runtime.availableProcessors(),
            heapUsedBytes = memoryBean.heapMemoryUsage.used,
            heapMaxBytes = runtime.maxMemory(),
            nonHeapUsedBytes = memoryBean.nonHeapMemoryUsage.used,
            threads = ManagementFactory.getThreadMXBean().threadCount,
            gcCount = gcs.sumOf { it.collectionCount.coerceAtLeast(0) },
            gcTimeMs = gcs.sumOf { it.collectionTime.coerceAtLeast(0) },
            jvmUptimeSeconds = ManagementFactory.getRuntimeMXBean().uptime / 1_000,
            javaVersion = System.getProperty("java.version") ?: "?",
            history = history.toList(),
        )
    }

    private fun sample() {
        hostCpuPercent = readCpuPercent()
        val memory = readMeminfo()
        val total = memory["MemTotal"]
        val available = memory["MemAvailable"]
        val memoryPercent = if (total != null && available != null && total > 0) (total - available) * 100.0 / total else null
        history.addLast(
            HostSample(
                at = System.currentTimeMillis() / 1_000,
                cpuPercent = hostCpuPercent,
                load1 = readLoad()?.getOrNull(0),
                memoryPercent = memoryPercent,
                heapMb = ManagementFactory.getMemoryMXBean().heapMemoryUsage.used / 1_048_576.0,
            )
        )
        while (history.size > MAX_SAMPLES) history.pollFirst()
    }

    // Busy share of all CPUs since the previous sample, from the first line of /proc/stat
    private fun readCpuPercent(): Double? {
        val line = readText("/proc/stat")?.lineSequence()?.firstOrNull { it.startsWith("cpu ") } ?: return null
        val values = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (values.size < 5) return null
        val idle = values[3] + values[4]
        val total = values.take(8).sum()
        val previous = lastCpu
        lastCpu = total to idle
        if (previous == null) return null
        val deltaTotal = total - previous.first
        val deltaIdle = idle - previous.second
        return if (deltaTotal <= 0) null else ((deltaTotal - deltaIdle) * 100.0 / deltaTotal).coerceIn(0.0, 100.0)
    }

    private fun readLoad(): List<Double>? =
        readText("/proc/loadavg")?.split(' ')?.take(3)?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 3 }

    // Values of /proc/meminfo in bytes
    private fun readMeminfo(): Map<String, Long> {
        val text = readText("/proc/meminfo") ?: return emptyMap()
        return text.lineSequence().mapNotNull { line ->
            val name = line.substringBefore(':', "").trim()
            val kib = line.substringAfter(':', "").trim().substringBefore(' ').toLongOrNull()
            if (name.isEmpty() || kib == null) null else name to kib * 1_024
        }.toMap()
    }

    private fun readHostCores(): Int? =
        readText("/proc/cpuinfo")?.lineSequence()?.count { it.startsWith("processor") }?.takeIf { it > 0 }

    private fun readCgroupLong(vararg paths: String): Long? =
        paths.firstNotNullOfOrNull { readText(it)?.trim()?.toLongOrNull() }

    private fun readText(path: String): String? = try {
        File(path).takeIf { it.canRead() }?.readText()
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val SAMPLE_MS = 15_000L
        const val MAX_SAMPLES = 240
    }
}
