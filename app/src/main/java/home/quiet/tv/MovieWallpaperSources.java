package home.quiet.tv;

import java.net.*;
import java.util.*;

/** Only the public Quiet TV cinema repository is sent through GitHub mirrors. */
final class MovieWallpaperSources {
    private static final OnlineSources CINEMA=OnlineSources.CINEMA;
    // Only recognize previously cached addresses here. Never send requests to those hosts.
    private static final String[] ORIGINS={CINEMA.pages,CINEMA.raw,
        "https://beatsad.github.io/quiet-tv-cinema-feed/",
        "https://raw.githubusercontent.com/BeatsAD/quiet-tv-cinema-feed/feed-data/"};
    static List<String> addresses(String address){
        String path="";
        for(String base:ORIGINS){
            if(address.startsWith(base)){path=address.substring(base.length());break;}
        }
        if(!path.equals("latest.signed.json")&&!path.matches("calendar/[0-9]{4}-[0-9]{2}-[0-9]{2}\\.signed\\.json")&&!path.matches("images/[1-9][0-9]*/[a-f0-9]{64}\\.jpg"))return Collections.singletonList(address);
        return CINEMA.addresses(path);
    }
    // Reserve part of the existing 40-second budget for direct access if all mirrors stall.
    static long deadline(String url,long end){
        return mirrored(url)&&url.contains(CINEMA.raw)?end-14000:end;
    }
    static String dated(String base,String day)throws java.io.IOException{return new URL(new URL(base),"calendar/"+MovieWallpaperCache.date(day,0)+".signed.json").toString();}
    static boolean mirrored(String address){
        try{
            String host=new URL(address).getHost();
            for(String prefix:UpdateTransfer.SOURCES)if(!prefix.isEmpty()&&new URL(prefix).getHost().equalsIgnoreCase(host))return true;
        }catch(MalformedURLException ignored){}
        return false;
    }
}
