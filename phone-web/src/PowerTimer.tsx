import { useEffect, useState } from 'react';
import { type PhoneClient, type Value } from './api';
import { ChoiceField, Group, Row } from './widgets';

type Props = {
  client:PhoneClient;
  busy:boolean;
  run:(domain:string,field:string,value:Value)=>Promise<boolean>;
  close:()=>void;
};

function clock(minutes:number) {
  return [Math.floor(minutes/60),minutes%60].map(n=>String(n).padStart(2,'0')).join(':');
}

function projectedTime(at:number,now:number,timeZone:string) {
  const date=new Intl.DateTimeFormat('zh-CN',{timeZone,month:'numeric',day:'numeric'});
  const time=new Intl.DateTimeFormat('zh-CN',{timeZone,hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(at);
  return (date.format(now)!==date.format(at)?'明天 ':time>='18:00'?'今晚 ':'今天 ')+time;
}

export function PowerTimer({client,busy,run,close}:Props) {
  const power=client.frame!.domains.power;
  const [daily,setDaily]=useState(power.nextDaily===true);
  const once=Number(power.sleepAt),repeat=Number(power.dailySleepMinute);
  const enabled=daily?repeat>=0:once>0;
  const initial=daily?(repeat<0?23*60:repeat):Number(power.sleepMinutes);
  const action=(daily?power.dailyShutdown:power.onceShutdown)===true;
  const [minutes,setMinutes]=useState(initial);
  const [shutdown,setShutdown]=useState(action);
  const [time,setTime]=useState(Date.now);
  const now=time+Number(client.metadata?.clockOffsetMs||0);
  useEffect(()=>{
    if(daily||once&&minutes===initial)return;
    const timer=window.setTimeout(()=>setTime(Date.now()),60000-now%60000);
    return ()=>window.clearTimeout(timer);
  },[daily,once,minutes,initial,now]);

  function select(repeating:boolean) {
    if(repeating===daily)return;
    setDaily(repeating);
    setMinutes(repeating?(repeat<0?23*60:repeat):Number(power.sleepMinutes));
    setShutdown((repeating?power.dailyShutdown:power.onceShutdown)===true);
    setTime(Date.now());
  }
  const changed=initial!==minutes||action!==shutdown;
  const done=enabled&&!changed;
  const connected=power.timerAvailable===true;
  const supported=power.shutdownAvailable===true;
  const at=once&&minutes===initial?once:now+minutes*60000;
  const when=daily?'每天 '+clock(minutes):projectedTime(at,now,client.metadata?.timeZone||'UTC');
  const hint=!connected?'请先在电视的「ADB 管理」连接本机':power.checkingShutdown?'正在检查关机支持情况':
    !supported?'无法确认支持彻底关机，仅可设置待机':shutdown?'彻底关机后，下次使用需重新开机':'按遥控器电源键可唤醒电视';
  async function save(cancel=false) {
    if(!cancel&&done){close();return;}
    const plan={daily,minutes:cancel?(daily?-1:0):minutes,shutdown:!cancel&&shutdown,revision:power.timerRevision};
    if(await run('power','timer',plan))close();
  }
  return <div className="power-timer">
    <div className="timer-tabs" role="group" aria-label="定时类型">
      <button type="button" aria-pressed={!daily} disabled={busy} onClick={()=>select(false)}>单次定时</button>
      <button type="button" aria-pressed={daily} disabled={busy} onClick={()=>select(true)}>每日定时</button>
      <span>{!enabled?'未开启':changed?'修改中':'已开启'}</span>
    </div>
    <Group>
      {daily?<Row title="执行时间" hint="电视当地时间">
        <input aria-label="执行时间" type="time" disabled={busy} value={clock(minutes)}
          onChange={e=>{if(e.target.value){const [h,m]=e.target.value.split(':').map(Number);setMinutes(h*60+m);}}}/>
      </Row>:<ChoiceField title="倒计时" options={[15,30,60].map(value=>({value,title:value+' 分钟'}))}
        disabled={busy} value={minutes} onChange={n=>{setMinutes(Number(n));setTime(Date.now());}}/>}
      <ChoiceField title="到时执行" options={[{value:0,title:'待机'},{value:1,title:'关机',disabled:!supported}]}
        disabled={busy} value={Number(shutdown)} onChange={v=>setShutdown(v===1)} hint={hint}/>
    </Group>
    {connected&&power.exactTimer===false&&<p className="section-note">未开启精确定时，后台执行可能延迟</p>}
    {!!power.lastSleepResult&&<p className="section-note">{String(power.lastSleepResult)}</p>}
    <p className="timer-preview" aria-live="polite">{done?'':'预计'}{when}  {shutdown?'关机':'待机'}</p>
    <button type="button" className="primary-button" disabled={busy||!done&&(!connected||shutdown&&!supported)}
      onClick={()=>void save()}>{!enabled?'开启定时':changed?'保存修改':'完成'}</button>
    {enabled&&<button type="button" className="secondary-button" disabled={busy}
      onClick={()=>void save(true)}>{daily?'关闭每日定时':'取消本次定时'}</button>}
  </div>;
}
