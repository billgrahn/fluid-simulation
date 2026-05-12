package com.iteris.fluidsim.sim;

import java.util.Arrays;

/**
 * Jos Stam's "Stable Fluids" in 2D, pure Java on the CPU. Reference implementation from
 * <a href="https://www.dgp.toronto.edu/people/stam/reality/Research/pdf/GDC03.pdf">Stam (2003),
 * "Real-Time Fluid Dynamics for Games"</a>.
 *
 * <p>Internal storage uses a single 1-cell border around the simulated grid, so an N=256 sim has
 * arrays of size (N+2) × (N+2) addressed by {@link #ix(int, int)}. The canonical flat-array
 * layout matches the paper exactly so the algorithm reads cleanly.</p>
 *
 * <p>Per timestep, call {@link #step()}. Forces and density sources are accumulated by
 * {@link #addVelocity} and {@link #addDensity} between steps and consumed during the step.</p>
 */
public final class Fluid2D {

  private static final int LINEAR_SOLVER_ITERATIONS = 20;

  private final int n;          // grid dimension (interior cells per side)
  private final int stride;     // n + 2
  private final int size;       // stride * stride
  private final float dt;
  private final float diffusion;
  private final float viscosity;

  /** Current velocity / density. */
  private float[] u, v, density;
  /** Previous-step buffers, also reused as scratch / source accumulators. */
  private float[] uPrev, vPrev, densityPrev;

  /**
   * @param n grid dimension; interior is n×n, internal arrays are (n+2)×(n+2)
   * @param dt fixed timestep
   * @param diffusion density diffusion coefficient (small or 0 for sharp smoke)
   * @param viscosity velocity diffusion coefficient (small or 0 for inviscid)
   */
  public Fluid2D(int n, float dt, float diffusion, float viscosity) {
    this.n = n;
    this.stride = n + 2;
    this.size = stride * stride;
    this.dt = dt;
    this.diffusion = diffusion;
    this.viscosity = viscosity;
    this.u = new float[size];
    this.v = new float[size];
    this.uPrev = new float[size];
    this.vPrev = new float[size];
    this.density = new float[size];
    this.densityPrev = new float[size];
  }

  public int gridSize() {
    return n;
  }

  /** @return density at interior cell (i,j), where 1 ≤ i,j ≤ n. */
  public float densityAt(int i, int j) {
    return density[ix(i, j)];
  }

  /** Adds a force at the given interior cell. Accumulates into the source buffer. */
  public void addVelocity(int i, int j, float fx, float fy) {
    if (i < 1 || i > n || j < 1 || j > n) {
      return;
    }
    uPrev[ix(i, j)] += fx;
    vPrev[ix(i, j)] += fy;
  }

  /** Injects density at the given interior cell. */
  public void addDensity(int i, int j, float amount) {
    if (i < 1 || i > n || j < 1 || j > n) {
      return;
    }
    densityPrev[ix(i, j)] += amount;
  }

  /** Resets all fields to zero. */
  public void reset() {
    Arrays.fill(u, 0f);
    Arrays.fill(v, 0f);
    Arrays.fill(uPrev, 0f);
    Arrays.fill(vPrev, 0f);
    Arrays.fill(density, 0f);
    Arrays.fill(densityPrev, 0f);
  }

  /**
   * Advances the simulation by {@code dt}. Consumes accumulated sources from the source buffers
   * and zeros them on exit so callers can accumulate fresh sources between steps.
   */
  public void step() {
    velocityStep();
    densityStep();
    Arrays.fill(uPrev, 0f);
    Arrays.fill(vPrev, 0f);
    Arrays.fill(densityPrev, 0f);
  }

  // ---------------------------------------------------------------------------
  // Stam's algorithm
  // ---------------------------------------------------------------------------

  private void velocityStep() {
    addSource(u, uPrev);
    addSource(v, vPrev);

    float[] tmp;
    tmp = u; u = uPrev; uPrev = tmp;
    diffuse(1, u, uPrev, viscosity);
    tmp = v; v = vPrev; vPrev = tmp;
    diffuse(2, v, vPrev, viscosity);
    project(u, v, uPrev, vPrev);

    tmp = u; u = uPrev; uPrev = tmp;
    tmp = v; v = vPrev; vPrev = tmp;
    advect(1, u, uPrev, uPrev, vPrev);
    advect(2, v, vPrev, uPrev, vPrev);
    project(u, v, uPrev, vPrev);
  }

  private void densityStep() {
    addSource(density, densityPrev);

    float[] tmp;
    tmp = density; density = densityPrev; densityPrev = tmp;
    diffuse(0, density, densityPrev, diffusion);
    tmp = density; density = densityPrev; densityPrev = tmp;
    advect(0, density, densityPrev, u, v);
  }

