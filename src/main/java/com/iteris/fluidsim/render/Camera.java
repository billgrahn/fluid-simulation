package com.iteris.fluidsim.render;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Orbit camera around a target point. Mouse-drag (left button) rotates yaw/pitch; scroll zooms.
 * Provides view and projection matrices for shaders.
 *
 * Input is delivered via {@link #handleMouseButton}, {@link #handleCursorPos}, and
 * {@link #handleScroll} so the owning App can route GLFW callbacks based on which interaction mode
 * is active (cube vs fluid).
 */
public final class Camera {

  private static final float MIN_DISTANCE = 0.5f;
  private static final float MAX_DISTANCE = 50f;
  private static final float ROTATE_SENSITIVITY = 0.005f;
  private static final float ZOOM_SENSITIVITY = 0.15f;
  private static final float PITCH_LIMIT = (float) (Math.PI / 2.0 - 0.05);

  private final Vector3f target = new Vector3f(0, 0, 0);
  private float distance = 4f;
  private float yaw = (float) Math.toRadians(35);
  private float pitch = (float) Math.toRadians(20);
  private float fovY = (float) Math.toRadians(60);
  private float aspect = 16f / 9f;
  private float nearPlane = 0.05f;
  private float farPlane = 200f;

  private boolean rotating = false;
  private double lastMouseX;
  private double lastMouseY;

  private final Matrix4f viewMatrix = new Matrix4f();
  private final Matrix4f projMatrix = new Matrix4f();
  private final Vector3f position = new Vector3f();

  public void handleMouseButton(int button, int action, double mouseX, double mouseY) {
    if (button == GLFW_MOUSE_BUTTON_LEFT) {
      if (action == GLFW_PRESS) {
        rotating = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
      } else if (action == GLFW_RELEASE) {
        rotating = false;
      }
    }
  }

  public void handleCursorPos(double xpos, double ypos) {
    if (rotating) {
      double dx = xpos - lastMouseX;
      double dy = ypos - lastMouseY;
      yaw -= (float) (dx * ROTATE_SENSITIVITY);
      pitch -= (float) (dy * ROTATE_SENSITIVITY);
      pitch = Math.max(-PITCH_LIMIT, Math.min(PITCH_LIMIT, pitch));
    }
    lastMouseX = xpos;
    lastMouseY = ypos;
  }

  public void handleScroll(double yoffset) {
    distance *= (float) Math.exp(-yoffset * ZOOM_SENSITIVITY);
    distance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance));
  }

  public void onModeDeactivated() {
    rotating = false;
  }

  public void update(float dt) {
    float cosPitch = (float) Math.cos(pitch);
    float sinPitch = (float) Math.sin(pitch);
    float cosYaw = (float) Math.cos(yaw);
    float sinYaw = (float) Math.sin(yaw);
    position.set(distance * cosPitch * sinYaw,
                 distance * sinPitch,
                 distance * cosPitch * cosYaw);
    position.add(target);

    viewMatrix.identity().lookAt(position, target, new Vector3f(0, 1, 0));
    projMatrix.identity().perspective(fovY, aspect, nearPlane, farPlane);
  }

  public void setAspectRatio(float aspect) {
    this.aspect = aspect;
  }

  public Matrix4f viewMatrix() {
    return viewMatrix;
  }

  public Matrix4f projectionMatrix() {
    return projMatrix;
  }

  /** Camera world-space position. The returned vector is updated each {@link #update(float)} —
   *  callers should not retain the reference past the next update. */
  public Vector3f position() {
    return position;
  }
}
