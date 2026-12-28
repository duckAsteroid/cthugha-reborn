package io.github.duckasteroid.cthugha.tab.generators.rotation;

import io.github.duckasteroid.cthugha.tab.*;
import com.google.auto.service.AutoService;

import io.github.duckasteroid.cthugha.params.ParamNode;
import java.nio.ShortBuffer;
import java.util.Random;
import io.github.duckasteroid.cthugha.params.transform.XYParam;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.IntegerParameter;
import io.github.duckasteroid.cthugha.params.values.LongParameter;

/** Swirls the image around a centre point at randomly varying speed, like a storm. */
@AutoService(TabGenerator.class)
public class Hurricane extends ParamNode implements TabGenerator {

  public IntegerParameter Randomness = new IntegerParameter("Randomness", 0, 150, 80);
  private LongParameter speed = new LongParameter("Speed", 0, 100, 30);
  private BooleanParameter slowY = new BooleanParameter("SlowY");
  private BooleanParameter slowX = new BooleanParameter("SlowX");;
  private BooleanParameter reverse = new BooleanParameter("revers");;
  private XYParam center = new XYParam("Center", 0, 1, 0.5).withPadControl();

  public Hurricane() {
    super("Hurricane");
    withDescription("Swirls the image around a centre point at randomly varying speed, like a storm.");
    initChildren(Randomness, speed, slowY, slowX, reverse, center);
    withResetAction();

    Randomness.withDescription("Amount of per-pixel random variation added to the spin speed; 0 gives perfectly uniform rotation, higher values add turbulence to the swirl.");
    speed.withDescription("Base rotational speed of the hurricane swirl around its centre; higher values spin and warp pixels faster.");
    slowY.withDescription("Scales the horizontal displacement down the further a pixel is from the centre, damping the swirl on that axis.");
    slowX.withDescription("Scales the vertical displacement down the further a pixel is from the centre, damping the swirl on that axis.");
    reverse.withDescription("Reverses the direction of rotation.");
    center.withDescription("Eye of the hurricane; rotational displacement is computed relative to this point.");
  }
  @Override
  public TabMapping generate(int width, int height, Random rng) {
    int xCenter = (int)(width  * this.center.x.value);
    int yCenter = (int)(height * this.center.y.value);
    int rand = Randomness.value;
    long spd = speed.value;
    boolean sx = slowX.value;
    boolean sy = slowY.value;
    boolean rev = reverse.value;
    return (dstX, dstY, dst, dstOffset, r) -> {
      long sp;
      if (rand == 0) {
        sp = spd;
      } else {
        int bound = (rand + 1) - rand / 3;
        int speedFactor = bound > 0 ? r.nextInt(bound) : 0;
        sp = spd * (100L + speedFactor) / 100L;
      }
      int dx = dstX - xCenter;
      int dy = dstY - yCenter;
      if (sx || sy) {
        long dSquared = (long)dx*dx + (long)dy*dy + 1;
        if (sy) dx = (int)(dx * 2500L / dSquared);
        if (sx) dy = (int)(dy * 2500L / dSquared);
      }
      if (rev) sp = -sp;
      int map_x = (int)(dstX + (dy * sp) / 700);
      int map_y = (int)(dstY - (dx * sp) / 700);
      while (map_y < 0) map_y += height;
      while (map_x < 0) map_x += width;
      dst.put(dstOffset,     (short)(map_x % width));
      dst.put(dstOffset + 1, (short)(map_y % height));
    };
  }
}
