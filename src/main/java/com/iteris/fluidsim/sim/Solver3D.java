package com.iteris.fluidsim.sim;

import com.iteris.fluidsim.render.FullscreenQuad;
import com.iteris.fluidsim.render.ShaderProgram;
import com.iteris.fluidsim.render.Volume3D;
import com.iteris.fluidsim.render.VolumeTexture;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.GL_TEXTURE1;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * Phase 3b.3: full GPU 3D Stable Fluids solver.
 *
 * <p>Per step:
 * <ol>
 *   <li>{@code addDensity} — accumulate density at the source position</li>
 *   <li>{@code buoyancy}  — add upward force ∝ density (only motion driver)</li>
 *   <li>{@code advectVelocity} — velocity self-advects (semi-Lagrangian)</li>
 *   <li>{@code divergence} — compute ∇·v into a scalar texture</li>
 *   <li>{@code jacobi} × N — solve ∇²p = ∇·v iteratively</li>
 *   <li>{@code gradientSubtract} — v -= ∇p; result is divergence-free</li>
 *   <li>{@code advectDensity} — density rides the corrected velocity field</li>
 * </ol>
 *
 * <p>Everything runs on the GPU as fragment-shader passes against 3D textures (one Z slice at a
 * time via {@code glFramebufferTextureLayer}). At 64³ with 30 Jacobi iterations, this is
 * ~37 passes × 64 slices = ~2,400 draw calls per frame — comfortable on Apple Silicon.</p>
 */
public final class Solver3D implements AutoCloseable {

  private int jacobiIterations = 30;

  private final int gridSize;
  private final Volume3D density;
  private final Volume3D velocity;
  private final Volume3D pressure;
  private final Volume3D divergence;

  private final ShaderProgram addDensityShader;
  private final ShaderProgram addVelocityShader;
  private final ShaderProgram clearShader;
  private final ShaderProgram buoyancyShader;
  private final ShaderProgram advectShader;
  private final ShaderProgram divergenceShader;
  private final ShaderProgram jacobiShader;
  private final ShaderProgram gradientSubtractShader;
  private final FullscreenQuad quad;

  /** Source center (voxel coords) where density is injected each step. */
  private final Vector3f sourcePos = new Vector3f();
  private float sourceRadius;
  private float sourceAmount;

  /** Upward acceleration per unit density (voxels/sec²). Larger → more vigorous plume.
   *  Lowered from 80 to 40 so density spends more frames in the visible region before
   *  numerical diffusion smears it below the heatmap floor. */
  private float buoyancy = 40f;

  /** Simulation timestep. */
  private float dt = 1f / 60f;

  public Solver3D(int gridSize) {
    this.gridSize = gridSize;
    this.density = new Volume3D(gridSize, VolumeTexture.Format.R16F);
    this.velocity = new Volume3D(gridSize, VolumeTexture.Format.RGBA16F);
    this.pressure = new Volume3D(gridSize, VolumeTexture.Format.R16F);
    this.divergence = new Volume3D(gridSize, VolumeTexture.Format.R16F);

    this.addDensityShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_add_density.frag");
    this.addVelocityShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_add_velocity.frag");
    this.clearShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_clear.frag");
    this.buoyancyShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_buoyancy.frag");
    this.advectShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_advect.frag");
    this.divergenceShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_divergence.frag");
    this.jacobiShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_jacobi.frag");
    this.gradientSubtractShader = new ShaderProgram("shaders/fullscreen.vert", "shaders/solver_gradient_subtract.frag");
    this.quad = new FullscreenQuad();

    // Off-center source low in the volume — buoyancy will lift it. Source amount bumped from
    // 0.10 → 0.20 so the column stays bright through the diffusive losses of self-advection.
    sourcePos.set(gridSize * 0.55f, gridSize * 0.15f, gridSize * 0.5f);
    sourceRadius = gridSize * 0.06f;
    sourceAmount = 0.20f;

    // Initialize all fields to zero. GL doesn't guarantee zero-init on glTexImage3D with a null
    // pointer, so we run the clear shader once on each.
    clearVolume(velocity, 0f);
    clearVolume(density, 0f);
    clearVolume(pressure, 0f);
    clearVolume(divergence, 0f);
  }

