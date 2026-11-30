package com.igormaznitsa.zxpoly.components;

public enum BoardMode {
  ZXPOLY(4),
  ZX128(1),
  SPEC256(1);

  private final int activeCpuCount;

  BoardMode(final int activeCpuCount) {
    this.activeCpuCount = activeCpuCount;
  }

  public int getActiveCpuCount() {
    return this.activeCpuCount;
  }
}
