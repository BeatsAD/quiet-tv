package home.quiet.tv;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Native presentation of the same desktop-management snapshot used by the phone client. */
final class DesktopGuardSheet {
    private final ManagementUi ui;
    private final Runnable closed;
    private final DesktopSwitch engine;
    private ManagementUi.Sheet sheet;
    private View origin,firstAction;
    private Button close;
    private android.graphics.Bitmap guide;
    private String screen="home",focus="",error="",result="",confirmationRevision="",confirmationFocus="";
    private JSONObject state=new JSONObject(),confirmation;
    private String parent="home";
    private boolean awaitingSelection,selectionAway,checkingSelection,selectionUnconfirmed,confirmHeld,refreshRenderPending;
    private boolean destroyed,refreshing,working,listening,resumed,repairAttempted;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable changed=this::refresh;
    private final Runnable poll=()->{if(open()&&resumed){refresh();schedule();}};
    DesktopGuardSheet(ManagementUi ui,Runnable closed){this.ui=ui;this.closed=closed;engine=DesktopSwitch.get(ui);}
    private boolean open(){return sheet!=null&&!destroyed;}
    private int p(float value){return ui.px(value*.75f);}
    private TextView text(String value,float size,float line,int color){TextView view=ui.label(value,12);QuickControlPreviewView.type(view,size,line,ui.unit,color);return view;}
    private void block(View view,float top,float bottom){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=p(top);lp.bottomMargin=p(bottom);sheet.body.addView(view,lp);}
    private void copy(String value,boolean muted){block(text(value,muted?14.464f:17.28f,muted?23.8656f:29.376f,UiPalette.SECONDARY),12,12);}
    private void identify(View view,String tag){view.setTag(tag);view.setId(androidx.core.view.ViewCompat.generateViewId());view.setFocusableInTouchMode(true);view.setOnFocusChangeListener((v,on)->{if(on)focus=tag;});}
    private Button button(String title,String tag,Runnable action,boolean primary){Button view=ui.button(title,action);identify(view,tag);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.712f*ui.unit);view.setPadding(p(17.28f),p(9.6f),p(17.28f),p(9.6f));view.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,21.12f,primary?UiPalette.SELECTED:UiPalette.CONTROL,false,primary?0x4dffffff:UiPalette.EDGE).outlineOnFocus());view.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));return view;}

    private Button action(LinearLayout row,String title,String tag,Runnable action,boolean primary){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-1);if(row.getChildCount()>0)lp.leftMargin=p(10);Button b=button(title,tag,action,primary);row.addView(b,lp);return b;}
    private DesktopSettingsRow row(LinearLayout group,String title,String value,String tag,Runnable operation,boolean available){
        if(group.getChildCount()>0){
            View divider=new View(ui);divider.setBackgroundColor(UiPalette.EDGE);
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,Math.max(1,p(.5f)));
            line.leftMargin=line.rightMargin=p(13);group.addView(divider,line);
        }
        DesktopSettingsRow row=new DesktopSettingsRow(ui,title,"",false);
        row.hideIcon();row.value(value);row.textSizes(13.92f,11.52f);
        if(operation!=null){
            row.tail("arrow");identify(row,tag);row.setOnClickListener(v->operation.run());
            if(available&&firstAction==null)firstAction=row;
        }else{
            row.setFocusable(false);row.setClickable(false);
        }
        row.available(available);group.addView(row,new LinearLayout.LayoutParams(-1,p(60)));
        return row;
    }
    static void guardStatus(DesktopSettingsRow row,String label,String status){
        switch(status){
            case "direct":
            case "running":
                row.statusValue(label,"circle-check",UiPalette.STATUS_SUCCESS,0xff146c2e);break;
            case "working":
                row.statusValue(label,"loader-circle",UiPalette.STATUS_PROGRESS,0xff005bb8);break;
            case "paused":
                row.statusValue(label,"circle-pause",UiPalette.STATUS_WARNING,0xff7a4b00);break;
            case "authorization":
            case "pending":
            case "review":
                row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_WARNING,0xff7a4b00);break;
            case "disconnected":
            case "failed":
                row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_ERROR,0xffb3261e);break;
            case "neutral":
                row.statusValue(label,"",UiPalette.SECONDARY,UiPalette.INK_SECONDARY);break;
            default:
                row.statusValue(label,"unplug",UiPalette.SECONDARY,0xff525b66);
        }
    }
    private void start(){resumed=true;if(!listening){engine.listen(changed);listening=true;}refresh();schedule();}
    private void schedule(){handler.removeCallbacks(poll);handler.postDelayed(poll,2000);}
    private void stop(){resumed=false;confirmHeld=false;handler.removeCallbacks(poll);if(listening){engine.forget(changed);listening=false;}}
    private void refresh(){
        if(!open()||refreshing)return;refreshing=true;
        engine.worker.execute(()->{
            JSONObject next=engine.state();
            ui.runOnUiThread(()->{
                refreshing=false;
                if(!open())return;
                boolean first=!state.has("settings");
                boolean different=!next.optString("settings").equals(state.optString("settings"))
                        ||next.optBoolean("busy")!=state.optBoolean("busy");
                state=next;
                if(first&&"sheet-close".equals(focus))focus="";
                refreshRenderPending|=different;
                renderRefresh();
            });
        });
    }
    private void renderRefresh(){
        // Rebuilding the focused row during a press cancels its click on key release.
        if(!open()||!resumed||confirmHeld||"confirm".equals(screen))return;
        if(awaitingSelection&&!working){
            JSONObject current=state.optJSONObject("systemDefault");
            if(current!=null&&"direct".equals(current.optString("status"))){
                awaitingSelection=checkingSelection=selectionUnconfirmed=false;
                result="Quiet TV 已设为默认桌面。可以从其他应用按 HOME 键试一下。";
                screen="home";focus="guard-settings-lock";
                refreshRenderPending=true;
            }else if(checkingSelection){
                checkingSelection=false;selectionUnconfirmed=true;
                result=current==null?"暂时无法核对默认桌面，请重试。":
                        "尚未核对到 Quiet TV 为默认桌面。请确认电视上的选择，或查看桌面守护。";
                refreshRenderPending=true;
            }
        }
        if(refreshRenderPending)render();
    }
    private boolean shortcut;
    void show(){show(false);}
    void showShortcut(){show(true);}
    private void show(boolean shortcut){if(open())return;this.shortcut=shortcut;awaitingSelection=selectionAway=checkingSelection=selectionUnconfirmed=false;screen=shortcut?"guard":"home";focus="";error=result="";repairAttempted=false;create();}
    boolean canGoBack(){return open()&&!working;}
    private void create(){
        origin=ui.getCurrentFocus();sheet=ui.new Sheet("桌面管理");ManagementUi.Sheet own=sheet;
        close=sheet.settingsLayout("关闭",this::back);sheet.contentSize(560,470);identify(close,"sheet-close");sheet.settingsActions(false);
        sheet.dialog.setOnKeyListener((dialog,key,event)->{
            if(KeyFeedback.confirmKey(key)){
                if(event.getAction()==KeyEvent.ACTION_DOWN)confirmHeld=true;
                if(event.getAction()==KeyEvent.ACTION_UP){
                    confirmHeld=false;
                    handler.post(this::renderRefresh);
                }
            }
            return KeyFeedback.backKey(ui,event,canGoBack(),this::back);
        });
        sheet.dialog.setOnDismissListener(dialog->{if(sheet!=own)return;stop();releaseGuide();sheet=null;if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();closed.run();});
        render();sheet.show(null);start();restoreFocus();
    }
    private void restoreFocus(){
        if(!open())return;
        String key=focus;
        sheet.body.post(()->{
            if(!open())return;
            View target=focusable(key);
            if(target==null&&firstAction!=null)target=firstAction;
            if(target==null)target=close;
            target.requestFocusFromTouch();
            android.graphics.Rect rect=new android.graphics.Rect();target.getDrawingRect(rect);target.requestRectangleOnScreen(rect,false);
        });
    }
    private View focusable(String key){
        View view=key.isEmpty()?null:sheet.box.findViewWithTag(key);
        return view!=null&&view.isEnabled()&&view.isShown()&&view.isFocusable()?view:null;
    }
    private void go(String value,String target){
        OperationFeedback.get(ui).hide();
        if(!"quiet".equals(value))awaitingSelection=selectionAway=checkingSelection=selectionUnconfirmed=false;
        screen=value;focus=target;error=result="";confirmation=null;render();
    }
    private void render(){
        if(!open())return;
        refreshRenderPending=false;firstAction=null;
        String target=focus;sheet.heading.setText("桌面管理");sheet.body.removeAllViews();releaseGuide();sheet.settingsActions(false);
        close.setText(screen.equals("home")?"关闭":"返回");close.setContentDescription(close.getText());
        sheet.actions.removeAllViews();
        if(screen.equals("computer"))computer();
        else if(screen.equals("confirm"))confirmation();
        else if(screen.equals("guard-original"))guardOriginal();
        else if(screen.equals("home"))home();
        else options();
        if(!error.isEmpty())feedback(error,OperationFeedback.Kind.ERROR);
        else if(!result.isEmpty())feedback(result,awaitingSelection
                ?checkingSelection?OperationFeedback.Kind.PROGRESS:selectionUnconfirmed?OperationFeedback.Kind.ERROR:OperationFeedback.Kind.INFO
                :OperationFeedback.Kind.SUCCESS);
        sheet.prompt(screen.equals("confirm"));
        focus=target;restoreFocus();
    }
    private void feedback(String message,OperationFeedback.Kind kind){
        TextView view=text(message,14.464f,23.8656f,UiPalette.SECONDARY);
        OperationFeedback.status(view,kind);
        block(view,12,6);
    }
    private void status(LinearLayout group,JSONObject entry){
        if(entry!=null){
            DesktopSettingsRow item=row(group,entry.optString("title"),entry.optString("value"),"",null,true);
            String state=entry.optString("status");
            if(!"neutral".equals(state)&&!"unconfigured".equals(state))guardStatus(item,entry.optString("value"),state);
        }
    }
    private void home(){
        JSONObject settings=state.optJSONObject("settings");
        if(settings==null){copy("正在读取电视桌面状态",false);return;}
        boolean available=!working&&!state.optBoolean("busy");
        LinearLayout statuses=ui.listGroup();block(statuses,8,0);
        JSONArray overview=settings.optJSONArray("overview");
        for(int i=0;overview!=null&&i<overview.length();i++)status(statuses,overview.optJSONObject(i));
        JSONArray menu=settings.optJSONArray("menu");
        LinearLayout group=ui.listGroup();
        if(menu!=null&&menu.length()>0)block(group,12,0);
        for(int i=0;menu!=null&&i<menu.length();i++){
            JSONObject entry=menu.optJSONObject(i);
            String id=entry.optString("id"),tag="guard-settings-"+id;
            JSONObject action=entry.optJSONObject("action");
            Runnable click=action==null?()->go(id,""):confirmation(action,tag);
            DesktopSettingsRow item=row(group,entry.optString("title"),entry.optString("value"),tag,click,available);
            if(entry.has("hint"))item.description(entry.optString("hint"));
        }
        if(!available)feedback("正在更改桌面设置，请稍候。",OperationFeedback.Kind.PROGRESS);
    }
    private JSONObject destination(String id){
        JSONObject settings=state.optJSONObject("settings");
        JSONArray menu=settings==null?null:settings.optJSONArray("menu");
        for(int i=0;menu!=null&&i<menu.length();i++){
            JSONObject entry=menu.optJSONObject(i);
            if(id.equals(entry.optString("id")))return entry;
        }
        return null;
    }
    private void options(){
        JSONObject settings=state.optJSONObject("settings");
        if(settings==null){copy("正在读取电视桌面状态",false);return;}
        boolean quiet="quiet".equals(screen),guard="guard".equals(screen),lock="lock".equals(screen);
        JSONObject entry=destination(screen);
        if(entry==null&&!guard&&!quiet){copy("桌面状态已变化，请返回查看。",false);return;}
        sheet.heading.setText(entry!=null?entry.optString("title"):guard?"桌面守护":"设为系统默认桌面");
        JSONObject localSetup=guard?settings.optJSONObject("guardSetup"):null;
        if(localSetup!=null){setup(settings,localSetup);return;}
        boolean available=!working&&!checkingSelection&&!state.optBoolean("busy");
        LinearLayout statuses=ui.listGroup();
        if(quiet||guard||lock){
            block(statuses,8,0);
            status(statuses,state.optJSONObject("systemDefault"));
            JSONArray overview=settings.optJSONArray("overview");
            if(guard)status(statuses,overview.optJSONObject(1));
            if(lock)status(statuses,overview.optJSONObject(2));
        }
        if(entry==null&&!awaitingSelection)return;
        LinearLayout group=ui.listGroup();block(group,12,0);
        if(awaitingSelection&&quiet)
            row(group,checkingSelection?"正在核对默认桌面":"重新核对默认桌面","","guard-recheck",this::recheckSelection,available);
        if(selectionUnconfirmed&&quiet&&destination("guard")!=null)
            row(group,"改用桌面守护","","guard-try-guard",()->go("guard",""),available);
        JSONArray actions=entry==null?null:entry.optJSONArray("options");
        for(int i=0;actions!=null&&i<actions.length();i++){
            JSONObject action=actions.optJSONObject(i);
            String tag="guard-option-"+action.optString("id");
            row(group,action.optString("title"),"",tag,confirmation(action,tag),available);
        }
        JSONObject repair=guard?settings.optJSONObject("guardRepair"):null;
        if(repair!=null){
            row(group,"修复守护","","guard-repair",()->repair(false),available);
            if(repairAttempted&&repair.optBoolean("canRetry")&&repair.optBoolean("accessibilitySettings")&&!repair.optBoolean("accessibilityBound"))
                row(group,"打开无障碍设置","","guard-repair-accessibility",()->repair(true),available);
        }
        String recovery=entry==null?"":entry.optString("recovery");
        if(recovery.equals("system"))row(group,"打开系统设置","","guard-recovery",this::system,available);
        else if(recovery.equals("authorize"))row(group,"去授权","在电视上确认","guard-recovery",this::authorize,available);
        else if(recovery.equals("computer")||repair!=null&&repairAttempted)row(group,"通过电脑设置与恢复","","guard-recovery",this::openComputer,available);
        if(entry!=null&&!entry.optString("note").isEmpty()&&(!quiet||!awaitingSelection))copy(entry.optString("note"),true);
    }
    private void openComputer(){parent=screen;go("computer","sheet-close");}
    private void repair(boolean openSettings){
        if(working)return;
        repairAttempted=true;
        error=result="";
        try{ui.feedback(engine.repairGuard(ui,openSettings));}
        catch(Exception failure){error=DesktopSwitch.message(failure);}
        render();refresh();
    }
    private void setup(JSONObject settings,JSONObject setup){
        sheet.heading.setText("启用桌面守护");
        boolean available=!working&&!state.optBoolean("busy");
        boolean allowed=setup.optBoolean("accessibilityAllowed"),bound=setup.optBoolean("accessibilityBound");
        boolean canAuto=setup.optBoolean("canAutoAuthorize");
        boolean needUsage=setup.optBoolean("usageRequired")&&!setup.optBoolean("usageAllowed");
        String revision=settings.optJSONObject("firstSetup").optString("revision");
        JSONArray candidates=setup.optJSONArray("candidates");
        boolean canSwitchOriginal=candidates!=null&&candidates.length()>1;
        LinearLayout group=ui.listGroup();block(group,8,0);
        DesktopSettingsRow originalRow=row(group,"电视原桌面",setup.optString("label"),"guard-original",
                canSwitchOriginal?()->go("guard-original",""):null,available);
        if(setup.optBoolean("replacesRecorded"))
            originalRow.description("将替换旧记录  "+setup.optString("recordedLabel"));
        if(canAuto&&(!allowed||!bound||needUsage)){
            row(group,working?"正在配置守护权限":"自动开启守护权限","使用已授权权限","guard-auto-authorize",
                    ()->execute("setup-guard-authorize",revision),available);
        }
        DesktopSettingsRow accessibility=row(group,allowed?"无障碍":"开启无障碍权限","",
                "guard-accessibility",setup.optBoolean("accessibilitySettings")?()->permission("accessibility"):null,available);
        String status=bound&&allowed?"已连接":allowed?"等待系统连接":setup.optBoolean("accessibilitySettings")?"待授权":"入口不可用";
        guardStatus(accessibility,status,bound&&allowed?"direct":"pending");
        if(setup.optBoolean("notificationSupported")){
            DesktopSettingsRow notification=row(group,"通知使用权",setup.optBoolean("notificationAllowed")?"已授权":
                    setup.optBoolean("notificationSettings")?"可稍后设置":"入口不可用", "guard-notification",
                    setup.optBoolean("notificationSettings")?()->permission("notification"):null,available);
            notification.description("用于后台恢复");
        }
        row(group,working?"正在启用桌面守护":"启用桌面守护","","guard-enable",()->execute("setup-guard",revision),available&&allowed&&bound);
        if(!allowed&&!canAuto)copy(DesktopGuardSetup.permissionPrompt(ui,"accessibility")+"开启后请返回这里。",true);
        if(!canAuto&&!setup.optBoolean("accessibilitySettings"))row(group,"通过电脑继续","","guard-computer",this::openComputer,available);
    }
    private void guardOriginal(){
        sheet.heading.setText("选择电视原桌面");
        JSONObject settings=state.optJSONObject("settings");
        JSONObject setup=settings==null?null:settings.optJSONObject("guardSetup");
        JSONObject first=settings==null?null:settings.optJSONObject("firstSetup");
        JSONArray candidates=setup==null?null:setup.optJSONArray("candidates");
        if(setup==null||first==null||candidates==null||candidates.length()==0){copy("桌面状态已变化，请返回查看。",false);return;}
        boolean available=!working&&!state.optBoolean("busy");
        String current=setup.optString("original"),revision=first.optString("revision");
        LinearLayout group=ui.listGroup();block(group,8,0);
        for(int i=0;i<candidates.length();i++){
            JSONObject item=candidates.optJSONObject(i);
            if(item==null)continue;
            String component=item.optString("component"),label=item.optString("label",component);
            boolean selected=component.equals(current);
            String value=selected?"当前目标":item.optBoolean("recommended")?"推荐":"";
            int index=i;
            DesktopSettingsRow candidateRow=row(group,label,value,"guard-original-"+i,
                    ()->execute("setup-guard-select-"+index,revision),available);
            candidateRow.description(component);
        }
    }
    private void permission(String type){
        focus="guard-"+type;
        Intent intent=new DesktopGuardSetup(ui).settings(type);
        if(intent==null||!ExternalActivityLauncher.open(ui,"guard."+type,intent)){
            error="系统授权入口不可用，请通过电脑继续。";render();return;
        }
        ui.feedback(DesktopGuardSetup.permissionPrompt(ui,type));
        error="";refresh();
    }
    private void authorize(){
        ManagementAdb.get(ui).requestAuthorization();
        ui.feedback("请在电视上确认系统调试授权。");refresh();
    }
    private Runnable confirmation(JSONObject action,String tag){
        JSONObject first=state.optJSONObject("settings").optJSONObject("firstSetup");
        String revision=action.optString("id").startsWith("setup-")&&first!=null
                ?first.optString("revision"):action.optString("revision",state.optString("revision"));
        return ()->{
            parent=screen;confirmation=action;confirmationRevision=revision;confirmationFocus=tag;
            screen="confirm";focus="guard-cancel";error=result="";render();
        };
    }
    private void confirmation(){
        if(confirmation==null){screen="home";home();return;}
        String title=confirmation.optString("title")+"？";
        sheet.heading.setText(title);
        if("lock-on".equals(confirmation.optString("id"))){
            LinearLayout group=ui.listGroup();block(group,8,0);
            status(group,state.optJSONObject("systemDefault"));
        }
        copy(confirmation.optString("explanation"),false);
        sheet.settingsActions(true);LinearLayout line=sheet.actions;action(line,"取消","guard-cancel",this::back,false).setEnabled(!working);
        Button execute=action(line,working?"正在处理":"确认","guard-confirm",()->execute(confirmation.optString("id"),confirmationRevision),true);
        execute.setEnabled(!working);
    }
    private void execute(String id,String revision){
        if(working)return;
        boolean system=DesktopFirstSetup.systemAction(id);
        String from=screen.equals("confirm")?parent:screen;
        if(system)selectionAway=false;
        awaitingSelection=selectionUnconfirmed=checkingSelection=false;
        working=true;error=result="";render();
        engine.worker.execute(()->{
            JSONObject next=null;
            String failure="";
            try{next=engine.manage(id,revision,()->!destroyed);}
            catch(Exception e){failure=DesktopSwitch.message(e);}
            JSONObject response=next;
            String problem=failure;
            ui.runOnUiThread(()->{
                working=false;
                if(!open())return;
                if(response!=null)state=response;
                error=problem;
                result=response==null?"":response.optString("message","操作已完成，请核对当前桌面状态。");
                boolean confirmOriginal=id.startsWith("setup-original-")&&"guard".equals(from);
                boolean stayGuard="setup-guard-authorize".equals(id)||id.startsWith("setup-guard-select-");
                screen=shortcut||stayGuard?"guard":system||confirmOriginal||!problem.isEmpty()?from:"home";
                if(stayGuard){
                    JSONObject setup=response==null?null:response.optJSONObject("settings")==null?null:response.optJSONObject("settings").optJSONObject("guardSetup");
                    boolean ready=setup!=null&&setup.optBoolean("accessibilityAllowed")&&setup.optBoolean("accessibilityBound");
                    focus=ready?"guard-enable":"setup-guard-authorize".equals(id)?"guard-auto-authorize":"guard-original";
                }else{
                    focus=confirmOriginal?"guard-accessibility":"home".equals(screen)&&!"home".equals(from)
                            ?"guard-settings-"+from:confirmationFocus;
                }
                confirmation=null;
                if(system&&response!=null)awaitSelection(result);
                else {render();refresh();}
            });
        });
    }
    private void awaitSelection(String message){
        awaitingSelection=true;checkingSelection=selectionAway&&resumed;selectionUnconfirmed=false;
        selectionAway=!resumed;
        focus="guard-recheck";result=checkingSelection?"正在核对默认桌面…":message;
        render();refresh();
    }
    private void recheckSelection(){
        checkingSelection=true;result="正在核对默认桌面…";
        render();refresh();
    }
    private void system(){
        selectionAway=false;awaitingSelection=true;
        if(!MaintenanceHelpActivity.openHomeSettings(ui,"maintenance.home_settings")){
            awaitingSelection=false;openComputer();return;
        }
        awaitSelection("请在电视系统中选择 Quiet TV，返回后核对。");
    }
    private void computer(){
        LinearLayout transfer=ui.row();transfer.setGravity(Gravity.CENTER_VERTICAL);transfer.setPadding(p(17.92f),p(17.92f),p(17.92f),p(17.92f));transfer.setBackgroundDrawable(ui.surface(UiPalette.CONTROL,UiPalette.CONTROL,UiPalette.EDGE,9.6f));block(transfer,14.08f,0);
        ImageView qr=new QrCodeView(ui,ui.unit);qr.setContentDescription("电脑配置与恢复说明二维码");qr.setScaleType(ImageView.ScaleType.FIT_CENTER);qr.setPadding(p(5.12f),p(5.12f),p(5.12f),p(5.12f));
        try{com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(MaintenanceHelpActivity.INSTALL_PAGE,com.google.zxing.BarcodeFormat.QR_CODE,384,384,java.util.Collections.singletonMap(com.google.zxing.EncodeHintType.MARGIN,2));int[] pixels=new int[384*384];for(int y=0;y<384;y++)for(int x=0;x<384;x++)pixels[y*384+x]=matrix.get(x,y)?0xff000000:0xffffffff;guide=android.graphics.Bitmap.createBitmap(pixels,384,384,android.graphics.Bitmap.Config.ARGB_8888);qr.setImageBitmap(guide);}catch(com.google.zxing.WriterException unavailable){qr.setContentDescription("电脑说明二维码不可用，请打开网址");}
        transfer.addView(qr,new LinearLayout.LayoutParams(p(184),p(184)));LinearLayout copy=ui.column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=p(24);transfer.addView(copy,cp);
        TextView title=text(DesktopTakeoverStatus.read(ui).code.equals("repair")?"通过电脑检查与修复":"通过电脑设置与恢复",19.2f,26.88f,UiPalette.TEXT);QuickControlPreviewView.weight(title,500);copy.addView(title);
        TextView note=text("扫码查看说明，在电脑上将请求复制给 AI 助手。",14.72f,25.024f,UiPalette.SECONDARY);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=np.bottomMargin=p(14.72f);copy.addView(note,np);
        TextView link=text("beatsad.github.io/quiet-tv/",18.688f,26.1632f,UiPalette.TEXT);link.setPaintFlags(link.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);copy.addView(link);
    }

    void resume(){
        if(!open())return;
        if(awaitingSelection&&selectionAway){checkingSelection=true;selectionAway=false;result="正在核对默认桌面…";render();}
        start();
    }
    void pause(){
        if(awaitingSelection||working&&confirmation!=null&&DesktopFirstSetup.systemAction(confirmation.optString("id")))
            selectionAway=true;
        stop();
    }
    private void back(){
        if(!canGoBack())return;
        if(screen.equals("home")||shortcut&&screen.equals("guard")){
            sheet.dialog.dismiss();
        }else if(screen.equals("confirm"))go(parent,confirmationFocus);
        else if(screen.equals("guard-original"))go("guard","guard-original");
        else if(screen.equals("computer"))go(parent,"guard".equals(parent)?"guard-accessibility":"guard-recovery");
        else go("home","guard-settings-"+screen);
    }
    void save(Bundle saved){if(!open())return;Bundle value=new Bundle();value.putString("screen",screen.equals("confirm")?parent:screen);value.putString("parent",parent);value.putString("focus",focus);value.putBoolean("shortcut",shortcut);value.putBoolean("awaitingSelection",awaitingSelection||selectionAway);saved.putBundle("desktop-guard",value);}
    private void readState(Bundle saved){
        Bundle value=saved.getBundle("desktop-guard");if(value==null)return;
        screen=value.getString("screen","home");parent=value.getString("parent","home");focus=value.getString("focus","");shortcut=value.getBoolean("shortcut");
        awaitingSelection=checkingSelection="quiet".equals(screen)&&value.getBoolean("awaitingSelection");
    }
    void restore(Bundle saved){if(saved==null||!saved.containsKey("desktop-guard"))return;readState(saved);create();}
    private void releaseGuide(){if(guide!=null){guide.recycle();guide=null;}}
    void destroy(){destroyed=true;stop();if(sheet!=null){sheet.dialog.setOnDismissListener(null);sheet.dialog.dismiss();}sheet=null;releaseGuide();}
}
