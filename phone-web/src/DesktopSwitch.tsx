import { useState } from 'react';
import { type PhoneClient, type Value } from './api';
import { ConfirmDialog, Group, Row, SettingStatus, type StatusTone } from './widgets';
import { guardSummary } from './presentation';

type Action={revision?:string;id:string;title:string;enabled:boolean;reason:string;explanation:string};
type DesktopRow={id:string;title:string;value:string;name?:string;action?:Action;options?:Action[];recovery?:string;note?:string};
type GuardSetup={label:string;accessibilityAllowed:boolean;accessibilityBound:boolean;accessibilitySettings:boolean;notificationSupported:boolean;notificationAllowed:boolean;notificationSettings:boolean};
type GuardRepair={canRetry:boolean;accessibilitySettings:boolean;accessibilityBound:boolean};
type Settings={menu:DesktopRow[];rows:DesktopRow[];reason:string;firstSetup?:{revision:string;actions:Action[]};guardSetup?:GuardSetup;guardRepair?:GuardRepair};
type GuardState={state?:string;label?:string};
const guardTones: Readonly<Partial<Record<string,StatusTone>>> = {
  direct:'success',running:'success',paused:'warning',authorization:'warning',review:'warning',
  disconnected:'error',working:'progress',
  verified:'success',incomplete:'warning',pending:'warning',repair:'warning',limited:'warning',needs_repair:'warning',
};
const desktopStatuses: Readonly<Partial<Record<string,{tone:StatusTone;icon?:string}>>> = {
  '已手动验证':{tone:'success'},
  '已锁定':{tone:'success'},
  '等待验证':{tone:'warning'},
  '锁定失效':{tone:'error'},
  '已设为默认':{tone:'success'},
};
type Open=(view:{kind:string;id:string;title:string;keys?:string[];message?:string},nested?:boolean)=>void;

function GuardStatus({state,label}:{state?:string;label:string}){
  return <SettingStatus label={label} tone={guardTones[state||'']||'neutral'} icon={state==='paused'?'PauseCircledIcon':undefined}/>;
}
export function DesktopManagementStatus({state,legacyCode}:{state?:Record<string,Value>;legacyCode?:Value}){
  const guard=state?.guard as GuardState|undefined;
  const summary=typeof state?.summary==='string'?state.summary:'';
  const code=guard?.state||String(legacyCode||'review');
  const label=code==='direct'?'Quiet TV 已设为默认':guard?.label||summary||guardSummary(legacyCode);
  return <GuardStatus state={code} label={label}/>;
}

