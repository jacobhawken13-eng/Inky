#version 330

// Builds the final outline from the sharp entity mask and its blur, for Chams' styles.
//   Style.x  halo strength: how strongly the blur shows outside the entity (soft glow)
//   Style.y  fill: opacity of the entity's own shape
//   Style.z  edge: opacity of a crisp line hugging the shape
//   Style.w  band: above 0, the halo is a solid band wherever the blur is above this, instead of soft
// Inside the shape the entity's own colour is used; outside, the blur's colour.

uniform sampler2D MaskSampler;
uniform sampler2D BlurSampler;

layout(std140) uniform GlowStyle {
    vec4 Style;
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec4 mask = texture(MaskSampler, texCoord);
    vec4 blur = texture(BlurSampler, texCoord);
    vec2 t = 1.0 / vec2(textureSize(MaskSampler, 0));

    float inside = mask.a;
    float near = max(max(texture(MaskSampler, texCoord + vec2(t.x, 0.0)).a, texture(MaskSampler, texCoord - vec2(t.x, 0.0)).a),
                     max(texture(MaskSampler, texCoord + vec2(0.0, t.y)).a, texture(MaskSampler, texCoord - vec2(0.0, t.y)).a));
    float edge = near * (1.0 - inside);

    float halo = Style.w > 0.0 ? step(Style.w, blur.a) : clamp(blur.a * Style.x, 0.0, 1.0);
    halo *= 1.0 - inside;

    float alpha = max(max(halo, edge * Style.z), inside * Style.y);
    vec3 outside = blur.a > 0.001 ? blur.rgb / blur.a : mask.rgb;
    fragColor = vec4(inside > 0.5 ? mask.rgb : outside, alpha);
}
