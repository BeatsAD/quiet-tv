export function tabKey(event:React.KeyboardEvent,index:number,count:number,select:(next:number)=>void,wrap=true){
  let next:number;
  switch(event.key){
    case 'Home':next=0;break;
    case 'End':next=count-1;break;
    case 'ArrowRight':next=wrap?(index+1)%count:Math.min(index+1,count-1);break;
    case 'ArrowLeft':next=wrap?(index+count-1)%count:Math.max(index-1,0);break;
    default:return;
  }
  event.preventDefault();
  select(next);
}

export type View = {
  kind: string;
  title: string;
  keys?: string[];
  id?: string;
  message?: string;
  mediaType?: 'image'|'video';
  quickRange?: boolean;
};

const pages = new Set([
  'app', 'desktop-fields', 'app-icons', 'app-icon-batch', 'about', 'daily', 'media', 'media-rotation',
  'about-release', 'about-license', 'quiz-edit', 'quiz-questions', 'quiz-settings', 'screensaver', 'wallpaper',
  'update', 'upload-options', 'weather-component',
]);

export function isPage(view: View) {
  return pages.has(view.kind)||view.kind==='tool';
}

export function viewKey(view?: View) {
  return view ? [view.kind,view.id||view.title,...(view.keys||[])].join(':') : '';
}

function savedPages(trail: View[]) {
  return trail.filter(view=>isPage(view)&&view.kind!=='upload-options').map(view=>{
    const {kind,id,title,mediaType,keys}=view;
    // Titles and messages can contain personal filenames or draft text.
    const folderPage=kind==='tool'&&id?.startsWith('app-folder-');
    const retainKeys=kind==='desktop-fields'||folderPage||kind==='tool'&&['files','file-browser','file-detail','file-preview','backup-detail','backup-download','desktop-switch'].includes(id||'');
    return {kind,id,mediaType,keys:retainKeys?keys:undefined,title:
      kind==='tool'&&['file-detail','input-test'].includes(id||'')?'文件详情':kind==='app'?'应用详情':id==='app-folder-detail'?'应用文件夹':title};
  }).filter(view=>!(view.kind==='tool'&&['input-test','backup-draft'].includes(view.id||'')));
}

export type SettingsHistory = {id: number; parent?: number; tab: number; pages: View[]};

// Keep the existing browser history IDs. Both Tools (4) and General (5) now open General.
const historyTabIds=[0,1,2,3,5,6];

export function readSettingsHistory(state: unknown = history.state): SettingsHistory | undefined {
  const entry=(state as {quietSettings?: SettingsHistory}|null)?.quietSettings;
  if(!entry||!Number.isInteger(entry.id)||!Array.isArray(entry.pages))return;
  const tab=historyTabIds.indexOf(entry.tab===4?5:entry.tab);
  if(tab<0)return;
  return {...entry,tab,pages:entry.pages.filter(view=>view&&typeof view.kind==='string'&&typeof view.title==='string'&&isPage(view))};
}

export function writeSettingsHistory(id:number,parent:number|undefined,tab:number,trail:View[],replace=false){
  const entry:SettingsHistory={id,parent,tab,pages:savedPages(trail)};
  const state={...history.state,quietSettings:{...entry,tab:historyTabIds[tab]}};
  if(replace)history.replaceState(state,'');
  else history.pushState(state,'');
  return entry;
}

export function lastPage(trail:View[]) {
  for(let i=trail.length-1;i>=0;i--)if(isPage(trail[i]))return trail[i];
}
