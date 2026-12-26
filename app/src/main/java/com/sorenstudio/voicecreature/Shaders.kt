package com.sorenstudio.voicecreature

object Shaders {
    private const val H = "#version 300 es\nprecision highp float;\n"

    const val QUAD_V = H + """
in vec2 aPos; out vec2 vUV;
void main(){ vUV=aPos*.5+.5; gl_Position=vec4(aPos,0.,1.); }"""

    /** Lòng biển đêm: nền sâu, vệt sáng từ trên, mây sinh quang nhuốm màu sinh vật. */
    const val BG_F = H + """
in vec2 vUV; out vec4 o; uniform float uT,uAsp,uGlow; uniform vec3 uTint,uTint2; uniform vec2 uCen;
float h(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}
float fb(vec2 p){return n(p)*.55+n(p*2.1+3.7)*.28+n(p*4.3+9.1)*.17;}
void main(){
 vec2 p=vec2((vUV.x-.5)*uAsp,vUV.y-.5);
 vec3 c=mix(vec3(.004,.008,.026),vec3(.012,.045,.105),smoothstep(-.1,1.1,vUV.y));
 float a=p.x/(1.55-vUV.y);
 float ray=n(vec2(a*7.+uT*.05,uT*.07))*n(vec2(a*17.-uT*.04,4.+uT*.05));
 c+=vec3(.05,.16,.24)*ray*smoothstep(.25,1.15,vUV.y)*.95;
 vec2 q=p*2.2+vec2(uT*.012,-uT*.02);
 float m=fb(q+fb(q*1.3+uT*.03)*1.1);
 c+=uTint*pow(m,3.)*.15*(.45+uGlow);
 float d=length(p-uCen);
 c+=uTint*exp(-d*d*9.)*.13*uGlow+uTint2*exp(-d*3.6)*.075*uGlow;
 o=vec4(c,1.);
}"""

    const val BODY_V = H + """
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUV;
uniform mat4 uM; out vec3 vP,vN; out vec2 vUV;
void main(){vP=aP;vN=aN;vUV=aUV;gl_Position=uM*vec4(aP,1.);}"""

    const val BODY_F = H + """
in vec3 vP,vN; in vec2 vUV; out vec4 o;
uniform vec3 uA,uB,uC; uniform float uT,uVeins,uSpots,uCrack,uHeat,uEgg,uFade; uniform float uEnv[32];
float h(vec2 p){return fract(sin(dot(p,vec2(41.3,289.1)))*43758.5453);}
vec2 h2(vec2 p){return vec2(h(p),h(p+17.3));}
void main(){
 vec3 N=normalize(vN),V=normalize(vec3(0.,0.,6.2)-vP);
 float nv=abs(dot(N,V)),f=1.-nv,rim=pow(f,2.4);
 vec3 col=mix(uA,uB,smoothstep(0.,1.,f+.28*sin(vUV.y*6.-uT*.7)));
 vec3 iri=.5+.5*cos(6.2832*(f*1.15+vUV.y*.55+uT*.05+vec3(0.,.33,.67)));
 col=mix(col,iri*1.1,.30*f);
 float fold=abs(cos(vUV.x*3.14159*uVeins));
 float vein=smoothstep(.93,1.,fold)*smoothstep(.02,.2,vUV.y)*(1.-uEgg);
 float ring=smoothstep(.86,1.,sin(vUV.y*46.+sin(vUV.x*6.2832*uVeins)*1.2))*smoothstep(.45,1.,vUV.y)*(1.-uEgg);
 vec2 g=vUV*vec2(30.,17.); vec2 id=floor(g); vec2 q=fract(g)-.5-(h2(id)-.5)*.5;
 float tw=.55+.45*sin(uT*(1.+2.*h(id+3.))+h(id)*40.);
 float spot=smoothstep(.24,.02,length(q))*step(1.-uSpots*.55,h(id+9.))*tw;
 int ei=int(clamp(vUV.y,0.,1.)*30.); float e=mix(uEnv[ei],uEnv[ei+1],fract(vUV.y*30.));
 float en=uEnv[0];
 vec3 L=col*(.085+rim*1.25)+uA*pow(nv,3.)*(.10+.30*en);
 L+=uB*vein*(.22+.6*e)+uB*ring*.10+uC*spot*(.55+1.1*e);
 L+=mix(uC,vec3(1.),.25)*e*(.16+.95*rim);
 float key=pow(max(dot(reflect(-V,N*sign(dot(N,V))),normalize(vec3(-.35,.8,.55))),0.),26.);
 L+=vec3(.8,.95,1.)*key*.55;
 if(uCrack>.001){
  vec2 cp=vUV*vec2(11.,8.); vec2 ci=floor(cp),cf=fract(cp); float a=9.,b=9.;
  for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){vec2 k=vec2(float(x),float(y)); vec2 w=ci+k; w.x=mod(w.x,11.);
   vec2 r=k+h2(w)*.85-cf; float dd=dot(r,r); if(dd<a){b=a;a=dd;}else if(dd<b)b=dd;}
  float line=smoothstep(.10,.0,sqrt(b)-sqrt(a));
  float grow=smoothstep(0.,.18,uCrack*1.25-abs(vUV.y-.46)*1.5-h(ci)*.22);
  L+=mix(uC,vec3(1.,.96,.85),.65)*line*grow*3.2;
 }
 L+=uHeat*(uB*.5+vec3(.5))*(.35+rim);
 float al=(.26+.5*rim)*uFade;
 o=vec4(L*uFade*.5,al);
}"""

