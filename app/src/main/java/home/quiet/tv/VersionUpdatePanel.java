package home.quiet.tv;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.List;

/** Version metadata and release notes for the update sheet and the startup reminder. */
final class VersionUpdatePanel {
    private final ManagementUi activity;
    private final float unit;
    private TextView readingTitle,readingHint;
    private View detailsHeader,detailsFooterRule;
    private int compactSheetWidth;

    VersionUpdatePanel(ManagementUi activity,float unit){
        this.activity=activity;
        this.unit=unit;
    }

    private int px(float value){return Math.round(value*unit);}
    private int p(float value){return Math.round(value*1.5f*unit);}

    LinearLayout versionLine(String title,String channel,float font,float badge){
        LinearLayout row=activity.row();row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=detailsText(title,font,font+8,UiPalette.TEXT);QuickControlPreviewView.weight(name,font>25?650:500);
        row.addView(name,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams badgeSize=new LinearLayout.LayoutParams(-2,-2);badgeSize.leftMargin=px(font>25?15:10);
        row.addView(UpdateVersionLabel.badge(activity,channel,badge),badgeSize);
        return row;
    }

    void notes(LinearLayout box,LinearLayout actions,UpdateManifest.Artifact target,
               Button close,Button later,Button next,Button initial){
        readingHint=detailsText("",11,18,UiPalette.SECONDARY);readingHint.setVisibility(View.GONE);
        actions.addView(readingHint,0,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout notes=activity.column();
        section(notes,"新增功能",target.release.features);
        section(notes,"问题修复",target.release.fixes);
        box.addView(new UpdateNotesScroll(notes,close,later,next,initial),new LinearLayout.LayoutParams(-1,-2));
    }

    void prepare(ManagementUi.Sheet sheet,UpdateManifest.Artifact target,boolean hasNotes,String size){
        FrameLayout.LayoutParams frame=(FrameLayout.LayoutParams)sheet.box.getLayoutParams();
        compactSheetWidth=frame.width;
        frame.width=ViewGroup.LayoutParams.WRAP_CONTENT;
        sheet.box.setLayoutParams(frame);
        sheet.contentWidth(560,560);
        sheet.heading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(26));
        sheet.scroll.scrollTo(0,0);
        sheet.scroll.setVisibility(hasNotes?View.VISIBLE:View.GONE);

        LinearLayout header=activity.column();
        detailsHeader=header;
        header.setTag("update-version-header");
        LinearLayout release=activity.row();release.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(activity);icon.setImageResource(R.drawable.launcher_icon);
        LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(px(53),px(53));iconSize.rightMargin=px(18);
        release.addView(icon,iconSize);
        LinearLayout copy=activity.column();release.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        copy.addView(versionLine("Quiet TV "+target.version(),target.release.channel,28,12.5f));
        LinearLayout metadata=activity.row();metadata.setGravity(Gravity.CENTER_VERTICAL);
        metadata.addView(detailsText(size,11,18,UiPalette.TEXT));
        View divider=detailsRule();LinearLayout.LayoutParams ruleSize=new LinearLayout.LayoutParams(Math.max(1,px(1)),px(23));
        ruleSize.leftMargin=ruleSize.rightMargin=px(17);metadata.addView(divider,ruleSize);
        metadata.addView(detailsText("当前版本  ",11,18,UiPalette.SECONDARY));
        metadata.addView(versionLine(BuildConfig.VERSION_NAME,BuildConfig.UPDATE_CHANNEL,11,10));
        copy.addView(metadata);
        LinearLayout.LayoutParams releaseSize=new LinearLayout.LayoutParams(-1,-2);releaseSize.topMargin=px(16);releaseSize.bottomMargin=px(22);
        header.addView(release,releaseSize);
        if(hasNotes){
            header.addView(detailsRule(),new LinearLayout.LayoutParams(-1,Math.max(1,px(1))));
            readingTitle=detailsText("更新说明",11,18,UiPalette.SECONDARY);readingTitle.setVisibility(View.GONE);
            LinearLayout.LayoutParams titleSize=new LinearLayout.LayoutParams(-1,-2);titleSize.topMargin=px(12);header.addView(readingTitle,titleSize);
        }
        sheet.box.addView(header,sheet.box.indexOfChild(sheet.scroll),new LinearLayout.LayoutParams(-1,-2));

        detailsFooterRule=detailsRule();
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,Math.max(1,px(1)));
        rule.bottomMargin=px(16);
        sheet.box.addView(detailsFooterRule,sheet.box.indexOfChild(sheet.actions),rule);
    }
    private View detailsRule(){
        View rule=new View(activity);
        rule.setBackgroundColor(0x32ffffff);
        return rule;
    }
    TextView detailsText(String title,float size,float height,int color){
        TextView label=activity.label(title,12);
        QuickControlPreviewView.type(label,size,height,activity.unit,color);
        return label;
    }
    void clear(ManagementUi.Sheet sheet){
        if(detailsHeader==null||sheet==null)return;
        sheet.box.removeView(detailsHeader);
        sheet.box.removeView(detailsFooterRule);
        detailsHeader=null;
        detailsFooterRule=null;
        readingTitle=readingHint=null;
        FrameLayout.LayoutParams frame=(FrameLayout.LayoutParams)sheet.box.getLayoutParams();
        frame.width=compactSheetWidth;
        sheet.box.setLayoutParams(frame);
        sheet.contentWidth(450,450);
        ManagementUi.styleSheetHeading(sheet.heading,activity.unit);
        sheet.scroll.setVisibility(View.VISIBLE);
        sheet.scroll.scrollTo(0,0);
        sheet.settingsActions(false);
        sheet.actions.removeAllViews();
        View close=sheet.box.findViewWithTag("sheet-close");
        close.setNextFocusDownId(View.NO_ID);
    }
    /** The full-width release notes keep the version header and actions outside their viewport. */
    private final class UpdateNotesScroll extends ScrollView {
        private final LinearLayout notes;
        private final Button close,later,next,preferred;
        UpdateNotesScroll(LinearLayout notes,Button close,Button later,Button next,Button preferred){
            super(activity);
            this.notes=notes;this.close=close;this.later=later;this.next=next;this.preferred=preferred;
            addView(notes,new FrameLayout.LayoutParams(-1,-2));
            setId(androidx.core.view.ViewCompat.generateViewId());
            setTag("update-full-notes");
            setFocusableInTouchMode(true);
            setScrollbarFadingEnabled(false);
            setVerticalFadingEdgeEnabled(true);
            setFadingEdgeLength(px(18));
            if(Build.VERSION.SDK_INT>=29)Api29.styleScrollBar(this,Math.max(2,px(5)));
            setOverScrollMode(View.OVER_SCROLL_NEVER);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setPadding(0,0,p(10),0);
            StateListDrawable outline=new StateListDrawable();
            outline.addState(new int[]{android.R.attr.state_focused},activity.surface(Color.TRANSPARENT,Color.TRANSPARENT,0x75ffffff,8));
            setBackgroundDrawable(outline);
        }
        @Override protected void onMeasure(int width,int height){
            int screenHeight=activity.getResources().getDisplayMetrics().heightPixels;
            int viewport=Math.min(p(252),Math.max(p(64),screenHeight-px(450)));
            if(View.MeasureSpec.getMode(height)!=View.MeasureSpec.UNSPECIFIED)
                viewport=Math.min(viewport,View.MeasureSpec.getSize(height));
            super.onMeasure(width,View.MeasureSpec.makeMeasureSpec(viewport,View.MeasureSpec.AT_MOST));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            boolean overflow=notes.getHeight()>getHeight();
            setVerticalScrollBarEnabled(overflow);
            setFocusable(overflow);
            close.setNextFocusDownId(overflow?getId():preferred.getId());
            int up=overflow?getId():close.getId();
            later.setNextFocusUpId(up);
            next.setNextFocusUpId(up);
            if(readingTitle!=null)readingTitle.setVisibility(overflow?VISIBLE:GONE);
            if(readingHint!=null)readingHint.setVisibility(overflow?VISIBLE:GONE);
            updateHint();
        }
        @Override protected void onFocusChanged(boolean focused,int direction,android.graphics.Rect before){super.onFocusChanged(focused,direction,before);updateHint();}
        @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){super.onScrollChanged(x,y,oldX,oldY);updateHint();}
        private void updateHint(){
            if(readingHint==null||readingHint.getVisibility()!=VISIBLE)return;
            String label=!isFocused()?"↑ 阅读说明":getScrollY()>=notes.getHeight()-getHeight()?"↓ 返回「"+next.getText()+"」":"↑ ↓ 滚动说明";
            if(!label.contentEquals(readingHint.getText()))readingHint.setText(label);
        }
        @Override public boolean dispatchKeyEvent(KeyEvent event){
            int key=event.getKeyCode();
            if(!isFocused()||(key!=KeyEvent.KEYCODE_DPAD_UP&&key!=KeyEvent.KEYCODE_DPAD_DOWN))
                return super.dispatchKeyEvent(event);
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(key==KeyEvent.KEYCODE_DPAD_UP&&getScrollY()==0)close.requestFocusFromTouch();
                else if(key==KeyEvent.KEYCODE_DPAD_DOWN&&getScrollY()>=notes.getHeight()-getHeight())
                    next.requestFocusFromTouch();
                else scrollBy(0,key==KeyEvent.KEYCODE_DPAD_DOWN?p(50):-p(50));
            }
            return true;
        }
    }
    @android.annotation.TargetApi(29)
    private static final class Api29 {
        static void styleScrollBar(ScrollView view,int width){
            GradientDrawable track=new GradientDrawable();
            track.setColor(0x2effffff);
            track.setCornerRadius(width/2f);
            GradientDrawable thumb=new GradientDrawable();
            thumb.setColor(0xccffffff);
            thumb.setCornerRadius(width/2f);
            view.setScrollBarSize(width);
            view.setVerticalScrollbarTrackDrawable(track);
            view.setVerticalScrollbarThumbDrawable(thumb);
        }
    }
    private void section(LinearLayout notes,String title,List<String> entries){
        if(entries.isEmpty())return;
        TextView label=detailsText(title,17.28f,23.04f,0xffa8ccea);
        QuickControlPreviewView.weight(label,600);
        LinearLayout.LayoutParams group=new LinearLayout.LayoutParams(-1,-2);
        group.topMargin=px(notes.getChildCount()==0?17:20);
        group.bottomMargin=px(4);
        notes.addView(label,group);
        for(String entry:entries){
            TextView line=detailsText(entry,17.28f,26.4f,0xe6ffffff);
            notes.addView(line,new LinearLayout.LayoutParams(-1,-2));
        }
    }
}
