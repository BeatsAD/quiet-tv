import { useEffect, useState } from 'react';
import type { PhoneClient, Value } from './api';
import type { ToolView } from './Tools';
import { ConfirmDialog, EmptyState, Group, Row, Switch } from './widgets';
import { hasSavedSourceMenu } from './presentation';

type Candidate={id:string;group:string;label:string;kind:string;connection:number;directHdmi:boolean;isDefault?:boolean;defaultEligible?:boolean;method?:string};
type DefaultSelection={label:string;state:string};
type Props={client:PhoneClient;view:ToolView;open:(view:ToolView,nested?:boolean)=>void;run:(domain:string,field:string,value?:Value)=>Promise<boolean>;busy:boolean;drafts:Record<string,string>;controls:(keys:string[])=>React.ReactNode};
const testLabels:Record<string,string>={PENDING:'等待电视打开',PREPARING:'正在准备',DISPATCHING:'正在试切',DISPATCHED_UNVERIFIED:'等待确认实际画面',CONFIRMED:'正在保存',SAVED:'已保存',CANCELLED:'已结束，未确认',CANCELLED_UNVERIFIED:'已结束，未确认',FAILED:'试切未完成',REJECTED:'已保留原配置',EXPIRED:'试切已过期'};
function emptySourceDescription(channels:Record<string,{state?:string}>){
  if(['standard','vendor','panels'].some(key=>channels[key]?.state==='RESTRICTED'))
    return '系统限制第三方访问信号源，可使用遥控器信号源键，或在诊断与反馈中辅助识别';
  return '当前固件未开放可用信号源接口，可使用遥控器信号源键，或在诊断与反馈中辅助识别';
}

