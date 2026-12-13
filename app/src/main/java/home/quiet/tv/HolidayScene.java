package home.quiet.tv;

import android.graphics.*;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

/** A nine-second timeline. Positions are expressed in the artwork's 1280 x 720 coordinates. */
final class HolidayScene {
    private static final int GOLD=0xffffcf78,IVORY=0xfffff0ce;
    private static final int[] RIBBON={0xffffabd1,0xff80dce6,0xfffddc82,0xffd4abfa,0xfffe815f};
    private static final int[] BALLOON={0xffed5a9b,0xff55bbd3,0xffeda95d,0xffb681dd,0xffed6e72};
    private static final String[] SCROLLS={"万象更新","福满人间"};
    private static final String[] COUNTDOWN={"3","2","1"};
    private static final float[] RANDOM=new float[1024];
    static {
        for(int i=0;i<RANDOM.length;i++){
            double n=Math.sin(i*127.1+41.7)*43758.5453;
            RANDOM[i]=(float)(n-Math.floor(n));
        }
    }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final RectF bounds=new RectF();
    private final Bitmap[] pictures;
    private final HolidayTheme theme;
    private final String title;
    private final StaticLayout message;
    private final Shader metal,wash,glow,dark;
    private final Shader[] balloons;
    private final boolean simple,low=Build.VERSION.SDK_INT<21;
    private final float titleSize;
    private float t,opacity;
    private Canvas canvas;

    @SuppressWarnings("deprecation")
    HolidayScene(HolidaySettings.Greeting greeting,Bitmap[] pictures){
        this.pictures=pictures;
        simple=pictures==null;
        theme=greeting.theme==null?HolidayTheme.WEDDING:greeting.theme;
        title=greeting.text;
        metal=new LinearGradient(0,-48,0,53,theme.colors,new float[]{0,.57f,1},Shader.TileMode.CLAMP);
        int tint;
        switch(theme){
            case SPRING:case NATIONAL:tint=0xff650d1c;break;
            case DRAGON:tint=0xff063e42;break;
            case CHRISTMAS:case NEW_YEAR:case MOON:case QIXI:tint=0xff191c48;break;
            case BIRTHDAY:case MOTHER:case VALENTINE:tint=0xff511338;break;
            default:tint=0xff402735;
        }
        wash=new LinearGradient(0,0,0,720,new int[]{tint,0x00121120,tint},null,Shader.TileMode.CLAMP);
        glow=new RadialGradient(0,0,1,theme.colors[1],theme.colors[1]&0xffffff,Shader.TileMode.CLAMP);
        dark=new RadialGradient(0,0,1,0xee10091a,0x0010091a,Shader.TileMode.CLAMP);
        balloons=new Shader[theme==HolidayTheme.BIRTHDAY&&!simple?BALLOON.length:0];
        for(int i=0;i<balloons.length;i++){
            int base=BALLOON[i];
            balloons[i]=new RadialGradient(-.31f,-.36f,1.58f,new int[]{0xfffff8f5,base,base,0xff392445},
                new float[]{0,.26f,.62f,1},Shader.TileMode.CLAMP);
        }
        paint.setTypeface(Typeface.create("serif",Typeface.BOLD));paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(80);
        float width=simple?860:theme==HolidayTheme.QIXI?450:412;
        titleSize=Math.min(title.length()>4?72:83,80*width/Math.max(1,paint.measureText(title)));
        text.setColor(IVORY);text.setShadowLayer(5,0,2,Color.BLACK);
        StaticLayout layout=null;
        if(!greeting.wish.isEmpty()){
            for(int size=25;size>=12;size--){
                text.setTextSize(size);
                layout=new StaticLayout(greeting.wish,text,simple?800:450,Layout.Alignment.ALIGN_CENTER,1,0,false);
                if(layout.getHeight()<=58)break;
            }
        }
        message=layout;
    }

