package com.alrawda.sales;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int STORAGE_PERMISSION_REQUEST = 1002;
    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // طلب إذن التخزين لأندرويد 9 وأقل
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                STORAGE_PERMISSION_REQUEST);
        }

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return openExternal(request.getUrl().toString());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return openExternal(url);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView,
                                           ValueCallback<Uri[]> callback,
                                           FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Intent intent = params.createIntent();
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this,
                        "تعذر فتح منتقي الملفات", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private boolean openExternal(String url) {
        if (url == null) return false;
        if (url.startsWith("file://")) return false;

        try {
            Intent intent;
            if (url.contains("wa.me") || url.contains("whatsapp")) {
                String text = Uri.parse(url).getQueryParameter("text");
                intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.setPackage("com.whatsapp");
                intent.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
            } else if (url.startsWith("intent://")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            startActivity(intent);
        } catch (Exception e) {
            try {
                String text = Uri.parse(url).getQueryParameter("text");
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, text == null ? url : text);
                startActivity(Intent.createChooser(share, "مشاركة"));
            } catch (Exception ignored) {
                Toast.makeText(this, "مش قادر أفتح الواتساب",
                    Toast.LENGTH_LONG).show();
            }
        }
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST) {
            if (filePathCallback == null) return;
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    private String detectMimeType(String name) {
        String lower = name == null ? "" : name.toLowerCase();
        if (lower.endsWith(".csv")) return "text/csv";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".xls")) return "application/vnd.ms-excel";
        return "*/*";
    }

    public class Bridge {

        @JavascriptInterface
        public void shareText(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("text/plain");
                        intent.setPackage("com.whatsapp");
                        intent.putExtra(Intent.EXTRA_TEXT, text);
                        startActivity(intent);
                    } catch (Exception e) {
                        Intent share = new Intent(Intent.ACTION_SEND);
                        share.setType("text/plain");
                        share.putExtra(Intent.EXTRA_TEXT, text);
                        startActivity(Intent.createChooser(share, "مشاركة"));
                    }
                }
            });
        }

        // النسخة الاحتياطية تتحفظ في التنزيلات/الروضة، والتقارير تتشارك
        @JavascriptInterface
        public void saveFile(final String name, final String content) {
            if (name == null || !name.toLowerCase().endsWith(".json")) {
                shareFile(name, content);
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String payload = content == null ? "" : content;
                        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ContentResolver resolver = getContentResolver();
                            Uri collection =
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI;

                            // مسح أي ملف قديم بنفس الاسم في مجلد الروضة
                            try {
                                resolver.delete(collection,
                                    MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                                    MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                                    new String[]{name, "%الروضة%"});
                            } catch (Exception ignored) {}

                            ContentValues values = new ContentValues();
                            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                            values.put(MediaStore.MediaColumns.MIME_TYPE,
                                detectMimeType(name));
                            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                                Environment.DIRECTORY_DOWNLOADS + "/الروضة");

                            Uri uri = resolver.insert(collection, values);
                            if (uri == null) throw new Exception("insert failed");
                            OutputStream out = resolver.openOutputStream(uri);
                            if (out == null) throw new Exception("open failed");
                            out.write(bytes);
                            out.close();
                        } else {
                            File dir = new File(
                                Environment.getExternalStoragePublicDirectory(
                                    Environment.DIRECTORY_DOWNLOADS), "الروضة");
                            if (!dir.exists()) dir.mkdirs();
                            File file = new File(dir, name);
                            FileOutputStream out = new FileOutputStream(file);
                            out.write(bytes);
                            out.close();
                        }

                        // النسخة التلقائية من غير رسالة كل مرة
                        if (!name.contains("التلقائية")) {
                            Toast.makeText(MainActivity.this,
                                "اتحفظت في التنزيلات/الروضة: " + name,
                                Toast.LENGTH_SHORT).show();
                        }
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this,
                            "الحفظ فشل: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        @JavascriptInterface
        public void shareFile(final String name, final String content) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        File dir = new File(getCacheDir(), "reports");
                        if (!dir.exists()) dir.mkdirs();
                        File[] old = dir.listFiles();
                        if (old != null) {
                            for (File f : old) f.delete();
                        }
                        File file = new File(dir, name);
                        String payload = content == null ? "" : content;
                        if (!payload.startsWith("\ufeff") &&
                            (name.endsWith(".xls") || name.endsWith(".csv"))) {
                            payload = "\ufeff" + payload;
                        }
                        OutputStreamWriter w = new OutputStreamWriter(
                            new FileOutputStream(file), StandardCharsets.UTF_8);
                        w.write(payload);
                        w.close();

                        Uri uri = FileProvider.getUriForFile(
                            MainActivity.this,
                            getPackageName() + ".fileprovider", file);
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType(detectMimeType(name));
                        send.putExtra(Intent.EXTRA_STREAM, uri);
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send, "مشاركة التقرير"));
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this,
                            "مشكلة في المشاركة: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                    }
                }
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
