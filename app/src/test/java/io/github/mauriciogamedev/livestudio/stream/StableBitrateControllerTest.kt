package io.github.mauriciogamedev.livestudio.stream

import com.pedro.common.StreamingStatsReport
import com.pedro.common.Throughput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StableBitrateControllerTest {

    @Test
    fun oneTransientCongestionSampleDoesNotReduceBitrate() {
        val controller = controller()
        assertNull(controller.onStats(report(throughput = Throughput.INSUFFICIENT)))
        assertNull(controller.onStats(report(throughput = Throughput.SUFFICIENT)))
        assertEquals(3_800_000, controller.targetVideoBitrateBps)
    }

    @Test
    fun sustainedCongestionReducesBitrateInAControlledStep() {
        val controller = controller()
        assertNull(controller.onStats(report(throughput = Throughput.INSUFFICIENT)))
        val changed = controller.onStats(report(throughput = Throughput.INSUFFICIENT))
        assertEquals(3_344_000, changed)
        assertEquals(3_344_000, controller.targetVideoBitrateBps)
    }

    @Test
    fun aDroppedFrameTriggersAControlledHardReduction() {
        val controller = controller()
        val changed = controller.onStats(
            report(throughput = Throughput.SUFFICIENT),
            newlyDroppedFrames = 1L
        )
        assertEquals(3_116_000, changed)
    }

    @Test
    fun healthyLinkRecoversGraduallyWithoutExceedingMaximum() {
        val controller = controller()
        controller.onStats(report(throughput = Throughput.INSUFFICIENT))
        controller.onStats(report(throughput = Throughput.INSUFFICIENT))
        val reduced = controller.targetVideoBitrateBps

        repeat(40) {
            controller.onStats(report(throughput = Throughput.SUFFICIENT))
        }

        assertTrue(controller.targetVideoBitrateBps > reduced)
        assertTrue(controller.targetVideoBitrateBps <= 4_500_000)
    }

    @Test
    fun bitrateNeverFallsBelowConfiguredFloor() {
        val controller = StableBitrateController(
            minimumVideoBitrateBps = 1_600_000,
            maximumVideoBitrateBps = 4_500_000,
            initialVideoBitrateBps = 3_800_000
        )
        repeat(100) {
            controller.onStats(
                report(queuePercent = 99f, throughput = Throughput.INSUFFICIENT),
                newlyDroppedFrames = 1L
            )
        }
        assertEquals(1_600_000, controller.targetVideoBitrateBps)
    }

    private fun controller() = StableBitrateController(
        minimumVideoBitrateBps = 1_600_000,
        maximumVideoBitrateBps = 4_500_000,
        initialVideoBitrateBps = 3_800_000
    )

    private fun report(
        queueBytes: Long = 0L,
        queuePercent: Float = 0f,
        throughput: Throughput = Throughput.SUFFICIENT
    ) = StreamingStatsReport(
        bytesOutPerSecond = 475_000L,
        queueBytesOut = queueBytes,
        totalBytesOut = 0L,
        queueCongestionPercent = queuePercent,
        throughput = throughput,
        bitrate = 3_800_000L,
        smoothedBitrate = 3_800_000L
    )
}
