package home.quiet.tv;

import java.util.Calendar;

/** HOME and the screensaver display fixed 24-hour digits in the supplied local time. */
final class ClockText {
    private static final String[] DAYS={"Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday"};
    private static final String[] MONTHS={"January","February","March","April","May","June","July","August","September","October","November","December"};
    private ClockText(){}

    static String time(Calendar now,boolean seconds){
        int hour=now.get(Calendar.HOUR_OF_DAY),minute=now.get(Calendar.MINUTE);
        StringBuilder value=new StringBuilder(8);
        value.append(hour/10).append(hour%10).append(':').append(minute/10).append(minute%10);
        if(seconds){
            int second=now.get(Calendar.SECOND);
            value.append(':').append(second/10).append(second%10);
        }
        return value.toString();
    }

    static String date(Calendar now,boolean chinese){
        int weekday=now.get(Calendar.DAY_OF_WEEK)-Calendar.SUNDAY;
        int month=now.get(Calendar.MONTH),day=now.get(Calendar.DAY_OF_MONTH);
        return chinese?(month+1)+"月"+day+"日  星期"+"日一二三四五六".charAt(weekday)
                      :DAYS[weekday]+", "+MONTHS[month]+" "+day;
    }
}
