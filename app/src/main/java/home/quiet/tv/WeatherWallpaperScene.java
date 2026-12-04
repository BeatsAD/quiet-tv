package home.quiet.tv;

import java.util.Locale;

final class WeatherWallpaperScene {
    // Provider descriptions remain intact for forecasts and cached observations.
    private static final String[][] CONDITIONS = {
        {"afterRain","雨后初晴","After rain","clearing"}, {"cirrus","高空卷云","Cirrus","卷云"},
        {"morningFog","晨雾","Morning fog"}, {"hurricane","台风","Hurricane","飓风","typhoon"},
        {"tropicalStorm","热带风暴","Tropical storm"}, {"isolatedStorm","局地雷暴","Isolated thunderstorms","局部雷暴"},
        {"scatteredStorm","分散雷暴","Scattered thunderstorms"}, {"strongStorm","强雷暴","Strong storms","强雷雨","severe thunderstorm","heavy thunderstorm"},
        {"hail","冰雹","Hail"}, {"freezingDrizzle","冻毛毛雨","Freezing drizzle","冻毛雨"},
        {"freezingRain","冻雨","Freezing rain"}, {"wintryMix","雨夹雪","Wintry mix","雨雪混合","rain and snow","snow and rain","雨雪天气"},
        {"sleet","冰粒","Sleet","冰珠","ice pellets"}, {"sunFlurries","太阳雪","Sun flurries"},
        {"sunShowers","太阳雨","Sun showers","sun shower"}, {"blowingSnow","吹雪","Blowing snow","风吹雪","drifting snow"},
        {"blizzard","暴雪","Blizzard","暴风雪","风雪"}, {"heavySnow","大雪","Heavy snow"},
        {"flurries","小雪","Light snow","零星小雪","Flurries","light snow"}, {"snow","中雪","Moderate snow","雪天","Snow","阵雪","snow showers"},
        {"drizzle","毛毛雨","Drizzle","细雨"}, {"torrentialRain","暴雨","Torrential rain","极端降雨","rainstorm","extreme rain","very heavy rain","violent rain showers"},
        {"heavyRain","大雨","Heavy rain","heavy intensity rain"}, {"lightRain","小雨","Light rain","slight rain"},
        {"storm","雷雨","Thunderstorm","雷暴","雷阵雨"}, {"showers","阵雨","Rain showers","shower rain"},
        {"dust","沙尘","Blowing dust","沙","尘","dust","sand"}, {"smoky","烟","Smoke","smoky"},
        {"haze","霾","Haze"}, {"fog","雾","Fog","雾天","大雾"}, {"windy","大风","Windy","gale","squall","强风"},
        {"breezy","微风","Breezy"}, {"mostlyClear","少云","Mostly clear","few clouds","大部晴"},
        {"mostlyCloudy","大部多云","Mostly cloudy","broken clouds"}, {"cloudy","多云","Partly cloudy","scattered clouds"},
        {"overcast","阴天","Overcast"}, {"sunny","晴天","Clear","晴朗"}, {"rain","中雨","Moderate rain","雨天","Rain"},
        {"hot","高温","Hot"}, {"frigid","严寒","Frigid"}, {"night","夜晚","Night"},
        {"nightRain","夜雨","Night rain"}, {"nightSnow","夜雪","Night snow"}, {"sunrise","日出","Sunrise"}, {"sunset","日落","Sunset"}
    };

    // Only these fifteen keys reach the wallpaper, Dock, screensaver and settings.
    static String core(String condition){
        switch(condition){
            case "mostlyClear":case "hot":case "frigid":case "night":case "sunrise":case "sunset":return "sunny";
            case "mostlyCloudy":case "cirrus":case "afterRain":case "breezy":case "windy":return "cloudy";
            case "drizzle":case "freezingDrizzle":case "sunShowers":return "lightRain";
            case "showers":case "freezingRain":case "nightRain":return "rain";
            case "isolatedStorm":case "scatteredStorm":case "strongStorm":return "storm";
            case "hurricane":case "tropicalStorm":return "torrentialRain";
            case "sunFlurries":return "flurries";
            case "nightSnow":return "snow";
            case "blowingSnow":return "blizzard";
            case "sleet":return "wintryMix";
            case "morningFog":case "haze":case "smoky":case "dust":return "fog";
            default:return condition;
        }
    }
    static String key(WeatherData data){
        String key=data.atmosphere.condition;
        if(key.equals("hot")||key.equals("frigid")||key.equals("windy")||key.equals("breezy")){
            double cover=data.atmosphere.cloudCover;
            if(!Double.isNaN(cover))return cover>.84?"overcast":cover>.18?"cloudy":"sunny";
        }
        return core(key);
    }

