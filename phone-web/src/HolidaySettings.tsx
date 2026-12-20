import {mediaPack} from './MediaPacks';
import { Fragment, useEffect, useRef, useState } from 'react';
import type { PhoneClient, Value } from './api';
import { ChoiceField, ConfirmDialog, Group, Icon, Row, SwitchRow } from './widgets';
import { icon, showGreeting, themes, type GreetingPlacement } from './holidayArt.js';

type Scheduled={id:string;name:string;date:string;minute:number;theme:string};
type Event=Scheduled & {
  message:string;enabled:boolean;lunar:boolean;leap:boolean;annual:boolean;
  year:number;month:number;day:number;playedToday:boolean;
};
export type HolidayState={
  southern:boolean;minute:number;revision:number;today:string;
  next:(Scheduled & {title:string;wish:string})|null;
  events:Event[];
  builtin:{id:string;name:string;international:boolean;enabled:boolean;rule:string;date:string}[];
};
type Run=(field:string,value:Value)=>Promise<boolean>;
type Route=(kind:string,title:string,id?:string)=>void;
type Props={state:HolidayState;disabled:boolean;run:Run};

function hhmm(minute:number){
  return [Math.floor(minute/60),minute%60].map(n=>String(n).padStart(2,'0')).join(':');
}
function minute(value:string){
  const [h,m]=value.split(':').map(Number);
  return h*60+m;
}
function schedule(event:Scheduled){
  const [,month,day]=event.date.split('-');
  return Number(month)+'月'+Number(day)+'日  '+hhmm(event.minute);
}

type DesktopFrame=GreetingPlacement & {url:string;width:number;height:number};

export function HolidayDesktop({client,theme,title,wish,play=false,replay=0}:{
  client:PhoneClient;theme?:string;title?:string;wish?:string;play?:boolean;replay?:number;
}){
  const artwork=mediaPack(client,'holiday')?.ready!==false;
  const [artFailed,setArtFailed]=useState(false);
  const canvas=useRef<HTMLCanvasElement>(null),progress=useRef<HTMLSpanElement>(null);
  const [frame,setFrame]=useState<DesktopFrame>(),[failed,setFailed]=useState(false),[reload,setReload]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    let url='';
    const timeout=setTimeout(()=>{controller.abort();setFailed(true);},8000);
    const refresh=()=>{if(!document.hidden)setReload(n=>n+1);};
    document.addEventListener('visibilitychange',refresh);
    setFrame(undefined);setFailed(false);
    async function load(){
      const response=await fetch(client.resource('api/holiday/desktop'),{cache:'no-store',signal:controller.signal});
      const [x,y,scale,,textOffset=0]=(response.headers.get('X-Quiet-Greeting')||'').split(',').map(Number);
      if(!response.ok||![x,y,scale,textOffset].every(Number.isFinite)||scale<=0)throw new Error();
      const blob=await response.blob();
      if(controller.signal.aborted)return;
      const image=new Image();
      image.src=url=URL.createObjectURL(blob);
      await image.decode();
      if(!controller.signal.aborted)setFrame({url,x,y,scale,textOffset,width:image.naturalWidth,height:image.naturalHeight});
    }
    load().catch(()=>{if(!controller.signal.aborted)setFailed(true);}).finally(()=>clearTimeout(timeout));
    return ()=>{
      document.removeEventListener('visibilitychange',refresh);
      clearTimeout(timeout);controller.abort();
      if(url)URL.revokeObjectURL(url);
    };
  },[client,reload]);
  useEffect(()=>{
    setArtFailed(false);
    if(frame&&theme&&artwork)return showGreeting(canvas.current!,theme,title,wish,play,progress.current,frame,()=>setArtFailed(true));
  },[frame,theme,title,wish,play,replay,artwork]);
  return <div className="tv-preview holiday-desktop" aria-label="电视首屏预览" style={frame?{aspectRatio:frame.width+'/'+frame.height}:undefined}>
    {frame?<>
      <img src={frame.url} alt="电视当前首屏"/>
      {theme&&<canvas ref={canvas} width={960} height={Math.round(960*frame.height/frame.width)} className="holiday-layer" aria-hidden="true"/>}
      {artFailed&&<button type="button" className="saver-retry" style={{position:'absolute',inset:0}} onClick={()=>setReload(n=>n+1)}>重新加载祝福素材</button>}
      {play&&artwork&&<span className="holiday-track"><span ref={progress}/></span>}
    </>:<div role="status">{failed?<>请将电视切回首屏<button type="button" className="text-action" onClick={()=>setReload(n=>n+1)}>重试</button></>:'正在读取电视首屏…'}</div>}
  </div>;
}

