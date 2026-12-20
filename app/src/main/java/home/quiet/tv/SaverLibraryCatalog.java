package home.quiet.tv;

import java.io.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import org.bouncycastle.util.encoders.Base64;
import org.json.*;

/** Only declarative layouts and relative names derived from signed identifiers. */
final class SaverLibraryCatalog {
    static final int LIMIT=256*1024;
    final byte[] envelope;
    final int revision;
    final Map<String,Item> items=new LinkedHashMap<>();

    static boolean validId(String id){return id!=null&&id.matches("[a-z][a-z0-9-]{0,47}");}
    static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("屏保资源校验失败");
    }
    static int number(JSONObject o,String key,int low,int high)throws JSONException,IOException{
        int n=o.getInt(key);
        require(o.get(key) instanceof Number&&o.getDouble(key)==n&&n>=low&&n<=high);
        return n;
    }
    private static int[] rect(JSONObject o,String key)throws JSONException,IOException{
        JSONArray a=o.getJSONArray(key);
        int[] r={a.getInt(0),a.getInt(1),a.getInt(2),a.getInt(3)};
        require(a.length()==4&&r[0]>=0&&r[1]>=0&&r[2]>0&&r[3]>0&&r[2]<=1920-r[0]&&r[3]<=1080-r[1]);
        return r;
    }
    static final class Item {
        final String id,name,nameEn,theme,title,message,hash,previewHash,hdHash,ink,sub;
        final int version,bytes,previewBytes,hdBytes,x,y,width,size,small;
        final int[] titleRect,messageRect;
        final boolean vertical;
        Item(JSONObject o,JSONObject previews)throws JSONException,IOException{
            id=o.getString("id");theme=o.getString("theme");
            name=o.getString("name");nameEn=o.getString("nameEn");
            title=o.getString("title");message=o.getString("message");
            require(validId(id)&&Arrays.asList(SaverGreeting.THEMES).contains(theme)
                &&name.length()>0&&name.length()<=32&&nameEn.length()>0&&nameEn.length()<=64
                &&!title.isEmpty()&&title.length()<=SaverGreeting.TITLE_LIMIT&&message.length()<=SaverGreeting.MESSAGE_LIMIT);
            version=number(o,"version",1,Integer.MAX_VALUE);
            bytes=number(o,"bytes",1,4*1024*1024);previewBytes=number(o,"previewBytes",1,128*1024);
            hash=o.getString("sha256");previewHash=o.getString("previewHash");
            require(hash.matches("[0-9a-f]{64}")&&previewHash.matches("[0-9a-f]{64}"));
            if(previews!=null&&previews.has(id)){
                JSONObject hd=previews.getJSONObject(id);
                number(hd,"version",version,version);
                hdBytes=number(hd,"bytes",1,512*1024);
                hdHash=hd.getString("sha256");
                require(hdHash.matches("[0-9a-f]{64}"));
            }else{hdHash="";hdBytes=0;}
            x=number(o,"x",240,1680);y=number(o,"y",320,760);
            width=number(o,"width",480,1720);size=number(o,"size",60,210);small=number(o,"small",30,60);
            require(width/2<=Math.min(x,1920-x));
            ink=o.getString("ink");sub=o.getString("sub");
            require(ink.matches("#[a-fA-F0-9]{6}")&&sub.matches("#[a-fA-F0-9]{6}"));
            vertical=o.getBoolean("vertical");
            titleRect=rect(o,"titleRect");messageRect=message.isEmpty()?null:rect(o,"messageRect");
            require(!vertical||messageRect!=null);
        }
        String label(boolean chinese){return chinese?name:nameEn;}
        String preview(){return "previews/"+id+"-v"+version+".jpg";}
        String hdPreview(){return "hd/"+id+"-v"+version+"-"+hdHash+".webp";}
        void checkHd(byte[] data)throws IOException{
            require(hdBytes>0&&data.length==hdBytes&&IconLibraryCache.hash(data).equals(hdHash));
        }
        String pack(){return "packs/"+id+"-v"+version+".zip";}
        void check(byte[] data,boolean thumb)throws IOException{
            require(data.length==(thumb?previewBytes:bytes)&&IconLibraryCache.hash(data).equals(thumb?previewHash:hash));
        }
    }

    SaverLibraryCatalog(byte[] bytes,byte[] key)throws IOException{
        require(bytes.length>0&&bytes.length<=LIMIT);
        try{
            JSONObject signed=new JSONObject(new String(bytes,Charsets.UTF_8));
            byte[] payload=Base64.decode(signed.getString("payload"));
            Signature verifier=Signature.getInstance("SHA256withRSA");
            verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key)));
            verifier.update(payload);
            require(verifier.verify(Base64.decode(signed.getString("signature"))));
            JSONObject o=new JSONObject(new String(payload,Charsets.UTF_8));
            require("quiet-tv-screensavers".equals(o.getString("kind"))&&o.getInt("version")==1);
            revision=number(o,"revision",1,Integer.MAX_VALUE);
            JSONArray array=o.getJSONArray("items");require(array.length()>0&&array.length()<=128);
            JSONObject hd=o.has("hd")?o.getJSONObject("hd"):null;
            int expected=hd==null?0:hd.length();
            for(int i=0;i<array.length();i++){
                Item item=new Item(array.getJSONObject(i),hd);
                require(items.put(item.id,item)==null);
                if(item.hdBytes>0)expected--;
            }
            require(expected==0);
            envelope=bytes;
        }catch(JSONException|GeneralSecurityException|RuntimeException e){throw new IOException("屏保目录无效",e);}
    }
    void accepts(SaverLibraryCatalog next)throws IOException{
        if(Arrays.equals(next.envelope,envelope))return;
        require(next.revision>revision);
        for(Item old:items.values()){
            Item item=next.items.get(old.id);
            if(item!=null)require(item.version>old.version||item.version==old.version&&
                item.hash.equals(old.hash)&&item.previewHash.equals(old.previewHash)&&item.theme.equals(old.theme));
        }
    }
}
