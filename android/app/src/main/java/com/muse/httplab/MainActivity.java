package com.muse.httplab;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLException;

/**
 * HTTP Lab Tester v1.0 — alat uji manual untuk target milik sendiri /
 * target bounty yang diizinkan.
 *
 * Batasan aman (disengaja):
 * - Satu request manual sekali kirim. Tidak ada brute-force automation,
 *   credential stuffing, scanner, atau flooding.
 * - Web Inspector adalah DevTools-lite di dalam aplikasi ini saja.
 *   Bukan proxy intercept Burp/ZAP dan tidak menyadap aplikasi lain.
 * - Tidak ada root, VPN trick, atau bypass temp-mail.
 */
public class MainActivity extends AppCompatActivity {

    private WebView uiWebView;
    private WebView inspectorWebView;
    private LinearLayout inspectorContainer;
    private TextView inspectorUrlLabel;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<String> consoleLogs = new ArrayList<>();
    private String inspectorCurrentUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(11, 18, 32));

        uiWebView = new WebView(this);
        configureWebView(uiWebView);
        uiWebView.setWebViewClient(new WebViewClient());
        uiWebView.setWebChromeClient(new WebChromeClient());
        uiWebView.addJavascriptInterface(new Bridge(), "AndroidLab");
        root.addView(uiWebView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        inspectorContainer = buildInspectorContainer();
        inspectorContainer.setVisibility(View.GONE);
        root.addView(inspectorContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        uiWebView.loadUrl("file:///android_asset/index.html");
    }

    private void configureWebView(WebView wv) {
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
    }

    private Button barButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(30, 41, 59));
        b.setPadding(24, 12, 24, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(6, 6, 6, 6);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout buildInspectorContainer() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(Color.rgb(11, 18, 32));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.rgb(15, 23, 42));
        bar.addView(barButton("✕ Tutup", v -> hideInspector()));
        bar.addView(barButton("← Back", v -> {
            if (inspectorWebView.canGoBack()) inspectorWebView.goBack();
            else toast("Tidak ada halaman sebelumnya");
        }));
        bar.addView(barButton("↻ Reload", v -> inspectorWebView.reload()));
        container.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        inspectorUrlLabel = new TextView(this);
        inspectorUrlLabel.setTextColor(Color.rgb(148, 163, 184));
        inspectorUrlLabel.setTextSize(12);
        inspectorUrlLabel.setPadding(20, 8, 20, 8);
        inspectorUrlLabel.setSingleLine(true);
        container.addView(inspectorUrlLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        inspectorWebView = new WebView(this);
        configureWebView(inspectorWebView);
        inspectorWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                inspectorCurrentUrl = url;
                inspectorUrlLabel.setText(url);
                pushInspectorEvent("pageFinished", url);
            }
        });
        inspectorWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage msg) {
                String line = "[" + msg.messageLevel() + "] " + msg.message()
                        + " (" + msg.sourceId() + ":" + msg.lineNumber() + ")";
                synchronized (consoleLogs) {
                    consoleLogs.add(line);
                    if (consoleLogs.size() > 200) consoleLogs.remove(0);
                }
                pushInspectorEvent("console", line);
                return true;
            }
        });
        container.addView(inspectorWebView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return container;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void showInspector(String url) {
        inspectorContainer.setVisibility(View.VISIBLE);
        inspectorCurrentUrl = url;
        inspectorUrlLabel.setText(url);
        inspectorWebView.loadUrl(url);
    }

    private void hideInspector() {
        inspectorContainer.setVisibility(View.GONE);
        pushInspectorEvent("closed", inspectorCurrentUrl);
    }

    private void pushInspectorEvent(String type, String data) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            o.put("data", data == null ? "" : data);
            String js = "window.onInspectorEvent && window.onInspectorEvent("
                    + JSONObject.quote(o.toString()) + ")";
            mainHandler.post(() -> uiWebView.evaluateJavascript(js, null));
        } catch (Exception ignored) {
        }
    }

    private void pushResponse(String requestId, JSONObject result) {
        String js = "window.onHttpResponse && window.onHttpResponse("
                + JSONObject.quote(requestId) + "," + JSONObject.quote(result.toString()) + ")";
        mainHandler.post(() -> uiWebView.evaluateJavascript(js, null));
    }

    @Override
    public void onBackPressed() {
        if (inspectorContainer.getVisibility() == View.VISIBLE) {
            if (inspectorWebView.canGoBack()) inspectorWebView.goBack();
            else hideInspector();
        } else if (uiWebView.canGoBack()) {
            uiWebView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    public class Bridge {

        @JavascriptInterface
        public void copyText(String text) {
            mainHandler.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("HTTP Lab Tester", text));
                toast("Disalin ke clipboard ✓");
            });
        }

        @JavascriptInterface
        public void showToast(String msg) {
            mainHandler.post(() -> toast(msg));
        }

        /**
         * Kirim SATU request manual. Payload JSON:
         * {id, method, url, headers:"Key: Value\n...", body:"..."}
         * Hasil dikirim balik lewat window.onHttpResponse(id, jsonString).
         */
        @JavascriptInterface
        public void sendRequest(String payloadJson) {
            executor.execute(() -> {
                String id = "";
                JSONObject out = new JSONObject();
                long start = System.currentTimeMillis();
                try {
                    JSONObject p = new JSONObject(payloadJson);
                    id = p.optString("id", "");
                    String method = p.optString("method", "GET").toUpperCase();
                    String urlStr = p.optString("url", "").trim();
                    String headersText = p.optString("headers", "");
                    String body = p.optString("body", "");

                    if (urlStr.isEmpty()) throw new IllegalArgumentException("URL kosong. Isi URL target lab/izin kamu dulu.");
                    if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
                        urlStr = "https://" + urlStr;
                    }
                    URL url = new URL(urlStr);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(method);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("User-Agent", "HTTP-Lab-Tester/1.0 (manual authorized testing)");
                    conn.setRequestProperty("Accept", "*/*");

                    boolean hasContentType = false;
                    if (headersText != null) {
                        for (String line : headersText.split("\n")) {
                            String t = line.trim();
                            if (t.isEmpty()) continue;
                            int idx = t.indexOf(':');
                            if (idx <= 0) {
                                throw new IllegalArgumentException(
                                        "Header tidak valid: \"" + t + "\". Formatnya Key: Value per baris.");
                            }
                            String k = t.substring(0, idx).trim();
                            String v = t.substring(idx + 1).trim();
                            if (k.equalsIgnoreCase("Content-Type")) hasContentType = true;
                            conn.setRequestProperty(k, v);
                        }
                    }

                    boolean sendsBody = method.equals("POST") || method.equals("PUT")
                            || method.equals("PATCH") || method.equals("DELETE");
                    if (sendsBody && body != null && !body.isEmpty()) {
                        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                        if (!hasContentType) {
                            String trimmed = body.trim();
                            conn.setRequestProperty("Content-Type",
                                    (trimmed.startsWith("{") || trimmed.startsWith("["))
                                            ? "application/json; charset=utf-8"
                                            : "text/plain; charset=utf-8");
                        }
                        conn.setDoOutput(true);
                        conn.setFixedLengthStreamingMode(bytes.length);
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(bytes);
                        }
                    }

                    int status = conn.getResponseCode();
                    String statusText = conn.getResponseMessage();
                    long elapsed = System.currentTimeMillis() - start;

                    StringBuilder headerSb = new StringBuilder();
                    JSONArray setCookies = new JSONArray();
                    for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                        String key = e.getKey();
                        for (String val : e.getValue()) {
                            if (key == null) {
                                headerSb.append(val).append("\n");
                            } else {
                                headerSb.append(key).append(": ").append(val).append("\n");
                                if (key.equalsIgnoreCase("Set-Cookie")) setCookies.put(val);
                            }
                        }
                    }

                    InputStream in = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
                    String respBody = "";
                    int size = 0;
                    if (in != null && !method.equals("HEAD")) {
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(
                                new InputStreamReader(in, StandardCharsets.UTF_8))) {
                            char[] buf = new char[8192];
                            int n;
                            while ((n = br.read(buf)) != -1) {
                                size += n;
                                if (sb.length() < 2_000_000) sb.append(buf, 0, n);
                                if (size > 5_000_000) break;
                            }
                        }
                        respBody = sb.toString();
                        if (size > 2_000_000) respBody += "\n\n[body dipotong di tampilan, total ±" + size + " karakter]";
                    }
                    conn.disconnect();

                    out.put("ok", true);
                    out.put("status", status);
                    out.put("statusText", statusText == null ? "" : statusText);
                    out.put("timeMs", elapsed);
                    out.put("size", size);
                    out.put("finalUrl", urlStr);
                    out.put("headers", headerSb.toString().trim());
                    out.put("setCookies", setCookies);
                    out.put("body", respBody);
                } catch (Exception e) {
                    long elapsed = System.currentTimeMillis() - start;
                    try {
                        out.put("ok", false);
                        out.put("timeMs", elapsed);
                        out.put("error", friendlyError(e));
                        out.put("errorDetail", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                pushResponse(id, out);
            });
        }

        private String friendlyError(Exception e) {
            if (e instanceof IllegalArgumentException) return e.getMessage();
            if (e instanceof MalformedURLException) return "URL tidak valid. Periksa formatnya, contoh https://example.com/path";
            if (e instanceof UnknownHostException) return "DNS gagal: host tidak ditemukan. Periksa nama domain dan koneksi internet.";
            if (e instanceof SocketTimeoutException) return "Timeout: server tidak menjawab dalam batas waktu. Coba lagi atau periksa target lab kamu.";
            if (e instanceof ConnectException) return "Koneksi ditolak/gagal tersambung ke server. Periksa port, firewall, dan apakah layanan lab berjalan.";
            if (e instanceof SSLException) return "Error SSL/TLS: sertifikat atau handshake gagal. Periksa https dan sertifikat target lab kamu.";
            return "Request gagal: " + String.valueOf(e.getMessage());
        }

        @JavascriptInterface
        public void openInspector(String url) {
            mainHandler.post(() -> {
                String u = url == null ? "" : url.trim();
                if (u.isEmpty()) { toast("Isi URL dulu"); return; }
                if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                synchronized (consoleLogs) { consoleLogs.clear(); }
                showInspector(u);
            });
        }

        @JavascriptInterface
        public void closeInspector() {
            mainHandler.post(MainActivity.this::hideInspector);
        }

        @JavascriptInterface
        public String getInspectorUrl() {
            return inspectorCurrentUrl;
        }

        @JavascriptInterface
        public String getCookies(String url) {
            try {
                String c = CookieManager.getInstance().getCookie(url);
                return c == null ? "" : c;
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public String getConsoleLogs() {
            synchronized (consoleLogs) {
                JSONArray arr = new JSONArray();
                for (String line : consoleLogs) arr.put(line);
                return arr.toString();
            }
        }

        @JavascriptInterface
        public void clearConsoleLogs() {
            synchronized (consoleLogs) { consoleLogs.clear(); }
        }

        /** Ambil source halaman inspector, kirim ke UI lewat onInspectorEvent. */
        @JavascriptInterface
        public void fetchViewSource() {
            mainHandler.post(() -> inspectorWebView.evaluateJavascript(
                    "(function(){return document.documentElement.outerHTML;})()",
                    value -> {
                        String html = decodeJsString(value);
                        hideInspector();
                        pushInspectorEvent("source", html);
                    }));
        }

        /** Jalankan JS di halaman inspector (halaman milik/izin sendiri). */
        @JavascriptInterface
        public void evalInInspector(String code) {
            mainHandler.post(() -> {
                String wrapped = "(function(){try{var r=eval(" + JSONObject.quote(code)
                        + ");return String(r);}catch(e){return 'Error: '+e.message;}})()";
                inspectorWebView.evaluateJavascript(wrapped, value -> {
                    hideInspector();
                    pushInspectorEvent("evalResult", decodeJsString(value));
                });
            });
        }

        private String decodeJsString(String value) {
            if (value == null || value.equals("null")) return "";
            try {
                return new JSONArray("[" + value + "]").getString(0);
            } catch (Exception e) {
                return value;
            }
        }
    }
}
