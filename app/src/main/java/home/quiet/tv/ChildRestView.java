package home.quiet.tv;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.graphics.drawable.shapes.PathShape;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.*;

/** The three quiet storybook endings share native text and remote controls. */
final class ChildRestView extends FrameLayout {
    private static final String[] ART={"forest","cloud","space"};
    private static final String CUP="M3 10h14v6a5 5 0 0 1-5 5H8a5 5 0 0 1-5-5Zm14 1h2a3 3 0 1 1 0 6h-2M6 6V3m4 3V3m4 3V3";
    private static final String LEAF="M20 3C15 6 2 3 4 15c1 6 11 7 15 0 2-4 1-9 1-12ZM3 22l12-12";
    private static final String MOON="M20.5 14.2A9 9 0 0 1 9.8 3.5 9 9 0 1 0 20.5 14.2Z";
    private final int theme,ink,muted,accent;
    private final FrameLayout content;
    private final ImageView background;
    private final TextView brand,eyebrow,title,value,note;
    private final Button leave,parent;
    private final ExecutorService loader=home.quiet.tv.core.QuietExecutors.serial("quiet-child-rest-view",30);
    private final Handler main=new Handler(Looper.getMainLooper());
    private Bitmap bitmap;
    private boolean released,timed,ready;
    private long remainingRest;
    private float scale=1;
    private int layoutWidth,layoutHeight;

