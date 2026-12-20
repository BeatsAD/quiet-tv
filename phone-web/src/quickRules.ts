export const QUICK_BUTTON_LIMIT=8;
export const QUICK_RANGE_LIMIT=2;
export const QUICK_SETTINGS='desktopSettings';
export const FOLDER_SHORTCUT='appFolder';
export const isFolderShortcut=(id:string)=>/^quiet:folder:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(id);
export const shortcutKind=(id:string)=>isFolderShortcut(id)?FOLDER_SHORTCUT:id;
export function shortcutAlreadyAdded(ids:string[],id:string,replace=''){
  if(shortcutKind(id)!==FOLDER_SHORTCUT)return ids.includes(id);
  return ids.some(current=>isFolderShortcut(current)&&(current!==replace||current===id));
}
export const QUICK_RANGES=['brightness','volume','homeBlur','dockScale','dockMagnification'];
export const isQuickRange=(id:string)=>QUICK_RANGES.includes(id);
export const quickButtonCount=(ids:string[])=>ids.filter(id=>!isQuickRange(id)&&id!==QUICK_SETTINGS).length;
export function quickButtons(ids:string[]){const buttons=ids.filter(id=>!isQuickRange(id));if(!buttons.includes(QUICK_SETTINGS))buttons.unshift(QUICK_SETTINGS);return buttons;}
export const quickOverflow=(ids:string[])=>quickButtons(ids).filter(id=>id!==QUICK_SETTINGS).slice(QUICK_BUTTON_LIMIT);
export const canAddQuick=(ids:string[],id:string,replace='')=>{
  if(replace&&(!ids.includes(replace)||replace===QUICK_SETTINGS))return false;
  if(id===QUICK_SETTINGS||shortcutAlreadyAdded(ids,id,replace))return false;
  return isQuickRange(id)?quickRanges(ids).length-(isQuickRange(replace)?1:0)<QUICK_RANGE_LIMIT
    :quickButtonCount(ids)-(replace&&!isQuickRange(replace)?1:0)<QUICK_BUTTON_LIMIT;
};

export const quickRanges=(ids:string[])=>ids.filter(isQuickRange);
export const quickChangeAllowed=(before:string[],next:string[])=>quickButtonCount(next)<=QUICK_BUTTON_LIMIT
  &&(quickRanges(next).length<=QUICK_RANGE_LIMIT||quickRanges(next).every(id=>before.includes(id)));
export const quickOrder=(ids:string[])=>[...quickButtons(ids),...quickRanges(ids)];
export type QuickDraft={ids:string[];revision:string;generation:string;submitted:boolean};
export const quickDraftConflict=(draft:QuickDraft|null,revision:string,generation:string)=>!!draft&&(draft.revision!==revision||draft.generation!==generation);
