// Geometry follows the television's HolidayTheme timeline. Both paths decode the same files.
const W=1280,H=720;
const asset=name=>'assets/holiday-'+name+'.webp';
export const themes=[
  {id:"spring",name:"春节",title:"新春快乐",wish:"迎春接福　万事如意",titlePos:[794,336],still:4.98,metal:['#fff6c6','#f7a545','#b8381b'],images:["crackers","envelopes"]},
  {id:"lantern",name:"元宵节",title:"元宵快乐",wish:"灯火可亲　汤圆正甜",titlePos:[575,262],still:5.35,metal:['#fff3b8','#efb655','#bd5c25'],images:["lotus","rice-balls","family"]},
  {id:"dragon",name:"端午节",title:"端午安康",wish:"粽叶飘香　乘风破浪",titlePos:[377,312],still:4.68,metal:['#f0fff2','#7fe2d2','#23625d'],images:["dragon-boat"]},
  {id:"moon",name:"中秋节",title:"中秋快乐",wish:"月满人间　阖家团圆",titlePos:[504,209],still:4.58,metal:['#fff8db','#ead9ae','#aea8d6'],images:["chang-e","reunion","rabbit"]},
  {id:"national",name:"国庆节",title:"国庆快乐",wish:"山河锦绣　盛世长安",titlePos:[859,336],still:5.4,metal:['#fff6c8','#f6be61','#cc5d36'],images:["flag"]},
  {id:"new-year",name:"元旦",title:"元旦快乐",wish:"新岁开启　万象更新",titlePos:[535,326],still:5.45,metal:['#fcf5db','#eac27d','#a77846'],images:["clock"]},
  {id:"christmas",name:"圣诞节",title:"圣诞快乐",wish:"愿你的冬日温暖明亮",titlePos:[436,379],still:3.87,metal:['#f6fcff','#cee4e7','#84c0d2'],images:["fir","sleigh","presents"]},
  {id:"birthday",name:"生日",title:"生日快乐",wish:"愿所有期待如约而至",titlePos:[640,241],still:4.32,metal:['#fff8ee','#ffd2ea','#e97bad'],images:["cake"]},
  {id:"labor",name:"五一劳动节",title:"五一劳动节",wish:"向每一位认真生活的劳动者致敬",titlePos:[894,323],still:5.2,metal:['#fff5d5','#ebbb66','#af7440'],images:["workers"]},
  {id:"wedding",name:"结婚纪念日",title:"纪念日快乐",wish:"愿我们把平凡日子过成纪念日",titlePos:[448,346],still:4.22,metal:['#fffcee','#f4cf9c','#b68167'],images:["rings"]},
  {id:"double-ninth",name:"重阳节",title:"重阳安康",wish:"秋光正好　愿长辈平安康健",titlePos:[906,341],still:5.15,metal:['#fff0b9','#ecc36e','#c07442'],images:["elders","chrysanthemum"]},
  {id:"mother",name:"母亲节",title:"母亲节快乐",wish:"谢谢你，把爱放进每一天",titlePos:[864,316],still:5.2,metal:['#fff4ee','#f2bfd0','#e396a4'],images:["carnations"]},
  {id:"father",name:"父亲节",title:"父亲节快乐",wish:"想起你扶住我那一下，就很安心",titlePos:[452,325],still:4.85,metal:['#fff6e5','#f1c694','#b48468'],images:["father"]},
  {id:"valentine",name:"情人节",title:"情人节快乐",wish:"想把今天的甜蜜留给你",titlePos:[820,328],still:5.2,metal:['#fff5ec','#ffb0b0','#bc4c63'],images:["chocolate"]},
  {id:"qixi",name:"七夕节",title:"七夕快乐",wish:"星河有约　岁岁相逢",titlePos:[640,202],still:5.05,metal:['#f2f7ff','#d7d0ff','#a298d4'],images:["bridge","magpie"]},
];
export function icon(theme){return asset(theme.images[theme.id==='lantern'?1:0]);}

