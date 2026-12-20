package home.quiet.tv;

import android.app.Dialog;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.core.view.OneShotPreDrawListener;
import java.util.*;
import java.util.concurrent.*;

/** A single transient sheet over HOME. Only an explicit choice changes local preferences. */
public final class HomeAppActionsActivity extends ManagementUi {
    static final int REQUEST=7201;
    static final String DOCK_REPLACED="dock-replaced";
    private static final int DELETE=7202;
    private static final int MENU_WIDTH=200, MENU_PADDING=16, MENU_MIN_PADDING=8, MENU_GAP=10, MENU_ROW_HEIGHT=43, MENU_MIN_ROW_HEIGHT=40;
    private static final String ADD_APP="添加应用", REPLACE_APP="替换应用", MORE_ACTIONS="更多操作";
    private final ExecutorService worker=home.quiet.tv.core.QuietExecutors.serial("quiet-home-app-actions-activity",30);
    private final String instance=Integer.toHexString(System.identityHashCode(this));
    private Dialog dialog;
    private ManagementUi.Sheet sheet;
    private boolean closing;
    private String retainedFocus="";
    private float retainedScroll;
    private LinearLayout box;
    private FrameLayout sheetContent;
    private AppMenu menuBox;
    private ScrollView menuScroll;
    // Retain the entry pixels while glass is off so the same menu can restore them.
    private Bitmap backdrop;
    private String pkg,mode="menu",candidate="";
    private boolean fromDock,moreActions,pickerFromMenu,replacing,waitingForDelete;
    private volatile int generation;
    private boolean pickerLoading;
    private AppFolderSheets folderSheets;
    private final HashMap<String,Bitmap> pictures=new HashMap<>();
    private final RectF backdropBounds=new RectF();
    private final Paint backdropPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    @Override boolean unifiedSettings(){return true;}
    @Override boolean loadWallpaper(){return false;}
    @Override void drawSheetBackdrop(Canvas canvas){if(backdrop==null||!GlassStyle.get(this).rendering())canvas.drawColor(0xe6000000);else{backdropBounds.set(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);canvas.drawBitmap(backdrop,null,backdropBounds,backdropPaint);}}
    @Override public void glassChanged(boolean samplingChanged){super.glassChanged(samplingChanged);if(menuBox!=null)menuBox.invalidate();if(stage!=null)stage.invalidate();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);stage.removeAllViews();stage.setBackgroundColor(Color.TRANSPARENT);
        pkg=getIntent().getStringExtra("package");if(pkg==null)pkg="";fromDock=getIntent().getBooleanExtra("dock",false);backdrop=entryBackdrop();
        if(state!=null){
            pkg=state.getString("app-menu-package",pkg);
            fromDock=state.getBoolean("app-menu-dock",fromDock);
            mode=state.getString("app-menu-mode","menu");
            moreActions=state.getBoolean("app-menu-more");
            pickerFromMenu=state.getBoolean("app-menu-from-menu");
            replacing=state.getBoolean("app-menu-replace");
            candidate=state.getString("app-menu-candidate","");
            retainedFocus=state.getString("app-menu-focus","");
            retainedScroll=state.getFloat("app-menu-scroll");
            waitingForDelete=state.getBoolean("app-menu-waiting-delete");
        }
        sheetContent=new FrameLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=MeasureSpec.getSize(widthSpec),height=MeasureSpec.getSize(heightSpec);
                if(!fromDock&&menuBox!=null&&menuBox.getVisibility()==View.VISIBLE&&width>0&&height>0){
                    positionSecondScreenMenu(width,height);
                }
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        sheet=new Sheet("");sheet.settingsLayout("关闭",this::handleBack,sheetContent);sheet.settingsActions(false);dialog=sheet.dialog;box=sheet.body;dialog.setCanceledOnTouchOutside(true);
        // Keep one full-screen surface and dim layer while switching menu and sheet content.
        dialog.getWindow().setLayout(-1,-1);dialog.getWindow().getDecorView().setSystemUiVisibility(5894);
        dialog.setOnCancelListener(d->{endMenu("cancel");finish();});dialog.setOnKeyListener((d,key,event)->{if(key!=KeyEvent.KEYCODE_BACK&&key!=KeyEvent.KEYCODE_ESCAPE)return false;if(event.getAction()==KeyEvent.ACTION_UP)handleBack();return true;});
        String memberFolder=getIntent().getStringExtra("member-folder");
        if(memberFolder!=null){
            mode="folder-member";
            folderSheets=new AppFolderSheets(this,()->{if(!closing)changed("");});
            if(pkg.isEmpty())folderSheets.addApps(memberFolder,null,folderSheets::dismiss);
            else folderSheets.member(memberFolder,pkg,null,true);
            return;
        }
        if(state!=null&&mode.equals("picker"))picker(pickerFromMenu,replacing);
        else if(state!=null&&mode.equals("cover"))coverMenu();
        else if(state!=null&&mode.equals("unpin"))confirmUnpin();
        else if(state!=null&&mode.equals("uninstall"))confirmUninstall();
        else if(state!=null&&mode.equals("auth"))authorizeUninstall();
        else if("replace".equals(getIntent().getStringExtra("dock-action")))picker(false,true);
        else if("unpin".equals(getIntent().getStringExtra("dock-action")))confirmUnpin();
        else if(getIntent().getBooleanExtra("add",false))picker(false,false);else menu();
        if(waitingForDelete)dialog.hide();
    }
    private String name(String id){
        if(AppFolderStore.isFolder(id)){
            AppFolderStore.Folder folder=new AppFolderStore(this).read().folders.get(id);
            return folder==null?"应用文件夹":folder.name;
        }
        if(HomeAppCatalog.WATCH_TV.equals(id))return "看电视";
        if(HomeAppCatalog.WALLPAPER.equals(id))return "壁纸设置";
        if(HomeAppCatalog.DESKTOP_SETTINGS.equals(id))return "桌面设置";
        if(HomeAppCatalog.MANAGEMENT.equals(id))return SettingsPages.title(SettingsPages.APPS,true);
        try{return new AppNameStore(this).display(id,getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(id,0)).toString());}
        catch(PackageManager.NameNotFoundException e){return id;}
    }
    private AppRepository.App metadata(String id){
        if(id.startsWith("quiet:"))return null;
        try{ApplicationInfo info=getPackageManager().getApplicationInfo(id,0);AppRepository.App app=new AppRepository.App();app.pkg=id;app.label=name(id);
            app.system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;app.installed=AppAvailability.installed(getPackageManager(),info);return app;
        }catch(PackageManager.NameNotFoundException e){return null;}
    }
    private String protection(){AppRepository.App app=metadata(pkg);return app==null?"保留桌面管理入口":new AppOperations(this).protection(app);}
    private boolean canHide(){
        return new HomeVisibilityStore(this).canHide(pkg);
    }
    private void content(String page,String title){
        pickerLoading=false;
        endMenu("open_"+page);
        mode=page;++generation;
        if(page.equals("menu")){
            if(menuBox!=null)sheetContent.removeView(menuBox);sheet.box.setVisibility(View.GONE);
            menuBox=new AppMenu();menuBox.setClickable(true);menuBox.setFocusable(false);
            boolean folderMenu=AppFolderStore.isFolder(pkg);
            MenuBackdrop menuDecoration=new MenuBackdrop(folderMenu);
            DockBackdropDrawable.Background source=backdrop==null?null:(canvas,paint)->drawSheetBackdrop(canvas);
            SettingsSheetBackdrop surface=new SettingsSheetBackdrop(menuBox,unit,source,this::filterSheetBackdrop);
            if(folderMenu)surface.liquidOnly();
            menuBox.setBackgroundDrawable(new LayerDrawable(new Drawable[]{surface,menuDecoration}));
            surface.followWindowFocus();
            menuScroll=new ScrollView(this){
                @Override protected void onScrollChanged(int l,int t,int oldl,int oldt){
                    super.onScrollChanged(l,t,oldl,oldt);
                    menuBox.getBackground().invalidateSelf();
                }
            };
            menuScroll.setVerticalScrollBarEnabled(false);menuScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            box=column();menuScroll.addView(box);
            menuBox.addView(menuScroll,new LinearLayout.LayoutParams(-1,-1));
            sheetContent.addView(menuBox,new FrameLayout.LayoutParams(px(MENU_WIDTH),-2,Gravity.TOP|Gravity.LEFT));return;
        }
        if(menuBox!=null)menuBox.setVisibility(View.GONE);sheet.box.setVisibility(View.VISIBLE);
        TextView navigation=(TextView)sheet.box.findViewWithTag("sheet-close");
        sheet.prompt(false);
        navigation.setText(page.equals("picker")&&pickerFromMenu?"返回":"关闭");
        box=sheet.body;box.removeAllViews();sheet.actions.removeAllViews();sheet.settingsActions(false);sheet.heading.setText(title);sheet.heading.setSingleLine(true);sheet.heading.setEllipsize(android.text.TextUtils.TruncateAt.END);sheet.scroll.scrollTo(0,0);
    }
    private void show(float width,View focus,boolean anchored){
        if(mode.equals("menu")){showMenu(focus);return;}
        sheet.prompt(mode.equals("unpin")||mode.equals("uninstall"));
        sheet.box.getLayoutParams().width=px(width);sheet.show(null);View requested=retainedFocus.isEmpty()?null:sheet.box.findViewWithTag(retainedFocus);if(requested==null||!requested.isEnabled())requested=focus;retainedFocus="";View target=requested;
        sheet.box.post(()->{if(closing)return;if(target!=null){target.requestFocusFromTouch();Rect area=new Rect();target.getDrawingRect(area);target.requestRectangleOnScreen(area,false);}if(retainedScroll>0){sheet.scroll.scrollTo(0,px(retainedScroll));retainedScroll=0;}});
    }
    private Button option(String label,String icon,Runnable action){
        if(mode.equals("menu")){
            Button b=button(label,action);b.setTag("app-menu-"+label);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            // Keep a focus state to suppress the platform highlight. The menu paints its own plate.
            StateListDrawable background=new StateListDrawable();
            background.addState(new int[]{android.R.attr.state_focused},new ColorDrawable(Color.TRANSPARENT));
            background.addState(new int[0],new ColorDrawable(Color.TRANSPARENT));
            b.setBackgroundDrawable(background);
            b.setPadding(px(14),0,px(12),0);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(16));
            b.setOnFocusChangeListener((view,focused)->menuBox.getBackground().invalidateSelf());
            boolean uninstall=label.equals("卸载应用");
            b.setTextColor(new ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled},{android.R.attr.state_focused},{}},
                    uninstall?new int[]{0xffbd7679,0xffb91c1c,0xffff726c}:new int[]{0xff777d88,0xff191d24,0xffeff0f4}));
            if(!icon.isEmpty()){b.setCompoundDrawables(menuIcon(b,icon),null,null,null);b.setCompoundDrawablePadding(px(13));}
            box.addView(b,new LinearLayout.LayoutParams(-1,px(MENU_ROW_HEIGHT)));return b;
        }
        Button b=button(label,action);b.setTag("app-menu-"+label);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setPadding(px(12.96f),0,px(12.96f),0);QuickControlPreviewView.type(b,19.2f,26.88f,unit,UiPalette.TEXT);b.setPadding(px(12.96f),0,px(12.96f),0);b.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));b.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,UiPalette.CONTROL,false,UiPalette.EDGE));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,px(39.3574f));if(box.getChildCount()>0)p.topMargin=px(7.2f);box.addView(b,p);return b;
    }
    private Drawable menuIcon(Button button,String icon){
        Drawable image=androidx.core.graphics.drawable.DrawableCompat.wrap(new QuickControlIcon(icon)).mutate();
        androidx.core.graphics.drawable.DrawableCompat.setTintList(image,button.getTextColors());
        image.setBounds(0,0,px(12),px(12));
        return image;
    }
    private void menu(){
        content("menu",name(pkg));
        populateMenu();
    }
    private void switchDockMenu(boolean more){
        pickerLoading=false;
        ++generation;
        moreActions=more;
        if(!more)retainedFocus="app-menu-"+MORE_ACTIONS;
        box.removeAllViews();
        menuScroll.scrollTo(0,0);
        populateMenu();
    }
    private void populateMenu(){
        if(moreActions){
            option("返回","arrow-left",()->switchDockMenu(false));
            show(200,appManagementOptions(),true);
            return;
        }
        Button first=!fromDock&&new DesktopSettingsStore(this).recentApps()?null:option("移动","move",()->{setResult(RESULT_OK,new Intent().putExtra("action","move").putExtra("package",pkg).putExtra("dock",fromDock));finish();});
        DockStore dock=new DockStore(this);
        boolean canAdd=dock.loadAvailable().size()<dock.capacity();
        if(AppFolderStore.isFolder(pkg)){
            Button home=option(fromDock?"移除首页位置":"添加到首页",fromDock?"pin-off":"pin",()->{
                if(fromDock)confirmUnpin();else pin(pkg);
            });
            home.setEnabled(fromDock||canAdd);
            option("管理文件夹","folder",()->{
                openFolderSheet("管理文件夹");
                folderSheets.desktopDetails(pkg);
            });
            show(200,first==null?firstEnabledMenuOption():first,true);return;
        }
        if(fromDock){
            option(REPLACE_APP,"replace",()->picker(true,true));
            option(ADD_APP,"plus",()->picker(true,false)).setEnabled(canAdd);
        }
        AppFolderStore folders=new AppFolderStore(this);
        if(folders.canGroup(folders.read(),pkg))option("移到文件夹","folder",()->{
            openFolderSheet("移到文件夹");
            folderSheets.destination(pkg,null,(id,notice)->{
                closing=true;
                folderSheets.dismiss();setResult(RESULT_OK,new Intent().putExtra("action","folder-moved").putExtra("package",id).putExtra("feedback",notice).putExtra("feedback-success",true));finish();
            });
        });
        Button home=option(fromDock?"移除首页位置":"添加到首页",fromDock?"pin-off":"pin",()->{if(fromDock)confirmUnpin();else pin(pkg);});home.setEnabled(fromDock||canAdd);
        if(fromDock){
            Button more=option(MORE_ACTIONS,"more",()->switchDockMenu(true));
            more.setCompoundDrawables(more.getCompoundDrawables()[0],null,menuIcon(more,"chevron-right"),null);
        }else appManagementOptions();
        show(200,first==null?firstEnabledMenuOption():first,true);
    }
    private View firstEnabledMenuOption(){
        if(box==null)return null;
        for(int i=0;i<box.getChildCount();i++){
            View child=box.getChildAt(i);
            if(child.isEnabled()&&child.isFocusable())return child;
        }
        return null;
    }
    private Button appManagementOptions(){
        if(!moreActions)option("隐藏","eye-off",this::hide).setEnabled(canHide());
        Button cover=option("更换图标","image",this::coverMenu);
        cover.setEnabled(AppCoverPolicy.allowed(this,pkg));
        Button manage=option("管理此应用","layout-grid",()->{
            startActivity(new Intent(this,AppManagementActivity.class).putExtra("management-page",SettingsPages.APPS).putExtra("selected-package",pkg).putExtra("backdrop",backdrop));
            finish();
        });
        if(moreActions)option("隐藏","eye-off",this::hide).setEnabled(canHide());
        option("卸载应用","trash",this::authorizeUninstall).setEnabled(!pkg.startsWith("quiet:")&&!pkg.isEmpty()&&protection().isEmpty());
        return cover.isEnabled()?cover:manage;
    }
    private void openFolderSheet(String action){
        View source=menuBox.findViewWithTag("app-menu-"+action);
        endMenu("open_folder_sheet");
        dialog.hide();
        folderSheets=new AppFolderSheets(this,()->{
            if(!closing&&!isFinishing())showMenu(source);
        });
    }

    private SurfaceDrawable menuSurface(int top,int bottom,int stroke,float radius){
        SurfaceDrawable shape=new SurfaceDrawable(unit,GradientDrawable.Orientation.TL_BR,new int[]{top,bottom});
        shape.setCornerRadius(radius*unit);
        shape.setStroke(Math.max(1,px(.5f)),stroke);
        return shape;
    }
    private void showMenu(View focus){
        if(fromDock)positionDockMenu();
        View requested=retainedFocus.isEmpty()?null:menuBox.findViewWithTag(retainedFocus);
        if(requested==null||!requested.isEnabled())requested=focus;
        if(requested==null||!requested.isEnabled())requested=firstEnabledMenuOption();
        retainedFocus="";
        AppMenu current=menuBox;
        View target=requested;
        current.record("show","");
        OneShotPreDrawListener.add(current,()->focusMenu(current,target));
        dialog.show();
    }
    private void positionDockMenu(){
        android.util.DisplayMetrics display=getResources().getDisplayMetrics();
        int anchorX=getIntent().getIntExtra("anchor-x",display.widthPixels/2);
        int anchorTop=getIntent().getIntExtra("anchor-y",display.heightPixels/2);
        int menuBottom=Math.max(0,Math.min(display.heightPixels,anchorTop)-px(MENU_GAP));
        int available=menuBottom-Math.min(px(MENU_PADDING),menuBottom/2);
        FrameLayout.LayoutParams position=(FrameLayout.LayoutParams)menuBox.getLayoutParams();
        position.height=sizeMenu(available);
        position.leftMargin=Math.max(px(16),Math.min(display.widthPixels-px(216),anchorX-px(100)));
        position.topMargin=menuBottom-position.height;
        menuBox.setLayoutParams(position);
    }
    private void positionSecondScreenMenu(int width,int height){
        int horizontalInset=Math.min(px(MENU_PADDING),width/4),verticalInset=Math.min(px(MENU_PADDING),height/4);
        Rect viewport=new Rect(horizontalInset,verticalInset,width-horizontalInset,height-verticalInset);
        Rect anchor=getIntent().getParcelableExtra("anchor-bounds");
        if(anchor!=null){
            int[] origin=new int[2];
            sheetContent.getLocationOnScreen(origin);
            anchor=new Rect(anchor);
            anchor.offset(-origin[0],-origin[1]);
        }
        int desiredHeight=box.getChildCount()*px(MENU_ROW_HEIGHT)+2*px(MENU_PADDING);
        Rect bounds=secondScreenMenuBounds(viewport,anchor,px(MENU_WIDTH),desiredHeight,px(MENU_GAP));
        sizeMenu(bounds.height());
        FrameLayout.LayoutParams position=(FrameLayout.LayoutParams)menuBox.getLayoutParams();
        position.width=bounds.width();
        position.height=bounds.height();
        position.leftMargin=bounds.left;
        position.topMargin=bounds.top;
        // The parent is about to measure the menu with these parameters.
    }
    static Rect secondScreenMenuBounds(Rect viewport,Rect anchor,int width,int height,int gap){
        width=Math.min(width,viewport.width());
        height=Math.min(height,viewport.height());
        Rect card=anchor==null?new Rect():new Rect(anchor);
        int x=viewport.centerX()-width/2,y=viewport.centerY()-height/2;
        if(!card.isEmpty()&&card.intersect(viewport)){
            int centeredX=Math.max(viewport.left,Math.min(viewport.right-width,card.centerX()-width/2));
            int centeredY=Math.max(viewport.top,Math.min(viewport.bottom-height,card.centerY()-height/2));
            int above=card.top-viewport.top,below=viewport.bottom-card.bottom;
            int left=card.left-viewport.left,right=viewport.right-card.right;
            if(above-gap>=height){x=centeredX;y=card.top-gap-height;}
            else if(below-gap>=height){x=centeredX;y=card.bottom+gap;}
            else if(Math.max(left,right)-gap>=width){
                x=right>=left?card.right+gap:card.left-gap-width;
                y=centeredY;
            }else if(Math.max(above,below)>0){
                // Keep the rows readable in a bounded scroll area if a full menu cannot fit.
                int space=Math.max(above,below),spacing=Math.min(gap,space/4);
                height=Math.min(height,space-spacing);
                x=centeredX;
                y=below>above?card.bottom+spacing:card.top-spacing-height;
            }else if(Math.max(left,right)>0){
                int space=Math.max(left,right),spacing=Math.min(gap,space/4);
                width=Math.min(width,space-spacing);
                x=right>=left?card.right+spacing:card.left-spacing-width;
                y=centeredY;
            }
        }
        return new Rect(x,y,x+width,y+height);
    }
    private int sizeMenu(int available){
        int count=box.getChildCount(),normalRow=px(MENU_ROW_HEIGHT);
        // Tighten padding before shortening rows and scroll when the minimum row height will not fit.
        int padding=Math.max(Math.min(px(MENU_MIN_PADDING),available/4),
                Math.min(px(MENU_PADDING),(available-count*normalRow)/2));
        int rowHeight=Math.max(px(MENU_MIN_ROW_HEIGHT),Math.min(normalRow,(available-2*padding)/count));
        menuBox.setPadding(px(MENU_PADDING),padding,px(MENU_PADDING),padding);
        for(int i=0;i<count;i++)box.getChildAt(i).getLayoutParams().height=rowHeight;
        return Math.min(available,count*rowHeight+2*padding);
    }
    private void focusMenu(LinearLayout current,View target){
        current.post(()->{
            if(closing||current!=menuBox||current.getVisibility()!=View.VISIBLE)return;
            if(retainedScroll>0){menuScroll.scrollTo(0,px(retainedScroll));retainedScroll=0;}
            if(target!=null){
                target.requestFocusFromTouch();
                Rect area=new Rect();
                target.getDrawingRect(area);
                target.requestRectangleOnScreen(area,true);
            }
        });
    }
    private void endMenu(String reason){
        if(menuBox!=null&&!menuBox.ended){
            menuBox.record("close"," reason="+reason);
            menuBox.ended=true;
        }
    }
    private final class AppMenu extends LinearLayout {
        private final long openedAt=SystemClock.uptimeMillis();
        private final int attempt=generation;
        private boolean laidOut,drawn,ended;

        AppMenu(){
            super(HomeAppActionsActivity.this);
            setOrientation(VERTICAL);
            setClipChildren(false);
        }

        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
            super.onLayout(changed,left,top,right,bottom);
            if(!laidOut&&!ended){laidOut=true;record("layout","");}
        }
        @Override public void onWindowFocusChanged(boolean focused){
            super.onWindowFocusChanged(focused);
            if(!ended)record("focus"," focused="+focused);
        }
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            if(!drawn&&!ended){drawn=true;record("draw"," evidence=view_draw_callback");}
        }
        private void record(String stage,String detail){
            DiagnosticLog.info("home.app_menu."+stage,"instance="+instance+" menu="+attempt+" dock="+fromDock
                    +" elapsedMs="+(SystemClock.uptimeMillis()-openedAt)+" viewport="+sheetContent.getMeasuredWidth()+"x"+sheetContent.getMeasuredHeight()
                    +" size="+getWidth()+"x"+getHeight()+" left="+getLeft()+" top="+getTop()+" shown="+isShown()
                    +" windowFocus="+hasWindowFocus()+" itemFocus="+hasFocus()+" laidOut="+laidOut+" drawn="+drawn+detail);
        }
    }
    private final class MenuBackdrop extends Drawable {
        private final boolean folderMenu;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final RectF area=new RectF();
        private final Path clip=new Path(),outline=new Path();
        private final Paint focusPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect focusRow=new Rect();
        private final RectF focusArea=new RectF();
        private final int[] location=new int[2];
        private final SurfaceDrawable fallback;
        private final float stroke=Math.max(1,px(.5f));
        private Shader tint;
        MenuBackdrop(boolean folderMenu){
            this.folderMenu=folderMenu;
            fallback=folderMenu?menuSurface(0xff30343e,0xff23272f,0x38ffffff,SurfaceCorners.PANEL):null;
        }
        @Override protected void onBoundsChange(Rect bounds){
            area.set(bounds);
            float radius=SurfaceCorners.radius(area,SurfaceCorners.PANEL*unit,unit);
            SurfaceCorners.path(clip,area,radius);
            if(!folderMenu)return;
            fallback.setBounds(bounds);
            area.inset(stroke/2,stroke/2);
            SurfaceCorners.path(outline,area,radius-stroke/2);
            tint=bounds.isEmpty()?null:new LinearGradient(0,bounds.top,0,bounds.bottom,0x30e6e8ec,0x202c3038,Shader.TileMode.CLAMP);
        }
        @Override public void draw(Canvas canvas){
            if(clip.isEmpty())return;
            if(folderMenu&&!GlassStyle.liquidActive()){
                if(backdrop==null||!GlassStyle.get(HomeAppActionsActivity.this).rendering())fallback.draw(canvas);
                else drawFolderGlass(canvas);
            }
            drawFocus(canvas);
        }
        private void drawFolderGlass(Canvas canvas){
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x18000000);
            int save=canvas.save();
            canvas.translate(0,2*unit);
            canvas.drawPath(clip,paint);
            canvas.restoreToCount(save);

            save=canvas.save();
            canvas.clipPath(clip);
            menuBox.getLocationOnScreen(location);
            canvas.translate(-location[0],-location[1]);
            paint.setAlpha(255);
            canvas.drawBitmap(backdrop,null,new RectF(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels),paint);
            canvas.restoreToCount(save);

            paint.setShader(tint);
            canvas.drawPath(clip,paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(0x66ffffff);
            canvas.drawPath(outline,paint);
        }
        private void drawFocus(Canvas canvas){
            View focused=menuScroll.findFocus();
            if(!(focused instanceof Button))return;
            focused.getDrawingRect(focusRow);
            menuBox.offsetDescendantRectToMyCoords(focused,focusRow);

            // Match the visible side gaps to the vertical padding without resizing the rows.
            int inset=Math.max(px(MENU_MIN_PADDING),menuBox.getPaddingTop());
            focusArea.set(inset,focusRow.top,menuBox.getWidth()-inset,focusRow.bottom);
            float radius=SurfaceCorners.CARD*unit;
            focusPaint.setColor(GlassStyle.liquidActive()?Color.WHITE:0xffeff0f4);
            int save=canvas.save();
            canvas.clipRect(0,menuScroll.getTop(),menuBox.getWidth(),menuScroll.getBottom());
            canvas.clipPath(clip);
            SurfaceCorners.draw(canvas,focusArea,radius,radius,focusPaint);
            canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(ColorFilter filter){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private void changed(String focus){setResult(RESULT_OK,new Intent().putExtra("action","changed").putExtra("package",focus));finish();}
    private void changed(String focus,String notice,boolean success){setResult(RESULT_OK,new Intent().putExtra("action","changed").putExtra("package",focus).putExtra("feedback",notice).putExtra("feedback-success",success));finish();}
    private void failure(String message){if(dialog!=null&&dialog.isShowing()){error(message);return;}content("notice","未完成");box.addView(muted(message,14));Button close=option("返回","arrow-left",this::handleBack);show(400,close,false);}
    private void hide(){HomeVisibilityStore visibility=new HomeVisibilityStore(this);String reason=visibility.hideProblem(pkg);if(!reason.isEmpty()){failure(reason);return;}if(visibility.hide(pkg))changed("","已隐藏，可在隐藏应用中恢复",true);else failure("保存失败，请重试");}
    private void confirmUnpin(){
        if(!fromDock||!new DockStore(this).loadAvailable().contains(pkg)){failure("首页位置已变化，请重新选择");return;}
        content("unpin","移除首页位置？");
        LinearLayout identity=row();identity.setGravity(Gravity.CENTER_VERTICAL);
        ResolveInfo entry=new HomeAppCatalog(this).find(pkg);Bitmap artwork=entry==null?HomeEntryArtwork.render(this,name(pkg),pkg):AppArtwork.load(this,entry);
        DesktopSettingsStore appearance=new DesktopSettingsStore(this);boolean rectangle="rectangle".equals(appearance.iconShape());
        ImageView image=new ImageView(this);image.setImageDrawable(new AppShapeDrawable(artwork,"circle".equals(appearance.iconShape()),AppArtwork.displayedAsContain(this,pkg)));image.setScaleType(ImageView.ScaleType.FIT_XY);image.setContentDescription(name(pkg));identity.addView(image,new LinearLayout.LayoutParams(px(78),px(rectangle?44:78)));
        LinearLayout copy=column();TextView title=label(name(pkg),18);QuickControlPreviewView.type(title,24,33.6f,unit,UiPalette.TEXT);title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(title,new LinearLayout.LayoutParams(-1,-2));
        TextView description=muted("应用和数据保留，可在「全部应用」中找到。",12);QuickControlPreviewView.type(description,17.28f,27.2f,unit,UiPalette.SECONDARY);copy.addView(description,new LinearLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=px(12.96f);identity.addView(copy,cp);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);ip.topMargin=px(12.96f);box.addView(identity,ip);
        sheet.settingsActions(true);Button cancel=sheet.action("取消",this::handleBack);cancel.setTag("app-unpin-cancel");
        Button confirm=sheet.action("移除",this::unpin);confirm.setTag("app-unpin-confirm");confirm.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,UiPalette.SELECTED,false,0x4dffffff));show(560,cancel,false);
    }
    private void unpin(){
        synchronized(DesktopSettingsStore.MUTATIONS){
            ArrayList<String> values=new DockStore(this).load();
            if(!values.remove(pkg)){failure("首页位置已变化，请重新选择");return;}
            if(new DockStore(this).saveOrder(values)){
                PhoneSettingsSession.get(this).configurationChanged();
                changed("","已从首页移除，应用保留",true);
            }else failure("保存失败，请重试");
        }
    }
    private void pin(String id){synchronized(DesktopSettingsStore.MUTATIONS){
        if(AppFolderStore.isFolder(id)){
            try{new AppFolderStore(this).change("pin",id,"");PhoneSettingsSession.get(this).configurationChanged();changed(id,"已添加到首页",true);}
            catch(java.io.IOException failure){failure(failure.getMessage());}
            return;
        }
        ArrayList<String> values=new DockStore(this).loadAvailable();
        if(!available(id)){failure("应用状态已变化，请重新选择");return;}
        if(values.contains(id)){changed(id);return;}
        candidate=id;if(values.size()>=new DockStore(this).capacity()){menu();return;}
        values.add(id);if(new DockStore(this).saveOrder(values))changed(id,"已添加到首页",true);else failure("保存失败，请重试");
    }
    }
    private void replace(String id){
        synchronized(DesktopSettingsStore.MUTATIONS){
            DockStore dock=new DockStore(this);
            ArrayList<String> pinned=dock.load();
            List<HomeAppCatalog.Entry> available=new HomeAppCatalog(this).desktop(pinned);
            int visiblePosition=HomeAppCatalog.pinnedIds(available,pinned).indexOf(pkg);
            if(!fromDock||visiblePosition<0||visiblePosition>=dock.capacity()){
                failure("首页位置已变化，请重新选择");
                return;
            }
            if(!canChooseApp(pinned,id)||!containsApp(available,id)){
                failure("应用状态已变化，请重新选择");
                return;
            }
            // Replace the saved position without dropping temporarily hidden entries.
            pinned.set(pinned.indexOf(pkg),id);
            if(!dock.saveOrder(pinned)){
                failure("保存失败，请重试");
                return;
            }
            PhoneSettingsSession.get(this).configurationChanged();
            setResult(RESULT_OK,new Intent().putExtra("action",DOCK_REPLACED).putExtra("package",id)
                .putExtra("feedback","首页应用已替换").putExtra("feedback-success",true));
            finish();
        }
    }
    private boolean available(String id){return containsApp(new HomeAppCatalog(this).desktop(new DockStore(this).load()),id);}
    private static boolean containsApp(List<HomeAppCatalog.Entry> entries,String id){
        for(HomeAppCatalog.Entry entry:entries)if(id.equals(entry.id))return true;
        return false;
    }
    private static boolean canChooseApp(List<String> pinned,String id){
        return !AppFolderStore.isFolder(id)&&!pinned.contains(id);
    }
    interface Loader<T>{T load(String id);}
    interface CancelSignal{boolean cancelled();}
    interface Ready<T>{void onReady(String id,T value);}
    static boolean shouldIgnorePickerRequest(boolean loading,String currentMode,boolean currentFromMenu,boolean currentReplace,boolean fromMenu,boolean replace){
        return loading&&"picker".equals(currentMode)&&currentFromMenu==fromMenu&&currentReplace==replace;
    }
    static <T> T loadArtworkSafely(String id,Loader<T> primary,Loader<T> fallback){
        try{
            T result=primary==null?null:primary.load(id);
            if(result!=null)return result;
        }catch(RuntimeException|OutOfMemoryError ignored){}
        try{
            return fallback==null?null:fallback.load(id);
        }catch(RuntimeException|OutOfMemoryError ignored){
            return null;
        }
    }
    static <T> int loadMissingArtwork(List<String> ids,CancelSignal cancel,Loader<T> primary,Loader<T> fallback,Ready<T> onReady){
        int count=0;
        for(String id:ids){
            if(cancel.cancelled())break;
            T value=loadArtworkSafely(id,primary,fallback);
            if(value!=null&&!cancel.cancelled()){
                onReady.onReady(id,value);
                count++;
            }
        }
        return count;
    }
    private Drawable pickerPlaceholder(boolean circle){
        GradientDrawable shape=new GradientDrawable();
        if(circle)shape.setShape(GradientDrawable.OVAL);
        else shape.setCornerRadius(SurfaceCorners.CARD*unit);
        shape.setColor(0x14ffffff);
        return shape;
    }
    private void picker(boolean fromMenu,boolean replace){
        if(shouldIgnorePickerRequest(pickerLoading,mode,pickerFromMenu,replacing,fromMenu,replace))return;
        pickerFromMenu=fromMenu;
        replacing=replace;
        content("picker",replace?REPLACE_APP:ADD_APP);
        pickerLoading=true;
        final int request=generation;
        final long startedAt=SystemClock.uptimeMillis();
        LinearLayout.LayoutParams loadingSize=new LinearLayout.LayoutParams(-2,-2);
        loadingSize.gravity=Gravity.CENTER_HORIZONTAL;
        box.addView(OperationFeedback.loading(center(tr("正在加载应用","Loading apps"),16),true),loadingSize);
        show(707.82f,sheet.box.findViewWithTag("sheet-close"),false);
        final HashMap<String,Bitmap> existing=new HashMap<>(pictures);
        worker.execute(()->{
            ArrayList<HomeAppCatalog.Entry> choices=new ArrayList<>();
            HashMap<String,Bitmap> readyArtwork=new HashMap<>();
            ArrayList<HomeAppCatalog.Entry> missing=new ArrayList<>();
            String error=null;
            try{
                if(isFinishing()||UiCompat.destroyed(this)||request!=generation)return;
                ArrayList<String> pinned=new DockStore(this).load();
                for(HomeAppCatalog.Entry entry:new HomeAppCatalog(this).desktop(pinned)){
                    if(request!=generation)return;
                    if(!canChooseApp(pinned,entry.id))continue;
                    choices.add(entry);
                    Bitmap cached=existing.get(entry.id);
                    if(cached==null||cached.isRecycled())cached=HomeActivity.previewArtwork(this,entry.id);
                    if(cached!=null&&!cached.isRecycled())readyArtwork.put(entry.id,cached);
                    else missing.add(entry);
                }
            }catch(RuntimeException|OutOfMemoryError e){
                error="无法读取应用列表";
            }
            final String problem=error;
            runOnUiThread(()->{
                if(isFinishing()||UiCompat.destroyed(this)||request!=generation)return;
                pickerLoading=false;
                if(problem!=null){
                    box.removeAllViews();
                    box.addView(center(problem,16));
                    failure(problem);
                    return;
                }
                pictures.putAll(readyArtwork);
                DiagnosticLog.info("home.app_picker.ready","instance="+instance+" replace="+replacing
                        +" choices="+choices.size()+" cached="+readyArtwork.size()
                        +" pending="+missing.size()+" elapsedMs="+(SystemClock.uptimeMillis()-startedAt));
                populatePickerGrid(choices,request,missing);
            });
        });
    }
    private void populatePickerGrid(List<HomeAppCatalog.Entry> choices,int request,List<HomeAppCatalog.Entry> missing){
        box.removeAllViews();
        sheet.scroll.scrollTo(0,0);
        LinearLayout grid=column();grid.setClipChildren(false);grid.setClipToPadding(false);box.addView(grid,new LinearLayout.LayoutParams(-1,-2));LinearLayout line=null;View first=null;DesktopSettingsStore appearance=new DesktopSettingsStore(this);String iconShape=appearance.iconShape();boolean rectangle="rectangle".equals(iconShape);boolean circle="circle".equals(iconShape);
        HashMap<String,ImageView> pendingViews=new HashMap<>();
        for(int i=0;i<choices.size();i++){
            HomeAppCatalog.Entry entry=choices.get(i);if(i%4==0){line=row();line.setGravity(Gravity.TOP);line.setClipChildren(false);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);if(i>0)rp.topMargin=px(10.56f);grid.addView(line,rp);}
            LinearLayout card=column();card.setGravity(Gravity.CENTER_HORIZONTAL);card.setFocusable(true);card.setFocusableInTouchMode(true);card.setClickable(true);card.setTag("app-choice-"+entry.id);card.setId(androidx.core.view.ViewCompat.generateViewId());card.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);card.setPadding(px(10.35f),px(10.35f),px(10.35f),px(10.35f));card.setBackgroundDrawable(new SettingsFocusDrawable(unit,8.64f,0x06ffffff,false,0x22ffffff));card.setContentDescription("选择 "+entry.label);
            ImageView image=new ImageView(this);
            Bitmap artwork=pictures.get(entry.id);
            if(artwork!=null&&!artwork.isRecycled())image.setImageDrawable(new AppShapeDrawable(artwork,circle,AppArtwork.displayedAsContain(this,entry.id)));
            else{
                image.setImageDrawable(pickerPlaceholder(circle));
                pendingViews.put(entry.id,image);
            }
            image.setScaleType(ImageView.ScaleType.FIT_XY);card.addView(image,new LinearLayout.LayoutParams(-1,px(rectangle?78.164f:138.96f)));
            TextView title=center(entry.label,12);QuickControlPreviewView.type(title,15.36f,21.5f,unit,UiPalette.TEXT);title.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));title.setDuplicateParentStateEnabled(true);title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,px(16.125f));tp.topMargin=px(7.68f);card.addView(title,tp);
            card.setOnClickListener(v->KeyFeedback.clicked(v,()->{if(replacing)replace(entry.id);else pin(entry.id);}));SettingsTouchClick.attach(card);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);if(i%4>0)cp.leftMargin=px(10.56f);line.addView(card,cp);if(first==null||entry.id.equals(candidate))first=card;
            if(i==choices.size()-1)for(int n=i%4+1;n<4;n++){LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,1,1);sp.leftMargin=px(10.56f);line.addView(new View(this),sp);}
        }
        if(choices.isEmpty())box.addView(center(replacing?"没有可替换的应用":"所有可用应用已在首页",16));
        show(707.82f,first==null?sheet.box.findViewWithTag("sheet-close"):first,false);
        if(missing.isEmpty()||pendingViews.isEmpty())return;
        final HashMap<String,HomeAppCatalog.Entry> missingById=new HashMap<>();
        final ArrayList<String> missingIds=new ArrayList<>(missing.size());
        for(HomeAppCatalog.Entry entry:missing){
            if(pendingViews.containsKey(entry.id)){
                missingById.put(entry.id,entry);
                missingIds.add(entry.id);
            }
        }
        worker.execute(()->loadMissingArtwork(missingIds,
                ()->isFinishing()||UiCompat.destroyed(this)||request!=generation,
                id->{
                    Bitmap preview=HomeActivity.previewArtwork(this,id);
                    if(preview!=null&&!preview.isRecycled())return preview;
                    HomeAppCatalog.Entry entry=missingById.get(id);
                    if(entry==null)return null;
                    return entry.info==null?HomeEntryArtwork.render(this,entry.label,entry.id):AppArtwork.load(this,entry.info);
                },
                id->{
                    HomeAppCatalog.Entry entry=missingById.get(id);
                    return entry==null?null:HomeEntryArtwork.render(this,entry.label,entry.id);
                },
                (id,bitmap)->runOnUiThread(()->{
                    if(isFinishing()||UiCompat.destroyed(this)||request!=generation||bitmap.isRecycled())return;
                    pictures.put(id,bitmap);
                    ImageView target=pendingViews.get(id);
                    if(target!=null)target.setImageDrawable(new AppShapeDrawable(bitmap,circle,AppArtwork.displayedAsContain(this,id)));
                })));
    }

    private void authorizeUninstall(){
        if(!protection().isEmpty()){failure(protection());return;}
        confirmUninstall();
    }
    private void confirmUninstall(){
        AppRepository.App app=metadata(pkg);if(app==null||!app.installed||!protection().isEmpty()){failure("应用状态已变化，不能卸载");return;}
        content("uninstall","卸载应用？");sheet.text(name(pkg));TextView warning=muted(app.system?"请在「应用与图标」中查看此系统应用的卸载选项。":"将卸载此应用并删除当前用户的应用数据，无法恢复。",12);QuickControlPreviewView.type(warning,14.464f,23.8656f,unit,UiPalette.SECONDARY);box.addView(warning);sheet.settingsActions(true);Button cancel=sheet.action("取消",this::handleBack);
        Button confirm=sheet.action(app.system?SettingsPages.title(SettingsPages.APPS,true):"卸载",()->{
            AppRepository.App latest=metadata(pkg);
            if(latest==null||!latest.installed||latest.system!=app.system||!protection().isEmpty()||new ChildModeStore(this).hidden(pkg)){failure("应用状态已变化，请重新确认");return;}
            if(app.system){startActivity(new Intent(this,AppManagementActivity.class).putExtra("selected-package",pkg));finish();return;}
            ChildModeAuth.uninstall(this,pkg,stamp->{
                try{new ChildModeStore(this).requireUninstallAuthorization(pkg,stamp);}catch(java.io.IOException error){failure(error.getMessage());return;}
                Intent intent=new Intent(Intent.ACTION_DELETE,Uri.parse("package:"+pkg)).putExtra(Intent.EXTRA_RETURN_RESULT,true);
                waitingForDelete=true;
                if(ExternalActivityLauncher.dispatch("entry=app.uninstall "+DiagnosticLog.intent(intent),()->startActivityForResult(intent,DELETE)))dialog.dismiss();
                else{waitingForDelete=false;failure("系统卸载入口不可用，应用已保留");}
            },()->cancel.requestFocusFromTouch());
        });confirm.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,UiPalette.SELECTED,false,0x4dffffff));show(537.6f,cancel,false);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=DELETE)return;
        waitingForDelete=false;
        AppRepository.App current=metadata(pkg);
        boolean removed=current==null||!current.installed;
        DiagnosticLog.info("home.app_menu.uninstall_result","instance="+instance+" systemResult="+result+" removed="+removed);
        if(removed){new DockStore(this).remove(pkg);new HomeOrderStore(this).remove(pkg);new HomeVisibilityStore(this).remove(pkg);}
        changed("",removed?"应用已卸载":result==RESULT_CANCELED?"已取消卸载":"卸载尚未完成，请核对应用状态",removed);
    }
    private void coverMenu(){
        startActivity(new Intent(this,DesktopSettingsActivity.class).putExtra("management-page",SettingsPages.APPS).putExtra("open-app-icon",true).putExtra("selected-package",pkg).putExtra("backdrop",backdrop));finish();
    }
    @Override public void handleBack(){
        KeyFeedback.back(this);
        if(mode.equals("menu")&&moreActions)switchDockMenu(false);
        else if(mode.equals("picker")&&pickerFromMenu){
            retainedFocus="app-menu-"+(replacing?REPLACE_APP:ADD_APP);
            menu();
        }else if(mode.equals("unpin")&&getIntent().hasExtra("dock-action"))finish();
        else if(mode.equals("unpin")||mode.equals("uninstall")){
            if(moreActions)retainedFocus="app-menu-卸载应用";
            menu();
        }
        else{endMenu("back");finish();}
    }
    @Override public void finish(){endMenu("finish");super.finish();}
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putString("app-menu-package",pkg);
        state.putBoolean("app-menu-dock",fromDock);
        state.putString("app-menu-mode",mode);
        state.putBoolean("app-menu-more",moreActions);
        state.putBoolean("app-menu-from-menu",pickerFromMenu);
        state.putBoolean("app-menu-replace",replacing);
        state.putString("app-menu-candidate",candidate);
        state.putBoolean("app-menu-waiting-delete",waitingForDelete);
        View focus=dialog.getCurrentFocus();
        state.putString("app-menu-focus",focus!=null&&focus.getTag() instanceof String?(String)focus.getTag():"");
        ScrollView scroll=mode.equals("menu")?menuScroll:sheet.scroll;
        if(scroll!=null)state.putFloat("app-menu-scroll",scroll.getScrollY()/unit);
    }
    @Override protected void onStop(){super.onStop();if(!waitingForDelete&&!isChangingConfigurations())finish();}
    @Override protected void onDestroy(){endMenu("destroy");closing=true;if(folderSheets!=null)folderSheets.dismiss();++generation;ChildModeAuth.dismiss(this);if(dialog!=null)dialog.dismiss();worker.shutdown();super.onDestroy();}
}
