package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.SparseArray;

import static java.lang.Math.*;

/** Foreground choreography shared with phone-web/src/holidayMotion.js. All positions are functions
 * of elapsed time, so a skipped frame or a still preview does not advance a physics simulation. */
final class HolidayMotion {
    private static final double TAU=PI*2;
    private static final int GOLD=0xffffcf78,IVORY=0xfffff5cf;
    private final HolidayTheme theme;
    private final Bitmap[] images;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path path=new Path();
    private final RectF box=new RectF();
    private final SparseArray<Shader> lights=new SparseArray<>();
    private final Burst[] fireworks;
    private Canvas canvas;
    private double t,a;
    private int seed,textOffset;

    HolidayMotion(HolidayTheme theme,Bitmap[] images){
        this.theme=theme;this.images=images;
        paint.setStrokeCap(Paint.Cap.ROUND);
        fireworks=theme==HolidayTheme.SPRING?bursts():null;
    }

    void draw(Canvas target,float seconds,float alpha,int textOffset){
        if(alpha<=0)return;
        this.textOffset=textOffset;
        canvas=target;t=seconds;a=alpha;
        switch(theme){
            case CHRISTMAS:sleigh();break;
            case SPRING:for(Burst burst:fireworks)burst.draw();break;
            case NEW_YEAR:parade();break;
            default:break;
        }
        color(0xffffffff,a);
        canvas.drawBitmap(images[0],1150,148,paint);
        switch(theme){
            case CHRISTMAS:snow();break;
            case MOON:moon();break;
            case SPRING:petals();break;
            case NEW_YEAR:watch();break;
            default:break;
        }
        canvas=null;
    }

    static float smooth(double from,double to,double n){
        double f=clamp((n-from)/(to-from));
        return (float)(f*f*(3-2*f));
    }
    private static double clamp(double x){return max(0,min(1,x));}
    private static double square(double x){return x*x;}
    private double random(){
        seed=seed*1664525+1013904223;
        return (seed&0xffffffffL)/4294967296.0;
    }
    private double safe(double x,double y){
        double band=(1-smooth(684,751,y))*smooth(1,36,y);
        double clock=1-(1-smooth(635,712,x))*(1-smooth(244,320,y));
        double corner=1-smooth(1710,1790,x)*(1-smooth(135,186,y));
        double tx=x-textOffset;
        double words=1-smooth(552,636,tx)*(1-smooth(1110,1202,tx))*smooth(317,390,y)*(1-smooth(582,649,y));
        return band*clock*corner*words;
    }
    private void color(int rgb,double alpha){
        paint.setStyle(Paint.Style.FILL);paint.setShader(null);
        paint.setColor((rgb&0xffffff)|((int)(255*clamp(alpha)+.5)<<24));
    }
    private void oval(double x,double y,double rx,double ry,int tint,double alpha){
        if(alpha<.004)return;
        color(tint,alpha);
        box.set((float)(x-rx),(float)(y-ry),(float)(x+rx),(float)(y+ry));
        canvas.drawOval(box,paint);
    }
    private void line(double x,double y,double X,double Y,double width,int tint,double alpha){
        if(alpha<.004)return;
        color(tint,alpha);paint.setStrokeWidth((float)width);
        canvas.drawLine((float)x,(float)y,(float)X,(float)Y,paint);
    }
    private void glow(double x,double y,double radius,int tint,double alpha){
        if(alpha<.004||radius<=0)return;
        Shader shader=lights.get(tint);
        if(shader==null){
            int rgb=tint&0xffffff;
            shader=new RadialGradient(0,0,1,new int[]{0xff000000|rgb,0xa3000000|rgb,0x4d000000|rgb,
                    0x26000000|rgb,0x0c000000|rgb,rgb},new float[]{0,.14f,.27f,.45f,.70f,1},Shader.TileMode.CLAMP);
            lights.put(tint,shader);
        }
        color(0xffffffff,alpha);paint.setShader(shader);
        canvas.save();canvas.translate((float)x,(float)y);canvas.scale((float)radius,(float)radius);
        canvas.drawCircle(0,0,1,paint);canvas.restore();
    }
    private void star(double x,double y,double size,double alpha,double angle){
        if(alpha<.01)return;
        glow(x,y,2*size,GOLD,.4*alpha);
        canvas.save();canvas.translate((float)x,(float)y);canvas.rotate((float)toDegrees(angle));
        canvas.scale((float)size,(float)size);
        color(IVORY,alpha);path.rewind();
        path.moveTo(0,-1);path.quadTo(.11f,-.12f,.7f,0);path.quadTo(.11f,.12f,0,1);
        path.quadTo(-.11f,.12f,-.7f,0);path.quadTo(-.11f,-.12f,0,-1);
        canvas.drawPath(path,paint);canvas.restore();
    }
    private void sprite(int i,float left,float top,float width,float height,double alpha){
        color(0xffffffff,alpha);box.set(left,top,left+width,top+height);
        canvas.drawBitmap(images[i],null,box,paint);
    }

