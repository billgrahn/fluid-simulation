#version 410 core

in vec2 vUv;

uniform sampler2D uDensity;
uniform float uExposure;  // multiplier so dim densities are visible

out vec4 fragColor;

// Cheap but pleasant heat-style colormap: black -> deep blue -> magenta -> orange -> white.
vec3 heatmap(float x) {
    x = clamp(x, 0.0, 1.0);
    vec3 c0 = vec3(0.00, 0.00, 0.00);
    vec3 c1 = vec3(0.10, 0.05, 0.40);
    vec3 c2 = vec3(0.70, 0.10, 0.50);
    vec3 c3 = vec3(0.95, 0.50, 0.10);
    vec3 c4 = vec3(1.00, 1.00, 0.85);
    if (x < 0.25)      return mix(c0, c1, x / 0.25);
    else if (x < 0.50) return mix(c1, c2, (x - 0.25) / 0.25);
    else if (x < 0.75) return mix(c2, c3, (x - 0.50) / 0.25);
    else               return mix(c3, c4, (x - 0.75) / 0.25);
}

void main() {
    float d = texture(uDensity, vUv).r * uExposure;
    fragColor = vec4(heatmap(d), 1.0);
}
