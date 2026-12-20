package home.quiet.components;

import java.io.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import org.json.*;
import org.bouncycastle.util.encoders.Base64;

/** Only data signed for this media schema can change the APK's initial content hashes. */
final class MediaFeed {
    static final String BASE="https://raw.githubusercontent.com/BeatsAD/quiet-tv-components/main/";
    static final String INDEX=BASE+"feeds/desktop-media.json";
    static final int LIMIT=32768;
    final long revision;
    final String envelope;
    final Map<String,MediaPack> packs=new LinkedHashMap<>();

    MediaFeed(byte[] data,byte[] key,File root,String profile,long minimum)throws IOException{
        if(data.length>LIMIT)throw new IOException("素材清单过大");
        try{
            envelope=new String(data,"UTF-8");
            JSONObject wrapper=new JSONObject(envelope);
            if(!"quiettv-desktop-media-1".equals(wrapper.getString("keyId")))throw new IOException("素材签名密钥不匹配");
            byte[] payload=Base64.decode(wrapper.getString("payload"));
            Signature verifier=Signature.getInstance("SHA256withRSA");
            verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key)));
            verifier.update(payload);
            if(!verifier.verify(Base64.decode(wrapper.getString("signature"))))throw new IOException("素材签名无效");
            JSONObject feed=new JSONObject(new String(payload,"UTF-8"));
            revision=feed.getLong("revision");
            if(feed.getInt("schema")!=1||revision<Math.max(1,minimum))throw new IOException("素材清单版本无效");
            JSONObject catalog=feed.getJSONObject("profiles").getJSONObject(profile);
            for(String id:Arrays.asList("holiday","rest","previews","ambience")){
                if(id.equals("ambience")&&!profile.equals("standard"))continue;
                MediaPack p=new MediaPack(root,id,catalog.getJSONObject(id));
                if(!p.hash.matches("[0-9a-f]{64}")||p.size<1||p.size>16*1024*1024||
                        !p.file.equals(new File(root,"QuietTV_"+id+"_"+p.hash.substring(0,16)+".zip")))
                    throw new IOException("素材包信息无效");
                if(id.equals("ambience"))for(String name:Arrays.asList("weather_rain.ogg","weather_storm.ogg")){
                    JSONArray range=p.audio.getJSONArray(name);
                    long start=range.getLong(0),size=range.getLong(1);
                    if(start<0||size<1||size>p.size||start>p.size-size)throw new IOException("音效范围无效");
                }
                packs.put(id,p);
            }
        }catch(JSONException|GeneralSecurityException e){throw new IOException("素材清单无法验证",e);}
        catch(RuntimeException e){throw new IOException("素材清单编码无效",e);}
    }
}
