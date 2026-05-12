#version 410 core

in vec2 vUv;

uniform sampler3D uPrevDensity;
uniform int uSliceZ;        // current Z slice being rendered (0..gridSize-1)
uniform int uGridSize;      // edge length of the volume in voxels
uniform vec3 uSourcePos;    // source center in voxel coords [0..gridSize-1]
uniform float uSourceRadius;// radius in voxels for the gaussian-ish brush
uniform float uSourceAmount;// amount added per frame at the source center

out float fragColor;

void main() {
    // Voxel coordinates of this fragment within the volume.
    vec3 voxel = vec3(vUv * float(uGridSize), float(uSliceZ) + 0.5);

    // Sample existing density at this voxel.
    vec3 texCoord = (voxel + vec3(0.0)) / float(uGridSize);
    float prev = texture(uPrevDensity, texCoord).r;

    // Soft brush: density falls off with distance from source.
    vec3 d = voxel - uSourcePos;
    float dist2 = dot(d, d);
    float r2 = uSourceRadius * uSourceRadius;
    float falloff = max(0.0, 1.0 - dist2 / r2);
    float source = uSourceAmount * falloff * falloff;  // squared for smoother edge

    fragColor = prev + source;
}
