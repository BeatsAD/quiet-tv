package home.quiet.components;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Installs only files named and hashed in a verified manifest, without replacing a live version. */
public final class ComponentFiles {
    public interface Active {void check()throws IOException;}
    public static String sha256(File file)throws IOException{try(InputStream in=new FileInputStream(file)){return hash(in,Long.MAX_VALUE,()->{});}}
    private static String hash(InputStream in,long limit,Active active)throws IOException{
        MessageDigest hash=digest();byte[] buffer=new byte[16384];long bytes=0;int count;
        while((count=in.read(buffer))!=-1){active.check();bytes+=count;if(bytes>limit)throw new IOException("组件文件超过约定大小");hash.update(buffer,0,count);}return hex(hash.digest());
    }
    public static File install(File root,File archive,ComponentManifest.Artifact artifact,Active active)throws IOException{
        if(archive.length()!=artifact.bytes||!sha256(archive).equals(artifact.sha256))throw new IOException("组件文件校验失败");
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建组件目录");
        File pending=new File(root,"pending-"+artifact.id+"-"+UUID.randomUUID());if(!pending.mkdir())throw new IOException("无法准备组件目录");Set<String> seen=new HashSet<>();
        try(ZipInputStream zip=new ZipInputStream(new FileInputStream(archive))){ZipEntry entry;while((entry=zip.getNextEntry())!=null){
            active.check();ComponentManifest.Entry expected=artifact.files.get(entry.getName());
            if(entry.isDirectory()||expected==null||!seen.add(entry.getName())||entry.getSize()>expected.bytes)throw new IOException("组件包含未授权文件");
            File output=new File(pending,expected.name);MessageDigest hash=digest();long count=0;byte[] buffer=new byte[16384];int n;
            try(FileOutputStream out=new FileOutputStream(output)){while((n=zip.read(buffer))!=-1){active.check();count+=n;if(count>expected.bytes)throw new IOException("组件展开大小超限");hash.update(buffer,0,n);out.write(buffer,0,n);}out.getFD().sync();}
            if(count!=expected.bytes||!hex(hash.digest()).equals(expected.sha256))throw new IOException("组件内容校验失败");
            if(!output.setWritable(false,false))throw new IOException("无法保护组件文件");zip.closeEntry();
        }}
        if(seen.size()!=artifact.files.size())throw new IOException("组件文件不完整");
        verifyFormat(pending,artifact);active.check();
        File ready=new File(root,artifact.id+"-"+artifact.version+"-"+UUID.randomUUID());if(!pending.renameTo(ready))throw new IOException("无法保存已验证组件");return ready;
    }
    public static void verify(File directory,ComponentManifest.Artifact artifact)throws IOException{
        for(ComponentManifest.Entry entry:artifact.files.values()){File file=new File(directory,entry.name);requireChild(directory,file);if(!file.isFile()||file.length()!=entry.bytes||!sha256(file).equals(entry.sha256))throw new IOException("本地组件已损坏，请重新下载");}
        verifyFormat(directory,artifact);
    }
    private static void verifyFormat(File directory,ComponentManifest.Artifact artifact)throws IOException{
        if(artifact.id.equals("tailscale"))verifyCore(new File(directory,"libquietremote.so"));
        if(artifact.id.equals(ComponentManifest.WEATHER_STATIC)){
            StaticWeatherPack.read(new FileInputStream(new File(directory,"index.json")),artifact.version,artifact.files.keySet());
            for(String name:artifact.files.keySet())if(name.endsWith(".jpg"))verifyStaticJpeg(new File(directory,name));
        }
    }
    /** Validate the image header before making a new pack visible to the desktop. */
    private static void verifyStaticJpeg(File file)throws IOException{
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            if(input.readUnsignedShort()!=0xffd8)throw new IOException("静态天气图片不是 JPEG");
            while(input.readUnsignedByte()==0xff){
                int marker;
                do{marker=input.readUnsignedByte();}while(marker==0xff);
                if(marker==0xda||marker==0xd9)break;
                int length=input.readUnsignedShort();
                if(length<2)break;
                if(marker==0xc0||marker==0xc2){
                    if(length<8||input.readUnsignedByte()!=8||input.readUnsignedShort()!=2160||input.readUnsignedShort()!=3840)break;
                    return;
                }
                if(input.skipBytes(length-2)!=length-2)break;
            }
        }
        throw new IOException("静态天气图片需要 3840×2160 JPEG");
    }
    private static boolean weatherFile(String name){return name.matches("weather\\.json(?:\\.bak|\\.new)?|download-weather-[a-f0-9]{64}\\.zip|(?:pending-weather-|weather-[0-9]+\\.[0-9]+\\.[0-9]+-)[a-f0-9-]{36}");}
    public static boolean hasWeather(File root){File[] files=root.listFiles();if(files!=null)for(File file:files)if(weatherFile(file.getName()))return true;return false;}
    private static boolean staticDirectory(String name){
        return name.matches("(?:pending-weather-static-|weather-static-[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}-)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }
    private static boolean staticArchive(String name){return name.matches("download-weather-static-[a-f0-9]{64}\\.zip");}
    private static boolean staticReceipt(String name){return name.matches("weather-static\\.json(?:\\.bak|\\.new)?");}
    public static boolean hasStaticWeather(File root){
        File[] files=root.listFiles();
        if(files!=null)for(File file:files){String name=file.getName();if(staticDirectory(name)||staticArchive(name)||staticReceipt(name))return true;}
        return false;
    }
    public static void uninstallStaticWeather(File root)throws IOException{
        for(String name:new String[]{"weather-static.json.bak","weather-static.json.new","weather-static.json"})removeWeatherFile(root,new File(root,name));
        retireStaticWeather(root,null,null,Collections.emptySet(),true);
    }
    /** Release-owned, flat entries only. Existing decoder leases protect their exact directory. */
    public static void retireStaticWeather(File root,File active,String consumedHash,Set<File> leased,boolean allDownloads)throws IOException{
        if(!root.exists())return;
        File[] files=root.listFiles();
        if(files==null)throw new IOException("无法读取静态天气资源目录");
        IOException failure=null;
        for(File file:files){
            String name=file.getName();
            try{
                if(staticDirectory(name)&&!file.equals(active)&&!leased.contains(file)){
                    requireChild(root,file);
                    File[] children=file.listFiles();
                    if(children==null)throw new IOException("无法读取静态天气资源文件");
                    for(File child:children){
                        requireChild(file,child);
                        if(!ComponentManifest.staticWeatherFile(child.getName())||!child.isFile())throw new IOException("静态天气资源目录包含未知内容");
                    }
                    for(File child:children)removeWeatherFile(file,child);
                    removeWeatherFile(root,file);
                }else if(staticArchive(name)&&(allDownloads||name.equals("download-weather-static-"+consumedHash+".zip"))){
                    requireChild(root,file);
                    if(!file.isFile())throw new IOException("静态天气下载缓存不是文件");
                    removeWeatherFile(root,file);
                }
            }catch(IOException error){failure=error;}
        }
        if(failure!=null)throw failure;
    }
    /** Flat, component-owned files only. Never follow links or traverse another component. */
    public static void uninstallWeather(File root)throws IOException{
        if(!root.exists())return;File[] files=root.listFiles();if(files==null)throw new IOException("无法读取天气资源目录");
        // Retire every AtomicFile receipt before removing resources, including an interrupted write.
        for(String name:new String[]{"weather.json.bak","weather.json.new","weather.json"})removeWeatherFile(root,new File(root,name));
        for(File file:files){if(!weatherFile(file.getName())||file.getName().startsWith("weather.json"))continue;
            requireChild(root,file);
            if(file.isDirectory()){File[] children=file.listFiles();if(children==null)throw new IOException("无法读取天气资源文件");for(File child:children){requireChild(file,child);if(child.isDirectory())throw new IOException("天气资源目录包含未知内容，卸载未完成");removeWeatherFile(file,child);}}
            removeWeatherFile(root,file);
        }
    }
    static void requireChild(File parent,File child)throws IOException{if(!child.getCanonicalFile().equals(new File(parent.getCanonicalFile(),child.getName())))throw new IOException("天气资源路径无效，卸载未完成");}
    private static void removeWeatherFile(File parent,File file)throws IOException{requireChild(parent,file);if(file.exists()&&!file.delete())throw new IOException("部分天气资源未能移除，请重试卸载");}
    private static void verifyCore(File file)throws IOException{byte[] header=new byte[20];try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(header);}if(header[0]!=127||header[1]!='E'||header[2]!='L'||header[3]!='F'||header[4]!=2||header[5]!=1||header[16]!=3||header[17]!=0||(header[18]&255)!=183||header[19]!=0)throw new IOException("组网组件不是可加载的ARM64库");}
    public static byte[] read(InputStream in,int limit)throws IOException{try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=input.read(b))!=-1){if(out.size()+n>limit)throw new IOException("响应大小超限");out.write(b,0,n);}return out.toByteArray();}}
    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    public static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}
}
