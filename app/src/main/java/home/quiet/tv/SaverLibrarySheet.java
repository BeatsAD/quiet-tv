package home.quiet.tv;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** Inline artwork picker. Focus changes the preview, only OK can start a download or save a selection. */
final class SaverLibrarySheet extends LinearLayout {
    private final ManagementUi ui;
    private final SaverLibrary repository;
    private final Runnable preview,rewired,applied,listener=this::refresh;
    private final LinearLayout grid;
    private final Button reload;
    private final TextView status;
    private final Map<String,Tile> tiles=new LinkedHashMap<>();
    private JSONObject state=new JSONObject();
    private String focused="",pending="",token="";
    private boolean writing;
    private int generation;

    SaverLibrarySheet(ManagementUi ui,Runnable preview,Runnable rewired,Runnable applied){
        super(ui);
        this.ui=ui;this.preview=preview;this.rewired=rewired;this.applied=applied;
        repository=SaverLibrary.get(ui);
        setOrientation(VERTICAL);setVisibility(GONE);
        setPadding(ui.px(10),ui.px(3),ui.px(10),ui.px(10));
        setBackgroundDrawable(ui.surface(0x1f000000,0x1f000000,0,15));
        LinearLayout heading=ui.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(ui.label(tr("节日祝福","Holiday greetings"),13),new LayoutParams(0,-2,1));
        reload=ui.button(tr("刷新","Refresh"),()->repository.refresh(true));
        reload.setTag("saver-art-refresh");
        reload.setFocusableInTouchMode(true);
        heading.addView(reload,new LayoutParams(-2,ui.px(32)));
        addView(heading,new LayoutParams(-1,ui.px(40)));
        addView(DesktopMedia.notice(ui,"previews"),new LayoutParams(-1,ui.px(34)));
        status=ui.muted("",11);
        addView(status,new LayoutParams(-1,-2));
        grid=ui.column();grid.setClipChildren(false);
        addView(grid,new LayoutParams(-1,-2));
    }
    private String tr(String zh,String en){return ui.tr(zh,en);}
    String focusedId(){return focused;}
    String pendingUpdateId(){
        Tile tile=tiles.get(focused);
        return tile!=null&&tile.item!=null&&tile.item.optBoolean("update")?focused:"";
    }
    boolean opened(){return getVisibility()==VISIBLE;}
    void open(String id){
        DesktopMedia.use(ui,"previews");
        focused=id;
        setVisibility(VISIBLE);
        home.quiet.components.MediaPacks.get(ui).observe(mediaChanged);
        repository.observe(listener);
        refresh();
        if(!hasFocus())focusCard();
    }
    void close(){
        if(!opened())return;
        generation++;
        home.quiet.components.MediaPacks.get(ui).remove(mediaChanged);
        repository.forget(listener);
        // Never cancel a phone transfer, even one for the same artwork.
        if(!token.isEmpty())try{repository.action("cancel",token);}catch(IOException finished){/* Already completed. */}
        token=pending=focused="";writing=false;
        setVisibility(GONE);
        grid.removeAllViews();tiles.clear();state=new JSONObject();
    }
    private void focusCard(){
        Tile tile=tiles.get(focused);
        if(tile==null&&!tiles.isEmpty())tile=tiles.values().iterator().next();
        View target=tile==null?reload:tile.card;
        target.requestFocusFromTouch();
        target.post(()->{
            if(!target.hasFocus()||!target.isShown())return;
            android.graphics.Rect bounds=new android.graphics.Rect();
            target.getDrawingRect(bounds);target.requestRectangleOnScreen(bounds,false);
        });
    }
    private String summary(JSONObject item){
        String id=item.optString("id");
        if(id.equals(state.optString("busy")))return tr("下载中 ","Downloading ")+state.optInt("percent")+"%";
        boolean active=id.equals(state.optString("selected"));
        if(active&&!item.optBoolean("ready"))return tr("需重新下载","Download again");
        if(item.optBoolean("update"))return active?tr("使用中  有更新","Active  Update"):tr("有更新","Update");
        if(active)return tr("使用中","Active");
        if(item.optBoolean("ready"))return tr("已下载","Downloaded");
        int bytes=item.optInt("bytes");
        return bytes>=1000000?String.format(Locale.ROOT,"%.1f MB",bytes/1000000f):Math.round(bytes/1000f)+" KB";
    }
    String hint(){
        if(writing)return tr("正在保存","Saving");
        if(!token.isEmpty())return tr("下载中 ","Downloading ")+state.optInt("percent")+tr("%  返回取消","%  Back to cancel");
        if(reload.hasFocus())return tr("确定刷新  返回取消","OK to refresh  Back to cancel");
        Tile tile=tiles.get(focused);
        if(tile==null)return tr("返回取消","Back to cancel");
        if(tile.item.optBoolean("update"))return tr("确定更新并使用  长按管理  返回取消","OK to update and apply  Hold to manage  Back to cancel");
        if(tile.item.optBoolean("ready"))return tr("确定使用  长按管理  返回取消","OK to apply  Hold to manage  Back to cancel");
        if(focused.equals(state.optString("selected")))return tr("本地作品缺失  确定重新下载  返回取消","Missing artwork  OK to download again  Back to cancel");
        return tr("确定下载并使用  返回取消","OK to download and apply  Back to cancel");
    }
    private void refresh(){
        if(!opened())return;
        JSONObject next;
        try{next=repository.state(ui.chinese()).getJSONObject("saverLibrary");}
        catch(JSONException error){status.setText(tr("屏保目录暂不可用","Library unavailable"));status.setVisibility(VISIBLE);return;}
        JSONArray items=next.optJSONArray("items");
        boolean rebuild=state.optInt("revision")!=next.optInt("revision")||items.length()!=tiles.size();
        state=next;
        String error=state.optString("error");
        boolean checking=state.optBoolean("checking");
        reload.setText(checking?tr("刷新中","Refreshing"):tr("刷新","Refresh"));
        String notice=!error.isEmpty()?error:state.optString("notice");
        status.setText(notice);status.setVisibility(notice.isEmpty()?GONE:VISIBLE);
        int oldRows=grid.getChildCount();
        boolean restoreFocus=rebuild&&(tiles.isEmpty()||grid.hasFocus());
        if(rebuild)buildGrid(items);
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            Tile tile=tiles.get(item.optString("id"));
            if(tile!=null)tile.update(item);
        }
        if(restoreFocus)focusCard();
        if(rebuild&&oldRows>0)grid.removeViews(0,oldRows);
        if(!token.isEmpty()&&!token.equals(state.optString("token"))){
            token="";
            boolean success=error.isEmpty()&&pending.equals(state.optString("selected"))&&repository.ready(pending);
            pending="";
            if(success){applied.run();return;}
        }
        rewired.run();
        if(rebuild)preview.run();
    }
    private void buildGrid(JSONArray items){
        // Keep the existing card focused until its replacement is attached.
        tiles.clear();
        LinearLayout line=null;
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            String id=item.optString("id");
            if(i%2==0){
                line=ui.row();line.setClipChildren(false);
                LayoutParams lp=new LayoutParams(-1,-2);lp.topMargin=ui.px(6);grid.addView(line,lp);
            }
            Tile tile=new Tile(id);tiles.put(id,tile);
            LayoutParams lp=new LayoutParams(0,-2,1);
            if(i%2==1)lp.leftMargin=ui.px(6);
            line.addView(tile.card,lp);
            if(i==items.length()-1&&i%2==0){
                LayoutParams space=new LayoutParams(0,1,1);space.leftMargin=ui.px(6);
                line.addView(new View(ui),space);
            }
        }
    }
    private void choose(Tile tile,boolean retry){
        if(!opened()||writing||!token.isEmpty()||tiles.get(tile.id)!=tile)return;
        boolean active=tile.id.equals(state.optString("selected"));
        boolean ready=repository.ready(tile.id);
        if(retry||tile.item.optBoolean("update")||!ready){
            try{
                // These actions only enqueue a transfer. Capture its token before another client can start one.
                synchronized(ScreensaverStore.get(ui)){
                    repository.action(retry||active||tile.item.optBoolean("update")?"retry":"download",tile.id);
                    token=repository.state(ui.chinese()).getJSONObject("saverLibrary").getString("token");
                }
                pending=tile.id;
                refresh();
            }catch(IOException|JSONException error){ui.error(error.getMessage());}
        }else if(active)applied.run();
        else save(tile.id,false,false);
    }
    private void save(String id,boolean remove,boolean active){
        if(!opened()||writing||!token.isEmpty())return;
        int session=generation;
        writing=true;rewired.run();
        ui.saveSetting(()->{
            if(remove)repository.remove(id,active);
            else repository.action("use",id);
        },error->{
            if(session!=generation)return;
            writing=false;
            if(error!=null&&!error.isEmpty()){ui.error(error);refresh();return;}
            if(!remove&&id.equals(repository.selected()))applied.run();
            else{refresh();preview.run();}
        });
    }
    private void manage(Tile tile){
        if(writing||!token.isEmpty()||!repository.ready(tile.id))return;
        ManagementUi.Sheet menu=ui.new Sheet(tile.item.optString("name"));
        menu.settingsLayout(tr("关闭","Close"),menu.dialog::dismiss);
        Button retry=menu.action(tile.item.optBoolean("update")?tr("更新并使用","Update and apply"):tr("重新下载并使用","Download again and apply"),()->{
            menu.dialog.dismiss();choose(tile,true);
        });
        menu.action(tr("删除","Delete"),()->{menu.dialog.dismiss();confirmDelete(tile.id);});
        menu.show(retry);
    }
    private void confirmDelete(String id){
        boolean active=id.equals(repository.selected());
        ManagementUi.Sheet confirm=ui.new Sheet(active?tr("删除后将恢复跟随桌面，确认删除？","Remove and return to Follow desktop?"):
            tr("删除此屏保的本地下载？","Remove this download?"));
        confirm.confirmationLayout(confirm.dialog::dismiss);
        Button cancel=confirm.action(tr("取消","Cancel"),confirm.dialog::dismiss);
        confirm.action(tr("删除","Delete"),()->{confirm.dialog.dismiss();save(id,true,active);});
        confirm.show(cancel);
    }
    private final Runnable mediaChanged=this::loadPreviews;
    private void loadPreviews(){
        for(Tile tile:tiles.values())tile.loadPreview();
    }
    private final class Tile {
        final DesktopMedia.Thumbnail image;
        boolean requested,fromPack;
        final String id;
        final LinearLayout card=ui.column();
        final TextView title=ui.label("",11),caption=ui.label("",10);
        JSONObject item;
        Tile(String id){
            this.id=id;
            ui.focusable(card,10);card.setFocusableInTouchMode(true);card.setTag("saver-art-"+id);
            int pad=ui.px(4);card.setPadding(pad,pad,pad,pad);
            SettingsTouchClick.attach(card);
            image=new DesktopMedia.Thumbnail(ui){
                @Override protected void onMeasure(int w,int h){
                    super.onMeasure(w,MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(w)*9f/16),MeasureSpec.EXACTLY));
                }
            };
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(image,new LayoutParams(-1,-2));
            for(TextView text:new TextView[]{title,caption}){
                text.setSingleLine();text.setEllipsize(TextUtils.TruncateAt.END);text.setGravity(Gravity.CENTER);
                text.setDuplicateParentStateEnabled(true);
                text.setTextColor(SettingsFocusDrawable.textColors(text==title?UiPalette.TEXT:UiPalette.SECONDARY));
                card.addView(text,new LayoutParams(-1,ui.px(text==title?18:15)));
            }
            card.setOnFocusChangeListener((view,hasFocus)->{if(hasFocus){focused=id;preview.run();}});
            card.setOnClickListener(v->{choose(this,false);KeyFeedback.confirm(ui);});
            card.setOnLongClickListener(v->{manage(this);return true;});
            loadPreview();
        }
        void loadPreview(){
            home.quiet.components.MediaPacks media=home.quiet.components.MediaPacks.get(ui);
            boolean installed=media.ready("previews");
            if(requested&&(fromPack||!installed||image.getDrawable()!=null))return;
            String state=media.state("previews");
            if("queued".equals(state)||"checking".equals(state)||"downloading".equals(state)||"importing".equals(state))return;
            requested=true;fromPack=installed;
            image.failed(false);
            repository.thumbnail(id,bitmap->{
                if(tiles.get(id)!=this||fromPack!=installed)return;
                if(bitmap==null){image.failed(true);return;}
                RoundedBitmapDrawable art=RoundedBitmapDrawableFactory.create(ui.getResources(),bitmap);
                art.setCornerRadius(ui.px(5));image.setImageDrawable(art);
            });
        }
        void update(JSONObject item){
            this.item=item;
            boolean active=id.equals(state.optString("selected"))&&item.optBoolean("ready");
            String name=item.optString("name"),description=summary(item);
            title.setText(SettingsSelectionMark.label(name,active,ui.unit));
            caption.setText(description);
            card.setSelected(active);
            card.setContentDescription(name+"  "+description);
        }
    }
}
