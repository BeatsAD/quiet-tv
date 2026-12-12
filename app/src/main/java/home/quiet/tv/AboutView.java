package home.quiet.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Native version-update content. Images exist before the first draw. */
final class AboutView extends FrameLayout {
    private static final float BASE_WIDTH=1920f,BASE_HEIGHT=850f;
    private static final class Slot {
        final View view;
        final float x,y,w,h,textSize,padX,padY;
        Slot(View view,float x,float y,float w,float h,float textSize,float padX,float padY){
            this.view=view;this.x=x;this.y=y;this.w=w;this.h=h;this.textSize=textSize;this.padX=padX;this.padY=padY;
        }
    }
    private final Typeface font;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Slot> slots=new ArrayList<>();
    private final View license,upstream,recovery,update;
    private boolean updateAvailable;
    private final TextView installed,channel,recoveryValue;
    private final TextView memoryValue,storageValue,displayLabel,displayValue;
    private final QrCodeView qr;
    private final FrameLayout artboard;
    private final Runnable exit;
    private float scale=1f;

    static float computeScale(int width,int height){return Math.min(width/BASE_WIDTH,height/BASE_HEIGHT);}
    private int px(float value){return Math.round(value*scale);}
    private int dim(float value){return value<=1f?Math.max(1,Math.round(value*scale)):Math.round(value*scale);}

    AboutView(Context context,CharSequence name,String version,String channelName,AboutDeviceInfo device,Runnable exit,Runnable licenses,Runnable source,Runnable check,Runnable recoveryAction) {
        super(context);setBackgroundColor(Color.TRANSPARENT);setTag("about-native");
        this.exit=exit;
        font=android.os.Build.VERSION.SDK_INT>=26?Typeface.createFromAsset(context.getAssets(),"fonts/outfit.ttf"):Typeface.create("sans-serif",Typeface.NORMAL);
        artboard=new FrameLayout(context) {
            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                if(updateAvailable && update!=null){paint.setColor(UiPalette.TEXT);canvas.drawCircle(update.getRight()-2f*scale,update.getTop()+2f*scale,9f*scale,paint);}

            }
        };
        artboard.setClipChildren(false);
        addView(artboard,new LayoutParams((int)BASE_WIDTH,(int)BASE_HEIGHT));
        ImageView brand=new ImageView(context);brand.setImageResource(R.drawable.launcher_icon);put(brand,24,50,152,152);
        TextView titleView=label(name,84,500,UiPalette.TEXT,24,270,470,110,"app-name");UiCompat.letterSpacing(titleView,-3f/104);
        installed=label("版本 "+version,28,400,UiPalette.TEXT,24,412,470,42,"version-name");
        int channelX=24+(int)Math.ceil(installed.getPaint().measureText(installed.getText().toString()))+16;
        channel=label(channelName,21,400,UiPalette.SECONDARY,channelX,412,94,42,"version-channel");
        channel.setGravity(Gravity.CENTER);channel.setBackgroundDrawable(surface(UiPalette.CONTROL,8,0x26ffffff));
        TextView checkText=label("检查更新",28,400,UiPalette.TEXT,24,560,400,72,null);checkText.setGravity(Gravity.CENTER);
        update=action(checkText,"check-update",24,560,400,72,check);update.setBackgroundDrawable(ControlStyle.action(1,36,UiPalette.CONTROL,0x26ffffff));

        divider(540,20,1,744);divider(1308,20,1,744);
        label("电视信息",34,500,UiPalette.TEXT,600,20,670,48,null);
        multiline(label(device.model,36,500,UiPalette.TEXT,600,76,670,120,"device-model"));
        label(device.brand,27,400,UiPalette.SECONDARY,600,196,670,40,"device-brand");
        divider(600,244,670,1);
        metric("安卓版本",device.android,600,266,338,"device-android");
        metric("芯片型号",device.chipset,966,266,304,"device-cpu");
        metric("系统架构",device.abis,600,388,338,"device-abis");
        memoryValue=metric("运行内存","正在读取",966,388,304,"device-memory");
        storageValue=metric("存储空间","正在读取",600,510,338,"device-storage");
        displayLabel=label("当前显示模式",24,400,UiPalette.SECONDARY,966,510,304,34,"device-display-label");
        displayValue=multiline(label("正在读取",28,400,UiPalette.TEXT,966,548,304,78,"device-display"));
        divider(600,638,670,1);
        label("固件版本",24,400,UiPalette.SECONDARY,600,654,670,34,null);
        multiline(label(device.firmware,28,400,UiPalette.TEXT,600,692,670,84,"device-firmware"));

