package home.quiet.components;

import java.io.*;
import java.util.zip.*;
import org.json.*;

/** Use the exact ZIP pinned by the APK or a verified signed feed, never upload metadata. */
final class MediaPack {
    final String id, hash;
    final long size;
    final File file, partial;
    final JSONObject audio;
    volatile boolean ready;
    long retryAfter;
    boolean requested;
    volatile long received;
    volatile String status="missing",message="";
    volatile ComponentTransfer transfer;

    MediaPack(File root,String id,JSONObject spec)throws JSONException{
        this.id=id;hash=spec.getString("sha256");size=spec.getLong("bytes");
        file=new File(root,spec.getString("file"));
        partial=new File(root,file.getName()+".part");
        audio=spec.getJSONObject("audio");
    }
    boolean verified(File source)throws IOException{
        return source.isFile()&&source.length()==size&&hash.equals(ComponentFiles.sha256(source));
    }
    void prepare()throws IOException{
        File root=file.getParentFile();
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建素材目录");
        ComponentFiles.requireChild(root,file);
        ComponentFiles.requireChild(root,partial);
        if(root.getUsableSpace()<size+1024*1024)throw new IOException("电视存储空间不足");
    }
    void receive(InputStream input,long length,ComponentFiles.Active active)throws IOException{
        if(length!=size)throw new IOException("请选择与电视版本匹配的素材包");
        prepare();
        try(FileOutputStream out=new FileOutputStream(partial)){
            byte[] block=new byte[16384];
            received=0;
            while(received<size){
                active.check();
                int n=input.read(block,0,(int)Math.min(size-received,block.length));
                if(n<=0)throw new EOFException("素材包传输中断");
                out.write(block,0,n);received+=n;
            }
            out.getFD().sync();
        }
        commit(active);
    }
    void commit(ComponentFiles.Active active)throws IOException{
        if(!verified(partial))throw new IOException("素材包校验失败，请核对文件版本");
        active.check();
        if(!partial.renameTo(file))throw new IOException("无法保存素材包");
        ready=true;
    }
    // Only read named media. No paths from an uploaded archive are extracted to disk.
    InputStream open(String name)throws IOException{
        if(!ready)throw new FileNotFoundException("请先下载桌面素材");
        ZipFile zip=new ZipFile(file);
        try{
            ZipEntry entry=zip.getEntry(name);
            if(entry==null)throw new FileNotFoundException(name);
            return new FilterInputStream(zip.getInputStream(entry)){
                @Override public void close()throws IOException{try{super.close();}finally{zip.close();}}
            };
        }catch(IOException|RuntimeException e){zip.close();throw e;}
    }
}