export function SourceSettings({client,view,open,run,busy,drafts,controls}:Props){
  const state=client.frame?.domains.inputs||{},watch=(state.watch||{}) as Record<string,Value>;
  const candidates=(state.candidates||[]) as Candidate[],revision=String(state.revision||'');
  const bootVerification=view.id==='input-boot',saved=candidates.find(item=>item.isDefault);
  const latestTest=state.test as Record<string,string>|undefined;
  const test=bootVerification&&latestTest?.candidate!==saved?.id?undefined:latestTest;
  const channels=(state.channels||{}) as Record<string,{state?:string;count?:number}>;
  const inputs=new Map<string,Candidate>();
  for(const item of candidates){const key=item.group||item.id;if(!inputs.has(key)||item.isDefault)inputs.set(key,item);}
  const selection=state.owned?state.defaultSelection as DefaultSelection|undefined:undefined;
  const tested=candidates.find(item=>item.id===test?.candidate);
  const [name,setName]=useState(''),[bootRequest,setBootRequest]=useState<{revision:string;startup:string;label:string}|null>(null),[submitting,setSubmitting]=useState(false);
  const draftKey=`input-test/${view.keys?.[0]||''}`,calibrating=view.keys?.includes('calibrate')||false;
  useEffect(()=>{setName(drafts[draftKey]??view.message??'');},[draftKey,view.message]);
  const taskRunning=client.tasks().some(task=>task.domain==='inputs'&&['queued','running','ready'].includes(task.state));
  const locked=busy||submitting||taskRunning||!!state.saving||client.status!=='connected',searching=state.searchState==='SEARCHING',foreign=!!state.busy&&!state.owned;
  const present=!!watch.targetPresent,label=present?String(watch.label||'HDMI'):hasSavedSourceMenu(state.configuration)?'原厂信号源菜单':'请选择';
  const startup=String(state.startupTarget||'');
  function search(calibrate=false){open({kind:'tool',id:'input-search',title:calibrate?'校正端口名称':'选择默认信号源',keys:calibrate?['calibrate']:[]},true);void run('inputs','search');}
  const confirm=(title:string,field:string,value:Value,message:string)=>open({kind:'tool-confirm',title,id:'inputs',keys:[field],message:JSON.stringify({value,message})},true);
  const requestBoot=()=>setBootRequest({revision,startup,label});
  function toggleBoot(){
    if(watch.boot)void run('inputs','autoEnter',{enabled:false,revision,startup});
    else if(watch.confirmed)requestBoot();
    else {
      open({kind:'tool',id:'input-boot',title:'验证默认信号源'},true);
      void run('inputs','search');
    }
  }
  const bootChanged=bootRequest&&(bootRequest.revision!==revision||bootRequest.startup!==startup);
  const bootConfirmation=bootRequest&&<ConfirmDialog title="开启开机自动进入？" confirmLabel="开启" destructive={false}
    busy={submitting} disabled={locked||!!state.busy||!watch.confirmed||!!bootChanged} onCancel={()=>setBootRequest(null)} onConfirm={async()=>{
      setSubmitting(true);
      try{
        if(await run('inputs','autoEnter',{enabled:true,revision:bootRequest.revision,startup:bootRequest.startup}))setBootRequest(null);
      }finally{setSubmitting(false);}
    }}>
    <p>下次完整开机进入 Quiet TV 后自动打开 {bootRequest.label}。待机唤醒时沿用当前输入。开启后将替换当前应用自启。</p>
    {bootChanged&&<p className="form-error">信号源或开机设置已变化，请取消后重新核对。</p>}
  </ConfirmDialog>;
  const panelTest=tested?.kind==='panel';
  const resultTitle=bootVerification?'端口、画面和声音正常':panelTest?'原厂菜单已正常打开，保存入口'
    :tested?.directHdmi?'端口、画面和声音均正常，设为默认':'端口、画面和声音均正常，记录结果';
  const currentTest=test&&test.state!=='SAVED'&&<Group title="当前测试">
    <Row title="状态" value={testLabels[test.state]||'状态待核对'}/>
    <Row title="端口名称" value={test.label||tested?.label}/>
    {test.failure&&<p className="form-error">{test.failure}</p>}
    {test.state==='DISPATCHED_UNVERIFIED'&&<>
      <Row title={resultTitle} disabled={locked||!state.owned} onClick={()=>confirm(
        bootVerification?'确认试切结果？':'保存试切结果？','confirm',{request:test.request,worked:true,physical:true},
        panelTest?'请确认电视已打开原厂信号源菜单。':'请按电视实际端口、画面和声音确认。'
      )}/>
      <Row title="不正常，保留原配置" disabled={locked||!state.owned} onClick={()=>void run('inputs','confirm',{request:test.request,worked:false,physical:false})}/>
    </>}
    {state.owned&&['PENDING','PREPARING','DISPATCHING','DISPATCHED_UNVERIFIED','CONFIRMED'].includes(test.state)&&
      <Row title="结束当前测试" disabled={locked} onClick={()=>void run('inputs','cancel')}/>}
  </Group>;

  if(view.id==='inputs')return <>
    <Group>
      <Row title="切换信号源" navigate disabled={locked||foreign||searching} onClick={()=>{open({kind:'tool',id:'input-switch',title:'切换信号源'},true);void run('inputs','search');}}/>
      <Row title="默认信号源" value={label} navigate disabled={locked||foreign||searching} onClick={()=>search()}/>
      {controls(['showWatchTv'])}
      <Row title="开机自动进入" hint={present&&!watch.confirmed?'首次开启前需核对实际端口、画面和声音':undefined}>
        <Switch title="开机自动进入" checked={!!watch.boot} disabled={locked||!!state.busy||!watch.boot&&!present} onChange={toggleBoot}/>
      </Row>
    </Group>
    <Group><Row title="更多设置" navigate onClick={()=>open({kind:'tool',id:'input-more',title:'更多设置'},true)}/></Group>
    {currentTest}
    {foreign&&<p className="section-note">电视或其他手机正在配置信号源，请等待该任务结束。</p>}
    {bootConfirmation}
  </>;
  if(bootVerification&&watch.boot)return <p className="section-note" role="status">已开启开机自动进入</p>;
  if(bootVerification)return <>
    {watch.confirmed?
      <button className="primary-button" disabled={locked||!!state.busy} onClick={requestBoot}>开启开机自动进入</button>
      :searching?<p className="section-note" role="status">{String(state.stage||'正在核对默认信号源')}</p>
      :saved?<Group><Row title="在电视试切" value={label} disabled={locked||!!state.busy} onClick={()=>void run('inputs','test',{id:saved.id,revision,label:''})}/></Group>
      :<>
        <EmptyState icon="HdmiIcon" title="当前默认信号源不可用" description="请重新检测或选择可用的默认信号源。"/>
        <button className="primary-button" disabled={locked||!!state.busy} onClick={()=>void run('inputs','search')}>重新检测</button>
      </>}
    {currentTest}
    {bootConfirmation}
  </>;
  if(view.id==='input-switch')return <>{!!state.stage&&<p className="section-note">{String(state.stage)}</p>}<button className="primary-button" disabled={locked||foreign||searching} onClick={()=>void run('inputs','search')}>{searching?'正在搜索…':'重新检测信号源'}</button>{searching&&state.owned&&<button className="secondary-button" disabled={locked} onClick={()=>void run('inputs','cancel')}>停止搜索</button>}{inputs.size?<Group title="可用信号源">{[...inputs.values()].map(candidate=><Row key={candidate.id} title={candidate.label} hint={candidate.kind==='panel'?'原厂信号源菜单':candidate.isDefault?'当前默认':candidate.connection===0?'已连接':undefined} disabled={locked||foreign||searching} onClick={()=>void run('inputs','open',candidate.id)}/>)}</Group>:!searching&&<><EmptyState icon="HdmiIcon" title="暂未找到可切换的信号源" description={emptySourceDescription(channels)}/><button className="secondary-button" onClick={()=>open({kind:'tool',id:'input-diagnostics',title:'诊断与反馈'},true)}>诊断与反馈</button></>}</>;
  if(view.id==='input-more')return <Group><Row title="重新检测信号源" navigate disabled={locked||foreign||searching} onClick={()=>search()}/><Row title="校正端口名称" value={present?label:''} navigate disabled={locked||foreign||searching||!present} onClick={()=>search(true)}/><Row title="诊断与反馈" navigate onClick={()=>open({kind:'tool',id:'input-diagnostics',title:'诊断与反馈'},true)}/><Row title="恢复信号源配置" navigate disabled={locked||foreign} onClick={()=>open({kind:'tool',id:'input-restore',title:'恢复信号源配置'},true)}/></Group>;
  if(view.id==='input-restore')return <Group><Row title="恢复上次配对前配置" disabled={locked||foreign||!Object.keys((state.previousConfiguration||{}) as object).length} onClick={()=>confirm('恢复上次配对前配置？','restore',revision,'恢复本功能入口、端口与名称，关闭 HDMI 开机自动进入，保留其他桌面设置。')}/><Row title="恢复配对默认设置" disabled={locked||foreign} onClick={()=>confirm('恢复配对默认设置？','defaults',revision,'调整入口与配对名称，关闭 HDMI 开机自动进入，保留其他桌面设置。')}/></Group>;
  if(view.id==='input-diagnostics'){
    return <><Group>{[['standard','标准输入'],['vendor','厂商端口'],['panels','原厂菜单'],['adb','调试读取']].map(([id,title])=><Row key={id} title={title} value={channels[id]?`${({READ:'已读取',READY:'已读取',EMPTY:'没有返回输入',FILTERED:'输入已隐藏或合并',RESTRICTED:'系统限制访问',UNSUPPORTED:'系统未提供此接口',UNAVAILABLE:'系统未提供此接口',ADB_UNAVAILABLE:'本机调试连接不可用',TIMEOUT:'读取超时',DISABLED:'相关组件已停用'} as Record<string,string>)[channels[id].state||'']||'尚未完成'}${channels[id].count===undefined?'':`  ${channels[id].count} 项`}`:'尚未检测'}/>)}</Group><Group><Row title="测试方式" navigate disabled={locked||!!state.busy} onClick={()=>{open({kind:'tool',id:'input-methods',title:'测试方式'},true);void run('inputs','search');}}/><Row title="辅助识别信号源" navigate disabled={locked||foreign} onClick={()=>open({kind:'tool',id:'input-observe',title:'辅助识别'},true)}/><Row title="信号源诊断包" navigate onClick={()=>open({kind:'tool',id:'diagnostic-inputs',title:'信号源诊断包'},true)}/></Group></>;
  }
  if(view.id==='input-methods')return <>
    {searching&&<p className="section-note">{String(state.stage||'正在读取电视输入')}</p>}
    {!searching&&candidates.length>0&&<Group>{candidates.map(item=><Row key={item.id} title={item.label} hint={item.method} navigate disabled={locked||!!state.busy} onClick={()=>open({kind:'tool',id:'input-test',title:item.label,keys:[item.id,revision]},true)}/>)}</Group>}
    {!searching&&!candidates.length&&<button className="primary-button" disabled={locked||foreign} onClick={()=>void run('inputs','search')}>重新检测</button>}
    {currentTest}
  </>;
  if(view.id==='input-search'){
    const failed=state.searchState==='FAILED'||state.searchState==='TIMEOUT';
    const visible=calibrating?candidates.filter(item=>item.isDefault):[...inputs.values()].filter(item=>item.defaultEligible??(item.directHdmi||item.kind==='panel'&&!present));
    const noResults=!visible.length&&(failed||state.searchState==='COMPLETE'||state.searchState==='CANCELLED');
    const notice=String((failed&&state.error)||(state.searchState!=='COMPLETE'&&state.stage)||(calibrating?'选择当前保存的信号源，测试后校正名称。':''));
    return <>
      {notice&&<p className="section-note">{notice}</p>}
      {searching&&state.owned&&<button className="secondary-button" disabled={locked} onClick={()=>void run('inputs','cancel')}>停止搜索</button>}
      {visible.length?<Group title="可用入口">{visible.map(candidate=><Row key={candidate.id} title={candidate.label} hint={candidate.isDefault?'当前默认':candidate.connection===0?'已连接':candidate.connection===1?'待机':candidate.connection===2?'未连接':undefined} navigate={calibrating} disabled={locked||!!state.busy||searching} onClick={()=>{
        if(calibrating)open({kind:'tool',id:'input-test',title:candidate.label,keys:[candidate.id,revision,'calibrate'],message:String(watch.label||'')},true);
        else void run('inputs','setDefault',{id:candidate.id,revision});
      }}/>)}</Group>:noResults&&<EmptyState icon="HdmiIcon" title="暂未找到可配置的信号源" description={emptySourceDescription(channels)}/>}
      {!calibrating&&selection?.state==='CHECKING'&&<p className="section-note" role="status">正在核对 {selection.label}</p>}
      {!calibrating&&selection?.state==='SAVED'&&<p className="section-note" role="status">已设为默认  {String(watch.label||selection.label)}</p>}
      {(failed||noResults)&&<button className={visible.length?'secondary-button':'primary-button'} disabled={locked||foreign} onClick={()=>void run('inputs','search')}>重新检测</button>}
      {noResults&&<button className="secondary-button" onClick={()=>open({kind:'tool',id:'input-diagnostics',title:'诊断与反馈'},true)}>诊断与反馈</button>}
      {calibrating&&currentTest}
    </>;
  }
  if(view.id==='input-test')return <><form onSubmit={event=>{event.preventDefault();void run('inputs',calibrating?'calibrate':'test',{id:view.keys![0],revision:view.keys![1],label:name});}}><label>{calibrating?'端口名称':'配对名称（可留空）'}<input className="text-input" aria-label="配对名称" maxLength={40} value={name} onChange={event=>{drafts[draftKey]=event.target.value;setName(event.target.value);}}/></label><p className="section-note">电视将打开此入口。观看后返回手机，确认实际端口、画面和声音。</p><button className="primary-button" disabled={locked||foreign||searching}>在电视测试此入口</button></form>{currentTest}</>;
  return <><p className="sheet-intro">开启记录后，用电视原遥控器打开信号源并选择正常播放的端口，再结束记录。</p><button className="primary-button" disabled={locked||foreign} onClick={()=>void run('inputs','observe',false)}>开始记录</button><button className="secondary-button" disabled={locked||!state.owned} onClick={()=>void run('inputs','cancel')}>结束记录</button><p className="section-note">{({RUNNING:'正在记录',PREPARING:'正在准备',COMPLETE:'记录已完成',COMPLETED:'记录已完成',CANCELLED:'记录已结束',FAILED:'记录未完成'} as Record<string,string>)[String((state.observation as Record<string,unknown>|undefined)?.state||'')]||'尚未开始记录'}</p></>;
}
