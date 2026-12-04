package home.quiet.tv;

import android.annotation.TargetApi;
import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.storage.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.*;
import java.io.*;
import java.util.*;

/** Read-only media access and explicitly granted document trees; never requests all-files access. */
final class FileTransferSource {
    static final class Item {
        final String name;final long bytes;final boolean directory;final Uri uri;final File file;
        Item(String name,long bytes,boolean directory,Uri uri,File file){this.name=name==null||name.trim().isEmpty()?"未命名文件":name;this.bytes=bytes;this.directory=directory;this.uri=uri;this.file=file;}
        @Override public String toString(){return (directory?"[文件夹] ":"")+name+(directory?"":"  "+size(bytes));}
    }
    static String size(long bytes){return bytes<0?"大小未知":bytes>=1024*1024?String.format(Locale.ROOT,"%.1f MB",bytes/(1024f*1024)):bytes>=1024?String.format(Locale.ROOT,"%.1f KB",bytes/1024f):bytes+" B";}
    static Item file(File file){return new Item(file.getName(),file.isDirectory()?-1:file.length(),file.isDirectory(),Uri.fromFile(file),file);}
    static boolean partialMediaAccess(Context context){
        return Build.VERSION.SDK_INT>=34&&context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)==PackageManager.PERMISSION_GRANTED
                &&(context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)!=PackageManager.PERMISSION_GRANTED||context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)!=PackageManager.PERMISSION_GRANTED);
    }
    static String[] missingPermissions(Context context){
        if(Build.VERSION.SDK_INT<23||partialMediaAccess(context))return new String[0];
        String[] needed=Build.VERSION.SDK_INT>=33?new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO}:new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        ArrayList<String> missing=new ArrayList<>();for(String permission:needed)if(context.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)missing.add(permission);
        if(Build.VERSION.SDK_INT>=34&&!missing.isEmpty())missing.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        return missing.toArray(new String[0]);
    }
    static boolean requestPermission(Activity activity,int request){return requestPermission(activity,request,false);}
    static boolean requestPermission(Activity activity,int request,boolean reselect){
        if(Build.VERSION.SDK_INT<23)return false;
        String[] needed=reselect&&partialMediaAccess(activity)?new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}:missingPermissions(activity);
        if(needed.length==0)return false;activity.requestPermissions(needed,request);return true;
    }
    static Intent directoryPicker(Context context){
        if(Build.VERSION.SDK_INT<21)return null;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        PackageManager manager=context.getPackageManager();
        ResolveInfo preferred=manager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
        if(directoryHandler(preferred))return intent;
        for(ResolveInfo candidate:manager.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY))
            if(directoryHandler(candidate))return intent.setClassName(candidate.activityInfo.packageName,candidate.activityInfo.name);
        return null;
    }
    private static boolean directoryHandler(ResolveInfo candidate){
        return candidate!=null&&candidate.activityInfo!=null&&candidate.activityInfo.exported
            &&!"com.android.tv.frameworkpackagestubs".equals(candidate.activityInfo.packageName);
    }
    static boolean removableMount(Context context,String path){
        if(path==null||path.equals(Environment.getExternalStorageDirectory().getPath()))return false;
        if(Build.VERSION.SDK_INT>=24){
            StorageManager manager=(StorageManager)context.getSystemService(Context.STORAGE_SERVICE);
            StorageVolume volume=manager==null?null:manager.getStorageVolume(new File(path));
            if(volume!=null){
                String label=String.valueOf(volume.getDescription(context)).toLowerCase(Locale.ROOT).replace(" ","");
                return !volume.isPrimary()&&volume.isRemovable()&&!label.contains("sdcard")&&!label.contains("sd卡");
            }
        }
        return externalMountPath(path);
    }
    static boolean externalMountPath(String path){
        return path.matches("/storage/(?!emulated(?:/|$)|self(?:/|$)|sdcard[0-9]*(?:/|$))[^/]+/?")
            ||path.startsWith("/mnt/usb")||path.startsWith("/mnt/media_rw/");
    }
    static List<Item> volumes(Context context,boolean usb){
        List<Item> result=volumes(usb);
        if(Build.VERSION.SDK_INT>=30){
            StorageManager manager=(StorageManager)context.getSystemService(Context.STORAGE_SERVICE);
            if(manager!=null)for(StorageVolume volume:manager.getStorageVolumes())if(volume.isPrimary()!=usb){File directory=volume.getDirectory();if(directory!=null)add(result,directory);}
        }
        return result;
    }
    static List<Item> volumes(boolean usb){
        ArrayList<Item> result=new ArrayList<>();if(!usb)add(result,Environment.getExternalStorageDirectory());
        else{File[] files=new File("/storage").listFiles();if(files!=null)for(File file:files)if(!file.getName().equals("emulated")&&!file.getName().equals("self"))add(result,file);add(result,new File("/mnt/usb_storage"));}
        return result;
    }
    private static void add(List<Item> items,File file){
        if(!file.isDirectory()||!file.canRead())return;
        try{for(Item item:items)if(item.file.getCanonicalFile().equals(file.getCanonicalFile()))return;items.add(file(file));}catch(IOException ignored){}
    }
    static List<Item> children(File parent)throws IOException{
        File[] files=parent.listFiles();if(files==null)throw new IOException("目录无法读取，请检查权限或 U 盘是否仍已连接");
        ArrayList<Item> result=new ArrayList<>();String boundary=parent.getCanonicalPath()+File.separator;
        for(File file:files)if(!file.isHidden()&&file.canRead()&&file.getCanonicalPath().startsWith(boundary))result.add(file(file));
        sort(result);return result;
    }
    static Item selected(Context context,Uri uri)throws IOException{
        if("file".equals(uri.getScheme())){
            File selected=new File(uri.getPath());String path=selected.getCanonicalPath();List<Item> roots=new ArrayList<>(volumes(context,false));roots.addAll(volumes(context,true));
            for(Item root:roots)if(path.startsWith(root.file.getCanonicalPath()+File.separator)&&selected.isFile()&&selected.canRead())return file(selected);
        }
        if(!"content".equals(uri.getScheme()))throw new IOException("文件选择器未提供可读取的文件授权");
        String name=null;long size=-1;
        try(Cursor cursor=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){name=cursor.getString(0);if(!cursor.isNull(1))size=cursor.getLong(1);}
        }catch(RuntimeException e){throw new IOException("文件信息无法读取",e);}
        return new Item(FileTransferPolicy.name(name),size,false,uri,null);
    }
    private static void sort(List<Item> items){Collections.sort(items,(a,b)->a.directory!=b.directory?(a.directory?-1:1):a.name.compareToIgnoreCase(b.name));}
    @TargetApi(21) static final class Documents {
    private static SharedPreferences directories(Context context){return context.getSharedPreferences("file-transfer-directories",0);}
    private static String key(boolean usb){return usb?"usb":"local";}
    static boolean validTree(Uri tree){
        try{return tree!=null&&"content".equals(tree.getScheme())&&tree.getAuthority()!=null&&DocumentsContract.getTreeDocumentId(tree)!=null;}
        catch(IllegalArgumentException invalid){return false;}
    }
    static boolean matchesVolume(Uri tree,String mounted){
        String id=DocumentsContract.getTreeDocumentId(tree);
        return id!=null&&id.split(":",2)[0].equalsIgnoreCase(new File(mounted).getName());
    }
    static Uri remembered(Context context,boolean usb){
        String value=directories(context).getString(key(usb),null);if(value==null)return null;
        try{Uri uri=Uri.parse(value);return validTree(uri)?uri:null;}
        catch(RuntimeException invalid){return null;}
    }
    static boolean persistedRead(Context context,Uri tree){
        try{for(UriPermission permission:context.getContentResolver().getPersistedUriPermissions())if(permission.isReadPermission()&&tree.equals(permission.getUri()))return true;}
        catch(RuntimeException unavailable){/* A saved URI alone never establishes permission. */}
        return false;
    }
    static void remember(Context context,boolean usb,Uri tree,int flags)throws IOException{
        if(!validTree(tree))throw new IOException("目录授权无效，请重新选择");
        boolean existing=persistedRead(context,tree);
        if(!existing){
            int required=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
            if((flags&required)!=required)throw new IOException("系统只提供临时目录授权，重启后需重新授权");
            try{context.getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(RuntimeException denied){throw new IOException("目录授权未能持久保存，重启后需重新授权");}
            if(!persistedRead(context,tree))throw new IOException("目录授权未能持久保存，重启后需重新授权");
        }
        SharedPreferences prefs=directories(context);Uri old=remembered(context,usb),other=remembered(context,!usb);
        if(!prefs.edit().putString(key(usb),tree.toString()).commit()){
            if(!existing&&!tree.equals(other))release(context,tree);
            throw new IOException("目录记录保存失败，重启后请重新授权");
        }
        // Release only the read grant replaced in this slot, retaining a directory shared by both slots.
        if(old!=null&&!old.equals(tree)&&!old.equals(other))release(context,old);
    }
    private static void release(Context context,Uri tree){
        try{context.getContentResolver().releasePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
        catch(RuntimeException unavailable){DiagnosticLog.info("file_transfer.directory_grant_retained","reason=release_failed");}
    }
    static List<Item> children(Context context,Uri tree,Uri current)throws IOException{
        ArrayList<Item> items=new ArrayList<>();String id=DocumentsContract.getDocumentId(current);
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
        try(Cursor cursor=context.getContentResolver().query(current,new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
            if(cursor==null||!cursor.moveToFirst()||!DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(0)))throw new IOException("目录不存在或存储未连接，请检查后重新授权");
        }catch(SecurityException denied){throw new IOException("目录授权已失效，请重新授权",denied);}
        catch(RuntimeException unavailable){throw new IOException("目录无法读取，请检查存储连接后重试",unavailable);}
        try(Cursor cursor=context.getContentResolver().query(children,columns,null,null,null)){
            if(cursor==null)throw new IOException("目录无法读取");
            while(cursor.moveToNext()){Uri uri=DocumentsContract.buildDocumentUriUsingTree(tree,cursor.getString(0));items.add(new Item(cursor.getString(1),cursor.isNull(3)?-1:cursor.getLong(3),DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2)),uri,null));}
        }catch(SecurityException denied){throw new IOException("目录授权已失效，请重新授权",denied);}
        catch(RuntimeException unavailable){throw new IOException("目录无法读取，请检查存储连接后重试",unavailable);}
        sort(items);return items;
    }
    static Uri root(Uri tree){return DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));}
    }
    /** A remembered readable path is a bookmark, not a system document-tree grant. */
    static final class LocalDirectories {
        private static SharedPreferences preferences(Context c){return c.getSharedPreferences("file-transfer-local-directories",0);}
        private static String key(boolean usb){return usb?"usb":"local";}
        static void remember(Context c,boolean usb,File folder)throws IOException {
            File path=folder.getCanonicalFile();
            if(!readable(c,usb,path))throw new IOException("目录无法读取，请检查存储连接或权限");
            if(!preferences(c).edit().putString(key(usb),path.getPath()).commit())throw new IOException("目录未能保存，请重试");
        }
        static File remembered(Context c,boolean usb)throws IOException {
            String saved=preferences(c).getString(key(usb),null);if(saved==null)return null;
            File path=new File(saved).getCanonicalFile();
            if(!path.getPath().equals(saved) || !readable(c,usb,path))throw new IOException("已记住的目录不可用，请连接存储后重试或重新选择");
            return path;
        }
        static boolean forget(Context c,boolean usb){return preferences(c).edit().remove(key(usb)).commit();}
        private static boolean readable(Context c,boolean usb,File path)throws IOException {
            if(!path.isDirectory() || !path.canRead())return false;
            for(Item volume:volumes(c,usb)){
                File root=volume.file.getCanonicalFile();
                if(path.equals(root) || path.getPath().startsWith(root.getPath()+File.separator))return true;
            }
            return false;
        }
    }
    private FileTransferSource(){}
}
