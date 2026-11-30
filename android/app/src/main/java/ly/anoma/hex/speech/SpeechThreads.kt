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

    /** The debug ratings standing in for the kernel's, or null (always null outside debug builds). */
    val debugRatings: List<Int?>? get() = capacityOverride?.takeIf { BuildConfig.DEBUG }
}
