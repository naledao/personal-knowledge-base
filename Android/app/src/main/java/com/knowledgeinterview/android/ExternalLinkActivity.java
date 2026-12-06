package com.knowledgeinterview.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 独立浏览外部网页，不复用知识库 WebView 或其内部接口。 */
public class ExternalLinkActivity extends Activity {
    private static final String APP_HOST = "appassets.androidplatform.net";
    private WebView webView;

    private static boolean isExternal(Uri uri) {
        return uri != null && uri.getHost() != null && !uri.getHost().isEmpty()
                && !APP_HOST.equalsIgnoreCase(uri.getHost())
                && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
    }

    static boolean open(Activity activity, Uri uri) {
        if (!isExternal(uri)) return false;
        activity.startActivity(new Intent(activity, ExternalLinkActivity.class).setData(uri));
        return true;
    }

    /** 临时 WebView 仅接收用户触发的新窗口地址，不加载外部网页。 */
    static boolean handleNewWindow(Activity activity, boolean userGesture, Message message) {
        if (!userGesture || !(message.obj instanceof WebView.WebViewTransport)) return false;
        WebView popup = new WebView(activity);
        popup.getSettings().setBlockNetworkLoads(true);
        popup.getSettings().setAllowFileAccess(false);
        popup.getSettings().setAllowContentAccess(false);
        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable dispose = () -> {
            popup.stopLoading();
            popup.destroy();
        };
        handler.postDelayed(dispose, 10000L);
        popup.setWebViewClient(new WebViewClient() {
            private boolean handled;

            private void dispatch(String url) {
                if (handled || url == null || "about:blank".equals(url)) return;
                handled = true;
                open(activity, Uri.parse(url));
                handler.removeCallbacks(dispose);
                handler.post(dispose);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request.isForMainFrame()) dispatch(request.getUrl().toString());
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                dispatch(url);
            }
        });
        ((WebView.WebViewTransport) message.obj).setWebView(popup);
        message.sendToTarget();
        return true;
    }

    @Override
    @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri url = getIntent().getData();
        if (!isExternal(url)) {
            finish();
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button close = new Button(this);
        close.setText("关闭");
        close.setOnClickListener(v -> finish());
        toolbar.addView(close);
        TextView address = new TextView(this);
        address.setSingleLine(true);
        address.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        address.setText(url.toString());
        toolbar.addView(address, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        webView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean userGesture, Message message) {
                return handleNewWindow(ExternalLinkActivity.this, userGesture, message);
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isExternal(request.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                address.setText(url);
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        webView.loadUrl(url.toString());
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else finish();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            ((android.view.ViewGroup) webView.getParent()).removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
