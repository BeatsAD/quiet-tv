package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import java.util.Arrays;
import java.util.Random;

/** Water held on the Dock lip and the beads growing underneath its low points. */
final class DockWater {
    enum Rain {
        LIGHT(1.2f,2.5f,1.25f,17,62),
        NORMAL(1.6f,4.4f,2.8f,36,112),
        HEAVY(2.2f,5.4f,5.5f,72,197),
        TORRENT(3.2f,6.5f,10.5f,136,355);

        final float smallRadius,largeRadius,releaseVolume,startSpeed,slideSpeed;
        Rain(float smallRadius,float largeRadius,float releaseVolume,float startSpeed,float slideSpeed){
            this.smallRadius=smallRadius;this.largeRadius=largeRadius;this.releaseVolume=releaseVolume;
            this.startSpeed=startSpeed;this.slideSpeed=slideSpeed;
        }
    }

    interface Runoff { boolean release(float x,float y,float radius,Rain rain); }
    private final float[] water,beads,frozen,releaseScale,offset;
    private final Random surface=new Random(7943);
    private final int[] outlet;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ripple=new RectF();
    private final Paint filmPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap surfaceFilm;
    private int[] pixels;
    private float[] relief,reflection;
    private float filmAge;
    private boolean filmDirty=true;
    private final RectF strip=new RectF();
    private final float[] heights,previousHeights;
    private final float[] hitX=new float[32],hitSize=new float[32],age=new float[32];
    private int nextHit;

    DockWater(float[] water,float[] beads){
        this.water=water;this.beads=beads;int n=water.length;
        heights=new float[n];previousHeights=new float[n];frozen=new float[n];
        outlet=new int[n];releaseScale=new float[n];offset=new float[n];
        for(int first=0;first<n;){
            int end=Math.min(n,first+3+surface.nextInt(12));
            int low=first+surface.nextInt(end-first);
            Arrays.fill(outlet,first,end,low);
            first=end;
        }
        for(int i=0;i<n;i++)if(outlet[i]==i)nextBead(i);
        clearImpacts();
    }

    void clearImpacts(){Arrays.fill(age,1);Arrays.fill(frozen,0);}

    void impact(float u,float size){
        hitX[nextHit]=u;hitSize[nextHit]=size;age[nextHit]=0;
        nextHit=(nextHit+1)%age.length;
    }

    private void nextBead(int i){
        releaseScale[i]=.65f+surface.nextFloat()*.75f;
        int first=i,last=i;
        while(first>0&&outlet[first-1]==i)first--;
        while(last+1<outlet.length&&outlet[last+1]==i)last++;
        offset[i]=.58f*(first-i+surface.nextFloat()*(last-first+1)-.5f);
    }

