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
  const [plan,setPlan]=useState(power.nextWake?'wake':power.nextDaily?'daily':'once');
  const wake=plan==='wake',daily=plan!=='once';
  const once=Number(power.sleepAt),repeat=Number(power.dailySleepMinute),rise=Number(power.dailyWakeMinute??-1);
  const enabled=wake?rise>=0:daily?repeat>=0:once>0;
  function savedMinutes(key:string){
    return key==='wake'?(rise<0?7*60:rise):key==='daily'?(repeat<0?23*60:repeat):Number(power.sleepMinutes);
  }
  const initial=savedMinutes(plan);
  const action=!wake&&(daily?power.dailyShutdown:power.onceShutdown)===true;
  const [parts,setParts]=useState(()=>clock(initial).split(':'));
  const [hours,mins]=parts.map(Number);
  const minutes=hours*60+mins;
  const problem=daily?'':!parts.every(part=>/^\d{1,2}$/.test(part))||hours>23||mins>59
    ?'小时可填 0 至 23，分钟可填 0 至 59':minutes===0?'倒计时至少为 1 分钟':'';
  const [shutdown,setShutdown]=useState(action);
  const [time,setTime]=useState(Date.now);
  const now=time+Number(client.metadata?.clockOffsetMs||0);
  useEffect(()=>{
    if(daily||once&&minutes===initial)return;
    const timer=window.setTimeout(()=>setTime(Date.now()),60000-now%60000);
    return ()=>window.clearTimeout(timer);
  },[daily,once,minutes,initial,now]);

  function select(key:string) {
    if(key===plan)return;
    setPlan(key);
    setParts(clock(savedMinutes(key)).split(':'));
    setShutdown(key!=='wake'&&(key==='daily'?power.dailyShutdown:power.onceShutdown)===true);
    setTime(Date.now());
  }
  const changed=initial!==minutes||action!==shutdown;
  const done=enabled&&!changed;
  const connected=wake?power.wakeProblem==='':power.timerAvailable===true;
  const supported=power.shutdownAvailable===true;
  const at=once&&minutes===initial?once:now+minutes*60000;
  const when=problem?'':daily?'每天 '+clock(minutes):projectedTime(at,now,client.metadata?.timeZone||'UTC');
  const hint=!connected?String(power.standbyRequirement):!power.adbAvailable?'待机可用，关机需连接本机 ADB':
    power.checkingShutdown?'正在检查关机支持情况':
    !supported?'无法确认支持彻底关机，仅可设置待机':shutdown?'彻底关机后，下次使用需重新开机':'按遥控器电源键可唤醒电视';
  async function save(cancel=false) {
    if(!cancel&&problem)return;
    if(!cancel&&done){close();return;}
    const request={minutes:cancel?(daily?-1:0):minutes,revision:power.timerRevision};
    if(await run('power',wake?'wakeTimer':'timer',wake?request:{...request,daily,shutdown:!cancel&&shutdown}))close();
  }
  return <div className="power-timer">
    <div className="timer-tabs" role="group" aria-label="定时类型">
      <button type="button" aria-pressed={!daily} disabled={busy} onClick={()=>select('once')}>单次定时</button>
      <button type="button" aria-pressed={daily&&!wake} disabled={busy} onClick={()=>select('daily')}>每日定时</button>
      {power.dailyWakeMinute!==undefined&&<button type="button" aria-pressed={wake} disabled={busy} onClick={()=>select('wake')}>每日唤醒</button>}
      <span>{!enabled?'未开启':changed?'修改中':'已开启'}</span>
    </div>
    <Group>
      {daily?<Row title="执行时间" hint="电视当地时间">
        <input aria-label="执行时间" type="time" disabled={busy} value={clock(minutes)}
          onChange={e=>{if(e.target.value)setParts(e.target.value.split(':'));}}/>
      </Row>:<Row title="倒计时">
        {['小时','分钟'].map((unit,i)=><label key={unit} className="timer-part">
          <input type="text" inputMode="numeric" aria-label={'倒计时'+unit} disabled={busy}
            value={parts[i]} onFocus={e=>e.currentTarget.select()} onChange={e=>{
              const value=e.target.value;
              if(/^\d{0,2}$/.test(value)){
                setParts(i===0?[value,parts[1]]:[parts[0],value]);
                setTime(Date.now());
              }
            }}/>{unit}
        </label>)}
      </Row>}
      {!wake&&<ChoiceField title="到时执行" options={[{value:0,title:'待机'},{value:1,title:'关机',disabled:!supported}]}
        disabled={busy} value={Number(shutdown)} onChange={v=>setShutdown(v===1)} hint={hint}/>}
    </Group>
    {wake&&<p className="section-note">{String(power.wakeProblem||'仅可从待机唤醒。彻底关机或断电后无法自动开机。')}</p>}
    {connected&&power.exactTimer===false&&<p className="section-note">未开启精确定时，后台执行可能延迟</p>}
    {!!power.lastSleepResult&&<p className="section-note">{String(power.lastSleepResult)}</p>}
    <p className="timer-preview" aria-live="polite">{problem||<>{done?'':'预计'}{when}  {wake?'唤醒':shutdown?'关机':'待机'}</>}</p>
    <button type="button" className="primary-button" disabled={busy||!!problem||!done&&(!connected||shutdown&&!supported)}
      onClick={()=>void save()}>{!enabled?'开启定时':changed?'保存修改':'完成'}</button>
    {enabled&&<button type="button" className="secondary-button" disabled={busy}
      onClick={()=>void save(true)}>{wake?'关闭每日唤醒':daily?'关闭每日定时':'取消本次定时'}</button>}
  </div>;
}
