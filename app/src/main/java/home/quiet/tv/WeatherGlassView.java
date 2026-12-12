package home.quiet.tv;

import android.graphics.*;
import android.view.View;
import java.util.Arrays;
import java.util.Random;

/** A transparent, non-interactive surface above HOME. Units are pixels of a 1080p window. */
final class WeatherGlassView extends View {
    interface Rim { float locate(RectF bounds); }
    private static final int CAPACITY=220, BINS=112;
    private static final int DROP=1, FLAKE=2, DRIP=3, PELLET=4, SETTLING=5, RAINFALL=6, CLING=7;
    private final Rim rim;
    private final HomeActivity home;
    private final WallpaperController wallpaper;
    private Bitmap mist;
    private GlassDrops drops;
    private DockFrost frost;
    private float frostTarget;
    private Canvas film;
    private final RectF window=new RectF(),previousRim=new RectF();
    private final Path pane=new Path();
    private float paneCorner;
    private final Paint texturePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Paint wipe=new Paint(Paint.ANTI_ALIAS_FLAG);
    private long nextSample,nextMist;
    private boolean sampling;
    private final RectF bounds=new RectF();
    private final Random random=new Random();
    private final float[] water=new float[BINS], snow=new float[DockSnow.SAMPLES], drainage=new float[BINS];
    private DockSnow.Fall fall=DockSnow.Fall.NORMAL;
    private final DockSnow.Fall[] flakeFall=new DockSnow.Fall[CAPACITY];
    private final DockSnow powder=new DockSnow(snow);
    private final float[] hold=new float[CAPACITY],trackX=new float[CAPACITY],trackY=new float[CAPACITY];
    private final DockWater lip=new DockWater(water,drainage);
    private DockWater.Rain rain=DockWater.Rain.NORMAL;
    private final DockWater.Rain[] dropRain=new DockWater.Rain[CAPACITY];
    private final DockWater.Runoff runoff=(px,py,r,profile)->spawn(DRIP,px,py,r,profile.startSpeed);
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] type=new int[CAPACITY];
    private final float[] x=new float[CAPACITY], y=new float[CAPACITY], radius=new float[CAPACITY],
            speed=new float[CAPACITY], drift=new float[CAPACITY], trail=new float[CAPACITY];
    private String scene="";
    private boolean running;
    private final WeatherCadence cadence;
    private final FrameClock clock=android.os.Build.VERSION.SDK_INT>=16?new FrameClock():null;

    @android.annotation.TargetApi(16)
    private final class FrameClock implements android.view.Choreographer.FrameCallback {
        private boolean queued;
        private long next;
        void request(){
            if(!queued){queued=true;android.view.Choreographer.getInstance().postFrameCallback(this);}
        }
        @Override public void doFrame(long stamp){
            queued=false;
            if(!running||!isShown()||!hasWindowFocus())return;
            if(stamp+500_000L<next){request();return;}
            next=stamp+(wallpaper.slowGlass()?2*WeatherCadence.NORMAL:WeatherCadence.NORMAL);
            invalidate();
        }
    }
    private float rainRate,snowRate,hailRate,dew,dewTarget,wind,temperature,birth,remaining;
    private long lastFrame;
    private int activeHigh,clingCount,dropCount;

    WeatherGlassView(HomeActivity home,Rim rim,WallpaperController wallpaper){
        super(home);cadence=new WeatherCadence(home.getWindowManager().getDefaultDisplay().getRefreshRate());this.home=home;this.rim=rim;this.wallpaper=wallpaper;
        wipe.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        wipe.setColor(0x42ffffff);wipe.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(false);setClickable(false);
        if(android.os.Build.VERSION.SDK_INT>=16)setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(GONE);
    }
    void update(WeatherData data,boolean active){
        running=active;
        if(data==null){
            if(!scene.isEmpty()){
                drops=null;frost=null;frostTarget=0;lip.clearImpacts();nextSample=0;film=null;mist=null;
                Arrays.fill(type,0);Arrays.fill(water,0);Arrays.fill(snow,0);Arrays.fill(drainage,0);
                scene="";remaining=dew=dewTarget=birth=0;activeHigh=clingCount=dropCount=0;
            }
            setVisibility(GONE);lastFrame=0;return;
        }
        scene=WeatherWallpaperScene.key(data);temperature=(float)data.temperature;
        rainRate=snowRate=hailRate=0;
        switch(scene){
            case "lightRain":rain=DockWater.Rain.LIGHT;rainRate=13;break;
            case "heavyRain":rain=DockWater.Rain.HEAVY;rainRate=43;break;
            case "torrentialRain":rain=DockWater.Rain.TORRENT;rainRate=74;break;
            case "rain":case "storm":rain=DockWater.Rain.NORMAL;rainRate=22;break;
            case "flurries":fall=DockSnow.Fall.LIGHT;snowRate=fall.rate;break;
            case "snow":fall=DockSnow.Fall.NORMAL;snowRate=fall.rate;break;
            case "heavySnow":fall=DockSnow.Fall.HEAVY;snowRate=fall.rate;break;
            case "blizzard":fall=DockSnow.Fall.BLIZZARD;snowRate=fall.rate;break;
            case "wintryMix":rain=DockWater.Rain.NORMAL;fall=DockSnow.Fall.NORMAL;snowRate=20;rainRate=14;break;
            case "hail":rain=DockWater.Rain.NORMAL;hailRate=38;rainRate=12;break;
        }
        double observed=data.atmosphere.rainPerHour();
        if(!Double.isNaN(observed)){
            float amount=(float)(1-Math.exp(-observed/2));
            rainRate*=(float)Math.sqrt(amount);snowRate*=amount;hailRate*=amount;
        }
        boolean fog=scene.equals("fog");
        double humidity=data.atmosphere.humidity;
        float damp=Double.isNaN(humidity)?(fog?1:0):(float)Math.max(0,Math.min(1,(humidity-.72)/.28));
        dewTarget=fog?.18f+.82f*damp:rainRate+snowRate>0?.48f*damp:0;
        if(fog){rain=DockWater.Rain.LIGHT;rainRate=.35f+2.25f*damp;}
        frostTarget=DockFrost.target(data.atmosphere.condition,temperature,snowRate,rainRate);
        if(temperature<=0)frostTarget=Math.max(frostTarget,dewTarget*.48f);
        boolean show=frostTarget>0||frost!=null||rainRate+snowRate+hailRate>0||remaining>.02||dew>.01;
        setVisibility(show?VISIBLE:GONE);
        if(!active)lastFrame=0;
        if(show&&active)invalidate();
    }

    private void sampleSky(long now){
        if(sampling||now<nextSample||wallpaper.slowGlass())return;
        Bitmap cached=wallpaper.cachedWeatherStill();
        if(cached!=null&&!cached.isRecycled()){
            nextSample=now+(wallpaper.lightWeather()?5000:3500);
            if(running&&isShown()&&drops!=null&&getWidth()>0&&getHeight()>0){
                powder.light(cached);
                if(rainRate+hailRate>0||remaining>0)drops.sample(cached,home,bounds);
            }
            return;
        }
        sampling=true;nextSample=now+(wallpaper.lightWeather()?5000:3500);
        wallpaper.sampleGlassSky(image->{
            sampling=false;
            if(image==null)return;
            if(running&&isShown()&&drops!=null&&getWidth()>0&&getHeight()>0){
                powder.light(image);
                if(rainRate+hailRate>0||remaining>0)drops.sample(image,home,bounds);
            }
            image.recycle();
        });
    }
    private void locatePane(float corner){
        if(previousRim.equals(bounds)&&paneCorner==corner)return;
        if(!previousRim.isEmpty()){
            // Attached drops and their trails move with the glass when the Dock moves.
            for(int i=0;i<CAPACITY;i++)if(type[i]!=0&&type[i]!=SETTLING){
                x[i]=trackX[i]=bounds.left+(x[i]-previousRim.left)*bounds.width()/previousRim.width();
                y[i]=trackY[i]=bounds.top+(y[i]-previousRim.top)*bounds.height()/previousRim.height();
            }
            if(drops!=null)drops.moveTracks(previousRim,bounds);
        }
        previousRim.set(bounds);paneCorner=corner;
        pane.rewind();pane.addRoundRect(bounds,corner,corner,Path.Direction.CW);
    }

    private void fogFilm(Canvas canvas,long now){
        int w=480,h=112;
        if(film==null){
            window.set(0,0,w,h);
            mist=Bitmap.createBitmap(w,h,Bitmap.Config.ALPHA_8);
            film=new Canvas(mist);film.drawColor(Color.WHITE);
            // Thin centre, denser condensation near the cooler edges.
            RadialGradient haze=new RadialGradient(0,0,1,new int[]{0x04d4dadf,0x10d4dadf,0x2ed4dadf},
                    new float[]{0,.52f,1f},Shader.TileMode.CLAMP);
            Matrix stretch=new Matrix();stretch.setScale(window.width()*.55f,window.height()*.59f);
            stretch.postTranslate(window.centerX(),window.centerY());haze.setLocalMatrix(stretch);
            texturePaint.setShader(haze);
        }
        if(now>=nextMist){
            film.drawColor(0x20ffffff,PorterDuff.Mode.SRC_OVER);
            nextMist=now+240;
        }
        texturePaint.setAlpha(Math.round(255*dew));
        int save=canvas.save();canvas.translate(bounds.left,bounds.top);canvas.scale(bounds.width()/w,bounds.height()/h);
        canvas.drawBitmap(mist,null,window,texturePaint);canvas.restoreToCount(save);
    }
    void suspend(){running=false;lastFrame=0;}

    private int free(int kind){
        // Keep a few slots for runoff while the glass is covered in incoming drops.
        int limit=kind==DROP||kind==RAINFALL?CAPACITY-20:CAPACITY;
        for(int i=0;i<limit;i++)if(type[i]==0)return i;
        return -1;
    }
    private boolean spawn(int kind,float px,float py,float r,float v){
        int i=free(kind);if(i<0)return false;
        if(kind==DROP||kind==DRIP||kind==RAINFALL)dropRain[i]=rain;
        if(kind==FLAKE)flakeFall[i]=fall;
        type[i]=kind;x[i]=trackX[i]=px;y[i]=trackY[i]=py;
        radius[i]=r;speed[i]=v;trail[i]=0;drift[i]=random.nextFloat()*6.28f;
        hold[i]=kind==DROP?.18f+random.nextFloat()*1.9f:kind==DRIP?.05f+random.nextFloat()*.24f:0;
        if(kind==CLING){hold[i]=1.4f+random.nextFloat()*4;clingCount++;}
        if(kind==DROP||kind==DRIP)dropCount++;
        if(i+1>activeHigh)activeHigh=i+1;
        return true;
    }
    private void slide(int i,float dt,long now,boolean fog){
        float r=radius[i];
        boolean runoff=type[i]==DRIP;
        if(fog&&!runoff)r=Math.min(2.7f,r+dt*.07f);
        // Surface tension pins small beads. A merger can push a stationary bead over its threshold.
        float threshold=(fog?2.15f:3.65f)+.55f*(float)Math.sin(drift[i]);
        if(!runoff&&speed[i]<3&&r<threshold&&!fog)r-=dt*(rainRate==0?.40f:.15f);
        if(r<.7f){type[i]=0;return;}
        radius[i]=r;
        hold[i]=Math.max(0,hold[i]-dt);
        if(hold[i]==0&&(runoff||r>=threshold||speed[i]>=3)){
            float drag=.71f+.28f*(float)Math.sin(y[i]*.045f+drift[i]);
            if(runoff&&random.nextFloat()<dt*.48f)hold[i]=.08f+random.nextFloat()*.32f;
            float target=(fog&&!runoff?18:dropRain[i].slideSpeed)*drag*(runoff?1:.52f)*Math.min(1.22f,r/4);
            speed[i]+=(target-speed[i])*Math.min(1,dt*5);
            x[i]+=dt*speed[i]*.087f*(float)Math.sin(y[i]*.042f+drift[i]);
        }else speed[i]=0;
        float nextY=y[i]+speed[i]*dt;
        if(dropCount>1){
            for(int k=0;k<activeHigh;k++){
                if(k==i)continue;
                if(type[k]!=DROP&&!(runoff&&type[k]==DRIP&&y[k]>=y[i]&&speed[i]>speed[k]))continue;
                float reach=.88f*(radius[i]+radius[k]);
                float dx=x[k]-x[i];
                if(Math.abs(dx)>reach)continue;
                float dy=y[k]-Math.max(y[i],Math.min(nextY,y[k]));
                if(dx*dx+dy*dy>reach*reach)continue;
                float a=radius[i]*radius[i]*radius[i],b=radius[k]*radius[k]*radius[k];
                x[i]+=dx*b/(a+b);
                radius[i]=Math.min(11,(float)Math.cbrt(a+b));
                hold[i]=Math.min(hold[i],.12f);
                type[k]=0;
            }
        }
        if(nextY-trackY[i]>=5){
            drops.trace(trackX[i],trackY[i],x[i],nextY,radius[i],now);
            trackX[i]=x[i];trackY[i]=nextY;
        }
    }

    private void deposit(float[] field,int bin,float amount){
        field[bin]+=amount*.5f;
        field[Math.max(0,bin-1)]+=amount*.25f;field[Math.min(BINS-1,bin+1)]+=amount*.25f;
    }
    static float edge(RectF bounds,float px,float corner){
        float d=Math.max(0,corner-Math.min(px-bounds.left,bounds.right-px));
        return bounds.top+corner-(float)Math.sqrt(Math.max(0,corner*corner-d*d));
    }
    @Override protected void onDraw(Canvas canvas){
        if(!running||!isShown()||!hasWindowFocus()){lastFrame=0;return;}
        long now=getDrawingTime();float dt=lastFrame==0?1f/30:Math.min(.10f,(now-lastFrame)/1000f);lastFrame=now;
        float scale=getHeight()/1080f;if(scale<=0)return;
        float width=getWidth()/scale,corner=rim.locate(bounds)/scale;
        bounds.set(bounds.left/scale,bounds.top/scale,bounds.right/scale,bounds.bottom/scale);
        if(bounds.isEmpty()){lastFrame=0;postInvalidateDelayed(200);return;}
        locatePane(corner);
        int state=canvas.save();canvas.scale(scale,scale);
        boolean fog=scene.equals("fog");
        dew+=Math.max(-.09f*dt,Math.min(.13f*dt,dewTarget-dew));
        if(drops==null)drops=new GlassDrops();
        if(rainRate+snowRate+hailRate>0||remaining>0||frostTarget>0&&nextSample==0)sampleSky(now);
        float slope=wallpaper.precipitationSlope();
        wind=slope*200;
        float total=rainRate+snowRate+hailRate;
        birth+=total*dt*(bounds.width()/width)*(wallpaper.lightWeather()?.65f:1f);
        while(birth>=1){birth--;float pick=random.nextFloat()*total;
            int kind=pick<snowRate?FLAKE:pick<snowRate+hailRate?PELLET:DROP;
            if(kind==DROP&&!fog&&random.nextFloat()<.91f-.095f*dewTarget)kind=RAINFALL;
            // The sky already renders precipitation. Only simulate the final approach to the rim.
            float px=bounds.left+random.nextFloat()*bounds.width();
            boolean attached=kind==DROP||kind==FLAKE&&random.nextFloat()<.045f;
            float py=attached?bounds.top+random.nextFloat()*bounds.height():bounds.top-78-random.nextFloat()*86;
            float size=random.nextFloat();
            float r=fog&&kind==DROP?.75f+size*1.15f
                    :kind==DROP||kind==RAINFALL?rain.smallRadius+size*(rain.largeRadius-rain.smallRadius)
                    :kind==FLAKE?fall.minRadius+size*(fall.maxRadius-fall.minRadius):1.7f+size*3.7f;
            float v=kind==DROP?0:kind==FLAKE?(68+19*r)*fall.speed*(.8f+.4f*random.nextFloat()):330+27*r;
            if(kind==RAINFALL)v=190+32*r+rain.slideSpeed*.55f;
            spawn(attached&&kind==FLAKE?CLING:kind,px,py,r,v);
        }
        int glass=canvas.save();canvas.clipPath(pane);
        if(dew>.005)fogFilm(canvas,now);
        remaining=drops.drawTracks(canvas,now,width)?1:0;
        if(frost==null&&temperature<=0)frost=new DockFrost(BINS);
        boolean icy=frost!=null&&frost.step(frostTarget,temperature,dt,water);
        if(icy)frost.draw(canvas,bounds,corner,powder.frostOpacity());
        int limit=activeHigh;
        if(clingCount>0){
            int nextCling=0;
            for(int i=0;i<limit;i++){
                if(type[i]!=CLING)continue;
                hold[i]-=dt;
                if(temperature>0)radius[i]-=dt*(.55f+.16f*temperature);
                if(radius[i]<1||hold[i]<=0){
                    if(temperature>0){
                        type[i]=DROP;dropRain[i]=rain;radius[i]=Math.max(1.1f,radius[i]*.7f);
                        speed[i]=0;trackX[i]=x[i];trackY[i]=y[i];
                    }else type[i]=0;
                }else{
                    powder.flake(canvas,i,x[i],y[i],radius[i],drift[i]*54,.77f,185);
                    nextCling++;
                }
                remaining=1;
            }
            clingCount=nextCling;
        }
        canvas.restoreToCount(glass);
        if(!icy&&temperature>0)frost=null;
        int nextHigh=0,nextDrop=0;
        for(int i=0;i<limit;i++){
            int kind=type[i];if(kind==0)continue;
            if(kind==CLING){nextHigh=i+1;continue;}
            float old=y[i],r=radius[i];
            if(kind==SETTLING){
                // x is Dock-local while attached, so focus and layout can move the rim.
                float portion=Math.min(1-trail[i],dt/.52f);
                powder.settle(x[i],r,bounds.width(),portion,flakeFall[i],wind);
                float px=bounds.left+x[i]*bounds.width();
                float contact=edge(bounds,px,corner)-powder.height(x[i]);
                powder.flake(canvas,i,px,contact-r*.18f,r,drift[i],.85f-.61f*trail[i],(int)(225*(1-trail[i])));
                trail[i]+=portion;
                if(trail[i]>=.999f)type[i]=0;
                remaining=1;continue;
            }
            if(kind==DROP||kind==DRIP){
                slide(i,dt,now,fog);
                if(type[i]==0)continue;
                r=radius[i];
            }else if(kind==PELLET){
                speed[i]+=dt*475;x[i]+=slope*dt*speed[i]*.45f;
            }else if(kind==RAINFALL){
                x[i]+=dt*speed[i]*(slope+.012f*(float)Math.sin(drift[i]));
            }else{
                float flutter=14*(float)Math.sin(now*.0013+drift[i])+6*(float)Math.cos(now*.0023+2*drift[i]);
                x[i]+=dt*(slope*speed[i]+flutter);
            }
            y[i]+=speed[i]*dt;
            if(kind!=DRIP&&kind!=DROP&&x[i]>=bounds.left&&x[i]<=bounds.right){
                int bin=Math.min(BINS-1,(int)((x[i]-bounds.left)*BINS/bounds.width()));
                float u=(x[i]-bounds.left)/bounds.width();
                float top=edge(bounds,x[i],corner)-powder.height(u);
                if(kind==FLAKE)top-=r*.48f;
                if(old<=top&&y[i]>=top){
                    if(kind==PELLET&&speed[i]>150){speed[i]=-speed[i]*.32f;y[i]=top-1;continue;}
                    if(kind==FLAKE){
                        type[i]=SETTLING;x[i]=u;trail[i]=0;drift[i]=(float)(now*.045+drift[i]*54);
                        powder.flake(canvas,i,bounds.left+u*bounds.width(),top,r,drift[i],.87f,223);
                        remaining=1;continue;
                    }
                    lip.impact(u,r);
                    deposit(water,bin,kind==PELLET?r*.74f:r*r*.50f);type[i]=0;continue;
                }
            }
            if((kind!=DROP&&kind!=DRIP&&y[i]>bounds.top+corner+r)||y[i]>bounds.bottom+r||x[i]<bounds.left-r||x[i]>bounds.right+r){type[i]=0;continue;}
            nextHigh=i+1;
            if(type[i]==DROP||type[i]==DRIP)nextDrop++;
            remaining=1;
            float approach=Math.max(0,Math.min(1,(y[i]-bounds.top+78)/55));
            if(kind==FLAKE){
                float tumble=(float)Math.cos(now*.0021+drift[i]);
                powder.flake(canvas,i,x[i],y[i],r,(float)(now*.045+drift[i]*54),.46f+.53f*Math.abs(tumble),(int)(206*approach));
            }else if(kind==RAINFALL){
                paint.setColor(0x559ab4c4);paint.setAlpha((int)(85*approach));paint.setStrokeWidth(Math.max(.65f,r*.27f));
                canvas.drawLine(x[i]-slope*r*2.8f,y[i]-r*2.8f,x[i],y[i],paint);
                paint.setColor(0x89e4f2f7);paint.setAlpha((int)(137*approach));paint.setStrokeWidth(Math.max(.8f,r*.38f));
                canvas.drawLine(x[i]-slope*r*.95f,y[i]-r*.95f,x[i],y[i],paint);
            }else if(kind==PELLET){paint.setColor(0xe7d7e5ed);paint.setAlpha((int)(231*approach));canvas.drawCircle(x[i],y[i],r*.72f,paint);}
            else{
                if(dew>.01&&film!=null&&speed[i]>4){
                    float sx=mist.getWidth()/bounds.width(),sy=mist.getHeight()/bounds.height();
                    float localX=(x[i]-bounds.left)*sx;
                    wipe.setStrokeWidth(Math.max(.65f,2*r*sx));
                    film.drawLine(localX,(old-bounds.top)*sy,localX,(y[i]-bounds.top)*sy,wipe);
                }
                float stretch=.92f+.1f*(float)Math.sin(drift[i])+Math.min(.78f,speed[i]/260);
                drops.add(x[i],y[i],r,stretch,i%8,width);
            }
        }
        activeHigh=nextHigh;dropCount=nextDrop;
        boolean moving=total>0||remaining>0;
        boolean hasSnow=powder.thaw(temperature,dt,water);
        if(hasSnow){remaining=1;powder.draw(canvas,bounds,corner,now);}
        if(lip.draw(canvas,bounds,corner,dt,temperature,rain,rainRate>0,runoff,drops,width)){remaining=1;moving=true;}
        canvas.clipPath(pane);drops.draw(canvas);
        canvas.restoreToCount(state);
        if(moving){
            if(clock!=null)clock.request();else postInvalidateDelayed(33);
        }
        else if(hasSnow||dew>.01)postInvalidateDelayed(66);
        else if(icy||frostTarget>0)postInvalidateDelayed(100);
        else{drops=null;frost=null;setVisibility(GONE);}
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);lastFrame=0;if(focused&&running)invalidate();}
}
