import {Fragment,useEffect,useRef,useState} from 'react';
import type {PhoneClient} from './api';
import {mediaPack} from './MediaPacks';
import {cachedResourceImage} from './ResourceImageCache';
import {ConfirmDialog,Icon,MediaThumbnail,ResourceImage,fileSize} from './widgets';
import './saver-library.css';

type Item={id:string;name:string;bytes:number;version:number;installed:number;ready:boolean;update:boolean;hdHash?:string};
type Library={items:Item[];selected:string;busy:string;token:string;percent:number;checking:boolean;error:string;notice:string};
function library(client:PhoneClient){
  return client.frame?.domains.saverLibrary?.saverLibrary as Library|undefined;
}
function preferred(client:PhoneClient,state=library(client)){
  const last=client.frame?.domains.screensaver?.saverGreetingArtwork;
  return state?.items.find(it=>it.id===state.selected)||state?.items.find(it=>it.id===last)||state?.items[0];
}
export function saverArtworkName(client:PhoneClient){
  return preferred(client)?.name;
}
function source(client:PhoneClient,item:Item,active=false){
  const path=active?'active':'thumb';
  const version=active?item.installed+'-'+client.frame?.revisions.screensaver:item.version;
  return client.resource(`api/preview-image/saver-library/${path}/${item.id}?v=${version}`);
}

function ArtworkSample({name,thumb,hd}:{name:string;thumb:string;hd:string}){
  const [missing,setMissing]=useState(false);
  const [request,setRequest]=useState(()=>!!hd&&!!cachedResourceImage(hd));
  const [ready,setReady]=useState(false);
  useEffect(()=>{
    if(!hd||request)return;
    const timer=window.setTimeout(()=>setRequest(true),300);
    return ()=>window.clearTimeout(timer);
  },[hd,request]);
  return <>
    {missing?!ready&&<button type="button" className="saver-retry" onClick={()=>setMissing(false)}>重新加载预览</button>:
      <ResourceImage src={thumb} alt={name} fetchPriority="high" onError={()=>setMissing(true)}/>}
    {request&&<ResourceImage className="library-hd" src={hd} alt={missing?name:''} fetchPriority="high"
      onLoad={()=>setReady(true)}/>}
  </>;
}

function useArtworkPreview(client:PhoneClient,item?:Item,latest=false){
  const state=library(client);
  const [failed,setFailed]=useState('');
  const busy=item&&item.id===state?.busy;
  const full=item?.ready&&!(latest&&(busy||item.update))?source(client,item,true):'';
  const thumb=item?source(client,item):'';
  const hd=item?.hdHash?client.resource(`api/preview-image/saver-library/hd/${item.id}/${item.hdHash}`):'';
  useEffect(()=>{setFailed('');},[full,thumb]);
  const broken=!!item&&(!!full&&failed===full||!item.ready&&item.id===state?.selected);
  const showFull=!!full&&!broken;
  const preview=<div className="tv-preview saver-preview" aria-label="手机屏保预览">
    {!item?<span className="library-placeholder">暂无作品</span>:
      showFull?<ResourceImage key={item.id} src={full} alt={item.name} fetchPriority="high" onError={()=>setFailed(full)}/>:
        <ArtworkSample key={thumb+hd} name={item.name} thumb={thumb} hd={hd}/>}
  </div>;
  return {preview,broken};
}

export function LibraryPreview({client}:{client:PhoneClient}){
  const {preview,broken}=useArtworkPreview(client,preferred(client));
  return <>{preview}{broken&&<p className="preview-status" role="status">作品不可用，请重新下载</p>}</>;
}

export function SaverContentPicker({client,options,disabled,hint,onChange,onClose,media}:{
  media:React.ReactNode;
  client:PhoneClient;options:{value:string|number;title:string}[];disabled:boolean;hint?:string;
  onChange:(value:string|number)=>void;onClose:()=>void;
}){
  const current=client.value('saverContent');
  const [expanded,expand]=useState(false);
  return <div className="saver-choices">
    <div className="setting-group">
      {options.map(({value,title})=>{
        const greeting=value==='greeting';
        return <Fragment key={value}>
          <button type="button" className="setting-row choice-list-option" disabled={disabled}
              aria-pressed={current===value} aria-expanded={greeting?expanded:undefined}
              onClick={()=>greeting?expand(!expanded):onChange(value)}>
            <span className="row-title">{value==='clock'?'时钟':title}</span>
            {current===value&&<Icon name="CheckIcon" className="choice-check selected"/>}
            {greeting&&<Icon name="ChevronDownIcon" className="chevron"/>}
          </button>
          {greeting&&expanded&&<SaverLibrary media={media} client={client} disabled={disabled} onClose={onClose}/>}
        </Fragment>;
      })}
    </div>
    {hint&&<small className="row-note">{hint}</small>}
  </div>;
}