    int still(){return theme.still;}
    // The phone places its local animation using the same geometry as the TV frame.
    static final class Placement {
        float x,y,scale;
        void measure(int width,int height,float top,float bottom,boolean forecastVisible){
            // Scale the complete composition uniformly into the gap left by the clock and Dock.
            float unit=Math.min(width/960f,height/540f);
            bottom=Math.min(height/unit-12,bottom);
            float room=bottom-top,scale=Math.min(.608f,Math.max(0,room)/510f);
            boolean narrow=room<148;
            if(narrow)scale=Math.min(.30f,Math.max(.18f,(bottom-68)/520f));
            float center=narrow?Math.max(120,(68+bottom)*.5f):(bottom+top)*.5f;
            x=narrow?width*(forecastVisible?.792f:.208f):width*.5f;
            y=unit*center;
            this.scale=scale*unit;
        }
    }
    private final Placement placement=new Placement();
    void draw(Canvas target,int width,int height,int elapsed,float top,float bottom,boolean forecastVisible){
        canvas=target;t=elapsed*.001f;
        opacity=rise(0,.26f)*(1-rise(7.65f,1.35f));
        int save=canvas.save();
        placement.measure(width,height,top,bottom,forecastVisible);
        if(!simple){
            canvas.save();canvas.scale(width/1280f,height/720f);
            shade(wash,.66f);canvas.drawRect(0,0,1280,720,paint);canvas.restore();
        }
        canvas.translate(placement.x,placement.y);
        canvas.scale(placement.scale,placement.scale);canvas.translate(-640,-352);
        if(!simple){
            canvas.save();canvas.clipRect(-440,-130,1720,790);
            switch(theme){
                case SPRING:spring();break;
                case LANTERN:lantern();break;
                case DRAGON:dragon();break;
                case MOON:moon();break;
                case NATIONAL:national();break;
                case NEW_YEAR:newYear();break;
                case CHRISTMAS:christmas();break;
                case BIRTHDAY:birthday();break;
                case LABOR:labor();break;
                case WEDDING:wedding();break;
                case DOUBLE_NINTH:autumn();break;
                case MOTHER:mother();break;
                case FATHER:father();break;
                case VALENTINE:valentine();break;
                case QIXI:qixi();break;
            }
            canvas.restore();
        }
        greeting();
        canvas.restoreToCount(save);
        canvas=null;
    }