    const val STRAND_V = H + """
layout(location=0) in vec3 aP; layout(location=1) in vec3 aA;
uniform mat4 uM; out vec3 vA;
void main(){vA=aA;gl_Position=uM*vec4(aP,1.);}"""

    /** vA = (ngang -1..1, dọc 0..1, số thứ tự). */
    const val STRAND_F = H + """
in vec3 vA; out vec4 o; uniform vec3 uA,uB,uC; uniform float uT,uFade,uTip; uniform float uEnv[32];
void main(){
 float s=vA.y, pr=exp(-vA.x*vA.x*4.5), core=exp(-vA.x*vA.x*40.);
 int ei=int(clamp(s,0.,1.)*30.); float e=mix(uEnv[ei],uEnv[ei+1],fract(s*30.));
 float bead=pow(.5+.5*cos(s*44.-uT*1.6+vA.z*2.4),14.);
 vec3 c=mix(uA,uB,s);
 float fade=mix(pow(1.-s,.7),1.,uTip);
 vec3 L=c*pr*(.22+.55*core)*fade+uC*bead*core*.75*fade+mix(uC,vec3(1.),.35)*e*(pr*.5+core)*1.25*fade;
 L+=uTip*uC*smoothstep(.86,1.,s)*pr*1.9;
 o=vec4(L*uFade*.5,0.);
}"""

    const val POINT_V = H + """
layout(location=0) in vec4 aP; layout(location=1) in vec4 aC;
uniform mat4 uM; uniform float uPx; out vec4 vC;
void main(){vC=aC;gl_Position=uM*vec4(aP.xyz,1.);gl_PointSize=clamp(aP.w*uPx/gl_Position.w,1.,220.);}"""

    /** alpha màu > 1 → vẽ thành bong bóng thay vì đốm sáng. */
    const val POINT_F = H + """
in vec4 vC; out vec4 o;
void main(){ vec2 p=gl_PointCoord*2.-1.; float d=length(p);
 float glow=exp(-d*d*4.2)*smoothstep(1.,.7,d)+exp(-d*d*40.)*.9;
 float bub=smoothstep(.98,.86,d)*(pow(d,5.)*.9+.04)+exp(-dot(p-vec2(-.38,-.42),p-vec2(-.38,-.42))*30.)*.9;
 float k=vC.a>1.?bub*(vC.a-1.):glow*vC.a;
 o=vec4(vC.rgb*k*.5,0.);}"""

    const val FACE_V = H + """
in vec2 aPos; uniform mat4 uM; uniform vec3 uCenter; uniform vec2 uHalf; uniform float uRot; out vec2 vP;
void main(){vP=aPos*1.15; vec2 q=vP*uHalf; float c=cos(uRot),s=sin(uRot);
 gl_Position=uM*vec4(uCenter+vec3(q.x*c-q.y*s,q.x*s+q.y*c,0.),1.);}"""

