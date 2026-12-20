import { useEffect, useId, useLayoutEffect, useRef, useState, type CSSProperties, type KeyboardEvent } from 'react';
import { Icon } from './icons';

export function usePopupMenu(disabled=false){
  const [open,setOpen]=useState(false),id=useId();
  const root=useRef<HTMLDivElement>(null),trigger=useRef<HTMLButtonElement>(null),menu=useRef<HTMLDivElement>(null);
  useEffect(()=>{
    if(disabled){if(open)setOpen(false);return;}
    if(!open)return;
    const outside=(event:PointerEvent)=>{if(!root.current?.contains(event.target as Node))setOpen(false);};
    document.addEventListener('pointerdown',outside);
    return ()=>document.removeEventListener('pointerdown',outside);
  },[open,disabled]);
  function close(){
    setOpen(false);
    trigger.current?.focus({preventScroll:true});
  }
  function onBlur(event:React.FocusEvent<HTMLDivElement>){
    if(event.relatedTarget&&!event.currentTarget.contains(event.relatedTarget))setOpen(false);
  }
  return {open,setOpen,id,root,trigger,menu,close,onBlur};
}

export function AppFilterMenu({options,value,onChange,title='应用筛选',disabled=false,preview=false}:{
  options:string[];value:number;onChange:(value:number)=>void;title?:string;disabled?:boolean;preview?:boolean;
}){
  const {open,setOpen,id,root,trigger,menu,close,onBlur}=usePopupMenu(disabled);
  const label=options[value];
  const longest=Math.max(...options.map(option=>Array.from(option).reduce((sum,ch)=>sum+(/[\x00-\x7f]/.test(ch)?0.6:1),0)));

  useLayoutEffect(()=>{
    if(open)menu.current?.querySelector<HTMLButtonElement>('[aria-checked=true]')?.focus({preventScroll:preview});
  },[open]);
  useEffect(()=>{
    if(!open||!preview)return;
    const escape=(event:globalThis.KeyboardEvent)=>{if(event.key==='Escape'){event.preventDefault();close();}};
    document.addEventListener('keydown',escape);
    return ()=>document.removeEventListener('keydown',escape);
  },[open,preview]);

  function navigate(event:KeyboardEvent<HTMLDivElement>){
    if(event.key==='Tab'){if(preview)setOpen(false);else close();return;}
    if(event.key==='Escape'&&!preview){event.preventDefault();close();return;}
    const items=Array.from(menu.current?.querySelectorAll('button')||[]);
    const index=items.indexOf(document.activeElement as HTMLButtonElement);
    const last=items.length-1;
    switch(event.key){
      case 'ArrowDown':event.preventDefault();items[(index+1)%items.length]?.focus();break;
      case 'ArrowUp':event.preventDefault();items[index<=0?last:index-1]?.focus();break;
      case 'Home':event.preventDefault();items[0]?.focus();break;
      case 'End':event.preventDefault();items[last]?.focus();break;
    }
  }

  return <div ref={root} className={preview?'preview-selector':'app-toolbar-field app-toolbar-filter'} data-open={preview?undefined:open}
    style={preview?undefined:{'--app-filter-characters':longest} as CSSProperties} onBlur={preview?undefined:onBlur}>
    <button ref={trigger} type="button" className={preview?undefined:'app-filter-trigger'} disabled={disabled} aria-label={`${title}：${label}`}
      aria-haspopup="menu" aria-expanded={open&&!disabled} aria-controls={open&&!disabled?id:undefined}
      onClick={()=>setOpen(!open)} onKeyDown={event=>{
        if(event.key==='ArrowDown'||event.key==='ArrowUp'){event.preventDefault();setOpen(true);}
      }}>
      {preview?label:<span>{label}</span>}<Icon name="ChevronDownIcon"/>
    </button>
    {open&&!disabled&&<div ref={menu} id={id} className={preview?'preview-menu':'app-filter-menu'} role="menu" aria-label={title} onKeyDown={navigate}>
      {options.map((option,index)=><button key={index} type="button" role="menuitemradio" tabIndex={-1}
        aria-checked={value===index} onClick={()=>{onChange(index);close();}}>
        <span>{option}</span>{value===index&&<Icon name="CheckIcon"/>}
      </button>)}
    </div>}
  </div>;
}
