#version 300 es
precision mediump float;
in vec2 uv;
uniform sampler2D previous;
uniform float opacity;
out vec4 color;
void main(){color=vec4(texture(previous,uv).rgb,opacity);}
