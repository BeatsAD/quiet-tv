package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

/** File appearance and remote navigation. FileToolsSheet owns selection and transfers. */
final class FileTransferPanel {
    private FileTransferPanel(){}

    enum Kind {
        FOLDER("文件夹",R.drawable.ic_transfer_folder),
        APK("应用安装包",R.drawable.ic_transfer_apk),
        IMAGE("图片",R.drawable.ic_transfer_image),
        VIDEO("视频",R.drawable.ic_transfer_video),
        FILE("文件",R.drawable.ic_transfer_file);

        final String label;
        final int icon;
        Kind(String label,int icon){this.label=label;this.icon=icon;}
    }

    static Kind kind(String name,boolean directory){
        if(directory)return Kind.FOLDER;
        if(FileTransferPolicy.apk(name))return Kind.APK;
        if(FileTransferPolicy.image(name))return Kind.IMAGE;
        return WallpaperImport.video(name,null)?Kind.VIDEO:Kind.FILE;
    }

    static final class Row extends LinearLayout {
        final View[] controls=new View[4];
        private final ManagementUi ui;
        private final SurfaceDrawable glass;
        private final Paint rule=new Paint();
        View file;

        Row(ManagementUi ui){
            super(ui);
            this.ui=ui;
            glass=new SurfaceDrawable(ui.unit);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(0,0,ui.px(15),ui.px(6));
            setClipChildren(false);
            setClipToPadding(false);
            glass.setCornerRadius(ui.px(12));
            rule.setColor(UiPalette.EDGE);
        }

        void wireFocus(Row previousRow,View first){
            View above=previousRow==null?first:previousRow.file;
            View previous=null;
            for(View action:controls){
                if(action==null)continue;
                action.setNextFocusDownId(action.getId());
                if(above!=null)action.setNextFocusUpId(above.getId());
                if(previous!=null){
                    previous.setNextFocusRightId(action.getId());
                    action.setNextFocusLeftId(previous.getId());
                }
                previous=action;
            }
            if(previous!=null)previous.setNextFocusRightId(previous.getId());
            file.setNextFocusLeftId(file.getId());
            if(previousRow!=null)for(View action:previousRow.controls){
                if(action!=null)action.setNextFocusDownId(file.getId());
            }
        }

        void trackFocus(View view){
            // Sibling focus transfer can bypass clearChildFocus() on this row.
            OnFocusChangeListener remember=view.getOnFocusChangeListener();
            view.setOnFocusChangeListener((v,focused)->{
                remember.onFocusChange(v,focused);
                invalidate();
            });
        }

        @Override public void requestChildFocus(View child,View focused){
            super.requestChildFocus(child,focused);
            invalidate();
        }

        @Override public void clearChildFocus(View child){
            super.clearChildFocus(child);
            invalidate();
        }

        @Override public void onWindowFocusChanged(boolean focused){
            super.onWindowFocusChanged(focused);
            invalidate();
        }

        @Override protected void dispatchDraw(Canvas canvas){
            View current=getFocusedChild();
            if(current!=null&&current.hasFocus()&&hasWindowFocus()){
                boolean fileFocused=current==file;
                glass.setColor(fileFocused?0x225a5b54:0x1953544e);
                glass.setStroke(Math.max(1,ui.px(fileFocused?1.1f:.75f)),fileFocused?0xedfffdf4:0x72fffdf4);
                glass.setBounds(0,0,getWidth(),getHeight()-getPaddingBottom());
                glass.draw(canvas);
            }else{
                int y=getHeight()-ui.px(3);
                canvas.drawRect(0,y,getWidth(),y+Math.max(1,ui.px(.5f)),rule);
            }
            super.dispatchDraw(canvas);
        }
    }
}
