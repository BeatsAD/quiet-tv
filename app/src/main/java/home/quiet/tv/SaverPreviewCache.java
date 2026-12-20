package home.quiet.tv;

import androidx.core.util.AtomicFile;
import home.quiet.components.ComponentFiles;
import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static home.quiet.tv.SaverLibraryCatalog.Item;

/** A private, disposable store for validated HD previews. Never holds installed packs. */
final class SaverPreviewCache {
    private static final long LIMIT=30L*1024*1024;
    private final File directory;
    private final Set<String> known=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());

    SaverPreviewCache(File directory){this.directory=directory;}
    boolean contains(String hash){return known.contains(hash);}
    private File file(String hash){return new File(directory,hash+".webp");}

    synchronized void index(){
        File[] files=directory.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.(webp|jpg)"));
        if(files==null){known.clear();return;}
        Set<String> present=new HashSet<>();
        long bytes=0;
        for(File f:files){
            bytes+=f.length();
            if(f.getName().endsWith(".webp"))present.add(f.getName().substring(0,64));
        }
        known.retainAll(present);
        known.addAll(present);
        if(bytes<=LIMIT)return;
        Arrays.sort(files,(a,b)->Long.signum(a.lastModified()-b.lastModified()));
        for(File f:files){
            if(bytes<=LIMIT)break;
            long size=f.length();
            if(f.delete()){
                bytes-=size;
                if(f.getName().endsWith(".webp"))known.remove(f.getName().substring(0,64));
            }
        }
    }
    synchronized byte[] read(Item item){
        if(!contains(item.hdHash))return null;
        File target=file(item.hdHash);
        try{
            byte[] data=ComponentFiles.read(new FileInputStream(target),item.hdBytes);
            item.checkHd(data);
            SaverArtwork.checkHd(data);
            target.setLastModified(System.currentTimeMillis());
            return data;
        }catch(IOException unavailable){
            known.remove(item.hdHash);
            return null;
        }
    }
    synchronized byte[] thumbnail(Item item){
        try{
            byte[] bytes=ComponentFiles.read(new FileInputStream(new File(directory,item.previewHash+".jpg")),item.previewBytes);
            item.check(bytes,true);
            return bytes;
        }catch(IOException unavailable){return null;}
    }
    synchronized void saveThumbnail(Item item,byte[] bytes){
        save(new File(directory,item.previewHash+".jpg"),bytes);
    }
    synchronized void put(Item item,byte[] data){save(file(item.hdHash),data);}
    private void save(File destination,byte[] data){
        AtomicFile target=new AtomicFile(destination);
        FileOutputStream output=null;
        try{
            output=target.startWrite();
            output.write(data);
            target.finishWrite(output);
            index();
        }catch(IOException unavailable){
            if(output!=null)target.failWrite(output);
            // A validated response is still useful when the TV has no space for caching.
        }
    }
}
