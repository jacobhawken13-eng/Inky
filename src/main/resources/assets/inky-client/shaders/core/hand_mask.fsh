#version 330

// StreamProof: erases the overlay wherever your hand is. Right after the hand is drawn, the game's
// depth buffer holds only the hand (it is cleared just before, to 0, which means nothing is
// there), so any depth above 0 is a hand pixel. Blending with (zero, one minus source alpha) turns
// those overlay pixels fully transparent, so ESP and XRay boxes sit behind the hand as they do in
// the normal game.

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    if (texture(InSampler, texCoord).r <= 0.0) discard;
    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
}
