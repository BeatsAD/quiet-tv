package home.quiet.tv;

import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Weather summaries and entry points for the location and service settings. */
final class DesktopWeatherPanel {
    final ScrollView view;
    final LinearLayout body;
    private final AppManagementActivity ui;
    private final WeatherStore store;
    private final WeatherController controller;
    private final WeatherSettingsSheet editor;
    private final DesktopSettingsRow city,service;
    private boolean active;
    DesktopWeatherPanel(AppManagementActivity ui){
        this.ui=ui;store=new WeatherStore(ui);controller=new WeatherController(ui,ui.chinese(),(data,message,loading)->render(data,loading));editor=new WeatherSettingsSheet(ui,controller::settingsChanged,()->{if(active)controller.resume();});view=ui.settingsScroll();view.setFocusable(false);view.setVerticalScrollBarEnabled(false);body=ui.column();view.addView(body);body.addView(ui.section(tr("天气","Weather")));
        LinearLayout group=ui.group();body.addView(group);
        city=ui.setting(tr("天气位置","Weather location"),"pin","city");city.tail("arrow");city.setOnClickListener(v->{controller.pause();editor.showLocation();});ui.addSetting(group,city);
        service=ui.setting(tr("来源与服务","Sources and services"),"weather","provider");service.tail("arrow");service.setOnClickListener(v->{controller.pause();editor.showSources();});ui.addSetting(group,service);
        render(store.cached(ui.chinese()),false);
    }
    private String tr(String zh,String en){return ui.tr(zh,en);}
    DesktopSettingsRow firstRow(){return city;}
    DesktopSettingsRow[] rows(){return new DesktopSettingsRow[]{city,service};}
    void resume(){active=true;editor.resume();if(!editor.isOpen())controller.resume();}
    void pause(){active=false;editor.pause();controller.pause();}
    void destroy(){editor.destroy();controller.destroy();}
    void settingsChanged(){controller.settingsChanged();editor.settingsChanged();}
    void permissionResult(int code){editor.permissionResult(code);}
    void save(Bundle state){editor.save(state);}
    void restore(Bundle state){editor.restore(state);}
    private void render(WeatherData data,boolean loading){
        WeatherData cached=data!=null?data:store.cached(ui.chinese());String name=store.automatic()?(cached==null?"":cached.city):store.city();
        city.value((store.automatic()?tr("自动定位","Automatic"):tr("手动选择","Manual"))+(name.isEmpty()?"":"  "+name));
        String provider="auto".equals(store.provider())?tr("自动切换","Automatic fallback"):WeatherClient.providerName(store.provider());
        service.value(provider+"  "+WeatherSettingsSheet.updateLabel(ui,store.enabled(),data,loading,controller.errorMessage()));
    }
}
