#version 330

// One direction of a gaussian blur over the entity outline mask, for Chams' glow styles. Colour
// and coverage are blurred together: the mask is clear where nothing is drawn, so the result is
// the colour premultiplied by how much of it reached this pixel.

uniform sampler2D InSampler;

layout(std140) uniform GlowBlur {
    vec2 BlurDir;
    float Radius;
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 dir = BlurDir / vec2(textureSize(InSampler, 0));
    float sigma = max(Radius * 0.5, 0.5);
    int r = int(ceil(Radius));
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = -r; i <= r; i++) {
        float w = exp(-float(i * i) / (2.0 * sigma * sigma));
        sum += texture(InSampler, texCoord + dir * float(i)) * w;
        total += w;
    }
    fragColor = sum / total;
}
