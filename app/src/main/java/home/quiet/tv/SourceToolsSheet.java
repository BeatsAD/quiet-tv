package home.quiet.tv;

import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

/** Single source tool over the existing discovery, dispatch, confirmation and recovery engine. */
final class SourceToolsSheet {
    private static final String SEARCH_RETRY="source-search-retry";
    private static final String CANDIDATE_TAG="source-candidate-";
    private static final int SOURCE_COLUMNS=3;
    private interface Write {void run()throws Exception;}
    private final ManagementUi ui;
    private final Runnable closed;
    private final SourcePairing pairing;
    private final BootAppStore boot;
    private final DesktopSettingsStore desktop;
    private final DiagnosticExportUi diagnostics;
    private final InputEntryTask inputWork=new InputEntryTask();
    private final Handler main=new Handler(Looper.getMainLooper());
    private ManagementUi.Sheet sheet;
    private View origin;
    private Button close;
    private TextView progress;
    private JSONObject snapshot=new JSONObject();
    private String screen="home",focus="source-target",error="",candidateId="",groupKey="",request="",port="",lastKey="",expectedTarget="",expectedStartup="",pendingWrite="",dismissedPending="",searchParent="home",logsParent="diagnostics";
    private String defaultSearchId="",resultParent="test";
    private boolean active,destroyed,busy,raw,defaults,enableAfterTest,calibratingSaved,focusFirstSearchResult,diagnosticTest;
    private final Runnable poll=new Runnable(){public void run(){if(!open()||!active)return;refresh();main.postDelayed(this,400);}};
    SourceToolsSheet(ManagementUi ui,Runnable closed){this.ui=ui;this.closed=closed;pairing=SourcePairing.get(ui);boot=new BootAppStore(ui);desktop=new DesktopSettingsStore(ui);diagnostics=new DiagnosticExportUi(ui);}
    private boolean open(){return !destroyed&&sheet!=null;}
    private int p(float value){return ui.px(value*.75f);}
    private TextView text(String value,float size,float line,int color){TextView view=ui.label(value,12);QuickControlPreviewView.type(view,size,line,ui.unit,color);return view;}
    private void block(View view,float top,float bottom){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);int previous=sheet.body.getChildCount()==0?0:((LinearLayout.LayoutParams)sheet.body.getChildAt(sheet.body.getChildCount()-1).getLayoutParams()).bottomMargin;lp.topMargin=Math.max(0,p(top)-previous);lp.bottomMargin=p(bottom);sheet.body.addView(view,lp);}
    private void copy(String value,boolean muted){block(text(value,muted?14.464f:17.28f,muted?23.8656f:29.376f,UiPalette.SECONDARY),muted?10.24f:17.28f,muted?19.2f:17.28f);}
    private void heading(String value){TextView view=text(value,17.28f,25.92f,UiPalette.SECONDARY);QuickControlPreviewView.weight(view,500);block(view,0,10.24f);}
    private void identify(View view,String tag){view.setTag(tag);view.setId(androidx.core.view.ViewCompat.generateViewId());view.setFocusableInTouchMode(true);view.setOnFocusChangeListener((v,on)->{if(on)focus=tag;});}
    private Button button(String title,String tag,Runnable action,boolean primary){Button view=ui.button(title,()->{if(!busy)action.run();});identify(view,tag);view.setEnabled(!busy);view.setAlpha(1f);view.setTextColor(SettingsFocusDrawable.textColors(primary&&!(ui instanceof AppManagementActivity)?UiPalette.INK:UiPalette.TEXT));view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.712f*ui.unit);view.setPadding(p(17.28f),p(9.6f),p(17.28f),p(9.6f));view.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,21.12f,primary?(ui instanceof AppManagementActivity?UiPalette.SELECTED:0xe6ffffff):UiPalette.CONTROL,false,primary?0x4dffffff:UiPalette.EDGE).outlineOnFocus());return view;}
    private LinearLayout actions(){LinearLayout view=ui.row();view.setGravity(Gravity.END);view.setClipChildren(false);view.setClipToPadding(false);block(view,24,0);view.getLayoutParams().height=p(46.08f);return view;}
    private Button action(LinearLayout parent,String title,String tag,Runnable operation,boolean primary){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-1);if(parent.getChildCount()>0)lp.leftMargin=p(8);Button view=button(title,tag,operation,primary);parent.addView(view,lp);return view;}
    private Button option(String title,String tag,Runnable operation,boolean primary){Button view=button(title,tag,operation,primary);view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14.4f*ui.unit);view.setMinimumHeight(p(52.48f));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=p(9.6f);sheet.body.addView(view,lp);return view;}
    private LinearLayout group(String title){if(!title.isEmpty())heading(title);LinearLayout group=ui.listGroup();group.setBackgroundDrawable(ui.surface(UiPalette.CONTROL,UiPalette.CONTROL,UiPalette.EDGE,15));block(group,0,16);return group;}
    private DesktopSettingsRow row(LinearLayout group,String title,String value,String tag,Runnable operation,boolean enabled){DesktopSettingsRow row=new DesktopSettingsRow(ui,title,"",false);row.hideIcon();row.setTag(tag);row.value(value);row.tail("arrow");row.available(enabled&&!busy);row.setAlpha(1f);row.textSizes(13.92f,11.52f);identify(row,tag);row.setOnClickListener(v->{if(!busy)operation.run();});group.addView(row,new LinearLayout.LayoutParams(-1,p(screen.equals("more")?50:59.629f)));return row;}
    private void save(Write write){try{write.run();error="";render();}catch(Exception failure){fail(failure.getMessage());}}
    private void fail(String value){error=value==null||value.isEmpty()?"信号源操作未完成，请重试":value;busy=false;render();ui.error("信号源操作未完成");}
    void show(){if(open())return;screen=searchParent="home";resultParent="test";focus="source-target";error=port=request=candidateId=groupKey=lastKey=pendingWrite=dismissedPending=defaultSearchId="";raw=enableAfterTest=busy=calibratingSaved=focusFirstSearchResult=diagnosticTest=false;active=true;create();}
    private void create(){
        origin=ui.getCurrentFocus();sheet=ui.new Sheet("信号源配置");ManagementUi.Sheet own=sheet;close=sheet.settingsLayout("关闭",this::back);identify(close,"sheet-close");sheet.settingsActions(false);
        sheet.dialog.setOnKeyListener((dialog,key,event)->{
            if(key!=KeyEvent.KEYCODE_BACK&&key!=KeyEvent.KEYCODE_ESCAPE)return false;
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())back(true);
            return true;
        });
        sheet.dialog.setOnDismissListener(dialog->{if(sheet!=own)return;stopUi();sheet=null;if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();closed.run();});
        try{snapshot=pairing.snapshot();}catch(Exception failure){error="无法读取当前信号源状态";}render();String target=focus;sheet.show(null);focus=target;restoreFocus();resume();
    }
    private void restoreFocus(){if(!open())return;String target=focus;sheet.body.post(()->{if(!open())return;View view=sheet.box.findViewWithTag(target);if(view==null||!view.isEnabled()||!view.isShown())view=close;view.requestFocusFromTouch();android.graphics.Rect rect=new android.graphics.Rect();view.getDrawingRect(rect);view.requestRectangleOnScreen(rect,false);});}
    private void go(String next,String target){
        cancelDefaultSearch();
        OperationFeedback.get(ui).hide();if(next.equals("logs"))logsParent=screen;if(next.equals("home"))calibratingSaved=false;diagnostics.hide();screen=next;focus=target;error="";render();
    }
    private void render(){
        if(!open())return;String navigation=screen.equals("home")?"关闭":"返回";close.setText(navigation);close.setContentDescription(navigation);close.setNextFocusDownId(View.NO_ID);sheet.actions.removeAllViews();
        boolean compactHome=screen.equals("home")&&!testResultReady()&&!savedTestReady();
        sheet.contentSize(448,compactHome?284:screen.equals("more")?228:screen.equals("search")?340:440);if(screen.equals("logs")){sheet.prompt(false);diagnostics.show(sheet,DiagnosticExportUi.Page.INPUTS);return;}
        String target=focus;sheet.heading.setText(screen.equals("more")?"更多设置":screen.equals("search")?"选择默认信号源":screen.equals("restore-options")?"恢复信号源配置":screen.equals("diagnostics")?"诊断与反馈":screen.equals("methods")?"测试方式":screen.equals("calibrate")&&calibratingSaved?"校正端口名称":"信号源配置");sheet.body.removeAllViews();progress=null;sheet.settingsActions(false);
        if(screen.equals("home"))home();else if(screen.equals("more"))more();else if(screen.equals("restore-options"))restoreOptions();else if(screen.equals("search"))target=searchBody(target);else if(screen.equals("methods"))methods();else if(screen.equals("test"))testBody();else if(screen.equals("calibrate"))calibration(false);else if(screen.equals("diagnostics"))diagnosticsBody();else if(screen.equals("observe"))observationStart();else if(screen.equals("observing"))observing();else if(screen.equals("observed"))observed();else if(screen.equals("observe-port"))calibration(true);else if(screen.equals("finishing"))copy("正在保存记录…",true);else if(screen.equals("restore"))restoreBody();
        if(busy)copy("正在处理…",true);if(!error.isEmpty()){TextView problem=text(error,15.36f,23.04f,UiPalette.TEXT);problem.setPadding(p(17.92f),p(12.8f),p(17.92f),p(12.8f));problem.setBackgroundDrawable(ui.surface(0x1affffff,0x1affffff,UiPalette.EDGE_STRONG,6.72f));block(problem,16,0);}if(!defaultSearchId.isEmpty())showDefaultSearchProgress();
        sheet.prompt(screen.equals("restore"));
        focus=target;restoreFocus();
    }
    private void home(){
        SourcePairingStore sources=new SourcePairingStore(ui);LinearLayout group=group("");
        boolean idle=!pairing.blocksExternalInput(),hasTarget=!boot.watchTarget().isEmpty();
        row(group,"默认信号源",hasTarget?boot.watchLabel():sources.entry()==null?"请选择":"原厂信号源菜单","source-target",()->searchFrom("home"),idle);
        DesktopSettingsRow visible=row(group,"在桌面显示「看电视」","","source-visible",()->save(()->{
            desktop.showWatchTv(!desktop.showWatchTv());
            PhoneSettingsSession.get(ui).configurationChanged();
        }),true);
        visible.checked(desktop.showWatchTv());
        DesktopSettingsRow auto=row(group,"开机自动进入","","source-boot",this::toggleBoot,hasTarget&&idle);auto.checked(boot.hdmiBoot());
        if(hasTarget&&!boot.hdmiBoot()&&!boot.target().isEmpty())auto.description("开启后将替换当前应用自启");
        if(testResultReady())testResult();
        else if(savedTestReady())savedTestResult(idle);
        Button more=button("更多设置","source-more",()->go("more","source-research"),false);more.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);more.setPadding(p(6.4f),0,p(6.4f),0);more.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,6.72f,android.graphics.Color.TRANSPARENT,false,android.graphics.Color.TRANSPARENT));block(more,0,0);more.getLayoutParams().height=p(36);
    }
    private void more(){
        LinearLayout group=group("");android.graphics.drawable.GradientDrawable divider=new android.graphics.drawable.GradientDrawable();divider.setColor(UiPalette.EDGE);divider.setSize(1,ui.px(.5f));group.setDividerDrawable(divider);group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        row(group,"重新检测信号源","","source-research",()->searchFrom("more"),true);
        row(group,"校正端口名称",boot.watchTarget().isEmpty()?"":boot.watchLabel(),"source-calibration",this::calibrateSaved,!boot.watchTarget().isEmpty());
        row(group,"诊断与反馈","","source-diagnostics",()->go("diagnostics","source-observe"),true);
        row(group,"恢复信号源配置","","source-restore",()->go("restore-options","source-previous"),true);
    }
    private void calibrateSaved(){searchParent="more";expectedTarget=boot.watchTarget();calibratingSaved=true;search();}
    private void restoreOptions(){
        SourcePairingStore sources=new SourcePairingStore(ui);LinearLayout group=group("");
        row(group,"恢复上次配对前配置","","source-previous",()->{defaults=false;go("restore","source-restore-cancel");},sources.previous().has("fingerprint"));
        row(group,"恢复配对默认设置","","source-defaults",()->{defaults=true;go("restore","source-restore-cancel");},true);
    }
    private void searchFrom(String parent){searchParent=parent;calibratingSaved=false;search();}
    private void search(){search("search");}
    private void searchMethods(){search("methods");}
    private void search(String destination){
        if(!defaultSearchId.isEmpty())return;
        try{
            pairing.cancelSearchFromUi();
            String id=pairing.search("tv");
            lastKey="";
            if(destination.equals("search")&&!calibratingSaved){
                // Keep the existing sheet measured and focused until the full result is ready.
                defaultSearchId=id;
                showDefaultSearchProgress();
                refresh();
                return;
            }
            snapshot=pairing.snapshot();
            focusFirstSearchResult=destination.equals("search");
            go(destination,focusFirstSearchResult?"sheet-close":"source-method-back");
            refresh();
        }catch(Exception occupied){fail(occupied.getMessage());}
    }
    private void showDefaultSearchProgress(){
        String tag=screen.equals("home")?"source-target":screen.equals("more")?"source-research":SEARCH_RETRY;
        View entry=sheet.body.findViewWithTag(tag);
        if(entry instanceof DesktopSettingsRow)((DesktopSettingsRow)entry).value("正在检测…");
        if(entry instanceof Button)((Button)entry).setText("正在检测…");
    }
    private void cancelDefaultSearch(){
        if(defaultSearchId.isEmpty())return;
        defaultSearchId="";
        pairing.cancelSearchFromUi();
    }
    private boolean updateDefaultSearch(JSONObject value){
        if(defaultSearchId.isEmpty())return false;
        if(!defaultSearchId.equals(value.optString("searchId"))||!"tv".equals(value.optString("owner"))){
            defaultSearchId="";
            fail("信号源检测已变化，请重新选择");
        }else if(!"SEARCHING".equals(value.optString("searchState"))){
            defaultSearchId="";
            snapshot=value;
            focusFirstSearchResult=true;
            go("search","sheet-close");
        }
        return true;
    }
    static String emptySourceHint(JSONObject channels){
        if(channels!=null)for(String key:new String[]{"standard","vendor","panels"}){
            JSONObject item=channels.optJSONObject(key);
            if(item!=null&&"RESTRICTED".equals(item.optString("state")))
                return "系统限制第三方访问信号源，可使用遥控器信号源键，或在诊断与反馈中辅助识别";
        }
        return "当前固件未开放可用信号源接口，可使用遥控器信号源键，或在诊断与反馈中辅助识别";
    }
    private String searchBody(String target){
        String state=snapshot.optString("searchState");
        boolean searching=state.equals("SEARCHING");
        if(searching){
            progress=text(snapshot.optString("stage","正在读取电视输入"),17.28f,29.376f,UiPalette.SECONDARY);
            block(progress,10.24f,19.2f);
        }
        LinkedHashMap<String,SourceSearch.Candidate> groups=new LinkedHashMap<>();
        String savedHdmi=boot.watchTarget();
        HdmiTarget saved=HdmiTarget.decode(savedHdmi);
        for(SourceSearch.Candidate item:pairing.candidates())if(item.canSetDefault(!savedHdmi.isEmpty())){
            if(!groups.containsKey(item.key)||saved!=null&&saved.matches(item.target))groups.put(item.key,item);
        }
        List<Button> cards=sourceGrid(new ArrayList<>(groups.values()),saved,!searching&&!busy);
        boolean retry=!searching&&(groups.isEmpty()||state.equals("FAILED")||state.equals("TIMEOUT"));
        String searchError=snapshot.optString("error");
        if(state.equals("TIMEOUT"))copy(snapshot.optString("stage","搜索超时"),true);
        if(!searchError.isEmpty())copy(searchError,true);
        else if(!searching&&groups.isEmpty()&&!state.equals("TIMEOUT")){
            sheet.emptyListMessage("暂未找到可配置的信号源。");
            copy(emptySourceHint(snapshot.optJSONObject("channels")),true);
        }
        Button diagnosticsButton=null,retryButton=null;
        if(retry){
            LinearLayout bar=actions();
            if(groups.isEmpty())diagnosticsButton=action(bar,"诊断与反馈","source-search-diagnostics",()->go("diagnostics","source-observe"),false);
            retryButton=action(bar,"重新检测",SEARCH_RETRY,this::search,groups.isEmpty());
        }

        if(searching||busy)return target;
        wireSourceGrid(cards,diagnosticsButton,retryButton);
        boolean initial=focusFirstSearchResult&&target.equals("sheet-close");
        focusFirstSearchResult=false;
        if(!initial&&sheet.box.findViewWithTag(target)!=null)return target;
        if(!groups.isEmpty())return CANDIDATE_TAG+groups.keySet().iterator().next();
        return retry?SEARCH_RETRY:"sheet-close";
    }
    private List<Button> sourceGrid(List<SourceSearch.Candidate> items,HdmiTarget saved,boolean enabled){
        List<Button> cards=new ArrayList<>();
        for(int start=0;start<items.size();start+=SOURCE_COLUMNS){
            LinearLayout gridRow=ui.row();
            gridRow.setClipChildren(false);gridRow.setClipToPadding(false);
            block(gridRow,start==0?0:8,0);
            for(int column=0;column<SOURCE_COLUMNS;column++){
                int index=start+column;
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,p(76),1);
                if(column>0)params.leftMargin=p(8);
                if(index>=items.size()){gridRow.addView(new View(ui),params);continue;}
                SourceSearch.Candidate item=items.get(index);
                boolean current=saved!=null&&saved.matches(item.target);
                String status=current?"当前默认":item.connection==0?"已连接":item.connection==1?"待机":item.connection==2?"未连接":"";
                Button card=button(item.label,CANDIDATE_TAG+item.key,()->select(item),false);
                card.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13.92f*ui.unit);
                card.setGravity(Gravity.CENTER);
                card.setPadding(p(9.6f),p(6.4f),p(9.6f),p(6.4f));
                card.setSingleLine(false);
                card.setMaxLines(status.isEmpty()?1:2);
                card.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if(!status.isEmpty()){
                    android.text.SpannableString label=new android.text.SpannableString(item.label+"\n"+status);
                    label.setSpan(new android.text.style.RelativeSizeSpan(.8f),item.label.length()+1,label.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    card.setText(label);
                    card.setContentDescription(item.label+"  "+status);
                }
                card.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,14.4f,UiPalette.CONTROL,false,current?UiPalette.EDGE_STRONG:UiPalette.EDGE).outlineOnFocus());
                card.setEnabled(enabled);card.setFocusableInTouchMode(enabled);card.setFocusable(enabled);
                gridRow.addView(card,params);cards.add(card);
            }
        }
        return cards;
    }
    private void wireSourceGrid(List<Button> cards,Button diagnosticsButton,Button retry){
        if(cards.isEmpty()){
            if(retry!=null){
                close.setNextFocusDownId(retry.getId());retry.setNextFocusUpId(close.getId());
                if(diagnosticsButton!=null){
                    diagnosticsButton.setNextFocusUpId(close.getId());
                    diagnosticsButton.setNextFocusRightId(retry.getId());
                    retry.setNextFocusLeftId(diagnosticsButton.getId());
                }
            }
            return;
        }
        int last=cards.size()-1;
        close.setNextFocusDownId(cards.get(0).getId());
        if(retry!=null)retry.setNextFocusUpId(cards.get(last).getId());
        for(int i=0;i<=last;i++){
            Button card=cards.get(i);
            int rowStart=i-i%SOURCE_COLUMNS;
            int rowEnd=Math.min(rowStart+SOURCE_COLUMNS-1,last);
            card.setNextFocusLeftId(cards.get(Math.max(rowStart,i-1)).getId());
            card.setNextFocusRightId(cards.get(Math.min(rowEnd,i+1)).getId());
            card.setNextFocusUpId(i<SOURCE_COLUMNS?close.getId():cards.get(i-SOURCE_COLUMNS).getId());
            card.setNextFocusDownId(rowEnd<last?cards.get(Math.min(last,i+SOURCE_COLUMNS)).getId():retry==null?card.getId():retry.getId());
        }
    }
    private void select(SourceSearch.Candidate item){
        if(!defaultSearchId.isEmpty())return;
        try{
            pairing.selectDefault("tv",item.id,snapshot.getString("revision"));
            diagnosticTest=false;groupKey=item.key;request="";
            pendingWrite="default";busy=true;error="";render();
        }catch(Exception failure){fail(failure.getMessage());}
    }
    private void methods(){
        boolean searching=snapshot.optString("searchState").equals("SEARCHING");
        List<SourceSearch.Candidate> items=pairing.candidates();
        if(searching)copy(snapshot.optString("stage","正在读取电视输入"),true);
        else if(items.isEmpty())sheet.emptyListMessage("暂未找到可测试的调用方式。");
        else for(SourceSearch.Candidate item:items)option(item.label+"  "+item.methodLabel(),"source-method-"+item.id,()->{
            diagnosticTest=true;groupKey=item.key;candidateId=item.id;request="";
            go("test","source-test-start");
        },false);
        LinearLayout actions=actions();
        if(!searching&&items.isEmpty())action(actions,"重新检测","source-method-retry",this::searchMethods,true);
        action(actions,"返回","source-method-back",this::back,false);
    }
    private SourceSearch.Candidate candidate(){return pairing.candidate(candidateId);}
    private void returnFromTest(){if(diagnosticTest)go("methods","source-method-"+candidateId);else go("search",CANDIDATE_TAG+groupKey);}
    private boolean testResultReady(){
        JSONObject test=snapshot.optJSONObject("test");
        return test!=null&&"tv".equals(snapshot.optString("owner"))&&request.equals(test.optString("request"))
            &&"DISPATCHED_UNVERIFIED".equals(test.optString("state"));
    }
    private void testBody(){
        if(testResultReady()){testResult();return;}
        SourceSearch.Candidate item=candidate();
        if(item==null){copy("入口已变化，请返回选择信号源。",true);return;}
        heading(item.label);copy("试切后按 HOME 返回确认。",false);
        LinearLayout actions=actions();
        action(actions,"返回","source-test-back",this::back,false);
        Button start=action(actions,diagnosticTest?"开始测试":"试切","source-test-start",()->requestTest(""),true);
        start.setEnabled(!busy&&!pairing.blocksExternalInput());
    }
    private void requestTest(String label){SourceSearch.Candidate item=candidate();if(item==null){fail("入口已变化，请重新搜索");return;}try{request=pairing.request("tv",item.id,item.scope,pairing.snapshot().getString("revision"),label);calibratingSaved=false;screen="test";error="";ui.feedback("观看后按 HOME 返回，再进入信号源配置确认实际端口、画面和声音");}catch(Exception failure){fail(failure.getMessage());}}
    private void testResult(){
        SourceSearch.Candidate item=candidate();
        if(item==null){copy("测试入口已变化，请重新检测信号源。",true);return;}
        LinearLayout result=group("试切结果  "+item.label);
        String normal=item.panel!=null?"正常打开原厂菜单":"端口、画面和声音正常";
        String saved=item.panel!=null?"保存入口":item.target!=null?"设为默认":"记录结果";
        row(result,normal,saved,"source-confirm",()->accept(true),true).tail("");
        if(item.target!=null)row(result,"进入了其他端口","","source-calibrate",()->{
            resultParent=screen;port="";go("calibrate","source-port");
        },true);
        row(result,item.panel!=null?"未打开菜单":"未打开或画面声音异常","","source-reject",()->accept(false),true).tail("");
        row(result,"暂不确定","","source-uncertain",()->{cancelOwn();request="";go("home","source-target");},true).tail("");
    }
    private void accept(boolean worked){if(busy)return;try{pairing.confirm("tv",request,worked,candidate()!=null&&candidate().panel==null,"user",worked?"用户确认实际端口、画面和声音正常":"用户报告入口或画面声音异常");if(!worked)trialFailed("试切未通过，原有配置已保留");else{pendingWrite="confirm";busy=true;render();}}catch(Exception failure){fail(failure.getMessage());}}
    private void trialFailed(String message){
        enableAfterTest=false;request="";
        if(screen.equals("home")){focus="source-target";fail(message);return;}
        SourceSearch.Candidate next=diagnosticTest?null:pairing.trialCandidate(groupKey,candidateId);
        if(next==null)returnFromTest();
        else{candidateId=next.id;go("test","source-test-start");}
        fail(message);
    }
    private void calibration(boolean observation){copy(observation?"按电视插口标识填写实际编号。记录结果后仍需测试 Quiet TV 的调用方式。":"按电视插口标识填写实际编号，再次测试。",false);TextView label=text("实际 HDMI 编号",16.64f,24.96f,UiPalette.SECONDARY);block(label,12.8f,6.4f);EditText input=ui.input(port,"实际 HDMI 编号");identify(input,"source-port");input.setInputType(InputType.TYPE_CLASS_NUMBER);input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){port=s.toString();}public void afterTextChanged(android.text.Editable value){}});block(input,0,0);LinearLayout actions=actions();action(actions,"返回","source-port-back",this::back,false);Button confirm=action(actions,observation?"确认并结束记录":"重新测试","source-port-confirm",()->{try{int number=Integer.parseInt(port.trim());if(number<1||number>32)throw new NumberFormatException();if(observation)finishObservation("hdmi",number,true);else{cancelOwn();requestTest("HDMI "+number);}}catch(NumberFormatException invalid){fail("请输入 1–32 的实际 HDMI 编号");}},true);if(observation&&!observationActive()){confirm.setEnabled(false);confirm.setAlpha(.32f);copy("记录已结束，编号已保留，请返回配对重新记录。",true);}}
    private void diagnosticsBody(){LinearLayout group=group("检测结果");JSONObject channels=snapshot.optJSONObject("channels");for(String key:new String[]{"standard","vendor","panels","adb"}){JSONObject value=channels==null?null:channels.optJSONObject(key);String state=value==null?"":value.optString("state");String reason=value==null?"本次尚未完成":state.equals("READ")||state.equals("READY")?"已读取":state.equals("EMPTY")?"没有返回输入":state.equals("FILTERED")?"输入已隐藏或合并":state.equals("RESTRICTED")?"系统限制访问":state.equals("UNSUPPORTED")||state.equals("UNAVAILABLE")?"当前系统未提供此接口":state.equals("ADB_UNAVAILABLE")?"本机调试连接不可用":state.equals("TIMEOUT")?"读取超时":state.equals("DISABLED")?"相关组件已停用":"读取未完成";if(key.equals("vendor")&&value!=null&&value.optBoolean("sdkUnavailable")&&value.optInt("count")==0)reason="未找到可读取的厂商端口协议";row(group,key.equals("standard")?"标准输入":key.equals("vendor")?"厂商端口":key.equals("panels")?"原厂菜单":"调试读取",reason,"source-quality-"+key,()->{},false);}
        LinearLayout tools=group("");
        row(tools,"测试方式","","source-methods",this::searchMethods,true);
        row(tools,"辅助识别","","source-observe",()->go("observe","source-observe-start"),true);
        LinearLayout actions=actions();action(actions,"信号源诊断包","source-diagnostics",()->go("logs","diagnostic-retry"),false);if(!InputAdb.connected())action(actions,"检查本机连接","source-adb",()->{sheet.dialog.dismiss();ui.selectManagementPage(SettingsPages.APPS);},false);action(actions,"返回","source-quality-back",this::back,false);
    }
    private void observationStart(){heading("辅助识别");copy("开启记录后，用原遥控器打开信号源并选择正常播放的端口，返回结束。",true);DesktopSettingsRow rawRow=row(sheet.body,"附加相关原始系统片段","","source-raw",()->{raw=!raw;render();},true);rawRow.checked(raw);copy("原始片段可能含私人信息，导出前请检查。",true);LinearLayout controls=ui.row();controls.setClipChildren(false);block(controls,0,0);controls.getLayoutParams().height=p(46.08f);controls.addView(button("开始记录","source-observe-start",()->{try{pairing.observe("tv",raw);snapshot=pairing.snapshot();go("observing","source-observe-done");}catch(Exception failure){fail(failure.getMessage());}},true),new LinearLayout.LayoutParams(-2,-1));controls.addView(button("返回","source-observe-back",this::back,false),new LinearLayout.LayoutParams(-2,-1));}
    private void observing(){heading("正在记录原厂操作");copy("请操作原厂信号源，完成后返回此页。",true);progress=text("正在记录…",14.464f,23.8656f,UiPalette.SECONDARY);block(progress,0,19.2f);LinearLayout actions=actions();action(actions,"停止记录","source-observe-stop",()->{cancelOwn();go("finishing","sheet-close");},false);action(actions,"已完成，结束并分析","source-observe-done",()->go("observed","source-observed-menu"),true);}
    private boolean observationActive(){JSONObject value=snapshot.optJSONObject("observation");return value!=null&&(value.optString("state").equals("RUNNING")||value.optString("state").equals("PREPARING"))&&!value.optBoolean("finalizing");}
    private void observed(){heading("原厂操作结果");copy("记录原厂操作结果后，仍需测试 Quiet TV 的调用方式。",true);boolean running=observationActive();if(!running)copy("记录已结束。可返回重新记录，或导出已有结果。",true);Button menu=option("正常打开信号源菜单","source-observed-menu",()->finishObservation("menu",0,false),false);Button hdmi=option("已进入 HDMI，画面声音正常","source-observed-hdmi",()->{port="";go("observe-port","source-port");},false);Button failed=option("未打开或画面声音异常","source-observed-failed",()->finishObservation("failed",0,false),false);for(Button button:new Button[]{menu,hdmi,failed}){button.setEnabled(running&&!busy);button.setAlpha(1f);}if(InputSourceObservation.hasEvidence(ui))option("信号源诊断包","source-diagnostics",()->go("logs","diagnostic-retry"),false);action(actions(),"返回","source-observe-back",this::back,false);}
    private void finishObservation(String outcome,int number,boolean physical){try{InputSourceObservation.stopWithResult("user",outcome,number,physical);go("finishing","sheet-close");}catch(Exception failure){fail(failure.getMessage());}}
    private void restoreBody(){sheet.heading.setText(defaults?"恢复配对默认设置？":"恢复上次配对前配置？");copy("将恢复入口、端口和配对名称。\n开机不再自动进入 HDMI，其他桌面设置不变。",false);sheet.settingsActions(true);LinearLayout actions=sheet.actions;action(actions,"取消","source-restore-cancel",()->go("restore-options",defaults?"source-defaults":"source-previous"),false);Button confirm=button("恢复","source-restore-confirm",()->{try{pairing.restore("tv",pairing.snapshot().getString("revision"),defaults);pendingWrite="restore";busy=true;lastKey="";render();}catch(Exception failure){fail(failure.getMessage());}},true);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-1);cp.leftMargin=p(8);actions.addView(confirm,cp);}
    private void toggleBoot(){
        if(boot.hdmiBoot()){save(()->boot.hdmiBoot(false));return;}
        if(!boot.tested()){
            if(savedTestReady()){
                expectedStartup=boot.target();enableAfterTest=true;
                focus="source-saved-later";render();
            }else testBootInput();
            return;
        }
        String target=boot.watchTarget(),startup=boot.target();
        prepareSaved(()->{
            synchronized(BootAppStore.class){
                if(!target.equals(boot.watchTarget())||!startup.equals(boot.target()))
                    throw new IOException("开机目标已变化，请重新选择");
                boot.hdmiBoot(true);
            }
            go("home","source-boot");
        });
    }
    private boolean savedTestReady(){
        String pending=boot.pendingTest();
        return !pending.isEmpty()&&pending.equals(boot.watchTarget())&&!pending.equals(dismissedPending);
    }
    private void checkSavedTest(String pending)throws IOException{
        if(!pending.equals(boot.pendingTest())||!pending.equals(boot.watchTarget()))
            throw new IOException("测试目标已变化，请重新测试");
    }
    private void savedTestResult(boolean enabled){
        String pending=boot.pendingTest();
        LinearLayout result=group("开机信号源试切  "+boot.watchLabel());
        row(result,"端口、画面和声音正常",enableAfterTest?"开启自动进入":"","source-saved-confirm",()->prepareSaved(()->{
            synchronized(BootAppStore.class){
                checkSavedTest(pending);
                if(enableAfterTest&&!expectedStartup.equals(boot.target()))throw new IOException("开机目标已变化，请重新设置");
                boot.confirmTest(true);
                if(enableAfterTest)boot.hdmiBoot(true);
            }
            enableAfterTest=false;go("home","source-boot");
        }),enabled).tail("");
        row(result,"画面或声音异常","","source-saved-reject",()->save(()->{
            synchronized(BootAppStore.class){checkSavedTest(pending);boot.confirmTest(false);}
            enableAfterTest=false;go("home","source-boot");
        }),enabled).tail("");
        row(result,"稍后确认","","source-saved-later",()->{
            dismissedPending=pending;enableAfterTest=false;go("home","source-boot");
        },enabled).tail("");
    }
    private void prepareSaved(Write ready){if(busy)return;String target=boot.watchTarget();busy=true;render();inputWork.submit(()->{HdmiTarget input=HdmiTarget.decode(target);return input==null?null:input.prepare(ui.getApplicationContext());},(launch,failure)->{busy=false;if(!open()||!active)return;if(failure!=null||launch==null||!target.equals(boot.watchTarget())||!launch.current(ui)){fail("信号源或固件已变化，请重新配对");return;}try{prepared=launch;ready.run();}catch(Exception unavailable){fail(unavailable.getMessage());}finally{prepared=null;}});}
    private SavedInputLaunch prepared;
    private void testBootInput(){
        expectedTarget=boot.watchTarget();expectedStartup=boot.target();
        prepareSaved(()->{
            synchronized(BootAppStore.class){
                if(!expectedStartup.equals(boot.target())||boot.tested())throw new IOException("开机设置已变化，请重新设置");
                boot.testDispatched(expectedTarget);
            }
            enableAfterTest=true;dismissedPending="";
            HomeGuardService.bootSourceUserAction(ui,"saved_hdmi");dispatch(prepared);
        });
    }
    private void dispatch(SavedInputLaunch launch){HomeGuardService.savedInputSelected(ui);if(launch.blocking()){busy=true;inputWork.submit(()->launch.dispatch(ui.getApplicationContext()),(opened,failure)->{busy=false;if(open()&&active)finishLaunch(Boolean.TRUE.equals(opened));});}else finishLaunch(launch.dispatch(ui));}
    private void finishLaunch(boolean opened){if(!opened){HomeGuardService.cancelInputTransition();enableAfterTest=false;dismissedPending=boot.pendingTest();try{boot.testDispatched("");}catch(IOException unavailable){fail("信号源未打开，测试记录未清除，请重新核对");return;}fail("信号源暂时无法打开，请使用遥控器信号源键");return;}HomeGuardService.savedInputSelected(ui);if(!boot.pendingTest().isEmpty())ui.feedback("观看后按 HOME 返回，在「信号源配置」核对试切结果");}
    private void refresh(){
        if(!open()||screen.equals("logs"))return;
        if(screen.equals("home")){
            DesktopSettingsRow visible=sheet.body.findViewWithTag("source-visible");
            boolean show=desktop.showWatchTv();
            if(visible!=null&&visible.checked()!=show)visible.checked(show);
        }
        try{
            JSONObject value=pairing.snapshot();if(defaultSearchId.isEmpty())snapshot=value;
            JSONObject test=value.optJSONObject("test"),observation=value.optJSONObject("observation");
            String state=test==null?"":test.optString("state"),observed=observation==null?"":observation.optString("state");
            String key=value.optString("searchId")+value.optString("searchState")+value.optString("stage")+value.optString("error")+value.optBoolean("saving")+state+observed+":"+value.optString("revision")+":"+boot.target()+":"+boot.hdmiBoot()+":"+boot.pendingTest();
            if(updateDefaultSearch(value)){lastKey=key;return;}
            if(calibratingSaved&&screen.equals("search")&&!value.optString("searchState").equals("SEARCHING")){
                HdmiTarget saved=HdmiTarget.decode(expectedTarget);SourceSearch.Candidate selected=null;
                if(expectedTarget.equals(boot.watchTarget())&&saved!=null)for(SourceSearch.Candidate item:pairing.candidates())if(saved.matches(item.target)){selected=item;break;}
                if(selected==null){calibratingSaved=false;go("more","source-calibration");fail("当前信号源已变化，请重新选择默认信号源");}
                else{candidateId=selected.id;groupKey=selected.key;port="";go("calibrate","source-port");}
                lastKey=key;return;
            }
            if(screen.equals("finishing")){if(observation==null||!observation.optBoolean("finalizing"))go("diagnostics","source-diagnostics");lastKey=key;return;}
            if(screen.equals("observing")&&!observed.equals("RUNNING")&&!observed.equals("PREPARING")){if(observation!=null&&observation.optBoolean("finalizing"))go("finishing","sheet-close");else{go("diagnostics","source-observe");fail(observed.equals("prepare_timeout")?"记录准备超时，请检查本机连接后重试":"记录已结束，请重新开始或导出已有结果");}lastKey=key;return;}
            if(pendingWrite.equals("default")&&!value.optBoolean("saving")){
                pendingWrite="";busy=false;
                JSONObject selection=value.optJSONObject("defaultSelection");
                if(selection==null||!"tv".equals(value.optString("owner"))||!groupKey.equals(selection.optString("group")))fail("信号源选择已变化，请重新选择");
                else if("SAVED".equals(selection.optString("state"))){go("home","source-target");ui.success("已设为默认信号源");}
                else fail(value.optString("error"));
                lastKey=key;return;
            }
            if(!pendingWrite.isEmpty()){
                if(value.optBoolean("saving")){if(!busy){busy=true;render();}}
                else{
                    String operation=pendingWrite;pendingWrite="";busy=false;
                    boolean same="tv".equals(value.optString("owner"))&&(!operation.equals("confirm")||test!=null&&request.equals(test.optString("request")));
                    if(!same){enableAfterTest=false;go("home","source-target");fail("上次任务已结束或发生变化，请核对当前信号源配置");}
                    else if(!value.optString("error").isEmpty())fail(value.optString("error"));
                    else if(operation.equals("confirm")&&!state.equals("SAVED"))fail("测试结果未保存，请重新核对");
                    else{enableAfterTest=false;go("home","source-target");ui.success(test!=null&&"observed_input".equals(test.optString("savedKind"))?"已记录试切结果":"信号源配置已保存");}
                }
            }
            else if((screen.equals("home")||screen.equals("test"))&&"tv".equals(value.optString("owner"))&&test!=null&&state.equals("DISPATCHED_UNVERIFIED")
                &&(!request.equals(test.optString("request"))||!key.equals(lastKey))){
                request=test.optString("request");candidateId=test.optString("candidate");SourceSearch.Candidate item=candidate();if(item!=null)groupKey=item.key;
                if(focus.equals("source-test-start")||focus.equals("source-target")||focus.equals("source-boot"))focus="source-uncertain";
                render();
            }
            else if(test!=null&&request.equals(test.optString("request"))&&(screen.equals("home")||screen.equals("test"))
                &&(state.equals("FAILED")||state.equals("CANCELLED")||state.equals("CANCELLED_UNVERIFIED")||state.equals("EXPIRED"))){
                String failure=value.optString("error");trialFailed(failure.isEmpty()?"试切已结束，请重试":failure);
            }
            else if(!key.equals(lastKey)&&(screen.equals("home")||screen.equals("test")||screen.equals("more")||screen.equals("search")||screen.equals("methods")||screen.equals("observing")||screen.equals("observed")||screen.equals("observe-port")))render();
            if(progress!=null&&observation!=null&&screen.equals("observing"))progress.setText((observed.equals("PREPARING")?"正在读取操作前的信息":"剩余 "+((observation.optLong("remainingMs")+999)/1000)+" 秒  已记录 "+observation.optInt("samples")+" 次")+(!observed.equals("RUNNING")&&!observed.equals("PREPARING")?"  记录已结束":""));lastKey=key;
        }catch(Exception failure){cancelDefaultSearch();if(error.isEmpty())fail("读取信号源状态失败，请重新进入");}
    }
    private void cancelOwn(){if(pairing.owner().equals("tv"))pairing.cancel("tv",true);}
    private void back(){back(false);}
    private void back(boolean remote){
        if(!open())return;if(!pendingWrite.isEmpty()){refresh();if(!pendingWrite.isEmpty()){ui.feedback("正在保存，请稍候");return;}}
        if(remote)KeyFeedback.returned(ui);
        inputWork.cancel();busy=false;
        switch(screen){
            case "home":cancelOwn();sheet.dialog.dismiss();return;
            case "more":go("home","source-more");return;
            case "search":pairing.cancelSearchFromUi();defaultSearchId="";calibratingSaved=false;go(searchParent,searchParent.equals("more")?"source-research":"source-target");return;
            case "methods":pairing.cancelSearchFromUi();go("diagnostics","source-methods");return;
            case "test":cancelOwn();request="";enableAfterTest=false;returnFromTest();return;
            case "calibrate":go(calibratingSaved?"more":resultParent,calibratingSaved?"source-calibration":"source-calibrate");return;
            case "diagnostics":go("more","source-diagnostics");return;
            case "logs":go(logsParent,"source-diagnostics");return;
            case "restore-options":go("more","source-restore");return;
            case "restore":go("restore-options",defaults?"source-defaults":"source-previous");return;
            case "observe-port":go("observed","source-observed-hdmi");return;
            case "observe":case "observing":case "observed":case "finishing":cancelOwn();go("diagnostics","source-observe");return;
            default:cancelOwn();enableAfterTest=false;go("home","source-target");
        }
    }
    void resume(){if(!active)dismissedPending=lastKey="";active=true;if(!open())return;diagnostics.resume();main.removeCallbacks(poll);main.post(poll);}
    void pause(){active=false;inputWork.cancel();busy=false;defaultSearchId="";pairing.cancelSearchFromUi();main.removeCallbacks(poll);diagnostics.pause();}
    private void stopUi(){pause();diagnostics.hide();}
    void save(Bundle state){if(!open())return;Bundle value=new Bundle();value.putString("screen",screen);value.putString("focus",focus);value.putString("error",error);value.putString("candidate",candidateId);value.putString("group",groupKey);value.putString("request",request);value.putString("port",port);value.putString("target",expectedTarget);value.putString("startup",expectedStartup);value.putString("write",pendingWrite);value.putString("dismissed",dismissedPending);value.putString("search-parent",searchParent);value.putString("logs-parent",logsParent);value.putString("result-parent",resultParent);value.putBoolean("calibrating-saved",calibratingSaved);value.putBoolean("diagnostic-test",diagnosticTest);value.putBoolean("focus-first-search-result",focusFirstSearchResult);value.putBoolean("raw",raw);value.putBoolean("defaults",defaults);value.putBoolean("enable",enableAfterTest);state.putBundle("source-tools",value);}
    void restore(Bundle state){
        Bundle value=state==null?null:state.getBundle("source-tools");if(value==null)return;
        screen=value.getString("screen","home");focus=value.getString("focus","source-target");error=value.getString("error","");
        candidateId=value.getString("candidate","");groupKey=value.getString("group","");request=value.getString("request","");port=value.getString("port","");
        expectedTarget=value.getString("target","");expectedStartup=value.getString("startup","");pendingWrite=value.getString("write","");dismissedPending=value.getString("dismissed","");
        searchParent=value.getString("search-parent","home");logsParent=value.getString("logs-parent","diagnostics");resultParent=value.getString("result-parent","test");
        if(screen.equals("quality")){screen="diagnostics";focus="source-observe";}
        if(logsParent.equals("quality"))logsParent="diagnostics";
        calibratingSaved=value.getBoolean("calibrating-saved");diagnosticTest=value.getBoolean("diagnostic-test");focusFirstSearchResult=value.getBoolean("focus-first-search-result");
        raw=value.getBoolean("raw");defaults=value.getBoolean("defaults");enableAfterTest=value.getBoolean("enable");
        if(screen.equals("confirm"))screen=diagnosticTest?"test":"home";
        if(screen.equals("boot")||screen.equals("saved-confirm")){screen="home";focus="source-boot";}
        busy=!pendingWrite.isEmpty();active=true;create();
    }
    void destroy(){destroyed=true;stopUi();diagnostics.destroy();inputWork.close();if(sheet!=null){sheet.dialog.setOnDismissListener(null);sheet.dialog.dismiss();sheet=null;}}
}
