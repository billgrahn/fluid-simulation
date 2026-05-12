package com.iteris.fluidsim;

import com.iteris.fluidsim.render.Camera;
import com.iteris.fluidsim.render.DebugRenderer;
import com.iteris.fluidsim.render.DomainBoundsRenderer;
import com.iteris.fluidsim.render.Fluid2DRenderer;
import com.iteris.fluidsim.render.VolumeRenderer;
import com.iteris.fluidsim.render.VolumeTexture;
import com.iteris.fluidsim.sim.Fluid2D;
import com.iteris.fluidsim.sim.Solver3D;
import com.iteris.fluidsim.sim.VolumeFields;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;

import java.nio.IntBuffer;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_MULTISAMPLE;
import static org.lwjgl.opengl.GL20.GL_SHADING_LANGUAGE_VERSION;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.system.MemoryUtil.NULL;

/**
 * Application entry point. Owns the GLFW window, the OpenGL context, and the active interaction
 * mode. Routes input to the active subsystem (cube demo or 2D fluid).
 */
public final class App {

  private static final int WINDOW_WIDTH = 1280;
  private static final int WINDOW_HEIGHT = 720;
  private static final String WINDOW_TITLE = "fluid-simulation — Phase 3a";

  /** Edge length of the procedural test volume. 128³ = ~8 MB at R16F. */
  private static final int VOLUME_SIZE = 128;

  // 3D fluid interaction (non-final so Phase 5a keyboard tuning can adjust them)
  /** Brush radius for 3D injection, as a fraction of grid size. */
  private float fluid3DBrushFraction = 0.08f;
  /** Density added per frame at the cursor (peak, soft falloff). */
  private float fluid3DInjectDensity = 0.30f;
  /** Drag → force scale. Larger = drag pushes the fluid harder. */
  private float fluid3DForceScale = 0.05f;

  private static final int FLUID_GRID_SIZE = 256;
  private static final float FLUID_DT = 1f / 60f;
  private static final float FLUID_DIFFUSION = 0.0f;
  private static final float FLUID_VISCOSITY = 0.01f;
  /** Force magnitude per-pixel of mouse drag, applied at the cell under the cursor. */
  private static final float MOUSE_FORCE_SCALE = 6.0f;
  /** Density injected per right-click (or per frame held). */
  private static final float MOUSE_DENSITY = 100.0f;
  /** Radius (in cells) of the soft brush used when injecting density / forces. */
  private static final int MOUSE_BRUSH_RADIUS = 3;

  enum Mode { CUBE_DEMO, FLUID_2D, VOLUME_3D, FLUID_3D }

  private long window;
  private int framebufferWidth;
  private int framebufferHeight;

  private Camera camera;
  private DebugRenderer cube;
  private Fluid2D fluid;
  private Fluid2DRenderer fluidRenderer;
  private VolumeTexture volumeTexture;
  private VolumeRenderer volumeRenderer;
  private DomainBoundsRenderer domainBoundsRenderer;
  private Solver3D solver3D;

  private Mode mode = Mode.CUBE_DEMO;

  // Mouse state for fluid mode
  private double prevCursorX;
  private double prevCursorY;
  private double cursorX;
  private double cursorY;
  private boolean fluidLeftDown;
  private boolean fluidRightDown;

  // 3D fluid interaction state — tracked separately from camera-orbit so we can distinguish
  // "shift+left to push fluid" from "plain left to orbit camera."
  private boolean fluid3DForceActive;
  private boolean fluid3DDensityActive;

  // Phase 5a: pause / single-step + FPS log
  private boolean paused = false;
  private boolean stepRequested = false;
  private long lastFpsLogNanos = System.nanoTime();
  private int framesSinceLastFpsLog = 0;

  public static void main(String[] args) {
    new App().run();
  }

  private void run() {
    init();
    try {
      loop();
    } finally {
      shutdown();
    }
  }

