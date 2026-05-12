#version 410 core

layout (location = 0) in vec2 aPosition;  // NDC coords in [-1, 1]

out vec2 vUv;  // [0, 1]

void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vUv = aPosition * 0.5 + 0.5;
}