  public int gridSize() {
    return gridSize;
  }

  /** The currently-readable density texture. Bind to a texture unit for the volume renderer. */
  public VolumeTexture densityTexture() {
    return density.readTexture();
  }

  public void setSource(Vector3f pos, float radius, float amount) {
    sourcePos.set(pos);
    sourceRadius = radius;
    sourceAmount = amount;
  }

  public void setBuoyancy(float buoyancy) {
    this.buoyancy = buoyancy;
  }

  public float getBuoyancy() {
    return buoyancy;
  }

  public void setDt(float dt) {
    this.dt = dt;
  }

  public float getDt() {
    return dt;
  }

  public void setJacobiIterations(int iterations) {
    this.jacobiIterations = Math.max(1, iterations);
  }

  public int getJacobiIterations() {
    return jacobiIterations;
  }

  public void setSourceAmount(float amount) {
    this.sourceAmount = Math.max(0f, amount);
  }

  public float getSourceAmount() {
    return sourceAmount;
  }

  /** Resets density, velocity, pressure, and divergence to zero. */
  public void reset() {
    clearVolume(velocity, 0f);
    clearVolume(density, 0f);
    clearVolume(pressure, 0f);
    clearVolume(divergence, 0f);
  }

  /**
   * One-shot density injection at an arbitrary voxel position. Independent of the ambient source —
   * call between {@code step()}s when the user is interacting.
   *
   * @param voxelPos position in voxel coords (0..gridSize)
   * @param radius   brush radius in voxels
   * @param amount   peak density added at the brush center
   */
  public void injectDensityAt(Vector3f voxelPos, float radius, float amount) {
    if (amount <= 0f) {
      return;
    }
    addDensityShader.use();
    addDensityShader.setUniform("uPrevDensity", 0);
    addDensityShader.setUniform("uGridSize", gridSize);
    addDensityShader.setUniform("uSourcePos", voxelPos);
    addDensityShader.setUniform("uSourceRadius", radius);
    addDensityShader.setUniform("uSourceAmount", amount);

    glActiveTexture(GL_TEXTURE0);
    density.readTexture().bind(0);
    runFullVolumePass(density, addDensityShader);
    density.swap();
  }

  /**
   * One-shot velocity injection at an arbitrary voxel position. The force is added directly to
   * the velocity field (not scaled by dt — caller scales as needed).
   *
   * @param voxelPos position in voxel coords (0..gridSize)
   * @param radius   brush radius in voxels
   * @param force    force vector to add (voxels/sec)
   */
  public void injectVelocityAt(Vector3f voxelPos, float radius, Vector3f force) {
    addVelocityShader.use();
    addVelocityShader.setUniform("uPrevVelocity", 0);
    addVelocityShader.setUniform("uGridSize", gridSize);
    addVelocityShader.setUniform("uBrushPos", voxelPos);
    addVelocityShader.setUniform("uBrushRadius", radius);
    addVelocityShader.setUniform("uForce", force);

    glActiveTexture(GL_TEXTURE0);
    velocity.readTexture().bind(0);
    runFullVolumePass(velocity, addVelocityShader);
    velocity.swap();
  }

  /** Advances the simulation by one step. */
  public void step() {
    addDensityPass();
    buoyancyPass();
    advectVelocityPass();
    divergencePass();
    for (int i = 0; i < jacobiIterations; i++) {
      jacobiPass();
    }
    gradientSubtractPass();
    advectDensityPass();
  }

  // --------------------------------------------------------------------------
  // Passes
  // --------------------------------------------------------------------------

  private void addDensityPass() {
    addDensityShader.use();
    addDensityShader.setUniform("uPrevDensity", 0);
    addDensityShader.setUniform("uGridSize", gridSize);
    addDensityShader.setUniform("uSourcePos", sourcePos);
    addDensityShader.setUniform("uSourceRadius", sourceRadius);
    addDensityShader.setUniform("uSourceAmount", sourceAmount);

    glActiveTexture(GL_TEXTURE0);
    density.readTexture().bind(0);
    runFullVolumePass(density, addDensityShader);
    density.swap();
  }

