package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;

/** One bounded background snapshot supplies the sheet's glass surface. */
final class SettingsSheetBackdrop extends Drawable implements GlassStyle.Listener {
    interface SourceState {
        boolean available();
        boolean preblurred();
    }
    static final float DIM_AMOUNT=0x35/255f;
    static final int DARK_TINT=0x35000000,DARK_SHADE_TOP=0x1f000000,DARK_SHADE_BOTTOM=0x33000000;
    static final int DARK_EDGE=0x4dffffff,DARK_FLAT=0xff202124;
    private static final float SHADOW_RADIUS=7.68f,SHADOW_OFFSET=2.4f;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF area=new RectF();
    private final View panel;
    private Bitmap image;
    private Bitmap shaderImage;
    private BitmapShader imageShader;
    private final Matrix imageMatrix=new Matrix();
    private final Matrix shadeMatrix=new Matrix();
    private Shader shade;
    private LiquidGlassMaterial liquid;
    private LiquidGlassLens edgeLens;
    private boolean refractingSample;
    private float cornerRadius=SurfaceCorners.PANEL;
    private boolean prepared,light,capsule,translucentFallback;
    private QuickControlGlass glass;
    private boolean liquidOnly,alertDialog;
    private Runnable firstFrameReady,pendingReady;
    private volatile int generation;
    private final ManagementUi host;
    private final boolean settingsSheet;
    private final ManagementUi settingsPage;
    private final GlassStyle glassStyle;
    private final DockBackdropDrawable.Background background;
    private SourceState sourceState;
    private final java.util.concurrent.Executor filter;
    private final float unit,screenWidth,screenHeight;
    private final int[] position=new int[2];
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean followFocus,watchingFocus,windowFocused,refreshOnHostBlur,liquidBusy,liquidPending;
    private final ViewTreeObserver.OnPreDrawListener focus=this::windowFrame;
    // Legacy controls may not invalidate on window focus; keep the first capture pending until it arrives.
    private boolean windowFrame(){
        boolean focused=panel.hasWindowFocus();
        if(focused&&!windowFocused){windowFocused=true;prepareForFocusedWindow(()->{if(panel.hasWindowFocus())panel.setAlpha(1f);});}
        else if(!focused){windowFocused=false;if(image==null)panel.getRootView().postInvalidate();}
        return true;
    }
    SettingsSheetBackdrop(ManagementUi ui,View panel){
        this(ui,panel,ui.unit,(canvas,paint)->ui.drawSheetBackdrop(canvas),ui::filterSheetBackdrop);
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){@Override public void onViewAttachedToWindow(View view){ui.watchBackdrop(SettingsSheetBackdrop.this,true);}@Override public void onViewDetachedFromWindow(View view){ui.watchBackdrop(SettingsSheetBackdrop.this,false);}});
    }
    SettingsSheetBackdrop(View panel,float unit,DockBackdropDrawable.Background background,java.util.concurrent.Executor filter){
        this(null,panel,unit,background,filter);
    }
    private SettingsSheetBackdrop(ManagementUi host,View panel,float unit,DockBackdropDrawable.Background background,java.util.concurrent.Executor filter){
        android.content.Context context=panel.getContext();
        while(context instanceof android.content.ContextWrapper && !(context instanceof android.app.Activity))
            context=((android.content.ContextWrapper)context).getBaseContext();
        settingsPage=host instanceof AppManagementActivity ? host :
                context instanceof AppManagementActivity ? (ManagementUi)context : null;
        settingsSheet=settingsPage!=null;
        this.host=host;this.glassStyle=GlassStyle.get(panel.getContext());refractingSample=glassStyle.refracting();glassStyle.observe(this);this.panel=panel;this.unit=unit;this.background=background;this.filter=filter;screenWidth=panel.getResources().getDisplayMetrics().widthPixels;screenHeight=panel.getResources().getDisplayMetrics().heightPixels;
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View view){if(followFocus)watchFocus();}
            @Override public void onViewDetachedFromWindow(View view){if(watchingFocus&&view.getViewTreeObserver().isAlive())view.getViewTreeObserver().removeOnPreDrawListener(focus);watchingFocus=false;windowFocused=false;release();}
        });
    }
    // Plain dialogs and AlertDialogs keep their layouts/listeners; observe their window through the panel.
    void followWindowFocus(){followFocus=true;if(panel.getWindowToken()!=null)watchFocus();}
    private void watchFocus(){if(watchingFocus)return;watchingFocus=true;windowFocused=false;if(background!=null&&image==null&&sampling())panel.setAlpha(0f);panel.getViewTreeObserver().addOnPreDrawListener(focus);panel.invalidate();}
    void release(){if(glass!=null)glass.source(null,false);++generation;liquidBusy=false;liquidPending=false;firstFrameReady=null;pendingReady=null;refreshOnHostBlur=false;shaderImage=null;imageShader=null;edgeLens=null;paint.setShader(null);if(image!=null){image.recycle();image=null;}prepared=false;}
    @Override public void glassChanged(boolean samplingChanged){
        if(alertDialog)ControlStyle.alertMessageColor(panel,glassStyle.mode()==GlassStyle.Mode.LIQUID);
        boolean nextRefracting=glassStyle.refracting();
        if(glass==null&&glassStyle.mode()!=GlassStyle.Mode.LIQUID&&!samplingChanged&&nextRefracting==refractingSample){invalidateSelf();return;}
        refractingSample=nextRefracting;
        Runnable pending=firstFrameReady;
        release();
        shade=null;
        if(!translucentFallback)panel.setAlpha(1f);
        if(panel.getWindowToken()!=null){
            if(pending!=null)prepareFirstFrame(pending);
            else if(sampling()&&panel.isShown()&&panel.hasWindowFocus()
                    &&(!translucentFallback||panel.getAlpha()>0f))prepare(true,null);
        }
        invalidateSelf();
    }
    SettingsSheetBackdrop liquidOnly(){liquidOnly=true;return this;}
    SettingsSheetBackdrop alertDialog(){
        alertDialog=true;
        ControlStyle.alertMessageColor(panel,glassStyle.mode()==GlassStyle.Mode.LIQUID);
        return this;
    }
    private boolean sampling(){return glassStyle.rendering()&&(!liquidOnly||glassStyle.mode()==GlassStyle.Mode.LIQUID);}
    void refresh(){prepare(true,null);}
    void hostWindowFocusLost(){
        if(!refreshOnHostBlur)return;
        refreshOnHostBlur=false;
        if(sampling()&&panel.getWindowToken()!=null&&panel.isShown()&&panel.hasWindowFocus())prepare(true,null);
    }
    void light(){light=true;shade=null;invalidateSelf();}
    boolean refractsEdges(){return image!=null&&refractingSample;}
    SettingsSheetBackdrop cornerRadius(float radius){cornerRadius=radius;invalidateSelf();return this;}
    void quickPanel(QuickControlCards cards){glass=cards.attachGlass(null);}
    SettingsSheetBackdrop capsule(){capsule=true;return this;}
    SettingsSheetBackdrop translucentFallback(){translucentFallback=true;return this;}
    SettingsSheetBackdrop sourceState(SourceState state){sourceState=state;return this;}
    void prepare(){prepare(false,null);}
    void prepareFirstFrame(Runnable complete){
        firstFrameReady=complete;
        prepare(false,()->{firstFrameReady=null;complete.run();});
    }
    boolean ready(){return prepared||!sampling();}
    private Bitmap snapshot(){
        int width=glassStyle.mode()==GlassStyle.Mode.LIQUID?480:320,height=Math.max(1,Math.round(width*screenHeight/screenWidth));
        Bitmap snapshot=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try{
            Canvas canvas=new Canvas(snapshot);
            if(glassStyle.mode()==GlassStyle.Mode.LIQUID)canvas.drawColor(Color.BLACK);
            canvas.scale(width/screenWidth,height/screenHeight);
            SettingsFocusDrawable.sampleBackdrop(()->background.draw(canvas,paint));
            return snapshot;
        }catch(RuntimeException|OutOfMemoryError error){
            snapshot.recycle();
            throw error;
        }
    }
    // Capture only after the dialog owns window focus: the source page's white
    // focus row must have disappeared before it becomes part of the glass.
    void prepareForFocusedWindow(Runnable ready){prepare(true,ready);}
    private void prepare(boolean refresh,Runnable complete){
        if(complete!=null)pendingReady=complete;
        if(background==null||!sampling()){Runnable notify=pendingReady;release();prepared=true;if(!translucentFallback)panel.setAlpha(1f);if(notify!=null)notify.run();return;}
        if(sourceState!=null&&!sourceState.available()){
            if(glass!=null)glass.source(null,false);
            ++generation;refreshOnHostBlur=false;shaderImage=null;imageShader=null;paint.setShader(null);
            if(image!=null){image.recycle();image=null;}
            prepared=true;if(!translucentFallback)panel.setAlpha(1f);
            invalidateSelf();
            Runnable notify=pendingReady;pendingReady=null;if(notify!=null)notify.run();
            return;
        }
        if(image!=null&&!refresh){Runnable notify=pendingReady;pendingReady=null;if(notify!=null)notify.run();return;}
        boolean hostFocused=host!=null&&host.hasWindowFocus();
        boolean liquidPanel=glassStyle.mode()==GlassStyle.Mode.LIQUID;
        Bitmap page=liquidPanel && settingsPage!=null && !light
                ? settingsPage.visiblePageBackdrop() : null;
        if(liquidPanel&&page==null&&refresh&&image!=null&&filter!=null&&pendingReady==null){
            if(liquidBusy){liquidPending=true;return;}
            Bitmap captured;
            try{captured=snapshot();}catch(RuntimeException|OutOfMemoryError error){refreshOnHostBlur=false;prepared=true;return;}
            refreshOnHostBlur=hostFocused;
            liquidBusy=true;liquidPending=false;
            final int version=++generation;
            final boolean refract=refractingSample;
            filter.execute(()->{
                if(version!=generation)return;
                QuickControlGlass.Prepared preparedFrame=QuickControlGlass.prepare(captured,refract,320,false,false);
                main.post(()->{
                    liquidBusy=false;
                    if(version!=generation||panel.getWindowToken()==null||glassStyle.mode()!=GlassStyle.Mode.LIQUID)return;
                    shaderImage=null;imageShader=null;paint.setShader(null);image=captured;
                    if(glass==null)glass=QuickControlGlass.settings(null);
                    glass.applyPrepared(preparedFrame);
                    prepared=true;
                    invalidateSelf();
                    if(liquidPending){
                        liquidPending=false;
                        prepare(true,null);
                    }
                });
            });
            return;
        }
        Bitmap captured;
        // Sheets own and recycle their snapshots. Keep the page texture owned by the page.
        try{captured=page==null?snapshot():page.copy(Bitmap.Config.ARGB_8888,false);}catch(RuntimeException|OutOfMemoryError error){refreshOnHostBlur=false;prepared=true;Runnable notify=pendingReady;pendingReady=null;if(notify!=null)notify.run();return;}
        refreshOnHostBlur=hostFocused;
        if(refractingSample||liquidPanel||sourceState!=null&&sourceState.preblurred()){
            if(liquidPanel&&page==null){
                int version=++generation;
                Bitmap snapshot=captured;
                // The quick panel needs its own bevel, while settings sheets sample the diffused image.
                if(glass==null)glass=QuickControlGlass.settings(null);
                QuickControlGlass target=glass;
                boolean refract=refractingSample;
                filter.execute(()->{
                    if(version!=generation){snapshot.recycle();return;}
                    QuickControlGlass.Prepared preparedData=target.prepare(snapshot,refract);
                    main.post(()->{
                        if(version!=generation||panel.getWindowToken()==null){
                            if(preparedData.sharp!=null)preparedData.sharp.recycle();
                            if(preparedData.soft!=null)preparedData.soft.recycle();
                            if(preparedData.bevel!=null)preparedData.bevel.recycle();
                            return;
                        }
                        Bitmap previous=image;shaderImage=null;imageShader=null;paint.setShader(null);image=preparedData.sharp;
                        target.applyPrepared(preparedData);
                        if(previous!=null&&previous!=image)previous.recycle();
                        prepared=true;
                        invalidateSelf();
                        Runnable notify=pendingReady;pendingReady=null;
                        if(notify!=null)notify.run();
                    });
                });
                return;
            }
            ++generation;
            Bitmap previous=image;shaderImage=null;imageShader=null;paint.setShader(null);image=captured;
            if(liquidPanel){
                if(glass==null)glass=QuickControlGlass.settings(null);
                glass.preparedSource(captured,refractingSample);
            }
            if(previous!=null)previous.recycle();
            prepared=true;
            invalidateSelf();
            Runnable notify=pendingReady;pendingReady=null;
            if(notify!=null)notify.run();
            return;
        }
        Bitmap snapshot=captured;int version=++generation,styleRevision=glassStyle.revision();
        filter.execute(()->{
            if(version!=generation){snapshot.recycle();return;}
            Bitmap blurred=null;try{if(gaussian(snapshot,20f*snapshot.getWidth()/1280f,glassStyle,styleRevision))blurred=snapshot;else snapshot.recycle();}catch(RuntimeException|OutOfMemoryError error){snapshot.recycle();DiagnosticLog.info("management.sheet.filter_failed","keep stable surface");}
            Bitmap ready=blurred;
            main.post(()->{
                if(version!=generation||panel.getWindowToken()==null){if(ready!=null)ready.recycle();return;}
                boolean valid=glassStyle.valid(styleRevision);
                if(ready!=null){
                    if(valid){
                        Bitmap previous=image;shaderImage=null;imageShader=null;paint.setShader(null);image=ready;
                        if(previous!=null)previous.recycle();
                    }else ready.recycle();
                }
                if(!valid&&!translucentFallback)return;
                prepared=true;
                invalidateSelf();
                Runnable notify=pendingReady;pendingReady=null;
                if(notify!=null)notify.run();
            });
        });
    }
    static void gaussian(Bitmap image,float sigma){gaussian(image,sigma,null,0);}
    static boolean gaussian(Bitmap image,float sigma,GlassStyle glass,int revision){
        if(glass!=null&&!glass.valid(revision))return false;
        int w=image.getWidth(),h=image.getHeight();int[] pixels=new int[w*h];image.getPixels(pixels,0,w,0,0,w,h);
        if(!DockBackdropDrawable.blurPixels(pixels,w,h,Math.max(1,Math.round(sigma-.5f)),glass,revision))return false;
        image.setPixels(pixels,0,w,0,0,w,h);return true;
    }
    @Override public void draw(Canvas canvas){
        area.set(getBounds());
        drawSurface(canvas,null);
    }
    void drawAnimated(Canvas canvas,RectF bounds,Path outline,int opacity){
        if(opacity==0||bounds.isEmpty())return;
        area.set(bounds);
        if(opacity==255){
            drawSurface(canvas,outline);
            return;
        }
        // Fade the composed surface together while the folder outline moves.
        float outset=(SHADOW_RADIUS+SHADOW_OFFSET)*unit;
        int layer=canvas.saveLayerAlpha(area.left-outset,area.top-outset,area.right+outset,area.bottom+outset,opacity,Canvas.ALL_SAVE_FLAG);
        drawSurface(canvas,outline);
        canvas.restoreToCount(layer);
    }
    private void drawSurface(Canvas canvas,Path outline){
        if(area.isEmpty() || liquidOnly&&glassStyle.mode()!=GlassStyle.Mode.LIQUID)return;
        if(!glassStyle.rendering()&&image!=null)release();
        float radius=capsule?area.height()/2:(light?18:cornerRadius)*unit;
        if(glassStyle.mode()==GlassStyle.Mode.LIQUID){drawLiquid(canvas,outline,radius);return;}
        if(glassStyle.mode()==GlassStyle.Mode.TRANSLUCENT){drawTranslucent(canvas,outline,radius);return;}
        paint.setShader(null);
        if(image!=null||!translucentFallback){
            paint.setColor(light?0xffcdd4e2:Color.BLACK);
            if(glassStyle.rendering()&&!capsule)paint.setShadowLayer(SHADOW_RADIUS*unit,0,SHADOW_OFFSET*unit,0x21000000);
            drawShape(canvas,outline,radius);
            paint.clearShadowLayer();
        }
        if(image!=null){
            backdropShader();
            drawShape(canvas,outline,radius);
            paint.setShader(null);
            paint.setColor(light?0xf2d4dae8:DARK_TINT);
            drawShape(canvas,outline,radius);
            if(shade==null){
                int top=light?0x0cffffff:DARK_SHADE_TOP;
                int bottom=light?0x15001058:DARK_SHADE_BOTTOM;
                shade=new LinearGradient(0,0,0,1,top,bottom,Shader.TileMode.CLAMP);
            }
            shadeMatrix.setScale(1,area.height());
            shadeMatrix.postTranslate(0,area.top);
            shade.setLocalMatrix(shadeMatrix);
            paint.setShader(shade);
        }else paint.setColor(light?0xffcdd4e2:translucentFallback?0xcc202124:DARK_FLAT);
        if(capsule){paint.setShader(null);paint.setColor(image==null?0xff454641:0x88545550);drawShape(canvas,outline,radius);return;}
        drawShape(canvas,outline,radius);
        paint.setShader(null);
        drawEdge(canvas,outline,radius);
    }
    private void backdropShader(){
        if(shaderImage!=image){shaderImage=image;imageShader=new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);}
        panel.getLocationOnScreen(position);
        imageMatrix.setScale(screenWidth/image.getWidth(),screenHeight/image.getHeight());
        imageMatrix.postTranslate(-position[0],-position[1]);
        imageShader.setLocalMatrix(imageMatrix);
        paint.setShader(imageShader);
    }
    private void drawTranslucent(Canvas canvas,Path outline,float radius){
        paint.setShader(null);
        paint.setColor(light?0xe6cdd4e2:capsule?LiquidGlassMaterial.TRANSLUCENT_CONTROL:LiquidGlassMaterial.TRANSLUCENT_PANEL);
        drawShape(canvas,outline,radius);
        if(!capsule)drawEdge(canvas,outline,radius);
    }
    private void drawLiquid(Canvas canvas,Path outline,float radius){
        if(glass!=null && glass.align(panel)){
            if(edgeLens==null)edgeLens=new LiquidGlassLens(settingsSheet?LiquidGlassLens.Surface.SETTINGS:
                    capsule?LiquidGlassLens.Surface.CLEAR_CONTROL:LiquidGlassLens.Surface.CLEAR_PANEL);
            glass.drawReadable(canvas,area,outline,radius,unit,edgeLens,light);
        }else{
            paint.setShader(null);
            paint.setColor(light?0xe6d4dae8:0xcb353940);
            drawShape(canvas,outline,radius);
        }
        if(settingsSheet && !alertDialog){
            paint.setShader(null);
            paint.setColor(UiPalette.CONTROL);
            drawShape(canvas,outline,radius);
        }
        if(liquid==null)liquid=new LiquidGlassMaterial();
        liquid.drawReflection(canvas,area,outline,radius,unit);
    }
    private void drawEdge(Canvas canvas,Path outline,float radius){
        int color=light?0xe6ffffff:DARK_EDGE;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.75f*unit);
        paint.setColor(color);
        if(outline==null){area.inset(.375f*unit,.375f*unit);radius-=.375f*unit;}
        drawShape(canvas,outline,radius);
        paint.setStyle(Paint.Style.FILL);
    }
    private void drawShape(Canvas canvas,Path outline,float radius){
        if(outline==null)SurfaceCorners.draw(canvas,area,radius,radius,paint);
        else canvas.drawPath(outline,paint);
    }
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
