package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;

/** Unmasked square shared by the rounded-square and circular desktop clips. */
final class NativeAppIcon {
    private NativeAppIcon(){}

    static Bitmap render(Drawable icon,int bannerWidth){
        int side=Math.round(bannerWidth*256f/AppArtwork.WIDTH);
        Bitmap result=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(result);
        Rect old=new Rect(icon.getBounds());
        try{
            if(Build.VERSION.SDK_INT>=26&&Api26.drawLayers(icon,canvas,side))return result;
            int w=Math.max(1,icon.getIntrinsicWidth()),h=Math.max(1,icon.getIntrinsicHeight());
            float scale=side/(float)Math.max(w,h);
            Bitmap source=Bitmap.createBitmap(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)),Bitmap.Config.ARGB_8888);
            try{
                Canvas drawing=new Canvas(source);
                drawing.scale(source.getWidth()/(float)w,source.getHeight()/(float)h);
                icon.setBounds(0,0,w,h);
                icon.draw(drawing);
                place(source,canvas,side);
            }finally{source.recycle();}
            return result;
        }finally{icon.setBounds(old);}
    }

    private static void place(Bitmap source,Canvas canvas,int side){
        // Ignore transparent padding and faint drop shadows when locating the artwork.
        int w=source.getWidth(),h=source.getHeight();
        int[] row=new int[w];
        int left=w,top=h,right=0,bottom=0,count=0;
        long light=0;
        int corner=source.getPixel(0,0),distinct=0;
        Rect inset=new Rect(w,h,0,0);
        for(int y=0;y<h;y++){
            source.getPixels(row,0,w,0,y,w,1);
            for(int x=0;x<w;x++){
                int c=row[x];
                if(Color.alpha(c)<96)continue;
                left=Math.min(left,x);right=Math.max(right,x+1);
                top=Math.min(top,y);bottom=y+1;
                light+=Color.red(c)*299+Color.green(c)*587+Color.blue(c)*114;
                if(contrasts(c,corner)){
                    inset.left=Math.min(inset.left,x);inset.right=Math.max(inset.right,x+1);
                    inset.top=Math.min(inset.top,y);inset.bottom=y+1;
                    distinct++;
                }
                count++;
            }
        }
        if(count==0)return;
        Rect bounds=new Rect(left,top,right,bottom);
        // Some legacy icons bake a narrow solid matte around a second rounded square.
        // Trim only a dense, centered plate, never a wordmark or a sparse glyph.
        boolean opaque=count==w*h;
        if(opaque&&inset.left>0&&inset.top>0&&inset.right<w&&inset.bottom<h
                &&inset.width()>=w*.76f&&inset.height()>=h*.76f
                &&Math.abs(inset.centerX()-w/2)<=w*.02f&&Math.abs(inset.centerY()-h/2)<=h*.02f
                &&isPlate(inset,distinct))bounds=inset;
        int width=bounds.width(),height=bounds.height();
        boolean plate=isPlate(bounds,count);
        // Keep full-bleed artwork edge to edge. Standalone glyphs fit inside either mask.
        if(!plate)canvas.drawColor(light/count>190000?AppArtwork.NEUTRAL:Color.WHITE);
        else if(!opaque)canvas.drawColor(IconLibraryFrame.background(source));
        float scale=plate?side/(float)Math.min(width,height):side*.70f/Math.max(width,height);
        float dx=(side-width*scale)/2,dy=(side-height*scale)/2;
        canvas.drawBitmap(source,bounds,new RectF(dx,dy,side-dx,side-dy),new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    private static boolean isPlate(Rect bounds,int count){
        int w=bounds.width(),h=bounds.height();
        return Math.min(w,h)>=Math.max(w,h)*.94f&&count>=w*h*.90f;
    }

    private static boolean contrasts(int a,int b){
        return Math.abs(Color.red(a)-Color.red(b))>=60||Math.abs(Color.green(a)-Color.green(b))>=60
            ||Math.abs(Color.blue(a)-Color.blue(b))>=60;
    }

    @android.annotation.TargetApi(26)
    private static final class Api26 {
        static boolean drawLayers(Drawable drawable,Canvas canvas,int side){
            if(!(drawable instanceof android.graphics.drawable.AdaptiveIconDrawable))return false;
            android.graphics.drawable.AdaptiveIconDrawable icon=(android.graphics.drawable.AdaptiveIconDrawable)drawable;
            // AdaptiveIconDrawable sets the inset bounds for both layers. Skip the OEM mask.
            icon.setBounds(0,0,side,side);
            Drawable background=icon.getBackground(),foreground=icon.getForeground();
            if(background==null||foreground==null)return false;
            background.draw(canvas);
            foreground.draw(canvas);
            return true;
        }
    }
}
