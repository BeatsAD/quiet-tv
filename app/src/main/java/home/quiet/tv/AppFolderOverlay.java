package home.quiet.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The source card and the shared folder panel are painted in the same HOME window. */
final class AppFolderOverlay extends FrameLayout implements GlassStyle.Listener {
    static final int COLUMNS=4, VISIBLE_ROWS=2;
    private static final int PANEL_INSET=19, GRID_GAP=10, CARD_WIDTH=155, ROW_HEIGHT=112;
    private static final int HEADER_HEIGHT=27, HEADER_GAP=13;
    private static final int OPEN_MS=520, CLOSE_MS=450;
    private static final float FLIP_END=.38f, APPS_START=.14f, PANEL_START=.19f;
    private static final double FRONT_ANGLE=Math.toRadians(65);
    interface Actions {
        void launch(HomeActivity.App app);
        void menu(HomeActivity.App app);
        void sourceArtworkChanged();
        void closed();
    }
    private final RectF origin=new RectF(),target=new RectF(),current=new RectF();
    private final RectF thumbnail=new RectF(),animatedCover=new RectF(),coverArtwork=new RectF();
    private final Rect tilePosition=new Rect();
    private final Path outline=new Path(),coverClip=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Shader shade=new LinearGradient(0,0,0,1,SettingsSheetBackdrop.DARK_SHADE_TOP,
        SettingsSheetBackdrop.DARK_SHADE_BOTTOM,Shader.TileMode.CLAMP);
    private final Matrix shadeMatrix=new Matrix();
    private final Matrix sourcePosition=new Matrix(),frontFold=new Matrix();
    private final Path foldedFront=new Path(),screenFront=new Path();
    private final float[] projection={1,0,0,0,1,0,0,0,1};
    private final ArrayList<Bitmap> sourcePreviews=new ArrayList<>(3);
    private Bitmap sourceFrost;
    private final GlassStyle glassStyle;
    private final DockBackdropDrawable.Background background;
    private final boolean hasSource,compact;
    private final AppFolderArtwork.Shape shape;
    private BitmapShader backdrop;
    private final Actions actions;
    private final float unit;
    private final boolean chinese;
    private final LinearLayout panel,header,items;
    private final ScrollView gridScroll;
    private final TextView name,total;
    private final Button close;
    private final ArrayList<FolderTile> tiles=new ArrayList<>();
    private HomeActivity.App folder;
    private ValueAnimator animation;
    private float fraction, appProgress, panelProgress;
    private float frontProgress=-1;
    private boolean closing, disposed;
    private Runnable afterClose;
    private int motionScrollY;
    private View pressed;
    private final Runnable hold=()->{
        if(pressed!=null&&!closing){
            View target=pressed;pressed=null;target.setPressed(false);target.performLongClick();
        }
    };

