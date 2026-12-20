// The preview and Android share 1920 × 1080 design coordinates and a nine-second clock.
// Keep random seeds local to a frame so a still is identical to the same instant in playback.
export function holidayMotion(g,images,theme,textOffset){
  function makeCanvas(w,h){
    const c=document.createElement('canvas')
    c.width=w;c.height=h
    return c
  }
  const PI=Math.PI,TAU=2*PI,{sin,cos,sqrt,pow,exp,max,min,abs,atan2}=Math
  const limit=(x,a=0,b=1)=>max(a,min(x,b))
  const ramp=(a,b,x)=>limit((x-a)/(b-a))
  function smooth(a,b,x){let t=ramp(a,b,x);return t*t*(3-2*t)}
  const lerp=(a,b,f)=>a+(b-a)*f
  function random(seed){let s=seed>>>0;return()=>{s=(Math.imul(1664525,s)+1013904223)>>>0;return s/4294967296}}
  const rgb=(r,g,b)=>'rgb('+Math.round(r)+','+Math.round(g)+','+Math.round(b)+')'
  const cache=new Map()
  function spot(key){
    if(cache.has(key))return cache.get(key)
    let c=makeCanvas(128,128),a=c.getContext('2d'),r=a.createRadialGradient(64,64,0,64,64,64)
    for(const [x,o] of [[0,'ff'],[.06,'ee'],[.14,'a3'],[.27,'4d'],[.45,'26'],[.7,'0c'],[1,'00']])r.addColorStop(x,key+o)
    a.fillStyle=r;a.fillRect(0,0,128,128);cache.set(key,c);return c
  }
  function glow(x,y,size,tint,alpha,h=size){
    if(alpha<.004||size<=0)return
    g.globalAlpha=limit(alpha);g.drawImage(spot(tint),x-size,y-h,2*size,2*h)
  }
  function ellipse(x,y,w,h,c,a,angle=0){
    if(a<.004)return
    g.globalAlpha=limit(a);g.fillStyle=c;g.beginPath();g.ellipse(x,y,w,h,angle,0,TAU);g.fill()
  }
  function twinkle(x,y,r,alpha,rot=0,color='#fff5cf'){
    if(alpha<.01)return
    glow(x,y,r*2,'#ffbc6d',.4*alpha)
    g.save();g.translate(x,y);g.rotate(rot);g.globalAlpha=limit(alpha);g.fillStyle=color
    g.beginPath();g.moveTo(0,-r);g.quadraticCurveTo(.11*r,-.12*r,.7*r,0);g.quadraticCurveTo(.11*r,.12*r,0,r);g.quadraticCurveTo(-.11*r,.12*r,-.7*r,0);g.quadraticCurveTo(-.11*r,-.12*r,0,-r);g.fill();g.restore()
  }
  function stroke(x0,y0,x1,y1,width,tint,alpha){
    if(alpha<.003)return
    g.globalAlpha=limit(alpha);g.strokeStyle=tint;g.lineWidth=width;g.beginPath();g.moveTo(x0,y0);g.lineTo(x1,y1);g.stroke()
  }
  function safe(x,y,avoidText=true){
    const fade=(1-smooth(684,751,y))*smooth(1,36,y)
    const controls=1-(1-smooth(635,712,x))*(1-smooth(244,320,y))
    const corner=1-smooth(1710,1790,x)*(1-smooth(135,186,y))
    const tx=x-textOffset
    const words=avoidText?1-smooth(552,636,tx)*(1-smooth(1110,1202,tx))*smooth(317,390,y)*(1-smooth(582,649,y)):0
    return fade*controls*corner*words
  }
  function segment(x,y,len,w,angle,c1,c2,alpha){
    g.save();g.translate(x,y);g.rotate(angle);g.globalAlpha=alpha
    let grad=g.createLinearGradient(0,-w,0,w)
    grad.addColorStop(0,c1);grad.addColorStop(.44,c2);grad.addColorStop(.78,c1);grad.addColorStop(1,c2)
    g.fillStyle=grad;g.fillRect(-len*.5,-w*.5,len,w);g.restore()
  }
  function frame(id,t,a){
    g.save()
    g.lineCap='round';g.lineJoin='round'
    if(id==='spring')pyro(t,a)
    if(id==='new-year')parade(t,a)
    if(id==='christmas')sleighFlight(t,a)
    g.globalCompositeOperation='source-over'
    g.globalAlpha=a;g.drawImage(images.art,1150,148)
    if(id==='moon')moonflight(t,a)
    if(id==='christmas')flurries(t,a)
    if(id==='spring')springLight(t,a)
    if(id==='new-year')watchGlints(t,a)
    g.restore()
  }

  // Two offset canters. Anatomical shoulder, elbow, carpus, hip, hock and hoof pivots.
  function joint(p,len,angle){return [p[0]+len*sin(angle),p[1]+len*cos(angle)]}
  function bone(p,q,r,k,color,a){
    let h=atan2(q[1]-p[1],q[0]-p[0]),L=Math.hypot(q[0]-p[0],q[1]-p[1])
    g.save();g.translate(p[0],p[1]);g.rotate(h);g.globalAlpha=a
    let d=g.createLinearGradient(0,-r,0,r)
    d.addColorStop(0,color[0]);d.addColorStop(.28,color[1]);d.addColorStop(.7,color[2]);d.addColorStop(1,color[3]);g.fillStyle=d
    g.beginPath();g.moveTo(0,-r);g.bezierCurveTo(.47*L,-r,.61*L,-k,L,-k);g.arc(L,0,k,-PI/2,PI/2)
    g.bezierCurveTo(L*.58,k*.8,.43*L,r,0,r);g.arc(0,0,r,PI/2,1.5*PI);g.fill();g.restore()
  }
  const darkCoat=['#b27a4a','#87502f','#582c1c','#422315'],lightCoat=['#f5c285','#c48548','#a15a25','#784223'],fetlock=['#e4b988','#bb885b','#895332','#522f22'],hoofTone=['#a97652','#69402c','#40271c','#281914']
  function leg(front,near,phase,a){
    const p=phase+(near?0:1.22), swing=cos(p),load=sin(p),thigh=near?lightCoat:darkCoat,cannon=near?fetlock:darkCoat
    let hip=[(front?16.6:-52.8)+(near?0:4.3),11.9],knee,ankle,foot,angle
    if(front){
      knee=joint(hip,13,.06+.68*swing+.11*load)
      ankle=joint(knee,24,.48+.78*swing-.38*load)
      angle=-.29+1.12*swing-1.14*load
      foot=joint(ankle,25,angle)
    }else{
      knee=joint(hip,23,.20-.71*swing-.18*load)
      ankle=joint(knee,24,-.96-.53*swing+.08*load)
      angle=-.31-.85*swing-.78*load
      foot=joint(ankle,23,angle)
    }
    const hoof=joint(foot,6.2,angle+.28)
    bone(ankle,foot,3.25,2.05,cannon,a)
    bone(knee,ankle,front?5.8:6,3.35,thigh,a)
    bone(hip,knee,front?8.6:10.6,front?5.6:5.4,thigh,a)
    bone(foot,hoof,2.85,2.45,hoofTone,a)
    if(near){
    ellipse(hip[0],hip[1],3.2,3.2,'#6f4018',a)
    ellipse(hip[0],hip[1],2.72,2.72,'#df9c37',a);ellipse(hip[0]+.4,hip[1]-.85,1.55,1.12,'#ffe3a2',a)
    }
  }
  function route(x){return 325+202/(1+exp((x-234)/91))-126/(1+exp((821-x)/63))-69/(1+exp((1320-x)/94))+5.5*sin(x/136)}
  function depth(x){return 1.005-.346*exp(-(((x-615)/178)**2))-.64*smooth(940,1620,x)}
  function course(x){return Math.atan((route(x+25)-route(x-25))/50)}
  function carriage(t){
    const x=-439+t*245-161*smooth(5.95,8.9,t)
    return {x,y:route(x)+4*sin(t*3.1),s:depth(x),r:course(x)*.59+.026*sin(t*4.12),a:(1-smooth(7.74,8.65,t))*smooth(-493,-140,x)}
  }
  function stag(c,j,t){
    const x=c.x+(j?445:246)*(.93-.474*smooth(908,1480,c.x)-.08*exp(-(((c.x-386)/157)**2)))
    const phase=t*7.36+j*1.53, s=depth(x)*(j?.94:1.015)
    return {x,y:route(x)-s*(7.9*cos(phase)+2.1*sin(phase*2))-(j?2:0),p:phase,r:course(x)*.67-.04+.074*sin(phase-.4),s,a:1-smooth(7.74,8.65,t)}
  }
  function local(o,x,y){return [o.x+o.s*(x*cos(o.r)-y*sin(o.r)),o.y+o.s*(x*sin(o.r)+y*cos(o.r))]}
  function rigTransform(o){g.translate(o.x,o.y);g.rotate(o.r);g.scale(o.s,o.s)}
  function drawStag(o,a){
    if(o.a<.001||o.x< -105)return
    g.save();rigTransform(o);a*=o.a
    leg(true,false,o.p,a);leg(false,false,o.p,a)
    g.globalAlpha=a;g.drawImage(images.deer,-76.8,-76,153.6,102.4)
    leg(false,true,o.p,a);leg(true,true,o.p,a)
    ellipse(42.7,-2.7,1.1,.85,'#ffedb4',a)
    g.restore()
  }
  function rein(from,to,sag,a,shade){
    if(a<.01)return
    let m=(from[0]+to[0])/2,v=(from[1]+to[1])/2+sag
    g.globalAlpha=a;g.lineWidth=shade?1.85:2.25;g.strokeStyle=shade?'#a54328':'#7c2f19';g.beginPath();g.moveTo(...from);g.quadraticCurveTo(m,v,...to);g.stroke()
    g.globalAlpha=.86*a;g.strokeStyle='#efb765';g.lineWidth=.72;g.beginPath();g.moveTo(from[0],from[1]-1);g.quadraticCurveTo(m,v-1,to[0],to[1]-1);g.stroke()
  }
  function sleighFlight(t,a){
    const c=carriage(t),one=stag(c,0,t),two=stag(c,1,t),rng=random(439)
    // Each spark leaves the rear runner and drifts with its own velocity.
    g.globalCompositeOperation='lighter'
    for(let i=0;i<158;i++){
      let u=(t*1.03+rng())%1,age=u*1.35,v=carriage(t-age),p=local(v,-103,69)
      let x=p[0]+age*(6+rng()*58),y=p[1]+(rng()-.5)*(9+80*age)+17*age*age,br=(1-u)**1.6*a*v.a*safe(x,y)*(.35+.65*sin(t*8+i*756)**2),s=.6+2*rng()
      if(x<-9||x>1925||br<.01)continue
      if(i%20===0)twinkle(x,y,4.3+s,br,t*.55)
      else {glow(x,y,s*4.6,'#ffac3a',br*.78);ellipse(x,y,s,s*.83,'#ffefac',br)}
    }
    g.globalCompositeOperation='source-over'
    if(c.x> -150&&c.a>.001){
      g.save();rigTransform(c);g.globalAlpha=a*c.a;g.drawImage(images.santa,-123,-82,246,164);g.restore()
    }
    drawStag(two,a); drawStag(one,a)
    for(let i=0;i<2;i++){
      let m=i?8:0
      rein(local(c,i?65:57,-19+m),local(one,8,-6+m),13+2.8*sin(t*5.3+i),a*c.a*one.a,i)
      rein(local(one,27,-18+m),local(two,6,-6+m),9+2.8*sin(t*5.9+i),a*one.a*two.a,i)
    }
    if(c.x>0)twinkle(...local(c,-54,2),6.6,a*c.a*max(0,sin(t*5.4))**8,.2)
  }
  function flurries(t,a){
    let rnd=random(551)
    for(let i=0;i<92;i++){
      let z=rnd(),x=rnd()*1922+sin(t*1.42+5*i)*z*20-t*(6+z*4),y=(rnd()*921+t*(30+z*46))%920-84
      let av=a*safe(x,y)*(.25+.51*z)*(.72+.28*sin(2*t+i*4.13)),sz=.72+z*z*2.12
      if(av<.01||x<0)continue
      if(i%12===0)twinkle(x,y,4+z*3,av,t*.35,'#f0faff')
      else {glow(x,y,sz*3.1,'#d9f1ff',av*.49);ellipse(x,y,sz,sz*.95,'#fffdfa',av)}
    }
    for(const [j,p] of [[1,[1530,317]],[2,[1828,264]],[3,[1661,502]],[4,[1741,583]]]){
    let k=a*(.5+.5*cos(t*3.45+j*2.1))**2;twinkle(...p,j===3?10:6,k,.18)
    }
  }


  // Silk is a strip with two independently shaded edges and a travelling twist.
  function drape(pts,al,colors,edged=true){
    let prev=[]
    for(let i=0;i<pts.length;i++){
      const u=i/(pts.length-1),[x,y,z,w,tilt,luma,base]=pts[i],one=pts[max(i-1,0)],two=pts[min(i+1,pts.length-1)],th=atan2(two[1]-one[1],two[0]-one[0])+PI*.5
      let W=w*cos(tilt),dx=W*cos(th)-w*.24*sin(tilt)*sin(th),dy=W*sin(th)+w*.24*sin(tilt)*cos(th)
      let now=[x-dx,y-dy,x+dx,y+dy]
      if(i){
        const [low,mid,hi]=colors
        let b=limit(luma),v=b*2,from=v<1?low:mid,to=v<1?mid:hi
        let k=limit(al*base)
        if(k>.003){
          let color=rgb(...from.map((c,j)=>lerp(c,to[j],v%1+(v===2?1:0))))
          const ex=.32*(x-one[0]),ey=.32*(y-one[1])
          g.fillStyle=color;g.globalAlpha=k;g.beginPath()
          g.moveTo(prev[0]-ex*.13,prev[1]-ey*.13);g.lineTo(prev[2]-ex*.13,prev[3]-ey*.13)
          g.lineTo(now[2]+ex*.35,now[3]+ey*.35);g.lineTo(now[0]+ex*.35,now[1]+ey*.35);g.closePath();g.fill()
          if(edged){
            stroke(prev[0],prev[1],now[0],now[1],.78,'#fff9d9',k*.82)
            stroke(prev[2],prev[3],now[2],now[3],.69,'#ffebaf',k*.67)
            stroke((prev[0]+2*prev[2])/3,(prev[1]+2*prev[3])/3,(now[0]+2*now[2])/3,(now[1]+2*now[3])/3,1.35,'#fffceb',k*.29)
          }
        }
      }
      prev=now
    }
  }
  function goddess(t){
    let enter=smooth(.06,4.56,t),exit=smooth(4.88,9.72,t)
    const x=1190+143*enter+284*exit+17*sin(1.08*t+.7)
    const y=664-221*enter-279*exit+10*cos(1.57*t)
    const s=131+201*smooth(.30,4.45,t)-212*smooth(5.2,9.27,t)
    return {x,y,s,r:-.06+.075*sin(t*.93),a:smooth(.56,1.73,t)*(1-smooth(7,8.64,t))}
  }
  function silk(t,o,k){
    let p=local(o,k?-.006:.045,k?-.184:-.155)
    const points=[],q=k?0:1.35,air=limit((o.s-80)/220)
    let wind=smooth(1.4,3.9,t)*(1-.35*smooth(6.5,8.6,t))
    const len=(k?330:237)*wind,amp=air*(k?28:25)
    for(let i=0;i<=78;i++){
      const u=i/78,twist=sin(u*8.24-2.7*t+q)
      let x=p[0]-len*u+20*sin(6*u-2*t+q)*u*wind
      let y=p[1]+wind*((k?-126:-48)*sin(u*1.73)+amp*twist*(1.4-.27*u)+sin(u*5.7-t+q)*17)
      const angle=1.89*sin(5.85*u-t*1.65+q)+.17
      let w=(k?11.7:6.5)*(.07+.93*pow(sin(u*PI),.44))*wind
      const I=.49+.16*cos(7*u-t*2+q)+.29*sin(angle+.61)
      points.push([x,y,0,w,angle,I,smooth(0,.08,u)*(1-smooth(.91,1,u))*safe(x,y)])
    }
    drape(points,o.a*(k?.89:.72),k?[[169,120,55],[245,202,128],[255,249,214]]:[[57,142,139],[159,218,202],[243,255,238]])
  }
  function moonflight(t,a){
    const u=goddess(t),rn=random(1088)
    u.a*=a
    glow(1500,463,324,'#ffd586',a*(.14+.07*sin(t*1.8)))
    for(let i=0;i<50;i++){
      let s=rn(),x=1214+rn()*564-21*t+23*sin(t*1.13+i*13),y=188+((rn()*562+t*(31+26*s))%562)
      let av=safe(x,y)*a*smooth(191,265,y)*(.37+.48*cos(t*2.6+i)**2)*smooth(1156,1207,x)
      if(i%6===0){
        for(let k=0;k<4;k++){let w=t*1.2+i+k*PI/2;ellipse(x+cos(w)*2.7,y+sin(w)*2.7,3.5,1.86,'#ffda7c',av*.83,w)}
      }else if(i%7===0)twinkle(x,y,5.6,av,.2*t)
      else ellipse(x,y,1.1+s,1.4+s,'#ffe6a0',av)
    }
    if(u.a<.005)return
    let tr=random(8917)
    g.globalCompositeOperation='lighter'
    for(let i=0;i<87;i++){
      let age=((t*.66+tr())%1),past=goddess(t-age*1.63),pt=local(past,-.21,.29)
      let x=pt[0]+(tr()-.7)*130*age-138*age,y=pt[1]+age*74+24*sin(age*5+t)*age+age*(tr()-.5)*60
      let w=1.75*tr()+.26,k=(1-age)*u.a*safe(x,y)*(.5+.5*sin(i*11+t*3)**2)
      glow(x,y,w*4.1,'#f4c763',k*.66);ellipse(x,y,w,w*.85,'#fffbd6',k)
    }
    g.globalCompositeOperation='source-over'
    silk(t,u,0);silk(t,u,1)
    glow(u.x,u.y-38,u.s*.66,'#fff3d4',.26*u.a)
    g.save()
    g.translate(u.x,u.y);g.rotate(u.r);g.globalAlpha=u.a
    g.drawImage(images.change,-u.s/2,-u.s/2,u.s,u.s);g.restore()
    let point=local(u,.467,-.472),glisten=u.a*(.51+.49*sin(4*t-2))
    glow(...point,31,'#ffdd98',glisten*.94)
    twinkle(...point,10.5,glisten,.35*t)
  }


  // Pyrotechnic stars on concentric spheres. Drag slows the outward velocity,
  // gravity bends each ember trail. Every seed is fixed for precise seeking.
  const peonies = theme==='spring' ? [
    [1.07,302,457,177,1.88,0,106], [1.99,904,155,112,1.58,1,73], [2.46,471,396,99,1.47,2,62],
    [3.67,224,496,133,1.76,1,82], [4.16,438,431,149,2,0,88], [4.87,1074,171,120,1.75,2,73],
    [5.95,180,431,103,1.57,2,66], [6.26,879,152,119,1.8,0,76], [6.54,379,446,188,2.16,3,116]
  ].map(([at,x,y,r,life,type,count],k)=>{
    const rng=random(498+k*65),stars=[],rot=rng()*TAU
    for(let i=0;i<count;i++){
        const az=i*2.39996323+rot+(rng()-.5)*.087,lat=2*(i+.4)/count-1
        const outer=i%5!==0,rand=rng(),l=r*(outer?.92+rand*.205:.45+rand*.24)*sqrt(1-lat*lat)/(1+.068*lat)
        const red=type===1?i%4!=0:type===2?i%4===2:type===3?!outer:!outer||i%7===2
        const gold=type===2||type===3
        const light=red?'#ff6949':gold?'#ffbc6a':'#ffad4c',point=red?'#ff9576':'#fff5be'
        const mid=red?'#ff452d':gold?'#ffdaa2':'#ffba59'
        stars.push({vx:l*cos(az),vy:l*sin(az),drag:2.4+.75*rng(),g:(type===3?33:21)+10*rng(),wind:7*rng()-2,
          life:life*(.71+.34*rng())*(outer?1:.75),w:(1.05+.95*rng())*(outer?1:.85),freq:7+10*rng(),offset:rng()*TAU,light,mid,point,n:i%4===0})
    }
    return {at,x,y,life,r,type,stars,dx:rng()*38-16,takeoff:y<300?.49:.7}
  }) : []
  function pyro(t,a){
    g.globalCompositeOperation='lighter'
    for(const sh of peonies){
      const {x,y,at,stars,life,type,dx,takeoff}=sh
      const h=t-at
      if(h< -takeoff||h>life*1.08)continue
      if(h<.21){
        const f=1+h/takeoff
        for(let i=0;i<=23;i++){
          const p=f-.014*i
          if(p<0||p>1)continue
          const X=x+dx*(1-p)+.85*sin(p*7),Y=y+((y<300?346:715)-y)*(1-p)*(.56+.44*(1-p))
          const weight=(1-i/24)**1.7*a*safe(X,Y)*smooth(0,.16,p)
          if(i===0)glow(X,Y,23,'#ff9042',weight)
          const L=i===0?4.2:1.4
          ellipse(X+sin(11*i)*i*.19,Y,L*.57,L,'#ffdaa0',weight)
        }
      }
      if(h<0)continue
      const progress=smooth(0,.044,h)*exp(-h*6)
      glow(x,y,102,'#ffa453',a*progress*.86)
      glow(x,y,23,'#ffda87',a*progress)
      for(let s of stars){
        if(h>s.life)continue
        const f=h/s.life,dist=1-exp(-s.drag*h),X=x+s.vx*dist+s.wind*h,Y=y+s.vy*dist+s.g*h*h
        let len=(.255+.54*f)*(type===3?1.38:1)
        const base=a*safe(X,Y)*smooth(.008,.095,h)*(1-smooth(.5,1,f))
        if(base<.018)continue
        const shine=base*(.67+.33*cos(s.offset+h*s.freq)**2)
        let lastX=X,lastY=Y
        for(let j=1;j<=9;j++){
          let u=j/9,p=h-u*len
          if(p<.01)break
          const d=1-exp(-s.drag*p),tx=x+d*s.vx+s.wind*p,ty=y+d*s.vy+s.g*p*p,fall=(1-u)**1.03
          const tail=shine*fall*safe(tx,ty)*(1.14-.63*f)
          if((f<.49||type===3||sin(j*2.6+s.offset*3)>.0)&&tail>.008)stroke(lastX,lastY,tx,ty,s.w*(1.04-.46*u),s.mid,tail)
          if(j%2===1&&tail>.02)ellipse(tx,ty,s.w*.76,s.w*.76,s.light,fall*shine)
          lastX=tx;lastY=ty
        }
        glow(X,Y,s.w*7.5,s.light,shine*.95)
        ellipse(X,Y,s.w*(1.18-f*.3),s.w,s.point,shine)
        if(s.n&&f>.35&&sin(h*s.freq+s.offset)>.86)twinkle(X,Y,4.2,shine*.86,0)
      }
    }
    g.globalCompositeOperation='source-over'
  }
  function springLight(t,a){
    glow(1634,462,142,'#ffb84e',(.18+.11*sin(t*2.6))*a,155)
    let rnd=random(285)
    for(let i=0;i<19;i++){
      let z=rnd(),p=(rnd()+t*(.18+z*.101))%1,rot=-1.5*t+i*7
      let x=1294+354*rnd()-p*173+33*sin(i+4*p), y=288+82*rnd()+p*436
      let k=safe(x,y)*smooth(0,.19,p)*(1-smooth(.84,1,p))*a
      if(i%3===0){
        ellipse(x,y,6+2*z,(2.8+1.8*z)*(.35+.64*abs(sin(t*2+i))),'#e76453',.9*k,rot)
        ellipse(x+1,y-1,4,1.7,'#ffb692',.93*k,rot)
      } else {ellipse(x,y,1.15+z,1.4+z,'#fce3a9',k*.8);glow(x,y,5.4,'#ffb249',.36*k)}
    }
  }


  // Light on the front and back of a curling metal foil ribbon.
  const foil=[
    [[156,78,20],[242,170,54],[255,249,181]],
    [[126,16,27],[221,50,55],[255,162,124]],
    [[22,95,119],[76,185,193],[216,251,239]],
    [[132,78,37],[236,190,128],[255,255,237]]
  ]
  const streams=[
    // release, centre, height, speed, curl radius, length, half-width, turns, colour, phase, lateral velocity
    [-.3,140,201,140,31,218,10.5,1.41,0,.8,25],
    [.54,434,185,114,23,166,7.4,1.32,1,2.6,-16],
    [.4,1100,-65,128,24,181,7,1.65,0,4.7,-28],
    [-1,1234,32,97,15,120,4.5,1.35,3,4.8,2],
    [.12,1810,87,134,23,190,9.5,1.38,1,1.2,-6],
    [2.3,627,-48,108,20,165,6,1.64,2,.9,49],
    [2.8,62,136,116,24,146,7.5,1.22,3,2.8,12],
    [3.3,323,113,100,36,229,11,1.56,0,6.15,12],
    [3.45,1281,-62,121,22,158,8.7,1.34,1,5.33,-7],
    [4.34,1804,82,129,22,174,9.5,1.26,0,.2,-7],
    [5.21,450,182,104,23,168,7,1.49,2,4.5,26],
    [5.28,886,-62,96,30,195,8.6,1.61,0,.45,38],
    [5.9,37,161,150,24,157,8,1.18,1,1,19]
  ]
  function foilVisibility(x,y){
    let hide=1-smooth(1260,1370,x)*(1-smooth(1710,1795,x))*smooth(199,330,y)*(1-smooth(611,709,y))
    const tx=x-textOffset
    return safe(x,y)*hide*(1-smooth(563,621,tx)*(1-smooth(1121,1184,tx))*smooth(343,371,y)*(1-smooth(601,652,y)))
  }
  function parade(t,a){
    const rnd=random(511)
    for(let i=0;i<169;i++){
      const z=rnd(),n=rnd(),v=rnd(),p=TAU*rnd(),q=TAU*rnd()
      const x0=rnd()*2000-65,y0=rnd()*980-186
      const speed=50+98*z
      let y=(y0+speed*t+1020)%1020-130,x=x0+sin(t*1.76+p)*(19+35*z)+t*(9*sin(p)+3*v)
      const roll=t*(3.5+v*3)+q,dir=t*(1.22+z)*sin(q)+p
      let k=foilVisibility(x,y)*a*(.65+.35*z)
      if(k<.015||x< -7||x>1929)continue
      if(i%9===0)twinkle(x,y,5+z*5,k*(.24+.65*sin(roll)**2),t*.3)
      else if(i%5===0)ellipse(x,y,1+z*3,(1+z*3)*(.28+.7*abs(sin(roll))),'#ffe0a1',k,dir)
      else {
        const [lo,m,hi]=foil[n<.53?0:n<.73?1:n<.89?2:3],l=5.4+15*z,w=3.4+4.4*z
        segment(x,y,l*(.49+.51*abs(cos(roll*.8))),w*(.13+.87*abs(sin(roll))),dir,
          rgb(...m),rgb(...(sin(roll+.75)>-.3?hi:lo)),k)
      }
    }
    for(const [at,x,y,speed,r,l,w,turns,c,ph,dx] of streams){
      const h=t-at
      if(h<0)continue
      const X=x+h*dx+sin(1.22*h+ph)*28,Y=y+speed*(h-.24+.24*exp(-4*h))
      if(Y>913||Y< -180)continue
      const pts=[]
      for(let j=0;j<=100;j++){
        const u=j/100,offset=u-.5,theta=u*turns*1.53*TAU+ph+1.83*h
        const Z=sin(theta),view=1+Z*.071
        const xx=X+(cos(theta)*r*view*(1+.15*sin(h+4*u)))+offset*(sin(ph+1.1*h)*58+21)+sin(3.33*u-1.9*h+ph)*17
        const yy=Y+offset*l*1.10+Z*r*.59+sin(2*u+ph+2.56*h)*5
        const tilt=.11+cos(theta+.21)*1.35+.13*sin(5*u+h+ph)
        const lambert=.47+.305*Z+.14*cos(tilt*2+.7),highlight=.52*max(0,cos(theta-2.2+.52*sin(h)))**7
        const k=foilVisibility(xx,yy)
        pts.push([xx,yy,Z,w*view*1.08,tilt,lambert+highlight,k])
      }
      drape(pts,a*smooth(0,.43,h),foil[c],false)
    }
  }
  function watchGlints(t,a){
    const angle=t*.89-.83
    for(let i=0;i<3;i++){
      let th=angle+i*2.25,r=173.5,x=1556+cos(th)*r,y=452+sin(th)*r,k=a*(.25+.72*max(0,cos(i*7+t*3.4))**2)
      glow(x,y,29,'#ffdd81',k*.56)
      twinkle(x,y,10.2,k,th*.65)
    }
  }

  return frame
}
