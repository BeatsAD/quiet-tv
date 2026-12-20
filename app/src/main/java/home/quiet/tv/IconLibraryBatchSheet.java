package home.quiet.tv;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Remote-friendly batch review; no existing cover changes before explicit confirmation. */
final class IconLibraryBatchSheet {
    private final AppManagementActivity activity;private final android.content.Context artwork;private final String shape;private String style,form;private final Runnable changed;
    private final IconLibraryTransfer.Request request=new IconLibraryTransfer.Request();
    private final Handler main=new Handler(Looper.getMainLooper());private final ExecutorService worker=home.quiet.tv.core.QuietExecutors.serial("quiet-icon-library-batch-sheet",30);
    private final Map<String,String> selected=new LinkedHashMap<>();private ManagementUi.Sheet sheet,picker;private LinearLayout toolbar;private TextView summary;private Button appearance;private IconLibraryBatch.Plan plan;private String tab="ready";private boolean coverCustom,rendering;private volatile boolean cancelled,committing,working,closed;
    IconLibraryBatchSheet(AppManagementActivity activity,android.content.Context artwork,String style,String shape,String form,Runnable changed){this.activity=activity;this.artwork=artwork;this.style=style;this.shape=shape;this.form=form;this.changed=changed;}
    private String tr(String zh,String en){return activity.tr(zh,en);}
    void show(){
        sheet=activity.new Sheet(tr("批量换图标","Replace matching icons"));
        sheet.settingsLayout(tr("关闭","Close"),this::close);
        compactLayout();
        sheet.fixedSize(activity.chinese()?510:640,430);
        sheet.dialog.setOnDismissListener(d->close());
        sheet.show(sheet.box.findViewWithTag("sheet-close"));
        match();
    }

    private volatile int previewVersion;
    private void match(){
        ++previewVersion;
        plan=null;
        selected.clear();
        tab="ready";
        coverCustom=false;
        sheet.body.removeAllViews();
        sheet.actions.removeAllViews();
        summary.setText("");
        toolbar.setVisibility(View.GONE);
        appearance.setVisibility(View.GONE);
        sheet.scroll.scrollTo(0,0);
        showListMessage(tr("正在匹配已安装应用…","Matching installed apps…"),true);
        String requestedStyle=style,requestedForm=form;
        worker.execute(()->{
            try{
                IconLibraryCatalog catalog=IconLibraryCatalog.read(artwork);
                String actualStyle=IconLibraryCatalog.contains(catalog.styleIds(),requestedStyle)||catalog.styles.isEmpty()
                        ?requestedStyle:catalog.styles.get(0).id;
                IconLibraryBatch.Plan ready=IconLibraryBatch.prepare(activity,artwork,actualStyle,shape,requestedForm);
                main.post(()->{
                    if(closed)return;
                    plan=ready;style=ready.style;form=ready.form;
                    appearance.setText(tr("图标样式","Style"));
                    appearance.setContentDescription(tr("图标样式  ","Style  ")+ready.catalog.styleName(style,activity.chinese())+"  "+formName(form));
                    appearance.setVisibility(View.VISIBLE);
                    for(IconLibraryBatch.Row row:plan.rows)if(row.status.equals("ready"))selected.put(row.pkg,row.id);
                    render("batch-tab-ready");
                });
            }catch(IOException failure){
                main.post(()->{if(!closed){sheet.body.removeAllViews();sheet.scroll.setFillViewport(false);sheet.text(failure.getMessage());}});
            }
        });
    }

    private void showListMessage(String message,boolean loading){
        sheet.scroll.setFillViewport(true);
        TextView label=activity.emptyListMessage(message,13);
        OperationFeedback.loading(label,loading);
        LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(-2,-1);
        bounds.gravity=Gravity.CENTER_HORIZONTAL;
        sheet.body.addView(label,bounds);
    }

    private String formName(String value){
        switch(value){
            case "text":return tr("文字＋图标","Text + icon");
            case "transparent":return tr("透明背景","Transparent");
            default:return tr("纯图标","Icon only");
        }
    }