  private void init() {
    GLFWErrorCallback.createPrint(System.err).set();

    if (!glfwInit()) {
      throw new IllegalStateException("Failed to initialize GLFW");
    }

    glfwDefaultWindowHints();
    glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
    glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
    // macOS caps OpenGL at 4.1; Phase 3+ uses fragment-shader GPGPU instead of compute shaders.
    glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
    glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
    glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
    glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
    glfwWindowHint(GLFW_SAMPLES, 4);

    window = glfwCreateWindow(WINDOW_WIDTH, WINDOW_HEIGHT, WINDOW_TITLE, NULL, NULL);
    if (window == NULL) {
      throw new RuntimeException("Failed to create GLFW window — OpenGL 4.1 not available?");
    }

    setupInputCallbacks();

    // Center the window on the primary monitor
    try (var stack = stackPush()) {
      IntBuffer w = stack.mallocInt(1);
      IntBuffer h = stack.mallocInt(1);
      glfwGetWindowSize(window, w, h);
      var vidmode = glfwGetVideoMode(glfwGetPrimaryMonitor());
      if (vidmode != null) {
        glfwSetWindowPos(window, (vidmode.width() - w.get(0)) / 2, (vidmode.height() - h.get(0)) / 2);
      }
    }

    glfwMakeContextCurrent(window);
    glfwSwapInterval(1);
    glfwShowWindow(window);

    GL.createCapabilities();
    glEnable(GL_DEPTH_TEST);
    glEnable(GL_MULTISAMPLE);
    glClearColor(0.05f, 0.07f, 0.10f, 1.0f);

    System.out.printf("OpenGL: %s%n", glGetString(GL_VERSION));
    System.out.printf("GLSL:   %s%n", glGetString(GL_SHADING_LANGUAGE_VERSION));
    System.out.printf("Vendor: %s%n", glGetString(GL_VENDOR));
    System.out.printf("Renderer: %s%n", glGetString(GL_RENDERER));

    camera = new Camera();
    cube = new DebugRenderer();
    fluid = new Fluid2D(FLUID_GRID_SIZE, FLUID_DT, FLUID_DIFFUSION, FLUID_VISCOSITY);
    fluidRenderer = new Fluid2DRenderer(FLUID_GRID_SIZE);

    volumeTexture = new VolumeTexture(VOLUME_SIZE);
    volumeRenderer = new VolumeRenderer();
    // Match the renderer's step size to the volume resolution.
    volumeRenderer.setStepSize(1.0f / VOLUME_SIZE);
    volumeRenderer.setMaxSteps(VOLUME_SIZE * 3);  // worst-case diagonal
    // Lift dim densities into the visible part of the heatmap so the smoke shows clear
    // shape/color from any angle. Bumped from 2.5 → 4.0 to show the diffused top of the plume,
    // which gets smeared thin by repeated semi-Lagrangian advection.
    volumeRenderer.setExposure(4.0f);

    solver3D = new Solver3D(VOLUME_SIZE);
    domainBoundsRenderer = new DomainBoundsRenderer();

    System.out.println();
    System.out.println("Controls:");
    System.out.println("  Modes: 1=cube, 2=2D fluid, 3=3D volume (procedural), 4=3D fluid (GPU solver)  [current: " + mode + "]");
    System.out.println("  2D fluid: left-drag = force, right-drag = density, R = reset");
    System.out.println("  3D fluid: shift+left-drag = force, right-drag = density");
    System.out.println("  3D camera: plain left-drag = orbit, scroll = zoom");
    System.out.println();
    System.out.println("  Live tuning (3D fluid only — hold Shift for bigger step):");
    System.out.println("    Q / A    buoyancy  -/+");
    System.out.println("    W / S    dt        halve / double");
    System.out.println("    E / D    jacobi    -/+");
    System.out.println("    T / G    exposure  -/+");
    System.out.println("    Y / H    source amount  -/+   (set to 0 to disable ambient plume)");
    System.out.println("    F / V    force scale    -/+");
    System.out.println("  Actions:");
    System.out.println("    Space    pause/run");
    System.out.println("    N        single step (when paused)");
    System.out.println("    R        reset fluid");
    System.out.println("    Esc      quit");
  }

