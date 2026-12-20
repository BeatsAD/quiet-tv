import { HolidayEntry, HolidayDesktop, HolidayPreview, HolidayBuiltins, MyHolidays, HolidayEditor, type HolidayState } from './HolidaySettings';
import { DownloadAll, MediaPackRow } from './MediaPacks';
import { MediaRotation } from './MediaRotation';
import { SaverContentPicker, saverArtworkName } from './SaverLibrary';
import { AppFolderSettings, folderState } from './AppFolderSettings';
import { tabKey, isPage, lastPage, readSettingsHistory, viewKey, writeSettingsHistory, type View } from './settingsNavigation';
import type { FormDrafts } from './formDraft';
import { MovieWallSettings, MovieWallSourceSettings, movieSourceTitles, movieWall } from './MovieWallSettings';
import { wallpaperWallGrid, wallpaperWallIds } from './WallpaperWall';
import { mediaRenameTarget, staticWallpaperAccept, wallpaperAccept } from './media';
import { BootAds, bootAdsLabel } from './BootAds';
import { PowerTimer } from './PowerTimer';
import { ChildBalance, ChildTime, childTimeDraft, childTimeRule, childUsage, type ChildTimeDraft } from './ChildTime';
import { UpdateSettings } from './UpdateSettings';
import { saverClockLayout } from './SaverClock';
import { clearConnectionRoute, clearLegacyConnectionKey, connectionRoute, copyConnectionAddress } from './connection';
import { AdbStatus } from './AdbManagement';
import { useOperationFeedback } from './OperationFeedback';
import { taskNotice } from './operationResults';
import { DesktopSwitch, DesktopManagementStatus } from './DesktopSwitch';
import { TopShelfSupport } from './TopShelfSupport';
import { StaticWeatherDownload, WeatherComponentRow, WeatherComponent, weatherComponent, preferredWeatherComponent, weatherComponentTitle, weatherComponents } from './Components';
import { IconLibrary } from './IconLibrary';
import { desktopIconShape, type IconCatalog } from './IconLibraryPicker';
import { MediaRename } from './MediaRename';
import { RotationInterval, rotationLabel } from './RotationInterval';
import { AppRename, appRenameTarget } from './AppRename';
import { QuizSettingsForm, QuizQuestions, QuizQuestionEditor, ChildRestPicker, quizDraft as newQuizDraft, type QuizDraft } from './ChildQuiz';
import { WallpaperUpload } from './WallpaperUpload';
import { useCallback, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState } from 'react';
import { PhoneClient, ApiError, UploadError, type Value, type App as TvApp, type Media, newId } from './api';
import { EmptyState, Group, Icon, Row, Setting, SettingStatus, type StatusTone, ChoiceField, ChoiceList, Sheet, ConfirmDialog, FormDialog, ResourceImageRefresh, fileSize, ResourceImage, SwitchRow, AppImage, quickGlyph, ParentPinInput } from './widgets';
import { Preview, SaverPreview, BackgroundPreviews, PreviewPagePicker, pinnedEntries, dockEntries, dockGeometry } from './preview';
import { clearResourceImages } from './ResourceImageCache';
import { CoverCrop } from './CoverCrop';
import { AppActionConfirmation, applicationActionTitle, type ApplicationConfirmation } from './AppActionConfirmation';
import { QuickSort } from './QuickSort';
import { ManagedAppList } from './ManagedAppList';
import { ManagedAppDetail } from './ManagedAppDetail';
import { AppFilterMenu } from './AppFilterMenu';
import { canAddQuick, FOLDER_SHORTCUT, isFolderShortcut, shortcutAlreadyAdded, shortcutKind, QUICK_BUTTON_LIMIT, QUICK_RANGE_LIMIT, quickChangeAllowed, QUICK_SETTINGS, quickButtonCount, quickButtons, quickOverflow, quickRanges, quickOrder, isQuickRange, quickDraftConflict, type QuickDraft } from './quickRules';
import { QuickIcon, quickSoundOn, type QuickIcons, type QuickItem } from './QuickPreview';
import { DailyWallpaperDetails } from './DailyWallpaperDetails';
import { DailyWallpaperSource, dailySourceTitle } from './DailyWallpaperSource';
import { TaskResult } from './TaskResult';
import { BackupSettingsStatus, ToolBody, WeatherSettings } from './Tools';
import { FILE_TRANSFER_TITLE, FileDetail, FileTransfer, fileSource, type FileSource } from './FileTransfer';
import { visibleTasks, taskHasAction, taskNeedsAttention, timerSummary, missingSettings, fieldPresentation, desktopFieldIcons, hasSavedSourceMenu } from './presentation';
import { useContentMotion, usePageMotion, type PageDirection } from './motion';
import { AboutSettings, type AboutTab } from './AboutSettings';
const tabs=['桌面显示','快捷控制','应用与图标','儿童模式','通用设置','更新与帮助'];
const childTab=3,generalTab=4,helpTab=5;
const desktopCategories=[
  ['home','外观与声音'],['apps','应用布局'],['wallpaper','屏保和壁纸'],
] as const;
type DesktopCategory=typeof desktopCategories[number][0];
type DesktopSection='info'|'buttons'|'dock'|'second';
const defaultDesktopCategory=desktopCategories[0][0];
const timeDateFields=['timeDisplay','dateDisplay'];
const desktopLabels:Record<string,string>={
  glassStyle:'玻璃效果',globalGlass:'玻璃效果',dockGlass:'玻璃效果',appFocusStyle:'焦点样式',
  homeApps:'显示应用栏',dockLimit:'应用数量',appNames:'应用名称',dockScale:'应用栏大小',dockBackground:'应用栏背景',
  secondNames:'显示应用名称',secondHideHomeApps:'不重复显示首屏应用',
};

