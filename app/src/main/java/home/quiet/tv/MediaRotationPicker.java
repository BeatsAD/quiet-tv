package home.quiet.tv;

import android.graphics.Color;
import android.graphics.drawable.StateListDrawable;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** The grid alone scrolls. The confirmation button and filters remain within remote reach. */
final class MediaRotationPicker extends LinearLayout {
    interface Host {
        void preview(String id);
        void hintsChanged();
        void close(boolean applied);
    }
    final boolean saver;
    private final ManagementUi ui;
    private final Host host;
    private final WallpaperStore store;
    private final DesktopMediaLibrary library;
    private final ScrollView viewport;
    private final LinearLayout grid;
    private final TextView count;
    private final Button all,apply;
    private final List<Button> filters=new ArrayList<>();
    private final List<WallpaperCatalog.Entry> items=new ArrayList<>();
    private final List<View> cards=new ArrayList<>();
    private final List<TextView> numbers=new ArrayList<>();
    private final List<String> selected=new ArrayList<>();
    private String filter;
    private int last;
    private boolean held;

    MediaRotationPicker(ManagementUi ui,DesktopMediaLibrary library,boolean saver,Host host){
        super(ui);
        this.ui=ui;this.library=library;this.saver=saver;this.host=host;
        store=WallpaperStore.get(ui);
        WallpaperCatalog catalog=store.snapshot();
        ScreensaverSettings settings=ScreensaverStore.get(ui).current();
        selected.addAll((saver?settings.selection:catalog.selection).available(catalog,saver).ids);
        setOrientation(VERTICAL);
        setPadding(p(8),p(7),p(8),p(9));
        setBackgroundDrawable(ui.settingsCard(14));
        LinearLayout heading=ui.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(ui.label(tr("轮播素材","Rotation"),13),new LayoutParams(0,-2,1));
        count=ui.label("",12);heading.addView(count);
        addView(heading,new LayoutParams(-1,p(26)));
        LinearLayout tools=ui.row();
        SettingsTabBar tabs=ui.settingsTabs();
        filter=saver?"all":library.filter();
        for(String key:saver?new String[]{"all","image","video"}:new String[]{"image","video"}){
            String name=key.equals("all")?tr("全部","All"):key.equals("video")?tr("视频","Videos"):tr("图片","Images");
            Button button=ui.settingsTab(tabs,name,()->changeFilter(key));
            style(button);button.setTag(key);
            filters.add(button);tabs.addView(button,new LayoutParams(0,-1,1));
        }
        tools.addView(tabs,new LayoutParams(0,-1,1));
        all=ui.button("",this::selectVisible);style(all);
        all.setOnFocusChangeListener((v,on)->{if(on)host.hintsChanged();});
        LayoutParams action=new LayoutParams(p(ui.chinese()?54:69),-1);action.leftMargin=p(5);
        tools.addView(all,action);
        addView(tools,new LayoutParams(-1,p(28)));
        viewport=new ScrollView(ui);viewport.setFocusable(false);viewport.setVerticalScrollBarEnabled(false);
        grid=ui.column();viewport.addView(grid,new ScrollView.LayoutParams(-1,-2));
        LayoutParams body=new LayoutParams(-1,0,1);body.topMargin=p(7);body.bottomMargin=p(8);
        addView(viewport,body);
        apply=ui.button("",this::save);
        apply.setOnFocusChangeListener((v,on)->host.hintsChanged());
        apply.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,10,0x293c84bd,false,0x8abfe2ff));
        apply.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
        addView(apply,new LayoutParams(-1,p(36)));
        render();
    }
    private int p(float size){return ui.px(size);}
    private String tr(String zh,String en){return ui.tr(zh,en);}
    private void style(Button button){
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,p(11.5f));
        button.setPadding(p(3),0,p(3),0);button.setMinWidth(0);button.setMinimumWidth(0);
        button.setSingleLine(true);
    }
    private Button activeFilter(){
        for(Button button:filters)if(button.isSelected())return button;
        return filters.get(0);
    }
    private void changeFilter(String key){
        if(!key.equals(filter)){filter=key;render();}
        focus(activeFilter());
    }
    private void render(){
        library.pickerViewport(viewport);
        grid.removeAllViews();items.clear();cards.clear();numbers.clear();last=0;
        for(Button tab:filters)tab.setSelected(filter.equals(tab.getTag()));
        WallpaperCatalog catalog=store.snapshot();
        LinearLayout row=null;
        for(WallpaperCatalog.Entry entry:catalog.entries()){
            if(WallpaperCatalog.DAILY.equals(entry.id)||WallpaperCatalog.DEFAULT.equals(entry.id)||catalog.builtinHidden(entry.id,saver))continue;
            if(!"all".equals(filter)&&entry.video()!=filter.equals("video"))continue;
            if(items.size()%2==0){
                row=ui.row();
                LayoutParams line=new LayoutParams(-1,-2);if(!items.isEmpty())line.topMargin=p(4);
                grid.addView(row,line);
            }
            int index=items.size();
            items.add(entry);
            LayoutParams cell=new LayoutParams(0,-2,1);if(index%2==1)cell.leftMargin=p(4);
            row.addView(card(entry,index),cell);
        }
        if(items.size()%2==1){
            LayoutParams filler=new LayoutParams(0,1,1);filler.leftMargin=p(4);
            row.addView(new View(ui),filler);
        }
        if(items.isEmpty())grid.addView(ui.muted(tr("暂无素材","No media"),12));
        viewport.scrollTo(0,0);
        update();
    }
    private FrameLayout card(WallpaperCatalog.Entry entry,int index){
        FrameLayout card=new FrameLayout(ui);
        card.setFocusable(true);card.setFocusableInTouchMode(true);
        card.setPadding(p(2),p(2),p(2),p(2));
        StateListDrawable background=new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused},ui.surface(Color.WHITE,Color.WHITE,0,7));
        background.addState(new int[0],ui.surface(0,0,0,7));
        card.setBackgroundDrawable(background);
        ImageView art=new ImageView(ui){
            @Override protected void onMeasure(int width,int height){
                int w=MeasureSpec.getSize(width);
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(Math.round(w*9f/16),MeasureSpec.EXACTLY));
            }
        };
        art.setBackgroundDrawable(ui.surface(0xff212630,0xff212630,0,5));
        if(android.os.Build.VERSION.SDK_INT>=21)art.setClipToOutline(true);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(art,new FrameLayout.LayoutParams(-1,-2));
        library.pickerThumbnail(entry,art);
        TextView badge=ui.label("",11);badge.setGravity(Gravity.CENTER);badge.setTextColor(UiPalette.INK);
        badge.setBackgroundDrawable(ui.surface(Color.WHITE,Color.WHITE,0,12));
        FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(-2,p(18),Gravity.TOP|androidx.core.view.GravityCompat.END);
        corner.setMargins(0,p(4),p(4),0);badge.setMinWidth(p(18));badge.setPadding(p(3),0,p(3),0);
        card.addView(badge,corner);numbers.add(badge);
        if(entry.video()){
            long seconds=entry.durationMs/1000;
            TextView time=ui.label(String.format(Locale.ROOT,"▶ %d:%02d",seconds/60,seconds%60),9);
            time.setPadding(p(3),0,p(3),0);time.setBackgroundDrawable(ui.surface(0x99000000,0x99000000,0,4));
            FrameLayout.LayoutParams bottom=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|androidx.core.view.GravityCompat.START);
            bottom.setMargins(p(4),0,0,p(4));card.addView(time,bottom);
        }
        card.setOnClickListener(v->{
            if(!selected.remove(entry.id))selected.add(entry.id);
            update();KeyFeedback.confirm(ui);
        });
        card.setOnFocusChangeListener((v,on)->{
            if(on){last=index;host.preview(entry.id);host.hintsChanged();}
        });
        cards.add(card);
        return card;
    }
    private boolean allSelected(){
        if(items.isEmpty())return false;
        for(WallpaperCatalog.Entry item:items)if(!selected.contains(item.id))return false;
        return true;
    }
    private void selectVisible(){
        boolean clear=allSelected();
        for(WallpaperCatalog.Entry item:items){
            if(clear)selected.remove(item.id);
            else if(!selected.contains(item.id))selected.add(item.id);
        }
        update();
    }
    private void update(){
        int n=selected.size();
        count.setText(tr("已选 "+n+" 项",n+" selected"));
        all.setEnabled(!items.isEmpty());
        all.setText(allSelected()?tr("取消全选","Clear"):tr("全选","Select all"));
        for(int i=0;i<items.size();i++){
            int order=selected.indexOf(items.get(i).id)+1;
            TextView badge=numbers.get(i);
            badge.setText(String.valueOf(order));badge.setVisibility(order==0?GONE:VISIBLE);
            cards.get(i).setContentDescription(items.get(i).label(ui.chinese())+(order==0?"":tr("  已选 ","  Selected ")+order));
        }
        apply.setEnabled(n>0);
        apply.setText(n==1?tr(saver?"应用屏保":"应用壁纸","Apply"):tr("应用轮播（"+n+"）","Apply rotation ("+n+")"));
        host.hintsChanged();
    }
    private void save(){
        if(selected.isEmpty())return;
        try{
            store.selectedRotation(selected,saver);
            host.close(true);
            PhoneSettingsSession.get(ui).configurationChanged();
            ui.success(selected.size()==1?tr("已应用","Applied"):tr("已应用轮播","Rotation applied"));
        }catch(IOException error){ui.error(error.getMessage());}
    }
    void release(){library.pickerViewport(null);}
    void begin(){focus(cards.isEmpty()?activeFilter():cards.get(0));}
    void restorePreview(){if(!items.isEmpty())host.preview(items.get(last).id);}
    String hint(){
        if(apply.hasFocus())return selected.size()>1
                ?tr("确定  应用轮播    ↑  回到素材    返回  退出多选","OK  Apply rotation    ↑  Back to grid    Back  Cancel")
                :tr("确定  应用    ↑  回到素材    返回  退出多选","OK  Apply    ↑  Back to grid    Back  Cancel");
        if(!grid.hasFocus())return tr("确定  选择    ↓  浏览素材    返回  退出多选","OK  Select    ↓  Browse    Back  Cancel");
        if(selected.isEmpty())return tr("短按确定  选择素材    返回  退出多选","Press OK to select    Back  Cancel");
        return tr("短按确定  选择或取消    右列按 →  跳到应用    返回  退出多选","OK  Toggle    → at right edge  Apply button    Back  Cancel");
    }
    private void focus(View view){
        if(view.isEnabled())view.requestFocusFromTouch();
        host.hintsChanged();
    }
    private void focusApply(){if(apply.isEnabled())focus(apply);}
    boolean remote(KeyEvent event){
        int key=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE){
            return KeyFeedback.backKey(ui,event,true,()->host.close(false));
        }
        View current=findFocus();
        if(current==null){begin();return true;}
        if(KeyFeedback.confirmKey(key)){
            if(down)held=event.getRepeatCount()>0;
            if(event.getAction()==KeyEvent.ACTION_UP&&!held&&!event.isCanceled()
                    &&event.getEventTime()-event.getDownTime()<ViewConfiguration.getLongPressTimeout())current.performClick();
            return true;
        }
        if(!KeyFeedback.direction(key))return false;
        if(!down)return true;
        if(current==apply){
            if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_LEFT)focus(cards.isEmpty()?activeFilter():cards.get(last));
            return true;
        }
        int index=cards.indexOf(current);
        if(index<0){
            int tab=current==all?filters.size():filters.indexOf(current);
            if(key==KeyEvent.KEYCODE_DPAD_LEFT&&tab>0)focus(filters.get(tab-1));
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(tab+1<filters.size())focus(filters.get(tab+1));
                else if(current!=all&&all.isEnabled())focus(all);
                else focusApply();
            }
            if(key==KeyEvent.KEYCODE_DPAD_DOWN){
                if(cards.isEmpty())focusApply();else focus(cards.get(last));
            }
            return true;
        }
        int target=cardTarget(index,cards.size(),key);
        if(target<0)focus(activeFilter());
        else if(target==cards.size())focusApply();
        else if(target!=index)focus(cards.get(target));
        return true;
    }
    // -1 denotes the filters. The slot immediately after the grid is the pinned action.
    static int cardTarget(int index,int size,int key){
        switch(key){
            case KeyEvent.KEYCODE_DPAD_UP:return index<2?-1:index-2;
            case KeyEvent.KEYCODE_DPAD_LEFT:return index%2==1?index-1:index;
            case KeyEvent.KEYCODE_DPAD_RIGHT:return index%2==1?size:index+1;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return index/2==(size-1)/2?size:Math.min(index+2,size-1);
            default:return index;
        }
    }
}
