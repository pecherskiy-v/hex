package ly.anoma.hex.speech

import ly.anoma.hex.BuildConfig
import java.io.File

/** How many threads dictation decodes on: one per fast core, at most four. A core is fast with at least half the
 * strongest core's capacity as the kernel rates it (cpu_capacity: 2 of 8 on a Snapdragon 695, all 8 on an 8 Elite);
 * unrated cores (an emulator's) all count. The work is split evenly, so a slow core holds up the rest. */
internal object SpeechThreads {
    /** Debug builds only: core ratings that stand in for the kernel's, so an emulator (which rates none) can take the
     * pinned branch once. MainActivity sets it from `--es cpu_capacity 300,300,1024,1024` before anything reads them. */
    @Volatile var capacityOverride: List<Int?>? = null

    /** The kernel's cpu_capacity for each core, or null for one it doesn't rate (an emulator's). */
    private val capacities: List<Int?> by lazy {
        capacityOverride?.takeIf { BuildConfig.DEBUG } ?: (0 until Runtime.getRuntime().availableProcessors()).map {
            runCatching { File("/sys/devices/system/cpu/cpu$it/cpu_capacity").readText().trim().toInt() }.getOrNull()
        }
    }

    val threads: Int by lazy {
        val rated = capacities.filterNotNull()
        val fast = if (rated.size == capacities.size && rated.max() > 0) rated.count { it * 2 >= rated.max() } else capacities.size
        fast.coerceIn(1, 4)
    }

    /** Where a whisper.cpp decode's pool is kept: one bit per fast core ([fastCoreMask]), for Whisper.threadPool. */
    val poolMask: Long by lazy { fastCoreMask(capacities) }

    /** The debug ratings standing in for the kernel's, or null (always null outside debug builds). */
    val debugRatings: List<Int?>? get() = capacityOverride?.takeIf { BuildConfig.DEBUG }
}

/** One bit per core the kernel rates at least half as strong as the strongest (cpu_capacity), the rule [SpeechThreads.threads]
 * counts: a decode then runs its workers, and itself, on those cores instead of landing on slow ones. 0, no restriction,
 * when a core is unrated, when none has a positive rating, or when every core counts as fast (an 8 Elite: the rule can't
 * tell them apart). Cores past 63 can't be named. */
internal fun fastCoreMask(capacities: List<Int?>): Long {
    if (capacities.isEmpty() || capacities.size > 64) return 0
    val rated = capacities.map { it ?: return 0 }
    val top = rated.max()
    if (top <= 0) return 0
    val fast = rated.withIndex().filter { (_, capacity) -> capacity * 2 >= top }
    if (fast.size == rated.size) return 0
    return fast.fold(0L) { mask, (core, _) -> mask or (1L shl core) }
}
