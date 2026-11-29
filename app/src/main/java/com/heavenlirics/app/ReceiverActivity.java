package com.heavenlirics.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Modo telão: roda no projetor (ex.: HY300) ou numa TV com Android.
 * Procura o tablet na rede pelo aviso UDP, conecta e mostra só a projeção em tela cheia.
 */
public class ReceiverActivity extends Activity {

    private WebView w;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean scanning = false;
    private DatagramSocket sock;
    private WifiManager.MulticastLock mlock;
    private SharedPreferences prefs;
    private boolean onScreen = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("hl", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w = makeWebView();
        setContentView(w);
        hideBars();
        showMenu(null);
    }

    private WebView makeWebView() {
        WebView w = new WebView(this);
        w.setBackgroundColor(Color.BLACK);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setAllowFileAccess(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        w.addJavascriptInterface(new Bridge(), "HLReceiver");
        final Context ctx = this;
        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return MainActivity.serve(ctx, req.getUrl());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame() && onScreen) showMenu("Não consegui abrir o telão no tablet.");
            }

            // pouca memória: o Android fecha a página; em vez de o app fechar junto, refaz e reconecta
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                rebuild();
                return true;
            }
        });
        return w;
    }

    private void rebuild() {
        final boolean was = onScreen;
        try { if (w != null) { ((android.view.ViewGroup) w.getParent()).removeView(w); w.destroy(); } } catch (Exception ignored) { }
        w = makeWebView();
        setContentView(w);
        hideBars();
        String ip = prefs.getString("lastIp", "");
        if (was && !ip.isEmpty()) connect(ip, prefs.getInt("lastPort", LocalServer.PORT));
        else showMenu("Memória cheia: o telão foi reiniciado.");
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (w != null && level >= TRIM_MEMORY_RUNNING_LOW) w.clearCache(false);
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        w.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void showMenu(String msg) {
        onScreen = false;
        String q = msg == null ? "" : "?msg=" + Uri.encode(msg);
        w.loadUrl(MainActivity.BASE + "receiver.html" + q);
        startScan();
    }

    private void connect(String ip, int port) {
        stopScan();
        prefs.edit().putString("lastIp", ip).putInt("lastPort", port).apply();
        onScreen = true;
        w.loadUrl("http://" + ip + ":" + port + "/tela");
        hideBars();
    }

    private void startScan() {
        if (scanning) return;
        scanning = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    if (wm != null) {
                        mlock = wm.createMulticastLock("heavenlirics");
                        mlock.setReferenceCounted(false);
                        mlock.acquire();
                    }
                    sock = new DatagramSocket(null);
                    sock.setReuseAddress(true);
                    sock.setBroadcast(true);
                    sock.bind(new InetSocketAddress(LocalServer.BEACON_PORT));
                    sock.setSoTimeout(1000);
                    byte[] buf = new byte[512];
                    while (scanning) {
                        try {
                            DatagramPacket p = new DatagramPacket(buf, buf.length);
                            sock.receive(p);
                            String m = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                            String[] parts = m.split("\\|");
                            if (parts.length >= 3 && "HEAVENLIRICS".equals(parts[0])) {
                                final String ip = p.getAddress().getHostAddress();
                                final int port = Integer.parseInt(parts[2]);
                                final String name = parts.length > 3 ? parts[3] : "Tablet";
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        if (!onScreen) w.evaluateJavascript("window.hlFound&&hlFound(" + JSONObject.quote(ip) + "," + port + "," + JSONObject.quote(name) + ")", null);
                                    }
                                });
                            }
                        } catch (java.net.SocketTimeoutException ignored) {
                        }
                    }
                } catch (Exception e) {
                    final String msg = e.getMessage();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            w.evaluateJavascript("window.hlScanError&&hlScanError(" + JSONObject.quote(String.valueOf(msg)) + ")", null);
                        }
                    });
                } finally {
                    if (sock != null) sock.close();
                    if (mlock != null && mlock.isHeld()) mlock.release();
                    scanning = false;
                }
            }
        }).start();
    }

    private void stopScan() {
        scanning = false;
        DatagramSocket s = sock;
        if (s != null) s.close();
    }

    class Bridge {
        @JavascriptInterface
        public void connect(final String ip, final int port) {
            ui.post(new Runnable() {
                @Override public void run() { ReceiverActivity.this.connect(ip, port <= 0 ? LocalServer.PORT : port); }
            });
        }

        @JavascriptInterface
        public void lost() {
            ui.post(new Runnable() {
                @Override public void run() { if (onScreen) showMenu("A conexão com o tablet caiu. Procurando de novo…"); }
            });
        }

        @JavascriptInterface
        public boolean isTelao() {
            return getResources().getBoolean(R.bool.is_telao);
        }

        @JavascriptInterface
        public String lastIp() {
            return prefs.getString("lastIp", "");
        }

        @JavascriptInterface
        public void usePanel() {
            ui.post(new Runnable() {
                @Override public void run() {
                    if (getResources().getBoolean(R.bool.is_telao)) {
                        Toast.makeText(ReceiverActivity.this, "Esta é a versão só para o telão. No tablet use o app completo.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs.edit().putBoolean("receiver", false).apply();
                    stopScan();
                    startActivity(new Intent(ReceiverActivity.this, MainActivity.class));
                    finish();
                }
            });
        }

        /** Permissão para abrir sozinho quando o projetor ligar (Android 10+ exige "sobrepor a outros apps"). */
        @JavascriptInterface
        public boolean canAutoStart() {
            return Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ReceiverActivity.this);
        }

        @JavascriptInterface
        public void askAutoStart() {
            ui.post(new Runnable() {
                @Override public void run() {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        Toast.makeText(ReceiverActivity.this, "Este aparelho não tem essa opção nas configurações", Toast.LENGTH_LONG).show();
                    }
                }
            });
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (onScreen) showMenu(null);
        else super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideBars();
        if (!onScreen) {
            startScan();
            w.evaluateJavascript("window.hlResume&&hlResume()", null);
        }
    }

    @Override
    protected void onDestroy() {
        stopScan();
        w.destroy();
        super.onDestroy();
    }
}