export function DesktopSwitch({client,open,run,busy,section,back}:{section?:string;back:()=>void;client:PhoneClient;open:Open;run:(domain:string,field:string,value?:Value)=>Promise<boolean>;busy:boolean}){
  const [confirmation,setConfirmation]=useState<{action:Action;revision:string}|null>(null);
  const [confirmationError,setConfirmationError]=useState('');
  const [systemUnavailable,setSystemUnavailable]=useState(false);
  const [repairAttempted,setRepairAttempted]=useState(false);
  const state=client.frame?.domains.desktopSwitch;
  const settings=state?.settings as unknown as Settings|undefined;
  const detail=settings?.menu?.find(row=>row.id===section);
  const setup=section==='guard'?settings?.guardSetup:undefined,repair=section==='guard'?settings?.guardRepair:undefined;
  const guard=state?.guard as GuardState|undefined;
  const localSetupBlocked=setup&&(setup.accessibilityAllowed?!setup.accessibilityBound:!setup.accessibilitySettings);
  const working=busy||!!state?.busy||client.tasks().some(task=>task.domain==='desktopSwitch'&&['queued','running'].includes(task.state));
  const offline=client.status!=='connected',disabled=working||offline;
  const revision=String(state?.revision||'');
  const recovery=detail?.recovery==='system'&&systemUnavailable?'computer':detail?.recovery;
  const setupGuide=client.metadata?.setupGuide;
  const confirm=(action:Action)=>{
    setConfirmationError('');
    setConfirmation({action,revision:action.id.startsWith('setup-')?settings?.firstSetup?.revision||'':action.revision||revision});
  };
  const openSystem=async()=>{
    if(!await run('guard','system'))setSystemUnavailable(true);
  };
  return <div className="desktop-management">
    {offline&&<p className="section-note" role="status">电视连接不可用，重新连接后可继续操作。</p>}
    {!state?<p className="section-note" role="status">正在读取电视桌面状态</p>:
      settings?.menu&&!section?<><Group>
        {settings.menu.map(row=>{
          const status=row.id==='quiet'?desktopStatuses[row.value]:undefined;
          const value=row.id==='guard'&&guard?.state!=='direct'&&guard?.state!=='unconfigured'
            ?<GuardStatus state={guard?.state} label={guard?.label||row.value}/>
            :status?<SettingStatus label={row.value} {...status}/>:row.value;
          return <Row key={row.id} title={row.title} value={value||undefined} navigate disabled={disabled}
            onClick={row.action?()=>confirm(row.action!):row.options?()=>open({kind:'tool',id:'desktop-switch',title:row.title,keys:[row.id]},true):undefined}/>;
        })}
      </Group>
      {settings.menu[0]?.note&&<p className="section-note" role="status">{settings.menu[0].note}</p>}
      {!settings.guardRepair&&settings.reason&&<p className="section-note" role="status">{settings.reason}</p>}
      </>:settings&&detail?.options?<>{!setup&&<Group>
        {section==='quiet'&&<Row title="系统默认桌面" value={settings.rows[0].name||settings.rows[0].value}/>}
        {detail.options.map(action=><Row key={action.id} title={action.title} navigate disabled={disabled} onClick={()=>confirm(action)}/>)}
        {repair&&<Row title="修复守护" navigate disabled={disabled} onClick={()=>{
          setRepairAttempted(true);
          void run('guard','repair',true);
        }}/>}
        {repairAttempted&&repair?.canRetry&&repair.accessibilitySettings&&!repair.accessibilityBound&&<Row title="打开无障碍设置" navigate disabled={disabled} onClick={()=>void run('guard','repairAccessibility',true)}/>}
        {recovery==='system'&&<Row title="设置 Quiet TV 桌面" navigate disabled={disabled} onClick={()=>void openSystem()}/>}
        {recovery==='authorize'&&<Row title="去授权" value="在电视上确认" navigate disabled={disabled} onClick={()=>void run('management','connect')}/>}
      </Group>}
        {setup&&<Group>
          <Row title="电视原桌面" value={setup.label}/>
          <Row title="无障碍" value={setup.accessibilityBound&&setup.accessibilityAllowed?'已连接':setup.accessibilityAllowed?'等待系统连接':setup.accessibilitySettings?'待授权':'入口不可用'}
            navigate={setup.accessibilitySettings} disabled={disabled} onClick={setup.accessibilitySettings?()=>void run('guard','accessibility',true):undefined}/>
          {setup.notificationSupported&&<Row title="通知使用权" value={setup.notificationAllowed?'已授权':setup.notificationSettings?'用于后台恢复':'入口不可用'}
            navigate={setup.notificationSettings} disabled={disabled} onClick={setup.notificationSettings?()=>void run('guard','notification',true):undefined}/>}
          {settings.firstSetup?<Row title="启用桌面守护" navigate disabled={disabled||!setup.accessibilityAllowed||!setup.accessibilityBound}
            onClick={()=>confirm({id:'setup-guard',title:'启用桌面守护',enabled:true,reason:'',explanation:'保留 '+setup.label+'，在检测到原桌面时返回 Quiet TV。请在电视上验证遥控器 HOME 和开机表现。'})}/>:
            <Row title="启用桌面守护" value="在电视上确认"/>}
        </Group>}
      {!repair&&settings.reason&&<p className="section-note" role="status">{settings.reason}</p>}
        {(recovery==='computer'||repair&&repairAttempted||localSetupBlocked)&&typeof setupGuide==='string'&&setupGuide&&<a className="text-action desktop-management-guide" href={setupGuide} target="_blank" rel="noreferrer">通过电脑设置与恢复</a>}
      </>:section?<p className="section-note">桌面状态已变化，请返回查看。</p>:
      <><p className="sheet-intro">{String(state.mode||'无法确认桌面状态')}</p>
        {((state.actions||[]) as unknown as Action[]).map(action=><Row key={action.id} title={action.title}
          hint={action.enabled?undefined:action.reason} navigate disabled={disabled||!action.enabled}
          onClick={()=>open({kind:'tool-confirm',id:'desktopSwitch',title:action.title+'？',keys:['switch'],
            message:JSON.stringify({value:{action:action.id,revision},message:action.explanation})},true)}/>)}
      </>}
    {confirmation&&<ConfirmDialog title={confirmation.action.title+'？'} busy={working} disabled={offline||!!confirmationError}
      destructive={confirmation.action.id.includes('disable')} confirmLabel="确认" busyLabel="正在处理…"
      onCancel={()=>setConfirmation(null)} onConfirm={async()=>{
        if(await run('desktopSwitch','manage',{action:confirmation.action.id,revision:confirmation.revision})){setConfirmation(null);if(section)back();}
        else setConfirmationError(client.problem||'操作未完成，请返回查看当前桌面。');
      }}>
      <p>{confirmation.action.explanation}</p>
      <p className="section-note">操作将在当前连接的电视上生效。</p>
      {confirmationError&&<p className="form-error" role="alert">{confirmationError}</p>}
    </ConfirmDialog>}
  </div>;
}
