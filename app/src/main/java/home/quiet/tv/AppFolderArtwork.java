package home.quiet.tv;

import android.content.Context;
import android.graphics.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class AppFolderArtwork {
    private AppFolderArtwork(){}

    private static final int WIDTH=360;
    private static final RectF CIRCLE_BOUNDS=new RectF(3,3,357,357);
    private static final String CIRCLE_OUTLINE="M357 180 A177 177 0 1 1 3 180 A177 177 0 1 1 357 180 Z";
    static final float PREVIEW_RADIUS=19;
    static final int FROST_ALPHA=204;
    private static final Shader CONTACT_SHADOW=new RadialGradient(0,0,1,
        new int[]{0x39000000,0x22000000,0x00000000},new float[]{0,.56f,1},Shader.TileMode.CLAMP);

    enum Shape {
        RECTANGLE(204,44,108,108,87,false),
        SQUARE(360,76,124,148,91,false),
        CIRCLE(360,82,124,149,88,true);

        final int height, previewTop, previewWidth, previewHeight, previewSpacing;
        final RectF frame;
        final Path back, backRim, front;
        final Shader backGlass, frontGlass;
        final String[] outlineParts;

        Shape(int height,int previewTop,int previewWidth,int previewHeight,int previewSpacing,boolean circle){
            this.height=height;
            this.previewTop=previewTop;this.previewWidth=previewWidth;
            this.previewHeight=previewHeight;this.previewSpacing=previewSpacing;
            frame=new RectF(0,0,WIDTH,height);
            if(circle){
                back=new Path();
                back.addOval(CIRCLE_BOUNDS,Path.Direction.CW);
                backRim=back;
                front=circleFront();
                outlineParts=new String[]{CIRCLE_OUTLINE};
            }else{
                boolean square=height==WIDTH;
                OutlinePath backOutline=tabbedBack(square);
                backRim=new Path(backOutline.path);
                closeTabbedBack(backOutline,square);
                OutlinePath frontOutline=tabbedFront(square);
                back=backOutline.path;
                front=frontOutline.path;
                outlineParts=new String[]{backOutline.svg.toString(),frontOutline.svg.toString()};
            }
            backGlass=vertical(3,height,0xd4e5ebee,0x8cb3bec6);
            frontGlass=vertical(height*.45f,height,0xcceff2f4,0xe3c4cdd2);
        }

        static Shape from(String setting){
            if("circle".equals(setting))return CIRCLE;
            return "square".equals(setting)?SQUARE:RECTANGLE;
        }
    }

    static JSONObject focusOutlines()throws JSONException{
        JSONObject outlines=new JSONObject();
        for(Shape shape:Shape.values()){
            JSONArray parts=new JSONArray();
            for(String part:shape.outlineParts)parts.put(part);
            outlines.put(shape.name().toLowerCase(Locale.ROOT),new JSONObject()
                .put("width",WIDTH).put("height",shape.height).put("parts",parts));
        }
        return outlines;
    }

    static Shape currentShape(Context context){
        return Shape.from(new DesktopSettingsStore(context).iconShape());
    }

    /**
     * Renders a folder cover bitmap for the given folder id.
     * Ownership: child preview bitmaps loaded internally are recycled before return;
     * the caller owns the returned Bitmap.
     */
    static Bitmap forId(Context context,String id,Shape shape){
        AppFolderStore store=new AppFolderStore(context);
        AppFolderStore.State state=store.read();
        AppFolderStore.Folder folder=state.folders.get(id);
        if(folder==null||!state.enabled)return null;
        HashMap<String,HomeAppCatalog.Entry> choices=new HashMap<>();
        for(HomeAppCatalog.Entry app:store.choices(state))if(app.info!=null)choices.put(app.id,app);
        ArrayList<Bitmap> icons=new ArrayList<>(3);
        try{
            for(String pkg:folder.apps){
                HomeAppCatalog.Entry app=choices.get(pkg);
                if(app==null)continue;
                Bitmap icon=AppArtwork.load(context,app.info,0L,shape!=Shape.RECTANGLE);
                if(icon!=null)icons.add(icon);
                if(icons.size()==3)break;
            }
            return render(icons,false,shape);
        }finally{
            for(Bitmap icon:icons)if(icon!=null&&!icon.isRecycled())icon.recycle();
        }
    }

    static int previewCount(int apps,boolean compact){return Math.min(apps,compact?2:3);}

    // Draw the middle thumbnail over both side thumbnails.
    static int previewDrawIndex(int layer,int count){
        return count==3&&layer>0&&layer<3?3-layer:layer;
    }

    static void previewBounds(RectF bounds,int index,int count,Shape shape){
        float offset=index-(count-1)/2f;
        float width=shape.previewWidth+(count==2?8:0);
        float x=WIDTH/2f+offset*shape.previewSpacing;
        float top=shape.previewTop+Math.abs(offset)*shape.height*.04f;
        bounds.set(x-width/2,top,x+width/2,top+shape.previewHeight);
    }

    static float previewAngle(int index,int count){return (index-(count-1)/2f)*10;}

    static void mapPreview(RectF bounds,RectF card,Shape shape){
        float x=card.width()/WIDTH,y=card.height()/shape.height;
        bounds.set(card.left+bounds.left*x,card.top+bounds.top*y,card.left+bounds.right*x,card.top+bounds.bottom*y);
    }

    /** Renders a folder cover bitmap without retaining or recycling the supplied {@code apps} bitmaps. */
    static Bitmap render(List<Bitmap> apps,boolean compact,Shape shape){
        Bitmap image=Bitmap.createBitmap(WIDTH,shape.height,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        int count=previewCount(apps.size(),compact);
        drawBack(canvas,shape,paint,false);
        drawVisiblePreviews(canvas,apps,shape,count,shape.front,paint,255);
        Bitmap frost=frost(apps,shape,count);
        drawFront(canvas,shape,frost,FROST_ALPHA,paint,false);
        if(frost!=null)frost.recycle();
        return image;
    }

    static void drawBack(Canvas canvas,Shape shape,Paint paint,boolean focused){
        glass(canvas,shape.back,shape.backRim,shape.backGlass,paint,255);
        if(focused)rim(canvas,shape.backRim,paint,0xd9ffffff,2);
    }

    static void drawFront(Canvas canvas,Shape shape,Bitmap frost,int frostAlpha,Paint paint,boolean focused){
        if(frost!=null&&frostAlpha>0){
            int save=canvas.save();
            canvas.clipPath(shape.front);
            paint.setColor(Color.WHITE);
            paint.setAlpha(frostAlpha);
            canvas.drawBitmap(frost,null,shape.frame,paint);
            canvas.restoreToCount(save);
        }
        glass(canvas,shape.front,shape.front,shape.frontGlass,paint,255);
        if(focused)rim(canvas,shape.front,paint,0xeaffffff,2);
    }

    static void drawVisiblePreviews(Canvas canvas,List<Bitmap> apps,Shape shape,int count,Path front,Paint paint,int opacity){
        int save=canvas.save();
        canvas.clipPath(shape.back);
        canvas.clipPath(front,Region.Op.DIFFERENCE);
        drawPreviews(canvas,apps,shape,count,paint,opacity);
        canvas.restoreToCount(save);
    }

    private static void drawPreviews(Canvas canvas,List<Bitmap> apps,Shape shape,int count,Paint paint,int opacity){
        RectF card=new RectF(),art=new RectF();
        Path clip=new Path();
        for(int layer=0;layer<count;layer++){
            int index=previewDrawIndex(layer,count);
            previewBounds(card,index,count,shape);
            int save=canvas.save();
            canvas.rotate(previewAngle(index,count),card.centerX(),card.centerY());
            drawCover(canvas,apps.get(index),card,PREVIEW_RADIUS,1,opacity,false,paint,clip,art);
            canvas.restoreToCount(save);
        }
    }

    // The neutral backing avoids dark halos in the half-resolution Gaussian sample.
    static Bitmap frost(List<Bitmap> previews,Shape shape,int count){
        if(count==0)return null;
        Bitmap sample=Bitmap.createBitmap(WIDTH/2,shape.height/2,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(sample);
        canvas.drawColor(0xffd5dee2);
        canvas.scale(.5f,.5f);
        drawPreviews(canvas,previews,shape,count,new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),255);
        SettingsSheetBackdrop.gaussian(sample,3.5f);
        return sample;
    }

    static void drawContactShadow(Canvas canvas,RectF bounds,float unit,Paint paint){
        int save=canvas.save();
        canvas.translate(bounds.centerX(),bounds.bottom-unit);
        canvas.scale(bounds.width()*.42f,unit*3f);
        paint.setShader(CONTACT_SHADOW);paint.setAlpha(255);
        canvas.drawCircle(0,0,1,paint);
        paint.setShader(null);
        canvas.restoreToCount(save);
    }

    static void drawFocusRim(Canvas canvas,RectF bounds,Shape shape,Paint paint){
        int save=canvas.save();
        canvas.translate(bounds.left,bounds.top);
        canvas.scale(bounds.width()/WIDTH,bounds.height()/shape.height);
        rim(canvas,shape.backRim,paint,0xd9ffffff,2);
        rim(canvas,shape.front,paint,0xeaffffff,2);
        canvas.restoreToCount(save);
    }

    static void drawCover(Canvas canvas,Bitmap bitmap,RectF bounds,float radius,float crop,int opacity,
                          boolean fadePreviewBacking,Paint paint,Path clip,RectF art){
        if(opacity<=0||bounds.isEmpty())return;
        SurfaceCorners.path(clip,bounds,radius);
        int save=canvas.save();canvas.clipPath(clip);
        boolean hasCover=bitmap!=null&&!bitmap.isRecycled();
        boolean fadeBacking=fadePreviewBacking&&hasCover;
        int backingOpacity=fadeBacking?Math.round(opacity*crop):opacity;
        if(backingOpacity>0){
            int backingColor=fadeBacking?0xffe6ebee:androidx.core.graphics.ColorUtils.blendARGB(0xff303943,0xffe6ebee,crop);
            paint.setColor(withOpacity(backingColor,backingOpacity));
            canvas.drawRect(bounds,paint);
        }
        if(hasCover){
            float scale=Math.max(bounds.width()/bitmap.getWidth(),bounds.height()/bitmap.getHeight());
            float dx=(scale*bitmap.getWidth()-bounds.width())*crop/2;
            float dy=(scale*bitmap.getHeight()-bounds.height())*crop/2;
            art.set(bounds.left-dx,bounds.top-dy,bounds.right+dx,bounds.bottom+dy);
            paint.setColor(Color.WHITE);paint.setAlpha(opacity);
            canvas.drawBitmap(bitmap,null,art,paint);
        }
        canvas.restoreToCount(save);
    }

    private static OutlinePath tabbedBack(boolean square){
        int shelf=square?24:19,radius=square?46:29,foot=square?356:200;
        OutlinePath outline=new OutlinePath();
        outline.moveTo(3,foot-radius);
        outline.lineTo(3,3+radius);
        outline.quadTo(3,3,3+radius,3);
        outline.lineTo(square?105:125,3);
        outline.cubicTo(153,3,156,shelf,190,shelf);
        outline.lineTo(357-radius,shelf);
        outline.quadTo(357,shelf,357,shelf+radius);
        outline.lineTo(357,foot-radius);
        return outline;
    }

    private static void closeTabbedBack(OutlinePath outline,boolean square){
        int radius=square?46:29,foot=square?356:200;
        outline.quadTo(357,foot,357-radius,foot);
        outline.lineTo(3+radius,foot);
        outline.quadTo(3,foot,3,foot-radius);
        outline.close();
    }

    private static OutlinePath tabbedFront(boolean square){
        int lip=square?171:94,lowerLip=square?197:118;
        int shoulder=square?40:29,foot=square?357:201,corner=square?48:32;
        OutlinePath outline=new OutlinePath();
        outline.moveTo(2,lip+shoulder);
        outline.quadTo(2,lip,2+shoulder,lip);
        outline.lineTo(square?116:128,lip);
        outline.cubicTo(159,lip,166,lowerLip,210,lowerLip);
        outline.lineTo(358-shoulder,lowerLip);
        outline.quadTo(358,lowerLip,358,lowerLip+shoulder);
        outline.lineTo(358,foot-corner);
        outline.quadTo(358,foot,358-corner,foot);
        outline.lineTo(2+corner,foot);
        outline.quadTo(2,foot,2,foot-corner);
        outline.close();
        return outline;
    }

    /** Keep the Android artwork and the phone preview on the same coordinates. */
    private static final class OutlinePath {
        final Path path=new Path();
        final StringBuilder svg=new StringBuilder();

        void moveTo(int x,int y){
            path.moveTo(x,y);
            svg.append('M').append(x).append(' ').append(y);
        }

        void lineTo(int x,int y){
            path.lineTo(x,y);
            svg.append(" L").append(x).append(' ').append(y);
        }

        void quadTo(int x1,int y1,int x2,int y2){
            path.quadTo(x1,y1,x2,y2);
            svg.append(" Q").append(x1).append(' ').append(y1).append(' ').append(x2).append(' ').append(y2);
        }

        void cubicTo(int x1,int y1,int x2,int y2,int x3,int y3){
            path.cubicTo(x1,y1,x2,y2,x3,y3);
            svg.append(" C").append(x1).append(' ').append(y1).append(' ').append(x2).append(' ').append(y2)
                .append(' ').append(x3).append(' ').append(y3);
        }

        void close(){
            path.close();
            svg.append(" Z");
        }
    }

    private static Path circleFront(){
        Path path=new Path();
        path.moveTo(5.7f,210.7f);
        path.cubicTo(11,183,48,167,85,167);
        path.cubicTo(145,167,177,209,238,209);
        path.cubicTo(290,209,323,184,343,198);
        path.quadTo(352,204,353.13f,216.8f);
        path.arcTo(CIRCLE_BOUNDS,12,158,false);path.close();
        return path;
    }

    private static Shader vertical(float top,float bottom,int start,int end){
        return new LinearGradient(0,top,0,bottom,start,end,Shader.TileMode.CLAMP);
    }
    static int withOpacity(int color,int opacity){
        return color&0x00ffffff|Math.round(Color.alpha(color)*opacity/255f)<<24;
    }
    private static void glass(Canvas canvas,Path fill,Path edge,Shader shader,Paint paint,int opacity){
        paint.setColor(Color.WHITE);paint.setAlpha(opacity);paint.setShader(shader);
        canvas.drawPath(fill,paint);paint.setShader(null);
        rim(canvas,edge,paint,withOpacity(0xbdf6fbff,opacity),2);
    }
    private static void rim(Canvas canvas,Path path,Paint paint,int color,float width){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setColor(color);
        canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
    }
}
