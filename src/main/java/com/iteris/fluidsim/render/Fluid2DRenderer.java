package com.iteris.fluidsim.render;

import com.iteris.fluidsim.sim.Fluid2D;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.GL_R32F;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glDeleteVertexArrays;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;
import static org.lwjgl.system.MemoryStack.stackPush;

/**
 * Renders a {@link Fluid2D}'s density field as a fullscreen colored texture.
 *
 * <p>Each frame, copies the simulator's interior density grid into a {@code GL_R32F} 2D texture,
 * then draws a fullscreen quad sampling that texture through {@code shaders/fluid2d.frag}, which
 * applies a heatmap colormap so even dim densities are visible.</p>
 */
public final class Fluid2DRenderer implements AutoCloseable {

  private final int gridSize;
  private final int textureId;
  private final int vao;
  private final int vbo;
  private final ShaderProgram shader;
  private final FloatBuffer pixelBuffer;
  private float exposure = 1.5f;

  public Fluid2DRenderer(int gridSize) {
    this.gridSize = gridSize;
    this.shader = new ShaderProgram("shaders/fluid2d.vert", "shaders/fluid2d.frag");

    // Density texture: single-channel float, sized to the interior grid (no border cells).
    textureId = glGenTextures();
    glBindTexture(GL_TEXTURE_2D, textureId);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_R32F, gridSize, gridSize, 0, GL_RED, GL_FLOAT, (FloatBuffer) null);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glBindTexture(GL_TEXTURE_2D, 0);

    // Fullscreen quad as triangle-strip: BL, BR, TL, TR
    float[] quad = {
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f,
    };
    vao = glGenVertexArrays();
    glBindVertexArray(vao);
    vbo = glGenBuffers();
    glBindBuffer(GL_ARRAY_BUFFER, vbo);
    try (MemoryStack stack = stackPush()) {
      FloatBuffer buf = stack.mallocFloat(quad.length);
      buf.put(quad).flip();
      glBufferData(GL_ARRAY_BUFFER, buf, GL_STATIC_DRAW);
    }
    glVertexAttribPointer(0, 2, GL_FLOAT, false, 2 * Float.BYTES, 0L);
    glEnableVertexAttribArray(0);
    glBindVertexArray(0);

    // Reusable host-side buffer for the density upload (sized once, never freed until close()).
    pixelBuffer = MemoryUtil.memAllocFloat(gridSize * gridSize);
  }

  /** Visualization gain. Higher = dim densities show more color. */
  public void setExposure(float exposure) {
    this.exposure = exposure;
  }

  public void update(Fluid2D fluid) {
    pixelBuffer.clear();
    for (int j = 1; j <= gridSize; j++) {
      for (int i = 1; i <= gridSize; i++) {
        pixelBuffer.put(fluid.densityAt(i, j));
      }
    }
    pixelBuffer.flip();

    glBindTexture(GL_TEXTURE_2D, textureId);
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, gridSize, gridSize, GL_RED, GL_FLOAT, pixelBuffer);
    glBindTexture(GL_TEXTURE_2D, 0);
  }

  public void render() {
    boolean depthWasEnabled = glIsEnabled(GL_DEPTH_TEST);
    glDisable(GL_DEPTH_TEST);

    shader.use();
    shader.setUniform("uExposure", exposure);
    shader.setUniform("uDensity", 0);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, textureId);

    glBindVertexArray(vao);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);

    if (depthWasEnabled) {
      glEnable(GL_DEPTH_TEST);
    }
  }

  @Override
  public void close() {
    glDeleteTextures(textureId);
    glDeleteBuffers(vbo);
    glDeleteVertexArrays(vao);
    shader.close();
    MemoryUtil.memFree(pixelBuffer);
  }
}
