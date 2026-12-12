package home.quiet.tv;

import android.animation.*;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** The live Home and its non-interactive preview use the same 960-wide layout. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic views require the logical scene scale.
final class HomeHeaderView extends FrameLayout {
    private static final float CLASSIC_INFORMATION_LEFT=24;
    static final float RIGHT_BUTTON_MARGIN = 24f;
    final TextView greeting,weather,clock,date;
    final LinearLayout timeRow;
    final FrameLayout buttons;
    final ArrayList<TextView> pills=new ArrayList<>();
    final ArrayList<String> buttonIds=new ArrayList<>();
    private final LinearLayout information,intro,greetingRow,dateColumn,weatherRow;
    private final FrameLayout clockHost;
    private final AnalogClockView analogClock;
    private String previewClockStyle;
    private final TextView lunarDate;
    private final GreetingAvatarView avatar;
    private final GreetingAvatarStore avatars;
    private final View divider;
    private final TextView movieTitle,movieSummary;
    private final LinearLayout shelfCaption;
    private final TextView shelfSource,shelfTitle;
    private final LinearLayout movie;
    private final DailyQuoteView quote;
    private LinearLayout forecastCard;
    private WallpaperController headerWallpaper;
    private View backdropOrigin;
    private GlassStyle.Mode glassPreview;
    private final WeatherStore weatherStore;
    private Boolean previewWeather;
    private DailyQuote.Entry quoteEntry, appliedQuote;
    private String movieKey="";
    private HomeHeaderGlass rowGlass;
    private final float unit;
    private final boolean chinese;
    private final Typeface typeface;
    private final DesktopSettingsStore settings;
    private String arranged="";
    private Map<String,?> appliedSettings;private String appliedHeader;
    private float applicationAreaTop=386;
    private boolean weatherAvailable;
    private boolean clockActive;
    private boolean fixedGreeting;
    private boolean controlExpanded=true;
    private float controlProgress=1f;
    private ValueAnimator controlAnimation;
    private String calendarDay="",lunarDay="";
    private final SimpleDateFormat minuteFormat=new SimpleDateFormat("HH:mm",Locale.US),secondFormat=new SimpleDateFormat("HH:mm:ss",Locale.US);
    private final Runnable clockTick=new Runnable(){public void run(){if(!clockVisible())return;Calendar now=Calendar.getInstance();if(refreshClock(now))apply();postDelayed(this,nextTickDelayMs(now.getTimeInMillis(),perSecond()));}};
    static long nextTickDelayMs(long nowMillis,boolean perSecond){long period=perSecond?1000L:60000L;long remainder=nowMillis%period;if(remainder<0)remainder+=period;long delay=period-remainder;return delay<=0?period:delay;}
    private static volatile Typeface cachedOutfit;
    static Typeface outfitTypeface(Context context){
        if(Build.VERSION.SDK_INT<26)return Typeface.create("sans-serif-medium",Typeface.NORMAL);
        Typeface current=cachedOutfit;
        if(current!=null)return current;
        synchronized(HomeHeaderView.class){
            if(cachedOutfit==null)cachedOutfit=Typeface.createFromAsset(context.getAssets(),"fonts/outfit.ttf");
            return cachedOutfit;
        }
    }
    HomeHeaderView(Context context,float unit,boolean chinese,Typeface typeface){
        this(context,unit,chinese,typeface,true);
    }
    HomeHeaderView(Context context,float unit,boolean chinese,Typeface typeface,boolean applyNow){
        super(context);this.unit=unit;this.chinese=chinese;this.typeface=typeface;settings=new DesktopSettingsStore(context);weatherStore=new WeatherStore(context);avatars=new GreetingAvatarStore(context);
        setClipChildren(false);setFocusable(false);
        information=new LinearLayout(context);information.setOrientation(LinearLayout.VERTICAL);place(information,510,-2,CLASSIC_INFORMATION_LEFT,32);
        intro=new LinearLayout(context);intro.setGravity(Gravity.CENTER_VERTICAL);
        timeRow=new LinearLayout(context);timeRow.setGravity(Gravity.CENTER_VERTICAL);
        greeting=text("",14,600,UiPalette.TEXT);UiCompat.letterSpacing(greeting,.14f);greeting.setMaxWidth(px(288));
        greetingRow=new LinearLayout(context);greetingRow.setGravity(Gravity.CENTER_VERTICAL);greetingRow.setFocusable(false);
        avatar=new GreetingAvatarView(context);greetingRow.addView(avatar,new LinearLayout.LayoutParams(px(28),px(28)));
        greetingRow.addView(greeting,new LinearLayout.LayoutParams(-2,-1));
        weather=text("",14,400,UiPalette.TEXT);weather.setCompoundDrawablePadding(px(6));
        weatherRow=new LinearLayout(context);weatherRow.setGravity(Gravity.CENTER_VERTICAL);
        weatherRow.addView(weather,new LinearLayout.LayoutParams(-2,-1,1));
        clock=text("",50,500,UiPalette.TEXT);
        clock.setTypeface(outfitTypeface(context));
        if(Build.VERSION.SDK_INT>=26)clock.setFontVariationSettings("'wght' 500");
        if(Build.VERSION.SDK_INT>=21)clock.setFontFeatureSettings("tnum");
        clockHost=new FrameLayout(context);clockHost.addView(clock,new FrameLayout.LayoutParams(-2,-1));
        analogClock=new AnalogClockView(context);analogClock.setVisibility(GONE);clockHost.addView(analogClock,new FrameLayout.LayoutParams(-1,-1));
        date=text("",14,500,UiPalette.TEXT);UiCompat.letterSpacing(date,.08f);
        lunarDate=text("",12,400,UiPalette.TEXT);dateColumn=new LinearLayout(context);dateColumn.setOrientation(LinearLayout.VERTICAL);dateColumn.setGravity(Gravity.CENTER_VERTICAL);
        dateColumn.addView(date,new LinearLayout.LayoutParams(-1,px(22)));LinearLayout.LayoutParams lunarPosition=new LinearLayout.LayoutParams(-1,px(18));lunarPosition.topMargin=px(2);dateColumn.addView(lunarDate,lunarPosition);
        divider=new View(context);divider.setBackgroundColor(0x70ffffff);
        buttons=new FrameLayout(context);buttons.setClipChildren(false);buttons.setClipToPadding(false);place(buttons,125.76f,35.52f,0,24);
        for(int i=0;i<4;i++){
            TextView pill=text("",14,400,UiPalette.TEXT);pill.setGravity(Gravity.CENTER);
            pill.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,0x2e000000,false,0x4dffffff));
            pill.setOnHoverListener((view,event)->{view.setHovered(event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT);controlVisibility();return false;});
            pills.add(pill);FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(px(35.52f),px(35.52f));p.leftMargin=px(i*45.12f);buttons.addView(pill,p);
        }
        movie=new LinearLayout(context);movie.setOrientation(LinearLayout.VERTICAL);movie.setFocusable(false);movie.setVisibility(GONE);place(movie,360,-2,CLASSIC_INFORMATION_LEFT,148);
        movieTitle=text("",24,500,UiPalette.TEXT);movieTitle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);movieSummary=text("",14,400,UiPalette.TEXT);movieSummary.setSingleLine(false);movieSummary.setMaxLines(3);movieSummary.setLineSpacing(px(3),1);movieSummary.setGravity(Gravity.START|Gravity.TOP);
        for(TextView value:new TextView[]{greeting,weather,date,lunarDate,movieTitle,movieSummary}){
            value.setShadowLayer(2.25f*unit,0,unit,UiPalette.INK);
        }
        clock.setShadowLayer(3.25f*unit,0,unit,UiPalette.INK);
        movie.addView(movieTitle,new LinearLayout.LayoutParams(-1,px(32)));LinearLayout.LayoutParams summary=new LinearLayout.LayoutParams(-1,-2);summary.topMargin=px(6);movie.addView(movieSummary,summary);
        shelfCaption=new LinearLayout(context);shelfCaption.setOrientation(LinearLayout.VERTICAL);shelfCaption.setVisibility(GONE);
        shelfSource=text("",13,500,UiPalette.TEXT);shelfTitle=text("",27,600,UiPalette.TEXT);
        for(TextView item:new TextView[]{shelfSource,shelfTitle})item.setShadowLayer(px(3),0,px(1),0xdd000000);
        shelfCaption.addView(shelfSource,new LinearLayout.LayoutParams(-1,px(19)));
        shelfCaption.addView(shelfTitle,new LinearLayout.LayoutParams(-1,px(36)));
        place(shelfCaption,820,DockLayout.FEATURED_TITLE_HEIGHT,50,0);
        quote=new DailyQuoteView(context,unit,false);
        avatar.changed=this::apply;
        if(applyNow)apply();
    }
    private boolean brightWallpaper;
    void wallpaperContrast(float luminance){
        boolean bright=luminance>=.62f;
        if(bright==brightWallpaper)return;
        brightWallpaper=bright;
        for(TextView text:new TextView[]{greeting,weather,date,lunarDate})
            text.setShadowLayer((bright?4f:2.25f)*unit,0,unit,bright?0xff000000:UiPalette.INK);
        clock.setShadowLayer((bright?5f:3.25f)*unit,0,unit,bright?0xff000000:UiPalette.INK);
    }
    boolean hasTopShelf(){return shelfCaption.getVisibility()==VISIBLE;}
    void topShelf(TopShelfContent.Card card){
        if(card==null&&!hasTopShelf())return;
        shelfCaption.setVisibility(card==null?GONE:VISIBLE);
        shelfSource.setText(card==null?"":card.source);
        shelfTitle.setText(card==null?"":card.title);
        apply();
    }
    void movie(MovieWallpaperFeed feed){
        String key=feed==null?"":feed.revision+":"+feed.hash;if(key.equals(movieKey))return;movieKey=key;
        movieTitle.setText(feed==null?"":feed.title);movieSummary.setText(feed==null?"":feed.summary);apply();
    }
    void refreshQuote(boolean demand,boolean retry){
        DailyQuote.Entry next=null;
        if(settings.showHomeQuote()){
            DailyQuote content=DailyQuote.get(getContext());
            String day=DailyQuote.date(System.currentTimeMillis());
            next=content.current(day);
            if(demand&&next==null)content.request(day,retry);
        }
        if(next==quoteEntry)return;
        quoteEntry=next;
        apply();
    }
    private int px(float n){return Math.round(n*unit);}
    private String tr(String zh,String en){return chinese?zh:en;}
    private TextView text(String value,int size,int weight,int color){
        TextView v=new TextView(getContext());v.setText(value);v.setTextColor(color);v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size));
        Typeface base=chinese?Typeface.create("sans-serif",Typeface.NORMAL):typeface;
        v.setTypeface(Build.VERSION.SDK_INT>=28?Typeface.create(base,weight,false):Typeface.create(base,weight>=600?Typeface.BOLD:Typeface.NORMAL));
        v.setIncludeFontPadding(false);v.setSingleLine(true);v.setEllipsize(android.text.TextUtils.TruncateAt.END);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private void place(View child,float width,float height,float x,float y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width<0?(int)width:px(width),height<0?(int)height:px(height));p.leftMargin=px(x);p.topMargin=px(y);addView(child,p);}
    private void setPillIcon(TextView pill,String glyph){QuickControlIcon icon=new QuickControlIcon(glyph);icon.headerControl(pill);int size=px(18);icon.setBounds(0,0,size,size);int padding=(px(35.52f)-size)/2;pill.setPadding(padding,0,padding,0);pill.setCompoundDrawables(icon,null,null,null);}
    void setPillIcon(TextView pill,int resource){setPillIcon(pill,resource==R.drawable.ic_wifi?"header-wifi":resource==R.drawable.ic_ethernet?"header-ethernet":"header-wifi-off");}
    private String headerGlyph(String id){return HomeButtonStore.glyph(id);}
    void buttonBackdrop(WallpaperController wallpaper,View origin){
        headerWallpaper=wallpaper;
        backdropOrigin=origin;
        buttonBackdrop(wallpaper::drawDockBackground, wallpaper::drawGlassBackground, origin);
        bindForecastGlass();
    }
    private void bindForecastGlass(){
        // In the settings preview a cached forecast can arrive before the wallpaper is bound.
        if(forecastCard==null||headerWallpaper==null)return;
        DockBackdropDrawable surface=DockBackdropDrawable.wallpaperCard(headerWallpaper,forecastCard,backdropOrigin,unit,0x44000000);
        surface.previewGlass(glassPreview);
        forecastCard.setBackgroundDrawable(surface);
    }
    void previewGlass(GlassStyle.Mode draft){
        glassPreview=draft;
        for(TextView pill:pills)if(pill.getBackground() instanceof DockBackdropDrawable)
            ((DockBackdropDrawable)pill.getBackground()).previewGlass(draft);
        if(forecastCard!=null&&forecastCard.getBackground() instanceof DockBackdropDrawable)
            ((DockBackdropDrawable)forecastCard.getBackground()).previewGlass(draft);
    }
    void buttonBackdrop(DockBackdropDrawable.Background background, View origin){
        buttonBackdrop(background, background, origin);
    }
    private void buttonBackdrop(DockBackdropDrawable.Background frosted, DockBackdropDrawable.Background liquid, View origin){
        rowGlass=new HomeHeaderGlass(buttons,origin,liquid,unit);
        for(TextView pill:pills){
            DockBackdropDrawable surface=new DockBackdropDrawable(frosted,pill,origin,unit,true,true);
            surface.headerGlass(rowGlass);
            pill.setBackgroundDrawable(surface);
        }
    }
    void invalidateButtonBackdrops(){
        if(rowGlass!=null)rowGlass.invalidateBackdrop();
        for(TextView pill:pills)pill.invalidate();
        if(hasForecastCard())forecastCard.invalidate();
    }
    private void detach(View v){if(v.getParent()!=null)((android.view.ViewGroup)v.getParent()).removeView(v);}
    private void add(LinearLayout parent,View v,int width,int height,int top){detach(v);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width<0?width:px(width),height<0?height:px(height));p.topMargin=px(top);parent.addView(v,p);}
    void previewWeather(boolean value){previewWeather=value;}
    private void renderForecast(WeatherForecast pair){
        if(pair==null){
            if(forecastCard!=null)forecastCard.setVisibility(GONE);
            return;
        }
        if(forecastCard==null){
            forecastCard=new LinearLayout(getContext());
            forecastCard.setOrientation(LinearLayout.VERTICAL);
            forecastCard.setPadding(px(15),px(7),px(15),px(7));
            bindForecastGlass();
            for(String day:new String[]{tr("今天","Today"),tr("明天","Tomorrow")}){
                LinearLayout row=new LinearLayout(getContext());
                row.setGravity(Gravity.CENTER_VERTICAL);
                TextView label=text(day,14,500,UiPalette.TEXT);
                row.addView(label,new LinearLayout.LayoutParams(px(chinese?52:86),-1));
                TextView condition=text("",14,400,UiPalette.TEXT);
                condition.setCompoundDrawablePadding(px(7));
                row.addView(condition,new LinearLayout.LayoutParams(0,-1,1));
                TextView range=text("",15,500,UiPalette.TEXT);
                for(TextView value:new TextView[]{label,condition,range})value.setShadowLayer(2.25f*unit,0,unit,UiPalette.INK);
                range.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
                if(Build.VERSION.SDK_INT>=21)range.setFontFeatureSettings("tnum");
                row.addView(range,new LinearLayout.LayoutParams(-2,-1));
                forecastCard.addView(row,new LinearLayout.LayoutParams(-1,px(33)));
            }
        }
        boolean longCondition=pair.today.condition.length()>4||pair.tomorrow.condition.length()>4;
        int width=chinese?(longCondition?312:252):376;
        if(forecastCard.getParent()==null)add(information,forecastCard,width,-2,12);
        else if(forecastCard.getLayoutParams().width!=px(width)){
            ViewGroup.LayoutParams bounds=forecastCard.getLayoutParams();
            bounds.width=px(width);
            forecastCard.setLayoutParams(bounds);
        }
        forecastCard.setVisibility(VISIBLE);
        for(int i=0;i<2;i++){
            WeatherForecast.Day day=i==0?pair.today:pair.tomorrow;
            LinearLayout row=(LinearLayout)forecastCard.getChildAt(i);
            TextView condition=(TextView)row.getChildAt(1);
            WeatherIcon icon=new WeatherIcon(day.icon);
            icon.setBounds(0,0,px(19),px(19));
            condition.setCompoundDrawables(icon,null,null,null);
            condition.setText(day.condition);
            ((TextView)row.getChildAt(2)).setText(day.range());
        }
    }
    void previewClockStyle(String value){previewClockStyle=value;}
    // Return 960-wide logical coordinates for both HOME and the scaled settings preview.
    float greetingTop(){return information.getVisibility()==VISIBLE?Math.max(66,information.getBottom()/unit+4):66;}
    float greetingBottom(){return applicationAreaTop-6;}
    boolean hasForecastCard(){return forecastCard!=null&&forecastCard.getVisibility()==VISIBLE;}
    void applicationAreaTop(float value){if(applicationAreaTop!=value){applicationAreaTop=value;apply();}}
    void apply(){
        Map<String,?> values=getContext().getSharedPreferences("desktop-settings",0).getAll();
        WallpaperStore wallpaper=WallpaperStore.get(getContext());
        boolean movieWallpaper=wallpaper.dailyMovieSelected();
        boolean forecastVisible=!hasTopShelf()&&!Boolean.FALSE.equals(previewWeather)&&settings.showForecast(wallpaper.weatherEnabled());
        WeatherForecast forecast=forecastVisible?weatherStore.forecast(weatherStore.cached(chinese),System.currentTimeMillis()):null;
        String header=movieWallpaper+":"+(forecast==null?0:forecast.fetchedAt)+":"+previewClockStyle+":"+weatherAvailable+":"+weatherStore.enabled()+":"+movieKey+":"+hasTopShelf()+":"+applicationAreaTop+":"+avatar.getVisibility()+":"+(lunarDate.length()>0);
        if(values.equals(appliedSettings)&&header.equals(appliedHeader)&&appliedQuote==quoteEntry)return;
        appliedQuote=quoteEntry;
        appliedSettings=new HashMap<>(values);appliedHeader=header;
        boolean gallery=settings.galleryLayout();
        String style=gallery?(previewClockStyle==null?settings.clockStyle():previewClockStyle):"digital";
        boolean analog=!"digital".equals(style);String arrangement=settings.layout()+":"+analog;
        boolean shelfVisible=hasTopShelf();
        if(shelfVisible){
            FrameLayout.LayoutParams position=(FrameLayout.LayoutParams)shelfCaption.getLayoutParams();
            int top=px(applicationAreaTop);
            if(position.topMargin!=top){position.topMargin=top;shelfCaption.setLayoutParams(position);}
        }
        boolean movieVisible=!shelfVisible&&!movieKey.isEmpty()&&settings.showMovieInfo(movieWallpaper)&&(movieTitle.length()>0||movieSummary.length()>0);
        boolean quoteVisible=!shelfVisible&&settings.showHomeQuote(movieWallpaper)&&quoteEntry!=null;
        quote.show(quoteVisible?quoteEntry:null);
        movie.setVisibility(movieVisible?VISIBLE:GONE);
        boolean galleryMovie=gallery&&(movieVisible||shelfVisible), galleryQuote=gallery&&quoteVisible;
        int galleryOffset=(int)Math.max(0,Math.min(56,applicationAreaTop-280));
        FrameLayout.LayoutParams moviePosition=(FrameLayout.LayoutParams)movie.getLayoutParams();int movieWidth=px(gallery?420:360),movieLeft=px(gallery?270:CLASSIC_INFORMATION_LEFT),movieTop=px(gallery?204+galleryOffset:148);
        if(moviePosition.width!=movieWidth||moviePosition.leftMargin!=movieLeft||moviePosition.topMargin!=movieTop){moviePosition.width=movieWidth;moviePosition.leftMargin=movieLeft;moviePosition.topMargin=movieTop;movie.setLayoutParams(moviePosition);}
        movieTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?18:24));movieTitle.setGravity(gallery?Gravity.CENTER:Gravity.START|Gravity.CENTER_VERTICAL);movieSummary.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?12:14));movieSummary.setMaxLines(gallery?2:3);movieSummary.setGravity((gallery?Gravity.CENTER_HORIZONTAL:Gravity.START)|Gravity.TOP);
        LinearLayout.LayoutParams movieTitlePosition=(LinearLayout.LayoutParams)movieTitle.getLayoutParams(),movieSummaryPosition=(LinearLayout.LayoutParams)movieSummary.getLayoutParams();int titleHeight=px(gallery?26:32),summaryGap=px(gallery?4:6);
        if(movieTitlePosition.height!=titleHeight){movieTitlePosition.height=titleHeight;movieTitle.setLayoutParams(movieTitlePosition);}if(movieSummaryPosition.topMargin!=summaryGap){movieSummaryPosition.topMargin=summaryGap;movieSummary.setLayoutParams(movieSummaryPosition);}
        if(!arranged.equals(arrangement)){
            for(View v:new View[]{greetingRow,weatherRow,clockHost,dateColumn,divider,intro,timeRow})detach(v);
            information.removeAllViews();
            if(gallery){
                add(information,greetingRow,-2,28,0);add(information,clockHost,analog?112:-1,analog?112:86,0);add(information,dateColumn,-1,-2,0);add(information,weatherRow,-2,26,3);
            }else{
                add(information,intro,-1,28,0);add(intro,greetingRow,-2,-1,0);intro.addView(weatherRow,new LinearLayout.LayoutParams(-2,-1,1));
                add(information,timeRow,-1,64,3);add(timeRow,clockHost,-2,-1,0);add(timeRow,divider,1,28,0);LinearLayout.LayoutParams dp=(LinearLayout.LayoutParams)divider.getLayoutParams();dp.leftMargin=px(16);dp.rightMargin=px(16);
                detach(dateColumn);timeRow.addView(dateColumn,new LinearLayout.LayoutParams(0,-1,1));
            }
            add(information,quote,gallery?420:390,-2,18);
            quote.centered(gallery);
            FrameLayout.LayoutParams textPosition=(FrameLayout.LayoutParams)clock.getLayoutParams();textPosition.width=gallery?-1:-2;clock.setLayoutParams(textPosition);
            arranged=arrangement;
        }
        renderForecast(forecast);
        information.setGravity((gallery?Gravity.CENTER_HORIZONTAL:Gravity.START)|Gravity.TOP);
        for(TextView v:new TextView[]{greeting,clock,date,lunarDate,weather})v.setGravity(gallery?Gravity.CENTER:Gravity.CENTER_VERTICAL);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?(galleryMovie?58:79):50));
        clock.setMinWidth(gallery?0:(int)Math.ceil(clock.getPaint().measureText(settings.showSeconds()?"88:88:88":"88:88")));
        lunarDate.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?13:12));
        greeting.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?15:14));date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?15:14));weather.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(gallery?15:14));
        UiCompat.letterSpacing(greeting,gallery?.02f:.14f);UiCompat.letterSpacing(date,gallery?.02f:.08f);
        FrameLayout.LayoutParams ip=(FrameLayout.LayoutParams)information.getLayoutParams();int width=px(gallery?538:510),left=px(gallery?211:CLASSIC_INFORMATION_LEFT);
        float galleryTop=galleryMovie?8+galleryOffset:settings.showTime()?(analog?24:75):97;
        if(galleryQuote)galleryTop=Math.min(galleryTop,Math.max(8,applicationAreaTop-258));
        int top=px(gallery?galleryTop:32);
        if(ip.width!=width||ip.leftMargin!=left||ip.topMargin!=top){ip.width=width;ip.leftMargin=left;ip.topMargin=top;information.setLayoutParams(ip);}
        greeting.setVisibility(settings.greetingEnabled()?VISIBLE:GONE);clockHost.setVisibility(settings.showTime()?VISIBLE:GONE);clock.setVisibility(analog?GONE:VISIBLE);analogClock.setVisibility(analog?VISIBLE:GONE);analogClock.style(style);dateColumn.setVisibility(settings.showDate()?VISIBLE:GONE);lunarDate.setVisibility(settings.showLunarDate()&&lunarDate.length()>0?VISIBLE:GONE);
        avatar.show(settings.avatarEnabled()?avatars.existing(settings.avatarFile()):null,settings.avatarEnabled());
        boolean hasAvatar=avatar.getVisibility()==VISIBLE,hasGreeting=settings.greetingEnabled()||hasAvatar;
        LinearLayout.LayoutParams gp=(LinearLayout.LayoutParams)greeting.getLayoutParams();int gap=hasAvatar&&settings.greetingEnabled()?px(8):0;
        if(gp.leftMargin!=gap){gp.leftMargin=gap;greeting.setLayoutParams(gp);}greetingRow.setVisibility(hasGreeting?VISIBLE:GONE);
        LinearLayout.LayoutParams gr=(LinearLayout.LayoutParams)greetingRow.getLayoutParams();int rowHeight=hasAvatar?px(28):px(22);
        if(gallery&&gr.height!=rowHeight){gr.height=rowHeight;greetingRow.setLayoutParams(gr);}
        if(!gallery){LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)intro.getLayoutParams();if(p.height!=rowHeight){p.height=rowHeight;intro.setLayoutParams(p);}}
        weatherRow.setVisibility(weatherAvailable&&weatherStore.enabled()?VISIBLE:GONE);
        if(gallery){
            LinearLayout.LayoutParams clockPosition=(LinearLayout.LayoutParams)clockHost.getLayoutParams();
            int labels=0;
            if(hasGreeting)labels+=(hasAvatar?28:22)+8;
            if(settings.showDate())labels+=22+(lunarDate.getVisibility()==VISIBLE?20:0)+8;
            if(weatherRow.getVisibility()==VISIBLE)labels+=26+8;
            // Preserve the compact Daily Movie composition and leave room before Dock/app title.
            int dial=px(galleryMovie?80:Math.max(80,Math.min(136,(int)Math.floor(applicationAreaTop-24-12-labels-(galleryQuote?66:0)))));
            int clockWidth=analog?dial:-1,clockHeight=analog?dial:px(galleryMovie?64:86);
            if(clockPosition.width!=clockWidth||clockPosition.height!=clockHeight){
                clockPosition.width=clockWidth;clockPosition.height=clockHeight;clockHost.setLayoutParams(clockPosition);
            }
            boolean previous=false;
            for(View item:new View[]{greetingRow,clockHost,dateColumn,weatherRow,quote}){
                LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)item.getLayoutParams();int spacing=previous&&item.getVisibility()==VISIBLE?px(item==quote?18:galleryMovie?4:8):0;
                if(p.topMargin!=spacing){p.topMargin=spacing;item.setLayoutParams(p);}if(item.getVisibility()==VISIBLE)previous=true;
            }
        }else{
            intro.setVisibility(hasGreeting||weatherRow.getVisibility()==VISIBLE?VISIBLE:GONE);
            timeRow.setVisibility(settings.showTime()||settings.showDate()?VISIBLE:GONE);divider.setVisibility(settings.showTime()&&settings.showDate()?VISIBLE:GONE);
            LinearLayout.LayoutParams wp=(LinearLayout.LayoutParams)weatherRow.getLayoutParams();int margin=hasGreeting?px(16):0;if(wp.leftMargin!=margin){wp.leftMargin=margin;weatherRow.setLayoutParams(wp);}
        }
        information.setVisibility(hasGreeting||weatherRow.getVisibility()==VISIBLE||settings.showTime()||settings.showDate()||quoteVisible||forecast!=null?VISIBLE:GONE);
        if(buttonIds.isEmpty())buttonIds.add("control");
        try{List<String> ids=HomeButtonStore.visibleIds(new HomeButtonStore(getContext()).read().ids);buttonIds.clear();buttonIds.addAll(ids);}catch(java.io.IOException error){DiagnosticLog.info("home.buttons.unavailable","keep existing view");}
        int count=buttonIds.size();
        FrameLayout.LayoutParams bounds=(FrameLayout.LayoutParams)buttons.getLayoutParams();bounds.width=px(Math.max(125.76f,35.52f+(count-1)*45.12f));bounds.leftMargin=0;bounds.rightMargin=px(RIGHT_BUTTON_MARGIN);bounds.gravity=Gravity.RIGHT|Gravity.TOP;buttons.setLayoutParams(bounds);
        for(int i=0;i<pills.size();i++){TextView pill=pills.get(i);boolean show=i<count;pill.setVisibility(show?VISIBLE:GONE);if(show){String id=buttonIds.get(i);if(!id.equals(pill.getTag())){pill.setTag(id);setPillIcon(pill,headerGlyph(id));pill.setContentDescription(HomeButtonStore.title(getContext(),id,chinese));}FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)pill.getLayoutParams();int margin=bounds.width-p.width-px((count-1-i)*45.12f);if(p.leftMargin!=margin){p.leftMargin=margin;pill.setLayoutParams(p);}}}
        buttons.setVisibility(count==0?GONE:VISIBLE);
        controlVisibility();syncClock();
    }
    void refreshFolderShortcut(){
        for(TextView pill:pills){
            Object id=pill.getTag();
            if(id instanceof String&&ShortcutFolder.bound((String)id)&&pill.getVisibility()==VISIBLE){
                String title=ShortcutFolder.title(getContext(),(String)id,chinese);
                if(!title.equals(pill.getContentDescription()))pill.setContentDescription(title);
            }
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);for(TextView pill:pills)SettingsFocusMotion.update(pill,focused&&(pill.isFocused()||pill.isActivated()));controlVisibility();}
    private final ViewTreeObserver.OnTouchModeChangeListener controlTouchMode=touch->controlVisibility();
    private String controlPreview;
    void previewControlVisibility(String value){controlPreview=value;controlVisibility();}
    void controlVisibility(){
        if(buttons==null)return;
        boolean expanded=!(controlPreview==null?settings.controlFocusOnly():"focus".equals(controlPreview));
        for(TextView pill:pills)if(pill.getVisibility()==VISIBLE){
            expanded|=pill.isActivated()||pill.isFocused()||pill.isSelected()||pill.isHovered();
            if("control".equals(pill.getTag()))expanded|=pill.isClickable()&&isInTouchMode();
        }
        boolean animate=UiMotion.enabled(this)&&hasWindowFocus()&&getWindowVisibility()==VISIBLE;
        float target=expanded?1f:0f;
        if(controlExpanded==expanded){
            if(controlAnimation!=null&&!animate)cancelControlAnimation();
            if(controlAnimation==null)drawControl(target);
            return;
        }
        controlExpanded=expanded;cancelControlAnimation();
        if(!animate){drawControl(target);return;}
        // Move the row as one group so fading buttons never overlap their neighbours.
        // A separate animator leaves each button's existing focus scale uninterrupted.
        ValueAnimator animation=ValueAnimator.ofFloat(controlProgress,target);controlAnimation=animation;
        animation.setDuration(Math.max(1,Math.round(180*Math.abs(target-controlProgress))));animation.setInterpolator(UiMotion.curve());
        animation.addUpdateListener(a->drawControl((float)a.getAnimatedValue()));
        animation.addListener(new AnimatorListenerAdapter(){@Override public void onAnimationEnd(Animator ended){if(controlAnimation==ended){controlAnimation=null;drawControl(target);}}});
        animation.start();
    }
    private void drawControl(float progress){
        controlProgress=progress;float offset=px(45.12f)*(1-progress);boolean moved=buttons.getTranslationX()!=offset;buttons.setTranslationX(offset);
        // Glass backgrounds sample screen coordinates and must follow the moving row.
        for(TextView pill:pills){pill.setAlpha("control".equals(pill.getTag())?progress:1f);if(moved&&pill.getVisibility()==VISIBLE)pill.invalidate();}
    }
    private void cancelControlAnimation(){ValueAnimator previous=controlAnimation;controlAnimation=null;if(previous!=null)previous.cancel();}
    void updateClock(boolean fixedGreeting){
        this.fixedGreeting=fixedGreeting;
        refreshClock(Calendar.getInstance());
        apply();
    }
    private boolean refreshClock(Calendar now){
        String automatic=DesktopSettingsStore.automaticGreeting(chinese,now.get(Calendar.HOUR_OF_DAY));String custom=settings.greetingText(fixedGreeting?tr("欢迎回家","Welcome home"):"");greeting.setText(custom.isEmpty()?automatic:custom);
        minuteFormat.setTimeZone(now.getTimeZone());secondFormat.setTimeZone(now.getTimeZone());updateTime(now);
        String day=now.get(Calendar.YEAR)+"-"+now.get(Calendar.MONTH)+"-"+now.get(Calendar.DAY_OF_MONTH)+":"+now.getTimeZone().getID();
        if(!day.equals(calendarDay)){calendarDay=day;date.setText(new SimpleDateFormat(chinese?"M月d日  EEEE":"EEEE, MMMM d",chinese?Locale.SIMPLIFIED_CHINESE:Locale.US).format(now.getTime()));}
        boolean hadLunar=lunarDate.length()>0;
        if(settings.showLunarDate()&&!day.equals(lunarDay)){lunarDay=day;lunarDate.setText(LunarDate.format(now));}
        return hadLunar!=(lunarDate.length()>0);
    }
    private void updateTime(Calendar now){String value=(settings.showSeconds()?secondFormat:minuteFormat).format(now.getTime());if(!value.contentEquals(clock.getText()))clock.setText(value);analogClock.time(now,settings.showSeconds(),value);}
    void clockActive(boolean active){clockActive=active;syncClock();}
    private boolean perSecond(){return settings.showTime()&&settings.showSeconds();}
    private boolean clockVisible(){android.os.PowerManager power=(android.os.PowerManager)getContext().getSystemService(Context.POWER_SERVICE);boolean interactive=power!=null&&(Build.VERSION.SDK_INT>=20?power.isInteractive():power.isScreenOn());return clockActive&&getWindowToken()!=null&&getWindowVisibility()==VISIBLE&&isShown()&&(settings.showTime()||settings.showDate()||settings.greetingEnabled())&&interactive;}
    private void syncClock(){removeCallbacks(clockTick);if(settings!=null&&clock!=null&&clockVisible()){Calendar now=Calendar.getInstance();if(refreshClock(now))apply();postDelayed(clockTick,nextTickDelayMs(now.getTimeInMillis(),perSecond()));}}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();getViewTreeObserver().addOnTouchModeChangeListener(controlTouchMode);controlVisibility();syncClock();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(clockTick);cancelControlAnimation();drawControl(controlExpanded?1f:0f);if(getViewTreeObserver().isAlive())getViewTreeObserver().removeOnTouchModeChangeListener(controlTouchMode);super.onDetachedFromWindow();}
    @Override protected void onVisibilityChanged(View changed,int visibility){super.onVisibilityChanged(changed,visibility);syncClock();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);controlVisibility();syncClock();}
    void weather(WeatherData data){
        weatherAvailable=data!=null;
        if(data==null){
            weather.setText("");weather.setCompoundDrawables(null,null,null,null);
        }else{
            WeatherIcon icon=new WeatherIcon(data.icon);icon.setBounds(0,0,px(18),px(18));
            weather.setCompoundDrawables(icon,null,null,null);
            weather.setText(String.format(Locale.ROOT,"%s  %s  %s",data.temperatureText(),data.description,data.city));
        }
        apply();
    }
}
