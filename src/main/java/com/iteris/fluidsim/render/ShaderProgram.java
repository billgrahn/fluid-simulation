package com.iteris.fluidsim.render;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.system.MemoryStack.stackPush;

/**
 * Loads, compiles, and links a vertex+fragment shader pair from classpath resources under
 * {@code src/main/resources/shaders/}. Provides simple uniform setters for the cases Phase 1
 * needs (matrices, scalars).
 */
public final class ShaderProgram implements AutoCloseable {

  private final int programId;

  /**
   * @param vertexResourcePath classpath path, e.g. "shaders/cube.vert"
   * @param fragmentResourcePath classpath path, e.g. "shaders/cube.frag"
   */
  public ShaderProgram(String vertexResourcePath, String fragmentResourcePath) {
    int vs = compile(GL_VERTEX_SHADER, loadResource(vertexResourcePath), vertexResourcePath);
    int fs = compile(GL_FRAGMENT_SHADER, loadResource(fragmentResourcePath), fragmentResourcePath);

    programId = glCreateProgram();
    glAttachShader(programId, vs);
    glAttachShader(programId, fs);
    glLinkProgram(programId);

    if (glGetProgrami(programId, GL_LINK_STATUS) == GL_FALSE) {
      String log = glGetProgramInfoLog(programId);
      glDeleteProgram(programId);
      glDeleteShader(vs);
      glDeleteShader(fs);
      throw new RuntimeException("Failed to link program (" + vertexResourcePath + " + " + fragmentResourcePath + "): " + log);
    }

    glDetachShader(programId, vs);
    glDetachShader(programId, fs);
    glDeleteShader(vs);
    glDeleteShader(fs);
  }

  public void use() {
    glUseProgram(programId);
  }

  public void setUniform(String name, Matrix4f m) {
    int loc = glGetUniformLocation(programId, name);
    if (loc < 0) {
      return;
    }
    try (var stack = stackPush()) {
      FloatBuffer buf = stack.mallocFloat(16);
      m.get(buf);
      glUniformMatrix4fv(loc, false, buf);
    }
  }

  public void setUniform(String name, float value) {
    int loc = glGetUniformLocation(programId, name);
    if (loc >= 0) {
      glUniform1f(loc, value);
    }
  }

  public void setUniform(String name, int value) {
    int loc = glGetUniformLocation(programId, name);
    if (loc >= 0) {
      glUniform1i(loc, value);
    }
  }

  public void setUniform(String name, Vector3f v) {
    int loc = glGetUniformLocation(programId, name);
    if (loc >= 0) {
      glUniform3f(loc, v.x, v.y, v.z);
    }
  }

  @Override
  public void close() {
    glDeleteProgram(programId);
  }

  private static int compile(int type, String source, String label) {
    int id = glCreateShader(type);
    glShaderSource(id, source);
    glCompileShader(id);
    if (glGetShaderi(id, GL_COMPILE_STATUS) == GL_FALSE) {
      String log = glGetShaderInfoLog(id);
      glDeleteShader(id);
      throw new RuntimeException("Failed to compile shader " + label + ":\n" + log);
    }
    return id;
  }

  private static String loadResource(String path) {
    try (InputStream in = ShaderProgram.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) {
        throw new RuntimeException("Shader resource not found on classpath: " + path);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new RuntimeException("Failed to read shader resource: " + path, e);
    }
  }
}