function positionTabIndicator(carousel:HTMLElement|null|undefined){
  const active=carousel?.querySelector<HTMLElement>('[aria-selected=true]');
  const indicator=carousel?.querySelector<HTMLElement>('.tab-indicator');
  if(!carousel||!active||!indicator)return;
  const area=carousel.getBoundingClientRect(),button=active.getBoundingClientRect();
  const start=area.left+carousel.clientLeft,end=start+carousel.clientWidth;
  indicator.style.setProperty('--tab-left',`${active.offsetLeft}px`);
  indicator.style.setProperty('--tab-width',`${button.width}px`);
  indicator.style.setProperty('--tab-ready','1');
  if(button.left<start)carousel.scrollLeft+=button.left-start;
  else if(button.right>end)carousel.scrollLeft+=button.right-end;
}
const home=['homeBrightness','homeBlur','homeBlurMode','homeFade'],second=['secondBrightness','secondBlur','secondFade'];
const dockFields=['dockScale','dockBackground','dockMagnify','dockMagnification'];
const BUILTIN_WALLPAPER='yosemite-valley';
const BLACK_BACKGROUND:Media={id:'blank',name:'纯黑背景',width:0,height:0,bytes:0,durationMs:0,video:false};
type Theme='system'|'light'|'dark';
const themeLabels:Record<Theme,string>={system:'跟随系统',light:'浅色',dark:'深色'};
const shortForms=new Set(['text']);
const confirmViews=new Set(['static-weather','quick-reset','tool-confirm','app-confirm','remove-media']);
const syncLabels={synced:'已同步',saving:'正在保存',checking:'结果未确认',offline:'正在重连',failed:'保存未完成',conflict:'设置有冲突',ended:'连接已结束'};
export function App(){
  const feedback=useOperationFeedback();
  const [theme,setTheme]=useState<Theme>(()=>{
    try{const value=localStorage.getItem('quiettv-phone-theme');if(value==='light'||value==='dark')return value;}catch{}
    return 'system';
  }),[systemLight,setSystemLight]=useState(()=>matchMedia('(prefers-color-scheme: light)').matches);
  useEffect(()=>{
    const preference=matchMedia('(prefers-color-scheme: light)');
    const change=()=>setSystemLight(preference.matches);
    preference.addEventListener('change',change);
    return()=>preference.removeEventListener('change',change);
  },[]);
  const light=theme==='light'||theme==='system'&&systemLight;
  function chooseTheme(value:Theme){
    setTheme(value);
    try{localStorage.setItem('quiettv-phone-theme',value);}catch{}
    back();
  }
  const client=useMemo(()=>new PhoneClient(),[]),[,redraw]=useReducer(n=>n+1,0);
  const [pairingCode,setPairingCode]=useState(''),[pairingBusy,setPairingBusy]=useState(false),[pairingError,setPairingError]=useState('');
  const autoPairCode=useRef((()=>{const m=window.location.hash.match(/^#pair=([0-9]{8})$/);if(m){window.history.replaceState(null,'',window.location.pathname+window.location.search);return m[1];}return '';})());
  const [quickDraft,setQuickDraft]=useState<QuickDraft|null>(null),[quickSaving,setQuickSaving]=useState(false),[quickError,setQuickError]=useState('');
  const [timeDraft,setTimeDraft]=useState<ChildTimeDraft|null>(null);
  const [updateLink,setUpdateLink]=useState(()=>connectionRoute().get('tool')==='update');
  const [selectedChild,setSelectedChild]=useState(''),appsRequested=useRef(false);
  const [quizDraftValue,setQuizDraftValue]=useState<QuizDraft|null>(null),[quizSelected,setQuizSelected]=useState<string[]>([]);
  const [appFilter,setAppFilter]=useState(0),[appQuery,setAppQuery]=useState(''),[pin,setPin]=useState(''),[newPin,setNewPin]=useState(''),[confirmPin,setConfirmPin]=useState(''),[recovery,setRecovery]=useState('');
  const [removeMedia,setRemoveMedia]=useState<Media|null>(null);
  const [appConfirmation,setAppConfirmation]=useState<ApplicationConfirmation|null>(null);
  const [appRenameLink,setAppRenameLink]=useState(()=>appRenameTarget(connectionRoute()));
  const [childLink,setChildLink]=useState(()=>connectionRoute().get('tab')==='child');
  const [filesLink,setFilesLink]=useState(()=>connectionRoute().get('tool')==='files'),consumedFileOffer=useRef('');
  const [initialHistory]=useState(()=>connectionRoute().size?undefined:readSettingsHistory());
  const [page,setPage]=useState(()=>initialHistory?.pages.some(item=>item.kind==='desktop-fields'&&item.keys?.includes('secondBlur'))?'second':'home');
  const [tab,setTab]=useState(childLink?childTab:initialHistory?.tab??0),[trail,setTrail]=useState<View[]>(initialHistory?.pages??[]),[text,setText]=useState(''),[error,setError]=useState(''),[busy,setBusy]=useState(false),[notice,setNotice]=useState(''),[noticePersistent,setNoticePersistent]=useState(false),[slow,setSlow]=useState(false);
  const [desktopRefreshing,setDesktopRefreshing]=useState(false),[desktopPreviewVersion,setDesktopPreviewVersion]=useState(0);
  const viewEpoch=useRef(0),tabDirection=useRef(1),sheetDirection=useRef(1),content=useRef<HTMLFieldSetElement>(null),closeEpoch=useRef(-1);
  const [closing,setClosing]=useState(false);
  const header=useRef<HTMLElement>(null),preview=useRef<HTMLElement>(null),footer=useRef<HTMLElement>(null),root=useRef<HTMLDivElement>(null),scroll=useRef<HTMLDivElement>(null),drafts=useRef<Record<string,string>>({});
  const forms=useRef<FormDrafts>(new Map()), textBaseline=useRef(new Map<string,string>()), pageHeading=useRef<HTMLHeadingElement>(null);
  const nav=useRef({tab,trail,entry:initialHistory}),navId=useRef(initialHistory?.id??0);
  const routes=useRef(new Map<number,{tab:number;trail:View[]}>());
  const locations=useRef(new Map<string,{top:number;focus?:{label:string;tag:string}}>());
  const renderedLocation=useRef(''),restoreLocation=useRef(false), replaceParentRoute=useRef(false);
  const parentContinuation=useRef<{run:()=>void|Promise<boolean>;generation:string|undefined}|null>(null);
  const [requestedQuiz,setRequestedQuiz]=useState('');
  const [restartApp,setRestartApp]=useState('');
  const [quizTimedOut,setQuizTimedOut]=useState(false);
  const fileInput=useRef<HTMLInputElement>(null),fileIntent=useRef({kind:'wallpaper',target:''}),cancelUpload=useRef<(()=>Promise<void>)|null>(null);
  const [upload,setUpload]=useState<{name:string;percent:number;message:string;context:string}|null>(null),[file,setFile]=useState<File|null>(null),[dismissedTasks,setDismissedTasks]=useState<string[]>([]);
  const [uploadActionsHost,setUploadActionsHost]=useState<HTMLDivElement|null>(null);
  const [pageActionsHost,setPageActionsHost]=useState<HTMLDivElement|null>(null);
  const [movieWallFooterHost,setMovieWallFooterHost]=useState<HTMLDivElement|null>(null);
  const [desktopCategory,setDesktopSelection]=useState<DesktopCategory>(()=>
    initialHistory?.pages.some(item=>['wallpaper','screensaver','media','media-rotation','daily','weather-component'].includes(item.kind)
      ||item.kind==='desktop-fields')?'wallpaper':defaultDesktopCategory);
  const [wallpaperFiles,setWallpaperFiles]=useState<File[]>([]),[uploadSelection,setUploadSelection]=useState(0), wallpaperTarget=useRef(''),operationTasks=useRef<Record<string,string[]>>({});
  const [renameLink,setRenameLink]=useState(()=>mediaRenameTarget(connectionRoute()));
  const view=trail.at(-1),sync=client.sync,metadata=client.metadata,v=client.values();
  const appFolders=folderState(client);
  const receipt=sync.receipt,checking=receipt.state==='checking',offline=sync.connection.state==='offline',ended=sync.connection.state==='ended';
  const reconnecting=client.reconnecting,canWrite=sync.connection.state==='connected'&&!checking&&!client.restoring;
  const hasConflicts=sync.drafts.some(draft=>draft.state==='conflict'),hasRejections=sync.drafts.some(draft=>draft.state==='rejected');
  const reviewSync=ended||offline||checking||hasConflicts||hasRejections||!!client.endedOperation;
  const syncStatus=reconnecting?'offline':ended?'ended':checking?'checking':offline?'offline':hasConflicts?'conflict':hasRejections||client.endedOperation?'failed':sync.saving?'saving':'synced';
  const syncMessages=reconnecting?['正在连接电视…']:ended?[sync.connection.message||syncLabels.ended]:[
    ...(offline?[sync.connection.message||syncLabels.offline]:[]),
    ...(checking?[`${metadata?.fields[receipt.field]?.title||'上次操作'}结果未确认`]:[]),
    ...(hasConflicts?['有设置已在电视上更改，手机输入已保留']:[]),
    ...(hasRejections?['部分手机输入保存未完成']:[]),
    ...(client.endedOperation?['上次操作结果未确认。请查看电视当前状态。']:[]),
  ];
  useEffect(()=>{if(appConfirmation&&!trail.some(item=>item.kind==='app'&&item.id===appConfirmation.app.id))setAppConfirmation(null);},[appConfirmation,trail]);
  const quickServer=(client.frame?.domains.quick?.quickControls||[]) as string[],quickRevision=client.frame?.revisions.quick||'',quickGeneration=client.frame?.generation||'';
  const quickReceipt=receipt.state!=='idle'&&receipt.domain==='quick'&&receipt.field==='quickControls';
  const quickConflict=quickDraftConflict(quickDraft,quickRevision,quickGeneration),quickWaiting=quickSaving||!!quickDraft?.submitted&&(quickReceipt||offline);
  const canConfirmQuick=sync.connection.state==='connected'&&!quickReceipt;
  useEffect(()=>{if(quickDraft?.submitted&&canConfirmQuick&&quickServer.join()===quickDraft.ids.join()){setQuickDraft(null);setQuickError('');}},[quickDraft,canConfirmQuick,quickRevision,quickServer.join()]);
  const dismissTask=useCallback((id:string)=>setDismissedTasks(previous=>previous.includes(id)?previous:[...previous,id]),[]);
  useEffect(()=>{if(!notice||noticePersistent)return;const timer=setTimeout(()=>setNotice(''),3000);return()=>clearTimeout(timer);},[notice,noticePersistent]);
  useEffect(()=>{if(notice&&!noticePersistent)feedback({kind:'info',title:notice});},[notice,noticePersistent,feedback]);
  useEffect(()=>{if(noticePersistent&&view?.id==='management'&&client.frame?.domains.management?.connected)setNotice('');},[noticePersistent,view?.id,client.frame?.domains.management?.connected]);
  useContentMotion(content,tab,tabDirection.current);

  useEffect(()=>{client.onOperation=feedback;const off=client.subscribe(redraw);client.start();return()=>{client.onOperation=undefined;off();client.stop();clearResourceImages(client.base.href);};},[client,feedback]);
  useEffect(()=>{if(client.status==='ended')clearResourceImages(client.base.href);},[client,client.status]);
  useEffect(()=>{setSlow(false);if(!sync.saving)return;const timer=setTimeout(()=>setSlow(true),800);return()=>clearTimeout(timer);},[sync.saving]);
  const pageView=lastPage(trail);
  const showDesktopTabs=tab===0&&!pageView;
  const previewOnPage=tab===0&&(!pageView||['screensaver','desktop-fields','wallpaper'].includes(pageView.kind));
  const pairedPreview=showDesktopTabs&&desktopCategory==='wallpaper'&&!!metadata?.fields.idle;
  const saverPreviewOnPage=pageView?.kind==='screensaver';
  const pageLocation=`${tab}:${viewKey(pageView)}`;
  useLayoutEffect(()=>{
    const node=root.current;
    if(!node)return;
    const measure=()=>{
      node.style.setProperty('--header-height',`${header.current?.offsetHeight||0}px`);
      node.style.setProperty('--preview-height',`${preview.current?.offsetHeight||0}px`);
      node.style.setProperty('--footer-height',`${footer.current?.offsetHeight||0}px`);
      positionTabIndicator(preview.current?.querySelector<HTMLElement>('.desktop-category-tabs'));
    };
    const observer=new ResizeObserver(measure);
    if(header.current)observer.observe(header.current);
    if(preview.current)observer.observe(preview.current);
    if(footer.current)observer.observe(footer.current);
    measure();
    return()=>observer.disconnect();
  },[pageLocation,!!metadata,uploadActionsHost,pageActionsHost]);
  useLayoutEffect(()=>{
    const node=scroll.current;if(!node)return;
    renderedLocation.current=pageLocation;
    const location=locations.current.get(pageLocation);
    node.scrollTop=location?.top||0;
    if(restoreLocation.current&&location?.focus){
      const {tag,label}=location.focus;
      const candidates=[...node.querySelectorAll<HTMLElement>(tag),...(footer.current?.querySelectorAll<HTMLElement>(tag)??[])];
      const trigger=candidates.find(item=>(item.getAttribute('aria-label')||item.textContent?.trim())===label);
      (trigger||pageHeading.current)?.focus({preventScroll:true});
    }else if(pageView&&view===pageView)pageHeading.current?.focus({preventScroll:true});
    restoreLocation.current=false;
  },[pageLocation,viewKey(view),!!metadata]);
  const animatePage=usePageMotion(root,pageLocation);
  useLayoutEffect(()=>{
    positionTabIndicator(header.current?.querySelector<HTMLElement>('.main-tab-carousel'));
  },[tab,!!metadata,!!pageView]);
  useLayoutEffect(()=>{
    positionTabIndicator(preview.current?.querySelector<HTMLElement>('.desktop-category-tabs'));
  },[showDesktopTabs,desktopCategory,!!metadata]);
  useEffect(()=>{if(tab!==2||!canWrite||!client.frame||v.appsLoaded||appsRequested.current)return;appsRequested.current=true;void perform('apps','refresh',true,false);},[tab,client,!!client.frame,v.appsLoaded,canWrite]);
  const hydrated=useRef(false);
  useEffect(()=>{
    if(!metadata||hydrated.current)return;
    hydrated.current=true;
    if(initialHistory?.pages.length)showRoute(initialHistory.tab,initialHistory.pages);
  },[!!metadata]);
  useEffect(()=>{setPin('');setNewPin('');setConfirmPin('');if(view?.kind!=='recovery-code')setRecovery('');},[view?.kind,view?.id]);
  useEffect(()=>{
    const read=()=>{
      clearLegacyConnectionKey();
      const params=connectionRoute();
      setRenameLink(mediaRenameTarget(params));setAppRenameLink(appRenameTarget(params));
      setChildLink(params.get('tab')==='child');setFilesLink(params.get('tool')==='files');
    };
    read();window.addEventListener('hashchange',read);return()=>window.removeEventListener('hashchange',read);
  },[]);
  useEffect(()=>{if(!childLink||!metadata||view||upload||closing)return;directRoute(childTab,[]);setChildLink(false);},[childLink,metadata,view,upload,closing]);
  useEffect(()=>{
    if(!metadata||client.status!=='connected'||upload||closing)return;
    const id=String(v.offeredFile||''),key=id?`${id}:${v.fileOfferVersion}`:'',entry=((v.receivedFiles||[]) as {id:string;name:string}[]).find(item=>item.id===id),offered=!!entry&&key!==consumedFileOffer.current;
    if(!filesLink&&!offered)return;
    if(view&&!['files','file-browser','file-detail','file-preview'].includes(view.id||'')){setNotice('电视已准备文件，请先关闭当前页面');return;}
    setFilesLink(false);
    const files:View={kind:'tool',id:'files',title:FILE_TRANSFER_TITLE};
    directRoute(generalTab,offered?[files,{kind:'tool',id:'file-detail',title:entry!.name,keys:[id,'received']}]:[files]);if(offered)consumedFileOffer.current=key;
  },[filesLink,metadata,client.status,v.offeredFile,v.fileOfferVersion,v.receivedFiles,upload,closing,view]);
  useEffect(()=>{
    if(!renameLink||!metadata||client.status!=='connected'||upload||closing)return;
    if(view){setNotice('请先关闭当前浮窗，再编辑扫码指定的素材');return;}
    const saver=renameLink.source==='screensaver',item=metadata.wallpapers.find(item=>item.id===renameLink.id);
    setRenameLink(null);
    const library:View={kind:'media',title:saver?'屏保素材':'壁纸素材',id:saver?'screensaver':undefined,mediaType:item?.video||item?.kind==='video'?'video':'image'};
    const route:View[]=[saver?{kind:'screensaver',title:'屏保样式'}:{kind:'wallpaper',title:'桌面壁纸'},library];
    setDesktopSelection('wallpaper');
    directRoute(0,item?.canRename?[...route,{kind:'media-rename',title:'重命名',id:item.id}]:route);
    if(!item?.canRename)setError('素材已移除或不支持改名，请重新选择');
  },[renameLink,metadata,client.status,upload,closing,view]);
  useEffect(()=>{
    if(!appRenameLink||!metadata||client.status!=='connected'||upload||closing)return;
    if(!v.appsLoaded){if(nav.current.tab!==2)navigate(2,[],true);return;}
    if(view){setNotice('请先关闭当前浮窗，再编辑扫码指定的应用');return;}
    const target=(metadata.apps as TvApp[]|undefined)?.find(app=>app.id===appRenameLink);
    setAppRenameLink(null);
    directRoute(2,target?.canRename?[{kind:'app',title:target.name,id:target.id},{kind:'app-rename',title:'重命名应用',id:target.id}]:[]);if(!target?.canRename)setError('应用已移除或不支持重命名，请重新选择');
  },[appRenameLink,metadata,client.status,upload,closing,view,v.appsLoaded]);
  useEffect(()=>{
    if(!updateLink||!metadata||client.status!=='connected'||view)return;
    setUpdateLink(false);directRoute(helpTab,[{kind:'update',title:'软件更新'}]);
  },[updateLink,metadata,client.status,view]);
  function televisionText(item:View){
    return String(client.value(item.id!)||'');
  }
  function clearText(item:View){
    const id=item.id!;
    delete drafts.current[id];
    textBaseline.current.delete(id);
  }
  function textEditor(item:View){
    const greeting=item.id==='greeting',id=item.id!;
    const limit=greeting?8:metadata?.fields[id]?.maxLength||80;
    const original=textBaseline.current.get(id),current=televisionText(item);
    const changed=original!==undefined&&original!==current,field=metadata?.fields[id];
    return <form onSubmit={async event=>{
      event.preventDefault();
      if(!canWrite||changed||text.length>limit)return;
      const epoch=viewEpoch.current;
      const saved=field&&await perform(field.domain,id,text);
      if(saved){clearText(item);if(epoch===viewEpoch.current)back();}
    }}>
      <label className="quiet-sr-only" htmlFor="edit-text">{item.title}</label>
      <textarea id="edit-text" aria-describedby={greeting?'greeting-count':undefined} rows={3}
        maxLength={limit} value={text} onChange={event=>{setText(event.target.value);drafts.current[id]=event.target.value;}}/>
      {greeting&&<p id="greeting-count" className="character-count">{text.length}/{limit}</p>}
      {changed&&<div className="form-error" role="status">
        <p>电视当前内容  {current||'空'}</p>
        <button type="button" className="text-action" onClick={()=>{textBaseline.current.set(id,current);redraw();}}>已核对，保留手机输入</button>
      </div>}
      <div className="confirmation-dialog-actions">
        <button type="button" disabled={busy} onClick={()=>{clearText(item);back();}}>取消</button>
        <button className="confirm-button" type="submit" disabled={busy||!canWrite||changed||text.length>limit}>保存</button>
      </div>
    </form>;
  }
  function rememberLocation(){
    const {tab,trail}=nav.current,node=scroll.current;
    const key=`${tab}:${viewKey(lastPage(trail))}`;
    if(!node||renderedLocation.current!==key)return;
    const active=document.activeElement;
    if(active instanceof HTMLElement&&(node.contains(active)||footer.current?.contains(active))){
      locations.current.set(key,{top:node.scrollTop,focus:{tag:active.tagName,label:active.getAttribute('aria-label')||active.textContent?.trim()||''}});
    }else locations.current.set(key,{...locations.current.get(key),top:node.scrollTop});
  }
  function showRoute(index:number,next:View[],direction:PageDirection|null=null){
    const previousPage=lastPage(nav.current.trail),nextPage=lastPage(next);
    if(index!==childTab&&nav.current.tab===childTab)client.endChildManagement();
    const pageChanged=nav.current.tab===index&&viewKey(previousPage)!==viewKey(nextPage)&&
      !(previousPage?.kind==='about'&&nextPage?.kind==='about');
    tabDirection.current=index>=nav.current.tab?1:-1;
    nav.current={...nav.current,tab:index,trail:next};
    const epoch=++viewEpoch.current;
    animatePage(pageChanged?direction:null,()=>{
      if(epoch!==viewEpoch.current)return;
      setClosing(false);setError('');setNotice('');
      const target=next.at(-1);
      if(target?.kind==='child-time')setTimeDraft((forms.current.get('time:'+target.id) as ChildTimeDraft|undefined)??childTimeDraft(childTimeRule(childSchedule(target.id!))));
      if(target?.kind==='quiz-settings')setQuizDraftValue((forms.current.get('quiz:'+String(target.id||'')) as QuizDraft|undefined)??newQuizDraft(client,target.id));
      if(target?.kind==='quiz-questions')setQuizSelected((forms.current.get('quiz-selection') as string[]|undefined)??((client.values().selectedCustomIds||[]) as string[]));
      if(target?.kind==='text'){
        const baseline=televisionText(target),id=target.id!;
        if(drafts.current[id]===undefined)textBaseline.current.set(id,baseline);
        setText(drafts.current[id]??baseline);
      }
      setTab(index);setTrail(next);
    });
  }
  function navigate(index:number,next:View[],replace=false,direction:PageDirection|null='push'){
    rememberLocation();
    const current=nav.current.entry;
    const id=replace&&current?current.id:++navId.current;
    nav.current.entry=writeSettingsHistory(id,replace?current?.parent:current?.id,index,next,replace||!current);
    routes.current.set(id,{tab:index,trail:next});
    showRoute(index,next,direction);
  }
  function directRoute(index:number,next:View[]){
    clearConnectionRoute();
    navigate(index,[],true,null);
    for(let i=1;i<=next.length;i++)navigate(index,next.slice(0,i),false,null);
  }
  useEffect(()=>{
    if(!nav.current.entry){
      nav.current.entry=writeSettingsHistory(++navId.current,undefined,nav.current.tab,nav.current.trail,true);
      routes.current.set(nav.current.entry.id,{tab:nav.current.tab,trail:nav.current.trail});
    }
    navId.current=Math.max(navId.current,Date.now());
    function restoreRoute(event:PopStateEvent){
      const entry=readSettingsHistory(event.state);if(!entry)return;
      rememberLocation();
      const old=nav.current.entry;
      if(old){
        const route=routes.current.get(old.id);
        if(route&&route.trail.some(item=>!isPage(item)))routes.current.delete(old.id);
      }
      const route=routes.current.get(entry.id), next=route?.trail??entry.pages;
      parentContinuation.current=null;
      if(next.at(-1)?.kind!=='app-confirm')setAppConfirmation(null);
      if(next.at(-1)?.kind!=='remove-media')setRemoveMedia(null);
      setPin('');setNewPin('');setConfirmPin('');setRecovery('');
      nav.current.entry=entry;
      navId.current=Math.max(navId.current,entry.id);
      restoreLocation.current=true;sheetDirection.current=-1;
      const direction=event.hasUAVisualTransition||!old||entry.id===old.id?null:entry.id<old.id?'pop':'push';
      showRoute(entry.tab,next,direction);
    }
    window.addEventListener('popstate',restoreRoute);
    return()=>window.removeEventListener('popstate',restoreRoute);
  },[]);
  function changeTab(index:number){
    if(closing||index===nav.current.tab&&!nav.current.trail.length)return;
    navigate(index,[]);
  }
  function selectDesktopCategory(category:DesktopCategory){
    if(category===desktopCategory)return;
    setDesktopSelection(category);
    setDesktopSection(category==='apps'?'dock':null);
    setHolidayExpanded(false);
    setPage('home');
    if(scroll.current)scroll.current.scrollTop=0;
  }
  function open(next:View,nested=false){
    if(next.kind==='tool'&&(next.id==='guard'||next.id==='desktop-switch')&&!next.keys?.length)next={...next,title:'桌面管理'};
    if(next.kind==='media'&&!next.mediaType){const item=metadata?.wallpapers.find(item=>item.id===client.value(next.id==='screensaver'?'saverMedia':'wallpaper'));next={...next,mediaType:item?.video||item?.kind==='video'?'video':'image'};}
    if(next.kind==='sync')void client.refresh();
    if(next.kind==='desktop-fields'||next.kind==='dock-style')setPage('home');
    const replaceParent=replaceParentRoute.current;
    const current=replaceParent?nav.current.trail.slice(0,-1):nav.current.trail;
    sheetDirection.current=1;
    navigate(nav.current.tab,nested?[...current,next]:[next],replaceParent||!nested&&current.length>0);
  }
  function back(){
    const {entry,tab,trail}=nav.current;
    if(entry?.parent!==undefined){history.back();return;}
    restoreLocation.current=true;sheetDirection.current=-1;
    navigate(tab,trail.slice(0,-1),true,'pop');
  }
  function close(){
    if(closing)return;
    if(view?.kind==='child-time')forms.current.delete('time:'+view.id);
    closeEpoch.current=++viewEpoch.current;setClosing(true);
  }
  function finishClose(){if(closeEpoch.current!==viewEpoch.current)return;closeEpoch.current=-1;setClosing(false);back();}
  function choose(key:string){
    const field=metadata?.fields[key];if(!field)return;
    open({kind:'choice',title:key==='idle'?'自动屏保':desktopLabels[key]??field.title,id:key},true);
  }
  async function selectValue(key:string,value:string|number|boolean,returnAfterSave=false){
    const field=metadata?.fields[key];if(!field)return false;
    if(key==='appNames'||timeDateFields.includes(key))setPage('home');
    const childSetting=field.domain==='child'||field.domain==='quiz';
    if(childSetting&&!client.childManaging)return false;
    if(key==='wallMode'&&value==='weather'){
      const id=preferredWeatherComponent(client);
      if(!weatherComponent(client,id).ready&&!weatherComponent(client,'weather-static').ready){
        open(id==='weather-static'?{kind:'static-weather',title:'下载静态天气壁纸？'}:
          {kind:'weather-component',id,title:weatherComponentTitle(id)},true);
        return false;
      }
      return perform(field.domain,key,value);
    }
    if(returnAfterSave){
      const epoch=viewEpoch.current;
      if(await perform(field.domain,key,value)&&epoch===viewEpoch.current)back();
    }else if(childSetting)return perform(field.domain,key,value);
    else client.update(key,value);
    return true;
  }
  function controls(keys:string[],inline=false,titles?:Record<string,string>){
    return keys.map(name=>{
      const maximum=name==='dockScale'?dockGeometry(dockEntries((metadata?.homeApps||[]) as TvApp[],v).length,v).maximum:undefined;
      return <Setting key={name} client={client} name={name} title={titles?.[name]??desktopLabels[name]} onSelect={choose} inline={inline}
        onChoose={selectValue} maximum={maximum}/>;
    });
  }
  function inlineControls(keys:string[]){return controls(keys,true);}
  const rotationKey=metadata?.fields.rotationSeconds?'rotationSeconds':'rotation';
  const rotationField=metadata?.fields[rotationKey],rotationValue=v[rotationKey];
  async function applyRotation(value:number){
    if(!rotationField||typeof rotationValue!=='number')return;
    const change=rotationKey==='rotationSeconds'?{seconds:value,expectedSeconds:rotationValue,video:typeof v.wallImageInterval==='boolean'?!v.wallImageInterval:!!v.wallVideo}:value;
    const epoch=viewEpoch.current;
    if(await perform(rotationField.domain,rotationKey,change)&&epoch===viewEpoch.current)back();
  }
  function label(key:string){const field=metadata?.fields[key],value=client.value(key);return field?.options?.find(option=>option.value===value)?.title??String(value??'');}
  function settingText(key:string,value:unknown){const field=metadata?.fields[key];if(Array.isArray(value)){const catalog=[...((metadata?.quickCatalog||[]) as {id:string;title:string}[]),...((metadata?.homeButtonCatalog||[]) as {id:string;title:string}[])];return value.map(id=>appFolders.folders.find(folder=>folder.id===id)?.name||catalog.find(item=>item.id===shortcutKind(String(id)))?.title||homeApps.find(app=>app.id===id)?.name||String(id)).join('、')||'空';}if(typeof value==='boolean')return value?'开启':'关闭';if(value===undefined||value===null)return '未读取';return field?.options?.find(option=>option.value===value)?.title||`${typeof value==='number'?Number((value/(field?.divisor||1)).toFixed(2)):String(value)}${field?.unit||''}`;}
  function actionExists(id:string){return !!(metadata?.actions as Record<string,unknown>|undefined)?.[id];}
  const performing=useRef(false);
  async function perform(domain:string,field:string,value:Value=true,announce=true){if(performing.current||!canWrite)return false;performing.current=true;const epoch=viewEpoch.current;
    const context=feedbackKey(view&&confirmViews.has(view.kind)?pageView:view);setBusy(true);setError('');setNotice('');setNoticePersistent(false);try{const result=await client.command(domain,field,value,undefined,announce);if(typeof result.operation?.taskId==='string')operationTasks.current[context]=[...(operationTasks.current[context]||[]),result.operation.taskId].slice(-16);
      const desktopPermission=domain==='guard'&&['accessibility','notification'].includes(field);
      if(epoch===viewEpoch.current&&!desktopPermission&&result.operation?.state==='waitingTelevision'&&typeof result.operation.message==='string'){setNotice(result.operation.message);setNoticePersistent(true);}if(client.status!=='ended')await client.refresh();return true;}catch(error){if(epoch===viewEpoch.current&&(error instanceof ApiError&&error.status<500||!client.problem))setError(error instanceof Error?error.message:'操作未确认');return false;}finally{performing.current=false;setBusy(false);}}
  async function refreshDesktop(){if(desktopRefreshing)return;setDesktopRefreshing(true);setError('');try{await client.refresh();if(client.status==='connected'){clearResourceImages(client.base.href);setDesktopPreviewVersion(value=>value+1);feedback({kind:'success',title:'桌面配置已刷新'});}else feedback({kind:'error',title:'刷新失败',detail:client.problem||'请重新连接电视后重试'});}catch(error){const detail=error instanceof Error?error.message:'刷新未完成，请重试';setError(detail);feedback({kind:'error',title:'刷新失败',detail});}finally{setDesktopRefreshing(false);}}
  function syncFeedback(){
    if(view?.kind==='sync'||!reviewSync&&!reconnecting&&(!sync.saving||!slow))return null;
    return <div className="sync-banner" role="status">
      <Icon name="ExclamationTriangleIcon"/>
      <div>{reviewSync||reconnecting?syncMessages.map(message=><div key={message}>{message}</div>):'正在等待电视确认…'}</div>
      {ended?<button className="text-action" onClick={()=>void client.reconnect()}>{client.restoreReview?'重新连接并查看结果':'重新连接'}</button>:
        reviewSync&&!reconnecting&&<button className="text-action" onClick={()=>open({kind:'sync',title:'设置同步'},true)}>查看同步状态</button>}
    </div>;
  }
  const homeApps=(metadata?.homeApps||[]) as TvApp[],allApps=(metadata?.apps||metadata?.homeApps||[]) as TvApp[];
  const iconCatalog=metadata?.iconLibrary as IconCatalog|undefined;
  const managedCovers=new Map(iconCatalog?.targets.map(app=>[app.id,app.cover]));
  function managedAppImage(app:TvApp){
    const cover=managedCovers.get(app.id);
    return <AppImage app={cover?{...app,icon:cover}:app} client={client}/>;
  }

  function pickFile(kind:string,target='',fromFiles=false){if(upload||!canWrite)return;fileIntent.current={kind,target};fileInput.current!.multiple=kind==='wallpaper';fileInput.current!.accept=kind==='wallpaper'?(target==='wall'?staticWallpaperAccept:fromFiles?'*/*':wallpaperAccept):kind==='file'?'*/*':kind==='backup'?'.json,.zip,application/json,application/zip':'image/*';fileInput.current!.click();}
  async function sendFile(apply:boolean,prepared?:File){if(!file||upload)return false;const epoch=viewEpoch.current,context=feedbackKey(view),selected=prepared||file,kind=fileIntent.current.kind,resultLabel=kind==='icon'?'更换图标':kind==='file'?'发送文件':'上传素材',applyNow=['file','backup'].includes(kind)?false:apply;setError('');setUpload({name:selected.name,percent:0,message:'等待电视接收',context});try{const task=await client.upload(selected,kind,applyNow,fileIntent.current.target,(percent,message)=>setUpload({name:selected.name,percent,message,context}),cancel=>{cancelUpload.current=cancel;});setFile(null);feedback(taskNotice(resultLabel,task)||{kind:'info',title:'上传结果未确认',detail:task.message});if(epoch===viewEpoch.current){if(taskHasAction(task)||taskNeedsAttention(task))operationTasks.current[context]=[task.id];else if(kind==='icon'&&trail.at(-2)?.kind==='app-icons'){history.go(-2);}else back();}return true;}catch(error){const detail=error instanceof Error?error.message:'上传结果未确认';if(epoch===viewEpoch.current)setError(detail);feedback(error instanceof UploadError?taskNotice(resultLabel,error.task)||{kind:'info',title:'上传结果未确认',detail}:{kind:error instanceof ApiError&&error.status<500?'error':'info',title:error instanceof ApiError&&error.status<500?(kind==='icon'?'更换图标失败':'上传失败'):'上传结果未确认',detail});return false;}finally{setUpload(null);cancelUpload.current=null;}}
  function feedbackKey(view?:View){return view?`${view.kind}:${view.id||''}:${(view.keys||[]).join(',')}`:`tab:${tab}`;}
  function taskDomains(view:View|undefined):string[]{
    if(view?.kind==='update')return ['update'];
    if(!view)return tab===0&&desktopCategory==='wallpaper'?['wallpaper','screensaver']:[];
    if(['image-upload','upload-options'].includes(view.kind))return [uploadDomain()];
    if(view.kind.startsWith('holiday-'))return ['holiday'];
    if(view.kind==='greeting')return ['greeting'];
    if(view.kind==='screensaver')return ['screensaver'];
    if(['wallpaper','media','media-rotation','daily'].includes(view.kind))return [view.id==='screensaver'?'screensaver':'wallpaper'];
    if((view.kind==='tool'&&(view.id==='desktop-switch'||view.id==='guard'))||(view.kind==='tool-confirm'&&view.id==='desktopSwitch'))return ['desktopSwitch'];
    if((view.kind==='tool'&&(view.id==='inputs'||view.id?.startsWith('input-')))||(view.kind==='tool-confirm'&&view.id==='inputs'))return ['inputs'];
    if(view.kind==='tool'&&view.id==='boot-ads')return ['bootAds'];
    if(view.kind==='tool'&&view.id==='weather-sources')return ['weather'];
    if(view.kind==='tool-confirm'&&view.id==='backup')return ['backup'];
    if(view.kind==='tool')return view.id==='backup'||view.id?.startsWith('backup-')?['backup']:['files','file-browser','file-detail','file-preview'].includes(view.id||'')?['files']:(view.id==='diagnostics'||view.id?.startsWith('diagnostic-'))?['diagnostics']:[];
    return [];
  }
  function uploadDomain(){const kind=fileIntent.current.kind;return kind==='icon'?'icons':kind==='cover'?'apps':kind==='avatar'?'greeting':kind==='backup'?'backup':kind==='file'?'files':fileIntent.current.target==='screensaver'?'screensaver':'wallpaper';}
  function taskFeedback(view:View|undefined){return <>{client.restoring&&<div className="transfer-status" role="status"><strong>{client.restoreStatus.message}</strong><span>处理完成前仅可查看</span></div>}{upload&&(upload.context===feedbackKey(view)||view?.kind==='tool'&&view.id==='files'&&fileIntent.current.kind==='file')&&<div className="transfer-status" role="status"><strong>{upload.name}</strong><progress max={100} value={upload.percent}/><span>{upload.message} {upload.percent}%</span><button className="text-action" onClick={()=>void cancelUpload.current?.().catch(error=>setError(error.message))}>取消上传</button></div>}{visibleTasks(client.tasks(),taskDomains(view),dismissedTasks,!!upload,operationTasks.current[feedbackKey(view)]).filter(task=>{if(task.domain==='files'&&['browse','permission'].includes(task.kind))return false;if(task.domain==='diagnostics'&&view?.kind==='tool'&&(view.id==='diagnostics'||view.id?.startsWith('diagnostic-')))return false;if(task.domain==='backup'&&task.kind==='create'&&['backup','backup-history'].includes(view?.id||'')&&client.frame?.domains.backup?.backupCapture)return false;if(task.domain==='backup'&&typeof task.result?.download==='string'&&typeof task.result.backupId==='string'&&view?.kind==='tool'&&(view.id==='backup'||view.id?.startsWith('backup-')))return ['backup-download','backup-detail'].includes(view.id||'')&&task.result.backupId===view.keys?.[0];return taskHasAction(task)||task.message!==error&&task.message!==client.problem&&!(view?.id==='backup'&&task.message===v.backupError);}).map(task=><TaskResult key={task.id} task={task} client={client} uploading={!!upload} onDismiss={dismissTask} onReview={id=>open({kind:'tool',id:'backup-draft',title:'查看导入的备份',keys:[id]},true)} onCancel={id=>void perform('uploads','cancel',id)}/>)}</>;}
  function mediaHint(item:Media){const parts=[];if(item.width>0&&item.height>0)parts.push(`${item.width} × ${item.height}`);if(item.bytes>0)parts.push(fileSize(item.bytes));if(item.video&&item.durationMs>0){const seconds=Math.round(item.durationMs/1000);parts.push(`${Math.floor(seconds/60)}:${String(seconds%60).padStart(2,'0')}`);}return parts.join('  ');}
  function selection(saver:boolean){
    const value=v[saver?'saverRotationIds':'wallRotationIds'];
    return Array.isArray(value)?value.filter((id):id is string=>typeof id==='string'):[];
  }
  function mediaLibrary(builtinHidden:Value){
    return metadata?.wallpapers.filter(item=>item.kind!=='daily'&&item.kind!=='color'
      &&!(item.id===BUILTIN_WALLPAPER&&builtinHidden))||[];
  }
  function wallUsesAll(video:boolean){
    return v.wallMode==='rotation'&&!v.wallSubset&&!!v.wallVideo===video;
  }
  function removalImpact(item:Media){
    const video=!!(item.video||item.kind==='video');
    const desktop=v.wallMode==='fixed'&&v.wallpaper===item.id||wallUsesAll(video)
      ||v.wallSubset&&selection(false).includes(item.id);
    const saver=v.saverContent==='follow'&&desktop||v.saverContent==='wall'&&wallpaperWallIds(client).includes(item.id)
      ||v.saverContent==='custom'&&(v.saverRotating?selection(true).includes(item.id):item.id===v.saverMedia);
    const affected=desktop&&saver?'桌面和屏保':desktop?'桌面':saver?'屏保':'';
    return affected?`${affected}正在使用此素材。删除后将自动调整，文件无法恢复。`:'删除后无法恢复。';
  }
  function previewOnTv(){
    return actionExists('quick.run')&&<button type="button" className="primary-button saver-tv-preview-action"
      disabled={busy||!canWrite} onClick={()=>void perform('quick','run','screensaver')}>电视预览</button>;
  }
  function openWallpaper(){setPage('home');open({kind:'wallpaper',title:'桌面壁纸'});}
  function wallpaperSummary(){
    if(v.wallMode==='weather')return '天气壁纸';
    if(v.wallMode==='daily')return dailySourceTitle(String(v.dailySource),label('dailySource'));
    if(v.wallMode==='rotation')return v.wallSubset?`轮换 ${selection(false).length} 项`:v.wallVideo?'轮换全部视频':'轮换全部图片';
    return metadata?.wallpapers.find(item=>item.id===v.wallpaper)?.name||'固定壁纸';
  }
  function saverMediaSummary(){
    if(v.saverRotating)return `已选 ${selection(true).length} 项`;
    if(v.saverMedia===BLACK_BACKGROUND.id)return BLACK_BACKGROUND.name;
    return metadata?.wallpapers.find(item=>item.id===v.saverMedia)?.name||'选择素材';
  }
  function saverStyleSummary(){
    switch(v.saverContent){
      case 'custom':return saverMediaSummary();
      case 'wall':{
        const count=wallpaperWallIds(client).length,grid=wallpaperWallGrid(count);
        return count?`${count} 张  ${grid.columns} × ${grid.rows}`:'上传静态壁纸';
      }
      case 'movie-wall':{
        const movies=movieWall(client);
        return movies.busy?'正在同步':movies.ids.length?`${movies.ids.length} 张海报`:'电影海报来源';
      }
      case 'greeting':return saverArtworkName(client)||'选择作品';
      case 'clock':return [v.saverAnalogClock?label('saverAnalogStyle')+'表盘':label('saverDigitalLayout'),v.saverCalendar&&'日历'].filter(Boolean).join('  ');
      case 'flip-clock':return [v.saverFlipSeconds?'时分秒':'时分',v.saverFlipSound&&'翻页声音'].filter(Boolean).join('  ');
      default:return [v.saverClock&&'时钟',v.saverWeather&&'天气'].filter(Boolean).join('  ')||(v.showScreensaverQuote?'每日格言':'仅背景');
    }
  }
  function backgrounds(){
    const saver=!!metadata?.fields.idle;
    return <><Group>
      {saver&&<>
        {controls(['idle'],false,{idle:'自动屏保'})}
        <Row title="屏保内容" icon="MonitorPlayIcon" value={v.saverContent==='clock'?'时钟':label('saverContent')}
          navigate onClick={()=>choose('saverContent')}/>
        <Row title="屏保样式" icon="MixerHorizontalIcon" value={saverStyleSummary()} navigate
          onClick={()=>open({kind:'screensaver',title:'屏保样式'})}/>
      </>}
      <Row title="桌面壁纸" icon="WallpaperIcon" value={wallpaperSummary()} navigate onClick={openWallpaper}/>
      <Row title="桌面信息" icon="ReaderIcon" value={metadata?.fields.homeInfo?label('homeInfo'):undefined}
        navigate onClick={()=>open({kind:'home-info',title:'桌面信息'})}/>
      <Row title="桌面效果" icon="SunIcon" value={`亮度 ${settingText('homeBrightness',v.homeBrightness)}  模糊 ${settingText('homeBlur',v.homeBlur)}`}
        navigate onClick={()=>open({kind:'desktop-fields',title:'桌面效果',keys:home},true)}/>
    </Group>{saver&&previewOnTv()}</>;
  }
  function homeInfo(){
    const field=metadata?.fields.homeInfo;
    if(!field?.options)return <Group>
      {metadata?.fields.showHomeQuote&&inlineControls(['showHomeQuote'])}
      {v.wallMode==='daily'&&v.dailySource==='movie-daily'&&inlineControls(['showMovieInfo'])}
      {v.wallMode==='weather'&&metadata?.fields.showForecast&&inlineControls(['showForecast'])}
      {v.wallMode==='weather'&&v.showForecast&&metadata?.fields.forecastDays&&inlineControls(['forecastDays'])}
    </Group>;
    return <>
      <ChoiceList title="桌面信息" options={field.options} value={v.homeInfo} disabled={busy||!canWrite}
        onChange={async value=>{
          const epoch=viewEpoch.current;
          if(value!==v.homeInfo&&!await perform(field.domain,'homeInfo',value))return;
          if(epoch===viewEpoch.current&&(value!=='forecast'||!metadata?.fields.forecastDays))back();
        }}/>
      {v.homeInfo==='forecast'&&metadata?.fields.forecastDays&&<Group>{inlineControls(['forecastDays'])}</Group>}
    </>;
  }
  function wallpaperSettings(){
    const items=mediaLibrary(v.wallpaperBuiltinHidden),selected=new Set(selection(false));
    const rotating=v.wallMode==='rotation',daily=v.wallMode==='daily',weather=v.wallMode==='weather';
    const mixed=rotating&&v.wallSubset&&v.wallImageInterval&&items.some(item=>item.video&&selected.has(item.id));
    return <>
      <Group>
        {(['image','video'] as const).map(mediaType=>{
          const video=mediaType==='video',matching=items.filter(item=>!!(item.video||item.kind==='video')===video);
          const active=!!v.wallSubset?matching.some(item=>selected.has(item.id)):!daily&&!weather&&!!v.wallVideo===video;
          return <Row key={mediaType} title={video?'我的视频':'我的图片'} icon={video?'MonitorPlayIcon':'ImageIcon'}
            value={`${matching.length} ${video?'个':'张'}`} navigate
            onClick={()=>open({kind:'media',title:'壁纸素材',mediaType},true)}>
            {active&&<Icon name="CheckIcon" className="blue"/>}
          </Row>;
        })}
        <DailyWallpaperSource client={client} disabled={busy||!canWrite}/>
        {metadata?.fields.wallMode?.options?.some(option=>option.value==='weather')&&
          <Row title="天气壁纸" icon="SunIcon" disabled={busy||!canWrite}
            onClick={()=>{if(!weather)void selectValue('wallMode','weather');}}>
            {weather&&<Icon name="CheckIcon" className="blue"/>}
          </Row>}
      </Group>
      {rotating&&rotationField&&<Group>
        <Row title={mixed?'图片轮换间隔':'轮换间隔'} icon="ReloadIcon"
          value={typeof rotationValue==='number'?rotationLabel(rotationValue*(rotationKey==='rotationSeconds'?1:60)):'正在读取…'}
          navigate disabled={typeof rotationValue!=='number'} onClick={()=>choose(rotationKey)}/>
      </Group>}
      {metadata?.fields.wallSound&&<Group>
        {inlineControls(['wallSound'])}
        {metadata.fields.wallVolume&&v.wallSound&&!rotating&&inlineControls(['wallVolume'])}
      </Group>}
      {daily&&<>
        <Group><Row title="当前图片详情" icon="ImageIcon"
          value={String((v.dailyWallpaper as Record<string,unknown>|undefined)?.title||'')} navigate
          onClick={()=>open({kind:'daily',title:'当前图片详情'},true)}/></Group>
        <p className="section-note">每天更新，断网保留当前背景。</p>
      </>}
      {weather&&<Group>
        {weatherComponents.map(id=><WeatherComponentRow key={id} client={client} id={id}
          onClick={()=>open({kind:'weather-component',id,title:weatherComponentTitle(id)},true)}/>)}
        {inlineControls(['dayNight'])}
        {v.weatherComponent==='weather'&&controls(['weatherQuality'])}
        {v.weatherComponent==='weather'&&metadata?.fields.weatherSound&&!!v.weatherSound&&mediaRow('ambience')}
        {v.weatherComponent==='weather'&&metadata?.fields.weatherSound&&inlineControls(['weatherSound'])}
        <Row title="天气位置" icon="GlobeIcon" value={String(v.autoLocation?v.locatedCity||'定位待更新':v.city||'尚未选择')}
          navigate onClick={()=>open({kind:'tool',id:'weather-location',title:'天气位置'},true)}/>
        <Row title="来源与服务" icon="LayersIcon" navigate onClick={()=>open({kind:'tool',id:'weather-sources',title:'来源与服务'},true)}/>
      </Group>}
    </>;
  }
  function screensaverFields(){
    if(v.saverContent==='greeting')return <>
      <Row title="祝福标题" value={String(v.saverGreetingTitle||'使用作品标题')} navigate
        onClick={()=>open({kind:'text',title:'祝福标题',id:'saverGreetingTitle'},true)}/>
      <Row title="祝福语" value={String(v.saverGreetingMessage||'添加')} navigate
        onClick={()=>open({kind:'text',title:'祝福语',id:'saverGreetingMessage'},true)}/>
    </>;
    const clock=saverClockLayout(v);
    const wall=v.saverContent==='wall',count=wall?wallpaperWallIds(client).length:0;
    const movies=movieWall(client);
    const {columns,rows}=wallpaperWallGrid(count);
    const clockOnly=clock.digital||v.saverContent==='flip-clock';
    const clockFields=['saverAnalogClock',clock.analog?'saverAnalogStyle':'saverDigitalLayout','saverCalendar'];
    if(clock.calendar||clock.largeDate)clockFields.push('saverLunarDate');
    if(!clock.largeDate)clockFields.push('saverSeconds');
    return <>
      {clock.digital&&inlineControls(clockFields)}
      {v.saverContent==='flip-clock'&&inlineControls(['saverFlipSeconds','saverFlipSound'])}
      {v.saverContent==='custom'&&<Row title="屏保素材" icon="ImageIcon" value={saverMediaSummary()} navigate onClick={()=>open({kind:'media',title:'屏保素材',id:'screensaver'},true)}/>}
      {v.saverImageInterval===true&&typeof v.saverImageSeconds==='number'&&<Row title="图片轮换间隔" icon="ReloadIcon"
        value={rotationLabel(v.saverImageSeconds)} navigate onClick={()=>choose('saverImageSeconds')}/>}
      {v.saverContent==='movie-wall'&&<Row title="电影海报来源" icon="ImageIcon"
        value={movies.busy?'正在同步':movies.ids.length?`已缓存 ${movies.ids.length} 张`:movies.connected?'选择媒体库':'选择来源'}
        navigate onClick={()=>open({kind:'movie-wall-source',title:'电影海报来源'},true)}/>}
      {wall&&<Row title="壁纸素材" icon="ImageIcon" value={count?`${count} 张  ${columns} × ${rows}`:'上传静态壁纸'} navigate disabled={!!upload} onClick={()=>pickFile('wallpaper','wall')}/>}
      {!clockOnly&&(metadata?.fields.saverTimePlacement?controls(['saverTimePlacement']):<>
        {inlineControls(['saverClock'])}
        {v.saverClock&&inlineControls(['saverClockPosition'])}
      </>)}
      {clock.digital&&!clock.composed&&inlineControls(['saverClockPosition'])}
      {metadata?.fields.saverWeatherPlacement?controls(['saverWeatherPlacement']):<>
        {inlineControls(['saverWeather'])}
        {v.saverWeather&&inlineControls(['saverWeatherPosition'])}
      </>}
      {metadata?.fields.saverSound&&!metadata.fields.saverSound.disabledReason&&inlineControls(['saverSound'])}
      {metadata?.fields.saverVolume&&!metadata.fields.saverSound?.disabledReason&&v.saverSound&&inlineControls(['saverVolume'])}
      {!clock.digital&&metadata?.fields.showScreensaverQuote&&inlineControls(['showScreensaverQuote'])}
    </>;
  }
  const [desktopSection,setDesktopSection]=useState<DesktopSection|null>(null);
  const [holidayExpanded,setHolidayExpanded]=useState(false);
  const expandedButton=useRef<HTMLButtonElement>(null);
  useLayoutEffect(()=>{
    const group=expandedButton.current?.parentElement;
    if(group&&scroll.current)group.scrollIntoView({block:group.offsetHeight>scroll.current.clientHeight?'start':'nearest'});
  },[desktopSection]);
  function sectionEntry(id:DesktopSection,title:string,icon:string,summary:string){
    const expanded=desktopSection===id;
    return <button ref={expanded?expandedButton:undefined} type="button" className="setting-row desktop-section-entry" aria-expanded={expanded}
      onClick={()=>{
        setDesktopSection(expanded?null:id);
        setHolidayExpanded(false);
        setPage(id==='second'?'second':'home');
      }}>
      <Icon name={icon} className="row-icon"/><span className="row-title">{title}</span>
      <span className="row-value">{summary}</span><Icon name="ChevronDownIcon" className="chevron"/>
    </button>;
  }
  const holidayState=client.frame?.domains.holiday?.holidaySettings as unknown as HolidayState|undefined;
  const openHoliday=(kind:string,title:string,id?:string)=>open({kind,title,id},true);
  const runHoliday=(field:string,value:Value)=>perform('holiday',field,value);
  function desktop(){
    switch(desktopCategory){
    case 'wallpaper':return backgrounds();
    case 'home':{
      const greetingSummary=v.showGreeting===undefined?String(v.greeting||''):!v.showGreeting?(v.showAvatar?'仅头像':'已关闭'):(String(v.greeting||'')||'跟随时间');
      const info=[v.timeDisplay&&v.timeDisplay!=='off'&&'时间',v.dateDisplay&&v.dateDisplay!=='off'&&'日期',v.weatherEnabled&&'天气'].filter(Boolean);
      const homeButtons=(v.homeButtons||[]) as string[];
      const glass=metadata?.fields.glassStyle?'glassStyle':metadata?.fields.globalGlass?'globalGlass':'dockGlass';
      return <>
        <Group>
          {controls(['layout',glass,'iconShape','appFocusStyle'])}
          {metadata?.fields.keySoundChoice?controls(['keySoundChoice']):controls(['keySounds','keySoundTheme'])}
        </Group>
        <Group>
          {sectionEntry('info','首屏信息','ClockIcon',info.join('  ')||greetingSummary)}
          {desktopSection==='info'&&<>
            {metadata?.fields.showTime?<>
              <Row title="问候语与头像" icon="PersonIcon" value={greetingSummary}
                navigate onClick={()=>open({kind:'greeting',title:'问候语与头像'})}/>
              <div className="time-date-options">{inlineControls(timeDateFields)}</div>
              {controls(['weatherEnabled'])}
            </>:<>
              {metadata?.fields.showGreeting&&controls(['showGreeting'])}
              <Row title="问候语" icon={desktopFieldIcons.showGreeting} value={String(v.greeting||'')}
                navigate onClick={()=>open({kind:'text',title:'问候语',id:'greeting'})}/>
            </>}
            {holidayState&&<HolidayEntry state={holidayState} open={openHoliday}
              expanded={holidayExpanded} toggle={()=>setHolidayExpanded(!holidayExpanded)}/>}
            {holidayState&&holidayExpanded&&mediaRow('holiday')}
          </>}
          {metadata?.fields.homeButtons&&sectionEntry('buttons','顶部按钮','SquareMousePointerIcon',`${homeButtons.length} / 3`)}
          {desktopSection==='buttons'&&<>
            <Row title="首页按钮" icon="SquareMousePointerIcon" value={homeButtons.length?`${homeButtons.length} 个按钮`:'未添加'}
              navigate onClick={()=>open({kind:'buttons',title:'首页按钮'})}/>
            {metadata?.fields.quickControlVisibility&&controls(['quickControlVisibility'])}
          </>}
        </Group>
      </>;
    }
    case 'apps':{
      const pinned=pinnedEntries(homeApps,v).length,limit=Number(v.dockLimit);
      const savedLimit=Number(client.frame?.domains.dock?.dockLimit??limit);
      const dockSummary=`${Math.min(pinned,limit)} / ${limit}`+(pinned>limit&&limit===savedLimit?`  已收起 ${pinned-limit} 个`:'');
      const topShelf=metadata?.fields.topShelf;
      return <>
        <Group>
          {sectionEntry('dock','首屏应用栏','PanelBottomIcon',v.homeApps?`${limit} 个`:'已关闭')}
          {desktopSection==='dock'&&<>
            {controls(['homeApps'])}
            {v.homeApps&&<>
              {controls(['dockLimit'])}
              <Row title="管理首屏应用" icon="DashboardIcon" value={dockSummary}
                navigate onClick={()=>open({kind:'dock',title:'管理首屏应用'})}/>
              {controls(['appNames'])}
              <Row title="应用栏样式" icon="MixerHorizontalIcon" value={settingText('dockScale',v.dockScale)}
                navigate onClick={()=>open({kind:'dock-style',title:'应用栏样式'},true)}/>
              {topShelf&&<Setting client={client} name="topShelf" title="顶部内容预览" onSelect={choose}
                titleAccessory={topShelf.supportedApps?.length?<TopShelfSupport apps={topShelf.supportedApps}/>:undefined}/>}
            </>}
          </>}
        </Group>
        <Group>
          {sectionEntry('second','第二屏','PanelRightIcon',v.secondColumns?`每行 ${v.secondColumns} 个`:'')}
          {desktopSection==='second'&&<>
            {controls(['secondColumns','secondNames','secondHideHomeApps'])}
            <Row title="排列顺序" icon="ClockIcon" value={v.recentApps?'最近使用':'手动'} navigate
              disabled={!metadata?.fields.recentApps||v.recentApps===undefined}
              onClick={()=>open({kind:'app-order',title:'排列顺序'})}/>
          </>}
        </Group>
      </>;
    }
    }
  }
  const appFilterNames=['用户应用','预装应用','隐藏应用','已禁用','可恢复'];
  function matchesAppFilter(app:TvApp,filter:number){
    return filter===0&&!app.system&&app.installed!==false||
      filter===1&&app.system||
      filter===2&&app.hidden&&!app.childHidden&&app.installed!==false||
      filter===3&&app.disabled||
      filter===4&&app.recoverable&&app.installed===false;
  }
  function appOrderContext(){
    const query=appQuery.trim().toLocaleLowerCase();
    const filtered=allApps.filter(app=>(!query||app.name.toLocaleLowerCase().includes(query))&&matchesAppFilter(app,appFilter));
    const available=homeApps.map(app=>app.id),availableIds=new Set(available);
    const saved=((v.gridOrder||[]) as string[]).filter(id=>availableIds.has(id)),savedIds=new Set(saved);
    const fullOrder=[...saved,...available.filter(id=>!savedIds.has(id))];
    const visibleIds=new Set(filtered.map(app=>app.id));
    const order=metadata?.fields.gridOrder?fullOrder.filter(id=>visibleIds.has(id)):[];
    return {filtered,fullOrder,order};
  }
  function saveAppOrder(fullOrder:string[],visibleOrder:string[],revision:string){
    if(!canWrite)return;
    const visible=new Set(visibleOrder);
    let index=0;
    // Preserve the positions of applications outside the search or filter.
    client.update('gridOrder',fullOrder.map(id=>visible.has(id)?visibleOrder[index++]:id),0,revision);
  }
  function openApp(app:TvApp){open({kind:'app',title:'应用详情',id:app.id});}
  function apps(){
    const counts=appFilterNames.map((_,index)=>allApps.filter(app=>matchesAppFilter(app,index)).length);
    const latest=client.tasks().filter(task=>task.domain==='apps'&&task.kind==='refresh').at(-1);
    const loading=latest&&['queued','running','ready'].includes(latest.state);
    const failed=latest&&['failed','unknown'].includes(latest.state),loaded=!!v.appsLoaded;
    const names=loaded?appFilterNames.map((name,index)=>`${name} (${counts[index]})`):appFilterNames;
    const {filtered,fullOrder,order}=appOrderContext(),revision=client.frame?.revisions.dock||'';
    return <>
      <div className="app-search-tools">
        <button type="button" className="app-icon-batch-action"
          disabled={busy||!loaded||client.status!=='connected'||!!iconCatalog&&!iconCatalog.targets.length}
          onClick={()=>open({kind:'app-icon-batch',title:'一键换图标'})}>一键换图标</button>
        <div className="app-toolbar-field app-toolbar-search">
          <label className="quiet-sr-only" htmlFor="app-search">搜索应用</label>
          <input id="app-search" type="text" role="searchbox" inputMode="search" enterKeyHint="search" autoComplete="off"
            autoCorrect="off" spellCheck={false} placeholder="搜索应用" value={appQuery} onChange={event=>setAppQuery(event.target.value)}/>
          {appQuery&&<button type="button" className="app-search-clear" aria-label="清除搜索"
            onClick={()=>{setAppQuery('');document.getElementById('app-search')?.focus({preventScroll:true});}}>
            <Icon name="Cross2Icon"/>
          </button>}
        </div>
        <AppFilterMenu options={names} value={appFilter} onChange={setAppFilter}/>
        <button type="button" className="text-action app-filter-refresh" disabled={busy||!!loading||!canWrite}
          aria-busy={!!loading} onClick={()=>void perform('apps','refresh')}><Icon name="ReloadIcon"/>刷新</button>
      </div>
      <div id="app-filter-results">
        {loading&&loaded&&<p className="section-note" role="status">正在读取电视应用，当前显示上次结果</p>}
        {loaded&&!loading&&(failed||!!v.appsProblem)&&<p className="form-error" role="alert">
          {String(v.appsProblem||latest?.message||'应用读取未完成，请重试')}。当前显示上次结果。
        </p>}
        {loaded?(filtered.length?<Group><ManagedAppList apps={filtered} order={order} revision={revision}
          canSort={!v.recentApps&&!!revision&&canWrite&&!busy&&!loading} image={managedAppImage}
          onOpen={openApp} onActions={app=>open({kind:'app-actions',title:app.name,id:app.id})}
          onCommit={(next,expected)=>saveAppOrder(fullOrder,next,expected)}/></Group>:
          <EmptyState icon={allApps.length?'MagnifyingGlassIcon':'DashboardIcon'}
            title={allApps.length?'没有符合条件的应用':'电视应用列表为空'}
            action={appQuery?<button className="secondary-button" onClick={()=>setAppQuery('')}>清除搜索</button>:
              allApps.length&&appFilter>0?<button className="secondary-button" onClick={()=>setAppFilter(0)}>查看用户应用</button>:undefined}/>):
          loading?<EmptyState icon="ReloadIcon" title="正在读取电视应用…"/>:
          <EmptyState icon="DashboardIcon" title={failed||v.appsProblem?'尚未取得应用列表':'应用列表尚未读取'}
            description={failed||v.appsProblem?String(v.appsProblem||latest?.message||'应用读取未完成，请重试'):undefined}
            alert={!!(failed||v.appsProblem)}
            action={<button className="secondary-button" disabled={busy||!canWrite} onClick={()=>void perform('apps','refresh')}>重新读取</button>}/>}
      </div>
    </>;
  }
  function continueParent(){
    const continuation=parentContinuation.current;
    parentContinuation.current=null;
    if(!continuation||continuation.generation!==client.frame?.generation||!client.frame?.domains.parent?.authorized){back();return;}
    const epoch=viewEpoch.current;
    replaceParentRoute.current=true;
    try{continuation.run();}finally{replaceParentRoute.current=false;}
    if(epoch===viewEpoch.current)back();
  }
  async function parentRequest(action:string){
    if(busy)return;
    if(['setup','setupManagement','change','recover'].includes(action)&&newPin!==confirmPin){setError('两次输入的新密码不一致');return;}
    const epoch=viewEpoch.current;setBusy(true);setError('');
    try{
      const result=await client.parent(action,pin,newPin);
      setPin('');setNewPin('');setConfirmPin('');
      if(epoch!==viewEpoch.current){
        if(result.managementToken)client.endChildManagement(result.managementToken);
        return;
      }
      if(result.managementToken){client.beginChildManagement(result.managementToken);feedback({kind:'success',title:'家长管理已解锁'});}
      if(result.recovery){
        setRecovery(result.recovery);
        navigate(nav.current.tab,[...nav.current.trail.slice(0,-1),{kind:'recovery-code',title:'保存家长恢复码'}],true);
      }else if(parentContinuation.current)continueParent();
      else back();
    }catch(problem){if(epoch===viewEpoch.current)setError(problem instanceof Error?problem.message:'验证结果待核对');}
    finally{setBusy(false);}
  }
  function requireParent(next:()=>void|Promise<boolean>){
    if(client.frame?.domains.parent?.authorized){next();return;}
    parentContinuation.current={run:next,generation:client.frame?.generation};
    const configured=client.frame?.domains.parent?.configured;
    open({kind:'parent',title:configured?'家长验证':'设置家长密码',id:configured?'verify':'setup'},true);
  }
  useEffect(()=>{
    if(!ended)return;
    parentContinuation.current=null;client.endChildManagement();setRequestedQuiz('');setPin('');setNewPin('');setConfirmPin('');setRecovery('');
  },[ended]);
  useEffect(()=>{
    if(!requestedQuiz)return;
    const timer=setTimeout(()=>setQuizTimedOut(true),8000);
    return()=>clearTimeout(timer);
  },[requestedQuiz]);
  function childSchedule(pkg:string){return ((client.values().rules||{}) as Record<string,Record<string,Value>>)[pkg];}
  function openChildManagement(){
    const configured=client.frame?.domains.parent?.configured;
    open({kind:'parent',title:configured?'家长验证':'设置家长密码',id:configured?'startManagement':'setupManagement'},true);
  }
  function openChildTimer(){open({kind:'timer',title:'计时服务'});}
  function childRules(pkg:string){
    const rule=childSchedule(pkg)||{locked:false,mode:0,minutes:60,repeatDays:127};
    const quizApps=(v.quizApps||{}) as Record<string,boolean>;
    const pending=!!(client.frame?.domains.childUsage?.pendingQuizApps as Record<string,boolean>|undefined)?.[pkg];
    const quizSettings=newQuizDraft(client,pkg);
    const single=Number(rule.mode)===1;
    const usage=childUsage(client,pkg);
    const managed=typeof rule.enabled==='boolean'?rule.enabled:!!(rule.hidden||rule.locked||Number(rule.mode)>0||quizApps[pkg]||pending);
    const writable=client.childManaging&&canWrite&&!busy;
    const schedule=single?'单次 '+rule.minutes+' 分钟':Number(rule.roundMinutes)>0?
      '看 '+rule.roundMinutes+' 分钟  休 '+rule.restMinutes+' 分钟':'每日上限 '+rule.minutes+' 分钟';
    return <><Group>
      <SwitchRow title="对此应用开启儿童模式" icon="PersonIcon" checked={managed} disabled={!writable} onChange={()=>void childRule(pkg,'enabled',!managed)}/>
      <SwitchRow title="锁定应用" icon="LockClosedIcon" checked={!!rule.locked} disabled={!writable||!managed} onChange={()=>void childRule(pkg,'locked',!rule.locked)}/>
      <Row title="使用时长" icon="ClockIcon" hint={rule.locked?'解除应用锁定后可调整':undefined}
        value={Number(rule.mode)===0?'不限制':schedule} disabled={!managed||!!rule.locked}
        navigate onClick={()=>open({kind:'child-time',title:'使用时长',id:pkg},!!view)}/>
      <SwitchRow title="定时答题" icon="ReaderIcon" hint={pending?'有待答题目':undefined} checked={!!quizApps[pkg]} disabled={!writable||!managed||!!rule.locked}
          onChange={()=>void perform('quiz','quizApp',{package:pkg,enabled:!quizApps[pkg]})}/>
      <Row title="答题设置" icon="QuestionMarkCircledIcon" value={(quizSettings.following?'默认  ':'')+quizSettings.grade+'  每 '+quizSettings.interval+' 分钟'} disabled={!managed||!!rule.locked} navigate
        onClick={()=>open({kind:'quiz-settings',title:'答题设置',id:pkg},!!view)}/>
    </Group>
    <ChildBalance mode={Number(rule.mode)} usage={usage} summary/>
    {single&&managed&&!rule.locked&&!!v.childEnabled&&usage?.remaining===0&&<>
      <button type="button" className="secondary-button" disabled={!writable} onClick={()=>setRestartApp(pkg)}>重新开始单次观看</button>
      {restartApp===pkg&&<ConfirmDialog title="重新开始单次观看？" confirmLabel="重新开始" busyLabel="正在重新开始…" destructive={false} busy={busy} disabled={!writable} onCancel={()=>setRestartApp('')}
        onConfirm={()=>void perform('child','restartSingle',{package:pkg,minutes:rule.minutes}).then(()=>setRestartApp(''))}>
        <p>重新提供 {Number(rule.minutes)} 分钟，未完成的答题会保留。</p>
      </ConfirmDialog>}
    </>}</>;
  }
  function children(){
    const apps=(metadata?.childApps||[]) as TvApp[];
    const app=apps.find(item=>item.id===selectedChild)||apps[0];
    const parent=client.frame?.domains.parent,usage=client.frame?.domains.childUsage;
    const timer=String(usage?.timerState||'UNKNOWN');
    const timerLabel=String(usage?.timerLabel||timerSummary(timer));
    const tone:StatusTone=timer==='READY'?'success':timer==='OFF'?'warning':timer==='FAULT'?'error':timer==='CONNECTING'?'progress':'neutral';
    const current=timer==='READY'?String(usage?.currentApp||''):'';
    const watching=apps.find(item=>item.id===current);
    const quiz=(usage?.quizStatus||{}) as Record<string,Value>;
    const sameRequest=!!requestedQuiz&&quiz.requestId===requestedQuiz;
    const rejected=!!requestedQuiz&&usage?.rejectedQuizRequestId===requestedQuiz;
    const displayed=quiz.state==='displayed'&&(!current||current===quiz.package);
    const waiting=!!requestedQuiz&&!rejected&&!quizTimedOut&&timer==='READY'&&(!sameRequest||quiz.state==='accepted');
    const watchRule=current?childSchedule(current):undefined;
    const appUsage=(usage?.usage||{}) as Record<string,{remaining?:number}>;
    const canQuiz=client.childManaging&&canWrite&&!busy&&!!v.childEnabled&&!!current&&
      watchRule?.enabled!==false&&!watchRule?.locked&&!watchRule?.hidden&&appUsage[current]?.remaining!==0&&!waiting&&!(usage?.pendingQuizApps as Record<string,boolean>|undefined)?.[current];
    async function quizNow(){
      const requestId=newId();
      setQuizTimedOut(false);setRequestedQuiz(requestId);
      if(!await perform('child','quizNow',{requestId,package:current},false))setRequestedQuiz(previous=>previous===requestId?'':previous);
    }
    return <>
      <button type="button" className="child-timer-banner" data-tone={tone} onClick={openChildTimer}>
        <span className="child-timer-status">
          <SettingStatus tone={tone} label={timer==='OFF'?'计时服务未开启':'计时服务  '+timerLabel}/>
          {timer==='OFF'&&<small>开启后可使用立即答题</small>}
        </span>
        <Icon name="ChevronRightIcon" className="chevron"/>
      </button>
      <Group>
        <SwitchRow title="儿童模式" icon="PersonIcon" checked={!!v.childEnabled} disabled={!client.childManaging||!canWrite||busy}
            onChange={()=>void perform('child','childEnabled',!v.childEnabled)}/>
        <Row title="家长管理" icon={client.childManaging?'CheckCircledIcon':'LockClosedIcon'} value={client.childManaging?'已解锁':undefined}
          navigate={!client.childManaging} onClick={client.childManaging?undefined:openChildManagement}/>
      </Group>
      {v.childEnabled&&(timer==='READY'||!!requestedQuiz)&&<Group>
        {displayed?<Row title="电视正在答题" icon="CheckCircledIcon"/>:
          <Row title={current?'正在观看  '+(watching?.name||'当前应用'):'暂无可答题的观看应用'} icon="DesktopIcon">
            {canQuiz&&<button type="button" className="text-action" onClick={()=>void quizNow()}>立即答题</button>}
          </Row>}
        {!displayed&&waiting&&<p className="section-note child-quiz-status" role="status">等待电视显示</p>}
        {!displayed&&rejected&&<p className="section-note child-quiz-status" role="status">观看应用已切换，请核对后重新发起</p>}
        {!displayed&&!rejected&&sameRequest&&quiz.state==='passed'&&<p className="section-note child-quiz-status" role="status">本轮已通过</p>}
        {!displayed&&!rejected&&!!requestedQuiz&&(!sameRequest||quiz.state==='accepted')&&(quizTimedOut||timer!=='READY')&&
          <p className="section-note child-quiz-status" role="status">电视未确认显示答题，请查看电视</p>}
      </Group>}
      <section className="setting-section" aria-labelledby="child-app-rules-heading">
        <div className="section-heading"><h2 id="child-app-rules-heading">应用使用规则</h2></div>
        {app?<><button className="child-app-picker" onClick={()=>open({kind:'child-apps',title:'选择应用'})}>
          <AppImage app={app} client={client}/><strong>{app.name}</strong><Icon name="ChevronDownIcon"/>
        </button>{childRules(app.id)}</>:<EmptyState icon="PersonIcon" title="电视未提供可设置规则的应用"/>}
      </section>
      <Group title="统一设置">
        <Row title="默认答题设置" icon="QuestionMarkCircledIcon" value={v.quizGrade+'  每 '+v.quizInterval+' 分钟'} navigate onClick={()=>open({kind:'quiz-settings',title:'默认答题设置'})}/>
        <Row title="休息屏保" icon="ImageIcon" value={label('restTheme')} navigate onClick={()=>open({kind:'child-rest',title:'休息屏保'})}/>
        <Row title="家长密码" icon="LockClosedIcon" value={parent?.configured?'已设置':'未设置'} navigate onClick={()=>open({kind:'parent-menu',title:'家长密码'})}/>
        <Row title="计时服务" icon="ClockIcon" value={<SettingStatus label={timerLabel} tone={tone}/>} navigate onClick={openChildTimer}/>
      </Group>
    </>;
  }

  async function childRule(pkg:string,field:string,value:Value){return perform('child','rule',{package:pkg,field,value});}

  function moveList(key:string,id:string,direction:number){
    const source=key==='quickControls'?quickIds():((client.value(key)||[]) as string[]),range=key==='quickControls'&&isQuickRange(id),ids=key==='quickControls'?(range?quickRanges(source):quickButtons(source)):[...source],index=ids.indexOf(id),next=index+direction;
    if(index<0||next<0||next>=ids.length)return;[ids[index],ids[next]]=[ids[next],ids[index]];if(key==='quickControls')updateQuick(range?[...quickButtons(source),...ids]:[...ids,...quickRanges(source)]);else client.update(key,ids);
  }
  function quickIds(){return quickOrder(quickDraft?.ids??((v.quickControls||[]) as string[]));}
  function updateQuick(ids:string[],revision?:string){
    if(quickWaiting)return;const next=quickOrder(ids);setQuickError('');
    if(quickDraft||quickButtonCount(quickServer)>8){const draft=quickDraft?{...quickDraft,ids:next,submitted:false}:{ids:next,revision:revision||quickRevision,generation:quickGeneration,submitted:false};setQuickDraft(draft);if(quickButtonCount(next)<=8)void saveQuickDraft(draft);}
    else client.update('quickControls',next,0,revision);
  }
  async function saveQuickDraft(draft=quickDraft){
    if(!draft||quickDraftConflict(draft,quickRevision,quickGeneration)||quickWaiting||!quickChangeAllowed(quickServer,draft.ids))return;
    const submitted={...draft,submitted:true};setQuickDraft(submitted);setQuickSaving(true);setQuickError('');
    try{await client.command('quick','quickControls',submitted.ids,submitted.revision);setQuickDraft(null);}
    catch(error){setQuickError(error instanceof Error?error.message:'保存未确认，草稿已保留');if(error instanceof ApiError&&error.status<500)setQuickDraft(current=>current?{...current,submitted:false}:null);}
    finally{setQuickSaving(false);}
  }
  function openQuickPicker(range:boolean,id?:string,replace=false){
    const title=replace?(range?'替换调节项':'替换快捷按钮'):(range?'添加调节项':'添加快捷按钮');
    open({kind:replace?'quick-replace':'quick-picker',title,id,quickRange:range,keys:[quickRevision,quickGeneration]},!!id);
  }
  function quick(){
    const ids=quickIds(),buttons=quickButtons(ids),ranges=quickRanges(ids),options=(metadata?.quickCatalog||[]) as QuickItem[],icons=metadata?.quickIcons as QuickIcons|undefined;
    const catalog=options.concat(ids.filter(isFolderShortcut).map(id=>({id,title:shortcutTitle(id,options),glyph:'folder'})));
    const buttonCount=quickButtonCount(ids),remainingButtons=QUICK_BUTTON_LIMIT-buttonCount,remainingRanges=QUICK_RANGE_LIMIT-ranges.length;
    const actions=(id:string)=>open({kind:'quick-actions',title:catalog.find(item=>item.id===id)?.title||id,id});
    const sound=metadata?.fields.saverSound;
    const status=(id:string)=>id==='saverSound'&&sound?(sound.disabledReason?'需视频屏保':v.saverSound?'已开启':'已关闭'):'';
    return <fieldset className="connection-controls quick-controls-editor" disabled={quickWaiting}>
      <Group title={`已添加（${buttonCount}/${QUICK_BUTTON_LIMIT}）`} action={<button className="text-action" onClick={()=>open({kind:'quick-reset',title:'恢复默认快捷控制？'})}>恢复默认</button>}>
        {quickConflict?<><p className="section-note">电视端配置已变化，手机修改已保留。</p><Row title="使用电视当前配置" onClick={()=>{setQuickDraft(null);setQuickError('');}}/><Row title="应用手机修改" disabled={!quickChangeAllowed(quickServer,ids)} onClick={()=>void saveQuickDraft({...quickDraft!,revision:quickRevision,generation:quickGeneration,submitted:false})}/></>:quickError&&<><p className="form-error" role="alert">{quickError}</p><Row title="重试保存" disabled={!quickDraft||!quickChangeAllowed(quickServer,ids)} onClick={()=>void saveQuickDraft()}/><Row title="取消未保存修改" onClick={()=>{setQuickDraft(null);setQuickError('');}}/></>}
        {buttons.length?<QuickSort order={buttons} revision={quickDraft?.revision||quickRevision} catalog={catalog} icons={icons} onCommit={(order,revision)=>updateQuick([...order,...quickRanges(ids)],revision)} hiddenIds={quickOverflow(ids)} status={status} soundOn={id=>quickSoundOn(id,v)} onActions={actions} />:<EmptyState icon="DashboardIcon" title="尚未添加普通按钮"/>}
        {remainingButtons>0&&<div className="quick-vacancies">
          {Array.from({length:remainingButtons},(_,index)=><button key={index} type="button" className="quick-vacancy"
            aria-label={`添加快捷按钮，第 ${index+1} 个空位`} onClick={()=>openQuickPicker(false)}>
            <Icon name="PlusIcon"/>
          </button>)}
        </div>}
        {quickDraft&&!quickConflict&&!quickError&&remainingButtons<0&&<Row title="取消未保存修改" onClick={()=>{setQuickDraft(null);setQuickError('');}}/>}
      </Group>
      <Group title={`快捷调节（${Math.min(ranges.length,QUICK_RANGE_LIMIT)}/${QUICK_RANGE_LIMIT}）`}>
        {ranges.length>QUICK_RANGE_LIMIT&&<p className="section-note">仅前两项在电视显示。旧配置的其他项仍可排序或移除。</p>}
        <QuickSort order={ranges} revision={quickDraft?.revision||quickRevision} catalog={catalog} icons={icons} onCommit={(order,revision)=>updateQuick([...quickButtons(ids),...order],revision)} hiddenIds={ranges.slice(QUICK_RANGE_LIMIT)} onActions={actions} />
        {remainingRanges>0&&<Row title="添加调节项" icon="PlusIcon" value={`还有 ${remainingRanges} 个空位`} onClick={()=>openQuickPicker(true)}/>}
      </Group>
    </fieldset>;
  }
  async function pairPhone(){
    if(pairingBusy||pairingCode.length!==8)return;
    setPairingBusy(true);setPairingError('');
    try{await client.pair(pairingCode);setPairingCode('');}
    catch(error){setPairingError(error instanceof Error?error.message:'配对未完成，请重试');}
    finally{setPairingBusy(false);}
  }
  useEffect(()=>{
    if(client.status!=='pairing'||!autoPairCode.current)return;
    const code=autoPairCode.current;autoPairCode.current='';
    setPairingBusy(true);setPairingError('');
    void client.pair(code).catch(error=>{setPairingError(error instanceof Error?error.message:'配对未完成，请重试');}).finally(()=>setPairingBusy(false));
  },[client,client.status]);
  async function copyConnection(){try{await copyConnectionAddress();feedback({kind:'success',title:'设置网址已复制'});}catch(error){feedback({kind:'error',title:'复制未完成',detail:error instanceof Error?error.message:'请长按地址栏复制设置网址'});}}
  function general(){return <>
    {tools()}
    <Group title="手机连接"><Row title="复制连接网址" icon="Link2Icon" onClick={()=>void copyConnection()}/></Group><Group title="天气"><WeatherSettings client={client} open={open}/></Group><Group title="桌面与启动">{controls(['autoOpenUsb'])}<Row title="桌面管理" icon="HomeIcon" value={<DesktopManagementStatus state={client.frame?.domains.desktopSwitch} legacyCode={client.frame?.domains.guard?.code}/>} navigate onClick={()=>open({kind:'tool',title:'桌面管理',id:'desktop-switch'})}/><Row title="开机去向" icon="HomeIcon" value={String(v.bootLabel||'QuietTV 首页')} navigate onClick={()=>open({kind:'tool',title:'开机去向',id:'boot'})}/>{actionExists('bootAds.open')&&<Row title="开机广告" icon="DesktopIcon" value={bootAdsLabel(client.frame?.domains.bootAds?.status)} navigate onClick={()=>open({kind:'tool',title:'开机广告',id:'boot-ads'})}/>}</Group><Group title="连接与信号源"><Row title="ADB 管理" icon="Link2Icon" value={<AdbStatus state={client.frame?.domains.management}/>} navigate onClick={()=>open({kind:'tool',title:'ADB 管理',id:'management'})}/><Row title="信号源配置" icon="DesktopIcon" value={String(v.watchTarget?v.watchLabel||'已配置':hasSavedSourceMenu(client.frame?.domains.inputs?.configuration)?'原厂信号源菜单':'尚未配置')} navigate onClick={()=>open({kind:'tool',title:'信号源配置',id:'inputs'})}/>
      {client.frame?.domains.systemSettings&&<>
        <Row title="网络设置" icon="WifiIcon" navigate onClick={()=>open({kind:'tool',title:'网络设置',id:'network-settings'})}/>
        <Row title="电视系统设置" icon="GearIcon" navigate onClick={()=>open({kind:'tool',title:'电视系统设置',id:'system-settings'})}/>
      </>}
    </Group></>;}
  function tools(){return <Group title="工具">{client.frame?.domains.power && <Row title="电源" icon="PowerIcon" navigate onClick={()=>open({kind:'tool',title:'电源',id:'power'})}/>}<Row title="U 盘" icon="FolderIcon" navigate onClick={()=>open({kind:'tool',id:'files',title:FILE_TRANSFER_TITLE,keys:['usb','','direct']})}/><Row title={FILE_TRANSFER_TITLE} icon="FileIcon" value={`${((v.receivedFiles||[]) as unknown[]).length}个文件`} navigate onClick={()=>open({kind:'tool',title:FILE_TRANSFER_TITLE,id:'files'})}/>{appFolders.supported&&<Row title="应用文件夹" icon="FolderIcon" value={appFolders.enabled?`${appFolders.folders.length} 个文件夹`:'已关闭'} navigate onClick={()=>open({kind:'tool',title:'应用文件夹',id:'app-folders'})}/>}<Row title="桌面备份与恢复" icon="LayersIcon" value={<BackupSettingsStatus client={client}/>} navigate onClick={()=>open({kind:'tool',title:'桌面备份与恢复',id:'backup'})}/>{client.frame?.domains.power&&<Row title="定时开关机" icon="ClockIcon" value={String(client.frame.domains.power.timerLabel||'未开启')} navigate onClick={()=>open({kind:'power-timer',title:'定时开关机'})}/>}</Group>;}
  function mediaRow(id:'holiday'|'rest'|'previews'|'ambience',manage=false){
    return <MediaPackRow key={id} client={client} id={id} disabled={!canWrite||busy} manage={manage}
      run={(action,id)=>perform('components',action,id,false)}/>;
  }
  function help(){
    const automaticUpdate=client.frame?.domains.update?.automaticUpdate;
    return <><Group title="软件更新">
      <Row title="软件更新" value={metadata?.device.version} icon="DownloadIcon" navigate onClick={()=>open({kind:'update',title:'软件更新'})}/>
      {typeof automaticUpdate==='boolean'&&<SwitchRow title="自动更新" icon="UpdateIcon" checked={automaticUpdate} disabled={busy||!canWrite}
          onChange={()=>void perform('update','automaticUpdate',!automaticUpdate)}/>}
    </Group>
    {client.frame?.domains.components?.mediaPacks&&<Group title="在线素材">
      <DownloadAll client={client} disabled={!canWrite||busy} start={()=>void perform('components','startAll','media',false)}/>
      {mediaRow('holiday',true)}{mediaRow('rest',true)}{mediaRow('previews',true)}{mediaRow('ambience',true)}
    </Group>}
    {client.frame?.domains.cache&&<Group title="存储与缓存">
      <Row title="清除缓存" icon="TrashIcon" value={String(client.frame?.domains.cache?.label||'0.0 MB')} navigate
        onClick={()=>open({kind:'tool',title:'清除缓存',id:'cache'})}/>
    </Group>}
    <Group title="问题与反馈">{actionExists('diagnostics.export')&&<Row title="诊断日志" icon="FileTextIcon" navigate onClick={()=>open({kind:'tool',title:'诊断日志',id:'diagnostics'})}/>}<Row title="加入交流群" value="提反馈  提建议" icon="PersonIcon" navigate onClick={()=>open({kind:'community',title:'加入交流群'})}/></Group><Group title="关于"><Row title="关于 Quiet TV" value="版本与设备信息" icon="InfoCircledIcon" navigate onClick={()=>open({kind:'about',title:'关于 Quiet TV'})}/></Group></>;
  }
  function homeButtonIcon(id:string){
    const catalog=(metadata?.quickCatalog||[]) as QuickItem[];
    const glyph=catalog.find(item=>item.id===shortcutKind(id))?.glyph||id;
    return <QuickIcon glyph={glyph} icons={metadata?.quickIcons as QuickIcons|undefined} fallback={isFolderShortcut(id)?'FolderIcon':quickGlyph(id)} className="row-icon"/>;
  }
  function shortcutTitle(id:string,catalog:QuickItem[]){
    return (isFolderShortcut(id)?appFolders.folders.find(folder=>folder.id===id)?.name:undefined)
      ||catalog.find(item=>item.id===shortcutKind(id))?.title||id;
  }
  function shortcutFolders(replacing:string|undefined,choose:(id:string)=>void,disabled:boolean){
    const folders=appFolders.enabled?appFolders.folders.filter(folder=>folder.id!==replacing):[];
    return folders.length
      ?<Group>{folders.map(folder=><Row key={folder.id} title={folder.name} icon="FolderIcon"
        value={folder.apps.length+' 个应用'} disabled={disabled} onClick={()=>choose(folder.id)}/>)}</Group>
      :<EmptyState icon="FolderIcon" title={appFolders.enabled?'暂无其他可选文件夹':'应用文件夹已关闭'}
        action={<button className="secondary-button" onClick={()=>open({kind:'tool',id:'app-folders',title:'应用文件夹'},true)}>管理应用文件夹</button>}/>;
  }
  function openHomeFolder(id?:string){
    open({kind:'button-folder-picker',title:'选择文件夹',id,
      keys:[client.frame?.revisions.buttons||'',client.frame?.generation||'']},true);
  }
  function sheet(view:View){switch(view.kind){
    case 'power-timer':return <PowerTimer key={String(client.frame?.domains.power?.timerRevision)} client={client} busy={busy||!canWrite} run={perform} close={close}/>;
    case 'tool':
      if(view.id==='app-folders'||view.id?.startsWith('app-folder-'))return <AppFolderSettings key={viewKey(view)} client={client} view={view}
        open={next=>open(next,true)} back={back} run={perform} busy={busy} canWrite={canWrite}/>;
      if(view.id==='files'||view.id==='file-browser')return <FileTransfer key={viewKey(view)} client={client} view={view}
        open={open} run={perform} busy={busy||!!upload} canWrite={canWrite} setLocation={(source:FileSource,id='')=>{
          const next:View={kind:'tool',id:'files',title:FILE_TRANSFER_TITLE,keys:source==='received'?undefined:[source,id]};
          navigate(tab,[...nav.current.trail.slice(0,-1),next],true,null);
        }}/>;
      if(view.id==='file-detail'||view.id==='file-preview')return <FileDetail key={viewKey(view)} client={client} view={view}
        open={open} run={perform} disabled={busy||!canWrite||!!upload}/>;
      if(view.id==='system-settings'||view.id==='network-settings'){
        const entry=view.id==='network-settings'?'network':'settings';
        const domain=client.frame?.domains.systemSettings as Record<string,unknown>|undefined;
        const entryState=(domain?.[entry]||(entry==='settings'?domain:undefined)) as {
          hasTried?:boolean;confirmation?:string;hasSaved?:boolean;
          candidates?:Array<{id:string;label:string;component:string;page:string;preferred?:boolean}>;
        }|undefined;
        const candidates=entryState?.candidates||[];
        const confirmation=typeof entryState?.confirmation==='string'?entryState.confirmation:'';
        const disabled=busy||!canWrite||!domain;
        return <>
          {confirmation&&<Group><Row title="已正常打开，记住此方式" disabled={disabled}
            onClick={()=>void perform('systemSettings','confirmEntry',{entry,confirmation})}/></Group>}
          {candidates.length>0?<Group title="识别到的入口">{candidates.map(item=><Row key={item.id} title={item.label}
            hint={item.preferred?'当前默认':undefined} disabled={disabled}
            onClick={()=>void perform('systemSettings','openCandidate',{entry,id:item.id})}/>)}</Group>
            :<EmptyState icon={entry==='network'?'WifiIcon':'GearIcon'}
              title={`暂未识别到可用的${entry==='network'?'网络设置':'系统设置'}入口`}
              description="建议使用电视遥控器进入原厂设置，或前往诊断日志导出信息。"
              action={actionExists('diagnostics.export')?<button type="button" className="secondary-button" onClick={()=>open({kind:'tool',title:'诊断日志',id:'diagnostics'},true)}>诊断日志</button>:undefined}/>}
          {candidates.length>0&&<Group>
            <Row title={entry==='network'?'打开网络设置':'打开电视系统设置'} disabled={disabled}
              onClick={()=>void perform('systemSettings','tryEntry',{entry,mode:'open'})}/>
            <Row title="尝试其他打开方式" disabled={disabled}
              onClick={()=>void perform('systemSettings','tryEntry',{entry,mode:'next'})}/>
            {entryState?.hasTried&&<Row title="重新检测入口" disabled={disabled}
              onClick={()=>void perform('systemSettings','tryEntry',{entry,mode:'detect'})}/>}
            {entryState?.hasSaved&&<Row title="恢复默认顺序" disabled={disabled}
              onClick={()=>void perform('systemSettings','resetEntry',entry)}/>}
          </Group>}
        </>;
      }
      if(view.id==='cache'){
        const state=client.frame?.domains.cache;
        const label=String(state?.label||'0.0 MB');
        const bytes=Number(state?.bytes||0);
        const disabled=busy||!canWrite||!state;
        return <><Group>
          <Row title="当前缓存占用" value={label}/>
        </Group>
        <p className="section-note">仅清理壁纸缩略图、图标库缓存与过期临时文件，不会删除已上传壁纸、应用图标和桌面设置。</p>
        <button type="button" className="primary-button" disabled={disabled} onClick={()=>void perform('cache','clear',true)}>
          {bytes>0?`清除缓存（${label}）`:'清除缓存'}
        </button></>;
      }
      if(view.id==='boot-ads')return <BootAds client={client} run={perform} busy={busy}/>;if(view.id==='desktop-switch'||view.id==='guard')return <DesktopSwitch client={client} open={open} run={perform} busy={busy} section={view.keys?.[0]}/>;return <ToolBody client={client} view={view} open={open} run={perform} busy={busy} drafts={drafts.current} pickFile={pickFile} controls={inlineControls} back={back} uploading={!!upload}/>;
    case 'text':return textEditor(view);
    case 'home-info':return homeInfo();
    case 'desktop-fields':{
      const first=page!=='second'||!metadata?.fields.secondBlur,blurMode=metadata?.fields.homeBlurMode;
      const keys=first?home.filter(key=>key!=='homeBlurMode'||Number(v.homeBlur)>0&&blurMode&&!blurMode.disabledReason):second;
      return <div className="desktop-background-controls">
        {metadata?.fields.secondBlur&&<ChoiceField title="调整范围" value={page} onChange={value=>setPage(String(value))}
          options={[{value:'home',title:'首屏'},{value:'second',title:'第二屏'}]}/>}
        {controls(keys,true,{homeBlurMode:'模糊方式'})}
      </div>;
    }
    case 'dock-style':return <Group>{inlineControls(dockFields.filter(key=>key!=='dockMagnification'||v.dockMagnify))}</Group>;
    case 'app-order':return <ChoiceList title="排列顺序" value={v.recentApps?'recent':'manual'}
      options={[{value:'manual',title:'手动'},{value:'recent',title:'最近使用'}]}
      disabled={busy||!canWrite} onChange={value=>void selectValue('recentApps',value==='recent',true)}/>;
    case 'choice':{
      if(view.id==='saverImageSeconds'){
        const field=metadata?.fields.saverImageSeconds;
        return field&&typeof v.saverImageSeconds==='number'?<RotationInterval key={'saver'+v.saverImageSeconds} field={field}
          current={v.saverImageSeconds} secondsSupported disabled={busy||!canWrite||!v.saverImageInterval}
          onApply={async value=>{
            const epoch=viewEpoch.current;
            if(await perform('screensaver','saverImageSeconds',value)&&epoch===viewEpoch.current)back();
          }}/>:null;
      }
      if(view.id==='rotation'||view.id==='rotationSeconds'){
        return rotationField&&typeof rotationValue==='number'?<RotationInterval key={rotationKey+rotationValue} field={rotationField}
          current={rotationValue} secondsSupported={rotationKey==='rotationSeconds'}
          disabled={busy||!canWrite||!!rotationField.disabledReason||v.wallMode!=='rotation'} onApply={value=>void applyRotation(value)}/>:null;
      }
      const field=metadata?.fields[view.id!];if(!field?.options)return null;
      const value=client.value(view.id!)??'';
      if(view.id==='saverContent')return <SaverContentPicker media={mediaRow('previews')} client={client} options={field.options}
        disabled={busy||!!field.disabledReason||!canWrite} hint={field.disabledReason}
        onChange={value=>void selectValue('saverContent',value,true)}
        onClose={()=>{if(nav.current.trail.at(-1)===view)back();}}/>;
      const choices=<ChoiceList title={view.title} options={field.options} value={value}
        disabled={busy||!!field.disabledReason} hint={field.disabledReason}
        onChange={value=>void selectValue(view.id!,value,true)}/>;
      if(view.id==='idle'&&metadata?.fields.saverDoubleOk)return <>
        <Group>{controls(['saverDoubleOk'],false,{saverDoubleOk:fieldPresentation.saverDoubleOk.title})}</Group>
        <div className="setting-section">{choices}</div>
      </>;
      return choices;
    }
    case 'weather-component':{
      const id=view.id==='weather-static'?'weather-static':'weather';
      return <WeatherComponent key={id} client={client} id={id} disabled={busy||!canWrite}
        actionsHost={pageActionsHost} offerStatic={()=>open({kind:'static-weather',title:'下载静态天气壁纸？'},true)}
        apply={()=>perform('wallpaper','weatherComponent',id)} run={action=>perform('components',action,id)}/>;
    }
    case 'media-rotation':
    case 'media':{
      const saver=view.id==='screensaver',uploadTarget=saver?'screensaver':'',type=view.mediaType||'image',types=['image','video'] as const;
      const selectType=(mediaType:'image'|'video')=>navigate(tab,[...nav.current.trail.slice(0,-1),{...view,mediaType}],true);
      const domain=saver?'screensaver':'wallpaper';
      const library=mediaLibrary(saver?v.saverBuiltinHidden:v.wallpaperBuiltinHidden);
      const key=saver?'saverRotationIds':'wallRotationIds';
      if(view.kind==='media-rotation')return metadata?.fields[key]?<MediaRotation key={domain}
        client={client} items={library} initial={type} saver={saver} saved={selection(saver)}
        disabled={busy||!canWrite} actionsHost={pageActionsHost} apply={async ids=>{
          const epoch=viewEpoch.current;
          if(await perform(domain,key,ids)&&epoch===viewEpoch.current)back();
        }}/>:null;
      const items=library.filter(item=>((item.video||item.kind==='video')?'video':'image')===type);
      if(saver&&type==='image')items.unshift(BLACK_BACKGROUND);
      const video=type==='video',all=!saver&&wallUsesAll(video);
      const typedRotation=!!metadata?.fields.wallRotateAll;
      const selected=new Set((saver?v.saverRotating:v.wallSubset)?selection(saver):
        saver?[v.saverMedia]:v.wallMode==='fixed'?[v.wallpaper]:[]);
      const applyMedia=async(id:string)=>{
        const epoch=viewEpoch.current;
        if(await perform(domain,saver?'saverMedia':'wallpaper',id)&&epoch===viewEpoch.current)back();
      };
      return <>
        <div className="media-tabs"><div className="media-type-options" role="tablist" aria-label="素材类型">{types.map((value,index)=><button key={value} id={`media-tab-${value}`} type="button" role="tab" aria-selected={type===value} aria-controls="media-results" tabIndex={type===value?0:-1} onClick={()=>selectType(value)} onKeyDown={event=>tabKey(event,index,types.length,next=>{selectType(types[next]);event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role=tab]')[next]?.focus();})}>{value==='image'?'图片':'视频'}</button>)}</div>
        {metadata?.fields[key]&&<button type="button" className="text-action media-multi" disabled={busy||!canWrite||!library.length}
          onClick={()=>open({kind:'media-rotation',id:view.id,title:'多选',mediaType:type},true)}>多选</button>}
        </div>
        <div id="media-results" role="tabpanel" aria-labelledby={`media-tab-${type}`} tabIndex={0}>
          {!saver&&items.length>1&&(typedRotation||!!v.wallVideo===video)&&<Group>
            <Row icon="ReloadIcon" title={video?'轮换全部视频':'轮换全部图片'} disabled={busy||!canWrite}
              onClick={async()=>{
                const epoch=viewEpoch.current;
                const applied=all||await perform('wallpaper',typedRotation?'wallRotateAll':'wallMode',typedRotation?type:'rotation');
                if(applied&&epoch===viewEpoch.current)back();
              }}>
              {all&&<Icon name="CheckIcon" className="blue"/>}
            </Row>
          </Group>}
          {items.length?<Group>{items.map(item=><div className="media-option" key={item.id}>
            <button className="media-choice" aria-pressed={selected.has(item.id)} disabled={busy||!canWrite}
              onClick={()=>void applyMedia(item.id)}>
              {item.id===BLACK_BACKGROUND.id?<span className="black-thumbnail" aria-hidden="true"/>:
                item.bytes>0&&<ResourceImage src={client.resource(`wallpaper/${encodeURIComponent(item.id)}?v=${encodeURIComponent(item.posterVersion||String(item.bytes))}`)} alt=""/>}
              <span><strong>{item.name}</strong>{item.id!==BLACK_BACKGROUND.id&&<small>{mediaHint(item)}</small>}</span>
              {selected.has(item.id)&&<Icon name="CheckIcon" className="blue"/>}
            </button>
            {item.canRename&&<button className="icon-button" aria-label={`重命名${item.name}`}
              onClick={()=>open({kind:'media-rename',title:'重命名',id:item.id},true)}><Icon name="Pencil1Icon"/></button>}
            {(item.canDelete??item.canRename)&&<button className="icon-button danger" disabled={busy||!canWrite}
              aria-label={`删除${item.name}`} onClick={()=>{setRemoveMedia(item);open({kind:'remove-media',title:'删除素材？'},true);}}>
              <Icon name="TrashIcon"/>
            </button>}
          </div>)}</Group>:<EmptyState icon={type==='image'?'ImageIcon':'VideoIcon'}
            title={type==='image'?'暂无图片':'暂无视频'}/>}
        </div>{wallpaperFiles.length>0&&wallpaperTarget.current===uploadTarget&&
        <button className="secondary-button" disabled={!!upload} onClick={()=>open({kind:'upload-options',title:'上传素材'},true)}>查看上次上传</button>}</>;
    }
    case 'daily':return <DailyWallpaperDetails client={client} disabled={busy}/>;
    case 'upload-options':return <WallpaperUpload key={uploadSelection} files={wallpaperFiles} client={client} target={wallpaperTarget.current} wallMode={String(v.wallMode||'')} drafts={forms.current} actionsHost={uploadActionsHost} onProgress={progress=>setUpload(progress?{...progress,context:feedbackKey(view)}:null)} onCancel={cancel=>{cancelUpload.current=cancel;}}/>;
    case 'image-upload':if(!file)return null;if(fileIntent.current.kind==='icon'){
      const [id,shape]=fileIntent.current.target.split('|');
      return <CoverCrop file={file} shape={shape} currentShape={desktopIconShape(client)} busy={!!upload} appName={allApps.find(app=>app.id===id)?.name} onUpload={prepared=>sendFile(true,prepared)}/>;
    }return <><p className="sheet-intro">{file.name}</p><button className="primary-button" disabled={!!upload} onClick={()=>void sendFile(true)}>{fileIntent.current.kind==='file'?'发送到电视':fileIntent.current.kind==='backup'?'上传并校验备份':'上传并应用'}</button></>;
    case 'movie-wall-source':
      return <MovieWallSettings client={client} onOpen={provider=>open({kind:'movie-wall-provider',title:movieSourceTitles[provider],id:provider},true)}/>;
    case 'movie-wall-provider':{
      const provider=view.id==='smb'||view.id==='plex'?view.id:'feiniu';
      return <MovieWallSourceSettings key={provider} client={client} provider={provider} disabled={busy||!canWrite}
        footerHost={movieWallFooterHost}/>;
    }
    case 'screensaver':return <><Group>{screensaverFields()}</Group>{previewOnTv()}</>;
    case 'wallpaper':return wallpaperSettings();
    case 'holiday-preview':return holidayState&&<>{mediaRow('holiday')}<HolidayPreview client={client} disabled={busy||!canWrite} run={runHoliday}/></>;
    case 'holiday-builtin':return holidayState&&<HolidayBuiltins state={holidayState} disabled={busy||!canWrite} run={runHoliday}/>;
    case 'holiday-mine':return holidayState&&<MyHolidays state={holidayState} open={openHoliday} disabled={busy||!canWrite}/>;
    case 'holiday-edit':return holidayState&&<>{mediaRow('holiday')}<HolidayEditor key={view.id||'new'} client={client} state={holidayState} id={view.id||''} disabled={busy||!canWrite} run={runHoliday} back={back}/></>;
    case 'greeting':return <Group>{inlineControls(['showGreeting','showAvatar'])}<Row title="头像" icon="ImageIcon" value={v.avatar?'已设置':'未设置'} onClick={()=>pickFile('avatar')}/><Row title="问候语内容" icon="MessageSquareTextIcon" value={String(v.greeting||'')} navigate onClick={()=>open({kind:'text',title:'问候语',id:'greeting'},true)}/></Group>;
    case 'dock':{
      const ids=(v.dockApps||[]) as string[],limit=Number(v.dockLimit);
      const pinned=pinnedEntries(homeApps,v).map(app=>app.id),folded=pinned.slice(limit);
      const entry=(id:string)=><Row key={id} title={homeApps.find(app=>app.id===id)?.name||id} icon="DashboardIcon">
        <button className="icon-button" aria-label="上移" disabled={ids.indexOf(id)===0} onClick={()=>moveList('dockApps',id,-1)}><Icon name="ArrowUpIcon"/></button>
        <button className="icon-button danger" aria-label="从首屏移除" onClick={()=>client.update('dockApps',ids.filter(item=>item!==id))}><Icon name="Cross2Icon"/></button>
      </Row>;
      const unavailable=ids.filter(id=>!pinned.includes(id));
      return <><Group title={folded.length?'首屏显示':undefined}>
        {pinned.slice(0,limit).map(entry)}
        {ids.length<limit&&<Row title="添加首屏应用" icon="PlusIcon" navigate onClick={()=>open({kind:'dock-picker',title:'添加首屏应用'},true)}/>}
      </Group>
      {folded.length>0&&<Group title="已收起">{folded.map(entry)}</Group>}
      {unavailable.length>0&&<Group title="暂不可用">{unavailable.map(entry)}</Group>}</>;
    }
    case 'dock-picker':{
      const ids=(v.dockApps||[]) as string[],available=homeApps.filter(app=>!ids.includes(app.id));
      return available.length?<Group>{available.map(app=><Row key={app.id} title={app.name} icon="DashboardIcon"
        onClick={()=>{client.update('dockApps',[...ids,app.id]);back();}}/>)}</Group>
        :<EmptyState icon="PanelBottomIcon" title="暂无可添加的首屏应用"/>;
    }
    case 'buttons':{const ids=(v.homeButtons||[]) as string[],catalog=(metadata?.homeButtonCatalog||[]) as {id:string;title:string}[];return <Group>{ids.map((id,index)=><Row key={id} title={shortcutTitle(id,catalog)} icon={homeButtonIcon(id)}><button className="icon-button" aria-label="上移" disabled={index===0} onClick={()=>moveList('homeButtons',id,-1)}><Icon name="ArrowUpIcon"/></button><button className="icon-button" aria-label="替换" onClick={()=>open({kind:'button-picker',title:'替换首页按钮',id},true)}><Icon name="DotsHorizontalIcon"/></button>{isFolderShortcut(id)&&<button className="icon-button" aria-label="更换文件夹" onClick={()=>openHomeFolder(id)}><Icon name="FolderIcon"/></button>}<button className="icon-button danger" aria-label="移除" onClick={()=>client.update('homeButtons',ids.filter(item=>item!==id))}><Icon name="Cross2Icon"/></button></Row>)}{ids.length<3&&<Row title="添加首页按钮" icon="PlusIcon" navigate onClick={()=>open({kind:'button-picker',title:'添加首页按钮'},true)}/>}</Group>;}
    case 'button-picker':{
      const ids=(v.homeButtons||[]) as string[],catalog=(metadata?.homeButtonCatalog||[]) as {id:string;title:string}[];
      const available=catalog.filter(item=>!shortcutAlreadyAdded(ids,item.id,view.id));
      return available.length?<Group>{available.map(item=><Row key={item.id} title={item.title} icon={homeButtonIcon(item.id)}
        onClick={()=>{if(item.id===FOLDER_SHORTCUT){openHomeFolder(view.id);return;}client.update('homeButtons',view.id?ids.map(id=>id===view.id?item.id:id):[...ids,item.id]);back();}}/>)}</Group>
        :<EmptyState icon="SquareMousePointerIcon" title={view.id?'暂无可替换的首页按钮':'暂无可添加的首页按钮'}/>;
    }
    case 'button-folder-picker':{
      const ids=(v.homeButtons||[]) as string[],revision=client.frame?.revisions.buttons||'',generation=client.frame?.generation||'';
      if(view.keys?.[0]!==revision||view.keys?.[1]!==generation||(view.id?!ids.includes(view.id):ids.length>=3))
        return <EmptyState icon="FolderIcon" title="首页按钮已变化" description="请返回后重新选择。"/>;
      return shortcutFolders(view.id,id=>{
        if(!canWrite||shortcutAlreadyAdded(ids,id,view.id))return;
        client.update('homeButtons',view.id?ids.map(item=>item===view.id?id:item):[...ids,id],0,revision);
        back();
      },!canWrite);
    }
    case 'quick-actions':{
      const ids=quickIds(),id=view.id!;
      if(!ids.includes(id))return <EmptyState icon="DashboardIcon" title="此功能已被移除" description="请关闭后重新选择。"/>;
      const range=isQuickRange(id),items=range?quickRanges(ids):quickButtons(ids),index=items.indexOf(id);
      const catalog=(metadata?.quickCatalog||[]) as QuickItem[];
      const hasCandidate=(replace='')=>catalog.some(item=>isQuickRange(item.id)===range&&canAddQuick(ids,item.id,replace));
      return <fieldset className="connection-controls" disabled={quickWaiting}><Group>
        <Row title="上移" disabled={index===0} onClick={()=>{moveList('quickControls',id,-1);back();}}/>
        <Row title="下移" disabled={index===items.length-1} onClick={()=>{moveList('quickControls',id,1);back();}}/>
        {hasCandidate()&&<Row title={range?'在此后添加调节项':'在此后添加按钮'} navigate onClick={()=>openQuickPicker(range,id)}/>}
        {id!==QUICK_SETTINGS&&<>
          <Row title={range?'替换调节项':'替换快捷按钮'} disabled={!hasCandidate(id)} navigate onClick={()=>openQuickPicker(range,id,true)}/>
          {isFolderShortcut(id)&&<Row title="更换文件夹" navigate onClick={()=>open({kind:'quick-folder-replace',title:'选择文件夹',id,quickRange:false,keys:[quickRevision,quickGeneration]},true)}/>}
          <Row title="移除" danger onClick={()=>{updateQuick(ids.filter(item=>item!==id));close();}}/>
        </>}
      </Group></fieldset>;
    }
    case 'quick-picker':case 'quick-replace':case 'quick-folder-picker':case 'quick-folder-replace':{
      const ids=quickIds(),anchor=view.id,replace=view.kind.endsWith('-replace')?anchor:'';
      const folderPicker=view.kind.startsWith('quick-folder-');
      const catalog=(metadata?.quickCatalog||[]) as QuickItem[],icons=metadata?.quickIcons as QuickIcons|undefined;
      if((anchor&&!ids.includes(anchor))||view.keys?.[0]!==quickRevision||view.keys?.[1]!==quickGeneration)
        return <EmptyState icon="DashboardIcon" title="快捷控制已变化" description="请返回后重新选择。"/>;
      const available=catalog.filter(item=>isQuickRange(item.id)===view.quickRange&&canAddQuick(ids,item.id,replace));
      const choose=(id:string)=>{
        if(quickWaiting||!canAddQuick(ids,id,replace))return;
        if(id===FOLDER_SHORTCUT){
          open({...view,kind:replace?'quick-folder-replace':'quick-folder-picker',title:'选择文件夹'},true);
          return;
        }
        const next=[...ids],index=anchor?next.indexOf(anchor):next.length-1;
        if(replace)next[index]=id;
        else next.splice(index+1,0,id);
        updateQuick(next,view.keys?.[0]);
        close();
      };
      if(folderPicker)return shortcutFolders(replace,choose,quickWaiting||!canWrite);
      return <fieldset className="connection-controls quick-picker" disabled={quickWaiting}>
        {available.length>0?<Group>{available.map(item=><button className="setting-row" key={item.id} onClick={()=>choose(item.id)}>
          <QuickIcon glyph={item.glyph||item.id} icons={icons} fallback={quickGlyph(item.id)} className="row-icon"/>
          <span className="row-title">{item.title}</span>
        </button>)}</Group>:<EmptyState icon={view.quickRange?'MixerHorizontalIcon':'DashboardIcon'}
          title={view.quickRange?'暂无可添加的调节项':'暂无可添加的快捷按钮'}/>}
      </fieldset>;
    }
    case 'app-actions':{
      const app=allApps.find(item=>item.id===view.id);
      if(!app)return <EmptyState icon="DashboardIcon" title="应用已不可用" description="请重新读取列表。"/>;
      const {fullOrder,order}=appOrderContext(),index=order.indexOf(app.id),revision=client.frame?.revisions.dock||'';
      const disabled=!revision||!canWrite||busy;
      function move(direction:number){
        const next=[...order],target=index+direction;
        [next[index],next[target]]=[next[target],next[index]];
        saveAppOrder(fullOrder,next,revision);
        back();
      }
      return <Group>
        {!v.recentApps&&index>=0&&<><Row title="上移" disabled={disabled||index===0} onClick={()=>move(-1)}/>
          <Row title="下移" disabled={disabled||index===order.length-1} onClick={()=>move(1)}/></>}
        <Row title="应用详情" navigate onClick={()=>openApp(app)}/>
      </Group>;
    }
    case 'app':{
      const app=allApps.find(app=>app.id===view.id);
      if(!app)return <EmptyState icon={v.appsLoaded?'DashboardIcon':'ReloadIcon'}
        title={v.appsLoaded?'应用已不可用':'正在读取电视应用…'}
        description={v.appsLoaded?'请返回列表。':undefined}/>;
      const folder=appFolders.folders.find(item=>item.apps.includes(app.id));
      const folderAction=appFolders.enabled&&appFolders.apps.some(item=>item.id===app.id)&&
        <Row title="移到文件夹" icon="FolderIcon" value={folder?.name} navigate disabled={busy||!canWrite}
          onClick={()=>open({kind:'tool',id:'app-folder-destination',title:'移到文件夹',keys:[folder?.id||'',app.id]},true)}/>;
      return <ManagedAppDetail app={app} folderAction={folderAction} image={managedAppImage(app)} busy={busy} onAction={action=>{
        if(action.id==='rename')open({kind:'app-rename',title:'重命名应用',id:app.id},true);
        else if(action.id==='cover')open({kind:'app-icons',title:'更换图标',id:app.id},true);
        else{
          setAppConfirmation({app,action});
          open({kind:'app-confirm',title:applicationActionTitle(action)},true);
        }
      }}/>;
    }
    case 'app-icon-batch':return <IconLibrary client={client} pickFile={pickFile} batch onSaved={back} actionsHost={pageActionsHost}/>;
    case 'app-icons':return <IconLibrary key={view.id} client={client} packageId={view.id} pickFile={pickFile} onSaved={back} actionsHost={pageActionsHost}/>;
    case 'parent-menu':return <Group><Row title={client.frame?.domains.parent?.configured?'验证家长密码':'设置家长密码'} navigate onClick={()=>open({kind:'parent',title:'家长密码',id:client.frame?.domains.parent?.configured?'verify':'setup'},true)}/>{!!client.frame?.domains.parent?.configured&&<><Row title="修改密码" navigate onClick={()=>requireParent(()=>open({kind:'parent',title:'修改家长密码',id:'change'},true))}/><Row title="查看恢复码" onClick={()=>requireParent(()=>void parentRequest('recovery'))}/><Row title="使用恢复码重设" navigate onClick={()=>open({kind:'parent',title:'恢复家长密码',id:'recover'},true)}/></>}</Group>;
    case 'parent':{
      const action=view.id||'verify';
      const setting=['setup','setupManagement','change','recover'].includes(action);
      const retry=Number(client.frame?.domains.parent?.retrySeconds)||0;
      return <form key={action} autoComplete="off" aria-busy={busy} onSubmit={event=>{event.preventDefault();void parentRequest(action);}}>
        {['verify','startManagement','recover'].includes(action)&&<ParentPinInput label={action==='recover'?'恢复码':'家长密码'} value={pin} onChange={setPin}/>}
        {setting&&<><ParentPinInput label="新密码" value={newPin} onChange={setNewPin} autoComplete="new-password"/>
          <ParentPinInput label="再次输入新密码" value={confirmPin} onChange={setConfirmPin} autoComplete="new-password"/></>}
        <div className="confirmation-dialog-actions">
          <button type="button" disabled={busy} onClick={back}>取消</button>
          <button className="confirm-button" disabled={busy||!canWrite||retry>0}>
            {busy?setting?'正在保存…':'正在验证…':setting?'设置密码':action==='startManagement'?'解锁管理':'验证'}
          </button>
        </div>
        {retry>0&&<p className="form-error">请等待 {retry} 秒后重试</p>}
      </form>;
    }
    case 'recovery-code':return <><p className="recovery-code">{recovery}</p><p className="section-note">请由家长单独保存。忘记密码时需要输入此码。</p><button className="primary-button" onClick={()=>{setRecovery('');if(parentContinuation.current)continueParent();else back();}}>已保存恢复码</button></>;
    case 'timer':return <><p className="sheet-intro">{String(client.frame?.domains.childUsage?.timerMessage||'正在读取计时状态')}</p><div className="paired-actions">
      <button type="button" className="primary-button" disabled={busy||!canWrite} onClick={()=>void perform('child','permission')}>在电视授权</button>
      <button type="button" className="secondary-button" onClick={()=>void client.refreshNow()}>检查状态</button>
    </div></>;
    case 'quiz-settings':return quizDraftValue&&<QuizSettingsForm client={client} draft={quizDraftValue} setDraft={draft=>{forms.current.set('quiz:'+String(view.id||''),draft);setQuizDraftValue(draft);}} onCancel={()=>{forms.current.delete('quiz:'+String(view.id||''));back();}} onQuestions={()=>open({kind:'quiz-questions',title:'自定义题目'},true)} onSaved={()=>{forms.current.delete('quiz:'+String(view.id||''));back();}}/>;
    case 'quiz-questions':return client.childManaging?<QuizQuestions client={client} selected={quizSelected} onSelect={ids=>{forms.current.set('quiz-selection',ids);setQuizSelected(ids);}} onEdit={id=>open({kind:'quiz-edit',title:id?'编辑题目':'新增题目',id},true)} onDeleted={id=>setQuizSelected(previous=>{const ids=previous.filter(value=>value!==id);forms.current.set('quiz-selection',ids);return ids;})} onSaved={()=>{forms.current.delete('quiz-selection');back();}}/>:<Group><Row title="家长管理" navigate onClick={openChildManagement}/></Group>;
    case 'quiz-edit':return client.childManaging?<QuizQuestionEditor key={view.id||'new'} client={client} id={view.id||''} drafts={forms.current} onSaved={back} onCancel={back}/>:<Group><Row title="家长管理" navigate onClick={openChildManagement}/></Group>;
    case 'child-rest':return <>{mediaRow('rest')}<ChildRestPicker client={client} value={Number(v.restTheme)} disabled={!client.childManaging||!canWrite||busy} onChange={value=>void selectValue('restTheme',value)}/></>;
    case 'child-apps':{
      const apps=(metadata?.childApps||[]) as TvApp[];
      return apps.length?<Group>{apps.map(app=><button className="setting-row child-app-option" key={app.id} onClick={()=>{setSelectedChild(app.id);back();}}><AppImage app={app} client={client}/><span className="row-title">{app.name}</span>{app.id===(selectedChild||apps[0]?.id)&&<Icon name="CheckIcon" className="blue"/>}</button>)}</Group>
        :<EmptyState icon="PersonIcon" title="暂无可设置规则的应用"/>;
    }
    case 'configuration':return <><p className="section-note">以下设置尚未完整读取，请重新读取电视配置后核对。</p><Group>{missingSettings(metadata,v).map(key=><Row key={key} title={fieldPresentation[key]?.title||key} value={metadata?.fields[key]?'当前值未读取':'定义未读取'}/>)}</Group><button className="secondary-button" onClick={()=>void client.refreshNow()}>重新读取配置</button></>;
    case 'child-time':return timeDraft&&<ChildTime draft={timeDraft} change={draft=>{forms.current.set('time:'+view.id,draft);setTimeDraft(draft);}}
      current={childTimeRule(childSchedule(view.id!))} blocked={busy||!canWrite}
      client={client} pkg={view.id!} cancel={()=>{forms.current.delete('time:'+view.id);back();}}
      save={async rule=>{
        const epoch=viewEpoch.current;
        if(await childRule(view.id!,'settings',rule)&&epoch===viewEpoch.current){forms.current.delete('time:'+view.id);back();}
      }}/>;
    case 'update':return <UpdateSettings client={client} device={metadata?.device} busy={busy}
      action={(field,value)=>void perform('update',field,value)}
      install={sha=>open({kind:'tool-confirm',id:'update',title:'安装更新？',keys:['install'],
        message:JSON.stringify({value:sha,message:'请按电视提示完成安装授权，并在系统安装器确认。安装后重新连接手机，即可核对电视版本。'})},true)}/>;
    case 'about':return metadata&&<AboutSettings client={client} metadata={metadata} visible={!closing}
      tab={(view.id as AboutTab|undefined)||'device'}
      select={id=>navigate(tab,[...nav.current.trail.slice(0,-1),{...view,id}],true)}
      openRecovery={()=>open({kind:'parent-menu',title:'家长密码'},true)}
      openRelease={()=>open({kind:'about-release',title:'版本说明'},true)}
      openLicense={()=>open({kind:'about-license',title:'MIT 许可证'},true)}/>;
    case 'about-release':return metadata?.releaseNotes?<p className="sheet-prose">{String(metadata.releaseNotes)}</p>
      :<EmptyState icon="FileTextIcon" title="暂无版本说明"/>;
    case 'about-license':return metadata?.license?<p className="sheet-prose">{String(metadata.license)}</p>
      :<EmptyState icon="FileTextIcon" title="许可证尚未读取"/>;
    case 'community':return <><ResourceImage className="community-qr" src={client.resource('assets/qq-group.png')} alt="QuietTV 交流群二维码"/><p className="sheet-intro community-number">QQ群 1126775126</p><p className="section-note community-number">入群暗号  Quiet是最好的</p></>;
    case 'theme':return <ChoiceList title="网页主题" options={Object.entries(themeLabels).map(([value,title])=>({value,title}))} value={theme} onChange={value=>chooseTheme(value as Theme)}/>;
    case 'sync':return <>
      {syncMessages.length>0&&<p className="section-note" role="status">{syncMessages.join('。')}</p>}
      {sync.drafts.length>0&&<Group>{sync.drafts.map(draft=><div className="sync-difference" key={draft.key} data-draft-state={draft.state}>
        <strong>{metadata?.fields[draft.key]?.title||draft.key}</strong>
        <p>电视当前值  {settingText(draft.key,draft.televisionValue)}</p>
        <p>手机输入  {settingText(draft.key,draft.value)}</p>
        {draft.error&&<p className="form-error">{draft.error}</p>}
        {draft.state==='checking'&&<p>正在向电视查询这项操作的结果</p>}
        {['conflict','rejected'].includes(draft.state)&&<div className="sync-draft-actions">
          <button className="text-action" disabled={!sync.canDiscard} onClick={()=>client.useTelevision(draft.key)}>采用电视值</button>
          <button className="text-action" disabled={!sync.canReapply} onClick={()=>void client.retry(draft.key,client.frame?.revisions[draft.domain])}>应用此项手机修改</button>
        </div>}
      </div>)}</Group>}
      {client.endedOperation&&<Group>
        <Row title="上次操作" value={client.endedOperation}/>
        <Row title="已在电视查看结果" onClick={()=>client.clearEndedOperation()}/>
      </Group>}
      {ended?<button className="primary-button" onClick={()=>void client.reconnect()}>{client.restoreReview?'重新连接并查看结果':'重新连接'}</button>:
        <button className="secondary-button" disabled={!sync.canRefresh||reconnecting} onClick={()=>void client.refresh()}>{checking?'刷新操作结果':'重新读取电视配置'}</button>}
    </>;
    default:return <p className="section-note">正在读取电视提供的可用操作</p>;
  }}
  function viewTitle(item:View){
    if(item.kind==='screensaver')return '屏保样式';
    if(item.kind==='desktop-fields')return '桌面效果';
    if(item.kind==='quick-actions'&&item.id&&isFolderShortcut(item.id))return shortcutTitle(item.id,(metadata?.quickCatalog||[]) as QuickItem[]);
    if(item.kind==='tool'&&(item.id==='files'||item.id==='file-browser'))return FILE_TRANSFER_TITLE;
    if(item.kind==='tool'&&item.id==='file-detail'){
      const entries=(item.keys?.[1]==='received'?v.receivedFiles:v.sourceFiles) as {id:string;name:string}[]|undefined;
      return entries?.find(file=>file.id===item.keys?.[0])?.name||item.title;
    }
    return item.title;
  }
  function confirmation(item:View){
    const epoch=viewEpoch.current;
    const returnToPage=()=>{if(viewEpoch.current===epoch)back();};
    const blocked=!canWrite||!!upload;
    const detail=error&&<p className="form-error" role="alert">{error}</p>;
    if(item.kind==='static-weather')return <StaticWeatherDownload client={client} busy={busy} disabled={blocked}
      onClose={back} error={error} run={action=>perform('components',action,'weather-static')}/>;
    if(item.kind==='app-confirm'&&appConfirmation){
      const {app,action}=appConfirmation;
      return <AppActionConfirmation request={appConfirmation} current={allApps.find(target=>target.id===app.id)}
        busy={busy} disabled={blocked} error={error} onCancel={back} onDone={returnToPage} onConfirm={async()=>{
          if(['UNINSTALL','systemUninstall'].includes(action.id)&&((client.frame?.domains.apps?.uninstallParentApps||[]) as string[]).includes(app.id)&&!client.frame?.domains.parent?.authorized){
            requireParent(()=>{});return false;
          }
          return perform('apps',action.id,{package:app.id},false);
        }}/>;
    }
    if(item.kind==='remove-media'&&removeMedia){
      const builtin=removeMedia.id===BUILTIN_WALLPAPER;
      const domain=pageView?.id==='screensaver'?'screensaver':'wallpaper';
      return <ConfirmDialog title="删除素材？" busy={busy} disabled={blocked} onCancel={back}
        onConfirm={async()=>{
          const removed=builtin?await perform(domain,'builtinMediaVisible',false,false)
            :await perform('wallpaper','removeMedia',removeMedia.id,false);
          if(removed)returnToPage();
        }}>
        <p className="confirmation-media-name">{removeMedia.name}</p>
        <p>{builtin?'只从当前素材库移除。若正在使用，将改用其他图片。没有图片时使用备用背景。'
          :removalImpact(removeMedia)}</p>{detail}
      </ConfirmDialog>;
    }
    if(item.kind==='quick-reset')return <ConfirmDialog title={item.title} busy={busy} disabled={blocked} destructive={false}
      confirmLabel="恢复默认" busyLabel="正在恢复…" onCancel={back}
      onConfirm={async()=>{if(await perform('quick','reset',true,false)){setQuickDraft(null);setQuickError('');returnToPage();}}}>
      <p>将使用电视端的默认功能和顺序。</p>{detail}
    </ConfirmDialog>;
    if(item.kind==='tool-confirm'){
      const {value,message}=JSON.parse(item.message||'{}') as {value:Value;message:string};
      const id=item.id!,field=item.keys![0];
      const exists=id==='backup'&&['restore','remove'].includes(field)?
        ((v.backups||[]) as {id:string}[]).some(entry=>entry.id===value):
        id==='files'?typeof value==='string'&&(value.startsWith('source-')&&['install','wallpaper'].includes(field)
          ?((v.sourceFiles||[]) as {id:string}[]).some(entry=>entry.id===value.slice(7))
          :((v.receivedFiles||[]) as {id:string}[]).some(entry=>entry.id===value)):true;
      const destructive=field==='remove'||field==='delete';
      const label=id==='files'&&field==='wallpaper'?'应用到电视':field==='restore'?'确认恢复':field==='install'?'确认安装':destructive?'确认删除':item.title.replace(/[？?]$/,'');
      return <ConfirmDialog title={item.title} busy={busy} disabled={blocked||!exists} destructive={destructive}
        confirmLabel={label} busyLabel="正在提交…" onCancel={back}
        onConfirm={async()=>{
          if(!await perform(id,field,value,false)||viewEpoch.current!==epoch)return;
          const parent=nav.current.trail.at(-2);
          if(field==='remove'&&['file-detail','backup-detail'].includes(parent?.id||''))history.go(-2);
          else back();
        }}>
        {exists?<p className="backup-confirm-copy">{message}</p>:<p>此项目已不可用。请返回列表查看。</p>}{detail}
      </ConfirmDialog>;
    }
  }
  function viewFeedback(item:View){
    return <>{taskFeedback(item)}{notice&&noticePersistent&&item.kind!=='update'&&<p className="section-note" role="status">{notice}</p>}
      {error&&view===item&&<p className="form-error" role="alert">{error}</p>}</>;
  }
  if(!metadata)return <main className="quiet-app connect-page" data-theme={light?'light':'dark'}>
    <img className="connect-launcher-icon" src={client.resource('assets/quiettv-assistant-launcher.png')} alt=""/>
    <h1>连接 Quiet TV</h1>
    {client.status==='pairing'?<form className="phone-pairing" onSubmit={event=>{event.preventDefault();void pairPhone();}}>
      <label htmlFor="phone-pairing-code">电视上的 8 位配对码</label>
      <input id="phone-pairing-code" type="text" inputMode="numeric" pattern="[0-9]{8}" maxLength={8} autoComplete="off"
        aria-describedby="pair-help" required value={pairingCode} disabled={pairingBusy} onChange={event=>{setPairingCode(event.target.value.replace(/[^0-9]/g,''));setPairingError('');}}/>
      <button type="submit" className="primary-button" disabled={pairingBusy||pairingCode.length!==8}>{pairingBusy?'正在配对…':'配对'}</button>
      <p id="pair-help" className="section-note">在电视打开「手机扫码设置」查看配对码。配对码过期时，请使用电视当前显示的码。</p>
      {pairingError&&<p className="form-error" role="alert">{pairingError}</p>}
    </form>:<p role="status">{client.problem||'正在连接电视…'}</p>}
    {['ended','offline'].includes(client.status)&&<button className="primary-button" disabled={reconnecting} onClick={()=>void client.reconnect()}>重新连接</button>}
  </main>;
  const overlay=view&&view!==pageView?view:undefined;
  const filePage=pageView?.kind==='tool'&&pageView.id==='files'&&fileSource(pageView)==='received';
  const mediaPage=pageView?.kind==='media'||pageView?.kind==='wallpaper';
  const uploadPage=pageView?.kind==='upload-options';
  const actionPage=pageView?.kind==='media-rotation'||pageView?.kind==='app-icon-batch'||pageView?.kind==='app-icons'||pageView?.kind==='weather-component';
  const mediaTarget=pageView?.id==='screensaver'?'screensaver':'';
  const mediaPickerDisabled=!!upload||!canWrite;
  const currentFolderName=pageView?.id==='app-folder-detail'
    ?appFolders.folders.find(folder=>folder.id===pageView.keys?.[0])?.name:undefined;
  const pageTitle=currentFolderName||(pageView?viewTitle(pageView):'');
  const syncControl=<button type="button" className={`sync-status ${syncStatus}`} aria-label={`同步状态  ${syncLabels[syncStatus]}`} aria-disabled={!reviewSync}
    onClick={()=>reviewSync&&open({kind:'sync',title:'设置同步'},true)}>
    <Icon name={syncStatus==='synced'?'CheckCircledIcon':syncStatus==='saving'?'UpdateIcon':'ExclamationTriangleIcon'}/>{syncLabels[syncStatus]}
  </button>;
  return <div ref={root} className="quiet-app" onPointerDownCapture={event=>{event.currentTarget.dataset.inputModality='pointer';}}
    onKeyDownCapture={event=>{event.currentTarget.dataset.inputModality='keyboard';}} data-ended={ended} data-sync-connection={sync.connection.state}
    data-sync-receipt={sync.receipt.state} data-restore-state={client.restoreStatus.phase} data-preview-page={previewOnPage} data-theme={light?'light':'dark'}>
    <header ref={header} className={pageView?'app-header subpage-header':'app-header'}>
      {pageView?<div className="subpage-heading">
        <button type="button" className="icon-button" aria-label="返回上一级" onClick={back}><Icon name="ChevronLeftIcon"/></button>
        <h1 ref={pageHeading} tabIndex={-1} title={pageTitle}>{pageTitle}</h1>
        {syncControl}
      </div>:<>
        <div className="device-line">
          <Icon name="DesktopIcon"/><span>{metadata.device.name}</span><span className="device-version">Quiet TV {metadata.device.version}</span>
          {syncControl}
          <button className="icon-button theme-button" aria-label="网页主题" onClick={()=>open({kind:'theme',title:'网页主题'},true)}><Icon name={light?'MoonIcon':'SunIcon'}/></button>
        </div>
        <div className="main-tab-carousel"><div className="tabs-track"><div role="tablist" aria-label="设置分类">
          <span className="tab-indicator" aria-hidden="true"/>
          {tabs.map((title,index)=><button key={title} role="tab" id={`setting-tab-${index}`} tabIndex={tab===index?0:-1} aria-selected={tab===index} aria-controls="setting-page"
            onClick={()=>changeTab(index)} onKeyDown={event=>tabKey(event,index,tabs.length,next=>{
              changeTab(next);document.getElementById(`setting-tab-${next}`)?.focus();
            })}>{title}</button>)}
        </div></div></div>
      </>}
    </header>
    <section ref={preview} className="pinned-desktop-preview" hidden={!previewOnPage} inert={!previewOnPage}>
      <div className="preview-label">
        <h2>{pairedPreview?'手机预览':saverPreviewOnPage?'手机屏保预览':'手机桌面预览'}</h2>
        {previewOnPage&&!saverPreviewOnPage&&<div className="preview-actions">
          <button type="button" className="text-action desktop-refresh" aria-label="刷新桌面显示" aria-busy={desktopRefreshing}
            disabled={desktopRefreshing||busy||sync.saving||!canWrite||!!upload} onClick={()=>void refreshDesktop()}><Icon name="ReloadIcon"/>{desktopRefreshing?'刷新中…':'刷新'}</button>
          {!pairedPreview&&pageView?.kind!=='desktop-fields'&&<PreviewPagePicker value={page} onChange={value=>{
            setPage(value);
            if(desktopCategory==='apps'&&desktopSection)setDesktopSection(value==='second'?'second':'dock');
          }}/>}
        </div>}
      </div>
      {previewOnPage&&<ResourceImageRefresh.Provider value={desktopPreviewVersion}>
        {pairedPreview?<BackgroundPreviews client={client} suspended={!!upload} openSaver={()=>choose('saverContent')} openWallpaper={openWallpaper}/>:
          saverPreviewOnPage?<SaverPreview client={client} suspended={!!upload}/>:
          holidayExpanded&&desktopCategory==='home'&&page!=='second'&&holidayState?
            <HolidayDesktop key={desktopPreviewVersion} client={client} theme={holidayState.next?.theme}
              title={holidayState.next?.title} wish={holidayState.next?.wish}/>:
            <Preview client={client} page={page} showDockSlots={desktopCategory==='apps'&&desktopSection==='dock'} suspended={!!upload}/>}
      </ResourceImageRefresh.Provider>}
      {showDesktopTabs&&<div className="desktop-category-tabs">
        <div className="desktop-category-track" role="tablist" aria-label="桌面显示分组">
          <span className="tab-indicator" aria-hidden="true"/>
          {desktopCategories.map(([id,title],index)=><button type="button" key={id} role="tab" id={`desktop-category-${id}`}
            aria-controls="desktop-category-content" aria-selected={desktopCategory===id} tabIndex={desktopCategory===id?0:-1}
            onClick={()=>selectDesktopCategory(id)} onKeyDown={event=>tabKey(event,index,desktopCategories.length,next=>{
              const category=desktopCategories[next][0];
              selectDesktopCategory(category);
              const target=document.getElementById(`desktop-category-${category}`);
              target?.focus({preventScroll:true});
            },false)}>{title}</button>)}
        </div>
      </div>}
    </section>
    <div ref={scroll} className="page-scroll" data-testid="mobile-scroll">
      <main id="setting-page" className={`page-content${pageView?' subpage-content':''}`} role={pageView?undefined:'tabpanel'} aria-labelledby={pageView?undefined:`setting-tab-${tab}`}>
        {(!overlay||confirmViews.has(overlay.kind)||overlay.kind.endsWith('-rename'))&&syncFeedback()}
        {!pageView&&missingSettings(metadata,v).length>0&&<button className="sync-banner" onClick={()=>open({kind:'configuration',title:'设置读取不完整'})}>
          <Icon name="ExclamationTriangleIcon"/><span>部分设置尚未完整读取</span><Icon name="ChevronRightIcon"/>
        </button>}
        {pageView?<>
          <fieldset className="connection-controls" disabled={ended||client.restoring}>{sheet(pageView)}</fieldset>
          {viewFeedback(pageView)}
        </>:<>
          {taskFeedback(undefined)}{!view&&notice&&noticePersistent&&<p className="section-note" role="status">{notice}</p>}
          {!view&&error&&<p className="form-error" role="alert">{error}</p>}
          <fieldset ref={content} className="connection-controls" disabled={ended||client.restoring}>
            {tab===0?<div id="desktop-category-content" role="tabpanel" aria-labelledby={`desktop-category-${desktopCategory}`}>{desktop()}</div>:tab===1?quick():tab===2?apps():tab===childTab?children():tab===generalTab?general():help()}
          </fieldset>
        </>}
      </main>
    </div>
    {(filePage||mediaPage||uploadPage)&&<footer ref={footer} className={mediaPage?'page-footer paired-actions':filePage?'page-footer file-transfer-footer':'page-footer'}>
      {uploadPage?<div ref={setUploadActionsHost}/>:mediaPage?<>
        <button type="button" className="primary-button" disabled={mediaPickerDisabled}
          onClick={()=>pickFile('wallpaper',mediaTarget)}>从相册选</button>
        <button type="button" className="secondary-button" disabled={mediaPickerDisabled}
          onClick={()=>pickFile('wallpaper',mediaTarget,true)}>从文件选择</button>
      </>:<button type="button" className="primary-button" disabled={busy||!!upload||!canWrite}
        onClick={()=>pickFile('file')}>发送到电视</button>}
    </footer>}
    {actionPage&&<footer ref={footer} className="page-footer action-page-footer"><div ref={setPageActionsHost}/></footer>}
    <input ref={fileInput} type="file" hidden onChange={event=>{
      const chosen=Array.from(event.target.files||[]),selected=chosen[0];event.target.value='';if(!selected)return;
      setFile(selected);
      if(fileIntent.current.kind==='wallpaper'){
        forms.current.delete('wallpaper-upload');
        wallpaperTarget.current=fileIntent.current.target;
        setWallpaperFiles(chosen);setUploadSelection(value=>value+1);
      }
      open({kind:fileIntent.current.kind==='wallpaper'?'upload-options':'image-upload',
        title:fileIntent.current.kind==='avatar'?'上传头像':fileIntent.current.kind==='icon'?'上传图标':fileIntent.current.kind==='file'?'发送文件':fileIntent.current.kind==='backup'?'导入备份':'上传素材'},true);
    }}/>
    {overlay?.kind==='media-rename'&&<MediaRename key={overlay.id} client={client} id={overlay.id!} drafts={forms.current} onCancel={back} onSaved={back}/>}
    {overlay?.kind==='app-rename'&&<AppRename key={overlay.id} client={client} id={overlay.id!} drafts={forms.current} onCancel={back} onSaved={back}/>}
    {overlay&&confirmViews.has(overlay.kind)&&confirmation(overlay)}
    {overlay&&(shortForms.has(overlay.kind)||overlay.kind==='parent'&&['verify','startManagement'].includes(overlay.id||''))&&
      <FormDialog key={viewKey(overlay)} title={overlay.title} onClose={back} busy={busy}>
        <fieldset className="connection-controls" disabled={ended||client.restoring}>{sheet(overlay)}</fieldset>{viewFeedback(overlay)}
      </FormDialog>}
    {overlay&&overlay.kind!=='app-rename'&&overlay.kind!=='media-rename'&&!confirmViews.has(overlay.kind)&&!shortForms.has(overlay.kind)&&!(overlay.kind==='parent'&&['verify','startManagement'].includes(overlay.id||''))&&
      <Sheet title={viewTitle(overlay)} nested={trail.length>1} closing={closing} pageKey={viewKey(overlay)} direction={sheetDirection.current}
        onBack={back} onClose={close} onExited={finishClose}
        className={overlay.kind==='movie-wall-provider'?'movie-wall-provider-sheet':undefined}
        footer={overlay.kind==='movie-wall-provider'?<div ref={setMovieWallFooterHost}/>:undefined}>
        {overlay.kind!=='sync'&&syncFeedback()}
        <fieldset className="connection-controls" disabled={overlay.kind!=='sync'&&(ended||client.restoring)}>{sheet(overlay)}</fieldset>
        {viewFeedback(overlay)}
      </Sheet>}
  </div>;
}
