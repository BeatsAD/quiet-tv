import { useEffect, useState } from 'react';
import type { PhoneClient } from './api';

export function useDailyTask(client:PhoneClient,disabled:boolean,field:'dailySource'|'dailyRefresh'){
  const [taskId,setTaskId]=useState(''),[requesting,setRequesting]=useState(false),[error,setError]=useState('');
  const tasks=client.tasks(),task=tasks.find(item=>item.id===taskId),values=client.values();
  const busy=requesting||!!values.dailyPending||tasks.some(item=>item.domain==='wallpaper'&&['dailyRefresh','dailySource','dailyApply'].includes(item.kind)&&['queued','running','ready'].includes(item.state));
  const problem=error||(task&&['failed','unknown','cancelled'].includes(task.state)?task.message:'');
  const switching=field==='dailySource',source=switching?values.dailySource:undefined;
  useEffect(()=>{if(switching){setError('');setTaskId('');}},[source]);
  async function submit(value:string|number|true){
    if(disabled||busy||switching&&values.wallMode==='daily'&&value===source)return;
    setRequesting(true);setTaskId('');setError('');
    try{
      const result=await client.command('wallpaper',field,value),id=result.operation?.taskId;
      if(typeof id!=='string')throw new Error(switching?'来源切换结果未确认，请重新读取电视设置':'刷新结果未确认，请重试');
      setTaskId(id);void client.refresh();
    }catch(error){setError(error instanceof Error?error.message:switching?'来源切换未完成':'刷新未完成，请重试');}
    finally{setRequesting(false);}
  }
  return {busy,problem,submit,source};
}

export function DailyWallpaperRefresh({client,disabled}:{client:PhoneClient;disabled:boolean}){
  const {busy,problem,submit}=useDailyTask(client,disabled,'dailyRefresh');
  return <><button className="primary-button" disabled={disabled||busy} aria-busy={busy} onClick={()=>void submit(true)}>{busy?'刷新中…':problem?'重试':'刷新壁纸'}</button>{problem&&<p className="form-error" role="alert">{problem}</p>}</>;
}
