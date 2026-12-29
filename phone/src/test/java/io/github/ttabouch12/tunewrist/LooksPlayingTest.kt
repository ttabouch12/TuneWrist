package io.github.ttabouch12.tunewrist

import android.support.v4.media.session.PlaybackStateCompat.STATE_NONE
import android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED
import android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING
import android.support.v4.media.session.PlaybackStateCompat.STATE_SKIPPING_TO_NEXT
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksPlayingTest {
    @Test fun songChangeIsNotAPause() {
        assertTrue(looksPlaying(STATE_PAUSED, 0, 200_000, holding = true))
        assertTrue(looksPlaying(STATE_PAUSED, 199_500, 200_000, holding = true))
        assertTrue(looksPlaying(STATE_NONE, 0, 0, holding = true))
        assertTrue(looksPlaying(STATE_SKIPPING_TO_NEXT, 0, 0, holding = false))
    }

    @Test fun realPauseShowsAtOnce() {
        assertFalse(looksPlaying(STATE_PAUSED, 2_900, 200_000, holding = true))
        assertFalse(looksPlaying(STATE_PAUSED, 0, 200_000, holding = false))
        assertTrue(looksPlaying(STATE_PLAYING, 2_900, 200_000, holding = false))
    }
}
