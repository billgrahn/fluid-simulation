package com.iteris.fluidsim.render;

import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11.GL_TRIANGLE_STRIP;
import static org.lwjgl.opengl.GL11.glDrawArrays;
import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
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
 * NDC-space fullscreen quad as a TRIANGLE_STRIP. Owned by Solver3D and friends as the geometry for
 * fragment-shader-driven compute passes.
 *
 * <p>Vertex layout: 2 floats per vertex, in NDC coords {@code [-1, 1]}. The corresponding vertex
 * shader (see {@code shaders/fullscreen.vert}) maps these to a {@code [0, 1]} UV.</p>
 */
public final class FullscreenQuad implements AutoCloseable {

  private final int vao;
  private final int vbo;

  public FullscreenQuad() {
    float[] verts = {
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
      FloatBuffer buf = stack.mallocFloat(verts.length);
      buf.put(verts).flip();
      glBufferData(GL_ARRAY_BUFFER, buf, GL_STATIC_DRAW);
    }
    glVertexAttribPointer(0, 2, GL_FLOAT, false, 2 * Float.BYTES, 0L);
    glEnableVertexAttribArray(0);

    glBindVertexArray(0);
  }

  /** Draws the quad. Caller must already have the desired shader bound. */
  public void draw() {
    glBindVertexArray(vao);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
  }

  @Override
  public void close() {
    glDeleteBuffers(vbo);
    glDeleteVertexArrays(vao);
  }
}
