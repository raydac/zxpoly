package com.igormaznitsa.zxpoly.components.sound;

public final class SoundChannelLowPassFilter {

  public static final int LEVEL_MAX = 100;
  public static final int LEVEL_DEFAULT = 30;
  public static final float OFF = -1.0f;

  private static final float ALPHA_MILD = 0.25f;
  private static final float ALPHA_STRONG = 0.012f;
  private static final float SETTLED_DISTANCE = 1.0f / 256.0f;

  private final float alpha1;
  private final float alpha2;
  private final int channelIndex;
  private final boolean active;
  private float previousFilteredValue;

  public SoundChannelLowPassFilter(final int channelIndex, final float level) {
    this.channelIndex = channelIndex;
    if (level < 0.0f) {
      this.active = false;
      this.alpha1 = 0.0f;
      this.alpha2 = 0.0f;
    } else {
      this.active = true;
      this.alpha1 = Math.clamp(level, 0.0f, 1.0f);
      this.alpha2 = 1.0f - this.alpha1;
    }
    this.reset();
  }

  public static float alphaFromLevel(final int level) {
    final float strength = Math.clamp(level, 0, LEVEL_MAX) / (float) LEVEL_MAX;
    return (float) (ALPHA_MILD * Math.pow(ALPHA_STRONG / (double) ALPHA_MILD, strength));
  }

  private static int toSample(final float value) {
    return (int) (value + 0.5d);
  }

  public boolean isActive() {
    return this.active;
  }

  public int getChannelIndex() {
    return this.channelIndex;
  }

  public boolean isSettledAt(final int level) {
    return !this.active || this.previousFilteredValue == level;
  }

  public void reset() {
    this.previousFilteredValue = 0.0f;
  }

  public int update(final int spentTiStates, final int nextLevel) {
    if (this.isSettledAt(nextLevel)) {
      return nextLevel;
    }
    if (spentTiStates <= 0) {
      return toSample(this.previousFilteredValue);
    }

    final float filteredValue =
        this.alpha1 * (float) nextLevel + this.alpha2 * this.previousFilteredValue;
    // A tail left to decay forever turns denormal, and the FPU then needs far longer per step.
    this.previousFilteredValue =
        Math.abs(filteredValue - nextLevel) < SETTLED_DISTANCE ? nextLevel : filteredValue;
    return toSample(this.previousFilteredValue);
  }

}
