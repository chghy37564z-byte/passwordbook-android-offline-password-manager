package com.local.passwordbook;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class MainActivity extends Activity {
    private static final String HOME = "https://passwordbook.invalid/index.html";
    private static final String KEY_ALIAS = "passwordbook.storage.v1";
    private static final int CHOOSE = 100, EXPORT = 101;
    private WebView web;
    private AtomicFile vault;
    private AtomicFile recovery;
    private boolean loadedRecovery;
    private ValueCallback<Uri[]> fileCallback;
    private volatile Uri importDocument;
    private String pendingExport;
    private String pendingRoute;
    private boolean pageReady;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        vault = new AtomicFile(new File(getNoBackupFilesDir(), "vault.bin"));
        recovery = new AtomicFile(new File(getNoBackupFilesDir(), "vault.previous.bin"));
        pendingRoute = getIntent().getStringExtra(PasswordWidgets.ROUTE);
        web = new WebView(this);
        web.setBackgroundColor(0xffeee8ff);
        LinearLayout root = createLayout();
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(true);
        web.getSettings().setBlockNetworkLoads(true);
        web.getSettings().setSaveFormData(false);
        web.addJavascriptInterface(new Bridge(), "PasswordBook");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                pageReady = true;
                openWidgetRoute();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                importDocument = null;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                picker.addCategory(Intent.CATEGORY_OPENABLE);
                String[] formats = params.getAcceptTypes();
                picker.setType(formats.length == 1 && formats[0].contains("/") ? formats[0] : "*/*");
                try { startActivityForResult(picker, CHOOSE); }
                catch (RuntimeException failure) { fileCallback = null; callback.onReceiveValue(null); }
                return true;
            }
        });
        setContentView(root);
        try (InputStream input = getAssets().open("index.html");
             ByteArrayOutputStream page = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int len; (len = input.read(buffer)) != -1;) page.write(buffer, 0, len);
            web.loadDataWithBaseURL(HOME, page.toString("UTF-8"), "text/html", "UTF-8", null);
        } catch (Exception failure) {
            Toast.makeText(this, "无法打开密码本", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingRoute = intent.getStringExtra(PasswordWidgets.ROUTE);
        openWidgetRoute();
    }

    private void openWidgetRoute() {
        if (!pageReady || pendingRoute == null) return;
        String route = pendingRoute;
        pendingRoute = null;
        String action;
        switch (route) {
            case "home": action = ""; break;
            case "search": action = "document.getElementById('search').focus()"; break;
            case "add": action = "document.getElementById('add').click()"; break;
            case "history": action = "document.getElementById('history').click()"; break;
            case "transfer": action = "document.getElementById('transfer').click()"; break;
            default: return;
        }
        web.evaluateJavascript("(()=>{const sheet=document.getElementById('sheet');if(sheet.open)sheet.close();"
            + (action.isEmpty() ? "" : "requestAnimationFrame(()=>{" + action + "});") + "})()", null);
    }

    private SecretKey key(boolean newVault) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (key != null) return key;
        if (!newVault) throw new IllegalStateException("密钥不存在");
        KeyGenerator maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        maker.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return maker.generateKey();
    }

    private boolean hasVault(AtomicFile file) {
        return file.getBaseFile().exists() || new File(file.getBaseFile().getPath() + ".bak").exists();
    }

    private String decryptVault(byte[] packed, SecretKey secret) throws Exception {
        if (packed.length < 29 || packed[0] != 1) throw new IllegalArgumentException("无效的密码本文件");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, Arrays.copyOfRange(packed, 1, 13)));
        String data = new String(cipher.doFinal(packed, 13, packed.length - 13), StandardCharsets.UTF_8);
        org.json.JSONObject payload = new org.json.JSONObject(data);
        if (payload.optJSONArray("records") == null || payload.optJSONArray("history") == null
                || payload.optLong("nextId", 0) < 1) throw new IllegalArgumentException("无效的密码本数据");
        return data;
    }

    private void writeVault(AtomicFile file, byte[] data) throws Exception {
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(data);
            file.finishWrite(stream);
        } catch (Exception failure) {
            file.failWrite(stream);
            throw failure;
        }
        if (!Arrays.equals(file.readFully(), data)) throw new java.io.IOException("密码本写入校验失败");
    }

    public final class Bridge {
        @JavascriptInterface public synchronized String load() {
            loadedRecovery = false;
            if (!hasVault(vault) && !hasVault(recovery)) return "";
            try {
                SecretKey secret = key(false);
                try {
                    byte[] packed = vault.readFully();
                    String data = decryptVault(packed, secret);
                    if (!hasVault(recovery)) {
                        try { writeVault(recovery, packed); } catch (Exception ignored) {}
                    }
                    return data;
                }
                catch (Exception primaryFailure) {
                    String data = decryptVault(recovery.readFully(), secret);
                    loadedRecovery = true;
                    return data;
                }
            } catch (Exception failure) { return null; }
        }

        @JavascriptInterface public synchronized boolean recoveredFromLocalCopy() {
            return loadedRecovery;
        }

        @JavascriptInterface public synchronized boolean save(String data) {
            try {
                boolean fresh = !hasVault(vault) && !hasVault(recovery);
                SecretKey secret = key(fresh);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, secret);
                byte[] iv = cipher.getIV();
                if (iv.length != 12) return false;
                byte[] ciphertext = cipher.doFinal(data.getBytes(StandardCharsets.UTF_8));
                byte[] packed = new byte[13 + ciphertext.length];
                packed[0] = 1;
                System.arraycopy(iv, 0, packed, 1, iv.length);
                System.arraycopy(ciphertext, 0, packed, 13, ciphertext.length);
                if (!fresh) {
                    byte[] prior;
                    try {
                        prior = vault.readFully();
                        decryptVault(prior, secret);
                    } catch (Exception primaryFailure) {
                        decryptVault(recovery.readFully(), secret);
                        prior = null;
                    }
                    if (prior != null) writeVault(recovery, prior);
                }
                writeVault(vault, packed);
                if (fresh) {
                    try { writeVault(recovery, packed); } catch (Exception ignored) {}
                }
                return true;
            } catch (Exception failure) {
                return false;
            }
        }

        @JavascriptInterface public void updateWidgetCount(int count) {
            runOnUiThread(() -> PasswordWidgets.updateCount(MainActivity.this, count));
        }

        @JavascriptInterface public void copy(String value) {
            runOnUiThread(() -> {
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                ClipData clip = ClipData.newPlainText("密码本", value);
                PersistableBundle description = new PersistableBundle();
                description.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(description);
                clipboard.setPrimaryClip(clip);
            });
        }

        @JavascriptInterface public String paste() {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return "";
            CharSequence value = clip.getItemAt(0).getText();
            return value == null ? "" : value.toString();
        }

        @JavascriptInterface public String readImportText() {
            Uri selected = importDocument;
            if (selected == null) return null;
            try (InputStream stream = getContentResolver().openInputStream(selected);
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                if (stream == null) return null;
                byte[] buffer = new byte[8192];
                for (int length; (length = stream.read(buffer)) != -1;) {
                    if (bytes.size() + length > 16 * 1024 * 1024) return null;
                    bytes.write(buffer, 0, length);
                }
                byte[] data = bytes.toByteArray();
                if (data.length >= 2 && ((data[0] == (byte) 0xff && data[1] == (byte) 0xfe)
                    || (data[0] == (byte) 0xfe && data[1] == (byte) 0xff))) {
                    return new String(data, StandardCharsets.UTF_16);
                }
                return new String(data, StandardCharsets.UTF_8);
            } catch (Exception failure) { return null; }
        }

        @JavascriptInterface public void exportData(String data, boolean csv) {
            runOnUiThread(() -> {
                if (pendingExport != null) return;
                pendingExport = data;
                Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                picker.addCategory(Intent.CATEGORY_OPENABLE);
                picker.setType(csv ? "text/csv" : "application/octet-stream");
                picker.putExtra(Intent.EXTRA_TITLE, csv ? "密码本.csv" : "密码本.pvault");
                try { startActivityForResult(picker, EXPORT); }
                catch (RuntimeException failure) {
                    pendingExport = null;
                    Toast.makeText(MainActivity.this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout createLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xffcfc4ff);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackground(new PixelToolbarBackground(dp(1), dp(3)));
        toolbar.setPadding(dp(13), 0, dp(12), 0);

        ImageView lock = new ImageView(this);
        lock.setImageResource(R.drawable.icon);
        lock.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lock.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(22), dp(22));
        icon.setMarginEnd(dp(6));
        toolbar.addView(lock, icon);

        TextView title = new TextView(this);
        title.setText("密码本");
        title.setTextColor(0xff302451);
        title.setTextSize(16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        toolbar.addView(title, new LinearLayout.LayoutParams(-2, -2));

        TextView version = new TextView(this);
        version.setText("v" + applicationVersion());
        version.setTextColor(0xff52476d);
        version.setTextSize(11);
        LinearLayout.LayoutParams versionLayout = new LinearLayout.LayoutParams(0, -2, 1);
        versionLayout.setMarginStart(dp(7));
        toolbar.addView(version, versionLayout);

        Button widgets = new Button(this);
        widgets.setText("小部件");
        widgets.setContentDescription("桌面小部件");
        widgets.setTextSize(12);
        widgets.setTypeface(null, android.graphics.Typeface.BOLD);
        widgets.setTextColor(0xff302451);
        widgets.setPadding(dp(9), 0, dp(9), 0);
        widgets.setMinWidth(dp(68));
        widgets.setMinimumWidth(dp(68));
        android.graphics.drawable.GradientDrawable face = new android.graphics.drawable.GradientDrawable();
        face.setColor(0xfffff9ec);
        face.setStroke(dp(2), 0xff42336b);
        android.graphics.drawable.GradientDrawable shadow = new android.graphics.drawable.GradientDrawable();
        shadow.setColor(0xffa59acb);
        android.graphics.drawable.LayerDrawable buttonLayers = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{shadow, face});
        int offset = dp(2);
        buttonLayers.setLayerInset(0, offset, dp(10) + offset, 0, dp(10));
        buttonLayers.setLayerInset(1, 0, dp(10), offset, dp(10) + offset);
        widgets.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x3342336b), buttonLayers, null));
        android.animation.StateListAnimator feedback = new android.animation.StateListAnimator();
        android.animation.ObjectAnimator press = android.animation.ObjectAnimator.ofFloat(widgets, "translationY", dp(2));
        press.setDuration(65);
        feedback.addState(new int[]{android.R.attr.state_pressed}, press);
        android.animation.ObjectAnimator release = android.animation.ObjectAnimator.ofFloat(widgets, "translationY", 0f);
        release.setDuration(100);
        feedback.addState(new int[0], release);
        widgets.setStateListAnimator(feedback);
        widgets.setOnClickListener(button -> showWidgetPicker());
        toolbar.addView(widgets, new LinearLayout.LayoutParams(-2, dp(48)));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        return root;
    }

    private static final class PixelToolbarBackground extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint();
        private final int pixel;
        private final int borderWidth;

        PixelToolbarBackground(int pixel, int borderWidth) {
            this.pixel = pixel;
            this.borderWidth = borderWidth;
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            paint.setColor(0xffcfc4ff);
            canvas.drawRect(bounds, paint);
            paint.setColor(0xffc1b2ef);
            int patternStart = bounds.left + bounds.width() * 42 / 100;
            for (int y = bounds.top + 5 * pixel; y < bounds.bottom - 4 * pixel; y += 8 * pixel) {
                for (int x = patternStart; x < bounds.right - 2 * pixel; x += 8 * pixel) {
                    canvas.drawRect(x, y, x + pixel, y + pixel, paint);
                }
            }
            paint.setColor(0xff42336b);
            canvas.drawRect(bounds.left, bounds.bottom - borderWidth, bounds.right, bounds.bottom, paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }

    private String applicationVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException failure) { return ""; }
    }

    private void showWidgetPicker() {
        startActivity(new Intent(this, WidgetManagerActivity.class));
    }

    @Override protected void onDestroy() {
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }
        importDocument = null;
        pendingExport = null;
        if (web != null) {
            web.stopLoading();
            web.removeJavascriptInterface("PasswordBook");
            if (web.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) web.getParent()).removeView(web);
            }
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == CHOOSE && fileCallback != null) {
            Uri selected = result == RESULT_OK && data != null ? data.getData() : null;
            if (selected != null && !"content".equals(selected.getScheme())) selected = null;
            importDocument = selected;
            fileCallback.onReceiveValue(selected == null ? null : new Uri[]{selected});
            fileCallback = null;
        }
        if (request == EXPORT) {
            String snapshot = pendingExport;
            pendingExport = null;
            if (result != RESULT_OK || data == null || data.getData() == null || snapshot == null) return;
            Uri selected = data.getData();
            new Thread(() -> {
                boolean done = false;
                try (OutputStream stream = getContentResolver().openOutputStream(selected, "wt")) {
                    if (stream != null) { stream.write(snapshot.getBytes(StandardCharsets.UTF_8)); done = true; }
                } catch (Exception ignored) { done = false; }
                final boolean saved = done;
                runOnUiThread(() -> Toast.makeText(this, saved ? "导出文件已保存" : "无法保存导出文件", Toast.LENGTH_SHORT).show());
            }).start();
        }
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("(()=>{const d=document.getElementById('sheet');if(!d.open)return false;d.close();return true})()",
            result -> { if (!"true".equals(result)) super.onBackPressed(); });
    }
}