    AppFolderOverlay(Context context,float unit,boolean chinese,RectF origin,boolean hasSource,boolean compact,
                    DockBackdropDrawable.Background background,HomeActivity.App folder,Actions actions){
        super(context);
        this.unit=unit;this.chinese=chinese;this.origin.set(origin);this.hasSource=hasSource;this.compact=compact;
        shape=folder.folderShape;
        this.background=background;this.folder=folder;this.actions=actions;
        sourcePosition.setRectToRect(shape.frame,this.origin,Matrix.ScaleToFit.FILL);
        prepareSourceArtwork();
        glassStyle=GlassStyle.get(context);
        setWillNotDraw(false);setFocusableInTouchMode(true);setClickable(true);
        if(android.os.Build.VERSION.SDK_INT>=19)setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        setOnClickListener(v->close(null));

        panel=new LinearLayout(context);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(PANEL_INSET),px(PANEL_INSET),px(PANEL_INSET),px(PANEL_INSET));panel.setClickable(true);
        panel.setClipChildren(false);panel.setClipToPadding(false);
        header=new LinearLayout(context);header.setGravity(Gravity.CENTER_VERTICAL);
        name=label(19.2f,Gravity.START);
        ManagementUi.styleSheetHeading(name,unit);
        name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name,new LinearLayout.LayoutParams(0,-1,1));
        total=label(11,Gravity.END);total.setTextColor(UiPalette.SECONDARY);total.setSingleLine(true);
        LinearLayout.LayoutParams totalLayout=new LinearLayout.LayoutParams(-2,-1);
        totalLayout.setMargins(px(GRID_GAP),0,px(GRID_GAP),0);
        header.addView(total,totalLayout);
        close=button(tr("关闭","Close"),()->close(null));
        ManagementUi.styleSheetNavigation(close,unit);
        header.addView(close,new LinearLayout.LayoutParams(px(41.2f),px(25.2f)));
        panel.addView(header,new LinearLayout.LayoutParams(-1,px(HEADER_HEIGHT)));
        items=new LinearLayout(context);items.setOrientation(LinearLayout.VERTICAL);items.setGravity(Gravity.CENTER);
        items.setClipChildren(false);items.setClipToPadding(false);
        gridScroll=new ScrollView(context);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        gridScroll.setFocusable(false);
        gridScroll.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        gridScroll.setFillViewport(true);
        gridScroll.addView(items,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams list=new LinearLayout.LayoutParams(-1,0,1);list.topMargin=px(HEADER_GAP);
        panel.addView(gridScroll,list);
        addView(panel,new FrameLayout.LayoutParams(1,1,Gravity.CENTER));
        renderGrid(0);
        updateChrome();
    }

    String folderId(){return folder.pkg;}
    boolean replacesSourceArtwork(){return hasSource&&fraction>0&&!disposed;}
    int px(float n){return Math.round(n*unit);}
    String tr(String zh,String en){return chinese?zh:en;}
    private TextView label(float size,int gravity){
        TextView label=new TextView(getContext());
        label.setGravity(gravity|Gravity.CENTER_VERTICAL);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size*unit);label.setTextColor(Color.WHITE);
        label.setIncludeFontPadding(false);return label;
    }
    private Button button(String text,Runnable action){
        Button button=new Button(getContext());
        button.setText(text);button.setAllCaps(false);button.setPadding(px(6),0,px(6),0);
        button.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14*unit);
        button.setBackgroundDrawable(new SettingsFocusDrawable(unit,999,UiPalette.CONTROL,false,UiPalette.EDGE));
        button.setOnClickListener(v->action.run());return button;
    }

    void open(){
        requestFocus();
        glassStyle.observe(this);
        androidx.core.view.OneShotPreDrawListener.add(this,()->{
            if(!closing&&!disposed){requestItemFocus(0);animateTo(1);}
        });
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        glassChanged();
    }
    @Override public void glassChanged(){
        backdrop=null;
        if(glassStyle.rendering()&&getWidth()>0&&getHeight()>0){
            int width=Math.min(256,getWidth()),height=Math.max(1,Math.round(width*getHeight()/(float)getWidth()));
            Bitmap sample=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(sample);canvas.scale(width/(float)getWidth(),height/(float)getHeight());
            background.draw(canvas,paint);
            SettingsSheetBackdrop.gaussian(sample,width*20f/1280f);
            backdrop=new BitmapShader(sample,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            Matrix matrix=new Matrix();matrix.setScale(getWidth()/(float)width,getHeight()/(float)height);
            backdrop.setLocalMatrix(matrix);
        }
        invalidate();
    }
    void refresh(HomeActivity.App updated){
        if(closing)return;
        if(updated==null){close(null);return;}
        if(updated.folderShape!=shape){dispose();actions.closed();return;}
        if(Objects.equals(updated.artworkKey,folder.artworkKey)&&updated.label.equals(folder.label))return;
        View focus=findFocus();
        String focused=focus instanceof FolderTile?((FolderTile)focus).app.pkg:"";
        folder=updated;
        prepareSourceArtwork();
        for(int i=0;i<folder.members.size();i++)if(folder.members.get(i).pkg.equals(focused)){renderGrid(i);return;}
        renderGrid(0);
    }

    private void renderGrid(int focus){
        name.setText(folder.label);
        int appCount=folder.members.size();
        total.setText(chinese?appCount+" 个应用":appCount+(appCount==1?" app":" apps"));
        int columns=Math.max(1,Math.min(COLUMNS,appCount));
        int rows=appCount==0?1:1+(appCount-1)/COLUMNS;
        int visibleRows=Math.min(VISIBLE_ROWS,rows);
        int gridWidth=columns*CARD_WIDTH+(columns-1)*GRID_GAP;
        int gridHeight=visibleRows*ROW_HEIGHT+(visibleRows-1)*GRID_GAP;
        int panelWidth=Math.max(288,gridWidth+2*PANEL_INSET);
        int panelHeight=2*PANEL_INSET+HEADER_HEIGHT+HEADER_GAP+gridHeight;
        panel.setLayoutParams(new FrameLayout.LayoutParams(px(panelWidth),px(panelHeight),Gravity.CENTER));
        items.removeAllViews();tiles.clear();
        if(appCount==0){
            Button add=button(tr("添加应用","Add apps"),()->actions.menu(null));
            items.addView(add,new LinearLayout.LayoutParams(px(CARD_WIDTH),px(43)));
        }else{
            for(int row=0;row<rows;row++){
                LinearLayout line=new LinearLayout(getContext());
                line.setGravity(rows==1?Gravity.CENTER_HORIZONTAL:Gravity.START);
                LinearLayout.LayoutParams lineLayout=new LinearLayout.LayoutParams(-1,px(ROW_HEIGHT));
                if(row>0)lineLayout.topMargin=px(GRID_GAP);
                items.addView(line,lineLayout);
                int start=row*COLUMNS,end=Math.min(appCount,start+COLUMNS);
                for(int index=start;index<end;index++){
                    FolderTile tile=new FolderTile(folder.members.get(index));
                    LinearLayout.LayoutParams position=new LinearLayout.LayoutParams(px(CARD_WIDTH),-1);
                    if(index>start)position.leftMargin=px(GRID_GAP);
                    tiles.add(tile);line.addView(tile,position);
                }
            }
        }
        updateChrome();
        if(fraction>=1)requestItemFocus(focus);
    }
    private void requestItemFocus(int position){
        if(tiles.isEmpty()){
            if(items.getChildCount()>0)items.getChildAt(0).requestFocus();
        }else tiles.get(Math.min(Math.max(0,position),tiles.size()-1)).requestFocus();
    }

    boolean key(KeyEvent event){
        int key=event.getKeyCode();
        if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE){
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){KeyFeedback.returned(getContext());close(null);}
            return true;
        }
        if(closing||fraction<1)return KeyFeedback.confirmKey(key)||key>=19&&key<=22;
        View focus=findFocus();
        if(KeyFeedback.confirmKey(key)&&focus instanceof FolderTile){
            if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){
                clearPress();pressed=focus;focus.setPressed(true);postDelayed(hold,ViewConfiguration.getLongPressTimeout());
            }
            else if(event.getAction()==KeyEvent.ACTION_UP){
                boolean click=pressed==focus&&!event.isCanceled();
                clearPress();
                if(click)focus.performClick();
            }
            return true;
        }
        if(key==KeyEvent.KEYCODE_MENU&&focus instanceof FolderTile){if(event.getAction()==KeyEvent.ACTION_UP)focus.performLongClick();return true;}
        if(key<19||key>22)return false;
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return true;
        clearPress();
        int i=tiles.indexOf(focus),col=i%COLUMNS;
        if(focus==close){
            if(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT)requestItemFocus(0);
        }else if(i<0){if(key==KeyEvent.KEYCODE_DPAD_UP)close.requestFocus();else requestItemFocus(0);}
        else if(key==KeyEvent.KEYCODE_DPAD_UP){
            if(i>=COLUMNS)requestItemFocus(i-COLUMNS);
            else close.requestFocus();
        }else if(key==KeyEvent.KEYCODE_DPAD_DOWN){
            if((i/COLUMNS+1)*COLUMNS<tiles.size())requestItemFocus(i+COLUMNS);
        }else if(key==KeyEvent.KEYCODE_DPAD_LEFT&&col>0)requestItemFocus(i-1);
        else if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&col<COLUMNS-1&&i+1<tiles.size())requestItemFocus(i+1);
        return true;
    }

    private void clearPress(){
        removeCallbacks(hold);
        if(pressed!=null){pressed.setPressed(false);pressed=null;}
    }
    void close(Runnable then){
        if(closing)return;
        clearPress();closing=true;afterClose=then;
        motionScrollY=gridScroll.getScrollY();
        animateTo(0);
    }
    void dispose(){
        if(disposed)return;
        clearPress();disposed=true;afterClose=null;glassStyle.forget(this);backdrop=null;
        sourceFrost=null;sourcePreviews.clear();
        if(hasSource)actions.sourceArtworkChanged();
        if(animation!=null){animation.removeAllUpdateListeners();animation.cancel();}
        if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);
    }
    private void animateTo(float to){
        if(animation!=null){animation.removeAllUpdateListeners();animation.cancel();}
        if(SettingsFocusMotion.reduced()||fraction==to){update(to);return;}
        animation=ValueAnimator.ofFloat(fraction,to);
        animation.setInterpolator(input->input);
        animation.setDuration(Math.max(1,Math.round((to==1?OPEN_MS:CLOSE_MS)*Math.abs(to-fraction))));
        animation.addUpdateListener(anim->update((float)anim.getAnimatedValue()));
        animation.start();
    }
    private void updateChrome(){
        float opacity=smooth(panelProgress,.38f,.94f),remaining=1-panelProgress;
        header.setAlpha(opacity);
        header.setTranslationY((origin.top-panel.getTop())*remaining);
        name.setTranslationX((origin.left-panel.getLeft())*remaining*remaining);
        close.setTranslationX((origin.right-panel.getRight())*remaining*remaining);
        items.setAlpha(tiles.isEmpty()?smooth(panelProgress,.65f,.94f):1);
    }

    private void update(float progress){
        boolean settled=fraction==1, sourceWasDrawn=replacesSourceArtwork();
        fraction=progress;
        appProgress=smooth(fraction,APPS_START,1);
        panelProgress=smooth(fraction,PANEL_START,1);
        if(replacesSourceArtwork())updateFrontFold();
        if(!sourceWasDrawn&&replacesSourceArtwork())actions.sourceArtworkChanged();
        updateChrome();
        if(settled!=(progress==1))for(FolderTile tile:tiles)tile.invalidate();
        if(progress==1&&!closing&&(findFocus()==this||!hasFocus()))requestItemFocus(0);
        if(progress==0&&closing){
            Runnable then=afterClose;
            dispose();
            actions.closed();
            if(then!=null)then.run();
        }else invalidate();
    }

    private void prepareSourceArtwork(){
        if(!hasSource)return;
        sourcePreviews.clear();
        int count=AppFolderArtwork.previewCount(folder.members.size(),compact);
        for(int i=0;i<count;i++)sourcePreviews.add(folder.members.get(i).banner);
        sourceFrost=AppFolderArtwork.frost(sourcePreviews,shape,count);
    }

    private void updateFrontFold(){
        float progress=smooth(fraction,0,FLIP_END);
        if(progress==frontProgress)return;
        frontProgress=progress;
        double angle=FRONT_ANGLE*progress;
        // Project an X rotation toward the viewer around the bottom edge of the pocket.
        float facing=(float)Math.cos(angle);
        projection[Matrix.MSCALE_Y]=facing;
        projection[Matrix.MPERSP_1]=(1-facing)/(shape.frame.width()*1.4f);
        float x=shape.frame.centerX(),y=shape.frame.bottom-3;
        frontFold.setValues(projection);
        frontFold.preTranslate(-x,-y);
        frontFold.postTranslate(x,y);
        shape.front.transform(frontFold,foldedFront);
        foldedFront.transform(sourcePosition,screenFront);
    }

    private void drawSource(Canvas canvas){
        int save=canvas.save();
        canvas.concat(sourcePosition);
        AppFolderArtwork.drawBack(canvas,shape,paint,true);
        // When closing from a scrolled grid, the offscreen cover previews reappear in the pocket.
        int previewAlpha=appProgress==0?255:motionScrollY>=rowStride()
            ?Math.round(255*(1-smooth(appProgress,0,.24f))):0;
        if(previewAlpha>0&&!sourcePreviews.isEmpty()){
            AppFolderArtwork.drawVisiblePreviews(canvas,sourcePreviews,shape,sourcePreviews.size(),foldedFront,paint,previewAlpha);
        }
        canvas.concat(frontFold);
        int frostAlpha=Math.round(AppFolderArtwork.FROST_ALPHA*(1-smooth(appProgress,0,.42f)));
        AppFolderArtwork.drawFront(canvas,shape,sourceFrost,frostAlpha,paint,true);
        canvas.restoreToCount(save);
    }

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(panel.getWidth()<=1)return;
        if(replacesSourceArtwork())drawSource(canvas);
        if(panelProgress>0){
            canvas.drawColor(Math.round(255*SettingsSheetBackdrop.DIM_AMOUNT*panelProgress)<<24);
            drawGlass(canvas);
        }
        if(appProgress==0||fraction==1)return;
        int count=AppFolderArtwork.previewCount(folder.members.size(),compact);
        // Thumbnails pass behind the moving lip until the panel has moved clear of its source.
        float frontReveal=smooth(panelProgress,.5f,.8f);
        if(!hasSource||frontReveal==1){
            drawMovingApps(canvas,count,1);
        }else{
            int save=canvas.save();
            canvas.clipPath(screenFront,Region.Op.DIFFERENCE);
            drawMovingApps(canvas,count,1);
            canvas.restoreToCount(save);
            if(frontReveal>0){
                save=canvas.save();
                canvas.clipPath(screenFront);
                drawMovingApps(canvas,count,frontReveal);
                canvas.restoreToCount(save);
            }
        }
    }

    private int rowStride(){return px(ROW_HEIGHT)+px(GRID_GAP);}

    private void drawMovingApps(Canvas canvas,int count,float opacity){
        int stride=rowStride();
        int first=motionScrollY/stride*COLUMNS;
        int end=Math.min(tiles.size(),(1+(motionScrollY+gridScroll.getHeight()-1)/stride)*COLUMNS);
        for(int layer=first;layer<end;layer++){
            int index=AppFolderArtwork.previewDrawIndex(layer,count);
            drawMovingApp(canvas,tiles.get(index),index,count,opacity);
        }
    }

    private void drawGlass(Canvas canvas){
        target.set(panel.getLeft(),panel.getTop(),panel.getRight(),panel.getBottom());
        float top=lerp(origin.top,target.top,panelProgress),bottom=lerp(origin.bottom,target.bottom,panelProgress);
        float head=1-(1-panelProgress)*(1-panelProgress),tail=panelProgress*panelProgress;
        float left=lerp(origin.left,target.left,head),right=lerp(origin.right,target.right,head);
        float bottomLeft=lerp(origin.left,target.left,tail),bottomRight=lerp(origin.right,target.right,tail);
        float radius=Math.min(lerp(px(16),px(SurfaceCorners.PANEL),panelProgress),(bottom-top)/3);
        current.set(Math.min(left,bottomLeft),top,Math.max(right,bottomRight),bottom);
        outline.reset();
        outline.moveTo(left+radius,top);outline.lineTo(right-radius,top);
        outline.quadTo(right,top,right,top+radius);
        outline.cubicTo(right,lerp(top,bottom,.56f),bottomRight,lerp(top,bottom,.52f),bottomRight,bottom-radius);
        outline.quadTo(bottomRight,bottom,bottomRight-radius,bottom);outline.lineTo(bottomLeft+radius,bottom);
        outline.quadTo(bottomLeft,bottom,bottomLeft,bottom-radius);
        outline.cubicTo(bottomLeft,lerp(top,bottom,.52f),left,lerp(top,bottom,.56f),left,top+radius);
        outline.quadTo(left,top,left+radius,top);outline.close();

        int opacity=Math.round(255*smooth(panelProgress,0,.78f));
        if(backdrop!=null){
            paint.setColor(Color.WHITE);paint.setAlpha(opacity);paint.setShader(backdrop);
            canvas.drawPath(outline,paint);paint.setShader(null);
            paint.setColor(AppFolderArtwork.withOpacity(SettingsSheetBackdrop.DARK_TINT,opacity));
            canvas.drawPath(outline,paint);
            shadeMatrix.setScale(1,current.height());shadeMatrix.postTranslate(0,current.top);
            shade.setLocalMatrix(shadeMatrix);
            paint.setColor(Color.WHITE);paint.setAlpha(opacity);paint.setShader(shade);
            canvas.drawPath(outline,paint);paint.setShader(null);
        }else{
            paint.setColor(AppFolderArtwork.withOpacity(SettingsSheetBackdrop.DARK_FLAT,opacity));
            canvas.drawPath(outline,paint);
        }
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.75f*unit);
        paint.setColor(AppFolderArtwork.withOpacity(SettingsSheetBackdrop.DARK_EDGE,opacity));
        canvas.drawPath(outline,paint);paint.setStyle(Paint.Style.FILL);
    }

    private void previewBounds(int index,int count){
        AppFolderArtwork.previewBounds(thumbnail,index,count,shape);
        AppFolderArtwork.mapPreview(thumbnail,origin,shape);
    }

    private float previewRadius(){return origin.width()*AppFolderArtwork.PREVIEW_RADIUS/360f;}

    private void drawMovingApp(Canvas canvas,FolderTile tile,int index,int count,float visibility){
        if(tile.rect.isEmpty())return;
        boolean preview=index<count;
        float angle=0,opacity=hasSource?1:smooth(appProgress,0,.12f);
        if(preview){
            previewBounds(index,count);
            angle=AppFolderArtwork.previewAngle(index,count)*(1-appProgress);
        }else{
            // Covers not visible on the desktop still emerge from inside the pocket.
            float x=origin.centerX()+origin.width()*.09f*(index%3-1);
            float y=origin.centerY()+origin.height()*.13f;
            thumbnail.set(x-origin.width()*.12f,y-origin.height()*.09f,x+origin.width()*.12f,y+origin.height()*.09f);
            opacity=smooth(appProgress,0,.60f);
        }
        tilePosition.set(0,0,tile.getWidth(),tile.getHeight());
        offsetDescendantRectToMyCoords(tile,tilePosition);
        tilePosition.offset(0,gridScroll.getScrollY()-motionScrollY);
        float lift=px(18)*4*appProgress*(1-appProgress);
        animatedCover.set(
            lerp(thumbnail.left,tilePosition.left+tile.rect.left,appProgress),
            lerp(thumbnail.top,tilePosition.top+tile.rect.top,appProgress)-lift,
            lerp(thumbnail.right,tilePosition.left+tile.rect.right,appProgress),
            lerp(thumbnail.bottom,tilePosition.top+tile.rect.bottom,appProgress)-lift);
        float radius=lerp(previewRadius(),tile.cornerRadius(),appProgress);
        drawCover(canvas,tile.app.banner,animatedCover,angle,radius,1-appProgress,Math.round(255*opacity*visibility));
        if(tile.isFocused()){
            int ringAlpha=Math.round(255*visibility*smooth(appProgress,.75f,1));
            int save=canvas.save();
            canvas.rotate(angle,animatedCover.centerX(),animatedCover.centerY());
            tile.drawFocusRim(canvas,animatedCover,radius,ringAlpha);
            canvas.restoreToCount(save);
        }
        int captionAlpha=Math.round(255*visibility*smooth(appProgress,.53f,.94f));
        if(captionAlpha>0){
            float scale=Math.min(1,animatedCover.width()/tile.rect.width());
            int save=canvas.save();
            canvas.translate(animatedCover.centerX(),animatedCover.bottom);
            canvas.scale(scale,scale);
            tile.drawLabel(canvas,0,px(17),captionAlpha);
            canvas.restoreToCount(save);
        }
    }

    private void drawCover(Canvas canvas,Bitmap image,RectF bounds,float angle,float radius,float crop,int opacity){
        int save=canvas.save();
        canvas.rotate(angle,bounds.centerX(),bounds.centerY());
        AppFolderArtwork.drawCover(canvas,image,bounds,radius,crop,opacity,paint,coverClip,coverArtwork);
        canvas.restoreToCount(save);
    }

    private static float lerp(float a,float b,float t){return a+(b-a)*t;}
    private static float smooth(float value,float start,float end){
        float t=Math.max(0,Math.min(1,(value-start)/(end-start)));
        return t*t*(3-2*t);
    }

    private final class FolderTile extends View {
        final HomeActivity.App app;
        final RectF rect=new RectF(),cover=new RectF(),rim=new RectF();
        final Paint art=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final TextPaint caption=new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final Path clip=new Path();
        private String title="";
        FolderTile(HomeActivity.App app){
            super(AppFolderOverlay.this.getContext());this.app=app;
            caption.setTextSize(px(13));caption.setTextAlign(Paint.Align.CENTER);
            setFocusableInTouchMode(true);setContentDescription(app.label);
            setOnFocusChangeListener((v,f)->invalidate());
            setOnClickListener(v->{if(fraction==1)close(()->actions.launch(app));});
            setOnLongClickListener(v->{if(fraction==1&&!closing)actions.menu(app);return true;});
        }
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            super.onSizeChanged(w,h,oldw,oldh);
            rect.set(0,0,w,Math.min(h-px(20),w*9/16f));
            title=TextUtils.ellipsize(app.label,caption,Math.max(0,rect.width()),TextUtils.TruncateAt.END).toString();
        }
        void drawLabel(Canvas canvas,float x,float y,int opacity){
            if(opacity==0)return;
            caption.setColor(Color.WHITE);caption.setAlpha(opacity);
            canvas.drawText(title,x,y,caption);
        }
        float cornerRadius(){return SurfaceCorners.artworkRadius(rect.width(),rect.height());}
        void drawFocusRim(Canvas canvas,RectF bounds,float radius,int opacity){
            if(opacity>0)SurfaceCorners.artworkEdge(canvas,bounds,radius,px(1.5f),
                AppFolderArtwork.withOpacity(Color.WHITE,opacity),art,rim);
        }
        @Override protected void onDraw(Canvas canvas){
            if(fraction<1||rect.isEmpty())return;
            float radius=cornerRadius();
            AppFolderArtwork.drawCover(canvas,app.banner,rect,radius,0,255,art,clip,cover);
            if(isFocused())drawFocusRim(canvas,rect,radius,255);
            drawLabel(canvas,rect.centerX(),rect.bottom+px(17),255);
        }
    }
}