    // World positions of the sleigh, both reindeer and the moving end of a spark trail.
    private static final class Pose {
        double x,y,scale,angle,alpha,phase;
        double worldX(double u,double v){return x+scale*(u*cos(angle)-v*sin(angle));}
        double worldY(double u,double v){return y+scale*(u*sin(angle)+v*cos(angle));}
        void transform(Canvas c){
            c.translate((float)x,(float)y);c.rotate((float)toDegrees(angle));c.scale((float)scale,(float)scale);
        }
    }
    private final Pose santa=new Pose(),first=new Pose(),lead=new Pose(),past=new Pose();
    private static double route(double x){
        return 325+202/(1+exp((x-234)/91))-126/(1+exp((821-x)/63))-69/(1+exp((1320-x)/94))+5.5*sin(x/136);
    }
    private static double depth(double x){return 1.005-.346*exp(-square((x-615)/178))-.64*smooth(940,1620,x);}
    private static double slope(double x){return atan((route(x+25)-route(x-25))/50);}
    private static void carriage(Pose p,double time){
        p.x=-439+time*245-161*smooth(5.95,8.9,time);
        p.y=route(p.x)+4*sin(time*3.1);p.scale=depth(p.x);
        p.angle=slope(p.x)*.59+.026*sin(time*4.12);
        p.alpha=(1-smooth(7.74,8.65,time))*smooth(-493,-140,p.x);
    }
    private void deer(Pose p,boolean front){
        double gap=.93-.474*smooth(908,1480,santa.x)-.08*exp(-square((santa.x-386)/157));
        p.x=santa.x+(front?445:246)*gap;
        p.phase=t*7.36+(front?1.53:0);p.scale=depth(p.x)*(front?.94:1.015);
        p.y=route(p.x)-p.scale*(7.9*cos(p.phase)+2.1*sin(p.phase*2))-(front?2:0);
        p.angle=slope(p.x)*.67-.04+.074*sin(p.phase-.4);
        p.alpha=1-smooth(7.74,8.65,t);
        if(p.alpha<=0||p.x< -105)return;
        double alpha=a*p.alpha;
        canvas.save();p.transform(canvas);
        leg(true,false,p.phase,alpha);leg(false,false,p.phase,alpha);
        sprite(3,-76.8f,-76,153.6f,102.4f,alpha);
        leg(false,true,p.phase,alpha);leg(true,true,p.phase,alpha);
        canvas.restore();
    }
    private void limb(double x,double y,double endX,double endY,double start,double end,int tint,double alpha){
        double dx=endX-x,dy=endY-y,len=hypot(dx,dy);
        double u=dy/len,v=-dx/len;
        color(tint,alpha);path.rewind();
        path.moveTo((float)(x+u*start),(float)(y+v*start));
        path.lineTo((float)(endX+u*end),(float)(endY+v*end));
        path.lineTo((float)(endX-u*end),(float)(endY-v*end));
        path.lineTo((float)(x-u*start),(float)(y-v*start));path.close();
        canvas.drawPath(path,paint);
        canvas.drawCircle((float)x,(float)y,(float)start,paint);
        canvas.drawCircle((float)endX,(float)endY,(float)end,paint);
        line(x+u*start*.6,y+v*start*.6,endX+u*end*.6,endY+v*end*.6,1.1,GOLD,.42*alpha);
    }
    private void leg(boolean front,boolean near,double phase,double alpha){
        double p=phase+(near?0:1.22),s=cos(p),load=sin(p);
        double hip=(front?16.6:-52.8)+(near?0:4.3),h=11.9;
        double thigh=front?.06+.68*s+.11*load:.20-.71*s-.18*load;
        double kneeX=hip+(front?13:23)*sin(thigh),kneeY=h+(front?13:23)*cos(thigh);
        double shin=front?.48+.78*s-.38*load:-.96-.53*s+.08*load;
        double ankleX=kneeX+24*sin(shin),ankleY=kneeY+24*cos(shin);
        double angle=front?-.29+1.12*s-1.14*load:-.31-.85*s-.78*load;
        double footX=ankleX+(front?25:23)*sin(angle),footY=ankleY+(front?25:23)*cos(angle);
        int coat=near?0xffb66e34:0xff734022;
        limb(ankleX,ankleY,footX,footY,3.25,2.05,near?0xffbf8b5a:coat,alpha);
        limb(kneeX,kneeY,ankleX,ankleY,6,3.35,coat,alpha);
        limb(hip,h,kneeX,kneeY,front?8.6:10.6,5.5,coat,alpha);
        limb(footX,footY,footX+6.2*sin(angle+.28),footY+6.2*cos(angle+.28),2.85,2.45,0xff59311b,alpha);
        if(near){
            oval(hip,h,3,3,0xffd99538,alpha);
            oval(hip+.4,h-.85,1.55,1.12,IVORY,alpha);
        }
    }
    private void rein(Pose from,double x,double y,Pose to,double u,double v,double sag){
        double opacity=a*from.alpha*to.alpha;
        if(opacity<.01)return;
        float x1=(float)from.worldX(x,y),y1=(float)from.worldY(x,y);
        float x2=(float)to.worldX(u,v),y2=(float)to.worldY(u,v);
        path.rewind();path.moveTo(x1,y1);path.quadTo((x1+x2)/2,(y1+y2)/2+(float)sag,x2,y2);
        color(0xff7c3019,opacity);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.2f);
        canvas.drawPath(path,paint);paint.setStrokeWidth(.85f);paint.setColor(0xffefb765);
        paint.setAlpha((int)(opacity*220));canvas.drawPath(path,paint);
    }
    private void sleigh(){
        carriage(santa,t);
        seed=439;
        for(int i=0;i<158;i++){
            double u=(t*1.03+random())%1,age=u*1.35;
            carriage(past,t-age);
            double x=past.worldX(-103,69)+age*(6+random()*58);
            double y=past.worldY(-103,69)+(random()-.5)*(9+80*age)+17*age*age;
            double bright=pow(1-u,1.6)*a*past.alpha*safe(x,y)*(.35+.65*square(sin(t*8+i*756)));
            double size=.6+2*random();
            if(x<0||bright<.01)continue;
            if(i%20==0)star(x,y,4.3+size,bright,t*.55);
            else{
                glow(x,y,size*4.6,0xffffac3a,bright*.78);
                oval(x,y,size,size*.83,0xffffefac,bright);
            }
        }
        if(santa.alpha>0){
            canvas.save();santa.transform(canvas);sprite(2,-123,-82,246,164,a*santa.alpha);canvas.restore();
        }
        deer(lead,true);deer(first,false);
        for(int i=0;i<2;i++){
            double offset=i*8;
            rein(santa,i==1?65:57,-19+offset,first,8,-6+offset,13+2.8*sin(t*5.3+i));
            rein(first,27,-18+offset,lead,6,-6+offset,9+2.8*sin(t*5.9+i));
        }
        if(santa.x>0)star(santa.worldX(-54,2),santa.worldY(-54,2),6.6,a*santa.alpha*pow(max(0,sin(t*5.4)),8),.2);
    }
    private void snow(){
        seed=551;
        for(int i=0;i<92;i++){
            double z=random(),x=random()*1922+sin(t*1.42+5*i)*z*20-t*(6+z*4);
            double y=(random()*921+t*(30+z*46))%920-84;
            double k=a*safe(x,y)*(.25+.51*z)*(.72+.28*sin(2*t+i*4.13)),r=.72+z*z*2.12;
            if(i%12==0)star(x,y,4+z*3,k,t*.35);
            else oval(x,y,r,r,0xfffffdfa,k);
        }
        star(1530,317,6,a*square(.5+.5*cos(t*3.45+2.1)),.18);
        star(1828,264,6,a*square(.5+.5*cos(t*3.45+4.2)),.18);
        star(1661,502,10,a*square(.5+.5*cos(t*3.45+6.3)),.18);
        star(1741,583,6,a*square(.5+.5*cos(t*3.45+8.4)),.18);
    }

    // A twisting ribbon has two edges. The same strip describes silk and the foil streamers.
    private static final int[][] COLORS={
        {0xff9c4e14,0xfff2aa36,0xfffff9b5},{0xff7e101b,0xffdd3237,0xffffa27c},
        {0xff165f77,0xff4cb9c1,0xffd8fbef},{0xff844e25,0xffecbe80,0xfffffff1},
        {0xffa97837,0xfff5ca80,0xfffff9d6},{0xff398e8b,0xff9fdaca,0xfff3ffee}
    };
    private static int blend(int from,int to,double v){
        int red=(from>>16)&255,green=(from>>8)&255,blue=from&255;
        return 0xff000000|((int)(red+(((to>>16)&255)-red)*v)<<16)
                |((int)(green+(((to>>8)&255)-green)*v)<<8)|(int)(blue+((to&255)-blue)*v);
    }
    private final float[] bx=new float[101],by=new float[101],bw=new float[101],twist=new float[101],
            shine=new float[101],visibility=new float[101];
    private void node(int i,double x,double y,double width,double angle,double light,double opacity){
        bx[i]=(float)x;by[i]=(float)y;bw[i]=(float)width;twist[i]=(float)angle;
        shine[i]=(float)clamp(light);visibility[i]=(float)opacity;
    }
    private void strip(int end,int palette,double alpha){
        int[] colors=COLORS[palette];
        float left=0,top=0,right=0,bottom=0;
        for(int i=0;i<=end;i++){
            int prev=max(0,i-1),next=min(i+1,end);
            double theta=atan2(by[next]-by[prev],bx[next]-bx[prev])+PI/2;
            double width=bw[i]*cos(twist[i]),edge=bw[i]*.24*sin(twist[i]);
            float dx=(float)(width*cos(theta)-edge*sin(theta));
            float dy=(float)(width*sin(theta)+edge*cos(theta));
            float x=bx[i]-dx,y=by[i]-dy,X=bx[i]+dx,Y=by[i]+dy;
            double k=alpha*visibility[i];
            if(i>0&&k>.003){
                double light=shine[i]*2;
                int tint=light<1?blend(colors[0],colors[1],light):blend(colors[1],colors[2],light-1);
                color(tint,k);
                float u=(bx[i]-bx[prev])*.13f,v=(by[i]-by[prev])*.13f;
                path.rewind();path.moveTo(left-u,top-v);path.lineTo(right-u,bottom-v);
                path.lineTo(X+u,Y+v);path.lineTo(x+u,y+v);path.close();
                canvas.drawPath(path,paint);
                if(palette>=4){
                    line(left,top,x,y,.78,IVORY,k*.82);
                    line(right,bottom,X,Y,.69,0xffffebaf,k*.67);
                }
            }
            left=x;top=y;right=X;bottom=Y;
        }
    }

    private static void goddess(Pose p,double time){
        double enter=smooth(.06,4.56,time),exit=smooth(4.88,9.72,time);
        p.x=1190+143*enter+284*exit+17*sin(1.08*time+.7);
        p.y=664-221*enter-279*exit+10*cos(1.57*time);
        p.scale=131+201*smooth(.30,4.45,time)-212*smooth(5.2,9.27,time);
        p.angle=-.06+.075*sin(time*.93);
        p.alpha=smooth(.56,1.73,time)*(1-smooth(7,8.64,time));
    }
    private void silk(Pose p,boolean gold){
        double x0=p.worldX(gold?-.006:.045,gold?-.184:-.155);
        double y0=p.worldY(gold?-.006:.045,gold?-.184:-.155);
        double phase=gold?0:1.35,wind=smooth(1.4,3.9,t)*(1-.35*smooth(6.5,8.6,t));
        if(wind<=0)return;
        double length=(gold?330:237)*wind,amp=clamp((p.scale-80)/220)*(gold?28:25);
        for(int i=0;i<=78;i++){
            double u=i/78.0,wave=sin(u*8.24-2.7*t+phase);
            double x=x0-length*u+20*sin(6*u-2*t+phase)*u*wind;
            double y=y0+wind*((gold?-126:-48)*sin(u*1.73)+amp*wave*(1.4-.27*u)+sin(u*5.7-t+phase)*17);
            double angle=1.89*sin(5.85*u-t*1.65+phase)+.17;
            double w=(gold?11.7:6.5)*(.07+.93*pow(sin(u*PI),.44))*wind;
            double light=.49+.16*cos(7*u-t*2+phase)+.29*sin(angle+.61);
            node(i,x,y,w,angle,light,smooth(0,.08,u)*(1-smooth(.91,1,u))*safe(x,y));
        }
        strip(78,gold?4:5,p.alpha*(gold?.89:.72));
    }
    private void moon(){
        Pose lady=first;
        goddess(lady,t);lady.alpha*=a;
        glow(1500,463,324,0xffffd586,a*(.14+.07*sin(t*1.8)));
        seed=1088;
        for(int i=0;i<50;i++){
            double s=random(),x=1214+random()*564-21*t+23*sin(t*1.13+i*13);
            double y=188+((random()*562+t*(31+26*s))%562);
            double k=safe(x,y)*a*smooth(191,265,y)*(.37+.48*square(cos(t*2.6+i)))*smooth(1156,1207,x);
            if(i%6==0){
                for(int j=0;j<4;j++){
                    double angle=t*1.2+i+j*PI/2;
                    oval(x+cos(angle)*2.7,y+sin(angle)*2.7,3.2,2.1,0xffffda7c,k*.83);
                }
            }else if(i%7==0)star(x,y,5.6,k,.2*t);
            else oval(x,y,1.1+s,1.4+s,0xffffe6a0,k);
        }
        if(lady.alpha<.005)return;
        seed=8917;
        for(int i=0;i<87;i++){
            double age=(t*.66+random())%1;
            goddess(past,t-age*1.63);
            double x=past.worldX(-.21,.29)+(random()-.7)*130*age-138*age;
            double y=past.worldY(-.21,.29)+age*74+24*sin(age*5+t)*age+age*(random()-.5)*60;
            double w=1.75*random()+.26,k=(1-age)*lady.alpha*safe(x,y)*(.5+.5*square(sin(i*11+t*3)));
            glow(x,y,w*4.1,0xfff4c763,k*.66);oval(x,y,w,w*.85,0xfffffbd6,k);
        }
        silk(lady,false);silk(lady,true);
        glow(lady.x,lady.y-38,lady.scale*.66,0xfffff3d4,.26*lady.alpha);
        canvas.save();lady.transform(canvas);sprite(2,-.5f,-.5f,1,1,lady.alpha);canvas.restore();
        star(lady.worldX(.467,-.472),lady.worldY(.467,-.472),10.5,lady.alpha*(.51+.49*sin(4*t-2)),.35*t);
    }

    // Release time, position, fall speed, radius, length, half width, turns, color, phase, lateral drift.
    private static final double[][] STREAMS={
       {-.3,140,201,140,31,218,10.5,1.41,0,.8,25},
       {.54,434,185,114,23,166,7.4,1.32,1,2.6,-16},
       {.4,1100,-65,128,24,181,7,1.65,0,4.7,-28},
       {-1,1234,32,97,15,120,4.5,1.35,3,4.8,2},
       {.12,1810,87,134,23,190,9.5,1.38,1,1.2,-6},
       {2.3,627,-48,108,20,165,6,1.64,2,.9,49},
       {2.8,62,136,116,24,146,7.5,1.22,3,2.8,12},
       {3.3,323,113,100,36,229,11,1.56,0,6.15,12},
       {3.45,1281,-62,121,22,158,8.7,1.34,1,5.33,-7},
       {4.34,1804,82,129,22,174,9.5,1.26,0,.2,-7},
       {5.21,450,182,104,23,168,7,1.49,2,4.5,26},
       {5.28,886,-62,96,30,195,8.6,1.61,0,.45,38},
       {5.9,37,161,150,24,157,8,1.18,1,1,19}
    };
    private double foilVisibility(double x,double y){
        double watch=1-smooth(1260,1370,x)*(1-smooth(1710,1795,x))*smooth(199,330,y)*(1-smooth(611,709,y));
        double tx=x-textOffset;
        double words=1-smooth(563,621,tx)*(1-smooth(1121,1184,tx))*smooth(343,371,y)*(1-smooth(601,652,y));
        return safe(x,y)*watch*words;
    }
    private void parade(){
        seed=511;
        for(int i=0;i<169;i++){
            double z=random(),n=random(),v=random(),p=TAU*random(),q=TAU*random();
            double x0=random()*2000-65,y0=random()*980-186;
            double y=(y0+(50+98*z)*t+1020)%1020-130;
            double x=x0+sin(t*1.76+p)*(19+35*z)+t*(9*sin(p)+3*v);
            double roll=t*(3.5+v*3)+q,angle=t*(1.22+z)*sin(q)+p;
            double k=foilVisibility(x,y)*a*(.65+.35*z);
            if(k<.015||x< -7||x>1929)continue;
            if(i%9==0)star(x,y,5+z*5,k*(.24+.65*square(sin(roll))),t*.3);
            else if(i%5==0)oval(x,y,1+z*3,(1+z*3)*(.28+.7*abs(sin(roll))),0xffffe0a1,k);
            else{
                int[] pal=COLORS[n<.53?0:n<.73?1:n<.89?2:3];
                float l=(float)((5.4+15*z)*(.49+.51*abs(cos(roll*.8)))*.5);
                float w=(float)((3.4+4.4*z)*(.13+.87*abs(sin(roll)))*.5);
                canvas.save();canvas.translate((float)x,(float)y);canvas.rotate((float)toDegrees(angle));
                color(pal[1],k);canvas.drawRect(-l,-w,l,w,paint);
                color(pal[sin(roll+.75)>-.3?2:0],k*.8);canvas.drawRect(-l,-w,l,0,paint);
                canvas.restore();
            }
        }
        for(double[] spec:STREAMS){
            double h=t-spec[0];
            if(h<0)continue;
            double radius=spec[4],phase=spec[9],cx=spec[1]+h*spec[10]+sin(1.22*h+phase)*28;
            double cy=spec[2]+spec[3]*(h-.24+.24*exp(-4*h));
            if(cy>913||cy< -180)continue;
            for(int i=0;i<=100;i++){
                double u=i*.01,theta=u*spec[7]*1.53*TAU+phase+1.83*h,z=sin(theta),view=1+z*.071;
                double x=cx+cos(theta)*radius*view*(1+.15*sin(h+4*u))+(u-.5)*(sin(phase+1.1*h)*58+21)+sin(3.33*u-1.9*h+phase)*17;
                double y=cy+(u-.5)*spec[5]*1.10+z*radius*.59+sin(2*u+phase+2.56*h)*5;
                double tilt=.11+cos(theta+.21)*1.35+.13*sin(5*u+h+phase);
                double light=.47+.305*z+.14*cos(tilt*2+.7)+.52*pow(max(0,cos(theta-2.2+.52*sin(h))),7);
                node(i,x,y,spec[6]*view*1.08,tilt,light,foilVisibility(x,y));
            }
            strip(100,(int)spec[8],a*smooth(0,.43,h));
        }
    }
    private void watch(){
        for(int i=0;i<3;i++){
            double angle=t*.89-.83+i*2.25,x=1556+cos(angle)*173.5,y=452+sin(angle)*173.5;
            double light=a*(.25+.72*square(max(0,cos(i*7+t*3.4))));
            glow(x,y,29,0xffffdd81,light*.56);star(x,y,10.2,light,angle*.65);
        }
    }

    private Burst[] bursts(){
        return new Burst[]{
            new Burst(0,1.07,302,457,177,1.88,0,106),new Burst(1,1.99,904,155,112,1.58,1,73),
            new Burst(2,2.46,471,396,99,1.47,2,62),new Burst(3,3.67,224,496,133,1.76,1,82),
            new Burst(4,4.16,438,431,149,2,0,88),new Burst(5,4.87,1074,171,120,1.75,2,73),
            new Burst(6,5.95,180,431,103,1.57,2,66),new Burst(7,6.26,879,152,119,1.8,0,76),
            new Burst(8,6.54,379,446,188,2.16,3,116)
        };
    }
    private static final class Ember {
        double vx,vy,drag,gravity,wind,life,width,freq,phase;
        int light,tip,tail;
    }
    /** Distribute stars over two shells, then slow their outward velocity and bend the tails. */
    private final class Burst {
        final double at,x,y,duration,dx,takeoff;
        final boolean willow;
        final Ember[] stars;

        Burst(int index,double at,double x,double y,double radius,double duration,int type,int count){
            this.at=at;this.x=x;this.y=y;this.duration=duration;
            willow=type==3;
            seed=498+index*65;
            stars=new Ember[count];
            double rotation=random()*TAU;
            for(int i=0;i<count;i++){
                Ember s=stars[i]=new Ember();
                double angle=i*2.39996323+rotation+(random()-.5)*.087,z=2*(i+.4)/count-1;
                boolean outer=i%5!=0;
                double reach=radius*(outer?.92+random()*.205:.45+random()*.24)*sqrt(1-z*z)/(1+.068*z);
                boolean red=type==1?i%4!=0:type==2?i%4==2:willow?!outer:!outer||i%7==2;
                s.light=red?0xffff6949:type>=2?0xffffbc6a:0xffffad4c;
                s.tip=red?0xffff9576:0xfffff5be;
                s.tail=red?0xffff452d:type>=2?0xffffdaa2:0xffffba59;
                s.vx=reach*cos(angle);s.vy=reach*sin(angle);
                s.drag=2.4+.75*random();s.gravity=(willow?33:21)+10*random();s.wind=7*random()-2;
                s.life=duration*(.71+.34*random())*(outer?1:.75);
                s.width=(1.05+.95*random())*(outer?1:.85);
                s.freq=7+10*random();s.phase=random()*TAU;
            }
            dx=random()*38-16;takeoff=y<300?.49:.7;
        }
        void draw(){
            double h=t-at;
            if(h< -takeoff||h>duration*1.08)return;
            if(h<.21){
                for(int i=0;i<=23;i++){
                    double p=1+h/takeoff-.014*i;
                    if(p<0||p>1)continue;
                    double u=x+dx*(1-p)+.85*sin(p*7);
                    double v=y+((y<300?346:715)-y)*(1-p)*(.56+.44*(1-p));
                    double k=pow(1-i/24.0,1.7)*a*safe(u,v)*smooth(0,.16,p);
                    if(i==0)glow(u,v,23,0xffff9042,k);
                    double length=i==0?4.2:1.4;
                    oval(u+sin(11*i)*i*.19,v,length*.57,length,0xffffdaa0,k);
                }
            }
            if(h<0)return;
            double flash=a*smooth(0,.044,h)*exp(-h*6);
            glow(x,y,102,0xffffa453,flash*.86);glow(x,y,23,0xffffda87,flash);
            for(int i=0;i<stars.length;i++){
                Ember s=stars[i];
                if(h>s.life)continue;
                double f=h/s.life,distance=1-exp(-s.drag*h);
                double tipX=x+s.vx*distance+s.wind*h,tipY=y+s.vy*distance+s.gravity*h*h;
                double length=(.255+.54*f)*(willow?1.38:1);
                double base=a*safe(tipX,tipY)*smooth(.008,.095,h)*(1-smooth(.5,1,f));
                if(base<.018)continue;
                double intensity=base*(.67+.33*square(cos(s.phase+h*s.freq)));
                double lastX=tipX,lastY=tipY;
                for(int j=1;j<=9;j++){
                    double u=j/9.0,p=h-u*length;
                    if(p<.01)break;
                    double d=1-exp(-s.drag*p),tx=x+d*s.vx+s.wind*p,ty=y+d*s.vy+s.gravity*p*p;
                    double fall=pow(1-u,1.03),tail=intensity*fall*safe(tx,ty)*(1.14-.63*f);
                    if(f<.49||willow||sin(j*2.6+s.phase*3)>0)
                        line(lastX,lastY,tx,ty,s.width*(1.04-.46*u),s.tail,tail);
                    if(j%2==1&&tail>.02)oval(tx,ty,s.width*.76,s.width*.76,s.light,fall*intensity);
                    lastX=tx;lastY=ty;
                }
                glow(tipX,tipY,s.width*7.5,s.light,intensity*.95);
                oval(tipX,tipY,s.width*(1.18-f*.3),s.width,s.tip,intensity);
                if(i%4==0&&f>.35&&sin(h*s.freq+s.phase)>.86)star(tipX,tipY,4.2,intensity*.86,0);
            }
        }
    }
    private void petals(){
        glow(1634,462,142,0xffffb84e,(.18+.11*sin(t*2.6))*a);
        seed=285;
        for(int i=0;i<19;i++){
            double z=random(),p=(random()+t*(.18+z*.101))%1,angle=-1.5*t+i*7;
            double x=1294+354*random()-p*173+33*sin(i+4*p),y=288+82*random()+p*436;
            double k=safe(x,y)*smooth(0,.19,p)*(1-smooth(.84,1,p))*a;
            if(i%3==0){
                canvas.save();canvas.translate((float)x,(float)y);canvas.rotate((float)toDegrees(angle));
                oval(0,0,6+2*z,(2.8+1.8*z)*(.35+.64*abs(sin(t*2+i))),0xffe76453,.9*k);
                oval(1,-1,4,1.7,0xffffb692,.93*k);
                canvas.restore();
            }else{
                oval(x,y,1.15+z,1.4+z,0xfffce3a9,k*.8);
                glow(x,y,5.4,0xffffb249,.36*k);
            }
        }
    }
}
