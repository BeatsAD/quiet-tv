import { useFormDraft, useRename, type RenameProps } from './formDraft';
import { useEffect, useRef } from 'react';
import { EmptyState, FormDialog, ResourceImage, fileSize } from './widgets';

export function MediaRename({client,id,drafts,onSaved,onCancel}:RenameProps){
  const item=client.metadata?.wallpapers.find(item=>item.id===id);
  const draft=useFormDraft(drafts,'media-name:'+id,()=>({original:item?.name||'',name:item?.name||'',revision:client.frame?.revisions.catalog||''}));
  const {original,name,revision}=draft.value;
  const {locked,blocked,error,setError,review,reviewed,submit}=useRename(client,'catalog',item?.name,revision,()=>{draft.clear();onSaved();});
  const input=useRef<HTMLInputElement>(null),conflict=!!item&&item.name!==original;
  useEffect(()=>{input.current?.focus();},[]);
  function save(){
    if(blocked||conflict||!item?.canRename)return;
    const next=name.trim();if(!next||next.length>48||/[\x00-\x1f\x7f-\x9f/\\]/.test(name)){setError('请输入 1–48 个字符的名称，不能包含斜线或控制字符');return;}
    return submit(next,{id,originalName:original});
  }
  if(!item?.canRename)return <FormDialog title="重命名素材" onClose={onCancel}>
    <EmptyState icon="ImageIcon" title="素材已移除或不支持改名" description="请重新选择。"
      action={<button type="button" className="secondary-button" onClick={onCancel}>返回素材库</button>} alert/>
  </FormDialog>;
  const durationSeconds=item.video&&item.durationMs>0?Math.round(item.durationMs/1000):0;
  return <FormDialog title="重命名素材" busy={locked} onClose={onCancel}><form className="media-rename-form" onSubmit={event=>{event.preventDefault();void save();}}><div className="media-rename-target"><ResourceImage src={client.resource(`wallpaper/${encodeURIComponent(item.id)}?v=${encodeURIComponent(item.posterVersion||String(item.bytes))}`)} alt=""/><span><strong>{original}</strong><small>{item.width} × {item.height}  {fileSize(item.bytes)}{durationSeconds>0?`  ${Math.floor(durationSeconds/60)}:${String(durationSeconds%60).padStart(2,'0')}`:''}</small></span></div><label className="media-name">素材名称<input ref={input} aria-label="素材名称" aria-describedby="rename-count" autoFocus maxLength={48} value={name} disabled={locked} onChange={event=>{draft.update({...draft.value,name:event.target.value});setError('');}} autoComplete="off" enterKeyHint="done"/></label><p id="rename-count" className="character-count">{name.length}/48</p>{(error||conflict)&&<p className="form-error" role="alert">{conflict?`电视当前名称为“${item.name}”，请核对后保存。`:error}</p>}{!locked&&(conflict||review)&&<button type="button" className="text-action" onClick={()=>{draft.update({...draft.value,original:item.name,revision:client.frame?.revisions.catalog||''});reviewed();}}>已核对，保留输入继续修改</button>}<div className="confirmation-dialog-actions"><button type="button" disabled={locked} onClick={()=>{draft.clear();onCancel();}}>取消</button><button type="submit" className="confirm-button" disabled={blocked||conflict||!name.trim()||name.trim()===original}>{locked?'正在核对保存…':'保存'}</button></div></form></FormDialog>;
}
