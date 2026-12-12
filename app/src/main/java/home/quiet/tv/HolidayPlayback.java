package home.quiet.tv;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Foreground-only scheduler. A durable claim is made before an automatic animation can draw. */
final class HolidayPlayback {
    private final Context context;
    private final Handler main;
    private final HolidaySettings settings;
    private final HolidayOverlay overlay;
    private final BooleanSupplier ready;
    private final boolean chinese;
    private final Runnable evaluate=this::evaluate;
    private final Map<Integer,Integer> playedSlots=new HashMap<>();
    private boolean screenOn=true,eligible,pending,manual,closed;
    private Boolean automaticEnabled;
    private long observedRevision=-1;
    private int generation,backlog,enteredMinute;
    private LocalDate day;
    private long lastInput;

    HolidayPlayback(Context context,Handler main,HolidayOverlay overlay,BooleanSupplier ready,boolean chinese){
        this.context=context.getApplicationContext();this.main=main;this.overlay=overlay;
        settings=new HolidaySettings(context);this.ready=ready;this.chinese=chinese;
    }

    private boolean available(){return !closed&&screenOn&&ready.getAsBoolean();}

    void screen(boolean on){screenOn=on;check();}
    void input(){
        lastInput=SystemClock.uptimeMillis();
        if(pending||overlay.showing())abort();
        check();
    }

    void leave(){
        eligible=false;
        main.removeCallbacks(evaluate);
        abort();
    }

    void check(){
        if(!available()){if(eligible||pending||overlay.showing())leave();return;}
        if(!eligible){
            eligible=true;
            LocalDateTime now=LocalDateTime.now();
            enter(now);
        }
        if(Boolean.FALSE.equals(automaticEnabled)||pending||overlay.showing())return;
        main.removeCallbacks(evaluate);
        main.postDelayed(evaluate,Math.max(60,650-(SystemClock.uptimeMillis()-lastInput)));
    }

    private void enter(LocalDateTime now){
        day=now.toLocalDate();enteredMinute=HolidaySettings.minute(now);
        backlog=0;playedSlots.clear();
    }

    void changed(){
        if(closed)return;
        try{
            HolidaySettings.Snapshot snapshot=settings.read();
            automaticEnabled=snapshot.enabled;
            if(!manual&&(pending&&snapshot.revision!=observedRevision||overlay.showing()&&!snapshot.enabled))abort();
            observedRevision=snapshot.revision;
        }catch(IOException e){abort();}
        check();
    }

    boolean preview(HolidaySettings.Greeting greeting,boolean simple){
        if(!available()||(overlay.showing()&&!manual))return false;
        if(pending||overlay.showing())abort();
        pending=true;manual=true;
        int request=++generation;
        HolidayOverlay.WORK.execute(()->{
            HolidayOverlay.Media media=HolidayOverlay.load(context,greeting.theme,simple);
            main.post(()->{
                if(request!=generation||!available()){if(request==generation)abort();return;}
                pending=false;
                overlay.show(greeting,media,false,()->{
                    manual=false;
                    restartAfterPlayback();
                });
            });
        });
        return true;
    }

    private void evaluate(){
        if(!available()){leave();return;}
        if(pending||overlay.showing())return;
        LocalDateTime now=LocalDateTime.now();
        if(!now.toLocalDate().equals(day))enter(now);
        int request=++generation;
        pending=true;manual=false;
        HolidayOverlay.WORK.execute(()->{
            try{
                HolidaySettings.Snapshot snapshot=settings.read();
                List<HolidaySettings.Occurrence> due=snapshot.due(now,chinese);
                main.post(()->select(request,snapshot,due));
            }catch(IOException e){
                DiagnosticLog.info("holiday.settings","state=unavailable");
                main.post(()->{if(request==generation)pending=false;});
            }
        });
    }

    private void select(int request,HolidaySettings.Snapshot snapshot,List<HolidaySettings.Occurrence> due){
        if(request!=generation)return;
        if(!available()){leave();return;}
        automaticEnabled=snapshot.enabled;
        observedRevision=snapshot.revision;
        for(HolidaySettings.Occurrence event:due){
            Integer count=playedSlots.get(event.minute);
            if(event.minute<=enteredMinute?backlog>=2:count!=null&&count>=2)continue;
            prepare(request,event,snapshot);
            return;
        }
        pending=false;
    }

    private void prepare(int request,HolidaySettings.Occurrence event,HolidaySettings.Snapshot snapshot){
        HolidayOverlay.WORK.execute(()->{
            HolidayOverlay.Media media=HolidayOverlay.load(context,event.greeting.theme,snapshot.simple);
            main.post(()->{
                if(request!=generation||!available()||!LocalDate.now().equals(event.date)){
                    if(request==generation){pending=false;check();}
                    return;
                }
                HolidayOverlay.WORK.execute(()->claim(request,event,snapshot,media));
            });
        });
    }

    private void claim(int request,HolidaySettings.Occurrence event,HolidaySettings.Snapshot snapshot,HolidayOverlay.Media media){
        boolean committed;
        try{committed=settings.claim(event,snapshot.revision);}
        catch(IOException e){DiagnosticLog.info("holiday.claim","state=write_failed");committed=false;}
        final boolean claimed=committed;
        main.post(()->{
            if(request!=generation||!claimed||!available()||!LocalDate.now().equals(event.date)){
                if(claimed)HolidayOverlay.WORK.execute(()->settings.unclaim(event));
                if(request==generation){pending=false;if(claimed)check();}
                return;
            }
            pending=false;
            overlay.show(event.greeting,media,false,()->{
                if(!overlay.displayed())HolidayOverlay.WORK.execute(()->settings.unclaim(event));
                else if(event.minute<=enteredMinute)backlog++;
                else {
                    Integer count=playedSlots.get(event.minute);
                    playedSlots.put(event.minute,count==null?1:count+1);
                }
                restartAfterPlayback();
            });
            DiagnosticLog.info("holiday.play","state=started theme="+(event.greeting.theme==null?"text":event.greeting.theme.id));
        });
    }

    private void restartAfterPlayback(){
        if(!available()||!eligible||Boolean.FALSE.equals(automaticEnabled))return;
        main.removeCallbacks(evaluate);
        main.postDelayed(evaluate,1000);
    }

    private void abort(){
        ++generation;pending=false;manual=false;overlay.end();
    }

    void close(){closed=true;leave();}
}
