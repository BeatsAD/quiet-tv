package home.quiet.tv;

import android.app.Dialog;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;

/** Password work runs off the UI thread; cancelling cannot install a new credential. */
final class ChildModeAuth {
    private static final java.util.WeakHashMap<ManagementUi,Dialog> OPEN=new java.util.WeakHashMap<>();
    static void dismiss(ManagementUi ui){Dialog dialog=OPEN.remove(ui);if(dialog!=null)dialog.dismiss();}
    static void change(ManagementUi ui,Runnable done){show(ui,done,true);}
    interface UninstallAuthorized {void run(String stamp);}
    static void uninstall(ManagementUi ui,String pkg,UninstallAuthorized authorized,Runnable cancelled){
        ChildModeStore store=new ChildModeStore(ui);boolean required;
        try{required=store.uninstallNeedsParent(pkg);}catch(java.io.IOException|RuntimeException failure){ui.message("无法核对儿童模式，卸载未执行，请重试");return;}
        if(required)show(ui,()->authorized.run(store.credential()),cancelled);else authorized.run("");
    }
    static Dialog show(ManagementUi ui,Runnable authorized){return show(ui,authorized,false);}
    static Dialog show(ManagementUi ui,Runnable authorized,Runnable cancelled){return show(ui,authorized,false,cancelled);}
    private static Dialog show(ManagementUi ui,Runnable authorized,boolean reset){
        return show(ui,authorized,reset,null);
    }
    private static Dialog show(ManagementUi ui,Runnable authorized,boolean reset,Runnable cancelled){
        ChildModeStore store=new ChildModeStore(ui);boolean firstSetup=!store.configured(),setup=reset || firstSetup;ChildModeUi style=new ChildModeUi(ui);
        ChildModeUi.Sheet sheet=style.new Sheet(setup?"设置家长密码":"家长验证",setup?"所有应用共用一组 6 位数字密码":"请输入 6 位家长密码","lock-keyhole",633.6f);
        EditText pin=field(style,true,"输入 6 位数字");style.gap(sheet.body,23.04f);sheet.body.addView(pin,new LinearLayout.LayoutParams(-1,style.p(64.16f)));
        Button[] keys=keypad(style,sheet,pin);TextView error=error(style,sheet,pin);
        ExecutorService worker=home.quiet.tv.core.QuietExecutors.serial("quiet-child-mode-auth",30);
        final boolean[] busy={false},completed={false};final String[] first={""};
        Button cancel=sheet.action("取消",sheet.dialog::dismiss,false);
        Button confirm=sheet.action(setup?"设置密码":"确认",()->{
            if(busy[0])return;String value=pin.getText().toString();
            if(!ChildModeCredentials.numeric(value)){error.setText("请输入 6 位数字");return;}
            if(setup&&first[0].isEmpty()){first[0]=value;pin.setText("");pin.setHint("再次输入 6 位数字");pin.setContentDescription("再次输入家长密码");((Button)sheet.actions.getChildAt(1)).setText("确认密码");error.setText("请再次输入相同的密码");keys[4].requestFocusFromTouch();return;}
            if(setup&&!first[0].equals(value)){first[0]="";pin.setText("");pin.setHint("输入 6 位数字");((Button)sheet.actions.getChildAt(1)).setText("设置密码");error.setText("两次密码不一致，请重新设置");keys[4].requestFocusFromTouch();return;}
            if(!setup && store.retryAfter()>SystemClock.elapsedRealtime()){error.setText("输入次数过多，请稍后重试");return;}
            busy[0]=true;for(int i=0;i<sheet.actions.getChildCount();i++)sheet.actions.getChildAt(i).setEnabled(false);pin.setEnabled(false);for(Button key:keys)key.setEnabled(false);
            error.setText(setup?"正在保存…":"正在验证…");
            worker.execute(()->{String prepared=null,problem=null;boolean valid=false;
                try{if(setup){prepared=ChildModeCredentials.prepare(value);valid=true;}else valid=ChildModeCredentials.verify(value,store.credential());}
                catch(RuntimeException e){problem=e.getMessage();}
                final String result=prepared,failure=problem;final boolean matched=valid;
                ui.runOnUiThread(()->{
                    if(!sheet.dialog.isShowing() || ui.isFinishing() || UiCompat.destroyed(ui) || !ui.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))return;
                    busy[0]=false;for(int i=0;i<sheet.actions.getChildCount();i++)sheet.actions.getChildAt(i).setEnabled(true);pin.setEnabled(true);for(Button key:keys)key.setEnabled(true);
                    if(failure!=null){error.setText(failure);return;}
                    if(!matched){store.failed();pin.setText("");error.setText("密码不正确，请重试");keys[4].requestFocusFromTouch();return;}
                    if(setup && !store.saveCredential(result,value)){error.setText("保存失败，请重试");return;}
                    completed[0]=true;store.verified();sheet.dialog.dismiss();if(firstSetup)backup(ui,store,authorized);else authorized.run();
                });
            });
        },true);
        if(!setup)pin.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){}public void afterTextChanged(android.text.Editable e){if(e.length()==6&&!busy[0]&&sheet.dialog.isShowing())confirm.performClick();}});
        confirm.setVisibility(setup?View.VISIBLE:View.GONE);if(setup)arrows(style,confirm);
        Button[] forgotten={null};if(!setup){style.gap(sheet.box,24.96f);Button forgot=style.button("忘记密码",()->{completed[0]=true;sheet.dialog.dismiss();recover(ui,authorized,cancelled);},false);forgot.setTextColor(SettingsFocusDrawable.textColors(ManagementUi.MUTED));forgot.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.font(16.32f));forgot.setBackgroundDrawable(style.focus(0,0,6,false));LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-2,style.p(27));fp.gravity=Gravity.CENTER_HORIZONTAL;sheet.box.addView(forgot,fp);forgotten[0]=forgot;}
        navigate(pin,keys,cancel,confirm,forgotten[0]);
        sheet.dialog.setOnDismissListener(d->{first[0]="";pin.setText("");worker.shutdownNow();sheet.release();if(OPEN.get(ui)==sheet.dialog)OPEN.remove(ui);if(!completed[0]&&cancelled!=null)cancelled.run();});OPEN.put(ui,sheet.dialog);sheet.show(keys[4]);confirm.setContentDescription(setup?"设置家长密码":"确认家长密码");return sheet.dialog;
    }
    static void backup(ManagementUi ui,ChildModeStore store,Runnable done){
        ManagementUi.Sheet sheet=ui.new Sheet("保存家长恢复码");sheet.confirmationLayout(sheet.dialog::dismiss);
        sheet.text(store.recovery());sheet.text("请单独保存。忘记密码时需要此码，恢复页不会显示。");
        Button saved=sheet.action("已保存",sheet.dialog::dismiss);OPEN.put(ui,sheet.dialog);sheet.dialog.setOnDismissListener(d->{boolean current=OPEN.get(ui)==sheet.dialog;if(current)OPEN.remove(ui);if(current&&ui.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))done.run();});sheet.show(saved);
    }
    private static void recover(ManagementUi ui,Runnable authorized,Runnable cancelled){
        ChildModeStore store=new ChildModeStore(ui);ChildModeUi style=new ChildModeUi(ui);ChildModeUi.Sheet sheet=style.new Sheet("使用恢复码","输入本机的 6 位数字恢复码","lock-keyhole",633.6f);
        EditText input=field(style,true,"输入 6 位数字");style.gap(sheet.body,23.04f);sheet.body.addView(input,new LinearLayout.LayoutParams(-1,style.p(64.16f)));input.setContentDescription("恢复码");Button[] keys=keypad(style,sheet,input);TextView error=error(style,sheet,input);
        final boolean[] continued={false};
        Runnable back=()->{continued[0]=true;sheet.dialog.dismiss();show(ui,authorized,cancelled);};
        sheet.close.setText("返回");sheet.close.setOnClickListener(v->back.run());
        sheet.dialog.setOnCancelListener(d->back.run());
        Button cancel=sheet.action("取消",back,false),confirm=sheet.action("确认",()->{if(!store.verifyRecovery(input.getText().toString())){error.setText("恢复码不正确");return;}continued[0]=true;sheet.dialog.dismiss();show(ui,authorized,true,cancelled);},true);arrows(style,confirm);navigate(input,keys,cancel,confirm,null);
        style.gap(sheet.box,24.96f);TextView help=style.text("请输入家长事先保存的恢复码",14.98f,26,ManagementUi.MUTED);help.setGravity(Gravity.CENTER);sheet.box.addView(help);
        OPEN.put(ui,sheet.dialog);sheet.dialog.setOnDismissListener(d->{input.setText("");sheet.release();if(OPEN.get(ui)==sheet.dialog)OPEN.remove(ui);if(!continued[0]&&cancelled!=null)cancelled.run();});sheet.show(keys[4]);
    }
    private static EditText field(ChildModeUi style,boolean masked,String hint){
        EditText view=style.ui.input("",hint);view.setSaveEnabled(false);view.setId(androidx.core.view.ViewCompat.generateViewId());view.setContentDescription(masked?"家长密码":"6 位数字");mask(view);view.setTypeface(android.graphics.Typeface.DEFAULT);view.setFilters(new InputFilter[]{DigitsKeyListener.getInstance("0123456789"),new InputFilter.LengthFilter(6)});view.setGravity(Gravity.CENTER);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.font(23.04f));view.setTextColor(ManagementUi.TEXT);view.setHintTextColor(ManagementUi.MUTED);UiCompat.letterSpacing(view,0);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.font(19.2f));view.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){}public void afterTextChanged(android.text.Editable e){UiCompat.letterSpacing(view,e.length()==0?0:.2f);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.font(e.length()==0?19.2f:23.04f));}});view.setPadding(style.p(17.28f),0,style.p(17.28f),0);view.setBackgroundDrawable(style.focus(0x10ffffff,0x22ffffff,11.52f,false));
        if(android.os.Build.VERSION.SDK_INT>=21)view.setShowSoftInputOnFocus(false);return view;
    }
    private static TextView error(ChildModeUi style,ChildModeUi.Sheet sheet,EditText input){style.gap(sheet.body,13.44f);TextView text=style.text("",16.32f,25,UiPalette.TEXT);text.setGravity(Gravity.CENTER);androidx.core.view.ViewCompat.setAccessibilityLiveRegion(text,androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);sheet.body.addView(text);input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){}public void afterTextChanged(android.text.Editable e){text.setText("");}});return text;}
    private static void arrows(ChildModeUi style,Button button){android.graphics.drawable.Drawable arrow=androidx.core.graphics.drawable.DrawableCompat.wrap(new QuickControlIcon("arrow-right")).mutate();androidx.core.graphics.drawable.DrawableCompat.setTintList(arrow,button.getTextColors());arrow.setBounds(0,0,style.p(24),style.p(24));button.setCompoundDrawables(null,null,arrow,null);button.setCompoundDrawablePadding(style.p(12.48f));button.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{int side=Math.max(0,Math.round((r-l-button.getPaint().measureText(button.getText().toString())-style.p(24)-style.p(12.48f))/2));if(button.getPaddingLeft()!=side)button.setPadding(side,0,side,0);});}
    private static Button[] keypad(ChildModeUi style,ChildModeUi.Sheet sheet,EditText input){
        Button[] keys=new Button[12];style.gap(sheet.body,19.2f);
        for(int row=0;row<4;row++){if(row>0)style.gap(sheet.body,9.6f);LinearLayout line=style.ui.row();line.setClipChildren(false);sheet.body.addView(line,new LinearLayout.LayoutParams(-1,style.p(48)));
            for(int column=0;column<3;column++){int index=row*3+column;String value=index<9?String.valueOf(index+1):index==9?"清空":index==10?"0":"退格";
                Button key=style.button(value,()->{String text=input.getText().toString();input.setText(value.equals("清空")?"":value.equals("退格")?text.isEmpty()?"":text.substring(0,text.length()-1):(text+value).substring(0,Math.min(6,text.length()+1)));input.setSelection(input.length());},false);key.setId(androidx.core.view.ViewCompat.generateViewId());key.setContentDescription(value);key.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,style.font(index==9?15.36f:23.04f));key.setPadding(0,0,0,0);key.setBackgroundDrawable(style.focus(0x10ffffff,0x22ffffff,9.6f,false));
                if(index==11){key.setText("");android.graphics.drawable.Drawable back=androidx.core.graphics.drawable.DrawableCompat.wrap(new QuickControlIcon("delete")).mutate();androidx.core.graphics.drawable.DrawableCompat.setTintList(back,key.getTextColors());back.setBounds(0,0,style.p(24),style.p(24));key.setCompoundDrawables(back,null,null,null);key.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->key.setPadding((r-l-style.p(24))/2,0,0,0));}
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);if(column>0)lp.leftMargin=style.p(9.6f);line.addView(key,lp);keys[index]=key;
            }
        }
        sheet.dialog.setOnKeyListener((dialog,key,event)->{int digit=key>=KeyEvent.KEYCODE_0 && key<=KeyEvent.KEYCODE_9?key-KeyEvent.KEYCODE_0:key>=KeyEvent.KEYCODE_NUMPAD_0 && key<=KeyEvent.KEYCODE_NUMPAD_9?key-KeyEvent.KEYCODE_NUMPAD_0:-1;if(digit<0)return false;if(event.getAction()==KeyEvent.ACTION_UP && input.length()<6)input.append(String.valueOf(digit));return true;});return keys;
    }
    static void mask(EditText view){
        view.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        view.setTransformationMethod(new android.text.method.ReplacementTransformationMethod(){protected char[] getOriginal(){return "0123456789".toCharArray();}protected char[] getReplacement(){return "••••••••••".toCharArray();}});
    }
    private static void navigate(EditText input,Button[] keys,Button cancel,Button confirm,Button forgot){
        input.setFocusable(false);cancel.setId(androidx.core.view.ViewCompat.generateViewId());confirm.setId(androidx.core.view.ViewCompat.generateViewId());boolean setup=confirm.getVisibility()==View.VISIBLE;
        for(int i=0;i<keys.length;i++){keys[i].setNextFocusLeftId(keys[i%3==0?i:i-1].getId());keys[i].setNextFocusRightId(keys[i%3==2?i:i+1].getId());keys[i].setNextFocusUpId(keys[i<3?i:i-3].getId());keys[i].setNextFocusDownId(i<9?keys[i+3].getId():setup&&i>9?confirm.getId():cancel.getId());}
        cancel.setNextFocusUpId(keys[9].getId());cancel.setNextFocusLeftId(cancel.getId());cancel.setNextFocusRightId(setup?confirm.getId():cancel.getId());confirm.setNextFocusLeftId(cancel.getId());confirm.setNextFocusRightId(confirm.getId());confirm.setNextFocusUpId(keys[11].getId());
        if(forgot!=null){forgot.setId(androidx.core.view.ViewCompat.generateViewId());cancel.setNextFocusDownId(forgot.getId());forgot.setNextFocusUpId(cancel.getId());forgot.setNextFocusDownId(forgot.getId());forgot.setNextFocusLeftId(forgot.getId());forgot.setNextFocusRightId(forgot.getId());}else{cancel.setNextFocusDownId(cancel.getId());confirm.setNextFocusDownId(confirm.getId());}
    }
}
