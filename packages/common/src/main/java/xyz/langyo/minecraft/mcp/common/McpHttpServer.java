package xyz.langyo.minecraft.mcp.common;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class McpHttpServer {

    private static final int PORT_START = McpConfig.PORT_START;
    private static final int PORT_END = McpConfig.PORT_END;
    private HttpServer server;
    private ExecutorService executor;
    private final AtomicInteger workerSeq = new AtomicInteger();
    private final AtomicBoolean released = new AtomicBoolean();
    /** The thread the era entry's client tick runs on, see noteGameThread(). */
    private static volatile Thread gameThread;
    private final McpMessageHandler handler;
    private int port;
    private boolean loopbackOnly = true;
    private final List<CallEvent> callHistory = new CopyOnWriteArrayList<>();
    private final List<SseClient> sseClients = new CopyOnWriteArrayList<>();
    private static final int MAX_HISTORY = 200;
    private static final Map<String, String> MIME_TYPES = new HashMap<>();
    private final long startTimeMs = System.currentTimeMillis();
    /** Stable per-process id reported by /api/status so a bridge that launched
     *  several games can tell them apart (issue #81). */
    private final String instanceId = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    static {
        MIME_TYPES.put(".html", "text/html; charset=utf-8");
        MIME_TYPES.put(".css", "text/css; charset=utf-8");
        MIME_TYPES.put(".js", "application/javascript; charset=utf-8");
        MIME_TYPES.put(".json", "application/json");
        MIME_TYPES.put(".png", "image/png");
        MIME_TYPES.put(".svg", "image/svg+xml");
    }

    public static class CallEvent {
        public long timestamp;
        public String direction;
        public String method;
        public String params;
        public String result;
        public String error;
        public long durationMs;
    }

    private static class SseClient {
        OutputStream os;
        volatile boolean active = true;
    }

    public McpHttpServer(McpMessageHandler handler, int configuredPort) {
        this.handler = handler;
        this.port = configuredPort > 0 ? configuredPort : PORT_START;
    }

    public McpHttpServer(McpMessageHandler handler) {
        this(handler, 0);
    }

    public int getPort() { return port; }

    public void logEvent(String method, String params, String result, String error) {
        CallEvent ev = new CallEvent();
        ev.timestamp = System.currentTimeMillis();
        ev.direction = "mod";
        ev.method = method;
        ev.params = params;
        ev.result = result;
        ev.error = error;
        emitEvent(ev);
    }

    public void start() throws IOException {
        // Loopback by default (issue #81): the control surface must not be
        // reachable from the network. -Dmcp.bind / MC_MCP_BIND override for
        // operators who deliberately want LAN exposure, which also requires
        // a token: an unauthenticated API must never reach the network.
        String bindAddress = McpConfig.getBindAddress();
        if (!isLoopbackAddress(bindAddress) && !isAuthConfigured()) {
            System.err.println("[MCP] Refusing to bind " + bindAddress
                + " without a token (-Dmcp.token / MC_MCP_TOKEN); using 127.0.0.1");
            bindAddress = "127.0.0.1";
        }
        loopbackOnly = isLoopbackAddress(bindAddress);
        int configuredPort = this.port;
        if (configuredPort > 0) {
            server = HttpServer.create(new InetSocketAddress(bindAddress, configuredPort), 0);
            port = configuredPort;
        } else {
            IOException lastErr = null;
            for (int p = PORT_START; p >= PORT_END; p--) {
                try {
                    server = HttpServer.create(new InetSocketAddress(bindAddress, p), 0);
                    port = p;
                    lastErr = null;
                    break;
                } catch (IOException e) {
                    lastErr = e;
                }
            }
            if (lastErr != null) throw lastErr;
        }
        // Daemon workers: an open SSE stream parks a worker until the stream
        // ends, and a parked non-daemon thread would keep the JVM alive.
        executor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "MCP-HTTP-" + workerSeq.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/api/screenshot", new ScreenshotHandler());
        server.createContext("/api/cmd", new CmdHandler());
        server.createContext("/api/events", new EventHandler());
        server.createContext("/api/calls", new CallsHandler());
        server.createContext("/api/status", exchange -> {
            if (!checkHost(exchange)) return;
            sendJson(exchange, 200, buildStatusJson());
        });
        server.createContext("/debug", new StaticHandler());
        server.createContext("/", new RootHandler());
        server.start();
        ReflectionHelper.dbg("McpHttpServer: started on " + bindAddress + ":" + port
            + (isAuthConfigured() ? " (token auth enabled)" : " (no token configured; API is open on loopback)"));
        startReleaseWatcher();
    }

    // ------------------------------------------------------------------
    // Auth (issue #81): when a shared token is configured (-Dmcp.token /
    // MC_MCP_TOKEN), mutating endpoints require Authorization: Bearer.
    // /api/status stays open for port discovery. Browsers cannot attach the
    // custom header cross-origin (no CORS preflight approval from us), which
    // also closes the drive-by CSRF path against localhost.
    // ------------------------------------------------------------------

    private boolean isAuthConfigured() {
        String t = McpConfig.getAuthToken();
        return t != null && !t.isEmpty();
    }

    private static boolean isLoopbackAddress(String address) {
        try {
            return java.net.InetAddress.getByName(address).isLoopbackAddress();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * DNS rebinding guard: a page whose domain rebinds to 127.0.0.1 counts as
     * same-origin in the browser, so with no token configured nothing else
     * would stop it, but its Host header still names that domain. Only the
     * host part is compared so tunnels on another local port keep working.
     */
    private boolean isAllowedHost(HttpExchange exchange) {
        if (!loopbackOnly) return true;
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (host == null) return true;
        host = host.trim().toLowerCase(java.util.Locale.ROOT);
        if (host.startsWith("[")) return host.equals("[::1]") || host.startsWith("[::1]:");
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        return host.equals("127.0.0.1") || host.equals("localhost");
    }

    /** Sends the rejection and returns false for a disallowed Host header. */
    private boolean checkHost(HttpExchange exchange) throws IOException {
        if (isAllowedHost(exchange)) return true;
        sendJson(exchange, 403, "{\"error\":\"forbidden host\"}");
        return false;
    }

    /** Host and token gate for the protected endpoints. */
    private boolean checkAccess(HttpExchange exchange) throws IOException {
        if (!checkHost(exchange)) return false;
        if (isAuthorized(exchange)) return true;
        sendUnauthorized(exchange);
        return false;
    }

    private boolean isAuthorized(HttpExchange exchange) {
        String expected = McpConfig.getAuthToken();
        if (expected == null || expected.isEmpty()) return true;
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return constantTimeEquals(expected, header.substring(7).trim());
        }
        // EventSource cannot set headers; accept ?token= as a fallback for
        // the SSE endpoint. Other endpoints require the header.
        if ("/api/events".equals(exchange.getRequestURI().getPath())) {
            String q = exchange.getRequestURI().getRawQuery();
            if (q != null) {
                for (String pair : q.split("&")) {
                    if (pair.startsWith("token=")) {
                        String provided = urlDecode(pair.substring(6));
                        return constantTimeEquals(expected, provided);
                    }
                }
            }
        }
        return false;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return java.security.MessageDigest.isEqual(
            a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String urlDecode(String s) {
        try {
            return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }

    /** 401 with the challenge header; no CORS headers so browsers block reads. */
    private static void sendUnauthorized(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
        byte[] bytes = "{\"error\":\"unauthorized\",\"hint\":\"Authorization: Bearer <token> required (mcp.token)\"}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(401, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.getResponseBody().close();
    }

    private String buildStatusJson() {
        long pid = getPid();
        double uptime = (System.currentTimeMillis() - startTimeMs) / 1000.0;
        // Instance-ready flag (issue #75): status used to look healthy while
        // every game tool failed because the Minecraft instance was never
        // captured. true/false here makes that state self-diagnosing.
        boolean instanceReady = false;
        try { instanceReady = ReflectionHelper.getMinecraftInstance() != null; } catch (Throwable t) { instanceReady = false; }
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"ok\":true");
        sb.append(",\"type\":\"minecraft-mod\"");
        sb.append(",\"version\":\"").append(esc(McpConfig.getModVersion())).append("\"");
        sb.append(",\"loader\":\"").append(esc(McpConfig.getModLoader())).append("\"");
        String forgeVer = McpConfig.getForgeVersion();
        if (forgeVer != null) sb.append(",\"forgeVersion\":\"").append(esc(forgeVer)).append("\"");
        sb.append(",\"pid\":").append(pid);
        sb.append(",\"port\":").append(port);
        sb.append(",\"instanceId\":\"").append(esc(instanceId)).append("\"");
        sb.append(",\"instanceReady\":").append(instanceReady);
        sb.append(",\"uptime\":").append(String.format(java.util.Locale.ROOT, "%.1f", uptime));
        // Cursor-guard self-diagnosis: what the last render-thread guard pass
        // saw and did. The fields are volatiles written on the render thread,
        // so the HTTP thread never touches the window system.
        sb.append(",\"controlMode\":").append(ControlModeHelper.isMcpControlMode());
        sb.append(",\"cursor\":\"").append(esc(ControlModeHelper.getLastCursorMode())).append("\"");
        sb.append(",\"cursorBackend\":\"").append(esc(CursorGuard.backendName())).append("\"");
        sb.append(",\"grabsReleased\":").append(ControlModeHelper.getGrabsReleased());
        sb.append(",\"cursorRestores\":").append(CursorGuard.cursorRestores());
        String guardError = ControlModeHelper.getLastGuardError();
        if (!guardError.isEmpty()) sb.append(",\"guardError\":\"").append(esc(guardError)).append("\"");
        sb.append(",\"guardErrors\":").append(ControlModeHelper.getGuardErrors());
        sb.append(",\"backgroundInput\":").append(McpConfig.isBackgroundInputMode());
        sb.append("}");
        return sb.toString();
    }

    private static long getPid() {
        try {
            String rtName = ManagementFactory.getRuntimeMXBean().getName();
            return Long.parseLong(rtName.split("@")[0]);
        } catch (Exception e) { return -1; }
    }

    public void stop() {
        if (!released.compareAndSet(false, true)) return;
        HttpServer s = server;
        ExecutorService pool = executor;
        try {
            if (s != null) s.stop(0);
        } finally {
            if (pool != null) pool.shutdownNow();
            for (SseClient c : sseClients) c.active = false;
            sseClients.clear();
        }
    }

    /** Called on the client tick thread by the common tick helpers; the
     *  server is only released once that thread has ended. The first caller
     *  is kept for the life of the JVM: every era entry runs the tick helpers
     *  on the client tick thread, so that is the thread that gets watched. */
    public static void noteGameThread() {
        if (gameThread == null) gameThread = Thread.currentThread();
    }

    // HttpServer's dispatcher thread is not a daemon and nothing used to end
    // it, so on 26.x the JVM stayed alive after the player closed the game:
    // vanilla no longer calls System.exit there and only its shutdown
    // watchdog ended the process, after about 15 s and with a "Client
    // shutdown from post-main" crash report. (Up to 1.21.11 the exit inside
    // Minecraft.stop() made the leak invisible.) A daemon watcher releases
    // the server once the client tick thread is gone and the JVM's main
    // thread has returned. Releasing on the tick thread alone would be too
    // early when a crash has killed it while the process lives on; releasing
    // on the main thread alone when a launcher's main returns while the game
    // still runs.
    private void startReleaseWatcher() {
        Thread watcher = new Thread(this::releaseWhenGameEnds,
            "MCP-HTTP-release");
        watcher.setDaemon(true);
        watcher.start();
    }

    private void releaseWhenGameEnds() {
        while (!released.get()) {
            try {
                Thread.sleep(500L);
            } catch (InterruptedException e) {
                return;
            }
            Thread game = gameThread;
            if (game != null && !game.isAlive() && mainThreadEnded()) {
                try {
                    stop();
                    ReflectionHelper.dbg("McpHttpServer: released, "
                        + "the game has ended");
                } catch (RuntimeException e) {
                    ReflectionHelper.dbg("McpHttpServer: release failed: " + e);
                }
                return;
            }
        }
    }

    /** The JVM creates its "DestroyJavaVM" thread when the main thread has
     *  returned and it is only waiting for the non-daemon threads. The name
     *  is HotSpot's; on a runtime that never shows it the watcher never
     *  releases, which is the behaviour this change replaced. */
    private static boolean mainThreadEnded() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) root = root.getParent();
        Thread[] threads = new Thread[root.activeCount() + 16];
        int count;
        while ((count = root.enumerate(threads)) == threads.length) {
            threads = new Thread[threads.length * 2];
        }
        for (int i = 0; i < count; i++) {
            if ("DestroyJavaVM".equals(threads[i].getName())) return true;
        }
        return false;
    }

    private void emitEvent(CallEvent ev) {
        callHistory.add(ev);
        while (callHistory.size() > MAX_HISTORY) callHistory.remove(0);
        broadcastSse(ev);
    }

    private void broadcastSse(CallEvent ev) {
        String data = eventToJson(ev);
        String msg = "data: " + data + "\n\n";
        byte[] bytes = msg.getBytes(StandardCharsets.UTF_8);
        Iterator<SseClient> it = sseClients.iterator();
        while (it.hasNext()) {
            SseClient c = it.next();
            try {
                c.os.write(bytes);
                c.os.flush();
            } catch (Exception e) {
                c.active = false;
                sseClients.remove(c);
            }
        }
    }

    private String eventToJson(CallEvent ev) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"timestamp\":").append(ev.timestamp);
        sb.append(",\"direction\":\"").append(esc(ev.direction)).append("\"");
        sb.append(",\"method\":\"").append(esc(ev.method)).append("\"");
        if (ev.params != null) sb.append(",\"params\":").append(ev.params);
        if (ev.result != null) sb.append(",\"result\":").append(ev.result.length() > 500 ? quote(ev.result.substring(0, 500)) : quote(ev.result));
        if (ev.error != null) sb.append(",\"error\":\"").append(esc(ev.error)).append("\"");
        if (ev.durationMs > 0) sb.append(",\"duration_ms\":").append(ev.durationMs);
        sb.append("}");
        return sb.toString();
    }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n"); }
    private static String quote(String s) { return "\"" + esc(s) + "\""; }

    class StaticHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!checkHost(exchange)) return;
            serveResource(exchange, "index.html");
        }
    }

    class RootHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!checkHost(exchange)) return;
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/") || path.equals("/index.html") || path.equals("/debug")) {
                serveResource(exchange, "index.html");
                return;
            }
            String resource = path.startsWith("/") ? path.substring(1) : path;
            if (resource.startsWith("mcp-debug/")) resource = resource.substring("mcp-debug/".length());
            if (resource.isEmpty()) resource = "index.html";
            if (resource.contains("..")) {
                sendJson(exchange, 403, "{\"error\":\"forbidden\"}");
                return;
            }
            serveResource(exchange, resource);
        }
    }

    private void serveResource(HttpExchange exchange, String name) throws IOException {
        String path = "mcp-debug/" + name;
        InputStream is = McpHttpServer.class.getClassLoader().getResourceAsStream(path);
        if (is == null) {
            sendJson(exchange, 404, "{\"error\":\"not found\"}");
            return;
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
        is.close();
        byte[] data = baos.toByteArray();
        String mime = "application/octet-stream";
        int dot = name.lastIndexOf('.');
        if (dot >= 0) mime = MIME_TYPES.getOrDefault(name.substring(dot).toLowerCase(), mime);
        exchange.getResponseHeaders().set("Content-Type", mime);
        exchange.sendResponseHeaders(200, data.length);
        exchange.getResponseBody().write(data);
        exchange.getResponseBody().close();
    }

    class ScreenshotHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!checkAccess(exchange)) return;
            CallEvent ev = new CallEvent();
            ev.timestamp = System.currentTimeMillis();
            ev.direction = "request";
            ev.method = "screenshot";
            long start = System.nanoTime();
            try {
                java.util.Map<String, String> empty = new java.util.LinkedHashMap<>();
                Object result = handler.dispatch("screenshot", empty, null);
                String b64Data = result instanceof String ? (String) result : McpProtocol.GSON.toJson(result);
                if (b64Data == null || !b64Data.startsWith("data:image/png;base64,")) {
                    sendJson(exchange, 500, "{\"error\":\"" + esc(b64Data != null ? b64Data : "null") + "\"}");
                    ev.error = "bad screenshot data";
                    ev.direction = "response";
                    ev.durationMs = (System.nanoTime() - start) / 1_000_000;
                    emitEvent(ev);
                    return;
                }
                String rawB64 = b64Data.substring("data:image/png;base64,".length());
                byte[] pngBytes = Base64.getDecoder().decode(rawB64);
                BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(pngBytes));
                int w = img != null ? img.getWidth() : 0;
                int h = img != null ? img.getHeight() : 0;
                String b64Grid = generateGridBase64(pngBytes, w, h);
                String json = "{\"original\":\"" + b64Data + "\",\"grid\":\"data:image/png;base64," + b64Grid + "\",\"width\":" + w + ",\"height\":" + h + "}";
                ev.result = "png " + w + "x" + h;
                ev.durationMs = (System.nanoTime() - start) / 1_000_000;
                ev.direction = "response";
                emitEvent(ev);
                sendJson(exchange, 200, json);
            } catch (Exception e) {
                ev.error = e.getMessage();
                ev.durationMs = (System.nanoTime() - start) / 1_000_000;
                ev.direction = "response";
                emitEvent(ev);
                sendJson(exchange, 500, "{\"error\":\"" + esc(e.getMessage()) + "\"}");
            }
        }
    }

    private String generateGridBase64(byte[] pngBytes, int w, int h) {
        try {
            BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(pngBytes));
            if (img == null) return "";
            BufferedImage canvas = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = canvas.createGraphics();
            g.drawImage(img, 0, 0, null);
            g.setColor(new Color(255, 0, 0, 180));
            g.setStroke(new BasicStroke(3));
            int step = 100;
            for (int y = 0; y < h; y += step) { g.drawLine(0, y, w, y); }
            for (int x = 0; x < w; x += step) { g.drawLine(x, 0, x, h); }
            g.setColor(new Color(255, 255, 0, 255));
            g.setFont(new Font("Monospaced", Font.BOLD, 14));
            for (int x = step; x < w; x += step) { g.drawString(String.valueOf(x), x + 4, 16); }
            for (int y = step; y < h; y += step) { g.drawString(String.valueOf(y), 4, y + 14); }
            g.dispose();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(canvas, "png", baos);
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            return "";
        }
    }

    class CmdHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "POST");
                sendJson(exchange, 405, "{\"error\":\"method not allowed\"}");
                return;
            }
            if (!checkAccess(exchange)) return;
            // Requiring a JSON content type blocks cross-origin "simple
            // requests" (text/plain form posts) from web pages: without a
            // CORS preflight approval from us the browser never sends them
            // (issue #81). Compare the exact media type: browsers treat
            // "text/plain; x=application/json" as plain text.
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            String mediaType = contentType == null ? "" : contentType.split(";", 2)[0].trim();
            if (!mediaType.equalsIgnoreCase("application/json")) {
                exchange.getResponseHeaders().set("Accept", "application/json");
                sendJson(exchange, 415, "{\"error\":\"content type must be application/json\"}");
                return;
            }
            String body = readBody(exchange);
            CallEvent ev = new CallEvent();
            ev.timestamp = System.currentTimeMillis();
            ev.direction = "request";
            long start = System.nanoTime();
            String result;
            try {
                result = dispatchCmd(body, ev);
            } catch (Exception e) {
                result = "{\"error\":\"" + esc(e.getMessage()) + "\"}";
                ev.error = e.getMessage();
            }
            ev.durationMs = (System.nanoTime() - start) / 1_000_000;
            ev.result = result;
            ev.direction = "response";
            emitEvent(ev);
            sendJson(exchange, 200, result);
        }

        private String dispatchCmd(String body, CallEvent ev) {
            try {
                com.google.gson.JsonObject jo = McpProtocol.GSON.fromJson(body, com.google.gson.JsonObject.class);
                String cmd = jo.has("cmd") ? jo.get("cmd").getAsString() : jo.has("method") ? jo.get("method").getAsString() : "";
                ev.method = cmd;
                ev.params = body;
                java.util.Map<String, String> params = new java.util.LinkedHashMap<>();
                if (jo.has("params") && jo.get("params").isJsonObject()) {
                    for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : jo.getAsJsonObject("params").entrySet()) {
                        params.put(e.getKey(), e.getValue().isJsonNull() ? "" : e.getValue().getAsString());
                    }
                }
                for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : jo.entrySet()) {
                    if (!e.getKey().equals("cmd") && !e.getKey().equals("method") && !e.getKey().equals("params") && !e.getValue().isJsonObject()) {
                        params.putIfAbsent(e.getKey(), e.getValue().isJsonNull() ? "" : e.getValue().getAsString());
                    }
                }
                Object r = handler.dispatch(cmd, params, null);
                if (r instanceof String) {
                    String s = (String) r;
                    if (s.startsWith("data:image") || s.startsWith("{") || s.startsWith("[")) return s;
                    return "{\"result\":\"" + esc(s) + "\"}";
                }
                return McpProtocol.GSON.toJson(r);
            } catch (Exception e) {
                return "{\"error\":\"" + esc(e.getMessage()) + "\"}";
            }
        }
    }

    class EventHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!checkAccess(exchange)) return;
            if (sseClients.size() >= 4) {
                sendJson(exchange, 503, "{\"error\":\"too many SSE clients\"}");
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.getResponseHeaders().set("Connection", "keep-alive");
            exchange.sendResponseHeaders(200, 0);
            OutputStream os = exchange.getResponseBody();
            SseClient client = new SseClient();
            client.os = os;
            sseClients.add(client);
            int histSize = callHistory.size();
            int start = Math.max(0, histSize - 20);
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < histSize; i++) {
                sb.append("data: ").append(eventToJson(callHistory.get(i))).append("\n\n");
            }
            if (sb.length() > 0) {
                os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            int timeout = 300;
            while (client.active && timeout > 0) {
                try { Thread.sleep(1000); timeout--; } catch (InterruptedException e) { break; }
            }
            client.active = false;
            sseClients.remove(client);
            os.close();
        }
    }

    class CallsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!checkAccess(exchange)) return;
            StringBuilder sb = new StringBuilder("[");
            int sz = callHistory.size();
            int start = Math.max(0, sz - 50);
            for (int i = start; i < sz; i++) {
                if (i > start) sb.append(",");
                sb.append(eventToJson(callHistory.get(i)));
            }
            sb.append("]");
            sendJson(exchange, 200, sb.toString());
        }
    }

    private static void sendJson(HttpExchange exchange, int code, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        // No Access-Control-Allow-Origin: the debug UI is same-origin and
        // web pages must not read API responses cross-origin (issue #81).
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.getResponseBody().close();
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        InputStream is = exchange.getRequestBody();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
        return baos.toString(StandardCharsets.UTF_8.name());
    }
}
