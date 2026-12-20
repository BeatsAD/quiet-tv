package home.quiet.tv;

import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.util.concurrent.ExecutorService;

/** Section entry points use the existing production tools and their retained state. */
final class SettingsHubPanel extends SettingsListPanel {
    private final java.util.Map<String,DesktopSettingsRow> mediaRows=new java.util.LinkedHashMap<>();
    private DesktopSettingsRow downloadAll;
    private void mediaStatus(){
        home.quiet.components.MediaPacks packs=home.quiet.components.MediaPacks.get(activity);
        boolean installed=true;
        for(String id:mediaRows.keySet()){
            installed&=packs.ready(id);
            String status="failed".equals(packs.state(id))?activity.tr("未完成，重试","Retry"):packs.label(id);
            mediaRows.get(id).value(status+"  "+DesktopMedia.size(packs.size(id)));
        }
        long remaining=packs.remaining();
        downloadAll.value(remaining>0?DesktopMedia.size(remaining):installed?activity.tr("已全部安装","Installed"):activity.tr("处理中","In progress"));
    }
    private final Runnable mediaChanged=this::mediaStatus;
    private DesktopSettingsRow update,updateGuide,automaticUpdate,clearCache;
    private final UpdateRepository.Listener updatesChanged=this::refreshUpdate;
    private final Runnable cacheChanged=this::refreshCache;
    private final ExecutorService cacheWorker=home.quiet.tv.core.QuietExecutors.serial("quiet-settings-hub-panel",30);
    private AppCacheCleaner.Snapshot cacheSnapshot=new AppCacheCleaner.Snapshot(0,0);
    private ManagementUi.Sheet cacheSheet;
    private boolean cacheBusy,destroyed;
    private boolean openingUpdateAfterCheck;
    private String acknowledgedAttempt;
    SettingsHubPanel(AppManagementActivity activity){super(activity);}
    @Override public void onCreate(Bundle state){
        LinearLayout body=createList();
        LinearLayout software=group(body,activity.tr("软件更新","Software updates"));
        update=setting(software,activity.tr("软件更新","Software updates"),"refresh","help-update",this::openUpdate);
        UpdateRepository repository=UpdateRepository.get(activity);
        updateGuide=setting(software,activity.tr("查看更新指引","Update instructions"),"info","help-update-guide",
                ()->activity.helpUpdateGuide(updateGuideReason(repository)));
        automaticUpdate=activity.setting(activity.tr("自动更新","Automatic updates"),"refresh","help-automatic-update");
        automaticUpdate.setOnClickListener(v->repository.automaticUpdate(!repository.automaticUpdate()));
        activity.addSetting(software,automaticUpdate);rows.add(automaticUpdate);
        gap(body,12);LinearLayout online=group(body,activity.tr("在线素材","Online media"));
        home.quiet.components.MediaPacks packs=home.quiet.components.MediaPacks.get(activity);
        downloadAll=setting(online,activity.tr("全部下载","Download all"),"","media-all",()->{
            try{if(packs.remaining()>0)packs.startAll();}
            catch(java.io.IOException error){activity.message(error.getMessage());}
        });
        for(String id:DesktopMedia.IDS)if(packs.supported(id)){
            mediaRows.put(id,setting(online,DesktopMedia.title(activity,id),"","media-"+id,()->DesktopMedia.show(activity,id,false)));
        }
        gap(body,12);LinearLayout storage=group(body,activity.tr("存储与缓存","Storage and cache"));
        clearCache=setting(storage,activity.tr("清除缓存","Clear cache"),"","help-clear-cache",this::confirmClearCache);
        clearCache.value(activity.tr("计算中","Calculating"));
        gap(body,12);LinearLayout help=group(body,activity.tr("问题与反馈","Questions and feedback"));
        setting(help,activity.tr("诊断日志","Diagnostic logs"),"logs","help-diagnostics",()->activity.helpTool("logs"));
        setting(help,activity.tr("加入交流群","Join the community"),"info","help-community",()->activity.helpTool("community")).value(activity.tr("提反馈、提建议","Feedback and suggestions"));
        gap(body,12);LinearLayout about=group(body,activity.tr("关于","About"));
        DesktopSettingsRow aboutRow=setting(about,activity.tr("关于 Quiet TV","About Quiet TV"),"info","help-about",()->activity.helpTool("about"));
        aboutRow.value(activity.tr("设备与开源信息","Device and open-source information"));aboutRow.brandIcon(R.drawable.launcher_icon);
        wireList(state);
        refreshUpdate();
    }
    void toolReturned(String kind){String tag=kind.equals("logs")?"help-diagnostics":"help-"+kind;View row=pageRoot.findViewWithTag(tag);if(row!=null){focusTag=tag;row.requestFocusFromTouch();}}
    @Override void resetTabEntry(){focusTag=null;scroll.scrollTo(0,0);}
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
        home.quiet.components.MediaPacks.get(activity).observe(mediaChanged);
        UpdateRepository repository=UpdateRepository.get(activity);
        repository.readback();
        repository.add(updatesChanged);
        PhoneSettingsSession.get(activity).observeConfiguration(cacheChanged);
        refreshCache();
    }
    @Override protected void onPause(){
        openingUpdateAfterCheck=false;
        home.quiet.components.MediaPacks.get(activity).remove(mediaChanged);
        UpdateRepository.get(activity).remove(updatesChanged);
        PhoneSettingsSession.get(activity).forgetConfiguration(cacheChanged);
        rememberFocus();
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
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state){rememberFocus();state.putString("focus",focusTag);}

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
