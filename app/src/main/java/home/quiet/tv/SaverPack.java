package home.quiet.tv;

import java.io.*;
import java.util.zip.*;
import static home.quiet.tv.SaverLibraryCatalog.*;

/** A local receipt and a verified ZIP share one atomic file. No extraction or dynamic code. */
final class SaverPack {
    final Item item;
    final byte[] background,title,message;

    SaverPack(Item item,byte[] bytes)throws IOException{
        this.item=item;
        item.check(bytes,false);
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            background=layer(zip,"base.jpg",3*1024*1024);
            title=layer(zip,"title.png",512*1024);
            message=item.messageRect==null?null:layer(zip,"message.png",512*1024);
            require(zip.getNextEntry()==null);
        }
    }
    private static byte[] layer(ZipInputStream zip,String name,int limit)throws IOException{
        ZipEntry entry=zip.getNextEntry();
        require(entry!=null&&name.equals(entry.getName())&&entry.getMethod()==ZipEntry.STORED
            &&entry.getSize()>0&&entry.getSize()<=limit);
        byte[] data=new byte[(int)entry.getSize()];
        new DataInputStream(zip).readFully(data);
        require(zip.read()==-1);
        return data;
    }
    static Item receipt(DataInputStream input,String id,byte[] key)throws IOException{
        int length=input.readInt();
        require(length>0&&length<=LIMIT);
        byte[] bytes=new byte[length];input.readFully(bytes);
        Item item=new SaverLibraryCatalog(bytes,key).items.get(id);
        require(item!=null);
        return item;
    }
    /** Verifies receipt signature and exact payload byte count using file length instead of stream.available(). */
    static Item verifyReceipt(File file,String id,byte[] key)throws IOException{
        long totalLength=file.length();
        require(totalLength>4L);
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            int length=input.readInt();
            require(length>0&&length<=LIMIT&&length<=totalLength-4L);
            byte[] bytes=new byte[length];input.readFully(bytes);
            Item item=new SaverLibraryCatalog(bytes,key).items.get(id);
            require(item!=null&&totalLength-4L-length==item.bytes);
            return item;
        }
    }
    static SaverPack read(File file,String id,byte[] key)throws IOException{
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            Item item=receipt(input,id,key);
            byte[] bytes=new byte[item.bytes];input.readFully(bytes);require(input.read()==-1);
            return new SaverPack(item,bytes);
        }
    }
    static void install(File target,SaverLibraryCatalog catalog,byte[] bytes)throws IOException{
        File pending=new File(target.getParentFile(),target.getName()+".pending");
        try{
            try(FileOutputStream output=new FileOutputStream(pending)){
                DataOutputStream data=new DataOutputStream(output);
                data.writeInt(catalog.envelope.length);data.write(catalog.envelope);data.write(bytes);
                output.getFD().sync();
            }
            if(!pending.renameTo(target))throw new IOException("无法保存屏保，请检查剩余空间");
        }finally{if(pending.exists())pending.delete();}
    }
}
