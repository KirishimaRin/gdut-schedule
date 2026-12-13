package edu.gdut.schedule;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String APP_URL = "file:///android_asset/public/index.html";
    private static final String APP_ORIGIN = "file:///android_asset/public/";
    private static final String BASE_URL = "https://jxfw.gdut.edu.cn";
    private static final String API_PREFIX = BASE_URL + "/xsgrkbcx!getKbRq.action?xnxqdm=";
    private static final String WEEK_PAGE_PREFIX = BASE_URL + "/xsgrkbcx!getXsgrbkList.action?xnxqdm=";
    private static final String EXAM_API = BASE_URL + "/xsksap!getDataList.action";
    private static final String GRADE_API = BASE_URL + "/xskccjxx!getDataList.action";
    private static final String GRADE_DETAIL_API = BASE_URL + "/xscjsq!getCjDataList.action";
    private static final Pattern DEFAULT_WEEK =
        Pattern.compile("var\\s+val\\s*=\\s*''\\s*\\|\\|\\s*'(\\d{1,2})'");
    private static final int LOGIN_REQUEST = 3101;
    private static final int BACKGROUND_REQUEST = 3103;
    private static final int EXPORT_ICS_REQUEST = 3104;
    private static final int WIDGET_BG_REQUEST = 3105;
    private static final int CALENDAR_PERMISSION_REQUEST = 3106;
    private static final long MAX_BACKGROUND_BYTES = 80L * 1024L * 1024L;
    private static final long MAX_BACKGROUND_VIDEO_MS = 10_000L;
    private static final int MAX_RESPONSE_CHARS = 10_000_000;
    private static final String SESSION_EXPIRED_MESSAGE = "登录已过期，获取最新数据请重新登录";

    private volatile WebView webView;
    private FrameLayout rootContainer;
    private volatile boolean destroyed;
    private volatile boolean pageTrusted;
    private volatile boolean pageFinishedOnce;
    private Object backInvokedCallback;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final ExecutorService parallelRequestExecutor = Executors.newFixedThreadPool(4);
    private final ExecutorService schedulerExecutor = Executors.newSingleThreadExecutor();
    private String pendingBackgroundRequestId;
    private String pendingWidgetBgRequestId;
    private String pendingIcsFilePath;
    private String pendingCalendarAction;
    private String pendingCalendarPayload;
    private String pendingCalendarRequestId;
    private volatile java.util.concurrent.atomic.AtomicBoolean activeUpdateCancel;
    private volatile boolean pendingInstallAfterPermission;
    private volatile boolean pendingInstallFromNotification;
    private volatile boolean activityResumed;
    private volatile boolean updateDownloading;
    private String deferredEventName;
    private JSONObject deferredEventDetail;
    private boolean customBackgroundActive;
    private Boolean userDarkTheme;
    private final Object backgroundFileLock = new Object();
    private final Object widgetFileLock = new Object();
    private final Runnable resumeRestoreTask =
        new Runnable() {
            @Override
            public void run() {
                if (destroyed) return;
                Context appContext = getApplicationContext();
                submitSchedulerTask(
                    () -> FocusScheduler.restoreIfDue(
                        appContext,
                        12L * 60L * 60L * 1000L
                    )
                );
            }
        };

    private void submitSchedulerTask(Runnable task) {
        if (destroyed || schedulerExecutor.isShutdown()) return;
        try {
            schedulerExecutor.execute(task);
        } catch (RejectedExecutionException ignored) {
            // Activity is tearing down; drop late scheduler work safely.
        }
    }

    private void submitTask(ExecutorService target, Runnable task) {
        if (destroyed || target == null || target.isShutdown()) return;
        try {
            target.execute(task);
        } catch (RejectedExecutionException ignored) {
            // Activity is tearing down; drop late background work safely.
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingBackgroundRequestId = savedInstanceState.getString("pendingBackgroundRequestId");
            pendingWidgetBgRequestId = savedInstanceState.getString("pendingWidgetBgRequestId");
            pendingIcsFilePath = savedInstanceState.getString("pendingIcsFilePath");
        }
        Intent launchIntent = getIntent();
        if (launchIntent != null
            && launchIntent.getBooleanExtra(AppUpdateHelper.EXTRA_INSTALL_PENDING_UPDATE, false)) {
            pendingInstallFromNotification = true;
            launchIntent.removeExtra(AppUpdateHelper.EXTRA_INSTALL_PENDING_UPDATE);
        } else if (!updateDownloading) {
            Context appContext = getApplicationContext();
            submitSchedulerTask(() -> AppUpdateHelper.cancelDownloadNotification(appContext));
        }
        configureWindow();
        configureWebView();
        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(appSurfaceColor(isSystemDark()));
        if (Build.VERSION.SDK_INT >= 35) {
            Api35Insets.apply(rootContainer);
        }
        rootContainer.addView(
            webView,
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        );
        setContentView(rootContainer);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = Api33Back.register(this, this::handleBackNavigation);
        }
        webView.loadUrl(APP_URL);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pendingBackgroundRequestId != null) {
            outState.putString("pendingBackgroundRequestId", pendingBackgroundRequestId);
        }
        if (pendingWidgetBgRequestId != null) {
            outState.putString("pendingWidgetBgRequestId", pendingWidgetBgRequestId);
        }
        if (pendingIcsFilePath != null) {
            outState.putString("pendingIcsFilePath", pendingIcsFilePath);
        }
    }

    private void registerNotificationPermission() {
        if (destroyed || isFinishing() || isDestroyed()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            requestPermissions(
                new String[] { android.Manifest.permission.POST_NOTIFICATIONS },
                3102
            );
        } catch (Exception ignored) {}
    }

    private void configureWindow() {
        applySystemBars(isSystemDark());
        requestHighRefreshRate();
    }

    private void requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            Display display = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? getDisplay()
                : getWindowManager().getDefaultDisplay();
            if (display == null) return;
            Display.Mode current = display.getMode();
            Display.Mode best = current;
            for (Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                    && mode.getPhysicalHeight() == current.getPhysicalHeight()
                    && mode.getRefreshRate() > best.getRefreshRate()) {
                    best = mode;
                }
            }
            WindowManager.LayoutParams params = getWindow().getAttributes();
            params.preferredRefreshRate = best.getRefreshRate();
            if (best.getModeId() != current.getModeId()) {
                params.preferredDisplayModeId = best.getModeId();
            }
            getWindow().setAttributes(params);
        } catch (Exception ignored) {}
    }

    private boolean isSystemDark() {
        int mode = getResources().getConfiguration().uiMode
            & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private int appSurfaceColor(boolean dark) {
        if (customBackgroundActive) return Color.parseColor("#101318");
        return Color.parseColor(dark ? "#101318" : "#F5F7FB");
    }

    private void applySystemBars(boolean dark) {
        boolean lightIcons = dark || customBackgroundActive;
        int surfaceColor = appSurfaceColor(dark);
        getWindow().setStatusBarColor(surfaceColor);
        getWindow().setNavigationBarColor(surfaceColor);
        getWindow().getDecorView().setBackgroundColor(surfaceColor);
        if (rootContainer != null) {
            rootContainer.setBackgroundColor(surfaceColor);
        }
        if (webView != null) {
            webView.setBackgroundColor(surfaceColor);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller == null) return;
            int mask =
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(lightIcons ? 0 : mask, mask);
            return;
        }

        int flags = lightIcons ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !lightIcons) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void configureWebView() {
        webView = new WebView(this);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(false);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        WebView.setWebContentsDebuggingEnabled(false);

        webView.addJavascriptInterface(new ScheduleBridge(), "GDUTSchedule");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(
            new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(
                    WebView view,
                    WebResourceRequest request
                ) {
                    Uri uri = request == null ? null : request.getUrl();
                    if (uri == null) return true;
                    if (isTrustedAppUrl(uri.toString())) return false;
                    if (request.isForMainFrame()) {
                        openExternal(uri);
                    }
                    return true;
                }

                @Override
                public void onPageStarted(
                    WebView view,
                    String url,
                    android.graphics.Bitmap favicon
                ) {
                    super.onPageStarted(view, url, favicon);
                    pageTrusted = isTrustedAppUrl(url);
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    pageTrusted = isTrustedAppUrl(url);
                    if (pageTrusted) {
                        pageFinishedOnce = true;
                        flushDeferredEvent();
                        view.postDelayed(
                            MainActivity.this::registerNotificationPermission,
                            900L
                        );
                    }
                }

                @Override
                public boolean onRenderProcessGone(
                    WebView view,
                    RenderProcessGoneDetail detail
                ) {
                    if (destroyed) return true;
                    runOnUiThread(
                        () -> {
                            if (destroyed) return;
                            pageTrusted = false;
                            pageFinishedOnce = false;
                            try {
                                if (webView != null) {
                                    ViewGroup parent = (ViewGroup) webView.getParent();
                                    if (parent != null) parent.removeView(webView);
                                    webView.destroy();
                                    webView = null;
                                }
                            } catch (Exception ignored) {}
                            configureWebView();
                            if (rootContainer != null) {
                                rootContainer.removeAllViews();
                                rootContainer.addView(
                                    webView,
                                    new FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                );
                            } else {
                                setContentView(webView);
                            }
                            webView.loadUrl(APP_URL);
                        }
                    );
                    return true;
                }
            }
        );
        webView.setBackgroundColor(appSurfaceColor(isSystemDark()));
    }

    private void openExternal(Uri uri) {
        if (uri == null) return;
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {
            // Keep the user inside the app if Android has no external handler.
        }
    }

    private final class ScheduleBridge {
        @JavascriptInterface
        public void setSystemTheme(boolean dark) {
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (isTrustedPage()) {
                        userDarkTheme = dark;
                        applySystemBars(dark);
                    }
                }
            );
        }

        @JavascriptInterface
        public void setCustomBackgroundActive(boolean active) {
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (!isTrustedPage()) return;
                    customBackgroundActive = active;
                    applySystemBars(userDarkTheme != null ? userDarkTheme : isSystemDark());
                }
            );
        }

        @JavascriptInterface
        public void pickBackgroundMedia(String requestId) {
            if (requestId == null || !requestId.matches("background-\\d{12,16}")) {
                return;
            }
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (!isTrustedPage()) {
                        dispatchBackgroundMediaError(
                            requestId,
                            "页面来源校验失败，请重新打开 App"
                        );
                        return;
                    }
                    try {
                        pendingBackgroundRequestId = requestId;
                        if (Build.VERSION.SDK_INT >= 33) {
                            try {
                                Intent photoPicker = new Intent(
                                    android.provider.MediaStore.ACTION_PICK_IMAGES
                                );
                                startActivityForResult(photoPicker, BACKGROUND_REQUEST);
                                return;
                            } catch (Exception ignored) {
                                // Fall back to document picker if Photo Picker is unavailable.
                            }
                        }
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        intent.putExtra(
                            Intent.EXTRA_MIME_TYPES,
                            new String[] { "image/*", "video/*" }
                        );
                        startActivityForResult(intent, BACKGROUND_REQUEST);
                    } catch (Exception error) {
                        pendingBackgroundRequestId = null;
                        dispatchBackgroundMediaError(
                            requestId,
                            error.getMessage() == null
                                ? "无法打开文件选择器"
                                : error.getMessage()
                        );
                    }
                }
            );
        }

        @JavascriptInterface
        public void pickWidgetBackgroundImage(String requestId) {
            if (requestId == null || !requestId.matches("widgetbg-\\d{12,16}")) {
                return;
            }
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (!isTrustedPage()) {
                        dispatchWidgetBackgroundEvent(requestId, false, "页面来源校验失败");
                        return;
                    }
                    try {
                        pendingWidgetBgRequestId = requestId;
                        if (Build.VERSION.SDK_INT >= 33) {
                            try {
                                Intent photoPicker = new Intent(
                                    android.provider.MediaStore.ACTION_PICK_IMAGES
                                );
                                photoPicker.setType("image/*");
                                startActivityForResult(photoPicker, WIDGET_BG_REQUEST);
                                return;
                            } catch (Exception ignored) {
                            }
                        }
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("image/*");
                        startActivityForResult(intent, WIDGET_BG_REQUEST);
                    } catch (Exception error) {
                        pendingWidgetBgRequestId = null;
                        dispatchWidgetBackgroundEvent(
                            requestId,
                            false,
                            error.getMessage() == null ? "无法打开相册" : error.getMessage()
                        );
                    }
                }
            );
        }

        @JavascriptInterface
        public void clearWidgetBackgroundImage() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            synchronized (widgetFileLock) {
                                try {
                                    WidgetStyleHelper.widgetBgFile(appContext).delete();
                                    WidgetStyleHelper.widgetBgSourceFile(appContext).delete();
                                    WidgetStyleHelper.widgetBgDraftFile(appContext).delete();
                                    WidgetDataStore.setWidgetCrop(appContext, 100, 0, 0);
                                    WidgetDataStore.setWidgetBgEnabled(appContext, false);
                                } catch (Exception ignored) {
                                }
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void setWidgetAppearance(int bgOpacity, int scrimAlpha) {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> WidgetDataStore.setWidgetAppearance(appContext, bgOpacity, scrimAlpha)
                    );
                }
            );
        }

        @JavascriptInterface
        public String getWidgetAppearance() {
            if (destroyed || !pageTrusted) return "{}";
            return WidgetDataStore.getWidgetAppearanceJson(getApplicationContext());
        }

        @JavascriptInterface
        public String getWidgetBackgroundPreview() {
            if (destroyed || !pageTrusted) return "";
            Context appContext = getApplicationContext();
            synchronized (widgetFileLock) {
                java.io.File src = WidgetStyleHelper.widgetBgSourceFile(appContext);
                if (src.exists()) return readWidgetImageDataUrlLocked(src);
                return readWidgetImageDataUrlLocked(WidgetStyleHelper.widgetBgFile(appContext));
            }
        }

        @JavascriptInterface
        public void commitWidgetBackgroundDraft(
            int bgOpacity,
            int scrimAlpha,
            int scalePercent,
            int offsetX,
            int offsetY
        ) {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            synchronized (widgetFileLock) {
                                try {
                                    java.io.File draft = WidgetStyleHelper.widgetBgDraftFile(appContext);
                                    java.io.File source = WidgetStyleHelper.widgetBgSourceFile(appContext);
                                    java.io.File target = WidgetStyleHelper.widgetBgFile(appContext);
                                    if (draft.exists()) {
                                        copyFile(draft, source);
                                        draft.delete();
                                    }
                                    if (source.exists()) {
                                        renderCroppedWidgetBackground(
                                            source,
                                            target,
                                            scalePercent,
                                            offsetX,
                                            offsetY
                                        );
                                    }
                                    WidgetDataStore.setWidgetCrop(appContext, scalePercent, offsetX, offsetY);
                                    WidgetDataStore.setWidgetAppearance(appContext, bgOpacity, scrimAlpha);
                                    if (target.exists()) {
                                        WidgetDataStore.setWidgetBgEnabled(appContext, true);
                                    }
                                } catch (Exception ignored) {
                                }
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void discardWidgetBackgroundDraft() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            synchronized (widgetFileLock) {
                                try {
                                    WidgetStyleHelper.widgetBgDraftFile(appContext).delete();
                                } catch (Exception ignored) {
                                }
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void clearBackgroundMedia() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    submitTask(executor, () -> deleteBackgroundFiles(null));
                }
            );
        }

        @JavascriptInterface
        public void clearSessionCookies() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    try {
                        CookieManager manager = CookieManager.getInstance();
                        manager.removeAllCookies(null);
                        manager.flush();
                    } catch (Exception ignored) {
                    }
                }
            );
        }

        @JavascriptInterface
        public void clearLocalNativeData() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    try {
                        CookieManager manager = CookieManager.getInstance();
                        manager.removeAllCookies(null);
                        manager.flush();
                    } catch (Exception ignored) {
                    }
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            deleteBackgroundFiles(null);
                            synchronized (widgetFileLock) {
                                WidgetStyleHelper.widgetBgFile(appContext).delete();
                                WidgetStyleHelper.widgetBgDraftFile(appContext).delete();
                                WidgetStyleHelper.widgetBgSourceFile(appContext).delete();
                            }
                            WidgetDataStore.clearAll(appContext);
                        }
                    );
                    submitSchedulerTask(
                        () -> {
                            FocusScheduler.replaceEvents(appContext, "[]");
                            FocusNotificationDispatcher.cancel(
                                appContext,
                                CourseReminderReceiver.PINNED_TASK_NOTIFICATION_ID
                            );
                            CalendarSyncHelper.clearSyncedEvents(appContext);
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public boolean exportIcsFile(String filename, String content) {
            if (content == null || content.isEmpty() || content.length() > 2_000_000) {
                return false;
            }
            WebView view = webView;
            if (destroyed || view == null || !pageTrusted) return false;
            String safeName =
                filename == null || filename.trim().isEmpty()
                    ? "gdut-schedule.ics"
                    : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    try {
                        File tempIcs = new File(
                            getCacheDir(),
                            "pending-export-" + System.currentTimeMillis() + ".ics"
                        );
                        try (FileOutputStream fos = new FileOutputStream(tempIcs)) {
                            fos.write(content.getBytes(StandardCharsets.UTF_8));
                            fos.flush();
                        }
                        pendingIcsFilePath = tempIcs.getAbsolutePath();
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("text/calendar");
                        intent.putExtra(Intent.EXTRA_TITLE, safeName);
                        startActivityForResult(intent, EXPORT_ICS_REQUEST);
                    } catch (Exception ignored) {
                        pendingIcsFilePath = null;
                    }
                }
            );
            return true;
        }

        @JavascriptInterface
        public void syncFocusEvents(String eventsJson) {
            if (eventsJson == null || eventsJson.length() > 500000) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitSchedulerTask(
                        () -> FocusScheduler.replaceEvents(appContext, eventsJson)
                    );
                }
            );
        }

        @JavascriptInterface
        public void requestCalendarSyncStatus(String requestId) {
            if (requestId == null || !requestId.matches("cal-\\d{12,18}(?:-\\d{1,6})?")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    dispatchCalendarSyncStatus(requestId);
                }
            );
        }

        @JavascriptInterface
        public void syncToSystemCalendar(String payloadJson, String requestId) {
            if (requestId == null || !requestId.matches("cal-\\d{12,18}(?:-\\d{1,6})?")) return;
            if (payloadJson == null || payloadJson.length() > 1_000_000) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    if (!CalendarSyncHelper.hasPermissions(MainActivity.this)) {
                        pendingCalendarAction = "sync";
                        pendingCalendarPayload = payloadJson;
                        pendingCalendarRequestId = requestId;
                        requestPermissions(
                            new String[] {
                                android.Manifest.permission.READ_CALENDAR,
                                android.Manifest.permission.WRITE_CALENDAR,
                            },
                            CALENDAR_PERMISSION_REQUEST
                        );
                        return;
                    }
                    runCalendarSyncTask(payloadJson, requestId);
                }
            );
        }

        @JavascriptInterface
        public void syncToSystemCalendarAuto(String payloadJson) {
            if (payloadJson == null || payloadJson.length() > 1_000_000) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    if (!CalendarSyncHelper.isAutoSyncEnabled(appContext)
                        || !CalendarSyncHelper.hasPermissions(appContext)) {
                        return;
                    }
                    submitSchedulerTask(
                        () -> {
                            JSONObject detail = CalendarSyncHelper.syncEvents(
                                appContext,
                                payloadJson,
                                true
                            );
                            if (detail != null && !detail.optBoolean("skipped", false)) {
                                postCalendarSyncEvent(detail);
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void clearSystemCalendar(String requestId) {
            if (requestId == null || !requestId.matches("cal-\\d{12,18}(?:-\\d{1,6})?")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    if (!CalendarSyncHelper.hasPermissions(MainActivity.this)) {
                        pendingCalendarAction = "clear";
                        pendingCalendarPayload = null;
                        pendingCalendarRequestId = requestId;
                        requestPermissions(
                            new String[] {
                                android.Manifest.permission.READ_CALENDAR,
                                android.Manifest.permission.WRITE_CALENDAR,
                            },
                            CALENDAR_PERMISSION_REQUEST
                        );
                        return;
                    }
                    runCalendarClearTask(requestId);
                }
            );
        }

        @JavascriptInterface
        public void checkAppUpdate(String requestId) {
            if (requestId == null || !requestId.matches("upd-\\d{12,18}(?:-\\d{1,6})?")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            JSONObject result = AppUpdateHelper.checkForUpdate(appContext);
                            try {
                                result.put("requestId", requestId);
                                result.put("action", "check");
                            } catch (Exception ignored) {}
                            dispatchCustomEvent("gdut-app-update", result);
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void downloadAppUpdate(String requestId, String urlsJson, String expectedSha256) {
            if (requestId == null || !requestId.matches("upd-\\d{12,18}(?:-\\d{1,6})?")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    java.util.List<String> urls = new java.util.ArrayList<>();
                    try {
                        JSONArray arr = new JSONArray(urlsJson == null ? "[]" : urlsJson);
                        for (int i = 0; i < arr.length(); i++) {
                            String u = arr.optString(i, "").trim();
                            if (u.startsWith("https://")) urls.add(u);
                        }
                    } catch (Exception ignored) {}
                    java.util.concurrent.atomic.AtomicBoolean prev = activeUpdateCancel;
                    if (prev != null) prev.set(true);
                    java.util.concurrent.atomic.AtomicBoolean cancelFlag =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                    activeUpdateCancel = cancelFlag;
                    updateDownloading = true;
                    Context appContext = getApplicationContext();
                    AppUpdateHelper.showDownloadNotification(appContext, 0, "正在连接下载通道…");
                    final long[] lastNotifMs = new long[] { 0L };
                    submitTask(
                        AppUpdateHelper.DOWNLOAD_EXECUTOR,
                        () -> {
                            JSONObject res;
                            try {
                                res = AppUpdateHelper.downloadAndVerifyApk(
                                    appContext,
                                    urls,
                                    expectedSha256,
                                    cancelFlag,
                                    (percent, downloaded, total, statusText) -> {
                                        long now = System.currentTimeMillis();
                                        if (now - lastNotifMs[0] >= 420L || percent >= 100) {
                                            lastNotifMs[0] = now;
                                            AppUpdateHelper.showDownloadNotification(
                                                appContext,
                                                percent,
                                                statusText
                                            );
                                        }
                                        JSONObject prog = new JSONObject();
                                        try {
                                            prog.put("requestId", requestId);
                                            prog.put("action", "progress");
                                            prog.put("percent", percent);
                                            prog.put("downloadedBytes", downloaded);
                                            prog.put("totalBytes", total);
                                            prog.put("statusText", statusText);
                                        } catch (Exception ignored) {}
                                        dispatchCustomEvent("gdut-app-update", prog);
                                    }
                                );
                            } finally {
                                if (activeUpdateCancel == cancelFlag) {
                                    updateDownloading = false;
                                }
                            }
                            if (res.optBoolean("ok", false)) {
                                if (!destroyed && activityResumed) {
                                    AppUpdateHelper.cancelDownloadNotification(appContext);
                                    runOnUiThread(
                                        () -> {
                                            String installState = AppUpdateHelper.launchInstaller(MainActivity.this);
                                            if ("need_install_permission".equals(installState)) {
                                                pendingInstallAfterPermission = true;
                                            }
                                            try {
                                                res.put("requestId", requestId);
                                                res.put("action", "download");
                                                res.put("installState", installState);
                                            } catch (Exception ignored) {}
                                            dispatchCustomEvent("gdut-app-update", res);
                                        }
                                    );
                                } else {
                                    AppUpdateHelper.showReadyToInstallNotification(appContext);
                                    try {
                                        res.put("requestId", requestId);
                                        res.put("action", "download");
                                        res.put("installState", "ready_background");
                                    } catch (Exception ignored) {}
                                    dispatchCustomEvent("gdut-app-update", res);
                                }
                            } else {
                                AppUpdateHelper.cancelDownloadNotification(appContext);
                                try {
                                    res.put("requestId", requestId);
                                    res.put("action", "download");
                                } catch (Exception ignored) {}
                                dispatchCustomEvent("gdut-app-update", res);
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void cancelAppUpdateDownload() {
            java.util.concurrent.atomic.AtomicBoolean flag = activeUpdateCancel;
            if (flag != null) flag.set(true);
            updateDownloading = false;
            AppUpdateHelper.cancelDownloadNotification(getApplicationContext());
        }

        @JavascriptInterface
        public boolean installPendingAppUpdate() {
            if (destroyed || !pageTrusted) return false;
            runOnUiThread(
                () -> {
                    if (destroyed) return;
                    String installState = AppUpdateHelper.launchInstaller(MainActivity.this);
                    if ("need_install_permission".equals(installState)) {
                        pendingInstallAfterPermission = true;
                    }
                    JSONObject detail = new JSONObject();
                    try {
                        detail.put("action", "install");
                        detail.put("ok", "launched".equals(installState));
                        detail.put("installState", installState);
                    } catch (Exception ignored) {}
                    dispatchCustomEvent("gdut-app-update", detail);
                }
            );
            return true;
        }

        @JavascriptInterface
        public boolean openExternalUrl(String url) {
            if (url == null || !url.startsWith("https://")) return false;
            if (destroyed || !pageTrusted) return false;
            runOnUiThread(
                () -> {
                    if (destroyed) return;
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception ignored) {}
                }
            );
            return true;
        }

        @JavascriptInterface
        public void requestFocusStatus(String requestId) {
            if (requestId == null || !requestId.matches("focus-\\d{12,18}(?:-\\d{1,6})?")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    submitTask(
                        executor,
                        () -> {
                            String status = FocusScheduler.status(MainActivity.this, requestId);
                            if (view == null) return;
                            view.post(
                                () -> {
                                    if (webView == null || !isTrustedPage()) return;
                                    try {
                                        JSONObject detail = new JSONObject(status);
                                        detail.put(
                                            "testNotificationActive",
                                            FocusScheduler.isTestNotificationActive(MainActivity.this)
                                        );
                                        String script =
                                            "window.dispatchEvent(new CustomEvent('gdut-focus-status',{detail:JSON.parse("
                                                + JSONObject.quote(detail.toString())
                                                + ")}));";
                                        webView.evaluateJavascript(script, null);
                                    } catch (Exception ignored) {}
                                }
                            );
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public boolean showFocusTest() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.showTest(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean showExamFocusTest() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.showExamTest(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean showCourseDayFocusTest() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.showCourseDayTest(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean scheduleFocusTest() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.showTestDelayed(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void cancelFocusTest() {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitSchedulerTask(() -> FocusScheduler.cancelTest(appContext));
                }
            );
        }

        @JavascriptInterface
        public boolean pinTaskIsland(String eventJson) {
            if (destroyed || !pageTrusted) return false;
            try {
                if (eventJson == null || eventJson.trim().isEmpty() || eventJson.length() > 32_000) {
                    return false;
                }
                JSONObject event = new JSONObject(eventJson);
                Context appContext = getApplicationContext();
                boolean shown = FocusNotificationDispatcher.showTimedNotice(
                    appContext,
                    event,
                    CourseReminderReceiver.PINNED_TASK_NOTIFICATION_ID
                );
                if (shown) {
                    WidgetDataStore.setPinnedTaskId(appContext, event.optString("taskId", ""));
                }
                return shown;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void unpinTaskIsland(String taskId) {
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitSchedulerTask(
                        () -> {
                            if (WidgetDataStore.clearPinnedTaskIfMatches(appContext, taskId)) {
                                FocusNotificationDispatcher.cancel(
                                    appContext,
                                    CourseReminderReceiver.PINNED_TASK_NOTIFICATION_ID
                                );
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void syncWidgetData(String widgetJson) {
            if (widgetJson == null || widgetJson.length() > 500_000) return;
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || !isTrustedPage()) return;
                    Context appContext = getApplicationContext();
                    submitTask(
                        executor,
                        () -> {
                            try {
                                WidgetDataStore.saveWidgetData(appContext, widgetJson);
                            } catch (Exception ignored) {}
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public String consumeCompletedTaskIds() {
            if (destroyed || !pageTrusted) return "[]";
            try {
                return WidgetDataStore.consumeCompletedTaskIds(getApplicationContext());
            } catch (Exception ignored) {
                return "[]";
            }
        }

        @JavascriptInterface
        public boolean openFocusSettings() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.openSettings(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean openPromotedNotificationSettings() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.openPromotedNotificationSettings(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean requestNotificationPermission() {
            if (destroyed || !pageTrusted) return false;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    if (shouldShowRequestPermissionRationale(
                            android.Manifest.permission.POST_NOTIFICATIONS
                        )) {
                        runOnUiThread(MainActivity.this::registerNotificationPermission);
                        return true;
                    }
                }
                return FocusScheduler.openSettings(getApplicationContext());
            } catch (Exception ignored) {
                return FocusScheduler.openSettings(getApplicationContext());
            }
        }

        @JavascriptInterface
        public boolean openBackgroundSettings() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.openBackgroundSettings(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean openExactAlarmSettings() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.openExactAlarmSettings(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean openBatterySettings() {
            if (destroyed || !pageTrusted) return false;
            try {
                return FocusScheduler.openBatterySettings(getApplicationContext());
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void openLogin() {
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    try {
                        if (!isTrustedPage()) {
                            dispatchLoginFailure("页面来源校验失败，请重新打开 App。");
                            return;
                        }
                        Intent loginIntent = new Intent(MainActivity.this, LoginActivity.class);
                        loginIntent.putExtra(
                            LoginActivity.EXTRA_DARK_THEME,
                            userDarkTheme != null ? userDarkTheme : isSystemDark()
                        );
                        startActivityForResult(loginIntent, LOGIN_REQUEST);
                    } catch (Exception error) {
                        String detail = error.getMessage();
                        dispatchLoginFailure(
                            detail == null || detail.isEmpty()
                                ? "无法打开学校登录页，请重新安装 App 后重试。"
                                : "无法打开学校登录页：" + detail
                        );
                    }
                }
            );
        }

        @JavascriptInterface
        public void fetchTimetable(String semester, String requestId) {
            if (semester == null || !semester.matches("\\d{6}")) return;
            if (requestId == null || !requestId.matches("schedule-\\d{12,16}")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed) return;
                    if (!isTrustedPage()) {
                        postEvent(requestId, false, null, "页面来源校验失败，请重新打开 App");
                        return;
                    }
                    submitTask(
                        executor,
                        () -> {
                            Future<String> fullTask = null;
                            Future<Integer> weekTask = null;
                            Future<String> calendarTask = null;
                            try {
                                fullTask = parallelRequestExecutor.submit(
                                    () -> request(API_PREFIX + semester)
                                );
                                weekTask = parallelRequestExecutor.submit(
                                    () -> currentWeek(semester)
                                );
                                int week;
                                try {
                                    week = weekTask.get(35, TimeUnit.SECONDS);
                                } catch (TimeoutException | ExecutionException ignored) {
                                    weekTask.cancel(true);
                                    week = estimateWeekForSemester(semester);
                                }
                                final int resolvedWeek = week;
                                calendarTask = parallelRequestExecutor.submit(
                                    () -> request(API_PREFIX + semester + "&zc=" + resolvedWeek)
                                );
                                String full = fullTask.get(35, TimeUnit.SECONDS);
                                String calendar = calendarTask.get(35, TimeUnit.SECONDS);
                                if (isHtmlResponse(full) || isHtmlResponse(calendar)) {
                                    throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
                                }
                                JSONObject response = new JSONObject();
                                response.put("full", full);
                                response.put("calendar", calendar);
                                response.put("week", week);
                                postEvent(requestId, true, response.toString(), null);
                            } catch (Exception error) {
                                Throwable cause =
                                    error instanceof ExecutionException && error.getCause() != null
                                        ? error.getCause()
                                        : error;
                                String message = cause.getMessage();
                                postEvent(requestId, false, null, message == null ? "课表请求失败" : message);
                            } finally {
                                if (fullTask != null) fullTask.cancel(true);
                                if (weekTask != null) weekTask.cancel(true);
                                if (calendarTask != null) calendarTask.cancel(true);
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void fetchExams(String semester, String requestId) {
            if (semester == null || !semester.matches("\\d{6}")) return;
            if (requestId == null || !requestId.matches("exams-\\d{12,16}")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed) return;
                    if (!isTrustedPage()) {
                        postEvent(
                            "gdut-exams",
                            requestId,
                            false,
                            null,
                            "页面来源校验失败，请重新打开 App"
                        );
                        return;
                    }
                    submitTask(
                        executor,
                        () -> {
                            try {
                                JSONArray rows = new JSONArray();
                                int total = -1;
                                for (int page = 1; page <= 50; page++) {
                                    String response = requestPost(
                                        EXAM_API,
                                        "xnxqdm=" + semester + "&page=" + page + "&rows=50"
                                    );
                                    JSONObject pageData = parseJsonObjectResponse(response);
                                    int reportedTotal = pageData.optInt("total", -1);
                                    if (reportedTotal >= 0) total = reportedTotal;
                                    JSONArray pageRows = pageData.optJSONArray("rows");
                                    int pageCount = pageRows == null ? 0 : pageRows.length();
                                    for (int index = 0; index < pageCount; index++) {
                                        rows.put(pageRows.get(index));
                                    }
                                    if (pageCount == 0) break;
                                    if (total >= 0 && rows.length() >= total) break;
                                    if (total < 0 && pageCount < 50) break;
                                }
                                JSONObject result = new JSONObject();
                                result.put("rows", rows);
                                result.put("total", total >= 0 ? total : rows.length());
                                postEvent("gdut-exams", requestId, true, result.toString(), null);
                            } catch (Exception error) {
                                String message = error.getMessage();
                                postEvent(
                                    "gdut-exams",
                                    requestId,
                                    false,
                                    null,
                                    message == null ? "考试请求失败" : message
                                );
                            }
                        }
                    );
                }
            );
        }

        @JavascriptInterface
        public void fetchGrades(String requestId) {
            if (requestId == null || !requestId.matches("grades-\\d{12,16}")) return;
            WebView view = webView;
            if (view == null) return;
            view.post(
                () -> {
                    if (destroyed) return;
                    if (!isTrustedPage()) {
                        postEvent(
                            "gdut-grades",
                            requestId,
                            false,
                            null,
                            "页面来源校验失败，请重新打开 App"
                        );
                        return;
                    }
                    submitTask(
                        executor,
                        () -> {
                            try {
                                JSONArray rows = new JSONArray();
                                int total = -1;
                                String[][] queryCandidates = {
                                    { "cjdm", "500" },
                                    { "xnxqdm", "500" },
                                    { "xf", "500" },
                                    { "xf", "50" },
                                };
                                String activeSort = queryCandidates[0][0];
                                int activePageSize = 500;
                                Exception mainGradeError = null;
                                try {
                                    for (int page = 1; page <= 200; page++) {
                                        JSONObject pageData = null;
                                        if (page == 1) {
                                            Exception lastError = null;
                                            for (String[] candidate : queryCandidates) {
                                                String sortKey = candidate[0];
                                                int reqSize = Integer.parseInt(candidate[1]);
                                                try {
                                                    String response = requestPost(
                                                        GRADE_API,
                                                        "xnxqdm=&jhlxdm=&page=" + page
                                                            + "&rows=" + reqSize
                                                            + "&sort=" + sortKey
                                                            + "&order=desc"
                                                    );
                                                    JSONObject parsed = parseJsonObjectResponse(response);
                                                    if (parsed.optJSONArray("rows") == null) {
                                                        lastError = new IllegalStateException("成绩接口未返回 rows 列表");
                                                        continue;
                                                    }
                                                    pageData = parsed;
                                                    activeSort = sortKey;
                                                    activePageSize = reqSize;
                                                    break;
                                                } catch (Exception candidateError) {
                                                    lastError = candidateError;
                                                    String msg = candidateError.getMessage();
                                                    if (msg != null && (msg.contains("登录") || msg.contains("过期") || msg.contains("认证"))) {
                                                        throw candidateError;
                                                    }
                                                }
                                            }
                                            if (pageData == null) {
                                                throw lastError != null ? lastError : new IllegalStateException("成绩请求失败");
                                            }
                                        } else {
                                            String response = requestPost(
                                                GRADE_API,
                                                "xnxqdm=&jhlxdm=&page=" + page
                                                    + "&rows=" + activePageSize
                                                    + "&sort=" + activeSort
                                                    + "&order=desc"
                                            );
                                            pageData = parseJsonObjectResponse(response);
                                        }
                                        int reportedTotal = pageData.optInt("total", -1);
                                        if (reportedTotal >= 0) total = reportedTotal;
                                        JSONArray pageRows = pageData.optJSONArray("rows");
                                        int pageCount = pageRows == null ? 0 : pageRows.length();
                                        for (int index = 0; index < pageCount; index++) {
                                            rows.put(pageRows.get(index));
                                        }
                                        if (pageCount == 0) break;
                                        if (total >= 0 && rows.length() >= total) break;
                                        if (total < 0 && pageCount < Math.min(activePageSize, 50)) break;
                                    }
                                } catch (Exception error) {
                                    String msg = error.getMessage();
                                    if (msg != null && (msg.contains("登录") || msg.contains("过期") || msg.contains("认证"))) {
                                        throw error;
                                    }
                                    mainGradeError = error;
                                }
                                int addedFromDetail = mergeGradeSplitDetails(rows);
                                if (rows.length() == 0 && mainGradeError != null) {
                                    throw mainGradeError;
                                }
                                int resolvedTotal = Math.max(total >= 0 ? total : rows.length(), rows.length());
                                if (addedFromDetail > 0 && resolvedTotal < rows.length()) {
                                    resolvedTotal = rows.length();
                                }
                                JSONObject result = new JSONObject();
                                result.put("rows", rows);
                                result.put("total", resolvedTotal);
                                postEvent("gdut-grades", requestId, true, result.toString(), null);
                            } catch (Exception error) {
                                String message = error.getMessage();
                                postEvent(
                                    "gdut-grades",
                                    requestId,
                                    false,
                                    null,
                                    message == null ? "成绩请求失败" : message
                                );
                            }
                        }
                    );
                }
            );
        }
    }

    private static boolean isMaskedGradeScore(String raw) {
        if (raw == null) return true;
        String text = raw.trim();
        if (text.isEmpty()) return true;
        if (text.equals("-") || text.equals("--") || text.equals("—") || text.matches("^\\*+$")) {
            return true;
        }
        return text.contains("评教")
            || text.contains("评价")
            || text.contains("隐藏")
            || text.contains("未公开")
            || text.contains("待公布")
            || text.contains("待审核")
            || text.contains("未注册");
    }

    private int mergeGradeSplitDetails(JSONArray gradeRows) {
        if (gradeRows == null) return 0;
        int addedCount = 0;
        try {
            JSONArray detailRows = new JSONArray();
            int total = -1;
            int pageSize = 500;
            for (int page = 1; page <= 50; page++) {
                JSONObject pageData = null;
                if (page == 1) {
                    int[] sizes = { 500, 100 };
                    for (int reqSize : sizes) {
                        try {
                            String response = requestPost(
                                GRADE_DETAIL_API,
                                "xnxqdm=&page=1&rows=" + reqSize + "&sort=cjdm&order=desc",
                                BASE_URL + "/xscjsq!cjsqCjList.action"
                            );
                            JSONObject parsed = parseJsonObjectResponse(response);
                            if (parsed.optJSONArray("rows") != null) {
                                pageData = parsed;
                                pageSize = reqSize;
                                break;
                            }
                        } catch (Exception ignored) {
                            // Try smaller page size fallback.
                        }
                    }
                    if (pageData == null) return 0;
                } else {
                    String response = requestPost(
                        GRADE_DETAIL_API,
                        "xnxqdm=&page=" + page + "&rows=" + pageSize + "&sort=cjdm&order=desc",
                        BASE_URL + "/xscjsq!cjsqCjList.action"
                    );
                    pageData = parseJsonObjectResponse(response);
                }
                int reportedTotal = pageData.optInt("total", -1);
                if (reportedTotal >= 0) total = reportedTotal;
                JSONArray pageRows = pageData.optJSONArray("rows");
                int pageCount = pageRows == null ? 0 : pageRows.length();
                for (int i = 0; i < pageCount; i++) {
                    detailRows.put(pageRows.get(i));
                }
                if (pageCount == 0) break;
                if (total >= 0 && detailRows.length() >= total) break;
                if (total < 0 && pageCount < Math.min(pageSize, 50)) break;
            }
            if (detailRows.length() == 0) return 0;

            java.util.HashMap<String, Integer> byCode = new java.util.HashMap<>();
            java.util.HashMap<String, Integer> byCourse = new java.util.HashMap<>();
            for (int i = 0; i < detailRows.length(); i++) {
                JSONObject detail = detailRows.optJSONObject(i);
                if (detail == null) continue;
                String cjdm = detail.optString("cjdm", "").trim();
                if (!cjdm.isEmpty() && !byCode.containsKey(cjdm)) {
                    byCode.put(cjdm, i);
                }
                String fallbackKey =
                    detail.optString("xnxqdm", "").trim()
                        + "|"
                        + detail.optString("kcbh", "").trim()
                        + "|"
                        + detail.optString("kcmc", "").trim();
                if (!fallbackKey.equals("||") && !byCourse.containsKey(fallbackKey)) {
                    byCourse.put(fallbackKey, i);
                }
            }

            java.util.HashSet<Integer> matchedDetailIndices = new java.util.HashSet<>();
            String[] splitKeys = {
                "cj1", "bl1", "cj2", "bl2", "cj3", "bl3", "cj4", "bl4", "lcjteaxm", "cjsj",
            };
            String[] backfillKeys = {
                "xf", "zxs", "ksxzmc", "xnxqmc", "cjbzmc",
            };
            int initialMainCount = gradeRows.length();
            for (int i = 0; i < initialMainCount; i++) {
                JSONObject row = gradeRows.optJSONObject(i);
                if (row == null) continue;
                String cjdm = row.optString("cjdm", "").trim();
                Integer matchIdx = !cjdm.isEmpty() ? byCode.get(cjdm) : null;
                if (matchIdx == null) {
                    String fallbackKey =
                        row.optString("xnxqdm", "").trim()
                            + "|"
                            + row.optString("kcbh", "").trim()
                            + "|"
                            + row.optString("kcmc", "").trim();
                    matchIdx = byCourse.get(fallbackKey);
                }
                if (matchIdx == null) continue;
                matchedDetailIndices.add(matchIdx);
                JSONObject match = detailRows.optJSONObject(matchIdx);
                if (match == null) continue;
                for (String key : splitKeys) {
                    String val = match.optString(key, "").trim();
                    if (!val.isEmpty() && row.optString(key, "").trim().isEmpty()) {
                        row.put(key, val);
                    }
                }
                for (String key : backfillKeys) {
                    String val = match.optString(key, "").trim();
                    if (!val.isEmpty() && row.optString(key, "").trim().isEmpty()) {
                        row.put(key, val);
                    }
                }
                String mainScore = row.optString("zcj", "").trim();
                String detailScore = match.optString("zcj", "").trim();
                if (isMaskedGradeScore(mainScore)) {
                    // Main record is masked (e.g. pending evaluation); clear any placeholder cjjd like "0".
                    row.put("cjjd", "");
                    if (!isMaskedGradeScore(detailScore)) {
                        row.put("zcj", detailScore);
                        row.put("_scoreSource", "apply");
                    }
                }
            }

            // Append courses hidden from main grade list (e.g. pending teacher evaluation)
            // that are still visible in the review-application detail endpoint.
            for (int i = 0; i < detailRows.length(); i++) {
                if (matchedDetailIndices.contains(i)) continue;
                JSONObject detail = detailRows.optJSONObject(i);
                if (detail == null) continue;
                String courseName = detail.optString("kcmc", "").trim();
                if (courseName.isEmpty()) continue;
                JSONObject clone = new JSONObject(detail.toString());
                if (!isMaskedGradeScore(clone.optString("zcj", ""))) {
                    clone.put("_scoreSource", "apply");
                }
                gradeRows.put(clone);
                addedCount += 1;
            }
        } catch (Exception ignored) {
            // Split-score details are best-effort; never fail main grade sync.
        }
        return addedCount;
    }

    private void importBackgroundMedia(String requestId, Uri source) {
        synchronized (backgroundFileLock) {
            File target = null;
            File temp = null;
            try {
            String mimeType = getContentResolver().getType(source);
            String displayName = queryDisplayName(source);
            String mediaType = "";
            if (mimeType != null) {
                if (mimeType.startsWith("image/")) mediaType = "image";
                else if (mimeType.startsWith("video/")) mediaType = "video";
            }
            if (mediaType.isEmpty()) {
                String lowerName = displayName.toLowerCase();
                if (
                    lowerName.endsWith(".jpg") ||
                    lowerName.endsWith(".jpeg") ||
                    lowerName.endsWith(".png") ||
                    lowerName.endsWith(".webp") ||
                    lowerName.endsWith(".gif")
                ) {
                    mediaType = "image";
                } else if (
                    lowerName.endsWith(".mp4") ||
                    lowerName.endsWith(".webm") ||
                    lowerName.endsWith(".mkv")
                ) {
                    mediaType = "video";
                }
            }
            if (mediaType.isEmpty()) {
                throw new IllegalArgumentException("请选择图片或视频文件");
            }

            long durationMs = 0;
            if ("video".equals(mediaType)) {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(this, source);
                    String duration = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_DURATION
                    );
                    durationMs = duration == null ? 0 : Long.parseLong(duration);
                } finally {
                    retriever.release();
                }
                if (durationMs <= 0) {
                    throw new IllegalArgumentException("无法读取视频时长");
                }
                if (durationMs > MAX_BACKGROUND_VIDEO_MS) {
                    throw new IllegalArgumentException("视频时长需不超过 10 秒");
                }
            }

            long declaredSize = queryFileSize(source);
            if (declaredSize > MAX_BACKGROUND_BYTES) {
                throw new IllegalArgumentException("文件过大，请选择 80 MB 以内的媒体");
            }

            File directory = new File(getFilesDir(), "backgrounds");
            if (!directory.exists() && !directory.mkdirs()) {
                throw new IllegalStateException("无法创建背景缓存目录");
            }
            String extension = extensionFor(mimeType, displayName, mediaType);
            temp = File.createTempFile("background-", ".part", directory);
            long copied = 0;
            try (
                InputStream input = getContentResolver().openInputStream(source);
                OutputStream output = new FileOutputStream(temp)
            ) {
                if (input == null) throw new IllegalStateException("无法读取所选文件");
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    copied += read;
                    if (copied > MAX_BACKGROUND_BYTES) {
                        throw new IllegalArgumentException(
                            "文件过大，请选择 80 MB 以内的媒体"
                        );
                    }
                    output.write(buffer, 0, read);
                }
            }
            if (copied <= 0) throw new IllegalStateException("所选文件为空");

            target = new File(
                directory,
                "background-" + System.currentTimeMillis() + extension
            );
            if (!temp.renameTo(target)) {
                throw new IllegalStateException("无法保存背景文件");
            }
            if (pageFinishedOnce) {
                deleteBackgroundFiles(target);
            }
            dispatchBackgroundMediaSuccess(
                requestId,
                mediaType,
                Uri.fromFile(target).toString(),
                durationMs,
                displayName
            );
        } catch (Exception error) {
            if (target != null) target.delete();
            dispatchBackgroundMediaError(
                requestId,
                error.getMessage() == null ? "背景导入失败" : error.getMessage()
            );
        } finally {
            if (temp != null && temp.exists()) temp.delete();
        }
        }
    }

    private long queryFileSize(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                uri,
                new String[] { OpenableColumns.SIZE },
                null,
                null,
                null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return -1;
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                uri,
                new String[] { OpenableColumns.DISPLAY_NAME },
                null,
                null,
                null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0 && !cursor.isNull(index)) {
                    String name = cursor.getString(index);
                    if (name != null && !name.trim().isEmpty()) return name.trim();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return "自定义背景";
    }

    private String extensionFor(String mimeType, String displayName, String mediaType) {
        if (mimeType != null) {
            String extension = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeType);
            if (extension != null && !extension.isEmpty()) return "." + extension;
        }
        String lowerName = displayName.toLowerCase();
        int dot = lowerName.lastIndexOf('.');
        if (dot >= 0 && dot < lowerName.length() - 1) {
            String extension = lowerName.substring(dot);
            if (extension.matches("\\.[a-z0-9]{1,5}")) return extension;
        }
        return "video".equals(mediaType) ? ".mp4" : ".jpg";
    }

    private void deleteBackgroundFiles(File keep) {
        synchronized (backgroundFileLock) {
            File directory = new File(getFilesDir(), "backgrounds");
            File[] files = directory.listFiles();
            if (files == null) return;
            for (File file : files) {
                if (keep != null && file.getAbsoluteFile().equals(keep.getAbsoluteFile())) {
                    continue;
                }
                file.delete();
            }
        }
    }

    private void dispatchBackgroundMediaSuccess(
        String requestId,
        String mediaType,
        String uri,
        long durationMs,
        String displayName
    ) {
        try {
            JSONObject detail = new JSONObject();
            detail.put("requestId", requestId);
            detail.put("success", true);
            detail.put("mediaType", mediaType);
            detail.put("uri", uri);
            detail.put("durationMs", durationMs);
            detail.put("displayName", displayName);
            dispatchCustomEvent("gdut-background-media", detail);
        } catch (Exception ignored) {
        }
    }

    private void dispatchBackgroundMediaError(String requestId, String message) {
        try {
            JSONObject detail = new JSONObject();
            detail.put("requestId", requestId);
            detail.put("success", false);
            detail.put("message", message);
            dispatchCustomEvent("gdut-background-media", detail);
        } catch (Exception ignored) {
        }
    }

    private void dispatchWidgetBackgroundEvent(
        String requestId,
        boolean success,
        String message,
        String previewDataUrl
    ) {
        try {
            JSONObject detail = new JSONObject(WidgetDataStore.getWidgetAppearanceJson(this));
            detail.put("requestId", requestId);
            detail.put("success", success);
            if (message != null) detail.put("message", message);
            if (previewDataUrl != null) detail.put("previewDataUrl", previewDataUrl);
            dispatchCustomEvent("gdut-widget-background", detail);
        } catch (Exception ignored) {
        }
    }

    private void dispatchWidgetBackgroundEvent(String requestId, boolean success, String message) {
        dispatchWidgetBackgroundEvent(requestId, success, message, null);
    }

    private String readWidgetImageDataUrlLocked(java.io.File file) {
        if (file == null || !file.exists()) return "";
        try (
            java.io.FileInputStream fis = new java.io.FileInputStream(file);
            ByteArrayOutputStream baos = new ByteArrayOutputStream()
        ) {
            byte[] buf = new byte[8192];
            int read;
            while ((read = fis.read(buf)) > 0) {
                baos.write(buf, 0, read);
            }
            return "data:image/jpeg;base64,"
                + android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Exception ignored) {
            return "";
        }
    }

    private void copyFile(java.io.File src, java.io.File dst) throws Exception {
        try (
            InputStream in = new java.io.FileInputStream(src);
            FileOutputStream out = new FileOutputStream(dst)
        ) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
    }

    private void renderCroppedWidgetBackground(
        java.io.File sourceFile,
        java.io.File outFile,
        int scalePercent,
        int offsetX,
        int offsetY
    ) {
        android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeFile(
            sourceFile.getAbsolutePath()
        );
        if (src == null) return;
        final int outW = 480;
        final int outH = 280;
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
            outW,
            outH,
            android.graphics.Bitmap.Config.RGB_565
        );
        try {
            android.graphics.Canvas canvas = new android.graphics.Canvas(out);
            float baseScale = Math.max(
                (float) outW / src.getWidth(),
                (float) outH / src.getHeight()
            );
            float userScale = Math.max(1.0f, Math.min(2.5f, scalePercent / 100f));
            float totalScale = baseScale * userScale;
            float dx = (outW - src.getWidth() * totalScale) / 2f + (offsetX / 100f) * outW * 0.35f;
            float dy = (outH - src.getHeight() * totalScale) / 2f + (offsetY / 100f) * outH * 0.35f;
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.postScale(totalScale, totalScale);
            matrix.postTranslate(dx, dy);
            android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG
            );
            canvas.drawBitmap(src, matrix, paint);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, fos);
                fos.flush();
            }
        } catch (Exception ignored) {
        } finally {
            src.recycle();
            out.recycle();
        }
    }

    private int readExifRotationDegrees(Uri source) {
        try (InputStream is = getContentResolver().openInputStream(source)) {
            if (is == null) return 0;
            ExifInterface exif = new ExifInterface(is);
            int orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            );
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (Exception ignored) {
            return 0;
        }
    }

    private void importWidgetBackgroundImage(String requestId, Uri source) {
        try {
            int rotationDegrees = readExifRotationDegrees(source);
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(source)) {
                if (is == null) {
                    dispatchWidgetBackgroundEvent(requestId, false, "无法读取所选图片");
                    return;
                }
                android.graphics.BitmapFactory.decodeStream(is, null, bounds);
            }
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            if (maxDim <= 0) {
                dispatchWidgetBackgroundEvent(requestId, false, "图片格式无效");
                return;
            }
            int sample = 1;
            while (maxDim / sample > 640) {
                sample *= 2;
            }
            android.graphics.BitmapFactory.Options decodeOpts = new android.graphics.BitmapFactory.Options();
            decodeOpts.inSampleSize = sample;
            android.graphics.Bitmap decoded;
            try (InputStream is = getContentResolver().openInputStream(source)) {
                if (is == null) {
                    dispatchWidgetBackgroundEvent(requestId, false, "无法读取所选图片");
                    return;
                }
                decoded = android.graphics.BitmapFactory.decodeStream(is, null, decodeOpts);
            }
            if (decoded == null) {
                dispatchWidgetBackgroundEvent(requestId, false, "图片解码失败");
                return;
            }
            if (rotationDegrees != 0) {
                android.graphics.Matrix rotMatrix = new android.graphics.Matrix();
                rotMatrix.postRotate(rotationDegrees);
                android.graphics.Bitmap rotated = android.graphics.Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.getWidth(),
                    decoded.getHeight(),
                    rotMatrix,
                    true
                );
                if (rotated != decoded) {
                    decoded.recycle();
                    decoded = rotated;
                }
            }
            int w = decoded.getWidth();
            int h = decoded.getHeight();
            int curMax = Math.max(w, h);
            android.graphics.Bitmap finalBmp = decoded;
            if (curMax > 480) {
                float ratio = 480f / curMax;
                finalBmp = android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    Math.max(1, Math.round(w * ratio)),
                    Math.max(1, Math.round(h * ratio)),
                    true
                );
                if (finalBmp != decoded) decoded.recycle();
            }
            String previewUrl;
            synchronized (widgetFileLock) {
                java.io.File outFile = WidgetStyleHelper.widgetBgDraftFile(this);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    finalBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, fos);
                    fos.flush();
                } finally {
                    finalBmp.recycle();
                }
                previewUrl = readWidgetImageDataUrlLocked(outFile);
            }
            dispatchWidgetBackgroundEvent(requestId, true, null, previewUrl);
        } catch (Exception error) {
            dispatchWidgetBackgroundEvent(
                requestId,
                false,
                error.getMessage() == null ? "小组件背景导入失败" : error.getMessage()
            );
        }
    }

    private void flushDeferredEvent() {
        String eventName = deferredEventName;
        JSONObject detail = deferredEventDetail;
        deferredEventName = null;
        deferredEventDetail = null;
        if (eventName != null && detail != null) {
            dispatchCustomEvent(eventName, detail);
        }
    }

    private void dispatchCustomEvent(String eventName, JSONObject detail) {
        WebView view = webView;
        if (destroyed || view == null) return;
        view.post(
            () -> {
                if (destroyed || webView == null) return;
                if (!pageFinishedOnce) {
                    deferredEventName = eventName;
                    deferredEventDetail = detail;
                    return;
                }
                if (!isTrustedPage()) return;
                try {
                    String script =
                        "window.dispatchEvent(new CustomEvent(" +
                        JSONObject.quote(eventName) +
                        ",{detail:JSON.parse(" +
                        JSONObject.quote(detail.toString()) +
                        ")}));";
                    webView.evaluateJavascript(script, null);
                } catch (Exception ignored) {
                }
            }
        );
    }

    private static boolean isTrustedAppUrl(String url) {
        if (url == null || url.isEmpty() || url.contains("..")) return false;
        int end = url.length();
        int q = url.indexOf('?');
        int h = url.indexOf('#');
        if (q >= 0 && q < end) end = q;
        if (h >= 0 && h < end) end = h;
        String base = url.substring(0, end);
        return APP_URL.equals(base);
    }

    private boolean isTrustedPage() {
        String current = webView == null ? null : webView.getUrl();
        return isTrustedAppUrl(current);
    }

    private static int estimateWeekForSemester(String semester) {
        java.util.Calendar base = java.util.Calendar.getInstance();
        base.set(java.util.Calendar.HOUR_OF_DAY, 0);
        base.set(java.util.Calendar.MINUTE, 0);
        base.set(java.util.Calendar.SECOND, 0);
        base.set(java.util.Calendar.MILLISECOND, 0);
        if (semester != null && semester.matches("\\d{6}")) {
            int year = Integer.parseInt(semester.substring(0, 4));
            String term = semester.substring(4, 6);
            if ("02".equals(term)) {
                base.set(year + 1, java.util.Calendar.MARCH, 1);
            } else {
                base.set(year, java.util.Calendar.SEPTEMBER, 1);
            }
        } else {
            base.set(java.util.Calendar.MONTH, java.util.Calendar.SEPTEMBER);
            base.set(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        int baseDow = base.get(java.util.Calendar.DAY_OF_WEEK);
        int baseOffset = (baseDow == java.util.Calendar.SUNDAY) ? 6 : (baseDow - java.util.Calendar.MONDAY);
        base.add(java.util.Calendar.DAY_OF_MONTH, -baseOffset);

        java.util.Calendar today = java.util.Calendar.getInstance();
        today.set(java.util.Calendar.HOUR_OF_DAY, 0);
        today.set(java.util.Calendar.MINUTE, 0);
        today.set(java.util.Calendar.SECOND, 0);
        today.set(java.util.Calendar.MILLISECOND, 0);
        int todayDow = today.get(java.util.Calendar.DAY_OF_WEEK);
        int todayOffset = (todayDow == java.util.Calendar.SUNDAY) ? 6 : (todayDow - java.util.Calendar.MONDAY);
        today.add(java.util.Calendar.DAY_OF_MONTH, -todayOffset);

        long diffDays = Math.round((today.getTimeInMillis() - base.getTimeInMillis()) / 86_400_000.0);
        int week = (int) Math.floor(diffDays / 7.0) + 1;
        return Math.max(1, Math.min(20, week));
    }

    private int currentWeek(String semester) {
        try {
            String page = request(WEEK_PAGE_PREFIX + semester);
            Matcher matcher = DEFAULT_WEEK.matcher(page);
            if (matcher.find()) return Integer.parseInt(matcher.group(1));
        } catch (Exception ignored) {
            // Fall through to an academic calendar estimate for the active semester.
        }
        return estimateWeekForSemester(semester);
    }

    private void postEvent(String requestId, boolean success, String text, String message) {
        postEvent("gdut-timetable", requestId, success, text, message);
    }

    private void postEvent(
        String eventName,
        String requestId,
        boolean success,
        String text,
        String message
    ) {
        try {
            JSONObject detail = new JSONObject();
            detail.put("requestId", requestId);
            detail.put("success", success);
            if (success) detail.put("text", text);
            else detail.put("message", message);

            String script =
                "window.dispatchEvent(new CustomEvent(" +
                    JSONObject.quote(eventName) +
                    ",{detail:JSON.parse(" +
                    JSONObject.quote(detail.toString()) +
                    ")}));";
            WebView view = webView;
            if (destroyed || view == null) return;
            view.post(
                () -> {
                    if (destroyed || webView == null || !isTrustedPage()) return;
                    webView.evaluateJavascript(script, null);
                }
            );
        } catch (Exception ignored) {
            // A failed UI event does not expose any credentials.
        }
    }

    private String request(String address) throws Exception {
        return request(address, "GET", null);
    }

    private String requestPost(String address, String body) throws Exception {
        return request(address, "POST", body, null);
    }

    private String requestPost(String address, String body, String referer) throws Exception {
        return request(address, "POST", body, referer);
    }

    private static boolean isHtmlResponse(String response) {
        if (response == null) return false;
        String trimmed = response.replace("\uFEFF", "").trim();
        if (trimmed.isEmpty()) return false;
        if (trimmed.startsWith("<")) return true;
        String lower = trimmed.substring(0, Math.min(trimmed.length(), 256))
            .toLowerCase(java.util.Locale.ROOT);
        return lower.contains("<!doctype") || lower.contains("<html");
    }

    private static JSONObject parseJsonObjectResponse(String response) throws Exception {
        if (isHtmlResponse(response)) {
            throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
        }
        String trimmed = response == null ? "" : response.replace("\uFEFF", "").trim();
        try {
            return new JSONObject(trimmed);
        } catch (Exception error) {
            throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
        }
    }

    private String request(String address, String method, String body) throws Exception {
        return request(address, method, body, null);
    }

    private String request(String address, String method, String body, String referer) throws Exception {
        String cookie = CookieManager.getInstance().getCookie(BASE_URL + "/");
        if (cookie == null || cookie.isEmpty()) {
            throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
        }

        String currentUrl = address;
        String currentBody = body;
        for (int hop = 0; hop < 5; hop += 1) {
            URL target = new URL(currentUrl);
            if (!"https".equalsIgnoreCase(target.getProtocol())
                || !"jxfw.gdut.edu.cn".equalsIgnoreCase(target.getHost())) {
                throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
            }

            HttpURLConnection connection = (HttpURLConnection) target.openConnection();
            try {
                connection.setConnectTimeout(15_000);
                connection.setReadTimeout(30_000);
                connection.setRequestMethod(method);
                connection.setRequestProperty("Accept", "application/json,text/plain,*/*");
                connection.setRequestProperty("Cookie", cookie);
                connection.setRequestProperty("X-Requested-With", "XMLHttpRequest");
                if (referer != null && !referer.isEmpty()) {
                    connection.setRequestProperty("Referer", referer);
                }
                connection.setInstanceFollowRedirects(false);
                if ("POST".equals(method)) {
                    byte[] payload = (currentBody == null ? "" : currentBody).getBytes(StandardCharsets.UTF_8);
                    connection.setDoOutput(true);
                    connection.setFixedLengthStreamingMode(payload.length);
                    connection.setRequestProperty(
                        "Content-Type",
                        "application/x-www-form-urlencoded; charset=UTF-8"
                    );
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(payload);
                    }
                }

                int status = connection.getResponseCode();
                cookie = mergeResponseCookies(cookie, connection);
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.isEmpty()) {
                        throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
                    }
                    URL resolved = new URL(target, location);
                    if (!"https".equalsIgnoreCase(resolved.getProtocol())
                        || !"jxfw.gdut.edu.cn".equalsIgnoreCase(resolved.getHost())) {
                        throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
                    }
                    currentUrl = resolved.toString();
                    if (status == 303 || status == 302 || status == 301) {
                        method = "GET";
                        currentBody = null;
                    }
                    continue;
                }

                InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                if (status >= 400 && stream == null) {
                    throw new IllegalStateException("教务系统返回 HTTP " + status);
                }
                if (stream == null) throw new IllegalStateException("教务系统返回空响应");

                StringBuilder output = new StringBuilder();
                try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    char[] buffer = new char[4096];
                    int read;
                    while ((read = reader.read(buffer)) != -1) {
                        if (output.length() + read > MAX_RESPONSE_CHARS) {
                            throw new IllegalStateException("教务系统返回数据过大");
                        }
                        output.append(buffer, 0, read);
                    }
                }

                String result = output.toString();
                if (status >= 400) throw new IllegalStateException("教务系统返回 HTTP " + status);
                if (result.isEmpty()) throw new IllegalStateException("教务系统返回空响应");
                if (
                    result.contains("统一身份认证")
                        || result.contains("login!welcome")
                        || result.contains("authserver.gdut.edu.cn")
                ) {
                    throw new IllegalStateException(SESSION_EXPIRED_MESSAGE);
                }
                return result;
            } finally {
                connection.disconnect();
            }
        }
        throw new IllegalStateException("教务系统重定向次数过多");
    }

    static String mergeResponseCookies(String existingCookie, HttpURLConnection connection) {
        if (connection == null) return existingCookie;
        Map<String, List<String>> headers = connection.getHeaderFields();
        if (headers == null) return existingCookie;
        List<String> setCookies = null;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if ("Set-Cookie".equalsIgnoreCase(entry.getKey())) {
                setCookies = entry.getValue();
                break;
            }
        }
        if (setCookies == null || setCookies.isEmpty()) return existingCookie;
        CookieManager manager = CookieManager.getInstance();
        for (String header : setCookies) {
            if (header == null || header.trim().isEmpty()) continue;
            try {
                manager.setCookie(BASE_URL + "/", header);
            } catch (Exception ignored) {}
        }
        String refreshed = manager.getCookie(BASE_URL + "/");
        return refreshed != null && !refreshed.isEmpty() ? refreshed : existingCookie;
    }

    private void dispatchLoginEvent(String eventName) {
        WebView view = webView;
        if (destroyed || view == null) return;
        view.post(
            () -> {
                if (destroyed || webView == null || !isTrustedPage()) return;
                webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent(" + JSONObject.quote(eventName) + "));",
                    null
                );
            }
        );
    }

    private void dispatchLoginFailure(String message) {
        WebView view = webView;
        if (view == null) return;
        view.post(
            () -> {
                if (webView == null || !isTrustedPage()) return;
                String script =
                    "window.dispatchEvent(new CustomEvent('gdut-login-error',{detail:{message:" +
                        JSONObject.quote(message == null ? "登录页打开失败" : message) +
                        "}}));";
                webView.evaluateJavascript(script, null);
            }
        );
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == LOGIN_REQUEST) {
            dispatchLoginEvent(
                resultCode == RESULT_OK ? "gdut-login-success" : "gdut-login-cancel"
            );
            return;
        }
        if (requestCode == BACKGROUND_REQUEST) {
            String requestId = pendingBackgroundRequestId;
            pendingBackgroundRequestId = null;
            if (requestId == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                dispatchBackgroundMediaError(requestId, "未选择背景");
                return;
            }
            Uri source = data.getData();
            submitTask(executor, () -> importBackgroundMedia(requestId, source));
            return;
        }
        if (requestCode == WIDGET_BG_REQUEST) {
            String requestId = pendingWidgetBgRequestId;
            pendingWidgetBgRequestId = null;
            if (requestId == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                dispatchWidgetBackgroundEvent(requestId, false, "未选择图片");
                return;
            }
            Uri source = data.getData();
            submitTask(executor, () -> importWidgetBackgroundImage(requestId, source));
            return;
        }
        if (requestCode == EXPORT_ICS_REQUEST) {
            String icsPath = pendingIcsFilePath;
            pendingIcsFilePath = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null || icsPath == null) {
                if (icsPath != null) new File(icsPath).delete();
                return;
            }
            Uri target = data.getData();
            submitTask(
                executor,
                () -> {
                    File src = new File(icsPath);
                    try {
                        if (!src.exists()) return;
                        try (
                            InputStream input = new java.io.FileInputStream(src);
                            OutputStream output = getContentResolver().openOutputStream(target, "wt")
                        ) {
                            if (output != null) {
                                byte[] buf = new byte[8192];
                                int read;
                                while ((read = input.read(buf)) > 0) {
                                    output.write(buf, 0, read);
                                }
                                output.flush();
                            }
                        }
                    } catch (Exception ignored) {
                    } finally {
                        src.delete();
                    }
                }
            );
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null) {
            setIntent(intent);
            if (intent.getBooleanExtra(AppUpdateHelper.EXTRA_INSTALL_PENDING_UPDATE, false)) {
                pendingInstallFromNotification = true;
                intent.removeExtra(AppUpdateHelper.EXTRA_INSTALL_PENDING_UPDATE);
            }
        }
        WebView view = webView;
        if (destroyed || view == null || !pageTrusted || !pageFinishedOnce) return;
        if (WidgetDataStore.hasCompletedTaskIds(this)) {
            view.evaluateJavascript(
                "window.onNativeTasksUpdated && window.onNativeTasksUpdated();",
                null
            );
        }
        notifyFocusStatusChanged();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        WebView view = webView;
        if (destroyed || view == null) return;
        if (WidgetDataStore.hasCompletedTaskIds(this)) {
            view.evaluateJavascript(
                "window.onNativeTasksUpdated && window.onNativeTasksUpdated();",
                null
            );
        }
        if (pageTrusted && pageFinishedOnce) {
            notifyFocusStatusChanged();
        }
        if (pendingInstallFromNotification) {
            pendingInstallFromNotification = false;
            AppUpdateHelper.cancelDownloadNotification(getApplicationContext());
            dispatchUpdateInstallLaunch();
        } else if (pendingInstallAfterPermission) {
            pendingInstallAfterPermission = false;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls()) {
                dispatchUpdateInstallLaunch();
            }
        }
        view.removeCallbacks(resumeRestoreTask);
        view.postDelayed(resumeRestoreTask, 2000L);
    }

    private void dispatchUpdateInstallLaunch() {
        String installState = AppUpdateHelper.launchInstaller(this);
        if ("need_install_permission".equals(installState)) {
            pendingInstallAfterPermission = true;
        }
        JSONObject detail = new JSONObject();
        try {
            detail.put("action", "install");
            detail.put("ok", "launched".equals(installState));
            detail.put("installState", installState);
        } catch (Exception ignored) {}
        dispatchCustomEvent("gdut-app-update", detail);
    }

    private void notifyFocusStatusChanged() {
        WebView view = webView;
        if (destroyed || view == null || !pageTrusted || !pageFinishedOnce) return;
        view.post(
            () -> {
                if (destroyed || webView == null || !isTrustedPage()) return;
                webView.evaluateJavascript(
                    "window.onNativeFocusResume && window.onNativeFocusResume();",
                    null
                );
            }
        );
    }

    @Override
    public void onRequestPermissionsResult(
        int requestCode,
        String[] permissions,
        int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 3102) {
            notifyFocusStatusChanged();
            return;
        }
        if (requestCode == CALENDAR_PERMISSION_REQUEST) {
            String action = pendingCalendarAction;
            String payload = pendingCalendarPayload;
            String requestId = pendingCalendarRequestId;
            pendingCalendarAction = null;
            pendingCalendarPayload = null;
            pendingCalendarRequestId = null;

            if (CalendarSyncHelper.hasPermissions(this)) {
                if ("sync".equals(action) && payload != null && requestId != null) {
                    runCalendarSyncTask(payload, requestId);
                } else if ("clear".equals(action) && requestId != null) {
                    runCalendarClearTask(requestId);
                } else if (requestId != null) {
                    dispatchCalendarSyncStatus(requestId);
                }
            } else if (requestId != null) {
                JSONObject denied = CalendarSyncHelper.getStatus(this);
                try {
                    denied.put("ok", false);
                    denied.put("action", action == null ? "sync" : action);
                    denied.put("requestId", requestId);
                    denied.put("permissionDenied", true);
                    denied.put(
                        "error",
                        "未授予系统日历权限；可前往系统权限放行，或改用「导出带提醒 .ics」手动导入。"
                    );
                } catch (Exception ignored) {}
                postCalendarSyncEvent(denied);
            }
        }
    }

    private void dispatchCalendarSyncStatus(String requestId) {
        Context appContext = getApplicationContext();
        submitSchedulerTask(
            () -> {
                JSONObject detail = CalendarSyncHelper.getStatus(appContext);
                try {
                    detail.put("requestId", requestId);
                } catch (Exception ignored) {}
                postCalendarSyncEvent(detail);
            }
        );
    }

    private void runCalendarSyncTask(String payloadJson, String requestId) {
        Context appContext = getApplicationContext();
        submitSchedulerTask(
            () -> {
                JSONObject detail = CalendarSyncHelper.syncEvents(appContext, payloadJson, false);
                try {
                    detail.put("requestId", requestId);
                } catch (Exception ignored) {}
                postCalendarSyncEvent(detail);
            }
        );
    }

    private void runCalendarClearTask(String requestId) {
        Context appContext = getApplicationContext();
        submitSchedulerTask(
            () -> {
                JSONObject detail = CalendarSyncHelper.clearSyncedEvents(appContext);
                try {
                    detail.put("requestId", requestId);
                } catch (Exception ignored) {}
                postCalendarSyncEvent(detail);
            }
        );
    }

    private void postCalendarSyncEvent(JSONObject detail) {
        WebView view = webView;
        if (destroyed || view == null || detail == null) return;
        view.post(
            () -> {
                if (destroyed || webView == null || !isTrustedPage()) return;
                String script =
                    "window.dispatchEvent(new CustomEvent('gdut-calendar-sync',{detail:JSON.parse("
                        + JSONObject.quote(detail.toString())
                        + ")}));";
                webView.evaluateJavascript(script, null);
            }
        );
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        WebView view = webView;
        if (view != null) {
            view.removeCallbacks(resumeRestoreTask);
        }
        super.onPause();
    }

    private void handleBackNavigation() {
        if (destroyed || isFinishing() || isDestroyed()) return;
        WebView view = webView;
        if (view != null && view.canGoBack()) {
            view.goBack();
            return;
        }
        if (view != null) {
            view.evaluateJavascript(
                "(function(){return Boolean(window.__gdutHandleBack && window.__gdutHandleBack());})()",
                value -> {
                    if (!"true".equals(value)) {
                        runOnUiThread(
                            () -> {
                                if (destroyed || isFinishing() || isDestroyed()) return;
                                if (updateDownloading) {
                                    moveTaskToBack(true);
                                    return;
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    finish();
                                } else {
                                    MainActivity.super.onBackPressed();
                                }
                            }
                        );
                    }
                }
            );
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            finish();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        pageTrusted = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            Api33Back.unregister(this, backInvokedCallback);
            backInvokedCallback = null;
        }
        WebView view = webView;
        if (view != null) {
            view.removeCallbacks(resumeRestoreTask);
        }
        executor.shutdownNow();
        parallelRequestExecutor.shutdownNow();
        schedulerExecutor.shutdownNow();
        if (webView != null) {
            webView.stopLoading();
            webView.setWebViewClient(null);
            webView.removeJavascriptInterface("GDUTSchedule");
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private static final class Api33Back {
        static Object register(Activity activity, Runnable onBack) {
            OnBackInvokedCallback callback = onBack::run;
            activity
                .getOnBackInvokedDispatcher()
                .registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    callback
                );
            return callback;
        }

        static void unregister(Activity activity, Object token) {
            if (token instanceof OnBackInvokedCallback) {
                activity
                    .getOnBackInvokedDispatcher()
                    .unregisterOnBackInvokedCallback((OnBackInvokedCallback) token);
            }
        }
    }

    private static final class Api35Insets {
        static void apply(View root) {
            root.setOnApplyWindowInsetsListener(
                (view, insets) -> {
                    // Keep WebView edge-to-edge full-screen so theme surfaces and
                    // custom wallpapers extend under the status/navigation bars while
                    // CSS env(safe-area-inset-*) handles content safe areas.
                    // Only pad the root container when the soft keyboard (IME) is open.
                    Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    view.setPadding(0, 0, 0, ime.bottom);
                    if (ime.bottom <= 0) {
                        return insets;
                    }
                    return new WindowInsets.Builder(insets)
                        .setInsets(WindowInsets.Type.ime(), Insets.NONE)
                        .build();
                }
            );
        }
    }
}
