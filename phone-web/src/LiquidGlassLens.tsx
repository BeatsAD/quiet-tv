import {useEffect, useRef} from 'react';

/** Refract the preview's existing wallpaper frame below the foreground. */
export function LiquidGlassLens({brightness,blur,suspended,surface='dock'}:{brightness:number;blur:number;suspended:boolean;surface?:'dock'|'control'|'empty'}){
  const ref=useRef<HTMLCanvasElement>(null);
  useEffect(()=>{
    const control=surface==='control';
    const canvas=ref.current, host=canvas?.parentElement, scene=host?.closest('.tv-preview');
    const backdrop=scene?.querySelector('.tv-background');
    if(!canvas||!scene||!host||!backdrop||suspended)return;
    const context=canvas.getContext('2d'), sample=document.createElement('canvas');
    const source=sample.getContext('2d',{willReadFrequently:true});
    if(!source||!context)return;
    let pending=0, map=new Int32Array(0), oldRadius=-1, oldUnit=-1;
    let result:ImageData|undefined;
    const tint=document.createElement('canvas');
    tint.width=tint.height=5;
    const meter=tint.getContext('2d',{willReadFrequently:true});
    const resetShade=()=>{
      host.style.removeProperty('--glass-filter');
      host.style.removeProperty('--glass-edge');
      host.style.removeProperty('--rim-top');
      host.style.removeProperty('--rim-bottom');
    };
    const draw=()=>{
      pending=0;
      if(document.hidden)return;
      const video=backdrop.querySelector('video');
      const frame=video&&video.readyState>=2?video:backdrop.querySelector('img');
      const rect=host.getBoundingClientRect(), screen=scene.getBoundingClientRect();
      const density=control?window.devicePixelRatio:1;
      const scale=Math.min(density,(control?64:600)/Math.max(1,rect.width));
      const w=Math.round(rect.width*scale),h=Math.round(rect.height*scale);
      if(!w||!h)return;
      const unit=screen.width/960*scale;
      const radius=control?Math.min(w,h)/2:Math.min(parseFloat(getComputedStyle(host).borderTopLeftRadius)*scale,w/2,h/2);
      if(!result||canvas.width!==w||canvas.height!==h||radius!==oldRadius||unit!==oldUnit){
        sample.width=canvas.width=w;sample.height=canvas.height=h;
        result=context.createImageData(w,h);
        oldRadius=radius;oldUnit=unit;
        const band=Math.min((control?8:12)*unit,radius*.76,h*.2),indices:number[]=[];
        for(let y=0;y<h;y++)for(let x=0;x<w;x++){
          const px=x+.5-w/2,py=y+.5-h/2;
          const qx=Math.abs(px)-w/2+radius,qy=Math.abs(py)-h/2+radius;
          const ax=Math.max(0,qx),ay=Math.max(0,qy),len=Math.hypot(ax,ay);
          const depth=radius-len-Math.min(Math.max(qx,qy),0);
          if(depth<0||depth>=band)continue;
          const nx=-Math.sign(px)*(len?ax/len:Number(qx>=qy));
          const ny=-Math.sign(py)*(len?ay/len:Number(qy>qx));
          const edge=1-depth/band;
          const bend=(control?1.8:1.6)*band*edge*edge;
          const sx=Math.min(w-1,Math.max(0,Math.round(x+nx*bend)));
          const sy=Math.min(h-1,Math.max(0,Math.round(y+ny*bend)));
          indices.push(y*w+x,sy*w+sx);
        }
        map=Int32Array.from(indices);
      }
      const iw=frame instanceof HTMLVideoElement?frame.videoWidth:frame?.naturalWidth;
      const ih=frame instanceof HTMLVideoElement?frame.videoHeight:frame?.naturalHeight;
      if(!frame||!iw||!ih){context.clearRect(0,0,w,h);resetShade();return;}
      const cover=Math.max(screen.width/iw,screen.height/ih);
      const left=(screen.left-rect.left+(screen.width-iw*cover)/2)*scale;
      const top=(screen.top-rect.top+(screen.height-ih*cover)/2)*scale;
      source.clearRect(0,0,w,h);
      source.drawImage(frame,left,top,iw*cover*scale,ih*cover*scale);
      const pixels=source.getImageData(0,0,w,h),original=new Uint32Array(pixels.data.buffer);
      if(meter){
        // Approximate the TV tone curve for each preview surface using its local sample.
        const inset=control?.25:0;
        meter.drawImage(sample,w*inset,h*inset,w*(1-2*inset),h*(1-2*inset),0,0,5,5);
        const colors=meter.getImageData(0,0,5,5).data;
        // Reuse the top and bottom rows of the exposure sample for the reflected hue.
        const rimColor=(row:number)=>{
          const rgb=[0,0,0];
          for(let x=0;x<5;x++)for(let c=0;c<3;c++)rgb[c]+=colors[(row*5+x)*4+c]/5;
          const peak=Math.max(40,...rgb);
          return rgb.map(channel=>Math.round(255*(.8+.2*channel/peak))).join(' ');
        };
        host.style.setProperty('--rim-top',rimColor(0));
        host.style.setProperty('--rim-bottom',rimColor(4));
        let luma=0;
        for(let i=0;i<colors.length;i+=4)
          luma+=brightness*(.2126*colors[i]+.7152*colors[i+1]+.0722*colors[i+2]);
        const y=luma/25,excess=Math.max(0,y-80);
        const x=Math.max(0,Math.min(1,(y-55)/90)),t=x*x*(3-2*x);
        const knee=control?81:135;
        const target=y-excess*excess/(excess+knee);
        const gain=y<1 ? 1 : (surface==='empty' ? .76*target+10 : target)/y;
        const edge=1-excess*excess/(excess+(control ? 120 : 175))/Math.max(1,y);
        host.style.setProperty('--glass-edge',`brightness(${edge}) saturate(${1/edge})`);
        host.style.setProperty('--glass-filter',
          `blur(${.4+(control ? .4 : .85)*t}cqw) brightness(${gain}) saturate(${(1+.1*t)/gain})`);
      }
      const warped=new Uint32Array(result.data.buffer);
      for(let i=0;i<map.length;i+=2)warped[map[i]]=original[map[i+1]];
      context.putImageData(result,0,0);
    };
    const schedule=()=>{if(!pending&&!document.hidden)pending=requestAnimationFrame(draw);};
    const resize=new ResizeObserver(schedule);resize.observe(host);resize.observe(scene);
    const changes=new MutationObserver(schedule);changes.observe(backdrop,{childList:true,attributes:true,subtree:true});
    const events=['load','loadeddata','timeupdate','seeked','error'];
    events.forEach(name=>backdrop.addEventListener(name,schedule,true));
    document.addEventListener('visibilitychange',schedule);schedule();
    return()=>{resetShade();resize.disconnect();changes.disconnect();cancelAnimationFrame(pending);
      events.forEach(name=>backdrop.removeEventListener(name,schedule,true));
      document.removeEventListener('visibilitychange',schedule);};
  },[suspended,surface,brightness]);
  return <canvas aria-hidden="true" ref={ref} className="tv-glass-lens" style={{filter:`brightness(${brightness}) var(--glass-edge,brightness(1)) blur(${blur/9.6}cqw)`}}/>;
}
