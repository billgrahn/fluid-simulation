package com.iteris.fluidsim.render;

import static org.lwjgl.opengl.GL11.GL_VIEWPORT;
import static org.lwjgl.opengl.GL11.glGetIntegerv;
import static org.lwjgl.opengl.GL11.glViewport;
import static org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0;
import static org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE;
import static org.lwjgl.opengl.GL30.glBindFramebuffer;
import static org.lwjgl.opengl.GL30.glCheckFramebufferStatus;
import static org.lwjgl.opengl.GL30.glDeleteFramebuffers;
import static org.lwjgl.opengl.GL30.glFramebufferTextureLayer;
import static org.lwjgl.opengl.GL30.glGenFramebuffers;

/**
 * Ping-pong pair of 3D textures plus a single FBO for writing into one Z-slice at a time.
 *
 * <p>The solver writes one slice at a time via {@link #beginWriteSlice(int)} → draw a fullscreen
 * quad → repeat for each slice. After the full pass completes, {@link #swap()} promotes the
 * write texture to the read texture for the next pass.</p>
 *
 * <p>Caller must restore the previous viewport and FBO binding after the pass completes.
 * {@link #endWrite()} restores the FBO binding and the saved viewport.</p>
 */
public final class Volume3D implements AutoCloseable {

  private VolumeTexture readTex;
  private VolumeTexture writeTex;
  private final int fbo;
  private final int size;

  // Saved state, restored in endWrite()
  private int savedFbo;
  private final int[] savedViewport = new int[4];

  public Volume3D(int size) {
    this(size, VolumeTexture.Format.R16F);
  }

  public Volume3D(int size, VolumeTexture.Format format) {
    this.size = size;
    this.readTex = new VolumeTexture(size, format);
    this.writeTex = new VolumeTexture(size, format);
    this.fbo = glGenFramebuffers();
  }

  public int size() {
    return size;
  }

  public VolumeTexture readTexture() {
    return readTex;
  }

  public VolumeTexture writeTexture() {
    return writeTex;
  }

  /**
   * Saves the current FBO binding and viewport, binds this Volume3D's FBO, attaches the given
   * Z-slice of the write texture as color attachment 0, and sets the viewport to size × size.
   *
   * @param sliceZ Z layer of the write texture to render into (0..size-1)
   */
  public void beginWriteSlice(int sliceZ) {
    // GL_DRAW_FRAMEBUFFER_BINDING returns the currently bound draw framebuffer.
    int[] fboBinding = new int[1];
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, fboBinding);
    savedFbo = fboBinding[0];
    glGetIntegerv(GL_VIEWPORT, savedViewport);

    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, writeTex.id(), 0, sliceZ);
    glViewport(0, 0, size, size);

    int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
      throw new RuntimeException("Volume3D FBO incomplete (status=0x" + Integer.toHexString(status)
          + ", sliceZ=" + sliceZ + ")");
    }
  }

  /** Restores the FBO binding and viewport saved by {@link #beginWriteSlice(int)}. */
  public void endWrite() {
    glBindFramebuffer(GL_FRAMEBUFFER, savedFbo);
    glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
  }

  /** Promotes the write texture to the read texture for the next pass. */
  public void swap() {
    VolumeTexture tmp = readTex;
    readTex = writeTex;
    writeTex = tmp;
  }

  @Override
  public void close() {
    glDeleteFramebuffers(fbo);
    readTex.close();
    writeTex.close();
  }
}
