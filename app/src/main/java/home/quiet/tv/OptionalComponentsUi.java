package home.quiet.tv;

import android.view.*;
import android.widget.*;
import home.quiet.components.ComponentRepository;
import static home.quiet.components.ComponentManifest.WEATHER_STATIC;
import org.json.JSONObject;

/** Uses the existing native settings rows and sheets; actions are always explicit. */
final class OptionalComponentsUi {
    private static final String OFFER="下载静态天气壁纸？",OFFER_EN="Download static weather wallpapers?";
    private static final String DESCRIPTION="动态天气壁纸暂不可用。下载后，壁纸会随当地天气和昼夜自动切换。";
    private static final String DESCRIPTION_EN="Dynamic weather is unavailable. Wallpapers will follow local weather and the time of day.";

    static void missing(AppManagementActivity ui){
        String id=WeatherWallpaperMode.downloadId(ui);
        if(!WEATHER_STATIC.equals(id)){show(ui,id);return;}
        offerStatic(ui);
    }

    private static void offerStatic(AppManagementActivity ui){
        String id=WEATHER_STATIC;
        ComponentRepository repository=ComponentRepository.get(ui);
        ManagementUi.Sheet sheet=ui.new Sheet(ui.tr(OFFER,OFFER_EN));
        sheet.confirmationLayout(sheet.dialog::dismiss);sheet.settingsActions(true);
        TextView message=ui.muted("",16);
        sheet.body.addView(message);
        ProgressBar progress=new ProgressBar(ui,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        sheet.body.addView(progress,new LinearLayout.LayoutParams(-1,ui.px(10)));
        Button cancel=sheet.action(ui.tr("暂不下载","Not now"),sheet.dialog::dismiss);
        Button action=sheet.action(ui.tr("下载并使用","Download and use"),()->{
            try{
                if(WeatherComponentActions.pending()){
                    WeatherComponentActions.cancel(ui,id);
                    sheet.dialog.dismiss();
                }else WeatherComponentActions.downloadAndUse(ui);
            }catch(java.io.IOException error){ui.message(error.getMessage());}
        });
        ComponentRepository.Listener listener=()->{
            JSONObject state=repository.state(id);
            if(state.optBoolean("ready")){
                sheet.body.post(sheet.dialog::dismiss);
                return;
            }
            boolean running=WeatherComponentActions.pending()&&WeatherComponentActions.busy(state);
            long total=state.optLong("totalBytes"),done=state.optLong("downloadedBytes");
            int percent=total>0?(int)(100*done/total):0;
            sheet.heading.setText(running?ui.tr("正在下载静态天气壁纸","Downloading static weather wallpapers"):ui.tr(OFFER,OFFER_EN));
            String status="verifying".equals(state.optString("state"))?ui.tr("正在校验","Verifying"):total>0?percent+"%":"";
            message.setText(running?ui.tr("下载完成后自动使用","Applies when downloaded")+"  "+status:
                "failed".equals(state.optString("state"))?detail(ui,id,state):ui.tr(DESCRIPTION,DESCRIPTION_EN));
            progress.setVisibility(running?View.VISIBLE:View.GONE);
            OperationFeedback.loading(message,running);
            progress.setIndeterminate(total<=0||!"downloading".equals(state.optString("state")));
            progress.setProgress(percent);
            cancel.setVisibility(running?View.GONE:View.VISIBLE);
            action.setText(running?ui.tr("取消下载","Cancel download"):ui.tr("下载并使用","Download and use"));
        };
        sheet.dialog.setOnDismissListener(d->repository.remove(listener));
        repository.observe(listener);
        sheet.show(action);
    }

    // A runtime renderer failure can happen on HOME, outside the settings activity.
    static void offerAfterFailure(android.app.Activity activity,boolean chinese){
        if(activity.isFinishing()||UiCompat.destroyed(activity)||WeatherComponentActions.pending())return;
        ComponentRepository repository=ComponentRepository.get(activity);
        KeyFeedback.Alert dialog=new KeyFeedback.Alert(activity);
        dialog.setTitle(chinese?OFFER:OFFER_EN);
        dialog.setMessage(chinese?DESCRIPTION:DESCRIPTION_EN);
        dialog.setButton(android.app.AlertDialog.BUTTON_NEGATIVE,chinese?"暂不下载":"Not now",(d,i)->d.dismiss());
        dialog.setButton(android.app.AlertDialog.BUTTON_POSITIVE,chinese?"下载并使用":"Download and use",(d,i)->{});
        dialog.show();
        Button action=dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
        action.setOnClickListener(v->{
            try{
                if(WeatherComponentActions.pending()){
                    WeatherComponentActions.cancel(activity,WEATHER_STATIC);
                    dialog.dismiss();
                }else WeatherComponentActions.downloadAndUse(activity);
            }catch(java.io.IOException error){dialog.setMessage(error.getMessage());}
        });
        ComponentRepository.Listener listener=()->{
            JSONObject state=repository.state(WEATHER_STATIC);
            if(state.optBoolean("ready")){dialog.dismiss();return;}
            boolean running=WeatherComponentActions.pending()&&WeatherComponentActions.busy(state);
            long total=state.optLong("totalBytes");
            String percent=total>0?"  "+100*state.optLong("downloadedBytes")/total+"%":"";
            TextView message=dialog.findViewById(android.R.id.message);
            if(message!=null)OperationFeedback.loading(message,running);
            dialog.setTitle(running?(chinese?"正在下载静态天气壁纸":"Downloading static weather wallpapers"):(chinese?OFFER:OFFER_EN));
            dialog.setMessage(running?(chinese?"下载完成后自动使用":"Applies when downloaded")+percent:
                "failed".equals(state.optString("state"))?state.optString("message"):(chinese?DESCRIPTION:DESCRIPTION_EN));
            action.setText(running?(chinese?"取消下载":"Cancel download"):(chinese?"下载并使用":"Download and use"));
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setVisibility(running?View.GONE:View.VISIBLE);
        };
        dialog.setOnDismissListener(d->repository.remove(listener));
        repository.observe(listener);
    }
    static String title(ManagementUi ui,String id){
        if(WEATHER_STATIC.equals(id))return ui.tr("静态天气壁纸组件","Static weather wallpaper component");
        return "weather".equals(id)?ui.tr("动态天气壁纸组件","Dynamic weather wallpaper component"):"Tailscale 组网";
    }
    static String label(JSONObject s){
        if(s.optString("state").equals("removing"))return "正在卸载";if(s.optString("state").equals("remove_failed"))return "卸载未完成";
        if(!s.optBoolean("supported"))return s.optString("reason");
        if(s.optBoolean("updatePending"))return "重启应用后生效";
        switch(s.optString("state")){case "checking":return "读取组件信息";case "downloading":return "正在下载";case "verifying":return "正在校验";case "ready":return s.optBoolean("updateAvailable")?"有可用更新":"已下载";case "failed":return "下载未完成";case "cancelled":return "已取消";default:return s.optString("message").isEmpty()?"未下载":"下载未完成";}
    }
    static String weatherLabel(ManagementUi ui,JSONObject state,boolean selected){
        if(!selected||!state.optBoolean("ready")||WeatherComponentActions.busy(state))return label(state);
        String active=ui.tr("使用中","In use");
        return "ready".equals(state.optString("state"))&&!state.optBoolean("updateAvailable")&&!state.optBoolean("updatePending")
            ?active:active+"  "+label(state);
    }
    static String detail(ManagementUi ui,String id,JSONObject s){
        if(s.optString("state").equals("removing")||s.optString("state").equals("remove_failed"))return s.optString("message");
        if(!s.optBoolean("supported")||s.optBoolean("updatePending"))return "";
        String status=s.optString("state"),message=s.optString("message"),error=message.toLowerCase(java.util.Locale.ROOT);
        if(java.util.Arrays.asList("checking","downloading","verifying").contains(status))return message.contains("切换")||message.contains("重试")||message.contains("继续")?message:"";
        if(error.contains("timeout")||error.contains("timed out")||error.contains("failed to connect"))return ui.tr("网络连接超时，请稍后重试","The connection timed out. Please try again.");
        if(error.contains("unable to resolve")||error.contains("unknownhost"))return ui.tr("无法连接下载服务，请检查网络","Cannot reach the download service. Check your connection.");
        if(error.contains("ssl")||error.contains("certificate")||error.contains("trust anchor"))return ui.tr("无法建立安全连接，请检查电视时间和网络","Cannot establish a secure connection. Check the TV clock and network.");
        if(!message.isEmpty()&&!status.equals("cancelled"))return message.matches("(?s).*[\\u4e00-\\u9fff].*")?message:ui.tr("下载失败，请检查网络后重试","Download failed. Check your connection and try again.");
        if(ComponentRepository.isWeather(id)&&s.optBoolean("ready"))return "";
        return ComponentRepository.isWeather(id)?ui.tr("下载完成后可在此应用天气壁纸","Apply the weather wallpaper here after downloading."):ui.tr("组件就绪后继续登录与绑定","Sign in and bind after downloading.");
    }
    static ManagementUi.Sheet show(AppManagementActivity ui,String id){
        android.view.View origin=ui.getCurrentFocus();ComponentRepository repository=ComponentRepository.get(ui);boolean weather=ComponentRepository.isWeather(id),staticWeather=WEATHER_STATIC.equals(id);
        String title=title(ui,id);
        ManagementUi.Sheet sheet=ui.new Sheet(title);Button close=sheet.settingsLayout(ui.tr("关闭","Close"),sheet.dialog::dismiss);sheet.settingsActions(true);
        sheet.body.setPadding(0,ui.px(14.4f),0,0);
        TextView state=ui.label("",16),message=ui.muted("",13);state.setTag("component-state");message.setTag("component-message");message.setLineSpacing(ui.px(4),1);
        sheet.body.addView(state,new LinearLayout.LayoutParams(-2,-2));
        ui.gap(sheet.body,8);sheet.body.addView(message);
        if(weather){
            ui.gap(sheet.body,12);
            TextView notice=ui.muted(staticWeather
                ?ui.tr("纯天空壁纸随当地天气和昼夜渐变。","Sky wallpapers follow local weather and daylight.")
                :ui.tr("需要 Android 5.0 及以上和 OpenGL ES 3.0。","Requires Android 5.0 or later and OpenGL ES 3.0."),13);
            notice.setTag("component-requirements");notice.setLineSpacing(ui.px(4),1);sheet.body.addView(notice);
        }
        TextView checked=ui.muted("",12);
        checked.setTag("component-silent-check");checked.setVisibility(View.GONE);sheet.body.addView(checked);
        ProgressBar progress=new ProgressBar(ui,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setTag("component-progress");LinearLayout.LayoutParams progressSize=new LinearLayout.LayoutParams(-1,ui.px(5));progressSize.topMargin=ui.px(14);sheet.body.addView(progress,progressSize);
        Button use=sheet.action(weather?ui.tr("卸载","Uninstall"):ui.tr("继续组网设置","Continue remote setup"),()->{
            if("weather".equals(id)&&offerOnDownloadFailure(ui,repository.state(id))){
                sheet.dialog.dismiss();offerStatic(ui);return;
            }
            if(weather){confirmUninstall(ui,id);return;}
            sheet.dialog.dismiss();
            if(android.os.Build.VERSION.SDK_INT>=26)TvRemoteController.show(ui);
        });
        Button action=sheet.action("",()->{try{JSONObject s=repository.state(id);String status=s.optString("state");if(java.util.Arrays.asList("checking","downloading","verifying").contains(status))WeatherComponentActions.cancel(ui,id);else repository.start(id);}catch(java.io.IOException e){ui.message(e.getMessage());}});
        Button apply=sheet.action(staticWeather?ui.tr("应用静态天气","Use static"):ui.tr("应用动态天气","Use dynamic"),()->{
            try{
                WallpaperStore.get(ui).applyWeatherComponent(id);
                sheet.dialog.dismiss();
                PhoneSettingsSession.get(ui).configurationChanged();
                ui.refreshBackdrop();
                ui.success(ui.tr("天气壁纸已应用","Weather wallpaper applied"));
            }catch(java.io.IOException error){ui.message(error.getMessage());}
        });
        apply.setTag("component-apply");
        sheet.prompt(true);
        // Reserve all three actions even while Apply is hidden during a download.
        if(weather)sheet.contentWidth(ui.chinese()?400:448,448);
        for(Button button:new Button[]{use,action,apply}){
            if(weather)button.setSingleLine(true);
            button.setId(androidx.core.view.ViewCompat.generateViewId());
            button.setNextFocusUpId(close.getId());button.setNextFocusDownId(button.getId());
        }
        use.setTag(weather?"component-uninstall":"component-return");action.setTag("component-action");action.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,999,UiPalette.SELECTED,false,UiPalette.EDGE));
        use.setNextFocusLeftId(use.getId());
        apply.setNextFocusLeftId(action.getId());apply.setNextFocusRightId(apply.getId());
        ComponentRepository.Listener listener=()->{
            JSONObject s=repository.state(id);boolean busy=java.util.Arrays.asList("checking","downloading","verifying").contains(s.optString("state"));long total=s.optLong("totalBytes"),done=s.optLong("downloadedBytes");
            boolean selected=weather&&WallpaperStore.get(ui).weatherEnabled()&&id.equals(WeatherWallpaperMode.selected(ui));
            state.setText(weatherLabel(ui,s,selected)+(s.optBoolean("ready")&&!s.optString("version").isEmpty()?"  "+s.optString("version"):"")+(busy&&total>0?"  "+android.text.format.Formatter.formatShortFileSize(ui,done)+" / "+android.text.format.Formatter.formatShortFileSize(ui,total):""));
            OperationFeedback.status(state,busy||s.optString("state").equals("removing")?OperationFeedback.Kind.PROGRESS:s.optBoolean("ready")?OperationFeedback.Kind.SUCCESS:s.optString("state").equals("failed")||s.optString("state").equals("remove_failed")?OperationFeedback.Kind.ERROR:OperationFeedback.Kind.INFO);message.setText(detail(ui,id,s));message.setVisibility(message.length()==0?View.GONE:View.VISIBLE);
            if(staticWeather){
                long last=s.optLong("silentCheckedAt");
                String failure=s.optString("silentMessage");
                String check=last==0?"":ui.tr("最近检查 ","Last checked ")+android.text.format.DateUtils.formatDateTime(ui,last,
                    android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME);
                if(!failure.isEmpty())check+=(check.isEmpty()?"":"\n")+failure;
                checked.setText(check);checked.setVisibility(check.isEmpty()?View.GONE:View.VISIBLE);
            }
            boolean removing=s.optString("state").equals("removing");progress.setVisibility(busy||removing?android.view.View.VISIBLE:android.view.View.GONE);progress.setIndeterminate(total<=0||!"downloading".equals(s.optString("state")));if(total>0)progress.setProgress((int)(100*done/total));
            boolean retry=s.optString("state").equals("failed")||s.optString("state").equals("cancelled")||s.optString("state").equals("missing")&&!s.optString("message").isEmpty();
            action.setEnabled(s.optBoolean("supported")&&!removing&&!s.optString("state").equals("remove_failed"));action.setText(busy?ui.tr("取消下载","Cancel download"):s.optBoolean("updateAvailable")?ui.tr("更新天气资源","Update weather"):s.optBoolean("ready")?ui.tr("检查更新","Check for updates"):retry?ui.tr("重试下载","Retry download"):weather?ui.tr("下载天气资源","Download weather"):ui.tr("下载组网组件","Download component"));
            boolean fallback="weather".equals(id)&&offerOnDownloadFailure(ui,s);
            if(weather)use.setText(fallback?ui.tr("静态天气壁纸","Static weather"):ui.tr("卸载","Uninstall"));
            use.setEnabled(weather?fallback||s.optBoolean("canUninstall")&&!busy&&!removing:s.optBoolean("ready")&&!s.optBoolean("updatePending"));
            boolean canApply=weather&&!selected&&!busy&&action.isEnabled()&&WeatherWallpaperMode.available(ui,id);
            boolean moveFocus=(apply.hasFocus()&&!canApply)||(use.hasFocus()&&!use.isEnabled());
            apply.setVisibility(canApply?View.VISIBLE:View.GONE);
            use.setNextFocusRightId(action.isEnabled()?action.getId():close.getId());
            action.setNextFocusLeftId(use.isEnabled()?use.getId():action.getId());
            action.setNextFocusRightId(canApply?apply.getId():action.getId());
            close.setNextFocusDownId(canApply?apply.getId():action.isEnabled()?action.getId():use.isEnabled()?use.getId():close.getId());
            if(moveFocus)(action.isEnabled()?action:close).requestFocus();
        };
        Runnable changed=listener::changed;
        if(weather)PhoneSettingsSession.get(ui).observeConfiguration(changed);
        sheet.dialog.setOnDismissListener(d->{
            repository.remove(listener);
            if(weather)PhoneSettingsSession.get(ui).forgetConfiguration(changed);
            if(!ui.isFinishing()&&!UiCompat.destroyed(ui)){
                View returned=origin!=null&&origin.isShown()?origin:weather?ui.stage.findViewWithTag("appearance-wall-mode"):null;
                if(returned!=null&&returned.isShown())returned.requestFocusFromTouch();
            }
        });
        repository.add(listener);
        sheet.show(apply.getVisibility()==View.VISIBLE?apply:action.isEnabled()?action:use.isEnabled()?use:close);
        return sheet;
    }
    private static boolean offerOnDownloadFailure(AppManagementActivity ui,JSONObject state){
        return "failed".equals(state.optString("state"))&&!state.optBoolean("ready")
            &&!state.optBoolean("canUninstall")&&!WeatherWallpaperMode.staticReady(ui);
    }

    private static void confirmUninstall(AppManagementActivity ui,String id){
        ManagementUi.Sheet confirm=ui.new Sheet(ui.tr("卸载天气资源？","Uninstall weather resources?"));
        confirm.confirmationLayout(confirm.dialog::dismiss);confirm.settingsActions(true);
        confirm.body.addView(ui.label(ui.tr("移除这套天气资源。当前背景需要这套资源时会自动切换，天气设置保留。","Remove this weather pack. The background switches automatically if it needs this pack. Weather settings are retained."),16));
        Button cancel=confirm.action(ui.tr("取消","Cancel"),confirm.dialog::dismiss);
        confirm.action(ui.tr("卸载","Uninstall"),()->{try{WeatherComponentActions.uninstall(ui,id);confirm.dialog.dismiss();}catch(java.io.IOException error){ui.message(error.getMessage());}});
        confirm.show(cancel);
    }

}
