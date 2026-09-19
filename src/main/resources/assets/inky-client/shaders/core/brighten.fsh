#version 330

// StreamProof private brightness: lifts dark areas of the game frame for the overlay only, so the
// stream keeps the normal lighting.
//
// Two lifts are blended. Raising red, green and blue each to a strong power pulls them towards one
// another: on its own that drained the colour and gave the whole view a flat grey wash. Scaling
// the colour by how much its brightness is lifted keeps hue and saturation, but on its own it
// turned night's faint blue tint into a strong blue cast. Half of each keeps the colours of blocks
// and ores without tinting the scene. Where the scaled lift would pass white, it eases back to the
// per-channel one so highlights roll off instead of clipping.

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

const float LIFT = 0.5;              // brightness exponent: lower lifts darks more
const float KEEP_COLOUR = 0.5;       // 0: per-channel lift (grey), 1: brightness lift (full colour)
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec3 c = texture(InSampler, texCoord).rgb;
    float l = dot(c, LUMA);
    float lifted = pow(l, LIFT);
    vec3 scaled = c * (lifted / max(l, 1e-4));
    vec3 channel = pow(c, vec3(LIFT));
    float over = clamp(max(max(scaled.r, scaled.g), scaled.b) - 1.0, 0.0, 1.0);
    vec3 colour = mix(scaled, channel, over);
    fragColor = vec4(clamp(mix(channel, colour, KEEP_COLOUR), 0.0, 1.0), 1.0);
}
