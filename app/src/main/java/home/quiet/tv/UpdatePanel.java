package home.quiet.tv;

import android.app.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Native TV dialogs; no updater controls or content are rendered in a WebView. */
final class UpdatePanel {
    private final ManagementUi activity;private final UpdateRepository updates;private final float unit;
    private Dialog dialog;private LinearLayout box,actions;private TextView heading,progressText,status,transferState;private ProgressBar progress;
    private OperationFeedback.Icon transferSpinner;
    private String mode="",guideOrigin="",guideReason="",autoInstallHash="";
    private boolean closed,permissionReturning,stopPrompt,inlineResults;
    private boolean transferErrored,returnedFromInstaller;
    private UpdateManifest.Artifact target;
    private UpdateInstaller.LaunchResult permissionFailure=UpdateInstaller.LaunchResult.MISSING;
    private ManagementUi.Sheet sheet;
    private Runnable returned;
    private View origin;
    private boolean borrowed,active=true,reminder;
    private Runnable reminderDrawn;
    private final VersionUpdatePanel version;
    UpdatePanel(ManagementUi activity){this.activity=activity;updates=UpdateRepository.get(activity);unit=activity.getResources().getDisplayMetrics().widthPixels/1920f;version=new VersionUpdatePanel(activity,unit);}
    private int px(float value){return Math.round(value*unit);}
    private int p(float value){return Math.round(value*1.5f*unit);}
    private TextView text(String value,int size,int color){boolean muted=size<=23;TextView view=activity.label(value,12);QuickControlPreviewView.type(view,muted?14.464f:17.28f,muted?23.8656f:29.376f,activity.unit,UiPalette.SECONDARY);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=p(muted?10.24f:17.28f);lp.bottomMargin=p(muted?19.2f:17.28f);view.setLayoutParams(lp);return view;}
    private void begin(String state,String title){
        version.clear(sheet);
        closed=false;mode=state;
        if(sheet==null){origin=activity.getCurrentFocus();sheet=activity.new Sheet("软件更新");sheet.settingsLayout("关闭",this::handleBack);dialog=sheet.dialog;BackNavigation.install(dialog,this::handleBack);dialog.setOnDismissListener(d->{version.clear(sheet);sheet=null;dialog=null;mode="";if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();});}
        Button navigation=(Button)sheet.box.findViewWithTag("sheet-close");
        navigation.setVisibility(state.equals("file_retry")?View.GONE:View.VISIBLE);
        navigation.setText(borrowed?"返回":"关闭");
        navigation.setContentDescription(null);
        navigation.setOnClickListener(v->handleBack());
        sheet.heading.setText("软件更新");sheet.contentWidth(450,450);sheet.settingsActions(false);sheet.actions.removeAllViews();sheet.scroll.setFocusable(!state.equals("details"));box=sheet.body;box.removeAllViews();
        if(!state.equals("details")&&!state.equals("transfer")){
            heading=activity.label(title,12);
            QuickControlPreviewView.type(heading,17.28f,25.92f,activity.unit,UiPalette.TEXT);
            QuickControlPreviewView.weight(heading,500);
            LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);
            hp.bottomMargin=p(10.24f);
            if(state.equals("checking")){
                LinearLayout progressHeading=activity.row();
                LinearLayout.LayoutParams iconBounds=new LinearLayout.LayoutParams(px(32),px(32));
                iconBounds.rightMargin=px(16);
                progressHeading.addView(OperationFeedback.progressIcon(activity),iconBounds);
                progressHeading.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
                box.addView(progressHeading,hp);
            }else{
                box.addView(heading,hp);
                if(state.equals("error"))OperationFeedback.status(heading,OperationFeedback.Kind.ERROR);
                else if(state.equals("installed"))OperationFeedback.status(heading,OperationFeedback.Kind.SUCCESS);
            }
        }
        actions=activity.row();actions.setGravity(Gravity.END);actions.setClipChildren(false);actions.setClipToPadding(false);
        dialog.setOnKeyListener((d,key,event)->{if((key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE)&&event.getAction()==KeyEvent.ACTION_UP){if(!event.isCanceled()){handleBack();KeyFeedback.back(activity);}return true;}return key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE;});
    }
    private Button button(String title,Runnable run){
        Button view=activity.button(title,run);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.712f*activity.unit);view.setPadding(p(17.28f),p(9.6f),p(17.28f),p(9.6f));view.setTag("update-"+mode+"-"+actions.getChildCount());view.setId(androidx.core.view.ViewCompat.generateViewId());style(view,false);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,p(46.88f));if(actions.getChildCount()>0)params.leftMargin=p(8);actions.addView(view,params);return view;
    }
    private void style(Button view,boolean primary){view.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));view.setBackgroundDrawable(new SettingsFocusDrawable(activity.unit,21.12f,primary?UiPalette.SELECTED:UiPalette.CONTROL,false,primary?0x4dffffff:UiPalette.EDGE).outlineOnFocus());}
    private void show(Button focus){
        boolean direct=mode.equals("checking");actions.setGravity(Gravity.END);
        if(focus!=null&&!mode.equals("checking")&&!mode.equals("transfer")&&!mode.equals("installed"))style(focus,true);
        if(actions.getChildCount()>0){
            if(mode.equals("details")){sheet.settingsActions(true);sheet.actions.addView(actions,new LinearLayout.LayoutParams(-1,-1));}
            else{LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,p(46.88f));lp.topMargin=p(direct?0:24);box.addView(actions,lp);}
        }
        int previous=0;for(int i=0;i<box.getChildCount();i++){View view=box.getChildAt(i);LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)view.getLayoutParams();int bottom=lp.bottomMargin;lp.topMargin=Math.max(0,lp.topMargin-previous);previous=bottom;}
        if(!dialog.isShowing())sheet.show(null);if(focus!=null)focus.requestFocusFromTouch();
    }
    void openIn(ManagementUi.Sheet value,Runnable back,Bundle state,boolean inline){
        sheet=value;dialog=value.dialog;returned=back;borrowed=true;active=true;closed=false;inlineResults=inline;
        permissionReturning=state!=null&&state.getBoolean("permissionReturning");
        stopPrompt=state!=null&&state.getBoolean("stopPrompt");
        autoInstallHash=state==null?"":state.getString("autoInstallHash","");
        String previous=state==null?"":state.getString("mode","");
        target=updates.available;
        String previousHash=state==null?"":state.getString("targetHash","");
        if((permissionReturning||previous.startsWith("permission"))&&!updates.isReady(previousHash)){
            permissionReturning=false;details();return;
        }
        UpdateState snapshot=updates.snapshot();
        if(previous.equals("guide")){restricted(state.getString("guideReason",""));guideOrigin=state.getString("guideOrigin","");}
        else if(permissionReturning||previous.equals("permission"))permission(false);
        else if(previous.equals("permissionMissing"))permissionUnavailable(UpdateInstaller.LaunchResult.valueOf(state.getString("permissionFailure","MISSING")));
        else if(snapshot.canRetryFile)retryFileInstall();
        else if(updates.installBusy||snapshot.canDispatch||snapshot.canConfirm||snapshot.awaitingSystemPrompt()||previous.equals("install"))installationChanged();
        else if(updates.downloading||updates.verifying||!updates.downloadError.isEmpty()||!autoInstallHash.isEmpty())resumeDownload();
        else if(updates.checking){begin("checking","正在检查更新");show(button("取消",()->{updates.cancelCheck();dismiss();}));}
        else if(target!=null)details();
        else if(!updates.unavailableReason.isEmpty())restricted(updates.unavailableReason);
        else if(inlineResults)dismiss();else current();
    }
    private void current(){
        if(inlineResults){dismiss();return;}
        begin("current",updates.checked?"已是最新可用版本":"尚未检查更新");
        box.addView(version.versionLine("Quiet TV "+BuildConfig.VERSION_NAME,BuildConfig.UPDATE_CHANNEL,18,9));
        show(button("重新检查",this::check));
    }
    void check(){closed=false;begin("checking","正在检查更新");Button cancel=button("取消",()->{updates.cancelCheck();current();});show(cancel);updates.check(true);changed();}
    private void checkFailed(){begin("error","检查更新失败");box.addView(text(updates.checkError,25,0));show(button("重试",this::check));}
    void changed(){
        if(closed||!active||activity.isFinishing())return;
        if(dialog==null)return;
        if(mode.equals("install")){installationChanged();return;}
        if(mode.equals("checking")&&!updates.checking){
            if(!updates.checkError.isEmpty()){if(inlineResults)dismiss();else checkFailed();}
            else if(updates.available!=null)details();
            else if(!updates.unavailableReason.isEmpty()&&!inlineResults)restricted(updates.unavailableReason);
            else current();
        }else if(mode.equals("transfer")){
            boolean approved=!autoInstallHash.isEmpty()&&updates.isReady(autoInstallHash);
            switch(updates.snapshot().transfer(stopPrompt,approved)){
                case SHOW_PROGRESS: renderTransfer();break;
                case SHOW_ERROR: changedDownloadResult();break;
                case SHOW_DETAILS: autoInstallHash="";details();break;
                case START_INSTALL: autoInstallHash="";install();break;
                case CLOSE: dismiss();break;
            }
        }
    }
    void openReminder(ManagementUi.Sheet value,Runnable back,Runnable shown){
        reminder=true;reminderDrawn=shown;
        openIn(value,back,null,false);
    }
    private void details(){
        target=updates.available;
        if(target==null){current();return;}
        begin("details","");
        boolean hasNotes=!target.release.features.isEmpty()||!target.release.fixes.isEmpty();
        version.prepare(sheet,target,hasNotes,size(target.bytes));

        Button later=button("稍后",this::dismiss);
        Button next=button(updates.ready?"安装更新":"下载并安装",updates.ready?this::install:this::downloadAndInstall);
        later.setMinWidth(px(145));
        next.setMinWidth(px(180));
        ((LinearLayout.LayoutParams)next.getLayoutParams()).leftMargin=px(20);
        Button initial=reminder?later:next;
        Button close=(Button)sheet.box.findViewWithTag("sheet-close");
        close.setNextFocusDownId(initial.getId());
        later.setNextFocusUpId(close.getId());
        next.setNextFocusUpId(close.getId());
        if(hasNotes){
            version.notes(box,actions,target,close,later,next,initial);
        }
        show(initial);
        if(reminder)style(next,true);
        if(reminderDrawn!=null){
            View anchor=sheet.box;android.view.ViewTreeObserver observer=anchor.getViewTreeObserver();
            observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                public boolean onPreDraw(){
                    if(!anchor.hasWindowFocus()||!anchor.isShown()||anchor.getAlpha()==0)return true;
                    android.view.ViewTreeObserver current=anchor.getViewTreeObserver();
                    if(current.isAlive())current.removeOnPreDrawListener(this);
                    Runnable shown=reminderDrawn;reminderDrawn=null;
                    if(shown!=null)shown.run();return true;
                }
            });
        }
    }
    private void downloadAndInstall(){
        if(updates.checking||target==null||updates.available==null||!target.sha256.equals(updates.available.sha256)){check();return;}
        if(updates.isReady(target.sha256)){install();return;}
        autoInstallHash=target.sha256;stopPrompt=false;
        if(!mode.equals("transfer"))transferBody();
        else if(transferErrored){setTransferError(false);rebuildTransferActions().requestFocusFromTouch();}
        if(!updates.downloading&&!updates.verifying)updates.download();
        changed();
    }
    private void transferBody(){
        begin("transfer","");transferErrored=false;
        if(target!=null)box.addView(version.versionLine("Quiet TV "+target.version(),target.release.channel,15.5f,9.5f));
        LinearLayout card=activity.column();card.setPadding(px(23),px(18),px(23),px(14));
        card.setBackgroundDrawable(activity.surface(UiPalette.CONTROL,UiPalette.CONTROL,UiPalette.EDGE,13));
        LinearLayout.LayoutParams frame=new LinearLayout.LayoutParams(-1,-2);frame.topMargin=px(16);box.addView(card,frame);
        LinearLayout values=activity.row();values.setGravity(Gravity.CENTER_VERTICAL);card.addView(values);
        transferSpinner=OperationFeedback.progressIcon(activity);
        LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(px(32),px(32));iconSize.rightMargin=px(16);
        values.addView(transferSpinner,iconSize);
        transferState=version.detailsText("正在下载更新",14,22,UiPalette.TEXT);
        QuickControlPreviewView.weight(transferState,500);
        values.addView(transferState,new LinearLayout.LayoutParams(0,-2,1));
        progressText=version.detailsText("",12,20,UiPalette.SECONDARY);values.addView(progressText);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setPadding(0,0,0,0);progress.setContentDescription("更新下载进度");
        GradientDrawable track=new GradientDrawable();track.setColor(UiPalette.SELECTED);track.setCornerRadius(p(4.48f));
        GradientDrawable fill=new GradientDrawable();fill.setColor(UiPalette.TEXT);fill.setCornerRadius(p(4.48f));
        LayerDrawable layers=new LayerDrawable(new Drawable[]{track,new ClipDrawable(fill,Gravity.LEFT,ClipDrawable.HORIZONTAL)});
        layers.setId(0,android.R.id.background);layers.setId(1,android.R.id.progress);progress.setProgressDrawable(layers);
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(-1,p(6));bar.topMargin=px(14);card.addView(progress,bar);
        status=version.detailsText("",11,20,UiPalette.SECONDARY);
        LinearLayout.LayoutParams note=new LinearLayout.LayoutParams(-1,px(28));note.topMargin=px(10);card.addView(status,note);
        show(rebuildTransferActions());
    }
    private Button rebuildTransferActions(){
        actions.removeAllViews();actions.setVisibility(View.VISIBLE);
        Button focus;
        if(transferErrored){
            button("关闭",this::dismiss);focus=button("重新下载",this::downloadAndInstall);
        }else if(stopPrompt){
            button("停止下载",()->{autoInstallHash="";dismiss();updates.cancelDownload();});
            focus=button("继续下载",this::continueDownload);
        }else focus=button("取消下载",this::askCancelDownload);
        if(transferErrored||stopPrompt)style(focus,true);
        return focus;
    }
    private void renderTransfer(){
        if(transferErrored){setTransferError(false);rebuildTransferActions().requestFocusFromTouch();}
        boolean complete=updates.verifying||updates.ready;
        long total=updates.total>0?updates.total:target==null?0:target.bytes;
        int percent=complete?100:total<=0?0:(int)Math.min(100,updates.received*100/total);
        transferSpinner.setVisibility(updates.downloading||updates.verifying?View.VISIBLE:View.INVISIBLE);
        transferState.setText(updates.verifying?"正在校验安装包":updates.ready?"安装包已校验":"正在下载更新");
        progress.setProgress(percent);
        progressText.setText((complete?size(total):size(updates.received)+" / "+size(total))+"  "+percent+"%");
        status.setText(stopPrompt?"停止本次下载？":updates.switching?"正在切换下载线路":"");
        actions.setVisibility(updates.verifying&&!stopPrompt?View.INVISIBLE:View.VISIBLE);
    }
    private void askCancelDownload(){
        if(!updates.downloading||updates.verifying)return;
        stopPrompt=true;rebuildTransferActions().requestFocusFromTouch();renderTransfer();
    }
    private void continueDownload(){
        stopPrompt=false;rebuildTransferActions().requestFocusFromTouch();changed();
    }
    private void resumeDownload(){transferBody();changed();}
    private void setTransferError(boolean failed){
        transferErrored=failed;
        transferSpinner.setVisibility(failed?View.GONE:View.VISIBLE);
        if(failed)OperationFeedback.status(transferState,OperationFeedback.Kind.ERROR);
        else transferState.setCompoundDrawables(null,null,null,null);
    }
    private void changedDownloadResult(){
        autoInstallHash="";stopPrompt=false;
        if(transferErrored)return;
        setTransferError(true);
        transferState.setText(updates.downloadError);
        progress.setProgress(updates.total<=0?0:(int)Math.min(100,updates.received*100/updates.total));
        status.setText("请重新下载安装包。");
        rebuildTransferActions().requestFocusFromTouch();
    }
    void installFromPhone(String hash){
        if(updates.isReady(hash)){target=updates.available;install();}
        else if(updates.checking){check();}
        else if(updates.downloading||updates.verifying){resumeDownload();}
        else{begin("error","更新目标已变化");show(button("检查更新",this::check));}
    }
    private void install(){
        if(updates.installBusy)return;
        if(updates.checking||target==null||!updates.isReady(target.sha256)){check();return;}
        UpdateState state=updates.snapshot();
        if(state.canRetryFile){retryFileInstall();return;}
        if(state.install.waiting()){updates.readback();dismiss();return;}
        if(UpdateInstaller.permission(activity)!=UpdateInstaller.Permission.ALLOWED){
            permission(false);return;
        }
        dispatchInstall();
    }
    private void permission(boolean returning){
        boolean unknown=UpdateInstaller.permission(activity)==UpdateInstaller.Permission.UNKNOWN;
        begin("permission",unknown?"无法读取安装授权状态":returning?"尚未允许安装更新":"允许 Quiet TV 安装更新");
        box.addView(text("请在电视系统设置中允许 Quiet TV 安装应用。",25,UiPalette.SECONDARY));
        button("稍后",this::dismiss);button("使用系统安装器",this::dispatchInstall);
        show(button("去系统设置",()->{
            permissionReturning=true;
            DiagnosticLog.info("update.permission","phase=request api="+Build.VERSION.SDK_INT);
            UpdateInstaller.LaunchResult result=UpdateInstaller.openPermission(activity);
            if(result!=UpdateInstaller.LaunchResult.DISPATCHED){permissionReturning=false;permissionUnavailable(result);}
        }));
    }
    private void permissionUnavailable(UpdateInstaller.LaunchResult result){
        permissionFailure=result;
        String title=result==UpdateInstaller.LaunchResult.MISSING?"系统未提供安装来源授权入口":result==UpdateInstaller.LaunchResult.BLOCKED?"系统限制了授权页访问":"安装授权页打开失败";
        begin("permissionMissing",title);box.addView(text("可尝试系统安装器，或通过电脑更新。",25,0));
        button("通过电脑更新",this::restricted);show(button("使用系统安装器",this::dispatchInstall));
    }
    private void dispatchInstall(){
        permissionReturning=false;
        if(updates.installBusy)return;
        if(updates.checking||target==null||!updates.isReady(target.sha256)){check();return;}
        if(updates.snapshot().canRetryFile){retryFileInstall();return;}
        if(updates.snapshot().install.waiting()){updates.readback();dismiss();return;}
        returnedFromInstaller=false;showInstallProgress();updates.install();
    }
    private void showInstallProgress(){
        if(!mode.equals("transfer")&&!mode.equals("install"))transferBody();
        if(transferErrored)setTransferError(false);
        transferSpinner.setVisibility(View.VISIBLE);
        mode="install";actions.setVisibility(View.INVISIBLE);progress.setProgress(100);
        transferState.setText("正在打开系统安装器");
        progressText.setText(target==null?"100%":size(target.bytes)+"  100%");status.setText("");
    }
    private void installationChanged(){
        UpdateState snapshot=updates.snapshot();
        UpdateState.Install state=snapshot.install;
        if(snapshot.canDispatch){showInstallProgress();updates.dispatchInstall(activity);return;}
        if(snapshot.canConfirm){showInstallProgress();updates.confirmInstall(activity);return;}
        // A submitted session can still ask this foreground activity to launch system confirmation.
        if(snapshot.awaitingSystemPrompt()){showInstallProgress();return;}
        // The reminder activity owns the legacy activity result until the system returns.
        if(state==UpdateState.Install.FILE_DISPATCHED&&reminder&&!returnedFromInstaller)return;
        if(state.waiting()){updates.installNotice=false;dismiss();return;}
        if(updates.installBusy||state==UpdateState.Install.PREPARING||state==UpdateState.Install.COMMITTING){showInstallProgress();return;}
        updates.installNotice=false;
        if(inlineResults||state==UpdateState.Install.SUCCESS&&reminder){dismiss();return;}
        if(state==UpdateState.Install.SUCCESS){
            begin("installed","更新已安装");box.addView(version.versionLine("Quiet TV "+BuildConfig.VERSION_NAME,BuildConfig.UPDATE_CHANNEL,18,9));
            show(button("完成",this::dismiss));return;
        }
        begin("error",updates.installError.isEmpty()?"安装未完成":updates.installError);
        Button focus=button("关闭",this::dismiss);
        if(state==UpdateState.Install.FAILED||state==UpdateState.Install.INTERRUPTED)button("通过电脑更新",()->restricted(updates.installError));
        if(updates.ready)focus=button("重试安装",this::install);
        show(focus);
    }
    private void retryFileInstall(){
        begin("file_retry","重新打开安装器？");
        box.addView(text("请先确认上次安装器已关闭，避免重复安装。",25,UiPalette.SECONDARY));
        button("取消",this::dismiss);show(button("已关闭，重新安装",()->{if(updates.retryFileInstall()){target=updates.available;install();}else dismiss();}));
    }
    private void restricted(){restricted("");}
    private void restricted(String reason){
        guideOrigin=mode;guideReason=reason;begin("guide","通过电脑更新");heading.setVisibility(View.GONE);LinearLayout guide=activity.row();guide.setGravity(Gravity.CENTER_VERTICAL);guide.setPadding(p(17.92f),p(17.92f),p(17.92f),p(17.92f));guide.setBackgroundDrawable(activity.surface(0x06ffffff,0x06ffffff,0x20ffffff,12.8f));LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);gp.topMargin=p(14.08f);gp.bottomMargin=p(19.2f);box.addView(guide,gp);
        try{
            int size=Math.max(384,px(480));
            android.graphics.Bitmap image=QrCodeView.encode("https://beatsad.github.io/quiet-tv/",size,2);
            ImageView qr=new QrCodeView(activity,activity.unit);qr.setImageBitmap(image);qr.setContentDescription("更新安装指引二维码");qr.setScaleType(ImageView.ScaleType.FIT_CENTER);guide.addView(qr,new LinearLayout.LayoutParams(px(164),px(164)));
        }catch(com.google.zxing.WriterException ignored){}
        LinearLayout info=activity.column();LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=p(24);guide.addView(info,ip);
        info.addView(text("通过电脑更新",25,0));info.addView(text("扫码查看与这台电视匹配的更新方法。",21,0));info.addView(text("beatsad.github.io/quiet-tv/",21,0));
        if(!reason.isEmpty())box.addView(text(reason,21,0));
        if(guideOrigin.equals("permissionMissing"))show(button("返回",()->permissionUnavailable(permissionFailure)));
        else{button("返回",this::dismiss);show(button("重新检查",this::check));}
    }
    void resumed(){
        if(!active&&mode.equals("install"))returnedFromInstaller=true;
        active=true;
        if(dialog==null)return;
        if(!inlineResults)updates.readback();
        changed();
        if(permissionReturning&&dialog!=null){
            permissionReturning=false;
            UpdateInstaller.Permission permission=UpdateInstaller.permission(activity);
            DiagnosticLog.info("update.permission","phase=return state="+permission);
            if(target!=null&&updates.isReady(target.sha256)&&permission==UpdateInstaller.Permission.ALLOWED)install();
            else if(permission!=UpdateInstaller.Permission.ALLOWED)permission(true);
            else details();
        }
    }
    void installerReturned(){returnedFromInstaller=true;}
    void pause(){active=false;}
    void save(Bundle state){state.putString("mode",mode);state.putString("guideOrigin",guideOrigin);state.putString("guideReason",guideReason);state.putString("permissionFailure",permissionFailure.name());state.putBoolean("permissionReturning",permissionReturning);state.putBoolean("stopPrompt",stopPrompt);state.putString("autoInstallHash",autoInstallHash);state.putString("targetHash",target==null?"":target.sha256);}
    void handleBack(){
        if(stopPrompt)continueDownload();
        else if(mode.equals("transfer")&&updates.downloading&&!updates.verifying)askCancelDownload();
        else close();
    }
    void close(){dismiss();}
    void detach(){closed=true;version.clear(sheet);if(!borrowed&&dialog!=null)dialog.dismiss();sheet=null;dialog=null;mode="";borrowed=false;returned=null;reminder=false;reminderDrawn=null;permissionReturning=false;autoInstallHash="";stopPrompt=false;inlineResults=false;}
    private void dismiss(){Runnable back=returned;boolean shared=borrowed;detach();if(shared&&back!=null)back.run();}
    static String channel(String value){return "independent".equals(value)?"测试版":"stable".equals(value)?"正式版":"experimental".equals(value)?"实验版":"测试版";}
    private String size(long value){return String.format(Locale.CHINA,"%.1f MB",value/1048576d);}
}
