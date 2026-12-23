package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** TV remote editor. Only the selected app owns the shared action row. */
final class DockAppsSheet {
    interface Picker {void open(String action,String id);}
    private final ManagementUi ui;
    private final ManagementUi.Sheet sheet;
    private final HomePreviewCache.Scene scene;
    private final DockOrderDraft order;
    private final int limit;
    private final Picker picker;
    private final String shape;
    private final AppFocusOutline outline=new AppFocusOutline();
    private final ArrayList<Slot> slots=new ArrayList<>();
    private final HorizontalScrollView strip;
    private final LinearLayout actions;
    private final Button close,replace,move,remove;
    private final TextView hint;
    private int selected;
    private boolean saving;

    DockAppsSheet(ManagementUi ui,HomePreviewCache.Scene scene,int limit,Picker picker){
        this.ui=ui;this.scene=scene;this.limit=limit;this.picker=picker;
        order=new DockOrderDraft(scene.ids);
        shape=new DesktopSettingsStore(ui).iconShape();
        sheet=ui.new Sheet(title());
        close=sheet.settingsLayout(ui.tr("关闭","Close"),this::back);
        sheet.settingsActions(false);
        int count=Math.max(limit,scene.ids.size());
        sheet.fixedSize(38+116*Math.min(6,count),226);
        LinearLayout header=(LinearLayout)sheet.heading.getParent();
        header.updateViewLayout(sheet.heading,new LinearLayout.LayoutParams(-2,p(27)));
        TextView summary=ui.muted(new DockSlots(scene.ids.size(),limit,limit).summary(ui.chinese()),13);
        LinearLayout.LayoutParams counter=new LinearLayout.LayoutParams(0,-1,1);
        counter.leftMargin=p(12);header.addView(summary,1,counter);

        strip=new HorizontalScrollView(ui);strip.setFocusable(false);strip.setHorizontalScrollBarEnabled(false);
        strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row=ui.row();strip.addView(row,new FrameLayout.LayoutParams(-2,-1));
        sheet.body.addView(strip,new LinearLayout.LayoutParams(-1,p(104)));
        for(int i=0;i<count;i++){
            Slot slot=new Slot(i);slots.add(slot);
            row.addView(slot,new LinearLayout.LayoutParams(p(116),-1));
        }
        actions=ui.row();actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(-1,p(40));bar.topMargin=p(4);
        sheet.body.addView(actions,bar);
        replace=action(ui.tr("替换","Replace"),()->open("replace"));
        move=action(ui.tr("移动","Move"),()->{order.begin(selected);focusSlot();});
        remove=action(ui.tr("移除","Remove"),()->open("unpin"));
        hint=ui.muted(ui.tr("左右移动  确定保存  返回取消","Left/right to move  OK to save  Back to cancel"),13);
        hint.setGravity(Gravity.CENTER);actions.addView(hint);
        sheet.dialog.setOnKeyListener((dialog,key,event)->handleKey(key,event));
        sheet.dialog.setCanceledOnTouchOutside(false);
    }
    private String title(){return ui.tr("管理首屏应用","Manage Dock apps");}
    private int p(float size){return ui.px(size);}
    private Button action(String text,Runnable click){
        Button button=ui.button(text,()->{if(!saving)click.run();});
        button.setPadding(0,0,0,0);
        button.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,999,UiPalette.CONTROL,false,UiPalette.EDGE));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(p(96),p(35));
        lp.setMargins(p(6),0,p(6),0);actions.addView(button,lp);
        return button;
    }
    void show(){
        update();
        sheet.show(slots.get(0));
        strip.post(this::focusSlot);
    }
    private void focusSlot(){
        if(!sheet.dialog.isShowing())return;
        Slot target=slots.get(selected);
        target.requestFocusFromTouch();update();
        int left=target.getLeft(),right=target.getRight()-strip.getWidth();
        int x=Math.max(right,Math.min(left,strip.getScrollX()));
        if(SettingsFocusMotion.reduced())strip.scrollTo(x,0);else strip.smoothScrollTo(x,0);
    }
    private void update(){
        boolean moving=order.moving(),empty=selected>=order.items.size();
        sheet.heading.setText(moving?ui.tr("移动应用","Move app"):title());
        close.setText(moving?ui.tr("返回","Back"):ui.tr("关闭","Close"));
        for(int i=0;i<slots.size();i++)slots.get(i).highlight(i==selected);
        replace.setVisibility(!moving&&!empty&&selected<limit?View.VISIBLE:View.GONE);
        move.setVisibility(!moving&&!empty&&order.items.size()>1?View.VISIBLE:View.GONE);
        remove.setVisibility(!moving&&!empty?View.VISIBLE:View.GONE);
        hint.setVisibility(moving?View.VISIBLE:View.GONE);
    }
    private Button firstAction(){return selected<limit?replace:move;}
    private void open(String action){
        if(saving)return;
        sheet.dialog.dismiss();
        picker.open(action,"add".equals(action)?"":order.items.get(selected));
    }
    private void back(){
        if(saving)return;
        if(!order.moving()){sheet.dialog.dismiss();return;}
        selected=order.cancel();
        for(Slot slot:slots)slot.bind();
        focusSlot();
    }
    private boolean handleKey(int key,KeyEvent event){
        if(KeyFeedback.backKey(ui,event,!saving,this::back))return true;
        if(saving)return true;
        if(order.moving()&&KeyFeedback.confirmKey(key)){
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){KeyFeedback.confirm(ui);save();}
            return true;
        }
        if(!KeyFeedback.direction(key))return false;
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return true;
        int delta=key==KeyEvent.KEYCODE_DPAD_LEFT?-1:key==KeyEvent.KEYCODE_DPAD_RIGHT?1:0;
        if(order.moving()){
            if(delta!=0&&event.getRepeatCount()==0)moveTo(selected+delta);
        }else if(strip.hasFocus()){
            if(delta!=0){
                int next=selected+delta;
                if(next>=0&&next<slots.size()){selected=next;focusSlot();}
            }else if(key==KeyEvent.KEYCODE_DPAD_UP)close.requestFocus();
            else if(selected<order.items.size())firstAction().requestFocus();
        }else if(close.hasFocus()){
            if(key==KeyEvent.KEYCODE_DPAD_DOWN)focusSlot();
        }else if(key==KeyEvent.KEYCODE_DPAD_UP)focusSlot();
        else if(delta!=0){
            int next=actions.indexOfChild(actions.findFocus())+delta;
            View target=actions.getChildAt(next);
            if(target instanceof Button&&target.isShown())target.requestFocus();
        }
        return true;
    }
    private void moveTo(int to){
        int from=selected;
        if(!order.move(from,to))return;
        selected=to;
        for(int i=Math.min(from,to);i<=Math.max(from,to);i++)slots.get(i).bind();
        KeyFeedback.ownMove(sheet.box);focusSlot();KeyFeedback.moved(ui);
    }
    private void save(){
        if(saving)return;
        if(!order.changed()){order.accept();focusSlot();return;}
        saving=true;
        ui.saveSetting(()->{
            synchronized(DesktopSettingsStore.MUTATIONS){
                DockStore store=new DockStore(ui);
                ArrayList<String> next=order.merge(store.load(),store.loadAvailable());
                if(next==null)throw new IOException(ui.tr("应用列表已变化，请重新打开","Apps changed. Reopen the list."));
                if(!store.saveOrder(next))throw new IOException(ui.tr("保存失败，请重试","Save failed. Try again."));
            }
            PhoneSettingsSession.get(ui).configurationChanged();
        },error->{
            saving=false;
            if(!error.isEmpty()){ui.error(error);return;}
            order.accept();focusSlot();
        });
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private final class Slot extends LinearLayout {
        final int index;
        final RectF bounds=new RectF();
        final ImageView art;
        final TextView name,badge;
        boolean folder;

        Slot(int position){
            super(ui);index=position;
            setOrientation(VERTICAL);setGravity(Gravity.CENTER_HORIZONTAL);
            setFocusable(true);setFocusableInTouchMode(true);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setClipChildren(false);setClipToPadding(false);
            FrameLayout tile=new FrameLayout(ui);
            tile.setClipChildren(false);tile.setClipToPadding(false);
            art=new ImageView(ui);
            tile.addView(art,new FrameLayout.LayoutParams(-1,-1));
            badge=ui.label(ui.tr("已收起","Hidden"),10);
            badge.setPadding(p(5),p(2),p(5),p(2));
            GradientDrawable surface=new GradientDrawable();
            surface.setColor(0xcc131722);surface.setCornerRadius(p(7));badge.setBackgroundDrawable(surface);
            tile.addView(badge,new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
            LayoutParams thumbnail=new LayoutParams(p("rectangle".equals(shape)?102:57),p(57));
            thumbnail.topMargin=p(8);addView(tile,thumbnail);
            name=ui.label("",14);name.setSingleLine();name.setGravity(Gravity.CENTER);
            name.setEllipsize(TextUtils.TruncateAt.MARQUEE);name.setMarqueeRepeatLimit(-1);
            LayoutParams label=new LayoutParams(p(110),p(21));label.topMargin=p(8);addView(name,label);
            SettingsTouchClick.attach(this);
            setOnFocusChangeListener((v,focused)->{
                if(focused&&!order.moving()){selected=index;update();}
            });
            setOnClickListener(v->{
                if(saving)return;
                if(order.moving()){
                    if(index==selected)save();else moveTo(index);
                }else if(index>=order.items.size())open("add");
                else{selected=index;update();firstAction().requestFocusFromTouch();}
            });
            bind();
        }
        void bind(){
            boolean empty=index>=order.items.size();
            badge.setVisibility(index>=limit?VISIBLE:GONE);
            art.setAlpha(index>=limit?.6f:1f);
            if(empty){
                folder=false;
                GradientDrawable border=SurfaceDrawable.iconSlot(shape);
                border.setCornerRadius(p(12));
                if("circle".equals(shape))border.setShape(GradientDrawable.OVAL);
                border.setStroke(Math.max(1,p(1.2f)),0xc0ffffff,p(4),p(3));
                art.setBackgroundDrawable(border);
                int inset=p(17);art.setPadding(inset,inset,inset,inset);
                art.setScaleType(ImageView.ScaleType.FIT_CENTER);
                QuickControlIcon plus=new QuickControlIcon("plus");plus.color(Color.WHITE);
                art.setImageDrawable(plus);
                name.setText(ui.tr("添加应用","Add app"));
            }else{
                String id=order.items.get(index);
                int source=scene.ids.indexOf(id);
                Bitmap image=scene.art.get(source);
                folder=AppFolderStore.isFolder(id);
                if(folder){
                    art.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    art.setImageBitmap(image);
                }else{
                    art.setScaleType(ImageView.ScaleType.FIT_XY);
                    art.setImageDrawable(AppShapeDrawable.desktop(image,"circle".equals(shape),AppArtwork.displayedAsContain(ui,id)));
                }
                name.setText(scene.names.get(source));
            }
            setContentDescription((index+1)+"  "+name.getText()+(index>=limit?"  "+badge.getText():""));
            invalidate();
        }
        void highlight(boolean selected){
            setActivated(selected);name.setSelected(selected);invalidate();
        }
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            if(!isActivated())return;
            View tile=getChildAt(0);
            bounds.set(tile.getLeft(),tile.getTop(),tile.getRight(),tile.getBottom());
            if(folder)outline.drawFolder(canvas,bounds,AppFolderArtwork.Shape.from(shape),ui.unit*.8f);
            else outline.draw(canvas,bounds,"circle".equals(shape)?bounds.height()/2:SurfaceCorners.artworkRadius(bounds.width(),bounds.height()),ui.unit*.8f);
        }
    }
}
