#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float Gray;

in vec2 texCoord0;

out vec4 fragColor;

// The texture's colours are already multiplied by its alpha, so scaling all four channels keeps the edges clean.
void main() {
    vec4 color = texture(Sampler0, texCoord0);
    vec3 faded = mix(color.rgb, vec3(dot(color.rgb, vec3(0.299, 0.587, 0.114))), 0.75) * 0.6;
    fragColor = vec4(mix(color.rgb, faded, Gray), color.a) * ColorModulator;
}
