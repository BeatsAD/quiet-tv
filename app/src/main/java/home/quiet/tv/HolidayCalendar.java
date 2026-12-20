package home.quiet.tv;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.Year;
import java.time.temporal.TemporalAdjusters;

/** Festival days are local calendar dates. No public-holiday adjustments or network dependency. */
final class HolidayCalendar {
    private enum Rule { FIXED,LUNAR,EVE,SMALL_YEAR,SOLAR,WEEKDAY,EASTER }

    enum Builtin {
        NEW_YEAR("new-year","元旦","New Year’s Day","元旦快乐","Happy New Year!",false,true,HolidayTheme.NEW_YEAR,Rule.FIXED,1,1),
        EVE("eve","除夕","Lunar New Year’s Eve","除夕团圆","Happy Lunar New Year’s Eve!",false,false,HolidayTheme.EVE,Rule.EVE,0,0),
        SPRING("spring","春节","Lunar New Year","新春快乐","Happy Lunar New Year!",false,true,HolidayTheme.SPRING,Rule.LUNAR,1,1),
        LANTERN("lantern","元宵节","Lantern Festival","元宵快乐","Happy Lantern Festival!",false,true,HolidayTheme.LANTERN,Rule.LUNAR,1,15),
        WOMEN("women","妇女节","Women’s Day","妇女节快乐","Happy Women’s Day!",false,false,HolidayTheme.WOMEN,Rule.FIXED,3,8),
        QINGMING("qingming","清明","Qingming","清明","Qingming",false,false,HolidayTheme.QINGMING,Rule.SOLAR,4,0),
        LABOR("labor","五一劳动节","Labor Day","五一劳动节","Happy Labor Day!",false,true,HolidayTheme.LABOR,Rule.FIXED,5,1),
        YOUTH("youth","青年节","Youth Day","青年节快乐","Happy Youth Day!",false,false,HolidayTheme.YOUTH,Rule.FIXED,5,4),
        CHILDREN("children","儿童节","Children’s Day","儿童节快乐","Happy Children’s Day!",false,false,HolidayTheme.CHILDREN,Rule.FIXED,6,1),
        DRAGON("dragon","端午节","Dragon Boat Festival","端午安康","Happy Dragon Boat Festival!",false,true,HolidayTheme.DRAGON,Rule.LUNAR,5,5),
        QIXI("qixi","七夕","Qixi Festival","七夕快乐","Happy Qixi Festival!",false,false,HolidayTheme.QIXI,Rule.LUNAR,7,7),
        TEACHERS("teachers","教师节","Teachers’ Day","教师节快乐","Happy Teachers’ Day!",false,false,HolidayTheme.TEACHERS,Rule.FIXED,9,10),
        MOON("moon","中秋节","Mid-Autumn Festival","中秋快乐","Happy Mid-Autumn Festival!",false,true,HolidayTheme.MOON,Rule.LUNAR,8,15),
        NATIONAL("national","国庆节","National Day","国庆快乐","Happy National Day!",false,true,HolidayTheme.NATIONAL,Rule.FIXED,10,1),
        DOUBLE_NINTH("double-ninth","重阳节","Double Ninth Festival","重阳安康","Happy Double Ninth Festival!",false,false,HolidayTheme.DOUBLE_NINTH,Rule.LUNAR,9,9),
        SOLSTICE("winter-solstice","冬至","Winter Solstice","冬至安康","Happy Winter Solstice!",false,false,HolidayTheme.SOLSTICE,Rule.SOLAR,12,0),
        LABA("laba","腊八节","Laba Festival","腊八安康","Happy Laba Festival!",false,false,HolidayTheme.LABA,Rule.LUNAR,12,8),
        SMALL_YEAR("small-year","小年","Little New Year","小年快乐","Happy Little New Year!",false,false,HolidayTheme.SMALL_YEAR,Rule.SMALL_YEAR,12,23),
        VALENTINE("valentine","情人节","Valentine’s Day","情人节快乐","Happy Valentine’s Day!",true,false,HolidayTheme.VALENTINE,Rule.FIXED,2,14),
        EASTER("easter","复活节（西方历法）","Western Easter","复活节快乐","Happy Easter!",true,false,HolidayTheme.EASTER,Rule.EASTER,0,0),
        MOTHER("mother","母亲节","Mother’s Day","母亲节快乐","Happy Mother’s Day!",true,false,HolidayTheme.MOTHER,Rule.WEEKDAY,5,2),
        FATHER("father","父亲节","Father’s Day","父亲节快乐","Happy Father’s Day!",true,false,HolidayTheme.FATHER,Rule.WEEKDAY,6,3),
        HALLOWEEN("halloween","万圣节前夜","Halloween","万圣夜快乐","Happy Halloween!",true,false,HolidayTheme.HALLOWEEN,Rule.FIXED,10,31),
        THANKSGIVING("thanksgiving","感恩节（美国）","US Thanksgiving","感恩节快乐","Happy Thanksgiving!",true,false,HolidayTheme.THANKSGIVING,Rule.WEEKDAY,11,4),
        CHRISTMAS("christmas","圣诞节","Christmas","圣诞快乐","Merry Christmas!",true,false,HolidayTheme.CHRISTMAS,Rule.FIXED,12,25);