        label("开源项目",34,500,UiPalette.TEXT,1368,20,528,48,null);
        label("github.com/BeatsAD/quiet-tv",26,400,UiPalette.TEXT,1368,96,528,46,"source-address");
        divider(1368,176,528,1);
        qr=code("official-qr",1392,232,480);qr.setImageBitmap(image(android.os.Build.VERSION.SDK_INT<18?"about/assets/qq-group.png":"phone-settings/assets/qq-group.webp"));
        label("扫码进 QQ 交流群",24,400,UiPalette.SECONDARY,1408,736,448,34,null).setGravity(Gravity.CENTER);

        divider(24,784,1872,1);
        TextView mit=label("MIT 许可证 ↗",24,400,UiPalette.SECONDARY,17,796,184,42,7,0,null);
        license=action(mit,"license-link",17,796,184,42,licenses);
        label("基于",24,400,UiPalette.FAINT,235,796,56,42,null);
        TextView origin=label("tv-vibehack",24,400,UiPalette.SECONDARY,295,796,164,42,7,0,null);
        upstream=action(origin,"upstream-link",295,796,164,42,source);
        label("感谢 Gathin",24,400,UiPalette.FAINT,500,796,260,42,null);
        TextView recoveryText=label("恢复码",24,400,UiPalette.SECONDARY,1792,796,104,42,null);
        recovery=action(recoveryText,"recovery-link",1792,796,104,42,recoveryAction);
        recovery.setOnFocusChangeListener((view,focused)->{artboard.invalidate();});
        recoveryValue=label("",24,400,UiPalette.TEXT,1370,796,394,42,"recovery-value");recoveryValue.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        recoveryValue.setVisibility(View.INVISIBLE);
        applyScale(Math.max(0.5f,context.getResources().getDisplayMetrics().widthPixels/BASE_WIDTH));
    }

    private GradientDrawable surface(int color,float radius,int stroke) {
        GradientDrawable drawable=new SurfaceDrawable(scale);drawable.setColor(color);drawable.setCornerRadius(radius);drawable.setStroke(Math.max(1,Math.round(scale)),stroke);return drawable;
    }
    private void put(View view,int x,int y,int w,int h) {put(view,x,y,w,h,0,0,0);}
    private void put(View view,int x,int y,int w,int h,float textSize,float padX,float padY) {
        slots.add(new Slot(view,x,y,w,h,textSize,padX,padY));
        LayoutParams params=new LayoutParams(w,h);params.leftMargin=x;params.topMargin=y;artboard.addView(view,params);
    }
    private TextView label(CharSequence value,float size,int weight,int color,int x,int y,int w,int h,String tag) {
        return label(value,size,weight,color,x,y,w,h,0,0,tag);
    }
    private TextView label(CharSequence value,float size,int weight,int color,int x,int y,int w,int h,float padX,float padY,String tag) {
        TextView view=new TextView(getContext());view.setText(value);view.setTag(tag);view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);view.setTypeface(android.os.Build.VERSION.SDK_INT>=28?Typeface.create(font,weight,false):Typeface.create(font,weight>=600?Typeface.BOLD:Typeface.NORMAL));if(android.os.Build.VERSION.SDK_INT>=26)view.setFontVariationSettings("'wght' "+weight);
        view.setIncludeFontPadding(false);view.setSingleLine(true);view.setEllipsize(TextUtils.TruncateAt.END);view.setGravity(Gravity.CENTER_VERTICAL);
        if(padX>0 || padY>0)view.setPadding((int)padX,(int)padY,(int)padX,(int)padY);
        put(view,x,y,w,h,size,padX,padY);return view;
    }
    private TextView multiline(TextView view){view.setSingleLine(false);view.setMaxLines(2);view.setGravity(Gravity.TOP|Gravity.LEFT);return view;}
    private TextView metric(String title,String value,int x,int y,int width,String tag){
        label(title,24,400,UiPalette.SECONDARY,x,y,width,34,null);
        return multiline(label(value,28,400,UiPalette.TEXT,x,y+38,width,78,tag));
    }
    void resources(AboutDeviceInfo.Resources info){memoryValue.setText(info.memory);storageValue.setText(info.storage);}
    void screen(AboutDeviceInfo.Screen screen){displayLabel.setText(screen.label);displayValue.setText(screen.value);}
    private View action(View view,String tag,int x,int y,int w,int h,Runnable run) {
        if(view.getParent()==null)put(view,x,y,w,h);
        view.setBackgroundDrawable(ControlStyle.action(2,5,Color.TRANSPARENT,0));
        if(view instanceof TextView)ControlStyle.liquidFocusInk((TextView)view);
        view.setTag(tag);view.setFocusable(true);view.setFocusableInTouchMode(true);view.setOnClickListener(v->KeyFeedback.clicked(v,run));
        view.setOnFocusChangeListener((v,focused)->artboard.invalidate());return view;
    }
    private QrCodeView code(String tag,int x,int y,int size) {
        QrCodeView view=new QrCodeView(getContext(),2f);view.setTag(tag);view.setContentDescription(tag.equals("project-qr")?"开源项目二维码":tag.equals("wechat-qr")?"微信二维码":"QQ 群二维码");
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);view.setPadding(4,4,4,4);put(view,x,y,size,size,0,4,4);return view;
    }
    private Bitmap image(String asset) {
        try(InputStream stream=getContext().getAssets().open(android.os.Build.VERSION.SDK_INT<18?asset.replace(".webp",".png"):asset)) {
            BitmapFactory.Options options=new BitmapFactory.Options();options.inScaled=false;
            Bitmap bitmap=BitmapFactory.decodeStream(stream,null,options);
            if(bitmap==null)throw new IllegalStateException("Invalid QR asset: "+asset);return bitmap;
        } catch(IOException e){throw new IllegalStateException("Missing QR asset",e);}
    }
    private void divider(int x,int y,int width,int height){View line=new View(getContext());line.setBackgroundColor(0x25ffffff);put(line,x,y,width,height);}
    private void applyScale(float nextScale) {
        scale=nextScale;
        for(Slot slot:slots){
            LayoutParams params=(LayoutParams)slot.view.getLayoutParams();
            params.width=dim(slot.w);params.height=dim(slot.h);params.leftMargin=px(slot.x);params.topMargin=px(slot.y);
            slot.view.setLayoutParams(params);
            if(slot.textSize>0)((TextView)slot.view).setTextSize(TypedValue.COMPLEX_UNIT_PX,slot.textSize*scale);
            if(slot.padX>0 || slot.padY>0)slot.view.setPadding(px(slot.padX),px(slot.padY),px(slot.padX),px(slot.padY));
        }
        LayoutParams channelParams=(LayoutParams)channel.getLayoutParams();
        channelParams.leftMargin=px(24)+(int)Math.ceil(installed.getPaint().measureText(installed.getText().toString()))+px(16);
        channel.setLayoutParams(channelParams);
        channel.setBackgroundDrawable(surface(UiPalette.CONTROL,8f*scale,0x26ffffff));
        update.setBackgroundDrawable(ControlStyle.action(scale,36,UiPalette.CONTROL,0x26ffffff));
        license.setBackgroundDrawable(ControlStyle.action(2f*scale,5,Color.TRANSPARENT,0));
        upstream.setBackgroundDrawable(ControlStyle.action(2f*scale,5,Color.TRANSPARENT,0));
        recovery.setBackgroundDrawable(ControlStyle.action(2f*scale,5,Color.TRANSPARENT,0));
        qr.updateUnit(2f*scale);
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        if(w<=0 || h<=0)return;
        float nextScale=computeScale(w,h);
        if(Math.abs(nextScale-scale)>0.0001f)applyScale(nextScale);
        int targetW=px(BASE_WIDTH),targetH=px(BASE_HEIGHT);
        LayoutParams params=(LayoutParams)artboard.getLayoutParams();
        params.width=targetW;params.height=targetH;params.leftMargin=(w-targetW)/2;params.topMargin=(h-targetH)/2;
        artboard.setLayoutParams(params);
    }
    void revealRecovery(){
        String value=new ChildModeStore(getContext()).recovery();recoveryValue.setText(value.isEmpty()?"尚未设置家长密码":value);recoveryValue.setVisibility(View.VISIBLE);
    }
    void hideRecovery(){press(false);recoveryValue.setText("");recoveryValue.setVisibility(View.INVISIBLE);}
    void updateAvailable(boolean value){updateAvailable=value;update.setContentDescription(value?"检查更新，有新版本":"检查更新");artboard.invalidate();}
    void focusUpdate(){update.requestFocus();}
    void focusLicense(){license.requestFocus();}
    void move(int key) {
        View active=artboard.findFocus(),next=null;
        if(active==update){if(key==KeyEvent.KEYCODE_DPAD_UP){exit.run();return;}else if(key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_DPAD_DOWN)next=license;}
        else if(active==license){if(key==KeyEvent.KEYCODE_DPAD_RIGHT)next=upstream;else if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_LEFT)next=update;}
        else if(active==upstream){if(key==KeyEvent.KEYCODE_DPAD_LEFT)next=license;else if(key==KeyEvent.KEYCODE_DPAD_UP){exit.run();return;}else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)next=recovery;}
        else if(active==recovery){if(key==KeyEvent.KEYCODE_DPAD_LEFT)next=upstream;else if(key==KeyEvent.KEYCODE_DPAD_UP){exit.run();return;}}
        if(next!=null)next.requestFocus();
    }
    void press(boolean pressed){View view=artboard.findFocus();if(view!=null)view.setPressed(pressed);}
    void activate(){press(false);View view=artboard.findFocus();if(view!=null)view.performClick();}
}
