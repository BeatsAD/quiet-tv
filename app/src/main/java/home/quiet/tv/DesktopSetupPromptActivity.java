package home.quiet.tv;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.widget.Button;

/** One-time first-launch prompt guiding non-default HOME users to desktop management. */
public final class DesktopSetupPromptActivity extends ManagementUi {
    private Sheet promptSheet;

    @Override boolean managementChrome(){return false;}
    @Override boolean unifiedSettings(){return true;}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        stage.setBackgroundColor(Color.TRANSPARENT);
        overridePendingTransition(0,0);
        if(!DesktopFirstSetup.shouldPromptOnHome(this)){finish();return;}
        promptSheet=new Sheet("设为默认桌面");
        promptSheet.settingsLayout("关闭",this::dismissAndClose);
        promptSheet.text("当前尚未将 Quiet TV 设为默认桌面。前往桌面管理可设置默认桌面、开启桌面锁定或桌面守护。");
        promptSheet.settingsActions(true);
        promptSheet.action("暂不设置",this::dismissAndClose);
        Button open=promptSheet.action("前往桌面管理",this::openDesktopManagement);
        promptSheet.prompt(true);
        promptSheet.dialog.setOnDismissListener(dialog->{
            DesktopFirstSetup.dismissHomePrompt(this);
            finish();
        });
        promptSheet.show(open);
    }

    private void dismissAndClose(){
        DesktopFirstSetup.dismissHomePrompt(this);
        finish();
    }

    private void openDesktopManagement(){
        DesktopFirstSetup.dismissHomePrompt(this);
        Intent intent=new Intent(this,AppManagementActivity.class)
                .putExtra("management-page",SettingsPages.GENERAL)
                .putExtra(AppManagementActivity.OPEN_DESKTOP_GUARD,true);
        int net=getIntent().getIntExtra("home-network-icon",0);
        if(net!=0)intent.putExtra("home-network-icon",net);
        startActivity(intent);
        finish();
    }

    @Override void drawSheetBackdrop(Canvas canvas){
        Bitmap wallpaper=entryBackdrop();
        if(wallpaper==null)canvas.drawColor(0xff202124);
        else canvas.drawBitmap(wallpaper,null,new Rect(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels),new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    @Override public void finish(){
        super.finish();
        overridePendingTransition(0,0);
    }

    @Override protected void onDestroy(){
        if(promptSheet!=null){
            promptSheet.dialog.setOnDismissListener(null);
            promptSheet.dialog.dismiss();
        }
        super.onDestroy();
    }
}
