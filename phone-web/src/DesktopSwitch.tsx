import { useState } from 'react';
import { type PhoneClient, type Value } from './api';
import { ConfirmDialog, Group, Row, SettingStatus, type StatusTone } from './widgets';
import { guardSummary } from './presentation';

type Action={revision?:string;id:string;title:string;enabled:boolean;reason:string;explanation:string};
type DesktopRow={id:string;title:string;value:string;name?:string;status?:string;summary?:string;hint?:string;action?:Action;options?:Action[];recovery?:string;note?:string};
type GuardCandidate={component:string;label:string;recommended?:boolean};
type GuardSetup={original?:string;label:string;replacesRecorded?:boolean;recordedLabel?:string;candidates?:GuardCandidate[];canAutoAuthorize?:boolean;startupHint?:string;usageRequired?:boolean;usageAllowed?:boolean;accessibilityPrompt?:string;accessibilityAllowed:boolean;accessibilityBound:boolean;accessibilitySettings:boolean;notificationSupported:boolean;notificationAllowed:boolean;notificationSettings:boolean};
type GuardRepair={canRetry:boolean;accessibilitySettings:boolean;accessibilityBound:boolean};
type Settings={menu:DesktopRow[];rows:DesktopRow[];overview?:DesktopRow[];reason:string;firstSetup?:{revision:string;actions:Action[]};guardSetup?:GuardSetup;guardRepair?:GuardRepair};
type GuardState={state?:string;label?:string};
const guardTones: Readonly<Partial<Record<string,StatusTone>>> = {
  direct:'success',running:'success',connected:'success',paused:'warning',authorization:'warning',review:'warning',
  disconnected:'error',working:'progress',
  verified:'success',incomplete:'warning',pending:'warning',failed:'error',repair:'warning',limited:'warning',needs_repair:'warning',
};
type Open=(view:{kind:string;id:string;title:string;keys?:string[];message?:string},nested?:boolean)=>void;

function GuardStatus({state,label}:{state?:string;label:string}){
  return <SettingStatus label={label} tone={guardTones[state||'']||'neutral'} icon={state==='paused'?'PauseCircledIcon':undefined}/>;
}
function StatusRow({row}:{row:DesktopRow}){
  return <Row title={row.title} value={guardTones[row.status||'']?<GuardStatus state={row.status} label={row.value}/>:row.value}/>;
}
export function DesktopManagementStatus({state,legacyCode}:{state?:Record<string,Value>;legacyCode?:Value}){
  const current=state?.systemDefault as DesktopRow|undefined;
  const guard=state?.guard as GuardState|undefined;
  if(current?.status==='direct'&&guard?.state==='unconfigured')
    return <GuardStatus state="pending" label="Quiet TV  待开启守护"/>;
  if(current?.summary)return guardTones[current.status||'']
    ?<GuardStatus state={current.status} label={current.summary}/> : <>{current.summary}</>;
  const summary=typeof state?.summary==='string'?state.summary:'';
  const code=guard?.state||String(legacyCode||'review');
  const label=code==='direct'?'Quiet TV 已设为默认':guard?.label||summary||guardSummary(legacyCode);
  return <GuardStatus state={code} label={label}/>;
}

