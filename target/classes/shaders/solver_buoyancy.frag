#version 410 core

in vec2 vUv;

uniform sampler3D uVelocity;
uniform sampler3D uDensity;
uniform int uSliceZ;
uniform int uGridSize;
uniform float uBuoyancy;    // upward acceleration per unit density (voxels/sec²)
uniform float uDt;

out vec4 fragColor;

/**
 * Adds an upward force to the velocity field, proportional to local density. This is the only
 * source of motion in 3b.3 — the prescribed corkscrew is gone, replaced by "hot smoke rises."
 * The buoyancy coefficient (uBuoyancy) determines how vigorous the plume is.
 */
void main() {
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 tex = voxel / float(uGridSize);

    vec3 v = texture(uVelocity, tex).xyz;
    float d = texture(uDensity, tex).r;

    v.y += d * uBuoyancy * uDt;
    fragColor = vec4(v, 0.0);
}
