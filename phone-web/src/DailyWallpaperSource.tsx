import { useDailyTask } from './DailyWallpaperRefresh';
import type { PhoneClient } from './api';
import { Icon, Row } from './widgets';

export const dailySourceTitle=(source:string|number,title:string)=>source==='bing-cn'?'每日必应':title;

export function DailyWallpaperSource({client,disabled}:{client:PhoneClient;disabled:boolean}){
  const {busy,source,problem,submit}=useDailyTask(client,disabled,'dailySource');
  const field=client.metadata?.fields.dailySource;
  if(!field?.options)return null;
  return <>{field.options.map(item=>
    <Row key={item.value} title={dailySourceTitle(item.value,item.title)}
      icon={item.value==='movie-daily'?'MonitorPlayIcon':'ImageIcon'} disabled={disabled||busy}
      onClick={()=>void submit(item.value)}>
      {client.value('wallMode')==='daily'&&item.value===source&&<Icon name="CheckIcon" className="blue"/>}
    </Row>)}
    {busy&&<p className="daily-source-status" role="status">正在获取壁纸…</p>}
    {problem&&<p className="form-error" role="alert">{problem}</p>}
  </>;
}