        final String id,zh,en,zhWish,enWish;
        final boolean international,defaultEnabled;
        final HolidayTheme theme;
        private final Rule rule;
        private final int month,day;

        Builtin(String id,String zh,String en,String zhWish,String enWish,boolean international,boolean defaultEnabled,
                HolidayTheme theme,Rule rule,int month,int day){
            this.id=id;this.zh=zh;this.en=en;this.zhWish=zhWish;this.enWish=enWish;
            this.international=international;this.defaultEnabled=defaultEnabled;this.theme=theme;
            this.rule=rule;this.month=month;this.day=day;
        }

        String name(boolean chinese){return chinese?zh:en;}
        String message(boolean chinese){return chinese?zhWish:enWish;}
        HolidaySettings.Greeting greeting(boolean chinese){
            return new HolidaySettings.Greeting(message(chinese),chinese&&theme!=null?theme.wish:"",theme);
        }

        String description(boolean chinese,boolean southern){
            switch(rule){
                case FIXED:return chinese?month+"月"+day+"日":Month.of(month).name()+" "+day;
                case LUNAR:return chinese?"农历"+month+"月"+day+"日":"Lunar "+month+"/"+day;
                case EVE:return chinese?"春节前一日":"Day before Lunar New Year";
                case SMALL_YEAR:return chinese?(southern?"农历腊月二十四":"农历腊月二十三"):(southern?"Lunar 12/24":"Lunar 12/23");
                case SOLAR:return chinese?"按年度节气":"Solar term";
                case EASTER:return chinese?"西方复活节规则":"Gregorian Easter";
                case WEEKDAY:
                    if(this==THANKSGIVING)return chinese?"11月第四个星期四":"Fourth Thursday in November";
                    if(this==MOTHER)return chinese?"5月第二个星期日":"Second Sunday in May";
                    return chinese?"6月第三个星期日":"Third Sunday in June";
                default:throw new AssertionError(rule);
            }
        }

        LocalDate date(int year,boolean southern){
            switch(rule){
                case FIXED:return LocalDate.of(year,month,day);
                case LUNAR:return LunarDate.resolve(year,month,day,false,false);
                case SMALL_YEAR:return LunarDate.resolve(year,12,southern?24:23,false,false);
                case EVE:LocalDate spring=LunarDate.resolve(year,1,1,false,false);return spring==null?null:spring.minusDays(1);
                case SOLAR:return HolidaySolarTerms.date(year,month);
                case WEEKDAY:return LocalDate.of(year,month,1).with(TemporalAdjusters.dayOfWeekInMonth(day,this==THANKSGIVING?DayOfWeek.THURSDAY:DayOfWeek.SUNDAY));
                case EASTER:return westernEaster(year);
                default:throw new AssertionError(rule);
            }
        }

        static Builtin find(String id){
            for(Builtin value:values())if(value.id.equals(id))return value;
            return null;
        }
    }

    static LocalDate gregorian(int year,int month,int day,boolean annual){
        if(annual&&month==2&&day==29&&!Year.isLeap(year))day=28;
        return LocalDate.of(year,month,day);
    }

    /** Gregorian Easter, using the algorithm published by the US Naval Observatory. */
    private static LocalDate westernEaster(int year){
        int c=year/100,n=year-19*(year/19),k=(c-17)/25;
        int i=c-c/4-(c-k)/3+19*n+15;
        i=i-30*(i/30);
        i=i-(i/28)*(1-(i/28)*(29/(i+1))*((21-n)/11));
        int j=year+year/4+i+2-c+c/4;
        j=j-7*(j/7);
        int l=i-j,m=3+(l+40)/44;
        return LocalDate.of(year,m,l+28-31*(m/4));
    }
}