    ChildRestView(ManagementUi ui,int theme,Runnable onLeave,Runnable onContinue,Runnable onParent){
        super(ui);this.theme=theme;setTag("child-rest-"+ART[theme]);
        ink=theme==2?UiPalette.TEXT:theme==1?0xff23384e:0xff342c20;
        muted=theme==2?UiPalette.SECONDARY:theme==1?0xff40536a:0xff6a593d;
        accent=theme==2?0xffe5ecff:theme==1?0xff294968:0xff344725;
        setBackgroundColor(theme==2?Color.BLACK:Color.WHITE);
        background=new ImageView(ui);background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        androidx.core.view.ViewCompat.setImportantForAccessibility(background,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);addView(background,new LayoutParams(-1,-1));
        content=new FrameLayout(ui);content.setClipChildren(false);content.setClipToPadding(false);addView(content);
        brand=text("Quiet TV",Color.WHITE,true);eyebrow=text("",muted,false);
        title=text("",ink,true);
        title.setLineSpacing(0,1.13f);if(Build.VERSION.SDK_INT>=28)title.setFallbackLineSpacing(false);
        value=text("",theme==0?0xff43542d:accent,true);value.setSingleLine(true);
        note=text("",muted,false);
        leave=ui.button("",()->{if(ready)onContinue.run();else onLeave.run();});
        leave.setId(androidx.core.view.ViewCompat.generateViewId());leave.setTextColor(theme==2?UiPalette.INK:UiPalette.TEXT);
        parent=ui.button("家长授权",onParent);parent.setId(androidx.core.view.ViewCompat.generateViewId());parent.setTextColor(SettingsFocusDrawable.textColors(muted));
        parent.setContentDescription("家长授权");
        leave.setSingleLine(true);parent.setSingleLine(true);leave.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        parent.setBackgroundDrawable(control(Color.TRANSPARENT));
        parent.setCompoundDrawables(icon("lock-keyhole",parent),null,null,null);
        content.addView(leave);content.addView(parent);
        parent.setNextFocusUpId(leave.getId());parent.setNextFocusDownId(leave.getId());parent.setNextFocusLeftId(leave.getId());parent.setNextFocusRightId(leave.getId());
        leave.requestFocus();
        DesktopMedia.use(ui,"rest");
        home.quiet.components.MediaPacks.get(ui).observe(mediaReady);
    }
    boolean timed(){return timed;}
    boolean countingDown(){return remainingRest>0;}
    long nextTick(){return countingDown()?1+(remainingRest-1)%1000:1000;}
    void countdown(long millis){
        remainingRest=millis;
        long seconds=(millis+999)/1000;
        value.setText(String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60));
    }
    void show(ChildModePolicy.Rule rule,boolean allowGrant){
        timed=rule.mode==ChildModePolicy.DAILY;
        boolean resume=timed&&rule.remaining()>0;
        if(ready!=resume)leave.setPressed(false);
        ready=resume;remainingRest=0;
        value.setVisibility(timed?VISIBLE:GONE);
        if(!timed){
            eyebrow.setText("这一轮观看结束啦");
            eyebrow.setCompoundDrawables(null,null,null,null);
            title.setText(theme==1?"看了这么久，我们休息一下吧":"看了这么久，\n我们休息一下吧");
            note.setText(theme==0?"伸个懒腰，和小熊一起放松一下。":theme==1?"让眼睛歇一歇，和小云朵伸个懒腰。":"小小探险家，也需要休息一下。");
        }else if(ready){
            heading(LEAF,rule.cycling()?"休息好啦":"今日额度已恢复","可以继续看啦");
            value.setText((rule.cycling()?"本轮 ":"今日剩余 ")+minutesLeft(rule.roundRemaining()));
            note.setText(rule.cycling()?"今天还可以看 "+minutesLeft(rule.dailyRemaining()):window(rule));
        }else if(rule.dailyRemaining()==0){
            boolean used=rule.scheduled()||rule.dailyUsed>0;
            String next=nextDay(rule);
            heading(MOON,used?"今天的时间用完啦":"今天不在可用日期内",next.equals("明天")?"我们明天见":"我们下次见");
            value.setText(used?"今天看了 "+rule.dailyUsed/ChildModePolicy.MINUTE+" 分钟":"下次  "+next);
            note.setText(used?nextTime(next,rule.startMinute):window(rule));
        }else if(!rule.inWindow()){
            Calendar now=Calendar.getInstance();
            boolean before=now.get(Calendar.HOUR_OF_DAY)*60+now.get(Calendar.MINUTE)<rule.startMinute;
            heading(MOON,"现在不在观看时段内","我们晚点见");
            value.setText(ChildModePanel.windowLabel(rule));
            note.setText(nextTime(before?"今天":nextDay(rule),rule.startMinute));
        }else{
            heading(CUP,"这一轮看完啦",theme==1?"和云朵一起休息吧":"和小熊一起休息吧");
            countdown(rule.restRemaining());
            long nextRound=Math.min(rule.roundLimit,rule.dailyRemaining());
            note.setText(untilClosing(rule)<remainingRest+nextRound?window(rule):"休息结束后，可以再看 "+minutesLeft(nextRound));
        }
        String label=!timed?"好呀，去休息":ready?"继续观看":"返回桌面";
        leave.setText(label);leave.setContentDescription(timed?label:"好呀，去休息，返回桌面");
        leave.setCompoundDrawables(timed?icon(ready?"play":"left-desktop",leave):null,null,null,null);
        int next=allowGrant?parent.getId():leave.getId();
        leave.setNextFocusDownId(next);leave.setNextFocusUpId(next);leave.setNextFocusLeftId(next);leave.setNextFocusRightId(next);
        if(!allowGrant&&parent.hasFocus())leave.requestFocus();
        parent.setVisibility(allowGrant?VISIBLE:GONE);
        layoutWidth=0;requestLayout();
    }
    private static String window(ChildModePolicy.Rule rule){return rule.endMinute==0?"":"允许观看  "+ChildModePanel.windowLabel(rule);}
    private static String minutesLeft(long time){return (time+ChildModePolicy.MINUTE-1)/ChildModePolicy.MINUTE+" 分钟";}
    private static long untilClosing(ChildModePolicy.Rule rule){
        if(rule.endMinute==0)return Long.MAX_VALUE;
        Calendar end=Calendar.getInstance();long now=end.getTimeInMillis();
        end.set(Calendar.HOUR_OF_DAY,rule.endMinute/60);end.set(Calendar.MINUTE,rule.endMinute%60);
        end.set(Calendar.SECOND,0);end.set(Calendar.MILLISECOND,0);
        return end.getTimeInMillis()-now;
    }
    private static String nextDay(ChildModePolicy.Rule rule){
        Calendar tomorrow=Calendar.getInstance();tomorrow.add(Calendar.DATE,1);
        String next=rule.nextDate();
        return new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(tomorrow.getTime()).equals(next)?"明天":next.substring(5).replace("-"," 月 ")+" 日";
    }
    private static String nextTime(String day,int start){
        if(start==0)return day+"可以再看";
        if(day.equals("明天")&&start>=360&&start<720&&start%60==0)return "明早 "+start/60+" 点可以再看";
        return day+" "+PowerTimer.clock(start)+" 可以再看";
    }
    @android.annotation.SuppressLint("RestrictedApi")
    private void heading(String path,String tag,String message){
        ShapeDrawable glyph=new ShapeDrawable(new PathShape(androidx.core.graphics.PathParser.createPathFromPathData(path),24,24));
        Paint pen=glyph.getPaint();pen.setColor(muted);pen.setStrokeWidth(1.8f);pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
        eyebrow.setCompoundDrawables(glyph,null,null,null);eyebrow.setText(tag);title.setText(message);
    }
    private Drawable icon(String name,TextView text){
        Drawable glyph=androidx.core.graphics.drawable.DrawableCompat.wrap(new QuickControlIcon(name)).mutate();
        androidx.core.graphics.drawable.DrawableCompat.setTintList(glyph,text.getTextColors());return glyph;
    }
    private TextView text(String value,int color,boolean bold){
        TextView v=new TextView(getContext());v.setText(value);v.setTextColor(color);v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);v.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);content.addView(v);return v;
    }
    private Drawable control(int color){
        return new SettingsFocusDrawable(getResources().getDisplayMetrics().widthPixels/960f,100,color,false,theme==2?UiPalette.EDGE:0x1f000000);
    }
    private Drawable primary(){
        GradientDrawable fill=new GradientDrawable();fill.setColor(accent);fill.setCornerRadius(100*scale);
        GradientDrawable ring=new GradientDrawable();ring.setColor(Color.TRANSPARENT);ring.setCornerRadius(100*scale);
        ring.setStroke(Math.max(1,Math.round(4*scale)),theme==2?Color.WHITE:accent);
        int inset=Math.round(9*scale);
        LayerDrawable focus=new LayerDrawable(new Drawable[]{ring,fill});focus.setLayerInset(1,inset,inset,inset,inset);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused,android.R.attr.state_window_focused},focus);
        states.addState(new int[]{android.R.attr.state_pressed},focus);
        states.addState(new int[0],new InsetDrawable(fill.getConstantState().newDrawable(),inset));
        return states;
    }
    private void centeredIcon(TextView text,int size,int gap){
        Drawable glyph=text.getCompoundDrawables()[0];
        int width=Math.round(size*scale),spacing=Math.round(gap*scale);
        glyph.setBounds(0,0,width,width);text.setCompoundDrawables(glyph,null,null,null);text.setCompoundDrawablePadding(spacing);
        int group=width+spacing+(int)Math.ceil(text.getPaint().measureText(text.getText().toString()));
        int inset=Math.max(0,(text.getLayoutParams().width-group)/2-2);text.setPadding(inset,0,inset,0);
    }
    private void place(View v,float x,float y,float w,float h,float font){
        LayoutParams p=new LayoutParams(Math.round(w*scale),Math.round(h*scale));p.leftMargin=Math.round(x*scale);p.topMargin=Math.round(y*scale);v.setLayoutParams(p);
        if(v instanceof TextView)((TextView)v).setTextSize(TypedValue.COMPLEX_UNIT_PX,font*scale);
    }
    private void placeTimer(){
        eyebrow.setGravity(Gravity.CENTER);title.setGravity(Gravity.CENTER);note.setGravity(Gravity.CENTER);value.setGravity(Gravity.CENTER);
        boolean counting=countingDown();
        if(theme==1){
            place(eyebrow,360,548,1200,56,31);place(title,220,610,1480,94,66);
            place(value,360,711,1200,114,counting?104:68);
            place(note,270,833,1380,62,32);place(leave,726,916,468,111,36);place(parent,1510,933,280,76,30);
        }else{
            int x=theme==0?1116:120;
            place(eyebrow,x,163,708,62,35);place(title,x,237,708,110,74);
            place(value,x,counting?357:348,708,166,counting?141:78);
            place(note,x,counting?530:512,708,66,34);
            place(leave,x+103,counting?635:618,503,123,40);place(parent,x+204,counting?775:758,300,76,30);
        }
        float valueWidth=value.getPaint().measureText(value.getText().toString());
        int space=value.getLayoutParams().width;
        if(valueWidth>space)value.setTextSize(TypedValue.COMPLEX_UNIT_PX,value.getTextSize()*(space-2)/valueWidth);
        centeredIcon(eyebrow,42,15);centeredIcon(leave,40,19);centeredIcon(parent,30,14);
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);
        if(w!=layoutWidth || h!=layoutHeight){
        float nextScale=Math.min(w/1920f,h/1080f);
        if(layoutHeight==0||nextScale!=scale){scale=nextScale;leave.setBackgroundDrawable(primary());}
        layoutWidth=w;layoutHeight=h;
        LayoutParams board=new LayoutParams(Math.round(1920*scale),Math.round(1080*scale),Gravity.CENTER);content.setLayoutParams(board);
        place(brand,72,48,480,60,44);
        if(timed)placeTimer();
        else{
        eyebrow.setPadding(0,0,0,0);eyebrow.setGravity(Gravity.CENTER_VERTICAL);title.setGravity(Gravity.CENTER_VERTICAL);note.setGravity(Gravity.CENTER_VERTICAL);
        if(theme==0){place(eyebrow,1140,194,708,62,40);place(title,1140,278,708,246,88);place(note,1140,540,708,86,36);place(leave,1190,684,590,140,42);place(parent,1330,858,320,76,34);}
        else if(theme==1){
            eyebrow.setGravity(Gravity.CENTER);title.setGravity(Gravity.CENTER);note.setGravity(Gravity.CENTER);
            place(eyebrow,300,572,1320,62,40);place(title,160,644,1600,120,80);place(note,280,774,1360,68,36);place(leave,704,858,512,112,40);place(parent,1610,968,240,70,30);
        }else{place(eyebrow,128,220,850,66,40);place(title,128,290,850,250,92);place(note,128,550,850,74,36);place(leave,128,664,640,124,42);place(parent,128,818,310,76,34);}
        centeredIcon(parent,24,16);
        int padding=Math.round(18*scale);leave.setPadding(padding,0,padding,0);
        }
        }
        super.onMeasure(widthSpec,heightSpec);
    }
    private final Runnable mediaReady=this::loadWhenReady;
    private void loadWhenReady(){
        home.quiet.components.MediaPacks media=home.quiet.components.MediaPacks.get(getContext());
        if(released)return;
        if(!media.ready("rest")){
            brand.setTextColor(muted);
            brand.setText("downloading".equals(media.state("rest"))?"背景下载中  "+media.percent("rest")+"%":"Quiet TV");
            return;
        }
        brand.setText("Quiet TV");brand.setTextColor(Color.WHITE);
        media.remove(mediaReady);
        load(getContext());
    }
    private void load(Context context){
        ActivityManager memory=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        boolean small=Build.VERSION.SDK_INT<=19 || memory!=null && (UiCompat.lowRam(memory) || memory.getMemoryClass()<=128);
        loader.execute(()->{
            Bitmap decoded=null;BitmapFactory.Options options=new BitmapFactory.Options();options.inScaled=false;options.inSampleSize=small?2:1;options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try(InputStream input=DesktopMedia.image(context,"child-rest/"+ART[theme]+".webp")){decoded=BitmapFactory.decodeStream(input,null,options);}catch(IOException|OutOfMemoryError ignored){}
            final Bitmap ready=decoded;main.post(()->{if(released){if(ready!=null)ready.recycle();return;}bitmap=ready;background.setImageBitmap(ready);});
        });
    }
    void release(){released=true;home.quiet.components.MediaPacks.get(getContext()).remove(mediaReady);loader.shutdownNow();background.setImageDrawable(null);if(bitmap!=null){bitmap.recycle();bitmap=null;}}
}