    /** uKind 0 = mắt, 1 = miệng. */
    const val FACE_F = H + """
in vec2 vP; out vec4 o; uniform float uKind,uOpen,uFade,uTeary; uniform vec2 uLook; uniform vec3 uB,uC;
void main(){
 vec3 c=vec3(0.); float a=0.; vec2 p=vP;
 if(uKind<.5){
  float op=max(uOpen,.02);
  if(op<.13){ float y=p.y+.32-p.x*p.x*.42; a=smoothstep(.15,.06,abs(y))*smoothstep(.95,.8,abs(p.x)); c=vec3(.01,.012,.05); }
  else {
   vec2 e=vec2(p.x,p.y/op); float d=length(e); a=smoothstep(1.,.93,d);
   vec2 q=e-uLook*.24; float r=length(q);
   c=vec3(.012,.014,.055);
   float iris=smoothstep(.95,.80,r)*smoothstep(.48,.70,r);
   c+=mix(uB,uC,.5+.5*q.y)*iris*(.07+.85*smoothstep(.35,-.85,q.y));
   c+=uC*smoothstep(.98,.90,d)*smoothstep(.80,.93,d)*.35;
   vec2 k=vec2(p.x,p.y/max(op,.6))-uLook*.12;
   c+=vec3(1.)*smoothstep(.29,.23,length(k-vec2(-.30,.36)))*1.25;
   c+=vec3(1.)*smoothstep(.15,.10,length(k-vec2(.30,-.28)))*.8;
   c+=vec3(.75,.9,1.)*uTeary*smoothstep(.45,.2,length(k-vec2(.05,-.58)))*.35;
  }
 } else {
  if(uOpen<.10){ float y=p.y+.35-p.x*p.x*.85; a=smoothstep(.17,.07,abs(y))*smoothstep(.85,.68,abs(p.x)); c=vec3(.01,.012,.05); }
  else { vec2 e=vec2(p.x/(.48+.2*uOpen),(p.y)/(.28+.72*uOpen)); float d=length(e); a=smoothstep(1.,.9,d);
   c=mix(vec3(.07,.01,.06),vec3(.95,.32,.45),smoothstep(-.1,-.75,e.y)); }
 }
 o=vec4(c*a*uFade*.5,a*uFade);
}"""

    const val COPY_F = H + """
in vec2 vUV; out vec4 o; uniform sampler2D uTex; void main(){o=vec4(texture(uTex,vUV).rgb*.5,1.);}"""

    const val DOWN_F = H + """
in vec2 vUV; out vec4 o; uniform sampler2D uTex; uniform vec2 uPx; uniform float uCut;
void main(){ vec3 c=vec3(0.);
 for(int y=0;y<2;y++)for(int x=0;x<2;x++) c+=texture(uTex,vUV+(vec2(float(x),float(y))*2.-1.)*uPx).rgb;
 c*=.25; float l=max(c.r,max(c.g,c.b)); o=vec4(c*smoothstep(uCut,uCut+.28,l),1.);}"""

    const val BLUR_F = H + """
in vec2 vUV; out vec4 o; uniform sampler2D uTex; uniform vec2 uDir;
void main(){ vec3 c=texture(uTex,vUV).rgb*.227;
 c+=(texture(uTex,vUV+uDir*1.385).rgb+texture(uTex,vUV-uDir*1.385).rgb)*.316;
 c+=(texture(uTex,vUV+uDir*3.231).rgb+texture(uTex,vUV-uDir*3.231).rgb)*.0703; o=vec4(c,1.);}"""

    const val FINAL_F = H + """
in vec2 vUV; out vec4 o; uniform sampler2D uTex,uB1,uB2; uniform float uT,uFlash,uAsp,uShock,uDim; uniform vec2 uCen; uniform vec3 uTint;
float h(vec2 p){return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453);}
void main(){
 vec2 uv=vUV, d=(uv-uCen)*vec2(uAsp,1.); float r=length(d);
 float w=exp(-pow((r-uShock*1.25)*9.,2.))*(1.-smoothstep(.2,1.,uShock))*step(.001,uShock);
 uv-=normalize(d+1e-5)/vec2(uAsp,1.)*w*.045;
 float ab=.0011+.006*w; vec2 q=(uv-.5)*ab*2.;
 vec3 c=vec3(texture(uTex,uv+q).r,texture(uTex,uv).g,texture(uTex,uv-q).b)*2.;
 c+=texture(uB1,uv).rgb*1.05+texture(uB2,uv).rgb*1.25;
 c+=uTint*w*.35;
 c+=mix(uTint,vec3(1.),.6)*uFlash*(1.5*exp(-r*r*5.)+.45);
 c*=1.-uDim*.55;
 c=1.-exp(-c*1.35);
 c=mix(vec3(dot(c,vec3(.3,.6,.1))),c,1.12);
 vec2 v=vUV-.5; c*=1.-dot(v,v)*.75;
 c+=(h(vUV*vec2(911.,1733.)+fract(uT)*7.)-.5)*.014;
 o=vec4(c,1.);
}"""
}
