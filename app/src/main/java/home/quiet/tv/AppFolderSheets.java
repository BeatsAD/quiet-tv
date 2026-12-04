package home.quiet.tv;

import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;

/** Folder tools and the desktop move picker share the same TV sheet controls. */
final class AppFolderSheets {
    private static final int APP_SHEET_WIDTH=690, APP_COLUMNS=4;
    interface Moved {void done(String id,String notice);}
    private final ManagementUi ui;
    private final AppFolderStore store;
    private final ManagementUi.Sheet sheet;
    private final Button navigation;
    private Runnable back;

    AppFolderSheets(ManagementUi ui,Runnable finished){
        this.ui=ui;store=new AppFolderStore(ui);sheet=ui.new Sheet("应用文件夹");
        navigation=sheet.settingsLayout("关闭",this::goBack);
        sheet.dialog.setOnDismissListener(d->finished.run());
        sheet.dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK&&key!=android.view.KeyEvent.KEYCODE_ESCAPE)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP)goBack();
            return true;
        });
    }

    private void goBack(){if(back==null)sheet.dialog.dismiss();else back.run();}

    private void page(String title,Runnable previous){
        back=previous;sheet.prompt(false);
        sheet.heading.setText(title);
        navigation.setText(previous==null?"关闭":"返回");
        sheet.body.removeAllViews();
        sheet.actions.removeAllViews();
        sheet.scroll.scrollTo(0,0);
        sheet.settingsActions(false);
        sheet.contentSize(448,470);
    }
    private void show(View focus){sheet.show(focus);}
    private Button item(String title,Runnable action){return sheet.option(title,action);}
    private AppFolderStore.Folder folder(String id){return store.read().folders.get(id);}
    private void write(String action,String id,String value,Runnable refreshed){
        try{
            store.change(action,id,value);
            notifyChanged();
            refreshed.run();
        }catch(IOException failure){ui.error(failure.getMessage());}
    }
    private void notifyChanged(){PhoneSettingsSession.get(ui).configurationChanged();}

    void chooseShortcut(String replacing, java.util.function.Consumer<String> selected){
        AppFolderStore.State state=store.read();
        page("选择文件夹",null);
        Button first=null;
        if(state.enabled)for(AppFolderStore.Folder folder:state.folders.values()){
            if(folder.id.equals(replacing))continue;
            Button entry=item(folder.name,()->{
                if(!ShortcutFolder.available(ui,folder.id)){chooseShortcut(replacing,selected);return;}
                sheet.dialog.dismiss();
                selected.accept(folder.id);
            });
            if(first==null)first=entry;
        }
        if(first==null){
            sheet.emptyListMessage(state.enabled?"暂无其他可选文件夹":"应用文件夹已关闭");
            first=item("管理应用文件夹",this::manage);
        }
        show(first);
    }

    void manage(){
        AppFolderStore.State state=store.read();
        page("应用文件夹",null);
        DesktopSettingsRow enabled=toggle("启用文件夹",state.enabled,
            ()->write("enable","",Boolean.toString(!state.enabled),this::manage));
        sheet.body.addView(enabled,new LinearLayout.LayoutParams(-1,ui.px(38)));
        if(!state.enabled){show(enabled);return;}

        ui.gap(sheet.body,8);
        CardGrid grid=new CardGrid(2);
        Map<String,ResolveInfo> apps=appEntries();
        View first=null;
        for(AppFolderStore.Folder folder:state.folders.values()){
            View card=folderCard(folder,apps,()->details(folder.id));
            grid.add(card);
            if(first==null)first=card;
        }
        View create=newFolderCard(()->editName("新建文件夹","","create","",this::manage,this::details));
        grid.add(create);
        grid.finish();
        show(first==null?create:first);
    }

    void details(String id){details(id,this::manage);}
    void desktopDetails(String id){details(id,sheet.dialog::dismiss);}

    private void details(String id,Runnable parent){
        AppFolderStore.State state=store.read();
        AppFolderStore.Folder folder=state.folders.get(id);
        if(!state.enabled||folder==null){parent.run();return;}
        boolean pinned=new DockStore(ui).load().contains(id);
        Runnable refresh=()->details(id,parent);
        page(folder.name,parent);
        sheet.contentSize(APP_SHEET_WIDTH,470);
        ui.gap(sheet.body,12);
        CardGrid grid=new CardGrid(APP_COLUMNS);
        Map<String,ResolveInfo> apps=appEntries();
        View first=null;
        for(String pkg:folder.apps){
            View card=appCard(appName(pkg),artwork(apps.get(pkg)),false,()->member(id,pkg,refresh,false));
            grid.add(card);
            if(first==null)first=card;
        }
        View add=appCard("添加应用",null,true,()->addApps(id,refresh,refresh));
        grid.add(add);
        grid.finish();
        sheet.settingsActions(true);
        DesktopSettingsRow visibility=toggle("显示在首页",pinned,
            ()->write(pinned?"unpin":"pin",id,"",refresh));
        sheet.actions.addView(visibility,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,LinearLayout.LayoutParams.MATCH_PARENT));
        sheet.actions.addView(new View(ui),new LinearLayout.LayoutParams(0,1,1));
        sheet.action("重命名",()->editName("重命名",folder.name,"rename",id,refresh,ignored->refresh.run()));
        Button delete=sheet.action("删除文件夹",()->{
            page("删除「"+folder.name+"」？",refresh);
            sheet.text("应用将回到应用页，数据会保留。");
            sheet.settingsActions(true);
            Button cancel=sheet.action("取消",refresh);
            sheet.action("删除",()->write("delete",id,"",parent));
            sheet.prompt(true);show(cancel);
        });
        delete.setTextColor(SettingsFocusDrawable.textColors(UiPalette.STATUS_ERROR));
        show(first==null?add:first);
    }

    void members(String id){
        AppFolderStore.Folder folder=folder(id);
        if(folder==null){manage();return;}
        Runnable previous=()->members(id);
        page("管理应用",()->details(id));
        Button add=item("添加应用",()->addApps(id,previous,previous));
        for(String pkg:folder.apps)item(appName(pkg),()->member(id,pkg,previous,false));
        show(add);
    }

    void addApps(String id,Runnable previous,Runnable done){
        AppFolderStore.State state=store.read();
        AppFolderStore.Folder folder=state.folders.get(id);
        if(!state.enabled||folder==null){if(previous!=null)previous.run();else sheet.dialog.dismiss();return;}
        page("添加应用",previous);
        sheet.contentSize(APP_SHEET_WIDTH,312);
        ui.gap(sheet.body,8);
        CardGrid grid=new CardGrid(APP_COLUMNS);
        View first=null;
        for(HomeAppCatalog.Entry app:store.choices(state)){
            if(app.info==null||folder.apps.contains(app.id))continue;
            View choice=appCard(app.label,artwork(app.info),false,()->write("move",id,app.id,done));
            grid.add(choice);
            if(first==null)first=choice;
        }
        grid.finish();
        if(first==null)sheet.emptyListMessage("暂无可添加的应用");
        show(first==null?navigation:first);
    }

    void member(String id,String pkg,Runnable previous,boolean finishOnChange){
        AppFolderStore.Folder folder=folder(id);
        if(folder==null||!folder.apps.contains(pkg)){if(previous!=null)previous.run();else sheet.dialog.dismiss();return;}
        Runnable done=finishOnChange?sheet.dialog::dismiss:previous;
        Runnable returnToMember=()->member(id,pkg,previous,finishOnChange);
        page(appName(pkg),previous);
        Button out=item("移出文件夹",()->write("remove",id,pkg,done));
        item("移到文件夹",()->destination(pkg,returnToMember,(target,notice)->done.run()));
        int index=folder.apps.indexOf(pkg);
        item("前移",()->write("earlier",id,pkg,finishOnChange?done:returnToMember)).setEnabled(index>0);
        item("后移",()->write("later",id,pkg,finishOnChange?done:returnToMember)).setEnabled(index+1<folder.apps.size());
        show(out);
    }

    void destination(String pkg,Runnable previous,Moved moved){
        AppFolderStore.State state=store.read();
        page("移到文件夹",previous==null?sheet.dialog::dismiss:previous);
        Map<String,ResolveInfo> apps=appEntries();
        LinearLayout sourceRow=ui.row();
        sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView image=artworkView(null);
        try{image.setImageDrawable(AppArtwork.originalIcon(ui,pkg));}
        catch(PackageManager.NameNotFoundException missing){image.setImageDrawable(new QuickControlIcon("app-window"));}
        sourceRow.addView(image,new LinearLayout.LayoutParams(ui.px(20),ui.px(20)));
        LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(0,-1,1);
        label.leftMargin=ui.px(7);
        sourceRow.addView(text(appName(pkg),13,UiPalette.TEXT,Gravity.START),label);
        sheet.body.addView(sourceRow,new LinearLayout.LayoutParams(-1,ui.px(38)));
        ui.gap(sheet.body,8);
        CardGrid grid=new CardGrid(2);
        View first=null;
        AppFolderStore.Folder source=state.member(pkg);
        for(AppFolderStore.Folder folder:state.folders.values()){
            if(folder==source)continue;
            View option=folderCard(folder,apps,()->{
                try{
                    String id=store.change("move",folder.id,pkg);notifyChanged();
                    moved.done(id,"已移到「"+folder.name+"」");
                }catch(IOException failure){ui.error(failure.getMessage());}
            });
            grid.add(option);
            if(first==null)first=option;
        }
        View create=newFolderCard(()->editName("新建文件夹","","createMove",pkg,()->destination(pkg,previous,moved),
            id->{AppFolderStore.Folder result=folder(id);moved.done(id,result==null?"":"已移到「"+result.name+"」");}));
        grid.add(create);
        grid.finish();
        show(first==null?create:first);
    }

    private Map<String,ResolveInfo> appEntries(){return new HomeAppCatalog(ui).launchable();}
    private Bitmap artwork(ResolveInfo info){
        if(info==null)return null;
        Bitmap cached=HomeActivity.previewArtwork(ui,info.activityInfo.packageName);
        return cached!=null?cached:AppArtwork.load(ui,info);
    }

    private DesktopSettingsRow toggle(String label,boolean checked,Runnable action){
        DesktopSettingsRow row=new DesktopSettingsRow(ui,label,"",false);
        row.hideIcon();
        row.checked(checked);
        row.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,12,Color.TRANSPARENT,false,Color.TRANSPARENT));
        row.setOnClickListener(v->action.run());
        return row;
    }

    private TextView text(String value,float size,int color,int gravity){
        TextView text=ui.label(value,Math.round(size));
        text.setGravity(gravity|Gravity.CENTER_VERTICAL);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,size*ui.unit);
        text.setTextColor(color);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        return text;
    }

    private ImageView artworkView(Bitmap artwork){
        ImageView image=new ImageView(ui);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageBitmap(artwork);
        return image;
    }

    private Drawable cardSurface(boolean focused){
        int fill=focused?0x17ffffff:UiPalette.CONTROL;
        SurfaceDrawable surface=(SurfaceDrawable)ui.surface(fill,fill,UiPalette.EDGE,12);
        surface.setStroke(Math.max(1,ui.px(focused?1.5f:.75f)),focused?Color.WHITE:UiPalette.EDGE);
        return surface;
    }

    private void cardFocus(View control,String description,Runnable action){
        control.setId(androidx.core.view.ViewCompat.generateViewId());
        control.setContentDescription(description);
        control.setFocusable(true);
        control.setFocusableInTouchMode(true);
        ControlStyle.useCustomFocus(control);
        SettingsTouchClick.attach(control);
        control.setOnClickListener(v->{KeyFeedback.confirm(ui);action.run();});
    }

    private View plus(){
        ImageView plus=new ImageView(ui);
        plus.setImageDrawable(new QuickControlIcon("plus"));
        plus.setPadding(ui.px(7),ui.px(7),ui.px(7),ui.px(7));
        plus.setBackgroundDrawable(ui.surface(Color.TRANSPARENT,Color.TRANSPARENT,UiPalette.EDGE_STRONG,999));
        return plus;
    }

    private View folderCard(AppFolderStore.Folder folder,Map<String,ResolveInfo> apps,Runnable action){
        ArrayList<Bitmap> previews=new ArrayList<>();
        for(String pkg:folder.apps){
            previews.add(artwork(apps.get(pkg)));
            if(previews.size()==3)break;
        }
        Bitmap cover=AppFolderArtwork.render(previews,false,AppFolderArtwork.currentShape(ui));
        return folderChoice(folder.name,folder.apps.size()+" 个应用",artworkView(cover),action);
    }

    private View newFolderCard(Runnable action){return folderChoice("新建文件夹","",plus(),action);}

    private View folderChoice(String name,String count,View art,Runnable action){
        LinearLayout card=ui.column();
        card.setGravity(Gravity.CENTER);
        card.setPadding(ui.px(8),ui.px(7),ui.px(8),ui.px(7));
        FrameLayout artRow=new FrameLayout(ui);
        artRow.addView(art,new FrameLayout.LayoutParams(ui.px(count.isEmpty()?29:116),ui.px(count.isEmpty()?29:66),Gravity.CENTER));
        card.addView(artRow,new LinearLayout.LayoutParams(-1,ui.px(68)));
        TextView title=text(name,13.5f,UiPalette.TEXT,Gravity.CENTER);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        card.addView(title,new LinearLayout.LayoutParams(-1,ui.px(17)));
        card.setLayoutParams(new LinearLayout.LayoutParams(0,ui.px(108),1));
        StateListDrawable background=new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused,android.R.attr.state_window_focused},cardSurface(true));
        background.addState(new int[]{},cardSurface(false));
        card.setBackgroundDrawable(background);
        cardFocus(card,count.isEmpty()?name:name+"  "+count,action);
        return card;
    }

    private View appCard(String name,Bitmap artwork,boolean add,Runnable action){
        LinearLayout card=ui.column();
        AppCover cover=new AppCover(artwork,add);
        cover.setDuplicateParentStateEnabled(true);
        card.addView(cover,new LinearLayout.LayoutParams(-1,-2));
        TextView label=text(name,11.5f,UiPalette.TEXT,Gravity.CENTER);
        LinearLayout.LayoutParams caption=new LinearLayout.LayoutParams(-1,ui.px(20));
        caption.topMargin=ui.px(6);
        card.addView(label,caption);
        card.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        cardFocus(card,name,action);
        return card;
    }

    private final class AppCover extends FrameLayout {
        private final Bitmap artwork;
        private final boolean add;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Path clip=new Path();
        private final RectF frame=new RectF(),scratch=new RectF();

        AppCover(Bitmap artwork,boolean add){
            super(ui);
            this.artwork=artwork;this.add=add;
            setWillNotDraw(false);
            if(add)addView(plus(),new FrameLayout.LayoutParams(ui.px(29),ui.px(29),Gravity.CENTER));
        }

        @Override protected void onMeasure(int width,int height){
            int coverHeight=Math.round(MeasureSpec.getSize(width)*9/16f);
            super.onMeasure(width,MeasureSpec.makeMeasureSpec(coverHeight,MeasureSpec.EXACTLY));
        }

        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}

        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            frame.set(0,0,getWidth(),getHeight());
            if(frame.isEmpty())return;
            float radius=SurfaceCorners.artworkRadius(getWidth(),getHeight());
            if(add){
                paint.setColor(UiPalette.CONTROL);
                SurfaceCorners.draw(canvas,frame,radius,radius,paint);
            }else AppFolderArtwork.drawCover(canvas,artwork,frame,radius,0,255,false,paint,clip,scratch);

            boolean focused=((View)getParent()).isFocused()&&hasWindowFocus();
            if(focused||add)SurfaceCorners.artworkEdge(canvas,frame,radius,ui.px(focused?1.5f:.75f),
                focused?Color.WHITE:UiPalette.EDGE,paint,scratch);
        }
    }

    private final class CardGrid {
        private final int columns;
        private int added;
        private LinearLayout row;
        CardGrid(int columns){this.columns=columns;}

        void add(View card){
            int column=added%columns;
            if(column==0){
                row=ui.row();
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,-2);
                if(added>0)line.topMargin=ui.px(10);
                sheet.body.addView(row,line);
            }
            LinearLayout.LayoutParams cell=(LinearLayout.LayoutParams)card.getLayoutParams();
            if(column>0)cell.leftMargin=ui.px(10);
            row.addView(card,cell);
            added++;
        }

        void finish(){
            for(int column=added%columns;column>0&&column<columns;column++){
                LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,1,1);
                cell.leftMargin=ui.px(10);
                row.addView(new View(ui),cell);
            }
        }
    }

    void dismiss(){sheet.dialog.dismiss();}

    private interface Named {void done(String id);}
    private void editName(String title,String text,String action,String id,Runnable previous,Named done){
        page(title,previous);
        sheet.settingsActions(true);
        EditText input=ui.input(text,"文件夹名称");
        sheet.body.addView(input,new LinearLayout.LayoutParams(-1,ui.px(43)));
        sheet.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.action("取消",previous);
        Button save=sheet.action("保存",()->{
            try{
                String result=store.change(action,id,input.getText().toString());notifyChanged();
                ((android.view.inputmethod.InputMethodManager)ui.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
                done.done(result);
            }catch(AppFolderStore.Rejected invalid){input.setError(invalid.getMessage());input.requestFocus();}
            catch(IOException failure){ui.error(failure.getMessage());}
        });
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((view,actionId,event)->{
            boolean doneKey=event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_UP;
            if(actionId!=EditorInfo.IME_ACTION_DONE&&!doneKey)return false;
            save.performClick();
            return true;
        });
        show(input);
    }

    private String appName(String pkg){
        android.content.pm.PackageManager pm=ui.getPackageManager();
        try{return new AppNameStore(ui).display(pkg,pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString());}
        catch(android.content.pm.PackageManager.NameNotFoundException missing){return pkg;}
    }
}
