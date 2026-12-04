package com.igormaznitsa.zxpoly.components.video.timings;

public enum TimingProfile {
  SPECTRUM48(
          3_500_000,
      14_336,
      32,
          16,
          8,
          56,
          56,
          128,
          24,
          24,
          24,
          24,
      new int[] {6, 5, 4, 3, 2, 1, 0, 0},
      4,
      4,
      false
  ),
  SPECTRUM128(
          3_546_900,
      14_362,
          36,
          16,
          8,
          55,
          56,
          128,
          24,
          24,
      28,
      24,
      new int[] {6, 5, 4, 3, 2, 1, 0, 0},
      4,
      4,
      true
  ),
  PENTAGON128(
          3_500_000,
      17_988,
          36,
          16,
          16,
          64,
          48,
          128,
          36,
          16,
          16,
          28,
      new int[] {0, 0, 0, 0, 0, 0, 0, 0},
      1,
      1,
      false
  );

  private static final int ZX_SCREEN_LINES = 192;
  public final int tstatesUlaPhase;
  public final int tstatesInt;
  public final int tstatesNmi;
  public final int clockFreq;
  public final int tstatesFrame;
  public final int scanLines;
  public final int tstatesPerLine;
  public final int tstatesStartScreen;
  public final int tstatesPerVideo;
  public final int tstatesPerBorderLeft;
  public final int tstatesPerBorderRight;
  public final int tstatesPerHSync;
  public final int tstatesPerHBlank;
  public final int linesBorderTop;
  public final int linesBorderBottom;
  public final int linesPerVSync;
  public final int doubleTstatesScreenWidth;
  public final int tstatesFirstPaperTact;
  public final int tstatesFirstPaperLine;
  public final int displayRows;
  public final int borderHoldTstates;
  public final int borderOutDelay;
  public final boolean evenM1;
  private final int[] contention;
  private final int[] contentionByCpuT;
  private final int[] borderRasterByCpuT;

  TimingProfile(
          final int clockFreq,
          final int tstatesIntToPaper,
          final int tstatesInt,
          final int tstatesNmi,
          final int linesVsync,
          final int linesBorderTop,
          final int linesBorderBottom,
          final int tstatesPerVideo,
          final int tstatesPerBorderLeft,
          final int tstatesPerHSync,
          final int tstatesPerHBlank,
          final int tstatesPerBorderRight,
          final int[] contention,
          final int borderHoldTstates,
          final int borderOutDelay,
          final boolean evenM1
  ) {
    this.tstatesNmi = tstatesNmi;
    this.tstatesInt = tstatesInt;
    this.clockFreq = clockFreq;
    this.contention = contention;
    this.borderHoldTstates = borderHoldTstates;
    this.borderOutDelay = borderOutDelay;
    this.evenM1 = evenM1;

    this.linesPerVSync = linesVsync;
    this.scanLines = linesVsync + linesBorderTop + ZX_SCREEN_LINES + linesBorderBottom;
    this.tstatesPerLine = tstatesPerVideo + tstatesPerBorderLeft + tstatesPerHSync + tstatesPerHBlank + tstatesPerBorderRight;
    this.tstatesFrame = this.tstatesPerLine * this.scanLines;

    this.tstatesPerVideo = tstatesPerVideo;
    this.tstatesPerHSync = tstatesPerHSync;
    this.tstatesPerHBlank = tstatesPerHBlank;
    this.tstatesPerBorderLeft = tstatesPerBorderLeft;
    this.tstatesPerBorderRight = tstatesPerBorderRight;
    this.linesBorderBottom = linesBorderBottom;
    this.linesBorderTop = linesBorderTop;

    this.doubleTstatesScreenWidth = (this.tstatesPerBorderLeft + this.tstatesPerVideo + this.tstatesPerBorderRight) << 1;
    this.displayRows = this.linesBorderTop + ZX_SCREEN_LINES + this.linesBorderBottom;
    this.tstatesFirstPaperTact = this.tstatesPerHBlank + this.tstatesPerHSync + this.tstatesPerBorderLeft;
    this.tstatesFirstPaperLine = this.linesPerVSync + this.linesBorderTop;

    final int ulaFirstPaper =
        this.tstatesPerLine * this.tstatesFirstPaperLine + this.tstatesFirstPaperTact;
    this.tstatesStartScreen = tstatesIntToPaper;
    this.tstatesUlaPhase = Math.floorMod(ulaFirstPaper - tstatesIntToPaper, this.tstatesFrame);

    this.contentionByCpuT = new int[this.tstatesFrame];
    this.borderRasterByCpuT = new int[this.tstatesFrame];
    for (int cpuT = 0; cpuT < this.tstatesFrame; cpuT++) {
      this.contentionByCpuT[cpuT] = this.makeContention(cpuT);
      this.borderRasterByCpuT[cpuT] = Math.floorMod(cpuT + this.tstatesUlaPhase, this.tstatesFrame);
    }
  }

