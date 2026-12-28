package io.github.duckasteroid.cthugha.params;

import static org.junit.jupiter.api.Assertions.*;

import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class BooleanParameterTest {

  @Test
  void normalisedValueSwitchesOnAtHalf() {
    BooleanParameter p = new BooleanParameter("Test", true);

    p.setNormalisedValue(0.0);
    assertFalse(p.value);
    p.setNormalisedValue(Math.nextDown(0.5));
    assertFalse(p.value);
    p.setNormalisedValue(0.5);
    assertTrue(p.value);
    p.setNormalisedValue(1.0);
    assertTrue(p.value);
  }

  @Test
  void normalisedValueMatchesSetValueRounding() {
    BooleanParameter viaNormalised = new BooleanParameter("A", false);
    BooleanParameter viaSetValue = new BooleanParameter("B", false);
    for (double d : new double[] {0.0, 0.25, 0.49, 0.5, 0.51, 0.75, 1.0}) {
      viaNormalised.setNormalisedValue(d);
      viaSetValue.setValue(d);
      assertEquals(viaSetValue.value, viaNormalised.value, "at " + d);
    }
  }

  @Test
  void normalisedValueFiresChangeListeners() {
    BooleanParameter p = new BooleanParameter("Test", false);
    AtomicInteger fired = new AtomicInteger();
    p.addChangeListener(fired::incrementAndGet);

    p.setNormalisedValue(1.0);
    p.setNormalisedValue(0.0);

    assertEquals(2, fired.get());
  }
}
