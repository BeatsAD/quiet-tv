package home.quiet.tv;

import android.graphics.*;

/** Small, reusable lens maps. Normals bend the actual desktop behind each drop. */
final class GlassDrops {
    private static final int SIZE=22, SIDE=16, STRIDE=SIZE*SIDE, SHAPES=9;
    static final int PENDANT=SHAPES-1;
    private final Bitmap atlas=Bitmap.createBitmap(STRIDE,STRIDE,Bitmap.Config.ARGB_8888);
    private final int[] pixels=new int[STRIDE*STRIDE];
    private final RectF[] bounds=new RectF[SIDE*SIDE];
    private final Rect source=new Rect();
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    private static final float[] dx=new float[SHAPES*SIZE*SIZE],dy=new float[SHAPES*SIZE*SIZE];
    private static final int[] alpha=new int[SHAPES*SIZE*SIZE],gain=new int[SHAPES*SIZE*SIZE],shine=new int[SHAPES*SIZE*SIZE];
    static {
        for(int shape=0;shape<SHAPES;shape++){
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++){
                int i=(shape*SIZE+y)*SIZE+x;
                double u=(x+.5-SIZE*.5)/(SIZE*.41),v=(y+.5-SIZE*.5)/(SIZE*.41);
                double angle=Math.atan2(v,u);
                double rim=1+.055*Math.sin(3*angle+shape*2)+.035*Math.cos(5*angle+shape);
                if(shape==PENDANT)u/=Math.max(.42,1+.48*v);
                double r=Math.hypot(u,v)/rim;
                if(r>1.04)continue;
                double nz=Math.sqrt(Math.max(.025,1-r*r));
                double bend=1/(.58+nz);
                dx[i]=(float)(-u*bend);
                dy[i]=(float)(-v*bend);
                double hx=u+.33+.09*Math.sin(shape),hy=v+.55;
                double specular=Math.exp(-38*hx*hx-95*hy*hy);
                double caustic=Math.exp(-48*(r-.73)*(r-.73))*Math.max(0,v+.18*u);
                double border=Math.exp(-150*(r-.91)*(r-.91));
                double reflection=Math.max(0,-v-.3*u)*border;
                gain[i]=(int)(255*(.97-(.42+.10*u)*border-.15*Math.max(0,-v)));
                shine[i]=(int)Math.min(255,255*specular+165*caustic+67*reflection);
                alpha[i]=(int)(Math.min(1,(1.04-r)*10)*Math.min(247,128+86*r+shine[i]));
            }
        }
    }
    private Bitmap backdrop;
    private int[] colors;
    private int count;
    private static final int TRACKS=640;
    private final float[] fromX=new float[TRACKS],fromY=new float[TRACKS],toX=new float[TRACKS],
            toY=new float[TRACKS],thickness=new float[TRACKS];
    private final long[] deposited=new long[TRACKS];
    private int nextTrack,activeTracks;

    void trace(float x0,float y0,float x1,float y1,float radius,long now){
        int i=nextTrack;
        if(deposited[i]==0)activeTracks++;
        fromX[i]=x0;fromY[i]=y0;toX[i]=x1;toY[i]=y1;
        thickness[i]=radius;deposited[i]=now;
        nextTrack=(i+1)%TRACKS;
    }

    void moveTracks(RectF from,RectF to){
        if(activeTracks==0)return;
        float sx=to.width()/from.width(),sy=to.height()/from.height();
        for(int i=0;i<TRACKS;i++)if(deposited[i]!=0){
            fromX[i]=to.left+(fromX[i]-from.left)*sx;toX[i]=to.left+(toX[i]-from.left)*sx;
            fromY[i]=to.top+(fromY[i]-from.top)*sy;toY[i]=to.top+(toY[i]-from.top)*sy;
        }
    }

    boolean drawTracks(Canvas canvas,long now,float width){
        if(activeTracks==0)return false;
        boolean active=false;
        paint.setStrokeCap(Paint.Cap.BUTT);
        for(int i=0;i<TRACKS;i++){
            if(deposited[i]==0)continue;
            float life=1-(now-deposited[i])/(1800+thickness[i]*420);
            if(life<=0){deposited[i]=0;if(activeTracks>0)activeTracks--;continue;}
            active=true;
            float radius=thickness[i]*life;
            paint.setStrokeWidth(Math.max(.4f,radius*.64f));
            paint.setColor(Color.argb((int)(25*life),28,43,49));
            canvas.drawLine(fromX[i],fromY[i],toX[i],toY[i],paint);
            paint.setStrokeWidth(Math.max(.35f,radius*.12f));
            paint.setColor(Color.argb((int)(36*life),233,246,252));
            float edge=radius*.25f;
            canvas.drawLine(fromX[i]+edge,fromY[i],toX[i]+edge,toY[i],paint);
            if(i%23==0&&radius>1.5f)add(fromX[i]-radius*.42f,fromY[i],radius*.24f,1,i%8,width);
        }
        paint.setAlpha(255);
        return active;
    }

    GlassDrops(){
        for(int i=0;i<bounds.length;i++)bounds[i]=new RectF();
    }

    void sample(Bitmap sky,HomeActivity home,RectF rim){
        int w=sky.getWidth(),h=sky.getHeight();
        if(backdrop==null||backdrop.getWidth()!=w||backdrop.getHeight()!=h){
            backdrop=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            colors=new int[w*h];
        }
        Canvas canvas=new Canvas(backdrop);
        canvas.drawBitmap(sky,0,0,null);
        float dw=Math.max(1,home.getWindow().getDecorView().getWidth());
        float dh=Math.max(1,home.getWindow().getDecorView().getHeight());
        if(rim!=null&&!rim.isEmpty()){
            float sx=w/dw,sy=h/dh;
            canvas.save();
            canvas.clipRect(rim.left*sx,rim.top*sy,rim.right*sx,rim.bottom*sy);
            canvas.scale(sx,sy);
            home.drawWeatherForeground(canvas);
            canvas.restore();
        }
        backdrop.getPixels(colors,0,w,0,0,w,h);
    }

    void add(float x,float y,float radius,float stretch,int shape,float width){
        if(count==bounds.length||radius<.35f)return;
        float rx=radius*1.22f,ry=rx*stretch;
        bounds[count].set(x-rx,y-ry,x+rx,y+ry);
        int start=(count/SIDE*STRIDE+count%SIDE)*SIZE;
        int w=backdrop==null?1:backdrop.getWidth(),h=backdrop==null?1:backdrop.getHeight();
        float sx=x*w/width,sy=y*h/1080f,scale=(6+radius*3.6f)*w/width;
        int map=shape*SIZE*SIZE;
        for(int row=0;row<SIZE;row++){
            int dst=start+row*STRIDE;
            for(int col=0;col<SIZE;col++,map++){
                if(alpha[map]==0){pixels[dst+col]=0;continue;}
                int px=Math.max(0,Math.min(w-1,Math.round(sx+dx[map]*scale)));
                int py=Math.max(0,Math.min(h-1,Math.round(sy+dy[map]*scale)));
                int c=colors==null?0xff87929c:colors[py*w+px];
                int light=shine[map],transmission=gain[map]*(255-light)/255;
                pixels[dst+col]=Color.argb(alpha[map],light+Color.red(c)*transmission/255,
                        light+Color.green(c)*transmission/255,light+Color.blue(c)*transmission/255);
            }
        }
        count++;
    }

    void draw(Canvas canvas){
        if(count==0)return;
        atlas.setPixels(pixels,0,STRIDE,0,0,STRIDE,((count+SIDE-1)/SIDE)*SIZE);
        for(int i=0;i<count;i++){
            int x=i%SIDE*SIZE,y=i/SIDE*SIZE;
            source.set(x,y,x+SIZE,y+SIZE);
            canvas.drawBitmap(atlas,source,bounds[i],paint);
        }
        count=0;
    }
}
