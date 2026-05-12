#version 410 core

in vec2 vUv;

uniform sampler3D uSourceField;   // the field being advected (density or velocity)
uniform sampler3D uVelocity;       // velocity field (RGBA16F, .xyz used)
uniform int uSliceZ;
uniform int uGridSize;
uniform float uDt;                 // timestep in seconds

out vec4 fragColor;

/**
 * Semi-Lagrangian advection: for each output voxel, look up the velocity at this voxel, trace a
 * ray backwards by -dt*v, sample the source field at that earlier position. Sampling uses linear
 * filtering so the result is smooth.
 *
 * Sample positions outside the volume are clamped via GL_CLAMP_TO_EDGE on the source texture, so
 * boundary handling is "the boundary value bleeds outward" — fine for this phase.
 */
void main() {
    // Voxel-space position of this fragment (cell-centered).
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);

    // Velocity in voxels/sec at this voxel.
    vec3 vel = texture(uVelocity, voxel / float(uGridSize)).xyz;

    // Trace back: where was this voxel's content one timestep ago?
    vec3 prevVoxel = voxel - uDt * vel;

    // Sample the source field at the previous position. Texture coords are normalized to [0,1].
    vec3 prevTex = prevVoxel / float(uGridSize);
    fragColor = texture(uSourceField, prevTex);
}
