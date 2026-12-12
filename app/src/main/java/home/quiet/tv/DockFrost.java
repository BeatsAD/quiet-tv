package home.quiet.tv;

import android.graphics.*;
import java.util.Random;

/** Rime grows inward from the glass edge. Liquid freezing on the lip stays in its original bin. */
final class DockFrost {
    private final float[] ice;
    private float cover;
    private Corners corners;
    private final Path clip=new Path(),ridge=new Path(),crest=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);

    DockFrost(int bins){ice=new float[bins];}

    static float target(String scene,float degrees,float snowRate,float rainRate){
        if(degrees>0)return 0;
        float cold=Math.min(1,.42f-degrees*.12f);
        if(rainRate>0&&snowRate==0&&!"fog".equals(scene)&&!"morningFog".equals(scene)&&!"haze".equals(scene)&&!"smoky".equals(scene))
            return rainRate>0?Math.min(1,.52f+rainRate*.018f)*(.75f+.25f*cold):0;
        if("fog".equals(scene)||"morningFog".equals(scene))return .48f*cold;
        if(degrees<=-15||"frigid".equals(scene))return .62f*cold;
        return cold*Math.min(1,snowRate/110f+(snowRate>0?.22f:0)+rainRate*.006f);
    }

    boolean step(float target,float degrees,float dt,float[] water){
        float old=cover;
        if(target>cover)cover=Math.min(target,cover+dt*(.035f+.05f*target));
        else if(degrees>0)cover=Math.max(0,cover-dt*(.014f+.009f*degrees));
        else cover=Math.max(target,cover-dt*.004f);
        if(degrees>0&&old>cover){
            // Condensate follows the two main growth sites.
            water[ice.length-4]+=(old-cover)*26;
            water[3]+=(old-cover)*12;
        }
        boolean active=cover>0;
        for(int i=0;i<ice.length;i++){
            if(degrees<=0){
                float fraction=Math.min(1,dt*(.7f-.15f*degrees));
                float capacity=Math.max(0,13-ice[i]);
                float film=Math.min(capacity,water[i]*fraction);
                water[i]-=film;ice[i]+=film;
            }else{
                float melt=Math.min(ice[i],dt*(.12f+.13f*degrees));
                ice[i]-=melt;water[i]+=melt;
            }
            active|=ice[i]>0;
        }
        if(cover==0)corners=null;
        return active;
    }

    void draw(Canvas canvas,RectF rim,float radius,float light){
        if(cover>0){
            if(corners==null)corners=new Corners();
            float scale=Math.min(1.2f,Math.min(rim.width()/690,rim.height()/270));
            corners.draw(canvas,rim,scale,cover,light,paint);
        }
        // A translucent frozen meniscus with a light crest and a darker contact edge.
        float spacing=rim.width()/(ice.length-1);
        ridge.rewind();crest.rewind();
        for(int i=0;i<ice.length;){
            if(ice[i]<.025f){i++;continue;}
            int first=Math.max(0,i-1);
            while(i<ice.length&&ice[i]>=.025f)i++;
            int last=Math.min(ice.length-1,i);
            float x=rim.left+first*spacing,y=WeatherGlassView.edge(rim,x,radius);
            ridge.moveTo(x,y);crest.moveTo(x,y);
            for(int k=first;k<=last;k++){
                float amount=(ice[Math.max(0,k-1)]+2*ice[k]+ice[Math.min(ice.length-1,k+1)])*.25f;
                float nx=rim.left+k*spacing,ny=WeatherGlassView.edge(rim,nx,radius)-amount*.68f;
                ridge.quadTo(x,y,(x+nx)/2,(y+ny)/2);
                crest.quadTo(x,y,(x+nx)/2,(y+ny)/2);
                x=nx;y=ny;
            }
            ridge.lineTo(x,y);crest.lineTo(x,y);
            for(int k=last;k>=first;k--){
                x=rim.left+k*spacing;ridge.lineTo(x,WeatherGlassView.edge(rim,x,radius)+.6f);
            }
            ridge.close();
        }
        if(ridge.isEmpty())return;
        paint.setColor(0x759dc5e1);canvas.drawPath(ridge,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.2f);
        paint.setColor(0x53395670);canvas.drawPath(ridge,paint);
        paint.setStrokeWidth(.9f);paint.setColor(0xbceffaff);canvas.drawPath(crest,paint);
        paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);
    }

    /** Keep the branching pattern fixed as the growth front advances and retreats. */
    private static final class Corners {
        private static final int W=300,H=184;
        private volatile Bitmap texture;
        private Bitmap visible;
        private Canvas layer;
        private volatile boolean building;
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random=new Random();
        private final Matrix matrix=new Matrix();
        private final Rect source=new Rect();
        private final RectF dest=new RectF();
        private final RadialGradient mask=new RadialGradient(0,0,1,
                new int[]{Color.WHITE,Color.WHITE,0x78ffffff,0},new float[]{0,.32f,.68f,1},Shader.TileMode.CLAMP);
        private int stage=-1;

        Corners(){
            startBuild();
        }

        private void startBuild(){
            if(building||texture!=null)return;
            building=true;
            Thread worker=new Thread(()->{
                Bitmap built=Bitmap.createBitmap(W,H*2,Bitmap.Config.ARGB_8888);
                Canvas c=new Canvas(built);
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                Random rng=new Random();
                for(int k=0;k<2;k++){
                    int save=c.save();c.translate(0,k*H);c.clipRect(0,0,W,H);
                    p.setShader(new RadialGradient(18,18,205,new int[]{0x6698bdd7,0x238baecc,0},
                            new float[]{0,.46f,1},Shader.TileMode.CLAMP));
                    c.drawRect(0,0,W,H,p);p.setShader(null);
                    Path facet=new Path();
                    for(int i=0;i<65;i++){
                        float x=rng.nextFloat()*133,y=rng.nextFloat()*83;
                        float length=7+rng.nextFloat()*46;
                        facet.rewind();facet.moveTo(x,y);facet.lineTo(x+length,y+length*.37f);
                        facet.lineTo(x+length*.42f,y+length*rng.nextFloat());facet.close();
                        p.setColor(i%3==0?0x19355370:0x12def6ff);c.drawPath(facet,p);
                    }
                    for(int i=0;i<33;i++){
                        boolean top=i%3!=0;
                        float along=12+rng.nextFloat()*rng.nextFloat()*(top?205:118);
                        double angle=(top?1.48:.14)+(rng.nextFloat()-.5)*1.32;
                        branch(c,p,rng,top?along:0,top?0:along,16+rng.nextFloat()*62,angle,2);
                    }
                    for(int i=0;i<3600;i++){
                        float x=rng.nextFloat()*W,y=rng.nextFloat()*H;
                        if(rng.nextFloat()>.15f+.85f*(1-x/W)*(1-y/H))continue;
                        float r=.32f+1.06f*(float)Math.pow(rng.nextFloat(),4);
                        p.setColor(0xff294563);p.setAlpha(62);c.drawCircle(x,y+.75f,r+.22f,p);
                        p.setColor(0xffe7f8ff);p.setAlpha(76+rng.nextInt(176));c.drawCircle(x,y,r,p);
                    }
                    c.restoreToCount(save);
                }
                texture=built;
                building=false;
            },"quiet-frost-corners");
            worker.setDaemon(true);
            worker.start();
        }

        private static void branch(Canvas c,Paint p,Random rng,float x,float y,float length,double angle,int order){
            float dx=(float)Math.cos(angle)*length,dy=(float)Math.sin(angle)*length;
            p.setStrokeWidth(.44f+order*.24f);
            p.setColor(0x32283851);c.drawLine(x,y+.8f,x+dx,y+dy+.8f,p);
            p.setColor(0xffe1f6ff);p.setAlpha(89+rng.nextInt(104));
            c.drawLine(x,y,x+dx,y+dy,p);
            if(order==0)return;
            for(int j=1;j<=6;j++){
                float t=.09f+j*.117f;
                double fork=angle+(j%2==0?1:-1)*(1.04+rng.nextFloat()*.13);
                branch(c,p,rng,x+dx*t,y+dy*t,length*(1-t)*(.18f+.46f*rng.nextFloat()),fork,order-1);
            }
        }

        void draw(Canvas canvas,RectF rim,float scale,float cover,float light,Paint paint){
            Bitmap tex=texture;
            if(tex==null)return;
            if(visible==null){
                visible=Bitmap.createBitmap(W,H*2,Bitmap.Config.ARGB_8888);
                layer=new Canvas(visible);
                pen.setAlpha(255);
                pen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            }
            int next=Math.round(cover*24);
            if(stage!=next){
                stage=next;visible.eraseColor(0);layer.drawBitmap(tex,0,0,null);
                for(int k=0;k<2;k++){
                    float reach=52+cover*245;
                    matrix.setScale(reach,reach*.58f);matrix.postTranslate(16,16+k*H);
                    mask.setLocalMatrix(matrix);pen.setShader(mask);
                    layer.drawRect(0,k*H,W,(k+1)*H,pen);
                }
            }
            for(int i=0;i<4;i++){
                boolean right=i%2==0,top=i==0||i==3;
                float weight=i==0?1:i==1?.69f:i==2?.38f:.29f;
                float strength=i<2?Math.min(1,cover*2.4f):Math.max(0,(cover-.65f)*1.8f);
                if(strength<=0)continue;
                int save=canvas.save();
                canvas.translate(right?rim.right:rim.left,top?rim.top:rim.bottom);
                float s=scale*weight;
                canvas.scale(right?-s:s,top?s:-s);
                int y=(i%2)*H;source.set(0,y,W,y+H);dest.set(0,0,W,H);
                paint.setAlpha(Math.round(255*strength*light*(i==0?1:.84f)));
                canvas.drawBitmap(visible,source,dest,paint);
                canvas.restoreToCount(save);
            }
            paint.setAlpha(255);
        }
    }
}
