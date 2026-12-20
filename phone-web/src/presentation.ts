import type { Metadata, Task, Value } from './api';

// Names remain useful when a required field is absent, rather than silently losing its row.
export const fieldPresentation:Record<string,{title:string;icon?:string}>={
  childEnabled:{title:'儿童模式'},homeButtons:{title:'首页按钮'},quickControls:{title:'快捷控制'},dockApps:{title:'首屏应用'},gridOrder:{title:'第二屏应用顺序'},wallpaper:{title:'桌面背景'},saverMedia:{title:'屏保素材'},greeting:{title:'问候语'},cityCode:{title:'天气城市'},
  homeBlurMode:{title:'首页模糊方式'},homeBlur:{title:'模糊度'},homeBrightness:{title:'亮度'},homeFade:{title:'淡入时间'},
  secondBlur:{title:'模糊度'},secondBrightness:{title:'亮度'},secondFade:{title:'淡入时间'},secondNames:{title:'第二屏应用名称'},secondHideHomeApps:{title:'第二屏隐藏首屏应用'},
  recentApps:{title:'第二屏按最近使用排序'},autoOpenUsb:{title:'在桌面插入 U 盘时自动打开'},
  layout:{title:'桌面布局',icon:'DashboardIcon'},iconShape:{title:'图标外形'},
  dockScale:{title:'应用栏大小'},dockMagnification:{title:'放大幅度'},dockLimit:{title:'首屏应用数量'},secondColumns:{title:'每行应用数'},dockMagnify:{title:'聚焦放大'},glassStyle:{title:'全局玻璃效果'},globalGlass:{title:'全局玻璃效果'},dockBackground:{title:'应用栏背景'},
  showGreeting:{title:'显示问候语'},showAvatar:{title:'显示头像'},showTime:{title:'时间'},showDate:{title:'日期'},showSeconds:{title:'显示秒数'},showLunarDate:{title:'显示农历'},homeApps:{title:'首页应用区域'},appNames:{title:'首页应用名称'},appFocusStyle:{title:'应用焦点样式'},
  weatherEnabled:{title:'天气',icon:'SunIcon'},autoLocation:{title:'自动定位',icon:'TargetIcon'},provider:{title:'天气来源',icon:'LayersIcon'},
  keySounds:{title:'按键音',icon:'SpeakerLoudIcon'},keySoundTheme:{title:'按键音色'},wallSound:{title:'背景声音'},wallVolume:{title:'壁纸音量'},wallMode:{title:'切换方式'},rotation:{title:'轮换间隔'},dayNight:{title:'随昼夜变化'},weatherQuality:{title:'天气画质上限'},
  idle:{title:'自动屏保'},saverDoubleOk:{title:'双击确认键进入屏保'},saverContent:{title:'屏保内容'},saverSound:{title:'屏保声音'},saverVolume:{title:'屏保音量'},quickControlVisibility:{title:'快捷控制按钮'},saverClock:{title:'显示时钟'},saverWeather:{title:'显示天气'},
  quizInterval:{title:'答题间隔'},quizGrade:{title:'年级'},restTheme:{title:'休息屏保'},boot:{title:'开机去向'},bootWakeEnabled:{title:'待机唤醒后也打开应用'},volume:{title:'音量'},
};