export function HolidayEntry({state,open,expanded,toggle}:{state:HolidayState;open:Route;expanded:boolean;toggle:()=>void}){
  const group=useRef<HTMLDivElement>(null);
  useEffect(()=>{if(expanded)group.current?.scrollIntoView({block:'nearest'});},[expanded]);
  const count=state.builtin.filter(item=>item.enabled).length;
  const next=state.next;
  return <>
    <button type="button" className="setting-row holiday-entry" aria-expanded={expanded} onClick={toggle}>
      <Icon name="CalendarIcon" className="row-icon"/><span className="row-title">节日祝福</span>
      <span className="row-value">{next?schedule(next):'未安排'}</span>
      <Icon name="ChevronDownIcon" className="chevron"/>
    </button>
    {expanded&&<div ref={group} className="holiday-options">
      <Row title="祝福预览" navigate onClick={()=>open('holiday-preview','祝福预览')}/>
      <Row title="内置节日" value={'已选 '+count+' / '+state.builtin.length} navigate onClick={()=>open('holiday-builtin','内置节日')}/>
      <Row title="我的节日" value={state.events.length?state.events.length+' 项':'添加'} navigate onClick={()=>open('holiday-mine','我的节日')}/>
    </div>}
  </>;
}

export function HolidayPreview({client,disabled,run}:{client:PhoneClient;disabled:boolean;run:Run}){
  const movie=useRef<HTMLDivElement>(null);
  const waiting=mediaPack(client,'holiday')?.ready===false;
  const [sample,setSample]=useState(themes[0]),[replay,setReplay]=useState(0);
  return <>
    <div ref={movie} className="holiday-movie">
      <HolidayDesktop client={client} theme={sample.id} play replay={replay}/>
      <div className="holiday-actions">
        <span>{waiting?'素材就绪后自动预览':sample.name}</span>
        <button type="button" className="text-action" disabled={waiting} onClick={()=>setReplay(old=>old+1)}>重播</button>
        <button type="button" className="primary-button" disabled={disabled||waiting} onClick={()=>void run('preview',sample.id)}>在电视上预览</button>
      </div>
    </div>
    <div className="holiday-gallery">{themes.map(theme=>
      <button key={theme.id} type="button" aria-pressed={sample===theme} onClick={()=>{if(sample===theme)setReplay(n=>n+1);else setSample(theme);movie.current?.scrollIntoView({block:'nearest'});}}>
        {mediaPack(client,'holiday')?.ready!==false&&<img alt="" loading="lazy" decoding="async" src={icon(theme)} width="32" height="32"/>}{theme.name}
      </button>)}</div>
  </>;
}

export function HolidayBuiltins({state,disabled,run}:Props){
  const [time,setTime]=useState(hhmm(state.minute));
  useEffect(()=>setTime(hhmm(state.minute)),[state.minute]);
  return <>
    <Group>
      <form className="holiday-time-setting" onSubmit={event=>{event.preventDefault();void run('minute',minute(time));}}>
        <label htmlFor="holiday-time">播放时间</label>
        <input id="holiday-time" type="time" value={time} required disabled={disabled} onChange={event=>setTime(event.target.value)}/>
        {time&&time!==hhmm(state.minute)&&<button className="text-action" type="submit" disabled={disabled}>保存</button>}
      </form>
    </Group>
    {[false,true].map(international=><Group key={String(international)} title={international?'国际':'国内'}>
      {state.builtin.filter(item=>item.international===international).map(item=>{
        const chooseDate=item.id==='small-year'&&item.enabled;
        return <Fragment key={item.id}>
          <SwitchRow title={item.name} hint={chooseDate?undefined:item.rule} checked={item.enabled} disabled={disabled}
            onChange={()=>void run('builtin',{id:item.id,enabled:!item.enabled,southern:state.southern})}/>
          {chooseDate&&<ChoiceField title="小年日期" value={state.southern?24:23} disabled={disabled}
            options={[{value:23,title:'腊月二十三'},{value:24,title:'腊月二十四'}]}
            onChange={day=>void run('builtin',{id:item.id,enabled:true,southern:day===24})}/>}
        </Fragment>;
      })}
    </Group>)}
  </>;
}

