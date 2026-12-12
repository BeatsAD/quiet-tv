package home.quiet.tv;

import java.io.IOException;
import java.util.*;
import static android.opengl.GLES30.*;

/** The prototype Gaussian image pyramid, sampled continuously by screen height. */
@androidx.annotation.RequiresApi(21)
final class ProgressiveWallpaperRenderer {
    private final WallpaperGl gl;
    private final WallpaperGl.Program copy,base,downsample,composite;
    private final int[] levelFbos=new int[6];
    private final int[] levelWidths=new int[6],levelHeights=new int[6];
    private int levelCount;
    private int pyramid,width,height,source;
    private boolean dirty=true;
    private float[] previousCrop;
    private WallpaperGl.Target outgoing;
    ProgressiveWallpaperRenderer(WallpaperGl gl)throws IOException{this.gl=gl;copy=gl.new Program("vertex.glsl","copy.glsl");base=gl.new Program("vertex.glsl","base-copy.glsl");downsample=gl.new Program("vertex.glsl","downsample.glsl");composite=gl.new Program("vertex.glsl","composite.glsl");}
    void sourceChanged(){dirty=true;}
    // Cache the filtered outgoing frame before its texture is replaced. Both
    // pyramids would otherwise need rebuilding or uploading on every frame.
    void retainFrame(int strength){
        releaseFrame();
        if(source==0||previousCrop==null||dirty)return;
        outgoing=gl.new Target(width,height,1,false);
        render(source,width,height,previousCrop,strength,1,outgoing.fbo);
    }
    void releaseFrame(){if(outgoing!=null){outgoing.destroy();outgoing=null;}}
    void dissolve(float progress){
        if(outgoing==null)return;
        // The new frame is already opaque in the output framebuffer.
        glEnable(GL_BLEND);glBlendColor(0,0,0,progress);
        glBlendFunc(GL_ONE_MINUS_CONSTANT_ALPHA,GL_CONSTANT_ALPHA);
        copy.use();gl.bind(0,GL_TEXTURE_2D,outgoing.textures[0]);copy.i("source",0);copy.f("crop",0,0,1,1);
        gl.draw();glDisable(GL_BLEND);if(BuildConfig.DEBUG)gl.check();
    }
    private void resize(int w,int h){
        if(w==width&&h==height)return;
        if(levelCount>0){glDeleteFramebuffers(levelCount,levelFbos,0);levelCount=0;}
        if(pyramid!=0)gl.removeTexture(pyramid);
        width=w;height=h;
        int pw=Math.max(1,w/2),ph=Math.max(1,h/2);
        int count=Math.min(6,1+(int)Math.floor(Math.log(Math.max(pw,ph))/Math.log(2)));
        pyramid=gl.texture(GL_TEXTURE_2D);glTexStorage2D(GL_TEXTURE_2D,count,GL_RGBA8,pw,ph);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL,count-1);
        glGenFramebuffers(count,levelFbos,0);levelCount=count;
        for(int i=0;i<count;i++){
            int lw=Math.max(1,pw>>i),lh=Math.max(1,ph>>i);
            levelWidths[i]=lw;levelHeights[i]=lh;
            glBindFramebuffer(GL_FRAMEBUFFER,levelFbos[i]);
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,pyramid,i);
        }
        gl.check();
        dirty=true;
    }
    void render(int texture,int w,int h,float[] crop,int strength,float brightness,int destination){
        if(strength==0){glBindFramebuffer(GL_FRAMEBUFFER,destination);glViewport(0,0,w,h);glDisable(GL_BLEND);base.use();gl.bind(0,GL_TEXTURE_2D,texture);base.i("source",0);base.f("crop",crop);base.f("brightness",brightness);gl.draw();if(BuildConfig.DEBUG)gl.check();return;}
        resize(w,h);if(texture!=source||!Arrays.equals(crop,previousCrop)){source=texture;previousCrop=crop.clone();dirty=true;}
        glDisable(GL_BLEND);
        if(dirty){
            gl.bind(0,GL_TEXTURE_2D,texture);
            for(int i=0;i<levelCount;i++){
                glBindFramebuffer(GL_FRAMEBUFFER,levelFbos[i]);glViewport(0,0,levelWidths[i],levelHeights[i]);
                WallpaperGl.Program program=i>0?downsample:copy;
                program.use();program.i("source",0);
                if(i>0){
                    gl.bind(0,GL_TEXTURE_2D,pyramid);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_BASE_LEVEL,i-1);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL,i-1);
                    program.f("texel",1f/levelWidths[i-1],1f/levelHeights[i-1]);
                }else program.f("crop",crop);
                gl.draw();
            }
            gl.bind(0,GL_TEXTURE_2D,pyramid);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_BASE_LEVEL,0);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL,levelCount-1);
            dirty=false;
        }
        glBindFramebuffer(GL_FRAMEBUFFER,destination);glViewport(0,0,w,h);base.use();gl.bind(0,GL_TEXTURE_2D,texture);base.i("source",0);base.f("crop",crop);base.f("brightness",brightness);gl.draw();
        if(strength>0){glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);composite.use();gl.bind(0,GL_TEXTURE_2D,pyramid);composite.i("source",0);composite.f("maximumSigma",strength/100f*w*72/1280);composite.f("maximumLevel",Math.max(1,levelCount-1));composite.f("brightness",brightness);gl.draw();glDisable(GL_BLEND);}if(BuildConfig.DEBUG)gl.check();
    }
}
