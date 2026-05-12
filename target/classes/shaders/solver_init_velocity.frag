#version 410 core

in vec2 vUv;

uniform int uSliceZ;
uniform int uGridSize;
uniform float uUpward;     // base upward velocity in voxels/sec
uniform float uSwirl;      // angular swirl factor

out vec4 fragColor;

/**
 * Prescribed velocity field used by Phase 3b.2 before the project step exists. Constant upward
 * component plus a small horizontal swirl about the central vertical axis. The result is
 * approximately divergence-free in the central column (rotation has zero divergence) and only
 * weakly compressive near the cube faces — adequate for first-iteration visual motion.
 */
void main() {
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 center = vec3(uGridSize) * 0.5;
    vec3 d = voxel - center;

    // Horizontal swirl: tangent vector around the Y axis.
    vec3 vel = vec3(
        -d.z * uSwirl,
         uUpward,
         d.x * uSwirl
    );

    fragColor = vec4(vel, 0.0);
}
