package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;

/** Small 16:9 illustrations. Browsing the seven modes never needs a media decoder per button. */
final class ScreensaverModeThumbnail extends Drawable {
    private final String mode,time;
    private final boolean showTime,blank;
    private Bitmap image;
    private boolean renderedGreeting;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private final Path path=new Path();
    private int alpha=255;

    ScreensaverModeThumbnail(ManagementUi ui,String mode,ScreensaverSettings settings,Executor worker){
        this.mode=mode;
        paint.setTextAlign(Paint.Align.CENTER);
        time=ClockText.time(java.util.Calendar.getInstance(),false);
        showTime=settings.showTime;
        blank=ScreensaverSettings.CUSTOM.equals(mode)
            &&ScreensaverSettings.NO_MEDIA.equals(settings.customMediaId(WallpaperStore.get(ui).snapshot()));
        if(ScreensaverSettings.FLIP.equals(mode))paint.setTypeface(Typeface.DEFAULT_BOLD);
        if(ScreensaverSettings.GREETING.equals(mode)){
            loadGreeting(SaverLibrary.get(ui),settings.greeting,ui.chinese());
        }else if(!blank&&!ScreensaverSettings.CLOCK.equals(mode)&&!ScreensaverSettings.FLIP.equals(mode)){
            worker.execute(()->{
                try{
                    Bitmap ready=load(ui,settings);
                    if(ready!=null)ui.runOnUiThread(()->{image=ready;invalidateSelf();});
                }catch(IOException|RuntimeException|OutOfMemoryError unavailable){
                    // Keep the mode illustration when a local picture or poster isn't available.
                }
            });
        }
    }
    private void loadGreeting(SaverLibrary library,SaverGreeting greeting,boolean chinese){
        String id=library.previewId(greeting.artwork);
        boolean installed=library.ready(id);
        if(installed)renderGreeting(library,greeting,id,chinese);
        library.thumbnail(id,preview->{
            if(renderedGreeting||getCallback()==null)return;
            if(!installed&&!id.equals(library.previewId(greeting.artwork))){
                loadGreeting(library,greeting,chinese);
                return;
            }
            image=preview;
            invalidateSelf();
            if(!installed&&library.ready(id))renderGreeting(library,greeting,id,chinese);
        });
    }
    private void renderGreeting(SaverLibrary library,SaverGreeting greeting,String id,boolean chinese){
        library.render(library.preview(greeting,id),chinese,true,art->{
            if(art==null||getCallback()==null)return;
            try{
                Bitmap rendered=Bitmap.createBitmap(160,90,Bitmap.Config.RGB_565);
                art.draw(new Canvas(rendered),160,90,0);
                renderedGreeting=true;
                image=rendered;
                invalidateSelf();
            }catch(RuntimeException|OutOfMemoryError unavailable){
                // Keep the catalog image if the full drawing cannot be rasterized.
            }
        });
    }
    private Bitmap load(ManagementUi ui,ScreensaverSettings settings)throws IOException{
        WallpaperStore store=WallpaperStore.get(ui);
        WallpaperCatalog catalog=store.snapshot();
        boolean posters=ScreensaverSettings.MOVIE_WALL.equals(mode);
        if(posters||ScreensaverSettings.WALL.equals(mode)){
            List<String> ids=posters?FeiniuMovieWall.get(ui).ids():WallpaperWall.ids(catalog);
            if(ids.isEmpty())return null;
            Bitmap grid=Bitmap.createBitmap(160,90,Bitmap.Config.RGB_565);
            Canvas canvas=new Canvas(grid);
            int columns=Math.min(ids.size(),posters?3:2);
            int count=posters?columns:ids.size()>=4?4:columns;
            int w=160/columns,h=90/(count/columns);
            for(int i=0;i<count;i++){
                String id=ids.get(i);
                Bitmap tile=posters?FeiniuMovieWall.get(ui).bitmap(id):WallpaperImages.decode(ui,store,catalog.find(id),w,h);
                if(tile==null)return null;
                int x=i%columns*w,y=i/columns*h;
                canvas.drawBitmap(tile,null,new Rect(x,y,x+w-1,y+h-1),null);
            }
            return grid;
        }
        if(ScreensaverSettings.FOLLOW.equals(mode)&&catalog.weather)return null;
        WallpaperCatalog.Entry entry=catalog.find(settings.content(mode).resolved(catalog));
        if(entry==null||WallpaperCatalog.DEFAULT.equals(entry.id))return null;
        // Never start a video decoder for a mode button.
        return entry.video()?WallpaperImages.decodePosterFile(store.poster(entry.id),160,90):WallpaperImages.decode(ui,store,entry,160,90);
    }
    @Override public void draw(Canvas canvas){
        Rect bounds=getBounds();
        if(bounds.isEmpty())return;
        int save=canvas.save();
        canvas.translate(bounds.left,bounds.top);
        canvas.scale(bounds.width()/160f,bounds.height()/90f);
        rect.set(0,0,160,90);
        SurfaceCorners.path(path,rect,11);
        canvas.clipPath(path);
        if(image!=null){
            canvas.drawBitmap(image,null,rect,null);
            if(showTime&&(ScreensaverSettings.FOLLOW.equals(mode)||ScreensaverSettings.CUSTOM.equals(mode))){
                canvas.drawColor(0x44000000);
                text(canvas,time,80,55,32);
            }
        }else if(blank){
            canvas.drawColor(Color.BLACK);
            if(showTime)text(canvas,time,80,55,32);
        }else switch(mode){
            case ScreensaverSettings.FOLLOW:
                landscape(canvas,0xff327bbc,0xff245385,0xff133657);
                if(showTime)text(canvas,time,80,55,32);
                break;
            case ScreensaverSettings.CLOCK:
                canvas.drawRect(0,0,160,90,color(0xff0b1019));
                text(canvas,time,80,61,48);
                break;
            case ScreensaverSettings.FLIP:
                canvas.drawRect(0,0,160,90,color(0xff040405));
                box(canvas,9,12,76,78,0xff323336);
                box(canvas,84,12,151,78,0xff323336);
                text(canvas,time.substring(0,2),42,62,49);
                text(canvas,time.substring(3),118,62,49);
                canvas.drawRect(9,44,151,47,color(0xff080809));
                break;
            case ScreensaverSettings.WALL:
                tile(canvas,0,0,0xff6aa6df,0xff4d75ae,0xff294866);
                tile(canvas,82,0,0xfff4b06b,0xffd65f49,0xff813b4b);
                tile(canvas,0,47,0xffba95ee,0xff845ab9,0xff402860);
                tile(canvas,82,47,0xff64c7c4,0xff158989,0xff144453);
                break;
            case ScreensaverSettings.MOVIE_WALL:
                canvas.drawRect(0,0,160,90,color(0xff121725));
                poster(canvas,5,15,0xffed8654,0xff702433);
                poster(canvas,57,6,0xff80cee8,0xff18385d);
                poster(canvas,109,15,0xffd6a6ed,0xff482862);
                break;
            case ScreensaverSettings.CUSTOM:
                landscape(canvas,0xff9182cf,0xff614a96,0xff30255a);
                canvas.drawCircle(80,45,27,color(0xff251f4c));
                path.reset();path.moveTo(73,31);path.lineTo(94,45);path.lineTo(73,59);path.close();
                canvas.drawPath(path,color(Color.WHITE));
                break;
        }
        canvas.restoreToCount(save);
    }
    private void text(Canvas canvas,String value,float x,float y,float size){
        paint.setTextSize(size);
        canvas.drawText(value,x,y,color(Color.WHITE));
    }
    private void box(Canvas canvas,int left,int top,int right,int bottom,int fill){
        rect.set(left,top,right,bottom);
        canvas.drawRoundRect(rect,6,6,color(fill));
    }
    private void landscape(Canvas canvas,int sky,int hill,int foreground){
        canvas.drawRect(0,0,160,90,color(sky));
        canvas.drawCircle(128,21,12,color(0xffffe7ad));
        path.reset();path.moveTo(0,55);path.lineTo(36,21);path.lineTo(100,78);path.lineTo(0,90);path.close();
        canvas.drawPath(path,color(hill));
        path.reset();path.moveTo(0,76);path.lineTo(64,57);path.lineTo(81,65);
        path.lineTo(135,38);path.lineTo(160,53);path.lineTo(160,90);path.lineTo(0,90);path.close();
        canvas.drawPath(path,color(foreground));
    }
    private void tile(Canvas canvas,int x,int y,int sky,int hill,int foreground){
        int save=canvas.save();
        canvas.translate(x,y);
        canvas.scale(78f/160,43f/90);
        landscape(canvas,sky,hill,foreground);
        canvas.restoreToCount(save);
    }
    private void poster(Canvas canvas,int x,int y,int sky,int foreground){
        box(canvas,x,y,x+46,90-y,sky);
        canvas.drawCircle(x+23,39,12,color(foreground));
        canvas.drawRect(x+8,56,x+38,61,color(foreground));
        canvas.drawRect(x+14,64,x+32,66,color(foreground));
    }
    private Paint color(int value){paint.setColor(value);paint.setAlpha(alpha);return paint;}
    @Override public void setAlpha(int alpha){this.alpha=alpha;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
