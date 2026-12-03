package home.quiet.tv;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.view.Gravity;
import android.view.View;
import android.os.Build;
import android.content.Context;
import android.app.AlertDialog;

/** Shared remote feedback. Only choices use selected state; actions never latch. */
final class ControlStyle extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private final float unit,radius,verticalInset;
    private final int color,border;
    private final boolean choice,list;
    private int alpha=255;
    private WallpaperController wallpaper;
    private LiquidGlassLens lens;
    private LiquidGlassMaterial material;

    ControlStyle wallpaper(WallpaperController value){wallpaper=value;return this;}
    private ControlStyle(float unit,float radius,int color,int border,boolean choice,boolean list){this(unit,radius,color,border,choice,list,3);}
    private ControlStyle(float unit,float radius,int color,int border,boolean choice,boolean list,float verticalInset){this.unit=unit;this.radius=radius*unit;this.verticalInset=verticalInset*unit;this.color=color;this.border=border;this.choice=choice;this.list=list;}
    static ControlStyle action(float unit,float radius,int color,int border){return new ControlStyle(unit,radius,color,border,false,false);}
    static ControlStyle action(float unit,float radius,int color,int border,float verticalInset){return new ControlStyle(unit,radius,color,border,false,false,verticalInset);}
    static Drawable listRow(float unit,float radius){return new ControlStyle(unit,radius,0,0,false,true);}
    static void useCustomFocus(View view){
        if(Build.VERSION.SDK_INT>=21){
            view.setStateListAnimator(null);
            view.setElevation(0);
            view.setTranslationZ(0);
        }
        if(Build.VERSION.SDK_INT>=26)view.setDefaultFocusHighlightEnabled(false);
    }
    /** Keep the caller's original state colors when it uses a different glass style. */
    static void liquidFocusInk(TextView view){
        ColorStateList original=view.getTextColors();
        java.lang.ref.WeakReference<TextView> owner=new java.lang.ref.WeakReference<>(view);
        view.setTextColor(new ColorStateList(new int[][]{new int[0]},new int[]{original.getDefaultColor()}){
            @Override public boolean isStateful(){return true;}
            @Override public int getColorForState(int[] states,int fallback){
                TextView target=owner.get();
                if(GlassStyle.liquidActive() && target!=null && target.getBackground() instanceof ControlStyle){
                    boolean enabled=false,focused=false,window=false;
                    for(int state:states){
                        if(state==android.R.attr.state_enabled)enabled=true;
                        if(state==android.R.attr.state_focused || state==android.R.attr.state_activated)focused=true;
                        if(state==android.R.attr.state_window_focused)window=true;
                    }
                    if(enabled&&focused&&window)return Color.BLACK;
                }
                return original.getColorForState(states,fallback);
            }
        });
    }

    static void choice(TextView view,float unit,float radius,int color,int border){
        useCustomFocus(view);
        view.setBackgroundDrawable(new ControlStyle(unit,radius,color,border,true,false));
        view.setTextColor(SettingsFocusDrawable.textColors(UiPalette.SECONDARY,UiPalette.INK));
        liquidFocusInk(view);
    }
    static void dialogNavigation(AlertDialog dialog,String title,String label,float unit){
        Context context=dialog.getContext();
        LinearLayout header=new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Math.round(20*unit),Math.round(14*unit),Math.round(20*unit),0);
        TextView heading=new TextView(context);
        heading.setText(title);
        heading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,19.2f*unit);
        heading.setTextColor(UiPalette.TEXT);
        TextView navigation=new KeyFeedback.Button(context);
        navigation.setText(label);
        navigation.setGravity(Gravity.CENTER);
        navigation.setAllCaps(false);
        navigation.setMinimumWidth(0);
        navigation.setMinWidth(0);
        ManagementUi.styleSheetNavigation(navigation,unit);
        navigation.setOnClickListener(v->dialog.dismiss());
        if(dialog.getListView()==null)promptHeader(header,heading,navigation,unit);
        else{
            header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            header.addView(navigation,new LinearLayout.LayoutParams(Math.round(41.2f*unit),Math.round(25.2f*unit)));
        }
        dialog.setCustomTitle(header);
    }
    static void promptHeader(LinearLayout header,TextView heading,TextView close,float unit){
        header.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nav=new LinearLayout.LayoutParams(Math.round(46*unit),Math.round(26*unit));
        nav.gravity=Gravity.END;
        header.addView(close,nav);
        heading.setGravity(Gravity.CENTER);
        heading.setSingleLine(false);
        header.addView(heading,new LinearLayout.LayoutParams(-1,-2));
    }
    static void promptActions(LinearLayout row,float unit){
        row.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        int gap=0,padding=Math.round(17*unit);
        for(int i=0;i<row.getChildCount();i++){
            View child=row.getChildAt(i);
            // Android inserts a flexible spacer between neutral and positive actions.
            if(!(child instanceof TextView)){
                if(child.getLayoutParams() instanceof LinearLayout.LayoutParams &&
                        ((LinearLayout.LayoutParams)child.getLayoutParams()).weight>0)child.setVisibility(View.GONE);
                continue;
            }
            if(child.getVisibility()!=View.VISIBLE)continue;
            TextView button=(TextView)child;
            button.setGravity(Gravity.CENTER);
            button.setAllCaps(false);
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13.5f*unit);
            button.setPadding(padding,0,padding,0);
            button.setMinWidth(Math.round(104*unit));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2,Math.round(36*unit));
            size.leftMargin=gap;
            button.setLayoutParams(size);
            gap=Math.round(10*unit);
        }
    }
    static void dialog(AlertDialog dialog,float unit,DockBackdropDrawable.Background background,java.util.concurrent.Executor filter){
        KeyFeedback.observeAlert(dialog);
        android.view.View panel=dialog.getWindow().getDecorView();
        alertText(panel);
        SettingsSheetBackdrop backdrop=new SettingsSheetBackdrop(panel,unit,background,filter).alertDialog();
        dialog.getWindow().setBackgroundDrawable(backdrop);dialog.getWindow().setDimAmount(SettingsSheetBackdrop.DIM_AMOUNT);backdrop.followWindowFocus();
        TextView message=dialog.findViewById(android.R.id.message);
        if(message!=null){
            message.setGravity(Gravity.CENTER);
            message.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14*unit);
            message.setPadding(Math.round(24*unit),Math.round(6*unit),Math.round(24*unit),Math.round(16*unit));
        }
        LinearLayout actions=null;
        for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
            TextView button=dialog.getButton(which);
            if(button!=null){
                useCustomFocus(button);
                button.setBackgroundDrawable(new SettingsFocusDrawable(unit,24,UiPalette.CONTROL,false,UiPalette.EDGE).liquidControl(GlassStyle.get(button.getContext())));
                button.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
                if(button.getVisibility()==View.VISIBLE&&button.getParent() instanceof LinearLayout)
                    actions=(LinearLayout)button.getParent();
            }
        }
        if(actions!=null){
            int side=Math.round(20*unit);
            actions.setPadding(side,0,side,Math.round(18*unit));
            promptActions(actions,unit);
        }
        if(dialog.getListView()!=null){dialog.getListView().setDivider(null);dialog.getListView().setSelector(listRow(unit,12));}
    }
    static void alertMessageColor(View panel,boolean liquid){
        TextView message=panel.findViewById(android.R.id.message);
        if(message!=null)alertInk(message,liquid?UiPalette.TEXT:UiPalette.SECONDARY);
    }
    private static void alertInk(TextView text,int normal){
        text.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{UiPalette.FAINT,normal}));
    }
    private static void alertText(android.view.View view){
        if(view instanceof TextView&&view.getId()!=android.R.id.message&&!"sheet-close".equals(view.getTag()))alertInk((TextView)view,UiPalette.TEXT);
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++)alertText(group.getChildAt(i));}
    }
    private boolean state(int attr){for(int value:getState())if(value==attr)return true;return false;}
    @Override public boolean isStateful(){return true;}
    @Override public boolean hasFocusStateSpecified(){return true;}
    @Override protected boolean onStateChange(int[] state){invalidateSelf();return true;}
    @Override public void draw(Canvas canvas){
        rect.set(getBounds());float radius=SurfaceCorners.radius(rect,this.radius,unit);
        boolean enabled=state(android.R.attr.state_enabled);
        // HOME supplies activated from its existing directional-navigation model.
        boolean focused=!SettingsFocusDrawable.backdropSampling()&&enabled&&(state(android.R.attr.state_focused)||state(android.R.attr.state_activated))&&state(android.R.attr.state_window_focused);
        boolean selected=choice&&state(android.R.attr.state_selected),pressed=enabled&&state(android.R.attr.state_pressed);
        if(focused && GlassStyle.liquidActive() && getCallback() instanceof TextView){
            TextView label=(TextView)getCallback();
            int ink=label.getTextColors().getColorForState(getState(),label.getCurrentTextColor());
            if(Color.red(ink)<100 && Color.green(ink)<100 && Color.blue(ink)<100){
                paint.setStyle(Paint.Style.FILL);ink(Color.WHITE);
                rect.inset(unit,Math.min(verticalInset,unit));
                SurfaceCorners.draw(canvas,rect,radius,radius,paint);
                return;
            }
        }
        if(wallpaper!=null && wallpaper.liquidDesktop() && getCallback() instanceof View){
            rect.inset(3*unit,verticalInset);
            if(lens==null)lens=new LiquidGlassLens(LiquidGlassLens.Surface.CLEAR_CONTROL);
            if(material==null)material=new LiquidGlassMaterial();
            if(!wallpaper.drawDesktopGlass(canvas,(View)getCallback(),rect,radius,lens,true))
                material.drawBody(canvas,rect,radius,LiquidGlassMaterial.QUICK_PANEL_TINT);
            if(selected||pressed)material.drawBody(canvas,rect,radius,UiPalette.SELECTED);
            material.drawReflection(canvas,rect,radius,unit);
            return;
        }
        if(list){
            rect.set(getBounds());float stroke=Math.max(1,unit);rect.inset(stroke/2,stroke/2);
            paint.setStyle(Paint.Style.FILL);ink(pressed?0x20ffffff:focused?0x14ffffff:state(android.R.attr.state_selected)?UiPalette.CONTROL:Color.TRANSPARENT);
            SurfaceCorners.draw(canvas,rect,Math.max(0,radius-stroke/2),Math.max(0,radius-stroke/2),paint);
            if(focused){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);ink(UiPalette.TEXT);SurfaceCorners.draw(canvas,rect,Math.max(0,radius-stroke/2),Math.max(0,radius-stroke/2),paint);}
            return;
        }
        int fill=choice?(focused?UiPalette.TEXT:selected?UiPalette.SELECTED:color):selected?UiPalette.TEXT:focused&&Color.alpha(color)==0?0x1affffff:color;
        if(pressed)fill=Color.alpha(fill)==0?0xff000000:Color.argb(Math.round(Color.alpha(fill)*.8f),Color.red(fill),Color.green(fill),Color.blue(fill));
        rect.set(getBounds());paint.setStyle(Paint.Style.FILL);
        rect.inset(3*unit,verticalInset);float inner=Math.max(0,radius-3*unit);
        ink(fill);SurfaceCorners.draw(canvas,rect,inner,inner,paint);
        if(border!=0&&!selected){float stroke=Math.max(1,unit);if(verticalInset==0){rect.inset(0,stroke/2);inner=Math.max(0,inner-stroke/2);}paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);ink(border);SurfaceCorners.draw(canvas,rect,inner,inner,paint);}
        if(focused){rect.set(getBounds());float stroke=Math.max(1,unit);rect.inset(stroke/2,stroke/2);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);ink(UiPalette.TEXT);SurfaceCorners.draw(canvas,rect,Math.max(0,radius-stroke/2),Math.max(0,radius-stroke/2),paint);}
    }
    private void ink(int color){paint.setColor(color);paint.setAlpha(Color.alpha(color)*alpha/255);}
    @Override public void setAlpha(int value){alpha=value;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
