package dev.offlinescroll.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackReadinessTest {
    @Test fun audioWaitsForTheCurrentVideoFrame() {
        val gate = PlaybackReadiness()
        gate.attached = true
        val id = gate.begin()
        assertFalse(gate.canPlay)
        assertTrue(gate.rendered(id))
        assertTrue(gate.canPlay)
    }
    @Test fun obsoleteFirstFrameCannotStartTheNextVideo() {
        val gate = PlaybackReadiness()
        gate.attached = true
        val old = gate.begin()
        val current = gate.begin()
        assertFalse(gate.rendered(old))
        assertFalse(gate.canPlay)
        assertTrue(gate.rendered(current))
        assertTrue(gate.canPlay)
    }
    @Test fun pagingPausesWithoutLosingPlaybackIntent() {
        val gate = PlaybackReadiness()
        gate.attached = true; gate.rendered(gate.begin())
        gate.paging = true
        assertFalse(gate.canPlay)
        assertTrue(gate.wantsPlay)
        gate.paging = false
        assertTrue(gate.canPlay)
    }
    @Test fun detachedHostNeverPlaysAudio() {
        val gate = PlaybackReadiness()
        gate.attached = true
        val id = gate.begin(); gate.rendered(id)
        gate.invalidate()
        gate.rendered(id)
        assertFalse(gate.canPlay)
    }
    @Test fun userPauseSurvivesDraggingAndFrames() {
        val gate = PlaybackReadiness()
        gate.attached = true; gate.wantsPlay = false
        val id = gate.begin(); gate.rendered(id)
        gate.paging = true; gate.paging = false
        assertFalse(gate.canPlay)
    }
    @Test fun rapidSourceChangesOnlyAcceptTheLastFrame() {
        val gate = PlaybackReadiness()
        gate.attached = true
        val ids = List(100) { gate.begin() }
        ids.dropLast(1).reversed().forEach { assertFalse(gate.rendered(it)); assertFalse(gate.canPlay) }
        assertTrue(gate.rendered(ids.last()))
        assertTrue(gate.canPlay)
    }
    @Test fun portraitAndLandscapeUseTheSamePixelBudget() {
        assertTrue(VideoBudget.accepts(1080, 1920, true))
        assertTrue(VideoBudget.accepts(1920, 1080, true))
        assertTrue(VideoBudget.accepts(2160, 3840, false))
        assertTrue(VideoBudget.accepts(3840, 2160, false))
    }
    @Test fun oversizedVideoIsRejectedWithoutOverflow() {
        assertFalse(VideoBudget.accepts(1920, 1920, true))
        assertFalse(VideoBudget.accepts(3840, 3840, false))
        assertFalse(VideoBudget.accepts(Int.MAX_VALUE, Int.MAX_VALUE, false))
    }
}
