#version 410 core

in vec2 vUv;

uniform sampler3D uVelocity;
uniform sampler3D uPressure;
uniform int uSliceZ;
uniform int uGridSize;

out vec4 fragColor;

/**
 * Subtracts the gradient of the pressure field from the velocity:
 *   v_new = v - grad(p) / (2h)
 *
 * After this pass, velocity is divergence-free up to the numerical precision of the Jacobi
 * solve. That's the property that makes Stable Fluids "stable" — incompressibility means mass
 * is neither created nor destroyed.
 */
void main() {
    float h = 1.0 / float(uGridSize);
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);
    vec3 tex = voxel / float(uGridSize);

    vec3 v = texture(uVelocity, tex).xyz;

    float pxR = texture(uPressure, tex + vec3(h, 0.0, 0.0)).r;
    float pxL = texture(uPressure, tex - vec3(h, 0.0, 0.0)).r;
    float pyU = texture(uPressure, tex + vec3(0.0, h, 0.0)).r;
    float pyD = texture(uPressure, tex - vec3(0.0, h, 0.0)).r;
    float pzF = texture(uPressure, tex + vec3(0.0, 0.0, h)).r;
    float pzB = texture(uPressure, tex - vec3(0.0, 0.0, h)).r;

    v.x -= 0.5 * (pxR - pxL) / h;
    v.y -= 0.5 * (pyU - pyD) / h;
    v.z -= 0.5 * (pzF - pzB) / h;

    fragColor = vec4(v, 0.0);
}
