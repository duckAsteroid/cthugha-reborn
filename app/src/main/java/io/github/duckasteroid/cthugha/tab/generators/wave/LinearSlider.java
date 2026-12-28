package io.github.duckasteroid.cthugha.tab.generators.wave;

import io.github.duckasteroid.cthugha.tab.*;
import com.google.auto.service.AutoService;

import io.github.duckasteroid.cthugha.params.ParamNode;
import java.nio.ShortBuffer;
import java.util.Random;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;

/** Slides rows (or columns) sideways, faster the further they are from a focus line. */
@AutoService(TabGenerator.class)
public class LinearSlider extends ParamNode implements TabGenerator {
  public DoubleParameter focalPoint = new DoubleParameter("Relative focus", 0, 1, 0.3);
  public DoubleParameter speed = new DoubleParameter("Speed", -100, 100, 10);
  // true = focal axis is horizontal (a row); pixels slide left/right.
  // false = focal axis is vertical (a column); pixels slide up/down.
  public BooleanParameter horizontal = new BooleanParameter("Horizontal", true);

  public LinearSlider() {
    withDescription("Slides rows (or columns) sideways, faster the further they are from a focus line.");
    initChildren(focalPoint, speed, horizontal);
    withResetAction();

    focalPoint.withDescription("Position along the focal axis, as a fraction of the screen dimension, that pixels slide away from; pixels farther from this point slide faster.");
    speed.withDescription("Maximum slide speed in pixels per frame, reached at the edge farthest from the focal point. Negative values reverse the direction.");
    horizontal.withDescription("When on, the focal axis is a horizontal row and pixels slide left/right; when off, the focal axis is a vertical column and pixels slide up/down.");
  }

  @Override
  public TabMapping generate(int width, int height, Random rng) {
    boolean horiz = horizontal.value;
    double spd = speed.value;
    double fp = focalPoint.value;
    if (horiz) {
      int focus = Math.max((int)(height * fp), 1);
      return (dstX, dstY, dst, dstOffset, r) -> {
        double rowSpeed = (double) Math.abs(dstY - focus) / focus * spd;
        dst.put(dstOffset,     (short) TabGenerator.wrap((int)(dstX - rowSpeed), width));
        dst.put(dstOffset + 1, (short) dstY);
      };
    } else {
      int focus = Math.max((int)(width * fp), 1);
      return (dstX, dstY, dst, dstOffset, r) -> {
        double colSpeed = (double) Math.abs(dstX - focus) / focus * spd;
        dst.put(dstOffset,     (short) dstX);
        dst.put(dstOffset + 1, (short) TabGenerator.wrap((int)(dstY - colSpeed), height));
      };
    }
  }
}
