package home.quiet.tv;

import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

/** Inline tool rows share the General panel's scroll position and D-pad focus chain. */
final class ToolsSettingsPanel {
    private final SettingsListPanel owner;
    private final AppManagementActivity activity;
    private final DesktopSettingsRow filesRow,foldersRow,backupRow,timer;
    private PowerTimerSheet timerSheet;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener timerChanged=(p,key)->{
        if("armed".equals(key)||"revision".equals(key)||"result".equals(key))refreshTimer();
    };
    private final Runnable backupChanged=this::refreshBackup;
    private boolean destroyed;
    private final ExecutorService toolsWorker=home.quiet.tv.core.QuietExecutors.serial("quiet-tools-settings-panel",30);
    ToolsSettingsPanel(SettingsListPanel owner,LinearLayout tools){
        this.owner=owner;
        activity=owner.activity;
        filesRow=owner.setting(tools,activity.tr("文件传输","File transfer"),"logs","general-tool-transfer",
                ()->activity.selectManagementPage(SettingsPages.FILES));
        filesRow.value(activity.tr("读取中","Loading"));
        foldersRow=owner.setting(tools,activity.tr("应用文件夹","App folders"),"folder","general-tool-folders",
                ()->new AppFolderSheets(activity,this::foldersToolReturned).manage());
        refreshFolders();
        backupRow=owner.setting(tools,activity.tr("桌面备份与恢复","Desktop backup and restore"),"","desktop-backups",activity::backupTool);
        timer=owner.setting(tools,activity.tr("定时开关机","Power timer"),"","power-timer",this::openTimer);
        refreshTimer();
    }
    void resume(){
        PhonePowerReceiver.prefs(activity).registerOnSharedPreferenceChangeListener(timerChanged);
        DesktopBackups.get(activity).listen(backupChanged);
        refreshTimer();refreshBackup();configurationChanged();
    }
    void pause(){
        PhonePowerReceiver.prefs(activity).unregisterOnSharedPreferenceChangeListener(timerChanged);
        DesktopBackups.get(activity).unlisten(backupChanged);
    }
    void stop(){if(timerSheet!=null)timerSheet.dismiss();}
    void destroy(){destroyed=true;toolsWorker.shutdown();}
    void configurationChanged(){refreshFiles();refreshFolders();}
    private void openTimer(){
        if(timerSheet==null)timerSheet=new PowerTimerSheet(activity,timer,()->timerSheet=null);
    }
    private void refreshTimer(){
        timer.value(PhonePowerReceiver.read(activity).summary(activity.chinese()));
        refreshTimerSheet();
    }
    void refreshTimerSheet(){if(timerSheet!=null)timerSheet.refresh();}
    private void refreshBackup(){
        DesktopBackups backups=DesktopBackups.get(activity);
        backups.read(store->store.entries(),(entries,failure)->{
            if(destroyed)return;
            int count=entries==null?-1:entries.size();
            String problem=failure==null?"无法读取电视上的备份。":failure.isEmpty()?backups.error():failure;
            DesktopRestoreState.BackupStatus status=backups.restoreState().backupStatus(problem,count);
            if(status==DesktopRestoreState.BackupStatus.AVAILABLE)ManagementPanel.settingsStatus(backupRow,activity.tr(status.text,"Backed up"),status.tone,"");
            else if(status==DesktopRestoreState.BackupStatus.EMPTY)ManagementPanel.settingsStatus(backupRow,activity.tr(status.text,"Not backed up"),status.tone,"");
            else ManagementPanel.settingsStatus(backupRow,"","neutral","");
        });
    }
    void backupToolReturned(){refreshBackup();toolReturned(backupRow);}
    private void refreshFiles(){toolsWorker.execute(()->{int count=0;File directory=new File(activity.getFilesDir(),"received-files");if(directory.exists())try{count=new FileTransferStore(directory).list().size();}catch(IOException failure){count=-1;}final int result=count;activity.runOnUiThread(()->{if(!destroyed)filesRow.value(result<0?activity.tr("读取失败","Unavailable"):result+activity.tr(" 个文件"," files"));});});}
    private void refreshFolders(){
        AppFolderStore.State state=new AppFolderStore(activity).read();
        foldersRow.value(state.enabled?state.folders.size()+activity.tr(" 个文件夹"," folders"):activity.tr("已关闭","Off"));
    }
    private void toolReturned(DesktopSettingsRow row){
        if(destroyed)return;
        owner.focusTag=(String)row.getTag();
        if(owner.showing)row.requestFocusFromTouch();
    }
    private void foldersToolReturned(){refreshFolders();toolReturned(foldersRow);}
    void filesToolReturned(){refreshFiles();toolReturned(filesRow);}
}
