#version 410 core

in vec3 vModelPos;

uniform sampler3D uDensity;
uniform vec3 uCameraModelPos;   // camera position in the volume's local model space
uniform float uExposure;        // density multiplier (visualization gain)
uniform float uStepSize;        // ray-march step in model-space units (volume is 1 unit cube)
uniform int uMaxSteps;          // hard upper bound on samples per ray

out vec4 fragColor;

// Same heatmap as the 2D fluid renderer for visual continuity.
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

// Slab method: returns true if the ray (ro, rd) hits the AABB [boxMin, boxMax]; tNear/tFar are the
// signed distances along the ray to the entry and exit points (negative if behind the camera).
bool intersectAABB(vec3 ro, vec3 rd, vec3 boxMin, vec3 boxMax, out float tNear, out float tFar) {
    vec3 invDir = 1.0 / rd;
    vec3 t0 = (boxMin - ro) * invDir;
    vec3 t1 = (boxMax - ro) * invDir;
    vec3 tmin = min(t0, t1);
    vec3 tmax = max(t0, t1);
    tNear = max(max(tmin.x, tmin.y), tmin.z);
    tFar  = min(min(tmax.x, tmax.y), tmax.z);
    return tFar > 0.0 && tFar > tNear;
}

void main() {
    // Ray in model space, from the camera through the current fragment.
    vec3 rayDir = normalize(vModelPos - uCameraModelPos);

    // Intersect with the volume bounding cube. Both faces of the cube are rasterized (culling is
    // off in the renderer) so the slab method handles "camera outside" and "camera inside" cases
    // uniformly.
    float tNear, tFar;
    if (!intersectAABB(uCameraModelPos, rayDir, vec3(-0.5), vec3(0.5), tNear, tFar)) {
        discard;
    }

    // Start at whichever is later: the cube entry or the camera itself (if we're inside).
    float tStart = max(tNear, 0.0);
    vec3 entry = uCameraModelPos + rayDir * tStart;
    float rayLength = tFar - tStart;
    int steps = min(uMaxSteps, int(rayLength / uStepSize));
    if (steps < 1) {
        discard;
    }

    vec3 rayStep = rayDir * uStepSize;
    vec3 pos = entry + rayStep * 0.5;  // sample at cell centers

    vec3 accumColor = vec3(0.0);
    float accumAlpha = 0.0;

    for (int i = 0; i < uMaxSteps; i++) {
        if (i >= steps) break;

        // Model space [-0.5, 0.5] → texture coords [0, 1]
        vec3 texCoord = pos + 0.5;
        float density = texture(uDensity, texCoord).r * uExposure;

        // Convert per-step density into per-step opacity. The 4.0 scale tunes how solid dense
        // regions look at typical step sizes; tweak to taste.
        float alpha = clamp(density * uStepSize * 4.0, 0.0, 1.0);
        vec3 color = heatmap(density);

        // Front-to-back compositing: accumulate weighted by remaining transparency.
        accumColor += (1.0 - accumAlpha) * color * alpha;
        accumAlpha += (1.0 - accumAlpha) * alpha;

        if (accumAlpha > 0.99) break;  // early-out once the ray is opaque

        pos += rayStep;
    }

    fragColor = vec4(accumColor, accumAlpha);
}
