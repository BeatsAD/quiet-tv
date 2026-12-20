import { type PhoneClient } from './api';
import { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { ConfirmDialog, FormDialog, Group, Icon, Row, SettingStatus, fileSize } from './widgets';

export type WeatherComponentId="weather"|"weather-static";
export const weatherComponents:WeatherComponentId[]=["weather","weather-static"];
export function weatherComponentTitle(id:WeatherComponentId){return id==="weather"?"动态天气壁纸组件":"静态天气壁纸组件";}
type Status={preferred?:boolean;applyWhenReady?:boolean;updateAvailable?:boolean;version?:string;supported?:boolean;ready?:boolean;canUninstall?:boolean;uninstallSupported?:boolean;updatePending?:boolean;reason?:string;state?:string;message?:string;downloadedBytes?:number;totalBytes?:number;silentCheckedAt?:number;silentMessage?:string};
export function weatherComponent(client:PhoneClient,id:WeatherComponentId):Status{return client.frame?.domains.components?.[id] as Status||{};}
export function preferredWeatherComponent(client:PhoneClient):WeatherComponentId{
  return !weatherComponent(client,"weather-static").preferred&&weatherComponent(client,"weather").supported?"weather":"weather-static";
}
export function StaticWeatherDownload({client,busy,disabled,onClose,run,error}:{
  client:PhoneClient;busy:boolean;disabled:boolean;onClose:()=>void;run:(action:string)=>Promise<boolean>;error:string;
}){
  const s=weatherComponent(client,'weather-static');
  const downloading=['checking','downloading','verifying'].includes(s.state||'')&&s.applyWhenReady;
  const total=s.totalBytes||0,done=s.downloadedBytes||0;
  useEffect(()=>{if(s.ready&&!busy)onClose();},[s.ready,busy,onClose]);
  if(downloading)return <FormDialog confirm title="正在下载静态天气壁纸" onClose={onClose} busy={busy} actions={
    <button type="button" className="secondary-button" disabled={busy||disabled} onClick={async()=>{if(await run('cancel'))onClose();}}>取消下载</button>}>
    <div className="upload-progress" role="status">
      <progress aria-label="静态天气壁纸下载进度" max={total||1} value={total&&s.state==='downloading'?done:undefined}/>
      <SettingStatus tone="progress" label={s.state==='verifying'?'正在校验':total?Math.floor(done*100/total)+'%':'正在读取组件信息'}/>
    </div>
    <p>下载完成后自动使用</p>
    {error&&<p className="form-error" role="alert">{error}</p>}
  </FormDialog>;
  return <ConfirmDialog title="下载静态天气壁纸？" cancelLabel="暂不下载" confirmLabel="下载并使用" busyLabel="正在提交…"
    busy={busy} disabled={disabled||!s.supported} destructive={false} onCancel={onClose} onConfirm={()=>void run('downloadAndUse')}>
    <p>动态天气壁纸暂不可用。下载后，壁纸会随当地天气和昼夜自动切换。</p>
    {(error||s.state==='failed')&&<p className="form-error" role="alert">{error||s.message||'下载未完成，请重试'}</p>}
  </ConfirmDialog>;
}
export function WeatherComponentRow({client,id,onClick}:{client:PhoneClient;id:WeatherComponentId;onClick:()=>void}){
  const s=weatherComponent(client,id),busy=['checking','downloading','verifying'].includes(s.state||'');
  const selected=client.frame?.domains.wallpaper?.weatherComponent===id;
  if(!s.supported&&!s.canUninstall)return null;
  const status=s.state==='removing'?'正在卸载':s.state==='remove_failed'?'卸载未完成':busy?weatherResourceStates[s.state!]:s.reason;
  const installed=selected?'使用中':'已下载';
  const value=s.updateAvailable?(selected?'使用中  有可用更新':'有可用更新'):s.ready?installed:'未下载';
  return <Row title={weatherComponentTitle(id)} icon="SunIcon" value={busy||s.state==='removing'?<SettingStatus label={status||value} tone="progress"/>:status||value} navigate onClick={onClick}/>;
}
const weatherResourceStates:Record<string,string>={
  checking:'正在读取',downloading:'正在下载',verifying:'正在校验',ready:'已下载',
  failed:'下载未完成',cancelled:'已取消',removing:'正在卸载',remove_failed:'卸载未完成',
};
export function WeatherComponent({client,id,run,apply,disabled,actionsHost,offerStatic}:{
  client:PhoneClient;id:WeatherComponentId;apply:()=>Promise<boolean>;run:(action:string)=>Promise<boolean>;disabled:boolean;actionsHost:HTMLElement|null;offerStatic:()=>void;
}){
  const [confirm,setConfirm]=useState(false),[submitting,setSubmitting]=useState(false);
  const s=weatherComponent(client,id),state=s.state||'';
  const busy=['checking','downloading','verifying'].includes(state),removing=state==='removing',removeFailed=state==='remove_failed';
  const total=Number(s.totalBytes||0),done=Number(s.downloadedBytes||0);
  const resourceStatus=removing||removeFailed?weatherResourceStates[state]:
    s.reason||(state==='ready'&&s.updateAvailable?'有可用更新':s.updatePending?'重启应用后生效':weatherResourceStates[state]||(s.ready?'已下载':'未下载'));
  const selected=client.frame?.domains.wallpaper?.weatherComponent===id;
  const canApply=s.ready&&s.supported&&!selected&&!busy&&!removing&&!removeFailed
    &&(id==='weather-static'||preferredWeatherComponent(client)==='weather');
  const updateLabel=s.updateAvailable?'更新天气资源':'检查组件更新';
  const fallback=id==='weather'&&state==='failed'&&!s.ready&&!s.canUninstall&&!weatherComponent(client,'weather-static').ready;
  const uninstallBlocked=disabled||!s.canUninstall||busy||removing;
  return <div className="weather-component">
    <Group>
      <Row title="下载位置" value={client.metadata?.device.name||'当前电视'}/>
      <Row title="天气资源" value={busy||removing?<SettingStatus tone="progress" label={weatherResourceStates[state]}/>:(selected&&state==='ready'?'使用中':resourceStatus)+(s.ready&&s.version?'  '+s.version:'')}/>
      <Row title="下载大小" value={total?fileSize(total):'下载前读取'}/>
      {id==='weather-static'?<>
        <Row title="最近检查" value={s.silentCheckedAt?new Date(s.silentCheckedAt).toLocaleString('zh-CN'):'尚未检查'}/>
        {s.silentMessage&&<p className="section-note" role="status">{s.silentMessage}</p>}
      </>:<details className="weather-component-requirements">
        <summary className="setting-row">
          <span className="row-title">设备要求</span>
          <span className="row-value">{'安卓 5.0+  OpenGL ES 3.0'}</span>
          <Icon name="ChevronDownIcon" className="chevron"/>
        </summary>
        <p className="section-note">需要安卓 5.0 及以上，并支持 OpenGL ES 3.0。动态天气会占用更多内存和图形资源，实际流畅度取决于电视性能。</p>
      </details>}
      {canApply&&<Row title={updateLabel} icon="ReloadIcon" disabled={disabled} onClick={()=>void run('start')}/>}
    </Group>
    {id==='weather-static'&&<p className="section-note">纯天空壁纸随当地天气和昼夜渐变。</p>}
    {busy&&<div className="weather-component-progress" role="status">
      <div className="upload-progress">
        <progress aria-label="天气资源下载进度" max={total||1} value={total&&s.state==='downloading'?done:undefined}/>
        <span>{state==='verifying'?'正在校验':total?`${fileSize(done)} / ${fileSize(total)}  ${Math.floor(done*100/total)}%`:'正在读取并校验组件信息'}</span>
      </div>
      <p className="section-note">{s.applyWhenReady?'下载完成后自动使用':'关闭页面后，电视会继续下载。'}</p>
    </div>}
    {s.message&&<p className="section-note" role="status">{s.message}</p>}
    {actionsHost&&createPortal(<div className="paired-actions">
      {fallback?<button type="button" className="secondary-button" disabled={disabled} onClick={offerStatic}>静态天气壁纸</button>:
        <button type="button" className="secondary-button" disabled={uninstallBlocked} onClick={()=>setConfirm(true)}>卸载</button>}
      {canApply?<button type="button" className="primary-button" disabled={disabled} onClick={()=>void apply()}>
        {id==='weather-static'?'应用静态天气':'应用动态天气'}
      </button>:<button type="button" className="primary-button" disabled={disabled||!s.supported||removing||removeFailed}
        onClick={()=>void run(busy?'cancel':'start')}>{busy?'取消下载':s.ready?updateLabel:'下载天气资源'}</button>}
    </div>,actionsHost)}
    {confirm&&<ConfirmDialog title="卸载天气资源？" confirmLabel="卸载" busyLabel="正在提交…" busy={submitting}
      disabled={uninstallBlocked} onCancel={()=>setConfirm(false)}
      onConfirm={async()=>{setSubmitting(true);try{if(await run('uninstall'))setConfirm(false);}finally{setSubmitting(false);}}}>
      <p>移除这套天气资源。当前背景需要这套资源时会自动切换，天气设置保留。</p>
    </ConfirmDialog>}
  </div>;
}
