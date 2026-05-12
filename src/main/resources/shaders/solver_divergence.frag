#version 410 core

in vec2 vUv;

uniform sampler3D uVelocity;
uniform int uSliceZ;
uniform int uGridSize;

out vec4 fragColor;

/**
 * Computes the velocity field's divergence with Stam's pre-multiplied convention:
 *   div = -h/2 * (dvx + dvy + dvz)
 * where dvx = v(x+1) - v(x-1), etc. The -h/2 factor makes the subsequent Jacobi solve come out
 * as `p_new = (sum_neighbors - div) / 6` with no extra scaling — matches Stam's 2D code shape
 * exactly, just extended to 3D.
 *
 * Output written to the .r channel of an R16F texture.
 */
void main() {
    float h = 1.0 / float(uGridSize);
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 tex = voxel / float(uGridSize);

    float vxR = texture(uVelocity, tex + vec3(h, 0.0, 0.0)).x;
    float vxL = texture(uVelocity, tex - vec3(h, 0.0, 0.0)).x;
    float vyU = texture(uVelocity, tex + vec3(0.0, h, 0.0)).y;
    float vyD = texture(uVelocity, tex - vec3(0.0, h, 0.0)).y;
    float vzF = texture(uVelocity, tex + vec3(0.0, 0.0, h)).z;
    float vzB = texture(uVelocity, tex - vec3(0.0, 0.0, h)).z;

    float div = -h * 0.5 * ((vxR - vxL) + (vyU - vyD) + (vzF - vzB));
    fragColor = vec4(div, 0.0, 0.0, 0.0);
}