    private void chooseAppearance(){
        if(plan==null||working||picker!=null)return;
        ManagementUi.Sheet options=activity.new Sheet(tr("图标样式","Icon style"),sheet);
        picker=options;
        options.settingsLayout(tr("返回","Back"),options.dialog::dismiss);
        options.settingsActions(false);
        options.contentSize(300,370);
        View initial=null;
        options.text(tr("风格","Style"));
        for(IconLibraryCatalog.Style choice:plan.catalog.styles){
            boolean selected=choice.id.equals(style);
            Button row=options.option(choice.label(activity.chinese()),()->{
                options.dialog.dismiss();
                if(!style.equals(choice.id)){style=choice.id;match();}
            });
            row.setSelected(selected);
            if(selected)initial=row;
        }
        options.text(tr("呈现形式","Appearance"));
        for(String choice:IconLibraryCatalog.forms(plan.shape)){
            Button row=options.option(formName(choice),()->{
                options.dialog.dismiss();
                if(!form.equals(choice)){form=choice;match();}
            });
            row.setSelected(choice.equals(form));
            if(initial==null&&row.isSelected())initial=row;
        }
        options.dialog.setOnDismissListener(d->{if(picker==options)picker=null;if(!closed&&appearance.isShown())appearance.requestFocus();});
        options.show(initial);
    }

