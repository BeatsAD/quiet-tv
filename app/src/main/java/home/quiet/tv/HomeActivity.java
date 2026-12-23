package home.quiet.tv;

import home.quiet.tv.data.DesktopSettingsSchema.Range;
import home.quiet.tv.core.QuietExecutors;
import home.quiet.tv.domain.HomeFocusNavigation;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.tv.*;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.*;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.DiffUtil;
import org.json.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Local-only TV home. Directional movement is owned here, never by focus search. */
public final class HomeActivity extends androidx.activity.ComponentActivity {
    private static final String TAG = "QuietTV";
    private static final String WALLPAPER_ENTRY = HomeAppCatalog.WALLPAPER;
    private static final String DESKTOP_SETTINGS_ENTRY = HomeAppCatalog.DESKTOP_SETTINGS;
    private static final String MANAGEMENT_ENTRY = HomeAppCatalog.MANAGEMENT;
    private static final String ADD_DOCK_ENTRY = "quiet:add-dock";
    private int appColumns=DockStore.INITIAL_DEFAULT_LIMIT;
    private PhoneSettingsServer.Active phoneActionAuthority;private String phoneWeatherKey="";
    private String pendingHomeAction="",quickReturn="",pendingButtonFocus="",pendingAppFocus="";
    private boolean pendingDockFocus;
    private Integer brightnessDraft,blurDraft,dockScaleDraft,dockMagnificationDraft;
    private String phoneWallpaperKey="";
    private HolidayPlayback holiday;
    private final Runnable phoneConfiguration=this::phoneConfigurationChanged;
    private final Runnable dailyQuoteChanged=()->refreshDailyQuote(false);
    private static java.lang.ref.WeakReference<HomeActivity> liveHome=new java.lang.ref.WeakReference<>(null);
    private static final float CONTENT_MARGIN = 48;
    // The complete first screen scrolls as one item; preserve its original composition.
    private static final float HOME_HEADER_HEIGHT = 540;
    static final float APP_TOP = 24, APP_GAP = 16, APP_LABEL_GAP = 6, APP_LABEL_HEIGHT = 20;
    private static final float APP_TITLE_HEIGHT = APP_TOP;
    private static final float FOCUS_SCALE = 1.065f;
    // A critically damped spring settles without bouncing past the target.
    private static final android.animation.TimeInterpolator FOCUS_MOTION = t -> (float)((1-(1+8*t)*Math.exp(-8*t))/(1-9*Math.exp(-8)));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable saveFocusTask = this::flushFocusSave;
    private final ExecutorService loader = QuietExecutors.backgroundSerial("quiet-home-loader", 60);
    private ArrayList<App> dock=new ArrayList<>(),apps=new ArrayList<>();
    private final ArrayList<String> fullAppOrder=new ArrayList<>();
    private final AppCardShadow appCardShadow = new AppCardShadow();
    private final AppFocusOutline appFocusOutline = new AppFocusOutline();
    private boolean focusOutline;
    private boolean cachedIconRect,cachedIconCircle,cachedShowAllAppsNames,cachedTitleBelow,cachedShowDockBackground;
    private int cachedHomeBlur,cachedSecondBlur,cachedHomeBright,cachedSecondBright,cachedHomeFade,cachedSecondFade;
    private int lastBlurHome=-1,lastBlurSecond=-1,lastBlurBright=-1,lastBlurFade=-1;
    private float lastBlurProgress=-1f;
    private final HashSet<Tile> gridTiles=new HashSet<>();
    private List<TextView> visiblePills=Collections.emptyList();
    private final HashMap<String,App> artworkCache = new HashMap<>();
    private final HomeLegacyArtworkCoordinator legacyArtwork = new HomeLegacyArtworkCoordinator(new HomeLegacyArtworkCoordinator.Host() {
        @Override public boolean isDestroyed() { return UiCompat.destroyed(HomeActivity.this); }
        @Override public boolean isReady() { return ready; }
        @Override public boolean isResumed() { return resumed; }
        @Override public boolean hasWindowFocus() { return HomeActivity.this.hasWindowFocus(); }
        @Override public boolean isMoving() { return !movingPackage.isEmpty(); }
        @Override public void loadApps(String reason) { HomeActivity.this.loadApps(reason); }
    }, main, loader);
    private final HomeCatalogRefresh catalogRefresh=new HomeCatalogRefresh();
    private volatile long packageRevision;
    private volatile long previewCatalogRevision=-1;
    private volatile Map<String,App> previewCatalog=Collections.emptyMap();
    private Map<String,?> appliedDesktopValues;
    private String iconShape,titlePosition;
    private int dockScale,dockZoom;
    private boolean dockMagnify;
    private boolean emptyDockLayout;
    private DockLayout[] dockGeometries;
    private DockLayout renderedDockGeometry;
    private int catalogSequence,focusGeneration,hdmiLaunchGeneration;
    private ViewTreeObserver.OnPreDrawListener focusRestore;
    private boolean waitingForUnlock,unlockRecreateRequested,pendingHomeFocusReset;
    private final BroadcastReceiver unlockReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){resumeAfterUnlock();}
    };
    private FrameLayout root;
    private OperationFeedback operationFeedback;
    private String pendingFeedback="";
    private boolean pendingFeedbackSuccess;
    private RecyclerView list;
    private AppAdapter appAdapter;
    private GridLayoutManager layout;
    private DockBand dockBand;
    private int dockFocus=-2;
    private ValueAnimator dockPress;
    private WallpaperController wallpapers;
    private TopShelfController topShelf;
    private boolean appMenuReturned;
    private WeatherController weather;
    private ScreensaverController screensaver;
    private final HomeConfirmGesture confirmGesture=new HomeConfirmGesture();
    private Runnable pendingConfirm;
    private String pendingConfirmFocus="";
    private int saverRow,saverColumn,saverRestoreColumn;
    private TextView saverTop;
    private String saverPackage="";
    private HomeHeaderView homeHeader;
    private volatile HomeQuickControlOverlay quickControls;
    private boolean quickControlsOpening,quickDesktopSwitching,quickSettingsOpening;
    private Bundle restoredQuickControls;
    private DesktopSettingsStore desktopSettings;
    private View topButtons;
    private boolean rightButtonsVisible=true,homeAppsVisible=true;
    private TextView heroTitle, homeHint, network, inputButton;
    private boolean homeHintSeen;
    private int networkIcon;
    private KeyFeedback.Popup inputPopup;
    private String systemEntryPending="";
    private long systemEntryStarted;
    private boolean systemEntryDispatched,inputDiscoveryPending;
    private int inputDiscoveryGeneration,systemEntryGeneration;
    private final InputEntryTask inputWork=new InputEntryTask();
    private String maintenanceInputRequest="";
    private String maintenanceEntryRequest="";
    private boolean automaticInputPending;
    private final String homeInstance=Integer.toHexString(System.identityHashCode(this));
    private int homeResumeSequence;
    private long homeResumeStarted,homePausedAt;
    private boolean homeDrawPending;
    private AutoDiagnosticOperation homeResumeOperation;
    private Runnable homeFrameWindow;
    private boolean externalLaunchDispatched;

    private void clearHomeEvidence(){
        if(homeFrameWindow!=null){homeFrameWindow.run();homeFrameWindow=null;}
        if(homeResumeOperation!=null){homeResumeOperation.cancel();homeResumeOperation=null;}
    }
    private void finishHomeEvidence(){
        if(homeResumeOperation==null||!homeReadyDrawn||!hasWindowFocus())return;
        homeResumeOperation.stage("FOCUSED_READY_DRAW");
        homeResumeOperation.finish();homeResumeOperation=null;
    }
    private boolean homeReadyDrawn;
    private boolean homeFocusSeen;
    private long homeWatchScheduled;
    private final Runnable homeTransitionWatch=this::checkHomeTransition;
    private void checkHomeTransition(){
        if(!resumed||isFinishing()||UiCompat.destroyed(this))return;
        long now=SystemClock.uptimeMillis();
        if(homeDrawPending||!homeFocusSeen&&!hasWindowFocus()||now-homeWatchScheduled>950){
            homeResumeEvent("home.transition.slow.result","stage=foreground_watch drawPending="+homeDrawPending
                +" focusSeen="+homeFocusSeen+" watchQueueMs="+Math.max(0,now-homeWatchScheduled-700));
            DiagnosticProbe.slowResource("home_foreground_watch");
        }
    }
    private static int observedInputKinds;
    private Typeface outfit;
    private boolean chinese = true, fixedGreeting = false, ready = false, dockPreviewReady = false, resumed = false;
    private boolean interactiveReady(){return ready || dockPreviewReady && row<=0 && !dock.isEmpty();}
    private final Runnable checkHomeUpdates=()->{
        if(!resumed || !ready || !homeReadyDrawn)return;
        long started=SystemClock.uptimeMillis();
        UpdateRepository.get(this).foreground();
        DiagnosticLog.info("home.update.foreground","elapsedMs="+(SystemClock.uptimeMillis()-started));
    };
    private static final long UPDATE_IDLE_MS=7000L;
    private static final long FIRST_PROMPT_DELAY_MS=900L;
    private long lastUpdateIdleInput;
    private boolean firstDesktopPromptChecked;
    private final Runnable showFirstDesktopPrompt=()->{
        if(firstDesktopPromptChecked||!resumed||isFinishing()||UiCompat.destroyed(this)||!updateReminderIdle())return;
        firstDesktopPromptChecked=true;
        loader.execute(()->{
            if(!DesktopFirstSetup.shouldPromptOnHome(this))return;
            main.post(()->{
                if(!resumed||isFinishing()||UiCompat.destroyed(this)||!updateReminderIdle())return;
                startActivity(addSettingsBackdrop(new Intent(this,DesktopSetupPromptActivity.class).putExtra("home-network-icon",networkIcon)));
            });
        });
    };
    private void scheduleFirstDesktopPrompt(){
        main.removeCallbacks(showFirstDesktopPrompt);
        if(!firstDesktopPromptChecked&&resumed&&!waitingForUnlock&&homeReadyDrawn)
            main.postDelayed(showFirstDesktopPrompt,FIRST_PROMPT_DELAY_MS);
    }
    private final UpdateRepository.Listener homeUpdateListener=this::scheduleUpdateReminder;
    private final Runnable showUpdateReminder=()->{
        if(!resumed||isFinishing()||UiCompat.destroyed(this))return;
        String candidate=UpdateRepository.get(this).reminderCandidate();
        if(candidate.isEmpty())return;
        if(!updateReminderIdle()||SystemClock.uptimeMillis()-lastUpdateIdleInput<UPDATE_IDLE_MS){
            scheduleUpdateReminder();return;
        }
        startActivity(addSettingsBackdrop(new Intent(this,UpdateReminderActivity.class).putExtra(UpdateReminderActivity.CANDIDATE,candidate)));
    };
    private void scheduleUpdateReminder(){
        main.removeCallbacks(showUpdateReminder);
        if(resumed&&!waitingForUnlock&&homeReadyDrawn&&!UpdateRepository.get(this).reminderCandidate().isEmpty())
            main.postDelayed(showUpdateReminder,UPDATE_IDLE_MS);
    }
    private void updateReminderInteraction(){
        lastUpdateIdleInput=SystemClock.uptimeMillis();
        scheduleUpdateReminder();
    }
    private boolean holidayAvailable(){
        return row<=0&&updateReminderIdle()&&!list.canScrollVertically(-1);
    }
    static boolean phoneHolidayPreview(HolidaySettings.Greeting greeting,PhoneSettingsServer.Active active){
        HomeActivity home=liveHome.get();
        if(home==null||home.holiday==null)return false;
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean live=new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicBoolean accepted=new java.util.concurrent.atomic.AtomicBoolean();
        home.main.post(()->{
            try{if(live.getAndSet(false)&&active.valid())accepted.set(home.holiday.preview(greeting));}
            finally{done.countDown();}
        });
        try{if(!done.await(800,java.util.concurrent.TimeUnit.MILLISECONDS))live.set(false);}
        catch(InterruptedException e){live.set(false);Thread.currentThread().interrupt();}
        return accepted.get();
    }
    private boolean updateReminderIdle(){
        return homeReadyDrawn&&screensaverAllowed()&&screensaver!=null&&!screensaver.showing()
            && !quickControlsOpening&&!quickDesktopSwitching&&!quickSettingsOpening&&restoredQuickControls==null
            && pendingHomeAction.isEmpty()&&pendingConfirm==null&&heldPackage.isEmpty()&&!externalLaunchDispatched
            && !automaticInputPending&&!inputDiscoveryPending&&systemEntryPending.isEmpty()
            && maintenanceInputRequest.isEmpty()&&maintenanceEntryRequest.isEmpty()
            && list.getScrollState()==RecyclerView.SCROLL_STATE_IDLE&&(scrollAnimation==null||!scrollAnimation.isRunning());
    }
    private float unit;
    private int homePageHeight;
    private TileDrag tileDrag;
    private int row = 0, column = 0, topColumn = 0, restoreColumn = 0;
    private int scrollTarget = RecyclerView.NO_POSITION;
    private ValueAnimator scrollAnimation;
    private boolean animateHomeReturn;
    private String activePackage = "";
    private boolean keepAppActionPositionUntilRefresh;
    private TvInputs tvInputs;
    private Tile selected;
    private boolean moveDock,moveSaving,confirmLong;
    private String movingPackage="",pendingMove="",heldPackage="";
    private boolean pendingMoveDock;
    private ArrayList<App> beforeMove;
    private HomeCatalogRefresh.Input moveInput;
    private final Runnable confirmHold=()->{
        if(confirmAllowed()&&row<0&&heldPackage.equals("button:"+topEntry())&&!confirmLong){confirmLong=true;String id=topEntry();cancelConfirm();visiblePills.get(topColumn).setPressed(false);if(!"settings".equals(id))openRemoteHomeTools(true,id);return;}
        App app=currentApp();
        if(confirmAllowed()&&app!=null&&app.pkg.equals(heldPackage)&&!confirmLong){confirmLong=true;cancelConfirm();pressDock(false);openAppActions(app);}
    };
    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){if(holiday!=null)holiday.screen(false);clearHomeEvidence();homeHeader.clockActive(false);cancelInputWork();return;}
            boolean wake=Intent.ACTION_SCREEN_ON.equals(i.getAction());
            if(holiday!=null){if(wake)holiday.screen(true);else holiday.check();}
            AutoDiagnosticOperation op=wake?AutoDiagnosticOperation.begin("home_wake",500):null;
            DiagnosticProbe.StallWatch watch=wake?DiagnosticProbe.watchMain("home_wake",op):null;
            try{
                if(wake){
                    op.stage("SCREEN_ON_CALLBACK");
                    if(homeResumeOperation!=null)homeResumeOperation.stage("SCREEN_ON_CALLBACK");
                    homeHeader.clockActive(resumed);homeResumeEvent("home.wake","evidence=screen_on_delivery_not_panel");
                    ChildMobileServer.restore(HomeActivity.this);
                }
                updateClock();if(screensaver!=null){if(Intent.ACTION_TIME_TICK.equals(i.getAction()))screensaver.clockTick();else screensaver.timeChanged();}if(wallpapers!=null)wallpapers.environmentChanged();
            }finally{if(watch!=null)watch.end();if(op!=null)op.finish();}
        }
    };
    private boolean openingUsb;
    private final BroadcastReceiver usbMount=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent event){
            if(!Intent.ACTION_MEDIA_MOUNTED.equals(event.getAction())||event.getData()==null
                ||openingUsb||!desktopSettings.autoOpenUsb()||!screensaverAllowed()||screensaver==null||screensaver.showing()
                ||!HomeGuardState.interactive(context)||!HomeGuardState.unlocked(context))return;
            String path=event.getData().getPath();
            if(!FileTransferSource.removableMount(context,path))return;
            openingUsb=true;saveFocus();
            leaveHome(()->startActivityForResult(settingsIntent(HomeToolsActivity.class)
                .putExtra("home-button","usb").putExtra("mounted-volume",path)
                .putExtra("chinese",chinese),HomeToolsActivity.REQUEST));
        }
    };
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if(Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && i.getBooleanExtra(Intent.EXTRA_REPLACING,false))return;
            if(Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && !i.getBooleanExtra(Intent.EXTRA_REPLACING,false) && i.getData()!=null){String pkg=i.getData().getSchemeSpecificPart();new DockStore(c).remove(pkg);new HomeOrderStore(c).remove(pkg);new HomeVisibilityStore(c).remove(pkg);try{AppCoverStore.get(c).restore(pkg);}catch(java.io.IOException e){Log.w(TAG,"Cover cleanup deferred");}try{new AppFolderStore(c).removeUninstalled(pkg);}catch(java.io.IOException e){Log.w(TAG,"Folder cleanup deferred");}}
            cancelMove();++packageRevision;HomeStartupWarmup.invalidateCatalogSnapshot();
            if(!ready&&!dock.isEmpty()){
                dockPreviewReady=false;
                cancelConfirm();
                cancelFocusRestore("package");
                clearSelected(false);
                dock.clear();
                appAdapter.notifyItemChanged(0);
            }
            if (resumed) loadApps("package");
        }
    };
    private Runnable stopNetworkCallback;
    private final BroadcastReceiver legacyNetworkReceiver=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){updateNetwork();}};

    private int px(float value) { return Math.round(value * unit); }
    private String tr(String zh, String en) { return chinese ? zh : en; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);if(state!=null){quickReturn=state.getString("quick-return","");pendingHomeAction=state.getString("quick-pending","");pendingButtonFocus=state.getString("button-pending-focus","");pendingAppFocus=state.getString("app-pending-focus","");pendingDockFocus=state.getBoolean("quick-return-dock");restoredQuickControls=state.getBundle("inline-quick-controls");}InputDiagnostics.home(this,isHomeIntent(getIntent()),"create");
        Point display=new Point();
        if(Build.VERSION.SDK_INT>=30){
            Rect bounds=getWindowManager().getCurrentWindowMetrics().getBounds();
            display.set(bounds.width(),bounds.height());
        }else if(Build.VERSION.SDK_INT>=17&&(Build.VERSION.SDK_INT<24||!isInMultiWindowMode())){
            getWindowManager().getDefaultDisplay().getRealSize(display);
        }else{
            getWindowManager().getDefaultDisplay().getSize(display);
        }
        unit=Math.min(display.x/960f,display.y/HOME_HEADER_HEIGHT);
        homePageHeight=display.y;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if(Build.VERSION.SDK_INT>=21)getWindow().setNavigationBarColor(Color.BLACK);
        // A Direct Boot HOME must not open credential-protected preferences, media or databases.
        // Recreate after unlock so the normal lifecycle initializes every desktop dependency once.
        if(Build.VERSION.SDK_INT>=24 && !HomeGuardState.unlocked(this)){
            waitingForUnlock=true;
            DiagnosticLog.info("home.locked_wait","credential_storage_not_opened");
            // Match the starting window while user storage is unavailable; no settings or media reads.
            View waiting=new View(this);waiting.setBackgroundResource(R.drawable.home_startup_background);setContentView(waiting);
            androidx.core.content.ContextCompat.registerReceiver(this,unlockReceiver,new IntentFilter(Intent.ACTION_USER_UNLOCKED),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
            resumeAfterUnlock();return;
        }
        BackNavigation.install(this,this::handleBack);
        LegacyHomeKeyService.prepare(this);
        HomeAppCatalog.Defaults config=HomeAppCatalog.defaults(this);
        chinese=config.chinese;
        fixedGreeting=config.fixedGreeting;
        outfit = !chinese ? HomeHeaderView.outfitTypeface(this) : Typeface.create("sans-serif",Typeface.NORMAL);
        SharedPreferences focus=getPreferences(0);
        row = focus.getInt("row", 0);
        homeHintSeen = focus.getBoolean("home-hint-seen", false);
        desktopSettings=new DesktopSettingsStore(this);
        column = focus.getInt("column", 0);
        activePackage = focus.getString("package", "");
        if(state==null && isHomeIntent(getIntent()))resetHomeFocus(true);
        IntentFilter packages=new IntentFilter(Intent.ACTION_PACKAGE_ADDED);packages.addAction(Intent.ACTION_PACKAGE_REMOVED);packages.addAction(Intent.ACTION_PACKAGE_CHANGED);packages.addDataScheme("package");
        registerReceiver(packageReceiver,packages);
        // Build the catalog while inflating views. Publication is posted back to this looper.
        syncHomeAppVisibility();
        if(LegacyIconRecovery.supported()){
            LegacyIconRecovery policy=LegacyIconRecovery.get(this);
            legacyArtwork.prepare(policy);
        }else loadApps("create");
        makeScene();
        loader.execute(()->{try{new QuickControlStore(new java.io.File(getFilesDir(),"quick-controls")).read();}catch(java.io.IOException error){DiagnosticLog.info("quick.controls.preload_failed","use checked read on open");}});
    }

    private void resumeAfterUnlock(){
        if(waitingForUnlock && !unlockRecreateRequested && HomeGuardState.unlocked(this) && !isFinishing()){
            unlockRecreateRequested=true;recreate();
        }
    }
    boolean desktopInitialized(){return !waitingForUnlock;}

    private TextView text(String value, float size, int weight, int color) {
        TextView view = new TextView(this);
        view.setText(value); view.setTextColor(color);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(size));
        Typeface base=chinese ? Typeface.create("sans-serif", Typeface.NORMAL) : outfit;
        view.setTypeface(Build.VERSION.SDK_INT>=28?Typeface.create(base,weight,false):Typeface.create(base,weight>=600?Typeface.BOLD:Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    private void place(FrameLayout parent, View child, float width, float height, float left, float top) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width < 0 ? (int)width : px(width), height < 0 ? (int)height : px(height));
        p.leftMargin = px(left); p.topMargin = px(top); parent.addView(child, p);
    }

    private void makeScene() {
        root = new FrameLayout(this){
            private int displayResume=-1,displayWidth,displayHeight;
            @Override protected void dispatchDraw(Canvas canvas){
                super.dispatchDraw(canvas);
                if(resumed&&(displayResume!=homeResumeSequence||displayWidth!=getWidth()||displayHeight!=getHeight())){
                    displayResume=homeResumeSequence;displayWidth=getWidth();displayHeight=getHeight();
                    if(DiagnosticLog.recording())DiagnosticDisplaySnapshot.home(HomeActivity.this,this,canvas);
                }
            }
        }; root.setBackgroundColor(Color.BLACK); root.setClipChildren(false);
        UiCompat.onDraw(root,()->{
            if(!resumed)return;
            if(homeDrawPending){
                homeDrawPending=false;
                // This callback precedes drawing; it does not establish a frame presented by the TV.
                if(homeResumeOperation!=null)homeResumeOperation.stage("FIRST_DRAW_CALLBACK");
                homeResumeEvent("home.first_draw","evidence=on_draw_callback_only");
                if(SystemClock.uptimeMillis()-homeResumeStarted>=250){
                    homeResumeEvent("home.transition.slow.result","stage=draw_callback evidence=not_presented_frame");
                    DiagnosticProbe.slowResource("home_slow_draw");
                }
            }
            if(ready && !homeReadyDrawn){homeReadyDrawn=true;QuietApplication.notifyHomeFirstDraw(this);scheduleHomeUpdate();scheduleUpdateReminder();scheduleFirstDesktopPrompt();finishHomeEvidence();checkBootApp();if(holiday!=null)holiday.check();}
        });
        setContentView(root);
        // The full-screen opaque root owns every pixel after the system starting window.
        getWindow().setBackgroundDrawable(null);
        wallpapers = new WallpaperController(this, root, unit, chinese);
        topShelf=new TopShelfController(main,new TopShelfContent(this,chinese),this::showTopShelf);
        wallpapers.observeBackdrop(()->{
            if(homeHeader!=null){homeHeader.movie(wallpapers.displayedMovie());homeHeader.wallpaperContrast(wallpapers.staticWeatherHeaderLuminance());}
            if(quickControls!=null)quickControls.refreshBackdrop();
        });
        operationFeedback=OperationFeedback.get(this);operationFeedback.home(wallpapers::drawGlassBackground,()->{
            if(row>0||quickControls!=null||wallCoversList||dockBand==null||dockBand.getChildCount()==0||!dockBand.tile(0).isShown())return 0;
            int[] point=new int[2];dockBand.tile(0).getLocationOnScreen(point);return point[1];
        });
        list = new RecyclerView(this){
            @Override public void draw(Canvas canvas){
                int save=canvas.save();
                canvas.clipRect(0,0,getWidth(),getHeight());
                super.draw(canvas);
                Tile tile=selected;
                if(tile!=null&&tile.getParent()==this&&tile.usesGridFocusLabel()&&cachedShowAllAppsNames){
                    int left=tile.getLeft();
                    canvas.translate(left,tile.getTop());
                    tile.drawAppLabel(canvas,tile.imageHeight(),getPaddingLeft()-left,getWidth()-getPaddingRight()-left,1);
                }
                canvas.restoreToCount(save);
            }
        };
        list.setClipChildren(false); list.setClipToPadding(false);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER); list.setItemAnimator(null);
        list.setVerticalScrollBarEnabled(false); list.setHorizontalScrollBarEnabled(false);
        list.setFocusable(false); list.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        list.setPadding(px(CONTENT_MARGIN),0,px(CONTENT_MARGIN),px(8));
        // The inline panel shares HOME's window; its focus must not scroll the background.
        layout = new GridLayoutManager(this,appColumns){
            @Override protected void calculateExtraLayoutSpace(RecyclerView.State state,int[] extra){
                super.calculateExtraLayoutSpace(state,extra);
                if(BuildConfig.LEGACY_19||state.getItemCount()<=2)return;
                // Keep the header for the return trip. Lay out the first grid row at
                // rest so its first visible frame never has to bind a row of icons.
                extra[0]=Math.max(extra[0],1);
                if(row<=0)extra[1]=Math.max(extra[1],px(APP_TITLE_HEIGHT)+1);
            }
            @Override public boolean supportsPredictiveItemAnimations(){
                // We have no item animator. Predictive layout snaps the retained header
                // back onscreen when a clock tick triggers layout at header.bottom == 0.
                return BuildConfig.LEGACY_19&&super.supportsPredictiveItemAnimations();
            }
            @Override public boolean onRequestChildFocus(RecyclerView parent,RecyclerView.State state,View child,View focused){return quickControlsOpening||quickControls!=null||super.onRequestChildFocus(parent,state,child,focused);}
            @Override public boolean requestChildRectangleOnScreen(RecyclerView parent,View child,Rect rect,boolean immediate,boolean focusedChildVisible){return !quickControlsOpening&&quickControls==null&&super.requestChildRectangleOnScreen(parent,child,rect,immediate,focusedChildVisible);}
        };
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            // Header and spacer occupy one row each. The remaining cells form a uniform grid.
            @Override public int getSpanSize(int position){return position<2?appColumns:1;}
            @Override public int getSpanIndex(int position,int columns){return position<2?0:(position-2)%columns;}
            @Override public int getSpanGroupIndex(int position,int columns){return position<2?position:2+(position-2)/columns;}
        });
        list.setLayoutManager(layout);
        root.addView(list,new FrameLayout.LayoutParams(px(960),-1,Gravity.CENTER_HORIZONTAL));
        list.setOnDragListener((view,event)->tileDrag!=null && event.getLocalState()==tileDrag && tileDrag.handle(event));
        list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int height=Math.max(px(HOME_HEADER_HEIGHT),b-t);
            if(height!=homePageHeight){
                homePageHeight=height;
                list.post(()->appAdapter.notifyItemChanged(0));
            }
        });
        wallpapers.glassSurface(()->{
            WeatherGlassView surface=new WeatherGlassView(this,this::locateWeatherRim,wallpapers);
            // Above the app list, below celebrations, the screensaver and open panels.
            root.addView(surface,root.indexOfChild(list)+1,new FrameLayout.LayoutParams(-1,-1));
            return surface;
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView rv, int dx, int dy) {
                HomePage header=(HomePage)layout.findViewByPosition(0);
                if(header!=null){
                    float fade=Math.max(0,Math.min(1,1+header.getTop()/(float)px(180)));
                    header.fade(fade);
                    // Only moving, visible glass needs new wallpaper samples.
                    if(fade>0f){
                        if(wallpapers.renderingGlass())invalidateMovingGlass();
                    }
                    else if(LegacyIconRecovery.supported()&&wallpapers.liquidDesktop())invalidateGridLabels();
                }
                // Focus and shelf eligibility change only as the header reaches or leaves the top.
                if(dy==0||header==null||header.getTop()>=0||header.getTop()+dy>=0){updateHeaderFocus();updateTopShelf();}
                updateWallpaperBlur(header);
            }
        });
        list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->updateWallpaperBlur());
        homeHeader=new HomeHeaderView(this,unit,chinese,outfit,false);liveHome=new java.lang.ref.WeakReference<>(this);PhoneSettingsSession.get(this).observeConfiguration(phoneConfiguration);
        topButtons=homeHeader.buttons;
        homeHeader.buttonBackdrop(wallpapers,root);List<TextView> pills=homeHeader.pills;for(int i=0;i<pills.size();i++){final int index=i;TextView pill=pills.get(i);pill.setOnClickListener(v->KeyFeedback.clicked(v,()->{if(index<homeHeader.buttonIds.size())executeHomeButton(homeHeader.buttonIds.get(index));}));pill.setOnLongClickListener(v->{if(index<homeHeader.buttonIds.size()&&!"settings".equals(homeHeader.buttonIds.get(index)))openHomeTools(true,homeHeader.buttonIds.get(index));return true;});}
        weather=new WeatherController(this,chinese,(data,message,loading)->{
            homeHeader.weather(data);
            wallpapers.weatherChanged();if(screensaver!=null)screensaver.weatherChanged(data);
        });
        appAdapter=new AppAdapter();list.setAdapter(appAdapter);
        applyDesktopSettings();
        HolidayOverlay celebration=new HolidayOverlay(this,homeHeader);
        root.addView(celebration,new FrameLayout.LayoutParams(-1,-1));
        holiday=new HolidayPlayback(this,main,celebration,this::holidayAvailable,chinese);
        screensaver=new ScreensaverController(this,root,wallpapers,unit,chinese,new ScreensaverController.Host(){
            @Override public boolean allowed(){return screensaverAllowed();}
            @Override public void captureFocus(){if(holiday!=null)holiday.leave();cancelConfirm();cancelFocusRestore("screensaver");if(scrollAnimation!=null)scrollAnimation.cancel();list.stopScroll();saverRow=row;saverColumn=column;saverTop=visiblePills.isEmpty()?null:visiblePills.get(topColumn);saverRestoreColumn=restoreColumn;saverPackage=activePackage;}
            @Override public void restoreFocus(){row=Math.min(saverRow,gridRows());if(row<0&&!rightButtonsVisible)row=0;column=Math.max(0,Math.min(saverColumn,maxColumn(row)));int index=visiblePills.indexOf(saverTop);if(index>=0)topColumn=index;restoreColumn=saverRestoreColumn;activePackage=saverPackage;focusCurrent(false);main.post(HomeActivity.this::returnToQuick);}
            private int beforeWallAccessibility;
            @Override public void desktopVisible(boolean visible,boolean opaqueWall){
                if(!visible)homeHeader.clockActive(false);
                // Keep the hardware display list for the first frame after an opaque wall.
                // Other savers may expose the background while their media is changing.
                boolean covered=!visible&&opaqueWall&&!BuildConfig.LEGACY_19&&list.isHardwareAccelerated();
                if(Build.VERSION.SDK_INT>=19&&covered!=wallCoversList){
                    if(covered)beforeWallAccessibility=list.getImportantForAccessibility();
                    list.setImportantForAccessibility(covered?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:beforeWallAccessibility);
                    list.setAlpha(covered?0f:1f);
                    wallCoversList=covered;
                }
                list.setVisibility(visible||covered?View.VISIBLE:View.INVISIBLE);
                if(visible){
                    // Starting the clock refreshes the greeting, time and date in one pass.
                    homeHeader.clockActive(resumed);
                    homeHeader.movie(wallpapers.displayedMovie());
                    refreshDailyQuote(true);
                }else topShelf.show(null);
            }
            @Override public void weatherDemand(boolean enabled){weather.screensaverWeather(enabled);}
        });
    }

    private boolean refreshDesktopSettingsCache(){
        iconShape=desktopSettings.iconShape();
        String title=desktopSettings.appTitlePosition();
        int scale=desktopSettings.appearance("dock-scale"),zoom=desktopSettings.appearance("dock-magnification");
        boolean magnify=desktopSettings.dockMagnify();
        boolean changed=!title.equals(titlePosition)||scale!=dockScale||zoom!=dockZoom||magnify!=dockMagnify;
        titlePosition=title;dockScale=scale;dockZoom=zoom;dockMagnify=magnify;
        cachedIconRect="rectangle".equals(iconShape);
        cachedIconCircle="circle".equals(iconShape);
        cachedShowAllAppsNames=desktopSettings.showAllAppsNames();
        cachedTitleBelow="below".equals(titlePosition);
        boolean background=desktopSettings.showDockBackground();
        if(cachedShowDockBackground!=background&&dockBand!=null)dockBand.invalidateLabels(true);
        cachedShowDockBackground=background;
        cachedHomeBlur=desktopSettings.adjustment(false,Range.BLUR);
        cachedSecondBlur=desktopSettings.adjustment(true,Range.BLUR);
        cachedHomeBright=desktopSettings.adjustment(false,Range.BRIGHTNESS);
        cachedSecondBright=desktopSettings.adjustment(true,Range.BRIGHTNESS);
        cachedHomeFade=desktopSettings.adjustment(false,Range.FADE);
        cachedSecondFade=desktopSettings.adjustment(true,Range.FADE);
        return changed;
    }
    private void syncWallpaperWeatherDemand(){
        if(weather==null)return;
        boolean selected=WallpaperStore.get(this).weatherEnabled();
        boolean forecast=desktopSettings.showForecast(selected);
        // Pack restoration is asynchronous. The wallpaper needs observations even with a hidden header.
        weather.wallpaperWeather(selected,forecast?homeHeader::apply:null);
    }
    private void syncHomeAppVisibility(){
        boolean showApps=desktopSettings.showHomeApps();
        if(homeAppsVisible!=showApps){homeAppsVisible=showApps;row=0;column=0;activePackage="";}
    }
    private void applyDesktopSettings(){applyDesktopSettings(true);}
    private boolean applyDesktopSettings(boolean restoreFocus){
        Map<String,?> values=getSharedPreferences("desktop-settings",0).getAll();
        if(!restoreFocus&&values.equals(appliedDesktopValues))return false;
        if(appliedDesktopValues!=null&&!Objects.equals(values.get("home-blur-mode"),appliedDesktopValues.get("home-blur-mode")))lastBlurHome=-1;
        appliedDesktopValues=values;
        String oldShape=iconShape;
        boolean oldOutline=focusOutline;
        boolean dockChanged=refreshDesktopSettingsCache();
        boolean shapeChanged=!iconShape.equals(oldShape);
        if(dockChanged||shapeChanged)dockGeometries=null;
        updateWallpaperBlur();
        syncWallpaperWeatherDemand();
        homeHeader.apply(values);
        syncHomeAppVisibility();
        focusOutline=DesktopSettingsStore.FOCUS_OUTLINE.equals(desktopSettings.appFocusStyle());
        if(oldOutline!=focusOutline&&selected!=null)selected.invalidate();
        updateHeroTitle();
        updateHomeHint();
        applyDockAppearance();
        updateHeaderEntries();
        int nextLimit=desktopSettings.appearance(DesktopSettingsStore.SECOND_COLUMNS);
        boolean columnsChanged=appColumns!=nextLimit;
        if(columnsChanged){
            appColumns=nextLimit;
            layout.setSpanCount(appColumns);
            if(row==0)activePackage="";
            else if(row>0){
                restoreAppPosition(false);
                row=Math.min(row,gridRows());
                column=Math.max(0,Math.min(column,maxColumn(row)));
                if(row>0){
                    if(scrollAnimation!=null)scrollAnimation.cancel();
                    list.stopScroll();
                    layout.scrollToPositionWithOffset(2+(row-1)*appColumns,px(APP_TOP));
                }
            }
        }
        if(columnsChanged||shapeChanged||oldOutline!=focusOutline)appAdapter.notifyDataSetChanged();
        else if(dockChanged)appAdapter.notifyItemChanged(0);
        invalidateGridLabels();
        if((restoreFocus||columnsChanged)&&ready&&resumed)focusCurrent(false);else updateTopShelf();
        return true;
    }

    private void updateHeaderEntries(){
        visiblePills=homeHeader.pills.subList(0,homeHeader.buttonIds.size());
        int networkIndex=homeHeader.buttonIds.indexOf("network"),sourceIndex=homeHeader.buttonIds.indexOf("source");
        network=networkIndex<0?null:visiblePills.get(networkIndex);
        inputButton=sourceIndex<0?null:visiblePills.get(sourceIndex);
        topColumn=Math.max(0,Math.min(topColumn,visiblePills.size()-1));
        rightButtonsVisible=!visiblePills.isEmpty();
        topButtons.setVisibility(homeHeader.buttonIds.isEmpty()?View.GONE:View.VISIBLE);
        if(!rightButtonsVisible&&row<0){row=0;column=Math.min(restoreColumn,maxColumn(0));}
    }

    private void updateWallpaperBlur(){updateWallpaperBlur(layout.findViewByPosition(0));}
    private void updateWallpaperBlur(View header){
        float progress=header==null?(layout.findFirstVisibleItemPosition()>0||row>0?1:0):Math.max(0,Math.min(1,-header.getTop()/(float)homePageHeight));
        int home=blurDraft==null?cachedHomeBlur:blurDraft,second=cachedSecondBlur;
        int homeBrightness=brightnessDraft==null?cachedHomeBright:brightnessDraft,secondBrightness=cachedSecondBright;
        int brightness=Math.round(homeBrightness+(secondBrightness-homeBrightness)*progress);
        int fade=Math.round(cachedHomeFade+(cachedSecondFade-cachedHomeFade)*progress);
        // With both radii zero no blur backend or progressive layer consumes the fraction.
        if(home==0&&second==0)progress=0;
        if(home==lastBlurHome&&second==lastBlurSecond&&progress==lastBlurProgress&&brightness==lastBlurBright&&fade==lastBlurFade)return;
        lastBlurHome=home;lastBlurSecond=second;lastBlurProgress=progress;lastBlurBright=brightness;lastBlurFade=fade;
        wallpapers.setDesktopEffects(home,second,progress,brightness,fade);
    }

    private void setPillIcon(TextView pill,int resource){homeHeader.setPillIcon(pill,resource);networkIcon=resource;}
    private void updateClock(){homeHeader.updateClock(fixedGreeting);homeHeader.movie(wallpapers.displayedMovie());refreshDailyQuote(false);}
    private void refreshDailyQuote(boolean retry){
        if(homeHeader==null)return;
        homeHeader.refreshQuote(resumed&&homeHeader.isShown()&&(screensaver==null||!screensaver.showing()),retry);
        if(screensaver!=null)screensaver.refreshQuote(retry);
    }

    private void scheduleHomeUpdate(){
        if(!resumed || !ready || !homeReadyDrawn)return;
        root.removeCallbacks(checkHomeUpdates);root.post(checkHomeUpdates);
    }

    private void updateNetwork() {
        ChildMobileServer.restore(this);
        bootCoordinator.onNetworkChanged();
        refreshDailyQuote(true);
        scheduleHomeUpdate();
        if(wallpapers!=null)wallpapers.environmentChanged();
        if(network==null||network.getVisibility()!=View.VISIBLE)return;
        ConnectivityManager cm=(ConnectivityManager)getApplicationContext().getSystemService(CONNECTIVITY_SERVICE);
        boolean ethernet,wifi;
        if(Build.VERSION.SDK_INT>=23){
            NetworkCapabilities nc=cm.getNetworkCapabilities(cm.getActiveNetwork());
            ethernet=nc!=null && nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            wifi=nc!=null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        }else{
            NetworkInfo active=cm.getActiveNetworkInfo();
            boolean connected=active!=null && active.isConnected();
            ethernet=connected && active.getType()==ConnectivityManager.TYPE_ETHERNET;
            wifi=connected && active.getType()==ConnectivityManager.TYPE_WIFI;
        }
        if(ethernet) {
            network.setContentDescription(tr("有线网络","Ethernet"));setPillIcon(network,R.drawable.ic_ethernet);
        }
        else if(wifi) {
            setPillIcon(network,R.drawable.ic_wifi);
            boolean canReadSsid=Build.VERSION.SDK_INT<23||checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
            String ssid=null;
            if(canReadSsid){
                WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                android.net.wifi.WifiInfo info=wm==null?null:wm.getConnectionInfo();
                if(info!=null)ssid=info.getSSID();
            }
            network.setContentDescription(ssid!=null && !ssid.equals("<unknown ssid>")?ssid.replace("\"", ""):tr("Wi-Fi 已连接","Wi-Fi connected"));
        } else {network.setContentDescription(tr("Wi-Fi 未连接","Wi-Fi offline"));setPillIcon(network,R.drawable.ic_wifi_off);}
    }

    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results){
        super.onRequestPermissionsResult(requestCode,permissions,results);
        if(requestCode==102)DiagnosticLog.info("input.permission.result","granted="+(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED));
        if(requestCode==102 && tvInputs!=null){if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED)tvInputs.openPending();else tvInputs.pendingTvInput=null;}
    }

    @Override protected void onRestart() {
        super.onRestart();
        // API28 releases the window Surface when stopped, but an unchanged visible window
        // can resume without relayout. Re-submit its attributes to restore that Surface.
        if(Build.VERSION.SDK_INT==28)getWindow().setAttributes(getWindow().getAttributes());
    }

    @Override protected void onResume() {
        if(waitingForUnlock){super.onResume();resumeAfterUnlock();return;}
        clearHomeEvidence();homeResumeOperation=AutoDiagnosticOperation.begin("home_resume",1000);
        if(externalLaunchDispatched){if(homeResumeOperation!=null)homeResumeOperation.stage("AFTER_APP_DISPATCH_UNVERIFIED");externalLaunchDispatched=false;}
        DiagnosticProbe.StallWatch watch=DiagnosticProbe.watchMain("home_resume",homeResumeOperation);
        try{resumeHome();}finally{if(watch!=null)watch.end();}
    }

    private void refreshRecentUsage(){
        if(desktopSettings.recentApps()&&Build.VERSION.SDK_INT>=21){
            loader.execute(()->{
                if(RecentApps.importUsage(getApplicationContext()))main.post(()->{
                    if(resumed&&!UiCompat.destroyed(this))loadApps("recent_usage");
                });
            });
        }
    }

    private void resumeHome(){
        openingUsb=false;
        homeResumeStarted=SystemClock.uptimeMillis();++homeResumeSequence;homeDrawPending=true;homeReadyDrawn=false;homeFocusSeen=false;
        homeResumeEvent("home.resume.begin","sincePauseMs="+(homePausedAt==0?-1:homeResumeStarted-homePausedAt));
        super.onResume(); resumed=true;DailyQuote.get(this).observe(dailyQuoteChanged);legacyArtwork.onResume();lastUpdateIdleInput=SystemClock.uptimeMillis();UpdateRepository.get(this).add(homeUpdateListener);
        homeFrameWindow=DiagnosticFrameWindow.watch(getWindow(),homeResumeOperation);
        homeWatchScheduled=homeResumeStarted;main.removeCallbacks(homeTransitionWatch);main.postAtTime(homeTransitionWatch,homeWatchScheduled+700);
        long lifecycleReadyAt=SystemClock.uptimeMillis();
        DesktopRoutes.reconcileVendorIfEnabled(this);
        if(!new HomeProxy(this).allowed(getIntent())){new HomeProxy(this).original(this);finish();}
        if(!systemEntryPending.isEmpty()){systemEntryLifecycle(systemEntryDispatched?"resume_return_unverified":"resume_before_dispatch");systemEntryPending="";}
        BootAppLifecycle.visible(this);
        if(!HomeGuardService.connected())HomeGuardRecovery.ensureBinding(this,"桌面恢复");
        getWindow().getDecorView().post(()->{if(resumed && hasWindowFocus()){new HomeProxy(this).visible(this);if(!isFinishing()){HomeGuardRecovery.visible(this);bootCoordinator.check();}}});
        IntentFilter time=new IntentFilter(Intent.ACTION_TIME_TICK);time.addAction(Intent.ACTION_TIME_CHANGED);time.addAction(Intent.ACTION_TIMEZONE_CHANGED);time.addAction(Intent.ACTION_SCREEN_OFF);time.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(timeReceiver,time);
        IntentFilter media=new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        media.addDataScheme("file");
        registerReceiver(usbMount,media); // ACTION_MEDIA_MOUNTED is a protected system broadcast.
        if(Build.VERSION.SDK_INT>=24)stopNetworkCallback=Api24.observe(this);
        else registerReceiver(legacyNetworkReceiver,new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        long routesReadyAt=SystemClock.uptimeMillis();
        applyDesktopSettings(false);
        if(pendingHomeFocusReset){
            pendingHomeFocusReset=false;
            closeQuickControls(false);
            resetHomeFocus(true);
        }else if(ready)focusCurrent(false);
        updateClock();homeHeader.clockActive(true);updateNetwork();
        long desktopReadyAt=SystemClock.uptimeMillis();
        wallpapers.resume();syncWallpaperWeatherDemand();weather.resume();screensaver.availabilityChanged();
        long mediaReadyAt=SystemClock.uptimeMillis();
        if(quickSettingsOpening){quickSettingsOpening=false;closeQuickControls(false);}
        if(quickControls!=null)quickControls.resume();
        refreshRecentUsage();
        loadApps("resume");
        loader.execute(()->BootHomeActivity.reconcile(getApplicationContext()));
        beginPendingMove();
        if(tvInputs!=null)main.post(tvInputs::openPending);
        main.post(this::openMaintenanceInput);main.post(this::runPendingHomeAction);main.post(this::returnToQuick);
        long finishedAt=SystemClock.uptimeMillis();
        if(homeResumeOperation!=null){
            homeResumeOperation.stage("RESUME_CALLBACK_COMPLETE");
            homeResumeOperation.metric("resume_callback_ms",finishedAt-homeResumeStarted);
            homeResumeOperation.metric("desktop_ms",desktopReadyAt-routesReadyAt);
            homeResumeOperation.metric("media_ms",mediaReadyAt-desktopReadyAt);
        }
        homeResumeEvent("home.resume.end","");
        if(finishedAt-homeResumeStarted>=100){
            homeResumeEvent("home.transition.slow.result","stage=resume_work lifecycleCallbacksMs="+(lifecycleReadyAt-homeResumeStarted)
                +" routesAndReceiversMs="+(routesReadyAt-lifecycleReadyAt)+" desktopMs="+(desktopReadyAt-routesReadyAt)
                +" mediaMs="+(mediaReadyAt-desktopReadyAt)+" remainingMs="+(finishedAt-mediaReadyAt));
            DiagnosticProbe.slowResource("home_slow_resume");
        }
    }

    private void homeResumeEvent(String event,String detail){
        long now=SystemClock.uptimeMillis();
        DiagnosticLog.info(event,"instance="+homeInstance+" resume="+homeResumeSequence+" uptimeMs="+now
            +" elapsedMs="+(homeResumeSequence==0?-1:now-homeResumeStarted)+" resumed="+resumed+" windowFocus="+hasWindowFocus()
            +" ready="+ready+" loadingApps="+catalogRefresh.loading()+" drawPending="+homeDrawPending
            +" screenOnAgeMs="+DiagnosticProbe.wakeAgeMs()+" size="+(root==null?"0x0":root.getWidth()+"x"+root.getHeight())+(detail.isEmpty()?"":" "+detail));
    }

    private String pairingPreparation="";
    private void openMaintenanceInput(){
        if(!resumed||!hasWindowFocus())return;
        SourcePairing pairing=SourcePairing.existing();
        if(pairing!=null&&pairing.pending()){pairingPreparation=pairing.pendingRequest();pairing.preparePending((receipt,launch)->{
            if(!inputActive()||!hasWindowFocus()){pairing.cancel(receipt.owner,true);return;}
            leaveSystemEntryPrepared("input.pairing",()->{pairingPreparation="";pairing.dispatch(this,receipt,launch,()->{
                systemEntryResult("DISPATCHED_UNVERIFIED".equals(receipt.state));
                if(resumed&&"FAILED".equals(receipt.state)){wallpapers.resume();showInputIssue("试切未完成","请回到信号源配置重试。","返回配置");}
            });});
        });return;}
        if(SystemEntryMaintenance.pending()){openMaintenanceEntry();return;}
        DeviceInputProfile.Request request=DeviceInputProfile.consume();if(request.id.isEmpty())return;
        if(Build.VERSION.SDK_INT<21){
            leaveSystemEntry("input.maintenance",()->{
                Context app=getApplicationContext();
                inputWork.submit(()->{HdmiTarget target=HdmiTarget.decode(request.saved);return target==null?null:target.prepare(app);},
                    (launch,failure)->dispatchSavedHdmi(launch,failure,false));
            });
            maintenanceInputRequest=request.token;return;
        }
        if(tvInputs==null)tvInputs=new TvInputs();
        tvInputs.launch(request.id,false,request.token);
    }

    private void openMaintenanceEntry(){
        if(!inputActive()||!hasWindowFocus())return;
        SystemEntryMaintenance.Test test=SystemEntryMaintenance.consume();if(test==null)return;
        cancelInputWork();maintenanceEntryRequest=test.token;
        new BootAppStore(this).userAction("system_entry_test");
        leaveSystemEntryPrepared(test.entry+".maintenance",()->{
            boolean opened=SystemEntryMaintenance.dispatch(this,test);maintenanceEntryRequest="";systemEntryResult(opened);
            if(!opened)wallpapers.resume();
        });
    }

    @Override public void onWindowFocusChanged(boolean focused){
        if(waitingForUnlock){super.onWindowFocusChanged(focused);return;}
        long started=SystemClock.uptimeMillis();
        if(focused&&resumed&&!homeFocusSeen){
            homeFocusSeen=true;
            if(homeResumeOperation!=null)homeResumeOperation.stage("WINDOW_FOCUS_CALLBACK");
            if(started-homeResumeStarted>=500){
                homeResumeEvent("home.transition.slow.result","stage=window_focus_callback evidence=window_callback_not_system_window_timing");
                DiagnosticProbe.slowResource("home_slow_focus");
            }
        }
        homeResumeEvent("home.window_focus","focused="+focused+" "+InputDiagnostics.focus(this));
        try{
            super.onWindowFocusChanged(focused);if(!focused){cancelInputWork(true);bootCoordinator.clear(true);}if(wallpapers!=null)wallpapers.windowFocusChanged(focused);if(screensaver!=null){if(!focused)cancelConfirm();screensaver.availabilityChanged();}systemEntryLifecycle("window_focus="+focused);if(focused && resumed && systemEntryDispatched)systemEntryPending="";if(focused && resumed){runPendingHomeAction();new HomeProxy(this).visible(this);if(!isFinishing()){HomeGuardRecovery.visible(this);bootCoordinator.check();}}
        }finally{homeResumeEvent("home.window_focus.end","focused="+focused+" callbackMs="+(SystemClock.uptimeMillis()-started));}
        updateTopShelf();
        if(holiday!=null)holiday.check();
        if(focused&&resumed){updateClock();updateReminderInteraction();finishHomeEvidence();main.post(this::openMaintenanceInput);}main.post(this::runPendingHomeAction);main.post(this::returnToQuick);
    }

    private final HomeBootCoordinator bootCoordinator = new HomeBootCoordinator(new HomeBootCoordinator.Host() {
        @Override public Activity activity() { return HomeActivity.this; }
        @Override public boolean canLaunch() { return !isFinishing() && resumed && hasWindowFocus() && HomeGuardState.canShow(HomeActivity.this); }
        @Override public boolean homeReadyDrawn() { return homeReadyDrawn; }
        @Override public String tr(String zh, String en) { return HomeActivity.this.tr(zh, en); }
        @Override public void openSavedHdmi() { HomeActivity.this.openSavedHdmi(true); }
        @Override public void launchStartupApp(String pkg) { HomeActivity.this.launchStartupApp(pkg); }
        @Override public void hideFeedback() { if (operationFeedback != null) operationFeedback.hide(); }
    }, main);
    void checkBootApp() { getWindow().getDecorView().post(bootCoordinator::check); }

    private void desktopInput(String reason){
        bootCoordinator.cancelByUser(reason);
        if(automaticInputPending)cancelInputWork();
        ++hdmiLaunchGeneration;
        BootAppStore store=new BootAppStore(this);
        store.cancelHdmiBoot();store.userAction("desktop_input");
        HomeGuardService.bootSourceUserAction(this);
    }
    private void launchStartupApp(String pkg){
        BootAppStore store=new BootAppStore(this);
        String attempt=DiagnosticOperation.nextId(SystemClock.elapsedRealtime());
        leaveHome(()->{try{
            Intent intent=store.launchIntent(pkg);
            if(intent==null){Log.i(BootAppStore.TAG,"target unavailable");wallpapers.resume();OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,tr("自启应用不可用，请在「应用与图标」中重新设置","Startup app unavailable"));return;}
            if(ChildBlockActivity.gate(this,pkg)){Log.i(BootAppStore.TAG,"blocked by child mode");return;}
            if(new HomeGuardState(this).protects(pkg))HomeGuardService.allowOriginal();
            String evidence="attempt="+attempt+" source=boot_app target="+pkg+" "+DiagnosticLog.intent(intent);
            DiagnosticLog.info("app.autostart.request",evidence);
            startActivity(intent);RecentApps.opened(this,pkg);store.dispatched(pkg,pkg+"/");
            Log.i(BootAppStore.TAG,"launch requested");DiagnosticLog.info("app.autostart.dispatched",evidence+" result=dispatched_unverified");
        }catch(RuntimeException e){Log.w(BootAppStore.TAG,"launch rejected");DiagnosticLog.error("app.autostart.failed","attempt="+attempt+" source=boot_app target="+pkg,e);wallpapers.resume();OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,tr("自启应用暂时无法打开","Unable to open startup app"));}});
    }

    private void openSource(){
        BootAppStore store=new BootAppStore(this);
        if(!store.watchTarget().isEmpty()){
            HomeGuardService.bootSourceUserAction(this,"saved_hdmi");openSavedHdmi(false);return;
        }
        JSONObject entry=new SourcePairingStore(this).entry();
        if(entry==null){openHomeTools(false,"source");return;}
        String saved=entry.toString();Context app=getApplicationContext();
        HomeGuardService.bootSourceUserAction(this);
        leaveSystemEntry("input.paired",()->inputWork.submit(()->{
            SourceSearch.Candidate candidate=SourcePairing.preferred(app,entry);return candidate==null?null:candidate.prepare(app,null);
        },(launch,failure)->{
            JSONObject current=new SourcePairingStore(this).entry();
            if(current==null||!saved.equals(current.toString())||!new BootAppStore(this).watchTarget().isEmpty()){systemEntryResult(false);wallpapers.resume();return;}
            dispatchSavedHdmi(launch,failure,false);
        }));
    }
    private void openSavedHdmi(boolean automatic){
        BootAppStore store=new BootAppStore(HomeActivity.this);
        if(automatic&&!store.tested())return;
        String saved=store.watchTarget();int generation=hdmiLaunchGeneration;
        leaveSystemEntry("input.saved",()->{
            automaticInputPending=automatic;Context app=getApplicationContext();
            inputWork.submit(()->{HdmiTarget target=HdmiTarget.decode(saved);return target==null?null:target.prepare(app);},(launch,failure)->{
                if(!inputActive())return;
                BootAppStore current=new BootAppStore(HomeActivity.this);
                if(!saved.equals(current.watchTarget())||automatic&&(generation!=hdmiLaunchGeneration||!current.hdmiBoot()||!current.tested())){automaticInputPending=false;systemEntryResult(false,automatic);wallpapers.resume();return;}
                dispatchSavedHdmi(launch,failure,automatic,saved);
            });
        });
    }
    private void dispatchSavedHdmi(SavedInputLaunch launch,Exception failure,boolean automatic){
        dispatchSavedHdmi(launch,failure,automatic,"");
    }
    private void dispatchSavedHdmi(SavedInputLaunch launch,Exception failure,boolean automatic,String saved){
        if(!inputActive())return;
        if(failure!=null)DiagnosticLog.error("input.prepare.failed",failure);
        if(launch==null||!launch.current(this)){finishSavedHdmi(false,null,automatic,saved);return;}
        if(launch.blocking()){
            HomeGuardService.savedInputSelected(this,automatic);Context app=getApplicationContext();
            inputWork.submit(()->launch.dispatch(app),(opened,error)->{if(inputActive())finishSavedHdmi(Boolean.TRUE.equals(opened),launch,automatic,saved);});
        }else finishSavedHdmi(launch.dispatch(this),launch,automatic,saved);
    }
    private void finishSavedHdmi(boolean opened,SavedInputLaunch launch,boolean automatic,String saved){
        if(!maintenanceInputRequest.isEmpty()){DeviceInputProfile.dispatched(maintenanceInputRequest,opened);maintenanceInputRequest="";}
        automaticInputPending=false;systemEntryResult(opened,automatic);
        if(opened){if(automatic)new BootAppStore(this).dispatched(BootAppStore.HDMI,launch.foregroundComponent());return;}
        HomeGuardService.cancelInputTransition();wallpapers.resume();
        if(!saved.isEmpty()&&saved.equals(new BootAppStore(this).watchTarget())){
            SourcePairing.get(this).defaultFailed(saved);
            showInputIssue(tr("默认信号源切换失败","Default input failed"),
                tr("请重新选择可用的信号源，或在「诊断与反馈」中测试。","Choose an available input or test it in Diagnostics."),tr("信号源配置","Input settings"));
            return;
        }
        showInputIssue(tr("信号源切换未完成","Input switch incomplete"),inputAdvice(tr("信号源暂不可用。","Input unavailable.")));
    }

    @Override protected void onPause() {
        if(holiday!=null)holiday.leave();
        clearHomeEvidence();
        bootCoordinator.clear(false);
        if(operationFeedback!=null)operationFeedback.hide();
        animateHomeReturn=false;
        if(quickControls!=null)quickControls.pause();
        if(folderOverlay!=null&&!folderMenuOpen){
            folderOverlay.dispose();clearFolderPresentation();
        }
        cancelInputWork(true);
        if(waitingForUnlock){super.onPause();return;}
        finishTileDrag();
        cancelConfirm();screensaver.pause();topShelf.show(null);homeHeader.clockActive(false);
        cancelFocusRestore("pause");
        root.removeCallbacks(checkHomeUpdates);main.removeCallbacks(homeTransitionWatch);main.removeCallbacks(showUpdateReminder);main.removeCallbacks(showFirstDesktopPrompt);UpdateRepository.get(this).remove(homeUpdateListener);homeReadyDrawn=false;
        if(!HomeGuardState.canShow(this))new HomeProxy(this).defer(getIntent());
        homePausedAt=SystemClock.uptimeMillis();homeResumeEvent("home.pause","");homeDrawPending=false;
        systemEntryLifecycle("pause");
        ++hdmiLaunchGeneration;new BootAppStore(this).cancelHdmiBoot();BootAppLifecycle.left(this);
        if(dockPress!=null)dockPress.cancel();updateDock(false);
        HomeGuardRecovery.leftHome(this);
        resumed=false;DailyQuote.get(this).forget(dailyQuoteChanged);legacyArtwork.onPause();main.removeCallbacks(confirmHold);heldPackage="";cancelMove();if(scrollAnimation!=null)scrollAnimation.cancel();list.stopScroll();flushFocusSave();wallpapers.pause();weather.pause();
        unregisterReceiver(usbMount);
        unregisterReceiver(timeReceiver);
        if(Build.VERSION.SDK_INT>=24)stopNetworkCallback.run();
        else unregisterReceiver(legacyNetworkReceiver);
        if(inputPopup!=null) inputPopup.closeQuietly();
        super.onPause();
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(wallpapers!=null)wallpapers.trimMemory(level);
        if(level>=ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN&&!resumed&&!waitingForUnlock)releaseTransientArtwork();
    }

    private void releaseTransientArtwork(){
        ++catalogSequence;catalogRefresh.invalidate();
        ready=false;selected=null;dockPreviewReady=false;
        dock.clear();apps.clear();gridTiles.clear();dockBand=null;previewCatalog=Collections.emptyMap();
        if(appAdapter!=null)appAdapter.notifyDataSetChanged();
        if(list!=null)list.getRecycledViewPool().clear();
        if(!loader.isShutdown())loader.execute(artworkCache::clear);
    }

    @Override protected void onDestroy(){
        if(holiday!=null)holiday.close();
        legacyArtwork.onDestroy();
        clearHomeEvidence();
        bootCoordinator.clear(false);
        OperationFeedback.clear(this);main.removeCallbacks(homeTransitionWatch);
        if(liveHome.get()==this)liveHome.clear();inputWork.close();
        if(waitingForUnlock){unregisterReceiver(unlockReceiver);loader.shutdownNow();super.onDestroy();return;}
        if(folderOverlay!=null){folderOverlay.dispose();folderOverlay=null;}
        if(quickControls!=null){quickControls.destroy();quickControls=null;}
        PhoneSettingsSession.get(this).forgetConfiguration(phoneConfiguration);cancelFocusRestore("destroy");
        BootAppLifecycle.destroyed(this);unregisterReceiver(packageReceiver);
        if(legacyArtwork.policy()==null)loader.shutdownNow();else loader.shutdown();screensaver.destroy();topShelf.destroy();wallpapers.destroy();weather.destroy();super.onDestroy();
    }
    @Override protected void onStop(){
        if(quickSettingsOpening){quickSettingsOpening=false;closeQuickControls(false);}
        cancelInputWork();
        if(!waitingForUnlock){
            topShelf.release();
            topShelf.show(null);
            homeResumeEvent("home.stop","");wallpapers.hidden();
        }
        super.onStop();
    }
    @Override protected void onNewIntent(Intent intent){
        boolean home=isHomeIntent(intent);
        AutoDiagnosticOperation op=home&&!waitingForUnlock?AutoDiagnosticOperation.begin("home_intent",500):null;
        DiagnosticProbe.StallWatch watch=op==null?null:DiagnosticProbe.watchMain("home_intent",op);
        try{
            super.onNewIntent(intent);setIntent(intent);InputDiagnostics.home(this,home,"new_intent");
            handleNewIntent(intent,home);
            if(home&&!waitingForUnlock&&homeHeader!=null)updateClock();
        }finally{if(watch!=null)watch.end();if(op!=null)op.finish();}
    }

    private void handleNewIntent(Intent intent,boolean home){
        if(waitingForUnlock){resumeAfterUnlock();return;}
        cancelInputWork();if(home)HomeGuardService.cancelInputTransition();
        if(!new HomeProxy(this).allowed(intent)){new HomeProxy(this).original(this);finish();return;}
        getWindow().getDecorView().post(()->{if(resumed && hasWindowFocus())new HomeProxy(this).visible(this);});
        homeResumeEvent("home.new_intent","home="+home);
        cancelConfirm();
        if(home&&resumed&&screensaver.showing()){
            screensaver.exit(()->{
                if(folderOverlay!=null){folderOverlay.dispose();folderOverlayClosed();}
                closeQuickControls(false);resetHomeFocus(true);
            });
            main.post(this::openMaintenanceInput);main.post(this::runPendingHomeAction);
            return;
        }
        // Activity resume already restores the ordinary HOME background. An active saver must still exit.
        if(!home||resumed&&screensaver.showing()){
            screensaver.pause();if(resumed)wallpapers.resume();screensaver.availabilityChanged();
        }
        if(home&&!resumed)pendingHomeFocusReset=true;
        else if(home){
            if(folderOverlay!=null){folderOverlay.dispose();folderOverlayClosed();}
            closeQuickControls(false);resetHomeFocus(true);
        }
        else if(ready&&resumed)focusCurrent(false);
        main.post(this::openMaintenanceInput);main.post(this::runPendingHomeAction);main.post(this::returnToQuick);
    }

    private boolean isHomeIntent(Intent intent){return (Intent.ACTION_MAIN.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction())) && intent.hasCategory(Intent.CATEGORY_HOME);}

    private void resetHomeFocus(boolean applyFocus){
        finishTileDrag();
        cancelMove();
        if(inputPopup!=null && inputPopup.isShowing())inputPopup.closeQuietly();
        animateHomeReturn=ready&&root.isShown()&&root.getWindowVisibility()==View.VISIBLE&&list.canScrollVertically(-1);
        selectFirstApp(0);
        saveFocus();if(applyFocus)focusCurrent(false);
    }

    private void selectFirstApp(int firstRow){
        row=firstRow;
        column=0;
        // A catalog refresh may arrive before the new selection is drawn.
        pendingAppFocus="";
        activePackage="";
    }

    private AppFolderOverlay folderOverlay;
    private String folderShortcutReturn="";
    private Tile folderSourceTile;
    private boolean folderMenuOpen,folderMoveFocus;
    private boolean wallCoversList;
    private int folderListAccessibility;

    static class App {
        String pkg,label,artworkKey,coverKey; List<App> members; AppFolderArtwork.Shape folderShape; Bitmap compactBanner; ComponentName component; Bitmap banner; int color; boolean nativeIcon,libraryCover,trialArtwork,trialReported;
    }

    private HomeCatalogRefresh.Input catalogInput(){
        return new HomeCatalogRefresh.Input(new DockStore(this).loadFast(),new HomeOrderStore(this).displaySignature(),
            new ChildModeStore(this).revision(),AppCoverStore.get(this).revision(),packageRevision,homeAppsVisible,new HomeVisibilityStore(this).signature()+new AppNameStore(this).signature()+new BootAppStore(this).watchRevision()+":"+desktopSettings.appListSignature()+":"+new AppFolderStore(this).signature()
                +legacyArtwork.signatureSuffix());
    }

    private App buildApp(HomeAppCatalog.Entry entry,PackageManager pm,LegacyIconRecovery recovery,boolean allowLegacyArtwork,boolean grouped,Map<String,Long> updateTimes,boolean useIcon){
        ResolveInfo info=entry.info;if(info==null)return null;
        String pkg=info.activityInfo.packageName;
        String key=new ComponentName(pkg,info.activityInfo.name).flattenToString();
        Long stamp=updateTimes!=null?updateTimes.get(pkg):null;
        if(stamp==null){
            try{stamp=pm.getPackageInfo(pkg,0).lastUpdateTime;}
            catch(PackageManager.NameNotFoundException e){return null;}
        }
        key += ":" + stamp + (useIcon?":icon":":banner");
        AppCoverStore covers=AppCoverStore.get(this);
        String coverKey=covers.key(pkg);
        boolean custom=recovery!=null&&allowLegacyArtwork&&(grouped?recovery.confirmed(pkg,coverKey):recovery.allowed(pkg,coverKey));
        boolean trial=custom&&!grouped&&recovery.trial(pkg,coverKey);
        key+=":cover:"+coverKey+(recovery==null?"":trial?":trial":custom?":confirmed":":stock");
        App cached=artworkCache.get(key);
        // A cache hit can still be on screen. Mutating its label hides the rename from DiffUtil.
        if(cached!=null&&cached.label.equals(entry.label))return cached;
        App app=new App();app.pkg=pkg;app.label=entry.label;app.artworkKey=key;app.coverKey=coverKey;app.nativeIcon=useIcon;
        app.component=new ComponentName(pkg,info.activityInfo.name);
        if(recovery==null){
            app.libraryCover=covers.contain(pkg);app.banner=AppArtwork.load(this,info,stamp,useIcon);
        }else{
            app.banner=custom?AppArtwork.custom(this,pkg,coverKey):null;
            if(app.banner==null){
                if(trial)recovery.completed(pkg,coverKey,false);
                app.banner=AppArtwork.original(this,info,AppArtwork.width(this),useIcon);
            }else{
                app.libraryCover=covers.contain(pkg);app.trialArtwork=trial;
            }
        }
        app.color=sampleColor(app.banner);
        if(app.libraryCover)app.banner=AppArtwork.desktopCover(this,pkg,app.banner);
        return app;
    }

    // Decoding competes with the first traversal and RenderThread on small TV CPUs.
    private static final ThreadPoolExecutor ARTWORK=QuietExecutors.pool("quiet-home-artwork",
            Math.min(2,Runtime.getRuntime().availableProcessors()),15);

    private void loadApps(String reason) {
        final LegacyIconRecovery recovery=legacyArtwork.policy();
        if(LegacyIconRecovery.supported()&&recovery==null)return;
        // finish() rechecks the live inputs. A second snapshot during startup is redundant.
        if(!ready&&catalogRefresh.loading())return;
        final boolean allowLegacyArtwork=legacyArtwork.allowLegacyArtwork();
        final HomeCatalogRefresh.Input requested=catalogInput();
        if(moveSaving)return;
        if(!movingPackage.isEmpty()&&!requested.equals(moveInput))cancelMove();
        if(!catalogRefresh.start(requested))return;
        final int sequence=++catalogSequence;
        final long started=SystemClock.uptimeMillis();
        final boolean previewFirstDock=!ready&&homeAppsVisible&&dock.isEmpty();
        // The initial tiles may be ready before the first traversal. Keep preview and
        // final publication on the same main looper, without waiting behind its draw barrier.
        final Handler publish=!ready&&Build.VERSION.SDK_INT>=28?Handler.createAsync(main.getLooper()):main;
        final int dockLimitSnapshot=desktopSettings.appearance("dock-limit");
        final AppFolderArtwork.Shape folderShape=AppFolderArtwork.Shape.from(desktopSettings.iconShape());
        final boolean useIcon=folderShape!=AppFolderArtwork.Shape.RECTANGLE;
        DiagnosticLog.info("home.catalog.begin","request="+sequence+" reason="+reason);
        final List<String> savedPinned=requested.pinned;
        loader.execute(()->{
            try {
            final long workerStarted=SystemClock.uptimeMillis();
            PackageManager pm=getPackageManager();
            HomeStartupWarmup.StartupSnapshot snapshot=HomeStartupWarmup.catalog(this,!ready&&packageRevision==0);
            HashMap<String,Long> updateTimes=snapshot.updateTimes;
            AppFolderStore.State folders=new AppFolderStore(this).read();
            ArrayList<HomeAppCatalog.Entry> catalog=new HomeAppCatalog(this).load(folders.catalogPins(savedPinned),false,snapshot.launchable);
            final List<String> pinned=HomeAppCatalog.pinnedIds(folders.project(catalog),savedPinned);
            final long catalogLoadedAt=SystemClock.uptimeMillis();
            boolean includeWatchTv=desktopSettings.showWatchTv();
            App watchApp=null;
            if(includeWatchTv){watchApp=new App();watchApp.pkg=HomeAppCatalog.WATCH_TV;watchApp.label=tr("看电视","Watch TV");watchApp.banner=HomeEntryArtwork.render(this,watchApp.label,watchApp.pkg);watchApp.color=HomeEntryArtwork.WATCH_TV_COLOR;}
            ArrayList<App> found=new ArrayList<>();
            HashMap<String,App> freshCache=new HashMap<>();
            HashMap<String,App> prebuilt=new HashMap<>();
            Runnable dockPreview=null;
            if(previewFirstDock&&dockLimitSnapshot>0&&!pinned.isEmpty()){
                HashMap<String,HomeAppCatalog.Entry> entriesById=new HashMap<>(catalog.size());
                for(HomeAppCatalog.Entry entry:catalog)if(entry.info!=null)entriesById.put(entry.id,entry);
                ArrayList<App> previewDock=new ArrayList<>(Math.min(pinned.size(),dockLimitSnapshot));
                for(String pkg:pinned){
                    if(previewDock.size()>=dockLimitSnapshot)break;
                    if(AppFolderStore.isFolder(pkg))continue;
                    if(HomeAppCatalog.WATCH_TV.equals(pkg)&&includeWatchTv){previewDock.add(watchApp);continue;}
                    HomeAppCatalog.Entry entry=entriesById.get(pkg);
                    if(entry==null)continue;
                    App app=buildApp(entry,pm,recovery,allowLegacyArtwork,folders.enabled&&folders.member(entry.id)!=null,updateTimes,useIcon);
                    if(app!=null){prebuilt.put(pkg,app);previewDock.add(app);}
                }
                if(!previewDock.isEmpty()){
                    final long previewReadyAt=SystemClock.uptimeMillis();
                    dockPreview=()->{
                        if(UiCompat.destroyed(this)||ready||catalogSequence!=sequence||!catalogRefresh.inFlight(requested))return;
                        if(requested.packages!=packageRevision)return;
                        cancelFocusRestore("dock_preview");
                        dock.clear();dock.addAll(previewDock);dockPreviewReady=true;
                        appAdapter.notifyItemChanged(0);
                        if(row==0){
                            if(!activePackage.isEmpty())restoreAppPosition(true);
                            column=Math.max(0,Math.min(column,dock.size()-1));
                        }
                        if(resumed&&row<=0)focusCurrent(false);
                        DiagnosticLog.info("home.catalog.dock_preview","request="+sequence+" elapsedMs="+(previewReadyAt-started)+" dockCount="+previewDock.size());
                    };
                    publish.post(dockPreview);
                }
            }
            HashMap<String,App> members=new HashMap<>();
            // Keep catalog order regardless of worker completion order. Only the loader mutates caches.
            App[] built=new App[catalog.size()];
            QuietExecutors.forEachIndex(catalog.size()<4?null:ARTWORK,catalog.size(),idx->{
                HomeAppCatalog.Entry entry=catalog.get(idx);
                if(entry.info==null)return;
                App preview=prebuilt.get(entry.id);
                built[idx]=preview!=null?preview:buildApp(entry,pm,recovery,allowLegacyArtwork,
                        folders.enabled&&folders.member(entry.id)!=null,updateTimes,useIcon);
            });
            for(App app:built){
                if(app==null)continue;
                freshCache.put(app.artworkKey,app);
                boolean grouped=folders.enabled&&folders.member(app.pkg)!=null;
                if(grouped)members.put(app.pkg,app);else found.add(app);
            }
            if(folders.enabled){
                for(AppFolderStore.Folder folder:folders.folders.values()){
                    App app=new App();app.pkg=folder.id;app.label=folder.name;app.color=0xffaab9c4;app.folderShape=folderShape;
                    ArrayList<App> contents=new ArrayList<>();
                    ArrayList<Bitmap> thumbs=new ArrayList<>();
                    StringBuilder key=new StringBuilder(folder.id).append(':').append(folderShape);
                    for(String pkg:folder.apps){
                        App member=members.get(pkg);
                        if(member==null)continue;
                        contents.add(member);thumbs.add(member.banner);
                        key.append(':').append(member.artworkKey).append(':').append(member.label);
                    }
                    app.members=Collections.unmodifiableList(contents);app.artworkKey=key.toString();
                    App cached=artworkCache.get(app.artworkKey);
                    if(cached!=null){app.banner=cached.banner;app.compactBanner=cached.compactBanner;}
                    else{
                        app.banner=AppFolderArtwork.render(thumbs,false,folderShape);
                        app.compactBanner=thumbs.size()>2?AppFolderArtwork.render(thumbs,true,folderShape):app.banner;
                    }
                    freshCache.put(app.artworkKey,app);found.add(app);
                }
            }
            artworkCache.clear();artworkCache.putAll(freshCache);
            if(includeWatchTv)found.add(0,watchApp);
            // Keep the complete saved order; visibility is projected only when drawing the grid.
            ArrayList<String> defaults=appIds(found);
            ArrayList<String> gridOrder=new HomeOrderStore(this).order(defaults,updateTimes.isEmpty()?null:updateTimes.keySet());
            // A queued preview would repeat focus, binding and artwork work in the same frame.
            // A preview already dispatched on a slow load remains usable until publication.
            if(dockPreview!=null)publish.removeCallbacks(dockPreview);
            final long preparedAt=SystemClock.uptimeMillis();
            publish.post(()->{
                if(UiCompat.destroyed(this)||catalogSequence!=sequence)return;
                long applyStarted=SystemClock.uptimeMillis();
                if(!catalogRefresh.finish(catalogInput())){
                    DiagnosticLog.info("home.catalog.stale","request="+sequence+" elapsedMs="+(SystemClock.uptimeMillis()-started));
                    if(resumed||root.getWindowVisibility()==View.VISIBLE)loadApps("changed_during_load");return;
                }
                ArrayList<App> nextDock=new ArrayList<>(),nextApps=new ArrayList<>();
                fullAppOrder.clear();fullAppOrder.addAll(gridOrder);
                HashMap<String,App> byId=new HashMap<>();for(App app:found)byId.put(app.pkg,app);
                int dockLimit=desktopSettings.appearance("dock-limit");
                for(String pkg:pinned)if(nextDock.size()<dockLimit&&byId.containsKey(pkg))nextDock.add(byId.get(pkg));
                for(String id:HomeAppCatalog.gridIds(gridOrder,pinned,dockLimit,homeAppsVisible,desktopSettings.hideHomeAppsOnSecondScreen()))nextApps.add(byId.get(id));
                if(folderOverlay!=null)folderOverlay.refresh(byId.get(folderOverlay.folderId()));
                previewCatalog=Collections.unmodifiableMap(byId);previewCatalogRevision=packageRevision;homeHeader.refreshFolderShortcut();
                // Keep an actionable empty state on HOME, without saving it as a pinned app.
                if(homeAppsVisible&&nextDock.isEmpty()){
                    App add=new App();add.pkg=ADD_DOCK_ENTRY;add.label=tr("添加常用应用","Add favorite apps");
                    add.banner=HomeEntryArtwork.addFavorite(add.label);add.color=UiPalette.FAINT;nextDock.add(add);
                }
                boolean dockChanged=!sameApps(dock,nextDock),gridChanged=!sameApps(apps,nextApps);
                if(dockChanged||gridChanged){
                    cancelFocusRestore("catalog_changed");
                    // Diff the adapter positions, including its fixed header and spacer.
                    ArrayList<App> previous=apps;
                    DiffUtil.DiffResult diff=gridChanged&&!previous.isEmpty()?DiffUtil.calculateDiff(new DiffUtil.Callback(){
                        @Override public int getOldListSize(){return previous.size()+2;}
                        @Override public int getNewListSize(){return nextApps.size()+2;}
                        @Override public boolean areItemsTheSame(int a,int b){return a<2||b<2?a==b:previous.get(a-2).pkg.equals(nextApps.get(b-2).pkg);}
                        @Override public boolean areContentsTheSame(int a,int b){return a<2||sameApp(previous.get(a-2),nextApps.get(b-2));}
                    }):null;
                    if(dockChanged)dock=nextDock;
                    if(gridChanged)apps=nextApps;
                    if(dockChanged)appAdapter.notifyItemChanged(0);
                    if(diff!=null)diff.dispatchUpdatesTo(appAdapter);
                    else if(gridChanged)appAdapter.notifyItemRangeInserted(2,nextApps.size());
                }
                boolean appFocusPending=!pendingAppFocus.isEmpty();
                if(appFocusPending)activePackage=pendingAppFocus;
                if(row>=0){
                    // Removed favorites still exist in the grid; keep the original slot instead of following them.
                    if(!keepAppActionPositionUntilRefresh&&!activePackage.isEmpty()) {
                        boolean foundInDock=row==0&&homeAppsVisible&&restoreAppPosition(true);
                        if(!foundInDock&&(!folderMoveFocus||row>0))restoreAppPosition(false);
                    }
                    row=Math.max(0,Math.min(row,gridRows()));column=Math.min(column,maxColumn(row));
                }
                pendingAppFocus="";keepAppActionPositionUntilRefresh=false;folderMoveFocus=false;
                boolean first=!ready;dockPreviewReady=false;ready=true;
                updateHomeHint();
                if(screensaver!=null)screensaver.availabilityChanged();
                if(resumed&&(first||dockChanged||gridChanged||appFocusPending))focusCurrent(false);
                if(first)main.post(this::returnToQuick);
                beginPendingMove();
                long appliedAt=SystemClock.uptimeMillis();
                DiagnosticLog.info("home.catalog.applied","request="+sequence+" elapsedMs="+(appliedAt-started)
                    +" workerQueueMs="+(workerStarted-started)+" catalogMs="+(catalogLoadedAt-workerStarted)+" prepareMs="+(preparedAt-catalogLoadedAt)
                    +" queueMs="+(applyStarted-preparedAt)+" applyMs="+(appliedAt-applyStarted)+" dockChanged="+dockChanged+" gridChanged="+gridChanged);
                Log.i(TAG,"Loaded dock="+dock.size()+" apps="+apps.size());
            });
            } catch (RuntimeException e) {
                main.post(()->{
                    if(catalogSequence!=sequence||UiCompat.destroyed(this))return;
                    catalogRefresh.failed();
                    if(!ready)dockPreviewReady=false;
                    Log.w(TAG,"App refresh failed; retaining current tiles",e);
                    DiagnosticLog.error("app.catalog.failed",e);
                    // Requests coalesced during loading still need their own attempt.
                    if((resumed||root.getWindowVisibility()==View.VISIBLE)&&!requested.equals(catalogInput())){
                        loadApps("changed_during_failure");
                    }else{
                        pendingAppFocus="";
                        if(resumed&&ready)focusCurrent(false);
                    }
                });
            }
        });
    }


    private static boolean sameApp(App a,App b){return a.pkg.equals(b.pkg)&&a.label.equals(b.label)&&Objects.equals(a.component,b.component)&&Objects.equals(a.artworkKey,b.artworkKey);}
    private static boolean sameApps(List<App> a,List<App> b){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++)if(!sameApp(a.get(i),b.get(i)))return false;return true;}

    static int sampleColor(Bitmap bitmap) {
        int sw=bitmap.getWidth(),sh=bitmap.getHeight();
        if(sw<=0||sh<=0)return UiPalette.FAINT;
        // Filtering and sample positions determine the focus color on HOME and in previews.
        Bitmap sampled=bitmap;
        if(sw>48||sh>48){
            float scale=Math.min(48f/sw,48f/sh);
            sampled=Bitmap.createScaledBitmap(bitmap,Math.max(1,Math.round(sw*scale)),Math.max(1,Math.round(sh*scale)),true);
        }
        int w=sampled.getWidth(),h=sampled.getHeight();
        int[] pixels;
        try{
            pixels=new int[w*h];
            sampled.getPixels(pixels,0,w,0,0,w,h);
        }finally{
            if(sampled!=bitmap)sampled.recycle();
        }
        double best=0;int chosen=UiPalette.FAINT;
        float[] hsv=new float[3];
        int step=Math.max(1,Math.min(w,h)/16);
        for(int y=0;y<h;y+=step)for(int x=0;x<w;x+=step){
            int color=pixels[y*w+x];Color.colorToHSV(color,hsv);
            double score=hsv[1]*hsv[2];
            if(hsv[2]>.15 && hsv[2]<.98 && score>best){best=score;chosen=color;}
        }
        return chosen;
    }

    private HomeFocusNavigation.Layout focusLayout(){
        return new HomeFocusNavigation.Layout(
            visiblePills.size(),dock.size(),apps.size(),appColumns,homeAppsVisible,rightButtonsVisible);
    }
    private int gridRows(){return HomeFocusNavigation.gridRows(apps.size(),appColumns);}
    private int maxColumn(int r){return HomeFocusNavigation.maxColumn(r,focusLayout());}

    private int appIndex(List<App> values,String id){
        for(int i=0;i<values.size();i++)if(id.equals(values.get(i).pkg))return i;
        return -1;
    }
    private boolean restoreAppPosition(boolean inDock){
        int index=appIndex(inDock?dock:apps,activePackage);
        if(index>=0)appPosition(inDock,index);
        return index>=0;
    }
    private void appPosition(boolean inDock,int index){
        row=inDock?0:1+index/appColumns;
        column=inDock?index:index%appColumns;
    }
    private void saveFocus(){
        if(row<0)return;
        main.removeCallbacks(saveFocusTask);
        main.postDelayed(saveFocusTask,500L);
    }
    private void flushFocusSave(){
        main.removeCallbacks(saveFocusTask);
        if(row>=0)getPreferences(0).edit().putInt("row",row).putInt("column",column).putString("package",activePackage).apply();
    }

    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("quick-return",quickReturn);state.putString("quick-pending",phoneActionAuthority==null?pendingHomeAction:"");state.putString("button-pending-focus",pendingButtonFocus);state.putString("app-pending-focus",pendingAppFocus);state.putBoolean("quick-return-dock",pendingDockFocus);if(quickControls!=null&&!quickSettingsOpening){Bundle quick=new Bundle();quickControls.save(quick);state.putBundle("inline-quick-controls",quick);}else if(restoredQuickControls!=null)state.putBundle("inline-quick-controls",restoredQuickControls);}

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==HomeToolsActivity.REQUEST&&result==RESULT_OK&&data!=null){
            // Focus-only results have no action. Idle checks can run before either posted callback.
            String action=data.getStringExtra("home-action");
            pendingHomeAction=action==null?"":action;
            pendingButtonFocus=data.getStringExtra("focus-button");if(pendingButtonFocus==null)pendingButtonFocus="";
            pendingDockFocus=data.getBooleanExtra("focus-dock",false);
            if(data.hasExtra("quick-return")){
                String target=data.getStringExtra("quick-return");quickReturn=target==null?"":target;
            }else if(data.getBooleanExtra("quick-origin",false)&&action!=null)quickReturn=action;
            main.post(this::runPendingHomeAction);main.post(this::returnToQuick);
        }
        if(request==HomeAppActionsActivity.REQUEST){
            if(folderMenuOpen){
                folderMenuOpen=false;
                if(result==RESULT_OK)loadApps("folder_member_changed");
                return;
            }
            appMenuReturned=true;
            if(result==RESULT_OK&&data!=null){
                pendingFeedback=data.getStringExtra("feedback");if(pendingFeedback==null)pendingFeedback="";pendingFeedbackSuccess=data.getBooleanExtra("feedback-success",true);
                String action=data.getStringExtra("action");
                if("move".equals(action)){
                    pendingMove=data.getStringExtra("package");pendingMoveDock=data.getBooleanExtra("dock",false);
                }else{
                    if(HomeAppActionsActivity.DOCK_REPLACED.equals(action))row=0;
                    folderMoveFocus="folder-moved".equals(action);
                    activePackage=data.getStringExtra("package");if(activePackage==null)activePackage="";
                    pendingAppFocus=activePackage;keepAppActionPositionUntilRefresh=activePackage.isEmpty();++packageRevision;
                }
            }
        }
        if(request==WallpaperFilesActivity.REQUEST&&result==Activity.RESULT_OK&&data!=null&&wallpapers!=null)getWindow().getDecorView().post(()->{if(!isFinishing()&&!UiCompat.destroyed(this))wallpapers.imported(data.getStringExtra("wallpaper"));});
    }
    public void handleBack(){
        cancelInputWork();
        cancelConfirm();
        if(bootCoordinator.cancelByUser("back_key")){KeyFeedback.returned(this);return;}
        if(folderOverlay!=null){folderOverlay.close(null);return;}
        if(quickControls!=null){quickControls.back();return;}
        if(screensaver!=null&&screensaver.showing()){screensaver.key(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK));return;}
        if(tileDrag!=null){finishTileDrag();return;}
        if(moveSaving)return;
        if(!movingPackage.isEmpty()){cancelMove();KeyFeedback.returned(this);return;}
        if(inputPopup!=null&&inputPopup.isShowing()){inputPopup.closeQuietly();KeyFeedback.returned(this);}
        else if(row>0){selectFirstApp(0);focusCurrent(true);KeyFeedback.returned(this);}
    }
    private void openAppActions(App app){
        if(app==null||moveSaving||!pendingAppFocus.isEmpty())return;saveFocus();markHomeHintSeen();KeySounds.play(this,KeySoundPolicy.CONFIRM);
        int x=getResources().getDisplayMetrics().widthPixels/2,y=px(280);
        int[] location=new int[2];
        Rect cardBounds=new Rect();
        if(row==0&&hasCurrentDockTiles()&&column<dock.size()){
            // Dock focus can update on the next frame. Use the target card's layout.
            DockLayout geometry=dockGeometry(column);
            dockBand.getLocationOnScreen(location);
            x=location[0]+px(geometry.x[column]-CONTENT_MARGIN+geometry.cardWidth[column]/2f);
            y=location[1]+px(geometry.artworkTop(column,cachedShowDockBackground));
        }else if(row>0){
            RecyclerView.ViewHolder holder=list.findViewHolderForAdapterPosition(2+(row-1)*appColumns+column);
            Tile tile=holder!=null&&holder.itemView instanceof Tile?(Tile)holder.itemView:selected;
            if(tile!=null&&tile.showLabel&&tile.app!=null&&tile.app.pkg.equals(app.pkg)
                    &&androidx.core.view.ViewCompat.isAttachedToWindow(tile)&&tile.getGlobalVisibleRect(cardBounds)){
                tile.getRootView().getLocationOnScreen(location);
                cardBounds.offset(location[0],location[1]);
            }else cardBounds.setEmpty();
        }
        Intent intent=new Intent(this,HomeAppActionsActivity.class).putExtra("package",app.pkg).putExtra("dock",row==0)
            .putExtra("add",ADD_DOCK_ENTRY.equals(app.pkg))
            .putExtra("anchor-x",x).putExtra("anchor-y",y);
        if(!cardBounds.isEmpty())intent.putExtra("anchor-bounds",cardBounds);
        boolean preservePreview=row==0&&topShelf.showing(TopShelfContent.source(app.pkg));
        addSettingsBackdrop(intent,preservePreview&&AppFolderStore.isFolder(app.pkg));
        cancelInputWork();
        if(!preservePreview)topShelf.show(null);
        prepareWallpaperForLeave(()->{
            startActivityForResult(intent,HomeAppActionsActivity.REQUEST);
            // The menu is translucent. Keep the sampled preview on HOME during window focus loss.
            if(preservePreview)topShelf.hold();
        });
    }
    private Intent settingsIntent(Class<?> page){return addSettingsBackdrop(new Intent(this,page).putExtra("home-network-icon",networkIcon));}
    /** Reuse the rendered catalog only while it still describes the current desktop. */
    static HomePreviewCache.Scene previewScene(HomePreviewCache.Key key,int columns,String shape){
        HomeActivity home=liveHome.get();
        if(home==null||home.waitingForUnlock||!home.ready||UiCompat.destroyed(home)||!home.catalogRefresh.current(home.catalogInput()))return null;
        HomePreviewCache.Key current=HomePreviewCache.Key.read(home,home.chinese,HomePreviewCache.get(home).packages());
        if(!key.apps.equals(current.apps)||!key.configuration.equals(current.configuration)||!shape.equals(home.desktopSettings.iconShape()))return null;
        Map<String,App> available=home.previewCatalog;
        List<Bitmap> art=new ArrayList<>(),gridArt=new ArrayList<>();List<String> names=new ArrayList<>(),gridNames=new ArrayList<>(),ids=new ArrayList<>(),gridIds=new ArrayList<>();
        for(String id:key.apps.pinned){App app=available.get(id);if(app!=null){if(app.trialArtwork)return null;art.add(app.banner);names.add(app.label);ids.add(id);}}
        for(String id:HomePreviewView.previewGridIds(home.appIds(home.apps),columns,shape)){App app=available.get(id);if(app.trialArtwork)return null;gridArt.add(app.banner);gridNames.add(app.label);gridIds.add(id);}
        return new HomePreviewCache.Scene(key,art,names,gridArt,gridNames,ids,gridIds);
    }
    static void drawDesktopWallpaper(Canvas canvas,Paint paint){
        HomeActivity home=liveHome.get();
        if(home==null||!home.ready||home.waitingForUnlock||UiCompat.destroyed(home)||home.root.getWidth()==0){
            canvas.drawColor(LiquidGlassMaterial.LIQUID_PAGE_FALLBACK);
        }else home.wallpapers.drawGlassBackground(canvas,paint);
    }
    static Bitmap previewSnapshot(){
        HomeActivity home=liveHome.get();
        if(home==null||!home.ready||home.waitingForUnlock||UiCompat.destroyed(home)||home.root.getWidth()==0||home.root.getHeight()==0)return null;
        Bitmap image=Bitmap.createBitmap(480,Math.max(1,Math.round(480f*home.root.getHeight()/home.root.getWidth())),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);canvas.scale(image.getWidth()/(float)home.root.getWidth(),image.getHeight()/(float)home.root.getHeight());
        home.wallpapers.drawDockBackground(canvas,new Paint(Paint.FILTER_BITMAP_FLAG));home.drawSnapshotView(home.list,canvas);return image;
    }
    static void seedPreviewBackground(WallpaperController target){HomeActivity home=liveHome.get();if(home!=null&&!home.waitingForUnlock&&!UiCompat.destroyed(home))target.seedPreview(home.wallpapers);}
    static final class LiveBackdrop {
        final Bitmap image;
        final boolean preblurred;
        LiveBackdrop(Bitmap image,boolean preblurred){this.image=image;this.preblurred=preblurred;}
    }
    static LiveBackdrop liveBackdrop(String expectedWallpaperKey){
        HomeActivity home=liveHome.get();
        if(home==null||home.waitingForUnlock||UiCompat.destroyed(home)||home.wallpapers==null||home.root==null||home.root.getWidth()<1||home.root.getHeight()<1)return null;
        if(!GlassStyle.get(home).rendering()||!home.wallpapers.hasBackdropFrame())return null;
        if(expectedWallpaperKey!=null&&!expectedWallpaperKey.isEmpty()&&!expectedWallpaperKey.equals(home.wallpapers.displayedBackdropKey()))return null;
        Bitmap image=Bitmap.createBitmap(320,Math.max(1,Math.round(320f*home.root.getHeight()/home.root.getWidth())),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);canvas.scale(image.getWidth()/(float)home.root.getWidth(),image.getHeight()/(float)home.root.getHeight());
        home.wallpapers.drawDockBackground(canvas,new Paint(Paint.FILTER_BITMAP_FLAG));
        return new LiveBackdrop(image,home.wallpapers.backdropPreblurred());
    }
    private Intent addSettingsBackdrop(Intent intent){return addSettingsBackdrop(intent,false);}
    private Intent addSettingsBackdrop(Intent intent,boolean blurPreview){
        if(!GlassStyle.get(this).rendering()||root==null||root.getWidth()<1||root.getHeight()<1||wallpapers==null||!wallpapers.hasBackdropFrame())return intent;
        // Reuse bounded prepared wallpaper pixels without copying the native 4K output.
        Bitmap backdrop=Bitmap.createBitmap(320,Math.max(1,Math.round(320f*root.getHeight()/root.getWidth())),Bitmap.Config.ARGB_8888);
        Canvas backdropCanvas=new Canvas(backdrop);backdropCanvas.scale(backdrop.getWidth()/(float)root.getWidth(),backdrop.getHeight()/(float)root.getHeight());
        wallpapers.drawDockBackground(backdropCanvas,new Paint(Paint.FILTER_BITMAP_FLAG));
        boolean preblurred=wallpapers.backdropPreblurred();
        if(blurPreview){SettingsSheetBackdrop.gaussian(backdrop,5f);preblurred=true;}
        intent.putExtra("backdrop-key",HomePreviewCache.get(this).keepSettingsBackdrop(backdrop,preblurred));
        return intent;
    }
    private ArrayList<String> appIds(List<App> values){ArrayList<String> ids=new ArrayList<>();for(App app:values)ids.add(app.pkg);return ids;}
    private void beginPendingMove(){
        if(pendingMove==null||pendingMove.isEmpty()||!resumed||!ready||catalogRefresh.loading())return;
        if(!pendingMoveDock&&desktopSettings.recentApps()){pendingMove="";return;}
        int index=appIndex(pendingMoveDock?dock:apps,pendingMove);
        if(index>=0){
            beginMove(pendingMove,pendingMoveDock,catalogInput());
            cancelConfirm();screensaver.availabilityChanged();appPosition(moveDock,index);appAdapter.notifyItemChanged(moveDock?0:index+2);focusCurrent(false);
            String hint=list.isInTouchMode()?tr("轻点目标位置  返回取消","Tap a destination  Back to cancel")
                :tr("方向键移动  确定放下  返回取消","Move with arrows  OK to save  Back to cancel");
            OperationFeedback.get(this).show(OperationFeedback.Kind.INFO,hint);
        }pendingMove="";
    }
    private void beginMove(String pkg,boolean inDock,HomeCatalogRefresh.Input input){
        moveDock=inDock;
        movingPackage=pkg;
        beforeMove=new ArrayList<>(inDock?dock:apps);
        moveInput=input;
        activePackage=pkg;
    }
    private void moveSelected(int dx,int dy){
        ArrayList<App> values=moveDock?dock:apps;int from=appIndex(values,movingPackage);
        int target=moveDock?Math.max(0,Math.min(values.size()-1,from+dx)):HomeOrderStore.moveTarget(from,values.size(),appColumns,dx,dy);
        if(from<0||target==from||moveDock&&dy!=0)return;
        moveToIndex(values,from,target);
    }
    private void moveToIndex(ArrayList<App> values,int from,int target){
        HomeOrderStore.move(values,from,target);activePackage=movingPackage;appPosition(moveDock,target);
        if(moveDock)appAdapter.notifyItemChanged(0);else appAdapter.notifyItemMoved(from+2,target+2);
        focusCurrent(false);KeyFeedback.moved(this);
    }
    private void placeAt(Tile tile){
        boolean destinationInDock=!tile.showLabel;
        if(moveSaving || destinationInDock!=moveDock)return;
        ArrayList<App> values=moveDock?dock:apps;
        int from=appIndex(values,movingPackage), target=values.indexOf(tile.app);
        if(from<0 || target<0)return;
        if(from!=target)moveToIndex(values,from,target);
        saveMove();
    }
    private void cancelMove(){
        if(movingPackage.isEmpty()||moveSaving)return;
        if(moveDock)dock=beforeMove;else apps=beforeMove;
        activePackage=movingPackage;appPosition(moveDock,Math.max(0,appIndex(beforeMove,activePackage)));
        movingPackage="";beforeMove=null;screensaver.availabilityChanged();
        if(appAdapter!=null){if(moveDock)appAdapter.notifyItemChanged(0);else appAdapter.notifyItemRangeChanged(2,apps.size());focusCurrent(false);}
    }
    private void saveMove(){
        if(movingPackage.isEmpty()||moveSaving)return;
        if(!moveInput.equals(catalogInput())){cancelMove();loadApps("move_stale");return;}
        final boolean inDock=moveDock;final ArrayList<String> ids=appIds(inDock?dock:apps),defaults=inDock?null:new ArrayList<>(fullAppOrder);moveSaving=true;
        loader.execute(()->{
            boolean saved;
            try{synchronized(DesktopSettingsStore.MUTATIONS){saved=moveInput.equals(catalogInput())&&(inDock?new DockStore(this).saveOrder(HomeOrderStore.merge(new DockStore(this).load(),ids)):new HomeOrderStore(this).save(HomeOrderStore.merge(defaults,ids),defaults,false));}}catch(RuntimeException e){saved=false;}
            final boolean success=saved;main.post(()->{moveSaving=false;if(UiCompat.destroyed(this))return;if(success){
                    movingPackage="";beforeMove=null;screensaver.availabilityChanged();
                    if(inDock)appAdapter.notifyItemChanged(0);else invalidateGridLabels();
                    focusCurrent(false);
                }else cancelMove();
                loadApps("move_saved");OperationFeedback.get(this).show(success?OperationFeedback.Kind.SUCCESS:OperationFeedback.Kind.ERROR,success?"顺序已自动保存":"保存失败，已恢复原顺序");});
        });
    }
    // Public Activity override; AndroidX core marks its inherited bridge class library-only.
    @android.annotation.SuppressLint("RestrictedApi")
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(holiday!=null&&event.getAction()==KeyEvent.ACTION_DOWN)holiday.input();
        if(waitingForUnlock)return event.getKeyCode()==KeyEvent.KEYCODE_BACK||super.dispatchKeyEvent(event);
        return InputDiagnostics.dispatch(this,event,"home_window",()->dispatchObservedKey(event));
    }
    private boolean dispatchObservedKey(KeyEvent event){
        if(!waitingForUnlock)updateReminderInteraction();
        if(!waitingForUnlock&&screensaver!=null){
            if(screensaver.key(event)){cancelConfirm();pressDock(false);return true;}
            screensaver.interaction();
        }
        return KeyFeedback.dispatch(getWindow().getDecorView(),event,()->dispatchHomeKey(event));
    }
    @android.annotation.SuppressLint("RestrictedApi")
    private boolean dispatchHomeKey(KeyEvent event){
        boolean calibrating=new RemoteKeyMap(this).capturing(event);
        RemoteKeyMap.observe(this,event,"home");
        if(calibrating)return true;
        DiagnosticLog.navigationKey("quiet_tv_home",event);
        int key=event.getKeyCode();
        if(event.getAction()==KeyEvent.ACTION_DOWN && HomeGuardService.navigationKey(key))desktopInput("desktop_input");
        int kind=key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_UP || key==KeyEvent.KEYCODE_DPAD_DOWN?1
            :KeyFeedback.confirmKey(key)?2
            :key==KeyEvent.KEYCODE_VOLUME_UP || key==KeyEvent.KEYCODE_VOLUME_DOWN || key==KeyEvent.KEYCODE_VOLUME_MUTE?4:0;
        if(event.getAction()==KeyEvent.ACTION_DOWN&&wallpapers!=null&&(kind==1||kind==2||key==KeyEvent.KEYCODE_BACK))wallpapers.interaction();
        if(kind!=0 && event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0 && (observedInputKinds&kind)==0){
            observedInputKinds|=kind;long received=SystemClock.uptimeMillis();
            DiagnosticLog.info("home.input.first","instance="+homeInstance+" resume="+homeResumeSequence+" kind="+kind+" key="+key+" eventUptimeMs="+event.getEventTime()+" receivedUptimeMs="+received
                +" ageMs="+Math.max(0,received-event.getEventTime())+" ready="+ready+" resumed="+resumed+" windowFocus="+hasWindowFocus());
        }
        if(event.getAction()==KeyEvent.ACTION_DOWN&&(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_HOME))cancelInputWork();
        if(event.getAction()==KeyEvent.ACTION_DOWN && hasWindowFocus() && systemEntryDispatched && !systemEntryPending.isEmpty()){systemEntryLifecycle("next_home_key");systemEntryPending="";}
        boolean confirm=KeyFeedback.confirmKey(key);
        if(confirm && (!ready || row<0) && event.getRepeatCount()==0)
            DiagnosticLog.info("home.action.key","entry="+topEntry()+" key="+key+" phase="+event.getAction()+" ready="+ready+" popup="+(inputPopup!=null && inputPopup.isShowing()));
        if(inputPopup!=null && inputPopup.isShowing()){cancelConfirm();return super.dispatchKeyEvent(event);}
        if(!interactiveReady())return super.dispatchKeyEvent(event);
        if(ScreensaverController.systemKey(key))return super.dispatchKeyEvent(event);
        if(folderOverlay!=null){cancelConfirm();return folderOverlay.key(event)||super.dispatchKeyEvent(event);}
        if(quickControls!=null){cancelConfirm();return quickControls.key(event)||super.dispatchKeyEvent(event);}
        if(!confirm&&key!=KeyEvent.KEYCODE_UNKNOWN)cancelConfirm();
        if(moveSaving)return true;
        if(!movingPackage.isEmpty()){
            if(confirm){if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){saveMove();KeyFeedback.confirm(this);}return true;}
            if(key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT){if(event.getAction()==KeyEvent.ACTION_DOWN)moveSelected(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:key==KeyEvent.KEYCODE_DPAD_RIGHT?1:0,key==KeyEvent.KEYCODE_DPAD_UP?-1:key==KeyEvent.KEYCODE_DPAD_DOWN?1:0);return true;}
        }
        String remoteAction=new RemoteKeyMap(this).action(event);
        if("system".equals(remoteAction))return super.dispatchKeyEvent(event);
        if(remoteAction.isEmpty()&&key==KeyEvent.KEYCODE_MENU){
            if(!ready)return true;
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){
                if(row<0){
                    String id=topEntry();
                    if(!"settings".equals(id))openRemoteHomeTools(true,id);
                }else{
                    App app=homeHeader.buttonIds.isEmpty()||!homeAppsVisible?null:currentApp();
                    if(app!=null&&!ADD_DOCK_ENTRY.equals(app.pkg))openAppActions(app);
                    else openRemoteHomeTools(false,"");
                }
            }
            return true;
        }
        if(remoteAction.isEmpty())remoteAction=key==KeyEvent.KEYCODE_TV_INPUT?"inputs":"";
        if(!remoteAction.isEmpty()){
            if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled()){
                switch(remoteAction){
                    case "settings":
                        openSettings(Settings.ACTION_SETTINGS);
                        break;
                    case "inputs":
                        if(inputDiscoveryPending)return true;
                        showInputs();
                        break;
                    case "desktop_settings":
                        leaveHome(()->startActivity(settingsIntent(DesktopSettingsActivity.class)));
                        break;
                    case "home":
                        HomeGuardService.cancelInputTransition();
                        startActivity(HomeController.launchIntent(this));
                        return true;
                    default:
                        return true;
                }
                KeySounds.play(this,KeySoundPolicy.CONFIRM);
            }
            return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_UP || key==KeyEvent.KEYCODE_DPAD_DOWN){
            if(event.getAction()==KeyEvent.ACTION_UP)return true;
            pendingAppFocus="";
            main.removeCallbacks(confirmHold);heldPackage="";
            int previousRow=row,previousTop=topColumn;
            HomeFocusNavigation.Direction dir=
                key==KeyEvent.KEYCODE_DPAD_LEFT?HomeFocusNavigation.Direction.LEFT
                :key==KeyEvent.KEYCODE_DPAD_RIGHT?HomeFocusNavigation.Direction.RIGHT
                :key==KeyEvent.KEYCODE_DPAD_UP?HomeFocusNavigation.Direction.UP
                :HomeFocusNavigation.Direction.DOWN;
            HomeFocusNavigation.Step step=HomeFocusNavigation.move(
                new HomeFocusNavigation.Cursor(row,topColumn,column,restoreColumn),dir,focusLayout());
            restoreColumn=step.restoreColumn;
            if(step.selectFirstApp){selectFirstApp(step.row);}
            else{row=step.row;topColumn=step.topColumn;column=step.column;}
            if(!step.changed){if(event.getRepeatCount()==0)bumpEdge(key);return true;}
            if(row>0)markHomeHintSeen();
            if((previousRow<0 || row<0) && (previousRow!=row || previousTop!=topColumn))
                DiagnosticLog.info("home.action.focus","entry="+topEntry()+" row="+row+" key="+key);
            focusCurrent(true);KeyFeedback.moved(this);return true;
        }
        if(confirm){
            if(row<0)visiblePills.get(topColumn).setPressed(event.getAction()==KeyEvent.ACTION_DOWN);
            if(!confirmAllowed()){cancelConfirm();return super.dispatchKeyEvent(event);}
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(!pendingConfirmFocus.isEmpty()&&!pendingConfirmFocus.equals(confirmFocus()))cancelConfirm();
                if(pendingConfirm!=null){main.removeCallbacks(pendingConfirm);pendingConfirm=null;}
                if(event.getRepeatCount()==0){pressDock(true);confirmLong=false;App app=currentApp();heldPackage=ready?(row>=0&&app!=null?app.pkg:row<0?"button:"+topEntry():""):"";if(!heldPackage.isEmpty())main.postDelayed(confirmHold,600);}
                confirmGesture.down(key,event.getDownTime(),event.getRepeatCount());
                if(event.getRepeatCount()>0){if(pendingConfirm!=null)main.removeCallbacks(pendingConfirm);pendingConfirm=null;}
            }else if(event.getAction()==KeyEvent.ACTION_UP){
                main.removeCallbacks(confirmHold);heldPackage="";
                pressDock(false);if(row<0)visiblePills.get(topColumn).setPressed(false);
                if(confirmLong){confirmLong=false;cancelConfirm();return true;}
                if(event.isCanceled()){cancelConfirm();return true;}
                boolean doubleOk=screensaver!=null&&screensaver.doubleOkEnabled()&&screensaverAllowed();
                if(!doubleOk){
                    cancelConfirm();
                    if(row<0)visiblePills.get(topColumn).performClick();
                    else launchSelected();
                    return true;
                }
                HomeConfirmGesture.Result result=confirmGesture.up(key,event.getDownTime(),event.getEventTime(),false);
                if(pendingConfirm!=null)main.removeCallbacks(pendingConfirm);pendingConfirm=null;
                if(result==HomeConfirmGesture.Result.WAIT&&row<0&&"control".equals(topEntry())){cancelConfirm();visiblePills.get(topColumn).performClick();}
                else if(result==HomeConfirmGesture.Result.DOUBLE){cancelConfirm();screensaver.enter();KeyFeedback.confirm(this);}
                else if(result==HomeConfirmGesture.Result.WAIT){
                    KeyEvent confirmation=new KeyEvent(event);pendingConfirmFocus=confirmFocus();pendingConfirm=()->{
                        boolean valid=confirmGesture.pending()&&confirmAllowed()&&pendingConfirmFocus.equals(confirmFocus());cancelConfirm();
                        if(valid)KeyFeedback.dispatch(getWindow().getDecorView(),confirmation,()->{if(row<0)visiblePills.get(topColumn).performClick();else launchSelected();return true;});
                    };main.postDelayed(pendingConfirm,HomeConfirmGesture.WINDOW_MS);
                }else cancelConfirm();
            }else cancelConfirm();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void markHomeHintSeen(){
        if(homeHintSeen)return;
        homeHintSeen=true;
        getPreferences(0).edit().putBoolean("home-hint-seen",true).apply();
        updateHomeHint();
    }
    private void updateHomeHint(){
        if(homeHint==null)return;
        boolean show=homeAppsVisible&&!apps.isEmpty();
        homeHint.setVisibility(show?View.VISIBLE:View.GONE);
        if(!show)return;
        boolean touch=list.isInTouchMode()&&getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        String hint=touch&&desktopSettings.recentApps()?tr("上滑查看应用  长按管理应用","Swipe up for apps  Hold to manage")
            :touch?tr("上滑查看应用  长按后拖动排序","Swipe up for apps  Hold and drag to reorder")
            :tr("按 ↓ 查看全部应用  长按确定管理应用","Press ↓ for all apps  Hold OK to manage");
        homeHint.setText(homeHintSeen?"⌄":hint);
        homeHint.setTextColor(homeHintSeen?0x70ffffff:0xa8ffffff);
    }
    private void bumpEdge(int key){
        if(SettingsFocusMotion.reduced())return;
        View target=row<0?topButtons:row==0?dockBand:currentAppTile();
        if(target==null||!target.isShown())return;
        float baseX=0;
        final float baseY;
        if(row==0)baseY=homePageHeight-px(HOME_HEADER_HEIGHT);
        else if(row>0)baseY=-px(2);
        else baseY=0;
        float dx=key==KeyEvent.KEYCODE_DPAD_LEFT?-px(5):key==KeyEvent.KEYCODE_DPAD_RIGHT?px(5):0;
        float dy=key==KeyEvent.KEYCODE_DPAD_UP?-px(4):key==KeyEvent.KEYCODE_DPAD_DOWN?px(4):0;
        if(dx==0&&dy==0)return;
        target.animate().cancel();
        target.animate().translationX(baseX+dx).translationY(baseY+dy).setDuration(75).setInterpolator(UiMotion.curve())
                .withEndAction(()->target.animate().translationX(baseX).translationY(baseY).setDuration(110).setInterpolator(UiMotion.curve()).start()).start();
    }
    private boolean confirmAllowed(){return tileDrag==null&&quickControls==null&&folderOverlay==null&&interactiveReady()&&resumed&&!moveSaving&&movingPackage.isEmpty()&&!isFinishing()&&wallpapers!=null&&!wallpapers.pickerShowing()&&(inputPopup==null||!inputPopup.isShowing())&&!(getCurrentFocus() instanceof EditText);}
    private boolean screensaverAllowed(){return confirmAllowed()&&hasWindowFocus()&&!bootCoordinator.scheduled();}
    private String confirmFocus(){App app=currentApp();return row+":"+column+":"+topColumn+":"+(app==null?"":app.pkg);}
    private void cancelConfirm(){main.removeCallbacks(confirmHold);heldPackage="";if(pendingConfirm!=null)main.removeCallbacks(pendingConfirm);pendingConfirm=null;pendingConfirmFocus="";confirmGesture.cancel();}
    private void alignPage(int position,int offset){
        // Returning from the screensaver often leaves this exact anchor intact.
        // Pending updates still need an explicit target for the next layout.
        View target=layout.findViewByPosition(position);
        if(target==null||list.isLayoutRequested()||list.hasPendingAdapterUpdates()
                ||layout.getDecoratedTop(target)!=offset)layout.scrollToPositionWithOffset(position,offset);
    }
    private void focusCurrent(boolean animate) {
        if(holiday!=null)holiday.check();
        updateTopShelf();
        if(folderOverlay!=null)return;
        if(quickControls!=null){quickControls.syncHeader();return;}
        if(pendingConfirm!=null&&!pendingConfirmFocus.equals(confirmFocus()))cancelConfirm();
        if(!interactiveReady())return;
        // HOME arrives between pause and resume; wait to start the existing page motion.
        if(animateHomeReturn){if(!resumed)return;animate=true;animateHomeReturn=false;}
        int gridStride=px(appAdapter.gridHeight())+px(gridBottomMargin());
        int bottom=Math.max(px(20),list.getHeight()-px(APP_TITLE_HEIGHT)-gridRows()*gridStride);
        if(list.getPaddingBottom()!=bottom)list.setPadding(px(CONTENT_MARGIN),0,px(CONTENT_MARGIN),bottom);
        if(row<0||row==0&&!homeAppsVisible){
            if(scrollAnimation!=null)scrollAnimation.cancel();
            list.stopScroll();scrollTarget=0;alignPage(0,0);
            if(row==0){activePackage="";saveFocus();}
            focusApp(animate);Log.i(TAG,"Focus top="+topColumn);return;
        }
        int position=row==0?0:2+(row-1)*appColumns;
        int offset=row==0?0:px(row==1?APP_TITLE_HEIGHT:APP_TOP);
        if(scrollAnimation!=null && scrollAnimation.isRunning() && scrollTarget!=position){scrollAnimation.cancel();list.stopScroll();}
        boolean needsScroll=row<=1;
        if(row>1){
            View first=layout.findViewByPosition(position);
            needsScroll=first==null || first.getTop()<px(APP_TOP) || first.getBottom()>list.getHeight()-px(20);
        }
        if(needsScroll && !(scrollTarget==position && scrollAnimation!=null && scrollAnimation.isRunning())){
            if(scrollAnimation!=null)scrollAnimation.cancel();
            list.stopScroll();scrollTarget=position;
            if(!animate)alignPage(position,offset);
            else{
                int first=layout.findFirstVisibleItemPosition();View view=layout.findViewByPosition(first);
                if(view!=null){
                    int before=first==0?0:homePageHeight+(first==1?0:px(APP_TITLE_HEIGHT)+(first-2)/appColumns*gridStride);
                    int current=before-layout.getDecoratedTop(view);
                    int target=position==0?0:homePageHeight+px(APP_TITLE_HEIGHT)+(row-1)*gridStride-offset;
                    if(target!=current){
                        final int[] moved={0};scrollAnimation=ValueAnimator.ofInt(0,target-current);
                        scrollAnimation.setDuration(420);scrollAnimation.setInterpolator(FOCUS_MOTION);
                        wallpapers.interaction(420);
                        scrollAnimation.addUpdateListener(a->{
                            int distance=(int)a.getAnimatedValue();
                            // RecyclerView invalidates even for scrollBy(0,0), including
                            // the initial tick and consecutive frames rounded to one pixel.
                            if(distance==moved[0])return;
                            list.scrollBy(0,distance-moved[0]);
                            moved[0]=distance;
                        });
                        scrollAnimation.addListener(new android.animation.AnimatorListenerAdapter(){
                            @Override public void onAnimationEnd(android.animation.Animator animation){
                                if(focusRestore!=null)list.invalidate();
                                if(holiday!=null)holiday.check();
                            }
                        });
                        scrollAnimation.start();
                    }
                }else layout.scrollToPositionWithOffset(position,offset);
            }
        }
        focusApp(animate);
    }

    private void cancelFocusRestore(String reason){
        ++focusGeneration;
        if(focusRestore==null)return;
        if(list.getViewTreeObserver().isAlive())list.getViewTreeObserver().removeOnPreDrawListener(focusRestore);
        focusRestore=null;
        if(!"superseded".equals(reason))DiagnosticLog.info("home.focus.cancel","reason="+reason);
    }

    private void clearSelected(boolean animate){
        if(selected==null)return;
        Tile previous=selected;selected=null;previous.invalidate();
        if(previous.showLabel&&appColumns==DockStore.CAPACITY)list.invalidate();
        if(previous.showLabel)transformTile(previous,1,0,0,animate?FOCUS_MOTION:null,260);
    }

    private void transformTile(Tile tile,float scale,float x,float y,android.animation.TimeInterpolator curve,int duration){
        tile.animate().cancel();
        if(tile.getScaleX()==scale&&tile.getScaleY()==scale&&tile.getTranslationX()==x&&tile.getTranslationY()==y)return;
        if(curve!=null)tile.animate().scaleX(scale).scaleY(scale).translationX(x).translationY(y).setDuration(duration).setInterpolator(curve).start();
        else{tile.setScaleX(scale);tile.setScaleY(scale);tile.setTranslationX(x);tile.setTranslationY(y);}
    }

    private void focusApp(boolean animate) {
        cancelFocusRestore("superseded");
        int generation=focusGeneration;
        if(!resumed||restoreFocus(generation,animate))return;
        focusRestore=()->{
            if(generation!=focusGeneration)return true;
            if(!resumed||UiCompat.destroyed(this))cancelFocusRestore("inactive");
            else restoreFocus(generation,animate);
            return true;
        };
        list.getViewTreeObserver().addOnPreDrawListener(focusRestore);
        // A running scroll schedules the pre-draw when the row actually moves.
        // Invalidating its zero-distance start submits a duplicate HOME frame.
        if(scrollAnimation==null||!scrollAnimation.isRunning())list.invalidate();
    }

    private boolean restoreFocus(int generation,boolean animate){
        if(list.hasPendingAdapterUpdates()||list.isLayoutRequested())return false;
        boolean header=row<0||row==0&&!homeAppsVisible;
        App app=header?null:currentApp();
        Tile tile=app==null?null:currentAppTile();
        if(!header&&(tile==null||!androidx.core.view.ViewCompat.isAttachedToWindow(tile))){
            if(focusRestore!=null&&(app==null||scrollAnimation==null||!scrollAnimation.isRunning()))
                cancelFocusRestore(app==null?"no_app":"tile_unavailable");
            return false;
        }
        // An attached but still offscreen first row must not steal the Dock focus.
        if(!header&&row==1&&animate&&scrollAnimation!=null&&scrollAnimation.isRunning()
                &&tile.getTop()>=list.getHeight())return false;
        if(focusRestore!=null)cancelFocusRestore("superseded");
        if(header){clearSelected(animate);updateDock(animate);updateHeaderFocus();}
        else{
            applyAppFocus(app,tile,animate);
            if(!animate)DiagnosticLog.info("home.focus.restored","request="+generation+" row="+row+" column="+column);
        }
        return true;
    }

    private Tile currentAppTile(){
        if(row==0)return hasCurrentDockTiles()?dockBand.tile(column):null;
        if(row<0)return null;
        RecyclerView.ViewHolder holder=list.findViewHolderForAdapterPosition(2+(row-1)*appColumns+column);
        return holder!=null?(Tile)holder.itemView:null;
    }

    private void applyAppFocus(App app,Tile tile,boolean animate){
        Tile previous=selected;
        if(previous!=tile)clearSelected(animate);
        selected=tile;
        updateDock(animate);
        if(previous!=tile)tile.invalidate();
        if(row>0){
            tile.setPivotX(tile.getWidth()/2f);tile.setPivotY(tile.getHeight()/2f);
            transformTile(tile,FOCUS_SCALE,0,-px(2),animate?FOCUS_MOTION:null,320);
            if(appColumns==DockStore.CAPACITY)list.invalidate();
        }
        if(pendingAppFocus.isEmpty())activePackage=app.pkg;
        wallpapers.setThemeColor(app.color);
        updateHeaderFocus();updateTopShelf();saveFocus();
        Log.i(TAG,"Focus row="+row+" column="+column+" package="+app.pkg);
    }

    private App currentApp(){if(row==0)return !homeAppsVisible||dock.isEmpty()?null:dock.get(Math.min(column,dock.size()-1));int n=(row-1)*appColumns+column;return n>=0&&n<apps.size()?apps.get(n):null;}
    private boolean startTileDrag(Tile source){
        if(source.showLabel&&desktopSettings.recentApps())return false;
        if(!confirmAllowed()||catalogRefresh.loading())return false;
        HomeCatalogRefresh.Input input=catalogInput();
        if(!catalogRefresh.current(input))return false;
        TileDrag drag=new TileDrag(source,input);
        tileDrag=drag;
        ClipData clip=new ClipData("Quiet TV",new String[]{"application/vnd.quiettv.tile"},new ClipData.Item(source.app.pkg));
        if(!androidx.core.view.ViewCompat.startDragAndDrop(source,clip,new View.DragShadowBuilder(source),drag,0)){
            finishTileDrag();
            return false;
        }
        cancelConfirm();
        if(scrollAnimation!=null)scrollAnimation.cancel();
        list.stopScroll();
        screensaver.availabilityChanged();
        return true;
    }

    private void finishTileDrag(){
        if(tileDrag==null)return;
        list.removeCallbacks(tileDrag);
        tileDrag.highlight(null);
        tileDrag=null;
        screensaver.availabilityChanged();
    }

    // Keep the drag on the list: scrolling may recycle the tile where the finger started.
    private final class TileDrag implements Runnable {
        final String pkg;
        final boolean inDock;
        final HomeCatalogRefresh.Input input;
        final int slop=ViewConfiguration.get(HomeActivity.this).getScaledTouchSlop();
        final int[] origin=new int[2];
        final Rect bounds=new Rect();
        final Point offset=new Point();
        final float startX,startY;
        float x,y;
        boolean moved;
        Tile target;

        TileDrag(Tile source,HomeCatalogRefresh.Input input){
            pkg=source.app.pkg;inDock=!source.showLabel;this.input=input;
            list.getLocationOnScreen(origin);
            startX=source.downRawX-origin[0];
            startY=source.downRawY-origin[1];
        }

        boolean handle(DragEvent event){
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_LOCATION:
                    locate(event);
                    list.removeCallbacks(this);
                    if(scrollStep()!=0)androidx.core.view.ViewCompat.postOnAnimation(list,this);
                    break;
                case DragEvent.ACTION_DRAG_EXITED:
                    list.removeCallbacks(this);
                    highlight(null);
                    break;
                case DragEvent.ACTION_DROP:
                    locate(event);
                    Tile destination=target;
                    finishTileDrag();
                    if(destination==null || !resumed || !input.equals(catalogInput()) || catalogRefresh.loading())return false;
                    if(pkg.equals(destination.app.pkg)){
                        if(!moved){selectTile(destination);openAppActions(destination.app);}
                    }else if(moved){
                        beginMove(pkg,inDock,input);
                        placeAt(destination);
                        markHomeHintSeen();
                    }
                    break;
                case DragEvent.ACTION_DRAG_ENDED:
                    finishTileDrag();
                    break;
            }
            return true;
        }

        void locate(DragEvent event){
            x=event.getX();y=event.getY();
            moved|=Math.abs(x-startX)>slop||Math.abs(y-startY)>slop;
            highlight(tileUnderFinger());
        }

        Tile tileUnderFinger(){
            if(!inDock){
                View child=list.findChildViewUnder(x,y);
                return child instanceof Tile?(Tile)child:null;
            }
            // Global visible rectangles include the Dock's animated scale, translation and clipping.
            if(dockBand==null||!list.getGlobalVisibleRect(bounds,offset))return null;
            for(int i=0;i<dockBand.getChildCount();i++){
                Tile tile=dockBand.tile(i);
                if(tile.getGlobalVisibleRect(bounds)&&bounds.contains((int)(offset.x+x),(int)(offset.y+y)))return tile;
            }
            return null;
        }

        void highlight(Tile next){
            if(target==next)return;
            if(target!=null)target.invalidate();
            target=next;
            if(next!=null)next.invalidate();
        }

        int scrollStep(){
            if(!moved||inDock)return 0;
            int edge=px(32);
            if(y<edge&&list.canScrollVertically(-1))return -px(6);
            if(y>list.getHeight()-edge&&list.canScrollVertically(1))return px(6);
            return 0;
        }

        @Override public void run(){
            if(tileDrag!=this)return;
            int dy=scrollStep();
            if(dy==0)return;
            list.scrollBy(0,dy);
            highlight(tileUnderFinger());
            androidx.core.view.ViewCompat.postOnAnimation(list,this);
        }
    }

    private void selectTile(Tile tile){
        List<App> values=tile.showLabel?apps:dock;int index=values.indexOf(tile.app);if(index<0)return;
        pendingAppFocus="";appPosition(!tile.showLabel,index);activePackage=tile.app.pkg;focusCurrent(false);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(holiday!=null&&event.getActionMasked()==MotionEvent.ACTION_DOWN)holiday.input();
        InputDiagnostics.pointer(this,event);
        if(!waitingForUnlock)updateReminderInteraction();
        if(!waitingForUnlock&&screensaver!=null){cancelConfirm();if(screensaver.touch(event))return true;screensaver.interaction();}
        if(!waitingForUnlock && event.getActionMasked()==MotionEvent.ACTION_DOWN)desktopInput("desktop_touch");
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
        InputDiagnostics.motion(event);
        if(!waitingForUnlock)updateReminderInteraction();
        if(!waitingForUnlock&&screensaver!=null){if(event.getActionMasked()==MotionEvent.ACTION_SCROLL)cancelConfirm();if(screensaver.pointer(event))return true;screensaver.interaction();}
        if(wallCoversList&&(event.getSource()&InputDevice.SOURCE_CLASS_POINTER)!=0)return true;
        return super.dispatchGenericMotionEvent(event);
    }
    private void leaveHome(Runnable launch){cancelInputWork();leaveHomePrepared(launch);}
    private void leaveHomePrepared(Runnable launch){if(holiday!=null)holiday.leave();topShelf.show(null);prepareWallpaperForLeave(launch);}
    private void prepareWallpaperForLeave(Runnable launch){cancelConfirm();screensaver.pause();HomeGuardService.bootSourceUserAction(this);wallpapers.beforeLeave(()->{if(resumed&&!isFinishing()&&!UiCompat.destroyed(this))launch.run();});}
    private void openFolder(App app){
        if(folderOverlay!=null||root.getWidth()==0||root.getHeight()==0)return;
        cancelConfirm();cancelFocusRestore("folder");screensaver.pause();
        if(scrollAnimation!=null)scrollAnimation.cancel();
        list.stopScroll();
        Tile tile=currentAppTile();
        if(tile!=null&&(tile.app!=app||tile.getWidth()==0))tile=null;
        RectF origin=new RectF(px(420),px(app.folderShape==AppFolderArtwork.Shape.RECTANGLE?444:392),px(540),px(512));
        if(tile!=null){
            // Resolve the focused dock geometry and finish the key-release scale before measuring.
            applyAppFocus(app,tile,false);
            int[] at=new int[2],rootAt=new int[2];
            tile.getLocationOnScreen(at);root.getLocationOnScreen(rootAt);
            origin.set(at[0]-rootAt[0],at[1]-rootAt[1],at[0]-rootAt[0]+tile.getWidth()*tile.getScaleX(),at[1]-rootAt[1]+tile.imageHeight()*tile.getScaleY());
        }
        if(Build.VERSION.SDK_INT>=19){
            folderListAccessibility=list.getImportantForAccessibility();
            list.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        folderSourceTile=tile;
        folderOverlay=new AppFolderOverlay(this,unit,chinese,origin,tile!=null,tile!=null&&tile.compactFolder(),
            wallpapers::drawGlassBackground,loader,app,new AppFolderOverlay.Actions(){
            @Override public void launch(App member){launchApp(member);}
            @Override public void menu(App member){openFolderMemberActions(app.pkg,member);}
            @Override public void sourceArtworkChanged(){
                if(folderSourceTile!=null)folderSourceTile.invalidate();
                Tile current=currentAppTile();
                if(current!=null&&current!=folderSourceTile)current.invalidate();
            }
            @Override public void closed(boolean returning){if(!returning)folderShortcutReturn="";folderOverlayClosed();}
        });
        root.addView(folderOverlay,new FrameLayout.LayoutParams(-1,-1));
        wallpapers.setOverlayPaused(true);
        KeyFeedback.confirm(this);folderOverlay.open();
    }

    private void clearFolderPresentation(){
        folderOverlay=null;
        folderSourceTile=null;
        folderShortcutReturn="";
        wallpapers.setOverlayPaused(false);
        if(Build.VERSION.SDK_INT>=19)list.setImportantForAccessibility(folderListAccessibility);
    }

    private void folderOverlayClosed(){
        Tile source=folderSourceTile;
        String returnShortcut=folderShortcutReturn;
        boolean destinationChanged=source==null||source!=selected||source!=currentAppTile()
            ||source.app!=currentApp()||list.hasPendingAdapterUpdates()||list.isLayoutRequested();
        clearFolderPresentation();
        if(resumed){
            screensaver.availabilityChanged();
            if(!returnShortcut.isEmpty())showQuickControls(null,returnShortcut);
            else if(destinationChanged)focusCurrent(false);
        }
    }

    private void openFolderShortcut(String id,boolean fromQuick){
        if(!ShortcutFolder.available(this,id)){
            if(fromQuick)leaveHome(()->startActivity(settingsIntent(AppManagementActivity.class)
                .putExtra("management-page",SettingsPages.QUICK).putExtra("quick-selected",id)));
            else openHomeTools(true,id);
            return;
        }
        App folder=previewCatalog.get(id);
        if(folder==null||folder.members==null){
            OperationFeedback.info(this,"正在读取文件夹，请稍后重试");
            if(fromQuick)showQuickControls(null,id);
            return;
        }
        folderShortcutReturn=fromQuick?id:"";
        openFolder(folder);
    }

    private void openFolderMemberActions(String id,App member){
        if(folderMenuOpen)return;
        folderMenuOpen=true;
        Intent intent=new Intent(this,HomeAppActionsActivity.class).putExtra("package",member==null?"":member.pkg).putExtra("member-folder",id);
        addSettingsBackdrop(intent,false);
        startActivityForResult(intent,HomeAppActionsActivity.REQUEST);
    }

    private void launchSelected(){
        if(!pendingAppFocus.isEmpty())return;
        App app=currentApp();if(app==null)return;saveFocus();
        if(!movingPackage.isEmpty()){saveMove();KeyFeedback.confirm(this);return;}
        if(ADD_DOCK_ENTRY.equals(app.pkg)){openAppActions(app);return;}
        if(app.members!=null){openFolder(app);return;}
        launchApp(app);
    }
    private void launchApp(App app){
        if(new HomeVisibilityStore(this).hidden(app.pkg)){loadApps("hidden_launch");return;}
        KeyFeedback.confirm(this);
        if(WALLPAPER_ENTRY.equals(app.pkg)){topShelf.show(null);wallpapers.showPicker();return;}
        if(HomeAppCatalog.WATCH_TV.equals(app.pkg)){openSource();return;}
        leaveHome(()->{
            if(DESKTOP_SETTINGS_ENTRY.equals(app.pkg)){startActivity(settingsIntent(DesktopSettingsActivity.class));return;}
            if(MANAGEMENT_ENTRY.equals(app.pkg)){startActivity(settingsIntent(AppManagementActivity.class));return;}
            if(wallpapers!=null)wallpapers.prepareExternalLaunch();
            AutoDiagnosticOperation launch=AutoDiagnosticOperation.begin("app_launch",500);
            try{
                if(ChildBlockActivity.gate(this,app.pkg)){if(launch!=null)launch.stage("GATED");return;}
                if(new HomeGuardState(this).protects(app.pkg))HomeGuardService.allowOriginal();
                Intent intent=new Intent(Intent.ACTION_MAIN).setComponent(app.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                String evidence="attempt="+DiagnosticOperation.nextId(SystemClock.elapsedRealtime())+" source=desktop_tile target="+app.pkg+" "+DiagnosticLog.intent(intent);
                DiagnosticLog.info("app.launch.request",evidence);
                startActivity(intent);
                RecentApps.opened(this,app.pkg);
                externalLaunchDispatched=true;if(launch!=null)launch.stage("DISPATCHED_UNVERIFIED");
                DiagnosticLog.info("app.launch.dispatched",evidence+" result=dispatched_unverified");
            }catch(RuntimeException e){if(launch!=null)launch.stage("FAILED");DiagnosticLog.error("app.launch.failed",e);wallpapers.resume();OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,tr("应用暂不可用，请检查儿童模式设置","App unavailable"));}finally{if(launch!=null)launch.finish();}
        });
    }

    private void invalidateGridLabels(){
        for(Tile tile:gridTiles)tile.invalidate();
    }
    private boolean hadLiquidLabels;
    private void invalidateDockBackdrop() {
        if(homeHeader!=null&&wallpapers!=null)homeHeader.movie(wallpapers.displayedMovie());
        boolean liquid=wallpapers.liquidDesktop();
        if(liquid!=hadLiquidLabels){
            hadLiquidLabels=liquid;
            invalidateGridLabels();
            if(dockBand!=null)dockBand.invalidateLabels(true);
        }
        invalidateMovingGlass();
    }

    private void invalidateMovingGlass(){
        if(homeHeader!=null)homeHeader.invalidateButtonBackdrops();
        if(dockBand!=null){
            dockBand.invalidate();
            if(dock.size()==1&&ADD_DOCK_ENTRY.equals(dock.get(0).pkg))dockBand.invalidateLabels(false);
        }
    }

    private DockLayout dockGeometry(int focus){
        int count=dock.size(),index=Math.max(0,Math.min(count,focus+1));
        boolean empty=count==1&&ADD_DOCK_ENTRY.equals(dock.get(0).pkg);
        if(dockGeometries==null||dockGeometries.length!=count+1||empty!=emptyDockLayout){
            dockGeometries=new DockLayout[count+1];emptyDockLayout=empty;
        }
        if(dockGeometries[index]!=null)return dockGeometries[index];
        int scale=dockScaleDraft==null?dockScale:dockScaleDraft;
        int zoom=dockMagnificationDraft==null?dockZoom:dockMagnificationDraft;
        return dockGeometries[index]=empty?DockLayout.empty(focus,scale,dockMagnify,zoom)
            :DockLayout.create(count,focus,iconShape,scale,dockMagnify,zoom,titlePosition);
    }
    private void updateTopShelf(){
        if(topShelf==null)return;
        if(appMenuReturned&&resumed&&hasWindowFocus()){
            appMenuReturned=false;
            topShelf.release();
        }
        TopShelfContent.Source source=null;
        if(row==0&&homeAppsVisible&&resumed&&ready&&hasWindowFocus()
                &&movingPackage.isEmpty()&&pendingMove.isEmpty()&&pendingAppFocus.isEmpty()
                &&!keepAppActionPositionUntilRefresh&&quickControls==null
                &&!wallpapers.pickerShowing()&&(screensaver==null||!screensaver.showing())
                &&(inputPopup==null||!inputPopup.isShowing())){
            View header=layout.findViewByPosition(0);
            App app=header!=null&&header.getTop()>=0?currentApp():null;
            if(app!=null){
                source=TopShelfContent.source(app.pkg);
                if(source!=null&&!desktopSettings.topShelf())source=null;
                if(source!=null){
                    ChildModePolicy.Rule rule=new ChildModeStore(this).effectiveRule(app.pkg);
                    if(rule.hidden||rule.locked||rule.limited()&&(rule.remaining()<=0||!ChildUsageService.ready(this)))source=null;
                }
            }
        }
        topShelf.show(source);
    }
    private void showTopShelf(TopShelfContent.Card card){
        homeHeader.topShelf(card);
        wallpapers.topShelf(card==null?null:card.image);
        updateHeroTitle();
        DiagnosticLog.info("home.top_shelf.display", "visible="+(card!=null));
    }
    private void updateHeroTitle(){
        if(heroTitle==null)return;
        App app=homeAppsVisible&&!dock.isEmpty()?dock.get(Math.min(Math.max(column,0),dock.size()-1)):null;
        boolean shelf=homeHeader.hasTopShelf();
        boolean show=!shelf&&app!=null&&!ADD_DOCK_ENTRY.equals(app.pkg)&&"top-left".equals(titlePosition);
        int nextVis=show?View.VISIBLE:View.GONE;
        if(heroTitle.getVisibility()!=nextVis)heroTitle.setVisibility(nextVis);
        String nextText=show?app.label:"";
        if(!nextText.contentEquals(heroTitle.getText()))heroTitle.setText(nextText);
        DockLayout reserved=homeAppsVisible&&!dock.isEmpty()?dockGeometry(0):null;
        boolean panel=cachedShowDockBackground;
        homeHeader.applicationAreaTop((homePageHeight-px(HOME_HEADER_HEIGHT))/unit+(reserved==null?540:shelf?dockGeometry(column).featuredTitleTop(panel):show?reserved.featuredTitleTop(panel):reserved.top));
        if(show){
            int focus=row==0||dockMagnificationDraft!=null?column:-1;
            FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)heroTitle.getLayoutParams();int top=px(dockGeometry(focus).featuredTitleTop(panel));
            if(p.topMargin!=top){p.topMargin=top;heroTitle.setLayoutParams(p);}
        }
    }
    private boolean hasCurrentDockTiles(){
        // A catalog refresh changes the app list before RecyclerView rebinds the Dock.
        if(dockBand==null||dock.isEmpty()||dockBand.getChildCount()!=dock.size())return false;
        for(int i=0;i<dock.size();i++)if(dockBand.tile(i).app!=dock.get(i))return false;
        return true;
    }
    private void updateDock(boolean animate) {
        updateHeroTitle();
        if(!hasCurrentDockTiles()||dockBand.tile(0).getWidth()==0)return;
        int focus=(row==0||dockMagnificationDraft!=null)&&homeAppsVisible?Math.min(column,dock.size()-1):-1;if(animate&&focus==dockFocus)return;dockFocus=focus;if(dockPress!=null)dockPress.cancel();
        DockLayout geometry=dockGeometry(focus);renderedDockGeometry=geometry;boolean motion=animate&&!SettingsFocusMotion.reduced();dockBand.surface(geometry,motion);
        for(int i=0;i<dock.size();i++){Tile tile=dockBand.tile(i);tile.setPivotX(0);tile.setPivotY(0);float scale=px(geometry.cardWidth[i])/(float)tile.getWidth(),dx=px(geometry.x[i]-CONTENT_MARGIN)-tile.getLeft(),dy=px(geometry.artworkTop(i,cachedShowDockBackground))-tile.getTop();
            if(cachedTitleBelow&&!ADD_DOCK_ENTRY.equals(tile.app.pkg)){
                // Text keeps its screen size even when a neighbouring card yields space.
                float labelGap=geometry.labelTop(cachedShowDockBackground,focusOutline)
                        -geometry.artworkTop(i,cachedShowDockBackground)-geometry.cardHeight[i];
                int height=(int)Math.ceil(tile.imageHeight()+px(labelGap+geometry.labelSize*1.4f)/(Math.min(tile.getScaleX(),scale)*.98f));
                ViewGroup.LayoutParams bounds=tile.getLayoutParams();if(bounds.height<height){bounds.height=height;tile.setLayoutParams(bounds);}
            }
            transformTile(tile,scale,dx,dy,motion?DockCurve.VALUE:null,180);
            tile.invalidate();
        }
    }
    @android.annotation.TargetApi(21) private static final class DockCurve {static final android.animation.TimeInterpolator VALUE=new android.view.animation.PathInterpolator(.25f,.1f,.25f,1);}
    private void pressDock(boolean pressed) {
        if(dockPress!=null)dockPress.cancel();
        if(row!=0||!homeAppsVisible||!hasCurrentDockTiles())return;
        int index=Math.min(column,dock.size()-1);
        Tile item=dockBand.tile(index);if(item.getWidth()<=0)return;item.animate().cancel();float from=item.getScaleX(),target=px(dockGeometry(index).cardWidth[index])/(float)item.getWidth()*(pressed?.98f:1);
        if(from==target&&item.getScaleY()==target)return;
        dockPress=ValueAnimator.ofFloat(from,target);dockPress.setDuration(pressed?80:120);dockPress.setInterpolator(FOCUS_MOTION);
        dockPress.addUpdateListener(a->{float value=(float)a.getAnimatedValue();item.setScaleX(value);item.setScaleY(value);});dockPress.start();
    }

    private void updateHeaderFocus() {
        if(!interactiveReady())return;
        if(quickControls!=null){quickControls.syncHeader();return;}
        View header=row<0?layout.findViewByPosition(0):null;
        TextView active=header!=null&&header.getTop()==0&&topColumn>=0&&topColumn<visiblePills.size()?visiblePills.get(topColumn):null;
        boolean changed=false;
        for(TextView pill:homeHeader.pills){
            boolean focused=pill==active;
            if(pill.isActivated()!=focused){pill.setActivated(focused);SettingsFocusMotion.update(pill,focused);changed=true;}
            if(!focused&&pill.isPressed())pill.setPressed(false);
        }
        if(changed)homeHeader.controlVisibility();
    }

    private final int[] weatherBandLocation=new int[2],weatherRootLocation=new int[2];
    void drawWeatherForeground(Canvas canvas){
        if(!wallCoversList&&list.isShown())drawSnapshotView(list,canvas);
    }
    private float locateWeatherRim(RectF out){
        out.setEmpty();
        if(wallCoversList||dockBand==null||!dockBand.isShown()||!cachedShowDockBackground
                ||dock.isEmpty()||dock.size()==1&&ADD_DOCK_ENTRY.equals(dock.get(0).pkg))return 0;
        DockBand band=dockBand;
        band.getLocationInWindow(weatherBandLocation);root.getLocationInWindow(weatherRootLocation);
        out.set(band.surfaceBounds);out.offset(weatherBandLocation[0]-weatherRootLocation[0],weatherBandLocation[1]-weatherRootLocation[1]);
        return band.surfaceRadius;
    }

    private void applyDockAppearance(){
        if(dockBand==null)return;boolean show=homeAppsVisible&&!dock.isEmpty();dockBand.setVisibility(show?View.VISIBLE:View.GONE);dockBand.setBackgroundDrawable(null);dockBand.invalidate();
    }
    private final class DockBand extends FrameLayout {
        boolean restoreLayout;DockBackdropDrawable material;ValueAnimator geometryAnimation;final RectF surfaceBounds=new RectF();float surfaceRadius;
        DockBand(){super(HomeActivity.this);setVisibility(View.GONE);setWillNotDraw(false);}
        void surface(DockLayout target,boolean animate){if(geometryAnimation!=null)geometryAnimation.cancel();RectF end=new RectF(px(target.left-CONTENT_MARGIN),px(target.top),px(target.left-CONTENT_MARGIN+target.width),px(target.top+target.height));float radius=target.radiusPixels(unit,end.height());if(material==null)material=DockBackdropDrawable.dock(wallpapers,this,root,unit);
            if(!animate||surfaceBounds.isEmpty()){surfaceBounds.set(end);surfaceRadius=radius;invalidate();return;}RectF start=new RectF(surfaceBounds);float startRadius=surfaceRadius;boolean liquid=wallpapers!=null&&wallpapers.liquidDesktop();geometryAnimation=ValueAnimator.ofFloat(0,1);geometryAnimation.setDuration(180);geometryAnimation.setInterpolator(DockCurve.VALUE);geometryAnimation.addUpdateListener(a->{float f=(float)a.getAnimatedValue();surfaceBounds.set(start.left+(end.left-start.left)*f,start.top+(end.top-start.top)*f,start.right+(end.right-start.right)*f,start.bottom+(end.bottom-start.bottom)*f);surfaceRadius=startRadius+(radius-startRadius)*f;if(liquid)invalidateLabels(true);invalidate();});geometryAnimation.start();}
        @Override protected void onDraw(Canvas c){super.onDraw(c);boolean empty=dock.size()==1&&ADD_DOCK_ENTRY.equals(dock.get(0).pkg);if(material==null||empty||!cachedShowDockBackground)return;material.setBoundsAndRadius(Math.round(surfaceBounds.left),Math.round(surfaceBounds.top),Math.round(surfaceBounds.right),Math.round(surfaceBounds.bottom),surfaceRadius);material.draw(c);}
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){super.onLayout(changed,left,top,right,bottom);if(restoreLayout&&dockBand==this){restoreLayout=false;updateDock(false);}}
        Tile tile(int index){return (Tile)getChildAt(index);}
        void invalidateLabels(boolean all){
            for(int i=0;i<getChildCount();i++){
                Tile tile=tile(i);
                if(all||tile.app!=null&&ADD_DOCK_ENTRY.equals(tile.app.pkg))tile.invalidate();
            }
        }
        @Override protected void onDetachedFromWindow(){if(geometryAnimation!=null)geometryAnimation.cancel();super.onDetachedFromWindow();}
    }

    static float gridCellWidth(int columns){return (960-2*CONTENT_MARGIN)/columns;}
    static float gridArtworkWidth(int columns,String shape){
        float available=gridCellWidth(columns)-APP_GAP;
        return "rectangle".equals(shape)?available:Math.min(DockLayout.ICON_SIDE,available);
    }
    static float gridArtworkHeight(int columns,String shape){
        return gridArtworkWidth(columns,shape)/("rectangle".equals(shape)?16/9f:1);
    }
    static float gridRowStride(float artHeight){return artHeight+APP_GAP+APP_LABEL_GAP+APP_LABEL_HEIGHT;}
    private float gridLabelGap(){return AppFocusOutline.labelGap(APP_LABEL_GAP,focusOutline);}
    // Use part of the existing row gap to keep titles clear of the ring at the same row positions.
    private float gridBottomMargin(){return APP_GAP+APP_LABEL_GAP-gridLabelGap();}

    private final class HomePage extends FrameLayout {
        private int opacity=255;
        private boolean deferHeader;
        HomePage(){super(HomeActivity.this);setClipChildren(false);}
        void fade(float value){
            if(BuildConfig.LEGACY_19){setAlpha(value);return;}
            // Let HWUI cull the hidden page. Fractional View alpha would also force
            // a separate full-screen RenderThread layer flush on every moving frame.
            setAlpha(value==0f?0f:1f);
            int next=Math.round(value*255);
            if(next!=opacity){opacity=next;invalidate();}
        }
        // Moving glass and the focus shadow must fade together with their neighbours.
        // Only split across an empty strip, keeping both groups at full resolution.
        private int headerBottom(){
            if(homeHeader.getParent()!=this||homeHeader.getVisibility()!=VISIBLE
                    ||getChildCount()!=4||getChildAt(3)!=homeHeader||dockBand!=getTag()
                    ||!hasCurrentDockTiles()||dockBand.surfaceBounds.isEmpty()||tileDrag!=null)return getHeight();
            float bottom=0;
            for(int i=0;i<homeHeader.getChildCount();i++){
                View child=homeHeader.getChildAt(i);
                if(child.getVisibility()==VISIBLE)bottom=Math.max(bottom,child.getY()+child.getHeight());
            }
            // Includes the pressed control and its shadow, even during an edge nudge.
            return (int)Math.ceil(homeHeader.getY()+bottom)+px(18);
        }
        private int dockTop(){
            // Include the whole magnification range, not just the current animation tick.
            float top=dockBand.getY()+Math.min(dockBand.surfaceBounds.top,px(dockGeometry(0).top));
            if(heroTitle.getVisibility()==VISIBLE)top=Math.min(top,heroTitle.getY());
            if(homeHint.getVisibility()==VISIBLE)top=Math.min(top,homeHint.getY());
            return (int)Math.floor(top)-px(36);
        }
        @Override protected boolean drawChild(Canvas canvas,View child,long time){
            return !(deferHeader&&child==homeHeader)&&super.drawChild(canvas,child,time);
        }
        @Override protected void dispatchDraw(Canvas canvas){
            if(opacity==0)return;
            if(opacity==255){super.dispatchDraw(canvas);return;}
            // Composite the children as a group in this draw pass. Applying alpha
            // per child would change overlapping text, glass and focus shadows.
            int bottom=headerBottom(),top=bottom<getHeight()?dockTop():0;
            boolean split=top-bottom>=px(64);
            int save=canvas.saveLayerAlpha(0,split?top:0,getWidth(),getHeight(),opacity,Canvas.ALL_SAVE_FLAG);
            deferHeader=split;
            try{super.dispatchDraw(canvas);}
            finally{deferHeader=false;canvas.restoreToCount(save);}
            if(split){
                save=canvas.saveLayerAlpha(0,0,getWidth(),bottom,opacity,Canvas.ALL_SAVE_FLAG);
                try{super.drawChild(canvas,homeHeader,getDrawingTime());}
                finally{canvas.restoreToCount(save);}
            }
        }
    }

    private final class AppAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder>{
        private float gridHeight(){return gridArtworkHeight(appColumns,iconShape)+gridLabelGap()+APP_LABEL_HEIGHT;}
        @Override public int getItemViewType(int position){return position==0?0:position==1?1:2;}
        @Override public int getItemCount(){return 2+apps.size();}
        @Override public RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent,int type){
            View view;
            if(type==0){
                HomePage header=new HomePage();RecyclerView.LayoutParams hp=new RecyclerView.LayoutParams(-1,homePageHeight);hp.leftMargin=hp.rightMargin=-px(CONTENT_MARGIN);header.setLayoutParams(hp);
                heroTitle=text("",40,400,UiPalette.TEXT);heroTitle.setGravity(Gravity.BOTTOM|Gravity.START);heroTitle.setSingleLine(true);heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);heroTitle.setVisibility(View.GONE);place(header,heroTitle,820,DockLayout.FEATURED_TITLE_HEIGHT,CONTENT_MARGIN+2,0);
                heroTitle.setShadowLayer(3*unit,0,unit,UiPalette.INK);
                DockBand band=new DockBand();
                hadLiquidLabels=wallpapers.liquidDesktop();
                wallpapers.observeDock(HomeActivity.this::invalidateDockBackdrop);
                band.setClipChildren(false);place(header,band,960-2*CONTENT_MARGIN,HOME_HEADER_HEIGHT,CONTENT_MARGIN,0);
                homeHint=text("",11,400,0xa8ffffff);homeHint.setGravity(Gravity.CENTER);homeHint.setShadowLayer(2*unit,0,unit,UiPalette.INK);homeHint.setVisibility(View.GONE);
                place(header,homeHint,960-2*CONTENT_MARGIN,18,CONTENT_MARGIN,HOME_HEADER_HEIGHT-24);
                header.setTag(band);view=header;
            }else if(type==1){view=new View(HomeActivity.this);view.setLayoutParams(new RecyclerView.LayoutParams(-1,px(APP_TITLE_HEIGHT)));}
            else{Tile tile=new Tile(true);RecyclerView.LayoutParams p=new RecyclerView.LayoutParams(-1,px(gridHeight()));tile.setLayoutParams(p);view=tile;}
            return new RecyclerView.ViewHolder(view){};
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder,int position){
            if(position==0){
                HomePage header=(HomePage)holder.itemView;
                int extra=homePageHeight-px(HOME_HEADER_HEIGHT);
                ViewGroup.LayoutParams page=header.getLayoutParams();
                if(page.height!=homePageHeight){page.height=homePageHeight;header.setLayoutParams(page);}
                DockBand band=(DockBand)header.getTag();
                band.animate().cancel();
                band.setTranslationX(0);
                band.setTranslationY(extra);
                homeHint.setTranslationY(extra);
                heroTitle.setTranslationY(extra);
                if(homeHeader.getParent()!=header){
                    if(homeHeader.getParent()!=null)((ViewGroup)homeHeader.getParent()).removeView(homeHeader);
                    place(header,homeHeader,960,-1,0,0);
                }
                header.fade(1);
                dockBand=band;
                if(dockPress!=null)dockPress.cancel();
                DockLayout base=dockGeometry(-1);
                dockFocus=-2;band.restoreLayout=true;band.requestLayout();
                if(selected!=null&&!selected.showLabel&&selected.getParent()!=band)selected=null;
                while(band.getChildCount()>dock.size()){
                    View old=band.getChildAt(band.getChildCount()-1);
                    old.animate().cancel();if(old==selected)selected=null;
                    band.removeView(old);
                }
                for(int n=0;n<dock.size();n++){
                    Tile tile=band.tile(n);
                    if(tile==null){tile=new Tile();band.addView(tile);}
                    tile.bind(dock.get(n));
                    FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)tile.getLayoutParams();
                    int w=px(base.cardWidth[n]),h=px(base.cardHeight[n]+base.labelGap+base.labelSize*1.4f),lm=px(base.x[n]-CONTENT_MARGIN),tm=px(base.artworkTop(n,cachedShowDockBackground));
                    if(lp.width!=w||lp.height!=h||lp.leftMargin!=lm||lp.topMargin!=tm){lp.width=w;lp.height=h;lp.leftMargin=lm;lp.topMargin=tm;tile.setLayoutParams(lp);}
                }
                applyDockAppearance();
                updateHeroTitle();
                updateHomeHint();
            }else if(position>=2){
                RecyclerView.LayoutParams p=(RecyclerView.LayoutParams)holder.itemView.getLayoutParams();
                float width=gridArtworkWidth(appColumns,iconShape);
                p.width=cachedIconRect?-1:px(width);
                p.leftMargin=p.rightMargin=px((gridCellWidth(appColumns)-width)/2);
                p.height=px(gridHeight());
                p.bottomMargin=px(gridBottomMargin());
                Tile tile=(Tile)holder.itemView;gridTiles.add(tile);tile.bind(apps.get(position-2));
            }
        }
        @Override public void onViewRecycled(RecyclerView.ViewHolder holder){gridTiles.remove(holder.itemView);}
    }

    private final class Tile extends View {
        App app;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);final RectF imageRect=new RectF(),containedArtwork=new RectF();
        private BitmapShader artwork;private final Matrix artworkMatrix=new Matrix();
        private final Rect legacyVisibleBounds=new Rect();
        final boolean showLabel;
        private final android.text.TextPaint labelPaint=new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint.FontMetrics labelMetrics=new Paint.FontMetrics();
        private final RectF labelBounds=new RectF();
        private float labelWidth=-1,labelSize=-1,labelTextWidth;
        private String labelSource="",labelText="";
        private boolean labelFocused,labelGlass,touchHeld;
        private float downRawX,downRawY;
        private final RectF movingBadgeRect=new RectF();
        Tile(){this(false);}
        Tile(boolean showLabel){super(HomeActivity.this);this.showLabel=showLabel;
            labelPaint.setTextAlign(Paint.Align.CENTER);
            setOnClickListener(v->{if(app!=null){if(!movingPackage.isEmpty()){placeAt(this);return;}selectTile(this);launchSelected();}});
            setOnLongClickListener(v->{
                if(app==null||!movingPackage.isEmpty()||moveSaving)return true;
                if(touchHeld&&!ADD_DOCK_ENTRY.equals(app.pkg)&&startTileDrag(this))return true;
                selectTile(this);openAppActions(app);return true;
            });
            setFocusable(false);
            setFocusableInTouchMode(false);
            if(Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false);}
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    int source=event.getSource();
                    touchHeld=(source&InputDevice.SOURCE_TOUCHSCREEN)==InputDevice.SOURCE_TOUCHSCREEN
                            ||(source&InputDevice.SOURCE_STYLUS)==InputDevice.SOURCE_STYLUS;
                    downRawX=event.getRawX();downRawY=event.getRawY();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    touchHeld=false;
                    break;
            }
            return super.dispatchTouchEvent(event);
        }
        void bind(App value){
            transformTile(this,1,0,0,null,0);
            if(app!=value){
                app=value;
                setBackgroundDrawable(ADD_DOCK_ENTRY.equals(app.pkg)?DockBackdropDrawable.emptyCard(wallpapers,this,root,unit):null);
                artwork=app.libraryCover&&app.banner.hasAlpha()?null:new BitmapShader(app.banner,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                setContentDescription(app.label);
            }
            updateArtwork();invalidate();
        }
        float imageHeight(){return app!=null&&ADD_DOCK_ENTRY.equals(app.pkg)?getHeight():getWidth()/(cachedIconRect?16/9f:1);}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);updateArtwork();}
        private void updateArtwork(){
            if(app==null)return;
            if(artwork==null){float[] fit=LibraryCover.fit(app.banner.getWidth(),app.banner.getHeight(),getWidth(),imageHeight());containedArtwork.set(fit[0],fit[1],fit[2],fit[3]);return;}
            float scaleX=getWidth()/(float)app.banner.getWidth(),scaleY=imageHeight()/app.banner.getHeight();
            float scale=app.libraryCover?Math.min(scaleX,scaleY):Math.max(scaleX,scaleY);
            artworkMatrix.setScale(scale,scale);artworkMatrix.postTranslate((getWidth()-app.banner.getWidth()*scale)/2,(imageHeight()-app.banner.getHeight()*scale)/2);artwork.setLocalMatrix(artworkMatrix);
        }
        private float cardRadius(float height){
            return !ADD_DOCK_ENTRY.equals(app.pkg)&&cachedIconCircle
                    ? Math.min(getWidth(),height)/2 : SurfaceCorners.artworkRadius(getWidth(),height);
        }
        boolean compactFolder(){return getWidth()<px(105);}
        @Override public void draw(Canvas canvas){
            if(app!=null&&selected==this&&row>=0&&!showsFocusOutline()){
                float height=imageHeight();
                imageRect.set(0,0,getWidth(),height);
                if(app.members!=null)AppFolderArtwork.drawContactShadow(canvas,imageRect,unit,paint);
                else appCardShadow.draw(canvas,imageRect,cardRadius(height),artwork==null&&!app.trialArtwork?app.banner:null,
                    containedArtwork,unit);
            }
            super.draw(canvas);
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(app==null)return;float h=imageHeight(),radius=cardRadius(h);RectF rect=imageRect;rect.set(0,0,getWidth(),h);
            boolean add=ADD_DOCK_ENTRY.equals(app.pkg);
            paint.setAlpha(255);
            if(!app.trialArtwork||legacyArtwork.confirmed(app.pkg,app.coverKey)){
                drawArtwork(c,rect,radius,radius);legacyArtwork.offer(this,legacyVisibleBounds,app,()->this.app);
            }else if(!legacyArtwork.drawingSnapshot()&&resumed&&hasWindowFocus()&&isShown()
                    &&getGlobalVisibleRect(legacyVisibleBounds)&&!legacyVisibleBounds.isEmpty()
                    &&!legacyArtwork.retiring()&&legacyArtwork.trial(app.pkg,app.coverKey)){
                try{drawArtwork(c,rect,radius,radius);legacyArtwork.finish(app,true);}
                catch(RuntimeException|OutOfMemoryError failure){drawTrialPlaceholder(c,rect,radius,radius);legacyArtwork.finish(app,false);}
            }else drawTrialPlaceholder(c,rect,radius,radius);
            if(selected==this&&row>=0&&!showsFocusOutline()&&!add&&app.members==null&&!folderArtworkReplaced()){
                appCardShadow.drawFocusSheen(c,rect,radius,unit/Math.max(.01f,getScaleX()));
            }
            if(showsFocusOutline()&&!folderArtworkReplaced()){
                float outlineUnit=unit/getScaleX();
                if(app.members!=null)appFocusOutline.drawFolder(c,rect,app.folderShape,outlineUnit);
                else appFocusOutline.draw(c,rect,radius,outlineUnit);
            }
            if(!add&&!usesGridFocusLabel()&&(showLabel&&cachedShowAllAppsNames||!showLabel&&cachedTitleBelow)){
                drawAppLabel(c,h,0,getWidth(),Math.max(.01f,getScaleX()));
            }
            if(app.pkg.equals(movingPackage)){
                paint.setColor(UiPalette.TEXT);float width=px(58),height=px(20);movingBadgeRect.set(getWidth()-width-px(5),px(5),getWidth()-px(5),px(5)+height);SurfaceCorners.draw(c,movingBadgeRect,px(SurfaceCorners.CONTROL),px(SurfaceCorners.CONTROL),paint);
                paint.setColor(0xff000000);paint.setTypeface(Typeface.DEFAULT);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(px(11));c.drawText(tr("移动中","Moving"),movingBadgeRect.centerX(),movingBadgeRect.centerY()+px(4),paint);
            }
        }
        // In the densest grid the selected title can extend across the label row above its neighbors.
        private boolean usesGridFocusLabel(){
            return showLabel&&appColumns==DockStore.CAPACITY&&selected==this&&row>0&&app==currentApp();
        }
        private void drawAppLabel(Canvas canvas,float artworkHeight,float left,float right,float scale){
            DockLayout geometry=renderedDockGeometry;
            if(!showLabel&&geometry==null)return;
            boolean focused=selected==this&&row>=0;
            float textSize=showLabel?px(14):geometry.labelSize*unit/scale;
            boolean glass=wallpapers.liquidDesktop();
            float padding=focused?px(8)/scale:0;
            float textWidth=Math.max(0,right-left-px(4)/scale-2*padding);
            if(textSize!=labelSize||textWidth!=labelWidth||focused!=labelFocused||glass!=labelGlass||!app.label.equals(labelSource)){
                labelSize=textSize;
                labelWidth=textWidth;
                labelFocused=focused;labelGlass=glass;
                labelSource=app.label;
                labelPaint.setTextSize(textSize);
                labelPaint.setTypeface(focused?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
                labelPaint.setColor(focused?(glass?Color.BLACK:UiPalette.INK):UiPalette.TEXT);
                if(focused)labelPaint.clearShadowLayer();
                else labelPaint.setShadowLayer(2.25f*unit,0,unit,UiPalette.INK);
                labelText=android.text.TextUtils.ellipsize(labelSource,labelPaint,textWidth,android.text.TextUtils.TruncateAt.END).toString();
                labelTextWidth=labelPaint.measureText(labelText);
                labelPaint.getFontMetrics(labelMetrics);
            }
            if(labelText.isEmpty())return;

            float center=getWidth()/2f;
            float lineHeight=showLabel?px(APP_LABEL_HEIGHT):geometry.labelSize*1.4f*unit/scale;
            float top=showLabel?artworkHeight+px(gridLabelGap())
                    :(geometry.labelTop(cachedShowDockBackground,focusOutline)*unit-getY())/scale;
            if(focused){
                float halfWidth=labelTextWidth/2+padding;
                center=Math.max(left+halfWidth,Math.min(center,right-halfWidth));
                float edgeInset=unit/(2*scale);
                labelBounds.set(center-halfWidth,top+edgeInset,center+halfWidth,top+lineHeight-edgeInset);
                float radius=labelBounds.height()/2;
                paint.setColor(Color.WHITE);
                canvas.drawRoundRect(labelBounds,radius,radius,paint);
            }
            float baseline=top+(lineHeight-labelMetrics.descent-labelMetrics.ascent)/2;
            canvas.drawText(labelText,center,baseline,labelPaint);
        }
        private boolean showsFocusOutline(){
            return (tileDrag!=null&&tileDrag.target==this)
                ||focusOutline&&selected==this&&row>=0&&(row>0)==showLabel&&!ADD_DOCK_ENTRY.equals(app.pkg);
        }
        private boolean folderArtworkReplaced(){
            return folderOverlay!=null&&folderOverlay.replacesSourceArtwork()&&folderSourceTile!=null
                &&showLabel==folderSourceTile.showLabel&&app.pkg.equals(folderOverlay.folderId());
        }
        private void drawArtwork(Canvas c,RectF rect,float radius,float ry){
            if(app.members!=null){
                if(folderArtworkReplaced())return;
                Bitmap folderBanner=compactFolder()?app.compactBanner:app.banner;
                if(folderBanner==null||folderBanner.isRecycled())return;
                paint.setShader(null);
                c.drawBitmap(folderBanner,null,rect,paint);
                if(selected==this&&row>=0&&!showsFocusOutline())AppFolderArtwork.drawFocusRim(c,rect,app.folderShape,paint);
            }else if(artwork==null){if(app.banner==null||app.banner.isRecycled())return;paint.setShader(null);c.drawBitmap(app.banner,null,containedArtwork,paint);}
            else{paint.setShader(artwork);try{SurfaceCorners.draw(c,rect,radius,ry,paint);}finally{paint.setShader(null);}}
        }
        private void drawTrialPlaceholder(Canvas c,RectF rect,float radius,float ry){
            paint.setShader(null);paint.setColor(app.color);SurfaceCorners.draw(c,rect,radius,ry,paint);
        }

    }

    // A transparent tools Activity pauses HOME while its Dock remains visible underneath.
    private void phoneConfigurationChanged(){
        if(waitingForUnlock||wallpapers==null||UiCompat.destroyed(this))return;
        if(holiday!=null)holiday.changed();
        boolean wasRecent=appliedDesktopValues!=null&&Boolean.TRUE.equals(appliedDesktopValues.get("recent-apps"));
        if(applyDesktopSettings(false)){
            if(resumed&&!wasRecent&&desktopSettings.recentApps())refreshRecentUsage();
            updateClock();updateNetwork();
        }
        WeatherStore phoneWeather=new WeatherStore(this);
        WeatherData cached=phoneWeather.cached(chinese);
        String weatherKey=phoneWeather.key(chinese)+":"+phoneWeather.enabled()+":"+(cached==null?0:cached.fetchedAt);
        if(!weatherKey.equals(phoneWeatherKey)){
            phoneWeatherKey=weatherKey;
            weather.settingsChanged();
        }
        if(ready&&(resumed||root.getWindowVisibility()==View.VISIBLE))loadApps("phone_settings");
        String key=WallpaperStore.get(this).desktopKey();
        if(!key.equals(phoneWallpaperKey)){
            phoneWallpaperKey=key;
            syncWallpaperWeatherDemand();
            homeHeader.apply();
            wallpapers.settingsChanged();
        }else wallpapers.updateVideoVolume();
        if(screensaver!=null)screensaver.settingsChanged();
        updateTopShelf();
        DiagnosticLog.info("home.configuration.applied","parent="+DiagnosticOperation.current()+" evidence=configuration_callback_not_presentation");
    }

    static boolean phoneAction(Context context,String id,PhoneSettingsServer.Active authority){HomeActivity home=liveHome.get();if(home==null||!home.ready||UiCompat.destroyed(home)||(!"screensaver".equals(id)&&!"source".equals(id)&&!(id.startsWith("input:")&&id.length()>6)&&!(id.startsWith("app:")&&AppCoverStore.packageName(id.substring(4))))||!home.pendingHomeAction.isEmpty()||!authority.valid())return false;home.pendingHomeAction=id;home.phoneActionAuthority=authority;try{context.startActivity(new Intent(context,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));home.main.post(home::runPendingHomeAction);return true;}catch(RuntimeException unavailable){home.pendingHomeAction="";home.phoneActionAuthority=null;return false;}}
    static Bitmap previewArtwork(Context context,String pkg){return previewArtwork(context,pkg,AppArtwork.usesIcon(context));}
    static Bitmap previewArtwork(Context context,String pkg,boolean useIcon){
        HomeActivity home=liveHome.get();
        if(home==null||home.previewCatalogRevision!=home.packageRevision||UiCompat.destroyed(home))return null;
        App app=home.previewCatalog.get(pkg);
        if(app==null||app.trialArtwork||app.banner.isRecycled())return null;
        if(app.members==null&&(app.nativeIcon!=useIcon||!AppCoverStore.get(context).key(pkg).equals(app.coverKey)))return null;
        return app.banner;
    }
    static byte[] phoneBackground()throws java.io.IOException {HomeActivity home=liveHome.get();if(home==null||home.root==null||home.root.getWidth()<1)throw new java.io.IOException("背景预览不可用");Bitmap image=Bitmap.createBitmap(320,Math.max(1,Math.round(320f*home.root.getHeight()/home.root.getWidth())),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);canvas.scale(image.getWidth()/(float)home.root.getWidth(),image.getHeight()/(float)home.root.getHeight());home.wallpapers.drawDockBackground(canvas,new Paint(Paint.FILTER_BITMAP_FLAG));java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,85,output);image.recycle();return output.toByteArray();}
    static String staticWeatherPreviewKey(){HomeActivity home=liveHome.get();return home==null||home.wallpapers==null?"":home.wallpapers.staticWeatherKey();}
    private boolean phoneFirstPage(){
        return ready&&!waitingForUnlock&&!isFinishing()&&!UiCompat.destroyed(this)&&root.getWidth()>0&&root.getHeight()>0
            &&!wallCoversList&&list.getVisibility()==View.VISIBLE&&list.getScrollState()==RecyclerView.SCROLL_STATE_IDLE
            &&layout.findViewByPosition(0)!=null&&!list.canScrollVertically(-1)&&movingPackage.isEmpty()&&tileDrag==null;
    }
    static void capturePhoneBackground(HolidayScene.Placement placement,WallpaperGpuView.Capture callback){
        HomeActivity home=liveHome.get();
        if(home==null||home.wallpapers==null||home.waitingForUnlock||UiCompat.destroyed(home)){callback.ready(null);return;}
        if(placement==null){home.wallpapers.phoneBackground(callback);return;}
        if(!home.phoneFirstPage()){callback.ready(null);return;}
        // Draw only HOME's wallpaper and actual first page. Never copy a QR panel, dialog or running greeting.
        home.wallpapers.phoneDesktopBackground(image->{
            if(image==null){callback.ready(null);return;}
            try{
                if(home!=liveHome.get()||!home.phoneFirstPage()){image.recycle();callback.ready(null);return;}
                int width=home.root.getWidth(),height=home.root.getHeight();
                Canvas canvas=new Canvas(image);
                canvas.scale(image.getWidth()/(float)width,image.getHeight()/(float)height);
                canvas.translate(home.list.getLeft(),home.list.getTop());
                home.drawSnapshotView(home.list,canvas);
                HomeHeaderView header=home.homeHeader;
                header.placeGreeting(placement,width,height);
                placement.x/=width;placement.y/=height;placement.scale/=width;
            }catch(RuntimeException|OutOfMemoryError unavailable){image.recycle();callback.ready(null);return;}
            callback.ready(image);
        });
    }
    static void previewQuickAdjustment(String id,Integer value){HomeActivity home=liveHome.get();if(home==null)return;home.main.post(()->{if(UiCompat.destroyed(home)||home.waitingForUnlock)return;switch(id){case "brightness":home.brightnessDraft=value;home.updateWallpaperBlur();break;case "homeBlur":home.blurDraft=value;home.updateWallpaperBlur();break;case "dockScale":home.dockScaleDraft=value;home.dockGeometries=null;home.updateDock(false);break;case "dockMagnification":home.dockMagnificationDraft=value;home.dockGeometries=null;home.updateDock(false);break;}});}
    static int maximumQuickDockScale(Context context){HomeActivity home=liveHome.get();DesktopSettingsStore settings=new DesktopSettingsStore(context);int count=home!=null&&!UiCompat.destroyed(home)?home.dock.size():Math.min(new DockStore(context).load().size(),settings.appearance("dock-limit"));if(home!=null&&home.dock.size()==1&&ADD_DOCK_ENTRY.equals(home.dock.get(0).pkg))count=0;return DockLayout.maximumScale(count,settings.iconShape(),settings.appTitlePosition());}
    private void openRemoteHomeTools(boolean buttons,String id){
        openHomeTools(buttons,id);
        KeySounds.play(this,KeySoundPolicy.CONFIRM);
    }
    private void openHomeTools(boolean buttons,String id){openHomeTools(buttons,id,false);}
    private void openHomeTools(boolean buttons,String id,boolean fromQuick){if(!buttons&&id.isEmpty()){showQuickControls(null,"");return;}saveFocus();leaveHome(()->startActivityForResult(settingsIntent(HomeToolsActivity.class).putExtra("mode",buttons?"buttons":"control").putExtra("home-button",id).putExtra("chinese",chinese).putExtra("inline-quick-origin",fromQuick),HomeToolsActivity.REQUEST));}
    private void showQuickControls(Bundle saved,String focus){
        if(quickControls!=null)return;ManagementUi.performanceAction("quick_controls");cancelInputWork();cancelConfirm();cancelFocusRestore("quick_controls");screensaver.pause();
        if(scrollAnimation!=null)scrollAnimation.cancel();list.stopScroll();int control=homeButtonIndex("control");row=control>=0?-1:0;if(control>=0)topColumn=control;focusCurrent(false);saveFocus();
        if(saved==null&&!focus.isEmpty()){saved=new Bundle();saved.putBoolean("quick-phone-expanded",true);saved.putString("quick-focus",focus);}
        quickControlsOpening=true;
        try{quickControls=new HomeQuickControlOverlay(this,root,list,homeHeader,unit,chinese,this::drawQuickControlBackdrop,new SettingsSheetBackdrop.SourceState(){@Override public boolean available(){return wallpapers.hasBackdropFrame();}@Override public boolean preblurred(){return wallpapers.backdropPreblurred();}},saved);quickControls.resume();}
        finally{quickControlsOpening=false;updateTopShelf();}
    }
    void closeQuickControls(boolean dock){
        quickReturn="";restoredQuickControls=null;
        HomeQuickControlOverlay quick=quickControls;if(quick==null)return;quickControls=null;quick.destroy();cancelConfirm();
        int index=homeButtonIndex("control");row=!dock&&index>=0?-1:0;if(row<0)topColumn=index;else column=Math.min(restoreColumn,maxColumn(0));focusCurrent(false);screensaver.availabilityChanged();
    }
    void activateQuickHeader(String id){closeQuickControls(false);if(!"control".equals(id))executeHomeButton(id);}
    void executeQuickControl(String id){
        if(quickControls==null||quickSettingsOpening||(!QuickControlStore.PANEL_ITEMS.contains(id)&&!ShortcutFolder.bound(id)))return;
        if("original".equals(id)){switchQuickDesktop();return;}
        if("keySounds".equals(id)||"mute".equals(id)){
            try{if("keySounds".equals(id))desktopSettings.savePhoneValue("key-sounds",!desktopSettings.keySounds());else desktopSettings.toggleWallpaperSound();PhoneSettingsSession.get(this).configurationChanged();KeyFeedback.confirm(this);}catch(IOException error){OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,error.getMessage());}return;
        }
        if(QuickControlStore.SETTINGS.equals(id)){quickSettingsOpening=true;leaveHome(()->startActivity(settingsIntent(DesktopSettingsActivity.class)));KeyFeedback.confirm(this);return;}
        closeQuickControls(false);
        KeyFeedback.confirm(this);
        if(ShortcutFolder.bound(id)){openFolderShortcut(id,true);return;}
        if(QuickControlStore.GUARD.equals(id)){openHomeTools(false,id,true);return;}
        if("source".equals(id)){showInputs();return;}
        if("screensaver".equals(id)){screensaver.enter();return;}
        if("child".equals(id)||"apps".equals(id)||"wallpaper".equals(id)){
            int page="child".equals(id)?SettingsPages.CHILD:"apps".equals(id)?SettingsPages.APPS:SettingsPages.DESKTOP;
            leaveHome(()->startActivity(settingsIntent(AppManagementActivity.class).putExtra("management-page",page).putExtra("quick-selected",id).putExtra("desktop-background-entry","wallpaper".equals(id))));return;
        }
        if("network".equals(id)||"bluetooth".equals(id)||"systemSettings".equals(id)){leaveHome(()->{if(!new SystemSettingsRouter(this).open("network".equals(id)?Settings.ACTION_WIFI_SETTINGS:"bluetooth".equals(id)?Settings.ACTION_BLUETOOTH_SETTINGS:Settings.ACTION_SETTINGS)){wallpapers.resume();OperationFeedback.error(this,"设置未能打开，可前往桌面设置「通用」配对入口或使用遥控器");}});return;}
        leaveHome(()->startActivity(settingsIntent(HomeToolsActivity.class).putExtra("mode","control").putExtra("home-button",id).putExtra("inline-quick-origin",true).putExtra("chinese",chinese)));
    }
    private void switchQuickDesktop(){
        if(quickDesktopSwitching){OperationFeedback.get(this).show(OperationFeedback.Kind.INFO,"正在切换原桌面，请稍候");return;}
        HomeQuickControlOverlay quick=quickControls;DesktopSwitch engine=DesktopSwitch.get(this);quickDesktopSwitching=true;
        KeyFeedback.confirm(this);
        engine.worker.execute(()->{
            String problem=null;
            try{
                JSONObject state=engine.state();String error=state.optString("problem");if(!error.isEmpty())throw new IOException(error);
                engine.execute("stock",state.optString("revision"),()->quickControls==quick&&!isFinishing()&&!UiCompat.destroyed(this));
            }catch(Exception failure){problem=DesktopSwitch.message(failure);}
            String error=problem;main.post(()->{
                quickDesktopSwitching=false;if(quickControls!=quick||isFinishing()||UiCompat.destroyed(this))return;
                if(error==null)closeQuickControls(false);else OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,error);
            });
        });
    }
    private void runPendingHomeAction(){
        if(!resumed||!ready||!hasWindowFocus())return;
        if(!pendingFeedback.isEmpty()){String text=pendingFeedback;pendingFeedback="";operationFeedback.show(pendingFeedbackSuccess?OperationFeedback.Kind.SUCCESS:OperationFeedback.Kind.INFO,text);}
        if(pendingDockFocus){pendingDockFocus=false;pendingButtonFocus="";quickReturn="";applyDesktopSettings();row=0;column=Math.min(restoreColumn,maxColumn(0));activePackage="";focusCurrent(false);}
        else if(!pendingButtonFocus.isEmpty()){applyDesktopSettings();int index=homeButtonIndex(pendingButtonFocus);pendingButtonFocus="";if(index>=0){row=-1;topColumn=index;focusCurrent(false);}}
        if(pendingHomeAction==null||pendingHomeAction.isEmpty())return;String action=pendingHomeAction;pendingHomeAction="";PhoneSettingsServer.Active authority=phoneActionAuthority;phoneActionAuthority=null;if(authority!=null&&!authority.valid())return;if(action.startsWith("input:")){openPhoneInputCandidate(action.substring(6));return;}if(action.startsWith("app:")){String pkg=action.substring(4);Intent launch=new BootAppStore(this).launchIntent(pkg);if(launch==null||new HomeVisibilityStore(this).hidden(pkg))return;leaveHome(()->{if(authority==null||!authority.valid())return;if(ChildBlockActivity.gate(this,pkg))return;if(new HomeGuardState(this).protects(pkg))HomeGuardService.allowOriginal();if(ExternalActivityLauncher.open(this,"phone.app.open",launch))RecentApps.opened(this,pkg);});return;}if(ShortcutFolder.bound(action)&&action.equals(quickReturn)){quickReturn="";openFolderShortcut(action,true);return;}executeHomeButton(action);
    }
    private void returnToQuick(){
        if(quickReturn.isEmpty()&&restoredQuickControls==null||pendingHomeAction!=null&&!pendingHomeAction.isEmpty()||!resumed||!ready||!hasWindowFocus()||inputDiscoveryPending||screensaver.showing()||wallpapers.pickerShowing()||inputPopup!=null&&inputPopup.isShowing())return;
        String id=quickReturn;quickReturn="";Bundle saved=restoredQuickControls;restoredQuickControls=null;showQuickControls(saved,id);
    }
    private void executeHomeButton(String id){
        if(quickControls!=null){activateQuickHeader(id);return;}
        if(ShortcutFolder.bound(id)){openFolderShortcut(id,false);return;}
        if("settings".equals(id))ManagementUi.performanceAction("desktop_settings");
        switch(id){case "settings":leaveHome(()->startActivity(settingsIntent(DesktopSettingsActivity.class)));break;case "systemSettings":openSettings(Settings.ACTION_SETTINGS);break;case "network":openSettings(Settings.ACTION_WIFI_SETTINGS);break;case "source":showInputs();break;case "screensaver":screensaver.enter();break;case "wallpaper":wallpapers.showPicker();break;
            case "keySounds":desktopSettings.keySounds(!desktopSettings.keySounds());break;
            case "mute":try{desktopSettings.toggleWallpaperSound();PhoneSettingsSession.get(this).configurationChanged();}catch(java.io.IOException error){OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,error.getMessage());}break;
            default:openHomeTools(false,"control".equals(id)?"":id);break;
        }
    }
    private String topEntry(){
        if(row>=0 || topColumn<0 || topColumn>=visiblePills.size())return "none";
        return topColumn<homeHeader.buttonIds.size()?homeHeader.buttonIds.get(topColumn):"none";
    }
    private int homeButtonIndex(String id){
        int index=homeHeader.buttonIds.indexOf(id);
        return index<visiblePills.size()?index:-1;
    }
    private void systemEntryLifecycle(String state){
        if(!systemEntryPending.isEmpty())DiagnosticLog.info("home.action.lifecycle","entry="+systemEntryPending+" elapsedMs="+(android.os.SystemClock.elapsedRealtime()-systemEntryStarted)+" state="+state);
    }
    private void cancelInputWork(){cancelInputWork(false);}
    private void cancelInputWork(boolean keepPermission){
        if(!keepPermission&&tvInputs!=null)tvInputs.pendingTvInput=null;
        if(!pairingPreparation.isEmpty()){SourcePairing pairing=SourcePairing.existing();if(pairing!=null)pairing.cancelPreparation(pairingPreparation);pairingPreparation="";}
        inputWork.cancel();automaticInputPending=false;++inputDiscoveryGeneration;++systemEntryGeneration;inputDiscoveryPending=false;
        if(!maintenanceInputRequest.isEmpty()){DeviceInputProfile.cancelled(maintenanceInputRequest);maintenanceInputRequest="";}
        if(!maintenanceEntryRequest.isEmpty()){SystemEntryMaintenance.cancelled(maintenanceEntryRequest);maintenanceEntryRequest="";}
        if(!systemEntryDispatched&&!systemEntryPending.isEmpty()){
            systemEntryLifecycle("cancelled_unverified");systemEntryPending="";
            if(!keepPermission)resumeCancelledEntry();
        }
    }
    private void resumeCancelledEntry(){if(inputActive()&&hasWindowFocus()&&HomeGuardState.interactive(this)&&wallpapers!=null)wallpapers.resume();}
    private boolean inputActive(){return resumed&&!isFinishing()&&!UiCompat.destroyed(this);}
    private void leaveSystemEntry(String entry,Runnable action){
        cancelInputWork();leaveSystemEntryPrepared(entry,action);
    }
    private void leaveSystemEntryPrepared(String entry,Runnable action){
        if(entry.startsWith("input."))InputTransitionEvidence.begin("home_"+entry,"unknown");
        final int request=systemEntryGeneration;
        systemEntryPending=entry;systemEntryDispatched=false;systemEntryStarted=android.os.SystemClock.elapsedRealtime();
        DiagnosticLog.info("home.action.request","entry="+entry+" ready="+ready+" resumed="+resumed+" windowFocus="+hasWindowFocus()+" api="+Build.VERSION.SDK_INT);
        leaveHomePrepared(()->{if(request!=systemEntryGeneration){if(systemEntryPending.isEmpty())resumeCancelledEntry();return;}systemEntryLifecycle("wallpaper_exit_ready");action.run();});
    }
    private void systemEntryResult(boolean dispatched){systemEntryResult(dispatched,false);}
    private void systemEntryResult(boolean dispatched,boolean automatic){
        if(systemEntryPending.startsWith("input."))DiagnosticLog.info("input.transition.dispatch",InputTransitionEvidence.fields()+" entry="+systemEntryPending+" dispatched="+dispatched+" automatic="+automatic);
        systemEntryDispatched=dispatched;
        if(dispatched && systemEntryPending.startsWith("input."))HomeGuardService.savedInputSelected(this,automatic);
        systemEntryLifecycle(dispatched?"dispatched_unverified":"not_dispatched");
        if(!dispatched)systemEntryPending="";
    }
    private void openSettings(String action){
        leaveSystemEntry(Settings.ACTION_WIFI_SETTINGS.equals(action)?"network":"settings",()->{
            boolean opened=new SystemSettingsRouter(this).open(action);systemEntryResult(opened);
            if(!opened){wallpapers.resume();OperationFeedback.get(this).show(OperationFeedback.Kind.ERROR,tr("入口暂不可用，可前往桌面设置「通用」配对入口或使用遥控器","Entry unavailable; pair it in Desktop Settings or use the TV remote"));}
        });
    }

    private void openInputPairingSettings(){openHomeTools(false,"source");}
    private void openPhoneInputCandidate(String candidateId){
        Context app=getApplicationContext();
        HomeGuardService.bootSourceUserAction(this,"phone_switch");
        leaveSystemEntry("input.phone_switch",()->inputWork.submit(()->{
            SourceSearch.Candidate candidate=SourcePairing.get(app).candidate(candidateId);
            return candidate==null?null:candidate.prepare(app,null);
        },(launch,failure)->dispatchSavedHdmi(launch,failure,false)));
    }
    private void openPairedAdbEntry(JSONObject paired){
        Context app=getApplicationContext();
        HomeGuardService.bootSourceUserAction(this);
        leaveSystemEntry("input.paired_adb",()->inputWork.submit(()->{
            SourceSearch.Candidate candidate=SourcePairing.preferred(app,paired);
            return candidate==null?null:candidate.prepare(app,null);
        },(launch,failure)->{
            if(!inputActive())return;
            if(launch==null){systemEntryResult(false);wallpapers.resume();showInputIssue(tr("入口需要重新确认","Input needs confirmation"),tr("请进入信号源配置重新配对。","Open input settings to pair again."));return;}
            inputWork.submit(()->launch.dispatch(app),(opened,error)->{
                if(!inputActive())return;
                systemEntryResult(Boolean.TRUE.equals(opened));
                if(!Boolean.TRUE.equals(opened)){wallpapers.resume();showInputIssue(tr("信号源入口暂不可用","Input entry unavailable"),tr("请检查本机调试连接，或进入信号源配置重新配对。","Check local ADB or open input settings to pair again."));}
            });
        }));
    }
    private String pairedAdbPanelLabel(TvInputPanels.Snapshot panels,JSONObject paired){
        String id=paired.optString("id");
        for(TvInputPanels.Panel panel:panels.panels)if(panel.component!=null&&id.equals(SystemEntryMaintenance.panelId(panel)))return panel.profile.label(chinese);
        return tr("原厂信号源菜单","Native input panel");
    }
    private void showInputs(){
        if(inputDiscoveryPending)return;
        HomeGuardService.bootSourceUserAction(this);
        DiagnosticLog.info("input.request","api="+Build.VERSION.SDK_INT+" standardSupported="+(Build.VERSION.SDK_INT>=21));
        cancelInputWork();inputDiscoveryPending=true;int request=++inputDiscoveryGeneration;
        if(Build.VERSION.SDK_INT>=21){if(tvInputs==null)tvInputs=new TvInputs();tvInputs.show(request);return;}
        Context app=getApplicationContext();
        inputWork.submit(()->new android.util.Pair<>(new TvInputPanels(app).inspect(),VendorTvInputs.legacySources(app)),(result,failure)->{
            if(!finishInputDiscovery(request))return;
            if(failure!=null){showInputIssue(tr("信号源读取失败","Input discovery failed"),tr("请重新检测","Detect again"));return;}
            TvInputPanels.Snapshot snapshot=result.first;List<VendorTvInputs.Source> sources=result.second;
            List<TvInputPanels.Panel> panels=snapshot.availablePanels();
            JSONObject paired=new SourcePairingStore(this).entry();
            boolean pairedAdb=paired!=null&&"adb".equals(paired.optString("transport"));
            String pairedId=pairedAdb?paired.optString("id"):"";
            if(!sources.isEmpty()||!panels.isEmpty()||pairedAdb){
                ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
                boolean adbAdded=false;
                for(TvInputPanels.Panel panel:panels)if(panel.profile.preferred){
                    boolean useAdb=pairedAdb&&panel.component!=null&&pairedId.equals(SystemEntryMaintenance.panelId(panel));
                    if(useAdb)adbAdded=true;
                    labels.add(panel.profile.label(chinese));actions.add(useAdb?()->openPairedAdbEntry(paired):()->openNativeInputs(panel));
                }
                for(VendorTvInputs.Source source:sources){labels.add(source.label);actions.add(()->openLegacyInput(source.key));}
                for(TvInputPanels.Panel panel:panels)if(!panel.profile.preferred){
                    boolean useAdb=pairedAdb&&panel.component!=null&&pairedId.equals(SystemEntryMaintenance.panelId(panel));
                    if(useAdb)adbAdded=true;
                    labels.add(panel.profile.label(chinese));actions.add(useAdb?()->openPairedAdbEntry(paired):()->openNativeInputs(panel));
                }
                if(pairedAdb&&!adbAdded){labels.add(pairedAdbPanelLabel(snapshot,paired));actions.add(()->openPairedAdbEntry(paired));}
                labels.add(tr("信号源配置","Input settings"));actions.add(this::openInputPairingSettings);
                android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                    .setItems(labels.toArray(new String[0]),(d,index)->actions.get(index).run()).create();
                showSettingsDialog(dialog,tr("信号源","Inputs"));return;
            }
            String reason=snapshot.problem(chinese);
            if(reason.isEmpty())reason=tr("此系统不支持标准信号源列表。","This system has no standard input list.");
            showInputIssue(tr("未找到可用信号源","No input found"),inputAdvice(reason));
        });
    }
    private void openLegacyInput(String id){
        leaveSystemEntry("input.vendor",()->{
            Context app=getApplicationContext();
            inputWork.submit(()->{
                VendorTvInputs.Source selected=null;
                for(VendorTvInputs.Source source:VendorTvInputs.legacySources(app))if(id.equals(source.key)){if(selected!=null)return null;selected=source;}
                return selected==null?null:SavedInputLaunch.vendor(app,selected);
            },(launch,failure)->dispatchSavedHdmi(launch,failure,false));
        });
    }
    private boolean finishInputDiscovery(int request){
        if(request!=inputDiscoveryGeneration)return false;inputDiscoveryPending=false;
        return resumed&&!isFinishing()&&!UiCompat.destroyed(this)&&hasWindowFocus();
    }
    private String nativeInputProblem(TvInputPanels.PanelState state){
        switch(state){
            case DISABLED:return tr("原厂信号源组件已停用，请在电视系统中检查组件状态。","The native input component is disabled. Check its state in TV settings.");
            case RESTRICTED:return tr("系统不允许 Quiet TV 调用此信号源入口，请使用电视遥控器信号源键。","The system restricts this input entry. Use the remote input key.");
            case UNAVAILABLE:return tr("原厂信号源入口已变化或不再可用，请重新检测。","The native input entry changed or is unavailable. Detect again.");
            default:return tr("原厂信号源启动失败，请使用电视遥控器信号源键。","The native input panel failed to start. Use the remote input key.");
        }
    }
    private void openNativeInputs(TvInputPanels.Panel panel){
        leaveSystemEntry("input.panel",()->{
            TvInputPanels.PanelState state=new TvInputPanels(this).open(panel);systemEntryResult(state==TvInputPanels.PanelState.READY);
            if(state!=TvInputPanels.PanelState.READY){wallpapers.resume();showInputIssue(tr("信号源入口不可用","Input entry unavailable"),nativeInputProblem(state));}
        });
    }
    private void drawQuickControlBackdrop(Canvas canvas, Paint paint){
        wallpapers.drawGlassBackground(canvas,paint);
        // Capture the desktop underneath both the diffuse body and the lens. The overlay is a sibling.
        if(GlassStyle.get(this).mode()==GlassStyle.Mode.LIQUID)drawSnapshotView(list,canvas);
    }
    private void drawSnapshotView(View view,Canvas canvas){
        boolean wasDrawing=legacyArtwork.drawingSnapshot();legacyArtwork.setDrawingSnapshot(true);
        try{view.draw(canvas);}finally{legacyArtwork.setDrawingSnapshot(wasDrawing);}
    }
    private void showSettingsDialog(android.app.AlertDialog dialog,String title){
        ControlStyle.dialogNavigation(dialog,title,tr("关闭","Close"),unit);
        dialog.show();
        ControlStyle.dialog(dialog,unit,(canvas,paint)->{wallpapers.drawGlassBackground(canvas,paint);if(!GlassStyle.liquidActive())drawSnapshotView(root,canvas);},loader);
    }
    private String inputAdvice(String reason){
        String advice=tr("请重新检测，或使用遥控器的信号源键。","Try detecting again or press Input on your TV remote.");
        return reason.isEmpty()?advice:reason+"\n"+advice;
    }
    private void showInputIssue(String title,String message){
        showInputIssue(title,message,tr("搜索与配对","Search and pair"));
    }
    private void showInputIssue(String title,String message,String configure){
        DiagnosticLog.info("input.problem","dialog_shown");
        android.app.AlertDialog.Builder builder=new android.app.AlertDialog.Builder(this).setMessage(message)
            .setNeutralButton(tr("重新检测","Detect again"),(d,w)->main.post(this::showInputs));
        builder.setPositiveButton(configure,(d,w)->openInputPairingSettings());
        android.app.AlertDialog dialog=builder.create();
        dialog.setOnDismissListener(d->main.post(this::updateHeaderFocus));showSettingsDialog(dialog,title);
    }

    @android.annotation.TargetApi(24)
    private static final class Api24 {
        static Runnable observe(HomeActivity home){
            ConnectivityManager manager=(ConnectivityManager)home.getApplicationContext().getSystemService(CONNECTIVITY_SERVICE);
            // Availability and capabilities arrive in bursts. Read the current network once on the UI thread.
            Runnable refresh=()->{if(home.resumed)home.updateNetwork();};
            ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
                private void changed(){
                    home.main.removeCallbacks(refresh);
                    home.main.post(refresh);
                }
                @Override public void onAvailable(Network n){changed();}
                @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){changed();}
                @Override public void onLost(Network n){changed();}
            };
            manager.registerDefaultNetworkCallback(callback);
            return ()->{manager.unregisterNetworkCallback(callback);home.main.removeCallbacks(refresh);};
        }
    }

    @android.annotation.TargetApi(21)
    private final class TvInputs {
        private TvInputInfo pendingTvInput;
        void openPending(){if(pendingTvInput!=null && resumed && checkCallingOrSelfPermission("android.permission.READ_TV_LISTINGS")==PackageManager.PERMISSION_GRANTED){TvInputInfo input=pendingTvInput;pendingTvInput=null;openInput(input);}}
        void show(int request){
            Context app=getApplicationContext();
            inputWork.submit(()->new TvInputController(app).inspectSources(),(snapshot,failure)->{
                if(!finishInputDiscovery(request))return;
                if(failure!=null){showInputProblem(tr("信号源读取失败，请重新检测","Input discovery failed; detect again"));return;}
                present(snapshot,snapshot.vendor);
            });
        }
        void launch(String id,boolean vendor,String maintenance){
            leaveSystemEntry(!maintenance.isEmpty()?"input.maintenance":vendor?"input.vendor":"input.standard",()->{
                Context app=getApplicationContext();
                inputWork.submit(()->InputLaunch.resolve(app,id,vendor),this::dispatch);
            });
            maintenanceInputRequest=maintenance;
        }
        private void dispatch(InputLaunch launch,Exception failure){dispatch(launch,failure,false);}
        private void dispatch(InputLaunch launch,Exception failure,boolean automatic){
            if(!inputActive())return;
            if(failure!=null)DiagnosticLog.error("input.prepare.failed",failure);
            if(launch==null||!launch.current(HomeActivity.this)){finishLaunch(false,null,automatic);return;}
            if(launch.blocking()){
                // An issued provider transaction cannot be retracted. Never apply its late UI reply.
                HomeGuardService.savedInputSelected(HomeActivity.this,automatic);Context app=getApplicationContext();
                inputWork.submit(()->launch.dispatch(app),(opened,error)->{if(inputActive())finishLaunch(Boolean.TRUE.equals(opened),launch,automatic);});
            }else{
                boolean opened=launch.dispatch(HomeActivity.this);
                if(!opened&&launch.channelsPending){Context app=getApplicationContext();inputWork.submit(()->launch.channels(app),(next,error)->dispatch(next,error,automatic));}
                else finishLaunch(opened,launch,automatic);
            }
        }
        private void finishLaunch(boolean opened,InputLaunch launch,boolean automatic){
            automaticInputPending=false;
            if(!maintenanceInputRequest.isEmpty()){DeviceInputProfile.dispatched(maintenanceInputRequest,opened);maintenanceInputRequest="";}
            systemEntryResult(opened,automatic);
            if(opened){if(automatic)new BootAppStore(HomeActivity.this).dispatched(BootAppStore.HDMI,launch.foregroundComponent());return;}
            HomeGuardService.cancelInputTransition();wallpapers.resume();
            if(launch!=null&&launch.issue==InputLaunch.Issue.PERMISSION){
                if(Build.VERSION.SDK_INT>=23){pendingTvInput=launch.input;requestPermissions(new String[]{"android.permission.READ_TV_LISTINGS"},102);}
                else showInputProblem(tr("系统未授予电视频道读取权限","TV channel permission was not granted by the system"));return;
            }
            if(launch!=null&&launch.issue==InputLaunch.Issue.NO_CHANNELS){
                android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(HomeActivity.this)
                    .setMessage(tr("连接天线或有线电视后，请在信号源设置中搜台。","Connect an antenna or cable, then scan for channels in input settings."));
                Intent setup=launch.input.createSetupIntent();
                if(setup!=null)dialog.setPositiveButton(tr("信号源设置","Set up input"),(d,w)->leaveSystemEntry("input.setup",()->{
                    try{startActivity(setup);systemEntryResult(true);}catch(RuntimeException unavailable){systemEntryResult(false);wallpapers.resume();showInputProblem(tr("信号源设置不可用","Input setup unavailable"));}
                }));
                showSettingsDialog(dialog.create(),tr("尚未配置电视频道","No TV channels configured"));return;
            }
            showInputProblem(inputAdvice(tr("信号源暂不可用。","Input unavailable.")));
        }
        private void present(TvInputController.Snapshot snapshot,VendorTvInputs.Discovery discovery){
            List<VendorTvInputs.Source> vendor=discovery.sources;
            JSONObject paired=new SourcePairingStore(HomeActivity.this).entry();
            boolean pairedAdb=paired!=null&&"adb".equals(paired.optString("transport"));
            String pairedId=pairedAdb?paired.optString("id"):"";
            DiagnosticLog.info("input.menu.inspect","standard="+snapshot.state+" inputs="+snapshot.inputs.size()+" vendor="+vendor.size()+" panels="+snapshot.nativePanels.panels.size()+" profilesUnavailable="+snapshot.nativePanels.profilesUnavailable+" pairedAdb="+pairedAdb);
            ArrayList<TvInputInfo> inputs=snapshot.inputs;
            Collections.sort(inputs,(a,b)->{
                int ar=a.getType()==TvInputInfo.TYPE_HDMI?0:a.isPassthroughInput()?1:2;
                int br=b.getType()==TvInputInfo.TYPE_HDMI?0:b.isPassthroughInput()?1:2;
                return ar==br?inputName(a).compareTo(inputName(b)):Integer.compare(ar,br);
            });
            LinearLayout menu=new KeyFeedback.Menu(HomeActivity.this);menu.setOrientation(LinearLayout.VERTICAL);menu.setPadding(px(7),px(7),px(7),px(7));
            ArrayList<TextView> choices=new ArrayList<>();HashSet<String> tuners=new HashSet<>();
            List<TvInputPanels.Panel> panels=snapshot.availablePanels();
            boolean adbAdded=false;
            for(TvInputPanels.Panel nativeChoice:panels)if(nativeChoice.profile.preferred){
                boolean useAdb=pairedAdb&&nativeChoice.component!=null&&pairedId.equals(SystemEntryMaintenance.panelId(nativeChoice));
                if(useAdb)adbAdded=true;
                addInputChoice(menu,choices,nativeChoice.profile.label(chinese),useAdb?()->openPairedAdbEntry(paired):()->openNativeInputs(nativeChoice));
            }
            for(TvInputInfo info:inputs){
                if(!info.isPassthroughInput() && !tuners.add("live"))continue;
                addInputChoice(menu,choices,inputName(info),()->openInput(info));
            }
            for(VendorTvInputs.Source source:vendor)addInputChoice(menu,choices,source.label,()->launch(source.key,true,""));
            for(TvInputPanels.Panel nativeChoice:panels)if(!nativeChoice.profile.preferred){
                boolean useAdb=pairedAdb&&nativeChoice.component!=null&&pairedId.equals(SystemEntryMaintenance.panelId(nativeChoice));
                if(useAdb)adbAdded=true;
                addInputChoice(menu,choices,nativeChoice.profile.label(chinese),useAdb?()->openPairedAdbEntry(paired):()->openNativeInputs(nativeChoice));
            }
            if(pairedAdb&&!adbAdded)addInputChoice(menu,choices,pairedAdbPanelLabel(snapshot.nativePanels,paired),()->openPairedAdbEntry(paired));
            DiagnosticLog.info("input.menu","choices="+choices.size());
            if(choices.isEmpty()){showUnavailableInputs(snapshot,discovery);return;}
            View divider=new View(HomeActivity.this);divider.setBackgroundColor(UiPalette.EDGE);
            LinearLayout.LayoutParams dividerLp=new LinearLayout.LayoutParams(-1,Math.max(1,px(.5f)));dividerLp.setMargins(px(8),px(5),px(8),px(5));menu.addView(divider,dividerLp);
            addInputChoice(menu,choices,tr("信号源配置","Input settings"),HomeActivity.this::openInputPairingSettings);
            if(snapshot.itemFailures>0){TextView note=text(tr("部分输入信息读取失败","Some inputs could not be read"),12,400,UiPalette.SECONDARY);note.setPadding(px(12),px(8),px(12),px(8));menu.addView(note);}
            ScrollView scroll=new ScrollView(HomeActivity.this);scroll.setVerticalScrollBarEnabled(false);scroll.addView(menu,new FrameLayout.LayoutParams(-1,-2));
            SettingsSheetBackdrop backdrop=new SettingsSheetBackdrop(scroll,unit,wallpapers::drawGlassBackground,loader).translucentFallback();
            scroll.setBackgroundDrawable(backdrop);backdrop.followWindowFocus();
            int maxHeight=root!=null&&root.getHeight()>px(160)?root.getHeight()-px(108):-2;
            int estimated=choices.size()*px(40)+px(28)+(snapshot.itemFailures>0?px(34):0);
            int popupHeight=maxHeight>0&&estimated>maxHeight?maxHeight:-2;
            inputPopup=new KeyFeedback.Popup(HomeActivity.this,scroll,px(222),popupHeight);inputPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));inputPopup.setElevation(px(14));inputPopup.setOutsideTouchable(true);
            inputPopup.setOnDismissListener(()->main.post(()->{updateHeaderFocus();updateTopShelf();}));
            for(int n=0;n<choices.size();n++){
                final int index=n;TextView choice=choices.get(n);
                choice.setOnKeyListener((v,key,event)->{
                    if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)return true;
                    if(key==KeyEvent.KEYCODE_DPAD_UP || key==KeyEvent.KEYCODE_DPAD_DOWN){if(event.getAction()==KeyEvent.ACTION_DOWN)choices.get(Math.max(0,Math.min(choices.size()-1,index+(key==KeyEvent.KEYCODE_DPAD_UP?-1:1)))).requestFocus();return true;}return false;
                });
            }
            int top=px(77);
            if(inputButton!=null&&inputButton.isShown()){
                int[] position=new int[2];inputButton.getLocationInWindow(position);
                top=position[1]+inputButton.getHeight()+px(9);
            }
            inputPopup.showAtLocation(root,Gravity.TOP|Gravity.RIGHT,px(HomeHeaderView.RIGHT_BUTTON_MARGIN),top);
            choices.get(0).requestFocus();updateTopShelf();
        }

        private void addInputChoice(LinearLayout menu,ArrayList<TextView> choices,String title,Runnable action){
            TextView choice=text(title,15,400,UiPalette.TEXT);
            choice.setPadding(px(16),0,px(12),0);
            choice.setGravity(Gravity.CENTER_VERTICAL);
            choice.setFocusable(true);
            choice.setFocusableInTouchMode(true);
            ControlStyle.useCustomFocus(choice);
            choice.setBackgroundDrawable(new SettingsFocusDrawable(unit,SurfaceCorners.CARD,Color.TRANSPARENT));
            choice.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            final int choiceIndex=choices.size();choice.setOnClickListener(v->{DiagnosticLog.info("input.menu.select","index="+choiceIndex);inputPopup.closeQuietly();action.run();KeyFeedback.confirm(HomeActivity.this);});
            choices.add(choice);menu.addView(choice,new LinearLayout.LayoutParams(-1,px(40)));
        }

        private void showUnavailableInputs(TvInputController.Snapshot snapshot,VendorTvInputs.Discovery vendor){
            String title;
            switch(snapshot.state){
                case UNAVAILABLE:title=tr("系统未提供信号源服务","Input service unavailable");break;
                case RESTRICTED:title=tr("系统限制了信号源访问","Input access restricted");break;
                case FAILED:title=tr("信号源读取失败","Input discovery failed");break;
                case FILTERED:title=tr("信号源已隐藏或被过滤","Inputs hidden or filtered");break;
                default:title=tr("未找到可用信号源","No input found");
            }
            String reason=snapshot.nativePanels.problem(chinese);
            if(reason.isEmpty()&&(vendor.restricted||vendor.disabled||vendor.failed||vendor.sdkUnavailable))
                reason=vendor.problem(chinese);
            showInputIssue(title,inputAdvice(reason));
        }
        private void showInputProblem(String message){showInputIssue(tr("信号源切换未完成","Input switch incomplete"),message);}

        private void openInput(TvInputInfo info){launch(info.getId(),false,"");}


        private String inputName(TvInputInfo info){
            String paired=new SourcePairingStore(HomeActivity.this).label(info.getId());if(!paired.isEmpty())return paired;
            String custom=new DeviceInputProfile(HomeActivity.this).label(info.getId());if(!custom.isEmpty())return custom;
            if(!info.isPassthroughInput())return tr("电视直播","Live TV");
            if(info.getType()==TvInputInfo.TYPE_HDMI || info.getType()==TvInputInfo.TYPE_DISPLAY_PORT)return new TvInputController(HomeActivity.this).inputLabel(info);
            if(info.getType()==TvInputInfo.TYPE_COMPOSITE)return "AV";
            return new TvInputController(HomeActivity.this).inputLabel(info);
        }
    }
}