  private void buoyancyPass() {
    buoyancyShader.use();
    buoyancyShader.setUniform("uVelocity", 0);
    buoyancyShader.setUniform("uDensity", 1);
    buoyancyShader.setUniform("uGridSize", gridSize);
    buoyancyShader.setUniform("uBuoyancy", buoyancy);
    buoyancyShader.setUniform("uDt", dt);

    glActiveTexture(GL_TEXTURE0);
    velocity.readTexture().bind(0);
    glActiveTexture(GL_TEXTURE1);
    density.readTexture().bind(1);

    runFullVolumePass(velocity, buoyancyShader);
    velocity.swap();
  }

  private void advectVelocityPass() {
    advectShader.use();
    advectShader.setUniform("uSourceField", 0);
    advectShader.setUniform("uVelocity", 1);
    advectShader.setUniform("uGridSize", gridSize);
    advectShader.setUniform("uDt", dt);

    glActiveTexture(GL_TEXTURE0);
    velocity.readTexture().bind(0);  // source = velocity
    glActiveTexture(GL_TEXTURE1);
    velocity.readTexture().bind(1);  // velocity = velocity (same texture)

    runFullVolumePass(velocity, advectShader);
    velocity.swap();
  }

  private void divergencePass() {
    divergenceShader.use();
    divergenceShader.setUniform("uVelocity", 0);
    divergenceShader.setUniform("uGridSize", gridSize);

    glActiveTexture(GL_TEXTURE0);
    velocity.readTexture().bind(0);

    runFullVolumePass(divergence, divergenceShader);
    divergence.swap();
  }

  private void jacobiPass() {
    jacobiShader.use();
    jacobiShader.setUniform("uPressure", 0);
    jacobiShader.setUniform("uDivergence", 1);
    jacobiShader.setUniform("uGridSize", gridSize);

    glActiveTexture(GL_TEXTURE0);
    pressure.readTexture().bind(0);
    glActiveTexture(GL_TEXTURE1);
    divergence.readTexture().bind(1);

    runFullVolumePass(pressure, jacobiShader);
    pressure.swap();
  }

  private void gradientSubtractPass() {
    gradientSubtractShader.use();
    gradientSubtractShader.setUniform("uVelocity", 0);
    gradientSubtractShader.setUniform("uPressure", 1);
    gradientSubtractShader.setUniform("uGridSize", gridSize);

    glActiveTexture(GL_TEXTURE0);
    velocity.readTexture().bind(0);
    glActiveTexture(GL_TEXTURE1);
    pressure.readTexture().bind(1);

    runFullVolumePass(velocity, gradientSubtractShader);
    velocity.swap();
  }

  private void advectDensityPass() {
    advectShader.use();
    advectShader.setUniform("uSourceField", 0);
    advectShader.setUniform("uVelocity", 1);
    advectShader.setUniform("uGridSize", gridSize);
    advectShader.setUniform("uDt", dt);

    glActiveTexture(GL_TEXTURE0);
    density.readTexture().bind(0);
    glActiveTexture(GL_TEXTURE1);
    velocity.readTexture().bind(1);

    runFullVolumePass(density, advectShader);
    density.swap();
  }

  private void clearVolume(Volume3D target, float value) {
    clearShader.use();
    clearShader.setUniform("uValue", value);
    runFullVolumePass(target, clearShader);
    target.swap();
    // Run again so both halves of the ping-pong pair are clear (some passes assume the read
    // texture starts at a sane state at frame 0).
    runFullVolumePass(target, clearShader);
    target.swap();
  }

  /**
   * Runs the bound shader against the bound source texture(s) for every Z slice of {@code dest}'s
   * write texture. Caller is responsible for binding source textures and setting non-per-slice
   * uniforms.
   */
  private void runFullVolumePass(Volume3D dest, ShaderProgram shader) {
    for (int z = 0; z < gridSize; z++) {
      dest.beginWriteSlice(z);
      shader.setUniform("uSliceZ", z);
      quad.draw();
      dest.endWrite();
    }
  }

  @Override
  public void close() {
    quad.close();
    gradientSubtractShader.close();
    jacobiShader.close();
    divergenceShader.close();
    advectShader.close();
    buoyancyShader.close();
    clearShader.close();
    addVelocityShader.close();
    addDensityShader.close();
    divergence.close();
    pressure.close();
    velocity.close();
    density.close();
  }
}
