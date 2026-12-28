package com.igormaznitsa.zxpoly.components.sound;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.Line;
import javax.sound.sampled.SourceDataLine;
import org.junit.Test;

public class BeeperLineTest {

  private static Beeper newBeeper() {
    return new Beeper(
        TimingProfile.SPECTRUM48, SoundChannelLowPassFilter.OFF, false, false, false, false);
  }

  private static SourceSoundPort portFor(final FakeLine line) {
    return new SourceSoundPort(null, "fake-line", (SourceDataLine) Proxy.newProxyInstance(
        BeeperLineTest.class.getClassLoader(),
        new Class<?>[] {SourceDataLine.class},
        line));
  }

  @Test(timeout = 20_000L)
  public void testStalledDeviceDoesNotBlockTheOneWhoTurnsSoundOff() throws Exception {
    final FakeLine line = new FakeLine(true);
    final Beeper beeper = newBeeper();
    beeper.setSourceSoundPort(portFor(line));
    beeper.updateState(false, true, 100);
    assertTrue(line.writeBlocked.await(5L, TimeUnit.SECONDS));

    beeper.setSourceSoundPort(null);

    assertFalse(line.open);
  }

  @Test(timeout = 20_000L)
  public void testResetFromAnotherThreadKeepsTheFrameIntact() throws Exception {
    final Beeper beeper = newBeeper();
    beeper.setSourceSoundPort(portFor(new FakeLine(false)));
    final AtomicReference<Throwable> failure = new AtomicReference<>();
    final Thread player = Thread.ofPlatform().start(() -> {
      try {
        for (int i = 0; i < 3_000_000; i++) {
          beeper.updateState(false, i % 7_000 == 0, 11);
        }
      } catch (final RuntimeException ex) {
        failure.set(ex);
      }
    });

    while (player.isAlive()) {
      beeper.reset();
    }
    beeper.dispose();

    assertNull(failure.get());
  }

  private static final class FakeLine implements InvocationHandler {
    private final CountDownLatch writeBlocked = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    private final boolean stalled;
    private volatile boolean open;
    private volatile boolean started;

    private FakeLine(final boolean stalled) {
      this.stalled = stalled;
    }

    @Override
    public Object invoke(final Object proxy, final Method method, final Object[] args) {
      return switch (method.getName()) {
        case "isOpen" -> this.open;
        case "open" -> this.setState(true, false);
        case "start" -> this.setState(true, true);
        case "close" -> this.setState(false, false);
        case "stop", "flush" -> this.release();
        case "write" -> this.write((int) args[2]);
        case "getBufferSize" -> 0;
        case "getLineInfo" -> new Line.Info(SourceDataLine.class);
        default -> null;
      };
    }

    private Object setState(final boolean open, final boolean started) {
      this.open = open;
      this.started = started;
      return null;
    }

    private Object release() {
      this.released.countDown();
      return null;
    }

    private int write(final int length) {
      if (!this.stalled || !this.started) {
        return length;
      }
      this.writeBlocked.countDown();
      while (this.released.getCount() > 0L) {
        try {
          this.released.await();
        } catch (final InterruptedException ignored) {
          // The JDK line keeps waiting for the device after an interrupt as well.
        }
      }
      return 0;
    }
  }
}
