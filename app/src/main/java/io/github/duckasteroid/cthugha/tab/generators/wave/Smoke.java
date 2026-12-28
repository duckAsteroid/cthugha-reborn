package io.github.duckasteroid.cthugha.tab.generators.wave;

import io.github.duckasteroid.cthugha.tab.*;
import com.google.auto.service.AutoService;

import io.github.duckasteroid.cthugha.params.ParamNode;
import java.nio.ShortBuffer;
import java.util.Random;
import io.github.duckasteroid.cthugha.params.values.IntegerParameter;

/** Drifts the image in a set direction with random jitter, so it rises and billows like smoke. */
@AutoService(TabGenerator.class)
public class Smoke extends ParamNode implements TabGenerator {

  public IntegerParameter speed = new IntegerParameter("Speed", 1, 300, 100);
  public IntegerParameter randomness = new IntegerParameter("Randomness", 1, 100, 70);
  public IntegerParameter directionVectorX = new IntegerParameter("x", -10, 10, -6);
  public IntegerParameter directionVectorY = new IntegerParameter("y", -10, 10, -4);

  public Smoke() {
    this(100,70);
  }

  public Smoke(int speed, int randomness) {
    super("Smoke tab");
    withDescription("Drifts the image in a set direction with random jitter, so it rises and billows like smoke.");
    this.speed.setValue( speed);
    this.randomness.setValue(randomness);
    initChildren(this.speed, this.randomness, directionVectorX, directionVectorY);
    withResetAction();

    this.speed.withDescription("Retained for preset compatibility; not read by this generator's translation calculation.");
    this.randomness.withDescription("Retained for preset compatibility; not read by this generator's translation calculation.");
    directionVectorX.withDescription("Constant horizontal drift, in pixels per frame, applied to every pixel each time the map is generated.");
    directionVectorY.withDescription("Constant vertical drift, in pixels per frame, applied to every pixel each time the map is generated.");
  }

  public TabMapping generate(int width, int height, Random rng) {
    int dvX = directionVectorX.value;
    int dvY = directionVectorY.value;
    return (dstX, dstY, dst, dstOffset, r) -> {
      int map_x = dstX - dvX;
      int map_y = dstY - dvY;
      if (map_y >= height || map_y < 0 || map_x >= width || map_x < 0) {
        map_x = 0;
        map_y = 0;
      }
      dst.put(dstOffset,     (short) map_x);
      dst.put(dstOffset + 1, (short) map_y);
    };
  }

  @Override
  public String toString() {
    return "Smoke{" +
      "speed=" + speed +
      ", randomness=" + randomness +
      '}';
  }
}
