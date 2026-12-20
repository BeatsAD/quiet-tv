package home.quiet.tv;

import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** Inline options preview on focus; confirmation alone saves a choice. */
final class DisplayAppearanceChoice extends LinearLayout {
    static final float LAYOUT_BUTTON_INSET=9.6f, LAYOUT_BUTTON_GAP=6, LAYOUT_BUTTON_HEIGHT=42;
    interface Preview {void value(String key,Object value);void clear(String key);}
    interface Access {String read();void save(String value)throws IOException;}
    interface Thumbnail {android.graphics.drawable.Drawable create(String id);}
    private Thumbnail thumbnail;
    private boolean quickAdjust,immediate;
    interface Failure {void failed(String message);}
    private Failure failure;
    private String operationError="";
    private final ManagementUi ui;private final Access access;private final boolean inline;private final String key,title;private final String[] values,names;private final Preview preview;private final Runnable rewired;
    private final ArrayList<View[]> rows=new ArrayList<>();private String committed,draft;private boolean opened,updating;private TextView pendingLabel;
    private boolean dialogStyle,twoColumns,solidSelection,available=true,saving,asyncSave,rendered;
    private DesktopSettingsRow trigger,expandedHeader;
    private View expandedContent;
    private UiMotion.Exit collapsing;
    private androidx.core.view.OneShotPreDrawListener pendingReflow;
    private final android.view.ViewTreeObserver.OnGlobalFocusChangeListener outside=(old,next)->{if(inside(old)&&!inside(next))cancel(false);};
    DisplayAppearanceChoice(ManagementUi ui,DesktopSettingsStore store,String key,String title,String[] values,String[] names,Preview preview,Runnable rewired){
        this(ui,key,title,values,names,new Access(){
            public String read(){return store.appearanceSelection(key);}
            public void save(String value)throws IOException{store.saveAppearance(key,value);}
        },false,preview,rewired);
        asyncSave=true;
    }
    DisplayAppearanceChoice(ManagementUi ui,String key,String title,String[] values,String[] names,Access access,boolean inline,Preview preview,Runnable rewired){
        super(ui);this.ui=ui;failure=ui::error;this.access=access;this.inline=inline;this.key=key;this.title=title;this.values=values;this.names=names;this.preview=preview;this.rewired=rewired;setOrientation(VERTICAL);setClipChildren(false);setClipToPadding(false);committed=current();draft=committed;
    }
    private int p(float n){return ui.px(n*.75f);}
    private String current(){return access.read();}
    private boolean inside(View v){while(v!=null){if(v==this)return true;v=v.getParent() instanceof View?(View)v.getParent():null;}return false;}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(!rendered)render();getViewTreeObserver().addOnGlobalFocusChangeListener(outside);}
    @Override protected void onDetachedFromWindow(){if(collapsing!=null){collapsing.finish();collapsing=null;}if(pendingReflow!=null){pendingReflow.removeListener();pendingReflow=null;}getViewTreeObserver().removeOnGlobalFocusChangeListener(outside);super.onDetachedFromWindow();}
    private TextView label(String text,float size,float height){TextView t=ui.label(text,12);QuickControlPreviewView.controlType(t,size,height,ui.unit,UiPalette.TEXT);return t;}
    private void identify(View v,String tag){v.setTag(tag);v.setId(androidx.core.view.ViewCompat.generateViewId());v.setFocusableInTouchMode(true);}
    private String name(String value){int i=Arrays.asList(values).indexOf(value);return i<0?value:names[i];}
    String selectedName(){return name(committed);}
    private int gridColumns(List<Button> buttons){
        if(getWidth()==0)return 2;
        int insets=inline?4*p(4.8f):2*optionSidePadding();
        int width=getWidth()-getPaddingLeft()-getPaddingRight()-insets,column=(width-p(8))/2;
        for(Button button:buttons)if(Math.ceil(android.text.Layout.getDesiredWidth(SettingsSelectionMark.label(button.getContentDescription().toString(),true,ui.unit),button.getPaint()))+button.getCompoundPaddingLeft()+button.getCompoundPaddingRight()>column)return 1;
        return 2;
    }
    private void render(){
        rendered=true;
        if(pendingReflow!=null)pendingReflow.removeListener();pendingReflow=UiMotion.reflow(this,()->pendingReflow=null);updating=true;boolean wasExpanded=expandedContent!=null;
        if(collapsing!=null){collapsing.finish();collapsing=null;}
        if(wasExpanded&&!opened&&!inline)collapsing=UiMotion.collapse(expandedContent,()->collapsing=null);
        expandedContent=null;
        if(trigger!=null&&!inline){for(int i=getChildCount()-1;i>=0;i--)if(getChildAt(i)!=trigger)removeViewAt(i);}else{trigger=null;removeAllViews();}
        boolean matchLayoutButtons="quick-control-visibility".equals(key);
        int captionInset=p(16);
        int optionInset=matchLayoutButtons?ui.px(LAYOUT_BUTTON_INSET):captionInset;
        rows.clear();setPadding(inline?optionInset:0,inline?p(12):0,inline?optionInset:0,inline?p(12):0);pendingLabel=null;
        if(inline){
            LinearLayout caption=ui.row();TextView heading=label(title,dialogStyle?18.56f:16.64f,dialogStyle?26.26f:23);QuickControlPreviewView.weight(heading,500);caption.addView(heading,new LayoutParams(0,-2,1));
            pendingLabel=label(draft.equals(committed)?"":"待确定",12.16f,18.24f);caption.addView(pendingLabel);
            LayoutParams cp=new LayoutParams(-1,-2);
            cp.leftMargin=cp.rightMargin=captionInset-optionInset;
            cp.bottomMargin=p(8);
            if(!title.isEmpty())addView(caption,cp);
        }
        else{
            int height=p(dialogStyle?59.95f:59.63f);
            if(trigger==null){
                trigger=new DesktopSettingsRow(ui,title,"",false);
                trigger.setOnClickListener(v->{
                    if(opened)cancel(true);
                    else if(quickAdjust&&drafting())choose(draft);
                    else{opened=true;draft=committed;render();focusValue(committed);}
                });
                if(quickAdjust)trigger.setOnKeyListener((v,key,event)->adjust(key,event));
                identify(trigger,"appearance-"+key);
                addView(trigger,new LayoutParams(-1,height));
            }
            if(trigger.getLayoutParams().height!=height){trigger.getLayoutParams().height=height;trigger.requestLayout();}
            trigger.displayStyle();
            if(dialogStyle)trigger.textSizes(14.016f,11.52f);
            trigger.hideIcon();
            updateTrigger();
            rows.add(new View[]{trigger});
        }
        if(inline||opened){
            LinearLayout expanded=ui.column();
            addView(expanded,new LayoutParams(-1,-2));
            LinearLayout options=new LinearLayout(ui);
            boolean horizontal=inline;
            options.setOrientation(horizontal?HORIZONTAL:VERTICAL);
            options.setClipChildren(false);
            options.setClipToPadding(false);
            if(!inline){
                expanded.setBackgroundDrawable(ui.surface(0x1f000000,0x1f000000,0,15));
                expanded.setClipChildren(true);
                if(expandedHeader!=null){
                    // The options panel is rebuilt on each expansion. Reuse the same switch and focus ID.
                    if(expandedHeader.getParent() instanceof ViewGroup)((ViewGroup)expandedHeader.getParent()).removeView(expandedHeader);
                    expanded.addView(expandedHeader,new LayoutParams(-1,ui.px(44.72f)));
                    rows.add(new View[]{expandedHeader});
                }
                expanded.addView(optionScroll(options),new LayoutParams(-1,-2));
            }else expanded.addView(options,new LayoutParams(-1,-2));
            ArrayList<View> segment=new ArrayList<>();
            ArrayList<Button> buttons=new ArrayList<>();
            for(int i=0;i<values.length;i++){String id=values[i];Button b=ui.button(names[i],()->choose(id));b.setText(SettingsSelectionMark.label(names[i],committed.equals(id),ui.unit));identify(b,"appearance-"+key+"-"+id);b.setContentDescription(names[i]);b.setSelected(committed.equals(id));b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,(inline?(dialogStyle?12f:10.08f):11.52f)*ui.unit);b.setIncludeFontPadding(false);b.setPadding(p(inline?8:12.8f),p(inline?9.96f:8.96f),p(inline?8:12.8f),p(inline?9.96f:8.96f));if(horizontal||twoColumns)b.setSingleLine(true);b.setGravity(Gravity.CENTER);b.setBackgroundDrawable(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ui.settingsControl(12,committed.equals(id)?0x1cffffff:UiPalette.CONTROL,committed.equals(id)?0x4dffffff:UiPalette.EDGE,twoColumns&&committed.equals(id)),new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)}));if(solidSelection){android.graphics.drawable.StateListDrawable surface=new android.graphics.drawable.StateListDrawable();surface.addState(new int[]{android.R.attr.state_selected},ui.surface(UiPalette.TEXT,UiPalette.TEXT,0,12));surface.addState(new int[0],ui.settingsControl(12,UiPalette.CONTROL,UiPalette.EDGE,false));b.setBackgroundDrawable(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{surface,new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)}));b.setPadding(p(inline?8:12.8f),p(9.96f),p(inline?8:12.8f),p(9.96f));b.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_selected},{android.R.attr.state_focused,android.R.attr.state_window_focused},{}},new int[]{UiPalette.INK,UiPalette.INK,UiPalette.TEXT}));}else b.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));if("icon-shape".equals(key)){android.graphics.drawable.Drawable shape=new ShapeIcon(id);shape.setBounds(0,0,p("rectangle".equals(id)?48.64f:32),p(40.96f));b.setCompoundDrawables(null,shape,null,null);b.setCompoundDrawablePadding(p(7.04f));b.setHorizontallyScrolling(false);if(Build.VERSION.SDK_INT>=17)b.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);}if(inline){b.setIncludeFontPadding(true);if(!"icon-shape".equals(key))b.setPadding(b.getPaddingLeft(),0,b.getPaddingRight(),0);}b.setOnFocusChangeListener((v,f)->{if(f){draft=id;if(pendingLabel!=null)pendingLabel.setText(draft.equals(committed)?"":"待确定");preview.value(key,id);}});
                if(thumbnail!=null){
                    android.graphics.drawable.Drawable art=thumbnail.create(id);
                    art.setBounds(0,0,ui.px(80),ui.px(45));
                    b.setCompoundDrawables(null,art,null,null);
                    b.setCompoundDrawablePadding(ui.px(4));
                }
                buttons.add(b);
            }
            int columns=twoColumns?gridColumns(buttons):1;LinearLayout gridRow=null;ArrayList<View> gridSegment=new ArrayList<>();
            for(int i=0;i<buttons.size();i++){Button b=buttons.get(i);
                if(twoColumns){if(i%columns==0){gridRow=ui.row();gridRow.setClipChildren(false);gridSegment.clear();LayoutParams rp=new LayoutParams(-1,-2);if(i>0)rp.topMargin=p(6.4f);options.addView(gridRow,rp);}b.setMinHeight(p(43.52f));b.setMinimumHeight(p(43.52f));LayoutParams bp=new LayoutParams(0,-1,1);if(i%columns>0)bp.leftMargin=p(8);gridRow.addView(b,bp);gridSegment.add(b);if(i%columns==columns-1||i==values.length-1){rows.add(gridSegment.toArray(new View[0]));if(columns>1&&i%columns==0){LayoutParams space=new LayoutParams(0,-1,1);space.leftMargin=p(8);gridRow.addView(new View(ui),space);}}}
                else{
                    int height=matchLayoutButtons?ui.px(LAYOUT_BUTTON_HEIGHT):p(inline?(dialogStyle?51.2f:"icon-shape".equals(key)?86.4f:43.52f):43.52f);
                    if(inline&&"icon-shape".equals(key)){b.setMinHeight(height);b.setMinimumHeight(height);height=-2;}
                    LayoutParams bp=new LayoutParams(horizontal?0:-1,height,horizontal?1:0);
                    if(horizontal&&"date-display".equals(key)&&"lunar".equals(values[i]))bp.weight=1.52f;
                    if(horizontal){if(i>0)bp.leftMargin=ui.px(LAYOUT_BUTTON_GAP);}
                    else bp.setMargins(p(3.2f),p(3.2f),p(3.2f),p(3.2f));
                    options.addView(b,bp);
                    if(horizontal)segment.add(b);else rows.add(new View[]{b});
                }
            }
            if(horizontal)rows.add(segment.toArray(new View[0]));
            if(!inline){expandedContent=expanded;if(!wasExpanded){expanded.setAlpha(0);UiMotion.reveal(expanded,-p(6));}}
        }
        available(available);updating=false;post(rewired);
    }
    private int optionSidePadding(){return twoColumns?ui.px(18):p(8.32f)+p(25.6f);}
    private ScrollView optionScroll(LinearLayout options){
        int side=optionSidePadding(),top=p(6.4f)+p(10.24f),bottom=ui.px(24);
        int maxHeight=p(217.6f)+top+bottom;
        ScrollView scroll=ui.new SettingsScrollView(){
            @Override protected void onMeasure(int w,int h){
                int limit=MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED
                        ?maxHeight:Math.min(MeasureSpec.getSize(h),maxHeight);
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(side,top,side,bottom);
        scroll.addView(options,new ScrollView.LayoutParams(-1,-2));
        return scroll;
    }
    private void updateTrigger(){
        String label=name(quickAdjust&&!opened?draft:committed);
        trigger.value(quickAdjust&&!opened?"‹  "+label+"  ›":label);
        trigger.tail(opened?"settings-up":quickAdjust?"":"arrow");
    }
    private boolean adjust(int key,KeyEvent event){
        if(opened||key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN&&!saving){
            int index=Arrays.asList(values).indexOf(draft)+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
            if(index>=0&&index<values.length){
                draft=values[index];operationError="";
                updateTrigger();
                if(immediate)choose(draft);else preview.value(this.key,draft);
                KeyFeedback.moved(ui);
            }
        }
        return true;
    }
    private void choose(String id){
        if(saving)return;
        if("key-sound-choice".equals(key))KeyFeedback.ownSound();
        // Custom accessors can update Views or open another surface as part of saving.
        if(!asyncSave){try{access.save(id);chosen("");}catch(IOException error){chosen(error.getMessage());}return;}
        saving=true;ui.saveSetting(()->access.save(id),this::chosen);
    }
    private void chosen(String error){saving=false;if(error.isEmpty()){operationError="";String previous=committed;committed=current();draft=committed;opened=false;if(asyncSave&&!previous.equals(committed))ui.success(title+ui.tr("已保存"," saved"));preview.clear(key);boolean focused=hasFocus();render();if(focused&&isShown())focusValue(committed);}else{operationError=error;failure.failed(error);rewired.run();}}

    private void focusValue(String id){post(()->{String tag="appearance-"+key+(inline||opened?"-"+id:"");View v=findViewWithTag(tag);if(v!=null){v.requestFocusFromTouch();Rect r=new Rect();v.getDrawingRect(r);v.requestRectangleOnScreen(r,false);}});}
    void focusTrigger(){focusValue(committed);}
    void available(boolean enabled){available=enabled;for(View[] row:rows)for(View view:row)view.setEnabled(enabled);setAlpha(ui.unifiedSettings()?1f:enabled?1f:.55f);}
    void refresh(){String actual=current();if(!actual.equals(committed)){committed=actual;if(trigger!=null&&!opened){draft=actual;updateTrigger();}else if(!hasFocus()){draft=actual;render();}}}
    void refreshConfirmed(){
        String actual=current();
        if(actual.equals(committed)||saving)return;
        if(trigger!=null&&!opened){
            committed=actual;draft=actual;
            preview.clear(key);
            updateTrigger();
            return;
        }
        View focused=findFocus();
        // Follow a phone edit unless the remote is already previewing another option.
        boolean follow=focused!=null&&inline&&!drafting();
        Object tag=focused==null?null:focused.getTag();
        committed=actual;draft=actual;render();
        if(follow)focusValue(actual);
        else if(tag!=null)post(()->{View next=findViewWithTag(tag);if(next!=null)next.requestFocusFromTouch();});
    }
    void cancel(boolean focus){if(updating)return;boolean wasOpen=opened;if(opened||!draft.equals(committed))operationError="";opened=false;draft=committed;preview.clear(key);if(pendingLabel!=null)pendingLabel.setText("");if(wasOpen)render();else if(quickAdjust&&trigger!=null)updateTrigger();if(focus)focusValue(committed);}
    List<View[]> navigation(){
        if(!rendered)render();
        ArrayList<View[]> active=new ArrayList<>();
        for(View[] row:rows){ArrayList<View> controls=new ArrayList<>();for(View view:row)if(view.getVisibility()==View.VISIBLE&&view.isFocusable()&&view.isEnabled())controls.add(view);if(!controls.isEmpty())active.add(controls.toArray(new View[0]));}
        return active;
    }
    void expandedHeader(DesktopSettingsRow row){
        expandedHeader=row;
        row.setOnFocusChangeListener((v,focused)->{
            // Moving to the independent switch discards the unconfirmed time preview.
            if(focused&&drafting()){draft=committed;preview.clear(key);}
        });
    }
    boolean quickFocused(){return quickAdjust&&!opened&&trigger!=null&&trigger.hasFocus();}
    // Scope navigates between two independent sets of controls. It is never a saved preference.
    DisplayAppearanceChoice immediateSwitch(){immediate=true;return quickAdjust();}
    DisplayAppearanceChoice saveAsync(){asyncSave=true;return this;}
    DisplayAppearanceChoice quickAdjust(){quickAdjust=true;return this;}
    DisplayAppearanceChoice thumbnails(Thumbnail factory){thumbnail=factory;return this;}
    DisplayAppearanceChoice errors(Failure handler){failure=handler;return this;}
    DisplayAppearanceChoice dialogStyle(){dialogStyle=true;if(rendered)render();return this;}
    DisplayAppearanceChoice twoColumns(){twoColumns=true;if(rendered)render();return this;}
    DisplayAppearanceChoice solidSelection(){solidSelection=true;if(rendered)render();return this;}
    boolean drafting(){return !draft.equals(committed);}
    String error(){return operationError;}
    boolean back(){if(opened||!draft.equals(committed)){cancel(true);return true;}return false;}
    private final class ShapeIcon extends android.graphics.drawable.Drawable {
        final String shape;final Paint paint=new Paint(3);ShapeIcon(String shape){this.shape=shape;}@Override public boolean isStateful(){return true;}@Override protected boolean onStateChange(int[] state){invalidateSelf();return true;}
        @Override public void draw(Canvas c){Rect b=getBounds();RectF r=new RectF(b.left+.75f*ui.unit,b.top+p(4.48f),b.right-.75f*ui.unit,b.bottom-p(4.48f));boolean focused=false,enabled=false,window=false;for(int s:getState()){if(s==android.R.attr.state_focused)focused=true;if(s==android.R.attr.state_enabled)enabled=true;if(s==android.R.attr.state_window_focused)window=true;}focused&=enabled&&window;float radius="circle".equals(shape)?r.height()/2:p(SurfaceCorners.CONTROL);paint.setStyle(Paint.Style.FILL);paint.setColor(focused?0x33000000:0x21ffffff);SurfaceCorners.draw(c,r,radius,radius,paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.75f*ui.unit);paint.setColor(!enabled?UiPalette.FAINT:focused?UiPalette.INK:UiPalette.TEXT);SurfaceCorners.draw(c,r,radius,radius,paint);}
        @Override public void setAlpha(int value){}@Override public void setColorFilter(ColorFilter value){}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
