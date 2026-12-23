(()=>{
const $=id=>document.getElementById(id),english=!navigator.language.toLowerCase().startsWith('zh');
const message=(zh,en)=>english?en:zh;
const imageAccept='image/*,.jpg,.jpeg,.png,.webp,.heic,.heif,.avif,.bmp,.gif';
const imagePattern=/\.(jpe?g|png|webp|heic|heif|avif|bmp|gif)$/i;
function randomRequestId(){const random=new Uint8Array(16);crypto.getRandomValues(random);return Array.from(random,n=>n.toString(16).padStart(2,'0')).join('');}
function webpAnimationState(bytes){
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
function gifIsAnimated(bytes){
  if(bytes.length<14)return false;
  let pos=6;const packed=bytes[pos+4];pos+=7;
  if(packed&0x80)pos+=3*(1<<((packed&0x07)+1));
  let frames=0;
  const skipSubBlocks=()=>{while(pos<bytes.length){const size=bytes[pos++];if(size===0)return true;pos+=size;}return false;};
  while(pos<bytes.length){
    const marker=bytes[pos++];
    if(marker===0x3b)return false;
    if(marker===0x21){pos++;if(!skipSubBlocks())return false;}
    else if(marker===0x2c){
      frames++;if(frames>=2)return true;
      if(pos+9>bytes.length)return false;
      const localPacked=bytes[pos+8];pos+=9;
      if(localPacked&0x80)pos+=3*(1<<((localPacked&0x07)+1));
      if(pos>=bytes.length)return false;pos++;
      if(!skipSubBlocks())return false;
    }else return false;
  }
  return false;
}
async function inspectImage(file){
  const head=new Uint8Array(await file.slice(0,32).arrayBuffer());
  if(head.length>=3&&head[0]===0xff&&head[1]===0xd8&&head[2]===0xff)return 'native';
  if(head.length>=8&&head[0]===0x89&&head[1]===0x50&&head[2]===0x4e&&head[3]===0x47&&head[4]===0x0d&&head[5]===0x0a&&head[6]===0x1a&&head[7]===0x0a)return 'native';
  if(head.length>=12&&head[0]===0x52&&head[1]===0x49&&head[2]===0x46&&head[3]===0x46&&head[8]===0x57&&head[9]===0x45&&head[10]===0x42&&head[11]===0x50){
    const state=webpAnimationState(new Uint8Array(await file.arrayBuffer()));
    return state===2?'animated':state===1?'transcode':'native';
  }
  if(head.length>=6&&head[0]===0x47&&head[1]===0x49&&head[2]===0x46&&head[3]===0x38&&(head[4]===0x37||head[4]===0x39)&&head[5]===0x61){
    return gifIsAnimated(new Uint8Array(await file.arrayBuffer()))?'animated':'transcode';
  }
  return 'transcode';
}
async function transcodeToJpeg(file){
  const url=URL.createObjectURL(file),canvas=document.createElement('canvas');
  try{
    const image=await new Promise((resolve,reject)=>{const img=new Image();img.onload=()=>resolve(img);img.onerror=()=>reject(new Error(message('当前浏览器无法解码这张图片，请先用相册编辑保存为 JPG','This browser cannot decode the image. Save it as JPG first.')));img.src=url;});
    const width=image.naturalWidth,height=image.naturalHeight;
    if(!width||!height||width>16384||height>16384||width*height>40000000)throw new Error(message('图片尺寸过大，请选择不超过 4000 万像素的图片','Image dimensions exceed 40 megapixels'));
    const longEdge=Math.max(width,height),shortEdge=Math.min(width,height);
    const scale=Math.min(1,3840/longEdge,2160/shortEdge);
    const targetW=Math.max(1,Math.round(width*scale)),targetH=Math.max(1,Math.round(height*scale));
    canvas.width=targetW;canvas.height=targetH;
    const context=canvas.getContext('2d');if(!context)throw new Error(message('无法创建图片转换画布','Unable to convert image'));
    context.fillStyle='#000000';context.fillRect(0,0,targetW,targetH);context.drawImage(image,0,0,targetW,targetH);
    const blob=await new Promise((resolve,reject)=>canvas.toBlob(value=>{if(value&&value.size>0)resolve(value);else reject(new Error(message('图片格式转换失败，请先用相册编辑保存为 JPG','Image conversion failed. Save it as JPG first.')));},'image/jpeg',0.92));
    const base=file.name.replace(/\.[^.]+$/,'').trim()||'wallpaper';
    return new File([blob],`${base}.jpg`,{type:'image/jpeg',lastModified:file.lastModified});
  }finally{canvas.width=0;canvas.height=0;URL.revokeObjectURL(url);}
}
let items=[],xhr=null,running=false,stopped=false,limits=null,videosAllowed=false;
let uploadBase=new URL('.',location.href);
const needsCode=location.pathname==='/';
$('pairing').hidden=!needsCode;$('editor').hidden=needsCode;
if(english){
  document.documentElement.lang='en';document.title='Quiet TV  Upload wallpaper';
  $('editor-title').textContent='Upload wallpaper';$('choose-label').textContent='Choose images and videos (multiple)';
  $('photo').setAttribute('aria-label','Choose wallpaper images and videos (multiple)');$('queue').setAttribute('aria-label','Wallpaper uploads');
  $('files-label').textContent='Choose from files';$('files').setAttribute('aria-label','Choose image or video files (multiple)');$('send').textContent='Upload and save all';$('cancel').textContent='Stop uploading';$('progress').setAttribute('aria-label','Upload progress');
  $('pair-title').textContent='Connect to TV';document.querySelector('label[for=code]').textContent='Connection code';$('code').placeholder='6 digits';$('connect').textContent='Connect to TV';
}
function error(text){$('error').textContent=text;$('error').hidden=false;}
async function capabilities(){
  limits=null;$('photo').disabled=$('files').disabled=true;$('send').disabled=true;
  try{const response=await fetch(new URL('info',uploadBase));if(!response.ok)throw Error();const data=await response.json();if(data.purpose!=='wallpaper')throw Error();limits=data;
    videosAllowed=Array.isArray(data.videoFormats)&&data.videoFormats.length>0;
    if(!videosAllowed){
      $('photo').accept=$('files').accept=imageAccept;
      $('photo').setAttribute('aria-label',message('选择静态壁纸（可多选）','Choose static wallpapers (multiple)'));
      $('files').setAttribute('aria-label',message('从文件选择静态壁纸（可多选）','Choose static wallpaper files (multiple)'));
    }
    const videoLimit=videosAllowed?message('  视频大小受电视可用空间限制。',' Videos are limited by TV storage.'):'';
    $('fileinfo').textContent=message('图片最大 ','Images up to ')+(data.imageMaxBytes/1024/1024)+message(' MB。',' MB.')+videoLimit+message('  上传期间请保持电视上传页打开。',' Keep the TV upload screen open.');
    render();
  }catch{error(message('会话不可用，请在电视重新打开上传页面。','Session unavailable. Reopen upload on your TV.'));}
}
if(!needsCode)void capabilities();
$('pair-form').addEventListener('submit',async event=>{
  event.preventDefault();$('pair-error').hidden=true;$('connect').disabled=true;
  try{const response=await fetch(new URL('connect',location.href),{method:'POST',headers:{'Content-Type':'text/plain'},body:$('code').value});const result=await response.json();
    if(!response.ok){$('pair-error').textContent=result.message;$('pair-error').hidden=false;return;}
    uploadBase=new URL(result.path,location.href);$('pairing').hidden=true;$('editor').hidden=false;await capabilities();
  }catch{$('pair-error').textContent=message('连接失败，请保持电视上传页面打开。','Connection failed. Keep the TV upload screen open.');$('pair-error').hidden=false;}
  finally{$('connect').disabled=false;}
});
function retryable(item){return !item.invalid&&['ready','failed'].includes(item.state);}
function render(){
  $('queue').replaceChildren();
  for(const [index,item] of items.entries()){
    const row=document.createElement('li'),label=document.createElement('label'),input=document.createElement('input'),detail=document.createElement('p'),status=document.createElement('p');
    row.dataset.uploadState=item.state;label.textContent=message('素材名称 ','Media name ')+(index+1);input.type='text';input.maxLength=48;input.value=item.name;input.disabled=running||!retryable(item);input.setAttribute('aria-label',label.textContent);input.autocomplete='off';
    input.addEventListener('input',()=>{item.name=input.value;});label.append(input);detail.className='detail';detail.textContent=item.file.name+'  '+(item.file.size/1024/1024).toFixed(1)+' MB';status.textContent=item.message;status.setAttribute('role','status');
    row.append(label,detail,status);$('queue').append(row);item.status=status;
  }
  $('photo').disabled=$('files').disabled=running||!limits;for(const id of ['choose-label','files-label'])$(id).setAttribute('aria-disabled',String(running||!limits));
  $('choose-label').textContent=videosAllowed
    ?(items.length?message('继续添加图片或视频','Add more images or videos'):message('选择图片或视频（可多选）','Choose images and videos (multiple)'))
    :(items.length?message('继续添加静态壁纸','Add more static wallpapers'):message('选择静态壁纸（可多选）','Choose static wallpapers (multiple)'));
  $('send').disabled=running||!items.some(retryable)||items.some(item=>item.state==='unknown');$('send').textContent=items.some(item=>!item.invalid&&item.state==='failed')?message('重试未完成上传','Retry unfinished uploads'):message('上传并保存全部','Upload and save all');$('cancel').hidden=!running;
}
function update(item,state,text){item.state=state;item.message=text;if(item.status){item.status.textContent=text;item.status.parentElement.dataset.uploadState=state;}}
function addFiles(event){
  const input=event.target;if(running||!limits)return;const chosen=Array.from(input.files);input.value='';if(!chosen.length)return;
  items.push(...chosen.map(file=>{
    const video=file.type.startsWith('video/')||/\.(mp4|mov|mkv|webm|m4v|3gp|3g2|ts|m2ts|mts|mpg|mpeg|vob|flv)$/i.test(file.name);
    const maximum=video?limits.videoMaxBytes:limits.imageMaxBytes;
    const invalid=video&&!videosAllowed?message('请选择静态壁纸','Choose a static wallpaper'):!file.size?message('文件不能为空','Empty file'):!video&&!imagePattern.test(file.name)&&!file.type.startsWith('image/')?message('不支持的图片格式','Unsupported image format'):maximum>0&&file.size>maximum?message('文件超过大小上限或电视可用空间','File exceeds the size limit or available TV storage'):'';
    const name=file.name.replace(/\.[^.]+$/,'').replace(/[\u0000-\u001f\u007f-\u009f/\\]/g,' ').trim().slice(0,48).replace(/[\uD800-\uDBFF]$/,'')||message('我的壁纸','My wallpaper');
    const request=randomRequestId();
    return {file,name,video,request,invalid:!!invalid,state:invalid?'failed':'ready',message:invalid||message('等待上传','Waiting to upload')};
  }));$('error').hidden=true;$('status').textContent=message('已选择 ','Selected ')+items.length+message(' 项',' files');$('progress').hidden=true;render();
}
$('photo').addEventListener('change',addFiles);$('files').addEventListener('change',addFiles);
function sendOnce(item,index,payload){return new Promise(resolve=>{
  const request=new XMLHttpRequest();xhr=request;
  const extension=payload.name.match(/\.[a-z0-9]{2,5}$/i);
  request.open('POST',new URL('upload',uploadBase));request.setRequestHeader('X-Wallpaper-Request',item.request);request.setRequestHeader('Content-Type',payload.type||'application/octet-stream');request.setRequestHeader('X-Wallpaper-Name',encodeURIComponent(item.name.trim()+(extension?extension[0]:'')));request.setRequestHeader('X-Wallpaper-Kind',item.video?'video':'image');request.timeout=item.video?0:90000;
  const prefix=`${index+1}/${items.length}  `;
  request.upload.onprogress=event=>{if(event.lengthComputable){const percent=Math.round(event.loaded/event.total*100);$('progress').setAttribute('aria-valuenow',String(percent));$('progress').querySelector('span').style.width=percent+'%';update(item,'uploading',percent===100?message('正在校验并保存','Validating and saving'):message('正在上传 ','Uploading ')+percent+'%');$('status').textContent=prefix+item.file.name+'  '+item.message;}};
  function finish(retry){xhr=null;resolve(retry);}
  async function unknown(text){
    try{const response=await fetch(new URL('uploads/'+item.request,uploadBase));if(response.ok){const result=await response.json();if(result.saved||result.id&&!result.pending){update(item,'saved',message('已核对，已保存到素材库','Confirmed saved to library'));finish(false);return;}}}catch{}
    update(item,'unknown',text);stopped=true;finish(false);
  }
  request.onload=()=>{let result;try{result=JSON.parse(request.responseText);}catch{unknown(message('保存结果待核对，请在电视素材库确认','Save result unknown. Check the TV library.'));return;}
    if(request.status===201){update(item,result.pending?'pending':'saved',result.pending?message('已传到电视，待电视确认保存','Received by TV; confirm Save on TV'):message('已保存到素材库','Saved to library'));finish(false);return;}
    if(request.status>=400&&request.status<500&&![403,408,409,410].includes(request.status)){
      const text=result.message||message('上传失败','Upload failed');
      const canRetry=!item.video&&!stopped&&request.status===400&&/不支持|无法读取|解码|Invalid image|Unsupported|Cannot decode|文件格式/i.test(text);
      if(!canRetry)update(item,'failed',text);
      finish(canRetry);return;
    }
    unknown(result.message||message('结果待核对，后续上传已停止','Result unknown. Remaining uploads stopped.'));
  };
  request.onerror=()=>unknown(message('连接中断，保存结果待核对','Connection lost; check the save result on TV'));
  request.ontimeout=()=>unknown(message('响应超时，保存结果待核对','Response timed out; check the save result on TV'));
  request.onabort=()=>unknown(message('已停止传输，保存结果请在电视核对','Transfer stopped; check the save result on TV'));
  request.send(payload);
});}
async function send(item,index){
  let payload=item.file,transcoded=false;
  if(!item.video){
    try{
      const kind=await inspectImage(item.file);
      if(kind==='animated'){update(item,'failed',message('动态图片暂不支持，请使用 MP4 视频','Animated images are not supported. Use MP4.'));return;}
      if(kind==='transcode'){
        update(item,'uploading',message('正在转换图片格式','Converting image format'));
        payload=await transcodeToJpeg(item.file);transcoded=true;item.request=randomRequestId();
        if(limits.imageMaxBytes>0&&payload.size>limits.imageMaxBytes){update(item,'failed',message('文件超过大小上限或电视可用空间','File exceeds the size limit or available TV storage'));return;}
      }
    }catch(error){update(item,'failed',error&&error.message?error.message:message('图片无法处理','Image cannot be processed'));return;}
  }
  const shouldRetry=await sendOnce(item,index,payload);
  if(shouldRetry&&!transcoded&&!stopped){
    try{
      update(item,'uploading',message('正在转换兼容格式重试','Converting and retrying'));
      const converted=await transcodeToJpeg(item.file);
      if(limits.imageMaxBytes>0&&converted.size>limits.imageMaxBytes){update(item,'failed',message('文件超过大小上限或电视可用空间','File exceeds the size limit or available TV storage'));return;}
      item.request=randomRequestId();
      await sendOnce(item,index,converted);
    }catch(error){update(item,'failed',error&&error.message?error.message:message('图片无法处理','Image cannot be processed'));}
  }
}
$('send').addEventListener('click',async()=>{
  if(running||!items.some(retryable)||items.some(item=>item.state==='unknown'))return;
  if(items.some(item=>retryable(item)&&(!item.name.trim()||item.name.trim().length>48||/[\u0000-\u001f\u007f-\u009f/\\]/.test(item.name)))){error(message('请填写每项素材名称，最多 48 个字符，不能包含斜线或控制字符','Enter a name for each file (up to 48 characters, no slashes or control characters)'));return;}
  running=true;stopped=false;$('error').hidden=true;$('progress').hidden=false;render();
  try{for(const [index,item] of items.entries()){
    if(stopped)break;if(!retryable(item))continue;
    update(item,'uploading',message('正在上传','Uploading'));$('status').textContent=`${index+1}/${items.length}  ${item.file.name}`;$('progress').setAttribute('aria-valuenow','0');$('progress').querySelector('span').style.width='0%';await send(item,index);
  }}finally{running=false;$('progress').hidden=true;render();const count=state=>items.filter(item=>item.state===state).length;
    $('status').textContent=message('已保存 ','Saved ')+count('saved')+message(' 项  失败 ','  Failed ')+count('failed')+message(' 项  待核对 ','  Check ')+count('unknown')+message(' 项','')+(count('pending')?message('  待电视保存 ','  Pending TV save ')+count('pending'):'')+(stopped?message('  后续上传已停止','  Remaining uploads stopped'):'');
  }
});
$('cancel').addEventListener('click',()=>{stopped=true;if(xhr)xhr.abort();});
window.addEventListener('pagehide',()=>{stopped=true;if(xhr)xhr.abort();});
})();
