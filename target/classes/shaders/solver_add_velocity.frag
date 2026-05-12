#version 410 core

in vec2 vUv;

uniform sampler3D uPrevVelocity;
uniform int uSliceZ;
uniform int uGridSize;
uniform vec3 uBrushPos;       // voxel coords
uniform float uBrushRadius;   // voxels
uniform vec3 uForce;          // voxels/sec² of force to apply at brush center

out vec4 fragColor;

/**
 * Adds a vector force to the velocity field at a brush position. Mirrors solver_add_density.frag
 * structure exactly — soft squared falloff so the brush edge blends smoothly. Used by ad-hoc
 * user-driven force injection (Shift+left-drag).
 */
void main() {
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 tex = voxel / float(uGridSize);

    vec3 prev = texture(uPrevVelocity, tex).xyz;

    vec3 d = voxel - uBrushPos;
    float dist2 = dot(d, d);
    float r2 = uBrushRadius * uBrushRadius;
    float falloff = max(0.0, 1.0 - dist2 / r2);
    falloff *= falloff;  // smoother edge

    vec3 v = prev + uForce * falloff;
    fragColor = vec4(v, 0.0);
}
