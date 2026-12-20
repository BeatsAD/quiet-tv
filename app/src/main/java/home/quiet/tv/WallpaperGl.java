package home.quiet.tv;

import android.content.Context;
import android.graphics.*;
import android.opengl.GLUtils;
import java.io.*;
import java.nio.*;
import java.util.*;
import static android.opengl.GLES30.*;

/** GLES3 resources for the prototype image pyramid and V13 weather passes. */
@androidx.annotation.RequiresApi(21)
final class WallpaperGl {
    interface Assets {InputStream open(String asset)throws IOException;}
    final Context context;final int vao;final int[] quad={0};
    private final Set<Integer> textures=new LinkedHashSet<>(),programs=new LinkedHashSet<>();
    private final Set<Target> targets=new LinkedHashSet<>();
    private final Assets suppliedAssets;
    WallpaperGl(Context context)throws IOException{this(context,null);}
    WallpaperGl(Context context,Assets assets)throws IOException{this.context=context;suppliedAssets=assets;int[] a={0};glGenVertexArrays(1,a,0);vao=a[0];glBindVertexArray(vao);glGenBuffers(1,quad,0);glBindBuffer(GL_ARRAY_BUFFER,quad[0]);FloatBuffer data=ByteBuffer.allocateDirect(48).order(ByteOrder.nativeOrder()).asFloatBuffer();data.put(new float[]{-1,-1,1,-1,-1,1,-1,1,1,-1,1,1}).position(0);glBufferData(GL_ARRAY_BUFFER,48,data,GL_STATIC_DRAW);glEnableVertexAttribArray(0);glVertexAttribPointer(0,2,GL_FLOAT,false,0,0);glDisable(GL_BLEND);}
    private home.quiet.components.ComponentRepository.Resources componentResources;
    private InputStream resource(String asset)throws IOException{
        if(suppliedAssets!=null)return suppliedAssets.open(asset);
        if(asset.endsWith(".glsl")||asset.equals("weather.json"))return context.getAssets().open("weather-gpu/"+asset);
        if(componentResources==null)componentResources=home.quiet.components.ComponentRepository.get(context).resources("weather");
        if(asset.equals("moon/lroc.png")){
            // Installed 1.0.0 archives predate the lunar map.
            if(!componentResources.contains("lroc.png"))return context.getAssets().open("weather-gpu/moon/lroc.webp");
            asset="lroc.png";
        }
        return new FileInputStream(componentResources.file(asset));
    }
    byte[] bytes(String asset)throws IOException{try(InputStream in=resource(asset);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}}
    String text(String asset)throws IOException{return new String(bytes(asset),java.nio.charset.StandardCharsets.UTF_8);}
    int texture(int target){int[] a={0};glGenTextures(1,a,0);textures.add(a[0]);glBindTexture(target,a[0]);glTexParameteri(target,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(target,GL_TEXTURE_MAG_FILTER,GL_LINEAR);glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);return a[0];}
    int bitmap(String path,boolean flip)throws IOException{byte[] bytes=bytes(path);Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length);if(image==null)throw new IOException("Invalid bitmap");if(flip){Matrix m=new Matrix();m.setScale(1,-1);Bitmap next=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),m,false);if(next!=image)image.recycle();image=next;}int id=texture(GL_TEXTURE_2D);GLUtils.texImage2D(GL_TEXTURE_2D,0,image,0);image.recycle();return id;}
    int volume(String path,int size)throws IOException{return volume(path,size,4);}
    int volume(String path,int size,int components)throws IOException{byte[] data=bytes(path);if(data.length!=size*size*size*components)throw new IOException("Invalid cloud volume");int id=texture(GL_TEXTURE_3D);ByteBuffer input=ByteBuffer.allocateDirect(data.length);input.put(data).position(0);glTexImage3D(GL_TEXTURE_3D,0,components==2?GL_RG8:GL_RGBA8,size,size,size,0,components==2?GL_RG:GL_RGBA,GL_UNSIGNED_BYTE,input);glGenerateMipmap(GL_TEXTURE_3D);glTexParameteri(GL_TEXTURE_3D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);for(int param:new int[]{GL_TEXTURE_WRAP_S,GL_TEXTURE_WRAP_T,GL_TEXTURE_WRAP_R})glTexParameteri(GL_TEXTURE_3D,param,GL_REPEAT);return id;}
    int material(String path,int size,boolean repeat)throws IOException{return material(path,size,size,repeat);}
    int material(String path,int width,int height,boolean repeat)throws IOException{byte[] data=bytes(path);if(data.length!=width*height*4)throw new IOException("Invalid weather material");int id=texture(GL_TEXTURE_2D);ByteBuffer input=ByteBuffer.allocateDirect(data.length);input.put(data).position(0);glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,input);glGenerateMipmap(GL_TEXTURE_2D);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);if(repeat){glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_REPEAT);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_REPEAT);}return id;}
    int materialArray(String path,int width,int height,int layers)throws IOException{byte[] data=bytes(path);if(data.length!=width*height*layers*4)throw new IOException("Invalid weather material array");int id=texture(GL_TEXTURE_2D_ARRAY);ByteBuffer input=ByteBuffer.allocateDirect(data.length);input.put(data).position(0);glTexImage3D(GL_TEXTURE_2D_ARRAY,0,GL_RGBA8,width,height,layers,0,GL_RGBA,GL_UNSIGNED_BYTE,input);glGenerateMipmap(GL_TEXTURE_2D_ARRAY);glTexParameteri(GL_TEXTURE_2D_ARRAY,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);return id;}
    int shader(int type,String source){int id=glCreateShader(type);glShaderSource(id,source);glCompileShader(id);int[] ok={0};glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);if(ok[0]==0){String error=glGetShaderInfoLog(id);glDeleteShader(id);throw new IllegalStateException(error);}return id;}
    final class Program {final int id;final Map<String,Integer> uniforms=new HashMap<>();Program(String vertex,String fragment)throws IOException{int v=shader(GL_VERTEX_SHADER,text(vertex)),f=shader(GL_FRAGMENT_SHADER,text(fragment));id=glCreateProgram();glAttachShader(id,v);glAttachShader(id,f);glBindAttribLocation(id,0,"position");glLinkProgram(id);int[] ok={0};glGetProgramiv(id,GL_LINK_STATUS,ok,0);glDeleteShader(v);glDeleteShader(f);if(ok[0]==0){String error=glGetProgramInfoLog(id);glDeleteProgram(id);throw new IllegalStateException(error);}programs.add(id);}int u(String name){Integer value=uniforms.get(name);if(value==null){value=glGetUniformLocation(id,name);uniforms.put(name,value);}return value;}void use(){glUseProgram(id);glBindVertexArray(vao);}void i(String key,int value){glUniform1i(u(key),value);}void f(String key,float v0){glUniform1f(u(key),v0);}void f(String key,float v0,float v1){glUniform2f(u(key),v0,v1);}void f(String key,float v0,float v1,float v2){glUniform3f(u(key),v0,v1,v2);}void f(String key,float v0,float v1,float v2,float v3){glUniform4f(u(key),v0,v1,v2,v3);}void f(String key,float... values){int u=u(key);switch(values.length){case 1:glUniform1f(u,values[0]);break;case 2:glUniform2fv(u,1,values,0);break;case 3:glUniform3fv(u,1,values,0);break;case 4:glUniform4fv(u,1,values,0);break;default:throw new IllegalArgumentException();}}}
    final class Target {final int w,h,fbo;final int[] textures;Target(int width,int height,int count,boolean fp){this(width,height,count,fp,false);}Target(int width,int height,int count,boolean fp,boolean compactDepth){w=width;h=height;int[] a={0};glGenFramebuffers(1,a,0);fbo=a[0];glBindFramebuffer(GL_FRAMEBUFFER,fbo);textures=new int[count];targets.add(this);int[] outputs=new int[count];for(int i=0;i<count;i++){textures[i]=texture(GL_TEXTURE_2D);glTexImage2D(GL_TEXTURE_2D,0,fp?(compactDepth&&i>0?GL_RG16F:GL_RGBA16F):GL_RGBA8,w,h,0,compactDepth&&i>0?GL_RG:GL_RGBA,fp?GL_HALF_FLOAT:GL_UNSIGNED_BYTE,null);glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0+i,GL_TEXTURE_2D,textures[i],0);outputs[i]=GL_COLOR_ATTACHMENT0+i;}glDrawBuffers(count,outputs,0);if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new IllegalStateException("Framebuffer unsupported");}void bind(){glBindFramebuffer(GL_FRAMEBUFFER,fbo);glViewport(0,0,w,h);}void destroy(){glDeleteFramebuffers(1,new int[]{fbo},0);glDeleteTextures(textures.length,textures,0);for(int id:textures)WallpaperGl.this.textures.remove(id);targets.remove(this);}}
    void bind(int unit,int target,int texture){glActiveTexture(GL_TEXTURE0+unit);glBindTexture(target,texture);}
    void draw(){glDrawArrays(GL_TRIANGLES,0,6);}
    void removeTexture(int id){glDeleteTextures(1,new int[]{id},0);textures.remove(id);}
    void destroy(){try{for(Target target:new ArrayList<>(targets))target.destroy();for(int id:textures)glDeleteTextures(1,new int[]{id},0);textures.clear();for(int id:programs)glDeleteProgram(id);programs.clear();glDeleteBuffers(1,quad,0);glDeleteVertexArrays(1,new int[]{vao},0);}finally{if(componentResources!=null){componentResources.close();componentResources=null;}}}
    int bitmap(Bitmap source){Matrix matrix=new Matrix();matrix.setScale(1,-1);Bitmap flipped=Bitmap.createBitmap(source,0,0,source.getWidth(),source.getHeight(),matrix,false);try{int id=texture(GL_TEXTURE_2D);GLUtils.texImage2D(GL_TEXTURE_2D,0,flipped,0);return id;}finally{if(flipped!=source)flipped.recycle();}}
    void check(){int error=glGetError();if(error!=GL_NO_ERROR)throw new IllegalStateException("GLES error 0x"+Integer.toHexString(error));}
}