  private static int calcAddressAttribute(int sx, int sy) {
    sx >>= 2;
    var ap = sx | ((sy >> 3) << 5);
    return 6144 + ap;
  }

  private static int calcAddressPixelSource(int sx, int sy) {
    sx >>= 2;
    var vp = sx | (sy << 5);
    return (vp & 0x181F) | ((vp & 0x0700) >> 3) | ((vp & 0x00E0) << 3);
  }

  public int toRasterTstate(final int cpuTstate) {
    return Math.floorMod(cpuTstate + this.tstatesUlaPhase, this.tstatesFrame);
  }

  public int toBorderRasterTstate(final int cpuTstate) {
    return cpuTstate >= 0 && cpuTstate < this.tstatesFrame
        ? this.borderRasterByCpuT[cpuTstate]
        : this.toRasterTstate(cpuTstate);
  }

  public int paperByteCpuT(final int byteIndex) {
    return this.tstatesStartScreen
        + (byteIndex >>> 5) * this.tstatesPerLine
        + ((byteIndex & 31) << 2);
  }

  public int borderVisibleCpuT(final int writeCpuT) {
    final int changed = writeCpuT + this.borderOutDelay;
    if (this.borderHoldTstates <= 1) {
      return changed;
    }
    final int raster = this.toRasterTstate(changed);
    final int adjusted = Math.floorMod(raster - (this.borderHoldTstates - 1), this.tstatesFrame);
    final int aligned = adjusted - Math.floorMod(adjusted, this.borderHoldTstates);
    return changed - Math.floorMod(raster - aligned, this.tstatesFrame);
  }

  public UlaTact[] makeUlaFrame() {
    final UlaTact[] result = new UlaTact[this.tstatesFrame];

    for (int cpuT = 0; cpuT < this.tstatesFrame; cpuT++) {
      final int rasterT = this.toRasterTstate(cpuT);
      result[cpuT] = this.makeTact(
          cpuT,
          rasterT / this.tstatesPerLine,
          rasterT % this.tstatesPerLine);
    }

    return result;
  }

  private int makeContention(final int cpuT) {
    final int shifted = Math.floorMod(cpuT + 1 + this.tstatesUlaPhase, this.tstatesFrame);
    final int line = shifted / this.tstatesPerLine;
    final int pix = shifted % this.tstatesPerLine;

    if (line < this.tstatesFirstPaperLine || line >= (this.tstatesFirstPaperLine + ZX_SCREEN_LINES)) {
      return 0;
    }

    final int scrPix = pix - this.tstatesFirstPaperTact;
    if (scrPix < 0 || scrPix >= this.tstatesPerVideo) {
      return 0;
    }

    return this.contention[scrPix % 8];
  }

  public static boolean isContendedAddress(final int address, final int port7FFD) {
    final int pageStart = address & 0xC000;
    return pageStart == 0x4000 || (pageStart == 0xC000 && (port7FFD & 1) != 0);
  }

  public static boolean isUlaPort(final int port) {
    return (port & 1) == 0;
  }

  public int contentionAt(final int cpuTstate) {
    return cpuTstate >= 0 && cpuTstate < this.tstatesFrame ? this.contentionByCpuT[cpuTstate] : 0;
  }

  public int memoryContentionDelay(final int port7FFD, final int address, final int accessTstate) {
    return isContendedAddress(address, port7FFD) ? this.contentionAt(accessTstate) : 0;
  }

