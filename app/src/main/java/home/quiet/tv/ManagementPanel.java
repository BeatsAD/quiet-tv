package home.quiet.tv;

import android.content.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** A retained content panel. The Activity owns navigation, dialogs and the one ADB session. */
abstract class ManagementPanel extends ContextWrapper {
    final AppManagementActivity activity;
    final float unit;
    LinearLayout pageRoot,managementInfo;
    boolean showing;
    ManagementPanel(AppManagementActivity activity){super(activity);this.activity=activity;unit=activity.unit;}
    public void onCreate(Bundle state){}
    protected void onResume(){showing=true;}
    protected void onPause(){showing=false;}
    protected void onStop(){}
    protected void onDestroy(){}
    protected void onSaveInstanceState(Bundle state){}
    public boolean dispatchKeyEvent(KeyEvent event){return false;}
    public void handleBack(){
        // Back exits the selected panel before it exits the settings Activity.
        if(showing&&pageRoot!=null&&pageRoot.hasFocus()){managementTab().requestFocusFromTouch();return;}
        finish();
    }
    // A top-level tab switch restarts navigation within the destination panel.
    void resetTabEntry(){}
    View managementEntryFocus(){return null;}
    void focusManagementContent(){}
    void activityResult(int request,int result,Intent data){}
    void permissionResult(int request,int[] results){}
    void leaveManagement(Runnable action){action.run();}
    boolean useSettingListStyle(){return true;}
    boolean isDestroyed(){return UiCompat.destroyed(activity);}
    boolean isFinishing(){return activity.isFinishing();}
    void finish(){activity.finish();}
    void runOnUiThread(Runnable action){activity.runOnUiThread(action);}
    View getCurrentFocus(){return activity.getCurrentFocus();}
    int px(float value){return activity.px(value);}
    LinearLayout row(){return activity.row();}
    LinearLayout column(){return activity.column();}
    LinearLayout managementContent(){
        pageRoot=column();managementInfo=row();pageRoot.addView(managementInfo,new LinearLayout.LayoutParams(-1,px(34.56f)));
        LinearLayout body=column();LinearLayout.LayoutParams content=new LinearLayout.LayoutParams(-1,0,1);content.topMargin=px(12);pageRoot.addView(body,content);
        activity.attachPanel(pageRoot);return body;
    }
    SettingsTabBar.Tab filterTab(SettingsTabBar tabs,String name,String tag,Runnable select){
        SettingsTabBar.Tab tab=activity.settingsTab(tabs,name,select);
        tab.setId(androidx.core.view.ViewCompat.generateViewId());
        tab.setTag(tag);
        tab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,12*unit);
        int inset=px(AppManagementActivity.FILTER_TAB_LABEL_INSET);
        tab.setPadding(inset,0,inset,0);
        tab.reserveLabelWidth(activity.navigationTypeface(false),activity.navigationTypeface(true));
        tab.underlineSelection();
        activity.marginAdd(tabs,tab,-2,AppManagementActivity.FILTER_TAB_HEIGHT,tabs.getChildCount()==0?0:12);
        return tab;
    }
    Button headerAction(String title,String tag,int padding,Runnable action){
        Button button=button(title,action);
        button.setTag(tag);
        button.setSingleLine(true);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,12*unit);
        button.setPadding(px(padding),0,px(padding),0);
        button.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,UiPalette.CONTROL,false,UiPalette.EDGE));
        return button;
    }
    // A first-row UP returns to the header. Other edges keep focus, including a short last row.
    static int gridNeighbor(int key,int index,int columns,int count){
        int column=index%columns;
        switch(key){
            case KeyEvent.KEYCODE_DPAD_UP:return index<columns?-1:index-columns;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return index-column+columns<count?Math.min(index+columns,count-1):index;
            case KeyEvent.KEYCODE_DPAD_LEFT:return column>0?index-1:index;
            case KeyEvent.KEYCODE_DPAD_RIGHT:return column<columns-1&&index+1<count?index+1:index;
            default:return index;
        }
    }
    Button managementTab(){return activity.managementTab();}
    boolean managementTabFocused(){return !showing||activity.managementTabFocused();}
    static void settingsStatus(DesktopSettingsRow row,String label,String tone,String neutralIcon){
        switch(tone){
            case "success":row.statusValue(label,"circle-check",UiPalette.STATUS_SUCCESS,0xff146c2e);break;
            case "progress":row.statusValue(label,"loader-circle",UiPalette.STATUS_PROGRESS,0xff005bb8);break;
            case "warning":row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_WARNING,0xff7a4b00);break;
            case "error":row.statusValue(label,"circle-exclamation-point",UiPalette.STATUS_ERROR,0xffb3261e);break;
            default:row.statusValue(label,neutralIcon,UiPalette.SECONDARY,0xff525b66);
        }
    }
    TextView label(String text,int size){return activity.label(text,size);}
    TextView muted(String text,int size){return activity.muted(text,size);}
    TextView center(String text,int size){return activity.center(text,size);}
    Button button(String text,Runnable action){return activity.button(text,action);}
    ImageView icon(Drawable drawable,int size){return activity.icon(drawable,size);}
    GradientDrawable surface(int top,int bottom,int stroke,float radius){return activity.surface(top,bottom,stroke,radius);}
    void gap(LinearLayout parent,int height){activity.gap(parent,height);}
    void message(String text){if(showing)activity.message(text);}
    void feedback(String text){if(showing)activity.feedback(text);}
    void success(String text){if(showing)activity.success(text);}
    void error(String text){if(showing)activity.error(text);}
}

/** Shared row order, D-pad navigation and saved focus for the scrolling settings lists. */
abstract class SettingsListPanel extends ManagementPanel {
    final java.util.ArrayList<DesktopSettingsRow> rows=new java.util.ArrayList<>();
    ScrollView scroll;
    String focusTag;
    private int scrollY;

    SettingsListPanel(AppManagementActivity activity){super(activity);}
    LinearLayout createList(){
        pageRoot=column();
        scroll=activity.settingsScroll();
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        activity.addSettingsScroll(pageRoot,scroll);
        LinearLayout body=column();
        scroll.addView(body);
        activity.attachPanel(pageRoot);
        return body;
    }
    void wireList(Bundle state){
        activity.wireRows(rows.toArray(new DesktopSettingsRow[0]),managementTab());
        if(state!=null){scrollY=state.getInt("scroll");focusTag=state.getString("focus");}
    }
    LinearLayout group(LinearLayout body,String title){body.addView(activity.section(title));LinearLayout group=activity.group();body.addView(group);return group;}
    DesktopSettingsRow setting(LinearLayout group,String title,String icon,String tag,Runnable action){DesktopSettingsRow row=activity.setting(title,icon,tag);row.tail("arrow");row.setOnClickListener(v->action.run());activity.addSetting(group,row);rows.add(row);return row;}
    void rememberFocus(){View focus=getCurrentFocus();if(focus!=null&&pageRoot.hasFocus()&&focus.getTag() instanceof String)focusTag=(String)focus.getTag();}
    void remember(){rememberFocus();scrollY=scroll.getScrollY();}
    void restoreScroll(){scroll.post(()->{if(showing)scroll.scrollTo(0,scrollY);});}
    @Override void resetTabEntry(){focusTag=null;scrollY=0;}
    @Override void focusManagementContent(){View target=focusTag==null?null:pageRoot.findViewWithTag(focusTag);if(target==null||!target.isEnabled()||!target.isShown())target=rows.get(0);target.requestFocus();}
    @Override protected void onSaveInstanceState(Bundle state){remember();state.putString("focus",focusTag);state.putInt("scroll",scrollY);}
}
