import { AppFilterMenu } from './AppFilterMenu';
import {LiquidGlassLens} from './LiquidGlassLens';
import {movieWall} from './MovieWallSettings';
import { wallpaperWallIds, WallpaperWallPreview } from './WallpaperWall';
import flipSoundUrl from '../../app/src/main/res/raw/flip_clock.wav?no-inline';
import { FlipClock } from './FlipClock';
import { LibraryPreview } from './SaverLibrary';
import { SaverClock, saverClockLayout, type SaverClockTime } from './SaverClock';
import { useCallback, useEffect, useMemo, useId, useRef, useState, type CSSProperties } from 'react';
import type { PhoneClient, Value, App } from './api';
import { DynamicBackground } from './DynamicBackground';
import { Icon, quickGlyph, ResourceImage } from './widgets';
import { isFolderShortcut, shortcutKind } from './quickRules';
import { folderState } from './AppFolderSettings';
import { QuickIcon, type QuickIcons, type QuickItem } from './QuickPreview';
export function PreviewPagePicker({value,onChange}:{value:string;onChange:(value:string)=>void}){
  return <AppFilterMenu preview title="预览页面" options={['首页','第二屏']} value={value==='home'?0:1}
    onChange={index=>onChange(index===0?'home':'second')}/>;
}
export function pinnedEntries(apps:App[],values:Record<string,Value>){
  return ((values.dockApps||[]) as string[]).map(id=>apps.find(app=>app.id===id&&!app.hidden&&!app.disabled&&!app.removed))
    .filter((app):app is App=>!!app);
}
export function dockEntries(apps:App[],values:Record<string,Value>){
  return pinnedEntries(apps,values).slice(0,Number(values.dockLimit));
}

function secondScreenApps(apps:App[],values:Record<string,Value>,pinned:App[]){
  const available=new Map<string,App>();
  for(const app of apps){
    if(!app.hidden&&!app.disabled&&!app.removed&&!available.has(app.id))available.set(app.id,app);
  }
  if(values.homeApps&&values.secondHideHomeApps)for(const app of pinned)available.delete(app.id);
  const ordered=((values.gridOrder||[]) as string[]).map(id=>available.get(id)).filter((app):app is App=>!!app);
  // Keep repeated saved positions, then append unlisted apps in catalogue order.
  for(const app of ordered)available.delete(app.id);
  return [...ordered,...available.values()];
}

type FolderOutlineGeometry = {width:number;height:number;parts:string[]};

function FolderFocusOutline({geometry}:{geometry:FolderOutlineGeometry}){
  const mask=useId();
  const {width,height,parts}=geometry;
  return <svg className="tv-folder-focus-outline" viewBox={`0 0 ${width} ${height}`} aria-hidden="true">
    <defs>
      <mask id={mask} maskUnits="userSpaceOnUse" x={-width} y={-height} width={3*width} height={3*height}>
        <rect x={-width} y={-height} width={3*width} height={3*height} fill="#fff"/>
        <g className="tv-folder-focus-gap" fill="#000" stroke="#000" strokeLinejoin="round">
          {parts.map(path=><path key={path} d={path} vectorEffect="non-scaling-stroke"/>)}
        </g>
      </mask>
    </defs>
    <g className="tv-folder-focus-ring" mask={`url(#${mask})`} fill="#fff" stroke="#fff" strokeLinejoin="round">
      {parts.map(path=><path key={path} d={path} vectorEffect="non-scaling-stroke"/>)}
    </g>
  </svg>;
}