export const desktopFieldIcons: Readonly<Partial<Record<string,string>>> = {
  keySoundChoice:'SpeakerLoudIcon',layout:'DashboardIcon',topShelf:'LayoutTemplateIcon',glassStyle:'LayersIcon',globalGlass:'LayersIcon',dockGlass:'LayersIcon',homeBlurMode:'BlendIcon',
  homeBlur:'FocusIcon',homeBrightness:'SunIcon',homeFade:'HourglassIcon',
  secondBlur:'FocusIcon',secondBrightness:'SunIcon',secondFade:'HourglassIcon',
  showGreeting:'MessageCircleIcon',showAvatar:'PersonIcon',showTime:'ClockIcon',
  showSeconds:'TimerIcon',showDate:'NotebookIcon',showLunarDate:'MoonIcon',
  weatherSound:'WallpaperSoundIcon',forecastDays:'CalendarIcon',
  quickControlVisibility:'MixerHorizontalIcon',showHomeQuote:'QuoteIcon',showForecast:'SunIcon',showScreensaverQuote:'QuoteIcon',
  homeApps:'PanelsTopLeftIcon',appNames:'ReaderIcon',appFocusStyle:'FocusIcon',iconShape:'CircleIcon',
  dockLimit:'GridCheckIcon',secondColumns:'GridCheckIcon',dockScale:'MoveHorizontalIcon',dockMagnify:'PlusIcon',
  dockMagnification:'MaximizeIcon',dockBackground:'RectangleHorizontalIcon',
  secondNames:'CaptionsIcon',secondHideHomeApps:'DashboardIcon',recentApps:'ClockIcon',autoOpenUsb:'FolderIcon',
  idle:'AlarmClockIcon',saverDoubleOk:'KeyboardIcon',saverContent:'MonitorPlayIcon',saverSound:'SpeakerLoudIcon',
  saverTimePlacement:'ClockIcon',saverWeatherPlacement:'SunIcon',homeInfo:'ReaderIcon',
  saverClock:'ClockIcon',saverClockPosition:'TargetIcon',saverWeather:'SunIcon',saverWeatherPosition:'MapPinIcon',
  saverFlipSeconds:'TimerIcon',saverFlipSound:'WallpaperSoundIcon',saverSeconds:'TimerIcon',
  saverAnalogClock:'WatchIcon',saverAnalogStyle:'CircleIcon',saverDigitalLayout:'DashboardIcon',
  saverCalendar:'NotebookIcon',saverLunarDate:'MoonIcon',
  keySoundTheme:'WallpaperSoundIcon',wallSound:'SpeakerLoudIcon',wallMode:'Repeat2Icon',
  rotation:'ReloadIcon',dayNight:'MoonIcon',weatherQuality:'MonitorPlayIcon',showMovieInfo:'MonitorPlayIcon',
};

export function timerSummary(state:unknown){return ({OFF:'未开启',CONNECTING:'连接中',READY:'已连接',FAULT:'服务异常',UNKNOWN:'状态待核对'} as Record<string,string>)[String(state)]||'状态待核对';}
export function guardSummary(code:unknown){return ({incomplete:'尚未完成',paused:'已暂停',pending:'待验证',unconfigured:'尚未配置',repair:'需要修复',limited:'能力受限',verified:'已验证可用'} as Record<string,string>)[String(code)]||'无法确认桌面状态';}
export function hasSavedSourceMenu(configuration:unknown){
  const entry=(configuration as {entry?:unknown}|null|undefined)?.entry;
  return entry!==null&&typeof entry==='object'&&'id' in entry;
}

export function taskHasAction(task:Task){return typeof task.result?.download==='string'||typeof task.result?.draftId==='string';}
export function taskNeedsAttention(task:Task){return ['failed','unknown'].includes(task.state)||task.result?.requiresReview===true||task.result?.waitingTelevision===true;}
export function taskIsTransient(task:Task){return task.state==='completed'&&!taskHasAction(task)&&!taskNeedsAttention(task);}

export function visibleTasks(tasks:Task[],domains:string[],dismissed:string[],uploading=false,originating:string[]=[]){
  const latest=new Map<string,Task>();
  for(const task of tasks){
    // Replace the previous outcome before filtering: a later success clears an old failure.
    latest.set(`${task.domain}/${task.kind}`,task);
  }
  return [...latest.values()].filter(task=>{
    if(dismissed.includes(task.id)||task.state==='cancelled'||uploading&&task.kind==='upload')return false;
    // These controls already show their own progress and outcome.
    if(task.domain==='wallpaper'&&task.kind==='dailyRefresh'||task.domain==='apps'&&task.kind==='refresh'||
      task.domain==='desktopSwitch'&&task.kind==='default-selection')return false;
    const applyingDaily=task.domain==='wallpaper'&&task.kind==='dailyApply'&&['queued','running'].includes(task.state);
    const retained=taskHasAction(task)||task.result?.requiresReview===true||task.result?.waitingTelevision===true||applyingDaily;
    if(!originating.includes(task.id)&&!(retained&&domains.includes(task.domain)))return false;
    if(task.domain==='weather'&&task.kind==='refresh')return ['failed','unknown'].includes(task.state);
    return !(task.state==='completed'&&task.domain==='files'&&task.kind==='browse');
  });
}

export function missingSettings(metadata:Metadata|null,values:Record<string,Value>){
  if(!metadata)return [];
  return Object.keys(fieldPresentation).filter(key=>key!=='wallSound'&&(!metadata.fields[key]||values[key]===undefined));
}
