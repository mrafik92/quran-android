package io.github.mrafik92.quran

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A player that never plays, for tests of screens that only need one to exist. */
class IdlePlayer : RecitationPlayer {
    override val state: StateFlow<PlayerState> = MutableStateFlow(PlayerState())
    override fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) {}
    override fun pause() {}
    override fun resume() {}
    override fun previousAyah() {}
    override fun nextAyah() {}
    override fun stop() {}
    override fun switchReciter(reciter: Reciter) {}
    override fun setSpeed(speed: Float) {}
    override fun retry() {}
}