  private void setupInputCallbacks() {
    glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> {
      if (action != GLFW_PRESS && action != GLFW_REPEAT) {
        return;
      }
      boolean fluid3D = (mode == Mode.FLUID_3D);
      boolean shift = (mods & GLFW_MOD_SHIFT) != 0;

      // Mode switches & global actions are PRESS-only (no auto-repeat).
      if (action == GLFW_PRESS) {
        switch (key) {
          case GLFW_KEY_ESCAPE -> { glfwSetWindowShouldClose(win, true); return; }
          case GLFW_KEY_1 -> { setMode(Mode.CUBE_DEMO); return; }
          case GLFW_KEY_2 -> { setMode(Mode.FLUID_2D); return; }
          case GLFW_KEY_3 -> { setMode(Mode.VOLUME_3D); return; }
          case GLFW_KEY_4 -> { setMode(Mode.FLUID_3D); return; }
          case GLFW_KEY_SPACE -> {
            if (fluid3D) {
              paused = !paused;
              System.out.println("[ctrl] " + (paused ? "paused" : "running"));
            }
            return;
          }
          case GLFW_KEY_N -> {
            if (fluid3D && paused) {
              stepRequested = true;
              System.out.println("[ctrl] single step");
            }
            return;
          }
          case GLFW_KEY_R -> {
            if (mode == Mode.FLUID_2D) {
              fluid.reset();
              System.out.println("[ctrl] 2D fluid reset");
            } else if (fluid3D) {
              solver3D.reset();
              System.out.println("[ctrl] 3D fluid reset");
            }
            return;
          }
          default -> { /* fall through to tuning keys */ }
        }
      }

      // Live-tuning keys — accept REPEAT so holding bumps continuously. Only active in FLUID_3D.
      if (!fluid3D) {
        return;
      }
      float mul = shift ? 4f : 1f;
      switch (key) {
        // Buoyancy (Q/A)
        case GLFW_KEY_Q -> {
          solver3D.setBuoyancy(Math.max(0f, solver3D.getBuoyancy() - 5f * mul));
          System.out.printf("[tune] buoyancy = %.1f%n", solver3D.getBuoyancy());
        }
        case GLFW_KEY_A -> {
          solver3D.setBuoyancy(solver3D.getBuoyancy() + 5f * mul);
          System.out.printf("[tune] buoyancy = %.1f%n", solver3D.getBuoyancy());
        }
        // dt halve/double (W/S) — Shift makes the change happen in one press instead of needing
        // multiple presses to converge.
        case GLFW_KEY_W -> {
          float newDt = Math.max(1f / 480f, solver3D.getDt() * (shift ? 0.25f : 0.5f));
          solver3D.setDt(newDt);
          System.out.printf("[tune] dt = %.5f s  (~%.0f Hz)%n", newDt, 1f / newDt);
        }
        case GLFW_KEY_S -> {
          float newDt = Math.min(1f / 15f, solver3D.getDt() * (shift ? 4f : 2f));
          solver3D.setDt(newDt);
          System.out.printf("[tune] dt = %.5f s  (~%.0f Hz)%n", newDt, 1f / newDt);
        }
        // Jacobi iterations (E/D)
        case GLFW_KEY_E -> {
          solver3D.setJacobiIterations(Math.max(1, solver3D.getJacobiIterations() - (int) (2 * mul)));
          System.out.printf("[tune] jacobi iterations = %d%n", solver3D.getJacobiIterations());
        }
        case GLFW_KEY_D -> {
          solver3D.setJacobiIterations(Math.min(100, solver3D.getJacobiIterations() + (int) (2 * mul)));
          System.out.printf("[tune] jacobi iterations = %d%n", solver3D.getJacobiIterations());
        }
        // Exposure (T/G)
        case GLFW_KEY_T -> {
          float newExp = Math.max(0.1f, currentExposure() - 0.5f * mul);
          volumeRenderer.setExposure(newExp);
          System.out.printf("[tune] exposure = %.2f%n", newExp);
        }
        case GLFW_KEY_G -> {
          float newExp = currentExposure() + 0.5f * mul;
          volumeRenderer.setExposure(newExp);
          System.out.printf("[tune] exposure = %.2f%n", newExp);
        }
        // Ambient source amount (Y/H)
        case GLFW_KEY_Y -> {
          solver3D.setSourceAmount(Math.max(0f, solver3D.getSourceAmount() - 0.05f * mul));
          System.out.printf("[tune] source amount = %.3f%n", solver3D.getSourceAmount());
        }
        case GLFW_KEY_H -> {
          solver3D.setSourceAmount(solver3D.getSourceAmount() + 0.05f * mul);
          System.out.printf("[tune] source amount = %.3f%n", solver3D.getSourceAmount());
        }
        // Force scale (F/V)
        case GLFW_KEY_F -> {
          fluid3DForceScale = Math.max(0.001f, fluid3DForceScale - 0.01f * mul);
          System.out.printf("[tune] force scale = %.3f%n", fluid3DForceScale);
        }
        case GLFW_KEY_V -> {
          fluid3DForceScale += 0.01f * mul;
          System.out.printf("[tune] force scale = %.3f%n", fluid3DForceScale);
        }
        default -> { /* no-op */ }
      }
    });

    glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
      double[] xs = new double[1];
      double[] ys = new double[1];
      glfwGetCursorPos(win, xs, ys);
      cursorX = xs[0];
      cursorY = ys[0];

      if (mode == Mode.CUBE_DEMO || mode == Mode.VOLUME_3D) {
        camera.handleMouseButton(button, action, cursorX, cursorY);
      } else if (mode == Mode.FLUID_3D) {
        boolean shiftHeld = (mods & GLFW_MOD_SHIFT) != 0;
        if (button == GLFW_MOUSE_BUTTON_LEFT) {
          if (action == GLFW_PRESS && shiftHeld) {
            // Shift+left → force injection. Don't engage camera orbit.
            fluid3DForceActive = true;
            prevCursorX = cursorX;
            prevCursorY = cursorY;
          } else {
            // Plain left (or release of any left) → camera orbit
            camera.handleMouseButton(button, action, cursorX, cursorY);
            if (action == GLFW_RELEASE) {
              fluid3DForceActive = false;
            }
          }
        } else if (button == GLFW_MOUSE_BUTTON_RIGHT) {
          fluid3DDensityActive = (action == GLFW_PRESS);
        }
      } else if (mode == Mode.FLUID_2D) {
        if (button == GLFW_MOUSE_BUTTON_LEFT) {
          fluidLeftDown = (action == GLFW_PRESS);
          if (action == GLFW_PRESS) {
            // Zero the delta on press so the very first force application has dx = 0.
            prevCursorX = cursorX;
            prevCursorY = cursorY;
          }
        } else if (button == GLFW_MOUSE_BUTTON_RIGHT) {
          fluidRightDown = (action == GLFW_PRESS);
        }
      }
    });

    glfwSetCursorPosCallback(window, (win, xpos, ypos) -> {
      cursorX = xpos;
      cursorY = ypos;
      if (mode == Mode.CUBE_DEMO || mode == Mode.VOLUME_3D) {
        camera.handleCursorPos(xpos, ypos);
      } else if (mode == Mode.FLUID_3D) {
        // Don't orbit while injecting force — that lets the user drag-to-push fluid steadily
        // without the camera also swinging around.
        if (!fluid3DForceActive) {
          camera.handleCursorPos(xpos, ypos);
        }
      }
      // Fluid mode reads cursor + prevCursor in applyFluidMouseInput, where prevCursor is updated
      // only after the delta is consumed. Updating prev here would lose the cumulative drag delta
      // when several cursor events fire between frames.
    });

    glfwSetScrollCallback(window, (win, xoffset, yoffset) -> {
      if (mode == Mode.CUBE_DEMO || mode == Mode.VOLUME_3D || mode == Mode.FLUID_3D) {
        camera.handleScroll(yoffset);
      }
    });
  }

  private void setMode(Mode next) {
    if (mode == next) {
      return;
    }
    if (mode == Mode.CUBE_DEMO) {
      camera.onModeDeactivated();
    }
    mode = next;
    fluidLeftDown = false;
    fluidRightDown = false;
    fluid3DForceActive = false;
    fluid3DDensityActive = false;
    System.out.println("Mode: " + mode);
  }

  private void loop() {
    double lastTime = glfwGetTime();
    while (!glfwWindowShouldClose(window)) {
      double now = glfwGetTime();
      float dt = (float) (now - lastTime);
      lastTime = now;

      try (var stack = stackPush()) {
        IntBuffer w = stack.mallocInt(1);
        IntBuffer h = stack.mallocInt(1);
        glfwGetFramebufferSize(window, w, h);
        framebufferWidth = w.get(0);
        framebufferHeight = h.get(0);
      }
      glViewport(0, 0, framebufferWidth, framebufferHeight);
      camera.setAspectRatio((float) framebufferWidth / (float) framebufferHeight);

      if (mode == Mode.FLUID_2D) {
        applyFluidMouseInput();
        fluid.step();
        fluidRenderer.update(fluid);
      } else {
        camera.update(dt);
        if (mode == Mode.VOLUME_3D) {
          // Phase 3a: re-upload a CPU-animated procedural volume each frame so we can see motion
          // without a solver.
          float[] data = VolumeFields.smokePlume(VOLUME_SIZE, (float) now);
          volumeTexture.upload(data);
        } else if (mode == Mode.FLUID_3D) {
          applyFluid3DMouseInput();
          if (!paused || stepRequested) {
            solver3D.step();
            stepRequested = false;
          }
          maybeLogFps();
        }
      }

      // Slightly lifted clear color in 3D modes so the darker end of the heatmap (deep blue /
      // magenta) contrasts; the wireframe domain bounds also need a mid-tone behind them.
      if (mode == Mode.VOLUME_3D || mode == Mode.FLUID_3D) {
        glClearColor(0.18f, 0.20f, 0.24f, 1.0f);
      } else {
        glClearColor(0.05f, 0.07f, 0.10f, 1.0f);
      }
      glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
      if (mode == Mode.FLUID_2D) {
        fluidRenderer.render();
      } else if (mode == Mode.VOLUME_3D) {
        volumeTexture.bind(0);
        volumeRenderer.render(camera, camera.position());
        domainBoundsRenderer.render(camera);
      } else if (mode == Mode.FLUID_3D) {
        solver3D.densityTexture().bind(0);
        volumeRenderer.render(camera, camera.position());
        domainBoundsRenderer.render(camera);
      } else {
        cube.render(camera, (float) now);
      }

      glfwSwapBuffers(window);
      glfwPollEvents();
    }
  }

  private void applyFluidMouseInput() {
    if (!fluidLeftDown && !fluidRightDown) {
      // Keep prev synced even when no buttons are held, so the next press starts with dx=0.
      prevCursorX = cursorX;
      prevCursorY = cursorY;
      return;
    }
    // Window coordinates (origin top-left, Y down) → grid coordinates (origin bottom-left, Y up).
    int wxv;
    int wyv;
    try (var stack = stackPush()) {
      IntBuffer w = stack.mallocInt(1);
      IntBuffer h = stack.mallocInt(1);
      glfwGetWindowSize(window, w, h);
      wxv = w.get(0);
      wyv = h.get(0);
    }
    int gridI = clamp((int) (cursorX / wxv * FLUID_GRID_SIZE) + 1, 1, FLUID_GRID_SIZE);
    int gridJ = clamp((int) ((1.0 - cursorY / wyv) * FLUID_GRID_SIZE) + 1, 1, FLUID_GRID_SIZE);

    if (fluidLeftDown) {
      double dx = cursorX - prevCursorX;
      double dy = cursorY - prevCursorY;
      // Map screen-space delta to grid-space velocity (Y inverted for OpenGL convention).
      float fx = (float) (dx * MOUSE_FORCE_SCALE);
      float fy = (float) (-dy * MOUSE_FORCE_SCALE);
      brushVelocity(gridI, gridJ, fx, fy);
    }
    if (fluidRightDown) {
      brushDensity(gridI, gridJ, MOUSE_DENSITY);
    }

    prevCursorX = cursorX;
    prevCursorY = cursorY;
  }

  private static int clamp(int v, int lo, int hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  private float currentExposure() {
    return volumeRenderer != null ? volumeRenderer.getExposure() : 1.0f;
  }

  /** Logs FPS once per second when in FLUID_3D mode. Free; doesn't allocate or stall the GPU. */
  private void maybeLogFps() {
    framesSinceLastFpsLog++;
    long now = System.nanoTime();
    long elapsed = now - lastFpsLogNanos;
    if (elapsed >= 1_000_000_000L) {
      double fps = framesSinceLastFpsLog * 1_000_000_000.0 / elapsed;
      System.out.printf("[fps] %.1f%n", fps);
      lastFpsLogNanos = now;
      framesSinceLastFpsLog = 0;
    }
  }

  /**
   * Per-frame 3D fluid input handler. When the user is holding shift+left or right, computes the
   * voxel coords under the cursor by intersecting the camera ray with a plane through the volume
   * center (normal to the view direction), then routes the input to the solver as
   * density/velocity injection.
   */
  private void applyFluid3DMouseInput() {
    if (!fluid3DForceActive && !fluid3DDensityActive) {
      prevCursorX = cursorX;
      prevCursorY = cursorY;
      return;
    }

    Vector3f voxel = pickVoxelOnCenterPlane(cursorX, cursorY);
    if (voxel == null) {
      prevCursorX = cursorX;
      prevCursorY = cursorY;
      return;
    }

    float brushRadius = VOLUME_SIZE * fluid3DBrushFraction;

    if (fluid3DDensityActive) {
      solver3D.injectDensityAt(voxel, brushRadius, fluid3DInjectDensity);
    }

    if (fluid3DForceActive) {
      double dx = cursorX - prevCursorX;
      double dy = cursorY - prevCursorY;
      if (dx != 0 || dy != 0) {
        // Map screen-space drag delta to a world-space direction via the camera's axes.
        Vector3f camRight = new Vector3f();
        Vector3f camUp = new Vector3f();
        camera.viewMatrix().positiveX(camRight);
        camera.viewMatrix().positiveY(camUp);

        // Force vector in world coords (unit cube space), then scale to voxel coords. A 1-unit
        // world displacement covers the whole grid, so multiplying by VOLUME_SIZE turns the force
        // into voxels-per-second.
        Vector3f force = new Vector3f();
        camRight.mul((float) (dx * fluid3DForceScale), force);
        Vector3f upScaled = new Vector3f();
        camUp.mul((float) (-dy * fluid3DForceScale), upScaled);
        force.add(upScaled).mul(VOLUME_SIZE);

        solver3D.injectVelocityAt(voxel, brushRadius, force);
      }
    }

    prevCursorX = cursorX;
    prevCursorY = cursorY;
  }

  /**
   * Converts a window-space cursor position into voxel coords inside the simulation domain.
   *
   * <p>Unprojects the cursor to a world-space ray (origin = near plane, direction toward far),
   * then intersects with the plane through the volume center whose normal is the camera's view
   * direction. The world hit point is converted to voxel coords (volume is the unit cube
   * {@code [-0.5, 0.5]} in world space, so {@code voxel = (world + 0.5) * gridSize}).</p>
   *
   * @return voxel coords clamped to {@code [0, gridSize-1]}, or {@code null} if the ray is
   *         parallel to the plane or pointing the wrong way
   */
  private Vector3f pickVoxelOnCenterPlane(double mouseX, double mouseY) {
    int windowWidth;
    int windowHeight;
    try (var stack = stackPush()) {
      var w = stack.mallocInt(1);
      var h = stack.mallocInt(1);
      glfwGetWindowSize(window, w, h);
      windowWidth = w.get(0);
      windowHeight = h.get(0);
    }
    if (windowWidth <= 0 || windowHeight <= 0) {
      return null;
    }

    // GLFW's mouse Y is from the top, viewport Y is from the bottom — flip.
    float winX = (float) mouseX;
    float winY = windowHeight - (float) mouseY;
    int[] viewport = {0, 0, windowWidth, windowHeight};

    // Combined view-projection. JOML's unproject() inverts internally.
    Matrix4f vp = new Matrix4f(camera.projectionMatrix()).mul(camera.viewMatrix());

    Vector3f nearPt = new Vector3f();
    Vector3f farPt = new Vector3f();
    vp.unproject(winX, winY, 0f, viewport, nearPt);
    vp.unproject(winX, winY, 1f, viewport, farPt);

    Vector3f rayOrigin = new Vector3f(nearPt);
    Vector3f rayDir = new Vector3f(farPt).sub(nearPt).normalize();

    // Camera forward direction in world space (camera looks down -Z in camera space).
    Vector3f camForward = new Vector3f();
    camera.viewMatrix().positiveZ(camForward).negate();

    // Plane: P · n = 0 (passes through origin = volume center, normal = camForward).
    float denom = rayDir.dot(camForward);
    if (Math.abs(denom) < 1e-6f) {
      return null;
    }
    float t = -rayOrigin.dot(camForward) / denom;
    if (t < 0) {
      return null;
    }

    Vector3f hit = new Vector3f(rayDir).mul(t).add(rayOrigin);

    // World [-0.5, 0.5] → voxel [0, gridSize]
    Vector3f voxel = new Vector3f(hit).add(0.5f, 0.5f, 0.5f).mul(VOLUME_SIZE);
    voxel.x = Math.max(0, Math.min(VOLUME_SIZE - 1, voxel.x));
    voxel.y = Math.max(0, Math.min(VOLUME_SIZE - 1, voxel.y));
    voxel.z = Math.max(0, Math.min(VOLUME_SIZE - 1, voxel.z));
    return voxel;
  }

  private void brushVelocity(int ci, int cj, float fx, float fy) {
    int r = MOUSE_BRUSH_RADIUS;
    float r2 = r * r;
    for (int dj = -r; dj <= r; dj++) {
      for (int di = -r; di <= r; di++) {
        float d2 = di * di + dj * dj;
        if (d2 > r2) {
          continue;
        }
        float falloff = 1f - (float) Math.sqrt(d2) / r;
        fluid.addVelocity(ci + di, cj + dj, fx * falloff, fy * falloff);
      }
    }
  }

  private void brushDensity(int ci, int cj, float amount) {
    int r = MOUSE_BRUSH_RADIUS;
    float r2 = r * r;
    for (int dj = -r; dj <= r; dj++) {
      for (int di = -r; di <= r; di++) {
        float d2 = di * di + dj * dj;
        if (d2 > r2) {
          continue;
        }
        float falloff = 1f - (float) Math.sqrt(d2) / r;
        fluid.addDensity(ci + di, cj + dj, amount * falloff);
      }
    }
  }

  private void shutdown() {
    if (solver3D != null) {
      solver3D.close();
    }
    if (domainBoundsRenderer != null) {
      domainBoundsRenderer.close();
    }
    if (volumeRenderer != null) {
      volumeRenderer.close();
    }
    if (volumeTexture != null) {
      volumeTexture.close();
    }
    if (fluidRenderer != null) {
      fluidRenderer.close();
    }
    if (cube != null) {
      cube.dispose();
    }
    if (window != NULL) {
      glfwDestroyWindow(window);
    }
    glfwTerminate();
    var cb = glfwSetErrorCallback(null);
    if (cb != null) {
      cb.free();
    }
  }
}
