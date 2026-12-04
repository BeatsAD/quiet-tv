#version 300 es
// Quiet TV V13 native port. Light transport/noise adapted from Open Water (MIT).
// Copyright (c) 2026 Leonxlnx. See assets/licenses/open-water-MIT.txt.
precision highp float;precision highp int;
flat in vec3 grain;flat in int species;in vec2 local;in float opacity;in float illumination;out vec4 color;uniform int kind;uniform vec3 tint;
void main(){
 vec3 body=tint;
 float mask=0.;
 if(species==1){
    float t=.5+.5*local.y;
    float width=mix(.56,1.,t);
    float x=local.x/width;
    float streak=exp(-x*x*mix(5.4,2.8,grain.y));
    float glint=exp(-65.*pow(abs(t-(.52+.23*grain.x)),2.));
    // A faint refracted edge keeps a backlit streak readable against pale sky.
    float edge=exp(-14.*(x+.37)*(x+.37))*.34;
    body=mix(tint+vec3(.14*glint),vec3(.18,.25,.31),edge/(streak+edge+.001));
    mask=(streak+edge)*smoothstep(0.,.52,t)*(1.-smoothstep(.72,1.,t))*(.69+.50*glint);
 }else if(species==6||species==8){
    mask=exp(-dot(local,local)*3.2)*(1.-smoothstep(.7,1.,length(local)));
 }
 if(species==2){
    float a=atan(local.y,local.x+.00001);
    float rim=.66+.11*sin(3.*a)+.08*cos(5.*a+illumination);
    mask=(1.-smoothstep(rim-.20,rim+.14,length(local)))*(.78-.12*local.y);
 }
 if(species==4||species==5){
    // Tumbling, uneven ice with a cloudy centre, a translucent rim and
    // a short exposure trail aligned with the fall direction.
    vec2 q=vec2(local.x,(local.y-.16)*1.52);
    float spin=grain.z;
    vec2 face=mat2(cos(spin),sin(spin),-sin(spin),cos(spin))*q;
    face.x*=1.+.32*grain.x;
    float r=max(length(face),max(abs(face.x+.36*face.y),abs(face.y-.22*face.x))*1.12);
    float aa=.11+.19*grain.y+min(.30,.52*fwidth(r));
    float solid=1.-smoothstep(.72-aa,.76+aa,r);
    float trail=exp(-4.8*q.x*q.x)*smoothstep(-1.,.14,local.y)*(1.-smoothstep(.1,.5,local.y));
    float glint=exp(-18.*dot(face-vec2(.24,-.27),face-vec2(.24,-.27)));
    float milk=1.-smoothstep(.08,.68,r);
    body=mix(vec3(.26,.36,.44),vec3(.85,.91,.96),.28+.55*milk-.22*q.x+.16*q.y)+.52*glint;
    mask=(.78+.16*milk)*solid+.23*trail*(1.-solid);
 }
 if(species==8)body=vec3(.79,.88,.93);
 float a=min(1.,mask*opacity);color=vec4(body*illumination*a,a);
}