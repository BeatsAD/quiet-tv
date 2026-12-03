package home.quiet.tv;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** One backup panel. Received archives stay drafts until the television explicitly saves them. */
final class DesktopBackupSheet {
    private interface Success<T> {void accept(T value);}
    static final int PICK=7451,TREE=7452,SAVE=7453,PERMISSION=7454;
    private static final class Model {
        final List<DesktopBackupStore.Entry> entries;final boolean automatic;
        Model(DesktopBackupStore store)throws IOException{
            entries=store.entries();
            Collections.sort(entries,(left,right)->Long.valueOf(right.record.created).compareTo(left.record.created));
            automatic=store.automatic();
        }
    }
    private final AppManagementActivity ui;
    private final Runnable closed;
    private final DesktopBackups manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ManagementUi.Sheet sheet;
    private View origin;
    private Button close;
    private volatile DesktopBackupServer server;
    private volatile int generation,sessionVersion;
    private boolean active,destroyed,busy,starting,external,media,importSession;
    private String phase="list",focus="backup-save",error="",message="",recordId="",draftId="",heldId="",host="",transferName="";
    private File exported,folder,boundary;
    private Uri tree,current;
    private final ArrayDeque<Uri> parents=new ArrayDeque<>();
    private int source,listVersion;
    private List<FileTransferSource.Item> files=Collections.emptyList();
    private Model model;
    private DesktopBackups.CaptureStatus observedCapture;
    private String listProblem="";
    private DesktopBackupStore.Entry chosen;
    private Bitmap qr;
    private TextView progress;
    private long received,total,lastProgress;
    private final Runnable changed=this::managerChanged;
    private final Runnable check=new Runnable(){public void run(){DesktopBackupServer value=server;if(value==null||!open())return;if(value.expired()||!host.equals(WallpaperUploadPanel.lanAddress(ui)))expire();else main.postDelayed(this,2000);}};
    private final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context context,Intent intent){if(server!=null)expire();}};

    DesktopBackupSheet(AppManagementActivity ui,Runnable closed){this.ui=ui;this.closed=closed;manager=DesktopBackups.get(ui);manager.listen(changed);androidx.core.content.ContextCompat.registerReceiver(ui,screen,new IntentFilter(Intent.ACTION_SCREEN_OFF),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);}
    private boolean open(){return !destroyed&&sheet!=null&&!ui.isFinishing()&&!UiCompat.destroyed(ui);}
    private void managerChanged(){
        if(!open()||busy||!showsEntries())return;
        DesktopBackups.CaptureStatus capture=manager.captureStatus();
        if(capture.saving())render();else read();
        if(capture==observedCapture)return;
        observedCapture=capture;
        if(!active||external)return;
        if(capture.saving())ui.progress(capture.message);
        else if(capture.phase.equals("saved"))ui.success(capture.message);
        else if(capture.phase.equals("failed"))ui.error("这次备份没保存。"+capture.message);
    }
    private int p(float size){return ui.px(size*.75f);}
    private void identify(View view,String tag){view.setTag(tag);view.setId(androidx.core.view.ViewCompat.generateViewId());view.setFocusableInTouchMode(true);view.setOnFocusChangeListener((v,on)->{if(on)focus=tag;});}
    private TextView text(String value,float size,float line,int color){TextView view=ui.label(value,12);QuickControlPreviewView.type(view,size,line,ui.unit,color);return view;}
    private void copy(String value,float size,float line,float top,float bottom,int color){TextView view=text(value,size,line,color);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=p(top);lp.bottomMargin=p(bottom);sheet.body.addView(view,lp);}
    private void note(String value){copy(value,16,25.6f,0,16,UiPalette.SECONDARY);}
    private void heading(String value){TextView title=text(value,24,36,UiPalette.TEXT);QuickControlPreviewView.weight(title,500);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=p(12);sheet.body.addView(title,lp);}
    private void caption(String title){copy(title,17.28f,25.92f,0,8,UiPalette.SECONDARY);QuickControlPreviewView.weight((TextView)sheet.body.getChildAt(sheet.body.getChildCount()-1),500);}
    private LinearLayout group(String title){if(!title.isEmpty())caption(title);LinearLayout group=ui.listGroup();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=p(16);sheet.body.addView(group,lp);return group;}
    private DesktopSettingsRow row(LinearLayout parent,String title,String value,String tag,Runnable action){DesktopSettingsRow row=new DesktopSettingsRow(ui,title,"",false);row.hideIcon();row.textSizes(13.92f,11.52f);row.value(value);row.tail("arrow");identify(row,tag);row.available(!busy);row.setOnClickListener(v->{if(!busy)action.run();});parent.addView(row,new LinearLayout.LayoutParams(-1,p(59.629f)));return row;}
    private Button button(String title,String tag,Runnable action,boolean primary){Button view=ui.button(title,()->{if(!busy)action.run();});identify(view,tag);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.712f*ui.unit);view.setPadding(ui.px(13.71f),0,ui.px(13.71f),0);view.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,21.12f,primary?UiPalette.SELECTED:UiPalette.CONTROL,false,primary?0x4dffffff:UiPalette.EDGE).outlineOnFocus());view.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));view.setEnabled(!busy);return view;}
    private LinearLayout actions(){LinearLayout actions=ui.row();actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,p(46.08f));lp.topMargin=p(24);sheet.body.addView(actions,lp);return actions;}
    private void action(LinearLayout parent,String title,String tag,Runnable action,boolean primary){Button view=button(title,tag,action,primary);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-1);if(parent.getChildCount()>0)lp.leftMargin=p(8);parent.addView(view,lp);}
    private static String kind(String kind){return kind.equals("auto")?"自动备份":kind.equals("before")?"恢复前备份":kind.equals("upgrade")?"升级前备份":kind.equals("imported")?"导入备份":"手动备份";}
    private boolean showsEntries(){return phase.equals("list");}
    void show(){if(open())return;phase="list";focus="backup-save";error=message=listProblem="";recordId=draftId=heldId="";chosen=null;model=null;create();read();}
    private void create(){
        origin=ui.getCurrentFocus();sheet=ui.new Sheet("桌面备份与恢复");ManagementUi.Sheet own=sheet;close=sheet.settingsLayout("关闭",this::back);identify(close,"sheet-close");sheet.settingsActions(false);sheet.contentSize(489.6f,460);
        observedCapture=manager.captureStatus();
        sheet.dialog.setOnKeyListener((dialog,key,event)->KeyFeedback.backKey(ui,event,open()&&!busy,this::back));
        sheet.dialog.setOnCancelListener(dialog->{if(busy){own.dialog.show();return;}close();});sheet.dialog.setCancelable(false);
        sheet.dialog.setOnDismissListener(dialog->{if(sheet!=own)return;stopSession();sheet=null;++generation;if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();closed.run();});
        String target=focus;render();sheet.show(null);focus=target;restoreFocus();if(external)sheet.dialog.hide();
        if(active&&!external&&showsEntries()&&observedCapture.saving())ui.progress(observedCapture.message);
    }
    private void restoreFocus(){if(!open()||external)return;String target=focus;ManagementUi.Sheet own=sheet;sheet.body.post(()->{if(!open()||external||sheet!=own)return;View view=sheet.box.findViewWithTag(target);if(view==null||!view.isEnabled()||!view.isShown())view=sheet.box.findViewWithTag("sheet-close");if(view!=null&&view.isEnabled()){view.requestFocusFromTouch();Rect rect=new Rect();view.getDrawingRect(rect);view.requestRectangleOnScreen(rect,false);}});}
    private void go(String next,String target){OperationFeedback.get(ui).hide();phase=next;focus=target;error=message="";render();}
    private void render(){
        if(!open())return;String target=focus;sheet.body.removeAllViews();sheet.settingsActions(false);close.setText(phase.equals("list")?"关闭":"返回");close.setContentDescription(close.getText());sheet.actions.removeAllViews();close.setEnabled(!busy&&!(showsEntries()&&manager.captureStatus().saving()));sheet.box.setEnabled(!busy);
        switch(phase){
            case "delete":sheet.heading.setText("删除这份备份？");break;
            case "record":sheet.heading.setText("恢复这份备份？");break;
            case "review":sheet.heading.setText("导入备份文件？");break;
            case "formats":sheet.heading.setText("导出备份");break;
            case "import":sheet.heading.setText("导入备份文件");break;
            case "session":case "expired":case "receiving":sheet.heading.setText("备份传输");break;
            case "files":sheet.heading.setText("选择桌面备份");break;
            default:sheet.heading.setText("桌面备份与恢复");
        }
        if(phase.equals("list"))list();
        else if(phase.equals("delete"))deletion();
        else if(phase.equals("record")||phase.equals("review"))detail();
        else if(phase.equals("formats"))formats();else if(phase.equals("import"))imports();else if(phase.equals("files"))files();else if(phase.equals("file-options"))fileOptionsBody();else if(phase.equals("session"))connection();else if(phase.equals("expired")){note("连接已结束。已保存的备份和当前桌面保持不变。");LinearLayout actions=actions();action(actions,"重新开启连接","backup-restart",()->{if(importSession)startImport();else startServer();},true);action(actions,"返回","backup-return",this::back,false);}else if(phase.equals("receiving")){heading(transferName);progress=text(FileTransferSource.size(received)+" / "+FileTransferSource.size(total),16,25.6f,UiPalette.SECONDARY);sheet.body.addView(progress);note("正在接收并校验备份，当前桌面不会改变。");Button cancel=button("取消接收","backup-cancel-receive",()->{++generation;draftId="";stopSession();busy=false;go("import","backup-phone-import");},false);cancel.setEnabled(true);cancel.setOnClickListener(v->{++generation;draftId="";stopSession();busy=false;go("import","backup-phone-import");});sheet.body.addView(cancel,new LinearLayout.LayoutParams(-2,p(46.08f)));}
        if(busy&&!phase.equals("receiving"))copy("正在处理…",16,25.6f,16,0,UiPalette.SECONDARY);
        if(!error.isEmpty())copy(error,16,25.6f,12,0,UiPalette.TEXT);
        sheet.prompt(phase.equals("delete")||phase.equals("record")||phase.equals("review"));
        focus=target;restoreFocus();
    }
    private void list(){
        DesktopRestoreState restore=manager.restoreState();
        DesktopBackups.CaptureStatus capture=manager.captureStatus();
        boolean ready=model!=null&&listProblem.isEmpty();
        boolean available=ready&&!busy&&!capture.saving()&&restore.canChangeBackups();
        boolean failed=ready&&capture.phase.equals("failed");

        LinearLayout toolbar=ui.row();
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams toolbarSpace=new LinearLayout.LayoutParams(-1,ui.px(34));
        toolbarSpace.bottomMargin=ui.px(10);
        sheet.body.addView(toolbar,toolbarSpace);
        toolbarButton(toolbar,failed?"重试备份":"立即备份","backup-save",this::capture,true,available);
        toolbarButton(toolbar,"导入备份","backup-import",()->go("import","backup-phone-import"),false,
                !busy&&!capture.saving()&&restore.canChangeBackups());
        if(failed&&capture.wallpaper)toolbarButton(toolbar,"查看壁纸","backup-view-wallpaper",this::viewWallpaper,false,!busy);
        toolbar.addView(new View(ui),new LinearLayout.LayoutParams(0,1,1));
        DesktopSettingsRow automatic=row(toolbar,"自动备份","","backup-automatic",()->automatic(!model.automatic));
        automatic.checked(model!=null&&model.automatic);
        automatic.setLayoutParams(new LinearLayout.LayoutParams(ui.px(132),-1));
        automatic.available(available);

        if(!capture.saving()&&!listProblem.isEmpty())listReadError();
        if(restore.phase==DesktopRestoreState.Phase.COMPLETE||restore.phase==DesktopRestoreState.Phase.ROLLED_BACK)
            note("上次恢复  "+restore.message);
        else if(restore.phase==DesktopRestoreState.Phase.FAILED)note(restore.message);

        records(ready,available);
    }

    private void toolbarButton(LinearLayout toolbar,String label,String tag,Runnable onClick,boolean primary,boolean enabled){
        Button item=button(label,tag,onClick,primary);
        item.setEnabled(enabled);
        LinearLayout.LayoutParams insets=new LinearLayout.LayoutParams(-2,ui.px(31));
        if(toolbar.getChildCount()>0)insets.leftMargin=ui.px(8);
        toolbar.addView(item,insets);
    }

    private void listReadError(){
        LinearLayout panel=ui.listGroup();
        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);
        spacing.bottomMargin=ui.px(12);
        sheet.body.addView(panel,spacing);
        LinearLayout line=ui.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(ui.px(10),ui.px(5),ui.px(8),ui.px(5));
        panel.addView(line,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(ui.px(12),ui.px(12));
        iconSize.rightMargin=ui.px(6);
        ImageView icon=new ImageView(ui);
        icon.setImageDrawable(new QuickControlIcon("circle-exclamation-point"));
        icon.setColorFilter(UiPalette.STATUS_ERROR);
        line.addView(icon,iconSize);
        LinearLayout explanation=ui.column();
        line.addView(explanation,new LinearLayout.LayoutParams(0,-2,1));
        explanation.addView(text("无法读取备份记录",16,22,UiPalette.STATUS_ERROR));
        explanation.addView(text(listProblem,14,20,UiPalette.SECONDARY));
        Button next=button("重新读取","backup-status-action",this::retryList,false);
        LinearLayout.LayoutParams nextSize=new LinearLayout.LayoutParams(-2,ui.px(28));
        nextSize.leftMargin=ui.px(6);
        line.addView(next,nextSize);
    }

    private void viewWallpaper(){
        close();
        ui.openBackupWallpaperSettings();
    }

    private void retryList(){
        if(busy)return;
        busy=true;render();
        manager.retryRecovery(()->{
            if(!open())return;
            busy=false;
            if(!DesktopBackups.redirect(ui))read();
        });
    }

    private void records(boolean ready,boolean available){
        if(!ready){
            if(listProblem.isEmpty())sheet.emptyListMessage("正在读取备份记录…");
            return;
        }
        LinearLayout title=ui.row();
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(text("备份记录",17.28f,25.92f,UiPalette.SECONDARY),new LinearLayout.LayoutParams(0,-2,1));
        title.addView(text(model.entries.size()+" 份",15,22,UiPalette.SECONDARY));
        LinearLayout.LayoutParams titleSpace=new LinearLayout.LayoutParams(-1,-2);
        titleSpace.bottomMargin=ui.px(5);
        sheet.body.addView(title,titleSpace);
        if(model.entries.isEmpty()){sheet.emptyListMessage("尚未备份");return;}

        LinearLayout list=ui.listGroup();
        sheet.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
        Button[] previous=null;
        for(DesktopBackupStore.Entry entry:model.entries){
            if(previous!=null){
                View divider=new View(ui);
                androidx.core.view.ViewCompat.setImportantForAccessibility(divider,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
                divider.setBackgroundColor(UiPalette.EDGE);
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,ui.px(.5f));
                line.leftMargin=line.rightMargin=ui.px(11);
                list.addView(divider,line);
            }
            LinearLayout row=ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(ui.px(11),0,ui.px(14),0);
            list.addView(row,new LinearLayout.LayoutParams(-1,ui.px(57.6f)));
            LinearLayout description=ui.column();
            row.addView(description,new LinearLayout.LayoutParams(0,-2,1));
            String name=entry.record.displayName(),source=kind(entry.record.kind),id=entry.record.id;
            TextView filename=text(name,19,26,UiPalette.TEXT);
            filename.setSingleLine(true);filename.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            description.addView(filename);
            description.addView(text(source,15,22,UiPalette.SECONDARY));
            Button[] operations={
                recordButton(row,"恢复","backup-restore-"+id,name,()->recover(entry),available),
                recordButton(row,"导出","backup-export-"+id,name,()->{chosen=entry;recordId=id;export();},available),
                recordButton(row,"删除","backup-delete-"+id,name,()->{chosen=entry;recordId=id;go("delete","backup-delete-cancel");},available)
            };
            for(int i=0;i<operations.length;i++){
                if(i>0){
                    operations[i].setNextFocusLeftId(operations[i-1].getId());
                    operations[i-1].setNextFocusRightId(operations[i].getId());
                }
                if(previous!=null){
                    operations[i].setNextFocusUpId(previous[i].getId());
                    previous[i].setNextFocusDownId(operations[i].getId());
                }
            }
            previous=operations;
        }
    }

    private Button recordButton(LinearLayout row,String label,String tag,String name,Runnable onClick,boolean enabled){
        Button item=button(label,tag,onClick,false);
        item.setContentDescription(label+"  "+name);
        item.setEnabled(enabled);
        item.setFocusable(enabled);
        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(ui.px(60),ui.px(32));
        spacing.leftMargin=ui.px(8);
        item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13.5f*ui.unit);
        item.setPadding(ui.px(10),0,ui.px(10),0);
        row.addView(item,spacing);
        return item;
    }

    private String neighborAfterDelete(String id){
        if(model==null||model.entries.size()<2)return "backup-save";
        for(int i=0;i<model.entries.size();i++)if(model.entries.get(i).record.id.equals(id)){
            int neighbor=i+1<model.entries.size()?i+1:i-1;
            return "backup-restore-"+model.entries.get(neighbor).record.id;
        }
        return "backup-save";
    }

    private void returnToList(String target){chosen=null;recordId=heldId="";go("list",target);read();}
    private void read(){
        if(!open()||busy)return;
        ManagementUi.Sheet own=sheet;
        String requested=focus;
        manager.read(Model::new,(value,failure)->{
            if(!open()||sheet!=own||busy||!showsEntries())return;
            if(model==null&&value!=null&&requested.equals("backup-save")&&focus.equals("sheet-close"))focus=requested;
            model=value;
            listProblem=failure;
            render();
        });
    }
    private <T> void mutate(DesktopBackups.Job<T> job,Success<T> success){mutateWith(result->manager.run(job,result),success);}
    private <T> void mutateWith(DesktopBackups.Start<T> start,Success<T> success){
        if(busy||!manager.restoreState().canChangeBackups())return;
        busy=true;error=message="";render();
        start.run((value,failure)->{
            if(!open())return;
            busy=false;if(manager.restoreState().needsReview())return;
            if(!failure.isEmpty()){error=failure;render();ui.error("备份操作未完成");return;}
            success.accept(value);
            if(showsEntries()){
                // Wait for the new list before enabling actions against an earlier snapshot.
                model=null;read();
            }else render();
            if(!message.isEmpty())ui.success(message);
        });
    }
    private void capture(){
        if(busy||manager.captureStatus().saving())return;
        error=message="";focus="backup-save";
        manager.capture((saved,failure)->PhoneSettingsSession.get(ui).configurationChanged());
        render();
    }
    private void automatic(boolean enabled){
        mutate(store->{store.automatic(enabled);return enabled;},value->{message=value?"自动备份已开启":"自动备份已关闭";if(value)DesktopBackups.changed();focus="backup-automatic";});
    }
    private void recover(DesktopBackupStore.Entry entry){
        chosen=entry;recordId=entry.record.id;go("record","backup-cancel");
    }
    private void detail(){
        if(chosen==null){note("正在读取备份…");return;}
        boolean importing=phase.equals("review");
        DesktopBackupStore.Entry selected=chosen;
        note(selected.record.displayName()+"  "+kind(selected.record.kind));
        note(importing?"保存到备份记录，当前桌面不变。":"将替换当前桌面配置。恢复后，手机需重新扫码连接。");
        sheet.settingsActions(true);
        LinearLayout controls=sheet.actions;
        action(controls,"取消","backup-cancel",this::back,false);
        if(importing)action(controls,"保存备份","backup-confirm",()->mutate(store->store.add(selected),saved->{
            stopSession();chosen=null;draftId=recordId="";phase="list";focus="backup-import";message="备份已导入";
        }),true);
        else action(controls,"恢复","backup-confirm",()->{
            String id=selected.record.id;
            mutateWith((DesktopBackups.Result<String> result)->{
                if(!manager.beginRestore("")){result.complete(null,"还有恢复操作未完成，请稍后查看恢复结果");return;}
                PhoneSettingsSession.get(ui).end();
                manager.runRestore(id,result);
            },saved->{
                PhoneSettingsSession.get(ui).configurationChanged();
                chosen=null;phase="list";focus="backup-restore-"+saved;
                recordId="";message="桌面配置已恢复";
            });
        },true);
    }
    private void deletion(){
        if(chosen==null){note("正在读取备份…");return;}
        note(chosen.record.displayName()+"  "+kind(chosen.record.kind));
        note("删除后无法恢复这份备份。");
        sheet.settingsActions(true);LinearLayout controls=sheet.actions;action(controls,"取消","backup-delete-cancel",this::back,false);
        String id=recordId;
        action(controls,"删除","backup-delete-confirm",()->mutate(store->{store.remove(id);return id;},removed->{
            chosen=null;recordId="";phase="list";focus=neighborAfterDelete(id);message="备份已删除";
        }),true);
    }
    private void export(){
        DesktopBackupStore.Entry entry=chosen;
        if(busy||entry==null)return;
        media=false;busy=true;error=message="";render();
        manager.hold(entry,(id,failure)->{
            if(!open())return;
            busy=false;if(!failure.isEmpty()){error=failure;render();return;}
            heldId=id;go("formats","backup-format-config");
        });
    }
    private String estimate(boolean withMedia){
        try{return "约 "+FileTransferSource.size(chosen.estimate(withMedia));}
        catch(IOException unavailable){return "大小无法读取";}
    }
    private void formats(){
        if(chosen==null){note("正在读取备份…");return;}
        note(chosen.record.displayName()+"  "+kind(chosen.record.kind));
        LinearLayout types=group("导出内容");
        formatChoice(types,false,"仅配置","JSON","backup-format-config");
        formatChoice(types,true,"配置和素材","ZIP","backup-format-media");
        note(media?"包含壁纸、视频、头像和应用封面，可在其他设备恢复。":"用 JSON 恢复时，电视上需保留原来的壁纸等素材。");
        LinearLayout destinations=group("保存到");
        row(destinations,"手机或电脑下载","同一局域网","backup-export-phone",()->prepareExport(false));
        row(destinations,"本机或 U 盘","系统选择保存位置","backup-export-local",()->prepareExport(true));
    }
    private void formatChoice(LinearLayout group,boolean includesMedia,String label,String extension,String tag){
        DesktopSettingsRow option=row(group,label,extension+"  "+estimate(includesMedia),tag,()->{media=includesMedia;focus=tag;render();});
        boolean selected=media==includesMedia;
        option.tail(selected?"settings-check":"");
        if(selected)option.setContentDescription(option.getContentDescription()+"  已选择");
    }
    private void prepareExport(boolean local){
        if(busy||chosen==null)return;if(!local&&WallpaperUploadPanel.lanAddress(ui)==null){error="未连接局域网，请连接 Wi-Fi 或网线";render();return;}int version=++generation;busy=true;error=message="";exported=new File(new File(ui.getCacheDir(),"desktop-backup-export"),UUID.randomUUID()+(media?".zip":".json"));render();manager.export(chosen,media,exported,()->!destroyed&&version==generation,(file,failure)->{if(!open()||version!=generation)return;busy=false;if(!failure.isEmpty()){error=failure;render();return;}exported=file;importSession=false;if(local)saveFile();else startServer();});
    }
    private String exportName(){return chosen.record.exportName(media);}
    private void saveFile(){if(Build.VERSION.SDK_INT<19){error="此系统未提供文件保存器，可通过手机或电脑下载";render();return;}try{Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(media?"application/zip":"application/json").putExtra(Intent.EXTRA_TITLE,exportName()).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);external=true;sheet.dialog.hide();ui.startActivityForResult(intent,SAVE);}catch(ActivityNotFoundException|SecurityException failure){external=false;sheet.dialog.show();error="系统文件保存器不可用，可通过手机或电脑下载";render();}}
    private void imports(){LinearLayout sources=group("导入方式");row(sources,"手机或电脑传入","同一局域网","backup-phone-import",this::startImport);row(sources,"系统选择文件","JSON 或 ZIP","backup-system-import",this::pick);row(sources,"本机文件","浏览存储","backup-local-import",()->source(0));row(sources,"U 盘文件","浏览 U 盘","backup-usb-import",()->source(1));row(sources,"已接收文件","文件传输记录","backup-received-import",()->source(2));note("接收后可在电视上查看并保存备份。导入不会立即恢复桌面。");}
    private void startImport(){if(busy)return;chosen=null;draftId="";importSession=true;startServer();}
    private void startServer(){
        if(busy)return;String address=WallpaperUploadPanel.lanAddress(ui);if(address==null){error="未连接局域网，请连接 Wi-Fi 或网线";render();return;}if(!importSession&&(chosen==null||exported==null||!exported.isFile())){go("formats","backup-export-phone");error="导出文件已不可用，请重新导出";render();return;}stopSession();host=address;int version=sessionVersion;busy=starting=true;error="";render();boolean importing=importSession;File download=importing?null:exported;String filename=importing?"桌面备份":exportName();
        worker.execute(()->{DesktopBackupServer candidate=new DesktopBackupServer(address,download,filename,media,Math.max(0,ui.getFilesDir().getUsableSpace()-DesktopBackupStore.RESERVE),name->ui.getAssets().open("desktop-backup/"+name),importing?(input,length,name,live)->{String id=manager.receive(input,length,()->live.valid()&&!destroyed&&version==sessionVersion);main.post(()->{if(open()&&version==sessionVersion){draftId=id;busy=false;loadDraft(id);}});try{return new org.json.JSONObject().put("name",name).put("prepared",true);}catch(org.json.JSONException impossible){throw new IOException("备份接收结果无法生成",impossible);}}:null,new DesktopBackupServer.Listener(){public void started(String name,long length){main.post(()->{if(open()&&version==sessionVersion){transferName=name;received=0;total=length;error=message="";busy=true;phase="receiving";focus="backup-cancel-receive";render();}});}public void progress(long bytes,long length){long now=SystemClock.uptimeMillis();if(now-lastProgress<150&&bytes!=length)return;lastProgress=now;main.post(()->{if(open()&&version==sessionVersion&&phase.equals("receiving")){received=bytes;total=length;if(progress!=null)progress.setText(FileTransferSource.size(bytes)+" / "+FileTransferSource.size(length));}});}public void finished(String failure){if(!failure.isEmpty())main.post(()->{if(open()&&version==sessionVersion){busy=false;phase="session";error=failure;focus="backup-end-session";render();}});}});
            try{candidate.listen();BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(candidate.address(),BarcodeFormat.QR_CODE,240,240,Collections.singletonMap(EncodeHintType.MARGIN,1));int[] pixels=new int[240*240];for(int y=0;y<240;y++)for(int x=0;x<240;x++)pixels[y*240+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;Bitmap image=Bitmap.createBitmap(pixels,240,240,Bitmap.Config.ARGB_8888);main.post(()->{if(!open()||!active||version!=sessionVersion){candidate.stop();return;}server=candidate;qr=image;busy=starting=false;go("session","backup-end-session");main.postDelayed(check,2000);});}catch(IOException|WriterException unavailable){candidate.stop();main.post(()->{if(open()&&version==sessionVersion){busy=starting=false;error="无法开启备份连接，请检查网络后重试";render();}});}
        });
    }
    private void connection(){DesktopBackupServer value=server;if(value==null||qr==null){note("正在准备连接…");return;}LinearLayout row=ui.row();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(p(18),p(18),p(18),p(18));row.setBackgroundDrawable(ui.surface(0x06ffffff,0x06ffffff,0x29ffffff,9.6f));ImageView image=new QrCodeView(ui,ui.unit);image.setImageBitmap(qr);image.setContentDescription("备份传输二维码");row.addView(image,new LinearLayout.LayoutParams(p(144),p(144)));LinearLayout copy=ui.column();copy.addView(text(importSession?"传入桌面备份":"下载桌面备份",20,28,UiPalette.TEXT));copy.addView(text("同一局域网  连接闲置 10 分钟后结束",14.72f,23.552f,UiPalette.SECONDARY));copy.addView(text(value.shortAddress()+"\n连接码  "+value.code(),12.16f,19.456f,UiPalette.SECONDARY));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=p(24);row.addView(copy,cp);sheet.body.addView(row);if(!importSession)copy(exportName()+"  "+FileTransferSource.size(exported.length()),14,21,16,0,UiPalette.SECONDARY);LinearLayout actions=actions();action(actions,"结束连接","backup-end-session",()->{stopSession();go(importSession?"import":"formats",importSession?"backup-phone-import":"backup-export-phone");},false);}
    private void loadDraft(String id){int version=++generation;busy=true;render();manager.read(store->store.draft(id),(entry,failure)->{if(!open()||version!=generation||!draftId.equals(id))return;busy=false;if(!failure.isEmpty()){error=failure;render();return;}chosen=entry;error=message="";phase="review";focus="backup-cancel";render();});}
    private void stopSession(){++sessionVersion;main.removeCallbacks(check);starting=false;DesktopBackupServer previous=server;server=null;qr=null;if(previous!=null){previous.invalidate();worker.execute(previous::stop);}}
    private void expire(){stopSession();if(phase.equals("review"))return;++generation;draftId="";busy=false;go("expired","backup-restart");}
    private void pick(){try{Intent intent=new Intent(Build.VERSION.SDK_INT>=19?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);external=true;sheet.dialog.hide();ui.startActivityForResult(intent,PICK);}catch(ActivityNotFoundException|SecurityException unavailable){external=false;sheet.dialog.show();error="系统文件选择器不可用，可浏览存储或通过手机传入";render();}}
    private void source(int value){source=value;folder=boundary=null;tree=current=null;parents.clear();if(source<2&&Build.VERSION.SDK_INT>=21){tree=FileTransferSource.Documents.remembered(ui,source==1);if(tree!=null&&FileTransferSource.Documents.persistedRead(ui,tree))current=FileTransferSource.Documents.root(tree);else tree=null;}go("files","backup-file-up");readFiles();}
    private void readFiles(){if(!open())return;int version=++listVersion;files=Collections.emptyList();busy=true;error="";render();int at=source;File path=folder;Uri root=tree,location=current;worker.execute(()->{List<FileTransferSource.Item> values=new ArrayList<>();String failure="";try{if(at==2){FileTransferStore store=new FileTransferStore(new File(ui.getFilesDir(),"received-files"));for(FileTransferStore.Entry entry:store.list())if(backupName(entry.name))values.add(new FileTransferSource.Item(entry.name,entry.bytes,false,Uri.fromFile(store.file(entry.id)),store.file(entry.id)));}else for(FileTransferSource.Item item:root!=null?FileTransferSource.Documents.children(ui,root,location):path==null?FileTransferSource.volumes(ui,at==1):FileTransferSource.children(path))if(item.directory||backupName(item.name))values.add(item);}catch(IOException|RuntimeException unavailable){failure="目录无法读取，请检查授权或存储连接";}String problem=failure;main.post(()->{if(!open()||version!=listVersion||!phase.equals("files"))return;busy=false;files=values;error=problem;render();});});}
    private static boolean backupName(String name){String value=name.toLowerCase(Locale.ROOT);return value.endsWith(".json")||value.endsWith(".zip");}
    private void files(){LinearLayout options=ui.row();Button up=button("上一级","backup-file-up",()->{if(tree!=null){if(parents.isEmpty()){tree=current=null;}else current=parents.pop();}else if(folder!=null){folder=folder.equals(boundary)?null:folder.getParentFile();}else{go("import","backup-local-import");return;}readFiles();},false);options.addView(up,new LinearLayout.LayoutParams(-2,p(46.08f)));if(source<2){Button choose=button("读取选项","backup-file-options",this::fileOptions,false);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,p(46.08f));lp.leftMargin=p(8);options.addView(choose,lp);}sheet.body.addView(options);copy(source==2?"已接收文件":tree!=null?"已授权目录":folder==null?"存储根目录":folder.getName(),16,25.6f,12,8,UiPalette.SECONDARY);LinearLayout rows=ui.listGroup();sheet.body.addView(rows);if(files.isEmpty()&&!busy)sheet.emptyListMessage("没有可读取的备份，可使用系统选择文件、授权目录或手机传入。");for(FileTransferSource.Item item:files)row(rows,item.name,item.directory?"文件夹":FileTransferSource.size(item.bytes),"backup-file-"+item.uri,()->{if(item.directory){if(tree!=null){parents.push(current);current=item.uri;}else{if(folder==null)boundary=item.file;folder=item.file;}focus="backup-file-up";readFiles();}else importFile(item);});}
    private void fileOptions(){go("file-options","backup-file-pick");}
    private void fileOptionsBody(){sheet.heading.setText("读取桌面备份");LinearLayout options=group("读取选项");row(options,"系统选择文件","单个备份","backup-file-pick",this::pick);if(Build.VERSION.SDK_INT>=21)row(options,"授权目录","选择本机或 U 盘目录","backup-file-tree",()->{try{external=true;sheet.dialog.hide();ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),TREE);}catch(ActivityNotFoundException|SecurityException unavailable){external=false;sheet.dialog.show();error="系统目录授权不可用";go("files","backup-file-options");}});row(options,"重新读取存储","刷新","backup-file-reread",()->{phase="files";if(Build.VERSION.SDK_INT>=23&&Build.VERSION.SDK_INT<33&&ui.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)!=android.content.pm.PackageManager.PERMISSION_GRANTED){ui.requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE},PERMISSION);}else readFiles();});restoreFocus();}
    private void importFile(FileTransferSource.Item item){if(busy)return;if(!backupName(item.name)){error="请选择 JSON 或 ZIP 桌面备份";render();return;}int version=++generation;busy=true;error=message="";render();worker.execute(()->{try(InputStream input=item.file!=null?new FileInputStream(item.file):ui.getContentResolver().openInputStream(item.uri)){if(input==null)throw new IOException("文件无法读取");String id=manager.receive(input,item.bytes,()->!destroyed&&version==generation);main.post(()->{if(open()&&version==generation){busy=false;draftId=id;loadDraft(id);}});}catch(IOException|RuntimeException unavailable){String problem=unavailable.getMessage();main.post(()->{if(open()&&version==generation){busy=false;error=problem==null?"备份未导入，请检查文件和授权":problem;render();}});}});}
    void activityResult(int request,int result,Intent data){
        if(request!=PICK&&request!=TREE&&request!=SAVE||!open())return;external=false;sheet.dialog.show();if(result!=android.app.Activity.RESULT_OK||data==null||data.getData()==null){message="已取消，当前桌面保持不变";render();ui.feedback(message);return;}Uri uri=data.getData();if(request==SAVE){File file=exported;if(file==null||!file.isFile()){error="导出文件已不可用，请重新导出";render();return;}busy=true;render();int version=++generation;worker.execute(()->{String problem="";try(InputStream input=new FileInputStream(file);OutputStream output=ui.getContentResolver().openOutputStream(uri,"w")){if(output==null)throw new IOException("保存位置不可写");byte[] buffer=new byte[64*1024];int count;while((count=input.read(buffer))!=-1){DesktopBackupRecord.require(!destroyed&&version==generation,"保存已中断");output.write(buffer,0,count);}output.flush();}catch(IOException|RuntimeException failure){problem="备份文件未完整保存，请检查保存位置后重试";}String failure=problem;main.post(()->{if(open()&&version==generation){busy=false;error=failure;message=failure.isEmpty()?"备份文件已保存":"";render();if(failure.isEmpty())ui.success(message);else ui.error("备份文件未完整保存");}});});}else if(request==TREE){if(!FileTransferSource.Documents.validTree(uri)){error="目录授权无效，请重新选择";render();return;}tree=uri;current=FileTransferSource.Documents.root(uri);folder=boundary=null;parents.clear();try{FileTransferSource.Documents.remember(ui,source==1,uri,data.getFlags());}catch(IOException unavailable){message=unavailable.getMessage();}phase="files";focus="backup-file-up";readFiles();}else{int version=++generation;worker.execute(()->{try{FileTransferSource.Item item=FileTransferSource.selected(ui,uri);main.post(()->{if(open()&&version==generation)importFile(item);});}catch(IOException|RuntimeException failure){main.post(()->{if(open()&&version==generation){error="所选文件无法读取，请检查授权后重试";render();}});}});}
    }
    void permissionResult(int request){if(request==PERMISSION&&open()){phase="files";readFiles();}}
    private void back(){
        if(busy||showsEntries()&&manager.captureStatus().saving())return;
        switch(phase){
            case "list":close();return;
            case "record":returnToList("backup-restore-"+recordId);return;
            case "delete":returnToList("backup-delete-"+recordId);return;
            case "formats":returnToList(recordId.isEmpty()?"backup-save":"backup-export-"+recordId);return;
            case "session":case "expired":
                stopSession();go(importSession?"import":"formats",importSession?"backup-phone-import":"backup-export-phone");return;
            case "review":
                stopSession();chosen=null;draftId="";go("import","backup-phone-import");return;
            case "files":case "file-options":go("import","backup-local-import");return;
            default:
                draftId="";returnToList("backup-import");
        }
    }
    void resume(){
        active=true;if(!open()||external)return;
        sheet.dialog.show();
        if(showsEntries()){
            read();
            DesktopBackups.CaptureStatus capture=manager.captureStatus();
            if(capture.saving())ui.progress(capture.message);
        }
        else if(phase.equals("files"))readFiles();
        else if(phase.equals("file-options"))fileOptions();
        else render();
    }
    void pause(){active=false;if(server!=null||starting){expire();}else if(phase.equals("session")||phase.equals("receiving")){stopSession();busy=false;phase="expired";focus="backup-restart";}else if(!external&&phase.equals("formats")&&busy){++generation;busy=false;exported=null;error="导出已停止，请重新选择保存位置";}}
    void save(Bundle state){if(!open())return;Bundle value=new Bundle();String scene=phase.equals("session")||phase.equals("receiving")?"expired":phase;value.putString("phase",scene);value.putString("focus",scene.equals("expired")?"backup-restart":focus);value.putString("error",error);value.putString("message",message);value.putString("record",recordId);value.putString("draft",draftId);value.putString("held",heldId);value.putBoolean("media",media);value.putBoolean("importing",importSession);value.putBoolean("external",external);value.putInt("source",source);if(exported!=null)value.putString("export",exported.getName());if(folder!=null)value.putString("folder",folder.getAbsolutePath());if(boundary!=null)value.putString("boundary",boundary.getAbsolutePath());if(tree!=null){value.putString("tree",tree.toString());value.putString("location",current.toString());ArrayList<String> links=new ArrayList<>();for(Uri parent:parents)links.add(parent.toString());value.putStringArrayList("parents",links);}state.putBundle("desktop-backup",value);}
    void restore(Bundle state){Bundle value=state==null?null:state.getBundle("desktop-backup");if(value==null)return;phase=value.getString("phase","list");focus=value.getString("focus","backup-save");if(phase.equals("history")||phase.equals("actions")){phase="list";focus="backup-save";}error=value.getString("error","");message=value.getString("message","");recordId=value.getString("record","");draftId=value.getString("draft","");heldId=value.getString("held","");media=value.getBoolean("media");importSession=value.getBoolean("importing");external=value.getBoolean("external");source=value.getInt("source");String name=value.getString("export");if(name!=null&&name.matches("[a-f0-9-]{36}\\.(json|zip)"))exported=new File(new File(ui.getCacheDir(),"desktop-backup-export"),name);if(value.containsKey("folder"))folder=new File(value.getString("folder"));if(value.containsKey("boundary"))boundary=new File(value.getString("boundary"));if(value.containsKey("tree")){tree=Uri.parse(value.getString("tree"));current=Uri.parse(value.getString("location"));ArrayList<String> links=value.getStringArrayList("parents");if(links!=null)for(String link:links)parents.addLast(Uri.parse(link));}create();
        ManagementUi.Sheet restored=sheet;
        if(phase.equals("review")&&!draftId.isEmpty())loadDraft(draftId);
        else if((phase.equals("record")||phase.equals("delete"))&&!recordId.isEmpty()){
            String scene=phase,id=recordId;
            manager.read(store->store.find(id),(entry,failure)->{
                if(!open()||sheet!=restored||!phase.equals(scene)||!recordId.equals(id))return;
                chosen=entry;
                if(!failure.isEmpty()){phase="list";focus="backup-save";error=failure;read();}
                render();
            });
        }else if((phase.equals("formats")||phase.equals("expired")&&!importSession)&&!heldId.isEmpty()){
            String scene=phase,held=heldId;
            manager.held(held,(entry,failure)->{
                if(!open()||sheet!=restored||!phase.equals(scene)||!heldId.equals(held))return;
                chosen=entry;
                if(!failure.isEmpty()){phase="list";focus="backup-save";error=failure;read();}
                render();
            });
        }else if(showsEntries())read();
    }
    void close(){if(!busy&&sheet!=null)sheet.dialog.dismiss();}
    void destroy(){destroyed=true;++generation;++listVersion;manager.unlisten(changed);stopSession();if(sheet!=null){sheet.dialog.setOnDismissListener(null);sheet.dialog.dismiss();sheet=null;}ui.unregisterReceiver(screen);main.removeCallbacksAndMessages(null);worker.shutdown();}
}
