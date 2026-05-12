#version 410 core

layout (location = 0) in vec3 aPosition;  // unit cube vertex in [-0.5, 0.5]^3

uniform mat4 uModel;
uniform mat4 uView;
uniform mat4 uProjection;

out vec3 vModelPos;  // pass through model-space position so the fragment shader can ray-march

void main() {
    vModelPos = aPosition;
    gl_Position = uProjection * uView * uModel * vec4(aPosition, 1.0);
}
