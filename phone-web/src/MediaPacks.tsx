import {useEffect,useRef,useState} from 'react';
import type {PhoneClient} from './api';
import {Row,ConfirmDialog} from './widgets';

const titles={holiday:'节日祝福素材',rest:'儿童休息背景',previews:'屏保预览图',ambience:'天气音效'};
type PackId=keyof typeof titles;
type Pack={ready:boolean;state:string;file:string;bytes:number;message:string;percent:number;paused:boolean};
export function mediaPack(client:PhoneClient,id:PackId){
  return (client.frame?.domains.components?.mediaPacks as Partial<Record<PackId,Pack>>|undefined)?.[id];
}
function size(bytes:number){
  return bytes<1000000?Math.round(bytes/1000)+' KB':(bytes/1000000).toFixed(2)+' MB';
}
function idle(pack:Pack){return !pack.ready&&['missing','failed'].includes(pack.state);}
export function DownloadAll({client,disabled,start}:{client:PhoneClient;disabled:boolean;start:()=>void}){
  const packs=Object.values(client.frame?.domains.components?.mediaPacks||{}) as Pack[];
  const total=packs.reduce((sum,pack)=>sum+(idle(pack)?pack.bytes:0),0);
  return <Row title="全部下载" icon="DownloadIcon" value={total?size(total):packs.every(p=>p.ready)?'已全部安装':'处理中'}
    disabled={disabled||!total} onClick={start}/>;
}
export function MediaPackRow({client,id,disabled,run,manage=false}:{
  client:PhoneClient;id:PackId;disabled:boolean;run:(action:string,id:string)=>Promise<boolean>;manage?:boolean;
}){
  const input=useRef<HTMLInputElement>(null);
  const [confirm,setConfirm]=useState(false),[uploading,setUploading]=useState(false),[error,setError]=useState('');
  const pack=mediaPack(client,id);
  const requested=useRef(false);
  useEffect(()=>{
    // Opening the screensaver library already requests its preview pack.
    if(manage||disabled||id==='previews'||!pack||pack.paused||!idle(pack)||requested.current)return;
    requested.current=true;
    void run('auto',id);
  },[manage,disabled,pack,id,run]);
  if(!pack||(!manage&&pack.ready))return null;
  const downloading=pack.state==='downloading'||pack.state==='queued';
  const failed=pack.state==='failed';
  const status=pack.state==='checking'||pack.state==='importing'||uploading?'':pack.state==='queued'?'等待下载':downloading?'正在下载  '+pack.percent+'%':pack.ready?'已安装':failed?'未完成':'未下载';
  const blocked=disabled||uploading||pack.state==='checking'||pack.state==='importing'||pack.state==='updating';
  const label=pack.state==='updating'?'正在更新':uploading||pack.state==='importing'?'正在导入':pack.state==='checking'?'正在校验':downloading?'取消下载':
    pack.ready?'移除素材':failed?'重新下载':'下载';
  async function upload(file:File){
    if(!pack||blocked||downloading||pack.ready)return;
    setUploading(true);setError('');
    try{
      if(file.size!==pack.bytes)throw new Error('请选择 '+pack.file);
      const response=await fetch(client.resource('api/media-packs/'+id),{
        method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/octet-stream'},body:file
      });
      const data=await response.json();
      if(!response.ok||!data.installed)throw new Error(data.message||'导入未完成，请重试');
      await client.refresh();
    }catch(e){setError(e instanceof Error?e.message:'无法导入素材');}
    finally{setUploading(false);}
  }
  return <>
    <Row title={titles[id]} icon="ImageIcon" disabled={blocked} value={label}
      hint={[size(pack.bytes),status].filter(Boolean).join('  ')}
      onClick={()=>{setError('');if(pack.ready)setConfirm(true);else void run(downloading?'mediaCancel':'mediaStart',id);}}/>
    {pack.state==='downloading'&&<progress style={{display:'block',width:'100%',height:4}} aria-label={titles[id]} max={100} value={pack.percent}/>}
    {idle(pack)&&<>
      <input hidden type="file" accept=".zip,application/zip" ref={input} onChange={e=>{
        const file=e.currentTarget.files?.[0];e.currentTarget.value='';if(file)void upload(file);
      }}/>
      <p className="section-note"><button className="text-action" type="button" disabled={blocked}
        onClick={()=>input.current?.click()}>从手机导入</button>{'  '}
        {failed&&<button type="button" className="text-action" disabled={blocked} onClick={()=>{setError('');void run('later',id);}}>稍后再试</button>}
        {failed&&<small style={{display:'block',overflowWrap:'anywhere'}}>{pack.file}</small>}</p>
    </>}
    {!pack.ready&&(error||pack.message)&&<p role="alert" className="form-error">{error||pack.message}</p>}
    {confirm&&<ConfirmDialog title={'移除'+titles[id]+'？'} cancelLabel="取消" confirmLabel="确认移除" busyLabel="正在移除"
      busy={disabled} disabled={blocked} destructive onCancel={()=>setConfirm(false)}
      onConfirm={()=>{setConfirm(false);void run('remove',id);}}>设置会保留，再次使用时需要重新下载。</ConfirmDialog>}
  </>;
}
