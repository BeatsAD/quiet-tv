export const staticWallpaperAccept='image/*,.jpg,.jpeg,.png,.webp,.heic,.heif,.avif,.bmp,.gif';
export const wallpaperAccept=staticWallpaperAccept+',video/*,.mp4,.mov,.mkv,.webm,.m4v,.3gp,.3g2,.ts,.m2ts,.mts,.mpg,.mpeg,.vob,.flv';
const videoPattern=/\.(mp4|mov|mkv|webm|m4v|3gp|3g2|ts|m2ts|mts|mpg|mpeg|vob|flv)$/i;
const imagePattern=/\.(jpe?g|png|webp|heic|heif|avif|bmp|gif)$/i;
export function isVideoWallpaperFile(file:File){return file.type.startsWith('video/')||videoPattern.test(file.name);}
/** Match the TV cover policy and preserve original upload filenames. */
export function mediaLabel(filename:string){return filename.replace(/\.[^.]+$/,'').replace(/[\x00-\x1f\x7f-\x9f/\\]/g,' ').trim().slice(0,48).replace(/[\uD800-\uDBFF]$/,'')||'我的壁纸';}
export const coverWidth=720,coverHeight=406;
export function cropGeometry(width:number,height:number,zoom:number,x:number,y:number,iconFrame?:{width:number;height:number}){
  const frameWidth=iconFrame?.width??coverWidth,frameHeight=iconFrame?.height??coverHeight;
  const fit=iconFrame?Math.min:Math.max;
  const scale=fit(frameWidth/width,frameHeight/height)*zoom;
  return {width:width*scale,height:height*scale,left:(frameWidth-width*scale)*x/100,top:(frameHeight-height*scale)*y/100};
}

export function staticCover(buffer:ArrayBuffer,type:string){
  const view=new DataView(buffer),text=(p:number)=>String.fromCharCode(...new Uint8Array(buffer,p,4));
  if(type==='image/jpeg')return view.byteLength>=3&&view.getUint16(0)===0xffd8;
  const png=type==='image/png',start=png?8:12;
  if(view.byteLength<start||png&&(view.getUint32(0)!==0x89504e47||view.getUint32(4)!==0x0d0a1a0a)||!png&&(text(0)!=='RIFF'||text(8)!=='WEBP'))return false;
  for(let p=start;p+8<=view.byteLength;){const size=view.getUint32(png?p:p+4,!png),kind=text(png?p+4:p);if(['acTL','ANIM','ANMF'].includes(kind))return false;const next=p+8+size+(png?4:size%2);if(next>view.byteLength)return false;p=next;}
  return true;
}

export function mediaRenameTarget(params:URLSearchParams){
  const id=params.get('rename'),source=params.get('source')||'wallpaper';
  return id&&/^user-[a-f0-9-]{36}$/.test(id)&&['wallpaper','screensaver'].includes(source)?{id,source}:null;
}

export function wallpaperProblem(file:File,limits:Record<string,number>={},staticOnly=false){
  const video=isVideoWallpaperFile(file);
  return !file.size?'文件不能为空':video&&staticOnly?'请选择静态壁纸':!video&&!imagePattern.test(file.name)&&!file.type.startsWith('image/')?'不支持的图片格式':!video&&limits.wallpaper>0&&file.size>limits.wallpaper?'文件超过大小上限或电视可用空间':'';
}

function webpAnimationState(bytes:Uint8Array):0|1|2{
  if(bytes.length<12)return 0;
  const view=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
  let hasAnim=false,frames=0,pos=12;
  while(pos+8<=bytes.length){
    const kind=String.fromCharCode(bytes[pos],bytes[pos+1],bytes[pos+2],bytes[pos+3]);
    const size=view.getUint32(pos+4,true);
    if(kind==='ANIM')hasAnim=true;
    else if(kind==='ANMF'){frames++;if(frames>=2)return 2;}
    const next=pos+8+size+(size&1);
    if(next<=pos||next>bytes.length)break;
    pos=next;
  }
  return hasAnim||frames>0?1:0;
}

