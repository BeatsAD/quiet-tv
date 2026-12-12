package home.quiet.tv;

import android.content.Context;
import android.graphics.*;

/** Built-in entries share their artwork with the sorting preview. */
final class HomeEntryArtwork {
    static final int WALLPAPER_COLOR=0xff139d88,DESKTOP_COLOR=0xff205fdd,MANAGEMENT_COLOR=0xffe77821,WATCH_TV_COLOR=0xff102a4b;

    static Bitmap addFavorite(String title){
        Bitmap bitmap=Bitmap.createBitmap(360,203,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(33);
        float width=paint.measureText(title);if(width>312)paint.setTextSize(33*312/width);
        Paint.FontMetrics metrics=paint.getFontMetrics();float circle=38,gap=24,top=(203-2*circle-gap-(metrics.descent-metrics.ascent))/2f,center=top+circle;
        paint.setColor(0x0fffffff);canvas.drawCircle(180,center,circle,paint);
        paint.setColor(Color.WHITE);paint.setStrokeWidth(3.6f);paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setShadowLayer(4,0,1.5f,UiPalette.INK);
        canvas.drawLine(165,center,195,center,paint);canvas.drawLine(180,center-15,180,center+15,paint);
        canvas.drawText(title,180,top+2*circle+gap-metrics.ascent,paint);
        return bitmap;
    }

    private static Bitmap watchTv(Context context){
        int outputWidth=AppArtwork.width(context);
        float ratio=outputWidth/(float)AppArtwork.WIDTH;
        int outputHeight=Math.round(AppArtwork.HEIGHT*ratio);
        Bitmap icon=BitmapFactory.decodeResource(context.getResources(),R.drawable.home_watch_tv_art);
        Bitmap bitmap=Bitmap.createBitmap(outputWidth,outputHeight,Bitmap.Config.ARGB_8888);
        BitmapShader artwork=new BitmapShader(icon,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        Matrix matrix=new Matrix();matrix.setScale(outputWidth/(float)icon.getWidth(),outputHeight/(float)icon.getHeight());
        artwork.setLocalMatrix(matrix);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);paint.setShader(artwork);
        new Canvas(bitmap).drawRect(0,0,outputWidth,outputHeight,paint);icon.recycle();return bitmap;
    }

    static Bitmap render(Context context,String title,boolean desktop){
        return render(context,title,desktop?HomeAppCatalog.DESKTOP_SETTINGS:HomeAppCatalog.MANAGEMENT);
    }

    static Bitmap render(Context context,String title,String entry){
        if(HomeAppCatalog.WATCH_TV.equals(entry))return watchTv(context);
        boolean wallpaper=HomeAppCatalog.WALLPAPER.equals(entry),desktop=HomeAppCatalog.DESKTOP_SETTINGS.equals(entry);
        int outputWidth=AppArtwork.width(context);
        float ratio=outputWidth/(float)AppArtwork.WIDTH;
        int outputHeight=Math.round(AppArtwork.HEIGHT*ratio);
        Bitmap bitmap=Bitmap.createBitmap(outputWidth,outputHeight,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        int top=wallpaper?0xff18ac94:desktop?0xff1878ff:0xffff8b0d,bottom=wallpaper?0xff087665:desktop?0xff1045bd:0xffca4b12;
        paint.setShader(new LinearGradient(0,0,outputWidth,outputHeight,top,bottom,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,outputWidth,outputHeight,paint);paint.setShader(null);
        canvas.scale(ratio,ratio);

        int iconRes=wallpaper?R.drawable.home_wallpaper_art:desktop?R.drawable.home_desktop_art:R.drawable.home_management_art;
        int size=desktop||wallpaper?144:132;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeResource(context.getResources(),iconRes,bounds);
        int targetIcon=Math.max(1,Math.round(size*ratio)),sample=1;
        while(bounds.outWidth/(sample*2)>=targetIcon && bounds.outHeight/(sample*2)>=targetIcon)sample*=2;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;
        Bitmap icon=BitmapFactory.decodeResource(context.getResources(),iconRes,options);
        paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));paint.setTextSize(34);paint.setColor(Color.WHITE);
        float width=paint.measureText(title);if(width>172){paint.setTextSize(34*172/width);width=paint.measureText(title);}
        float left=(360-144-12-width)/2f,inset=(144-size)/2f;
        if(icon!=null){canvas.drawBitmap(icon,null,new RectF(left+inset,(203-size)/2f,left+inset+size,(203+size)/2f),paint);icon.recycle();}
        Paint.FontMetrics metrics=paint.getFontMetrics();
        canvas.drawText(title,left+156,(203-metrics.ascent-metrics.descent)/2f,paint);
        return bitmap;
    }
}