export function dockGeometry(count:number,v:Record<string,Value>){
  const aspect=v.iconShape==='rectangle'?16/9:1,scale=Math.max(70,Math.min(130,Number(v.dockScale??100)));
  if(!count){const width=151.2*scale/100,height=width*203/360;const top=404+151.2*203/360-height;return{left:(960-width)/2,top,focusedTop:top,width,height,cardWidth:width,cardHeight:height,gap:0,padding:0,radius:height*.22,maximum:130};}
  const padding=16.75,labels=v.appNames==='below'?25.6:0;
  const capacity=(864-2*padding-8*Math.max(0,count-1))/count;
  const base=Math.min(aspect===1?96:144,capacity);
  const heightLimit=(540-32.4-(v.appNames==='top-left'?344:280)-2*padding-labels)*aspect;
  const maximum=Math.max(70,Math.min(130,5*Math.floor((Math.min(capacity,heightLimit)/base*100+.001)/5)));
  const cardWidth=base*Math.min(scale,maximum)/100,cardHeight=cardWidth/aspect,gap=count<2?0:Math.max(8,Math.min(20,(864-2*padding-cardWidth*count)/(count-1)));
  const width=cardWidth*count+gap*(count-1)+2*padding,height=cardHeight+2*padding;
  const radius=v.iconShape==='circle'?height/2:cardHeight*(aspect===1?.26:.22)+padding;
  const top=540-32.4-height-labels,zoom=v.dockMagnify?Math.min(Number(v.dockMagnification||100)/100,heightLimit/cardWidth):1;
  const focusedTop=top-cardHeight*(zoom-1);
  return{left:(960-width)/2,top,focusedTop,width,height,cardWidth,cardHeight,gap,padding,radius,maximum};
}
function previewMovie(values:Record<string,Value>){
  const daily=values.dailyWallpaper as {cached?:boolean;sourceId?:string;movie?:{title?:string;summary?:string}}|undefined;
  const movie=daily?.movie;
  return values.showMovieInfo&&values.wallMode==='daily'&&values.wallpaper==='daily'&&values.dailySource==='movie-daily'
    &&daily?.cached&&daily.sourceId==='movie-daily'&&(movie?.title||movie?.summary)?movie:undefined;
}
function quoteFor(values:Record<string,Value>,date:string){
  const quote=values.dailyQuote as {date?:string;text?:string;credit?:string}|undefined;
  return quote?.date===date&&quote.text&&quote.credit?quote:undefined;
}
function Quote({quote}:{quote:NonNullable<ReturnType<typeof quoteFor>>}){
  return <div className="tv-quote"><span>{quote.text}</span><small>{quote.credit}</small></div>;
}
type ForecastDay={condition:string;icon:string;low:number;high:number;label?:string};
type Forecast={today:ForecastDay;tomorrow?:ForecastDay;days?:ForecastDay[];start:number;end:number;fetchedAt:number};
function ForecastRow({label,day,compact}:{label:string;day:ForecastDay;compact:boolean}){
  const code=Number(day.icon);
  return <div className="tv-forecast-day">
    <span>{label}</span>
    <svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
      {code===100?<><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"/></>
        :code===999?<><circle cx="12" cy="12" r="9"/><path d="M12 6v7m0 4h.1"/></>
        :code>=500?<path d="M3 5h15M6 10h15M3 15h15M6 20h15"/>
        :<><path transform={code<300?'translate(0 3)':undefined} d="M5 15C-1 14 1 7 6 8C6 1 16 1 18 8C24 7 25 15 19 15Z"/>
        {code>=400?<path d="M6 18v4m-2-2h4m4-2v4m-2-2h4m4-2v4m-2-2h4"/>
          :code>=302&&code<=304?<path d="M13 16l-4 4h5l-3 4"/>
          :code>=300?<path d="M7 18l-2 4m7-4-2 4m7-4-2 4"/>:null}</>}
    </svg>
    <span>{day.condition}</span><strong>{compact?`${day.low}–${day.high}°`:`${day.low} – ${day.high}°C`}</strong>
  </div>;
}
export function BackgroundPreviews({client,suspended,openSaver,openWallpaper}:{
  client:PhoneClient;suspended:boolean;openSaver:()=>void;openWallpaper:()=>void;
}){
  const [weatherMirror,setWeatherMirror]=useState<HTMLDivElement|null>(null);
  return <div className="background-previews">
    <div>
      <SaverPreview client={client} suspended={suspended} pairedWeather={setWeatherMirror}/>
      <button type="button" className="change-background" aria-label="更换屏保内容" onClick={openSaver}>
        屏保预览<Icon name="ChevronRightIcon"/>
      </button>
    </div>
    <div>
      <Preview client={client} page="home" suspended={suspended} weatherMirror={weatherMirror}/>
      <button type="button" className="change-background" aria-label="更换桌面壁纸" onClick={openWallpaper}>
        桌面预览<Icon name="ChevronRightIcon"/>
      </button>
    </div>
  </div>;
}

