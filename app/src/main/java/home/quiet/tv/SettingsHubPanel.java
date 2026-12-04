package home.quiet.tv;

import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Section entry points use the existing production tools and their retained state. */
final class SettingsHubPanel extends ManagementPanel {
    private final int section;
    private final ArrayList<DesktopSettingsRow> rows=new ArrayList<>();
    private ScrollView scroll;
    private DesktopSettingsRow sounds,update,updateGuide,automaticUpdate,clearCache;
    private final UpdateRepository.Listener updatesChanged=this::refreshUpdate;
    private final Runnable cacheChanged=this::refreshCache;
    private final ExecutorService cacheWorker=Executors.newSingleThreadExecutor();
    private AppCacheCleaner.Snapshot cacheSnapshot=new AppCacheCleaner.Snapshot(0,0);
    private ManagementUi.Sheet cacheSheet;
    private boolean cacheBusy,destroyed;
    private MemoPanel memos;
    private DesktopSettingsRow memoRow;
    private String focusTag;
    private boolean openingUpdateAfterCheck;
    private String acknowledgedAttempt;
    SettingsHubPanel(AppManagementActivity activity,int section){super(activity);this.section=section;}
    @Override public void onCreate(Bundle state){
        pageRoot=column();scroll=activity.settingsScroll();scroll.setFocusable(false);scroll.setVerticalScrollBarEnabled(false);activity.addSettingsScroll(pageRoot,scroll);
        LinearLayout body=column();scroll.addView(body);activity.attachPanel(pageRoot);
        if(section==SettingsPages.QUICK){
            LinearLayout controls=group(body,activity.tr("常用控制","Quick controls"));
            sounds=setting(controls,activity.tr("按键音","Key sounds"),"sound","quick-sounds",()->{DesktopSettingsStore store=new DesktopSettingsStore(this);store.keySounds(!store.keySounds());sounds.checked(store.keySounds());});sounds.checked(new DesktopSettingsStore(this).keySounds());
            setting(controls,activity.tr("更换壁纸","Change background"),"desktop","quick-wallpaper",()->activity.selectManagementPage(SettingsPages.DESKTOP));
            setting(controls,activity.tr("网络设置","Network settings"),"tools","quick-network",()->{if(!new SystemSettingsRouter(activity).open(android.provider.Settings.ACTION_WIFI_SETTINGS))message("当前电视没有可用的网络设置入口，可前往通用设置测试其他方式");});
            gap(body,12);LinearLayout tools=group(body,activity.tr("工具","Tools"));
            setting(tools,activity.tr("文件传输","File transfer"),"logs","quick-files",()->activity.selectManagementPage(SettingsPages.FILES));
            memos=new MemoPanel(activity,()->memoRow.value(memos.unfinished()<0?activity.tr("读取失败","Unavailable"):memos.unfinished()+activity.tr(" 条未完成"," unfinished")));
            memoRow=setting(tools,activity.tr("备忘录","My notes"),"logs","quick-memos",memos::show);
            setting(tools,activity.tr("信号源","Inputs"),"desktop","quick-source",()->activity.selectManagementPage(SettingsPages.STARTUP));
        }else{
            LinearLayout software=group(body,activity.tr("软件更新","Software updates"));
            update=setting(software,activity.tr("软件更新","Software updates"),"refresh","help-update",this::openUpdate);
            UpdateRepository repository=UpdateRepository.get(activity);
            updateGuide=setting(software,activity.tr("查看更新指引","Update instructions"),"info","help-update-guide",
                    ()->activity.helpUpdateGuide(updateGuideReason(repository)));
            automaticUpdate=activity.setting(activity.tr("自动更新","Automatic updates"),"refresh","help-automatic-update");
            automaticUpdate.setOnClickListener(v->repository.automaticUpdate(!repository.automaticUpdate()));
            activity.addSetting(software,automaticUpdate);rows.add(automaticUpdate);
            gap(body,12);LinearLayout storage=group(body,activity.tr("存储与缓存","Storage and cache"));
            clearCache=setting(storage,activity.tr("清除缓存","Clear cache"),"","help-clear-cache",this::confirmClearCache);
            clearCache.value(activity.tr("计算中","Calculating"));
            gap(body,12);LinearLayout help=group(body,activity.tr("问题与反馈","Questions and feedback"));
            setting(help,activity.tr("诊断日志","Diagnostic logs"),"logs","help-diagnostics",()->activity.helpTool("logs"));
            setting(help,activity.tr("加入交流群","Join the community"),"info","help-community",()->activity.helpTool("community")).value(activity.tr("提反馈、提建议","Feedback and suggestions"));
            gap(body,12);LinearLayout about=group(body,activity.tr("关于","About"));
            DesktopSettingsRow aboutRow=setting(about,activity.tr("关于 Quiet TV","About Quiet TV"),"info","help-about",()->activity.helpTool("about"));
            aboutRow.value(activity.tr("设备与开源信息","Device and open-source information"));aboutRow.brandIcon(R.drawable.launcher_icon);
        }
        activity.wireRows(rows.toArray(new DesktopSettingsRow[0]),managementTab());if(update!=null)refreshUpdate();if(state!=null)focusTag=state.getString("focus");if(memos!=null)memos.restoreState(state);
    }
    private LinearLayout group(LinearLayout body,String title){body.addView(activity.section(title));LinearLayout group=activity.group();body.addView(group);return group;}
    private DesktopSettingsRow setting(LinearLayout group,String title,String icon,String tag,Runnable action){DesktopSettingsRow row=activity.setting(title,icon,tag);row.tail("arrow");row.setOnClickListener(v->action.run());activity.addSetting(group,row);rows.add(row);return row;}
    void toolReturned(String kind){String tag=kind.equals("logs")?"help-diagnostics":"help-"+kind;View row=pageRoot.findViewWithTag(tag);if(row!=null){focusTag=tag;row.requestFocusFromTouch();}}
    @Override void resetTabEntry(){focusTag=null;scroll.scrollTo(0,0);}
    @Override void focusManagementContent(){View target=focusTag==null?null:pageRoot.findViewWithTag(focusTag);if(target==null||!target.isEnabled()||!target.isShown())target=rows.get(0);target.requestFocus();}
    @Override public void handleBack(){if(!managementTabFocused())managementTab().requestFocus();else super.handleBack();}
    private void openUpdate(){
        UpdateRepository repository=UpdateRepository.get(activity);
        UpdateState state=repository.snapshot();
        if(state.install.waiting()&&!state.awaitingSystemPrompt()){
            repository.readback();
            if(repository.snapshot().canRetryFile)activity.helpTool("update");
        }else if(repository.installBusy||state.canDispatch||state.canConfirm||state.awaitingSystemPrompt()||repository.downloading||repository.verifying
                ||repository.ready||!repository.downloadError.isEmpty()){
            activity.helpTool("update");
        }else{
            if(state.install==UpdateState.Install.SUCCESS||state.install.unsuccessful())acknowledgedAttempt=state.attempt;
            openingUpdateAfterCheck=true;
            repository.check(true);
            refreshUpdate();
        }
    }
    private String updateGuideReason(UpdateRepository repository){
        return !repository.unavailableReason.isEmpty()?repository.unavailableReason:repository.installError;
    }
    private void refreshUpdate(){
        UpdateRepository repository=UpdateRepository.get(activity);
        UpdateState state=repository.snapshot();
        String result="";
        OperationFeedback.Kind tone=null;
        if(repository.checking){result=activity.tr("正在检查更新","Checking for updates");tone=OperationFeedback.Kind.PROGRESS;}
        else if(state.install.waiting()||repository.installBusy){
            result=state.canRetryFile?activity.tr("安装结果待确认","Installation result pending"):activity.tr("正在核对安装结果","Checking installation");
            tone=state.canRetryFile?OperationFeedback.Kind.INFO:OperationFeedback.Kind.PROGRESS;
        }else if(!state.attempt.equals(acknowledgedAttempt)&&state.install==UpdateState.Install.SUCCESS){result=activity.tr("更新已安装","Update installed");tone=OperationFeedback.Kind.SUCCESS;}
        else if(!state.attempt.equals(acknowledgedAttempt)&&state.install.unsuccessful()){
            result=repository.installError.isEmpty()?activity.tr("安装未完成","Installation incomplete"):repository.installError;
            tone=OperationFeedback.Kind.ERROR;
        }else if(!repository.checkError.isEmpty()){
            result=repository.checkError; tone=OperationFeedback.Kind.ERROR;
        }else if(!repository.downloadError.isEmpty()){
            result=repository.downloadError;tone=OperationFeedback.Kind.ERROR;
        }else if(!repository.unavailableReason.isEmpty()){
            result=activity.tr("新版暂无匹配安装包","No compatible package");tone=OperationFeedback.Kind.ERROR;
        }else if(repository.downloading||repository.verifying){
            result=repository.verifying?activity.tr("正在校验安装包","Verifying package"):activity.tr("正在下载更新","Downloading update");
            tone=OperationFeedback.Kind.PROGRESS;
        }else if(repository.available!=null)result=activity.tr("发现新版","Update available");
        else if(repository.checked){result=activity.tr("已是最新可用版本","Up to date");tone=OperationFeedback.Kind.SUCCESS;}
        update.updateVersion(BuildConfig.VERSION_NAME,BuildConfig.UPDATE_CHANNEL,result,tone);
        if(state.install==UpdateState.Install.SUCCESS||state.install.unsuccessful())repository.installNotice=false;
        boolean installRecovery=!state.attempt.equals(acknowledgedAttempt)
                &&(state.install==UpdateState.Install.FAILED||state.install==UpdateState.Install.INTERRUPTED);
        boolean showGuide=!repository.updateWorkInProgress()&&(repository.checkError.isEmpty()&&!repository.unavailableReason.isEmpty()||installRecovery);
        if(!showGuide&&updateGuide.isFocused())update.requestFocusFromTouch();
        updateGuide.setVisibility(showGuide?View.VISIBLE:View.GONE);
        update.setNextFocusDownId((showGuide?updateGuide:automaticUpdate).getId());
        automaticUpdate.setNextFocusUpId((showGuide?updateGuide:update).getId());
        automaticUpdate.checked(repository.automaticUpdate());
        if(openingUpdateAfterCheck&&!repository.checking){
            openingUpdateAfterCheck=false;
            if(repository.checkError.isEmpty()&&repository.available!=null)activity.helpTool("update");
        }
    }
    @Override protected void onResume(){
        super.onResume();
        if(memos!=null)memos.refreshCount();
        if(sounds!=null)sounds.checked(new DesktopSettingsStore(this).keySounds());
        if(update!=null){
            UpdateRepository repository=UpdateRepository.get(activity);
            repository.readback();
            repository.add(updatesChanged);
        }
        if(clearCache!=null){
            PhoneSettingsSession.get(activity).observeConfiguration(cacheChanged);
            refreshCache();
        }
    }
    @Override protected void onPause(){
        openingUpdateAfterCheck=false;
        if(update!=null)UpdateRepository.get(activity).remove(updatesChanged);
        if(clearCache!=null)PhoneSettingsSession.get(activity).forgetConfiguration(cacheChanged);
        View focus=getCurrentFocus();
        if(focus!=null&&pageRoot.hasFocus()&&focus.getTag() instanceof String)focusTag=(String)focus.getTag();
        super.onPause();
    }
    @Override protected void onStop(){
        if(cacheSheet!=null&&!cacheBusy)cacheSheet.dialog.dismiss();
        super.onStop();
    }
    @Override protected void onDestroy(){
        destroyed=true;
        if(cacheSheet!=null){
            cacheSheet.dialog.setOnDismissListener(null);
            cacheSheet.dialog.dismiss();
            cacheSheet=null;
        }
        cacheWorker.shutdown();
        if(memos!=null)memos.destroy();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state){View focus=getCurrentFocus();if(focus!=null&&pageRoot.hasFocus()&&focus.getTag() instanceof String)focusTag=(String)focus.getTag();state.putString("focus",focusTag);if(memos!=null)memos.saveState(state);}

