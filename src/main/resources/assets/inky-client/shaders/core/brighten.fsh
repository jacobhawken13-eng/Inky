#version 330

// StreamProof private brightness: lifts dark areas of the game frame for the overlay only, so the
// stream keeps the normal lighting. A strong gamma lift keeps highlights from clipping to white.

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec3 c = texture(InSampler, texCoord).rgb;
    vec3 lifted = pow(c, vec3(0.38));
    fragColor = vec4(mix(c, lifted, 0.9), 1.0);
}
