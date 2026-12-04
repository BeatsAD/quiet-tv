package home.quiet.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.Executor;

final class VideoVolumeDialog {
    interface Save {void save(int volume)throws IOException;}

    static AlertDialog show(Activity activity,float unit,boolean chinese,String title,int volume,
                            DockBackdropDrawable.Background background,Executor filter,Save save){
        AlertDialog dialog=new KeyFeedback.Alert(activity);
        ControlStyle.dialogNavigation(dialog,title,chinese?"关闭":"Close",unit);
        LinearLayout row=new LinearLayout(dialog.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padding=Math.round(22*unit);
        row.setPadding(padding,Math.round(12*unit),padding,Math.round(14*unit));

        SeekBar slider=new SeekBar(dialog.getContext());
        slider.setId(androidx.core.view.ViewCompat.generateViewId());
        slider.setContentDescription(title);
        slider.setMax(100);
        slider.setProgress(volume);
        slider.setKeyProgressIncrement(5);
        slider.setFocusableInTouchMode(true);
        GradientDrawable outline=new GradientDrawable();
        outline.setColor(Color.TRANSPARENT);
        outline.setCornerRadius(8*unit);
        outline.setStroke(Math.max(1,Math.round(unit)),0x99FFFFFF);
        StateListDrawable focus=new StateListDrawable();
        focus.addState(new int[]{android.R.attr.state_focused},outline);
        slider.setBackgroundDrawable(focus);
        int inset=Math.round(10*unit);
        slider.setPadding(inset,0,inset,0);
        row.addView(slider,new LinearLayout.LayoutParams(0,Math.round(42*unit),1));

        TextView value=new TextView(dialog.getContext());
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setTextSize(TypedValue.COMPLEX_UNIT_PX,14*unit);
        value.setText(volume+"%");
        row.addView(value,new LinearLayout.LayoutParams(Math.round(48*unit),-2));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){value.setText(progress+"%");}
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        dialog.setView(row);
        dialog.setButton(AlertDialog.BUTTON_POSITIVE,chinese?"确定":"OK",(android.content.DialogInterface.OnClickListener)null);
        dialog.show();
        ControlStyle.dialog(dialog,unit,background,filter);
        TextView confirm=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setOnClickListener(v->{
            try{
                int selected=slider.getProgress();
                if(selected!=volume)save.save(selected);
                dialog.dismiss();
                KeyFeedback.confirm(activity);
            }
            catch(IOException failure){
                DiagnosticLog.error("wallpaper.video.volume_save_failed",failure);
                OperationFeedback.error(activity,chinese?"音量保存失败，请重试":"Unable to save volume. Try again.");
            }
        });
        slider.setNextFocusDownId(confirm.getId());
        confirm.setNextFocusUpId(slider.getId());
        slider.setOnKeyListener((v,key,event)->{
            if(key!=KeyEvent.KEYCODE_DPAD_CENTER&&key!=KeyEvent.KEYCODE_ENTER&&key!=KeyEvent.KEYCODE_NUMPAD_ENTER)return false;
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())confirm.performClick();
            return true;
        });
        slider.requestFocus();
        return dialog;
    }
}
