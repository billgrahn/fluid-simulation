package com.iteris.fluidsim.render;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11.GL_BLEND;
import static org.lwjgl.opengl.GL11.GL_DEPTH_TEST;
import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11.GL_LINES;
import static org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_UNSIGNED_INT;
import static org.lwjgl.opengl.GL11.glBlendFunc;
import static org.lwjgl.opengl.GL11.glDisable;
import static org.lwjgl.opengl.GL11.glDrawElements;
import static org.lwjgl.opengl.GL11.glEnable;
import static org.lwjgl.opengl.GL11.glIsEnabled;
import static org.lwjgl.opengl.GL11.glLineWidth;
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
 * Draws a wireframe cube outlining the 3D simulation domain. Same unit cube the volume renderer
 * uses, drawn after the volume with depth-test off and alpha blending so all 12 edges are visible
 * from any camera angle. Lets users see the boundary the plume is hitting.
 *
 * <p>Note: macOS core-profile OpenGL clamps line widths greater than 1.0 to 1.0 (a long-standing
 * limitation), so this draws as 1-pixel lines regardless of the requested width.</p>
 */
public final class DomainBoundsRenderer implements AutoCloseable {

  private final int vao;
  private final int vbo;
  private final int ebo;
  private final int indexCount;
  private final ShaderProgram shader;

  private final Matrix4f modelMatrix = new Matrix4f();
  private final Vector3f color = new Vector3f(0.75f, 0.85f, 0.95f);
  private float alpha = 0.55f;

  // Unit cube centered at origin — matches VolumeRenderer's geometry exactly.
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

  // 12 edges as line segments: bottom face, top face, vertical edges.
  private static final int[] INDICES = {
      0, 1,  1, 2,  2, 3,  3, 0,    // bottom
      4, 5,  5, 6,  6, 7,  7, 4,    // top
      0, 4,  1, 5,  2, 6,  3, 7     // verticals
  };

  public DomainBoundsRenderer() {
    shader = new ShaderProgram("shaders/wireframe.vert", "shaders/wireframe.frag");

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

  public Matrix4f modelMatrix() {
    return modelMatrix;
  }

  public void setColor(Vector3f color) {
    this.color.set(color);
  }

  public void setAlpha(float alpha) {
    this.alpha = alpha;
  }

  public void render(Camera camera) {
    boolean depthWasEnabled = glIsEnabled(GL_DEPTH_TEST);
    boolean blendWasEnabled = glIsEnabled(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    glLineWidth(1.0f);

    shader.use();
    shader.setUniform("uProjection", camera.projectionMatrix());
    shader.setUniform("uView", camera.viewMatrix());
    shader.setUniform("uModel", modelMatrix);
    shader.setUniform("uColor", color);
    shader.setUniform("uAlpha", alpha);

    glBindVertexArray(vao);
    glDrawElements(GL_LINES, indexCount, GL_UNSIGNED_INT, 0L);
    glBindVertexArray(0);

    if (!blendWasEnabled) {
      glDisable(GL_BLEND);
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