function gifIsAnimated(bytes:Uint8Array):boolean{
  if(bytes.length<14)return false;
  let pos=6;
  const packed=bytes[pos+4];
  pos+=7;
  if(packed&0x80)pos+=3*(1<<((packed&0x07)+1));
  let frames=0;
  const skipSubBlocks=()=>{
    while(pos<bytes.length){
      const size=bytes[pos++];
      if(size===0)return true;
      pos+=size;
    }
    return false;
  };
  while(pos<bytes.length){
    const marker=bytes[pos++];
    if(marker===0x3b)return false;
    if(marker===0x21){
      pos++;
      if(!skipSubBlocks())return false;
    }else if(marker===0x2c){
      frames++;
      if(frames>=2)return true;
      if(pos+9>bytes.length)return false;
      const localPacked=bytes[pos+8];
      pos+=9;
      if(localPacked&0x80)pos+=3*(1<<((localPacked&0x07)+1));
      if(pos>=bytes.length)return false;
      pos++;
      if(!skipSubBlocks())return false;
    }else{
      return false;
    }
  }
  return false;
}

export async function inspectWallpaperImage(file:File):Promise<'native'|'transcode'|'animated'>{
  const head=new Uint8Array(await file.slice(0,32).arrayBuffer());
  if(head.length>=3&&head[0]===0xff&&head[1]===0xd8&&head[2]===0xff)return 'native';
  if(head.length>=8&&head[0]===0x89&&head[1]===0x50&&head[2]===0x4e&&head[3]===0x47
    &&head[4]===0x0d&&head[5]===0x0a&&head[6]===0x1a&&head[7]===0x0a)return 'native';
  if(head.length>=12&&head[0]===0x52&&head[1]===0x49&&head[2]===0x46&&head[3]===0x46
    &&head[8]===0x57&&head[9]===0x45&&head[10]===0x42&&head[11]===0x50){
    const full=new Uint8Array(await file.arrayBuffer());
    const state=webpAnimationState(full);
    return state===2?'animated':state===1?'transcode':'native';
  }
  if(head.length>=6&&head[0]===0x47&&head[1]===0x49&&head[2]===0x46&&head[3]===0x38
    &&(head[4]===0x37||head[4]===0x39)&&head[5]===0x61){
    const full=new Uint8Array(await file.arrayBuffer());
    return gifIsAnimated(full)?'animated':'transcode';
  }
  return 'transcode';
}

export async function transcodeWallpaperToJpeg(file:File):Promise<File>{
  const url=URL.createObjectURL(file);
  const canvas=document.createElement('canvas');
  try{
    const image=await new Promise<HTMLImageElement>((resolve,reject)=>{
      const img=new Image();
      img.onload=()=>resolve(img);
      img.onerror=()=>reject(new Error('当前浏览器无法解码这张图片，请先用相册编辑保存为 JPG'));
      img.src=url;
    });
    const width=image.naturalWidth,height=image.naturalHeight;
    if(!width||!height||width>16384||height>16384||width*height>40000000){
      throw new Error('图片尺寸过大，请选择不超过 4000 万像素的图片');
    }
    const longEdge=Math.max(width,height),shortEdge=Math.min(width,height);
    const scale=Math.min(1,3840/longEdge,2160/shortEdge);
    const targetW=Math.max(1,Math.round(width*scale)),targetH=Math.max(1,Math.round(height*scale));
    canvas.width=targetW;canvas.height=targetH;
    const context=canvas.getContext('2d');
    if(!context)throw new Error('无法创建图片转换画布');
    context.fillStyle='#000000';
    context.fillRect(0,0,targetW,targetH);
    context.drawImage(image,0,0,targetW,targetH);
    const blob=await new Promise<Blob>((resolve,reject)=>canvas.toBlob(value=>{
      if(value&&value.size>0)resolve(value);else reject(new Error('图片格式转换失败，请先用相册编辑保存为 JPG'));
    },'image/jpeg',0.92));
    const base=file.name.replace(/\.[^.]+$/,'').trim()||'wallpaper';
    return new File([blob],`${base}.jpg`,{type:'image/jpeg',lastModified:file.lastModified});
  }finally{
    canvas.width=0;canvas.height=0;
    URL.revokeObjectURL(url);
  }
}