export function Preview({client,page,suspended=false,children,weatherMirror,showDockSlots=false}:{showDockSlots?:boolean;weatherMirror?:HTMLDivElement|null;client:PhoneClient;page:string;suspended?:boolean;children?:React.ReactNode}){
  const [problem,setProblem]=useState(''),[retry,setRetry]=useState(0);const [,tick]=useState(0);
  const v=client.values();
  const style=v.glassStyle;
  const glassStyle=style==='translucent'||style==='frosted'||style==='liquid'?style:
    (v.globalGlass??v.dockGlass??true)?'frosted':'translucent';
  const second=page==='second',gallery=v.layout==='gallery',blur=Number(v[second?'secondBlur':'homeBlur']||0),brightness=Number(v[second?'secondBrightness':'homeBrightness']??100)/100;
  const showSeconds=!!v.showSeconds;
  useEffect(()=>{
    let timer:ReturnType<typeof setTimeout>|undefined;
    const refresh=()=>{if(timer!==undefined)clearTimeout(timer);if(document.hidden||suspended||second||(!v.showTime&&!v.showHomeQuote&&!v.showForecast))return;tick(n=>n+1);const period=showSeconds?1000:60000,offset=Number(client.metadata?.clockOffsetMs||0);timer=setTimeout(refresh,period-((Date.now()+offset)%period));};
    refresh();document.addEventListener('visibilitychange',refresh);return()=>{if(timer!==undefined)clearTimeout(timer);document.removeEventListener('visibilitychange',refresh);};
  },[suspended,second,v.showTime,v.showHomeQuote,v.showForecast,showSeconds,client.metadata?.clockOffsetMs]);
  const apps=(client.metadata?.homeApps||[]) as App[],saved=pinnedEntries(apps,v);
  const limit=Number(v.dockLimit),pinned=saved.slice(0,limit);
  const showSlots=showDockSlots&&!second&&v.homeApps&&limit>0;
  const count=showSlots?limit:pinned.length;
  const previous=Number(client.frame?.domains.dock?.dockLimit??limit);
  const restored=Math.max(0,pinned.length-previous),folded=saved.length-pinned.length;
  const dockHint=showSlots?[
    restored>0?`将恢复 ${restored} 个应用`:'',
    count>saved.length?`还可添加 ${count-saved.length} 个应用`:'',
    folded&&!restored?`${limit<previous?'将':'已'}收起 ${folded} 个应用，可在第二屏使用，增加数量后自动恢复。`:''
  ].filter(Boolean).join('  '):'';
  const selected=second?secondScreenApps(apps,v,pinned):pinned;
  const geometry=dockGeometry(count,v),unit=(n:number)=>`${n/9.6}cqw`,x=(n:number)=>`${n/9.6}%`,y=(n:number)=>`${n/5.4}%`;
  // Match the second screen's 960 × 540 layout and include the last partially visible row.
  const columns=Number(v.secondColumns??v.dockLimit??5),gridAspect=v.iconShape==='rectangle'?16/9:1;
  const available=864/columns-16,gridCardWidth=gridAspect===1?Math.min(96,available):available;
  const gridCardHeight=gridCardWidth/gridAspect;
  const gridRows=Math.ceil((540-24)/(gridCardHeight+42));
  const outline=v.appFocusStyle==='outline';
  const progressive=!second&&v.homeBlurMode==='progressive';
  const movie=second?undefined:previewMovie(v);
  // Match DockLayout.featuredTitleTop; the browser preview draws the unfocused row.
  const titleTop=(top:number)=>Math.min(top+geometry.padding-14,v.dockBackground?top-5:Infinity)-56;
  const applicationTop=!v.homeApps?540:v.appNames==='top-left'&&selected.length?titleTop(geometry.focusedTop):geometry.top;
  const galleryOffset=Math.max(0,Math.min(56,applicationTop-280));
  const now=new Date(Date.now()+Number(client.metadata?.clockOffsetMs||0)),zone=client.metadata?.timeZone||'UTC';
  let time='',date='',lunarKey='';
  try{
    time=now.toLocaleTimeString('zh-CN',{timeZone:zone,hour:'2-digit',minute:'2-digit',...(showSeconds?{second:'2-digit' as const}:{}),hour12:false});
    date=now.toLocaleDateString('zh-CN',{timeZone:zone,month:'long',day:'numeric',weekday:'long'});
    const parts=new Intl.DateTimeFormat('en',{timeZone:zone,year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(now);
    lunarKey=['year','month','day'].map(type=>parts.find(part=>part.type===type)?.value||'').join('-');
  }catch{time='时间暂不可用';}
  const lunar=v.showLunarDate&&v.lunarDateFor===lunarKey?String(v.lunarDate||''):'';
  const showWeather=!!v.weatherEnabled&&!!v.weatherText;
  const quote=!second&&!movie&&v.showHomeQuote?quoteFor(v,lunarKey):undefined;
  const showForecast=!gallery&&!second&&!movie&&!v.showHomeQuote&&v.wallMode==='weather'&&!!v.showForecast;
  const forecast=showForecast?v.forecast as Forecast|undefined:undefined;
  const days=forecast?(forecast.days??[forecast.today,...(forecast.tomorrow?[forecast.tomorrow]:[])]).slice(0,Number(v.forecastDays||2)):[];
  const week=days.length>3;
  const quoteTop=gallery&&quote?y(Math.min(v.showTime?75:97,Math.max(8,applicationTop-258))):undefined;
  const folderOutlines=client.metadata?.folderFocusOutlines as Record<string,FolderOutlineGeometry>|undefined;
  const clipId=useId().replace(/:/g,'');
  const squarePath=v.iconShape==='square'?String(client.metadata?.squareIconPath||''):'';
  const squareClip=squarePath?{clipPath:`url(#${clipId})`,borderRadius:0}:undefined;
  function art(app:App|undefined,height:number,outline=false){
    const radius=v.iconShape==='circle'?'50%':unit(height*(v.iconShape==='square'?.26:.22));
    if(!app)return <div className="tv-app" style={{'--preview-card-radius':radius} as CSSProperties}>
      <div className="tv-cover tv-dock-slot" aria-label="待添加" style={{fontSize:unit(height*.55),...(squareClip?{...squareClip,border:0}:{})}}>+</div>
      {squarePath&&<svg className="tv-folder-focus-outline" viewBox="0 0 1 1" aria-hidden="true"><path d={squarePath} fill="none" stroke="#ffffffd9" strokeWidth={2/height} strokeDasharray={`${5/height} ${4/height}`}/></svg>}
      {v.appNames==='below'&&<span className="tv-app-name">待添加</span>}
    </div>;
    const folderOutline=outline&&app.id.startsWith('quiet:folder:')?folderOutlines?.[String(v.iconShape)]:undefined;
    const focusPath=folderOutline||(outline&&squarePath?{width:1,height:1,parts:[squarePath]}:undefined);
    const circle=v.iconShape==='circle';
    const artwork=v.iconShape==='rectangle'?app.cover:app.tile||app.cover;
    return <div className={`tv-app ${circle?'round-icon':''} ${outline&&!focusPath?'tv-app-focus-outline':''}`}
      style={{'--preview-card-radius':radius} as CSSProperties}>
      <div className={`tv-cover has-custom-cover ${app.coverFit==='contain'?'library-cover':''}`} style={app.coverFit==='contain'?undefined:squareClip}>
        {artwork&&<ResourceImage key={artwork} src={client.resource(artwork)} alt={app.name}/>}
      </div>
      {focusPath&&<FolderFocusOutline geometry={focusPath}/>}
      {(second?v.secondNames:v.appNames==='below')&&<span className="tv-app-name">{app.name}</span>}
    </div>;
  }
  const shortcutFolders=folderState(client).folders;
  const buttonIds=[...((v.homeButtons||[]) as string[]).filter(id=>id!=='settings'&&id!=='control'),...(v.quickControlVisibility==='focus'?[]:['control'])];
  const quickCatalog=(client.metadata?.quickCatalog||[]) as QuickItem[],quickIcons=client.metadata?.quickIcons as QuickIcons|undefined;
  return <><div className={`tv-preview ${second?'second-preview':''} ${gallery?'gallery-layout':''} ${movie?'has-movie-info':''}`} style={{'--movie-offset':unit(galleryOffset)} as CSSProperties} data-glass-style={glassStyle} data-testid="desktop-preview" data-scene={page} data-focus-style={outline?"outline":undefined}>
    {squarePath&&<svg width="0" height="0" style={{position:'absolute'}} aria-hidden="true"><defs>
      <clipPath id={clipId} clipPathUnits="objectBoundingBox"><path d={squarePath}/></clipPath>
    </defs></svg>}
    <DynamicBackground weatherMirror={weatherMirror} client={client} v={v} suspended={suspended} onProblem={setProblem} retry={retry} filter={`brightness(${brightness}) blur(${unit(progressive?0:blur*.48)})`}/>
    {progressive&&blur>0&&<div className="tv-progressive-blur" style={{backdropFilter:`blur(${unit(blur*.54)})`}}/>}
    {movie&&<div className="tv-movie-info" role="group" aria-label="影片信息"><strong className="tv-movie-title">{movie.title}</strong><p className="tv-movie-summary">{movie.summary}</p></div>}
    {!second&&<>
      <div className="tv-information" style={quoteTop?{top:quoteTop}:undefined}>
        <div className="tv-intro">
          {(v.showGreeting||v.showAvatar)&&<span className="tv-greeting">{!!v.showAvatar&&!!v.avatar&&<ResourceImage src={client.resource(String(v.avatar))} alt="头像"/>}{!!v.showGreeting&&<span>{String(v.greeting||v.automaticGreeting||'')}</span>}</span>}
          {showWeather&&<div className="tv-weather-row">
            <span className="tv-weather">{String(v.weatherText)}</span>
          </div>}
        </div>
        <div className="tv-time-row">{v.showTime&&<strong>{time}</strong>}{v.showTime&&v.showDate&&<span className="tv-time-divider"/>}{v.showDate&&<span className="tv-calendar"><span className="tv-date">{date}</span>{lunar&&<span className="tv-lunar-date">{lunar}</span>}</span>}</div>
        {quote&&<Quote quote={quote}/>}
        {showForecast&&(forecast&&forecast.start<=now.getTime()&&now.getTime()<forecast.end&&now.getTime()>=forecast.fetchedAt&&now.getTime()-forecast.fetchedAt<6*3600000?
          <div className={week?'tv-forecast tv-forecast-week':days.some(day=>day.condition.length>4)?'tv-forecast tv-forecast-wide':'tv-forecast'}
            style={week?{width:unit(Math.min(510,days.length*98+20))}:undefined} role="group" aria-label={days.length===2?'今明天气预报':days.length+' 天天气预报'}>
            {glassStyle==='liquid'&&<LiquidGlassLens brightness={brightness}
              blur={progressive?0:blur*.48} suspended={suspended} surface="card"/>}
            {days.map((day,index)=><ForecastRow key={index} compact={week} label={day.label||(index===0?'今天':'明天')} day={day}/>)}
          </div>:
          <div className="tv-forecast tv-forecast-status" role="status" aria-busy={!!v.forecastLoading}>
            {v.forecastLoading?<><Icon name="ReloadIcon"/>正在加载预报</>:'预报暂不可用'}
          </div>)}
      </div>
      <div className="tv-entries">{buttonIds.map(id=><span key={id} className="tv-entry" data-entry={id} aria-label={isFolderShortcut(id)?shortcutFolders.find(folder=>folder.id===id)?.name||'文件夹':undefined}>
        {glassStyle==='liquid'&&<LiquidGlassLens brightness={brightness}
          blur={progressive?0:blur*.48} suspended={suspended} surface="control"/>}
        <QuickIcon glyph={id==='control'?'header-control':quickCatalog.find(item=>item.id===shortcutKind(id))?.glyph||id} icons={quickIcons} fallback={isFolderShortcut(id)?'FolderIcon':quickGlyph(id)}/>
      </span>)}</div>
    </>}
    {!second&&v.homeApps&&v.appNames==='top-left'&&selected.length>0&&<div className="tv-app-title" style={{top:y(titleTop(geometry.top))}}>{selected[0].name}</div>}
    {second?<div className="tv-app-grid" style={{gridTemplateColumns:`repeat(${columns},minmax(0,1fr))`}}>
      {selected.slice(0,columns*gridRows).map((app,i)=><div className="tv-grid-cell" key={app.id} style={{aspectRatio:gridAspect,...(gridAspect===1?{width:unit(gridCardWidth),justifySelf:'center'}:{})}}>
        {art(app,gridCardHeight,outline&&i===0)}
      </div>)}
    </div>:v.homeApps&&count>0&&<div className={`tv-dock ${v.dockBackground?'with-dock-background':''}`} style={{left:x(geometry.left),top:y(geometry.top),width:x(geometry.width),height:y(geometry.height),'--rim-radius':unit(geometry.radius),...(v.dockBackground?{'--app-name-gap':unit(geometry.padding+6)}:{})} as CSSProperties}>{v.dockBackground&&glassStyle==='liquid'&&<LiquidGlassLens brightness={brightness} blur={blur*(progressive ? .54 : .48)} suspended={suspended}/>}{Array.from({length:count},(_,i)=><div className="tv-dock-cell" key={selected[i]?.id??i} style={{left:`${(geometry.padding+i*(geometry.cardWidth+geometry.gap))/geometry.width*100}%`,top:`${geometry.padding/geometry.height*100}%`,width:`${geometry.cardWidth/geometry.width*100}%`,height:`${geometry.cardHeight/geometry.height*100}%`}}>{art(selected[i],geometry.cardHeight,outline&&i===0)}</div>)}</div>}{!second&&!!v.homeApps&&!count&&<div className="tv-empty-card" style={{left:x(geometry.left),top:y(geometry.top),width:x(geometry.width),height:y(geometry.height),gap:unit(24*geometry.width/360)}}>{glassStyle==='liquid'&&<LiquidGlassLens brightness={brightness} blur={blur*(progressive?.54:.48)} suspended={suspended} surface="card"/>}<span className="tv-empty-symbol" style={{width:unit(76*geometry.width/360),height:unit(76*geometry.width/360)}}><Icon name="PlusIcon"/></span><span className="tv-empty-title" style={{fontSize:unit(33*geometry.width/360)}}>添加常用应用</span></div>}
    {children}
  </div>{dockHint&&!problem&&<p className="preview-status" data-warning={folded>0&&!restored} role="status">{dockHint}</p>}
  {problem&&<p className="preview-status" role="status">{problem}<button className="text-action" onClick={()=>setRetry(value=>value+1)}>重试预览</button></p>}</>;
}

export function SaverPreview({client,suspended=false,pairedWeather}:{client:PhoneClient;suspended?:boolean;pairedWeather?:(target:HTMLDivElement|null)=>void}){
  const [problem,setProblem]=useState(''),[retry,setRetry]=useState(0),[,tick]=useState(0);
  const [visible,setVisible]=useState(!document.hidden);
  const v=client.values(), layout=saverClockLayout(v);
  const flipping=v.saverContent==='flip-clock', clockOnly=layout.digital||flipping;
  const offset=Number(client.metadata?.clockOffsetMs||0), zone=client.metadata?.timeZone||'UTC';
  const active=!suspended&&visible;
  const soundAvailable=!pairedWeather&&flipping&&!!v.saverFlipSound;
  const audio=useRef<HTMLAudioElement>(null);
  const [soundEnabled,setSoundEnabled]=useState(false),[soundError,setSoundError]=useState(false);
  const playSound=useCallback(()=>{
    const cue=audio.current;
    if(!cue||document.hidden)return;
    cue.currentTime=0;
    void cue.play().catch(error=>{
      if(error.name==='AbortError'||audio.current!==cue||document.hidden)return;
      setSoundError(true);
      setSoundEnabled(false);
    });
  },[]);
  useEffect(()=>{
    if(!soundAvailable)setSoundEnabled(false);
    if(!active||!soundAvailable||!soundEnabled)audio.current?.pause();
  },[active,soundAvailable,soundEnabled]);
  const seconds=flipping?!!v.saverFlipSeconds:layout.seconds,period=seconds?1000:60000;
  useEffect(()=>{
    const visibility=()=>setVisible(!document.hidden);
    document.addEventListener('visibilitychange',visibility);
    return()=>document.removeEventListener('visibilitychange',visibility);
  },[]);
  useEffect(()=>{
    if(!active)return;
    let timer:ReturnType<typeof setTimeout>;
    const schedule=()=>{
      const remainder=((Date.now()+offset)%period+period)%period;
      timer=setTimeout(()=>{tick(n=>n+1);schedule();},period-remainder);
    };
    schedule();
    return()=>clearTimeout(timer);
  },[active,offset,period]);
  const formatter=useMemo(()=>{
    try{
      return new Intl.DateTimeFormat('en-GB',{
        timeZone:zone,calendar:'gregory',year:'numeric',month:'2-digit',day:'2-digit',
        hour:'2-digit',minute:'2-digit',second:'2-digit',hourCycle:'h23',
      });
    }catch{return null;}
  },[zone]);
  const now=Date.now()+offset;
  const parts=formatter?.formatToParts(now);
  const part=(name:Intl.DateTimeFormatPartTypes)=>parts?.find(p=>p.type===name)?.value||'';
  const dateKey=parts?`${part('year')}-${part('month')}-${part('day')}`:'';
  const quote=!layout.digital&&v.showScreensaverQuote?quoteFor(v,dateKey):undefined;
  const timeLabel=parts?`${part('hour')}:${part('minute')}${seconds?`:${part('second')}`:''}`:'时间暂不可用';
  const time:SaverClockTime={year:Number(part('year')),month:Number(part('month')),day:Number(part('day')),
    hour:Number(part('hour')),minute:Number(part('minute')),second:Number(part('second'))};
  useEffect(()=>{if(active)client.refreshClockMetadata();},[active,client,dateKey]);
  const lunarData=layout.lunar?client.metadata?.saverLunar:undefined;
  const lunar=lunarData?.date===dateKey?lunarData.text:'';
  const monthStarts=lunarData?.date.slice(0,7)===dateKey.slice(0,7)?lunarData.monthStarts:[];
  const posters=v.saverContent==='movie-wall', movies=movieWall(client);
  const wall=posters||v.saverContent==='wall', wallSource=wall?(posters?movies.ids:wallpaperWallIds(client)).join(','):'';
  const follow=v.saverContent==='follow', id=String(follow?v.wallpaper:v.saverMedia);
  const showMedia=!wall&&!clockOnly&&(follow||id!=='blank');
  const media=client.metadata?.wallpapers.find(item=>item.id===id);
  const scene=follow?v:{...v,wallpaper:id,wallMode:'fixed',wallVideo:!!media?.video,previewKey:`${media?.bytes||0}`};
  if(v.saverContent==='greeting')return <LibraryPreview client={client}/>;
  const information=<div className="saver-overlays">
    <div className="saver-overlay-main">
      {flipping&&parts&&<FlipClock time={timeLabel} tick={Math.floor(now/period)} active={active} onLanded={soundAvailable&&soundEnabled?playSound:undefined}/>}
      {layout.composed&&parts&&<SaverClock time={time} timeLabel={timeLabel} layout={layout} lunar={lunar} monthStarts={monthStarts}/>}
      {['top-left','top-right','center','bottom-left','bottom-right'].map(position=><div
        className={`saver-information saver-${position}${layout.composed&&position==='center'?' saver-weather-under-clock':''}`} key={position}>
        {!flipping&&(!layout.composed||!parts)&&(!!v.saverClock||clockOnly)&&(v.saverClockPosition||'center')===position&&
          <strong className={layout.seconds?'saver-time-seconds':undefined}>{timeLabel}</strong>}
        {!!v.saverWeather&&!!v.weatherText&&(v.saverWeatherPosition||'bottom-left')===position&&
          <span className="saver-weather">{String(v.weatherText)}</span>}
      </div>)}
    </div>
    {quote&&<div className="tv-saver-quote"><Quote quote={quote}/></div>}
  </div>;
  return <>
    <div className={`tv-preview saver-preview${flipping?' saver-mechanical':''}${flipping&&seconds?' saver-with-seconds':''}`} aria-label="手机屏保预览">
      {pairedWeather&&follow&&v.wallMode==='weather'?<div className="tv-background" ref={pairedWeather}/>:
        showMedia&&<DynamicBackground client={client} v={scene} filter="none" suspended={!active} onProblem={setProblem} retry={retry}/>}
      {wall?<WallpaperWallPreview key={wallSource+(posters?movies.revision:'')} client={client} source={wallSource}
        posterRevision={posters?movies.revision:undefined} active={active}>{information}</WallpaperWallPreview>:information}
    </div>
    {soundAvailable&&<>
      <audio ref={audio} src={flipSoundUrl} preload="none"/>
      <button className="secondary-button" type="button" disabled={!active} aria-pressed={soundEnabled} onClick={()=>{
        if(soundEnabled){setSoundEnabled(false);return;}
        setSoundError(false);setSoundEnabled(true);playSound();
      }}>{soundEnabled?'关闭预览声音':'试听翻页声音'}</button>
      {soundError&&<p className="section-note" role="status">暂时无法播放，请重新试听。</p>}
    </>}
    {showMedia&&problem&&<p className="preview-status" role="status">{problem}<button className="text-action" onClick={()=>setRetry(value=>value+1)}>重试预览</button></p>}
  </>;
}
