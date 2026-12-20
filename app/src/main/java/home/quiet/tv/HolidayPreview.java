package home.quiet.tv;

import android.app.Dialog;
import home.quiet.components.MediaPacks;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;

/** Local previews never go through the scheduler or mark an event as played. */
final class HolidayPreview {
    private final AppManagementActivity ui;
    private final boolean chinese,fixedGreeting;
    private final Handler main=new Handler(Looper.getMainLooper());
    private ManagementUi.Sheet picker;
    private Dialog fullscreen;
    private HomePreviewView desktop;
    private HolidayOverlay layer;
    private Button selected;
    private HolidayTheme theme;
    private TextView caption;
    private boolean ready;
    private final Runnable play=this::play;

    HolidayPreview(AppManagementActivity ui,boolean chinese,boolean fixedGreeting){
        this.ui=ui;this.chinese=chinese;this.fixedGreeting=fixedGreeting;
    }

    void open(View origin){
        if(picker!=null)return;
        ManagementUi.Sheet sheet=ui.new Sheet(tr("祝福预览","Greeting preview"));
        picker=sheet;
        sheet.settingsLayout(tr("关闭","Close"),sheet.dialog::dismiss);
        sheet.settingsActions(false);sheet.fixedSize(838,476);sheet.bodyOwnsScroll(true);
        sheet.body.setOrientation(LinearLayout.HORIZONTAL);
        sheet.body.setClipChildren(true);sheet.body.setClipToPadding(true);
        sheet.body.setPadding(0,ui.px(10),0,ui.px(14));
        ScrollView scroll=new ScrollView(ui);
        scroll.setClipChildren(true);scroll.setClipToPadding(true);scroll.setPadding(1,1,1,1);
        scroll.setVerticalScrollBarEnabled(false);scroll.setFocusable(false);
        scroll.setBackgroundDrawable(ui.surface(0x2815293a,0x1f0a1525,0x33ffffff,12));
        LinearLayout choices=ui.column();choices.setPadding(ui.px(3),ui.px(3),ui.px(3),ui.px(3));
        scroll.addView(choices);
        sheet.body.addView(scroll,new LinearLayout.LayoutParams(ui.px(168),-1));
        LinearLayout right=ui.column();
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-1,1);
        params.leftMargin=ui.px(16);sheet.body.addView(right,params);
        desktop=new HomePreviewView(ui,chinese,fixedGreeting);
        layer=desktop.holidayLayer();
        right.addView(desktop,new LinearLayout.LayoutParams(-1,-2));
        ui.gap(right,6);
        FrameLayout track=new FrameLayout(ui);track.setBackgroundColor(0x30ffffff);
        right.addView(track,new LinearLayout.LayoutParams(-1,ui.px(2)));
        View progress=new View(ui);progress.setBackgroundColor(0xffdfedff);
        progress.setPivotX(0);progress.setScaleX(0);track.addView(progress,new FrameLayout.LayoutParams(-1,-1));
        layer.progress=progress;
        ui.gap(right,7);
        LinearLayout controls=ui.row();controls.setGravity(Gravity.CENTER_VERTICAL);
        right.addView(controls,new LinearLayout.LayoutParams(-1,ui.px(33)));
        caption=ui.muted("",12);caption.setSingleLine(true);
        controls.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
        Button replay=ui.button(tr("重播","Replay"),this::play);
        Button larger=ui.button(tr("全屏预览","Full screen"),()->full(theme.sample(chinese),sheet.dialog.getCurrentFocus()));
        controls.addView(replay,new LinearLayout.LayoutParams(-2,-1));
        ui.marginAdd(controls,larger,-2,-1,9);
        ui.emphasize(larger,true);
        Button download=DesktopMedia.notice(ui,"holiday");
        controls.addView(download,new LinearLayout.LayoutParams(-2,-1));
        replay.setId(androidx.core.view.ViewCompat.generateViewId());
        download.setId(androidx.core.view.ViewCompat.generateViewId());
        for(HolidayTheme item:HolidayTheme.values()){
            Button button=ui.button(item.title(chinese),()->{
                Button row=choices.findViewWithTag(item);
                select(item,row,replay);play();
            });
            button.setBackgroundDrawable(ui.listSurface());button.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            button.setPadding(ui.px(8),0,ui.px(5),0);button.setSingleLine(true);
            button.setTag(item);button.setId(androidx.core.view.ViewCompat.generateViewId());
            button.setNextFocusRightId(replay.getId());
            button.setOnFocusChangeListener((v,focused)->{if(focused)select(item,button,replay);});
            choices.addView(button,new LinearLayout.LayoutParams(-1,ui.px(42)));
        }
        MediaPacks media=MediaPacks.get(ui);
        media.use("holiday");
        boolean[] loaded={false};
        Runnable artwork=()->{
            if(picker!=sheet)return;
            boolean installed=media.ready("holiday");
            if(loaded[0]&&installed)return;
            if(!installed){
                if(loaded[0])layer.end();
                loaded[0]=false;
                progress.setScaleX(media.percent("holiday")/100f);
                caption.setText(tr("素材就绪后自动预览","Preview starts when ready"));
            }
            for(int i=0;i<choices.getChildCount();i++)
                choices.getChildAt(i).setNextFocusRightId(installed?replay.getId():download.getId());
            replay.setVisibility(installed?View.VISIBLE:View.GONE);
            larger.setVisibility(installed?View.VISIBLE:View.GONE);
            if(ready&&installed){
                loaded[0]=true;
                if(download.hasFocus())selected.requestFocusFromTouch();
                caption.setText(chinese?theme.wish:theme.title(false));
                play();thumbnails(sheet,choices,0);
            }
        };
        media.observe(artwork);
        sheet.dialog.setOnDismissListener(d->{
            media.remove(artwork);
            main.removeCallbacks(play);
            ready=false;picker=null;selected=null;caption=null;layer.end();layer=null;
            desktop.destroy();desktop=null;
            if(origin.isShown())origin.requestFocusFromTouch();
        });
        Button first=(Button)choices.getChildAt(0);
        select(HolidayTheme.SPRING,first,replay);
        sheet.show(first);desktop.resume();
        desktop.firstFrameReady(()->{
            if(picker!=sheet)return;
            ready=true;artwork.run();
        });
    }
    private void select(HolidayTheme item,Button row,Button replay){
        if(selected==row)return;
        if(selected!=null)selected.setSelected(false);
        theme=item;selected=row;row.setSelected(true);replay.setNextFocusLeftId(row.getId());
        if(!MediaPacks.get(ui).ready("holiday"))return;
        caption.setText(chinese?item.wish:item.title(false));
        main.removeCallbacks(play);main.postDelayed(play,200);
    }
    private void play(){
        main.removeCallbacks(play);
        if(!ready||picker==null||fullscreen!=null||!MediaPacks.get(ui).ready("holiday"))return;
        HolidaySettings.Greeting greeting=theme.sample(chinese);
        layer.preview(greeting,false,null);
    }

    // Leave the decoder available for newly focused themes between thumbnail batches.
    private void thumbnails(ManagementUi.Sheet sheet,LinearLayout choices,int start){
        if(picker!=sheet||start>=choices.getChildCount())return;
        int count=Math.min(9,choices.getChildCount()-start);
        HolidayTheme[] themes=HolidayTheme.values();
        HolidayOverlay.WORK.execute(()->{
            BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=8;
            Bitmap[] images=new Bitmap[count];
            for(int i=0;i<count;i++){
                String file=HolidayTheme.asset(themes[start+i].art());
                try(InputStream input=DesktopMedia.image(ui,file)){
                    images[i]=BitmapFactory.decodeStream(input,null,options);
                }catch(IOException|RuntimeException|OutOfMemoryError ignored){/* The text label remains usable. */}
            }
            main.post(()->{
                if(picker!=sheet)return;
                int side=ui.px(28);
                for(int i=0;i<count;i++){
                    Bitmap b=images[i];
                    if(b==null)continue;
                    Button button=(Button)choices.getChildAt(start+i);
                    float scale=side/(float)Math.max(b.getWidth(),b.getHeight());
                    BitmapDrawable icon=new BitmapDrawable(ui.getResources(),b);
                    icon.setBounds(0,0,Math.round(b.getWidth()*scale),Math.round(b.getHeight()*scale));
                    button.setCompoundDrawables(icon,null,null,null);
                    button.setCompoundDrawablePadding(ui.px(9)+side-icon.getBounds().width());
                }
                thumbnails(sheet,choices,start+count);
            });
        });
    }

    void full(HolidaySettings.Greeting greeting,View origin){
        if(fullscreen!=null)return;
        if(desktop!=null){main.removeCallbacks(play);layer.end();desktop.pause();}
        Dialog dialog=new KeyFeedback.Dialog(ui);
        fullscreen=dialog;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout host=new FrameLayout(ui);host.setBackgroundColor(Color.BLACK);
        HomePreviewView home=new HomePreviewView(ui,chinese,fixedGreeting);
        HolidayOverlay animation=home.holidayLayer();
        host.addView(home,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        MediaPacks media=MediaPacks.get(ui);
        boolean[] frame={false},started={false};
        Runnable playFull=()->{
            if(fullscreen==dialog&&frame[0]&&!started[0]&&(greeting.theme==null||media.ready("holiday"))){
                started[0]=true;
                animation.preview(greeting,false,dialog::dismiss);
            }
        };
        if(greeting.theme!=null&&!media.ready("holiday")){
            media.use("holiday");
            Button download=DesktopMedia.notice(ui,"holiday");
            host.addView(download,new FrameLayout.LayoutParams(-2,ui.px(38),Gravity.CENTER));
            media.observe(playFull);
        }
        dialog.setContentView(host);
        host.setOnClickListener(v->dialog.dismiss());
        dialog.setOnKeyListener((d,key,event)->{if(!started[0])return false;if(event.getAction()==android.view.KeyEvent.ACTION_UP)dialog.dismiss();return true;});
        Window window=dialog.getWindow();window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        window.getDecorView().setSystemUiVisibility(5894);window.setLayout(-1,-1);
        dialog.setOnDismissListener(d->{
            media.remove(playFull);fullscreen=null;animation.end();home.destroy();
            if(desktop!=null){desktop.resume();layer.preview(greeting,true,null);}
            if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();
        });
        home.firstFrameReady(()->{frame[0]=true;playFull.run();});
        dialog.show();home.resume();
    }

    void dismiss(){
        main.removeCallbacks(play);
        if(fullscreen!=null)fullscreen.dismiss();
        if(picker!=null)picker.dialog.dismiss();
    }
    private String tr(String zh,String en){return chinese?zh:en;}
}
