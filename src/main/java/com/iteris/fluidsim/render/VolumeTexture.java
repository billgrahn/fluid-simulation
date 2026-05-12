package com.iteris.fluidsim.render;

import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11.GL_LINEAR;
import static org.lwjgl.opengl.GL11.GL_RED;
import static org.lwjgl.opengl.GL11.GL_RGBA;
import static org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER;
import static org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER;
import static org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S;
import static org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T;
import static org.lwjgl.opengl.GL11.glDeleteTextures;
import static org.lwjgl.opengl.GL11.glGenTextures;
import static org.lwjgl.opengl.GL11.glTexParameteri;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL12.GL_TEXTURE_3D;
import static org.lwjgl.opengl.GL12.GL_TEXTURE_WRAP_R;
import static org.lwjgl.opengl.GL12.glTexImage3D;
import static org.lwjgl.opengl.GL12.glTexSubImage3D;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL30.GL_R16F;
import static org.lwjgl.opengl.GL30.GL_RGBA16F;
import static org.lwjgl.opengl.GL30.glBindTexture;

/**
 * 3D texture suitable for storing scalar (R16F) or vector (RGBA16F) fields. R16F for density /
 * pressure / level-set; RGBA16F for velocity (3 used components + 1 unused).
 */
public final class VolumeTexture implements AutoCloseable {

  /** Texture format. R16F = single-channel scalar. RGBA16F = 4-component vector. */
  public enum Format {
    R16F(GL_R16F, GL_RED, 1),
    RGBA16F(GL_RGBA16F, GL_RGBA, 4);

    public final int internalFormat;
    public final int pixelFormat;
    public final int channels;

    Format(int internalFormat, int pixelFormat, int channels) {
      this.internalFormat = internalFormat;
      this.pixelFormat = pixelFormat;
      this.channels = channels;
    }
  }

  private final int textureId;
  private final int size;
  private final Format format;

  /** Convenience: R16F scalar volume. */
  public VolumeTexture(int size) {
    this(size, Format.R16F);
  }

  public VolumeTexture(int size, Format format) {
    this.size = size;
    this.format = format;
    this.textureId = glGenTextures();

    glBindTexture(GL_TEXTURE_3D, textureId);
    glTexImage3D(GL_TEXTURE_3D, 0, format.internalFormat, size, size, size, 0,
        format.pixelFormat, GL_FLOAT, (FloatBuffer) null);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
    glBindTexture(GL_TEXTURE_3D, 0);
  }

  /**
   * Uploads a scalar (R-format) volume from a single-channel float array. Throws if the texture
   * is not single-channel.
   */
  public void upload(float[] data) {
    if (format != Format.R16F) {
      throw new IllegalStateException("upload(float[]) only supports R16F textures");
    }
    int expected = size * size * size;
    if (data.length != expected) {
      throw new IllegalArgumentException("expected " + expected + " floats, got " + data.length);
    }
    FloatBuffer buf = MemoryUtil.memAllocFloat(expected);
    try {
      buf.put(data).flip();
      glBindTexture(GL_TEXTURE_3D, textureId);
      glTexSubImage3D(GL_TEXTURE_3D, 0, 0, 0, 0, size, size, size, GL_RED, GL_FLOAT, buf);
      glBindTexture(GL_TEXTURE_3D, 0);
    } finally {
      MemoryUtil.memFree(buf);
    }
  }

  public void bind(int textureUnit) {
    glActiveTexture(GL_TEXTURE0 + textureUnit);
    glBindTexture(GL_TEXTURE_3D, textureId);
  }

  public int size() {
    return size;
  }

  public int id() {
    return textureId;
  }

  public Format format() {
    return format;
  }

  @Override
  public void close() {
    glDeleteTextures(textureId);
  }
}