    private void compactLayout(){
        sheet.contentWidth(420,640);
        LinearLayout title=(LinearLayout)sheet.heading.getParent();LinearLayout.LayoutParams heading=(LinearLayout.LayoutParams)sheet.heading.getLayoutParams();heading.width=-2;heading.weight=0;sheet.heading.setLayoutParams(heading);
        summary=activity.muted("",12);summary.setTag("batch-summary");summary.setSingleLine(true);summary.setEllipsize(android.text.TextUtils.TruncateAt.END);LinearLayout.LayoutParams meta=new LinearLayout.LayoutParams(0,-1,1);meta.leftMargin=activity.px(12);title.addView(summary,1,meta);
        appearance=activity.button(tr("图标样式","Style"),this::chooseAppearance);
        ManagementUi.styleSheetNavigation(appearance,activity.unit);
        appearance.setTag("batch-appearance");
        appearance.setPadding(activity.px(9),0,activity.px(9),0);
        LinearLayout.LayoutParams appearanceSize=new LinearLayout.LayoutParams(-2,activity.px(25.2f));
        appearanceSize.rightMargin=activity.px(8);
        title.addView(appearance,2,appearanceSize);

        toolbar=activity.row();toolbar.setTag("batch-toolbar");toolbar.setVisibility(View.GONE);LinearLayout.LayoutParams tools=new LinearLayout.LayoutParams(-1,activity.px(28));tools.bottomMargin=activity.px(8);sheet.box.addView(toolbar,sheet.box.indexOfChild(sheet.scroll),tools);
        sheet.scroll.setClipToPadding(false);sheet.bodyMaximum=Math.min(sheet.bodyMaximum-36,6*48+5*.5f+30);
    }
    private Drawable selection(boolean checked,boolean focused,boolean enabled){
        GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setSize(activity.px(18),activity.px(18));circle.setColor(checked?(enabled?(focused?UiPalette.INK:UiPalette.TEXT):UiPalette.FAINT):Color.TRANSPARENT);if(!checked)circle.setStroke(Math.max(1,activity.px(.9f)),enabled?(focused?UiPalette.INK_SECONDARY:UiPalette.SECONDARY):UiPalette.FAINT);if(!checked)return circle;
        Drawable tick=androidx.core.graphics.drawable.DrawableCompat.wrap(new QuickControlIcon("check")).mutate();androidx.core.graphics.drawable.DrawableCompat.setTint(tick,focused?UiPalette.TEXT:UiPalette.INK);LayerDrawable result=new LayerDrawable(new Drawable[]{circle,tick}){@Override public int getIntrinsicWidth(){return circle.getIntrinsicWidth();}@Override public int getIntrinsicHeight(){return circle.getIntrinsicHeight();}};int inset=activity.px(2);result.setLayerInset(1,inset,inset,inset,inset);return result;
    }
    private Drawable selection(){StateListDrawable result=new StateListDrawable();result.addState(new int[]{-android.R.attr.state_enabled,android.R.attr.state_checked},selection(true,false,false));result.addState(new int[]{-android.R.attr.state_enabled},selection(false,false,false));result.addState(new int[]{android.R.attr.state_checked,android.R.attr.state_focused,android.R.attr.state_window_focused},selection(true,true,true));result.addState(new int[]{android.R.attr.state_checked},selection(true,false,true));result.addState(new int[]{android.R.attr.state_focused,android.R.attr.state_window_focused},selection(false,true,true));result.addState(new int[]{},selection(false,false,true));return result;}
    private boolean inTab(IconLibraryBatch.Row row){return tab.equals("ready")?row.status.equals("ready"):tab.equals("pending")?row.status.equals("pending"):!row.status.equals("ready")&&!row.status.equals("pending");}
    private int count(String value){int n=0;for(IconLibraryBatch.Row row:plan.rows)if(value.equals("ready")?row.status.equals("ready"):value.equals("pending")?row.status.equals("pending"):!row.status.equals("ready")&&!row.status.equals("pending"))n++;return n;}
    private void fitWidth(){
        Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);text.setTextSize(11.52f*activity.unit);float tab=0;
        for(String name:new String[]{tr("可替换 ","Replaceable ")+count("ready"),tr("待确认 ","Review ")+count("pending"),tr("已保留 ","Kept ")+count("kept")})tab=Math.max(tab,text.measureText(name)/activity.unit);
        float width=37.5f+183+16.75f+1.5f+3*(tab+12),label=0;
        for(IconLibraryBatch.Row row:plan.rows){text.setTextSize(13.44f*activity.unit);label=Math.max(label,text.measureText(row.label)/activity.unit);text.setTextSize(11.52f*activity.unit);label=Math.max(label,text.measureText(note(row))/activity.unit);}
        width=Math.max(width,37.5f+16+24+12+56+14+("rectangle".equals(plan.shape)?64:36)+label);
        width=Math.max(width,37.5f+41.2f+12+(sheet.heading.getPaint().measureText(sheet.heading.getText().toString())+summary.getPaint().measureText(summary.getText().toString()))/activity.unit);
        sheet.contentWidth((float)Math.ceil(width)+2,640);
    }
    private static final String[] GROUPS={"ready","pending","kept"};
    private SettingsTabBar groupTabs;
    private DesktopSettingsRow customIcons;

    private void createGroupTabs(){
        groupTabs=activity.settingsTabs();
        groupTabs.setPadding(activity.px(.75f),activity.px(.75f),activity.px(.75f),activity.px(.75f));
        groupTabs.setBackgroundDrawable(activity.surface(UiPalette.CONTROL,UiPalette.CONTROL,UiPalette.EDGE,999));
        for(String group:GROUPS){
            SettingsTabBar.Tab button=activity.settingsTab(groupTabs,"",()->selectTab(group));
            button.selectedSurface(UiPalette.TEXT,true);
            button.setId(androidx.core.view.ViewCompat.generateViewId());
            button.setTag("batch-tab-"+group);
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.52f*activity.unit);
            button.setPadding(activity.px(6),0,activity.px(6),0);
            button.setOnFocusChangeListener((v,focused)->{if(focused)selectTab(group);});
            groupTabs.addView(button,new LinearLayout.LayoutParams(0,-1,1));
        }
        toolbar.addView(groupTabs,new LinearLayout.LayoutParams(0,-1,1));
        View separator=new View(activity);
        separator.setBackgroundColor(UiPalette.EDGE_STRONG);
        LinearLayout.LayoutParams split=new LinearLayout.LayoutParams(activity.px(.75f),activity.px(16));
        split.leftMargin=split.rightMargin=activity.px(8);
        toolbar.addView(separator,split);
        customIcons=new DesktopSettingsRow(activity,tr("替换自定义图标","Custom icons"),"",false);
        customIcons.hideIcon();
        customIcons.textSizes(11.52f,10.56f);
        customIcons.setPadding(activity.px(9.6f),0,activity.px(9.6f),0);
        customIcons.setOnClickListener(v->{
            coverCustom=!coverCustom;
            for(IconLibraryBatch.Row row:plan.rows)if(row.custom){
                if(coverCustom&&row.automatic&&row.candidates.size()==1&&!row.status.equals("current"))selected.put(row.pkg,row.id);
                else selected.remove(row.pkg);
            }
            render("batch-cover-custom");
        });
        customIcons.setTag("batch-cover-custom");
        toolbar.addView(customIcons,new LinearLayout.LayoutParams(activity.px(183),-1));
    }

    private Button updateGroupTabs(){
        if(groupTabs==null)createGroupTabs();
        String[] names={tr("可替换 ","Replaceable ")+count("ready"),
                tr("待确认 ","Review ")+count("pending"),tr("已保留 ","Kept ")+count("kept")};
        Button activeTab=null;
        for(int i=0;i<GROUPS.length;i++){
            Button button=(Button)groupTabs.getChildAt(i);
            boolean active=tab.equals(GROUPS[i]);
            if(!names[i].contentEquals(button.getText()))button.setText(names[i]);
            button.setSelected(active);
            button.setContentDescription(names[i]+(active?tr("  已选择","  Selected"):""));
            button.setNextFocusDownId(View.NO_ID);
            if(active)activeTab=button;
        }
        customIcons.value(coverCustom?tr("替换","Replace"):tr("保留","Keep"));
        customIcons.checked(coverCustom);
        return activeTab;
    }

    private void selectTab(String value){if(closed||rendering||tab.equals(value))return;tab=value;sheet.scroll.scrollTo(0,0);render("batch-tab-"+value);}
    private void preview(ImageView view,Callable<Bitmap> load){
        int version=previewVersion;
        worker.execute(()->{
            if(closed||working||version!=previewVersion)return;
            try{
                Bitmap bitmap=load.call();
                main.post(()->{
                    if(!closed&&!working&&version==previewVersion)view.setImageDrawable(new BitmapDrawable(activity.getResources(),bitmap));
                    else bitmap.recycle();
                });
            }catch(Exception ignored){/* A missing preview must not prevent reviewing other apps. */}
        });
    }
    private Bitmap currentIcon(IconLibraryBatch.Row row){
        Bitmap full=AppArtwork.load(activity,row.launcher);
        int width=Math.max(64,activity.px(56));
        Bitmap bitmap=Bitmap.createScaledBitmap(full,width,Math.max(1,full.getHeight()*width/full.getWidth()),true);
        if(bitmap!=full)full.recycle();
        return bitmap;
    }
    private void render(String focus){
        IconLibraryBatch.Plan plan=this.plan;
        if(closed||plan==null)return;
        ++previewVersion;
        rendering=true;sheet.body.removeAllViews();sheet.actions.removeAllViews();
        toolbar.setVisibility(View.VISIBLE);summary.setText(tr("已读取 "+plan.rows.size()+" 个应用",plan.rows.size()+" apps"));
        Button activeTab=updateGroupTabs();
        LinearLayout list=activity.column();list.setTag("batch-list");list.setClipChildren(false);list.setClipToPadding(false);sheet.body.addView(list,new LinearLayout.LayoutParams(-1,-2));int visible=0;boolean firstSelectable=true;for(IconLibraryBatch.Row row:plan.rows){if(!inTab(row))continue;if(visible++>0){View divider=new View(activity);divider.setBackgroundColor(UiPalette.EDGE);list.addView(divider,new LinearLayout.LayoutParams(-1,activity.px(.5f)));}LinearLayout line=activity.row();line.setTag("batch-choice-"+row.pkg);line.setPadding(activity.px(8),activity.px(4),activity.px(8),activity.px(4));line.setFocusable(true);line.setFocusableInTouchMode(true);line.setBackgroundDrawable(activity.listSurface());SettingsTouchClick.attach(line);
            CheckBox check=new CheckBox(activity);check.setChecked(selected.containsKey(row.pkg));check.setFocusable(false);check.setClickable(false);check.setDuplicateParentStateEnabled(true);check.setButtonDrawable(selection());check.setPadding(0,0,0,0);check.setMinWidth(0);check.setMinHeight(0);androidx.core.view.ViewCompat.setImportantForAccessibility(check,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(activity.px(24),activity.px(32));cp.rightMargin=activity.px(12);line.addView(check,cp);ImageView old=new ImageView(activity);old.setScaleType(ImageView.ScaleType.FIT_CENTER);preview(old,()->currentIcon(row));line.addView(old,new LinearLayout.LayoutParams(activity.px(56),activity.px(31.5f)));
            LinearLayout labels=activity.column();labels.setDuplicateParentStateEnabled(true);TextView label=activity.label(row.label,12);label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13.44f*activity.unit);label.setDuplicateParentStateEnabled(true);label.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(label);TextView note=activity.label(note(row),10);note.setSingleLine(true);note.setEllipsize(android.text.TextUtils.TruncateAt.END);note.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.52f*activity.unit);note.setDuplicateParentStateEnabled(true);note.setTextColor(row.status.equals("ready")?SettingsFocusDrawable.textColors(0xff86efac,0xff166534):SettingsFocusDrawable.textColors(UiPalette.SECONDARY));labels.addView(note);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=activity.px(14);line.addView(labels,lp);
            String choice=selected.containsKey(row.pkg)?selected.get(row.pkg):row.id;IconLibraryCatalog.Item item=plan.item(choice);if(item!=null){ImageView image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.FIT_CENTER);line.addView(image,new LinearLayout.LayoutParams(activity.px("rectangle".equals(plan.shape)?64:36),activity.px(36)));preview(image,()->IconLibraryArtwork.render(artwork,item,plan.shape,plan.form,128,true,true,request));}
            if(IconLibraryFrame.original(choice)&&!row.custom){ImageView preview=new ImageView(activity);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);line.addView(preview,new LinearLayout.LayoutParams(activity.px("rectangle".equals(plan.shape)?64:36),activity.px(36)));preview(preview,()->IconLibraryFrame.render(activity,row.pkg,row.label,plan.style,plan.shape,plan.form,128));}
            boolean selectable=!plan.choices(row).isEmpty()&&!row.status.equals("current")&&(!row.custom||coverCustom);line.setEnabled(selectable);if(selectable&&firstSelectable){line.setId(androidx.core.view.ViewCompat.generateViewId());line.setNextFocusUpId(activeTab.getId());activeTab.setNextFocusDownId(line.getId());firstSelectable=false;}line.setContentDescription(row.label+"  "+note(row)+(selectable?"  "+(selected.containsKey(row.pkg)?tr("已选择","Selected"):tr("未选择","Not selected")):""));line.setOnClickListener(v->{if(selected.containsKey(row.pkg)){selected.remove(row.pkg);render("batch-choice-"+row.pkg);}else if(row.candidates.size()==1){selected.put(row.pkg,row.candidates.get(0));render("batch-choice-"+row.pkg);}else choose(row);KeyFeedback.confirm(activity);});list.addView(line,new LinearLayout.LayoutParams(-1,activity.px(48)));
        }
        if(visible==0){
            sheet.body.removeView(list);
            showListMessage(tr("此分组暂无应用","No apps in this group"),false);
        }else sheet.scroll.setFillViewport(false);
        Button apply=sheet.action(tr("替换已选 "+selected.size()+" 个图标","Replace "+selected.size()+" selected icons"),this::apply);apply.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,12.96f*activity.unit);apply.setTag("batch-apply");apply.setEnabled(!selected.isEmpty());fitWidth();rendering=false;if(focus!=null){View target=sheet.box.findViewWithTag(focus);if(target!=null)target.requestFocus();}
    }
    private String note(IconLibraryBatch.Row row){String text;switch(row.status){case"pending":text=matchReason(row.reason)+"  "+tr(selected.containsKey(row.pkg)?"已选择":"请确认",selected.containsKey(row.pkg)?"Selected":"Review");break;case"custom":text=tr("已有自定义图标","Existing custom icon");break;case"current":text=tr("已是当前图标","Already applied");break;case"missing":text=tr("当前风格暂无此图标","Unavailable in this style");break;case"unmatched":text=selected.containsKey(row.pkg)?tr("已手动选图","Icon selected manually"):plan.choices(row).isEmpty()?tr("未匹配  当前组合暂无图标","No match  No artwork in this combination"):tr("未匹配，可从图库选图","No match, choose from library");break;default:text=matchReason(row.reason);}return row.custom&&!coverCustom&&!row.status.equals("current")&&!plan.choices(row).isEmpty()?text+"  "+tr("需开启替换自定义图标","Enable custom icon replacement"):text;}
    private String matchReason(String reason){switch(reason){case"original":return tr("原图生成外框","Frame from app icon");case"package":return tr("包名匹配","Package match");case"name":return tr("名称匹配","Name match");case"confirmed":return tr("已确认主题","Confirmed theme");case"format":return tr("名称格式近似","Name format variant");case"suffix":return tr("版本名称近似","Edition name variant");case"bilingual":return tr("中英文名称匹配","Bilingual name");case"similar":return tr("名称近似","Similar name");default:return tr("已匹配","Matched");}}
    private void choose(IconLibraryBatch.Row row){
        IconLibraryBatch.Plan plan=this.plan;
        ManagementUi.Sheet choices=activity.new Sheet(tr("为 "+row.label+" 选择图标","Choose icon for "+row.label));picker=choices;choices.settingsLayout(tr("返回","Back"),choices.dialog::dismiss);choices.settingsActions(false);choices.contentWidth(380,480);
        ImageView preview=new ImageView(activity);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);LinearLayout.LayoutParams imageSize=new LinearLayout.LayoutParams(-1,activity.px(96));imageSize.bottomMargin=activity.px(12);choices.box.addView(preview,choices.box.indexOfChild(choices.scroll),imageSize);choices.bodyMaximum=Math.max(120,choices.bodyMaximum-108);
        IconLibraryTransfer.Request[] loading={null};View initial=null;
        for(String id:plan.choices(row)){IconLibraryCatalog.Item item=plan.item(id);if(item!=null){Button option=choices.option(item.label(activity.chinese()),()->{selected.put(row.pkg,id);choices.dialog.dismiss();render("batch-choice-"+row.pkg);});option.setTag("batch-icon-"+id);if(initial==null||id.equals(selected.get(row.pkg)))initial=option;option.setOnFocusChangeListener((view,focused)->{if(!focused)return;if(loading[0]!=null)loading[0].cancel();IconLibraryTransfer.Request transfer=new IconLibraryTransfer.Request();loading[0]=transfer;preview.setImageDrawable(null);preview.setContentDescription(item.label(activity.chinese()));worker.execute(()->{try{Bitmap bitmap=IconLibraryArtwork.render(artwork,item,plan.shape,plan.form,240,activity.chinese(),true,transfer);main.post(()->{if(!closed&&picker==choices&&loading[0]==transfer)preview.setImageDrawable(new BitmapDrawable(activity.getResources(),bitmap));else bitmap.recycle();});}catch(IOException ignored){}});});}}
        choices.dialog.setOnDismissListener(d->{if(loading[0]!=null)loading[0].cancel();if(picker==choices)picker=null;if(!closed&&sheet!=null){View target=sheet.box.findViewWithTag("batch-choice-"+row.pkg);if(target!=null)target.requestFocus();}});choices.show(initial);
    }
    private void apply(){if(working||selected.isEmpty())return;working=true;appearance.setEnabled(false);sheet.contentWidth(280,420);sheet.settingsActions(false);sheet.scroll.setFillViewport(false);toolbar.setVisibility(View.GONE);summary.setText("");Map<String,String> choices=new LinkedHashMap<>(selected);sheet.body.removeAllViews();sheet.actions.removeAllViews();TextView progress=activity.label(tr("正在准备图标…","Preparing icons…"),14);sheet.body.addView(OperationFeedback.loading(progress,true));worker.execute(()->{String error=null;int count=0;try{count=IconLibraryBatch.apply(activity,artwork,plan,choices,coverCustom,new IconLibraryBatch.Control(){public IconLibraryTransfer.Request request(){return request;}public void check()throws IOException{if(cancelled)throw new InterruptedIOException("已取消");}public void progress(int done,int total){main.post(()->{if(!closed)progress.setText(tr("正在准备图标  ","Preparing icons  ")+done+" / "+total);});}public void committing()throws IOException{synchronized(IconLibraryBatchSheet.this){check();committing=true;}main.post(()->{if(!closed)sheet.dialog.setCancelable(false);});}});}catch(IOException|RuntimeException failure){error=failure.getMessage();}String failure=error;int applied=count;main.post(()->{working=false;committing=false;if(failure==null){PhoneSettingsSession.get(activity).configurationChanged();changed.run();if(!closed){sheet.settingsActions(true);sheet.contentWidth(280,420);sheet.body.removeAllViews();sheet.actions.removeAllViews();sheet.text(tr("已替换 "+applied+" 个图标","Replaced "+applied+" icons"));sheet.action(tr("完成","Done"),this::close).requestFocus();}}else if(!closed){sheet.settingsActions(true);sheet.contentWidth(320,480);sheet.dialog.setCancelable(true);sheet.body.removeAllViews();sheet.actions.removeAllViews();sheet.text(failure);sheet.action(tr("关闭并重新匹配","Close and match again"),this::close);}});});}
    synchronized void destroy(){closed=true;if(picker!=null)picker.dialog.dismiss();if(!committing){cancelled=true;request.cancel();}if(sheet!=null){sheet.dialog.setOnDismissListener(null);sheet.dialog.dismiss();sheet=null;}worker.shutdown();}
    synchronized void close(){if(committing)return;cancelled=true;request.cancel();if(closed)return;closed=true;if(picker!=null)picker.dialog.dismiss();ManagementUi.Sheet old=sheet;sheet=null;if(old!=null){old.dialog.setOnDismissListener(null);old.dialog.dismiss();}worker.shutdown();}
}
