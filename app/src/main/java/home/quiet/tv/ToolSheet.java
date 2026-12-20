package home.quiet.tv;

import android.graphics.Rect;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One tool owns one settings dialog at a time, even across queued focus and dismiss callbacks. */
abstract class ToolSheet<U extends ManagementUi> {
    final U ui;
    private final Runnable closed;
    private View origin;
    ManagementUi.Sheet sheet;
    Button close;
    String focus;
    boolean destroyed;

    ToolSheet(U ui,Runnable closed,String initialFocus){
        this.ui=ui;
        this.closed=closed;
        focus=initialFocus;
    }

    boolean open(){return !destroyed&&sheet!=null;}
    abstract void leave();

    final ManagementUi.Sheet beginSheet(String title,Runnable back){
        origin=ui.getCurrentFocus();
        ManagementUi.Sheet own=sheet=ui.new Sheet(title);
        close=own.settingsLayout("关闭",back);
        own.dialog.setOnDismissListener(dialog->finishSheet(own));
        return own;
    }

    final void finishSheet(ManagementUi.Sheet own){
        if(sheet!=own)return;
        leave();
        sheet=null;
        if(origin!=null&&origin.isShown())origin.requestFocusFromTouch();
        closed.run();
    }

    // Replacement and destruction already handle cleanup and must not refocus the caller.
    final void detachSheet(){
        if(sheet==null)return;
        sheet.dialog.setOnDismissListener(null);
        sheet.dialog.dismiss();
        sheet=null;
    }

    void identify(View value,String tag){
        value.setTag(tag);
        value.setId(androidx.core.view.ViewCompat.generateViewId());
        value.setFocusableInTouchMode(true);
        value.setOnFocusChangeListener((view,on)->{if(on)focus=tag;});
    }

    Button button(String title,String tag,Runnable action,boolean primary){
        return button(title,tag,action,primary,ui.px(12.96f),ui.px(7.2f));
    }
    final Button button(String title,String tag,Runnable action,boolean primary,int side,int top){
        Button button=ui.toolButton(title,action,primary,!(ui instanceof AppManagementActivity),side,top);
        identify(button,tag);
        return button;
    }

    int actionGap(){return p(8);}
    final Button action(LinearLayout parent,String title,String tag,Runnable operation,boolean primary){
        Button button=button(title,tag,operation,primary);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2,-1);
        if(parent.getChildCount()>0)size.leftMargin=actionGap();
        parent.addView(button,size);
        return button;
    }

    View focusTarget(String key){
        View target=sheet.box.findViewWithTag(key);
        return target!=null&&target.isEnabled()&&target.isShown()?target:null;
    }
    View fallbackFocus(){return close;}
    boolean canRestoreFocus(){return open();}
    void restoreFocus(){
        // Initial rendering runs before show(). The caller restores focus once the dialog is shown.
        if(!canRestoreFocus()||!sheet.dialog.isShowing())return;
        ManagementUi.Sheet own=sheet;
        String key=focus;
        own.body.post(()->{
            if(sheet!=own||!canRestoreFocus())return;
            View target=focusTarget(key);
            if(target==null)target=fallbackFocus();
            if(target==null)return;
            target.requestFocusFromTouch();
            Rect bounds=new Rect();
            target.getDrawingRect(bounds);
            target.requestRectangleOnScreen(bounds,false);
        });
    }

    final int p(float value){return ui.px(value*.75f);}
    final TextView text(String value,float size,float line,int color){
        TextView view=ui.label(value,12);
        QuickControlPreviewView.type(view,size,line,ui.unit,color);
        return view;
    }
}
