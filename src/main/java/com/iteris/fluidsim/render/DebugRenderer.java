package com.iteris.fluidsim.render;

import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.system.MemoryStack.stackPush;

/**
 * Phase 1 sanity check: renders a unit cube with per-vertex color, slowly rotating around the
 * Y axis. Confirms VAO / VBO / shader / depth-test / matrices all work end-to-end.
 *
 * Going away in Phase 2 once the fluid solver has its own renderer.
 */
public final class DebugRenderer {

  private final int vao;
  private final int vbo;
  private final int ebo;
  private final int indexCount;
  private final ShaderProgram shader;
  private final Matrix4f modelMatrix = new Matrix4f();

  // Cube: 8 corners, position (xyz) + color (rgb) interleaved.
  private static final float[] VERTICES = {
      -0.5f, -0.5f, -0.5f,  0.85f, 0.30f, 0.30f,  // 0  back-bottom-left  (red)
       0.5f, -0.5f, -0.5f,  0.30f, 0.85f, 0.30f,  // 1  back-bottom-right (green)
       0.5f,  0.5f, -0.5f,  0.30f, 0.30f, 0.85f,  // 2  back-top-right    (blue)
      -0.5f,  0.5f, -0.5f,  0.85f, 0.85f, 0.30f,  // 3  back-top-left     (yellow)
      -0.5f, -0.5f,  0.5f,  0.85f, 0.30f, 0.85f,  // 4  front-bottom-left (magenta)
       0.5f, -0.5f,  0.5f,  0.30f, 0.85f, 0.85f,  // 5  front-bottom-right(cyan)
       0.5f,  0.5f,  0.5f,  0.95f, 0.95f, 0.95f,  // 6  front-top-right   (white)
      -0.5f,  0.5f,  0.5f,  0.30f, 0.30f, 0.30f   // 7  front-top-left    (dark gray)
  };

  // 12 triangles forming the 6 faces.
  private static final int[] INDICES = {
      0, 1, 2,  2, 3, 0,   // back
      4, 5, 6,  6, 7, 4,   // front
      0, 4, 7,  7, 3, 0,   // left
      1, 5, 6,  6, 2, 1,   // right
      3, 2, 6,  6, 7, 3,   // top
      0, 1, 5,  5, 4, 0    // bottom
  };

  public DebugRenderer() {
    shader = new ShaderProgram("shaders/cube.vert", "shaders/cube.frag");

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

    int stride = 6 * Float.BYTES;
    glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0L);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(1, 3, GL_FLOAT, false, stride, 3L * Float.BYTES);
    glEnableVertexAttribArray(1);

    glBindVertexArray(0);
  }

  public void render(Camera camera, float timeSeconds) {
    modelMatrix.identity()
        .rotateY(timeSeconds * 0.5f)
        .rotateX(timeSeconds * 0.25f);

    shader.use();
    shader.setUniform("uProjection", camera.projectionMatrix());
    shader.setUniform("uView", camera.viewMatrix());
    shader.setUniform("uModel", modelMatrix);

    glBindVertexArray(vao);
    glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L);
    glBindVertexArray(0);
  }

  public void dispose() {
    glDeleteBuffers(vbo);
    glDeleteBuffers(ebo);
    glDeleteVertexArrays(vao);
    shader.close();
  }
}
