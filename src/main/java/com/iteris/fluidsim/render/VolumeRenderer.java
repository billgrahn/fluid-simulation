package com.iteris.fluidsim.render;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11.GL_BLEND;
import static org.lwjgl.opengl.GL11.GL_CULL_FACE;
import static org.lwjgl.opengl.GL11.GL_DEPTH_TEST;
import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_TRIANGLES;
import static org.lwjgl.opengl.GL11.GL_UNSIGNED_INT;
import static org.lwjgl.opengl.GL11.glBlendFunc;
import static org.lwjgl.opengl.GL11.glDisable;
import static org.lwjgl.opengl.GL11.glDrawElements;
import static org.lwjgl.opengl.GL11.glEnable;
import static org.lwjgl.opengl.GL11.glIsEnabled;
import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_STATIC_DRAW;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL15.glBufferData;
import static org.lwjgl.opengl.GL15.glDeleteBuffers;
import static org.lwjgl.opengl.GL15.glGenBuffers;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glDeleteVertexArrays;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;
import static org.lwjgl.system.MemoryStack.stackPush;

/**
 * Volume raycaster: draws a unit cube (centered on origin, edge length 1) and lets the volume
 * fragment shader ray-march through the bound 3D density texture for every fragment. Face culling
 * is disabled so the cube renders correctly whether the camera is outside or inside the volume.
 *
 * <p>Phase 3a uses this with a static (or CPU-animated) procedural texture; Phase 3b will swap in
 * the GPU-computed density from the fluid solver.</p>
 */
public final class VolumeRenderer implements AutoCloseable {

  private final int vao;
  private final int vbo;
  private final int ebo;
  private final int indexCount;
  private final ShaderProgram shader;

  private final Matrix4f modelMatrix = new Matrix4f();

  private float exposure = 1.0f;
  private float stepSize = 1.0f / 128f;  // matches a 128³ grid; smaller = sharper but slower
  private int maxSteps = 256;

  // Unit cube centered at origin, vertex positions only.
  private static final float[] VERTICES = {
      -0.5f, -0.5f, -0.5f,  // 0
       0.5f, -0.5f, -0.5f,  // 1
       0.5f,  0.5f, -0.5f,  // 2
      -0.5f,  0.5f, -0.5f,  // 3
      -0.5f, -0.5f,  0.5f,  // 4
       0.5f, -0.5f,  0.5f,  // 5
       0.5f,  0.5f,  0.5f,  // 6
      -0.5f,  0.5f,  0.5f,  // 7
  };

  private static final int[] INDICES = {
      0, 1, 2,  2, 3, 0,   // back
      4, 5, 6,  6, 7, 4,   // front
      0, 4, 7,  7, 3, 0,   // left
      1, 5, 6,  6, 2, 1,   // right
      3, 2, 6,  6, 7, 3,   // top
      0, 1, 5,  5, 4, 0    // bottom
  };

  public VolumeRenderer() {
    shader = new ShaderProgram("shaders/volume.vert", "shaders/volume.frag");

    vao = glGenVertexArrays();
    glBindVertexArray(vao);

    vbo = glGenBuffers();
    glBindBuffer(GL_ARRAY_BUFFER, vbo);
    try (MemoryStack stack = stackPush()) {
      FloatBuffer buf = stack.mallocFloat(VERTICES.length);
      buf.put(VERTICES).flip();
      glBufferData(GL_ARRAY_BUFFER, buf, GL_STATIC_DRAW);
    }

    ebo = glGenBuffers();
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
    try (MemoryStack stack = stackPush()) {
      IntBuffer buf = stack.mallocInt(INDICES.length);
      buf.put(INDICES).flip();
      glBufferData(GL_ELEMENT_ARRAY_BUFFER, buf, GL_STATIC_DRAW);
    }
    indexCount = INDICES.length;

    glVertexAttribPointer(0, 3, GL_FLOAT, false, 3 * Float.BYTES, 0L);
    glEnableVertexAttribArray(0);

    glBindVertexArray(0);
  }

  /** Visualization gain applied to sampled densities. */
  public void setExposure(float exposure) {
    this.exposure = exposure;
  }

  public float getExposure() {
    return exposure;
  }

  /** Ray-march step size in model-space units. Smaller = sharper detail, more samples per ray. */
  public void setStepSize(float stepSize) {
    this.stepSize = stepSize;
  }

  public void setMaxSteps(int maxSteps) {
    this.maxSteps = maxSteps;
  }

  public Matrix4f modelMatrix() {
    return modelMatrix;
  }

  /**
   * Renders the bound volume. Caller must already have bound the {@link VolumeTexture} to texture
   * unit 0 via {@link VolumeTexture#bind(int)}.
   *
   * @param camera scene camera (provides view + projection matrices)
   * @param cameraWorldPos camera position in world coordinates (used to derive model-space ray
   *                       origin)
   */
  public void render(Camera camera, Vector3f cameraWorldPos) {
    // Volume is rendered with alpha-blended raycaster output; depth-test off so it composites with
    // the background without occluding itself, face culling off so the cube draws from any side.
    boolean depthWasEnabled = glIsEnabled(GL_DEPTH_TEST);
    boolean cullWasEnabled = glIsEnabled(GL_CULL_FACE);
    boolean blendWasEnabled = glIsEnabled(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

    // Camera position in volume-local (model) space — used for ray origins inside the shader.
    Vector3f cameraModelPos = new Vector3f(cameraWorldPos);
    Matrix4f invModel = new Matrix4f(modelMatrix).invert();
    invModel.transformPosition(cameraModelPos);

    shader.use();
    shader.setUniform("uProjection", camera.projectionMatrix());
    shader.setUniform("uView", camera.viewMatrix());
    shader.setUniform("uModel", modelMatrix);
    shader.setUniform("uCameraModelPos", cameraModelPos);
    shader.setUniform("uDensity", 0);
    shader.setUniform("uExposure", exposure);
    shader.setUniform("uStepSize", stepSize);
    shader.setUniform("uMaxSteps", maxSteps);

    glBindVertexArray(vao);
    glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L);
    glBindVertexArray(0);

    if (!blendWasEnabled) {
      glDisable(GL_BLEND);
    }
    if (cullWasEnabled) {
      glEnable(GL_CULL_FACE);
    }
    if (depthWasEnabled) {
      glEnable(GL_DEPTH_TEST);
    }
  }

  @Override
  public void close() {
    glDeleteBuffers(vbo);
    glDeleteBuffers(ebo);
    glDeleteVertexArrays(vao);
    shader.close();
  }
}
