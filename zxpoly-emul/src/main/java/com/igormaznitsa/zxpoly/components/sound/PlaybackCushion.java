package com.igormaznitsa.zxpoly.components.sound;

import static java.lang.Math.max;
import static java.lang.Math.min;

final class PlaybackCushion {

  static final long FRAME_NANOS = 20_000_000L;
  static final int PREFILL_FRAMES = 3;
  static final int BUFFER_FRAMES = 6;
  private static final long REOPEN_BELOW_NANOS = FRAME_NANOS;

  private final long bufferNanos = BUFFER_FRAMES * FRAME_NANOS;
  private long queuedNanos;
  private long markNanos;
  private boolean running;

  void arm(final long nowNanos, final int prefilledFrames) {
    this.running = true;
    this.markNanos = nowNanos;
    this.queuedNanos = min(this.bufferNanos, prefilledFrames * FRAME_NANOS);
  }

  void stop() {
    this.running = false;
    this.queuedNanos = 0L;
  }

  boolean isRunning() {
    return this.running;
  }

  Step choose(final long nowNanos, final boolean frameReady) {
    if (!this.running) {
      return Step.REOPEN;
    }

    this.advance(nowNanos);

    if (this.queuedNanos < REOPEN_BELOW_NANOS) {
      return frameReady ? Step.REOPEN : Step.IDLE;
    }
    return frameReady ? Step.PLAY : Step.IDLE;
  }

  void commitFrame(final long nowNanos) {
    this.advance(nowNanos);
    if (!this.running) {
      return;
    }
    this.queuedNanos = min(this.bufferNanos, this.queuedNanos + FRAME_NANOS);
  }

  private void advance(final long nowNanos) {
    if (!this.running) {
      return;
    }

    final long elapsed = nowNanos - this.markNanos;
    if (elapsed <= 0L) {
      return;
    }
    this.markNanos = nowNanos;
    this.queuedNanos = max(0L, this.queuedNanos - elapsed);
  }

  enum Step {
    PLAY,
    REOPEN,
    IDLE
  }
}
