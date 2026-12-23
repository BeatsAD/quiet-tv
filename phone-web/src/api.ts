import { completedNotice, deferredNotice, operationLabel, quietResult, requiresTask, resultFields, taskNotice, type OperationNotice } from './operationResults';
export type Value = string | number | boolean | unknown[] | Record<string, unknown>;
export type Field = { domain: string; title: string; type: 'range'|'toggle'|'select'|'text'|'order'; min?:number; max?:number; step?:number; unit?:string; divisor?:number; options?:{value:string|number;title:string}[]; maxLength?:number; disabledReason?:string; supportedApps?:string[] };
export type App = { id:string; name:string; originalName?:string; customName?:string; renamed?:boolean; canRename?:boolean; icon?:string; cover?:string; tile?:string; coverFit?:'contain'|'cover'; color?:string; version?:string; apkBytes?:number; system?:boolean; protected?:boolean; hidden?:boolean; disabled?:boolean; removed?:boolean;installed?:boolean;recoverable?:boolean;childHidden?:boolean;protection?:string; actions?:{id:string;title:string;danger?:boolean;reason?:string;explanation?:string}[] };
export type Media = { id:string; name:string; kind?:string; width:number; height:number; bytes:number; durationMs:number; video:boolean; canRename?:boolean; canDelete?:boolean; posterVersion?:string };
export type Task = { id:string;domain:string;kind:string;title:string;state:string;message:string;progress:number;cancellable?:boolean;result?:Record<string,unknown> };
export type Metadata = { device:{name:string;version:string;build:number;sdk:number;channel:string}; fields:Record<string,Field>; wallpapers:Media[]; serverTimeMs?:number; timeZone?:string; saverLunar?:{date:string;text:string;monthStarts:number[]}; pollIntervalMs:number; [key:string]:unknown };
export type Frame = { protocolVersion:number;generation:string;revision:string;lastSequence:number;complete:boolean;domains:Record<string,Record<string,Value>>;revisions:Record<string,string>;metadata?:Metadata;requestId?:string;requestStatus?:string;committedDomain?:string;committedRevision?:string;operation?:Record<string,unknown> };
type Receipt = { generation:string;lastSequence:number;sequence?:number;requestStatus:string;committedDomain?:string;committedRevision?:string;committedState?:Record<string,Value>;operation?:Record<string,unknown>;errorStatus?:number;message?:string };
type WriteRequest = { requestId:string;generation:string;sequence:number;domain:string;field:string;revision:string;value:Value };
type Attempt = { request:WriteRequest;version?:number;uncertain?:boolean;announce?:boolean;problem?:string;childManagement?:string };
type Pending = { key:string;domain:string;value:Value;base:string;version:number;ready:boolean;error?:string;errorStatus?:number;timer?:ReturnType<typeof setTimeout> };
type ConnectionStatus = 'waiting'|'pairing'|'connected'|'offline'|'ended';
type DraftStatus = 'queued'|'sending'|'checking'|'conflict'|'rejected';
type WriteReceipt = {state:'idle'}|{state:'sending'|'checking';requestId:string;domain:string;field:string;message:string};
type RestorePhase = 'idle'|'restoring'|'recovering'|'complete'|'rolled-back'|'failed'|'needs-review';
type RestoreStatus = {phase:RestorePhase;message:string;canChangeBackups:boolean;canRetry:boolean};
export class UploadError extends Error { constructor(public task:Task){super(task.message||'上传结果未确认');} }
export class ApiError extends Error { constructor(public status:number,message:string){super(message);} }
export class PhoneClient {
  frame:Frame|null=null;metadata:Metadata|null=null;status:ConnectionStatus='waiting';
  private connectionProblem='';private writeProblem='';private pending=new Map<string,Pending>();
  onOperation?:(notice:OperationNotice)=>void;private resultTasks=new Map<string,{label:string;state:string}>();private deferredResults=new Set<string>();
  private listeners=new Set<()=>void>();private timer?:ReturnType<typeof setTimeout>;private sequence=0;private version=0;private running?:Promise<void>;private polling=false;private stopped=false;private requestCount=0;private needsMetadata=false;
  private reads:Promise<unknown>=Promise.resolve();
  private queuedRefresh?:{version:number;full:boolean;read:Promise<void>};
  private waitingCommands=0;private attempt?:Attempt;
  private childManagementToken='';
  reconnecting=false;
  endedOperation='';
  restoreReview?:{target:string;previous:string};
  constructor(readonly base=new URL('./',location.href)){}
  get problem(){return this.connectionProblem||this.attempt?.problem||this.writeProblem;}
  get childManaging(){return this.status==='connected'&&!!this.childManagementToken;}
  beginChildManagement(token:string){this.childManagementToken=token;this.publish();}
  endChildManagement(token=this.childManagementToken){
    if(!token)return;
    if(token===this.childManagementToken){this.childManagementToken='';this.publish();}
    void fetch(this.resource('api/parent'),{
      method:'POST',credentials:'same-origin',cache:'no-store',keepalive:true,
      headers:{'Content-Type':'application/json','X-Quiet-Child-Management':token},
      body:JSON.stringify({action:'endManagement',pin:'',newPin:''})
    }).catch(()=>{});
  }
  private closeChildManagement=()=>this.endChildManagement();
  subscribe=(listener:()=>void)=>{this.listeners.add(listener);return()=>{this.listeners.delete(listener);};};
  private publish(){this.listeners.forEach(listener=>listener());}
  resource(path:string){return new URL(path,this.base).href;}
  private enqueueRead<T>(read:()=>Promise<T>){
    const request=this.reads.then(read);this.reads=request.catch(()=>{});return request;
  }
  private fetch(path:string,body?:unknown):Promise<any>{
    return body===undefined?this.enqueueRead(()=>this.fetchNow(path)):this.fetchNow(path,body);
  }
  private async fetchNow(path:string,body?:unknown,signal?:AbortSignal,timeoutMs=10000,childManagement?:string){
    const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),timeoutMs);
    const abort=()=>controller.abort();
    signal?.addEventListener('abort',abort);
    if(signal?.aborted)abort();
    try{
      const headers=new Headers();
      if(body!==undefined)headers.set('Content-Type','application/json');
      if(childManagement)headers.set('X-Quiet-Child-Management',childManagement);
      const response=await fetch(this.resource(path),{method:body===undefined?'GET':'POST',credentials:'same-origin',cache:'no-store',signal:controller.signal,headers,body:body===undefined?undefined:JSON.stringify(body)});
      if(response.status===204)return null;
      const data=await response.json();if(!response.ok)throw new ApiError(response.status,data.message||'操作未确认');return data;
    }catch(error){if(error instanceof ApiError)throw error;throw new Error(controller.signal.aborted?'电视响应超时，正在重连并查询结果':'暂时无法连接电视，正在重连，请保持手机与电视处于同一局域网');}finally{clearTimeout(timer);signal?.removeEventListener('abort',abort);}
  }
  private merge(frame:Frame){
    if(this.frame&&this.frame.generation!==frame.generation){this.endChildManagement();this.status='ended';this.connectionProblem='连接已更换，请重新打开收藏的网址';throw new ApiError(410,this.connectionProblem);}
    if(this.frame&&frame.lastSequence<this.frame.lastSequence)return;
    const previous=this.frame;
    if(previous&&!frame.metadata&&!this.needsMetadata){
      const {domains,revisions}=frame;
      const changed=(name:string,keys:string[])=>domains[name]&&keys.some(k=>domains[name][k]!==previous.domains[name]?.[k]);
      this.needsMetadata=['apps','catalog','icons','inputs','boot'].some(name=>revisions[name]!==previous.revisions[name])
        ||changed('appearance',['layout'])||changed('wallpaper',['wallMode','wallVideo','dailySource','previewKey'])
        ||changed('screensaver',['saverContent','saverMedia','saverHasVideo'])
        ||changed('greeting',['avatar'])
        ||(domains.quiz?.quizGrade!==undefined&&changed('quiz',['quizGrade']));
      if(!this.needsMetadata&&domains.tasks){
        const completed=new Set(this.tasks().filter(task=>task.state==='completed').map(task=>task.id));
        this.needsMetadata=((domains.tasks.jobs||[]) as unknown as Task[]).some(task=>task.state==='completed'&&!completed.has(task.id));
      }
    }
    this.frame={...frame,domains:frame.complete?frame.domains:{...this.frame?.domains,...frame.domains}};
    this.reportTasks();this.reportDeferred();
    this.sequence=Math.max(this.sequence,frame.lastSequence);if(frame.metadata){this.metadata={...frame.metadata,clockOffsetMs:Number(frame.metadata.serverTimeMs)-Date.now()};this.needsMetadata=false;}
  }
  private reportDeferred(){for(const key of this.deferredResults){const [domain,field,id]=key.split('/'),notice=deferredNotice(domain,field,this.frame?.domains[domain]||{},id);if(notice){this.deferredResults.delete(key);this.onOperation?.(notice);}}}
  private reportTasks(){for(const task of this.tasks()){const own=this.resultTasks.get(task.id);if(!own)continue;const state=`${task.state}:${!!task.result?.waitingTelevision}:${!!task.result?.requiresReview}`;if(own.state===state)continue;own.state=state;const notice=taskNotice(own.label,task);if(notice)this.onOperation?.(notice);if(['completed','failed','cancelled'].includes(task.state))this.resultTasks.delete(task.id);}}
  private reportResult(result:Receipt,attempt:Attempt){
    const {domain,field,value}=attempt.request;if(attempt.announce===false||domain==='icons'||domain==='uploads')return;
    const label=operationLabel(domain,field,this.metadata),operation=result.operation;if(quietResult(domain,field,value))return;
    if(operation?.endsConnection){this.onOperation?.(completedNotice(label,operation,domain,field));return;}
    if(requiresTask(domain,field)&&typeof operation?.taskId!=='string'){this.onOperation?.({kind:'info',title:'结果未确认',detail:'电视未返回操作任务，请重新读取当前状态'});return;}
    if(typeof operation?.taskId==='string'){this.resultTasks.set(operation.taskId,{label,state:''});this.reportTasks();return;}
    if(attempt.version!==undefined&&!resultFields.has(field))return;
    if(domain==='components'&&['start','downloadAndUse','uninstall'].includes(field))this.deferredResults.add(`${domain}/${field}/${value}`);
    if(domain==='update'&&['check','download','install'].includes(field)||domain==='inputs'&&field==='search')this.deferredResults.add(`${domain}/${field}`);
    if(domain==='update'&&field.startsWith('cancel'))this.deferredResults.delete(`update/${field==='cancelCheck'?'check':'download'}`);if(domain==='components'&&field==='cancel'){
      this.deferredResults.delete(`components/start/${value}`);
      this.deferredResults.delete(`components/downloadAndUse/${value}`);
    }
    if(domain==='inputs'&&field==='cancel')this.deferredResults.delete('inputs/search');
    if(domain!=='components'||field!=='downloadAndUse')this.onOperation?.(completedNotice(label,operation,domain,field));
    this.reportDeferred();
  }
  private currentRead(version:number){return version===this.version&&!this.running&&this.status!=='ended';}
  private acceptRead(frame:Frame|null,version:number){if(!this.currentRead(version))return;if(frame)this.merge(frame);this.status='connected';this.connectionProblem='';this.writeProblem='';}
  value(key:string):Value|undefined{
    const pending=this.pending.get(key);if(pending)return pending.value;
    const field=this.metadata?.fields[key];return field?this.frame?.domains[field.domain]?.[key]:undefined;
  }
  values():Record<string,Value>{const values:Record<string,Value>={};for(const domain of Object.values(this.frame?.domains||{}))Object.assign(values,domain);for(const [key,pending] of this.pending)values[key]=pending.value;return values;}
  start(){this.stopped=false;document.addEventListener('visibilitychange',this.visibility);window.addEventListener('online',this.visibility);window.addEventListener('pagehide',this.closeChildManagement);window.addEventListener('offline',this.closeChildManagement);void this.poll();}
  stop(){this.stopped=true;clearTimeout(this.timer);document.removeEventListener('visibilitychange',this.visibility);window.removeEventListener('online',this.visibility);window.removeEventListener('pagehide',this.closeChildManagement);window.removeEventListener('offline',this.closeChildManagement);this.endChildManagement();}
  private visibility=()=>{clearTimeout(this.timer);if(!document.hidden&&!this.stopped)void this.poll();};
  private async poll(){
    if(this.polling||this.stopped||document.hidden||this.status==='ended')return;this.polling=true;
    try{await this.refresh(false);}finally{this.polling=false;if(!this.stopped&&(this.status as ConnectionStatus)!=='ended')this.timer=setTimeout(()=>void this.poll(),1000);}
  }
  private handleConnectionError(error:unknown){
    this.endChildManagement();
    if(this.status==='ended')return;
    this.connectionProblem=error instanceof Error?error.message:'连接中断';
    this.status=error instanceof ApiError&&[403,410].includes(error.status)?'ended':'offline';
  }
  get restoreStatus():RestoreStatus{
    const backup=this.frame?.domains.backup;
    const status=backup?.restoreState as RestoreStatus|undefined;
    if(status)return status;
    const active=backup?.activeRestore as {message?:string}|undefined;
    if(active&&Object.keys(active).length>0)return {phase:'restoring',message:active.message||'正在恢复桌面',canChangeBackups:false,canRetry:false};
    const record=backup?.lastRestore as {phase?:string}|undefined;
    if(backup?.backupRecoveryError||record?.phase==='applying'||record?.phase==='unknown'){
      return {phase:'needs-review',message:String(backup?.backupRecoveryError||'桌面恢复结果未确认'),canChangeBackups:!backup?.backupRecoveryError,canRetry:!!backup?.backupRecoveryError};
    }
    if(record?.phase==='complete')return {phase:'complete',message:'桌面配置已恢复',canChangeBackups:true,canRetry:false};
    if(record?.phase==='rolled-back')return {phase:'rolled-back',message:'已恢复到操作前的桌面配置',canChangeBackups:true,canRetry:false};
    return {phase:'idle',message:'',canChangeBackups:true,canRetry:false};
  }
  get restoring(){const phase=this.restoreStatus.phase;return phase==='restoring'||phase==='recovering';}
  update(key:string,value:Value,delay=0,expected?:string){
    const field=this.metadata?.fields[key];if(!field||!this.frame||this.status!=='connected'||this.restoring)return;
    const previous=this.pending.get(key);clearTimeout(previous?.timer);
    const pending:Pending={key,domain:field.domain,value,base:expected||previous?.base||this.frame.revisions[field.domain],version:++this.version,ready:delay===0};
    this.pending.set(key,pending);if(delay)pending.timer=setTimeout(()=>{pending.ready=true;void this.drain();},delay);
    this.publish();void this.drain();
  }
  flush(key:string){const pending=this.pending.get(key);if(pending){clearTimeout(pending.timer);pending.ready=true;void this.drain();}}
  private acceptReceipt(result:Receipt,attempt:Attempt){
    const request=attempt.request;const lastRestore=this.frame?.domains.backup?.lastRestore;
    if(this.status==='ended'||result.generation!==this.frame?.generation)throw new ApiError(410,'连接已更换，请重新打开收藏的网址');
    if(result.requestStatus==='rejected')throw new ApiError(result.errorStatus||400,result.message||'电视未接受此操作，请查看当前设置');
    // A stored unknown outcome is final. Keep the draft for review on reconnect.
    if(result.requestStatus==='unknown'){
      this.status='ended';this.connectionProblem='操作结果未确认，请重新连接后核对电视当前设置，避免重复操作';
      throw new Error(this.connectionProblem);
    }
    if(result.requestStatus!=='completed')throw new ApiError(500,'电视尚未返回操作结果，请查看当前设置');
    // Older TVs return a full frame; new receipts carry only the committed domain.
    if('domains' in result)this.merge(result as Frame);
    else if(this.frame){
      if(result.committedState&&result.committedDomain&&result.committedRevision&&(result.sequence??result.lastSequence)===result.lastSequence&&result.lastSequence>=this.frame.lastSequence){
        // A changed domain invalidates the previous snapshot as a delta base.
        const revision=this.frame.revisions[result.committedDomain]===result.committedRevision?this.frame.revision:'';
        this.merge({...this.frame,revision,complete:false,metadata:undefined,lastSequence:result.lastSequence,domains:{[result.committedDomain]:result.committedState},revisions:{...this.frame.revisions,[result.committedDomain]:result.committedRevision}});
      }
      this.sequence=Math.max(this.sequence,result.lastSequence);
    }
    const committed=result.committedRevision||this.frame?.revisions[request.domain];
    if(committed)for(const item of this.pending.values())if(!item.error&&item.domain===request.domain&&item.base===request.revision)item.base=committed;
    if(attempt.version!==undefined&&this.pending.get(request.field)?.version===attempt.version)this.pending.delete(request.field);
    this.attempt=undefined;this.status='connected';this.connectionProblem=this.writeProblem='';
    this.reportResult(result,attempt);
    if(result.operation?.endsConnection){
      if(request.domain==='backup'&&request.field==='restore'){
        this.restoreReview={target:String(request.value),previous:JSON.stringify(lastRestore||{})};
      }
      this.status='ended';this.connectionProblem='恢复请求已受理。请重新连接并查看恢复结果。';
    }
  }
  private rejectAttempt(error:unknown,attempt:Attempt){
    const detail=error instanceof Error?error.message:'操作结果未确认';
    if(attempt.childManagement&&detail==='家长管理已锁定，请重新解锁')this.endChildManagement(attempt.childManagement);
    if(error instanceof ApiError&&error.status<500){
      if(attempt.version!==undefined){const item=this.pending.get(attempt.request.field);if(item?.version===attempt.version){item.error=error.message;item.errorStatus=error.status;}}
      this.attempt=undefined;
      if(![403,410].includes(error.status)&&this.status!=='ended'){
        this.status='connected';this.connectionProblem='';this.writeProblem=detail;
        return;
      }
    }else{attempt.uncertain=true;attempt.problem=detail;}
    this.handleConnectionError(error);
  }
  private async receipt(attempt:Attempt){
    try{return await this.fetch(`api/requests/${attempt.request.requestId}`) as Receipt;}
    catch(error){
      // Absence permits only the identical request: the TV deduplicates its ID/sequence.
      if(error instanceof ApiError&&error.status===404&&this.status!=='ended'&&attempt.request.generation===this.frame?.generation)return await this.submit(attempt);
      throw error;
    }
  }
  private submit(attempt:Attempt):Promise<Receipt>{
    return this.fetchNow('api/settings',attempt.request,undefined,10000,attempt.childManagement);
  }
  private async send(attempt:Attempt,reconcile=false){
    // One writer owns the sequence until its receipt settles, including recovery after a timeout.
    let release!:()=>void;
    this.running=new Promise<void>(done=>{release=done;});
    this.version++;
    this.attempt=attempt;
    try{
      this.publish();
      let result:Receipt;
      if(reconcile)result=await this.receipt(attempt);
      else try{result=await this.submit(attempt);}catch(error){
        if(error instanceof ApiError&&error.status<500)throw error;
        attempt.uncertain=true;this.publish();result=await this.receipt(attempt);
      }
      this.acceptReceipt(result,attempt);return result;
    }catch(error){this.rejectAttempt(error,attempt);throw error;}
    finally{
      this.running=undefined;release();this.publish();
      if(!reconcile)void this.drain();
    }
  }
  private async drain(){
    if(this.running||this.attempt||this.waitingCommands||!this.frame||this.status!=='connected'||this.restoring)return;
    const pending=[...this.pending.values()].find(item=>item.ready&&!item.error);if(!pending)return;
    const request={requestId:`phone_${Date.now().toString(36)}_${++this.requestCount}`,generation:this.frame.generation,sequence:++this.sequence,domain:pending.domain,field:pending.key,revision:pending.base,value:pending.value};
    try{await this.send({request,version:pending.version});}catch{}
  }
  refreshClockMetadata(){
    this.needsMetadata=true;
    void this.refresh(false);
  }
  async refresh(full=true){
    if(this.attempt&&!this.running&&this.status!=='ended')try{await this.send(this.attempt,true);}catch{}
    if(this.running||this.attempt||this.status==='ended')return;
    // Merge only reads that have not started. A refresh requested during a read needs a newer snapshot.
    const version=this.version,queued=this.queuedRefresh;
    if(queued?.version===version){queued.full||=full;return queued.read;}
    const read=this.enqueueRead(()=>{
      if(this.queuedRefresh?.version!==version)return Promise.resolve();
      const {full}=this.queuedRefresh;
      this.queuedRefresh=undefined;
      return this.readState(full,version);
    });
    this.queuedRefresh={version,full,read};
    return read;
  }
  private async readState(full:boolean,version:number){
    if(!this.currentRead(version))return;
    const before=this.frame,oldStatus=this.status,problem=this.problem;
    try{
      if(!this.frame){
        const status=await this.fetchNow('status');
        if(!this.currentRead(version))return;
        if(status.state!=='connected'){
          this.status='pairing';this.metadata=null;this.connectionProblem='';
          return;
        }
      }
      const path=full||!this.frame||this.needsMetadata?'api/bootstrap':
        this.frame.revision?`api/state?since=${encodeURIComponent(this.frame.revision)}`:'api/state';
      this.acceptRead(await this.fetchNow(path),version);
      if(this.needsMetadata&&this.currentRead(version))this.acceptRead(await this.fetchNow('api/bootstrap'),version);
    }catch(error){if(this.currentRead(version))this.handleConnectionError(error);}
    finally{
      if(before!==this.frame||oldStatus!==this.status||problem!==this.problem)this.publish();
      void this.drain();
    }
  }
  async reconnect(){
    if(this.reconnecting||this.running)return;
    if(this.status!=='ended'){await this.refresh();return;}
    this.reconnecting=true;
    this.version++;
    this.frame=null;
    this.sequence=0;
    if(this.attempt?.uncertain)this.endedOperation=operationLabel(this.attempt.request.domain,this.attempt.request.field,this.metadata);
    this.attempt=undefined;
    this.deferredResults.clear();
    this.resultTasks.clear();
    for(const pending of this.pending.values()){
      clearTimeout(pending.timer);
      pending.error='连接已更换，请核对电视当前值';
      pending.errorStatus=409;
    }
    this.status='waiting';
    this.connectionProblem='';
    this.publish();
    try{await this.refresh();}
    finally{this.reconnecting=false;this.publish();this.visibility();}
  }
  clearEndedOperation(){this.endedOperation='';this.publish();}
  async pair(code:string){
    await this.fetch('pair',{code});
    await this.refresh();
    if(this.status==='pairing')throw new Error('当前浏览器未保存授权，请允许网站数据后重试');
  }
  async refreshNow(){
    if(this.running)return;
    await this.refresh();
    if(this.attempt?.uncertain&&this.status!=='ended')this.onOperation?.({kind:'info',title:'操作结果仍未确认',detail:this.attempt.problem});
    else this.onOperation?.(this.status==='connected'?{kind:'success',title:'状态已更新'}:{kind:'error',title:'刷新失败',detail:this.connectionProblem||'请重新连接电视后重试'});
  }
  useTelevision(key:string){
    if(!this.sync.canDiscard)return;
    const draft=this.pending.get(key);
    clearTimeout(draft?.timer);
    this.pending.delete(key);
    this.writeProblem='';this.publish();
  }
  async retry(key:string,revision:string|undefined){
    const pending=this.pending.get(key);
    if(!pending||!this.sync.canReapply)return;
    await this.refresh();
    if(!this.frame||!this.sync.canReapply||this.pending.get(key)!==pending)return;
    const current=this.frame.revisions[pending.domain];
    if(!current||current!==revision){
      pending.error='电视配置再次变化，请核对当前值';
      pending.errorStatus=409;
      this.publish();return;
    }
    pending.base=current;pending.error=undefined;pending.errorStatus=undefined;pending.ready=true;
    void this.drain();
  }
  async command(domain:string,field:string,value:Value,expected?:string,announce=true){
    const scoped=(domain==='child'||domain==='quiz')&&field!=='permission';
    const childManagement=scoped?this.childManagementToken:undefined;
    this.waitingCommands++;try{while(this.running)await this.running;}finally{this.waitingCommands--;}
    if(scoped&&(!childManagement||childManagement!==this.childManagementToken||!this.childManaging))
      throw new Error('家长管理已锁定，请重新解锁');
    const problem=!this.frame||this.status==='ended'?'连接已结束':this.status!=='connected'?'暂未连接电视，请重连后操作':this.attempt?'上次操作结果未确认，请刷新操作结果':this.restoring?'桌面正在恢复，请等待完成后查看结果':'';if(problem){if(announce&&domain!=='icons')this.onOperation?.({kind:'info',title:'操作尚未提交',detail:problem});throw new Error(problem);}
    const request={requestId:`action_${Date.now().toString(36)}_${++this.requestCount}`,generation:this.frame!.generation,sequence:++this.sequence,domain,field,revision:expected??this.frame!.revisions[domain],value};
    return this.send({request,announce,childManagement});
  }
  tasks():Task[]{return (this.frame?.domains.tasks?.jobs||[]) as unknown as Task[];}
  about(kind:'device'|'runtime',signal:AbortSignal){
    return this.fetchNow(`api/about/${kind}`,undefined,signal,kind==='runtime'?25000:undefined);
  }
  holidayDate(form:Record<string,unknown>,signal:AbortSignal):Promise<{date:string}>{
    return this.fetchNow('api/holiday/date',form,signal);
  }
  async places(query:string){const result=await this.fetch(`api/places?q=${encodeURIComponent(query)}`);return result.places as {code:string;name:string;area:string}[];}
  async connectMovieWall(provider:'feiniu'|'plex'|'smb',address:string,username:string,password:string){
    const generation=this.frame?.generation,revision=this.frame?.revisions.movieWall;
    if(!generation||!revision||this.status!=='connected')throw new Error('请先连接电视');
    try{
      const result=await this.fetchNow('api/movie-wall/connect',{provider,address,username,password,revision});
      if((this.status as ConnectionStatus)==='ended'||this.frame?.generation!==generation)throw new ApiError(410,'电视连接已更换，请重新扫码');
      if(!Number.isSafeInteger(result.operation))throw new Error('连接结果待核对，请查看当前海报来源');
      return result.operation as number;
    }catch(error){
      if(error instanceof ApiError&&[403,410].includes(error.status)){this.handleConnectionError(error);this.publish();}
      throw error;
    }finally{void this.refresh(false);}
  }
  async parent(action:string,pin='',newPin=''){
    const generation=this.frame?.generation;
    try{
      const result=await this.fetch('api/parent',{action,pin,newPin});
      if(this.status==='ended'||this.frame?.generation!==generation)throw new ApiError(410,'连接已更换，请重新打开收藏的网址');
      if(this.frame&&typeof result.authorized==='boolean'){
        // Ignore reads started before this confirmed grant; they may still report it as unauthorized.
        this.version++;
        this.frame={...this.frame,domains:{...this.frame.domains,parent:{configured:result.configured,authorized:result.authorized,retrySeconds:result.retrySeconds}}};
        this.status='connected';this.connectionProblem=this.writeProblem='';this.publish();
      }
      if(['setup','change','recover','verify'].includes(action))this.onOperation?.({kind:'success',title:action==='verify'?'家长验证成功':action==='change'?'密码修改成功':action==='recover'?'密码重设成功':'密码设置成功'});
      void this.refresh();
      return result as {recovery?:string;authorized?:boolean;managementToken?:string};
    }catch(error){if(error instanceof ApiError&&[403,410].includes(error.status)){this.handleConnectionError(error);this.publish();}throw error;}
  }
  async upload(file:File,kind:string,apply:boolean,target:string,onProgress:(percent:number,stage:string)=>void,onReady:(cancel:()=>Promise<void>)=>void,displayName?:string){
    const scene=target==='screensaver'?`screensaver:${this.frame?.revisions.screensaver}`:target;
    const started=await this.command('uploads','begin',{kind,name:file.name,mime:file.type,target:scene,bytes:file.size,apply,manualVersion:Number(this.values().manualVersion||0),...(displayName===undefined?{}:{displayName})});
    const id=String(started.operation?.uploadId||'');if(!id)throw new Error('电视未返回上传凭据');
    const xhr=new XMLHttpRequest();onReady(async()=>{await this.command('uploads','cancel',id);const task=this.tasks().find(task=>task.id===id);if(task?.state!=='completed')xhr.abort();});
    try{
      await new Promise<void>((resolve,reject)=>{
        xhr.open('POST',this.resource(`api/uploads/${id}`));xhr.withCredentials=true;xhr.timeout=30*60*1000;xhr.setRequestHeader('Content-Type','application/octet-stream');
        xhr.upload.onprogress=event=>{if(event.lengthComputable){const percent=Math.round(event.loaded/event.total*100);onProgress(percent,percent===100?'正在校验素材':'正在上传');}};
        xhr.onload=()=>xhr.status>=200&&xhr.status<300?resolve():reject(new ApiError(xhr.status,'上传结果未确认'));
        xhr.onerror=()=>reject(new Error('上传连接中断'));xhr.ontimeout=()=>reject(new Error('上传结果未确认'));xhr.onabort=()=>reject(new Error('已请求取消上传'));xhr.send(file);
      });
    }catch{ /* The TV task is authoritative even after a transport failure. */ }
    const task:Task=await this.fetch(`api/tasks/${id}`);await this.refresh();if(task.state!=='completed')throw new UploadError(task);return task;
  }
  get sync(){
    const attempt=this.attempt;
    const receipt:WriteReceipt=attempt?{
      state:attempt.uncertain?'checking':'sending',requestId:attempt.request.requestId,domain:attempt.request.domain,
      field:attempt.request.field,message:attempt.problem||''
    }:{state:'idle'};
    const drafts=[...this.pending.values()].map(draft=>{
      let state:DraftStatus='queued';
      if(draft.error)state=draft.errorStatus===409?'conflict':'rejected';
      else if(attempt?.version===draft.version)state=attempt.uncertain?'checking':'sending';
      return {key:draft.key,domain:draft.domain,value:draft.value,error:draft.error,state,
        televisionValue:this.frame?.domains[draft.domain]?.[draft.key]};
    });
    const connection={state:this.status,message:this.connectionProblem};
    const saving=!!this.running||drafts.some(draft=>draft.state==='queued'||draft.state==='sending');
    return {connection,receipt,drafts,saving,
      canRefresh:!this.running&&this.status!=='ended',
      canDiscard:drafts.length>0&&!this.running&&(!attempt||this.status==='ended'),
      canReapply:drafts.length>0&&this.status==='connected'&&!this.running&&!attempt&&!this.restoring};
  }
}

export function newId(){const bytes=crypto.getRandomValues(new Uint8Array(16));bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;const hex=[...bytes].map(value=>value.toString(16).padStart(2,'0')).join('');return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`;}