  private void addSource(float[] x, float[] s) {
    for (int i = 0; i < size; i++) {
      x[i] += dt * s[i];
    }
  }

  private void diffuse(int b, float[] x, float[] x0, float diff) {
    float a = dt * diff * n * n;
    linearSolve(b, x, x0, a, 1f + 4f * a);
  }

  private void linearSolve(int b, float[] x, float[] x0, float a, float c) {
    float invC = 1f / c;
    for (int k = 0; k < LINEAR_SOLVER_ITERATIONS; k++) {
      for (int j = 1; j <= n; j++) {
        int row = j * stride;
        for (int i = 1; i <= n; i++) {
          int idx = row + i;
          x[idx] = (x0[idx] + a * (x[idx - 1] + x[idx + 1]
              + x[idx - stride] + x[idx + stride])) * invC;
        }
      }
      setBoundary(b, x);
    }
  }

  private void advect(int b, float[] d, float[] d0, float[] velX, float[] velY) {
    float dt0 = dt * n;
    float maxIdx = n + 0.5f;
    for (int j = 1; j <= n; j++) {
      int row = j * stride;
      for (int i = 1; i <= n; i++) {
        int idx = row + i;
        float x = i - dt0 * velX[idx];
        float y = j - dt0 * velY[idx];
        if (x < 0.5f) x = 0.5f;
        else if (x > maxIdx) x = maxIdx;
        if (y < 0.5f) y = 0.5f;
        else if (y > maxIdx) y = maxIdx;
        int i0 = (int) x;
        int i1 = i0 + 1;
        int j0 = (int) y;
        int j1 = j0 + 1;
        float s1 = x - i0;
        float s0 = 1f - s1;
        float t1 = y - j0;
        float t0 = 1f - t1;
        d[idx] =
            s0 * (t0 * d0[ix(i0, j0)] + t1 * d0[ix(i0, j1)]) +
            s1 * (t0 * d0[ix(i1, j0)] + t1 * d0[ix(i1, j1)]);
      }
    }
    setBoundary(b, d);
  }

  private void project(float[] velU, float[] velV, float[] p, float[] div) {
    float h = 1f / n;
    for (int j = 1; j <= n; j++) {
      int row = j * stride;
      for (int i = 1; i <= n; i++) {
        int idx = row + i;
        div[idx] = -0.5f * h * (velU[idx + 1] - velU[idx - 1]
            + velV[idx + stride] - velV[idx - stride]);
        p[idx] = 0f;
      }
    }
    setBoundary(0, div);
    setBoundary(0, p);
    linearSolve(0, p, div, 1f, 4f);

    for (int j = 1; j <= n; j++) {
      int row = j * stride;
      for (int i = 1; i <= n; i++) {
        int idx = row + i;
        velU[idx] -= 0.5f * (p[idx + 1] - p[idx - 1]) / h;
        velV[idx] -= 0.5f * (p[idx + stride] - p[idx - stride]) / h;
      }
    }
    setBoundary(1, velU);
    setBoundary(2, velV);
  }

  /**
   * Boundary conditions:
   * <ul>
   *   <li>b=0: scalar field (density, pressure, divergence) — copy adjacent inner cell</li>
   *   <li>b=1: x-velocity — negate at left/right edges, copy at top/bottom (no-slip in x)</li>
   *   <li>b=2: y-velocity — copy at left/right, negate at top/bottom</li>
   * </ul>
   */
  private void setBoundary(int b, float[] x) {
    for (int i = 1; i <= n; i++) {
      x[ix(0, i)]     = (b == 1) ? -x[ix(1, i)] : x[ix(1, i)];
      x[ix(n + 1, i)] = (b == 1) ? -x[ix(n, i)] : x[ix(n, i)];
      x[ix(i, 0)]     = (b == 2) ? -x[ix(i, 1)] : x[ix(i, 1)];
      x[ix(i, n + 1)] = (b == 2) ? -x[ix(i, n)] : x[ix(i, n)];
    }
    x[ix(0, 0)]         = 0.5f * (x[ix(1, 0)]     + x[ix(0, 1)]);
    x[ix(0, n + 1)]     = 0.5f * (x[ix(1, n + 1)] + x[ix(0, n)]);
    x[ix(n + 1, 0)]     = 0.5f * (x[ix(n, 0)]     + x[ix(n + 1, 1)]);
    x[ix(n + 1, n + 1)] = 0.5f * (x[ix(n, n + 1)] + x[ix(n + 1, n)]);
  }

  private int ix(int i, int j) {
    return i + stride * j;
  }
}
