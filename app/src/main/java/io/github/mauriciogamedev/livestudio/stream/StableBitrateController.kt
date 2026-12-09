package io.github.mauriciogamedev.livestudio.stream

import com.pedro.common.StreamingStatsReport
import com.pedro.common.Throughput

/**
 * Hysteresis-based RTMP bitrate control.
 *
 * Short queue spikes do not immediately force the video bitrate down. Sustained
 * congestion reduces bitrate in measured steps; stable delivery gradually restores
 * quality without waiting for a long fixed ceiling timeout.
 */
class StableBitrateController(
    private val minimumVideoBitrateBps: Int,
    private val maximumVideoBitrateBps: Int,
    initialVideoBitrateBps: Int
) {
    var targetVideoBitrateBps: Int = initialVideoBitrateBps.coerceIn(
        minimumVideoBitrateBps,
        maximumVideoBitrateBps
    )
        private set

    private var congestedSamples = 0
    private var healthySamples = 0
    private var cooldownSamples = 0

    init {
        require(minimumVideoBitrateBps > 0)
        require(maximumVideoBitrateBps >= minimumVideoBitrateBps)
    }

    /**
     * @param newlyDroppedFrames number of audio/video packets newly dropped since the last sample.
     * @return a new video bitrate only when the encoder target should change.
     */
    fun onStats(report: StreamingStatsReport, newlyDroppedFrames: Long = 0L): Int? {
        val queueDelayMs = if (report.smoothedBitrate > 0L) {
            report.queueBytesOut * 8_000L / report.smoothedBitrate
        } else {
            0L
        }
        val hardCongestion = newlyDroppedFrames > 0L ||
            report.queueCongestionPercent >= HARD_QUEUE_PERCENT ||
            queueDelayMs >= HARD_QUEUE_DELAY_MS
        val softCongestion = report.throughput == Throughput.INSUFFICIENT ||
            report.queueCongestionPercent >= SOFT_QUEUE_PERCENT ||
            queueDelayMs >= SOFT_QUEUE_DELAY_MS

        if (hardCongestion || softCongestion) {
            healthySamples = 0
            if (cooldownSamples > 0) {
                cooldownSamples--
                congestedSamples = 0
                return null
            }

            if (hardCongestion) {
                congestedSamples = 0
            } else {
                congestedSamples++
                if (congestedSamples < REQUIRED_BAD_SAMPLES) return null
                congestedSamples = 0
            }

            val reduction = if (hardCongestion) HARD_REDUCTION else SOFT_REDUCTION
            val next = (targetVideoBitrateBps * (1f - reduction))
                .toInt()
                .coerceAtLeast(minimumVideoBitrateBps)
            cooldownSamples = REDUCTION_COOLDOWN_SAMPLES
            if (next == targetVideoBitrateBps) return null
            targetVideoBitrateBps = next
            return targetVideoBitrateBps
        }

        congestedSamples = 0
        if (cooldownSamples > 0) {
            cooldownSamples--
            return null
        }

        healthySamples++
        if (healthySamples < REQUIRED_HEALTHY_SAMPLES) return null
        healthySamples = 0

        val recoveryStep = maxOf(MIN_RECOVERY_STEP_BPS, (targetVideoBitrateBps * RECOVERY_STEP).toInt())
        val next = (targetVideoBitrateBps + recoveryStep).coerceAtMost(maximumVideoBitrateBps)
        if (next == targetVideoBitrateBps) return null
        targetVideoBitrateBps = next
        cooldownSamples = RECOVERY_COOLDOWN_SAMPLES
        return targetVideoBitrateBps
    }

    companion object {
        private const val HARD_QUEUE_PERCENT = 90f
        private const val SOFT_QUEUE_PERCENT = 75f
        private const val HARD_QUEUE_DELAY_MS = 1_500L
        private const val SOFT_QUEUE_DELAY_MS = 500L
        private const val HARD_REDUCTION = 0.18f
        private const val SOFT_REDUCTION = 0.12f
        private const val REQUIRED_BAD_SAMPLES = 2
        private const val REQUIRED_HEALTHY_SAMPLES = 8
        private const val REDUCTION_COOLDOWN_SAMPLES = 4
        private const val RECOVERY_COOLDOWN_SAMPLES = 4
        private const val RECOVERY_STEP = 0.05f
        private const val MIN_RECOVERY_STEP_BPS = 75_000
    }
}
