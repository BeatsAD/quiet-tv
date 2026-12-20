package home.quiet.tv;

import java.util.ArrayList;
import java.util.List;

/** Public static resources only. A custom user URL never goes through this list. */
enum OnlineSources {
    ICONS("icons/", "main/icons/"),
    SAVERS("screensavers/", "main/screensavers/"),
    QUOTES("quotes/daily/", "main/quotes/docs/daily/"),
    CINEMA("cinema/", "cinema-data/");

    final String pages,raw;
    OnlineSources(String sitePath,String rawPath){
        pages="https://beatsad.github.io/quiet-tv-components/"+sitePath;
        raw="https://raw.githubusercontent.com/BeatsAD/quiet-tv-components/"+rawPath;
    }
    List<String> addresses(String path){
        List<String> result=new ArrayList<>();
        for(String mirror:home.quiet.components.DownloadSources.media())
            if(!mirror.isEmpty())result.add(mirror+raw+path);
        result.add(pages+path);
        result.add(raw+path);
        return result;
    }
}