function SaverLibrary({client,disabled,onClose,media}:{media:React.ReactNode;client:PhoneClient;disabled:boolean;onClose:()=>void}){
  const state=library(client);
  const section=useRef<HTMLElement>(null);
  const [selection,select]=useState(()=>preferred(client,state)?.id||'');
  const [applying,setApplying]=useState('');
  const [pending,setPending]=useState(false),[error,setError]=useState('');
  const [removal,setRemoval]=useState<{item:Item;active:boolean;revision?:string}>();
  const item=state?.items.find(it=>it.id===selection)||preferred(client,state);
  const {preview,broken}=useArtworkPreview(client,item,true);
  useEffect(()=>{
    section.current?.scrollIntoView({block:'start'});
    void run('browse','');
  },[client]);
  const locked=disabled||pending;
  const active=!!item&&item.ready&&item.id===state?.selected;
  const busy=!!item&&item.id===state?.busy;
  const retry=item?.update||broken||!!state?.error&&applying===item?.id;
  const blocked=locked||busy||!!state?.busy&&(!item?.ready||retry);
  useEffect(()=>{
    if(!applying||pending||state?.busy||state?.error)return;
    setApplying('');
    if(active&&item?.id===applying)onClose();
  },[applying,pending,state?.busy,state?.error,active,item?.id,onClose]);
  async function run(field:string,value:string,revision?:string){
    setPending(true);setError('');
    try{
      await client.command('saverLibrary',field,value,revision,false);
      if(field==='download'||field==='retry')setApplying(value);
      else if(field==='cancel'||field==='remove')setApplying('');
      if(['use','remove','download','retry'].includes(field))await client.refresh(false);
      if(field==='use')onClose();
    }catch(problem){setError(problem instanceof Error?problem.message:'操作失败，请重试');}
    finally{setPending(false);setRemoval(undefined);}
  }
  function useItem(){
    if(!item||blocked)return;
    if(active&&!retry)onClose();
    else void run(retry?'retry':item.ready?'use':'download',item.id);
  }
  const problem=error||state?.error||(broken&&!busy?'作品不可用，请重新下载':'');
  return <section ref={section} className="saver-library" aria-label="节日祝福作品">
    {media}
    <div className="library-panel">
      {preview}
      <div className="library-bar">
        <span>{item?.name||'节日祝福'}</span>
        <button type="button" disabled={state?.checking||locked} onClick={()=>void run('refresh','')}>{state?.checking?'正在刷新…':'刷新'}</button>
      </div>
      {(problem||state?.notice)&&<p role="status" className={problem?'form-error':''}>{problem||state?.notice}</p>}
      {state&&item&&<div className="library-actions">
        {item.ready&&!busy&&<button type="button" disabled={locked} className="danger"
          onClick={()=>setRemoval({item,active,revision:client.frame?.revisions.saverLibrary})}>删除</button>}
        {item.update&&!busy&&!active&&<button type="button" disabled={locked||!!state.busy} onClick={()=>void run('update',item.id)}>更新</button>}
        {busy?<button type="button" disabled={locked} onClick={()=>void run('cancel',state.token)}>取消下载  {state.percent}%</button>:
          <button type="button" className="apply" disabled={blocked} onClick={useItem}>
            {item.update?'更新并使用':retry?'重新下载并使用':active?'完成':item.ready?'使用':'下载并使用'}
          </button>}
      </div>}
    </div>
    <div className="library-tiles">
      {state?.items.map(it=><button key={it.id} type="button" aria-pressed={it.id===item?.id}
          onFocus={()=>select(it.id)} onClick={event=>{
            if(event.detail===0&&it.id===item?.id)useItem();
            else select(it.id);
          }}>
        <div style={{position:'relative'}}>
          <MediaThumbnail key={String(mediaPack(client,'previews')?.ready)} src={source(client,it)}/>
        </div>
        <span>{it.name}</span>
        <small>{it.id===state.busy?`下载中  ${state.percent}%`:it.ready?it.id===state.selected?'使用中':'已下载':fileSize(it.bytes)}
          {it.update&&it.id!==state.busy?'  有更新':''}</small>
      </button>)}
    </div>
    {removal&&<ConfirmDialog title={`删除「${removal.item.name}」？`} busy={pending} disabled={disabled}
      onCancel={()=>setRemoval(undefined)} onConfirm={()=>void run('remove',removal.item.id,removal.revision)}>
      <p>{removal.active?'删除后屏保将恢复跟随桌面。':'只删除电视上的这张屏保，之后可重新下载。'}</p>
    </ConfirmDialog>}
  </section>;
}
