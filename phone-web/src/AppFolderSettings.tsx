import { useState } from 'react';
import type { PhoneClient, Value } from './api';
import type { View } from './settingsNavigation';
import { ConfirmDialog, EmptyState, Group, Row, Switch } from './widgets';

type Folder = {id:string; name:string; apps:string[]};
type FolderApp = {id:string; name:string};
type Run = (domain:string,action:string,value:Value,announce?:boolean)=>Promise<boolean>;

export function folderState(client:PhoneClient){
  const state=client.frame?.domains.appFolders;
  return {
    supported:!!state, enabled:state?.enabled===true,
    folders:(state?.folders||[]) as Folder[],
    pinned:(state?.pinned||[]) as string[],
    apps:(client.metadata?.folderApps||[]) as FolderApp[],
  };
}

export function AppFolderSettings({client,view,open,back,run,busy,canWrite}:{
  client:PhoneClient; view:View; open:(view:View)=>void; back:()=>void;
  run:Run; busy:boolean; canWrite:boolean;
}){
  const {enabled,folders,pinned,apps}=folderState(client);
  const [id='',pkg='']=view.keys||[];
  const folder=folders.find(item=>item.id===id);
  const [name,setName]=useState(view.id==='app-folder-rename'?folder?.name||'':'');
  const [confirm,setConfirm]=useState(false);
  const disabled=busy||!canWrite;
  const label=(app:string)=>apps.find(item=>item.id===app)?.name||app;
  const go=(id:string,title:string,keys?:string[])=>open({kind:'tool',id,title,keys});
  const change=(action:string,id:string,value='')=>run('appFolders',action,{id,value});
  const submit=async (action:string,id:string,value='')=>{if(await change(action,id,value))back();};

  if(view.id==='app-folders')return <Group>
    <Row title="启用应用文件夹">
      <Switch title="启用应用文件夹" checked={enabled} disabled={disabled} onChange={()=>void run('appFolders','enable',!enabled)}/>
    </Row>
    {enabled&&<>
      <Row title="新建文件夹" icon="PlusIcon" disabled={disabled} navigate onClick={()=>go('app-folder-create','新建文件夹')}/>
      {folders.map(item=><Row key={item.id} title={item.name} value={`${item.apps.length} 个应用`} icon="FolderIcon"
        navigate onClick={()=>go('app-folder-detail',item.name,[item.id])}/>)}
    </>}
  </Group>;
  if(!enabled)return <EmptyState icon="FolderIcon" title="应用文件夹已关闭"/>;
  if(view.id==='app-folder-create'||view.id==='app-folder-rename'||view.id==='app-folder-create-move'){
    const rename=view.id==='app-folder-rename',moving=view.id==='app-folder-create-move';
    if(rename&&!folder)return <EmptyState icon="FolderIcon" title="文件夹已删除"/>;
    const cleaned=name.trim(),valid=!!cleaned&&Array.from(cleaned).length<=20;
    return <form onSubmit={event=>{
      event.preventDefault();
      if(valid&&!disabled)void submit(rename?'rename':moving?'createMove':'create',rename?id:moving?pkg:'',cleaned);
    }}>
      <Group>
        <label className="setting-row app-folder-name-row">
          <span className="row-title">文件夹名称</span>
          <input className="text-input" type="text" value={name} disabled={disabled}
            onChange={event=>setName(event.target.value)} autoComplete="off" required/>
        </label>
        <button type="submit" className="setting-row" disabled={disabled||!valid}><span className="row-title">保存</span></button>
      </Group>
    </form>;
  }
  if(view.id==='app-folder-destination'){
    return <Group>
      {folders.filter(item=>!item.apps.includes(pkg)).map(item=><Row key={item.id} title={item.name} icon="FolderIcon"
        disabled={disabled} onClick={()=>void submit('move',item.id,pkg)}/>)}
      <Row title="新建文件夹" icon="PlusIcon" disabled={disabled} navigate onClick={()=>go('app-folder-create-move','新建文件夹',['',pkg])}/>
    </Group>;
  }
  if(!folder)return <EmptyState icon="FolderIcon" title="文件夹已删除"/>;
  if(view.id==='app-folder-add'){
    const available=apps.filter(app=>!folder.apps.includes(app.id));
    return available.length?<Group>{available.map(app=><Row key={app.id} title={app.name} disabled={disabled}
      onClick={()=>void submit('move',id,app.id)}/>)}</Group>:<EmptyState icon="DashboardIcon" title="暂无可添加的应用"/>;
  }
  if(view.id==='app-folder-member'){
    const index=folder.apps.indexOf(pkg);
    if(index<0)return <EmptyState icon="DashboardIcon" title="应用已移出文件夹"/>;
    return <Group>
      <Row title="移到文件夹" icon="FolderIcon" disabled={disabled} navigate
        onClick={()=>go('app-folder-destination','移到文件夹',[id,pkg])}/>
      <Row title="移出文件夹" disabled={disabled} onClick={()=>void submit('remove',id,pkg)}/>
      <Row title="前移" disabled={disabled||index===0} onClick={()=>void change('earlier',id,pkg)}/>
      <Row title="后移" disabled={disabled||index===folder.apps.length-1} onClick={()=>void change('later',id,pkg)}/>
    </Group>;
  }
  const onHome=pinned.includes(id);
  return <>
    <Group>
      <Row title="显示在首页">
        <Switch title="显示在首页" checked={onHome} disabled={disabled} onChange={()=>void change(onHome?'unpin':'pin',id)}/>
      </Row>
      <Row title="重命名" icon="Pencil1Icon" disabled={disabled} navigate onClick={()=>go('app-folder-rename','重命名',[id])}/>
      <Row title="删除文件夹" icon="TrashIcon" danger disabled={disabled} onClick={()=>setConfirm(true)}/>
    </Group>
    <Group title="应用">
      <Row title="添加应用" icon="PlusIcon" disabled={disabled} navigate onClick={()=>go('app-folder-add','添加应用',[id])}/>
      {folder.apps.map(app=><Row key={app} title={label(app)} navigate onClick={()=>go('app-folder-member',label(app),[id,app])}/>)}
    </Group>
    {confirm&&<ConfirmDialog title={`删除「${folder.name}」`} busy={busy} disabled={!canWrite}
      onCancel={()=>setConfirm(false)} onConfirm={()=>void submit('delete',id)}>里面的应用将回到应用页，应用和数据会保留。</ConfirmDialog>}
  </>;
}
