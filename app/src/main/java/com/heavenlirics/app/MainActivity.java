package com.heavenlirics.app;

import android.app.Activity;
import android.app.Presentation;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Heaven Lírics — tela de controle num WebView.
 * Quando há uma segunda tela (HDMI / USB-C / tela sem fio), a projeção abre nela
 * como Presentation: o público vê só o telão, e o operador vê o painel no tablet.
 */
public class MainActivity extends Activity {

    static final String HOST = "heaven.local";
    static final String BASE = "https://" + HOST + "/";
    private static final int PICK = 41;

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private DisplayManager dm;
    private OutPresentation pres;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile String lastState = null;
    private volatile String pendingJson = null;
    private volatile boolean screenOn = false;
    private boolean pageReady = false;
    private long lastBack = 0;
    private int incomingSeq = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final android.content.SharedPreferences prefs = getSharedPreferences("hl", MODE_PRIVATE);
        if (prefs.getBoolean("receiver", false)) {
            startActivity(new Intent(this, ReceiverActivity.class));
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(18, 21, 43));
        setup(web);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebChromeClient(chrome);
        setContentView(web);
        web.loadUrl(BASE + "index.html");
        dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        // a projeção continua no telão mesmo quando outra tela (ex.: escolher arquivo) abre por cima
        dm.registerDisplayListener(listener, ui);
        handleIntent(getIntent());
        askIfTv(prefs);
    }

    private final WebChromeClient chrome = new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(Intent.createChooser(i, "Importar para o Heaven Lírics"), PICK);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
    };

    private void askIfTv(final android.content.SharedPreferences prefs) {
        // projetor / TV (sem tela de toque): pergunta uma vez se este aparelho é o telão
        if (!prefs.getBoolean("asked", false) && looksLikeTv()) {
            prefs.edit().putBoolean("asked", true).apply();
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Este aparelho é o telão?")
                    .setMessage("Parece um projetor ou TV. No modo telão ele acha o tablet na rede Wi‑Fi sozinho e mostra só a projeção.")
                    .setPositiveButton("Sim, é o telão", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) { becomeReceiver(); }
                    })
                    .setNegativeButton("Não, é o painel", null)
                    .show();
        }
    }

    private boolean looksLikeTv() {
        android.app.UiModeManager um = (android.app.UiModeManager) getSystemService(Context.UI_MODE_SERVICE);
        boolean tv = um != null && um.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        boolean touch = getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN);
        return tv || !touch;
    }

    void becomeReceiver() {
        getSharedPreferences("hl", MODE_PRIVATE).edit().putBoolean("receiver", true).apply();
        startActivity(new Intent(this, ReceiverActivity.class));
        finish();
    }

    /** Configura um WebView e serve os arquivos do app em https://heaven.local/ */
    void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        final Context ctx = this;
        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return serve(ctx, req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {
                }
                return true;
            }

            // pouca memória: o Android fecha a página; recarrega em vez de fechar o app
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                if (view == web) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            try { ((android.view.ViewGroup) web.getParent()).removeView(web); web.destroy(); } catch (Exception ignored) { }
                            pageReady = false;
                            web = new WebView(MainActivity.this);
                            web.setBackgroundColor(Color.rgb(18, 21, 43));
                            setup(web);
                            web.addJavascriptInterface(new Bridge(), "Native");
                            web.setWebChromeClient(chrome);
                            setContentView(web);
                            web.loadUrl(BASE + "index.html");
                        }
                    });
                } else if (pres != null) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            if (pres != null) { pres.dismiss(); pres = null; }
                            updatePresentation();
                        }
                    });
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (view == web) {
                    pageReady = true;
                    notifyScreen();
                }
            }
        });
    }

    static WebResourceResponse serve(Context c, Uri u) {
        if (u == null || !HOST.equals(u.getHost())) return null;
        String path = u.getPath();
        if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", "no-cache");
        h.put("Access-Control-Allow-Origin", "*");
        try {
            InputStream in;
            if (path.startsWith("/incoming/")) {
                File f = new File(new File(c.getCacheDir(), "incoming"), new File(path.substring(10)).getName());
                in = new FileInputStream(f);
            } else {
                if (path.contains("..")) throw new IOException("bad path");
                in = c.getAssets().open("www" + path);
            }
            return new WebResourceResponse(mime(path), "UTF-8", 200, "OK", h, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", h,
                    new ByteArrayInputStream(new byte[0]));
        }
    }

    static String mime(String p) {
        String l = p.toLowerCase();
        if (l.endsWith(".html")) return "text/html";
        if (l.endsWith(".js")) return "text/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".svg")) return "image/svg+xml";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    // ---------------- segunda tela (HDMI) ----------------

    private final DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {
            // HDMI conectado: o usuário volta a projetar separado, e o app avisa qual tela achou
            mirror = false;
            updatePresentation();
            if (screenOn) announce = true;
            notifyScreen();
        }
        @Override public void onDisplayRemoved(int id) { updatePresentation(); }
        @Override public void onDisplayChanged(int id) { if (pres != null && pres.getDisplay().getDisplayId() == id) notifyScreen(); }
    };

    private LocalServer net;
    private volatile boolean mirror = false;   // usuário preferiu espelhar a tela
    private volatile int wanted = -1;          // tela escolhida à mão (-1 = automático)
    private boolean announce = false;

    /** Telas além da do tablet: primeiro as marcadas para apresentação (HDMI, sem fio), depois qualquer outra. */
    private List<Display> externalDisplays() {
        List<Display> out = new ArrayList<>();
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) out.add(d);
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() == Display.DEFAULT_DISPLAY) continue;
            boolean have = false;
            for (Display x : out) if (x.getDisplayId() == d.getDisplayId()) have = true;
            if (!have && d.isValid()) out.add(d);
        }
        return out;
    }

    private void updatePresentation() {
        List<Display> ds = externalDisplays();
        Display d = null;
        if (!mirror) {
            for (Display x : ds) if (x.getDisplayId() == wanted) d = x;
            if (d == null && !ds.isEmpty()) d = ds.get(0);
        }
        if (pres != null && (d == null || pres.getDisplay().getDisplayId() != d.getDisplayId())) {
            pres.dismiss();
            pres = null;
        }
        if (pres == null && d != null) {
            pres = new OutPresentation(this, d);
            try {
                pres.show();
            } catch (Exception e) {
                pres = null;
            }
        }
        boolean on = pres != null;
        if (on != screenOn) {
            screenOn = on;
            Toast.makeText(this, on ? "Telão conectado: a projeção vai só para ele" : (mirror ? "Espelhando a tela" : "Telão desconectado"),
                    Toast.LENGTH_SHORT).show();
        }
        notifyScreen();
    }

    private static JSONObject info(Display d) {
        JSONObject o = new JSONObject();
        try {
            Display.Mode m = d.getMode();
            o.put("id", d.getDisplayId());
            o.put("name", d.getName());
            o.put("w", m.getPhysicalWidth());
            o.put("h", m.getPhysicalHeight());
            o.put("hz", Math.round(m.getRefreshRate()));
            o.put("pres", (d.getFlags() & Display.FLAG_PRESENTATION) != 0);
        } catch (Exception ignored) {
        }
        return o;
    }

    private String screensJson() {
        JSONArray a = new JSONArray();
        for (Display d : externalDisplays()) {
            JSONObject o = info(d);
            try { o.put("active", pres != null && pres.getDisplay().getDisplayId() == d.getDisplayId()); } catch (Exception ignored) { }
            a.put(o);
        }
        return a.toString();
    }

    private void notifyScreen() {
        if (!pageReady) return;
        String cur = pres != null ? info(pres.getDisplay()).toString() : "null";
        int count = externalDisplays().size();
        web.evaluateJavascript("window.hlScreen&&hlScreen(" + screenOn + "," + cur + "," + count + "," + mirror + ")", null);
        if (announce && pres != null) {
            announce = false;
            web.evaluateJavascript("window.hlScreenFound&&hlScreenFound(" + cur + ")", null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePresentation();
    }

    class OutPresentation extends Presentation {
        WebView w;

        OutPresentation(Context ctx, Display d) {
            super(ctx, d);
        }

        @Override
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            w = new WebView(getContext());
            w.setBackgroundColor(Color.BLACK);
            setup(w);
            w.addJavascriptInterface(new OutBridge(), "Native");
            setContentView(w);
            w.loadUrl(BASE + "output.html");
        }

        void send(String json) {
            if (w != null) w.evaluateJavascript("window.show&&show(" + json + ")", null);
        }
    }

    class Bridge {
        @JavascriptInterface
        public void present(final String json) {
            lastState = json;
            LocalServer n = net;
            if (n != null && n.isRunning()) n.setState(json);
            ui.post(new Runnable() {
                @Override public void run() {
                    if (pres != null) pres.send(json);
                }
            });
        }

        @JavascriptInterface
        public boolean hasScreen() {
            return screenOn;
        }

        // ---------- conexão pela rede Wi‑Fi ----------
        @JavascriptInterface
        public String netStart() {
            try {
                if (net == null) net = new LocalServer(MainActivity.this, new LocalServer.Commands() {
                    @Override public void command(final String a, final int i) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                web.evaluateJavascript("window.hlRemote&&hlRemote(" + JSONObject.quote(a) + "," + i + ")", null);
                            }
                        });
                    }
                }, android.os.Build.MODEL);
                net.start();
                if (lastState != null) net.setState(lastState);
                return netInfo();
            } catch (Exception e) {
                return "{\"on\":false,\"erro\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
            }
        }

        @JavascriptInterface
        public void becomeScreen() {
            ui.post(new Runnable() {
                @Override public void run() { becomeReceiver(); }
            });
        }

        @JavascriptInterface
        public void netStop() {
            if (net != null) net.stop();
        }

        @JavascriptInterface
        public String netInfo() {
            JSONObject o = new JSONObject();
            try {
                boolean on = net != null && net.isRunning();
                o.put("on", on);
                o.put("port", LocalServer.PORT);
                if (net != null) o.put("code", net.code);
                JSONArray a = new JSONArray();
                for (String ip : LocalServer.addresses()) a.put(ip);
                o.put("ips", a);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void netStatus(String json) {
            if (net != null) net.setStatus(json);
        }

        @JavascriptInterface
        public boolean netHasMedia(String id) {
            return net != null && net.hasMedia(id);
        }

        @JavascriptInterface
        public void netMediaBegin(String id, String mime) {
            try { if (net != null) net.mediaBegin(id, mime); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void netMediaChunk(String id, String b64) {
            try { if (net != null) net.mediaChunk(id, b64); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void netMediaEnd(String id) {
            try { if (net != null) net.mediaEnd(id); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String screens() {
            return screensJson();
        }

        /** id >= 0: projetar nessa tela; -1: automático; -2: só espelhar (sem telão separado) */
        @JavascriptInterface
        public void useScreen(final int id) {
            ui.post(new Runnable() {
                @Override public void run() {
                    mirror = id == -2;
                    wanted = id >= 0 ? id : -1;
                    updatePresentation();
                }
            });
        }

        @JavascriptInterface
        public String pending() {
            String p = pendingJson;
            pendingJson = null;
            return p == null ? "[]" : p;
        }

        /** Busca de letras: só acessa o LRCLIB (banco aberto de letras). */
        @JavascriptInterface
        public void httpGet(final String url, final String id) {
            new Thread(new Runnable() {
                @Override public void run() {
                    int status = 0;
                    String body;
                    try {
                        Uri u = Uri.parse(url);
                        if (!"https".equals(u.getScheme()) || !"lrclib.net".equals(u.getHost()))
                            throw new IOException("Endereço não permitido");
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        c.setConnectTimeout(12000);
                        c.setReadTimeout(15000);
                        c.setRequestProperty("User-Agent", "HeavenLirics/1.0 (app de projecao para igrejas)");
                        c.setRequestProperty("Accept", "application/json");
                        status = c.getResponseCode();
                        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        if (in != null) {
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                            in.close();
                        }
                        body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                        c.disconnect();
                    } catch (Exception e) {
                        body = e.getMessage() == null ? "Sem conexão" : e.getMessage();
                    }
                    final String js = "window.hlHttp&&hlHttp(" + JSONObject.quote(id) + "," + status + "," + JSONObject.quote(body) + ")";
                    ui.post(new Runnable() {
                        @Override public void run() { web.evaluateJavascript(js, null); }
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public void immersive(final boolean on) {
            ui.post(new Runnable() {
                @Override public void run() { telaCheia(on); }
            });
        }
    }

    class OutBridge {
        @JavascriptInterface
        public String state() {
            String s = lastState;
            return s == null ? "" : s;
        }
    }

    @SuppressWarnings("deprecation")
    void telaCheia(boolean on) {
        View d = getWindow().getDecorView();
        if (on) {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    // ---------------- arquivos ----------------

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || fileCb == null) return;
        Uri[] out = null;
        if (res == RESULT_OK && data != null) {
            ClipData cd = data.getClipData();
            if (cd != null && cd.getItemCount() > 0) {
                out = new Uri[cd.getItemCount()];
                for (int i = 0; i < cd.getItemCount(); i++) out[i] = cd.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                out = new Uri[]{data.getData()};
            }
        }
        fileCb.onReceiveValue(out);
        fileCb = null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    /** Arquivos abertos com "Abrir com" ou compartilhados (WhatsApp, Arquivos, Drive...). */
    @SuppressWarnings("deprecation")
    private void handleIntent(Intent it) {
        if (it == null) return;
        final List<Uri> uris = new ArrayList<>();
        String a = it.getAction();
        if (Intent.ACTION_VIEW.equals(a) && it.getData() != null) {
            uris.add(it.getData());
        } else if (Intent.ACTION_SEND.equals(a)) {
            Uri u = it.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(a)) {
            ArrayList<Uri> l = it.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        }
        if (uris.isEmpty()) return;
        Toast.makeText(this, "Recebendo arquivos…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final JSONArray arr = new JSONArray();
                File dir = new File(getCacheDir(), "incoming");
                dir.mkdirs();
                for (Uri u : uris) {
                    try {
                        String name = displayName(u);
                        String safe = (++incomingSeq) + "_" + name.replaceAll("[^A-Za-z0-9._-]", "_");
                        File f = new File(dir, safe);
                        try (InputStream in = getContentResolver().openInputStream(u);
                             OutputStream os = new FileOutputStream(f)) {
                            if (in == null) continue;
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                        }
                        JSONObject o = new JSONObject();
                        o.put("name", name);
                        o.put("url", BASE + "incoming/" + Uri.encode(safe));
                        arr.put(o);
                    } catch (Exception ignored) {
                    }
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (pageReady) web.evaluateJavascript("window.hlIncoming&&hlIncoming(" + arr + ")", null);
                        else pendingJson = arr.toString();
                    }
                });
            }
        }).start();
    }

    private String displayName(Uri u) {
        String name = null;
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null) name = u.getLastPathSegment();
        return name == null ? "arquivo" : name;
    }

    // ---------------- voltar ----------------

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.hlBack?hlBack():false", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if ("true".equals(v)) return;
                long now = System.currentTimeMillis();
                if (now - lastBack < 2000) {
                    finish();
                } else {
                    lastBack = now;
                    Toast.makeText(MainActivity.this, "Toque em voltar de novo para sair", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    @Override
    protected void onDestroy() {
        dm.unregisterDisplayListener(listener);
        if (net != null) net.stop();
        if (pres != null) pres.dismiss();
        web.destroy();
        super.onDestroy();
    }
}
