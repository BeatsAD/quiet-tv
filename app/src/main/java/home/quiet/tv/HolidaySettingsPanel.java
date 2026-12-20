package home.quiet.tv;

import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Retains the inline rows, including their focus IDs, across phone edits. */
final class HolidaySettingsPanel {
    private final AppManagementActivity ui;
    private final HolidaySettings store;
    private final boolean chinese;
    private final Runnable changed;
    private final DesktopSettingsRow entry,previewRow,builtins,mine;
    private final LinearLayout options;
    private final HolidayPreview preview;
    private HolidaySettings.Snapshot snapshot;
    private HolidaySettings.Occurrence next;
    private ManagementUi.Sheet list,detail,timePicker;
    private boolean personal,home=true;
    private String restoreTag;
    private HolidayOverlay still;
    private String displayed="";

    HolidaySettingsPanel(AppManagementActivity ui,LinearLayout first,boolean chinese,boolean fixedGreeting,Runnable changed){
        this.ui=ui;this.chinese=chinese;this.changed=changed;
        store=new HolidaySettings(ui);
        preview=new HolidayPreview(ui,chinese,fixedGreeting);
        entry=link(first,tr("节日祝福","Holiday greetings"),"holiday-greetings","",()->expand(!expanded()));
        options=ui.column();
        options.setBackgroundDrawable(ui.surface(0x26071729,0x31041020,0x23ffffff,12));
        options.setPadding(ui.px(5),ui.px(4),ui.px(5),ui.px(4));options.setClipChildren(false);
        first.addView(options,new LinearLayout.LayoutParams(-1,-2));
        options.setVisibility(View.GONE);entry.tail("down");
        options.addView(DesktopMedia.notice(ui,"holiday"),new LinearLayout.LayoutParams(-1,ui.px(34)));
        previewRow=link(options,tr("祝福预览","Greeting preview"),"holiday-preview","",this::previewGreetings);
        builtins=link(options,tr("内置节日","Built-in holidays"),"holiday-builtin","",()->showList(false));
        mine=link(options,tr("我的节日","My holidays"),"holiday-mine","",()->showList(true));
        refresh();
    }

    private void previewGreetings(){
        preview.open(previewRow);
    }
    boolean expanded(){return options.getVisibility()==View.VISIBLE;}
    private void expand(boolean open){
        entry.tail(open?"settings-up":"down");
        if(!open&&options.hasFocus())entry.requestFocusFromTouch();
        options.setVisibility(open?View.VISIBLE:View.GONE);
        if(open){DesktopMedia.use(ui,"holiday");previewRow.requestFocusFromTouch();}
        if(open)options.post(()->{
            if(expanded())options.requestRectangleOnScreen(new android.graphics.Rect(0,0,options.getWidth(),options.getHeight()+ui.px(20)),true);
        });
        updateStill();changed.run();
    }
    void collapse(){if(expanded())expand(false);}
    boolean back(){
        if(!expanded()||!options.hasFocus()&&!entry.hasFocus())return false;
        expand(false);return true;
    }

