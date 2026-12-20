package home.quiet.tv;

import java.text.*;
import java.util.*;

/** Local foreground-use budgets. Locking never changes the saved time rule. */
final class ChildModePolicy {
    static final int NONE=0,SINGLE=1,DAILY=2;
    static final int EVERY_DAY=127,WEEKDAYS=31,WEEKEND=96;
    static final long MINUTE=60_000L,DAY=24*60*MINUTE;
    static long pendingUsage(int mode,long elapsed,boolean nextDay,long sinceMidnight){return mode==DAILY&&nextDay?Math.min(elapsed,Math.max(0,sinceMidnight)):elapsed;}
    static final class Rule {
        Boolean enabled;
        boolean hidden,locked;
        int mode,repeatDays=EVERY_DAY;
        long limit=60*MINUTE,singleUsed,dailyUsed,singleExtra,dailyExtra,dailyExtraUsed;
        // A zero round limit keeps pre-existing daily-only rules intact.
        long roundLimit,restDuration=5*MINUTE,roundUsed;
        int startMinute,endMinute;
        boolean allowExtra=true;
        long lastWatchWall,lastWatchElapsed;
        String lastWatchBoot="";
        private long rested;
        private int minuteOfDay;
        String day="",currentDay="";
        void settingsFrom(Rule r){
            enabled=r.enabled;hidden=r.hidden;locked=r.locked;mode=r.mode;repeatDays=r.repeatDays;limit=r.limit;
            roundLimit=r.roundLimit;restDuration=r.restDuration;startMinute=r.startMinute;endMinute=r.endMinute;allowExtra=r.allowExtra;
        }
        boolean sameSettings(Rule r){
            return (enabled==null?r.enabled==null:enabled.equals(r.enabled))&&hidden==r.hidden&&locked==r.locked&&
                mode==r.mode&&repeatDays==r.repeatDays&&limit==r.limit&&roundLimit==r.roundLimit&&
                restDuration==r.restDuration&&startMinute==r.startMinute&&endMinute==r.endMinute&&allowExtra==r.allowExtra;
        }
        Rule copy(){
            Rule r=new Rule();r.settingsFrom(this);
            r.singleUsed=singleUsed;r.dailyUsed=dailyUsed;r.singleExtra=singleExtra;
            r.dailyExtra=dailyExtra;r.dailyExtraUsed=dailyExtraUsed;r.day=day;r.currentDay=currentDay;
            r.roundUsed=roundUsed;r.lastWatchWall=lastWatchWall;r.lastWatchElapsed=lastWatchElapsed;
            r.lastWatchBoot=lastWatchBoot;r.rested=rested;r.minuteOfDay=minuteOfDay;
            return r;
        }
        boolean enabled(boolean quiz){return enabled!=null?enabled:hidden||locked||limited()||quiz;}
        boolean uninstallNeedsParent(boolean global,boolean quiz){return global&&enabled(quiz);}
        boolean limited(){return mode==SINGLE || mode==DAILY;}
        void validate(){
            if(mode<NONE || mode>DAILY || repeatDays<1 || repeatDays>EVERY_DAY || limit<MINUTE || limit>DAY ||
                    singleUsed<0 || dailyUsed<0 || singleExtra<0 || singleExtra>DAY || dailyExtra<0 || dailyExtra>DAY ||
                    dailyExtraUsed<0 || dailyExtraUsed>dailyExtra || dailyExtraUsed>dailyUsed ||
                    roundLimit!=0&&(roundLimit<MINUTE||roundLimit>DAY) || restDuration<MINUTE || restDuration>DAY ||
                    roundUsed<0 || roundUsed>DAY || lastWatchElapsed<0 || lastWatchWall<0 ||
                    (startMinute!=0||endMinute!=0)&&(startMinute<0||startMinute>=endMinute||endMinute>=1440))
                throw new IllegalArgumentException("儿童模式规则无效");
        }
        boolean cycling(){return mode==DAILY&&roundLimit>0;}
        boolean inWindow(){return mode!=DAILY||endMinute==0||minuteOfDay>=startMinute&&minuteOfDay<endMinute;}
        void markWatched(long wall,long elapsed,String boot){
            lastWatchWall=wall;lastWatchElapsed=elapsed;lastWatchBoot=boot;rested=0;
        }
        void resetRound(){
            roundUsed=0;lastWatchWall=0;lastWatchElapsed=0;lastWatchBoot="";rested=0;
        }
        // elapsedRealtime includes standby. Only across boots do we need the TV's wall clock.
        boolean refresh(int minute,long wall,long elapsed,String boot,boolean watching){
            minuteOfDay=minute;
            if(!cycling()||roundUsed==0||watching){rested=0;return false;}
            boolean known=!boot.isEmpty()&&!lastWatchBoot.isEmpty();
            boolean reboot=elapsed<lastWatchElapsed||known&&!boot.equals(lastWatchBoot);
            if(known&&!reboot)rested=elapsed-lastWatchElapsed;
            else rested=Math.max(reboot?elapsed:0,wall-lastWatchWall);
            if(rested<restDuration)return false;
            resetRound();
            return true;
        }
        void newDay(String today){
            // Clock rollback must not grant a fresh budget or switch back to a scheduled weekday.
            if(day.isEmpty() || today.compareTo(day)>0){day=today;currentDay=today;dailyUsed=0;dailyExtra=0;dailyExtraUsed=0;}
            else if(today.equals(day)){currentDay=today;}
            else if(currentDay.isEmpty()){currentDay=day;}
        }
        boolean scheduled(){return mode!=DAILY || repeatDays==EVERY_DAY || (repeatDays & dayBit(currentDay.isEmpty()?day:currentDay))!=0;}
        private long baseRemaining(){return scheduled()?Math.max(0,limit-(dailyUsed-dailyExtraUsed)):0;}
        long dailyRemaining(){return baseRemaining()+(dailyExtra-dailyExtraUsed);}
        long roundRemaining(){
            if(mode==SINGLE)return Math.max(0,limit+singleExtra-singleUsed);
            if(mode!=DAILY)return Long.MAX_VALUE;
            return cycling()?Math.min(dailyRemaining(),Math.max(0,roundLimit-roundUsed)):dailyRemaining();
        }
        long restRemaining(){
            return cycling()&&roundUsed>=roundLimit&&dailyRemaining()>0?Math.max(0,restDuration-rested):0;
        }
        long remaining(){return inWindow()?roundRemaining():0;}
        // A final tick can be delivered just after the viewing window closes.
        long chargeable(long elapsed,long localTime){
            if(mode==DAILY&&endMinute!=0){
                long end=endMinute*MINUTE;
                elapsed=Math.max(0,Math.min(localTime,end)-Math.max(localTime-elapsed,startMinute*MINUTE));
            }
            return Math.min(elapsed,roundRemaining());
        }
        String repeatLabel(){
            if(repeatDays==EVERY_DAY)return "每天";if(repeatDays==WEEKDAYS)return "周一至周五";if(repeatDays==WEEKEND)return "周六和周日";
            StringBuilder value=new StringBuilder();String[] names={"周一","周二","周三","周四","周五","周六","周日"};
            for(int i=0;i<7;i++)if((repeatDays & (1<<i))!=0){if(value.length()>0)value.append("、");value.append(names[i]);}return value.toString();
        }
        String nextDate(){
            Calendar date=date(currentDay.isEmpty()?day:currentDay);SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);
            for(int i=0;i<7;i++){date.add(Calendar.DAY_OF_MONTH,1);if((repeatDays & bit(date))!=0)return format.format(date.getTime());}throw new IllegalStateException("未选择重复日期");
        }
        void consume(long elapsed,String today,long sinceMidnight){
            consume(elapsed,today,sinceMidnight,day);
        }
        void consume(long elapsed,String today,long sinceMidnight,String watchingDay){
            if(elapsed<0)throw new IllegalArgumentException("计时间隔无效");
            newDay(today);
            if(!limited())return;
            long amount=Math.min(elapsed,roundRemaining());
            if(mode==SINGLE)singleUsed=Math.min(singleUsed,Long.MAX_VALUE-amount)+amount;else{
                // Midnight renews the daily allowance, but does not interrupt a viewing round.
                if(cycling())roundUsed+=amount;
                boolean nextDay=!watchingDay.isEmpty()&&today.compareTo(watchingDay)>0;
                amount=pendingUsage(mode,amount,nextDay,sinceMidnight);
                dailyExtraUsed+=Math.max(0,amount-baseRemaining());
                // Persisted counters may already be at Long.MAX_VALUE. Never wrap a debit into credit.
                dailyUsed=Math.min(dailyUsed,Long.MAX_VALUE-amount)+amount;
            }
        }
        void grant(long amount){
            if(!limited() || amount<MINUTE || amount>DAY)throw new IllegalArgumentException("追加时间需为 1 分钟至 24 小时");
            if(mode==SINGLE){if(singleExtra+amount>DAY)throw new IllegalArgumentException("本次追加时间已达上限");singleExtra+=amount;}
            else{
                if(!allowExtra)throw new IllegalArgumentException("此应用未允许家长追加时间");
                if(!inWindow())throw new IllegalArgumentException("当前不在允许观看时段");
                if(dailyExtra+amount>DAY)throw new IllegalArgumentException("今日追加时间已达上限");
                dailyExtra+=amount;
                if(cycling()&&roundUsed>=roundLimit)resetRound();
            }
        }
    }
    private static Calendar date(String value){
        try{SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);format.setLenient(false);Calendar date=Calendar.getInstance();date.setTime(format.parse(value));return date;}
        catch(ParseException invalid){throw new IllegalArgumentException("使用日期无效",invalid);}
    }
    private static int bit(Calendar date){return 1<<((date.get(Calendar.DAY_OF_WEEK)+5)%7);}
    static int dayBit(String value){return bit(date(value));}
}
