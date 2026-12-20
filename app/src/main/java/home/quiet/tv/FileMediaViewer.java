package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;
import androidx.exifinterface.media.ExifInterface;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Views the original file using the caller's read access, independently of the wallpaper library. */
final class FileMediaViewer extends KeyFeedback.Dialog {
    private final ManagementUi ui;
    private final String name;
    private final Uri uri;
    private ExecutorService worker;
    private boolean closed;
    private ImageView image;
    private Bitmap photo;
    private VideoView video;
    private TextView status;
    private Button play,back;

    FileMediaViewer(ManagementUi ui,String name,Uri uri){
        super(ui);
        this.ui=ui;
        this.name=name;
        this.uri=uri;
    }

    static String action(ManagementUi ui,String name){
        return WallpaperImport.video(name,null)?ui.tr("播放视频","Play video"):ui.tr("查看图片","View image");
    }

    @Override protected void onCreate(Bundle state){
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        getWindow().setBackgroundDrawableResource(android.R.color.black);
        getWindow().getDecorView().setSystemUiVisibility(5894);

        LinearLayout root=ui.column();
        root.setBackgroundColor(Color.BLACK);
        FrameLayout content=new FrameLayout(ui);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        status=ui.label(ui.tr("正在打开…","Opening…"),17);
        status.setGravity(Gravity.CENTER);
        content.addView(status,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout bar=ui.row();
        bar.setPadding(ui.px(20),0,ui.px(20),0);
        root.addView(bar,new LinearLayout.LayoutParams(-1,ui.px(52)));
        TextView title=ui.label(name,16);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        back=ui.button(ui.tr("返回","Back"),()->{dismiss();KeyFeedback.returned(ui);});
        back.setId(androidx.core.view.ViewCompat.generateViewId());
        bar.addView(back,new LinearLayout.LayoutParams(ui.px(62),ui.px(32)));

        if(WallpaperImport.video(name,null))openVideo(content,bar);
        else openImage(content);
        setContentView(root);
        getWindow().setLayout(-1,-1);
        back.requestFocusFromTouch();
    }

    private void openImage(FrameLayout content){
        image=new ImageView(ui);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        content.addView(image,0,new FrameLayout.LayoutParams(-1,-1));
        worker=home.quiet.tv.core.QuietExecutors.serial("quiet-file-media-viewer",30);
        worker.execute(()->{
            Bitmap result=null;
            try{result=decodeImage();}catch(IOException|RuntimeException|OutOfMemoryError ignored){}
            Bitmap ready=result;
            ui.runOnUiThread(()->{
                if(closed){if(ready!=null)ready.recycle();return;}
                if(ready==null){fail(ui.tr("图片无法打开，请检查格式和读取权限","Cannot open the image. Check its format and access permissions."));return;}
                photo=ready;
                image.setImageBitmap(ready);
                status.setVisibility(View.GONE);
            });
        });
    }

    private Bitmap decodeImage()throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        try(InputStream input=ui.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(input,null,options);}
        if(options.outWidth<1||options.outHeight<1)return null;
        Matrix orientation=new Matrix();
        try(InputStream input=ui.getContentResolver().openInputStream(uri)){
            if(input!=null)orientation=WallpaperImages.orientation(new ExifInterface(input));
        }catch(IOException ignored){/* An image can still be decoded without EXIF metadata. */}
        DisplayMetrics screen=ui.getResources().getDisplayMetrics();
        int width=Math.min(screen.widthPixels,1920);
        int height=Math.min(screen.heightPixels,1080);
        options.inSampleSize=WallpaperImages.displaySample(options.outWidth,options.outHeight,width,height,2048);
        options.inJustDecodeBounds=false;
        try(InputStream input=ui.getContentResolver().openInputStream(uri)){
            Bitmap decoded=BitmapFactory.decodeStream(input,null,options);
            if(decoded==null||orientation.isIdentity())return decoded;
            Bitmap rotated=Bitmap.createBitmap(decoded,0,0,decoded.getWidth(),decoded.getHeight(),orientation,true);
            if(rotated!=decoded)decoded.recycle();
            return rotated;
        }
    }

    private void openVideo(FrameLayout content,LinearLayout bar){
        video=new VideoView(ui);
        video.setFocusableInTouchMode(false);
        video.setFocusable(false);
        content.addView(video,0,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        play=ui.button(ui.tr("暂停","Pause"),this::togglePlayback);
        play.setId(androidx.core.view.ViewCompat.generateViewId());
        play.setEnabled(false);
        LinearLayout.LayoutParams buttonSize=new LinearLayout.LayoutParams(ui.px(72),ui.px(32));
        buttonSize.rightMargin=ui.px(8);
        bar.addView(play,bar.indexOfChild(back),buttonSize);
        play.setNextFocusRightId(back.getId());
        back.setNextFocusLeftId(play.getId());
        video.setOnPreparedListener(player->{
            status.setVisibility(View.GONE);
            play.setEnabled(true);
            if(back.hasFocus())play.requestFocusFromTouch();
        });
        video.setOnCompletionListener(player->play.setText(ui.tr("重播","Replay")));
        video.setOnErrorListener((player,what,extra)->{
            play.setEnabled(false);
            back.requestFocusFromTouch();
            fail(ui.tr("视频无法播放，请检查格式和读取权限","Cannot play the video. Check its format and access permissions."));
            return true;
        });
        video.setVideoURI(uri);
        video.start();
    }

    private void togglePlayback(){
        boolean playing=video.isPlaying();
        if(playing)video.pause();
        else video.start();
        play.setText(playing?ui.tr("继续","Resume"):ui.tr("暂停","Pause"));
    }

    private void fail(String message){
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    @Override protected void onStop(){
        closed=true;
        if(video!=null)video.stopPlayback();
        if(worker!=null)worker.shutdownNow();
        if(photo!=null){image.setImageDrawable(null);photo.recycle();photo=null;}
        super.onStop();
    }
}
