package com.heavenlirics.app;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Servidor simples na rede Wi‑Fi local.
 *  /tela       — o telão num navegador (notebook ou Smart TV ligados ao projetor)
 *  /controle   — controle remoto pelo celular (precisa do código)
 * Só responde a aparelhos na mesma rede; nada vai para a internet.
 */
public class LocalServer {

    public interface Commands {
        void command(String action, int index);
    }

    public static final int PORT = 8686;
    public static final int BEACON_PORT = 8687;
    private final String name;

    private final Context ctx;
    private final Commands cmds;
    private final File mediaDir;
    private ServerSocket server;
    private volatile boolean running = false;
    public final String code;

    private final Object lock = new Object();
    private volatile long version = 0;
    private volatile String state = "null";
    private volatile String status = "{}";
    private final Map<String, String> mediaType = Collections.synchronizedMap(new HashMap<String, String>());
    private final Map<String, OutputStream> uploading = Collections.synchronizedMap(new HashMap<String, OutputStream>());

    public LocalServer(Context ctx, Commands cmds, String name) {
        this.ctx = ctx;
        this.name = name == null ? "Tablet" : name.replaceAll("[|\\r\\n]", " ");
        this.cmds = cmds;
        this.mediaDir = new File(ctx.getCacheDir(), "rede");
        mediaDir.mkdirs();
        this.code = String.format("%04d", new Random().nextInt(10000));
    }

    public boolean isRunning() { return running; }

