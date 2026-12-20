import { useState } from 'react';
import { AppImage, ChoiceField, Icon, Row, SwitchRow } from './widgets';
import type { App, PhoneClient, Value } from './api';

const modes = ['不限制', '单次限时', '循环限时'].map((title, value) => ({title, value}));
const weekdays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'].map((title, index) => ({title, value: 1 << index}));
const schedules = [{title: '每天', value: 127}, {title: '工作日', value: 31}, {title: '周末', value: 96}];

export function childTimeRule(rule?: Record<string, Value>) {
  return {
    mode: Number(rule?.mode ?? 0), minutes: Number(rule?.minutes ?? 60), repeatDays: Number(rule?.repeatDays ?? 127),
    roundMinutes: Number(rule?.roundMinutes ?? 0), restMinutes: Number(rule?.restMinutes ?? 5),
    startMinute: Number(rule?.startMinute ?? 0), endMinute: Number(rule?.endMinute ?? 0), allowExtra: rule?.allowExtra !== false,
  };
}

type Rule = ReturnType<typeof childTimeRule>;
export type ChildTimeDraft = Rule & {base: Rule; allDay: boolean};
type Usage = {remaining:number; singleUsed:number; dailyUsed:number; scheduled:boolean; dailyRemaining?:number;
  roundRemaining?:number; restRemaining?:number; inWindow?:boolean};

export function childUsage(client: PhoneClient, pkg: string) {
  return (client.frame?.domains.childUsage?.usage as Record<string, Usage> | undefined)?.[pkg];
}

export function childTimeDraft(rule: Rule): ChildTimeDraft {
  const allDay = rule.endMinute === 0;
  return {...rule, base:rule, allDay, startMinute:allDay ? 480 : rule.startMinute, endMinute:allDay ? 1260 : rule.endMinute,
    roundMinutes:rule.mode === 2 ? rule.roundMinutes : rule.roundMinutes || 10};
}

function clock(minutes: number) {
  return minutes < 0 ? '' : [Math.floor(minutes / 60), minutes % 60].map(n => String(n).padStart(2, '0')).join(':');
}

export function ChildBalance({usage,mode,summary=false}: {usage?:Usage; mode:number; summary?:boolean}) {
  if (!usage || !mode || usage.remaining < 0) return null;
  const single = mode === 1, daily = usage.dailyRemaining ?? usage.remaining;
  const status = single ? '' : !usage.scheduled && !daily ? '今天未安排观看' : !daily ? '今日时间已用完'
    : usage.inWindow === false ? '当前不在允许观看时段' : usage.restRemaining ? '还需休息 ' + Math.ceil(usage.restRemaining / 60000) + ' 分钟' : '';
  return <div className={summary ? 'section-note child-time-summary' : 'child-time-balance'}>
    {summary && <span>{single ? '本次已用' : '今日已用'} {Math.floor((single ? usage.singleUsed : usage.dailyUsed) / 60000)} 分钟</span>}
    {!single && usage.roundRemaining !== undefined && <span>本轮剩余 <b>{Math.ceil(usage.roundRemaining / 60000)}</b> 分钟</span>}
    <span>{single ? '本次剩余' : '今日剩余'} <b>{Math.ceil((single ? usage.remaining : daily) / 60000)}</b> 分钟</span>
    {status && <span className="child-time-status">{status}</span>}
  </div>;
}

function Counter({title,icon,value,presets,disabled,change}: {
  title:string; icon:string; value:number; presets:number[]; disabled:boolean; change:(value:number)=>void;
}) {
  const unlimited = presets[0] === 0 && value === 0;
  const lower = [...presets].reverse().find(n => n < value);
  const higher = presets.find(n => n > value);
  return <Row title={title} icon={icon}>
    <div className="child-counter">
      <button type="button" aria-label={'减少'+title} disabled={disabled || lower === undefined} onClick={() => change(lower!)}><Icon name="MinusIcon"/></button>
      <label><input type="text" inputMode="numeric" aria-label={title+'分钟'} disabled={disabled}
        className={unlimited || value > 99 ? 'wide' : undefined} value={unlimited ? '不限' : value < 0 ? '' : value} onFocus={e => e.currentTarget.select()}
        onChange={e => {const text = e.target.value; if (/^\d{0,4}$/.test(text)) change(text === '' ? -1 : Number(text));}}/>
        {!unlimited && '分钟'}</label>
      <button type="button" aria-label={'增加'+title} disabled={disabled || higher === undefined} onClick={() => change(higher!)}><Icon name="PlusIcon"/></button>
    </div>
  </Row>;
}