  public int floatingBusTstate(final int accessTstate) {
    // The ULA sees /IORQ one T-state after the I/O cycle starts.
    return Math.floorMod(accessTstate + 1, this.tstatesFrame);
  }

  public int contendPort(final int port7FFD, final int port, final int accessTstate) {
    int cpuTact = accessTstate;
    final int frame = this.tstatesFrame;

    if (isContendedAddress(port, port7FFD)) {
      cpuTact += this.contentionAt(accessTstate);
    }

    int ft = Math.floorMod(cpuTact + 1, frame);

    if (isUlaPort(port)) {
      cpuTact += this.contentionAt(ft);
    } else if (isContendedAddress(port, port7FFD)) {
      cpuTact += this.contentionAt(ft);
      ft = Math.floorMod(ft + this.contentionAt(ft) + 1, frame);
      cpuTact += this.contentionAt(ft);
      ft = Math.floorMod(ft + this.contentionAt(ft) + 1, frame);
      cpuTact += this.contentionAt(ft);
    }

    return cpuTact - accessTstate;
  }

  public BorderBlit alignBorderToPaper(
      final int paperX,
      final int paperY,
      final int paperWidth,
      final int paperHeight
  ) {
    final double tactWidth = (double) paperWidth / this.tstatesPerVideo;
    final double lineHeight = (double) paperHeight / ZX_SCREEN_LINES;

    return new BorderBlit(
        paperX - (int) Math.round(this.tstatesFirstPaperTact * tactWidth),
        paperY - (int) Math.round(this.tstatesFirstPaperLine * lineHeight),
        (int) Math.round(this.tstatesPerLine * tactWidth),
        (int) Math.round(this.scanLines * lineHeight),
        paperX - (int) Math.round(this.tstatesPerBorderLeft * tactWidth),
        paperY - (int) Math.round(this.linesBorderTop * lineHeight),
        (int) Math.round(
            (this.tstatesPerBorderLeft + this.tstatesPerVideo + this.tstatesPerBorderRight) *
                tactWidth),
        (int) Math.round(
            (this.linesBorderTop + ZX_SCREEN_LINES + this.linesBorderBottom) * lineHeight));
  }

