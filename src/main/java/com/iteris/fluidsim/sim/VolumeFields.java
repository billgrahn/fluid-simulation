package com.iteris.fluidsim.sim;

/**
 * CPU-side helpers for generating procedural 3D scalar fields used as test data before the GPU
 * solver is wired up. Goes away once Phase 3b's solver feeds the volume renderer directly.
 */
public final class VolumeFields {

  private VolumeFields() {
    // utility class
  }

  /**
   * Builds a {@code size³} scalar field representing a sphere with a soft falloff edge.
   *
   * @param size cube edge length
   * @param radiusFraction sphere radius as a fraction of half the cube (0..1)
   * @param softnessFraction width of the soft falloff edge as a fraction of the radius (0..1)
   * @param amplitude peak density at the sphere center
   */
  public static float[] sphere(int size, float radiusFraction, float softnessFraction, float amplitude) {
    float[] data = new float[size * size * size];
    float center = (size - 1) * 0.5f;
    float r = radiusFraction * (size * 0.5f);
    float soft = Math.max(1e-6f, softnessFraction * r);
    for (int z = 0; z < size; z++) {
      for (int y = 0; y < size; y++) {
        int rowBase = (z * size + y) * size;
        for (int x = 0; x < size; x++) {
          float dx = x - center;
          float dy = y - center;
          float dz = z - center;
          float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
          float t = 1.0f - clamp((dist - (r - soft)) / soft, 0f, 1f);
          data[rowBase + x] = amplitude * t;
        }
      }
    }
    return data;
  }

  /**
   * Builds a {@code size³} field that looks like a roughly cylindrical "smoke plume" rising along
   * +Y, with horizontal swirl driven by sin/cos and density falling off radially and with height.
   * Decent test pattern that exercises filtering at non-uniform densities.
   *
   * @param size cube edge length
   * @param time animation parameter in seconds — pass changing values to get drifting motion
   */
  public static float[] smokePlume(int size, float time) {
    float[] data = new float[size * size * size];
    float center = (size - 1) * 0.5f;
    float r = size * 0.30f;
    for (int z = 0; z < size; z++) {
      for (int y = 0; y < size; y++) {
        int rowBase = (z * size + y) * size;
        // Center of the column drifts in a small circle so we can see motion without a solver.
        float cx = center + (float) Math.cos(time * 0.7) * (size * 0.05f);
        float cz = center + (float) Math.sin(time * 0.7) * (size * 0.05f);
        for (int x = 0; x < size; x++) {
          float dx = x - cx;
          float dz = z - cz;
          float radial = (float) Math.sqrt(dx * dx + dz * dz);
          float radialFalloff = 1f - clamp(radial / r, 0f, 1f);
          // Heightwise: fade in from bottom, fade out toward top.
          float h = y / (float) (size - 1);
          float heightProfile = (h < 0.15f) ? (h / 0.15f) : (1f - clamp((h - 0.15f) / 0.85f, 0f, 1f));
          // Swirl modulation
          float swirl = 0.5f + 0.5f * (float) Math.sin(h * 6.0 + time * 1.3);
          data[rowBase + x] = radialFalloff * heightProfile * swirl;
        }
      }
    }
    return data;
  }

  private static float clamp(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
  }
}
