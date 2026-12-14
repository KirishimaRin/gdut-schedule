package edu.gdut.schedule;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public class LoginActivity extends Activity {
    static final String EXTRA_DARK_THEME = "dark_theme";
    static final String EXTRA_SESSION_COOKIE = "session_cookie";
    private static volatile boolean dataDirConfigured = false;
    private static int activeInstances = 0;
    private static final String LOGIN_URL = "https://jxfw.gdut.edu.cn/login!welcome.action";
    private static final String API_PROBE_PREFIX =
        "https://jxfw.gdut.edu.cn/xsgrkbcx!getKbRq.action?xnxqdm=";

    private WebView webView;
    private ProgressBar progressBar;
    private TextView statusText;
    private boolean darkTheme;
    private Object backInvokedCallback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean verifying;
    private boolean reverifyPending;
    private boolean authenticated;
    private final Runnable verifyPermission =
        new Runnable() {
            @Override
            public void run() {
                if (webView != null) verifyTimetableAccess(webView.getUrl());
            }
        };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstances += 1;
        if (!dataDirConfigured && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            dataDirConfigured = true;
            try {
                WebView.setDataDirectorySuffix("login");
            } catch (Throwable ignored) {
            }
        }
        darkTheme = resolveDarkTheme();
        configureWindow();
        buildLayout();
        configureWebView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = Api33Back.register(this, this::handleBackNavigation);
        }
        webView.loadUrl(LOGIN_URL);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (getIntent() == null || !getIntent().hasExtra(EXTRA_DARK_THEME)) {
            darkTheme = resolveDarkTheme();
            configureWindow();
        }
    }

    private boolean resolveDarkTheme() {
        if (getIntent() != null && getIntent().hasExtra(EXTRA_DARK_THEME)) {
            return getIntent().getBooleanExtra(EXTRA_DARK_THEME, false);
        }
        int mode = getResources().getConfiguration().uiMode
            & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void configureWindow() {
        int surfaceColor = Color.parseColor(darkTheme ? "#101318" : "#F8FAFD");
        getWindow().setStatusBarColor(surfaceColor);
        getWindow().setNavigationBarColor(surfaceColor);
        getWindow().getDecorView().setBackgroundColor(surfaceColor);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int mask =
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(darkTheme ? 0 : mask, mask);
            }
            return;
        }
        int flags = darkTheme ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !darkTheme) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void buildLayout() {
        int surfaceColor = Color.parseColor(darkTheme ? "#101318" : "#F8FAFD");
        int primaryText = Color.parseColor(darkTheme ? "#E3E3E3" : "#1F1F1F");
        int secondaryText = Color.parseColor(darkTheme ? "#C4C7C5" : "#444746");
        int accentColor = Color.parseColor(darkTheme ? "#A8C7FA" : "#0B57D0");
        int dividerColor = Color.parseColor(darkTheme ? "#2C3039" : "#DFE3EB");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);
        final int padH = dp(14);
        final int padV = dp(8);
        root.setPadding(padH, padV, padH, padV);
        root.setOnApplyWindowInsetsListener(
            (view, insets) -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    );
                    Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    view.setPadding(
                        padH + bars.left,
                        padV + bars.top,
                        padH + bars.right,
                        padV + Math.max(bars.bottom, ime.bottom)
                    );
                    return WindowInsets.CONSUMED;
                }
                view.setPadding(
                    padH + insets.getSystemWindowInsetLeft(),
                    padV + insets.getSystemWindowInsetTop(),
                    padH + insets.getSystemWindowInsetRight(),
                    padV + insets.getSystemWindowInsetBottom()
                );
                return insets.consumeSystemWindowInsets();
            }
        );

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(accentColor);
        cancel.setTypeface(Typeface.DEFAULT_BOLD);
        cancel.setTextSize(14);
        cancel.setPadding(dp(6), dp(12), dp(20), dp(12));
        cancel.setOnClickListener(view -> finish());
        toolbar.addView(cancel);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.CENTER);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView title = new TextView(this);
        title.setText("学校统一认证");
        title.setTextColor(primaryText);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(17);
        title.setGravity(Gravity.CENTER);
        titles.addView(title);

        statusText = new TextView(this);
        statusText.setText("请登录，完成后自动读取课表");
        statusText.setTextColor(secondaryText);
        statusText.setTextSize(11);
        statusText.setGravity(Gravity.CENTER);
        titles.addView(statusText);
        toolbar.addView(titles);

        TextView spacer = new TextView(this);
        spacer.setText("        ");
        toolbar.addView(spacer);
        root.addView(toolbar);

        View divider = new View(this);
        divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams dividerParams =
            new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        dividerParams.topMargin = dp(4);
        root.addView(divider, dividerParams);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(accentColor));
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        webView = new WebView(this);
        webView.setBackgroundColor(surfaceColor);
        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        params.topMargin = dp(6);
        root.addView(webView, params);
        setContentView(root);
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        String appVersion = "3.0.0";
        try {
            String pkgVer = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (pkgVer != null && !pkgVer.trim().isEmpty()) {
                appVersion = pkgVer.trim();
            }
        } catch (Exception ignored) {
        }
        settings.setUserAgentString(settings.getUserAgentString() + " GDUTSchedule/" + appVersion);
        WebView.setWebContentsDebuggingEnabled(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(
            new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Uri uri = request.getUrl();
                    String scheme = uri.getScheme();
                    String host = uri.getHost();
                    if ("https".equalsIgnoreCase(scheme)
                        && ("jxfw.gdut.edu.cn".equalsIgnoreCase(host)
                            || "authserver.gdut.edu.cn".equalsIgnoreCase(host))) {
                        return false;
                    }
                    if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                        return true;
                    }
                    if (!request.isForMainFrame()) {
                        return true;
                    }
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
                    } catch (Exception ignored) {
                        statusText.setText("无法打开外部链接");
                    }
                    return true;
                }

                @Override
                public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                    progressBar.setVisibility(View.VISIBLE);
                    if (!authenticated) statusText.setText("正在打开学校认证…");
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    progressBar.setVisibility(View.GONE);
                    handler.removeCallbacks(verifyPermission);
                    handler.postDelayed(verifyPermission, 900);
                }
            }
        );
    }

    private void verifyTimetableAccess(String url) {
        if (authenticated || isFinishing() || isDestroyed() || url == null) return;
        Uri parsed = Uri.parse(url);
        if (!"jxfw.gdut.edu.cn".equalsIgnoreCase(parsed.getHost())) {
            statusText.setText("请完成学校统一认证");
            return;
        }
        if (verifying) {
            reverifyPending = true;
            return;
        }

        CookieManager.getInstance().flush();
        String cookie = CookieManager.getInstance().getCookie("https://jxfw.gdut.edu.cn/");
        if (cookie == null || cookie.isEmpty()) {
            statusText.setText("请完成学校统一认证");
            return;
        }

        verifying = true;
        reverifyPending = false;
        statusText.setText("正在确认登录状态…");
        try {
            executor.execute(
                () -> {
                    String verifiedCookie = probeTimetable(cookie);
                    runOnUiThread(
                        () -> {
                            verifying = false;
                            if (isFinishing() || isDestroyed()) return;
                            if (verifiedCookie != null && !verifiedCookie.isEmpty()) {
                                authenticated = true;
                                statusText.setText("认证成功，正在载入课表…");
                                Intent resultIntent = new Intent();
                                resultIntent.putExtra(EXTRA_SESSION_COOKIE, verifiedCookie);
                                setResult(RESULT_OK, resultIntent);
                                finish();
                            } else if (reverifyPending && webView != null) {
                                reverifyPending = false;
                                verifyTimetableAccess(webView.getUrl());
                            } else {
                                statusText.setText("请完成学校统一认证");
                            }
                        }
                    );
                }
            );
        } catch (RejectedExecutionException ignored) {
            verifying = false;
        }
    }

    private static String defaultAcademicSemester() {
        Calendar now = Calendar.getInstance();
        int year = now.get(Calendar.YEAR);
        int month = now.get(Calendar.MONTH) + 1;
        if (month >= 8) return year + "01";
        if (month == 1) return (year - 1) + "01";
        return (year - 1) + "02";
    }

    private String probeUrl() {
        String requested = getIntent() == null ? null : getIntent().getStringExtra("semester");
        String semester =
            requested != null && requested.matches("\\d{6}")
                ? requested
                : defaultAcademicSemester();
        return API_PROBE_PREFIX + semester;
    }

    private String probeTimetable(String initialCookie) {
        String cookie = initialCookie;
        String currentUrl = probeUrl();
        for (int hop = 0; hop < 5; hop += 1) {
            HttpURLConnection connection = null;
            try {
                URL target = new URL(currentUrl);
                if (!"https".equalsIgnoreCase(target.getProtocol())
                    || !"jxfw.gdut.edu.cn".equalsIgnoreCase(target.getHost())) {
                    return null;
                }
                connection = (HttpURLConnection) target.openConnection();
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(15_000);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/json,text/plain,*/*");
                connection.setRequestProperty("Cookie", cookie);
                connection.setInstanceFollowRedirects(false);

                int status = connection.getResponseCode();
                cookie = edu.gdut.schedule.data.GdutEduClient.mergeResponseCookies(cookie, connection);
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.isEmpty()) return null;
                    URL resolved = new URL(target, location);
                    if (!"https".equalsIgnoreCase(resolved.getProtocol())
                        || !"jxfw.gdut.edu.cn".equalsIgnoreCase(resolved.getHost())) {
                        return null;
                    }
                    currentUrl = resolved.toString();
                    continue;
                }
                if (status != 200) return null;
                if (!"jxfw.gdut.edu.cn".equalsIgnoreCase(connection.getURL().getHost())) return null;

                StringBuilder output = new StringBuilder();
                try (InputStream stream = connection.getInputStream();
                    BufferedReader reader =
                        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    char[] buffer = new char[4096];
                    int read;
                    while ((read = reader.read(buffer)) != -1 && output.length() < 262_144) {
                        output.append(buffer, 0, read);
                    }
                }

                String result = output.toString().replace("\uFEFF", "").trim();
                if (result.contains("统一身份认证") || result.contains("login!welcome")) {
                    return null;
                }
                if (!result.startsWith("[[")) return null;
                if (result.contains("\"kcmc\"")) return cookie;
                try {
                    JSONArray payload = new JSONArray(result);
                    return payload.optJSONArray(0) != null ? cookie : null;
                } catch (Exception ignored) {
                    return null;
                }
            } catch (Exception ignored) {
                return null;
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return null;
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            Api33Back.unregister(this, backInvokedCallback);
            backInvokedCallback = null;
        }
        handler.removeCallbacks(verifyPermission);
        executor.shutdownNow();
        if (webView != null) {
            webView.stopLoading();
            webView.setWebViewClient(null);
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        activeInstances = Math.max(0, activeInstances - 1);
        super.onDestroy();
        // Reclaim ~100 MB isolated Chromium WebView process shortly after login closes
        if (activeInstances == 0) {
            handler.postDelayed(() -> {
                if (activeInstances == 0) {
                    android.os.Process.killProcess(android.os.Process.myPid());
                }
            }, 1200);
        }
    }

    private void handleBackNavigation() {
        if (isFinishing() || isDestroyed()) return;
        if (webView != null && webView.canGoBack()) webView.goBack();
        else finish();
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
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
}
