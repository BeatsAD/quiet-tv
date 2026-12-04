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
    private View origin;
    private Button close;
    private android.graphics.Bitmap guide;
    private String screen="home",focus="",error="",result="",confirmationRevision="",confirmationFocus="";
    private JSONObject state=new JSONObject(),confirmation;
    private String parent="home";
    private boolean awaitingSelection;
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
    private void heading(String value){TextView view=text(value,17.28f,25.92f,UiPalette.TEXT);QuickControlPreviewView.weight(view,500);block(view,0,10.24f);}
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
            case "review":
                row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_WARNING,0xff7a4b00);break;
            case "disconnected":
                row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_ERROR,0xffb3261e);break;
            default:
                row.statusValue(label,"unplug",UiPalette.SECONDARY,0xff525b66);
        }
    }
    private void start(){resumed=true;if(!listening){engine.listen(changed);listening=true;}refresh();schedule();}
    private void schedule(){handler.removeCallbacks(poll);handler.postDelayed(poll,2000);}
    private void stop(){resumed=false;handler.removeCallbacks(poll);if(listening){engine.forget(changed);listening=false;}}
    private void refresh(){
        if(!open()||refreshing)return;refreshing=true;
        engine.worker.execute(()->{JSONObject next=engine.state();ui.runOnUiThread(()->{refreshing=false;if(!open())return;boolean first=state.optInt("presentationVersion")==0;boolean different=!next.toString().equals(state.toString());state=next;
            if(awaitingSelection&&next.optJSONObject("mainDesktop")!=null&&new android.content.ComponentName(ui,HomeActivity.class).flattenToString().equals(next.optJSONObject("mainDesktop").optString("systemHome"))){
                awaitingSelection=false;result="已读回 Quiet TV 为默认桌面，请验证遥控器 HOME、开机和唤醒。";different=true;
            }
            if(first)focus="";if(different&&!screen.equals("confirm"))render();});});
    }
    private boolean shortcut;
    void show(){show(false);}
    void showShortcut(){show(true);}
    private void show(boolean shortcut){if(open())return;this.shortcut=shortcut;awaitingSelection=false;screen=shortcut?"guard":"home";focus="";error=result="";repairAttempted=false;create();}
    boolean canGoBack(){return open()&&!working;}
    private void create(){
        origin=ui.getCurrentFocus();sheet=ui.new Sheet("桌面管理");ManagementUi.Sheet own=sheet;
        close=sheet.settingsLayout("关闭",this::back);sheet.contentSize(560,470);identify(close,"sheet-close");sheet.settingsActions(false);
        sheet.dialog.setOnKeyListener((dialog,key,event)->KeyFeedback.backKey(ui,event,canGoBack(),this::back));
        sheet.dialog.setOnDismissListener(dialog->{if(sheet!=own)return;stop();releaseGuide();sheet=null;if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();closed.run();});
        render();sheet.show(null);start();restoreFocus();
    }
    private void restoreFocus(){
        if(!open())return;
        String key=focus;
        sheet.body.post(()->{
            if(!open())return;
            View target=focusable(key);
            if(target==null)for(String fallback:new String[]{"guard-settings-quiet","guard-settings-original","guard-settings-guard","guard-settings-check","guard-option-0","guard-repair","guard-recovery","guard-accessibility","guard-notification","guard-enable","guard-computer"}){
                target=focusable(fallback);
                if(target!=null)break;
            }
            if(target==null)target=close;
            target.requestFocusFromTouch();
            android.graphics.Rect rect=new android.graphics.Rect();target.getDrawingRect(rect);target.requestRectangleOnScreen(rect,false);
        });
    }
    private View focusable(String key){
        View view=key.isEmpty()?null:sheet.box.findViewWithTag(key);
        return view!=null&&view.isEnabled()&&view.isShown()&&view.isFocusable()?view:null;
    }
    private void go(String value,String target){OperationFeedback.get(ui).hide();screen=value;focus=target;error=result="";confirmation=null;render();}
    private void render(){
        if(!open())return;
        String target=focus;sheet.heading.setText("桌面管理");sheet.body.removeAllViews();releaseGuide();sheet.settingsActions(false);
        close.setText(screen.equals("home")?"关闭":"返回");close.setContentDescription(close.getText());
        sheet.actions.removeAllViews();
        if(screen.equals("computer"))computer();
        else if(screen.equals("setup"))setup();
        else if(screen.equals("confirm"))confirmation();
        else if(screen.equals("home"))home();
        else options();
        if(!error.isEmpty())copy(error,false);
        if(!result.isEmpty())copy(result,true);
        sheet.prompt(screen.equals("confirm"));
        focus=target;restoreFocus();
    }
    private void home(){
        JSONObject settings=state.optJSONObject("settings");
        if(settings==null){copy("正在读取电视桌面状态",false);return;}
        boolean available=!working&&!state.optBoolean("busy");
        LinearLayout group=ui.listGroup();block(group,8,0);
        JSONArray menu=settings.optJSONArray("menu");
        for(int i=0;menu!=null&&i<menu.length();i++){
            JSONObject entry=menu.optJSONObject(i);
            String id=entry.optString("id"),value=entry.optString("value"),tag="guard-settings-"+id;
            JSONObject action=entry.optJSONObject("action");
            Runnable click=null;
            if(action!=null)click=()->confirm(action,tag);
            else if(entry.has("options"))click=()->go("guard".equals(id)&&localSetup()!=null?"setup":id,"");
            DesktopSettingsRow item=row(group,entry.optString("title"),value,tag,click,click==null||available);
            if("guard".equals(id)){
                String status=state.optJSONObject("guard").optString("state");
                if(!"direct".equals(status)&&!"unconfigured".equals(status))guardStatus(item,value,status);
            }else if("quiet".equals(id)){
                if("已手动验证".equals(value)||"已锁定".equals(value)||"已设为默认".equals(value))
                    item.statusValue(value,"circle-check",UiPalette.STATUS_SUCCESS,0xff146c2e);
                else if("锁定失效".equals(value))item.statusValue(value,"circle-exclamation-point",UiPalette.STATUS_ERROR,0xffb3261e);
                else if("等待验证".equals(value))item.statusValue(value,"circle-exclamation-point",UiPalette.STATUS_WARNING,0xff7a4b00);
            }
            String note=entry.optString("note");
            if(!note.isEmpty()&&!note.equals(error))copy(note,true);
        }
        String reason=settings.optString("reason");
        if(!reason.isEmpty()&&!reason.equals(error)&&!settings.has("guardRepair"))copy(reason,true);
        if(!available)copy("正在更改桌面设置，请稍候。",true);
    }
    private void options(){
        JSONObject settings=state.optJSONObject("settings");
        boolean guardShortcut=shortcut&&"guard".equals(screen);
        if(guardShortcut)sheet.heading.setText("桌面守护");
        if(guardShortcut&&settings==null){copy("正在读取电视桌面状态",false);return;}
        JSONArray menu=settings==null?null:settings.optJSONArray("menu");
        JSONObject entry=null;
        for(int i=0;menu!=null&&i<menu.length();i++)
            if(screen.equals(menu.optJSONObject(i).optString("id")))entry=menu.optJSONObject(i);
        if(entry==null||!guardShortcut&&!entry.has("options")){copy("桌面状态已变化，请返回查看。",false);return;}
        sheet.heading.setText(entry.optString("title"));
        boolean available=!working&&!state.optBoolean("busy");
        LinearLayout group=ui.listGroup();block(group,8,0);
        if("quiet".equals(screen)){
            JSONObject current=settings.optJSONArray("rows").optJSONObject(0);
            row(group,"系统默认桌面",current.optString("name").isEmpty()?current.optString("value"):current.optString("name"),"",null,true);
        }
        if(guardShortcut){
            String status=state.optJSONObject("guard").optString("state");
            DesktopSettingsRow statusRow=row(group,"守护状态",entry.optString("value"),"",null,true);
            guardStatus(statusRow,entry.optString("value"),status);
            JSONObject direct=entry.optJSONObject("action");
            if(direct!=null)row(group,direct.optString("title"),"","guard-option-0",()->confirm(direct,"guard-option-0"),available);
            if(localSetup()!=null)row(group,"设置桌面守护","","guard-enable",()->go("setup","guard-accessibility"),available);
        }
        JSONArray actions=entry.optJSONArray("options");
        for(int i=0;actions!=null&&i<actions.length();i++){
            JSONObject action=actions.optJSONObject(i);String tag="guard-option-"+i;
            row(group,action.optString("title"),"",tag,()->confirm(action,tag),available);
        }
        JSONObject repair="guard".equals(screen)?settings.optJSONObject("guardRepair"):null;
        if(repair!=null){
            row(group,"修复守护","","guard-repair",()->repair(false),available);
            if(repairAttempted&&repair.optBoolean("canRetry")&&repair.optBoolean("accessibilitySettings")&&!repair.optBoolean("accessibilityBound"))
                row(group,"打开无障碍设置","","guard-repair-accessibility",()->repair(true),available);
        }
        String recovery=entry.optString("recovery");
        if(recovery.equals("system"))row(group,"设置 Quiet TV 桌面","","guard-recovery",this::system,available);
        else if(recovery.equals("authorize"))row(group,"去授权","在电视上确认","guard-recovery",this::authorize,available);
        else if(recovery.equals("computer")||repair!=null&&repairAttempted)row(group,"通过电脑设置与恢复","","guard-recovery",this::openComputer,available);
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
    private JSONObject localSetup(){
        JSONObject settings=state.optJSONObject("settings");
        return settings==null?null:settings.optJSONObject("guardSetup");
    }
    private void setup(){
        sheet.heading.setText("设置桌面守护");
        JSONObject setup=localSetup();
        if(setup==null){
            copy("桌面状态已变化，请返回查看。",false);
            return;
        }
        boolean available=!working&&!state.optBoolean("busy");
        boolean allowed=setup.optBoolean("accessibilityAllowed"),bound=setup.optBoolean("accessibilityBound");
        LinearLayout group=ui.listGroup();block(group,8,0);
        row(group,"电视原桌面",setup.optString("label"),"",null,true);
        row(group,"无障碍",bound&&allowed?"已连接":allowed?"等待系统连接":setup.optBoolean("accessibilitySettings")?"待授权":"入口不可用",
                "guard-accessibility",setup.optBoolean("accessibilitySettings")?()->permission("accessibility"):null,available);
        if(setup.optBoolean("notificationSupported"))
            row(group,"通知使用权",setup.optBoolean("notificationAllowed")?"已授权":setup.optBoolean("notificationSettings")?"用于后台恢复":"入口不可用",
                    "guard-notification",setup.optBoolean("notificationSettings")?()->permission("notification"):null,available);
        row(group,working?"正在设置":"启用桌面守护","","guard-enable",()->enable(state.optJSONObject("settings").optJSONObject("firstSetup").optString("revision")),available&&allowed&&bound);
        row(group,"通过电脑继续","","guard-computer",this::openComputer,available);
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
    private void enable(String revision){
        if(working)return;
        working=true;error="";render();
        engine.worker.execute(()->{
            try{
                JSONObject response=engine.manage("setup-guard",revision,()->!destroyed);
                ui.runOnUiThread(()->{working=false;if(!open())return;state=response;screen=shortcut?"guard":"home";focus=shortcut?"guard-option-0":"guard-settings-guard";
                    result="守护已连接。请按实体 HOME 键确认，开机和待机唤醒仍待验证。";render();refresh();});
            }catch(Exception failure){
                ui.runOnUiThread(()->{working=false;if(!open())return;error=DesktopSwitch.message(failure);render();refresh();});
            }
        });
    }
    private void authorize(){
        ManagementAdb.get(ui).requestAuthorization();
        ui.feedback("请在电视上确认系统调试授权。");refresh();
    }
    private void confirm(JSONObject action,String tag){
        parent=screen;confirmation=action;confirmationRevision=action.optString("id").startsWith("setup-")
                ?state.optJSONObject("settings").optJSONObject("firstSetup").optString("revision"):action.optString("revision",state.optString("revision"));confirmationFocus=tag;
        screen="confirm";focus="guard-cancel";error=result="";render();
    }
    private void confirmation(){
        if(confirmation==null){screen="home";home();return;}
        String title=confirmation.optString("title")+"？";
        sheet.heading.setText(title);
        copy(confirmation.optString("explanation"),false);
        sheet.settingsActions(true);LinearLayout line=sheet.actions;action(line,"取消","guard-cancel",this::back,false).setEnabled(!working);
        Button execute=action(line,working?"正在处理":"确认","guard-confirm",this::execute,true);execute.setEnabled(!working);
    }
    private void execute(){
        if(working||confirmation==null)return;working=true;String id=confirmation.optString("id"),revision=confirmationRevision;render();
        engine.worker.execute(()->{String failure="";JSONObject next=null;try{next=engine.manage(id,revision,()->!destroyed);}catch(Exception e){failure=DesktopSwitch.message(e);}
            JSONObject response=next;String problem=failure;ui.runOnUiThread(()->{working=false;if(!open())return;if(response!=null)state=response;awaitingSelection=response!=null&&("setup-system".equals(id)||"setup-system-settings".equals(id));error=problem;result=response==null||DesktopLock.action(id)?"":response.optString("message");screen=shortcut?"guard":"home";focus=problem.isEmpty()?"":confirmationFocus;confirmation=null;render();refresh();if(!problem.isEmpty())ui.error("桌面操作未完成，请查看当前状态");else if(DesktopLock.action(id))ui.feedback(response.optString("message"));else if(!id.startsWith("setup-"))ui.success("桌面设置已更新，请按遥控器 HOME 键试一下");});});
    }
    private void system(){if(!MaintenanceHelpActivity.openHomeSettings(ui,"maintenance.home_settings")){openComputer();return;}result="请在系统设置里选择默认桌面，再按遥控器 HOME 键试一下。";refresh();render();}
    private void computer(){
        LinearLayout transfer=ui.row();transfer.setGravity(Gravity.CENTER_VERTICAL);transfer.setPadding(p(17.92f),p(17.92f),p(17.92f),p(17.92f));transfer.setBackgroundDrawable(ui.surface(UiPalette.CONTROL,UiPalette.CONTROL,UiPalette.EDGE,9.6f));block(transfer,14.08f,0);
        ImageView qr=new QrCodeView(ui,ui.unit);qr.setContentDescription("电脑配置与恢复说明二维码");qr.setScaleType(ImageView.ScaleType.FIT_CENTER);qr.setPadding(p(5.12f),p(5.12f),p(5.12f),p(5.12f));
        try{com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(MaintenanceHelpActivity.INSTALL_PAGE,com.google.zxing.BarcodeFormat.QR_CODE,384,384,java.util.Collections.singletonMap(com.google.zxing.EncodeHintType.MARGIN,2));int[] pixels=new int[384*384];for(int y=0;y<384;y++)for(int x=0;x<384;x++)pixels[y*384+x]=matrix.get(x,y)?0xff000000:0xffffffff;guide=android.graphics.Bitmap.createBitmap(pixels,384,384,android.graphics.Bitmap.Config.ARGB_8888);qr.setImageBitmap(guide);}catch(com.google.zxing.WriterException unavailable){qr.setContentDescription("电脑说明二维码不可用，请打开网址");}
        transfer.addView(qr,new LinearLayout.LayoutParams(p(184),p(184)));LinearLayout copy=ui.column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=p(24);transfer.addView(copy,cp);
        TextView title=text(DesktopTakeoverStatus.read(ui).code.equals("repair")?"通过电脑检查与修复":"通过电脑设置与恢复",19.2f,26.88f,UiPalette.TEXT);QuickControlPreviewView.weight(title,500);copy.addView(title);
        TextView note=text("扫码查看说明，在电脑上将请求复制给 AI 助手。",14.72f,25.024f,UiPalette.SECONDARY);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=np.bottomMargin=p(14.72f);copy.addView(note,np);
        TextView link=text("beatsad.github.io/quiet-tv/",18.688f,26.1632f,UiPalette.TEXT);link.setPaintFlags(link.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);copy.addView(link);
    }

    void resume(){if(open())start();}
    void pause(){stop();}
    private void back(){
        if(!canGoBack())return;
        if(screen.equals("home")||shortcut&&screen.equals("guard")){
            sheet.dialog.dismiss();
        }else if(screen.equals("confirm"))go(parent,confirmationFocus);
        else if(screen.equals("computer"))go(parent,parent.equals("setup")?"guard-computer":"guard-recovery");
        else if(shortcut&&screen.equals("setup"))go("guard","guard-enable");
        else go("home","guard-settings-"+(screen.equals("setup")?"guard":screen));
    }
    void save(Bundle saved){if(!open())return;Bundle value=new Bundle();value.putString("screen",screen.equals("confirm")?parent:screen);value.putString("parent",parent);value.putString("focus",focus);value.putBoolean("shortcut",shortcut);saved.putBundle("desktop-guard",value);}
    private void readState(Bundle saved){Bundle value=saved.getBundle("desktop-guard");if(value==null)return;screen=value.getString("screen","home");parent=value.getString("parent","home");focus=value.getString("focus","");shortcut=value.getBoolean("shortcut");}
    void restore(Bundle saved){if(saved==null||!saved.containsKey("desktop-guard"))return;readState(saved);create();}
    private void releaseGuide(){if(guide!=null){guide.recycle();guide=null;}}
    void destroy(){destroyed=true;stop();if(sheet!=null){sheet.dialog.setOnDismissListener(null);sheet.dialog.dismiss();}sheet=null;releaseGuide();}
}
