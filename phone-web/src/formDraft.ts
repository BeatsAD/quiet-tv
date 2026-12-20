import { useEffect, useRef, useState } from 'react';
import { ApiError, type PhoneClient } from './api';

export type FormDrafts = Map<string, unknown>;

export function useFormDraft<T>(drafts: FormDrafts, key: string, initial: () => T) {
  const [value, setValue] = useState(() => (drafts.get(key) as T | undefined) ?? initial());
  function update(next: T) {
    drafts.set(key, next);
    setValue(next);
  }
  return {value, update, clear: () => drafts.delete(key)};
}

export type RenameProps = {client:PhoneClient;id:string;drafts:FormDrafts;onSaved:()=>void;onCancel:()=>void};

// Both dialogs keep the draft until a receipt or a later connected snapshot confirms the change.
export function useRename(client:PhoneClient,domain:'apps'|'catalog',current:string|undefined,revision:string,onSaved:()=>void) {
  const [saving,setSaving]=useState(false),[pending,setPending]=useState<string|null>(null),[error,setError]=useState(''),[review,setReview]=useState(false);
  const mounted=useRef(true),submitting=useRef(false),finished=useRef(false);
  const field=domain==='apps'?'renameApp':'renameMedia';
  const {connection,receipt}=client.sync;
  const pendingReceipt=receipt.state!=='idle'&&receipt.domain===domain&&receipt.field===field;
  const canConfirm=connection.state==='connected'&&!pendingReceipt;
  const locked=saving||pending!==null&&(pendingReceipt||connection.state==='offline');
  function complete(){
    if(!mounted.current||finished.current)return;
    finished.current=true;
    if(domain==='catalog')setPending(null);
    onSaved();
  }
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  useEffect(()=>{if(pending!==null&&canConfirm&&current===pending)complete();},[pending,canConfirm,current]);
  async function submit(name:string,target:Record<string,string>){
    if(submitting.current||locked||connection.state!=='connected'||review)return;
    submitting.current=true;setSaving(true);setPending(name);setError('');
    try{
      const {operation}=await client.command(domain,field,{...target,name},revision,false);
      if(domain==='apps'?!operation?.persisted:operation?.renamed!==true)throw new Error('名称保存结果待核对');
      await client.refresh();
      complete();
    }catch(problem){
      if(mounted.current){
        if(problem instanceof ApiError&&problem.status<500)setPending(null);
        if(problem instanceof ApiError&&problem.status===409)setReview(true);
        setError(problem instanceof Error?problem.message:domain==='apps'?'名称保存结果待核对':'保存结果待核对');
      }
      await client.refresh();
    }finally{submitting.current=false;if(mounted.current)setSaving(false);}
  }
  function reviewed(){setPending(null);setReview(false);setError('');}
  return {locked,blocked:locked||connection.state!=='connected'||review,error,setError,review,reviewed,submit};
}
