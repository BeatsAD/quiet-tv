package home.quiet.tv;

/** Art direction in the 1280 x 720 design coordinate space. The phone uses the same WebP files. */
enum HolidayTheme {
    SPRING("spring","春节","新春快乐","迎春接福　万事如意",794,336,4980,0xfffff6c6,0xfff7a545,0xffb8381b,"crackers","envelopes"),
    LANTERN("lantern","元宵节","元宵快乐","灯火可亲　汤圆正甜",575,262,5350,0xfffff3b8,0xffefb655,0xffbd5c25,"lotus","rice-balls","family"),
    DRAGON("dragon","端午节","端午安康","粽叶飘香　乘风破浪",377,312,4680,0xfff0fff2,0xff7fe2d2,0xff23625d,"dragon-boat"),
    MOON("moon","中秋节","中秋快乐","月满人间　阖家团圆",504,209,4580,0xfffff8db,0xffead9ae,0xffaea8d6,"chang-e","reunion","rabbit"),
    NATIONAL("national","国庆节","国庆快乐","山河锦绣　盛世长安",859,336,5400,0xfffff6c8,0xfff6be61,0xffcc5d36,"flag"),
    NEW_YEAR("new-year","元旦","元旦快乐","新岁开启　万象更新",535,326,5450,0xfffcf5db,0xffeac27d,0xffa77846,"clock"),
    CHRISTMAS("christmas","圣诞节","圣诞快乐","愿你的冬日温暖明亮",436,379,3870,0xfff6fcff,0xffcee4e7,0xff84c0d2,"fir","sleigh","presents"),
    BIRTHDAY("birthday","生日","生日快乐","愿所有期待如约而至",640,241,4320,0xfffff8ee,0xffffd2ea,0xffe97bad,"cake"),
    LABOR("labor","五一劳动节","五一劳动节","向每一位认真生活的劳动者致敬",894,323,5200,0xfffff5d5,0xffebbb66,0xffaf7440,"workers"),
    WEDDING("wedding","结婚纪念日","纪念日快乐","愿我们把平凡日子过成纪念日",448,346,4220,0xfffffcee,0xfff4cf9c,0xffb68167,"rings"),
    DOUBLE_NINTH("double-ninth","重阳节","重阳安康","秋光正好　愿长辈平安康健",906,341,5150,0xfffff0b9,0xffecc36e,0xffc07442,"elders","chrysanthemum"),
    MOTHER("mother","母亲节","母亲节快乐","谢谢你，把爱放进每一天",864,316,5200,0xfffff4ee,0xfff2bfd0,0xffe396a4,"carnations"),
    FATHER("father","父亲节","父亲节快乐","想起你扶住我那一下，就很安心",452,325,4850,0xfffff6e5,0xfff1c694,0xffb48468,"father"),
    VALENTINE("valentine","情人节","情人节快乐","想把今天的甜蜜留给你",820,328,5200,0xfffff5ec,0xffffb0b0,0xffbc4c63,"chocolate"),
    QIXI("qixi","七夕节","七夕快乐","星河有约　岁岁相逢",640,202,5050,0xfff2f7ff,0xffd7d0ff,0xffa298d4,"bridge","magpie");

    final String id,name,title,wish;
    final int x,y,still;
    final int[] colors;
    final String[] images;
    HolidayTheme(String id,String name,String title,String wish,int x,int y,int still,int top,int middle,int bottom,String... images){
        this.id=id;this.name=name;this.title=title;this.wish=wish;this.x=x;this.y=y;this.still=still;
        colors=new int[]{top,middle,bottom};this.images=images;
    }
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
        throw new IllegalArgumentException("请选择动画");
    }
}