    static String name(String key,boolean chinese){
        for(String[] entry:CONDITIONS)if(entry[0].equals(key))return entry[chinese?1:2];
        return chinese?"多云":"Cloudy";
    }

    private static String byCode(int code){
        switch(code){
            case 100:case 150:return "sunny";
            case 101:case 151:return "cloudy";
            case 102:case 152:return "mostlyClear";
            case 103:case 153:return "cloudy";
            case 104:return "overcast";
            case 300:case 301:case 350:case 351:return "showers";
            case 302:return "storm";
            case 303:return "strongStorm";
            case 304:return "hail";
            case 309:return "drizzle";
            case 305:return "lightRain";
            case 307:case 315:return "heavyRain";
            case 308:case 310:case 311:case 312:case 316:case 317:case 318:return "torrentialRain";
            case 313:return "freezingRain";
            case 400:return "flurries";
            case 402:case 409:return "heavySnow";
            case 403:case 410:return "blizzard";
            case 404:case 405:case 406:case 456:return "wintryMix";
            case 407:case 457:return "snow";
            case 502:case 511:case 512:case 513:return "haze";
            case 503:case 504:case 507:case 508:return "dust";
            case 900:return "hot";
            case 901:return "frigid";
            default:
                if(code>=300&&code<400)return "rain";
                if(code>=400&&code<500)return "snow";
                if(code>=500&&code<600)return "fog";
                return "cloudy";
        }
    }

    private static String describe(String description,String icon){
        String text=description==null?"":description.toLowerCase(Locale.ROOT).trim();
        int code;
        try{code=Integer.parseInt(icon);}catch(NumberFormatException missing){code=999;}
        String key=byCode(code);
        if(text.equals("晴"))return "sunny";
        if(text.equals("阴"))return "overcast";
        if(text.equals("夜雨")||text.equals("night rain"))return "nightRain";
        if(text.equals("夜雪")||text.equals("night snow"))return "nightSnow";
        if(text.contains("雾霾"))return "haze";
        // Preserve specific conditions from older caches with broad provider icons.
        // A generic word such as "snow" or "rain" must never override a specific code.
        for(String[] entry:CONDITIONS){
            boolean matched=false;
            for(int i=1;i<entry.length;i++){
                String word=entry[i].toLowerCase(Locale.ROOT);
                if(text.equals(word)||(text.contains(word)&&!word.equals("rain")&&!word.equals("snow")&&!word.equals("clear")&&!word.equals("hot"))){matched=true;break;}
            }
            if(matched){
                String candidate=entry[0];
                boolean generic=candidate.equals("rain")||candidate.equals("snow")||candidate.equals("storm");
                if(!generic||code==999||key.equals("cloudy")||candidate.equals("snow")&&code==400
                        ||candidate.equals("storm")&&code==302)key=candidate;
                break;
            }
        }
        return key;
    }

    static String condition(String provider,int id,String description,String icon){
        if(provider.equals("openweather")&&id>=0){
            switch(id){
                case 711:case 762:return "smoky";
                case 771:case 781:return "windy";
                case 803:return "mostlyCloudy";
                case 611:case 612:case 613:return "sleet";
                case 615:case 616:return "wintryMix";
                default:return byCode(Integer.parseInt(WeatherClient.openWeatherIcon(id,false)));
            }
        }
        if(provider.equals("openmeteo")&&id>=0){
            switch(id){
                case 56:case 57:return "freezingDrizzle";
                case 86:return "heavySnow";
                case 85:return "snow";
                case 82:return "torrentialRain";
                default:return byCode(Integer.parseInt(WeatherClient.meteoCondition(id,true,false)[1]));
            }
        }
        String key=describe(description,icon);
        if(provider.equals("openmeteo")&&icon.equals("400")&&
                ("雪".equals(description)||"snow".equalsIgnoreCase(description)))return "snow";
        if(key.equals("lightRain")&&icon.equals("305")&&(provider.equals("openweather")||provider.equals("openmeteo"))){
            String words=description.trim().toLowerCase(Locale.ROOT);
            if(words.equals("rain")||words.equals("moderate rain")||words.equals("雨")||words.equals("中雨"))return "rain";
        }
        // Old OpenWeather caches used 400 for every snow report.
        if(key.equals("flurries")&&provider.equals("openweather")&&icon.equals("400")
            &&!description.toLowerCase(Locale.ROOT).contains("light")&&!description.contains("小雪"))return "snow";
        return key;
    }
}
