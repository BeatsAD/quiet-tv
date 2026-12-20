package home.quiet.tv;

import java.util.*;
import java.time.LocalDate;

/** Offline Gregorian-date lookup, shared by all Android compatibility profiles.
 * Month starts are factual dates from the Hong Kong Observatory's 1901–2100 tables:
 * https://www.hko.gov.hk/en/gts/time/calendar/text/files/T2026e.txt
 * Each year stores the leap month (0 for none) above 13 month lengths, low bit first.
 * Each set bit adds one day to a 29-day month. The last month is clipped at 2100-12-31.
 */
final class LunarDate {
    private static final String[] MONTHS={"正月","二月","三月","四月","五月","六月","七月","八月","九月","十月","冬月","腊月"};
    private static final String[] DAYS={"初一","初二","初三","初四","初五","初六","初七","初八","初九","初十","十一","十二","十三","十四","十五","十六","十七","十八","十九","二十","廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"};
    static String key(Calendar day){return String.format(Locale.US,"%04d-%02d-%02d",day.get(Calendar.YEAR),day.get(Calendar.MONTH)+1,day.get(Calendar.DAY_OF_MONTH));}
    static String format(Calendar day){return day.get(Calendar.ERA)==GregorianCalendar.AD?format(day.get(Calendar.YEAR),day.get(Calendar.MONTH)+1,day.get(Calendar.DAY_OF_MONTH)):"";}
    static String screenText(Calendar day){
        String value=format(day);
        return value.isEmpty()?value:value.substring(2);
    }
    private static final int[] YEARS={
        0x00752,0x00ea5,0x0b64a,0x0064b,0x00a9b,0x09556,0x0056a,0x00b59,0x05752,0x00752, // 1901–1910
        0x0db25,0x00b25,0x00a4b,0x0b4ab,0x002ad,0x0056b,0x04b69,0x00da9,0x0fd92,0x00e92, // 1911–1920
        0x00d25,0x0ba4d,0x00a56,0x002b6,0x095b5,0x006d4,0x00ea9,0x05e92,0x00e92,0x0cd26, // 1921–1930
        0x0052b,0x00a57,0x0b2b6,0x00b5a,0x006d4,0x06ec9,0x00749,0x0f693,0x00a93,0x0052b, // 1931–1940
        0x0ca5b,0x00aad,0x0056a,0x09b55,0x00ba4,0x00b49,0x05a93,0x00a95,0x0f52d,0x00536, // 1941–1950
        0x00aad,0x0b5aa,0x005b2,0x00da5,0x07d4a,0x00d4a,0x10a95,0x00a97,0x00556,0x0cab5, // 1951–1960
        0x00ad5,0x006d2,0x08ea5,0x00ea5,0x0064a,0x06c97,0x00a9b,0x0f55a,0x0056a,0x00b69, // 1961–1970
        0x0b752,0x00b52,0x00b25,0x0964b,0x00a4b,0x114ab,0x002ad,0x0056d,0x0cb69,0x00da9, // 1971–1980
        0x00d92,0x09d25,0x00d25,0x15a4d,0x00a56,0x002b6,0x0c5b5,0x006d5,0x00ea9,0x0be92, // 1981–1990
        0x00e92,0x00d26,0x06a56,0x00a57,0x114d6,0x0035a,0x006d5,0x0b6c9,0x00749,0x00693, // 1991–2000
        0x0952b,0x0052b,0x00a5b,0x0555a,0x0056a,0x0fb55,0x00ba4,0x00b49,0x0ba93,0x00a95, // 2001–2010
        0x0052d,0x08aad,0x00ab5,0x135aa,0x005d2,0x00da5,0x0dd4a,0x00d4a,0x00c95,0x0952e, // 2011–2020
        0x00556,0x00ab5,0x055b2,0x006d2,0x0cea5,0x00725,0x0064b,0x0ac97,0x00cab,0x0055a, // 2021–2030
        0x06ad6,0x00b69,0x17752,0x00b52,0x00b25,0x0da4b,0x00a4b,0x004ab,0x0a55b,0x005ad, // 2031–2040
        0x00b6a,0x05b52,0x00d92,0x0fd25,0x00d25,0x00a55,0x0b4ad,0x004b6,0x005b5,0x06daa, // 2041–2050
        0x00ec9,0x11e92,0x00e92,0x00d26,0x0ca56,0x00a57,0x00556,0x086d5,0x00755,0x00749, // 2051–2060
        0x06e93,0x00693,0x0f52b,0x0052b,0x00a5b,0x0b55a,0x0056a,0x00b65,0x0974a,0x00b4a, // 2061–2070
        0x11a95,0x00a95,0x0052d,0x0caad,0x00ab5,0x005aa,0x08ba5,0x00da5,0x00d4a,0x07c95, // 2071–2080
        0x00c96,0x0f94e,0x00556,0x00ab5,0x0b5b2,0x006d2,0x00ea5,0x08e4a,0x0068b,0x10c97, // 2081–2090
        0x004ab,0x0055b,0x0cad6,0x00b6a,0x00752,0x09725,0x00b45,0x00a8b,0x0549b,0x00cab, // 2091–2100
    };
    // Day offsets relative to 1901-01-01. The first two months belong to lunar year 1900.
    private static final int[] NEW_YEAR=new int[YEARS.length];
    static {
        NEW_YEAR[0]=49;
        for(int i=1;i<YEARS.length;i++){
            int prior=YEARS[i-1];
            NEW_YEAR[i]=NEW_YEAR[i-1]+(prior>>13==0?12:13)*29+Integer.bitCount(prior&0x1fff);
        }
    }
    private static int start(int year,int slot){
        return NEW_YEAR[year]+29*slot+Integer.bitCount(YEARS[year]&((1<<slot)-1));
    }
    private static int length(int year,int slot){return 29+((YEARS[year]>>slot)&1);}
    private static final int[] MONTH_START={0,31,59,90,120,151,181,212,243,273,304,334,365};
    private static int offset(int year,int month,int day){
        if(year<1901||year>2100||month<1||month>12||day<1)return -1;
        boolean leap=year%4==0&&year!=2100;
        int days=MONTH_START[month]-MONTH_START[month-1]+(leap&&month==2?1:0);
        int years=year-1901;
        return day>days?-1:years*365+years/4+MONTH_START[month-1]+(leap&&month>2?1:0)+day-1;
    }
    static List<Integer> monthStarts(Calendar day){
        int year=day.get(Calendar.YEAR),first=offset(year,day.get(Calendar.MONTH)+1,1);
        if(day.get(Calendar.ERA)!=GregorianCalendar.AD||first<0)return Collections.emptyList();
        int end=first+day.getActualMaximum(Calendar.DAY_OF_MONTH);
        List<Integer> days=new ArrayList<>(2);
        if(first<=19&&end>19)days.add(20-first);
        for(int i=Math.max(0,year-1902);i<=year-1901;i++){
            int months=(YEARS[i]>>13)==0?12:13;
            for(int slot=0;slot<months;slot++){
                int next=start(i,slot);
                if(next>=end)return days;
                if(next>=first)days.add(next-first+1);
            }
        }
        return days;
    }
    static String format(int year,int month,int day){
        int n=offset(year,month,day);
        if(n<0)return "";
        if(n<NEW_YEAR[0])return "农历"+(n<19?MONTHS[10]+DAYS[n+10]:MONTHS[11]+DAYS[n-19]);
        int i=year-1901;
        if(n<NEW_YEAR[i])i--;
        int slot=(n-NEW_YEAR[i])/29;
        if(start(i,slot)>n)slot--;
        int leap=YEARS[i]>>13;
        boolean afterLeap=leap!=0&&slot>=leap;
        return "农历"+(afterLeap&&slot==leap?"闰":"")+MONTHS[afterLeap?slot-1:slot]+DAYS[n-start(i,slot)];
    }
    static LocalDate resolve(int year,int month,int day,boolean leap,boolean useLastDay){
        if(year<1901||year>2100||month<1||month>12||day<1||day>30)return null;
        int i=year-1901,extra=YEARS[i]>>13;
        if(leap&&extra!=month)return null;
        int slot=month-1+(leap||extra!=0&&month>extra?1:0);
        int length=length(i,slot);
        if(day>length&&!useLastDay)return null;
        LocalDate result=LocalDate.of(1901,1,1).plusDays(start(i,slot)+Math.min(day,length)-1);
        return result.getYear()>2100?null:result;
    }
}
