package home.quiet.tv;

import android.os.Bundle;
import java.util.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** Lifecycle adapter for the existing weather editor and its permission callbacks. */
final class WeatherSettingsPanel extends SettingsListPanel {
    private DesktopWeatherPanel weather;
    private ToolsSettingsPanel tools;
    private DesktopSettingsRow autoUsb, bootAds;
    private android.app.Dialog systemSettingsSheet;
    private boolean entryKeyHeld;
    private final SystemSettingsTrial systemSettingsTrial, networkSettingsTrial;
    private final boolean general;
    private final Runnable guardChanged=()->{refreshGuard();tools.refreshTimerSheet();};
    private final ManagementAdb.Listener adbChanged=()->{refreshAdb();refreshBootAds();tools.refreshTimerSheet();};
    WeatherSettingsPanel(AppManagementActivity activity,boolean general){super(activity);this.general=general;systemSettingsTrial=new SystemSettingsTrial(activity);networkSettingsTrial=new SystemSettingsTrial(activity,android.provider.Settings.ACTION_WIFI_SETTINGS);}
    @Override public void onCreate(Bundle state){
        LinearLayout body=createList();
        if(general){
            tools=new ToolsSettingsPanel(this,group(body,activity.tr("工具","Tools")));
            gap(body,12);
        }
        weather=new DesktopWeatherPanel(activity,group(body,activity.tr("天气","Weather")));
        Collections.addAll(rows,weather.rows());
        if(general){
            gap(body,12);
            LinearLayout desktop=group(body,activity.tr("桌面与启动","Desktop and startup"));
            autoUsb=desktopToggle(desktop,activity.tr("在桌面插入 U 盘时自动打开","Open USB drives when connected on Home"),"auto-open-usb","auto-open-usb");
            refreshDesktopSwitch();
            setting(desktop,activity.tr("桌面管理","Desktop management"),"shield","desktop-guard",activity::guardTool);
            setting(desktop,activity.tr("开机直达","Startup destination"),"desktop","startup-destination",activity::startupTool);
            refreshStartup();
            bootAds=setting(desktop,activity.tr("开机广告","Startup ads"),"","boot-ads",activity::bootAdTool);
            refreshBootAds();
            gap(body,12);
            LinearLayout inputs=group(body,activity.tr("连接与信号源","Connections and inputs"));
            setting(inputs,"ADB 管理","","adb-management",activity::adbTool);
            refreshAdb();
            setting(inputs,activity.tr("信号源配置","Input configuration"),"tools","input-configuration",activity::sourceTool);
            refreshSource();
            setupEntryRow(inputs,activity.tr("网络设置","Network settings"),"general-network-settings",networkSettingsTrial);
            setupEntryRow(inputs,activity.tr("电视系统设置","TV system settings"),"general-system-settings",systemSettingsTrial);
        }
        wireList(state);
        if(state!=null)weather.restore(state);
    }
    private DesktopSettingsRow refreshStartup(){
        BootAppStore boot=new BootAppStore(this);
        DesktopSettingsRow row=pageRoot.findViewWithTag("startup-destination");
        row.value(boot.enabled()?boot.label():activity.tr("Quiet TV 首页","Quiet TV Home"));
        return row;
    }
    private void refreshBootAds(){if(bootAds!=null)bootAds.value(BootAdSheet.label(activity,BootAdSettings.get(activity).state().status));}
    private final Runnable phoneChanged=this::phoneChanged;
    private String phoneWeatherKey="",phoneGeneralKey="";
    private void phoneChanged(){if(!showing)return;if(general)tools.configurationChanged();refreshBootAds();refreshDesktopSwitch();WeatherStore store=new WeatherStore(this);WeatherData data=store.cached(activity.chinese());String weatherKey=store.key(activity.chinese())+store.enabled()+":"+(data==null?0:data.fetchedAt);if(!weatherKey.equals(phoneWeatherKey)){phoneWeatherKey=weatherKey;weather.settingsChanged();}String generalKey=new BootAppStore(this).target()+new BootAppStore(this).hdmiBoot()+getSharedPreferences("boot-app",0).getAll().toString()+getSharedPreferences("device-input-profile",0).getString("profile","")+new HomeGuardState(this,false).preferences.getAll().toString();if(general&&!generalKey.equals(phoneGeneralKey)){phoneGeneralKey=generalKey;refreshSource();refreshGuard();refreshStartup();}}
    @Override protected void onResume(){super.onResume();PhoneSettingsSession.get(activity).observeConfiguration(phoneChanged);weather.resume();refreshDesktopSwitch();if(general){tools.resume();ManagementAdb.get(activity).addListener(adbChanged);refreshAdb();refreshBootAds();refreshSource();DesktopSwitch.get(activity).listen(guardChanged);refreshGuard();refreshStartup();}restoreScroll();}
    @Override protected void onPause(){PhoneSettingsSession.get(activity).forgetConfiguration(phoneChanged);if(general){tools.pause();DesktopSwitch.get(activity).forget(guardChanged);ManagementAdb.get(activity).removeListener(adbChanged);}remember();weather.pause();super.onPause();}
    @Override protected void onStop(){if(general)tools.stop();if(systemSettingsSheet!=null)systemSettingsSheet.dismiss();super.onStop();}
    @Override protected void onDestroy(){if(general){tools.destroy();DesktopSwitch.get(activity).forget(guardChanged);ManagementAdb.get(activity).removeListener(adbChanged);}weather.destroy();super.onDestroy();}
    @Override void permissionResult(int request,int[] results){weather.permissionResult(request);}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);weather.save(state);}
    private void setupEntryRow(LinearLayout group,String title,String tag,SystemSettingsTrial trial){
        DesktopSettingsRow row=setting(group,title,"tools",tag,()->openEntry(tag,title,trial,false));
        row.value(activity.tr("打不开时长按","Long-press if it does not open"));
        row.setOnKeyListener((view,key,event)->{
            if(KeyFeedback.confirmKey(key)){
                if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)entryKeyHeld=!event.isCanceled();
                else if(event.getAction()==KeyEvent.ACTION_UP)entryKeyHeld=false;
            }
            return false;
        });
        row.setOnFocusChangeListener((view,focused)->{if(!focused)entryKeyHeld=false;});
        row.setOnLongClickListener(view->{
            boolean confirm=entryKeyHeld&&systemSettingsSheet==null;
            entryKeyHeld=false;
            entryOptions(tag,title,trial);
            if(confirm)KeySounds.play(activity,KeySoundPolicy.CONFIRM);
            return true;
        });
    }
    private void openEntry(String tag,String title,SystemSettingsTrial trial,boolean next){
        if(!trial.open(next)){
            boolean tried=trial.hasTried();
            if(!next&&!tried)entryOptions(tag,title,trial);
            else message(activity.tr(tried?"没有其他可用入口，可长按后重新检测":"当前电视没有可用的"+title+"入口，请使用遥控器或导出诊断日志",tried?"No further entry is available; long-press to detect again":"No entry is available; use the TV remote or export logs"));
        }
    }
    private void entryOptions(String tag,String title,SystemSettingsTrial trial){
        if(systemSettingsSheet!=null)return;
        ManagementUi.Sheet sheet=activity.new Sheet(title);
        Button close=sheet.settingsLayout(activity.tr("关闭","Close"),sheet.dialog::dismiss);
        String confirmation=trial.confirmation();
        List<SystemSettingsTrial.Candidate> candidates=trial.candidates(activity.chinese());
        LinearLayout entries=column();
        entries.setBackgroundDrawable(activity.settingsCard(12));
        sheet.body.addView(entries,new LinearLayout.LayoutParams(-1,-2));
        ArrayList<View> rows=new ArrayList<>();
        for(SystemSettingsTrial.Candidate candidate:candidates){
            String glyph;
            switch(candidate.page){
                case NETWORK: case ETHERNET: glyph="header-ethernet";break;
                case WIFI: glyph="header-wifi";break;
                default: glyph="header-settings";
            }
            DesktopSettingsRow entry=entryOption(sheet,entries,candidate.title,candidate.appName,glyph,()->{
                if(!trial.openCandidate(candidate.id))message(activity.tr("此入口暂不可用，请尝试其他入口","Entry unavailable; try another"));
            });
            if(candidate.preferred)entry.value(activity.tr("当前默认","Default"));
            rows.add(entry);
        }
        ArrayList<Button> actions=new ArrayList<>();
        if(candidates.isEmpty()){
            rows.add(entryOption(sheet,entries,activity.tr("诊断日志","Diagnostic logs"),
                activity.tr("暂未识别到可用入口，可使用电视遥控器","No entry found. Use the TV remote."),
                "note",()->activity.helpTool("logs")));
        }else{
            actions.add(entryAction(sheet,activity.tr("尝试其他打开方式","Try another way"),()->openEntry(tag,title,trial,true)));
            if(trial.hasTried())actions.add(entryAction(sheet,activity.tr("重新检测入口","Detect again"),()->openEntry(tag,title,trial,false)));
            if(trial.hasSaved())actions.add(entryAction(sheet,activity.tr("恢复默认顺序","Reset order"),()->{
                trial.reset();success(activity.tr("已恢复默认入口顺序","Default order restored"));
            }));
        }
        Button remember=null;
        if(!confirmation.isEmpty()){
            remember=entryAction(sheet,activity.tr("已正常打开，记住此方式","It worked; remember this way"),()->{
                if(trial.remember(confirmation))success(activity.tr("已记住当前电视的打开方式","Opening method saved for this TV"));
                else error(activity.tr("入口已变化或测试已过期，请重新打开设置","The entry changed or the test expired; open settings again"));
            });
            remember.setBackgroundDrawable(activity.settingsControl(999,UiPalette.CONTROL,UiPalette.EDGE,true));
            actions.add(remember);
        }
        sheet.settingsActions(!actions.isEmpty());
        sheet.contentSize(actions.size()>3?560:activity.chinese()?480:520,380);
        View first=rows.get(0), last=rows.get(rows.size()-1);
        close.setNextFocusDownId(first.getId());
        for(int i=0;i<rows.size();i++){
            View row=rows.get(i);
            row.setNextFocusUpId((i==0?close:rows.get(i-1)).getId());
            if(i+1<rows.size())row.setNextFocusDownId(rows.get(i+1).getId());
        }
        if(!actions.isEmpty())last.setNextFocusDownId(actions.get(0).getId());
        for(Button action:actions)action.setNextFocusUpId(last.getId());
        systemSettingsSheet=sheet.dialog;
        sheet.dialog.setOnDismissListener(d->{
            systemSettingsSheet=null;focusTag=tag;
            if(showing&&!isFinishing())pageRoot.findViewWithTag(tag).requestFocusFromTouch();
        });
        sheet.show(remember==null?first:remember);
    }
    private DesktopSettingsRow entryOption(ManagementUi.Sheet sheet,LinearLayout entries,String title,
            String detail,String glyph,Runnable action){
        DesktopSettingsRow row=new DesktopSettingsRow(activity,title,glyph,true);
        QuickControlIcon icon=new QuickControlIcon(glyph);
        icon.color(UiPalette.SECONDARY);
        row.icon(icon);
        if(!detail.equalsIgnoreCase(title))row.description(detail);
        row.tail("arrow");
        row.setOnClickListener(v->{sheet.dialog.dismiss();action.run();});
        entries.addView(row,new LinearLayout.LayoutParams(-1,px(47)));
        return row;
    }
    private Button entryAction(ManagementUi.Sheet sheet,String label,Runnable action){
        Button button=sheet.action(label,()->{sheet.dialog.dismiss();action.run();});
        button.setId(androidx.core.view.ViewCompat.generateViewId());
        button.setSingleLine(true);
        return button;
    }
    private DesktopSettingsRow desktopToggle(LinearLayout group,String title,String tag,String key){
        DesktopSettingsRow row=activity.setting(title,"desktop",tag);
        row.setOnClickListener(v->{
            try{
                new DesktopSettingsStore(this).savePhoneValue(key,!getSharedPreferences("desktop-settings",0).getBoolean(key,false));
                PhoneSettingsSession.get(activity).configurationChanged();
            }catch(java.io.IOException error){message(error.getMessage());}
            refreshDesktopSwitch();
        });
        activity.addSetting(group,row);
        rows.add(row);
        return row;
    }
    private void refreshDesktopSwitch(){
        if(!general||pageRoot==null)return;
        DesktopSettingsStore settings=new DesktopSettingsStore(this);
        autoUsb.checked(settings.autoOpenUsb());
    }
    void settingsChanged(){weather.settingsChanged();}

    void filesToolReturned(){if(general)tools.filesToolReturned();}
    void backupToolReturned(){if(general)tools.backupToolReturned();}
    void startupToolReturned(){if(general)refreshStartup().requestFocusFromTouch();}
    private void refreshGuard(){
        JSONObject current=DesktopSwitch.get(activity).state().optJSONObject("systemDefault");
        DesktopSettingsRow row=(DesktopSettingsRow)pageRoot.findViewWithTag("desktop-guard");
        String code=current==null?"review":current.optString("status","review");
        String label=current==null?"默认桌面未确认":current.optString("summary");
        DesktopGuardSheet.guardStatus(row,label,code);
    }
    void guardToolReturned(){if(general){refreshGuard();pageRoot.findViewWithTag("desktop-guard").requestFocusFromTouch();}}
    private void refreshSource(){
        if(!general)return;
        DesktopSettingsRow row=(DesktopSettingsRow)pageRoot.findViewWithTag("input-configuration");
        BootAppStore boot=new BootAppStore(this);
        if(!boot.watchTarget().isEmpty()){
            String label=boot.watchLabel();
            row.value(label.isEmpty()?activity.tr("已配置","Configured"):label);
        }else{
            boolean hasMenu=new SourcePairingStore(this).entry()!=null;
            row.value(hasMenu?activity.tr("原厂信号源菜单","Original input menu"):activity.tr("尚未配置","Not configured"));
        }
    }
    private void refreshAdb(){
        if(!general||pageRoot==null)return;
        DesktopSettingsRow row=(DesktopSettingsRow)pageRoot.findViewWithTag("adb-management");
        if(row==null)return;
        ManagementAdb connection=ManagementAdb.get(activity);String label=connection.label();
        settingsStatus(row,label,connection.tone(),"unplug");
    }
    void adbToolReturned(){if(general){refreshAdb();pageRoot.findViewWithTag("adb-management").requestFocusFromTouch();}}
    void sourceToolReturned(){if(general){refreshSource();pageRoot.findViewWithTag("input-configuration").requestFocusFromTouch();}}
}
