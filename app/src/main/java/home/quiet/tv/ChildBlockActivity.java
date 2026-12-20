package home.quiet.tv;

import android.content.*;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;

/** Private launch gate and expiry screen. Returning cannot uncover the restricted application. */
public final class ChildBlockActivity extends ManagementUi {
    @Override boolean useSettingListStyle(){return false;}
    private String pkg;
    private ChildModeStore store;
    private boolean launched;
    private int theme;
    private ChildRestView rest;
    private android.app.Dialog grantDialog;
    private String renderedDay="";
    private long renderedRevision,renderedMinute;
    private ChildTimerState renderedTimer;
    private final android.os.Handler clock=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshDay=new Runnable(){public void run(){
        if(launched||isFinishing())return;
        long minute=System.currentTimeMillis()/ChildModePolicy.MINUTE;
        if(store.revision()!=renderedRevision||ChildUsageService.status(ChildBlockActivity.this)!=renderedTimer||
                !ChildModeStore.today().equals(renderedDay)||rest!=null&&rest.timed()&&minute!=renderedMinute)render();
        else if(rest!=null&&rest.countingDown()){
            // The persisted last viewing time includes time off screen. Never decrement a UI counter.
            ChildModePolicy.Rule rule=store.effectiveRule(pkg);
            if(rule.restRemaining()>0&&rule.inWindow()&&store.revision()==renderedRevision)rest.countdown(rule.restRemaining());
            else render();
        }
        clock.postDelayed(this,rest==null?1000:rest.nextTick());
    }};
    static Intent intent(Context context,String pkg){return new Intent(context,ChildBlockActivity.class).putExtra("package",pkg);}
    static boolean gate(Context context,String pkg){
        ChildModeStore store=new ChildModeStore(context);ChildModePolicy.Rule r=store.effectiveRule(pkg);
        if(r.hidden)return true;
        if(r.locked || r.limited() && (r.remaining()<=0 || !ChildUsageService.ready(context))){context.startActivity(intent(context,pkg));return true;}
        if(store.enabled()&&store.eligible(pkg))try{
            ChildQuizStore learning=ChildQuizStore.get(context);ChildQuizState state=learning.read();
            if(!store.appEnabled(pkg,state.enabled(pkg)||state.pending(pkg))){ChildUsageService.cancel();return false;}
            if(state.pending(pkg)){context.startActivity(ChildQuizActivity.intent(context,pkg));return true;}
            if(state.enabled(pkg)){
                if(!ChildUsageService.ready(context)){context.startActivity(intent(context,pkg));return true;}
                if(state.untilDue(pkg)==0)state=learning.change(value->value.watch(pkg,0,ChildModeStore.today(),true));
                if(state.pending(pkg)){context.startActivity(ChildQuizActivity.intent(context,pkg));return true;}
                ChildUsageService.watch(pkg);return false;
            }
        }catch(java.io.IOException unavailable){context.startActivity(ChildQuizActivity.intent(context,pkg));return true;}
        if(r.limited())ChildUsageService.watch(pkg);else ChildUsageService.cancel();return false;
    }
    @Override public void onCreate(Bundle state){super.onCreate(state);theme=state==null?new ChildModeStore(this).restTheme():state.getInt("rest-theme",0);renderedDay=state==null?"":state.getString("blocked-date","");store=new ChildModeStore(this);pkg=getIntent().getStringExtra("package");if(pkg==null || !store.eligible(pkg)){finish();return;}render();}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);String next=intent.getStringExtra("package");if(!java.util.Objects.equals(pkg,next)){ChildModeAuth.dismiss(this);if(grantDialog!=null)grantDialog.dismiss();clearRest();theme=new ChildModeStore(this).restTheme();renderedDay="";}pkg=next;launched=false;if(pkg==null || !store.eligible(pkg)){finish();return;}render();}
    @Override protected void onResume(){super.onResume();if(pkg!=null && !isFinishing()){ChildUsageService.blockVisible(pkg);if(!launched)render();clock.postDelayed(refreshDay,rest==null?1000:rest.nextTick());}}
    @Override protected void onPause(){clock.removeCallbacks(refreshDay);super.onPause();}
    @Override boolean loadWallpaper(){return false;}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("rest-theme",theme);out.putString("blocked-date",renderedDay);}
    @Override protected void onDestroy(){clearRest();super.onDestroy();}
    private void clearRest(){if(rest!=null){rest.release();stage.removeView(rest);rest=null;}}
    @Override protected void onStop(){ChildModeAuth.dismiss(this);if(grantDialog!=null)grantDialog.dismiss();clearRest();super.onStop();}
    private void render(){
        if(pkg==null)return;
        renderedRevision=store.revision();
        if(theme!=store.restTheme()){clearRest();theme=store.restTheme();}
        ChildModePolicy.Rule r=store.effectiveRule(pkg);
        String today=ChildModeStore.today();if(!renderedDay.isEmpty()&&!renderedDay.equals(today)){
            ChildModeAuth.dismiss(this);if(grantDialog!=null)grantDialog.dismiss();
        }
        renderedDay=today;renderedMinute=System.currentTimeMillis()/ChildModePolicy.MINUTE;
        renderedTimer=ChildUsageService.status(this);
        boolean quiz=false;try{quiz=store.enabled()&&ChildQuizStore.get(this).read().enabled(pkg);}catch(java.io.IOException ignored){}
        boolean needsService=!r.locked && (r.limited()||quiz) && !ChildUsageService.ready(this);
        boolean unscheduled=r.mode==ChildModePolicy.DAILY&&!r.scheduled()&&r.remaining()<=0;
        if(!canGrant(r)){
            if(!r.locked)ChildModeAuth.dismiss(this);
            if(grantDialog!=null)grantDialog.dismiss();
        }
        if(!r.hidden&&!r.locked&&!needsService&&(r.mode==ChildModePolicy.DAILY||
                r.mode==ChildModePolicy.SINGLE&&r.remaining()<=0)){
            root.setVisibility(android.view.View.GONE);
            if(rest==null){
                rest=new ChildRestView(this,theme,this::handleBack,this::launch,this::authorize);
                stage.addView(rest,new FrameLayout.LayoutParams(-1,-1));
            }
            rest.show(r,canGrant(r));
            return;
        }
        clearRest();root.setVisibility(android.view.View.VISIBLE);
        root.removeAllViews();LinearLayout box=column();box.setGravity(Gravity.CENTER);root.addView(box,new LinearLayout.LayoutParams(-1,-1));
        String name=pkg;try{name=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        box.addView(center(name,18));gap(box,24);
        box.addView(center(r.hidden?"此应用已隐藏":r.locked?"此应用已上锁":unscheduled?"今天不在可用日期内":needsService?renderedTimer.message:"可以继续使用",28));gap(box,18);
        if(unscheduled){box.addView(center("下次可用日期  "+r.nextDate(),14));gap(box,18);}
        if(needsService){TextView note=center(store.fault().isEmpty()?"请核对无障碍设置中的「儿童模式计时」，连接后可继续使用":store.fault(),12);note.setTextColor(MUTED);box.addView(note);gap(box,22);}
        LinearLayout actions=row();actions.setGravity(Gravity.CENTER);box.addView(actions,new LinearLayout.LayoutParams(-1,px(42)));marginAdd(actions,button("返回桌面",this::handleBack),-2,42,0);
        if(r.hidden)return;
        if(needsService&&!unscheduled)marginAdd(actions,button("无障碍设置",()->{try{startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}catch(android.content.ActivityNotFoundException e){message("当前电视没有可用的无障碍设置入口");}}),-2,42,12);
        else if(r.locked || r.remaining()<=0){
            if(r.locked||canGrant(r))marginAdd(actions,button(r.locked?"家长授权":"家长追加时间",this::authorize),-2,42,12);
        }
        else marginAdd(actions,button("继续使用",this::launch),-2,42,12);
    }
    private static boolean canGrant(ChildModePolicy.Rule rule){
        return !rule.hidden&&!rule.locked&&(rule.mode==ChildModePolicy.SINGLE||
                rule.mode==ChildModePolicy.DAILY&&rule.allowExtra&&rule.inWindow());
    }
    private void authorize(){
        String target=pkg,stamp=store.credential();
        ChildModePolicy.Rule before=store.effectiveRule(target);
        if(!before.locked&&!canGrant(before)){render();return;}
        ChildModeAuth.show(this,()->{
            ChildModePolicy.Rule current=store.effectiveRule(pkg);
            if(!target.equals(pkg)||!before.sameSettings(current)||!before.day.equals(current.day)||!stamp.isEmpty()&&!stamp.equals(store.credential())){
                message("家长设置已变化，请重新验证");render();return;
            }
            if(current.locked)launch(true);
            else if(canGrant(current))grant(current,store.credential());
            else render();
        });
    }
    private void grant(ChildModePolicy.Rule rule,String stamp){
        ChildModeUi visual=new ChildModeUi(this);ChildModeUi.Sheet sheet=visual.new Sheet("追加使用时间","","timer",633.6f);
        TextView error=visual.text("",16.32f,28,UiPalette.TEXT);error.setGravity(Gravity.CENTER);androidx.core.view.ViewCompat.setAccessibilityLiveRegion(error,androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout presets=row();visual.gap(sheet.body,19.2f);sheet.body.addView(presets,new LinearLayout.LayoutParams(-1,visual.p(48)));
        for(int minutes:new int[]{15,30}){Button b=visual.button(minutes+" 分钟",()->add(minutes,sheet,error,rule,stamp),false);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);if(presets.getChildCount()>0)lp.leftMargin=visual.p(12);presets.addView(b,lp);}
        if(rule.mode==ChildModePolicy.SINGLE&&rule.remaining()==0){
            Button restart=visual.button("重新开始  "+ChildModePanel.duration(rule.limit),()->{
                try{
                    if(!stamp.equals(store.credential())||!store.restartSingle(pkg,rule.limit)){error.setText("额度已变化，请返回核对");return;}
                    sheet.dialog.dismiss();launch();
                }catch(java.io.IOException failure){error.setText(failure.getMessage());}
            },false);
            presets.addView(restart,new LinearLayout.LayoutParams(0,-1,2));
        }
        visual.gap(sheet.body,19.2f);EditText custom=visual.number("","自定义分钟",4);sheet.body.addView(custom,new LinearLayout.LayoutParams(-1,visual.p(64)));
        visual.gap(sheet.body,19.2f);LinearLayout pad=visual.numberPad(sheet.dialog,sheet.actions,custom);sheet.body.addView(pad);visual.gap(sheet.body,12);sheet.body.addView(error);
        sheet.action("取消",sheet.dialog::dismiss,false);sheet.action("追加",()->{try{add(Integer.parseInt(custom.getText().toString()),sheet,error,rule,stamp);}catch(NumberFormatException e){error.setText("请输入 1–1440 分钟");}},true);
        visual.numberActions(sheet.actions,pad);grantDialog=sheet.dialog;sheet.dialog.setOnDismissListener(d->{sheet.release();if(grantDialog==sheet.dialog)grantDialog=null;});sheet.show(custom);
    }
    private void add(int minutes,ChildModeUi.Sheet sheet,TextView error,ChildModePolicy.Rule expected,String stamp){
        try{
            synchronized(ChildModeStore.LOCK){
                ChildModePolicy.Rule current=store.effectiveRule(pkg);
                if(!stamp.equals(store.credential())||!expected.sameSettings(current)||!expected.day.equals(current.day)||!canGrant(current)){
                    error.setText("家长设置已变化，请返回核对");return;
                }
                if(!store.grant(pkg,minutes*ChildModePolicy.MINUTE)){error.setText("保存失败，请重试");return;}
            }
            sheet.dialog.dismiss();launch();
        }catch(IllegalArgumentException e){error.setText(e.getMessage());}
    }
    private void launch(){launch(false);}
    private void launch(boolean approved){
        ChildModePolicy.Rule r=store.effectiveRule(pkg);if(r.hidden)return;
        ResolveInfo target=new HomeAppCatalog(this).launchable().get(pkg);if(target==null){message("应用暂不可用");return;}
        if(r.locked&&approved)ChildUsageService.parentLaunch(pkg);
        else if(ChildBlockActivity.gate(this,pkg))return;
        try{launched=true;startActivity(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(pkg,target.activityInfo.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));RecentApps.opened(this,pkg);finish();}
        catch(android.content.ActivityNotFoundException|SecurityException e){ChildUsageService.cancel();launched=false;message("应用暂不可用");}
    }
    @Override public void handleBack(){ChildUsageService.cancel();startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();}
}
