package home.quiet.tv;

import android.view.Gravity;
import android.widget.TextView;

/** A release-channel badge shared by the settings row and updater dialogs. */
final class UpdateVersionLabel {
    static TextView badge(ManagementUi ui,String channel,float size){
        TextView view=ui.label(UpdatePanel.channel(channel),12);
        QuickControlPreviewView.type(view,size,size+7,ui.unit,UiPalette.TEXT);
        QuickControlPreviewView.weight(view,500);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(ui.px(5.5f),0,ui.px(5.5f),0);
        tint(ui,view,channel,false);
        return view;
    }

    static void tint(ManagementUi ui,TextView view,String channel,boolean focused){
        boolean stable="stable".equals(channel),experimental="experimental".equals(channel);
        int background=stable?(focused?0x19318554:0x226dd098):experimental?(focused?0x1fb96822:0x26c18549):focused?0x10182838:0x17ffffff;
        int edge=stable?(focused?0x45318554:0x5588cb9f):experimental?(focused?0x4fa66138:0x5cd99e65):focused?0x30182838:0x48ffffff;
        int text=stable?(focused?0xff28533b:0xffd3efe0):experimental?(focused?0xff744619:0xffffdfbb):focused?0xff363e46:0xffeef0f4;
        view.setTextColor(text);
        view.setBackgroundDrawable(ui.surface(background,background,edge,4.5f));
    }

    private UpdateVersionLabel(){}
}