  private UlaTact makeTact(final int item, final int line, final int pix) {
    int pitchWidth = this.doubleTstatesScreenWidth;

    int scrPix = pix - this.tstatesFirstPaperTact;
    int scrLin = line - this.tstatesFirstPaperLine;

    int resultUlaAction = UlaTact.TYPE_NONE;
    int resultUlaAddressAttribute = 0;
    int resultUlaAddressPixel = 0;
    int resultLineOffset = 0;

    if ((line >= (this.tstatesFirstPaperLine - this.linesBorderTop)) && (line < (this.tstatesFirstPaperLine + ZX_SCREEN_LINES + this.linesBorderBottom)) &&
            (pix >= (this.tstatesFirstPaperTact - this.tstatesPerBorderLeft)) && (pix < (this.tstatesFirstPaperTact + this.tstatesPerVideo + this.tstatesPerBorderRight))) {
      // visibleArea (vertical)
      if ((line >= this.tstatesFirstPaperLine) && (line < (this.tstatesFirstPaperLine + ZX_SCREEN_LINES)) &&
              (pix >= this.tstatesFirstPaperTact) && (pix < (this.tstatesFirstPaperTact + this.tstatesPerVideo))) {
        // pixel area
        switch (scrPix & 7) {
          case 0:
            resultUlaAction = UlaTact.TYPE_SHIFT1_AND_FETCH_B2;   // shift 1 + fetch B2
            // +4 = prefetch!
            resultUlaAddressPixel = calcAddressPixelSource(scrPix + 4, scrLin);
            break;
          case 1:
            resultUlaAction = UlaTact.TYPE_SHIFT1_AND_FETCH_A2;   // shift 1 + fetch A2
            // +3 = prefetch!
            resultUlaAddressAttribute = calcAddressAttribute(scrPix + 3, scrLin);
            break;
          case 2:
            resultUlaAction = UlaTact.TYPE_SHIFT1;   // shift 1
            break;
          case 3:
            resultUlaAction = UlaTact.TYPE_SHIFT1_LAST;   // shift 1 (last)
            break;
          case 4:
          case 5:
            resultUlaAction = UlaTact.TYPE_SHIFT2;   // shift 2
            break;
          case 6:
            if (pix < (this.tstatesFirstPaperTact + this.tstatesPerVideo - 2)) {
              resultUlaAction = UlaTact.TYPE_SHIFT2_AND_FETCH_B1;   // shift 2 + fetch B2
            } else {
              resultUlaAction = UlaTact.TYPE_SHIFT2;             // shift 2
            }

            // +2 = prefetch!
            resultUlaAddressPixel = calcAddressPixelSource(scrPix + 2, scrLin);
            break;
          case 7:
            if (pix < (this.tstatesFirstPaperTact + this.tstatesPerVideo - 2)) {
              //???
              resultUlaAction = UlaTact.TYPE_SHIFT2_AND_FETCH_A1;   // shift 2 + fetch A2
            } else {
              resultUlaAction = UlaTact.TYPE_SHIFT2;             // shift 2
            }

            // +1 = prefetch!
            resultUlaAddressAttribute = calcAddressAttribute(scrPix + 1, scrLin);
            break;
        }
      } else if ((line >= this.tstatesFirstPaperLine) && (line < (this.tstatesFirstPaperLine + ZX_SCREEN_LINES)) &&
              (pix == (this.tstatesFirstPaperTact - 2)))  // border & fetch B1
      {
        resultUlaAction = UlaTact.TYPE_BORDER_FETCH_B1; // border & fetch B1
        // +2 = prefetch!
        resultUlaAddressPixel = calcAddressPixelSource(scrPix + 2, scrLin);
      } else if ((line >= this.tstatesFirstPaperLine) && (line < (this.tstatesFirstPaperLine + ZX_SCREEN_LINES)) &&
              (pix == (this.tstatesFirstPaperTact - 1)))  // border & fetch A1
      {
        resultUlaAction = UlaTact.TYPE_BORDER_FETCH_A1; // border & fetch A1
        // +1 = prefetch!
        resultUlaAddressAttribute = calcAddressAttribute(scrPix + 1, scrLin);
      } else {
        resultUlaAction = UlaTact.TYPE_BORDER; // border
      }

      int wy = line - (this.tstatesFirstPaperLine - this.linesBorderTop);
      int wx = (pix - (this.tstatesFirstPaperTact - this.tstatesPerBorderLeft)) * 2;
      resultLineOffset = wy * pitchWidth + wx;
    }
    return new UlaTact(
            resultUlaAction,
            resultLineOffset,
            resultUlaAddressPixel,
            resultUlaAddressAttribute,
        this.contentionByCpuT[item]);
  }

  public static class UlaTact {
    public static final int TYPE_NONE = 0;
    public static final int TYPE_BORDER = 1;
    public static final int TYPE_BORDER_FETCH_B1 = 2;
    public static final int TYPE_BORDER_FETCH_A1 = 3;
    public static final int TYPE_SHIFT1 = 4;
    public static final int TYPE_SHIFT1_AND_FETCH_B2 = 5;
    public static final int TYPE_SHIFT1_AND_FETCH_A2 = 6;
    public static final int TYPE_SHIFT1_LAST = 7;
    public static final int TYPE_SHIFT2 = 8;
    public static final int TYPE_SHIFT2_AND_FETCH_B1 = 9;
    public static final int TYPE_SHIFT2_AND_FETCH_A1 = 10;

    public final int type;
    public final int lineOffset;
    public final int addressPixel;
    public final int addressAttribute;
    public final int contention;

    private UlaTact(final int type,
                    final int lineOffset,
                    final int addressPixel,
                    final int addressAttribute,
                    final int contention) {
      this.type = type;
      this.lineOffset = lineOffset;
      this.addressPixel = addressPixel;
      this.addressAttribute = addressAttribute;
      this.contention = contention;
    }
  }

  public record BorderBlit(
      int imageX,
      int imageY,
      int imageWidth,
      int imageHeight,
      int visibleX,
      int visibleY,
      int visibleWidth,
      int visibleHeight
  ) {
  }
}
