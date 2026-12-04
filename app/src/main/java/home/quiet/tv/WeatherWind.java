package home.quiet.tv;

/** Smoothed observations and integrated advection in the world east/north plane. */
final class WeatherWind {
    private WeatherAtmosphere target=WeatherAtmosphere.EMPTY;
    private boolean initialized;
    private double heading,speed=2.5,gust=2.5,gustTime;
    double windWeight,cloudWeight,rainWeight,cover,rain;
    double offsetX,offsetZ,cloudTime;
    private double crosswind;
    void target(WeatherAtmosphere value){target=value==null?WeatherAtmosphere.EMPTY:value;}

    boolean sunBreaks(){
        return target.condition.equals("sunShowers")||target.condition.equals("sunFlurries")
                ||!Double.isNaN(target.cloudCover)&&target.cloudCover<.43;
    }
    void step(double seconds,double presetDx,double presetDz,WeatherCamera view,String scene){
        boolean directed=!Double.isNaN(target.windFrom),calm=target.windSpeed==0;
        double t=initialized?1-Math.exp(-Math.max(0,Math.min(.25,seconds))/1.5):1;
        String condition=target.condition.isEmpty()?scene:target.condition;
        double fallback;
        switch(condition){
            case "blowingSnow":case "blizzard":fallback=13;break;
            case "tropicalStorm":case "hurricane":fallback=18;break;
            case "windy":fallback=9;break;
            case "breezy":fallback=2;break;
            default:fallback=0;
        }
        double desired=Double.isNaN(target.windSpeed)?(fallback>0?fallback:2.5):Math.min(25,target.windSpeed);
        if(directed)heading+=angle(target.windFrom-heading)*t;
        speed+=(desired-speed)*t;gust+=((Double.isNaN(target.gust)?desired:Math.max(desired,Math.min(35,target.gust)))-gust)*t;
        windWeight+=((directed||calm?1:0)-windWeight)*t;
        double clouds=target.cloudCover;
        if(Double.isNaN(clouds)){
            if(condition.equals("mostlyClear"))clouds=.21;
            else if(condition.equals("mostlyCloudy"))clouds=.73;
            else if(condition.equals("cirrus")||condition.equals("afterRain"))clouds=.32;
        }
        if(!Double.isNaN(clouds))cover+=(clouds-cover)*t;
        cloudWeight+=((Double.isNaN(clouds)?0:1)-cloudWeight)*t;
        if(!Double.isNaN(target.rainPerHour()))rain+=(Math.min(60,target.rainPerHour())-rain)*t;
        rainWeight+=((Double.isNaN(target.rainPerHour())?0:1)-rainWeight)*t;
        double dt=Math.max(0,Math.min(.25,seconds));gustTime+=dt;double pulse=(1-Math.cos(gustTime*2*Math.PI/47))*.5;
        double radians=Math.toRadians(heading);
        boolean measured=!Double.isNaN(target.windSpeed)||fallback>0;
        double velocity=calm?0:speed+Math.max(0,gust-speed)*.15*pulse;
        double travel=Math.min(.42,velocity*.018)*dt;
        // With speed but no bearing, retain the scene's heading. Do not invent
        // a lateral wind for precipitation. Integrate distance to avoid jumps.
        double length=Math.hypot(presetDx,presetDz);
        double dx=length>0?presetDx/length:view.heading[1],dz=length>0?presetDz/length:-view.heading[0];
        if(directed){
            offsetX+=Math.sin(radians)*travel;offsetZ+=Math.cos(radians)*travel;
        }else if(measured){
            offsetX+=dx*travel;offsetZ+=dz*travel;
        }else{
            offsetX+=presetDx;offsetZ+=presetDz;
        }
        cloudTime+=dt*(measured?Math.min(2.5,velocity*.18):1);
        // Project the same crosswind onto both the distant sky and the glass.
        // Missing observations imply still air except in explicitly wind-driven scenes.
        double wind=Double.isNaN(target.windSpeed)?Math.max(fallback,directed?2.5:0):speed;
        // Speed alone does not identify a left or right wind in an ordinary rain or snow scene.
        double lateral=directed?view.right(-Math.sin(radians),-Math.cos(radians)):(fallback>0?1:0);
        double gustSpeed=Double.isNaN(target.gust)?wind:Math.max(wind,gust);
        double projected=calm?0:lateral*(wind*(.9+.15*pulse)+.35*(gustSpeed-wind)*pulse);
        crosswind+=(projected-crosswind)*t;
        initialized=true;
    }
    float slope(boolean snow){
        return (float)Math.tanh(crosswind*(snow?.055:.029));
    }
    static double angle(double degrees){return ((degrees+180)%360+360)%360-180;}
    double speedMetres(){return speed;}
    double coverage(double preset){return preset+(-.45+.75*cover-preset)*cloudWeight;}
    double rainAmount(double preset){return preset+((1-Math.exp(-rain/2))-preset)*rainWeight;}
}
