package home.quiet.tv;

import android.graphics.*;
import android.text.*;
import java.io.*;
import static home.quiet.tv.SaverLibraryCatalog.*;

/** Shared 1920 x 1080 drawing for the TV, the settings panel and paired phone previews. */
final class SaverArtwork {
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    private final Bitmap base;
    private final Rect page=new Rect(0,0,1920,1080);
    private final Lettering heading,wish;
    private final Item item;

    static void checkThumbnail(byte[] data)throws IOException{bounds(data,384,216,"image/jpeg");}
    static void checkHd(byte[] data)throws IOException{bounds(data,1280,720,"image/webp");}
    private static void bounds(byte[] data,int w,int h,String type)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        require(o.outWidth==w&&o.outHeight==h&&type.equals(o.outMimeType));
    }
    static void validate(SaverPack pack)throws IOException{
        int[] h=pack.item.titleRect,m=pack.item.messageRect;
        bounds(pack.background,1920,1080,"image/jpeg");
        bounds(pack.title,h[2],h[3],"image/png");
        if(m!=null)bounds(pack.message,m[2],m[3],"image/png");
        // Decode a small sample before publishing. A valid header alone is insufficient.
        for(byte[] data:new byte[][]{pack.background,pack.title,pack.message})
            if(data!=null)bitmap(data,8).recycle();
    }
    private static Bitmap bitmap(byte[] bytes,int scale)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=scale;
        Bitmap result=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
        require(result!=null);return result;
    }
    private interface Lettering {void draw(Canvas canvas);}
    private Lettering ink(byte[] bytes,int[] r,int scale)throws IOException{
        Bitmap image=bitmap(bytes,scale);
        Rect area=new Rect(r[0],r[1],r[0]+r[2],r[1]+r[3]);
        return canvas->canvas.drawBitmap(image,null,area,paint);
    }
    private static TextPaint pen(String color,int size){
        TextPaint result=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        result.setTypeface(Typeface.SERIF);result.setColor(Color.parseColor(color));result.setTextSize(size);
        return result;
    }
    @SuppressWarnings("deprecation")
    private static StaticLayout fit(String text,String color,int size,int width,int height){
        TextPaint style=pen(color,size);
        StaticLayout layout;
        do{
            style.setTextSize(size);
            layout=new StaticLayout(text,style,width,Layout.Alignment.ALIGN_CENTER,1.12f,0,false);
            size-=2;
        }while(layout.getHeight()>height&&size>=22);
        return layout;
    }
    private static Lettering line(StaticLayout layout,float x,float y){
        return canvas->{
            canvas.save();canvas.translate(x-layout.getWidth()/2f,y-layout.getHeight()/2f);
            layout.draw(canvas);canvas.restore();
        };
    }
    private static Lettering column(String[] columns,String color,int size,int[] region){
        TextPaint style=pen(color,size);style.setTextAlign(Paint.Align.CENTER);
        float cx=region[0]+region[2]*.5f,cy=region[1]+region[3]*.5f;
        return canvas->{
            for(int c=0;c<columns.length;c++){
                String s=columns[c];
                float x=cx+((columns.length-1)*.5f-c)*size*1.35f;
                float step=size*1.1f,start=cy-(s.length()-1)*step*.5f-(style.ascent()+style.descent())*.5f;
                for(int j=0;j<s.length();j++)canvas.drawText(s,j,j+1,x,start+j*step,style);
            }
        };
    }
    SaverArtwork(SaverPack pack,SaverGreeting greeting,boolean chinese,boolean small)throws IOException{
        item=pack.item;
        int sample=small?2:1;
        base=bitmap(pack.background,sample);
        String title=greeting.heading(chinese),message=greeting.message;
        boolean originalTitle=title.equals(item.title),originalWish=message.equals(item.message);
        boolean vertical=item.vertical&&title.matches("[一-龥]{4}")&&
            (message.isEmpty()||originalWish||message.matches("[一-龥]{1,9}(，[一-龥]{1,9})?"));
        if(vertical){
            heading=originalTitle?ink(pack.title,item.titleRect,sample):
                column(new String[]{title},item.ink,Math.min(146,item.size),item.titleRect);
            if(message.isEmpty())wish=null;
            else if(originalWish)wish=ink(pack.message,item.messageRect,sample);
            else wish=column(message.split("，"),item.sub,Math.min(46,item.small),item.messageRect);
        }else if(!item.vertical&&originalTitle){
            heading=ink(pack.title,item.titleRect,sample);
            if(message.isEmpty())wish=null;
            else if(originalWish)wish=ink(pack.message,item.messageRect,sample);
            else{
                int top=item.titleRect[1]+item.titleRect[3]+10;
                StaticLayout text=fit(message,item.sub,item.small,item.width,Math.min(260,1000-top));
                float center=item.messageRect==null?top+text.getHeight()*.5f:
                    item.messageRect[1]+item.messageRect[3]*.5f;
                wish=line(text,item.x,Math.max(center,top+text.getHeight()*.5f));
            }
        }else{
            int height=Math.min(600,2*Math.min(item.y-70,1010-item.y));
            StaticLayout body=message.isEmpty()?null:fit(message,item.sub,item.small,item.width,height/2);
            int extra=body==null?0:body.getHeight()+34;
            StaticLayout main=fit(title,item.ink,item.size,item.width,Math.min(280,height-extra));
            heading=line(main,item.x,item.y-extra*.5f);
            wish=body==null?null:line(body,item.x,item.y+(main.getHeight()+34)*.5f);
        }
    }
    void draw(Canvas canvas,int width,int height,float time){
        float scale=Math.min(width/1920f,height/1080f);
        canvas.drawColor(Color.BLACK);canvas.save();
        canvas.translate((width-1920*scale)/2,(height-1080*scale)/2);
        canvas.scale(scale,scale);
        canvas.drawBitmap(base,null,page,paint);
        canvas.translate(14*(float)Math.sin(time*.05712),10*(float)Math.sin(time*.11424));
        heading.draw(canvas);
        if(wish!=null)wish.draw(canvas);
        canvas.restore();
    }
    byte[] jpeg()throws IOException{
        Bitmap snapshot=Bitmap.createBitmap(768,432,Bitmap.Config.ARGB_8888);
        try{
            draw(new Canvas(snapshot),768,432,0);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!snapshot.compress(Bitmap.CompressFormat.JPEG,91,bytes))throw new IOException("屏保预览暂不可用");
            return bytes.toByteArray();
        }finally{snapshot.recycle();}
    }
}
