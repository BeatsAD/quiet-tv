import { useState } from 'react';
import { createPortal } from 'react-dom';
import type { Media, PhoneClient } from './api';
import { ResourceImage } from './widgets';

type Props={
  client:PhoneClient;
  items:Media[];
  saved:string[];
  saver:boolean;
  initial:'image'|'video';
  disabled:boolean;
  actionsHost:HTMLElement|null;
  apply:(ids:string[])=>void;
};

export function MediaRotation({client,items,saved,saver,initial,disabled,actionsHost,apply}:Props){
  const [filter,setFilter]=useState<string>(saver?'all':initial);
  const ranks=new Map(items.map(item=>[item.id,0]));
  const [ids,setIds]=useState(()=>saved.filter(id=>ranks.has(id)));
  const types=saver?['all','image','video']:['image','video'];
  const visible=items.filter(item=>filter==='all'||(item.video||item.kind==='video'?'video':'image')===filter);
  const selected=ids.filter(id=>ranks.has(id));
  selected.forEach((id,i)=>{if(!ranks.get(id))ranks.set(id,i+1);});
  const all=visible.length>0&&visible.every(item=>ranks.get(item.id));
  function toggleAll(){
    if(!all)return setIds([...selected,...visible.filter(item=>!ranks.get(item.id)).map(item=>item.id)]);
    const removed=new Set(visible.map(item=>item.id));
    setIds(selected.filter(id=>!removed.has(id)));
  }
  const count=selected.length;
  return <>
    <div className="media-tabs rotation-tools">
      <div role="group" aria-label="素材类型">{types.map(type=>
        <button type="button" key={type} aria-pressed={filter===type} onClick={()=>setFilter(type)}>
          {type==='all'?'全部':type==='image'?'图片':'视频'}
        </button>)}</div>
      <button type="button" className="text-action" disabled={!visible.length||disabled} onClick={toggleAll}>{all?'取消全选':'全选'}</button>
    </div>
    <div className="rotation-grid">{visible.map(item=>{
      const order=ranks.get(item.id)!;
      const seconds=Math.floor(item.durationMs/1000);
      return <button key={item.id} type="button" disabled={disabled} aria-pressed={order>0}
        onClick={()=>setIds(order?selected.filter(id=>id!==item.id):[...selected,item.id])}>
        <span className="rotation-art">
          <ResourceImage src={client.resource(`wallpaper/${encodeURIComponent(item.id)}?v=${encodeURIComponent(item.posterVersion||String(item.bytes))}`)} alt=""/>
          {!!order&&<strong>{order}</strong>}
          {(item.video||item.kind==='video')&&<small>▶ {Math.floor(seconds/60)}:{String(seconds%60).padStart(2,'0')}</small>}
        </span>
        <span>{item.name}</span>
      </button>;
    })}</div>
    {!visible.length&&<p className="section-note">{filter==='image'?'暂无图片':filter==='video'?'暂无视频':'暂无素材'}</p>}
    {actionsHost&&createPortal(<button type="button" className="primary-button" disabled={!count||disabled}
      onClick={()=>apply(selected)}>{count===1?saver?'应用屏保':'应用壁纸':`应用轮播（${count}）`}</button>,actionsHost)}
  </>;
}
