package home.quiet.tv;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** Both the settings preview and the full-screen saver use the same library artwork. */
@android.annotation.SuppressLint("ViewConstructor")
final class SaverGreetingView extends View {
    private final boolean chinese,lowMemory;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds=new RectF();
    private SaverGreeting value;
    private String id="",hdHash="";
    private Bitmap thumbnail,hd;
    private long fadeStart;
    private Runnable pendingHd;
    private boolean hdAttempted;
    private SaverArtwork artwork;
    private boolean active,requested,installed,previewUpdate;
    private int request;
    private Runnable onReady,onError;
    private enum Result { PENDING, READY, FAILED }
    private Result result=Result.PENDING;

    SaverGreetingView(Context context,boolean chinese){
        super(context);
        this.chinese=chinese;
        ActivityManager memory=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        lowMemory=BuildConfig.LEGACY_19||memory==null||UiCompat.lowRam(memory)||memory.getMemoryClass()<96;
    }
    void observe(Runnable ready,Runnable error){
        if(onReady==ready&&onError==error)return;
        onReady=ready;onError=error;
        updateHd();
        notifyResult();
    }
    private void notifyResult(){
        Runnable callback=result==Result.READY?onReady:result==Result.FAILED?onError:null;
        if(callback!=null)callback.run();
    }
    private void finish(boolean success){
        result=success?Result.READY:Result.FAILED;
        invalidate();
        notifyResult();
    }
    void show(SaverGreeting next,boolean update){
        SaverLibrary library=SaverLibrary.get(getContext());
        String key=library.previewId(next.artwork);
        String hash=library.hdHash(key);
        boolean same=key.equals(id)&&previewUpdate==update&&hash.equals(hdHash);
        if(value==next&&same&&requested&&
                (result==Result.PENDING||update||installed==library.ready(key)))return;
        // The focused card may advertise a newer revision than the installed full-size artwork.
        releaseArtwork(!same);
        previewUpdate=update;
        value=next;id=key;hdHash=hash;
        loadArtwork();
        invalidate();
    }
    private void loadArtwork(){
        if(value==null||requested||getWidth()==0||!isShown())return;
        requested=true;
        int generation=++request;
        SaverLibrary library=SaverLibrary.get(getContext());
        installed=!previewUpdate&&library.ready(id);
        if(installed)loadPack(library,generation);
        else{artwork=null;updateHd();}
        if(thumbnail!=null){
            if(!installed){describe(library.preview(SaverGreeting.DEFAULT,id));finish(true);}
            return;
        }
        library.thumbnail(id,bitmap->{
            if(generation!=request)return;
            // The bundled JPEG already includes the sample lettering.
            thumbnail=bitmap;
            if(artwork==null&&thumbnail!=null){
                describe(library.preview(SaverGreeting.DEFAULT,id));
                invalidate();
            }
            if(installed)return;
            // Library initialization may still have been in progress at first layout.
            if(!id.equals(library.previewId(value.artwork))){show(value,previewUpdate);return;}
            installed=!previewUpdate&&library.ready(id);
            if(hdHash.isEmpty())hdHash=library.hdHash(id);
            updateHd();
            if(installed)loadPack(library,generation);
            else if(result!=Result.READY)finish(thumbnail!=null||hd!=null);
        });
    }
    private void cancelHd(){
        if(pendingHd!=null){removeCallbacks(pendingHd);pendingHd=null;}
    }
    private void updateHd(){
        // Only the settings panel observes readiness. Full-screen playback never requests HD previews.
        if(!requested||installed||onReady==null||!active||!isShown()||getWindowVisibility()!=VISIBLE){
            cancelHd();
            return;
        }
        if(hdHash.isEmpty()||hd!=null||pendingHd!=null||hdAttempted)return;
        SaverLibrary library=SaverLibrary.get(getContext());
        boolean cached=library.hdCached(id);
        int generation=request;
        pendingHd=()->{
            pendingHd=null;
            hdAttempted=true;
            library.hdPreview(id,cached,bitmap->{
                if(generation!=request||installed)return;
                if(onReady==null||!active||getWindowVisibility()!=VISIBLE){hdAttempted=false;return;}
                if(!hdHash.equals(library.hdHash(id)))return;
                if(bitmap==null){
                    if(cached&&!library.hdCached(id)){hdAttempted=false;updateHd();}
                    return;
                }
                hd=bitmap;
                fadeStart=cached||thumbnail==null||SettingsFocusMotion.reduced()?0:SystemClock.uptimeMillis();
                if(result!=Result.READY){
                    describe(library.preview(SaverGreeting.DEFAULT,id));
                    finish(true);
                }else invalidate();
            });
        };
        if(cached)pendingHd.run();else postDelayed(pendingHd,300);
    }
    private void describe(SaverGreeting greeting){
        setContentDescription(greeting.heading(chinese)+"  "+greeting.message);
    }
    private boolean small(int width){return width<=960||lowMemory&&width<1280;}
    private void loadPack(SaverLibrary library,int generation){
        SaverGreeting greeting=library.preview(value,id);
        library.render(greeting,chinese,small(getWidth()),frame->{
            if(generation!=request)return;
            artwork=frame;
            if(frame!=null){hd=null;describe(greeting);}
            else if(thumbnail!=null)describe(library.preview(SaverGreeting.DEFAULT,id));
            finish(frame!=null);
        });
    }
    private void releaseArtwork(boolean clearThumbnail){
        ++request;
        cancelHd();
        hdAttempted=false;
        requested=false;
        result=Result.PENDING;
        // A text edit can keep the same work on screen until its new lettering is ready.
        if(clearThumbnail){
            artwork=null;thumbnail=null;hd=null;
            setContentDescription(null);
        }
    }
    @Override protected void onVisibilityChanged(View changed,int visibility){
        super.onVisibilityChanged(changed,visibility);
        if(visibility==VISIBLE)loadArtwork();else releaseArtwork(true);
    }
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        updateHd();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();loadArtwork();}
    @Override protected void onDetachedFromWindow(){releaseArtwork(true);super.onDetachedFromWindow();}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        if(small(ow)!=small(w))releaseArtwork(false);
        float scale=Math.min(w/1920f,h/1080f);
        float x=(w-1920*scale)/2,y=(h-1080*scale)/2;
        bounds.set(x,y,w-x,h-y);
        loadArtwork();
    }
    void active(boolean enabled){active=enabled;updateHd();if(enabled)invalidate();}

    @Override protected void onDraw(Canvas canvas){
        if(artwork!=null){
            boolean animate=active&&isShown()&&getWindowVisibility()==VISIBLE&&!SettingsFocusMotion.reduced();
            artwork.draw(canvas,getWidth(),getHeight(),animate?SystemClock.uptimeMillis()*.001f:0);
            if(animate)postInvalidateDelayed(125);
        }else if(hd!=null||thumbnail!=null){
            canvas.drawColor(Color.BLACK);
            long elapsed=SystemClock.uptimeMillis()-fadeStart;
            boolean fading=hd!=null&&thumbnail!=null&&fadeStart!=0&&elapsed<140;
            if(hd==null||fading)canvas.drawBitmap(thumbnail,null,bounds,paint);
            if(hd!=null){
                if(fading){paint.setAlpha((int)(elapsed*255/140));postInvalidateDelayed(16);}
                canvas.drawBitmap(hd,null,bounds,paint);
                paint.setAlpha(255);
            }
        }
    }
}
