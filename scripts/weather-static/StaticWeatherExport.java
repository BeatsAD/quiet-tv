package home.quiet.tv;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;
import static android.opengl.EGL14.*;
import static android.opengl.GLES30.*;

/** Desktop export fixture. It renders through the same GLES passes as the TV wallpaper. */
public final class StaticWeatherExport extends Instrumentation {
    private static final int WIDTH=3840,HEIGHT=2160;
    private static final int EGL_ES3_BIT=0x40;
    private static final long EQUINOX=1774051200000L;
    private String job;

    @Override public void onCreate(Bundle arguments){
        job=arguments.getString("job");
        start();
    }

    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            if(job==null||!job.matches("[a-f0-9]{32}"))throw new IllegalArgumentException("Invalid export job");
            render(getTargetContext(),new File(getTargetContext().getFilesDir(),"weather-export-"+job));
            result.putString("stream","\nSTATIC_WEATHER_EXPORT_OK\n");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|OutOfMemoryError error){
            result.putString("stream","\n"+android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private void render(Context context,File output)throws Exception{
        EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(display==EGL_NO_DISPLAY||!eglInitialize(display,new int[1],0,new int[1],0))throw new IllegalStateException("EGL display unavailable");
        EGLConfig[] options=new EGLConfig[1];
        int[] count=new int[1];
        int[] request={EGL_RENDERABLE_TYPE,EGL_ES3_BIT,EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
        EGLContext egl=EGL_NO_CONTEXT;
        EGLSurface surface=EGL_NO_SURFACE;
        try{
            if(!eglChooseConfig(display,request,0,options,0,1,count,0)||count[0]<1)throw new IllegalStateException("No GLES3 configuration");
            egl=eglCreateContext(display,options[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE},0);
            surface=eglCreatePbufferSurface(display,options[0],new int[]{EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE},0);
            if(egl==EGL_NO_CONTEXT||surface==EGL_NO_SURFACE||!eglMakeCurrent(display,surface,surface,egl))
                throw new IllegalStateException("Unable to make GLES3 current");
            try(ZipFile assets=new ZipFile(new File(output,"inputs.zip"))){
                WallpaperGl gl=new WallpaperGl(context,name->open(assets,name));
                try{
                    JSONArray shots;
                    try(InputStream input=open(assets,"shots.json")){
                        shots=new JSONArray(new String(home.quiet.components.ComponentFiles.read(input,65536),"UTF-8"));
                    }
                    WeatherWallpaperRenderer renderer=new WeatherWallpaperRenderer(gl);
                    renderer.quality(0);
                    WallpaperGl.Target target=gl.new Target(WIDTH,HEIGHT,1,false);
                    ByteBuffer rgba=ByteBuffer.allocateDirect(WIDTH*HEIGHT*4).order(ByteOrder.nativeOrder());
                    int[] row=new int[WIDTH];
                    String group="";
                    for(int i=0;i<shots.length();i++){
                        JSONObject shot=shots.getJSONObject(i);
                        String name=shot.getString("file");
                        if(!name.matches("[a-z0-9_]+\\.jpg"))throw new IllegalArgumentException("Invalid frame path");
                        String scene=shot.getString("scene");
                        if(!scene.equals(group)){renderer.cloudState(new WeatherCloudField(817));renderer.scene(scene);group=scene;}
                        renderer.illumination(light(shot.getDouble("altitude"),shot.getBoolean("rising")));
                        renderer.render(0,WIDTH,HEIGHT,target.fbo);
                        target.bind();rgba.position(0);
                        glReadPixels(0,0,WIDTH,HEIGHT,GL_RGBA,GL_UNSIGNED_BYTE,rgba);gl.check();
                        writeJpeg(new File(output,name),rgba,row);
                        Bundle progress=new Bundle();progress.putString("stream","\n"+(i+1)+"/"+shots.length()+" "+name+"\n");sendStatus(1,progress);
                    }
                }finally{gl.destroy();}
            }
        }finally{
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(surface!=EGL_NO_SURFACE)eglDestroySurface(display,surface);
            if(egl!=EGL_NO_CONTEXT)eglDestroyContext(display,egl);
            eglReleaseThread();eglTerminate(display);
        }
    }

    private static InputStream open(ZipFile zip,String name)throws java.io.IOException{
        ZipEntry entry=zip.getEntry(name);
        if(entry==null)throw new java.io.IOException("Missing render input "+name);
        return zip.getInputStream(entry);
    }

    private static WeatherIllumination light(double altitude,boolean rising){
        WeatherIllumination best=null;
        for(int minute=0;minute<1440;minute+=2){
            WeatherIllumination sample=WeatherIllumination.at(EQUINOX+minute*60000L,34,0,true,false);
            if(sample.rising==rising&&(best==null||Math.abs(sample.altitude-altitude)<Math.abs(best.altitude-altitude)))best=sample;
        }
        return best;
    }

    private static void writeJpeg(File file,ByteBuffer rgba,int[] row)throws java.io.IOException{
        if(!file.createNewFile())throw new java.io.IOException("Frame already exists "+file.getName());
        Bitmap bitmap=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        try(FileOutputStream output=new FileOutputStream(file)){
            for(int y=0;y<HEIGHT;y++){
                int offset=(HEIGHT-1-y)*WIDTH*4;
                for(int x=0;x<WIDTH;x++){
                    int rgbaPixel=rgba.getInt(offset+x*4);
                    row[x]=0xff000000|((rgbaPixel&255)<<16)|(rgbaPixel&0xff00)|((rgbaPixel>>>16)&255);
                }
                bitmap.setPixels(row,0,WIDTH,0,y,WIDTH,1);
            }
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,89,output))throw new java.io.IOException("JPEG export failed");
        }finally{bitmap.recycle();}
    }
}
