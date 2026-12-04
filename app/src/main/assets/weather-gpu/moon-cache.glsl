#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D albedo;
uniform vec3 phaseLight;
uniform float illuminated;
uniform vec4 shadow;
void main(){
 vec2 q=(uv*2.-1.)*1.6;
 float radius=length(q);
 float aa=max(fwidth(radius),.001);
 float edge=1.-smoothstep(1.-aa,1.+aa,radius);
 vec3 n=vec3(q,sqrt(max(0.,1.-dot(q,q))));
 vec3 map=texture(albedo,q*.5+.5).rgb;
 vec3 relief=normalize(n+vec3(map.gb-.5,0.)*.36);
 float incidence=dot(relief,phaseLight);
 // Lommel-Seeliger shading preserves the brightness of the full Moon near its limb.
 float mu=max(n.z,.025),sunlight=max(0.,incidence);
 float disk=sunlight/(sunlight+mu)*smoothstep(-.012,.035,incidence);
 float reflectance=pow(map.r,3.1);
 float earthshine=.011*(1.-illuminated);
 vec3 tint=vec3(1.01,1.,.975);
 if(shadow.w>0.){
    float d=length(q-shadow.xy);
    float penumbra=smoothstep(shadow.z,shadow.w,d);
    float rim=smoothstep(.18,1.,d/shadow.z);
    vec3 copper=mix(vec3(.095,.016,.006),vec3(.47,.13,.038),rim);
    tint=mix(copper,tint*(.075+.925*penumbra),smoothstep(shadow.z-.11,shadow.z+.23,d));
 }
 color=vec4(tint*reflectance*(1.68*disk+earthshine)*edge,1.);
}
