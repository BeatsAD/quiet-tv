import { holidayMotion } from './holidayMotion.js';

const asset=name=>'assets/holiday-'+name+'.png';
export const themes=[
  {id:'spring',name:'春节',title:'新春快乐',wish:'迎春接福　万事如意',still:7.05},
  {id:'lantern',name:'元宵节',title:'元宵快乐',wish:'灯火可亲　汤圆正甜',still:0},
  {id:'dragon',name:'端午节',title:'端午安康',wish:'粽叶飘香　乘风破浪',still:0},
  {id:'moon',name:'中秋节',title:'中秋快乐',wish:'月满人间　阖家团圆',still:4.42},
  {id:'national',name:'国庆节',title:'国庆快乐',wish:'山河锦绣　盛世长安',still:0},
  {id:'new-year',name:'元旦',title:'元旦快乐',wish:'新岁开启　万象更新',still:6.1},
  {id:'christmas',name:'圣诞节',title:'圣诞快乐',wish:'愿你的冬日温暖明亮',still:2.97},
  {id:'labor',name:'五一劳动节',title:'五一劳动节',wish:'向每一位认真生活的劳动者致敬',still:0},
  {id:'double-ninth',name:'重阳节',title:'重阳安康',wish:'秋光正好　愿长辈平安康健',still:0},
  {id:'qixi',name:'七夕节',title:'七夕快乐',wish:'星河有约　岁岁相逢',still:0},
  {id:'mother',name:'母亲节',title:'母亲节快乐',wish:'谢谢你，把爱放进每一天',still:0},
  {id:'father',name:'父亲节',title:'父亲节快乐',wish:'想起你扶住我那一下，就很安心',still:0},
  {id:'valentine',name:'情人节',title:'情人节快乐',wish:'想把今天的甜蜜留给你',still:0},
  {id:'birthday',name:'生日',title:'生日快乐',wish:'愿所有期待如约而至',still:0},
  {id:'wedding',name:'结婚纪念日',title:'纪念日快乐',wish:'愿我们把平凡日子过成纪念日',still:0},
  {id:'eve',name:'除夕',title:'除夕团圆',wish:'围炉守岁　共待春来',still:0},
  {id:'small-year',name:'小年',title:'小年快乐',wish:'尝一口甜　盼一个年',still:0},
  {id:'laba',name:'腊八节',title:'腊八安康',wish:'一碗热粥　年味渐浓',still:0},
  {id:'qingming',name:'清明',title:'清明',wish:'一枝新柳　遥寄思念',still:0},
  {id:'winter-solstice',name:'冬至',title:'冬至安康',wish:'长夜渐短　人间向暖',still:0},
  {id:'women',name:'妇女节',title:'妇女节快乐',wish:'愿你按自己的心意，过喜欢的日子',still:0},
  {id:'youth',name:'青年节',title:'青年节快乐',wish:'愿你始终有出发的勇气',still:0},
  {id:'children',name:'儿童节',title:'儿童节快乐',wish:'今天，大人也可以当小孩',still:0},
  {id:'teachers',name:'教师节',title:'教师节快乐',wish:'谢谢您，陪我读懂这个世界',still:0},
  {id:'easter',name:'复活节',title:'复活节快乐',wish:'愿每个清晨都有新的盼望',still:0},
  {id:'halloween',name:'万圣节前夜',title:'万圣夜快乐',wish:'点亮南瓜灯　等你来讨糖',still:0},
  {id:'thanksgiving',name:'感恩节',title:'感恩节快乐',wish:'谢谢你，陪我过平常的日子',still:0},
];
export const icon=theme=>asset(theme.id+'-art');

function smooth(start,end,n){
  const u=Math.min(1,Math.max(0,(n-start)/(end-start)));
  return u*u*(3-2*u);
}

// The stock lettering includes its own shadow. Custom messages replace just the second line.
function lettering(g,images,theme,title,wish,alpha,offset){
  const painted=images.words&&title===theme.title;
  const x=images.art?(title.length>=5?864:873):960;
  g.save();
  g.globalAlpha=alpha;
  g.translate(0,offset);
  g.textAlign='center';g.textBaseline='middle';
  g.shadowColor='rgba(4,10,20,.85)';g.shadowBlur=6;g.shadowOffsetY=2;
  if(painted){
    g.save();g.shadowColor='transparent';
    const h=wish===theme.wish?357:225;
    g.drawImage(images.words,0,0,605,h,545,308,605,h);
    g.restore();
  }else{
    g.font='bold 90px serif';g.fillStyle='#fff2dc';
    g.fillText(title,x,wish?453:484,images.art?550:990);
  }
  if(wish&&(!painted||wish!==theme.wish)){
    const width=images.art?540:930;
    let size=32,lines;
    do{
      g.font=size+'px serif';
      lines=[''];
      for(const ch of wish){
        const last=lines.length-1;
        if(ch==='\n'||(lines[last]&&g.measureText(lines[last]+ch).width>width))lines.push(ch==='\n'?'':ch);
        else lines[last]+=ch;
      }
      if(lines.length*size*1.22<=126||size<=16)break;
      size--;
    }while(true);
    g.fillStyle='#fff2d9';
    lines.forEach((line,i)=>g.fillText(line,x,563+i*size*1.22,width));
  }
  g.restore();
}

export function showGreeting(canvas,id,title,wish,play,bar,placement){
  const g=canvas.getContext('2d'),theme=themes.find(t=>t.id===id);
  if(!g||!theme)return ()=>{};
  const images={};
  let disposed=false,raf=0;
  const ready=[];
  function load(key,name){
    const img=new Image();
    img.src=asset(name);
    ready.push(img.decode().then(()=>{images[key]=img;}));
  }
  load('art',id+'-art');load('words',id+'-words');
  if(id==='christmas'){load('santa','santa');load('deer','deer');}
  if(id==='moon')load('change','change');
  const clear=()=>g.clearRect(0,0,canvas.width,canvas.height);
  clear();
  if(bar)bar.style.transform='scaleX(0)';
  Promise.allSettled(ready).then(results=>{
    if(disposed)return;
    if(results.some(r=>r.status!=='fulfilled')){delete images.words;delete images.art;}
    const move=images.art&&theme.still?holidayMotion(g,images,id,placement.textOffset):null;
    const start=performance.now();
    function frame(now){
      if(disposed)return;
      const t=play?Math.max(0,Math.min(9,(now-start)/1000)):theme.still;
      if(bar)bar.style.transform='scaleX('+t/9+')';
      if(play&&t>=9){clear();return;}
      if((move&&t>.08)||(!move&&now===start)){
        clear();g.save();
        const scale=placement.scale*canvas.width;
        g.translate(placement.x*canvas.width,placement.y*canvas.height);
        g.scale(scale,scale);
        g.beginPath();g.rect(0,0,1920,754);g.clip();
        if(move)move(id,t,smooth(.08,1.02,t)*(1-smooth(7.82,8.9,t)));
        else if(images.art)g.drawImage(images.art,1150,148);
        g.translate(placement.textOffset,0);
        lettering(g,images,theme,title||theme.title,wish??theme.wish,
          move?smooth(.46,1.32,t)*(1-smooth(7.68,8.62,t)):1,move?Math.round(10*(1-smooth(.42,1.35,t))):0);
        g.restore();
      }
      if(play)raf=requestAnimationFrame(frame);
    }
    frame(start);
  });
  return ()=>{disposed=true;cancelAnimationFrame(raf);clear();};
}
