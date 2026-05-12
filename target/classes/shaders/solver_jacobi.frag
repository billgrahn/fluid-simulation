#version 410 core

in vec2 vUv;

uniform sampler3D uPressure;     // previous iteration's pressure
uniform sampler3D uDivergence;
uniform int uSliceZ;
uniform int uGridSize;

out vec4 fragColor;

/**
 * One Jacobi iteration of the 3D Poisson solve Laplacian(p) = div(v). With Stam's
 * pre-multiplied divergence (-h/2 factored in) the per-voxel update reduces to:
 *
 *   p_new = (div + sum_neighbors_p) / 6
 *
 * Note: in 2D Stam divides by 4 (4 face-neighbors); 3D has 6. Running this ~30–40 times per
 * frame is enough to drive the velocity field toward divergence-free at 64³ resolution.
 */
void main() {
    float h = 1.0 / float(uGridSize);
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 tex = voxel / float(uGridSize);

    float pxR = texture(uPressure, tex + vec3(h, 0.0, 0.0)).r;
    float pxL = texture(uPressure, tex - vec3(h, 0.0, 0.0)).r;
    float pyU = texture(uPressure, tex + vec3(0.0, h, 0.0)).r;
    float pyD = texture(uPressure, tex - vec3(0.0, h, 0.0)).r;
    float pzF = texture(uPressure, tex + vec3(0.0, 0.0, h)).r;
    float pzB = texture(uPressure, tex - vec3(0.0, 0.0, h)).r;

    float div = texture(uDivergence, tex).r;

    float p = (div + pxR + pxL + pyU + pyD + pzF + pzB) / 6.0;
    fragColor = vec4(p, 0.0, 0.0, 0.0);
}