export function DesktopSwitch({client,open,run,busy,section}:{section?:string;client:PhoneClient;open:Open;run:(domain:string,field:string,value?:Value,announce?:boolean)=>Promise<boolean>;busy:boolean}){
  const [confirmation,setConfirmation]=useState<{action:Action;revision:string}|null>(null);
  const [confirmationError,setConfirmationError]=useState('');
  const [systemUnavailable,setSystemUnavailable]=useState(false);
  const [repairAttempted,setRepairAttempted]=useState(false);
  const [checkingDefault,setCheckingDefault]=useState(false);
  const [checkedSelection,setCheckedSelection]=useState('');
  const [choosingOriginal,setChoosingOriginal]=useState(false);
  const state=client.frame?.domains.desktopSwitch;
  const settings=state?.settings as unknown as Settings|undefined;
  const current=state?.systemDefault as DesktopRow|undefined,defaultConfirmed=current?.status==='direct';
  const detail=settings?.menu?.find(row=>row.id===section);
  const setup=section==='guard'?settings?.guardSetup:undefined,repair=section==='guard'?settings?.guardRepair:undefined;
  const localSetupBlocked=setup&&!setup.canAutoAuthorize&&(setup.accessibilityAllowed?!setup.accessibilityBound:!setup.accessibilitySettings);
  const tasks=client.tasks().filter(task=>task.domain==='desktopSwitch');
  const latest=tasks.at(-1);
  const selection=section==='quiet'&&latest?.kind==='default-selection'?latest:undefined;
  const selectionPending=selection?.state==='completed'&&selection.result?.waitingTelevision===true&&!defaultConfirmed;
  const selectionUnconfirmed=selectionPending&&checkedSelection===selection?.id;
  const working=busy||!!state?.busy||tasks.some(task=>['queued','running'].includes(task.state));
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
  const openSection=(row:DesktopRow)=>open({kind:'tool',id:'desktop-switch',title:row.title,keys:[row.id]},true);
  const guardEntry=settings?.menu?.find(row=>row.id==='guard');
  const lockEntry=settings?.menu?.find(row=>row.id==='lock');
  const recheckDefault=async()=>{
    if(!selection)return;
    setCheckingDefault(true);
    await client.refresh(false);
    if(client.status==='connected')setCheckedSelection(selection.id);
    setCheckingDefault(false);
  };
  return <div className="desktop-management">
    {offline&&<p className="section-note" role="status">电视连接不可用，重新连接后可继续操作。</p>}
    {!state?<p className="section-note" role="status">正在读取电视桌面状态</p>:
      settings?.menu&&!section?<>{settings.overview&&<Group>
        {settings.overview.map(row=><StatusRow key={row.id} row={row}/>)}
      </Group>}{settings.menu.length>0&&<Group>
        {settings.menu.map(row=><Row key={row.id} title={row.title} hint={row.hint} value={row.value||undefined}
          navigate disabled={disabled} onClick={row.action?()=>confirm(row.action!):row.options?()=>openSection(row):undefined}/>)}
      </Group>}</>:settings&&(detail?.options||section==='quiet'||section==='guard')?<>{!setup&&<>
        {['quiet','guard','lock'].includes(section||'')&&<Group>
          {current?<StatusRow row={current}/>:<Row title="系统默认桌面" value={settings.rows[0]?.name||settings.rows[0]?.value}/>}
          {settings.overview?.filter(row=>row.id===section||section==='guard'&&['route','tcl-startup'].includes(row.id)
            ||section==='quiet'&&['common-home','home-warning','tcl-boot'].includes(row.id)).map(row=><StatusRow key={row.id} row={row}/>)}
        </Group>}
        {section==='quiet'&&defaultConfirmed&&<p className="section-note" role="status">Quiet TV 已设为默认桌面。可以从其他应用按 HOME 键试一下。</p>}
        {selection&&!defaultConfirmed&&<p role="status" className={['failed','unknown'].includes(selection.state)||selectionUnconfirmed?'form-error':'section-note'}>
          {checkingDefault?'正在核对默认桌面…':selectionUnconfirmed?'尚未核对到 Quiet TV 为默认桌面。请确认电视上的选择后再试。':selection.message}
        </p>}
        <Group>
        {selectionPending&&<Row title="重新核对默认桌面" navigate disabled={disabled||checkingDefault} onClick={()=>void recheckDefault()}/>}
        {selectionUnconfirmed&&guardEntry&&<Row title="改用桌面守护" navigate disabled={disabled} onClick={()=>openSection(guardEntry)}/>}
        {section==='quiet'&&defaultConfirmed&&lockEntry&&<Row title={lockEntry.title} hint={lockEntry.hint} navigate disabled={disabled}
          onClick={()=>lockEntry.action?confirm(lockEntry.action):openSection(lockEntry)}/>}
        {detail?.options?.map(action=><Row key={action.id} title={action.title} navigate disabled={disabled} onClick={()=>confirm(action)}/>)}
        {repair&&<Row title="修复守护" navigate disabled={disabled} onClick={()=>{
          setRepairAttempted(true);
          void run('guard','repair',true);
        }}/>}
        {repairAttempted&&repair?.canRetry&&repair.accessibilitySettings&&!repair.accessibilityBound&&<Row title="打开无障碍设置" navigate disabled={disabled} onClick={()=>void run('guard','repairAccessibility',true)}/>}
        {recovery==='system'&&<Row title="打开系统设置" navigate disabled={disabled} onClick={()=>void openSystem()}/>}
        {recovery==='authorize'&&<Row title="去授权" value="在电视上确认" navigate disabled={disabled} onClick={()=>void run('management','connect')}/>}
      </Group></>}
        {setup&&<><Group>
          <Row title="电视原桌面" value={setup.label}
            hint={setup.replacesRecorded?`将替换旧记录  ${setup.recordedLabel||''}`:undefined}
            navigate={(setup.candidates?.length||0)>1}
            disabled={(setup.candidates?.length||0)>1?disabled:false}
            onClick={(setup.candidates?.length||0)>1?()=>setChoosingOriginal(open=>!open):undefined}/>
          {choosingOriginal&&setup.candidates?.map((candidate,index)=>{
            const selected=candidate.component===setup.original;
            const value=selected?'当前目标':candidate.recommended?'推荐':undefined;
            return <Row key={candidate.component} title={candidate.label} hint={candidate.component} value={value}
              navigate={!selected} disabled={disabled||selected}
              onClick={selected?undefined:async()=>{
                if(await run('desktopSwitch','manage',{action:`setup-guard-select-${index}`,revision:settings.firstSetup?.revision||''},true))
                  setChoosingOriginal(false);
              }}/>;
          })}
          {setup.canAutoAuthorize&&(!setup.accessibilityAllowed||!setup.accessibilityBound||(setup.usageRequired&&!setup.usageAllowed))&&
            <Row title="自动开启守护权限" value="使用已授权权限" navigate disabled={disabled}
              onClick={()=>confirm({id:'setup-guard-authorize',title:'自动开启守护权限',enabled:true,reason:'',explanation:'将使用电视已授予的写安全设置或本机 ADB 权限，自动配置无障碍与前台检测权限。'+(setup.startupHint||'')})}/>}
          <Row title={setup.accessibilityAllowed?'无障碍':'在电视开启无障碍'} value={<GuardStatus state={setup.accessibilityBound&&setup.accessibilityAllowed?'direct':'pending'}
            label={setup.accessibilityBound&&setup.accessibilityAllowed?'已连接':setup.accessibilityAllowed?'等待系统连接':setup.accessibilitySettings?'待授权':'入口不可用'}/>}
            navigate={setup.accessibilitySettings} disabled={disabled} onClick={setup.accessibilitySettings?()=>void run('guard','accessibility',true):undefined}/>
          {setup.notificationSupported&&<Row title="通知使用权" hint="用于后台恢复" value={setup.notificationAllowed?'已授权':setup.notificationSettings?'可稍后设置':'入口不可用'}
            navigate={setup.notificationSettings} disabled={disabled} onClick={setup.notificationSettings?()=>void run('guard','notification',true):undefined}/>}
          {settings.firstSetup?<Row title="启用桌面守护" navigate disabled={disabled||!setup.accessibilityAllowed||!setup.accessibilityBound}
            onClick={()=>confirm({id:'setup-guard',title:'启用桌面守护',enabled:true,reason:'',explanation:'检测到 '+setup.label+' 时，守护会尝试返回 Quiet TV。'})}/>:
            <Row title="启用桌面守护" value="在电视上确认"/>}
        </Group>{!setup.accessibilityAllowed&&!setup.canAutoAuthorize&&setup.accessibilityPrompt&&<p className="section-note" role="status">{setup.accessibilityPrompt}完成后回到这里。</p>}</>}
      {detail?.note&&!selection&&<p className="section-note" role="status">{detail.note}</p>}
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
        const {action,revision}=confirmation;
        const system=action.id==='setup-system'||action.id==='setup-system-settings';
        if(await run('desktopSwitch','manage',{action:action.id,revision},!system))setConfirmation(null);
        else setConfirmationError(client.problem||'操作未完成，请返回查看当前桌面。');
      }}>
      <p>{confirmation.action.explanation}</p>
      <p className="section-note">操作将在当前连接的电视上生效。</p>
      {confirmationError&&<p className="form-error" role="alert">{confirmationError}</p>}
    </ConfirmDialog>}
  </div>;
}
