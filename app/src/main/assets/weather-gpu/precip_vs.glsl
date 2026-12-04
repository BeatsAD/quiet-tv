#version 300 es
// Quiet TV V13 native port. Light transport/noise adapted from Open Water (MIT).
// Copyright (c) 2026 Leonxlnx. See assets/licenses/open-water-MIT.txt.
precision highp float;precision highp int;
layout(location=0) in vec2 position;
uniform float time;uniform float wind;uniform int kind;uniform vec2 viewSize;
uniform float dropWidth;uniform float fallScale;uniform float nightAmount;uniform vec2 lightCenter;uniform vec3 flash;
uniform float amount;uniform float snowStreak;uniform vec2 rainBand;
flat out vec3 grain;flat out int species;out vec2 local;out float opacity;out float illumination;
float random(uint x){x=(x^(x>>16u))*2246822519u;x=(x^(x>>13u))*3266489917u;return float(x>>8u)/16777216.;}
void main(){
 uint id=uint(gl_InstanceID);float a=random(id*1597334677u+31u),b=random(id*3812015801u+73u);
 species=kind;
 if(kind==3)species=a<.56?1:2;
 if(kind==4)species=a<.36?1:4;
 if(kind==5)species=a<.28?1:5;
 if(kind==7)species=a<.96?1:2;
 bool liquid=species==1,ice=species==4||species==5;
 bool airborne=species==6||species==8;
 float z=mix(.45,1.4,random(id*2798796415u+17u));
 float life=(liquid||ice?mix(.9,2.3,a):mix(7.,15.,a))*sqrt(z)/fallScale;
 float size=random(id*91771u+57u),depth=random(id*37139u+101u);
 if(liquid||ice){
    // Many fine, distant drops and a few faster foreground streaks.
    z=mix(1.65,.48,depth*depth);
    life=(ice?.69:1.02)*sqrt(z)*mix(1.42,.72,size)/fallScale;
 }
 float age=(time+b*life)/life,cycle=floor(age),u=fract(age);
 uint birth=id*2798796415u+uint(cycle)*747796405u;
 float x=mix(-1.4,1.4,random(birth+49u));
 // Depth changes apparent size and speed. Keep the fall angle independent of depth.
 float lateral=wind*mix(.83,1.17,b)+mix(-.009,.009,a);
 float phase=time*(.64+.35*b)+float(id)*1.73;
 float sway=species==2?(.028*sin(phase)+.011*sin(phase*1.7+a*6.28))/sqrt(z):0.;
 vec2 center=vec2(x+lateral*2.8*(u-.5)+sway,1.4-2.8*u);
 if(airborne){
    float heading=wind>0.?1.:-1.;
    center=vec2(heading*(fract(time*(species==8?.24:.12)/z+a)*2.8-1.4),
                b*2.4-1.2+.07*sin(time*.62+a*21.)-u*.09);
 }
 vec2 axis=liquid||ice||snowStreak>0.?normalize(vec2(lateral*viewSize.x/viewSize.y,-1.)):vec2(0.,1.);
 if(airborne)axis=normalize(vec2(wind>0.?1.:-1.,.06*cos(time*.6+a*21.)-.045));
 if(species==2&&snowStreak<.2){
    float rotation=a*6.283+time*(b-.5)*1.9;
    axis=vec2(sin(rotation),cos(rotation));
 }
 vec2 side=vec2(-axis.y,axis.x);
 float radius=liquid?.55*dropWidth/z:(1.25+random(birth+91u)*2.3)/z;
 if(airborne)radius=(species==8?.7:1.2)/z;
 float scale=viewSize.y/1080.;
 float focus=smoothstep(.72,1.,depth);
 float variation=random(birth+613u);
 grain=vec3(variation,focus,time*(3.+size*5.)+b*21.);
 if(liquid)radius=max(1.,scale*(dropWidth*(.48+.56*size)/z+1.4*focus));
 if(ice)radius=max(1.15,scale*((species==5?2.85:1.45)*(.55+.85*size)/z+.65*focus));
 float slope=lateral*viewSize.x/viewSize.y;
 float velocity=sqrt(1.+slope*slope);
 float travel=viewSize.y*1.4*velocity/life;
 float length=mix(radius,max(radius,2.*travel/90.),snowStreak);
 if(liquid)length=max(2.*radius,travel*mix(.003,.010,variation));
 if(ice)length=radius+travel*.0019;
 if(airborne)length=(species==8?22.:2.)/z;
 if(species==2)radius*=.48+.43*abs(cos(time*(.45+a)+b*18.));
 vec2 offset=side*position.x*radius+axis*position.y*length;
 gl_Position=vec4(center+offset*2./viewSize,0.,1.);local=position;
 opacity=(airborne?(species==8?.15:.42):liquid?.40:.78)/sqrt(z)*(1.-smoothstep(1.12,1.38,abs(center.y)));
 if(liquid||ice){
    float strength=mix(.42,1.,variation)*mix(.67,1.,size);
    opacity*=strength*(1.-.42*focus)*(liquid?1.65:1.24);
    if(liquid)opacity*=.92+.08*sin(phase*2.3);
 }
 opacity*=amount*mix(1.,.8,snowStreak);if(rainBand.y>0.)opacity*=1.-smoothstep(rainBand.y*.4,rainBand.y,abs(center.x-rainBand.x));
 vec2 delta=(center-lightCenter)*vec2(viewSize.x/viewSize.y,1.);
 vec2 lightningDelta=(center-flash.xy)*vec2(viewSize.x/viewSize.y,1.);
 illumination=mix(1.,.45+.55*exp(-dot(delta,delta)*.42),nightAmount)+flash.z*.35*exp(-dot(lightningDelta,lightningDelta)*1.6);
}