    private void refreshCache(){
        if(!showing||destroyed)return;
        cacheWorker.execute(()->{
            AppCacheCleaner.Snapshot snapshot=AppCacheCleaner.inspect(activity);
            activity.runOnUiThread(()->{
                if(destroyed)return;
                cacheSnapshot=snapshot;
                clearCache.value(snapshot.label);
            });
        });
    }
    private void confirmClearCache(){
        if(cacheSheet!=null||cacheBusy||destroyed)return;
        ManagementUi.Sheet sheet=activity.new Sheet(activity.tr("清除缓存","Clear cache"));
        cacheSheet=sheet;
        sheet.confirmationLayout(()->{if(!cacheBusy)sheet.dialog.dismiss();});
        sheet.settingsActions(true);
        TextView sizeLine=activity.label(activity.tr("当前缓存占用 ","Current cache size: ")+cacheSnapshot.label,12);
        sizeLine.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,activity.px(17.92f*.75f));
        sizeLine.setTextColor(UiPalette.TEXT);
        sheet.body.addView(sizeLine);
        TextView noteLine=activity.label(activity.tr("仅清理缩略图、图标缓存和过期临时文件。壁纸、应用图标和桌面设置会保留。","Clears only wallpaper thumbnails, icon library cache, and stale temporary files. Uploaded wallpapers, app icons, and desktop settings are kept."),12);
        noteLine.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,activity.px(15.36f*.75f));
        noteLine.setTextColor(UiPalette.SECONDARY);
        sheet.body.addView(noteLine);
        Button cancel=sheet.action(activity.tr("取消","Cancel"),()->{if(!cacheBusy)sheet.dialog.dismiss();});
        sheet.action(activity.tr("清除缓存","Clear cache"),()->{
            if(cacheBusy)return;
            cacheBusy=true;
            cancel.setEnabled(false);
            for(int i=0;i<sheet.actions.getChildCount();i++)sheet.actions.getChildAt(i).setEnabled(false);
            cacheWorker.execute(()->{
                AppCacheCleaner.Result result=AppCacheCleaner.clear(activity);
                activity.runOnUiThread(()->{
                    if(destroyed||cacheSheet!=sheet)return;
                    cacheBusy=false;
                    cacheSnapshot=new AppCacheCleaner.Snapshot(result.remainingBytes,result.remainingFiles);
                    clearCache.value(result.remainingLabel);
                    PhoneSettingsSession.get(activity).configurationChanged();
                    sheet.dialog.dismiss();
                    success(result.freedBytes>0
                            ?activity.tr("已清除缓存，释放 "+result.freedLabel,"Cache cleared, freed "+result.freedLabel)
                            :activity.tr("缓存已清理","Cache cleared"));
                });
            });
        });
        sheet.dialog.setOnKeyListener((dialog,key,event)->KeyFeedback.backKey(activity,event,!cacheBusy,sheet.dialog::dismiss));
        sheet.dialog.setOnDismissListener(d->{
            if(cacheSheet==sheet){
                cacheSheet=null;
                cacheBusy=false;
                focusTag="help-clear-cache";
                if(showing&&!isFinishing())clearCache.post(clearCache::requestFocusFromTouch);
            }
        });
        sheet.show(cancel);
    }
}