    public synchronized void start() throws IOException {
        if (running) return;
        server = new ServerSocket(PORT);
        server.setReuseAddress(true);
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (running) {
                    try {
                        final Socket s = server.accept();
                        new Thread(new Runnable() {
                            @Override public void run() { handle(s); }
                        }).start();
                    } catch (IOException e) {
                        if (!running) break;
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        // aviso na rede a cada 2 s: o projetor (modo telão) acha o tablet sozinho
        Thread b = new Thread(new Runnable() {
            @Override public void run() {
                byte[] msg = ("HEAVENLIRICS|1|" + PORT + "|" + name).getBytes(StandardCharsets.UTF_8);
                try (DatagramSocket ds = new DatagramSocket()) {
                    ds.setBroadcast(true);
                    while (running) {
                        for (InetAddress to : broadcasts()) {
                            try { ds.send(new DatagramPacket(msg, msg.length, to, BEACON_PORT)); } catch (IOException ignored) { }
                        }
                        try { Thread.sleep(2000); } catch (InterruptedException e) { break; }
                    }
                } catch (IOException ignored) { }
            }
        });
        b.setDaemon(true);
        b.start();
    }

    static List<InetAddress> broadcasts() {
        List<InetAddress> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress bc = ia.getBroadcast();
                    if (bc != null && !out.contains(bc)) out.add(bc);
                }
            }
            out.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) { }
        return out;
    }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        server = null;
        synchronized (lock) { lock.notifyAll(); }
    }

    public void setState(String json) {
        synchronized (lock) {
            state = json == null ? "null" : json;
            version++;
            lock.notifyAll();
        }
    }

    public void setStatus(String json) { status = json == null ? "{}" : json; }

    // ---- mídia enviada pelo app em pedaços (base64) ----
    public boolean hasMedia(String id) { return new File(mediaDir, safe(id)).exists() && !uploading.containsKey(id); }

    public void mediaBegin(String id, String mime) throws IOException {
        File f = new File(mediaDir, safe(id) + ".part");
        uploading.put(id, new FileOutputStream(f));
        mediaType.put(id, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
    }

    public void mediaChunk(String id, String b64) throws IOException {
        OutputStream os = uploading.get(id);
        if (os != null) os.write(android.util.Base64.decode(b64, android.util.Base64.DEFAULT));
    }

    public void mediaEnd(String id) throws IOException {
        OutputStream os = uploading.remove(id);
        if (os != null) os.close();
        File part = new File(mediaDir, safe(id) + ".part");
        File f = new File(mediaDir, safe(id));
        if (part.exists()) part.renameTo(f);
    }

    static String safe(String id) { return id.replaceAll("[^A-Za-z0-9_-]", "_"); }

    public static List<String> addresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) out.add(a.getHostAddress());
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    // ---------------- HTTP ----------------

    private void handle(Socket s) {
        try {
            s.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String line = readLine(in);
            if (line == null) { s.close(); return; }
            String[] p = line.split(" ");
            String method = p.length > 0 ? p[0] : "GET";
            String target = p.length > 1 ? p[1] : "/";
            Map<String, String> h = new HashMap<>();
            String l;
            while ((l = readLine(in)) != null && !l.isEmpty()) {
                int c = l.indexOf(':');
                if (c > 0) h.put(l.substring(0, c).trim().toLowerCase(), l.substring(c + 1).trim());
            }
            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> qs = parseQuery(query);
            OutputStream out = s.getOutputStream();
            route(method, path, qs, h, out);
            out.flush();
            s.close();
        } catch (Exception e) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    private void route(String method, String path, Map<String, String> qs, Map<String, String> h, OutputStream out) throws IOException {
        if (path.equals("/") ) { redirect(out, "/controle"); return; }
        if (path.equals("/tela")) { asset(out, "www/output.html"); return; }
        if (path.equals("/controle")) { asset(out, "www/remote.html"); return; }
        if (path.equals("/qrcode.js")) { asset(out, "www/qrcode.js"); return; }
        if (path.equals("/api/state")) {
            long since = parseLong(qs.get("since"));
            String body;
            synchronized (lock) {
                if (since == version && running) {
                    try { lock.wait(20000); } catch (InterruptedException ignored) { }
                }
                body = "{\"v\":" + version + ",\"st\":" + state + "}";
            }
            text(out, 200, "application/json", body);
            return;
        }
        if (path.startsWith("/media/")) { media(out, path.substring(7), h.get("range")); return; }
        // daqui em diante só com o código certo
        if (!code.equals(qs.get("c"))) { text(out, 403, "application/json", "{\"erro\":\"codigo\"}"); return; }
        if (path.equals("/api/status")) { text(out, 200, "application/json", status); return; }
        if (path.equals("/api/cmd")) {
            String a = qs.get("a");
            int i = (int) parseLong(qs.get("i"));
            if (a != null) cmds.command(a, i);
            text(out, 200, "application/json", "{\"ok\":true}");
            return;
        }
        text(out, 404, "text/plain", "Não encontrado");
    }

    private void media(OutputStream out, String rawId, String range) throws IOException {
        String id = URLDecoder.decode(rawId, "UTF-8");
        File f = new File(mediaDir, safe(id));
        if (!f.exists() || uploading.containsKey(id)) { text(out, 404, "text/plain", "ainda enviando"); return; }
        String type = mediaType.get(id);
        if (type == null) type = "application/octet-stream";
        long len = f.length(), start = 0, end = len - 1;
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] r = range.substring(6).split("-", 2);
            try {
                if (!r[0].isEmpty()) start = Long.parseLong(r[0]);
                if (r.length > 1 && !r[1].isEmpty()) end = Math.min(len - 1, Long.parseLong(r[1]));
                partial = true;
            } catch (NumberFormatException ignored) { }
        }
        if (start > end || start >= len) { text(out, 416, "text/plain", ""); return; }
        long n = end - start + 1;
        StringBuilder sb = new StringBuilder();
        sb.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Accept-Ranges: bytes\r\n");
        sb.append("Content-Length: ").append(n).append("\r\n");
        if (partial) sb.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(len).append("\r\n");
        sb.append("Cache-Control: max-age=3600\r\nConnection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            raf.seek(start);
            byte[] buf = new byte[65536];
            long left = n;
            while (left > 0) {
                int k = raf.read(buf, 0, (int) Math.min(buf.length, left));
                if (k < 0) break;
                out.write(buf, 0, k);
                left -= k;
            }
        }
    }

    private void asset(OutputStream out, String name) throws IOException {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String type = name.endsWith(".js") ? "text/javascript; charset=utf-8" : "text/html; charset=utf-8";
            bytes(out, 200, type, bo.toByteArray());
        } catch (IOException e) {
            text(out, 404, "text/plain", "Não encontrado");
        }
    }

    private static void redirect(OutputStream out, String to) throws IOException {
        out.write(("HTTP/1.1 302 Found\r\nLocation: " + to + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void text(OutputStream out, int code, String type, String body) throws IOException {
        bytes(out, code, type.contains("charset") ? type : type + "; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void bytes(OutputStream out, int code, String type, byte[] b) throws IOException {
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : code == 403 ? " Forbidden" : code == 404 ? " Not Found" : " Error") + "\r\n"
                + "Content-Type: " + type + "\r\nContent-Length: " + b.length + "\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(b);
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) break;
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            if (kv.isEmpty()) continue;
            int e = kv.indexOf('=');
            try {
                if (e < 0) m.put(URLDecoder.decode(kv, "UTF-8"), "");
                else m.put(URLDecoder.decode(kv.substring(0, e), "UTF-8"), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return m;
    }

    private static long parseLong(String s) {
        try { return s == null ? 0 : Long.parseLong(s); } catch (NumberFormatException e) { return 0; }
    }
}