export function MyHolidays({state,open,disabled}:{state:HolidayState;open:Route;disabled:boolean}){
  const events=[...state.events].sort((a,b)=>Number(!a.enabled)-Number(!b.enabled)
    || (a.date||'9999').localeCompare(b.date||'9999') || a.minute-b.minute);
  return <>
    <button type="button" className="primary-button" disabled={disabled} onClick={()=>open('holiday-edit','新增节日')}>新增节日</button>
    {events.length>0&&<Group>{events.map(item=><Row key={item.id} title={item.name} icon="CalendarIcon" navigate
      hint={item.date?schedule(item):undefined} value={!item.enabled?'已停用':!item.date?(item.playedToday?'已播放':'已过期'):undefined}
      onClick={()=>open('holiday-edit','编辑节日',item.id)}/>)}</Group>}
  </>;
}

export function HolidayEditor({client,state,id,disabled,run,back}:{
  client:PhoneClient;state:HolidayState;id:string;disabled:boolean;run:Run;back:()=>void;
}) {
  const item=state.events.find(value=>value.id===id);
  const [todayYear,todayMonth,todayDay]=state.today.split('-');
  const [draft,setDraft]=useState(()=>({
    id,name:item?.name||'',message:item?.message||'',theme:item?.theme||'birthday',enabled:item?.enabled??true,
    lunar:item?.lunar??false,leap:item?.leap??false,annual:item?.annual??true,
    year:item?.year?String(item.year):todayYear,month:item?String(item.month):todayMonth,day:item?String(item.day):todayDay,
    time:hhmm(item?.minute??1140),
  }));
  const [editRevision,setEditRevision]=useState(state.revision),[date,setDate]=useState(''),[confirm,setConfirm]=useState(false);
  const { lunar,leap,annual,year,month,day,time }=draft;
  const conflict=state.revision!==editRevision;
  const dateFields={lunar,leap:lunar&&leap,annual,year:annual?0:Number(year),month:Number(month),day:Number(day),minute:minute(time)};
  useEffect(()=>{
    setDate('');
    if(!month||!day||!time||(!annual&&!year))return;
    const controller=new AbortController();
    const timeout=setTimeout(()=>{
      void client.holidayDate({lunar,leap:lunar&&leap,annual,year:annual?0:Number(year),
        month:Number(month),day:Number(day),minute:minute(time)},controller.signal)
        .then(result=>{if(!controller.signal.aborted)setDate(result.date||'暂无可播放日期');})
        .catch(()=>{if(!controller.signal.aborted)setDate('请检查日期');});
    },200);
    return ()=>{clearTimeout(timeout);controller.abort();};
  },[client,lunar,leap,annual,year,month,day,time]);

  function update<K extends keyof typeof draft>(key:K,value:(typeof draft)[K]) {
    setDraft(old=>({...old,[key]:value}));
  }
  const validName=Array.from(draft.name.trim()).length>0&&Array.from(draft.name.trim()).length<=24;
  const validMessage=Array.from(draft.message.trim()).length<=64;
  const isValid=validName&&validMessage&&!!time&&!!month&&!!day&&(annual||!!year);
  const unavailable=!!id&&!item;
  return <form className="holiday-editor" onSubmit={event=>{
    event.preventDefault();
    if(!disabled&&!conflict&&isValid&&!unavailable)void run('save',{...draft,...dateFields,editRevision}).then(ok=>{if(ok)back();});
  }}>
    <Group>
      <div className="holiday-field"><label htmlFor="holiday-name">节日名称</label>
        <input id="holiday-name" value={draft.name} required maxLength={48} disabled={disabled} onChange={event=>update('name',event.target.value)}/>
      </div>
      <div className="holiday-field"><label htmlFor="holiday-message">祝福语</label>
        <input id="holiday-message" value={draft.message} maxLength={128} disabled={disabled} onChange={event=>update('message',event.target.value)}/>
      </div>
      <div className="holiday-field"><label htmlFor="holiday-calendar">历法</label>
        <select id="holiday-calendar" value={lunar?'lunar':'gregorian'} disabled={disabled} onChange={event=>update('lunar',event.target.value==='lunar')}>
          <option value="gregorian">公历</option><option value="lunar">农历</option>
        </select>
      </div>
      <div className="holiday-field"><label htmlFor="holiday-repeat">重复</label>
        <select id="holiday-repeat" value={String(annual)} disabled={disabled} onChange={event=>update('annual',event.target.value==='true')}>
          <option value="true">每年</option><option value="false">仅一次</option>
        </select>
      </div>
      {lunar&&<label className="holiday-checkbox"><input type="checkbox" checked={leap} disabled={disabled}
        onChange={event=>update('leap',event.target.checked)}/>闰月</label>}
      <div className="holiday-date-fields">
        {!annual&&<label>年<input type="number" min="1901" max={lunar?'2100':'9999'} required value={year}
          disabled={disabled} onChange={event=>update('year',event.target.value)}/></label>}
        <label>月<input type="number" min="1" max="12" required value={month}
          disabled={disabled} onChange={event=>update('month',event.target.value)}/></label>
        <label>日<input type="number" min="1" max={lunar?'30':'31'} required value={day}
          disabled={disabled} onChange={event=>update('day',event.target.value)}/></label>
      </div>
      {date&&<p className="section-note" role="status">{date.includes('-')?`下次日期  ${date}`:date}
        {annual&&lunar&&leap?'  仅在对应闰月播放':annual&&lunar&&Number(day)===30?'  小月按月末'
          :annual&&!lunar&&Number(month)===2&&Number(day)===29?'  平年按 2 月 28 日':''}</p>}
      <div className="holiday-field"><label htmlFor="holiday-time">播放时间</label>
        <input id="holiday-time" type="time" required value={time} disabled={disabled} onChange={event=>update('time',event.target.value)}/>
      </div>
      <div className="holiday-field"><label htmlFor="holiday-theme">祝福主题</label>
        <select id="holiday-theme" value={draft.theme} disabled={disabled} onChange={event=>update('theme',event.target.value)}>
          {themes.map(theme=><option key={theme.id} value={theme.id}>{theme.name}</option>)}
        </select>
      </div>
      <label className="holiday-checkbox"><input type="checkbox" checked={draft.enabled} disabled={disabled}
        onChange={event=>update('enabled',event.target.checked)}/>启用</label>
    </Group>
    {(!validName&&draft.name||!validMessage)&&<p className="form-error" role="alert">名称最多 24 个字符，祝福语最多 64 个字符。</p>}
    {unavailable?<p className="form-error" role="alert">电视上已删除这个节日。</p>:conflict&&
      <p className="form-error" role="alert">电视上的节日设置已变化。<button type="button" className="text-action"
        onClick={()=>setEditRevision(state.revision)}>已核对，保留输入</button></p>}
    <div className="holiday-editor-actions">
      <button type="button" className="secondary-button" disabled={disabled||!validName||!validMessage||mediaPack(client,'holiday')?.ready===false}
        onClick={()=>void run('preview',{name:draft.name,message:draft.message,theme:draft.theme})}>在电视上预览</button>
      <button type="submit" className="primary-button" disabled={disabled||!isValid||conflict||unavailable}>保存</button>
    </div>
    {item&&<button type="button" className="text-action danger" disabled={disabled||conflict} onClick={()=>setConfirm(true)}>删除节日</button>}
    {confirm&&item&&<ConfirmDialog title="删除节日？" busy={disabled} onCancel={()=>setConfirm(false)}
      onConfirm={()=>void run('delete',id).then(ok=>{if(ok)back();})}><p>{item.name}</p></ConfirmDialog>}
  </form>;
}
