package org.daralemaam.mawarith;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** يعرض الحاسبة من ملفات التطبيق، ويفتح الروابط الخارجية في المتصفح. */
public class MainActivity extends Activity {
    private WebView web;
    private AdsManager ads;
    /** وقت آخر طلب لنافذة التقييم، ليُمنع الإعلان المستعرض فوقها. */
    private volatile long reviewAskedAt = 0;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        InAppUpdates.attach(this);
        InAppReview.markFirstRun(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0805);
        // الحاسبة فوق، وشريط الإعلان (إن كان مفعّلًا من «مفتاح الإعلانات») أسفلها
        android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0805);
        android.widget.FrameLayout adBar = new android.widget.FrameLayout(this);
        root.addView(web, new android.widget.LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(adBar, new android.widget.LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        // أندرويد 15 فما فوق يرسم تحت أشرطة النظام، فنُبعد المحتوى عنها
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft(); t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight(); b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException ignored) {
                }
                return true;
            }
        });

        ads = new AdsManager(this, adBar);
        ads.start();

        if (state != null) web.restoreState(state);
        else web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onResume() { super.onResume(); if (ads != null) ads.resume(); }
    @Override protected void onPause() { if (ads != null) ads.pause(); super.onPause(); }
    @Override protected void onDestroy() { if (ads != null) ads.destroy(); super.onDestroy(); }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** ما تستدعيه الصفحة من التطبيق. */
    private class Bridge {
        @JavascriptInterface
        public String savePdf(String base64, String name) {
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                Uri uri;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    cv.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
                    uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) return "تعذّر حفظ الملف.";
                    try (OutputStream o = getContentResolver().openOutputStream(uri)) {
                        o.write(data);
                    }
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    File f = new File(dir, name);
                    try (FileOutputStream o = new FileOutputStream(f)) {
                        o.write(data);
                    }
                    return "حُفظ الملف في: " + f.getAbsolutePath();
                }
                Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> {
                    try {
                        startActivity(open);
                    } catch (ActivityNotFoundException ignored) {
                    }
                });
                return "حُفظ الملف في «التنزيلات».";
            } catch (Exception e) {
                return "تعذّر حفظ الملف.";
            }
        }

        @JavascriptInterface
        public void adBreak() {
            runOnUiThread(() -> {
                // لا إعلان مستعرض فوق نافذة التقييم
                if (android.os.SystemClock.elapsedRealtime() - reviewAskedAt < 60_000 && reviewAskedAt != 0) return;
                if (ads != null) ads.maybeShowInterstitial();
            });
        }

        @JavascriptInterface
        public boolean privacyNeeded() {
            return ads != null && ads.privacyOptionsNeeded();
        }

        @JavascriptInterface
        public void privacy() {
            runOnUiThread(() -> { if (ads != null) ads.showPrivacyOptions(); });
        }

        /** لحظة نجاح فعلية: ظهرت نتيجة القسمة. قد تُعرض بعدها نافذة تقييم Google Play. */
        @JavascriptInterface
        public void success() {
            runOnUiThread(() -> {
                if (InAppReview.onSuccess(MainActivity.this)) reviewAskedAt = android.os.SystemClock.elapsedRealtime();
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", text));
        }
    }
}
