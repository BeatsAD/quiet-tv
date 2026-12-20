package home.quiet.tv;

import home.quiet.tv.ManagementUi.Sheet;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Applications use the same master/detail geometry and remote contract as app management. */
final class ChildModePanel extends ManagementPanel {
    @Override boolean useSettingListStyle(){return false;}
    private final ExecutorService worker=home.quiet.tv.core.QuietExecutors.serial("quiet-child-mode-panel",30);
    private final android.os.Handler clock=new android.os.Handler(android.os.Looper.getMainLooper());
    private final ArrayList<ResolveInfo> apps=new ArrayList<>(),visible=new ArrayList<>();
    private final Map<String,String> appNames=new HashMap<>(),appStates=new HashMap<>();
    private final Map<String,Drawable> appIcons=new HashMap<>();
    private final ArrayList<DesktopSettingsRow> ruleRows=new ArrayList<>(),sharedRows=new ArrayList<>();
    private final ArrayList<Button> filters=new ArrayList<>();
    private RecyclerView list;
    private Cards cards;
    private LinearLayout details,shared;
    private ScrollView rulesScroll;
    private Button parentButton,timerButton;
    private ChildTimerState shownTimer;
    private ChildModeStore store;
    private ChildTimeSheet timeEditor;
    private boolean timeCanChange;
    private ChildQuizSettingsSheet quizSettings;
    private ChildMobileConnectionSheet mobileConnection;
    private ChildQuizState learning;
    private HomePreviewCache catalog;
    private long catalogPackages=-1;
    private String catalogAliases="";
    private Map<String,?> catalogGuard=Collections.emptyMap();
    private boolean catalogLoaded,catalogRebind;
    private TextView ruleError;
    private String selected="",focusTag="",shownDay="",learningError="";
    private boolean focusFirstAppOnEntry;
    private int loadGeneration,filter;
    private boolean authorized,loading;private String authorizationStamp="";
    private android.os.Parcelable listState;
    private android.app.Dialog editing,parents;
    private final Runnable timerChanged=()->runOnUiThread(()->{if(showing)refresh();});
    private final Runnable phoneChanged=()->{if(showing){load();if(editing==null)refresh();else cards.notifyDataSetChanged();}};
    private final Runnable catalogChanged=()->runOnUiThread(()->{if(showing)load();});
    private final Runnable refreshDay=new Runnable(){public void run(){
        if(!showing)return;
        String today=ChildModeStore.today();
        if(!today.equals(shownDay)){shownDay=today;refresh();}
        // Time outside the app may finish a rest or cross a viewing-window boundary.
        if(timeCanChange&&current()!=null){
            ChildModePolicy.Rule rule=store.rule(selected);
            if(timeEditor!=null)timeEditor.updateBalance(selected,rule);
            DesktopSettingsRow time=details.findViewWithTag("child-time");
            if(time!=null&&!time.value().equals(timeValue(rule)))refresh();
        }
        clock.postDelayed(this,1000);
    }};
    ChildModePanel(AppManagementActivity activity){super(activity);}
    private int p(float value){return px(value*.75f);}
    private TextView copy(String value,float size,float line,int color){TextView view=label(value,12);QuickControlPreviewView.type(view,size,line,unit,color);return view;}
    @Override public void onCreate(Bundle state){
        store=new ChildModeStore(this);catalog=HomePreviewCache.get(this);mobileConnection=new ChildMobileConnectionSheet(activity,this::authorize);
        if(state!=null){selected=state.getString("selected","");focusTag=state.getString("focus","");filter=state.getInt("filter");listState=state.getParcelable("list-state");}filter=Math.max(0,Math.min(2,filter));
        LinearLayout body=managementContent();
        SettingsTabBar filterTabs=activity.addSettingsFilters(managementInfo);
        String[] names={"全部应用","已开启","未开启"};
        for(int i=0;i<names.length;i++){
            final int index=i;
            String tag="child-filter-"+i;
            SettingsTabBar.Tab option=filterTab(filterTabs,names[i],tag,()->selectFilter(index));
            option.setOnFocusChangeListener((v,on)->{if(on){focusTag=tag;if(filter!=index)selectFilter(index);}});
            filters.add(option);
        }
        managementInfo.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        timerButton=headerButton("计时服务","child-timer-status",this::permission);
        LinearLayout.LayoutParams timerPosition=new LinearLayout.LayoutParams(-2,-1);timerPosition.rightMargin=px(8);
        managementInfo.addView(timerButton,timerPosition);
        parentButton=headerButton("家长设置","child-parents",()->authorize(this::parentSettings));
        managementInfo.addView(parentButton,new LinearLayout.LayoutParams(-2,-1));
        LinearLayout columns=row();columns.setGravity(Gravity.TOP);body.addView(columns,new LinearLayout.LayoutParams(-1,-1));
        FrameLayout left=new FrameLayout(activity);left.setClipChildren(false);left.setClipToPadding(false);columns.addView(left,new LinearLayout.LayoutParams(0,-1,40));
        list=activity.settingsCardList(this,left);list.setLayoutManager(new LinearLayoutManager(this));cards=new Cards();list.setAdapter(cards);
        LinearLayout right=column();LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,-1,57);rp.setMargins(px(28),px(2.88f),0,0);columns.addView(right,rp);
        rulesScroll=activity.settingsScroll();rulesScroll.setFillViewport(true);rulesScroll.setVerticalScrollBarEnabled(false);rulesScroll.setClipToPadding(false);rulesScroll.setClipChildren(false);rulesScroll.setBackgroundDrawable(activity.settingsCard(15));details=column();details.setClipChildren(false);details.setClipToPadding(false);details.setPadding(px(16),px(8),px(16),px(8));rulesScroll.addView(details);right.addView(rulesScroll,new LinearLayout.LayoutParams(-1,0,1));rulesScroll.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,h)->sizeRows());
        LinearLayout.LayoutParams qr=new LinearLayout.LayoutParams(-1,-2);qr.topMargin=px(10);right.addView(mobileConnection.view(),qr);
        quizSettings=new ChildQuizSettingsSheet(activity,()->{if(showing){refresh();focusRule("child-questions".equals(focusTag)?6:2);}},this::authorize);quizSettings.restore(state);refresh();
    }
    private Button headerButton(String title,String tag,Runnable action){
        Button button=headerAction(title,tag,14,action);
        button.setOnFocusChangeListener((view,focused)->{if(focused)focusTag=tag;});
        return button;
    }
    private void renderTimer(){
        ChildTimerState state=ChildUsageService.status(this);
        if(shownTimer==state)return;
        shownTimer=state;
        int color=state==ChildTimerState.READY?UiPalette.STATUS_SUCCESS:state==ChildTimerState.OFF?UiPalette.STATUS_WARNING:
            state==ChildTimerState.FAULT?UiPalette.STATUS_ERROR:state==ChildTimerState.CONNECTING?UiPalette.STATUS_PROGRESS:UiPalette.SECONDARY;
        QuickControlIcon icon=new QuickControlIcon(state==ChildTimerState.READY?"check":"timer");
        icon.setTintList(SettingsFocusDrawable.textColors(color));
        icon.setBounds(0,0,px(15),px(15));timerButton.setCompoundDrawables(icon,null,null,null);
        timerButton.setCompoundDrawablePadding(px(5));timerButton.setTextColor(SettingsFocusDrawable.textColors(color));
        timerButton.setText("计时服务  "+state.label);
    }
    @Override protected void onResume(){super.onResume();catalog.listen(catalogChanged);PhoneSettingsSession.get(activity).observeConfiguration(phoneChanged);ChildUsageService.listen(timerChanged);shownDay=ChildModeStore.today();clock.post(refreshDay);load();refresh();quizSettings.resume();mobileConnection.resume();}
    @Override protected void onPause(){catalog.unlisten(catalogChanged);PhoneSettingsSession.get(activity).forgetConfiguration(phoneChanged);remember();authorized=false;loadGeneration++;loading=false;ChildUsageService.unlisten(timerChanged);clock.removeCallbacks(refreshDay);quizSettings.pause();mobileConnection.pause();ChildModeAuth.dismiss(activity);if(editing!=null)editing.dismiss();if(parents!=null)parents.dismiss();super.onPause();}
    @Override protected void onDestroy(){quizSettings.destroy();mobileConnection.destroy();worker.shutdown();super.onDestroy();}
    private void remember(){if(list!=null)listState=list.getLayoutManager().onSaveInstanceState();View value=getCurrentFocus();if(value!=null&&pageRoot.hasFocus()&&value.getTag() instanceof String)focusTag=(String)value.getTag();}
    @Override protected void onSaveInstanceState(Bundle state){remember();state.putString("selected",selected);state.putString("focus",focusTag);state.putInt("filter",filter);state.putParcelable("list-state",listState);quizSettings.save(state);}
    private void authorize(Runnable operation){if(!showing)return;if(authorized&&authorizationStamp.equals(store.credential())){operation.run();return;}authorized=false;quizSettings.pause();ChildModeAuth.show(activity,()->{if(!showing)return;authorized=true;authorizationStamp=store.credential();quizSettings.resume();operation.run();},()->{if(showing){quizSettings.resume();focusManagementContent();}});}
    private String appName(ResolveInfo info){return appNames.get(info.activityInfo.packageName);}
    private void load(){
        if(loading)return;long packages=catalog.packages();String aliases=new AppNameStore(this).signature();Map<String,?> guard=new HomeGuardState(this).preferences.getAll();
        if(catalogLoaded&&catalogPackages==packages&&catalogAliases.equals(aliases)&&catalogGuard.equals(guard))return;
        loading=true;int version=++loadGeneration;
        worker.execute(()->{ArrayList<ResolveInfo> found=new ArrayList<>();Map<String,String> names=new HashMap<>();Map<String,Drawable> icons=new HashMap<>();String error="";
            try{store.moveHiddenToAppManagement();AppNameStore naming=new AppNameStore(this);for(ResolveInfo info:store.eligibleApps()){String pkg=info.activityInfo.packageName;names.put(pkg,naming.display(pkg,info.loadLabel(getPackageManager()).toString()));icons.put(pkg,info.loadIcon(getPackageManager()));found.add(info);}java.text.Collator order=java.text.Collator.getInstance(Locale.SIMPLIFIED_CHINESE);Collections.sort(found,(a,b)->{int compared=order.compare(names.get(a.activityInfo.packageName),names.get(b.activityInfo.packageName));return compared==0?a.activityInfo.packageName.compareTo(b.activityInfo.packageName):compared;});}
            catch(RuntimeException unavailable){error=unavailable.getMessage()==null?"应用列表读取失败，请重新进入":unavailable.getMessage();}
            String failure=error;runOnUiThread(()->{if(!showing||version!=loadGeneration)return;loading=false;apps.clear();apps.addAll(found);appNames.clear();appNames.putAll(names);appIcons.clear();appIcons.putAll(icons);catalogRebind=true;catalogLoaded=failure.isEmpty();if(catalogLoaded){catalogPackages=packages;catalogAliases=aliases;catalogGuard=guard;}refresh();if(!failure.isEmpty())feedback(failure);else load();});
        });
    }
    private boolean enabled(String pkg){return store.appEnabled(pkg,learning!=null&&(learning.enabled(pkg)||learning.pending(pkg)));}
    private void selectFilter(int next){filter=next;applyFilter();render();}
    @android.annotation.SuppressLint("NotifyDataSetChanged") private void applyFilter(){
        ArrayList<ResolveInfo> previous=new ArrayList<>(visible);visible.clear();for(ResolveInfo app:apps){boolean on=enabled(app.activityInfo.packageName);if(filter==0||filter==1&&on||filter==2&&!on)visible.add(app);}
        String previousSelection=selected;
        if(focusFirstAppOnEntry||current()==null)selected=visible.isEmpty()?"":visible.get(0).activityInfo.packageName;
        if(!previousSelection.equals(selected))updateAppSelection();
        for(int i=0;i<filters.size();i++)filters.get(i).setSelected(i==filter);
        boolean replaced=catalogRebind||!previous.equals(visible);catalogRebind=false;
        for(int i=0;i<visible.size();i++){String pkg=visible.get(i).activityInfo.packageName;String text=enabled(pkg)?"儿童模式已开启  "+summary(store.rule(pkg)):"儿童模式未开启";String old=appStates.put(pkg,text);if(!replaced&&!text.equals(old))cards.notifyItemChanged(i,Boolean.TRUE);}
        if(replaced)cards.notifyDataSetChanged();if(listState!=null){list.getLayoutManager().onRestoreInstanceState(listState);listState=null;}
    }
    private ResolveInfo current(){for(ResolveInfo info:visible)if(selected.equals(info.activityInfo.packageName))return info;return null;}
    private void refresh(){renderTimer();try{learning=ChildQuizStore.get(this).read();learningError="";}catch(IOException failure){learning=null;learningError=failure.getMessage();}boolean inList=list.hasFocus();String pkg=selected;applyFilter();render();if(inList&&!pkg.equals(selected))focusApp();if(parents!=null&&parents.isShowing())renderParents();}
    private void render(){
        boolean had=details.hasFocus();String old=getCurrentFocus()!=null&&getCurrentFocus().getTag() instanceof String?(String)getCurrentFocus().getTag():"";ResolveInfo app=current();if(app==null){details.removeAllViews();ruleRows.clear();ruleError=null;details.addView(copy(loading?"正在读取应用…":"没有符合条件的应用",15.36f,23.04f,UiPalette.SECONDARY));return;}if(ruleRows.isEmpty())details.removeAllViews();
        String pkg=selected;ChildModePolicy.Rule rule=store.rule(pkg);boolean managed=enabled(pkg),active=managed&&store.enabled();
        DesktopSettingsRow mode=rule("对此应用开启儿童模式","child-app-enabled",()->authorize(()->toggleApp(pkg)));mode.checked(managed);mode.value(store.enabled()?"":"总开关已关闭");
        DesktopSettingsRow quiz=rule("定时答题","child-quiz",()->authorize(()->{try{ChildQuizStore.get(this).change(value->value.enable(pkg,!value.enabled(pkg)));ChildUsageService.changed();PhoneSettingsSession.get(activity).configurationChanged();refresh();focusRule(1);}catch(IOException failure){error(failure.getMessage());}}));quiz.checked(learning!=null&&learning.enabled(pkg));quiz.value(learning!=null&&learning.pending(pkg)?"有待答题目":"");quiz.available(active&&!rule.locked&&learning!=null);
        DesktopSettingsRow settings=rule("答题设置","child-settings",()->authorize(()->quizSettings.show(pkg)));settings.tail("arrow");try{ChildQuizState.Settings value=learning==null?null:learning.settings(pkg);settings.value(value==null?"读取失败":(learning.scoped(pkg)?"":"默认  ")+value.grade+"  每 "+value.interval+" 分钟");}catch(IOException error){settings.value("读取失败");}settings.available(active&&!rule.locked&&learning!=null);
        timeCanChange=rule.mode==ChildModePolicy.DAILY&&(rule.endMinute!=0||rule.roundUsed>0);
        if(timeEditor!=null)timeEditor.updateBalance(pkg,rule);
        DesktopSettingsRow time=rule("使用时长","child-time",()->authorize(this::time));time.value(timeValue(rule));time.tail("arrow");time.available(active&&!rule.locked);
        DesktopSettingsRow locked=rule("锁定应用","child-locked",()->authorize(()->{ChildModePolicy.Rule next=store.rule(pkg);next.locked=!next.locked;save(next,4);}));locked.checked(rule.locked);locked.available(active);
        DesktopSettingsRow now=rule("立即答题","child-quiz-now",()->authorize(()->{try{ChildUsageService.startNow(this,java.util.UUID.randomUUID().toString(),pkg);}catch(IOException error){error(error.getMessage());}}));now.tail("arrow");now.available(active&&!rule.locked&&rule.remaining()>0&&learning!=null&&ChildUsageService.ready(this));
        DesktopSettingsRow questions=rule("自定义题目","child-questions",()->authorize(()->quizSettings.showQuestions()));questions.tail("arrow");questions.available(active&&!rule.locked&&learning!=null);
        if(active&&!rule.locked&&rule.mode==ChildModePolicy.SINGLE&&rule.remaining()==0){
            rule("重新开始单次观看","child-restart",()->authorize(()->restartSingle(pkg,rule.limit))).value(duration(rule.limit));
        }else{
            DesktopSettingsRow restart=details.findViewWithTag("child-restart");
            if(restart!=null){ruleRows.remove(restart);details.removeView(restart);}
        }
        if(!learningError.isEmpty()){if(ruleError==null){ruleError=copy(learningError,14.08f,23.94f,UiPalette.TEXT);details.addView(ruleError);}ruleError.setText(learningError);ruleError.setVisibility(View.VISIBLE);}else if(ruleError!=null)ruleError.setVisibility(View.GONE);sizeRows();if(had){View restored=details.findViewWithTag(old);if(restored!=null&&restored.isEnabled()){if(!restored.hasFocus())restored.requestFocusFromTouch();}else focusRule(0);}
    }
    private void restartSingle(String pkg,long limit){
        Sheet sheet=activity.new Sheet("重新开始单次观看？");
        Button close=sheet.confirmationLayout(sheet.dialog::dismiss);
        sheet.text("重新提供 "+duration(limit)+"，未完成的答题会保留。");
        sheet.action("取消",sheet.dialog::dismiss);
        sheet.action("重新开始",()->{
            sheet.dialog.dismiss();
            if(!authorized||!authorizationStamp.equals(store.credential()))return;
            try{
                if(!store.restartSingle(pkg,limit)){error("额度已变化，请重新核对");return;}
                PhoneSettingsSession.get(activity).configurationChanged();refresh();focusRule(3);success("已重新开始单次观看");
            }catch(IOException failure){error(failure.getMessage());}
        });
        editing=sheet.dialog;
        sheet.dialog.setOnDismissListener(d->{if(editing==d)editing=null;});
        sheet.show(close);
    }
    private void toggleApp(String pkg){
        boolean next=!enabled(pkg);try{if(!next)ChildQuizStore.get(this).change(value->value.cancelPending(pkg));ChildModePolicy.Rule rule=store.rule(pkg);rule.enabled=next;if(!store.saveSettings(pkg,rule)){error("保存失败，请重试");return;}PhoneSettingsSession.get(activity).configurationChanged();refresh();if(selected.equals(pkg))focusRule(0);else focusApp();}catch(IOException error){error(error.getMessage());}
    }
    private DesktopSettingsRow rule(String title,String tag,Runnable action){DesktopSettingsRow row=details.findViewWithTag(tag);if(row==null){row=new DesktopSettingsRow(activity,title,"",false);row.hideIcon();row.childStyle();row.setTag(tag);row.setOnFocusChangeListener((v,on)->{if(on)focusTag=tag;});ruleRows.add(row);details.addView(row,new LinearLayout.LayoutParams(-1,px(36)));}row.setOnClickListener(v->action.run());return row;}
    private void sizeRows(){if(rulesScroll==null||ruleRows.isEmpty()||rulesScroll.getHeight()==0)return;int height=Math.max(px(30),Math.min(px(42),(rulesScroll.getHeight()-details.getPaddingTop()-details.getPaddingBottom())/ruleRows.size()));for(DesktopSettingsRow row:ruleRows)if(row.getLayoutParams().height!=height){row.getLayoutParams().height=height;row.requestLayout();}}
    private void parentSettings(){Sheet sheet=activity.new Sheet("家长设置");sheet.settingsLayout("关闭",sheet.dialog::dismiss);sheet.settingsActions(false);shared=column();sheet.body.addView(shared);parents=sheet.dialog;sheet.dialog.setOnDismissListener(d->{parents=null;if(showing)parentButton.requestFocusFromTouch();});renderParents();sheet.show(sharedRows.get(0));}
    private void renderParents(){
        if(shared==null)return;View focused=parents==null?null:parents.getCurrentFocus();Object old=focused==null?null:focused.getTag();boolean had=shared.hasFocus();shared.removeAllViews();sharedRows.clear();
        DesktopSettingsRow mode=sharedRow("儿童模式总开关","child-mode-toggle",()->authorize(this::toggleMode));mode.checked(store.enabled());
        sharedRow("休息屏保","child-rest",()->authorize(this::rest)).value(new String[]{"森林","云朵","星空"}[store.restTheme()]);
        sharedRow("家长密码","child-password",()->{if(store.configured())authorize(()->ChildModeAuth.change(activity,()->{refresh();focusShared(3);}));else authorize(()->{refresh();focusShared(3);});}).value(store.configured()?"已设置":"未设置");
        sharedRow("计时服务","child-service",this::permission).value(ChildUsageService.status(this).label);
        sharedRow("已连接手机","child-phones",()->authorize(mobileConnection::show));
        sharedRow("家长密码恢复码","child-recovery",()->ChildModeAuth.show(activity,()->ChildModeAuth.backup(activity,store,()->{if(parents!=null){View row=shared.findViewWithTag("child-recovery");if(row!=null)row.requestFocusFromTouch();}}))).value("验证后查看");
        sharedRow("默认答题设置","child-default-quiz",()->authorize(()->{parents.dismiss();quizSettings.show();}));
        if(had&&old instanceof String){View value=shared.findViewWithTag(old);if(value!=null)value.requestFocusFromTouch();}
    }
    private DesktopSettingsRow sharedRow(String title,String tag,Runnable action){DesktopSettingsRow row=new DesktopSettingsRow(activity,title,"",false);row.hideIcon();row.childStyle();row.setTag(tag);row.tail("arrow");row.setOnClickListener(v->action.run());sharedRows.add(row);shared.addView(row,new LinearLayout.LayoutParams(-1,px(44.16f)));return row;}
    private void toggleMode(){if(!store.setEnabled(!store.enabled())){error("保存失败，请重试");return;}refresh();focusShared(0);}
    private void save(ChildModePolicy.Rule rule,int focus){if(!store.saveSettings(selected,rule)){error("保存失败，请重试");return;}PhoneSettingsSession.get(activity).configurationChanged();refresh();focusRule(focus);}
    private void focusRule(int index){for(int i=Math.max(0,index);i<ruleRows.size();i++)if(ruleRows.get(i).isEnabled()){ruleRows.get(i).requestFocusFromTouch();return;}}
    private void focusShared(int oldIndex){int index=oldIndex==0?0:oldIndex-1;if(parents!=null&&index>=0&&index<sharedRows.size())sharedRows.get(index).requestFocusFromTouch();else if(showing)parentButton.requestFocusFromTouch();}
    private void updateAppSelection(){
        for(int i=0;i<list.getChildCount();i++)
            list.getChildAt(i).setSelected(("child-app-"+selected).equals(list.getChildAt(i).getTag()));
    }
    private void focusApp(){focusApp(false);}
    private void focusApp(boolean directionKey){
        String requested=selected;
        updateAppSelection();
        for(int i=0;i<visible.size();i++){
            if(!requested.equals(visible.get(i).activityInfo.packageName))continue;
            int position=i;
            View before=getCurrentFocus();
            Object previousTag=before==null?null:before.getTag();
            String requestedTag="child-app-"+requested;
            if(directionKey)KeyFeedback.ownMove(list);
            list.scrollToPosition(position);
            list.post(()->{
                if(!showing||directionKey&&!requested.equals(selected))return;
                RecyclerView.ViewHolder holder=list.findViewHolderForAdapterPosition(position);
                if(holder==null)return;
                View target=holder.itemView;
                if(directionKey&&!requestedTag.equals(target.getTag()))return;
                boolean changed=target!=before||!requestedTag.equals(previousTag);
                if(target.requestFocusFromTouch()&&directionKey&&changed)KeyFeedback.movedTo(target);
            });
            return;
        }
        filters.get(filter).requestFocusFromTouch();
    }
    @Override void resetTabEntry(){
        focusTag="";
        filter=0;
        focusFirstAppOnEntry=true;
        listState=null;
        list.scrollToPosition(0);
    }
    @Override View managementEntryFocus(){return filters.get(0);}
    @Override void focusManagementContent(){View value=focusTag.isEmpty()?null:pageRoot.findViewWithTag(focusTag);if(value!=null&&value.isEnabled()&&value.isShown())value.requestFocusFromTouch();else focusApp(KeyFeedback.isDirectionPress());}
    @Override public void handleBack(){if(details.hasFocus()||mobileConnection.view().hasFocus())focusApp();else if(list.hasFocus())filters.get(filter).requestFocusFromTouch();else if(!managementTabFocused())managementTab().requestFocusFromTouch();else super.handleBack();}
    private void rest(){
        DesktopMedia.use(activity,"rest");restOptions();
    }
    private void restOptions(){Sheet sheet=activity.new Sheet("休息屏保");sheet.settingsLayout("关闭",sheet.dialog::dismiss);sheet.settingsActions(false);sheet.text("达到使用时长后进入休息屏保。");sheet.body.addView(DesktopMedia.notice(activity,"rest"),new LinearLayout.LayoutParams(-1,p(34)));LinearLayout options=row();sheet.body.addView(options);String[] names={"云朵","森林","星空"},files={"cloud","forest","space"};int[] values={1,0,2};for(int i=0;i<3;i++){int index=i;LinearLayout option=column();option.setGravity(Gravity.CENTER);option.setPadding(p(6.4f),p(6.4f),p(6.4f),p(6.4f));option.setFocusable(true);option.setFocusableInTouchMode(true);option.setClickable(true);option.setContentDescription("休息屏保"+names[i]);option.setBackgroundDrawable(new SettingsFocusDrawable(unit,12,store.restTheme()==values[i]?UiPalette.SELECTED:UiPalette.CONTROL,false,store.restTheme()==values[i]?UiPalette.TEXT:0x29ffffff));ImageView image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.CENTER_CROP);option.addView(image,new LinearLayout.LayoutParams(-1,p(99.84f)));TextView title=copy(names[i],15.36f,23.04f,UiPalette.TEXT);title.setText(SettingsSelectionMark.label(names[i],store.restTheme()==values[i],unit));title.setGravity(Gravity.CENTER);option.addView(title);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i>0)lp.leftMargin=p(12.8f);options.addView(option,lp);SettingsTouchClick.attach(option);option.setOnClickListener(view->{boolean changed=store.restTheme()!=values[index];if(!store.restTheme(values[index])){sheet.text("保存失败，请重试");return;}for(int item=0;item<options.getChildCount();item++){LinearLayout card=(LinearLayout)options.getChildAt(item);card.setBackgroundDrawable(new SettingsFocusDrawable(unit,12,UiPalette.CONTROL,false,values[item]==values[index]?UiPalette.TEXT:0x29ffffff));((TextView)card.getChildAt(1)).setText(SettingsSelectionMark.label(names[item],values[item]==values[index],unit));}if(changed)KeyFeedback.confirm(activity);});}
        home.quiet.components.MediaPacks media=home.quiet.components.MediaPacks.get(activity);
        Runnable refresh=()->{
            if(!media.ready("rest"))return;
            for(int i=0;i<files.length;i++){
                ImageView image=(ImageView)((LinearLayout)options.getChildAt(i)).getChildAt(0);
                if(image.getDrawable()!=null)continue;
                try(InputStream input=DesktopMedia.image(activity,"child-rest/"+files[i]+".webp")){
                    BitmapFactory.Options sample=new BitmapFactory.Options();sample.inSampleSize=4;
                    image.setImageBitmap(BitmapFactory.decodeStream(input,null,sample));
                }catch(IOException ignored){}
            }
        };
        media.observe(refresh);
        editing=sheet.dialog;sheet.dialog.setOnDismissListener(dialog->{media.remove(refresh);if(editing==sheet.dialog)editing=null;if(showing)focusShared(2); });sheet.show(options.getChildAt(store.restTheme()==0?1:store.restTheme()==1?0:2));}
    private void permission(){
        boolean fromStatus=getCurrentFocus()==timerButton,fromRules=parents==null;
        ChildTimerState state=ChildUsageService.status(this);
        Sheet sheet=activity.new Sheet(state.message);
        Button close=sheet.confirmationLayout(sheet.dialog::dismiss);
        if(state==ChildTimerState.FAULT&&!store.fault().isEmpty())sheet.text(store.fault());
        sheet.text(state==ChildTimerState.READY?"可在系统无障碍设置中管理「儿童模式计时」。":"请在系统无障碍设置中"+(state==ChildTimerState.FAULT?"重新":"")+"启用「儿童模式计时」。");
        sheet.action("无障碍设置",()->{
            sheet.dialog.dismiss();DiagnosticLog.info("child.timer.settings","state="+state.name());
            if(!new SystemSettingsRouter(this).open(Settings.ACTION_ACCESSIBILITY_SETTINGS))feedback("未找到可用设置入口，请从电视系统设置进入无障碍");
        });
        editing=sheet.dialog;
        sheet.dialog.setOnDismissListener(dialog->{
            if(editing==sheet.dialog)editing=null;
            if(showing){if(fromStatus)timerButton.requestFocusFromTouch();else if(fromRules)focusRule(3);else focusShared(4);}
        });
        sheet.show(close);
    }
    private void time(){
        if(!authorized || selected.isEmpty())return;
        String target=selected;
        ChildModePolicy.Rule original=store.rule(target);
        if(original.locked)return;
        String expectedCredential=store.credential();
        timeEditor=new ChildTimeSheet(activity,target,appName(current()),appIcons.get(target),original,draft->{
            if(!authorized||!expectedCredential.equals(store.credential()))return "家长凭据已变化，请取消后重新验证";
            if(!store.enabled())return "儿童模式已关闭，请重新核对设置";
            try{draft.validate();}catch(IllegalArgumentException error){return "请核对重复日期和使用时长";}
            if(!store.saveSettings(target,draft,original))return "配置已变化或保存未完成，请取消后核对当前设置";
            return null;
        },draft->{
            PhoneSettingsSession.get(activity).configurationChanged();success("使用时长已保存");
            if(draft.limited()&&!ChildUsageService.ready(this)){
                feedback("时长已保存，计时服务尚未就绪");permission();
            }
        });
        editing=timeEditor.dialog();
        editing.setOnDismissListener(d->{
            if(timeEditor!=null&&timeEditor.dialog()==d)timeEditor=null;
            if(editing==d)editing=null;
            if(showing){refresh();if(editing==null)focusRule(3);}
        });
        timeEditor.show();
    }
    static String duration(long value){long minutes=value/ChildModePolicy.MINUTE;return value>0&&minutes==0?"不足 1 分钟":minutes>=60?minutes/60+" 小时"+(minutes%60==0?"":" "+minutes%60+" 分钟"):minutes+" 分钟";}
    private String timeValue(ChildModePolicy.Rule r){
        if(r.locked)return "已锁定";
        if(!r.limited())return "不限时";
        if(shownTimer!=null&&shownTimer!=ChildTimerState.READY)return shownTimer.message;
        return r.mode==ChildModePolicy.SINGLE?describeTime(r)+"  剩余 "+minutesLeft(r.remaining()):usage(r);
    }
    static String windowLabel(ChildModePolicy.Rule r){
        return r.endMinute==0?"全天":PowerTimer.clock(r.startMinute)+" – "+PowerTimer.clock(r.endMinute);
    }
    private static String minutesLeft(long value){return (value+ChildModePolicy.MINUTE-1)/ChildModePolicy.MINUTE+" 分钟";}
    static String describeTime(ChildModePolicy.Rule r){
        if(r.cycling())return "每轮 "+minutesLeft(r.roundLimit)+"  每日上限 "+minutesLeft(r.limit);
        return !r.limited()?"不限时":(r.mode==ChildModePolicy.DAILY?(r.repeatDays==127?"每天 ":"循环 "):"单次 ")+duration(r.limit);
    }
    static String usage(ChildModePolicy.Rule r){
        if(r.mode==ChildModePolicy.SINGLE)return "本次已用 "+duration(r.singleUsed)+"  剩余 "+minutesLeft(r.remaining());
        if(!r.scheduled()&&r.dailyRemaining()==0)return "今天不可用  下次 "+r.nextDate();
        String state=!r.inWindow()?"时段外  ":r.restRemaining()>0?"休息中  ":"";
        String round=r.cycling()?"本轮剩余 "+minutesLeft(r.roundRemaining())+"  ":"";
        return state+round+"今日剩余 "+minutesLeft(r.dailyRemaining());
    }
    static String summary(ChildModePolicy.Rule r){
        if(r.locked)return "已锁定";
        if(r.mode==ChildModePolicy.DAILY){
            if(r.dailyRemaining()==0)return r.scheduled()?"今日额度已用完":"今天不可用";
            if(!r.inWindow())return "允许观看  "+windowLabel(r);
            if(r.restRemaining()>0)return "休息中";
        }
        return r.limited()&&r.remaining()==0?"额度已用完":describeTime(r);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int key=event.getKeyCode();if(key<KeyEvent.KEYCODE_DPAD_UP||key>KeyEvent.KEYCODE_DPAD_RIGHT)return false;View focused=getCurrentFocus();if(focused==null)return false;
        int option=filters.indexOf(focused);boolean parent=focused==parentButton,rail=list.hasFocus(),rules=details.hasFocus(),qr=mobileConnection.view().hasFocus();if(option<0&&!parent&&!rail&&!rules&&!qr)return false;
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return true;
        if(option>=0||parent){if(key==19)managementTab().requestFocusFromTouch();else if(key==20){if(parent&&!ruleRows.isEmpty())focusRule(0);else focusApp(true);}else if(key==21){if(parent)filters.get(filters.size()-1).requestFocusFromTouch();else if(option>0)filters.get(option-1).requestFocusFromTouch();}else if(key==22){if(!parent){if(option+1<filters.size())filters.get(option+1).requestFocusFromTouch();else parentButton.requestFocusFromTouch();}}return true;}
        if(rail){if(key==22){focusRule(0);return true;}if(key==21)return true;int index=0;for(int i=0;i<visible.size();i++)if(selected.equals(visible.get(i).activityInfo.packageName))index=i;if(key==19&&index==0){filters.get(filter).requestFocusFromTouch();return true;}int next=index+(key==19?-1:1);if(next>=0&&next<visible.size()){selected=visible.get(next).activityInfo.packageName;render();focusApp(true);}return true;}
        if(key==21){focusApp(true);return true;}if(qr){if(key==19){for(int i=ruleRows.size()-1;i>=0;i--)if(ruleRows.get(i).isEnabled()){ruleRows.get(i).requestFocusFromTouch();break;}}return true;}
        int at=ruleRows.indexOf(focused);if(at<0)return true;if(key==19||key==20){int step=key==19?-1:1,next=at+step;while(next>=0&&next<ruleRows.size()&&!ruleRows.get(next).isEnabled())next+=step;if(next>=0&&next<ruleRows.size())ruleRows.get(next).requestFocusFromTouch();else if(key==19)parentButton.requestFocusFromTouch();else if(mobileConnection.view().isFocusable())mobileConnection.view().requestFocusFromTouch();}return true;
    }
    private final class SelectionSurface extends LayerDrawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean selected,focused;
        SelectionSurface(){super(new Drawable[]{new SettingsFocusDrawable(unit,12,Color.TRANSPARENT)});}
        @Override protected boolean onStateChange(int[] states){boolean window=false,focus=false;selected=false;int count=0;for(int value:states){if(value==android.R.attr.state_selected)selected=true;else count++;if(value==android.R.attr.state_focused)focus=true;if(value==android.R.attr.state_window_focused)window=true;}focused=focus&&window;int[] base=new int[count];int index=0;for(int value:states)if(value!=android.R.attr.state_selected)base[index++]=value;super.onStateChange(base);invalidateSelf();return true;}
        @Override public void draw(Canvas canvas){Rect bounds=getBounds();RectF area=new RectF(bounds);if(selected&&!focused){paint.setStyle(Paint.Style.FILL);paint.setColor(0x0bffffff);SurfaceCorners.draw(canvas,area,px(12),px(12),paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.75f*unit);paint.setColor(UiPalette.EDGE);area.inset(.375f*unit,.375f*unit);SurfaceCorners.draw(canvas,area,px(12),px(12),paint);paint.setStyle(Paint.Style.FILL);}super.draw(canvas);}
    }
    private final class Cards extends RecyclerView.Adapter<Cards.Holder>{
        final class Holder extends RecyclerView.ViewHolder {final LinearLayout box;final ImageView icon;final TextView title,state;Holder(LinearLayout box,ImageView icon,TextView title,TextView state){super(box);this.box=box;this.icon=icon;this.title=title;this.state=state;}}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){
            LinearLayout box=row();box.setGravity(Gravity.CENTER_VERTICAL);box.setPadding(px(12),px(8),px(12),px(8));box.setFocusable(true);box.setFocusableInTouchMode(true);box.setClickable(true);box.setClipChildren(false);box.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);box.setBackgroundDrawable(new SelectionSurface());SettingsTouchClick.attach(box);box.setLayoutParams(new RecyclerView.LayoutParams(-1,px(58.32f)));
            ImageView art=icon(null,38);LinearLayout.LayoutParams ip=(LinearLayout.LayoutParams)art.getLayoutParams();ip.width=ip.height=px(38.4f);ip.rightMargin=px(12);art.setLayoutParams(ip);box.addView(art);
            LinearLayout copy=column();copy.setGravity(Gravity.CENTER_VERTICAL);TextView name=label("",14),state=label("",11);name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14.4f*unit);state.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,10.56f*unit);for(TextView text:new TextView[]{name,state}){text.setSingleLine();text.setEllipsize(android.text.TextUtils.TruncateAt.END);text.setDuplicateParentStateEnabled(true);text.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));}state.setAlpha(.7f);copy.addView(name);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=px(5);copy.addView(state,sp);copy.setDuplicateParentStateEnabled(true);box.addView(copy,new LinearLayout.LayoutParams(0,-1,1));return new Holder(box,art,name,state);
        }
        @Override public void onBindViewHolder(Holder holder,int position){
            ResolveInfo info=visible.get(position);String pkg=info.activityInfo.packageName;holder.title.setText(appName(info));Drawable art=appIcons.get(pkg);holder.icon.setImageDrawable(art.getConstantState()==null?art:art.getConstantState().newDrawable(getResources()));holder.box.setTag("child-app-"+pkg);bindState(holder,pkg);
            holder.box.setOnFocusChangeListener((view,focused)->{
                if(!focused)return;
                focusFirstAppOnEntry=false;
                focusTag="child-app-"+pkg;
                if(!selected.equals(pkg)){selected=pkg;updateAppSelection();render();}
            });
            holder.box.setOnClickListener(view->{holder.box.requestFocusFromTouch();if(!selected.equals(pkg)){selected=pkg;render();}focusRule(0);KeyFeedback.confirm(activity);});
        }
        @Override public void onBindViewHolder(Holder holder,int position,List<Object> payloads){if(payloads.isEmpty())onBindViewHolder(holder,position);else bindState(holder,visible.get(position).activityInfo.packageName);}
        private void bindState(Holder holder,String pkg){holder.state.setText(appStates.get(pkg));holder.box.setSelected(pkg.equals(selected));holder.box.setContentDescription(holder.title.getText()+"  "+holder.state.getText());}
        @Override public int getItemCount(){return visible.size();}
    }
}
