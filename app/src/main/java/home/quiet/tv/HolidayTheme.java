package home.quiet.tv;

/** Shared with the phone preview. Only moving scenes need a representative frame time. */
enum HolidayTheme {
    SPRING("spring","春节","新春快乐","迎春接福　万事如意",7050),
    LANTERN("lantern","元宵节","元宵快乐","灯火可亲　汤圆正甜"),
    DRAGON("dragon","端午节","端午安康","粽叶飘香　乘风破浪"),
    MOON("moon","中秋节","中秋快乐","月满人间　阖家团圆",4420),
    NATIONAL("national","国庆节","国庆快乐","山河锦绣　盛世长安"),
    NEW_YEAR("new-year","元旦","元旦快乐","新岁开启　万象更新",6100),
    CHRISTMAS("christmas","圣诞节","圣诞快乐","愿你的冬日温暖明亮",2970),
    LABOR("labor","五一劳动节","五一劳动节","向每一位认真生活的劳动者致敬"),
    DOUBLE_NINTH("double-ninth","重阳节","重阳安康","秋光正好　愿长辈平安康健"),
    QIXI("qixi","七夕节","七夕快乐","星河有约　岁岁相逢"),
    MOTHER("mother","母亲节","母亲节快乐","谢谢你，把爱放进每一天"),
    FATHER("father","父亲节","父亲节快乐","想起你扶住我那一下，就很安心"),
    VALENTINE("valentine","情人节","情人节快乐","想把今天的甜蜜留给你"),
    BIRTHDAY("birthday","生日","生日快乐","愿所有期待如约而至"),
    WEDDING("wedding","结婚纪念日","纪念日快乐","愿我们把平凡日子过成纪念日"),
    EVE("eve","除夕","除夕团圆","围炉守岁　共待春来"),
    SMALL_YEAR("small-year","小年","小年快乐","尝一口甜　盼一个年"),
    LABA("laba","腊八节","腊八安康","一碗热粥　年味渐浓"),
    QINGMING("qingming","清明","清明","一枝新柳　遥寄思念"),
    SOLSTICE("winter-solstice","冬至","冬至安康","长夜渐短　人间向暖"),
    WOMEN("women","妇女节","妇女节快乐","愿你按自己的心意，过喜欢的日子"),
    YOUTH("youth","青年节","青年节快乐","愿你始终有出发的勇气"),
    CHILDREN("children","儿童节","儿童节快乐","今天，大人也可以当小孩"),
    TEACHERS("teachers","教师节","教师节快乐","谢谢您，陪我读懂这个世界"),
    EASTER("easter","复活节","复活节快乐","愿每个清晨都有新的盼望"),
    HALLOWEEN("halloween","万圣节前夜","万圣夜快乐","点亮南瓜灯　等你来讨糖"),
    THANKSGIVING("thanksgiving","感恩节","感恩节快乐","谢谢你，陪我过平常的日子");

    final String id,name,title,wish;
    final int still;

    HolidayTheme(String id,String name,String title,String wish){
        this(id,name,title,wish,0);
    }
    HolidayTheme(String id,String name,String title,String wish,int still){
        this.id=id;this.name=name;this.title=title;this.wish=wish;this.still=still;
    }
    boolean animated(){return still>0;}

    String art(){return id+"-art";}
    String[] images(){
        if(this==CHRISTMAS)return new String[]{art(),id+"-words","santa","deer"};
        if(this==MOON)return new String[]{art(),id+"-words","change"};
        return new String[]{art(),id+"-words"};
    }
    static String phoneAsset(String path){
        // The phone keeps the same preview URLs across TV upgrades.
        if(path.startsWith("assets/holiday-") && path.endsWith(".png") && !"legacy14".equals(BuildConfig.UPDATE_COMPATIBILITY))
            return path.substring(0,path.length()-4)+".webp";
        return path;
    }
    static String asset(String name){return "phone-settings/"+phoneAsset("assets/holiday-"+name+".png");}

    String title(boolean chinese){
        if(chinese)return name;
        if(this==BIRTHDAY)return "Birthday";
        if(this==WEDDING)return "Anniversary";
        return HolidayCalendar.Builtin.find(id).en;
    }
    HolidaySettings.Greeting sample(boolean chinese){
        return customGreeting(chinese?wish:"",chinese);
    }
    HolidaySettings.Greeting customGreeting(String message,boolean chinese){
        String heading=chinese?title:this==BIRTHDAY?"Happy Birthday!":this==WEDDING?"Happy Anniversary!":HolidayCalendar.Builtin.find(id).enWish;
        return new HolidaySettings.Greeting(heading,message,this);
    }
    static HolidayTheme custom(String id){
        for(HolidayTheme theme:values())if(theme.id.equals(id))return theme;
        // The silent editor supersedes the two generic presets from the early test build.
        if(id.equals("celebration"))return NEW_YEAR;
        if(id.equals("gentle"))return WEDDING;
        throw new IllegalArgumentException("请选择祝福主题");
    }
}