    void desktop(HomePreviewView desktop){
        if(still!=null)still.end();
        still=desktop==null?null:desktop.holidayLayer();displayed="";
        updateStill();
    }
    void home(boolean active){home=active;updateStill();}
    private void updateStill(){
        if(still==null)return;
        String key=home&&expanded()&&next!=null?next.key()+"/"+snapshot.revision:"";
        if(displayed.equals(key))return;
        displayed=key;
        if(key.isEmpty())still.end();
        else still.preview(next.greeting,true,null);
    }
    String hint(){
        if(snapshot==null)return tr("暂不可用","Unavailable");
        return next==null?tr("未安排祝福","No upcoming greetings"):
            tr("下次播放","Next greeting")+"  "+next.name+"  "+schedule(next.date,next.minute);
    }
    void refresh(){
        try{
            HolidaySettings.Snapshot before=snapshot;
            snapshot=store.read();
            next=snapshot.next(LocalDate.now(),chinese);
            entry.value(next==null?tr("未安排","None"):schedule(next.date,next.minute));
            int checked=0,total=0;
            for(HolidayCalendar.Builtin item:HolidayCalendar.Builtin.values())if(snapshot.visible(item)){
                total++;if(snapshot.enabled(item))checked++;
            }
            builtins.value(tr("已选 ","Selected ")+checked+" / "+total);
            mine.value(snapshot.events.isEmpty()?tr("添加","Add"):snapshot.events.size()+tr(" 项",""));
            if(list!=null&&(before==null||before.revision!=snapshot.revision))renderList();
        }catch(IOException error){
            snapshot=null;next=null;entry.value(tr("暂不可用","Unavailable"));
        }
        updateStill();
    }
    private void showList(boolean personal){
        if(list!=null||snapshot==null)return;
        this.personal=personal;
        DesktopSettingsRow origin=personal?mine:builtins;
        list=ui.new Sheet(personal?tr("我的节日","My holidays"):tr("内置节日","Built-in holidays"));
        list.settingsLayout(tr("关闭","Close"),list.dialog::dismiss);
        list.settingsActions(false);list.contentSize(536,448);
        list.dialog.setOnDismissListener(d->{list=null;origin.requestFocusFromTouch();});
        renderList();
        list.show(list.body.findViewWithTag(personal?"add":"minute"));
    }
    private void renderList(){
        View focus=list.dialog.getCurrentFocus();
        Object tag=focus==null?null:focus.getTag();
        LinearLayout body=list.body;
        body.removeAllViews();
        HolidaySettings.Snapshot current=snapshot;
        LocalDate today=LocalDate.now();
        if(personal){
            link(body,tr("新增节日","Add holiday"),"add","",()->edit(current,null));
            List<HolidaySettings.Event> events=new ArrayList<>(current.events);
            events.sort(Comparator.comparing((HolidaySettings.Event e)->!e.enabled)
                .thenComparing(e->current.nextCustomDate(e,today),Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(e->e.minute));
            for(HolidaySettings.Event event:events){
                LocalDate date=current.nextCustomDate(event,today);
                String value=!event.enabled?tr("已停用","Off"):date!=null?schedule(date,event.minute):
                    current.played.contains(event.id+"/"+today)?tr("已播放","Played"):tr("已过期","Expired");
                link(body,event.name,event.id,value,()->edit(current,event));
            }
        }else{
            link(body,tr("播放时间","Play time"),"minute",HolidaySettings.time(current.minute),
                ()->time(list,"minute",current.minute,value->change(current,"minute",value)));
            for(int group=0;group<2;group++){
                ui.gap(body,10);body.addView(ui.muted(group==0?tr("国内","Domestic"):tr("国际","International"),12));
                for(HolidayCalendar.Builtin item:HolidayCalendar.Builtin.values()){
                    if(item.international!=(group==1)||!current.visible(item))continue;
                    boolean enabled=current.enabled(item);
                    DesktopSettingsRow control=toggle(body,item.name(chinese),"builtin-"+item.id,enabled,
                        ()->changeBuiltin(current,item,!enabled,current.southern));
                    String rule=item.description(chinese,current.southern);
                    if(item==HolidayCalendar.Builtin.SMALL_YEAR&&enabled){
                        link(body,tr("小年日期","Little New Year date"),"small-year-date",rule,()->chooseSmallYear(current));
                    }else control.value(rule);
                }
            }
        }
        if(tag!=null&&detail==null){
            View match=body.findViewWithTag(tag);
            if(match==null&&"small-year-date".equals(tag))match=body.findViewWithTag("builtin-small-year");
            if(match!=null)match.requestFocusFromTouch();
        }
    }
    private void changeBuiltin(HolidaySettings.Snapshot current,HolidayCalendar.Builtin item,boolean enabled,boolean southern){
        try{
            JSONObject option=new JSONObject().put("id",item.id).put("enabled",enabled);
            if(item==HolidayCalendar.Builtin.SMALL_YEAR)option.put("southern",southern);
            change(current,"builtin",option);
        }catch(JSONException e){ui.error(tr("节日设置未保存","Holiday settings were not saved"));}
    }
    private void chooseSmallYear(HolidaySettings.Snapshot current){
        if(detail!=null)return;
        HolidayCalendar.Builtin item=HolidayCalendar.Builtin.SMALL_YEAR;
        ManagementUi.Sheet picker=ui.new Sheet(tr("小年日期","Little New Year date"),list);
        detail=picker;
        picker.settingsLayout(tr("取消","Cancel"),picker.dialog::dismiss);
        picker.settingsActions(false);
        View first=null;
        for(boolean southern:new boolean[]{false,true}){
            String label=item.description(chinese,southern);
            Button option=picker.option(label,()->{
                if(southern!=current.southern)changeBuiltin(current,item,true,southern);
                picker.dialog.dismiss();
            });
            if(southern==current.southern){
                option.setSelected(true);
                option.setText(SettingsSelectionMark.label(label,true,ui.unit));
                first=option;
            }
        }
        picker.dialog.setOnDismissListener(d->{
            detail=null;
            if(list==null)return;
            View target=list.body.findViewWithTag("small-year-date");
            if(target==null)target=list.body.findViewWithTag("builtin-small-year");
            if(target!=null)target.requestFocusFromTouch();
        });
        picker.show(first);
    }
    private void edit(HolidaySettings.Snapshot current,HolidaySettings.Event event){
        if(detail!=null)return;
        restoreTag=event==null?"add":event.id;
        ManagementUi.Sheet sheet=ui.new Sheet(event==null?tr("新增节日","Add holiday"):tr("编辑节日","Edit holiday"),list);
        detail=sheet;
        sheet.settingsLayout(tr("取消","Cancel"),sheet.dialog::dismiss);
        sheet.contentSize(560,462);
        sheet.dialog.setOnDismissListener(d->{
            detail=null;
            if(list==null)return;
            View target=list.body.findViewWithTag(restoreTag);
            if(target==null)target=list.body.findViewWithTag("add");
            if(target!=null)target.requestFocusFromTouch();
        });
        HolidayForm form=new HolidayForm(sheet,current,event);
        sheet.show(form.name);
    }

    private final class HolidayForm {
        final String eventId;
        final EditText name,wish,year,month,day;
        final TextView resolved,error;
        final DesktopSettingsRow calendar,repeat,leap,enable,theme,time;
        boolean lunar,annual,leapMonth,enabled;
        HolidayTheme selected;
        int minute;

        HolidayForm(ManagementUi.Sheet sheet,HolidaySettings.Snapshot snapshot,HolidaySettings.Event event){
            eventId=event==null?"":event.id;
            LocalDate now=LocalDate.now();
            lunar=event!=null&&event.lunar;annual=event==null||event.annual;
            leapMonth=event!=null&&event.leap;enabled=event==null||event.enabled;
            selected=event==null?HolidayTheme.BIRTHDAY:event.theme;
            minute=event==null?HolidaySettings.DEFAULT_MINUTE:event.minute;
            sheet.body.addView(ui.muted(tr("节日名称","Holiday name"),12));
            name=edit(sheet.body,tr("节日名称","Holiday name"),event==null?"":event.name,96,false);
            sheet.body.addView(ui.muted(tr("祝福语","Greeting"),12));
            wish=edit(sheet.body,tr("祝福语","Greeting"),event==null?"":event.message,256,false);
            LinearLayout choices=pair(sheet.body);
            calendar=link(half(choices),tr("历法","Calendar"),"form-calendar","",()->{lunar=!lunar;refresh();});
            repeat=link(half(choices),tr("重复","Repeat"),"form-repeat","",()->{annual=!annual;refresh();});
            leap=toggle(sheet.body,tr("闰月","Leap month"),"form-leap",leapMonth,()->{leapMonth=!leapMonth;refresh();});
            LinearLayout when=pair(sheet.body);
            LinearLayout dates=ui.row();half(when).addView(dates);
            year=edit(dates,tr("年","Year"),String.valueOf(event==null||event.annual?now.getYear():event.year),4,true);
            month=edit(dates,tr("月","Month"),String.valueOf(event==null?now.getMonthValue():event.month),2,true);
            day=edit(dates,tr("日","Day"),String.valueOf(event==null?now.getDayOfMonth():event.day),2,true);
            resolved=ui.muted("",12);sheet.body.addView(resolved);
            time=link(half(when),tr("播放时间","Time"),"form-time",HolidaySettings.time(minute),()->time(sheet,"form-time",minute,value->{minute=value;refresh();}));
            LinearLayout playback=pair(sheet.body);
            theme=link(half(playback),tr("祝福主题","Theme"),"form-theme",selected.title(chinese),()->chooseTheme(sheet));
            enable=toggle(half(playback),tr("启用","Enabled"),"form-enabled",enabled,()->{enabled=!enabled;refresh();});
            error=ui.muted("",12);sheet.body.addView(error);error.setVisibility(View.GONE);
            sheet.action(tr("预览祝福","Preview"),()->{
                try{preview.full(HolidaySettings.draft(greeting(),chinese),sheet.dialog.getCurrentFocus());}
                catch(JSONException|IllegalArgumentException e){error(e.getMessage());}
            });
            if(event!=null)sheet.action(tr("删除节日","Delete holiday"),()->{
                ManagementUi.Sheet confirm=ui.new Sheet(tr("删除节日","Delete holiday"),sheet);
                confirm.text(event.name);
                Button cancel=confirm.action(tr("取消","Cancel"),confirm.dialog::dismiss);
                confirm.action(tr("删除","Delete"),()->{
                    if(change(snapshot,"delete",event.id)){confirm.dialog.dismiss();sheet.dialog.dismiss();}
                });
                confirm.show(cancel);
            });
            sheet.settingsActions(true);
            sheet.action(tr("保存","Save"),()->{
                try{if(change(snapshot,"save",payload()))sheet.dialog.dismiss();}
                catch(JSONException|IllegalArgumentException e){error(e.getMessage());}
            });
            TextWatcher dateWatcher=new TextWatcher(){
                @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                @Override public void onTextChanged(CharSequence s,int start,int before,int count){datePreview();}
                @Override public void afterTextChanged(Editable value){}
            };
            for(EditText input:new EditText[]{year,month,day})input.addTextChangedListener(dateWatcher);
            refresh();
        }

        private LinearLayout pair(LinearLayout body){
            LinearLayout group=ui.row();body.addView(group,new LinearLayout.LayoutParams(-1,-2));return group;
        }
        private LinearLayout half(LinearLayout group){
            LinearLayout box=ui.column();group.addView(box,new LinearLayout.LayoutParams(0,-2,1));return box;
        }
        private void chooseTheme(ManagementUi.Sheet parent){
            ManagementUi.Sheet picker=ui.new Sheet(tr("祝福主题","Theme"),parent);
            picker.settingsLayout(tr("取消","Cancel"),picker.dialog::dismiss);
            picker.contentSize(376,416);picker.settingsActions(false);
            View first=null;
            for(HolidayTheme option:HolidayTheme.values()){
                Button button=picker.option(option.title(chinese),()->{selected=option;refresh();picker.dialog.dismiss();});
                if(selected==option)first=button;
            }
            picker.dialog.setOnDismissListener(d->theme.requestFocusFromTouch());
            picker.show(first);
        }

        private void error(String message){error.setText(message);error.setTextColor(0xffffa593);error.setVisibility(View.VISIBLE);}

        void refresh(){
            calendar.value(lunar?tr("农历","Lunar"):tr("公历","Gregorian"));
            repeat.value(annual?tr("每年","Every year"):tr("仅一次","Once"));
            ((View)year.getParent()).setVisibility(annual?View.GONE:View.VISIBLE);
            leap.setVisibility(lunar?View.VISIBLE:View.GONE);leap.checked(lunar&&leapMonth);
            time.value(HolidaySettings.time(minute));theme.value(selected.title(chinese));enable.checked(enabled);
            datePreview();
        }
        void datePreview(){
            try{
                LocalDate date=HolidaySettings.draftDate(dateFields(),LocalDateTime.now());
                String value=date==null?tr("暂无可播放的日期","No upcoming date"):tr("下次播放","Next greeting")+"  "+date+"  "+HolidaySettings.time(minute);
                if(annual&&lunar&&leapMonth)value+="  "+tr("仅在对应闰月播放","Leap month only");
                else if(annual&&lunar&&parse(day)==30)value+="  "+tr("小月按月末","Falls on the last day of short months");
                else if(annual&&!lunar&&parse(month)==2&&parse(day)==29)value+="  "+tr("平年按 2 月 28 日","February 28 in common years");
                resolved.setText(value);
            }catch(JSONException|IllegalArgumentException|java.time.DateTimeException e){resolved.setText(tr("请检查日期","Check the date"));}
        }
        private JSONObject dateFields()throws JSONException{
            return new JSONObject().put("lunar",lunar).put("leap",lunar&&leapMonth).put("annual",annual)
                .put("year",annual?0:parse(year)).put("month",parse(month)).put("day",parse(day)).put("minute",minute);
        }
        private JSONObject greeting()throws JSONException{
            return new JSONObject().put("name",name.getText().toString()).put("message",wish.getText().toString()).put("theme",selected.id);
        }
        private JSONObject payload()throws JSONException{
            JSONObject dates=dateFields(),greeting=greeting();
            dates.put("name",greeting.getString("name")).put("message",greeting.getString("message")).put("theme",selected.id)
                .put("id",eventId).put("enabled",enabled);
            return dates;
        }
    }

    private EditText edit(LinearLayout parent,String label,String value,int limit,boolean number){
        EditText input=ui.input(value,"");input.setContentDescription(label);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,ui.px(42));
        if(number){
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setPadding(ui.px(4),0,ui.px(4),0);
            input.setGravity(android.view.Gravity.CENTER);
            LinearLayout field=ui.row();field.setGravity(android.view.Gravity.CENTER_VERTICAL);
            parent.addView(field,new LinearLayout.LayoutParams(0,-2,limit==4?1.25f:1));
            layout.width=0;layout.weight=1;layout.rightMargin=ui.px(4);
            field.addView(input,layout);
            TextView suffix=ui.muted(label,11);suffix.setPadding(0,0,ui.px(4),0);field.addView(suffix);
            return input;
        }
        layout.bottomMargin=ui.px(5);parent.addView(input,layout);return input;
    }
    private int parse(EditText input){
        try{return Integer.parseInt(input.getText().toString());}
        catch(NumberFormatException e){throw new IllegalArgumentException(tr("请输入完整日期","Enter a valid date"));}
    }
    private void time(ManagementUi.Sheet parent,String tag,int minute,java.util.function.IntConsumer changed){
        if(timePicker!=null)return;
        ManagementUi.Sheet picker=ui.new Sheet(tr("播放时间","Play time"),parent);
        timePicker=picker;
        Button cancel=picker.settingsLayout(tr("取消","Cancel"),picker.dialog::dismiss);
        picker.contentSize(320,224);
        LinearLayout row=ui.row();
        row.setGravity(Gravity.CENTER);
        picker.body.addView(row,-1,ui.px(50));
        TvTimeStepper clock=new TvTimeStepper(ui,row,null);
        clock.set(minute,true);
        Button apply=picker.action(tr("确定","OK"),()->{
            if(clock.value()!=minute)changed.accept(clock.value());
            picker.dialog.dismiss();
        });
        clock.navigate(cancel::requestFocusFromTouch,apply::requestFocusFromTouch);
        clock.hour.setId(androidx.core.view.ViewCompat.generateViewId());
        clock.minute.setId(androidx.core.view.ViewCompat.generateViewId());
        cancel.setNextFocusDownId(clock.hour.getId());
        apply.setNextFocusUpId(clock.minute.getId());
        picker.dialog.setOnDismissListener(d->{
            timePicker=null;
            View origin=parent.body.findViewWithTag(tag);
            if(parent.dialog.isShowing()&&origin!=null)origin.requestFocusFromTouch();
        });
        picker.show(clock.hour);
    }