export function ChildTime({client,pkg,draft,change,current,blocked,save,cancel}: {
  client:PhoneClient; pkg:string; draft:ChildTimeDraft; change:(draft:ChildTimeDraft)=>void; current:Rule; blocked:boolean;
  save:(rule:Rule)=>void; cancel:()=>void;
}) {
  const [expanded,setExpanded] = useState('');
  const {base,mode,minutes,roundMinutes,restMinutes,startMinute,endMinute,allDay,repeatDays,allowExtra} = draft;
  const app = (client.metadata?.childApps as App[] | undefined)?.find(item => item.id === pkg);
  const authorized = client.childManaging, readOnly = blocked || !authorized;
  const conflict = (Object.keys(base) as (keyof Rule)[]).some(key => base[key] !== current[key]);
  const daily = mode === 2, cycling = daily && roundMinutes > 0;
  const invalidTime = mode > 0 && (minutes < 1 || minutes > 1440) ||
    daily && (roundMinutes < 0 || roundMinutes > 1440) || cycling && (restMinutes < 1 || restMinutes > 1440);
  const invalidWindow = daily && !allDay && (startMinute < 0 || endMinute <= startMinute);
  const days = schedules.find(item => item.value === repeatDays)?.title ?? weekdays.filter(item => repeatDays & item.value).map(item => item.title).join('、');
  function update(fields: Partial<ChildTimeDraft>) { change({...draft,...fields}); }
  function toggle(key:string) { setExpanded(expanded === key ? '' : key); }
  function submit() {
    const rule = {...base,mode};
    if (mode > 0) rule.minutes = minutes;
    if (daily) Object.assign(rule,{roundMinutes,restMinutes:cycling ? restMinutes : base.restMinutes,repeatDays,allowExtra,
      startMinute:allDay ? 0 : startMinute,endMinute:allDay ? 0 : endMinute});
    save(rule);
  }
  return <div className="child-time">
    {app && <div className="child-time-app"><AppImage app={app} client={client}/>{app.name}</div>}
    <ChoiceField title="使用方式" options={modes} value={mode} disabled={readOnly}
      onChange={value => {setExpanded('');update({mode:Number(value)});}}/>
    {mode === 1 && <Counter title="单次观看" icon="EyeOpenIcon" value={minutes} presets={[5,10,15,20,25,30,45,60]}
      disabled={readOnly} change={minutes => update({minutes})}/>}
    {daily && <>
      <Counter title="每次观看" icon="EyeOpenIcon" value={roundMinutes} presets={[0,5,10,15,20,25,30,45,60]}
        disabled={readOnly} change={roundMinutes => update({roundMinutes})}/>
      {cycling && <Counter title="每次休息" icon="CoffeeIcon" value={restMinutes} presets={[1,3,5,10,15,20,30]}
        disabled={readOnly} change={restMinutes => update({restMinutes})}/>}
      <Counter title="每日上限" icon="PieChartIcon" value={minutes} presets={[15,30,45,60,90,120,180]}
        disabled={readOnly} change={minutes => update({minutes})}/>
    </>}
    {invalidTime ? <p className="form-error" role="alert">时长需在 1 至 1440 分钟之间。</p> :
      <p className="child-time-hint">{!mode ? '不限使用时长' : mode === 1 ? '退出或重启后保留已用时长。用完后可由家长重新开始。'
        : cycling ? '退出应用、待机或关机都算休息。连续满 '+restMinutes+' 分钟，开始新一轮，今日已用时间保留。'
        : '只限制每日总时长。设置每次观看时长后，可安排休息。'}</p>}
    {daily && <>
      <Row title="重复日期" icon="CalendarCheckIcon" value={days} navigate onClick={() => toggle('days')}/>
      {expanded === 'days' && <div className="child-time-options">
        <ChoiceField title="常用重复日期" options={schedules} value={repeatDays} disabled={readOnly}
          onChange={value => update({repeatDays:Number(value)})}/>
        <ChoiceField title="重复日期" options={weekdays} value={weekdays.filter(day => repeatDays & day.value).map(day => day.value)}
          multiple disabled={readOnly} hint="至少选择一天" onChange={value => {
            const days = repeatDays ^ Number(value);
            if (days) update({repeatDays:days});
          }}/>
      </div>}
      <Row title="允许观看时段" icon="ClockIcon" value={allDay ? '全天' : clock(startMinute)+' – '+clock(endMinute)}
        navigate onClick={() => toggle('window')}/>
      {expanded === 'window' && <div className="child-time-options">
        <ChoiceField title="时段" options={[{title:'全天',value:0},{title:'自定义',value:1}]} value={allDay?0:1}
          disabled={readOnly} onChange={value => update({allDay:value===0})}/>
        {!allDay && <div className="child-time-window">
          {(['startMinute','endMinute'] as const).map(key => <label key={key}>{key==='startMinute'?'开始时间':'结束时间'}
            <input type="time" disabled={readOnly} value={clock(draft[key])} onChange={e => {
              const time = e.target.value, [hour,minute] = time.split(':').map(Number);
              update({[key]:time ? hour*60+minute : -1});
            }}/></label>)}
        </div>}
      </div>}
      {invalidWindow && <p className="form-error" role="alert">请填写同一天的时段，结束时间需晚于开始时间。</p>}
      <SwitchRow title="允许家长追加时间" icon="PersonPlusIcon" checked={allowExtra} disabled={readOnly}
        onChange={() => update({allowExtra:!allowExtra})}/>
    </>}
    {mode === current.mode && <ChildBalance mode={mode} usage={childUsage(client,pkg)}/>}
    {conflict && <p className="form-error" role="alert">电视上的规则已变化。请取消后重新打开，读取当前规则。</p>}
    <div className="confirmation-dialog-actions">
      <button type="button" disabled={blocked && authorized} onClick={cancel}>{authorized?'取消':'关闭'}</button>
      {authorized && <button type="button" className="confirm-button" onClick={submit} disabled={readOnly || conflict || invalidTime || invalidWindow}>保存</button>}
    </div>
  </div>;
}
