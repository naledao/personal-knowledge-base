package com.knowledgeinterview.android;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.knowledgeinterview.android.stylus.StylusModeController;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String TAG = "KnowledgeWebView";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String DEFAULT_BACKEND = "http://frp.kangnasi.xyz:9881";
    private static final String SETTINGS_FILE = "backend_settings";
    private static final String BACKEND_ADDRESS_KEY = "backend_address";
    private static final long SPLASH_TIMEOUT_MS = 1200L;
    private WebView webView;
    private AppUpdater appUpdater;
    private StylusModeController stylusController;
    private boolean initialUpdateChecked;
    private FrameLayout splashOverlay;
    private ValueAnimator splashPulseAnimator;
    private boolean splashDismissed;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable splashFallbackRunnable = this::dismissSplashOverlay;

    @Override
    @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        appUpdater = new AppUpdater(this);
        TrojanProxyManager.ensureLocalProxyPort(this);
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        webView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                return ExternalLinkActivity.handleNewWindow(MainActivity.this, isUserGesture, resultMsg);
            }
        });
        // 标识内置安卓客户端，使网页导航仅在安卓端显示服务器设置入口。
        settings.setUserAgentString(settings.getUserAgentString() + " KnowledgeInterviewAndroid/1.0");
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        WebViewZoomGuard.apply(webView);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return intercept(request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                // 使用受限的内部导航协议打开原生设置，避免向沙箱 iframe 注入 JavaScript 接口。
                String currentUrl = view.getUrl();
                Uri origin = currentUrl == null ? null : Uri.parse(currentUrl);
                if (request.isForMainFrame() && origin != null
                        && "https".equalsIgnoreCase(origin.getScheme()) && HOST.equalsIgnoreCase(origin.getHost())
                        && "knowledgeinterview".equalsIgnoreCase(uri.getScheme())
                        && "settings".equalsIgnoreCase(uri.getHost())) {
                    if ("/ai".equals(uri.getPath())) {
                        android.content.Intent intent = new android.content.Intent(MainActivity.this, AiActivity.class);
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(intent);
                        MotionHelper.applyTransition(MainActivity.this, R.anim.slide_in_right_fade, R.anim.slide_out_left_scale);
                        return true;
                    }
                    if ("/backend".equals(uri.getPath())) {
                        showBackendAddressDialog();
                        return true;
                    }
                    if ("/update".equals(uri.getPath())) {
                        appUpdater.check(webView, true);
                        return true;
                    }
                    if ("/proxy".equals(uri.getPath())) {
                        showTrojanProxyDialog();
                        return true;
                    }
                    if ("/stylus".equals(uri.getPath())) {
                        if (stylusController != null) stylusController.toggle();
                        return true;
                    }
                }
                if (request.isForMainFrame() && request.hasGesture()
                        && ExternalLinkActivity.open(MainActivity.this, uri)) {
                    return true;
                }
                return !("https".equalsIgnoreCase(uri.getScheme()) && HOST.equalsIgnoreCase(uri.getHost()));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && url.startsWith("https://" + HOST + "/")) {
                    WebViewZoomGuard.lockPageViewport(view);
                    dismissSplashOverlay();
                    // 首次进入内置页面后读取已保存 API Key，静默检查新版本。
                    if (!initialUpdateChecked) {
                        initialUpdateChecked = true;
                        appUpdater.check(view, false);
                    }
                }
            }
        });
        // 使用 FrameLayout 叠加轻量原生品牌启动遮罩，避免冷启动首屏白屏闪跳。
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.addView(webView, new FrameLayout.LayoutParams(-1, -1));
        stylusController = new StylusModeController(this);
        stylusController.attach(root, webView);
        splashOverlay = buildSplashOverlay();
        root.addView(splashOverlay, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        mainHandler.postDelayed(splashFallbackRunnable, SPLASH_TIMEOUT_MS);
        webView.loadUrl("https://" + HOST + "/");
    }

    private FrameLayout buildSplashOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.WHITE);

        View pulseRing = new View(this);
        GradientDrawable ringDrawable = new GradientDrawable();
        ringDrawable.setShape(GradientDrawable.OVAL);
        ringDrawable.setColor(Color.rgb(219, 234, 254));
        pulseRing.setBackground(ringDrawable);
        pulseRing.setAlpha(0.65f);
        FrameLayout.LayoutParams ringParams = new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER);
        overlay.addView(pulseRing, ringParams);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams logoParams = new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER);
        overlay.addView(logo, logoParams);

        if (MotionHelper.isAnimationsEnabled(this)) {
            splashPulseAnimator = ValueAnimator.ofFloat(0f, 1f);
            splashPulseAnimator.setDuration(1400L);
            splashPulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
            splashPulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
            splashPulseAnimator.setInterpolator(MotionHelper.STANDARD_INTERPOLATOR);
            splashPulseAnimator.addUpdateListener(anim -> {
                float t = (float) anim.getAnimatedValue();
                float scale = 1f + 0.22f * t;
                pulseRing.setScaleX(scale);
                pulseRing.setScaleY(scale);
                pulseRing.setAlpha(0.68f - 0.50f * t);
            });
            splashPulseAnimator.start();
        }
        return overlay;
    }

    private void dismissSplashOverlay() {
        if (splashDismissed) return;
        splashDismissed = true;
        mainHandler.removeCallbacks(splashFallbackRunnable);
        if (splashPulseAnimator != null) {
            splashPulseAnimator.cancel();
            splashPulseAnimator = null;
        }
        final View overlay = splashOverlay;
        splashOverlay = null;
        if (overlay == null) return;
        Runnable removeOverlay = () -> {
            if (overlay.getParent() instanceof ViewGroup) {
                ((ViewGroup) overlay.getParent()).removeView(overlay);
            }
        };
        if (!MotionHelper.isAnimationsEnabled(this)) {
            removeOverlay.run();
            return;
        }
        overlay.animate().cancel();
        overlay.animate()
                .alpha(0f)
                .scaleX(1.04f)
                .scaleY(1.04f)
                .setDuration(240)
                .setInterpolator(MotionHelper.ENTER_INTERPOLATOR)
                .withEndAction(removeOverlay)
                .start();
    }

    // 使用 SharedPreferences 持久化后端地址，应用重启后继续生效。
    private String backendAddress() {
        return getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
                .getString(BACKEND_ADDRESS_KEY, DEFAULT_BACKEND);
    }

    private void showTrojanProxyDialog() {
        TrojanProxyManager.Config cfg = TrojanProxyManager.loadConfig(this);

        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(22));
        card.setBackground(dialogShape(Color.WHITE, 20, Color.TRANSPARENT));

        TextView title = new TextView(this);
        title.setText("Trojan 内置代理设置");
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.rgb(15, 23, 42));
        card.addView(title);

        TextView statusView = new TextView(this);
        boolean active = cfg.enabled && TrojanProxyManager.isRunning();
        String err = TrojanProxyManager.getLastError();
        statusView.setText(active ? "状态：已启用（纯 Java TLS 直连，证书校验开启）"
                : (err != null ? "状态：未启动 (" + err + ")" : "状态：未启用（当前直连后端）"));
        statusView.setTextSize(12);
        statusView.setTextColor(active ? Color.rgb(22, 163, 74) : Color.rgb(100, 116, 139));
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(4);
        card.addView(statusView, statusParams);

        EditText serverInput = new EditText(this);
        serverInput.setSingleLine(true);
        serverInput.setTextSize(14);
        serverInput.setTextColor(Color.rgb(30, 41, 59));
        serverInput.setHint("服务器地址（默认 38.49.42.56）");
        serverInput.setText(cfg.server);
        serverInput.setPadding(dp(13), 0, dp(13), 0);
        serverInput.setBackground(dialogShape(Color.rgb(248, 250, 252), 11, Color.rgb(203, 213, 225)));
        LinearLayout.LayoutParams serverParams = new LinearLayout.LayoutParams(-1, dp(46));
        serverParams.topMargin = dp(14);
        card.addView(serverInput, serverParams);

        EditText portInput = new EditText(this);
        portInput.setSingleLine(true);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setTextSize(14);
        portInput.setTextColor(Color.rgb(30, 41, 59));
        portInput.setHint("端口（默认 9443）");
        portInput.setText(String.valueOf(cfg.port));
        portInput.setPadding(dp(13), 0, dp(13), 0);
        portInput.setBackground(dialogShape(Color.rgb(248, 250, 252), 11, Color.rgb(203, 213, 225)));
        LinearLayout.LayoutParams portParams = new LinearLayout.LayoutParams(-1, dp(46));
        portParams.topMargin = dp(10);
        card.addView(portInput, portParams);

        EditText passInput = new EditText(this);
        passInput.setSingleLine(true);
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setTextSize(14);
        passInput.setTextColor(Color.rgb(30, 41, 59));
        passInput.setHint("Trojan 密码");
        passInput.setText(cfg.password);
        passInput.setPadding(dp(13), 0, dp(13), 0);
        passInput.setBackground(dialogShape(Color.rgb(248, 250, 252), 11, Color.rgb(203, 213, 225)));
        LinearLayout.LayoutParams passParams = new LinearLayout.LayoutParams(-1, dp(46));
        passParams.topMargin = dp(10);
        card.addView(passInput, passParams);

        EditText sniInput = new EditText(this);
        sniInput.setSingleLine(true);
        sniInput.setTextSize(14);
        sniInput.setTextColor(Color.rgb(30, 41, 59));
        sniInput.setHint("TLS SNI（默认 38.49.42.56）");
        sniInput.setText(cfg.sni);
        sniInput.setPadding(dp(13), 0, dp(13), 0);
        sniInput.setBackground(dialogShape(Color.rgb(248, 250, 252), 11, Color.rgb(203, 213, 225)));
        LinearLayout.LayoutParams sniParams = new LinearLayout.LayoutParams(-1, dp(46));
        sniParams.topMargin = dp(10);
        card.addView(sniInput, sniParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        TextView secondaryBtn = new TextView(this);
        secondaryBtn.setText(cfg.enabled ? "停用代理" : "取消");
        secondaryBtn.setTextSize(14);
        secondaryBtn.setTypeface(null, Typeface.BOLD);
        secondaryBtn.setTextColor(cfg.enabled ? Color.rgb(220, 38, 38) : Color.rgb(71, 85, 105));
        secondaryBtn.setGravity(Gravity.CENTER);
        secondaryBtn.setClickable(true);
        secondaryBtn.setBackground(MotionHelper.ripple(
                cfg.enabled ? 0x1ADC2626 : 0x182563EB,
                dialogShape(Color.rgb(241, 245, 249), 10, Color.TRANSPARENT)
        ));
        MotionHelper.attachPressScale(secondaryBtn);
        LinearLayout.LayoutParams secParams = new LinearLayout.LayoutParams(dp(92), dp(44));
        secParams.rightMargin = dp(10);
        actions.addView(secondaryBtn, secParams);

        TextView saveBtn = new TextView(this);
        saveBtn.setText("保存并启用");
        saveBtn.setTextSize(14);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setClickable(true);
        saveBtn.setBackground(MotionHelper.ripple(
                0x33FFFFFF,
                dialogShape(Color.rgb(37, 99, 235), 10, Color.TRANSPARENT)
        ));
        MotionHelper.attachPressScale(saveBtn);
        actions.addView(saveBtn, new LinearLayout.LayoutParams(dp(112), dp(44)));

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(20);
        card.addView(actions, actionsParams);

        secondaryBtn.setOnClickListener(v -> {
            if (cfg.enabled) {
                AiActivity.onProxyConfigurationChanging();
                TrojanProxyManager.stop(this);
                AiActivity.onProxyConfigurationChanged();
                Toast.makeText(this, "已停用内置 Trojan 代理", Toast.LENGTH_SHORT).show();
            }
            MotionHelper.animateDialogExit(dialog, card);
        });
        saveBtn.setOnClickListener(v -> {
            String server = serverInput.getText().toString().trim();
            if (server.contains(" ") || server.contains("\t")) {
                serverInput.setError("服务器地址不能包含空格");
                serverInput.requestFocus();
                MotionHelper.shake(serverInput);
                return;
            }
            String rawPort = portInput.getText().toString().trim();
            int port = TrojanProxyManager.DEFAULT_PORT;
            if (!rawPort.isEmpty()) {
                try {
                    port = Integer.parseInt(rawPort);
                } catch (NumberFormatException error) {
                    port = -1;
                }
                if (port < 1 || port > 65535) {
                    portInput.setError("请输入 1-65535 的有效端口");
                    portInput.requestFocus();
                    MotionHelper.shake(portInput);
                    return;
                }
            }
            String password = passInput.getText().toString().trim();
            String sni = sniInput.getText().toString().trim();
            TrojanProxyManager.Config next = new TrojanProxyManager.Config(
                    true,
                    server.isEmpty() ? TrojanProxyManager.DEFAULT_SERVER : server,
                    port,
                    password.isEmpty() ? TrojanProxyManager.DEFAULT_PASSWORD : password,
                    sni.isEmpty() ? TrojanProxyManager.DEFAULT_SNI : sni
            );
            AiActivity.onProxyConfigurationChanging();
            TrojanProxyManager.saveConfig(this, next);
            TrojanProxyManager.start(next);
            AiActivity.onProxyConfigurationChanged();
            MotionHelper.animateDialogExit(dialog, card);
            if (TrojanProxyManager.isRunning()) {
                Toast.makeText(this, "内置 Trojan 代理已启用", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "启动失败: " + TrojanProxyManager.getLastError(), Toast.LENGTH_LONG).show();
            }
        });

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(card);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(dialogShape(Color.TRANSPARENT, 0, Color.TRANSPARENT));
            window.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9), WindowManager.LayoutParams.WRAP_CONTENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.38f;
            window.setAttributes(attributes);
        }
        dialog.show();
        MotionHelper.animateDialogEnter(card);
    }

    // 使用自定义浅色圆角卡片，与个人知识库移动端的视觉风格保持一致。
    private void showBackendAddressDialog() {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(22));
        card.setBackground(dialogShape(Color.WHITE, 20, Color.TRANSPARENT));

        // 图标、标题和简短说明组成统一的卡片头部。
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(android.R.drawable.ic_menu_manage);
        icon.setColorFilter(Color.rgb(37, 99, 235));
        icon.setPadding(dp(11), dp(11), dp(11), dp(11));
        icon.setBackground(dialogShape(Color.rgb(239, 246, 255), 12, Color.TRANSPARENT));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        iconParams.rightMargin = dp(12);
        header.addView(icon, iconParams);
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("服务器设置");
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.rgb(15, 23, 42));
        heading.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("配置个人知识库的后端连接");
        subtitle.setTextSize(12);
        subtitle.setTextColor(Color.rgb(100, 116, 139));
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(4);
        heading.addView(subtitle, subtitleParams);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(header);

        TextView label = new TextView(this);
        label.setText("后端服务器地址");
        label.setTextSize(14);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(Color.rgb(51, 65, 85));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
        labelParams.topMargin = dp(25);
        card.addView(label, labelParams);

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setTextSize(15);
        input.setTextColor(Color.rgb(30, 41, 59));
        input.setHintTextColor(Color.rgb(148, 163, 184));
        input.setHint("http://192.168.1.100:8080");
        input.setText(backendAddress());
        input.setSelectAllOnFocus(true);
        input.setPadding(dp(13), 0, dp(13), 0);
        input.setBackground(dialogShape(Color.rgb(248, 250, 252), 11, Color.rgb(203, 213, 225)));
        input.setOnFocusChangeListener((view, focused) -> input.setBackground(dialogShape(
                Color.rgb(248, 250, 252), 11,
                focused ? Color.rgb(59, 130, 246) : Color.rgb(203, 213, 225))));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, dp(50));
        inputParams.topMargin = dp(10);
        card.addView(input, inputParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(14);
        cancel.setTypeface(null, Typeface.BOLD);
        cancel.setTextColor(Color.rgb(71, 85, 105));
        cancel.setGravity(Gravity.CENTER);
        cancel.setClickable(true);
        cancel.setBackground(MotionHelper.ripple(
                0x182563EB,
                dialogShape(Color.rgb(241, 245, 249), 10, Color.TRANSPARENT)
        ));
        MotionHelper.attachPressScale(cancel);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(dp(88), dp(44));
        cancelParams.rightMargin = dp(10);
        actions.addView(cancel, cancelParams);
        TextView save = new TextView(this);
        save.setText("保存地址");
        save.setTextSize(14);
        save.setTypeface(null, Typeface.BOLD);
        save.setTextColor(Color.WHITE);
        save.setGravity(Gravity.CENTER);
        save.setClickable(true);
        save.setBackground(MotionHelper.ripple(
                0x33FFFFFF,
                dialogShape(Color.rgb(37, 99, 235), 10, Color.TRANSPARENT)
        ));
        MotionHelper.attachPressScale(save);
        actions.addView(save, new LinearLayout.LayoutParams(dp(108), dp(44)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(23);
        card.addView(actions, actionsParams);

        cancel.setOnClickListener(v -> MotionHelper.animateDialogExit(dialog, card));
        save.setOnClickListener(v -> {
            String address = normalizeBackendAddress(input.getText().toString());
            if (address == null) {
                input.setError("请输入有效的 HTTP/HTTPS 地址，仅允许主机及可选端口");
                input.requestFocus();
                MotionHelper.shake(input);
                return;
            }
            getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).edit()
                    .putString(BACKEND_ADDRESS_KEY, address).apply();
            MotionHelper.animateDialogExit(dialog, card, () -> {
                if (webView != null) webView.reload();
            });
            Toast.makeText(this, "服务器地址已保存", Toast.LENGTH_SHORT).show();
        });

        dialog.setContentView(card);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(430)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.38f;
            window.setAttributes(attributes);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        MotionHelper.animateDialogEnter(card);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    // 统一输入框、提示区和操作按钮的背景、圆角及描边。
    private GradientDrawable dialogShape(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) shape.setStroke(dp(1), stroke);
        return shape;
    }

    // 后端地址仅允许协议、主机及端口，避免路径与 API 路由重复拼接。
    private static String normalizeBackendAddress(String raw) {
        String value = raw.trim();
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return null;
            if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) return null;
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) return null;
            if (uri.getPort() == 0 || uri.getPort() > 65535) return null;
            return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
        } catch (URISyntaxException error) {
            return null;
        }
    }

    private WebResourceResponse intercept(WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !HOST.equalsIgnoreCase(uri.getHost())) return null;
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
        if ("/api".equals(path) || path.startsWith("/api/")) return proxyApi(request, uri);
        if (path.contains("..") || path.contains("\\")) return response(404, "Not Found", "text/plain", "Invalid asset path");
        try {
            return asset(path);
        } catch (IOException error) {
            String last = path.substring(path.lastIndexOf('/') + 1);
            if (request.isForMainFrame() && !last.contains(".")) {
                try { return asset("/index.html"); } catch (IOException ignored) { }
            }
            Log.w(TAG, "Asset not found: " + path);
            return response(404, "Not Found", "text/plain", "Asset not found");
        }
    }

    private WebResourceResponse asset(String path) throws IOException {
        String mime = mime(path);
        String encoding = (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json")) ? "UTF-8" : null;
        return new WebResourceResponse(mime, encoding, getAssets().open("www" + path));
    }

    private WebResourceResponse proxyApi(WebResourceRequest request, Uri uri) {
        String method = request.getMethod() == null ? "GET" : request.getMethod().toUpperCase(java.util.Locale.ROOT);
        if (!"GET".equals(method) && !"PATCH".equals(method)) {
            return response(405, "Method Not Allowed", "text/plain", "Only GET and PATCH are supported by this API bridge");
        }
        String endpoint = backendAddress() + uri.getEncodedPath();
        if (uri.getEncodedQuery() != null) endpoint += "?" + uri.getEncodedQuery();
        HttpURLConnection connection = null;
        try {
            URL targetUrl = new URL(endpoint);
            connection = TrojanProxyManager.openConnection(this, targetUrl);
            connection.setRequestMethod(method);
            if ("PATCH".equals(method)) {
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                connection.setFixedLengthStreamingMode(0);
                connection.setDoOutput(true);
            }
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(10000);
            for (Map.Entry<String, String> header : request.getRequestHeaders().entrySet()) {
                if ("Authorization".equalsIgnoreCase(header.getKey()) || "Accept".equalsIgnoreCase(header.getKey())) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
            }
            int status = connection.getResponseCode();
            if (status < 200 || (status >= 300 && status < 400) || status > 599) {
                return response(502, "Bad Gateway", "text/plain", "Unexpected backend HTTP status");
            }
            InputStream source = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (source != null) {
                try (InputStream input = source) {
                    byte[] buffer = new byte[8192];
                    int length;
                    while ((length = input.read(buffer)) != -1) bytes.write(buffer, 0, length);
                }
            }
            String contentType = connection.getContentType();
            String type = contentType == null ? "application/json" : contentType.split(";")[0].trim();
            String reason = connection.getResponseMessage();
            if (reason == null || reason.isEmpty()) reason = "Backend Response";
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            return new WebResourceResponse(type, "UTF-8", status, reason, headers, new ByteArrayInputStream(bytes.toByteArray()));
        } catch (IOException error) {
            Log.w(TAG, "Backend unavailable at configured address", error);
            return response(502, "Bad Gateway", "application/json", "{\"message\":\"Backend unavailable. Check the Android backend address setting.\"}");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static WebResourceResponse response(int status, String reason, String type, String content) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        return new WebResourceResponse(type, "UTF-8", status, reason, headers,
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static String mime(String path) {
        String p = path.toLowerCase(java.util.Locale.ROOT);
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json") || p.endsWith(".webmanifest")) return "application/json";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(".ico")) return "image/x-icon";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".woff")) return "font/woff";
        if (p.endsWith(".ttf")) return "font/ttf";
        return "application/octet-stream";
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (stylusController != null) stylusController.onDispatchTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void onBackPressed() {
        if (stylusController != null && stylusController.handleBackPressed()) return;
        if (webView != null && webView.canGoBack()) webView.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 用户在系统设置里允许安装后，恢复待安装的更新。
        if (appUpdater != null && (android.os.Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls())) {
            appUpdater.installPending();
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(splashFallbackRunnable);
        if (splashPulseAnimator != null) {
            splashPulseAnimator.cancel();
            splashPulseAnimator = null;
        }
        if (stylusController != null) { stylusController.destroy(); stylusController = null; }
        if (appUpdater != null) appUpdater.shutdown();
        if (webView != null) { webView.destroy(); webView = null; }
        super.onDestroy();
    }
}