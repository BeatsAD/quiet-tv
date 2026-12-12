package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.Arrays;
import java.util.Random;

/** Snow depth stays attached to the Dock as it moves. Lengths are in 1080p display units. */
final class DockSnow {
    static final int SAMPLES=320;
    private static final int ROWS=62, BASE=50, SEGMENTS=48;
    // Visual depths and flake radii are in 1080p pixels.
    enum Fall {
        LIGHT(10, 1.3f, 3.2f, 1f, .40f, 5),
        NORMAL(30, 1.7f, 5.4f, 1f, .45f, 13),
        HEAVY(74, 2.4f, 6.6f, 1.08f, .55f, 24),
        BLOWING(52, 1.6f, 4.9f, 1.2f, .54f, 19),
        BLIZZARD(108, 1.9f, 6.1f, 1.6f, 1.05f, 40);

        final float rate,minRadius,maxRadius,speed,deposit,depthLimit;
        Fall(float rate,float minRadius,float maxRadius,float speed,float deposit,float depthLimit){
            this.rate=rate;this.minRadius=minRadius;this.maxRadius=maxRadius;this.speed=speed;
            this.deposit=deposit;this.depthLimit=depthLimit;
        }
    }

    private final float[] depth;
    private final float[] exposure=new float[SAMPLES],transfer=new float[SAMPLES];
    private final Bitmap[] flakes=new Bitmap[12];
    private final byte[] grain=new byte[SAMPLES*ROWS];
    private final int[] pixels=new int[SAMPLES*ROWS];
    private final float[] mesh=new float[(SEGMENTS+1)*4];
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF flakeBounds=new RectF();
    private Bitmap bank;
    private float skyLight=.8f;
    private float lightSide;
    private long lastBake;
    private boolean dirty=true;
    private float pendingDelta;
    private volatile Bitmap[] preparedFlakes;
    private boolean preparingFlakes;

    DockSnow(float[] depth){
        this.depth=depth;
        new Random(58343).nextBytes(grain);
        // Fixed surface variations keep windward and sheltered patches anchored to the Dock.
        for(int i=0;i<SAMPLES;i++)
            exposure[i]=(float)(.6*Math.sin(i*.034)+.28*Math.sin(i*.083+.7)+.12*Math.sin(i*.137));
    }

    private void prepare(){
        if(bank==null)bank=Bitmap.createBitmap(SAMPLES,ROWS,Bitmap.Config.ARGB_8888);
        if(preparedFlakes!=null||preparingFlakes)return;
        preparingFlakes=true;
        Thread worker=new Thread(()->{
            Bitmap[] built=new Bitmap[flakes.length];
            Random shape=new Random(8523);
            int size=28;
            for(int i=0;i<built.length;i++){
                int[] crystal=new int[size*size];
                double a=shape.nextDouble()*6.28,b=shape.nextDouble()*6.28,c=shape.nextDouble()*6.28;
                for(int y=0;y<size;y++)for(int x=0;x<size;x++){
                    double u=(x+.5-size*.5)/(size*.45),v=(y+.5-size*.5)/(size*.45);
                    double angle=Math.atan2(v,u);
                    double edge=.66+.13*Math.cos(3*angle+a)+.11*Math.sin(5*angle+b)+.08*Math.cos(7*angle+c);
                    double coverage=Math.max(0,Math.min(1,(edge-Math.hypot(u,v))/.20+.5));
                    int tone=(int)Math.min(251,230-9*v+shape.nextInt(19)-9);
                    crystal[y*size+x]=Color.argb((int)(coverage*243),tone-6,tone,Math.min(255,tone+6));
                }
                built[i]=Bitmap.createBitmap(crystal,size,size,Bitmap.Config.ARGB_8888);
            }
            preparedFlakes=built;
            preparingFlakes=false;
        },"quiet-snow-flakes");
        worker.setDaemon(true);
        worker.start();
    }

    void light(Bitmap sky){
        int left=sky.getPixel(sky.getWidth()/4,sky.getHeight()/3);
        int right=sky.getPixel(3*sky.getWidth()/4,sky.getHeight()/3);
        float nextSky=(Color.green(left)+Color.green(right))/510f;
        float nextSide=(Color.green(right)-Color.green(left))/255f;
        if(Math.abs(nextSky-skyLight)>0.01f||Math.abs(nextSide-lightSide)>0.01f)dirty=true;
        skyLight=nextSky;
        // The illuminated Dock still lights nearby snow after sunset.
        int light=Math.min(255,Math.round(164+116*skyLight));
        lightSide=nextSide;
        paint.setColorFilter(new LightingColorFilter(Color.rgb(light,light,Math.min(light+6,255)),0));
    }

    float frostOpacity(){return Math.min(1,.42f+.75f*skyLight);}

    void flake(Canvas canvas,int variant,float x,float y,float r,float angle,float flatten,int alpha){
        prepare();
        Bitmap[] ready=preparedFlakes;
        if(ready==null)return;
        int save=canvas.save();
        canvas.translate(x,y);
        canvas.scale(1,flatten);
        canvas.rotate(angle);
        flakeBounds.set(-r,-r,r,r);
        paint.setAlpha(alpha);
        canvas.drawBitmap(ready[variant%ready.length],null,flakeBounds,paint);
        canvas.restoreToCount(save);
    }

    private float surface(int i){
        // The snow thins around the shoulders. Small ridges stay fixed while the bank settles.
        float t=Math.min(1,Math.min(i,SAMPLES-1-i)/21f);
        float detail=(float)(.55*Math.sin(i*.41)+.33*Math.sin(i*.73)+.18*Math.cos(i*1.51));
        return t*t*(3-2*t)*(depth[i]+detail*Math.min(1,depth[i]*.22f));
    }

