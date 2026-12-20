package home.quiet.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.widget.*;
import android.view.View;
import home.quiet.components.MediaPacks;
import java.io.*;

final class DesktopMedia {
    static final String[] IDS={"holiday","rest","previews","ambience"};
    static String title(ManagementUi ui,String id){
        if("holiday".equals(id))return ui.tr("节日祝福素材","Holiday artwork");
        if("rest".equals(id))return ui.tr("儿童休息背景","Rest backgrounds");
        if("previews".equals(id))return ui.tr("屏保预览图","Screensaver previews");
        return ui.tr("天气音效","Weather sounds");
    }

    static Bitmap communityCode()throws IOException{
        try{return QrCodeView.encode("https://qm.qq.com/q/LlOU3qliEO",512,4);}
        catch(com.google.zxing.WriterException e){throw new IOException(e);}
    }

    static InputStream image(Context context,String path)throws IOException{
        if(path.equals("phone-settings/assets/qq-group.png")){
            Bitmap qr=communityCode();
            try{
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                if(!qr.compress(Bitmap.CompressFormat.PNG,100,bytes))throw new IOException();
                return new ByteArrayInputStream(bytes.toByteArray());
            }finally{qr.recycle();}
        }
        if(path.startsWith("phone-settings/assets/holiday-")||path.startsWith("child-rest/")){
            String id=path.startsWith("child-rest/")?"rest":"holiday";
            return MediaPacks.get(context).image(id,path.substring(path.lastIndexOf('/')+1));
        }
        return context.getAssets().open(path);
    }

    static void use(Context context,String id){MediaPacks.get(context).use(id);}
    static String size(long bytes){
        return bytes<1000000?Math.round(bytes/1000f)+" KB":String.format(java.util.Locale.US,"%.2f MB",bytes/1000000d);
    }
    static class Thumbnail extends ImageView {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final ManagementUi ui;
        private boolean failed;
        Thumbnail(ManagementUi ui){
            super(ui);this.ui=ui;
            paint.setColor(UiPalette.SECONDARY);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            paint.setTextSize(ui.px(11));
        }
        void failed(boolean value){failed=value;invalidate();}
        @Override protected void onDraw(android.graphics.Canvas canvas){
            super.onDraw(canvas);
            if(getDrawable()==null)canvas.drawText(failed?ui.tr("暂不可用","Unavailable"):ui.tr("加载中…","Loading…"),
                getWidth()/2f,(getHeight()-paint.ascent()-paint.descent())/2,paint);
        }
    }
    static Button notice(ManagementUi ui,String id){
        MediaPacks packs=MediaPacks.get(ui);
        Button row=ui.button("",()->show(ui,id,true));
        row.setSingleLine(true);
        row.setVisibility(View.GONE);
        if(!packs.supported(id))return row;
        Runnable refresh=()->{
            row.setVisibility(packs.ready(id)?View.GONE:View.VISIBLE);
            if(packs.ready(id))return;
            String state=packs.state(id);
            String text="failed".equals(state)?ui.tr("未完成，重试或手机导入","Retry or import by phone"):
                "missing".equals(state)?ui.tr("下载","Download"):packs.label(id);
            row.setText(title(ui,id)+"  "+text);
        };
        row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View view){packs.observe(refresh);}
            public void onViewDetachedFromWindow(View view){packs.remove(refresh);}
        });
        return row;
    }
    static void show(ManagementUi ui,String id,boolean inline){
        MediaPacks media=MediaPacks.get(ui);
        if(inline&&media.ready(id))return;
        ManagementUi.Sheet sheet=ui.new Sheet(title(ui,id));
        sheet.confirmationLayout(sheet.dialog::dismiss);sheet.settingsActions(true);
        TextView status=ui.label("",16);
        sheet.body.addView(status);
        TextView hint=ui.muted(ui.tr("下载后可离线使用。","Available offline after download."),13);
        sheet.body.addView(hint);
        boolean[] confirm={false};
        Button close=sheet.action(ui.tr("关闭","Close"),()->{
            try{media.action(id,"later");}catch(IOException e){ui.message(e.getMessage());}
            sheet.dialog.dismiss();
        });
        Button phone=sheet.action(ui.tr("手机导入","Phone import"),()->hint.setText(ui.tr(
            "手机扫码设置 → 更新与帮助 → 在线素材 → "+title(ui,id)+" → 从手机导入，选择对应的 ZIP 文件。",
            "On your phone, open Updates and Help → Online media → "+title(ui,id)+" and import the matching ZIP.")));
        Button action=sheet.action(ui.tr("下载","Download"),()->{});
        action.setOnClickListener(view->{
            try{
                boolean installed=media.ready(id);
                if(inline&&installed){sheet.dialog.dismiss();return;}
                if(installed&&!confirm[0]){
                    confirm[0]=true;
                    status.setText(ui.tr("移除后需重新下载，设置会保留。","Settings are kept. Download again to restore."));
                    action.setText(ui.tr("确认移除","Confirm removal"));
                    return;
                }
                String state=media.state(id);
                boolean cancel="downloading".equals(state)||"queued".equals(state);
                media.action(id,installed?"remove":cancel?"cancel":"start");
                confirm[0]=false;
            }catch(IOException e){ui.message(e.getMessage());}
        });
        Runnable listener=()->{
            if(inline&&media.ready(id)){sheet.dialog.dismiss();return;}
            String state=media.state(id);
            boolean failed="failed".equals(state),cancel="downloading".equals(state)||"queued".equals(state);
            if(confirm[0]&&"ready".equals(state))return;
            confirm[0]=false;
            status.setText(media.label(id)+"  "+size(media.size(id)));
            close.setText(failed?ui.tr("稍后再试","Later"):ui.tr("关闭","Close"));
            phone.setVisibility(failed||"missing".equals(state)?View.VISIBLE:View.GONE);
            action.setEnabled(!state.equals("checking")&&!state.equals("importing")&&!state.equals("updating"));
            action.setText(media.ready(id)?ui.tr("移除素材","Remove"):cancel?ui.tr("取消下载","Cancel download"):
                failed?ui.tr("重新下载","Retry"):ui.tr("下载","Download"));
        };
        sheet.dialog.setOnDismissListener(d->media.remove(listener));
        sheet.show(action);
        media.observe(listener);
        if(!action.isEnabled())close.requestFocus();
    }
}
