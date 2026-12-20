package home.quiet.tv;

import android.animation.ValueAnimator;
import android.os.Build;
import android.view.*;

/** Focus motion follows settings-focus.css; committed selection never scales a control. */
final class SettingsFocusMotion {
    private SettingsFocusMotion(){}
    static boolean reduced(){return BuildConfig.LEGACY_19||Build.VERSION.SDK_INT>=26&&!Api26.enabled();}
    private static final ViewTreeObserver.OnGlobalFocusChangeListener FOCUS=(before,after)->{update(before,false);update(after,true);};
    static void attach(View root){
        // Re-showing the same sheet keeps its observer.
        ViewTreeObserver observer=root.getViewTreeObserver();
        observer.removeOnGlobalFocusChangeListener(FOCUS);
        observer.addOnGlobalFocusChangeListener(FOCUS);
    }
    static void update(View view,boolean focused){
        if(view==null)return;
        if(view.getBackground() instanceof DockBackdropDrawable){
            DockBackdropDrawable surface=(DockBackdropDrawable)view.getBackground();
            if(surface.capsule()){
                boolean raised=focused&&!reduced();
                if(Build.VERSION.SDK_INT>=21)Api21.headerShadow(view,raised&&!surface.lightGlassControl());
                scale(view,(raised?1.12f:1)*(view.isPressed()&&!reduced()?.985f:1),view.isPressed());
            }
            return;
        }
        if(!(view.getBackground() instanceof SettingsFocusDrawable)){if(view.getBackground() instanceof android.graphics.drawable.LayerDrawable)scale(view,view.isPressed()&&!reduced()?.985f:1,view.isPressed());return;}
        SettingsFocusDrawable background=(SettingsFocusDrawable)view.getBackground();
        if(background.row()&&view instanceof ViewGroup){row((ViewGroup)view,focused);return;}
        float scale=focused&&!reduced()?(view.getTag() instanceof String&&((String)view.getTag()).startsWith("management-tab-")?1.06f:1.02f):1;
        scale(view,scale*(view.isPressed()&&!reduced()?.985f:1),view.isPressed());
    }
    static void row(ViewGroup row,boolean focused){
        boolean pressed=row.isPressed();
        float target=(focused||pressed)&&!reduced()?(focused?1.02f:1)*(pressed?.985f:1):1;
        for(int i=0;i<row.getChildCount();i++)scale(row.getChildAt(i),target,pressed);
    }
    private static void scale(View view,float scale,boolean pressed){
        UiMotion.scale(view,scale,pressed?80:140);
    }
    @android.annotation.TargetApi(21) private static final class Api21 {
        private static final ViewOutlineProvider HEADER_OUTLINE=new ViewOutlineProvider(){@Override public void getOutline(View view,android.graphics.Outline outline){outline.setOval(0,0,view.getWidth(),view.getHeight());}};
        static void headerShadow(View view,boolean raised){view.setOutlineProvider(HEADER_OUTLINE);view.setElevation(raised?view.getLayoutParams().height*.22f:0);}
    }
    @android.annotation.TargetApi(26) private static final class Api26 {static boolean enabled(){return ValueAnimator.areAnimatorsEnabled();}}
}