    float height(float u){
        float position=Math.max(0,Math.min(1,u))*(SAMPLES-1);
        int lo=(int)position,hi=Math.min(SAMPLES-1,lo+1);
        float low=surface(lo);
        return low+(surface(hi)-low)*(position-lo);
    }

    void settle(float u,float radius,float dockWidth,float fraction,Fall fall,float wind){
        float center=u*(SAMPLES-1);
        float drift=Math.max(-1,Math.min(1,wind/130f));
        float spread=Math.max(2.2f,radius*(SAMPLES-1)/dockWidth*1.85f);
        float left=spread*(1-.6f*drift),right=spread*(1+.6f*drift);
        for(int i=Math.max(0,(int)(center-left));i<=Math.min(SAMPLES-1,center+right);i++){
            float distance=(i-center)/(i<center?left:right);
            float kernel=Math.max(0,1-distance*distance);
            float shelter=drift*exposure[i];
            float limit=fall.depthLimit*(.84f+.16f*exposure[i])*(1-.27f*Math.abs(drift)+.27f*shelter);
            float room=Math.max(0,limit-depth[i]);
            float added=radius*fall.deposit*kernel*kernel*fraction*(1+.58f*shelter+.22f*exposure[i]);
            float delta=Math.min(room,added*Math.min(1,room/(limit*.28f)));
            depth[i]+=delta;
            pendingDelta+=delta;
        }
        if(pendingDelta>=0.06f){dirty=true;pendingDelta=0;}
    }

    boolean thaw(float degrees,float dt,float[] water){
        float erosion=Math.max(0,degrees)*dt*.11f;
        float area=water.length/(float)SAMPLES;
        // Loose crystals slide down steep faces and pack into neighbouring hollows.
        // Transfer from the previous profile so the bank has no directional bias.
        for(int i=0;i<SAMPLES-1;i++){
            float difference=depth[i]-depth[i+1];
            float relaxation=.85f+Math.max(0,Math.abs(difference)-.55f)*6;
            transfer[i]=difference*Math.min(.24f,relaxation*dt);
        }
        boolean remains=false;
        for(int i=0;i<SAMPLES;i++){
            depth[i]+=(i>0?transfer[i-1]:0)-transfer[i];
            if(depth[i]<=0)continue;
            float melt=Math.min(depth[i],erosion);
            depth[i]-=melt;
            pendingDelta+=melt;
            water[i*water.length/SAMPLES]+=melt*area;
            if(degrees>0&&depth[i]<.01f){water[i*water.length/SAMPLES]+=depth[i]*area;depth[i]=0;dirty=true;}
            remains|=depth[i]>.01f;
        }
        if(pendingDelta>=0.06f){dirty=true;pendingDelta=0;}
        return remains;
    }

    private void bake(){
        Arrays.fill(pixels,0);
        for(int x=0;x<SAMPLES;x++){
            float h=surface(x);
            if(h<.025f)continue;
            float slope=(depth[Math.min(SAMPLES-1,x+2)]-depth[Math.max(0,x-2)])*.25f;
            float strength=Math.min(1,h/2);
            float sag=Math.min(6,h*.23f)*(.64f+.36f*exposure[x]);
            float top=BASE-h+.25f*sag,bottom=BASE+sag;
            for(int y=Math.max(0,(int)top-2);y<Math.min(ROWS,bottom+4);y++){
                float noise=grain[y*SAMPLES+x]/128f;
                float cap=Math.min(1,y-top+.6f+noise*.32f);
                if(cap<=0)continue;
                float edge=bottom-y+noise*.18f;
                if(edge<0){
                    int alpha=(int)(strength*54*Math.max(0,1+edge*.27f));
                    pixels[y*SAMPLES+x]=Color.argb(alpha,21,33,48);
                }else{
                    float vertical=Math.max(0,Math.min(1,edge/Math.max(1,bottom-top)));
                    float round=1-(vertical-.72f)*(vertical-.72f)*1.8f;
                    float shade=179+65*round+noise*8+(lightSide-.22f)*slope*14;
                    int g=Math.max(125,Math.min(249,(int)shade));
                    int alpha=(int)(cap*(195+58*strength)*Math.min(1,edge+.68f));
                    pixels[y*SAMPLES+x]=Color.argb(alpha,g-(int)(19-15*vertical),g,Math.min(255,g+10));
                }
            }
        }
        bank.setPixels(pixels,0,SAMPLES,0,0,SAMPLES,ROWS);
    }

    private float lastMeshLeft=Float.NaN,lastMeshTop,lastMeshRight,lastMeshBottom,lastMeshCorner;
    void draw(Canvas canvas,RectF bounds,float corner,long now){
        prepare();
        if(dirty&&now-lastBake>=120){bake();lastBake=now;dirty=false;}
        if(bounds.left!=lastMeshLeft||bounds.top!=lastMeshTop||bounds.right!=lastMeshRight||bounds.bottom!=lastMeshBottom||corner!=lastMeshCorner){
            lastMeshLeft=bounds.left;lastMeshTop=bounds.top;lastMeshRight=bounds.right;lastMeshBottom=bounds.bottom;lastMeshCorner=corner;
            for(int i=0;i<=SEGMENTS;i++){
                float x=bounds.left+bounds.width()*i/SEGMENTS;
                float y=WeatherGlassView.edge(bounds,x,corner);
                int top=i*2,bottom=2*(SEGMENTS+1)+top;
                mesh[top]=mesh[bottom]=x;mesh[top+1]=y-BASE;mesh[bottom+1]=y+ROWS-BASE;
            }
        }
        paint.setAlpha(255);
        canvas.drawBitmapMesh(bank,SEGMENTS,1,mesh,0,null,0,paint);
    }
}
