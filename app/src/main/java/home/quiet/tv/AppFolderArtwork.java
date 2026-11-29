package home.quiet.tv;

import android.content.Context;
import android.graphics.*;
import java.util.*;

final class AppFolderArtwork {
    private AppFolderArtwork(){}

    private static final int WIDTH=360;
    private static final RectF CIRCLE_BOUNDS=new RectF(3,3,357,357);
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

        Shape(int height,int previewTop,int previewWidth,int previewHeight,int previewSpacing,boolean circle){
            this.height=height;
            this.previewTop=previewTop;this.previewWidth=previewWidth;
            this.previewHeight=previewHeight;this.previewSpacing=previewSpacing;
            frame=new RectF(0,0,WIDTH,height);
            boolean square=height==WIDTH;
            back=circle?circlePath():tabbedBack(square,true);
            backRim=circle?back:tabbedBack(square,false);
            front=circle?circleFront():tabbedFront(square);
            backGlass=vertical(3,height,0xd4e5ebee,0x8cb3bec6);
            frontGlass=vertical(height*.45f,height,0xcceff2f4,0xe3c4cdd2);
        }

        static Shape from(String setting){
            if("circle".equals(setting))return CIRCLE;
            return "square".equals(setting)?SQUARE:RECTANGLE;
        }
    }

    static Shape currentShape(Context context){
        return Shape.from(new DesktopSettingsStore(context).iconShape());
    }

    static Bitmap forId(Context context,String id,Shape shape){
        AppFolderStore store=new AppFolderStore(context);
        AppFolderStore.State state=store.read();
        AppFolderStore.Folder folder=state.folders.get(id);
        if(folder==null||!state.enabled)return null;
        HashMap<String,HomeAppCatalog.Entry> choices=new HashMap<>();
        for(HomeAppCatalog.Entry app:store.choices(state))if(app.info!=null)choices.put(app.id,app);
        ArrayList<Bitmap> icons=new ArrayList<>(3);
        for(String pkg:folder.apps){
            HomeAppCatalog.Entry app=choices.get(pkg);
            if(app==null)continue;
            icons.add(AppArtwork.load(context,app.info));
            if(icons.size()==3)break;
        }
        return render(icons,false,shape);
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
            drawCover(canvas,apps.get(index),card,PREVIEW_RADIUS,1,opacity,paint,clip,art);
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

    static void drawCover(Canvas canvas,Bitmap bitmap,RectF bounds,float radius,float crop,int opacity,Paint paint,Path clip,RectF art){
        if(opacity<=0||bounds.isEmpty())return;
        SurfaceCorners.path(clip,bounds,radius);
        int save=canvas.save();canvas.clipPath(clip);
        paint.setColor(withOpacity(androidx.core.graphics.ColorUtils.blendARGB(0xff303943,0xffe6ebee,crop),opacity));
        canvas.drawRect(bounds,paint);
        if(bitmap!=null&&!bitmap.isRecycled()){
            float scale=Math.max(bounds.width()/bitmap.getWidth(),bounds.height()/bitmap.getHeight());
            float dx=(scale*bitmap.getWidth()-bounds.width())*crop/2;
            float dy=(scale*bitmap.getHeight()-bounds.height())*crop/2;
            art.set(bounds.left-dx,bounds.top-dy,bounds.right+dx,bounds.bottom+dy);
            paint.setColor(Color.WHITE);paint.setAlpha(opacity);
            canvas.drawBitmap(bitmap,null,art,paint);
        }
        canvas.restoreToCount(save);
    }

    private static Path tabbedBack(boolean square,boolean fill){
        int shelf=square?24:19,radius=square?46:29,foot=square?356:200;
        Path path=new Path();
        path.moveTo(3,foot-radius);path.lineTo(3,3+radius);
        path.quadTo(3,3,3+radius,3);
        path.lineTo(square?105:125,3);
        path.cubicTo(153,3,156,shelf,190,shelf);
        path.lineTo(357-radius,shelf);path.quadTo(357,shelf,357,shelf+radius);
        path.lineTo(357,foot-radius);
        if(fill){
            path.quadTo(357,foot,357-radius,foot);path.lineTo(3+radius,foot);
            path.quadTo(3,foot,3,foot-radius);path.close();
        }
        return path;
    }

    private static Path tabbedFront(boolean square){
        int lip=square?171:94,lowerLip=square?197:118;
        int shoulder=square?40:29,foot=square?357:201,corner=square?48:32;
        Path path=new Path();
        path.moveTo(2,lip+shoulder);path.quadTo(2,lip,2+shoulder,lip);
        path.lineTo(square?116:128,lip);
        path.cubicTo(159,lip,166,lowerLip,210,lowerLip);
        path.lineTo(358-shoulder,lowerLip);path.quadTo(358,lowerLip,358,lowerLip+shoulder);
        path.lineTo(358,foot-corner);path.quadTo(358,foot,358-corner,foot);
        path.lineTo(2+corner,foot);path.quadTo(2,foot,2,foot-corner);path.close();
        return path;
    }

    private static Path circlePath(){
        Path path=new Path();
        path.addOval(CIRCLE_BOUNDS,Path.Direction.CW);
        return path;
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
