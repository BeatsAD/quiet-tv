import { Icon } from './widgets';
import type { Value } from './api';
export type QuickItem={id:string;title:string;shortTitle?:string;glyph?:string};
type QuickIconSpec={path:string;size:number;outline:boolean;strokeWidth?:number;solidSun?:boolean;offPath?:string};
export type QuickIcons=Record<string,QuickIconSpec>;
export function quickSoundOn(id:string,values:Record<string,Value>):boolean|undefined {
  if(id==='mute'&&values.wallMode==='weather')return values.weatherComponent==='weather'&&!!values.weatherSound;
  const field=id==='keySounds'?'keySounds':id==='mute'?'wallSound':id==='saverSound'?'saverSoundActive':undefined;
  const value=field===undefined?undefined:values[field];
  return typeof value==='boolean'?value:undefined;
}
export function QuickIcon({glyph,icons,fallback,className='',off=false}:{glyph:string;icons?:QuickIcons;fallback?:string;className?:string;off?:boolean}){
  const spec=icons?.[glyph];
  if(!spec)return <Icon name={fallback||'DashboardIcon'} className={className}/>;
  return <svg className={`glyph ${className}`} data-quick-glyph={glyph} viewBox={`0 0 ${spec.size} ${spec.size}`} aria-hidden="true" fill={spec.outline?'none':'currentColor'} stroke={spec.outline?'currentColor':'none'} strokeWidth={spec.outline?(spec.strokeWidth??1.5):undefined} strokeLinecap="round" strokeLinejoin="round"><path d={off&&spec.offPath?spec.offPath:spec.path}/>{spec.solidSun&&<circle cx="12" cy="12" r="4.4" fill="currentColor" stroke="none"/>}</svg>;
}