    private boolean change(HolidaySettings.Snapshot current,String field,Object value){
        try{
            HolidaySettings.Snapshot result=store.change(current.revision,field,value,LocalDateTime.now());
            if(field.equals("save")&&restoreTag.equals("add"))restoreTag=result.events.get(result.events.size()-1).id;
            PhoneSettingsSession.get(ui).configurationChanged();
            return true;
        }catch(PhoneSettingsServer.Conflict conflict){
            refresh();ui.error(tr("节日设置已变化，请重新打开核对","Settings changed. Reopen to review."));
        }catch(IOException|IllegalArgumentException e){ui.error(e.getMessage());}
        return false;
    }
    void pause(){
        home(false);preview.dismiss();
        if(timePicker!=null)timePicker.dialog.dismiss();
        if(detail!=null)detail.dialog.dismiss();
        if(list!=null)list.dialog.dismiss();
    }

    private DesktopSettingsRow link(LinearLayout group,String title,String id,String value,Runnable action){
        DesktopSettingsRow row=row(group,title,id,action);row.tail("arrow");row.value(value);return row;
    }
    private DesktopSettingsRow toggle(LinearLayout group,String title,String id,boolean checked,Runnable action){
        DesktopSettingsRow row=row(group,title,id,action);row.checked(checked);return row;
    }
    private DesktopSettingsRow row(LinearLayout group,String title,String id,Runnable action){
        DesktopSettingsRow row=ui.setting(title,"",id);row.displayStyle();row.setOnClickListener(v->action.run());
        ui.addSetting(group,row);return row;
    }
    private String schedule(LocalDate date,int minute){return HolidaySettings.date(date,chinese)+"  "+HolidaySettings.time(minute);}
    private String tr(String chineseText,String englishText){return chinese?chineseText:englishText;}
}
