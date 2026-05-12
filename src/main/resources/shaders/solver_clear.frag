#version 410 core

uniform float uValue;

out vec4 fragColor;

/**
 * Writes a constant value to every voxel of the bound target. Used to seed pressure to zero at
 * solver startup. The vec4 output works for both R16F (only .r is stored) and RGBA16F targets.
 */
void main() {
    fragColor = vec4(uValue);
}