    private static float rand(int i){return RANDOM[i&1023];}
    private static float sin(float x){return (float)Math.sin(x);}
    private static float cos(float x){return (float)Math.cos(x);}
    private static float clamp(float x){return Math.max(0,Math.min(1,x));}
    private float rise(float start,float duration){float p=clamp((t-start)/duration);return p*p*(3-2*p);}
    private float ease(float start,float duration){float p=1-clamp((t-start)/duration);return 1-p*p*p;}
    private void color(int c,float a){
        paint.setStyle(Paint.Style.FILL);paint.setShader(null);paint.setColor(c);
        paint.setAlpha(Math.round((c>>>24)*opacity*clamp(a)));
    }
    private void shade(Shader shader,float a){color(Color.WHITE,a);paint.setShader(shader);}
    private void stroke(int c,float width,float a){color(c,a);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);}
    private void orb(float x,float y,float rx,float ry,float a,Shader shader){
        canvas.save();canvas.translate(x,y);canvas.scale(rx,ry);
        shade(shader,a);canvas.drawCircle(0,0,1,paint);canvas.restore();
    }
    private void picture(int i,float x,float y,float w,float angle,float alpha){
        if(alpha<=0)return;
        Bitmap b=pictures[i];float half=Math.abs(w)*.5f,h=half*b.getHeight()/b.getWidth();
        canvas.save();canvas.translate(x,y);canvas.rotate(angle);
        if(w<0)canvas.scale(-1,1);
        bounds.set(-half,-h,half,h);color(Color.WHITE,alpha);
        canvas.drawBitmap(b,null,bounds,paint);canvas.restore();
    }
    private void star(float x,float y,float size,int c,float a){
        color(c,a);path.rewind();
        path.moveTo(x+size,y);
        for(int i=1;i<8;i++){
            float r=i%2==0?size:size*.27f,angle=.785398f*i;
            path.lineTo(x+r*cos(angle),y+r*sin(angle));
        }
        path.close();canvas.drawPath(path,paint);
    }
    private void greeting(){
        float p=simple?1:rise(theme==HolidayTheme.NEW_YEAR?3.06f:theme==HolidayTheme.BIRTHDAY?1.6f:1.47f,.85f);
        if(p<=0)return;
        float x=simple?640:theme.x,y=(simple?329:theme.y)+16*(1-p);
        canvas.save();canvas.translate(x,y);
        orb(0,24,simple?600:365,150,.9f*p,dark);
        paint.setTextSize(titleSize);
        float base=-(paint.ascent()+paint.descent())*.5f;
        stroke(0xff351625,5,p*.8f);canvas.drawText(title,0,base+1,paint);
        shade(metal,p);canvas.drawText(title,0,base,paint);
        if(message!=null){
            if(message.getLineCount()==1&&message.getLineWidth(0)<258){
                for(int side=-1;side<=1;side+=2){
                    stroke(theme.colors[1],1.5f,p);canvas.drawLine(139*side,69,179*side,69,paint);
                    star(179*side,69,6,IVORY,p*(.7f+.3f*sin(t*2)));
                }
            }
            text.setAlpha(Math.round(255*p*opacity));
            canvas.translate(-message.getWidth()*.5f,53);message.draw(canvas);
        }
        canvas.restore();
    }

    private void fireworks(float x,float y,float at,float radius){
        float age=t-at;
        if(age<0||age>3.2f)return;
        float r=ease(at,1.45f)*radius,a=clamp((3.2f-age)/1.2f)*clamp(age/.11f);
        for(int i=0;i<52;i+=low?2:1){
            float angle=.12083f*i+rand(i+19)*.22f,d=r*(.42f+.57f*rand(i+51));
            float dx=cos(angle)*d,dy=sin(angle)*d,fall=age*age*7,tail=.66f+.16f*rand(i+15);
            stroke(theme.colors[i%3],.9f+rand(i+4)*1.7f,a);
            canvas.drawLine(x+dx*tail,y+dy*tail+fall*.8f,x+dx,y+dy+fall,paint);
            if(i%3==0)star(x+dx,y+dy+fall,3+rand(i+8)*2,IVORY,a);
        }
        if(age<.88f)star(x,y,18+age*45,IVORY,1-age/.88f);
    }
    private void drift(int count,boolean up,boolean petals){
        for(int i=0;i<count;i+=low?2:1){
            float r=rand(i+52),s=rand(i+109);
            float x=rand(i+11)*1280+sin(t*.9f+r*8)*36;
            float y=(rand(i+82)*710+(up?-1:1)*t*(25+112*s)+2840)%710-22;
            float a=rise(.32f+r*1.7f,.8f)*(.25f+.65f*s)*(.65f+.35f*sin(t*3.5f+i));
            if(petals){
                float w=6+12*r;
                canvas.save();canvas.translate(x,y);canvas.rotate(t*65+i*49);
                color(theme.colors[i%3],a);bounds.set(-w,-w*.38f,w,w*.38f);
                canvas.drawOval(bounds,paint);canvas.restore();
            }else if(i%8==0)star(x,y,4+r*5,IVORY,a);
            else{color(theme.colors[i%2],a);canvas.drawCircle(x,y,1+r*3,paint);}
        }
    }
    private void spring(){
        float scroll=rise(.08f,1.12f);
        for(int side=0;side<2;side++){
            float x=side==0?130:1149,bottom=168+306*scroll;
            color(0xffad1524,scroll);canvas.drawRect(x-29,168,x+29,bottom,paint);
            stroke(GOLD,3,scroll);canvas.drawLine(x-36,168,x+36,168,paint);canvas.drawLine(x-36,bottom,x+36,bottom,paint);
            color(GOLD,scroll);paint.setTextSize(35);
            for(int i=0;i<4;i++)if(bottom>224+i*67)canvas.drawText(SCROLLS[side],i,i+1,x,224+i*67,paint);
            float delay=side==0?.2f:.49f,p=ease(delay,1.35f),cy=-70+401*p;
            x=side==0?224:1059;
            picture(0,x,cy,114+10*side,5*sin(5*t+delay),p);
            for(int i=0;i<36;i++){
                float age=t-delay-.78f-rand(i+30)*4.5f;
                if(age<=0||age>.7f)continue;
                float dx=(i%2==0?1:-1)*(6+age*(46+rand(i+15)*103)),dy=cy+54+rand(i+15)*50+age*age*53;
                stroke(GOLD,2,1-age/.7f);canvas.drawLine(x+dx,dy,x+dx*.8f,dy-6,paint);
            }
        }
        fireworks(346,174,2.68f,128);fireworks(921,190,3.5f,150);
        fireworks(229,273,4.33f,126);fireworks(1036,209,4.63f,178);fireworks(795,193,5.58f,131);
        float p=ease(1.12f,1.74f);
        orb(415,343,245,205,p*.52f,glow);
        canvas.save();canvas.translate(415,343);canvas.scale(.68f+.32f*p,.68f+.32f*p);
        canvas.rotate(45+5*(1-p)+1.5f*sin(t*1.4f));
        color(0xffb4192a,p);canvas.drawRect(-109,-109,109,109,paint);
        stroke(GOLD,5,p);canvas.drawRect(-106,-106,106,106,paint);
        stroke(GOLD,1,p);canvas.drawRect(-95,-95,95,95,paint);
        canvas.rotate(-45);color(GOLD,p);paint.setTextSize(129);canvas.drawText("福",0,40,paint);
        canvas.restore();
        picture(1,411,612-112*ease(2.57f,1.6f),212,-4,rise(2.65f,1.4f));
        drift(89,false,false);
    }
    private void lantern(){
        for(int i=0;i<28;i+=low?2:1){
            float x=46+1190*rand(i+420)+11*sin(t*.35f+i),y=492-rand(i+53)*310-(t-1.35f)*29;
            picture(0,x,y,23+40*rand(i),5*sin(t+x),.7f*rise(rand(i)*1.7f,1));
        }
        for(int i=0;i<2;i++){
            float delay=i==0?.88f:1.33f,p=ease(delay,2.24f);
            picture(0,i==0?237:1038,714-392*p-26*sin(t*.75f+delay),161+15*i,5*sin(t*1.3f+i),p);
        }
        drift(85,true,false);
        float p=ease(1.2f,1.95f);
        picture(1,395,647-183*p,227,-3,p);
        for(int i=0;i<3;i++){
            float x=360+31*i,y=414+7*sin(t+i);
            path.rewind();path.moveTo(x,y);path.cubicTo(x+23,y-28,x-16,y-56,x+15*sin(t*2+i),y-83);
            stroke(IVORY,2,.43f*p);canvas.drawPath(path,paint);
        }
        p=ease(2.35f,1.68f);picture(2,1141-179*p,527-115*p,353,0,p);
    }
    private void dragon(){
        for(int i=0;i<10;i++){
            path.rewind();
            for(int x=-200;x<=1500;x+=20){
                float y=354+20*i+sin(x*.014f+t*2+i)*12+sin(x*.021f-t*2)*6;
                if(x==-200)path.moveTo(x,y);else path.lineTo(x,y);
            }
            stroke(0xff93fff3,1.6f,rise(0,1)*.45f);canvas.drawPath(path,paint);
        }
        float p=ease(.63f,4.45f),x=-330+1219*p+33*clamp((t-4.2f)/4.8f),y=422+7*sin(t*3.5f);
        picture(0,x,y,570,1.2f*sin(t*2.7f),p);
        for(int i=0;i<67;i++){
            float a=(t*1.7f+rand(i))%1,dx=x-256+rand(i+62)*523-a*(38+rand(i+662)*176);
            color(0xffb6fff5,p*(1-a));canvas.drawCircle(dx,y+47-a*(77+rand(i+81)*39)+a*a*79,2+rand(i)*3,paint);
        }
        drift(33,false,true);
    }
    private void moon(){
        float p=ease(.25f,3.8f),y=498-223*p,r=124+10*p;
        orb(895,y,r*2,r*2,p*.7f,glow);
        color(0xffffedc0,p);canvas.drawCircle(895,y,r,paint);
        for(int i=0;i<18;i++){
            float a=rand(i)*6.28f,d=rand(i+46)*94;
            orb(895+d*cos(a),y+d*sin(a),21+rand(i+67)*22,14+rand(i+36)*21,.11f*p,dark);
        }
        p=ease(1.05f,3.85f);
        picture(0,686+378*p,431-168*p-58*sin(p*3.14159f)+5*sin(t*1.3f),216,-11+8*p,p);
        p=ease(2.15f,2.31f);picture(1,164+173*p,640-192*p,317,0,p);
        picture(2,127,693-191*ease(2.28f,1.72f),159,-2+sin(t*.65f),p);
        drift(88,false,false);
    }
    private void rays(float center,float alpha){
        for(int i=0;i<10;i++){
            float x=-340+i*235;
            path.rewind();path.moveTo(center,588);path.lineTo(x-68,-110);path.lineTo(x+68,-110);path.close();
            color(GOLD,alpha*(.04f+rand(i)*.09f));canvas.drawPath(path,paint);
        }
    }
    private void national(){
        rays(660,rise(.08f,1.6f));
        float p=ease(.7f,2.2f);
        picture(0,-365+761*p,363+sin(t*1.58f)*12,478,-6+sin(t*1.57f)*2.7f,p);
        fireworks(264,179,3.34f,128);fireworks(1070,183,3.73f,135);
        fireworks(735,172,4.5f,130);fireworks(1034,226,5.2f,195);
        drift(65,true,false);
    }
    private void newYear(){
        float p=ease(.12f,1.8f);
        orb(936,361,389,385,.45f*p,glow);
        picture(0,936,361,300+52*p,7-7.5f*p,p);
        for(int i=0;i<3;i++){
            float age=t-2.82f-i*.28f;
            if(age<0||age>4.5f)continue;
            stroke(IVORY,2,.62f*(1-age/4.5f));canvas.drawCircle(936,361,160+age*58,paint);
        }
        if(t<3){
            paint.setTextSize(126+24*(t%1));color(IVORY,1-t%1);
            canvas.drawText(COUNTDOWN[(int)t],514,367,paint);
        }
        fireworks(245,223,3.45f,153);fireworks(665,145,4.07f,141);
        fireworks(1078,191,4.62f,132);fireworks(341,203,5.42f,184);
        drift(68,true,false);
    }
    private void christmas(){
        drift(112,false,false);
        float p=ease(.45f,2.4f);
        picture(0,938,630-269*p,344,0,p);
        float star=ease(1.66f,1.9f);star(1130-193*star,66+87*star,28,GOLD,star);
        for(int i=0;i<24;i++){
            float y=222+rand(i+120)*282,w=(y-153)*.48f;
            star(938-w+rand(i+19)*w*2,y,5+rand(i)*5,GOLD,p*(.6f+.4f*sin(t*3+i)));
        }
        p=ease(3.37f,1.66f);picture(2,785,616-120*p,171,-5,p);
        p=clamp((t-.92f)/5.85f);
        float x=-245+1775*p,y=329-sin(p*3.14159f)*87+sin(t*2.48f)*8;
        for(int i=0;i<34;i++)star(x-210-i*11,y+50+rand(i+45)*48,2+rand(i)*4,GOLD,(1-i/34f)*.83f);
        picture(1,x,y,451,-7+14*p,rise(.83f,.93f));
    }
    private void birthday(){
        float p=rise(1,.9f);
        for(int i=0;i<15;i++){
            float x=291+i*51.5f,y=125+sin(i*.2244f)*19;
            stroke(IVORY,1.4f,p);canvas.drawLine(x,y,x+52,y+4*cos(i*.2244f),paint);
            path.rewind();path.moveTo(x,y);path.lineTo(x+35,y+2);path.lineTo(x+17+sin(t*3+i)*5,y+26);
            color(RIBBON[i%4],p);canvas.drawPath(path,paint);
        }
        for(int i=0;i<10;i++){
            int side=i%2==0?1:-1;
            float a=ease((i>5?1.1f:.48f)+rand(i+20)*1.2f,4.4f);
            float x=(side==1?72:1208)+side*(27+rand(i+521)*255)+sin(t+i)*20;
            float y=746-(529-rand(i+619)*281)*a,r=21+rand(i+416)*27+(i>5?16:0);
            orb(x,y,r,r*1.25f,a*.89f,balloons[i%5]);
            y+=r*1.25f;
            path.rewind();path.moveTo(x,y);path.cubicTo(x+15,y+22,x-15,y+37,x+sin(t*4+i)*9,y+73);
            stroke(IVORY,1.4f,a*.7f);canvas.drawPath(path,paint);
        }
        p=ease(.9f,2.8f);picture(0,641,724-252*p,228,sin(t*1.16f)*1.7f,p);
        for(int i=0;i<14;i++){
            float age=t-.16f-i*.155f;
            if(age<0||age>5.4f)continue;
            int side=i%2==0?1:-1;
            float x=(side==1?-55:1335)+side*((170+rand(i+82)*218)*(1-(float)Math.exp(-age*2.15f))+age*19);
            float y=499-(125+rand(i+151)*265)*(1-(float)Math.exp(-age*2.12f))+13*age*age;
            float a=clamp((5.4f-age)/1.75f)*clamp(age/.18f);
            for(int k=0;k<8;k++){
                float dx=x+side*14*k,dy=y-k*7;
                if(dx>417&&dx<863&&dy<356)continue;
                path.rewind();path.moveTo(dx,dy);path.quadTo(dx+side*7,dy+(k%2==0?-24:19),dx+side*14,dy-7);
                stroke(k%2==0?RIBBON[i%5]:IVORY,8,a);canvas.drawPath(path,paint);
            }
        }
        for(int i=0;i<142;i+=low?2:1){
            float d=rand(i+88),puff=clamp((t-.44f-d*1.7f)/6);
            int side=i%2==0?1:-1;
            float x=(side==1?-33:1313)+side*(1-(float)Math.exp(-puff*6))*(82+rand(i+91)*643);
            float y=481-sin(puff*2.985f)*(118+rand(i+12)*340)+puff*puff*165+rand(i+16)*75;
            float a=rise(.49f+d*1.7f,.32f)*clamp((1-puff)*2)*(.36f+d*.62f);
            if(i%11==0)star(x,y,4+d*7,RIBBON[i%5],a);
            else{
                canvas.save();canvas.translate(x,y);canvas.rotate(puff*1040+i*57);
                color(RIBBON[i%5],a);canvas.drawRect(-2-d*6,-2,2+d*6,2,paint);canvas.restore();
            }
        }
    }
    private void labor(){
        float dawn=ease(.04f,2.53f);
        rays(443,dawn);orb(443,507-185*dawn,335,287,.8f*dawn,glow);
        float p=ease(.67f,2.6f);picture(0,308+121*p,505-158*p,332+59*p,0,p);
        drift(90,true,false);
    }
    private void wedding(){
        float motion=rise(.15f,2.55f);
        orb(899,378,406,316,motion*.36f,glow);
        canvas.save();canvas.translate(890,361);canvas.rotate(-16);
        for(int i=0;i<4;i++){
            float start=i*90+t*15,rx=272+9*i,ry=122+11*i;
            bounds.set(-rx,-ry,rx,ry);stroke(IVORY,1.5f,motion*.58f);
            canvas.drawArc(bounds,start,255*motion,false,paint);
            float end=(start+255*motion)*.0174533f;
            star(rx*cos(end),ry*sin(end),7,IVORY,motion);
        }
        canvas.restore();
        float p=ease(1.3f,2.2f);
        picture(0,896,541-173*p,337+46*p,-7+sin(t*.8f),p);
        star(886,310,32,Color.WHITE,rise(3.05f,.4f)*(1-rise(3.83f,.7f)));
        drift(47,false,true);
    }
    private void autumn(){
        float p=ease(.14f,2.8f),sy=448-194*p;
        orb(688,sy,245,237,.45f*p,glow);
        color(GOLD,.8f*p);canvas.drawCircle(688,sy,71,paint);
        for(int i=0;i<5;i++){
            float y=337+i*27;
            path.rewind();path.moveTo(0,y+76);path.cubicTo(402,y-127,772,y+130,1220,y);
            stroke(GOLD,1.5f,p*.29f);canvas.drawPath(path,paint);
        }
        p=ease(.85f,3.14f);
        picture(0,325+143*p,527-169*p+sin(t*2)*1.9f,180+67*p,0,p);
        p=ease(2.68f,1.62f);picture(1,194,643-177*p,241,-5+sin(t*.61f),p);
        drift(51,false,true);
    }
    private void mother(){
        float p=rise(.64f,1.04f);
        canvas.save();canvas.translate(561,587-108*p);canvas.rotate(-7);
        color(0xffe7ab9f,p);canvas.drawRect(-116,-82,116,78,paint);
        float slip=-4-91*rise(1.08f,1.62f);
        color(IVORY,p);canvas.drawRect(-94,slip-52,94,slip+102,paint);
        paint.setTextSize(26);color(0xff94455d,p);canvas.drawText("谢谢你",0,slip-15,paint);
        path.rewind();path.moveTo(-116,-78);path.lineTo(0,10);path.lineTo(116,-78);
        path.lineTo(116,80);path.lineTo(-116,80);path.close();color(0xffefc4bb,p);canvas.drawPath(path,paint);
        color(0xffbc4a5e,p);canvas.drawCircle(0,10,15,paint);canvas.restore();
        p=ease(1.2f,2.1f);picture(0,149+206*p,584-191*p,350,-11+9*p,p);
        drift(48,false,true);
    }
    private void father(){
        float p=rise(.08f,1.72f);
        orb(987,368,509,332,p*.54f,glow);
        for(int i=0;i<5;i++){
            float y=589-i*9+sin(t*.7f+i)*3;
            path.rewind();path.moveTo(355,y);path.quadTo(805,y-12,1179,y-112);
            stroke(GOLD,2,p*.38f);canvas.drawPath(path,paint);
        }
        p=ease(.48f,3.65f);
        float x=760+186*p,y=545-175*p+sin(t*2.4f)*2.2f;
        picture(0,x,y,271+60*p,-6+5*p,p);
        float bell=rise(2.47f,.3f)*(1-rise(3.24f,.75f));
        if(bell>0){stroke(IVORY,2,bell);canvas.drawCircle(x+104,y+35,19+23*(t-2.47f),paint);}
        drift(70,true,false);
    }
    private void valentine(){
        for(int i=0;i<4;i++){
            float p=rise(.18f+i*.49f,1.42f),r=193+(10+i*42)*p;
            canvas.save();canvas.translate(389,343);canvas.scale(r,r);
            path.rewind();path.moveTo(0,.72f);path.cubicTo(-1.92f,-.51f,-.58f,-1.29f,0,-.6f);
            path.cubicTo(.58f,-1.29f,1.92f,-.51f,0,.72f);
            stroke(0xffff9fac,2/r,p*(.6f-i*.09f));canvas.drawPath(path,paint);canvas.restore();
        }
        float p=ease(.8f,2.85f);
        picture(0,172+225*p,541-161*p,352,-13+9*p,p);
        drift(60,false,true);
    }
    private void qixi(){
        float sky=rise(0,1.7f);
        for(int i=0;i<8;i++){
            path.rewind();path.moveTo(-50,267+i*14);
            path.cubicTo(289,290+i*15,875,572-i*17,1330,346+i*11);
            stroke(0xffd8cfff,1+i*.13f,.3f*sky);canvas.drawPath(path,paint);
        }
        for(int i=0;i<124;i+=low?2:1){
            float x=53+rand(i+293)*1171,y=211+sin(x*.0044f-.6f)*56+x*.119f+rand(i+89)*76;
            star(x,y,i%14==0?7:3,0xffe4ddff,sky*(.48f+sin(t*2+i)*.25f));
        }
        float p=ease(1.85f,2.66f);
        picture(0,639,626-189*p,298,0,p);
        for(int side=-1;side<=1;side+=2){
            p=ease(side==1?.93f:1.13f,3.25f);
            float x=(side==1?-80:1360)+side*482*p;
            float y=331-26*p-sin(p*3.14159f)*101+sin(t*2+side)*9;
            picture(1,x,y,190*side,side*(-11+15*p),p);
        }
    }
}