    private boolean splashes(Canvas canvas,RectF rim,float corner,float dt){
        boolean active=false;
        for(int i=0;i<age.length;i++){
            if(age[i]>=.32f)continue;
            age[i]+=dt;
            if(rim.isEmpty())continue;
            active=true;
            float t=Math.min(1,age[i]/.32f),size=hitSize[i];
            float x=rim.left+hitX[i]*rim.width();
            int bin=Math.round(hitX[i]*(heights.length-1));
            float y=WeatherGlassView.edge(rim,x,corner)-heights[bin];
            float radius=(2+size*3)*t;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.8f);
            paint.setColor(0xffedf8ff);paint.setAlpha((int)(122*(1-t)));
            ripple.set(x-radius,y-1.4f,x+radius,y+1.4f);
            canvas.drawArc(ripple,8,159,false,paint);
            if(size<2.7f)continue;
            paint.setStyle(Paint.Style.FILL);
            for(int j=0;j<3;j++){
                float side=(j-1)*.86f+.32f*(float)Math.sin(i*13+j);
                float lift=size*(1.2f+.75f*(float)Math.cos(i+j*7));
                canvas.drawCircle(x+side*t*size*3,y-lift*4*t*(1-t),(.55f+size*.12f)*(1-.55f*t),paint);
            }
        }
        return active;
    }

    // A narrow cross-section along the curved lip. Surface tension gathers shallow
    // water into lenses. Thick water joins them and bends a second reflection below.
    private void film(Canvas canvas,RectF rim,float corner,float dt){
        // Reuse the strip while the Dock resizes during focus changes.
        int w=360,h=80;
        if(surfaceFilm==null){
            surfaceFilm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            pixels=new int[w*h];relief=new float[w];reflection=new float[w];
            for(int i=0;i<w;i++){
                double x=i*4.0+23*Math.sin(i*4.0*.019)+8*Math.cos(i*4.0*.037)+2*Math.sin(i*4.0*.12);
                relief[i]=(float)(.55*Math.sin(x*.046)+.30*Math.sin(x*.089+1)+.15*Math.cos(x*.18));
                reflection[i]=(float)(.48+.28*Math.sin(x*.094)+.19*Math.cos(x*.29)+.08*Math.sin(x*.53));
            }
            filmAge=1;filmDirty=true;
        }
        filmAge+=dt;
        if(filmDirty&&filmAge>=.10f){
            filmAge=0;filmDirty=false;Arrays.fill(pixels,0);
            for(int x=0;x<w;x++){
                float u=x*(water.length-1f)/(w-1),t=u-(int)u;
                int i=(int)u,j=Math.min(water.length-1,i+1);
                // Cubic interpolation removes angular joins between simulation cells.
                float a=heights[Math.max(0,i-1)],b=heights[i],c=heights[j],d=heights[Math.min(water.length-1,j+1)];
                float depth=b+.5f*t*(c-a+t*(2*a-5*b+4*c-d+t*(3*(b-c)+d-a)));
                float wet=depth*(.88f+.54f*relief[x])-.56f+.61f*relief[x];
                if(wet<=0)continue;
                float taper=Math.min(1,Math.min(x,w-1-x)*rim.width()/(w-1)/Math.max(1,corner));
                float cap=(float)Math.sqrt(wet*(wet+2))*taper;
                if(cap<.18f)continue;
                float edge=24+WeatherGlassView.edge(rim,rim.left+x*rim.width()/(w-1),corner)-rim.top;
                float top=edge-cap,base=edge+Math.min(4,.37f*cap);
                float glint=reflection[x],opacity=Math.min(1,cap*.66f);
                for(int y=Math.max(0,(int)top-1);y<=Math.min(h-1,(int)base+1);y++){
                    float v=(y+.5f-top)/(base-top);
                    float mask=Math.max(0,Math.min(1,Math.min(y+1.25f-top,base-y+.75f)));
                    float sky=Math.max(0,1-Math.abs(v-.21f)*3.1f);
                    float shine=Math.max(0,1-Math.abs(y+.5f-top-.14f*cap)*1.18f);
                    float focus=Math.max(0,1-Math.abs(v-.82f+.07f*relief[x])*6);
                    float light=Math.min(1,.10f+.36f*sky+shine*glint*glint*1.25f+focus*(.24f+.62f*(1-glint)));
                    int alpha=(int)(opacity*mask*Math.min(244,88+90*Math.abs(2*v-1)+120*shine*glint*glint));
                    pixels[y*w+x]=Color.argb(alpha,(int)(14+241*light),(int)(31+224*light),(int)(44+211*light));
                }
            }
            surfaceFilm.setPixels(pixels,0,w,0,0,w,h);
        }
        strip.set(rim.left,rim.top-24,rim.right,rim.top-24+h);
        canvas.drawBitmap(surfaceFilm,null,strip,filmPaint);
    }

    boolean draw(Canvas canvas,RectF rim,float corner,float dt,float degrees,Rain rain,boolean raining,
                 Runoff runoff,GlassDrops drops,float width){
        int n=water.length;
        boolean visible=!rim.isEmpty(),active=false;
        // Spread neighbouring pools gradually. A dry gap remains until water reaches it.
        for(int i=1;i<n;i++){
            float exchange=(water[i-1]-water[i])*Math.min(.2f,dt*.7f);
            water[i-1]-=exchange;water[i]+=exchange;
        }
        for(int i=0;i<n;i++){
            float amount=Math.max(0,water[i]-.045f*dt);
            float flow=Math.min(amount,dt*(.16f*amount+.43f*Math.max(0,amount-7)));
            water[i]=amount-flow;
            beads[outlet[i]]+=flow;
        }
        boolean wet=false;
        float spacing=rim.width()/(n-1);
        for(int i=0;i<n;i++){
            float amount=(water[Math.max(0,i-1)]+2*water[i]+water[Math.min(n-1,i+1)])*.25f;
            float next=18*amount/(11+amount);
            if(Math.abs(next-previousHeights[i])>.04f){previousHeights[i]=next;filmDirty=true;}
            heights[i]=next;
            wet|=heights[i]>.06f;
            float x=rim.left+spacing*i;
            if(i==outlet[i]&&(beads[i]>.001f||frozen[i]>0)){
                // Keep this outlet pinned until the frozen drop has thawed.
                float freeze=degrees<=0?Math.min(6*releaseScale[i]-frozen[i],
                        beads[i]*Math.min(1,dt*(.7f-.15f*degrees))):
                        -Math.min(frozen[i],dt*(.08f+.11f*degrees));
                frozen[i]+=freeze;beads[i]-=freeze;
                float beadX=Math.max(rim.left,Math.min(rim.right,x+offset[i]*spacing));
                float lip=WeatherGlassView.edge(rim,beadX,corner);
                if(visible&&frozen[i]>.03f){
                    float size=2.18f*(float)Math.cbrt(frozen[i]),stretch=.8f+.11f*frozen[i];
                    drops.add(beadX,lip+size*stretch*.72f,size,stretch,GlassDrops.PENDANT,width);
                    paint.setColor(0x99c6ecff);paint.setStrokeWidth(size*.48f);
                    canvas.drawLine(beadX-size*.45f,lip,beadX,lip+size*stretch*1.52f,paint);
                }
                if(!raining)beads[i]=Math.max(0,beads[i]-dt*.14f);
                float threshold=rain.releaseVolume*releaseScale[i];
                float volume=Math.min(beads[i],threshold*1.8f);
                float fullness=Math.min(1,volume/threshold);
                float r=2.18f*(float)Math.cbrt(volume);
                float stretch=.58f+.8f*fullness*fullness;
                float center=lip+r*stretch*.72f;
                if(visible&&beads[i]>=threshold&&runoff.release(beadX,center,r,rain)){
                    beads[i]-=volume;if(frozen[i]==0)nextBead(i);active=true;
                }else if(visible&&volume>.035f){
                    drops.add(beadX,center,r,stretch,GlassDrops.PENDANT,width);
                }
            }
            active|=water[i]>.001f||beads[i]>.001f||frozen[i]>.001f;
        }
        if(visible&&wet)film(canvas,rim,corner,dt);else filmAge=1;
        return splashes(canvas,rim,corner,dt)||active;
    }
}