// Keep the still and sheet independent. Only the selected theme is decoded for playback.
export function showGreeting(canvas,id,title,wish,simple,play,bar){
  const ctx=canvas.getContext('2d');
  if(!ctx)return ()=>{};
  const selected=themes.findIndex(item=>item.id===id);
  const source=themes[selected]||themes[9];
  const scene={...source,title:title||source.title,wish:wish??source.wish};
  const images=new Map();
  let disposed=false,raf=0;
  const ready=[];
  if(!simple&&selected>=0)for(const name of scene.images){
    const image=new Image();image.src=asset(name);
    images.set(name,image);ready.push(image.decode());
  }
  const clamp=(n, low=0,high=1)=>Math.max(low,Math.min(high,n));
  const lerp=(a,b,u)=>a+(b-a)*u;
  const smooth=n=>{n=clamp(n);return n*n*(3-2*n);};
  const inOut=(n)=>1-Math.pow(1-clamp(n),3);
  const rise=(time,start,length)=>smooth((time-start)/length);
  const wind=(time,d=1)=>Math.sin(time*d);
  const TAU=Math.PI*2;
  function rand(i){const x=Math.sin(i*127.1+41.7)*43758.5453;return x-Math.floor(x);}
  function alpha(a,paint){if(a<=0)return;ctx.save();ctx.globalAlpha*=clamp(a);paint();ctx.restore();}
  function glow(x,y,rx,ry,color,strength=1){
    if(strength<=0)return;
    ctx.save();ctx.translate(x,y);ctx.scale(rx,ry);
    const g=ctx.createRadialGradient(0,0,0,0,0,1);g.addColorStop(0,color);g.addColorStop(1,'transparent');
    ctx.globalAlpha*=clamp(strength);ctx.fillStyle=g;ctx.fillRect(-1,-1,2,2);ctx.restore();
  }
  function line(color,width,points){
    ctx.strokeStyle=color;ctx.lineWidth=width;ctx.lineCap='round';ctx.beginPath();
    for(const [i,p] of points.entries()){if(i===0)ctx.moveTo(...p);else ctx.lineTo(...p);}ctx.stroke();
  }
  function circle(x,y,r,color){if(r<=0)return;ctx.fillStyle=color;ctx.beginPath();ctx.arc(x,y,r,0,TAU);ctx.fill();}
  function foil(x,y,w,h,a,color){
    ctx.save();ctx.translate(x,y);ctx.rotate(a);
    const edge=ctx.createLinearGradient(-w/2,-h/2,w/2,h/2);
    edge.addColorStop(0,color);edge.addColorStop(.46,'#fff6d2');edge.addColorStop(1,color);
    ctx.fillStyle=edge;ctx.fillRect(-w/2,-h/2,w,h);ctx.restore();
  }
  function star(x,y,r,color,spikes=4,spin=0){
    ctx.fillStyle=color;ctx.beginPath();
    for(let i=0;i<spikes*2;i++){
      const a=spin+i*Math.PI/spikes-Math.PI/2, len=i%2?r*.28:r;
      const px=x+Math.cos(a)*len,py=y+Math.sin(a)*len;
      if(i===0)ctx.moveTo(px,py);else ctx.lineTo(px,py);
    }
    ctx.closePath();ctx.fill();
  }
  function sprite(id,x,y,w,options={}){
    const image=images.get(id);
    if(!image?.naturalWidth)return;
    const h=w*image.naturalHeight/image.naturalWidth;
    const {rotation=0,opacity=1,mirror=false,shadow=12}=options;
    alpha(opacity,()=>{
      ctx.translate(x,y);ctx.rotate(rotation);if(mirror)ctx.scale(-1,1);
      if(shadow){ctx.shadowBlur=shadow;ctx.shadowColor='#160911a0';ctx.shadowOffsetY=4;}
      ctx.drawImage(image,-w/2,-h/2,w,h);
    });
  }
  function wash(top,bottom,amount=1){
    alpha(amount,()=>{
      const g=ctx.createLinearGradient(0,0,0,H);
      g.addColorStop(0,top);g.addColorStop(.46,'transparent');g.addColorStop(1,bottom);
      ctx.fillStyle=g;ctx.fillRect(-220,-220,W+440,H+440);
    });
  }
  function flares(time,x,y,at,r,colors,seed){
    const age=time-at;if(age<0||age>3.2)return;
    const size=inOut(age/1.45)*r, faded=clamp((3.2-age)/1.2)*clamp(age/.11);
    alpha(faded,()=>{
      glow(x,y,size*1.6,size*1.3,colors[0],.22*(1-age/3.3));
      for(let i=0;i<52;i++){
        const a=TAU*i/52+rand(i+seed)*.22, speed=.42+rand(i+seed*3)*.57;
        const rx=Math.cos(a)*size*speed,ry=Math.sin(a)*size*speed;
        const tail=.16+.2*rand(i+seed*5), drop=age*age*7;
        line(colors[i%colors.length],.8+rand(i+seed*6)*1.5,[[x+rx*(1-tail),y+ry*(1-tail)+drop*.8],[x+rx,y+ry+drop]]);
        if(i%3===0)star(x+rx,y+ry+drop,2.3+rand(i+seed)*3,colors[0]);
      }
      if(age<.88)alpha(1-age/.88,()=>star(x,y,18+age*45,'#fff6c3',6,.2));
    });
  }
  function texture(time,count,palette,mode){
    for(let i=0;i<count;i++){
      const r=rand(i+52), s=rand(i+109);
      const speed=mode==='up'?-1:1;
      const x=(rand(i+11)*W + wind(time*.9+r*8)*28 + 18) % (W+36)-18;
      const y=((rand(i+82)*710+time*speed*(25+112*s)+710*4)%710)-22;
      if(y<100||y>626)continue;
      const intensity=rise(time,.32+r*1.7,.8)*(.25+.65*s)*(.65+.35*wind(time*3.5+i));
      alpha(intensity,()=>{
        if(mode==='snow'){
          if(i%7===0)star(x,y,3+r*6,palette[i%palette.length],6,time*.18+r);
          else circle(x,y,.6+r*3,palette[i%palette.length]);
        } else if(mode==='petal'){
          foil(x+wind(time+r)*8,y,3+r*9,1.5+s*3,time+r*10,palette[i%palette.length]);
        } else if(mode==='up'&&i%8===0){
          star(x,y,3+r*6,palette[i%palette.length],4,time*.17);
        } else {
          circle(x,y,.8+r*3,palette[i%palette.length]);
        }
      });
    }
  }
  function water(time){
    alpha(rise(time,0,.85),()=>{
      const tide=ctx.createLinearGradient(0,390,0,680);
      tide.addColorStop(0,'#017f8b00');tide.addColorStop(.65,'#08696db3');tide.addColorStop(1,'#053b48d9');
      ctx.fillStyle=tide;ctx.fillRect(-200,350,W+400,600);
    });
    for(let i=0;i<5;i++){
      const y=431+i*29,off=time*(.9+i*.2);
      ctx.beginPath();
      for(let x=-190;x<W+200;x+=14){
        const py=y+wind(x*.012-off)*10+wind(x*.025-off*1.7)*4;
        if(x===-190)ctx.moveTo(x,py);else ctx.lineTo(x,py);
      }
      ctx.strokeStyle=['#9ce6df7a','#40bbcca0','#d5fcf18b','#4eaba86b','#2df1cc38'][i];
      ctx.lineWidth=1+i*.38;ctx.stroke();
    }
  }
  function cloud(x,y,w,opacity){
    alpha(opacity,()=>{
      for(let i=0;i<7;i++){
        glow(x+i*w*.13,y+Math.sin(i*1.58)*w*.035,w*(.34+rand(i+31)*.1),w*(.049+rand(i+21)*.027),'#e3e6ffb5',.68);
      }
    });
  }
  function lanternTrail(time,x,y,w,opacity){
    glow(x,y,w*.84,w*.87,'#f7721855',opacity*.84);
    sprite("lotus",x,y,w,{rotation:wind(time*1.3+x*.028)*.095,opacity,shadow:w>70?12:0});
  }
  function spring(time){
    wash('#550411d3','#560410cc');glow(372,388,425,295,'#d7401ba7',.89);glow(849,340,417,245,'#a827266d',.81);
    const scroll=rise(time,.08,1.12);
    for(const [x,letters] of [[130,'万象更新'],[1149,'福满人间']]){
      alpha(scroll,()=>{
        const top=178,h=311*scroll;
        glow(x,top+h*.5,72,187,'#e6472775',.76);
        const paper=ctx.createLinearGradient(x-38,0,x+38,0);
        paper.addColorStop(0,'#651021');paper.addColorStop(.41,'#c22528');paper.addColorStop(1,'#780819');
        ctx.fillStyle=paper;ctx.fillRect(x-29,top,58,h);
        for(const y of [top,top+h])line('#edb456',3,[[x-36,y],[x+36,y]]);
        ctx.textAlign='center';ctx.textBaseline='middle';ctx.fillStyle='#ffd586';ctx.font='bold 35px "Songti SC",STSong,serif';
        for(let index=0;index<letters.length;index++){
          const y=top+51+index*67;
          if(y+15<top+h)ctx.fillText(letters[index],x,y);
        }
      });
    }
    flares(time,346,174,2.68,128,['#ffedb1','#ff9e45','#e96654'],5);
    flares(time,921,190,3.5,150,['#fff1c2','#ffa96e','#ee5272'],7);
    flares(time,229,273,4.33,126,['#ffdf88','#ff804a','#ffccb4'],9);
    flares(time,1036,209,4.63,178,['#fff3b5','#ffc068','#ed5234'],13);
    flares(time,795,193,5.58,131,['#fff1ba','#fbb75e','#e95334'],15);
    for(const [x,delay,size] of [[224,.2,114],[1059,.49,124]]){
      const fall=inOut((time-delay)/1.35),cy=lerp(-70,331,fall);
      sprite("crackers",x,cy,size,{rotation:.08*wind(time*5+delay),opacity:fall,shadow:13});
      for(let i=0;i<36;i++){
        const start=delay+.78+rand(i+30)*4.5;
        const age=time-start;if(age<=0||age>.7)continue;
        const sign=i%2===0?1:-1,direction=rand(i+15),py=cy+54+direction*50+age*age*53,px=x+sign*(6+age*(46+direction*103));
        alpha((1-age/.7)*(.6+direction*.4),()=>line(i%3?'#ffb456':'#fff6be',2,[[px,py],[px-sign*13,py-6]]));
      }
    }
    const stamp=inOut((time-1.12)/1.74);
    alpha(stamp,()=>{
      const x=415,y=343;
      glow(x,y,231,178,'#ffc551a0',stamp*.73);
      ctx.save();ctx.translate(x,y);ctx.scale(.68+.32*stamp,.68+.32*stamp);
      ctx.rotate(Math.PI/4+.09*(1-stamp)+wind(time*1.4)*.025);
      const tile=ctx.createLinearGradient(-105,-110,104,111);
      tile.addColorStop(0,'#da3932');tile.addColorStop(.52,'#b4192a');tile.addColorStop(1,'#621022');
      ctx.shadowColor='#301021a2';ctx.shadowBlur=19;ctx.fillStyle=tile;ctx.fillRect(-109,-109,218,218);ctx.shadowBlur=0;
      ctx.lineWidth=5;ctx.strokeStyle='#f5c168';ctx.strokeRect(-106,-106,212,212);
      ctx.lineWidth=1;ctx.strokeStyle='#f7d56fab';ctx.strokeRect(-95,-95,190,190);
      ctx.rotate(-Math.PI/4);
      const gold=ctx.createLinearGradient(0,-66,0,74);
      gold.addColorStop(0,'#fff5ba');gold.addColorStop(.55,'#eab965');gold.addColorStop(1,'#b7722c');
      ctx.textAlign='center';ctx.textBaseline='middle';ctx.font='850 142px "Songti SC",STSong,serif';
      ctx.shadowColor='#5c1209';ctx.shadowBlur=12;ctx.shadowOffsetY=6;ctx.fillStyle=gold;ctx.fillText('福',0,3);
      ctx.restore();
      star(x-95,y-78,10+wind(time*2.7)*3,'#fff0a6');
    });
    const gifts=rise(time,2.65,1.4);
    sprite("envelopes",411,lerp(612,500,inOut((time-2.57)/1.6)),212,{rotation:-.065,opacity:gifts,shadow:14});
    texture(time,121,['#ff8c51','#ffcb6a','#ed4655'],'petal');
  }
  function lantern(time){
    wash('#210f35b8','#241018ce');glow(638,428,540,235,'#bb601b78',1);
    for(let i=0;i<21;i++){
      const q=rand(i+480),far=i<12;
      const x=rand(i+420)*1190+46+wind(time*.35+i)*11;
      const y=492-q*(far?390:220) - (time-1.35)*(far?21:38);
      const amount=rise(time,.17+q*1.8,.95);
      const width=(far?18:37)+rand(i+560)*(far?37:48);
      lanternTrail(time+i*.24,x,y,width,amount*(far?.47:.75));
    }
    for(const [x,w,d] of [[237,161,.88],[1038,176,1.33]]){
      const p=inOut((time-d)/2.5);
      const y=lerp(714,322,p)-26*wind(time*.75+d);
      lanternTrail(time,x,y,w,p);
    }
    for(const [x,txt,d] of [[490,'灯火阑珊',2.25],[807,'花好月圆',3.0]]){
      const p=rise(time,d,1.15);
      alpha(p*.9,()=>{
        const y=lerp(366,463,p);
        ctx.save();ctx.translate(x,y);ctx.rotate(wind(time*1.05+x)*.14);
        const paper=ctx.createLinearGradient(-14,0,14,0);
        paper.addColorStop(0,'#bb612e');paper.addColorStop(.5,'#ffe4aa');paper.addColorStop(1,'#c58b56');
        ctx.fillStyle=paper;ctx.fillRect(-14,0,28,112);ctx.fillStyle='#5c2515';ctx.textAlign='center';ctx.font='700 16px "Songti SC",serif';
        [...txt].forEach((c,i)=>ctx.fillText(c,0,23+i*22));ctx.restore();
      });
    }
    texture(time,90,['#f8d997','#ffb255','#ad6f43'],'up');
    const bowl=inOut((time-1.2)/1.95);
    sprite("rice-balls",395,lerp(647,464,bowl),227,{rotation:-.06,opacity:bowl,shadow:15});
    steam(time,384,419,103,bowl*.55);
    const family=inOut((time-2.35)/1.68);
    glow(948,387,338,217,'#ffad535f',family*.92);
    sprite("family",lerp(1141,962,family),lerp(527,412,family),353,{opacity:family,shadow:22});
  }
  function leaf(x,y,w,rotation){
    ctx.save();ctx.translate(x,y);ctx.rotate(rotation);
    const color=ctx.createLinearGradient(-w*.5,-w*.25,w*.5,w*.2);
    color.addColorStop(0,'#285139');color.addColorStop(.42,'#80b87a');color.addColorStop(.46,'#aadd8a');color.addColorStop(1,'#286652');
    ctx.fillStyle=color;ctx.beginPath();ctx.moveTo(-w*.55,0);ctx.quadraticCurveTo(-w*.12,-w*.39,w*.54,0);ctx.quadraticCurveTo(0,w*.31,-w*.55,0);ctx.fill();
    line('#caeba18b',.9,[[-w*.51,0],[0,-w*.021],[w*.47,0]]);
    ctx.restore();
  }
  function dragon(time){
    wash('#033640aa','#072524c7');glow(895,423,562,240,'#27cdca54',.81);
    water(time);
    for(let i=0;i<18;i++){
      const left=i%2===0,d=rand(i+8);
      const k=clamp((time-d*2.4)/7.3);
      const x=(left?-80:1360)+(left?1:-1)*(180+rand(i+23)*480)*k;
      const y=(134+rand(i+390)*385)+wind(k*5+i)*42;
      alpha(rise(time,d*2.4,1)*.77,()=>leaf(x,y,24+d*86,k*6+i));
    }
    const boatProgress=inOut((time-.63)/4.45);
    const bx=lerp(-330,889,boatProgress)+33*clamp((time-4.2)/4.8);
    const by=422+wind(time*3.5)*7;
    alpha(boatProgress,()=>{
      for(let i=0;i<7;i++){
        const y=by+31+(i%3)*8;
        const tail=70+i*21;
        line('#d1fff6ae',1.1+i*.34,[[bx-225-tail,y+wind(time*3+i)*7],[bx-168-tail*.82,y+3],[bx+201,y-8],[bx+276,y-19]]);
      }
    });
    sprite("dragon-boat",bx,by,570,{rotation:wind(time*2.7)*.021,opacity:boatProgress,shadow:15});
    alpha(boatProgress,()=>{
      for(let i=0;i<5;i++){
        const pivotX=bx-159+i*46,pivotY=by+23;
        const swing=wind(time*4.65-i*.32), angle=-.67+swing*.40;
        const endX=pivotX+Math.sin(angle)*65,endY=pivotY+Math.cos(angle)*65;
        line('#53251c',7,[[pivotX,pivotY],[endX,endY]]);
        line('#dd9a5f',2.6,[[pivotX-1,pivotY],[endX,endY]]);
        foil(endX,endY,11,24,-angle,'#9e4e2f');
        if(swing<.2)alpha(.42,()=>line('#d7fff4',1.5,[[endX-31,endY+8],[endX-5,endY+5],[endX+16,endY+8]]));
      }
    });
    for(let i=0;i<49;i++){
      const p=(time*(.72+rand(i+53)*.6)+rand(i+401))%1;
      const x=bx-256+rand(i+62)*523-p*(38+rand(i+662)*176);
      const y=by+47-p*(77+rand(i+81)*39)+p*p*79;
      alpha(boatProgress*(1-p)*.77,()=>i%6===0?star(x,y,4.2,'#d5fff8'):circle(x,y,1+rand(i+31)*3,'#a8f9e5'));
    }
  }
  function moon(time){
    wash('#191e52d5','#162344d7');glow(918,287,393,328,'#b7a1fc58',1);
    const p=inOut((time-.25)/3.8);
    const mx=895,my=lerp(498,275,p),r=124+10*p;
    glow(mx,my,242,224,'#fff0c5d0',p*.72);
    alpha(p,()=>{
      const surface=ctx.createRadialGradient(mx-36,my-41,8,mx,my,r);
      surface.addColorStop(0,'#ffffe5');surface.addColorStop(.72,'#f9e9b6');surface.addColorStop(.96,'#e0c084');surface.addColorStop(1,'#fff1cd');
      circle(mx,my,r,surface);
      ctx.save();ctx.beginPath();ctx.arc(mx,my,r,0,TAU);ctx.clip();
      for(let i=0;i<44;i++){
        const a=rand(i+852)*TAU,d=rand(i+762)*r,rr=8+rand(i+673)*29;
        glow(mx+Math.cos(a)*d,my+Math.sin(a)*d,rr,rr*.62,i%3===0?'#9f7e6d65':'#b6986952',.86);
      }
      ctx.restore();
    });
    cloud(30+time*11,350,282,.57*p);cloud(610+time*12,396,353,.85*p);cloud(1020+time*14,306,248,.63*p);
    const dance=inOut((time-1.05)/3.85);
    const fx=lerp(686,1064,dance),fy=lerp(431,263,dance)-58*Math.sin(dance*Math.PI)+wind(time*1.3)*5;
    alpha(dance*.88,()=>{
      for(let index=0;index<42;index++){
        const r=index/42,x=fx-19-r*239,y=fy+12+24*wind(r*7+time)+r*r*114;
        alpha((1-r)*.66,()=>index%7===0?star(x,y,5,'#e4f2d9'):circle(x,y,1+rand(index+394)*3,'#fff1dc'));
      }
    });
    sprite("chang-e",fx,fy,216,{rotation:-.19+dance*.14,opacity:dance,shadow:9});
    const reunion=inOut((time-2.15)/2.31);
    glow(369,442,346,226,'#eb9e556e',reunion);
    sprite("reunion",lerp(164,337,reunion),lerp(640,448,reunion),317,{opacity:reunion,shadow:22});
    sprite("rabbit",127,lerp(693,502,inOut((time-2.28)/1.72)),159,{rotation:-.04+wind(time*.65)*.014,opacity:reunion*.94,shadow:12});
    texture(time,107,['#f5db8d','#f6e4a0','#a38fc4'],'petal');
  }
  function national(time){
    wash('#590515d7','#651521b8');glow(667,518,678,350,'#d850307e',.88);
    const p=rise(time,.08,1.6);
    for(let i=0;i<10;i++){
      alpha(p*.24,()=>{
        const x=576+i*23,n=-265+i*194;
        const g=ctx.createLinearGradient(x,588,n,80);
        g.addColorStop(0,'#ffd173f0');g.addColorStop(.68,'#ffbe4b60');g.addColorStop(1,'#ffdf6800');
        ctx.fillStyle=g;ctx.beginPath();ctx.moveTo(x,588);ctx.lineTo(n-71,78);ctx.lineTo(n+63,78);ctx.closePath();ctx.fill();
      });
    }
    const flag=inOut((time-.7)/2.2);
    sprite("flag",lerp(-365,396,flag),363+wind(time*1.58)*12,478,{rotation:-.11+wind(time*1.57)*.047,opacity:flag,shadow:24});
    flares(time,264,179,3.34,128,['#fff1ac','#fda852','#f36c44'],13);
    flares(time,1070,183,3.73,135,['#fff1ac','#ffc358','#f56e56'],19);
    flares(time,735,172,4.5,130,['#fff4bc','#ffd07a','#fd7150'],32);
    flares(time,1034,226,5.2,195,['#fff6ad','#f9b845','#eb6043'],38);
    texture(time,65,['#fff1ac','#ffc06e','#ee6d52'],'up');
  }
  function newYear(time){
    wash('#191934cd','#3e281ab9');glow(899,379,423,374,'#f2bd6b74',.88);
    const p=inOut((time-.12)/1.8);
    sprite("clock",936,361,300+52*p,{rotation:.12- p*.13,opacity:p,shadow:17});
    for(let i=0;i<3;i++){
      const age=time-2.82-i*.28;
      if(age<=0||age>4.5)continue;
      alpha((1-age/4.5)*.72,()=>{
        ctx.strokeStyle=i%2?'#fff6c199':'#f7c273c9';ctx.lineWidth=1.1;
        ctx.beginPath();ctx.ellipse(938,368,142+age*89,140+age*50,.2,0,TAU);ctx.stroke();
      });
    }
    if(time<3.05){
      const number=Math.max(1,Math.ceil((3.05-time)/.95));
      const p2=(time+.75)%.95/.95;
      alpha(rise(time,.12,.45)*(.45+.55*wind(p2*Math.PI)),()=>{
        ctx.font='600 155px Georgia, serif';ctx.textAlign='center';ctx.textBaseline='middle';
        ctx.fillStyle='#ffe1a8';ctx.shadowBlur=25;ctx.shadowColor='#ffad3857';
        ctx.fillText(String(Math.min(3,number)).padStart(2,'0'),496,339);
      });
    }else{
      texture(time-2.55,146,['#f7bd6a','#fae3a9','#fff7de'],'up');
      flares(time,245,223,3.45,153,['#e5f8ff','#87d7ed','#abc4ff'],24);
      flares(time,665,145,4.07,141,['#fff4ce','#f7cd7e','#a7def2'],28);
      flares(time,1078,191,4.62,132,['#e7faff','#9be6fa','#d6d7ff'],37);
      flares(time,341,203,5.42,184,['#fff3c7','#f5bd7d','#c6e5ff'],43);
      for(let i=0;i<36;i++){
        const a=i/36*TAU+time*.42,rad=135+23*wind(time*.8+i*.4);
        const x=938+Math.cos(a)*rad*1.67,y=365+Math.sin(a)*rad*.70;
        alpha(rise(time,3,.6)*(.2+rand(i+43)*.8),()=>star(x,y,rand(i+52)*5+1.6,'#ffe5aa',4,a));
      }
    }
  }
  function christmas(time){
    wash('#132146d7','#0c3538ce');glow(901,404,430,263,'#6cc6c367',.8);glow(902,364,219,249,'#e09c4b53',rise(time,2.8,1));
    texture(time,122,['#eff9ff','#dbeafb','#b7e5e8'],'snow');
    for(let i=0;i<10;i++){
      const x=i<5?126+i*70:860+(i-5)*77;
      const p=rise(time,.18+rand(i+300)*1.7,.9);
      const y=150+rand(i+345)*67+wind(time*.9+i)*3;
      alpha(p*.68,()=>{
        line('#b8d5db',1,[[x,107],[x,y-5]]);
        const colors=['#db7f6e','#c4b37a','#99c9c8'];
        glow(x,y,17,17,colors[i%3],.53);
        circle(x,y,6+rand(i+302)*4,colors[i%3]);circle(x-2,y-3,2,'#fff7de');
      });
    }
    const p=inOut((time-.45)/2.4);
    sprite("fir",938,lerp(630,361,p),344,{opacity:p,shadow:22});
    const starP=inOut((time-1.66)/1.9);
    const sx=lerp(1130,937,starP),sy=lerp(66,153,starP);
    alpha(starP,()=>{
      for(let i=1;i<18;i++){
        const x=sx+i*(1-starP)*8,y=sy-i*(1-starP)*3.9;
        circle(x,y,Math.max(.7,3.5-i*.15),'#ffd693');
      }
      glow(sx,sy,78,79,'#ffc76f90',.92);
      star(sx,sy,20+wind(time*2)*4,'#fff3b5',5,starP*.54);
    });
    for(let i=0;i<38;i++){
      const y=222+rand(i+120)*282,w=(y-153)*.48,x=938-w+rand(i+19)*w*2;
      const light=rise(time,3.2+(y-225)*.005,1)*(.42+wind(time*3+i)*.46);
      alpha(light,()=>{glow(x,y,22,23,'#ffd68d78',.82);circle(x,y,1.8+rand(i+331)*1.5,'#ffe3a8');});
    }
    const presents=inOut((time-3.37)/1.66);
    sprite("presents",785,lerp(616,496,presents),171,{rotation:-.08,opacity:presents,shadow:16});
    const flight=clamp((time-.92)/5.85);
    const sleighX=lerp(-245,1530,flight),sleighY=329-Math.sin(flight*Math.PI)*87+wind(time*2.48)*8;
    const visibility=rise(time,.83,.93);
    alpha(visibility,()=>{
      for(let i=0;i<67;i++){
        const trail=i/67,x=sleighX-123-trail*330,y=sleighY+21+trail*66+wind(trail*11+time*3)*20;
        alpha((1-trail)*.78,()=>i%8===0?star(x,y,4.2,'#ffe1a4'):circle(x,y,rand(i+639)*3+1,'#fae7b4'));
      }
    });
    sprite("sleigh",sleighX,sleighY,451,{rotation:-.12+flight*.25,opacity:visibility,shadow:16});
    texture(time+.52,26,['#eff9ff','#dbeafb'],'snow');
  }
  function ribbon(time,side,index,start){
    const age=time-start;if(age<0||age>5.4)return;
    const r=rand(index+18),from=side===1?-55:1335;
    const reach=190+rand(index+82)*360, lift=125+rand(index+151)*265;
    const a=clamp((5.4-age)/1.75)*clamp(age/.18);
    const center=from+side*(reach*(1-Math.exp(-age*2.15))+age*19);
    const centerY=499-lift*(1-Math.exp(-age*2.12))+13*age*age+r*28;
    const baseColor=['#f69fc7','#79d9e5','#eebf59','#b99cf6','#fe815f'][index%5];
    alpha(a,()=>{
      for(let j=0;j<22;j++){
        const s=j/21;
        const x=center-side*s*(46+59*r),y=centerY+wind(s*12-age*4+r*9)*(9+r*11)+s*34;
        const width=2+10*Math.abs(wind(s*12-age*4+r*5));
        const previousY=centerY+wind((s-.05)*12-age*4+r*9)*(9+r*11)+(s-.05)*34;
        const previousX=x+side*5;
        const face=wind(s*12-age*4+r*5)>0;
        line(face?baseColor:'#ffe9da',width,[[previousX,previousY],[x,y]]);
      }
    });
  }
  function balloon(x,y,rx,ry,hex,time,opacity){
    alpha(opacity,()=>{
      ctx.save();ctx.translate(x,y);ctx.rotate(wind(time*1.6+x*.04)*.13);
      const shell=ctx.createRadialGradient(-rx*.33,-ry*.41,rx*.12,0,0,ry*1.14);
      shell.addColorStop(0,'#fff5f8');shell.addColorStop(.34,hex);shell.addColorStop(.77,hex);shell.addColorStop(1,'#261834');
      ctx.shadowColor='#24134592';ctx.shadowBlur=14;
      ctx.fillStyle=shell;ctx.beginPath();ctx.ellipse(0,0,rx,ry,0,0,TAU);ctx.fill();ctx.shadowBlur=0;
      glow(-rx*.24,-ry*.32,rx*.33,ry*.35,'#fff6fc8f',.88);
      ctx.beginPath();ctx.moveTo(0,ry);ctx.bezierCurveTo(15,ry+22,-15,ry+37,wind(time*4)*9,ry+73);ctx.strokeStyle='#fff2e8af';ctx.lineWidth=1.5;ctx.stroke();
      ctx.restore();
    });
  }
  function birthday(time){
    wash('#331339a4','#3b1335cf');glow(644,428,497,304,'#d75f977d',.9);
    const p=inOut((time-.9)/2.8);
    alpha(rise(time,1,.9),()=>{
      line('#ffcfb397',1.3,[[288,126],[455,135],[649,146],[858,135],[1052,125]]);
      for(let i=0;i<15;i++){
        const x=291+i*51.5,y=125+Math.sin(i/14*Math.PI)*19;
        ctx.fillStyle=['#feb0d1','#80dce6','#fddc82','#d4abfa'][i%4];
        ctx.beginPath();ctx.moveTo(x,y);ctx.lineTo(x+35,y+2);ctx.lineTo(x+17+wind(time*3+i)*5,y+26);ctx.closePath();ctx.fill();
      }
    });
    for(let i=0;i<10;i++){
      const side=i%2===0?1:-1,late=i>5;
      const start=late?1.1:0.48;
      const prog=inOut((time-start-rand(i+20)*1.2)/4.4);
      const x=(side===1?72:1208)+side*(27+rand(i+521)*255)+wind(time+i)*20;
      const y=lerp(746,217+rand(i+619)*281,prog);
      const r=21+rand(i+416)*27+(late?16:0);
      balloon(x,y,r,r*1.25,['#ed5a9b','#55bbd3','#eda95d','#b681dd','#ed6e72'][i%5],time+i,prog*(late?.91:.7));
    }
    for(let i=0;i<18;i++)ribbon(time,i%2===0?1:-1,i,.45+rand(i+106)*.83);
    sprite("cake",641,lerp(724,472,p),228,{rotation:wind(time*1.16)*.029,opacity:p,shadow:20});
    for(let i=0;i<175;i++){
      const d=rand(i+88), k=clamp((time-.44-d*1.7)/6), side=i%2===0?1:-1;
      const x=(i%2===0?-33:1313)+side*(1-Math.exp(-k*6))*(82+rand(i+91)*643);
      const y=481-Math.sin(k*Math.PI*.95)*(118+rand(i+12)*340)+k*k*165+rand(i+16)*75;
      alpha(rise(time,.49+d*1.7,.32)*clamp((1-k)*2)*(.36+d*.62),()=>{
        const c=['#f4a9d0','#6de4e8','#ffd17b','#f78a70','#d3aaff'][i%5];
        if(i%11===0)star(x,y,4+d*7,c,4,k*14);
        else foil(x,y,3+d*11,1.8+d*4,k*18+i,c);
      });
    }
  }
  function steam(time,x,y,length,opacity){
    alpha(opacity,()=>{
      for(let strand=0;strand<3;strand++){
        ctx.strokeStyle=['#fff0d68c','#fff7e376','#f3d4b274'][strand];ctx.lineWidth=2+strand*.6;
        ctx.beginPath();
        for(let step=0;step<=13;step++){
          const p=step/13, sx=x+(strand-1)*15+Math.sin(p*5.8+time*1.6+strand)*15*p;
          const sy=y-length*p;
          if(!step)ctx.moveTo(sx,sy);else ctx.lineTo(sx,sy);
        }
        ctx.stroke();
      }
    });
  }
  function softPetal(x,y,width,angle,palette){
    ctx.save();ctx.translate(x,y);ctx.rotate(angle);
    const light=ctx.createLinearGradient(-width*.48,-width*.27,width*.5,width*.32);
    light.addColorStop(0,palette[0]);light.addColorStop(.44,palette[1]);light.addColorStop(1,palette[2]);
    ctx.fillStyle=light;ctx.beginPath();ctx.moveTo(-width*.42,width*.12);
    ctx.bezierCurveTo(-width*.61,-width*.33,width*.44,-width*.59,width*.51,width*.08);
    ctx.bezierCurveTo(width*.33,width*.32,-width*.15,width*.38,-width*.42,width*.12);
    ctx.fill();ctx.restore();
  }
  function petalDrift(time,count,palette,x1,x2){
    for(let i=0;i<count;i++){
      const offset=rand(i+241),age=(offset*6+time*.77)%6;
      const x=lerp(x1,x2,rand(i+460))+wind(time*.9+i)*32+age*12;
      const y=103+age*(30+rand(i+842)*52);
      if(y>603)continue;
      const near=rand(i+89);
      alpha(rise(time,1+offset*2,.8)*clamp(age*.7)*(.34+near*.58),()=>
        softPetal(x,y,5+near*18,time*(.42+offset)+i,palette));
    }
  }
  function labor(time){
    wash('#422b36a9','#263037d9');
    const dawn=inOut((time-.04)/2.53), height=lerp(507,322,dawn);
    glow(431,height,572,275,'#f29a4c91',dawn*.94);
    glow(833,362,398,200,'#ecb36253',rise(time,.98,1.63));
    alpha(dawn*.72,()=>{
      const light=ctx.createRadialGradient(443,height,7,443,height,182);
      light.addColorStop(0,'#fff1b9');light.addColorStop(.36,'#f4bd6a9c');light.addColorStop(1,'#fe994f00');
      circle(443,height,182,light);
      for(let i=0;i<7;i++){
        const x=160+i*152, y=155+(i%3)*13, brightness=.25+rand(i+28)*.42;
        const ray=ctx.createLinearGradient(453,455,x,y);
        ray.addColorStop(0,'#ffc97a00');ray.addColorStop(.57,'#ffd89a67');ray.addColorStop(1,'#ffe2a300');
        alpha(brightness,()=>{
          ctx.fillStyle=ray;ctx.beginPath();ctx.moveTo(434,438);ctx.lineTo(x-48,y);ctx.lineTo(x+35,y);ctx.closePath();ctx.fill();
        });
      }
    });
    const group=inOut((time-.67)/2.6), x=lerp(308,429,group), y=lerp(505,347,group);
    glow(x,579,276,72,'#151d2bb7',group*.85);
    sprite("workers",x,y,lerp(332,391,group),{opacity:group,shadow:23});
    texture(time,94,['#f1c892','#eedcbc','#cc9b6c'],'up');
    alpha(rise(time,3.6,.8),()=>{
      const x=925+wind(time*.37)*67;
      line('#ffd9a469',1.2,[[x-163,492],[x+122,492]]);
      star(x+123,492,5,'#fff0ca',4,time*.29);
    });
  }
  function wedding(time){
    wash('#5e4c4aa8','#30273fce');glow(899,378,406,316,'#e9c09486',.8);
    const motion=rise(time,.15,2.55);
    for(let i=0;i<4;i++){
      ctx.save();ctx.translate(873+wind(time*.8)*8,349);ctx.rotate(-.3+i*.19);
      const start=i*Math.PI/2+time*.27;
      alpha(motion,()=>{
        ctx.strokeStyle=i%2?'#fff1c8c4':'#f6d7b093';ctx.lineWidth=1.4+i*.31;
        ctx.beginPath();ctx.ellipse(0,0,195+i*44,97+i*22,.07,start,start+4.45*motion);ctx.stroke();
        if(i<3){
          const a=start+4.45*motion;
          star(Math.cos(a)*(195+i*44),Math.sin(a)*(97+i*22),9-i*1.4,'#fff8dd',4);
        }
      });
      ctx.restore();
    }
    const p=inOut((time-1.3)/2.2);
    sprite("rings",896,lerp(541,368,p),lerp(337,383,p),{opacity:p,rotation:-.13+wind(time*.8)*.014,shadow:22});
    const shimmer=rise(time,3.05,.4)*(1-rise(time,3.83,.7));
    alpha(shimmer,()=>{glow(856,338,95,104,'#fff4bb95',.82);star(856,338,23,'#fff9ca',4);});
    petalDrift(time,47,['#b39b82','#fff4e2','#efcbb1'],60,1130);
  }
  function doubleNinth(time){
    wash('#4c343cc4','#422c24bd');glow(688,369,588,310,'#e4a15b86',.87);
    const dawn=inOut((time-.14)/2.8),sy=lerp(448,254,dawn);
    glow(677,sy,270,221,'#ffad588d',dawn);
    alpha(dawn*.86,()=>{
      const sun=ctx.createLinearGradient(0,sy-71,0,sy+71);
      sun.addColorStop(0,'#ffeab1');sun.addColorStop(1,'#e7783a');
      circle(677,sy,70,sun);
      for(let i=0;i<5;i++){
        const y=337+i*27;
        line(i%2?'#e0ad747a':'#f3d7955c',1.35,[[331,y+67],[462,y+39],[556,y-17],[657,y],[728,y+34],[823,y+38],[964,y+71],[1090,y+60]]);
      }
    });
    alpha(rise(time,.32,1.38)*.85,()=>{
      const path=ctx.createLinearGradient(120,580,790,474);
      path.addColorStop(0,'#e8a05436');path.addColorStop(.55,'#ffce8b92');path.addColorStop(1,'#ffe3ac12');
      ctx.strokeStyle=path;ctx.lineWidth=9;ctx.beginPath();ctx.moveTo(72,635);ctx.bezierCurveTo(336,614,426,503,801,465);ctx.stroke();
    });
    const elders=inOut((time-.85)/3.14);
    const x=lerp(325,468,elders),y=lerp(527,358,elders)+wind(time*2)*1.9;
    glow(x+30,y-45,208,192,'#ffd09556',elders*.82);
    glow(x,582,192,51,'#2b1a26af',elders*.57);
    sprite("elders",x,y,lerp(180,247,elders),{opacity:elders,shadow:19});
    const flowers=inOut((time-2.68)/1.62);
    sprite("chrysanthemum",194,lerp(643,466,flowers),241,{rotation:-.09+wind(time*.61)*.018,opacity:flowers,shadow:16});
    petalDrift(time,62,['#781c25','#e5aa56','#c05c36'],20,1210);
  }
  function letter(time,x,y){
    const open=rise(time,.64,1.04);
    alpha(open,()=>{
      ctx.save();ctx.translate(x,lerp(y+74,y,open));ctx.rotate(-.13);
      glow(0,-18,174,106,'#ffd3bd5e',.96);
      const body=ctx.createLinearGradient(-116,-88,112,85);
      body.addColorStop(0,'#f7e3c1');body.addColorStop(1,'#bf776c');
      ctx.fillStyle=body;ctx.fillRect(-124,-68,248,136);
      const slip=lerp(-4,-95,rise(time,1.08,1.62));
      ctx.fillStyle='#fff1d7';ctx.fillRect(-96,slip,192,129);
      ctx.fillStyle='#8b505a';ctx.textAlign='center';ctx.font='700 23px "Songti SC",STSong,serif';
      ctx.fillText('送给妈妈',0,slip+36);
      for(let i=0;i<3;i++)line('#c795846a',1.6,[[-66,slip+57+i*11],[66,slip+57+i*11]]);
      ctx.fillStyle=body;ctx.beginPath();ctx.moveTo(-124,-33);ctx.lineTo(0,25);ctx.lineTo(124,-33);
      ctx.lineTo(124,68);ctx.lineTo(-124,68);ctx.closePath();ctx.fill();
      circle(0,28,15,'#ae5b5d');star(0,27,8,'#e9a191');
      ctx.restore();
    });
  }
  function mother(time){
    wash('#5033469e','#482538bf');glow(355,387,453,315,'#e98f9c68',.9);
    letter(time,561,479);
    const p=inOut((time-1.2)/2.1);
    sprite("carnations",lerp(149,355,p),lerp(584,393,p),350,{rotation:lerp(-.2,-.045,p),opacity:p,shadow:18});
    petalDrift(time,48,['#c46478','#ffd6dd','#e5a187'],60,1120);
  }
  function father(time){
    wash('#1c2b49c4','#322638c5');glow(987,368,509,332,'#edac756c',.92);
    const dusk=rise(time,.08,1.72);
    alpha(dusk*.78,()=>{
      const trail=ctx.createLinearGradient(355,614,1141,474);
      trail.addColorStop(0,'#ffca8e0a');trail.addColorStop(.54,'#fff0bb7d');trail.addColorStop(1,'#f6b0790a');
      for(let i=0;i<4;i++){
        ctx.strokeStyle=trail;ctx.lineWidth=1+i*.58;
        const offset=i*9+wind(time*.7+i)*3;
        ctx.beginPath();ctx.moveTo(323,620+offset);ctx.bezierCurveTo(425,568+offset,752,620-offset,1242,515-offset);ctx.stroke();
      }
    });
    const ride=inOut((time-.48)/3.65),x=lerp(760,946,ride),y=lerp(545,370,ride)+wind(time*2.4)*2.2;
    glow(x+40,y-62,217,191,'#ffd28177',ride*.66);
    glow(x,y+173,226,58,'#362238a0',ride*.7);
    sprite("father",x,y,lerp(271,331,ride),{rotation:lerp(-.1,-.015,ride),opacity:ride,shadow:19});
    const bell=rise(time,2.47,.3)*(1-rise(time,3.24,.75));
    star(x+101,y-70,10*bell,'#ffe2a5',4,ride);
    texture(time,70,['#f8cb88','#f9ddac','#a6a1cf'],'up');
  }
  function heart(x,y,r,color,width){
    ctx.strokeStyle=color;ctx.lineWidth=width;ctx.beginPath();ctx.moveTo(x,y+r*.72);
    ctx.bezierCurveTo(x-r*1.92,y-r*.51,x-r*.58,y-r*1.29,x,y-r*.60);
    ctx.bezierCurveTo(x+r*.58,y-r*1.29,x+r*1.92,y-r*.51,x,y+r*.72);ctx.stroke();
  }
  function valentine(time){
    wash('#5d1232cd','#260e2ad5');glow(442,374,513,316,'#d648806f',.88);
    for(let i=0;i<4;i++){
      const p=rise(time,.18+i*.49,1.42);
      alpha(p*(.56-i*.08),()=>heart(389,343,lerp(193,203+i*42,p),'#ff9faca6',2.7-i*.38));
    }
    const p=inOut((time-.8)/2.85);
    sprite("chocolate",lerp(172,397,p),lerp(541,380,p),352,{rotation:lerp(-.23,-.065,p),opacity:p,shadow:24});
    petalDrift(time,65,['#7e1746','#e86f90','#d33355'],23,1210);
  }
  function qixi(time){
    wash('#191b52d8','#242048d5');glow(640,432,530,214,'#676ada96',.88);
    const sky=rise(time,0,1.7);
    alpha(sky,()=>{
      for(let i=0;i<8;i++){
        ctx.beginPath();ctx.moveTo(-50,267+i*14);ctx.bezierCurveTo(289,290+i*15,875,572-i*17,1330,346+i*11);
        ctx.strokeStyle=i%2?'#b5b2f83b':'#d8cfff3a';ctx.lineWidth=1+i*.13;ctx.stroke();
      }
      for(let i=0;i<145;i++){
        const x=53+rand(i+293)*1171,y=211+wind(x*.0044-.6)*56+x*.119+rand(i+89)*76;
        const glowFactor=.34+wind(time*2+i)*.24;
        alpha(glowFactor,()=>i%14===0?star(x,y,6,'#e4ddff'):circle(x,y,1+rand(i+44)*2,'#dad6ff'));
      }
    });
    const p=inOut((time-1.85)/2.66);
    sprite("bridge",639,lerp(626,437,p),298,{opacity:p,shadow:21});
    for(const side of [1,-1]){
      const flight=inOut((time-.93-(side===1?0:.2))/3.25);
      const x=(side===1?-80:1360)+side*482*flight;
      const y=lerp(331,305,flight)-Math.sin(flight*Math.PI)*101+wind(time*2+side)*9;
      sprite("magpie",x,y,190,{rotation:side*(-.19+flight*.26),mirror:side===-1,opacity:flight,shadow:10});
    }
  }
  const renderers=[spring,lantern,dragon,moon,national,newYear,christmas,birthday,labor,wedding,doubleNinth,mother,father,valentine,qixi];

  function greeting(scene,time){
    const start=selected===5?3.06:selected===7?1.6:1.47;
    const p=rise(time,start,.85);
    if(p<=0)return;
    const [x,y]=scene.titlePos;
    alpha(p,()=>{
      const baseline=y+lerp(16,0,p);
      glow(x,baseline,310,120,'#170d21b8',.8);
      ctx.textAlign='center';ctx.textBaseline='middle';
      const metal=ctx.createLinearGradient(0,baseline-45,0,baseline+54);
      metal.addColorStop(0,scene.metal[0]);metal.addColorStop(.57,scene.metal[1]);metal.addColorStop(1,scene.metal[2]);
      ctx.font='800 '+(scene.title.length>4?72:83)+'px "Songti SC",STSong,"PingFang SC",serif';ctx.strokeStyle='#4f2925bd';ctx.lineWidth=4;
      ctx.shadowBlur=18;ctx.shadowColor='#14050dc7';
      ctx.strokeText(scene.title,x,baseline+1,435);ctx.fillStyle=metal;ctx.fillText(scene.title,x,baseline,435);
      ctx.shadowBlur=7;ctx.fillStyle='#fff0d7';ctx.font='500 25px "PingFang SC","Microsoft YaHei",sans-serif';
      const letters=Array.from(scene.wish);
      if(letters.length<=19)ctx.fillText(scene.wish,x,baseline+70,450);
      else{
        const middle=Math.ceil(letters.length/2);
        ctx.font='500 20px "PingFang SC","Microsoft YaHei",sans-serif';
        ctx.fillText(letters.slice(0,middle).join(''),x,baseline+62,450);
        ctx.fillText(letters.slice(middle).join(''),x,baseline+86,450);
      }
      const shine=.65+.35*wind(time*1.7);
      if(scene.wish&&ctx.measureText(scene.wish).width<258)alpha(shine,()=>{
        line(scene.metal[1],1.1,[[x-179,baseline+70],[x-139,baseline+70]]);
        line(scene.metal[1],1.1,[[x+139,baseline+70],[x+179,baseline+70]]);
        star(x-179,baseline+70,6,scene.metal[0]);star(x+179,baseline+70,6,scene.metal[0]);
      });
    });
  }

  function paint(sec){
    ctx.setTransform(canvas.width/W,0,0,canvas.height/H,0,0);
    ctx.clearRect(0,0,W,H);
    ctx.imageSmoothingQuality='high';
    if(bar)bar.style.transform='scaleX('+clamp(sec/9)+')';
    alpha(rise(sec,0,.26)*(1-rise(sec,7.65,1.35)),()=>{
      ctx.translate(layout.x,layout.y);
      ctx.scale(layout.scale,layout.scale);
      ctx.translate(-640,-352);
      if(simple||selected<0)greeting({...scene,titlePos:[640,329]},Math.max(4,sec));
      else{renderers[selected](sec);greeting(scene,sec);}
    });
  }
  const layout={};
  const parent=canvas.parentElement;
  function measure(){
    const info=parent.querySelector('.tv-information'),dock=parent.querySelector('.tv-app-title,.tv-dock');
    const unit=H/Math.max(1,parent.clientHeight);
    const top=info?Math.max(88,(info.offsetTop+info.offsetHeight)*unit+5):88;
    const bottom=dock?dock.offsetTop*unit-8:H-24;
    const narrow=bottom-top<197;
    layout.x=narrow?(info?.querySelector('.tv-forecast')?1014:266):640;
    layout.y=narrow?Math.max(160,(90+bottom)/2):(top+bottom)/2;
    layout.scale=narrow?Math.min(.4,Math.max(.24,(bottom-90)/520)):Math.min(.81,(bottom-top)/510);
  }
  let observer;
  function begin(){
    if(disposed)return;
    measure();
    const start=performance.now();
    function frame(now){
      if(disposed)return;
      const elapsed=Math.min(9,(now-start)/1000);
      paint(play?elapsed:scene.still);
      if(play&&elapsed<9)raf=requestAnimationFrame(frame);
    }
    frame(start);
    observer=new ResizeObserver(()=>{measure();if(!play)paint(scene.still);});
    observer.observe(parent);
    const info=parent.querySelector('.tv-information');
    if(info)observer.observe(info);
  }
  Promise.all(ready).then(begin,()=>{simple=true;begin();});
  return ()=>{disposed=true;cancelAnimationFrame(raf);observer?.disconnect();};
}
