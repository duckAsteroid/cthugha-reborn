package io.github.duckasteroid.cthugha.display;

/**
 * Colour shaping a {@link TextureBakeRenderer} stamp applies to its source before anything else:
 * unchanged, greyscale (luma), or black and white (luma thresholded at 0.5). Stamped into the
 * indexed buffer, COLOR and GRAYSCALE give the same result, since the index is taken from luma.
 */
public enum ColorMode { COLOR, GRAYSCALE, BLACK_WHITE }
