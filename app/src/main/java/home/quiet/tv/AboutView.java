package home.quiet.tv;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.view.ViewCompat;

/** Layout shared by the About tabs. AboutSheetContent manages data and lifecycle. */
final class AboutView extends FrameLayout {
    // Old artboard sizing remains available to the display policy tests.
    private static final float BASE_WIDTH=1920f,BASE_HEIGHT=850f;
    static float computeScale(int width,int height){return Math.min(width/BASE_WIDTH,height/BASE_HEIGHT);}
    interface Selection { void select(int index); }
    private static final String[] TITLES={"设备信息","运行状态","开源信息"};
    private static final String[] TAGS={"help-device","help-runtime","help-opensource"};
    private final AppManagementActivity ui;
    final Button[] tabs=new Button[TITLES.length];

    AboutView(AppManagementActivity ui,ManagementUi.Sheet sheet,Button close,Selection selection){
        super(ui);
        this.ui=ui;
        header(sheet,close);
        // Give the About tabs a bounded viewport with their own scroll targets.
        int contentIndex=sheet.box.indexOfChild(sheet.scroll);
        ViewGroup.LayoutParams contentSize=sheet.scroll.getLayoutParams();
        sheet.body.setPadding(sheet.scroll.getPaddingLeft(),sheet.scroll.getPaddingTop(),
                sheet.scroll.getPaddingRight(),sheet.scroll.getPaddingBottom());
        sheet.scroll.removeView(sheet.body);
        sheet.box.removeViewAt(contentIndex);
        sheet.box.addView(sheet.body,contentIndex,contentSize);
        LinearLayout layout=ui.row();
        sheet.body.addView(layout,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout navigation=ui.column();
        layout.addView(navigation,new LinearLayout.LayoutParams(px(180),-1));
        for(int i=0;i<tabs.length;i++){
            final int index=i;
            Button button=ui.button(TITLES[i],()->selection.select(index));
            button.setId(ViewCompat.generateViewId());
            button.setTag(TAGS[i]);
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,DesktopSettingsRow.TITLE_SIZE*ui.unit);
            button.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
            button.setPadding(px(16),0,px(10),0);
            button.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            button.setOnFocusChangeListener((view,focused)->{if(focused)selection.select(index);});
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,px(49));
            size.topMargin=px(i==0?6:8);
            navigation.addView(button,size);
            tabs[i]=button;
        }
        for(int i=0;i<tabs.length;i++){
            tabs[i].setNextFocusUpId(i==0?close.getId():tabs[i-1].getId());
            tabs[i].setNextFocusDownId(tabs[Math.min(tabs.length-1,i+1)].getId());
            tabs[i].setNextFocusLeftId(tabs[i].getId());
        }
        setBackgroundDrawable(ui.surface(0x101f2830,0x100c0c0f,UiPalette.EDGE,15));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1,1);
        size.leftMargin=px(19);
        layout.addView(this,size);
    }

    private int px(float size){return ui.px(size);}

    private void header(ManagementUi.Sheet sheet,Button close){
        LinearLayout header=(LinearLayout)sheet.heading.getParent();
        header.removeView(sheet.heading);
        header.setGravity(Gravity.TOP);
        header.getLayoutParams().height=px(81);
        LinearLayout brand=ui.row();
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(px(17),0,px(12),px(8));
        ImageView icon=new ImageView(ui);
        icon.setImageResource(R.drawable.launcher_icon);
        ViewCompat.setImportantForAccessibility(icon,ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(icon,new LinearLayout.LayoutParams(px(64),px(64)));

        LinearLayout labels=ui.column();
        LinearLayout.LayoutParams textSize=new LinearLayout.LayoutParams(0,-2,1);
        textSize.leftMargin=px(18);
        brand.addView(labels,textSize);
        TextView title=label("QuietTV "+BuildConfig.VERSION_NAME+" "+UpdatePanel.channel(BuildConfig.UPDATE_CHANNEL),
                25,true,UiPalette.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        add(labels,title,0);
        add(labels,label(AboutDeviceInfo.INTRO,15,false,UiPalette.SECONDARY),4);
        header.addView(brand,0,new LinearLayout.LayoutParams(0,-1,1));
        close.getLayoutParams().width=px(61);
        close.getLayoutParams().height=px(30);
        ((LinearLayout.LayoutParams)close.getLayoutParams()).topMargin=px(3);
        close.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13*ui.unit);
    }

    TextView label(String value,float size,boolean bold,int color){
        TextView text=ui.label(value,12);
        text.setTextColor(color);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size*ui.unit);
        text.setIncludeFontPadding(false);
        if(bold)text.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        return text;
    }

    void add(LinearLayout parent,View child,int gap){
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
        size.topMargin=px(gap);
        parent.addView(child,size);
    }
}
