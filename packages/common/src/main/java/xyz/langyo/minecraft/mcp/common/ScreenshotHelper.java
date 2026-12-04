package xyz.langyo.minecraft.mcp.common;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

public final class ScreenshotHelper {

    private static volatile boolean screenshotInProgress = false;

    public static boolean isScreenshotInProgress() { return screenshotInProgress; }

    private static volatile String lastFailureReason = null;

    /** Reason the most recent screenshot attempt bailed out (null if none/unknown). */
    public static String getLastFailureReason() { return lastFailureReason; }

    private static volatile byte[] cachedScreenshot = null;
    private static volatile long cachedScreenshotTime = 0;
    private static long lastCacheFrameLog = 0;

    private static volatile boolean videoCaptureActive = false;
    private static int videoFrameCounter = 0;
    private static final int VIDEO_FRAME_SKIP = 6;

    private static int cachedSkyColor = 0x7FB5E3;
    private static boolean skyColorPathChecked = false;
    private static int skyColorPath = 0;

    private ScreenshotHelper() {}

    public static byte[] takeScreenshot(Object mc, int width, int height) {
        lastFailureReason = null;
        screenshotInProgress = true;
        try {
            return takeScreenshot0(mc, width, height);
        } finally {
            screenshotInProgress = false;
        }
    }

    private static void forceRenderOneFrame(Object mc) {
    }

    /**
     * True only when an OpenGL context is current on this thread. Calling any
     * LWJGL GL binding without a context is not a catchable Java exception:
     * LWJGL raises a native fatal error and aborts the whole JVM (seen with
     * the Vitrail/Vulkan renderer, #41). Every GL call path must check this
     * first. LWJGL2 (1.7.x-1.12.x) has no GL class, so absence of the class
     * conservatively counts as "context present" — those versions have no
     * pluggable non-GL renderer anyway.
     */
    private static volatile Method glGetCapabilities = null;
    private static volatile boolean glGetCapabilitiesAbsent = false;

    private static boolean hasCurrentGlContext() {
        if (glGetCapabilitiesAbsent) return true;
        try {
            Method caps = glGetCapabilities;
            if (caps == null) {
                Class<?> gl = Class.forName("org.lwjgl.opengl.GL");
                for (Method m : gl.getMethods()) {
                    if (m.getName().equals("getCapabilities") && m.getParameterCount() == 0) {
                        m.setAccessible(true);
                        glGetCapabilities = caps = m;
                        break;
                    }
                }
            }
            if (caps == null) { glGetCapabilitiesAbsent = true; return true; }
            try {
                return caps.invoke(null) != null;
            } catch (Exception e) {
                return false;
            }
        } catch (ClassNotFoundException ignored) {
            glGetCapabilitiesAbsent = true;
        } catch (Exception ignored) {
        }
        return true;
    }

    private static byte[] takeScreenshot0(Object mc, int width, int height) {
        byte[] cached = cachedScreenshot;
        if (cached != null && System.currentTimeMillis() - cachedScreenshotTime < 2000) {
            ReflectionHelper.dbg("takeScreenshot: returning cached screenshot " + cached.length + " bytes (age " + (System.currentTimeMillis() - cachedScreenshotTime) + "ms)");
            return cached;
        }
        ReflectionHelper.dbg("takeScreenshot: no recent cached screenshot, forcing render + reading on render thread");
        final int w = width, h = height;
        final byte[][] resultHolder = new byte[1][];
        final CountDownLatch latch = new CountDownLatch(1);
        Runnable task = new Runnable() {
            public void run() {
                try {
                    ReflectionHelper.dbg("takeScreenshot0: on thread " + Thread.currentThread().getName());
                    if (!hasCurrentGlContext()) {
                        lastFailureReason = "no OpenGL context on render thread (non-GL renderer, e.g. Vulkan/Vitrail); screenshot unsupported on this backend";
                        ReflectionHelper.dbg("takeScreenshot0: " + lastFailureReason);
                        resultHolder[0] = null;
                        latch.countDown();
                        return;
                    }
                    forceRenderOneFrame(mc);
                    try { Thread.sleep(50); } catch (InterruptedException ignored) {}
                    suppressGlDebug(true);
                    byte[] r;
                    try { r = takeGlScreenshot0(mc, w, h); } finally { suppressGlDebug(false); }
                    resultHolder[0] = r;
                    if (r != null) {
                        cachedScreenshot = r;
                        cachedScreenshotTime = System.currentTimeMillis();
                        ReflectionHelper.dbg("takeScreenshot0: captured " + r.length + " bytes via forceRender");
                    }
                } catch (Exception e) { ReflectionHelper.dbg("takeScreenshot0: " + e.getMessage()); }
                latch.countDown();
            }
        };
        boolean isSameThread = false;
        for (String threadCheck : new String[]{"isSameThread", "func_152345_ab"}) {
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                if (m.getName().equals(threadCheck) && m.getParameterCount() == 0 && m.getReturnType() == boolean.class) {
                    try { m.setAccessible(true); isSameThread = (boolean) m.invoke(mc); } catch (Exception ignored) {}
                    break;
                }
            }
            if (isSameThread) break;
        }
        if (!isSameThread) {
            isSameThread = Thread.currentThread().getName().contains("Render") || Thread.currentThread().getName().contains("Client");
        }
        if (isSameThread) {
            task.run();
        } else {
            boolean scheduled = false;
            // Mojang "execute", MCP "addScheduledTask", 1.12.2 SRG
            // "func_152344_a" (issue #45).
            for (String name : new String[]{"execute", "addScheduledTask", "func_152344_a"}) {
                for (Method m : mc.getClass().getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Runnable.class) {
                        try { m.setAccessible(true); m.invoke(mc, task); scheduled = true; } catch (Exception e) { ReflectionHelper.dbg("takeScreenshot0: schedule failed: " + e.getMessage()); }
                        break;
                    }
                }
                if (scheduled) break;
            }
            // Never run the GL read inline on the calling (HTTP) thread: it has
            // no OpenGL context (issue #45, #41). Leave the result unset and
            // let the latch time out instead.
            if (!scheduled) {
                ReflectionHelper.dbg("takeScreenshot0: could not schedule on the render thread");
                return null;
            }
        }
        try { latch.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return resultHolder[0];
    }

    private static byte[] takeScreenshotOnMainThread(Object mc, int width, int height) throws Exception {
        final int w = width, h = height;
        final byte[][] resultHolder = new byte[1][];
        final Exception[] errorHolder = new Exception[1];
        final CountDownLatch latch = new CountDownLatch(1);
        Runnable capturer = new Runnable() {
            public void run() {
                ReflectionHelper.dbg("takeScreenshotOnMainThread: capturer running on thread: " + Thread.currentThread().getName());
                try {
                    Object rt = getMainRenderTarget(mc);
                    int texId = 0, fboId = 0;
                    if (rt != null) {
                        for (Field f : ReflectionCache.getAllFields(rt.getClass())) {
                            f.setAccessible(true);
                            Object val = f.get(rt);
                            if (val != null && val.getClass().getName().contains("GlTexture")) {
                                for (Field idf : ReflectionCache.getAllFields(val.getClass())) {
                                    if (idf.getName().equals("id") && idf.getType() == int.class) { idf.setAccessible(true); int tid = idf.getInt(val); if (tid > 0) texId = tid; }
                                }
                                for (Method gm : val.getClass().getMethods()) {
                                    if (gm.getName().equals("getFbo") && gm.getParameterCount() == 2) {
                                        try { Object dsa = resolveDSA(); Field df = null;
                                            for (Field df2 : ReflectionCache.getAllFields(rt.getClass())) { if (df2.getName().contains("depth") && df2.getName().contains("Texture")) { df2.setAccessible(true); df = df2; break; } }
                                            Object dt = df != null ? df.get(rt) : null;
                                            if (dsa != null) { int fb = (Integer) gm.invoke(val, dsa, dt); if (fb > 0) fboId = fb; }
                                        } catch (Exception ignored) {}
                                        break;
                                    }
                                }
                                break;
                            }
                        }
                    }
                    Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
                    int GL_RGBA = gl11.getDeclaredField("GL_RGBA").getInt(null), GL_UB = gl11.getDeclaredField("GL_UNSIGNED_BYTE").getInt(null);
                    for (Method m : gl11.getMethods()) { if (m.getName().equals("glFinish") && m.getParameterCount() == 0) { try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {} break; } }
                    ReflectionHelper.dbg("mainThread: texId=" + texId + " fboId=" + fboId);
                    byte[] texResult = null;
                    if (texId > 0) {
                        try { texResult = readTextureViaGetTexImage(texId, w, h); } catch (Exception e) { ReflectionHelper.dbg("mainThread: glGetTexImage failed: " + e.getMessage()); }
                    }
                    if (texResult != null) { resultHolder[0] = texResult; return; }
                    ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
                    boolean ok = false;
                    if (fboId > 0) {
                        try {
                            Class<?> gl30 = Class.forName("org.lwjgl.opengl.GL30");
                            int GL_READ_FB = gl30.getDeclaredField("GL_READ_FRAMEBUFFER").getInt(null);
                            for (Method m : gl30.getMethods()) { if (m.getName().equals("glBindFramebuffer") && m.getParameterCount() == 2) { m.setAccessible(true); m.invoke(null, GL_READ_FB, fboId); break; } }
                        } catch (Exception ignored) {}
                    }
                    for (Method m : gl11.getMethods()) {
                        if (m.getName().equals("glReadPixels") && m.getParameterCount() == 7) {
                            Class<?>[] pts = m.getParameterTypes();
                            if (pts[6] == java.nio.ByteBuffer.class) { m.setAccessible(true); m.invoke(null, 0, 0, w, h, GL_RGBA, GL_UB, bb); ok = true; break; }
                        }
                    }
                    if (!ok) throw new RuntimeException("glReadPixels not found on main thread");
                    bb.rewind(); int[] raw = new int[w * h];
                    for (int i = 0; i < raw.length; i++) { int r = bb.get() & 0xFF, g = bb.get() & 0xFF, b = bb.get() & 0xFF, a = bb.get() & 0xFF; raw[i] = (a << 24) | (r << 16) | (g << 8) | b; }
                    int[] flipped = new int[w * h];
                    for (int y2 = 0; y2 < h; y2++) for (int x2 = 0; x2 < w; x2++) flipped[y2 * w + x2] = raw[(h - 1 - y2) * w + x2];
                    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); img.setRGB(0, 0, w, h, flipped, 0, w);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream(); ImageIO.write(img, "png", baos);
                    resultHolder[0] = baos.toByteArray();
                } catch (Exception e) { errorHolder[0] = e; }
                finally { latch.countDown(); }
            }
        };
        Method execMethod = null;
        String threadName = Thread.currentThread().getName();
        ReflectionHelper.dbg("takeScreenshotOnMainThread: current thread=" + threadName);
        boolean isSameThread = false;
        for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
            if (m.getName().equals("isSameThread") && m.getParameterCount() == 0) {
                try { m.setAccessible(true); isSameThread = (boolean) m.invoke(mc); } catch (Exception ignored) {}
                break;
            }
        }
        ReflectionHelper.dbg("takeScreenshotOnMainThread: isSameThread=" + isSameThread);
        if (!isSameThread) {
            isSameThread = Thread.currentThread().getName().contains("Render") || Thread.currentThread().getName().contains("Client");
        }
        if (isSameThread) {
            ReflectionHelper.dbg("takeScreenshotOnMainThread: already on main thread, running directly");
            capturer.run();
        } else {
            for (Method m : mc.getClass().getMethods()) { if ((m.getName().equals("execute") || m.getName().equals("addScheduledTask")) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Runnable.class) { execMethod = m; break; } }
            if (execMethod == null) {
                for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                    if ((m.getName().equals("execute") || m.getName().equals("addScheduledTask")) && m.getParameterCount() == 1) {
                        Class<?> pt = m.getParameterTypes()[0];
                        if (pt == Runnable.class || pt.getName().equals("java.lang.Runnable")) { execMethod = m; break; }
                    }
                }
            }
            if (execMethod == null) throw new RuntimeException("no execute(Runnable) method found");
            ReflectionHelper.dbg("takeScreenshotOnMainThread: found execute method: " + execMethod);
            execMethod.setAccessible(true); execMethod.invoke(mc, capturer);
        }
        if (!latch.await(5, TimeUnit.SECONDS)) throw new RuntimeException("main thread screenshot timeout");
        if (errorHolder[0] != null) throw errorHolder[0];
        if (resultHolder[0] == null || resultHolder[0].length == 0) return null;
        return resultHolder[0];
    }

    private static byte[] takeMcNativeScreenshot(Object mc) {
        try {
            Class<?> screenshotClass;
            try { screenshotClass = Class.forName("net.minecraft.client.Screenshot"); }
            catch (ClassNotFoundException e) { return null; }

            Object renderTarget = getMainRenderTarget(mc);
            if (renderTarget == null) { System.err.println("[MCP-Native] renderTarget is null"); return null; }

            Class<?> nativeImageClass;
            try { nativeImageClass = Class.forName("com.mojang.blaze3d.platform.NativeImage"); }
            catch (ClassNotFoundException e) { return null; }

            Method takeScreenshot = null;
            for (Method m : screenshotClass.getDeclaredMethods()) {
                if (m.getName().equals("takeScreenshot") && m.getParameterCount() == 2
                        && m.getParameterTypes()[1] == java.util.function.Consumer.class) {
                    takeScreenshot = m;
                    break;
                }
            }
            if (takeScreenshot == null) return null;

            final Object[] imageHolder = new Object[1];
            final Exception[] errorHolder = new Exception[1];
            final Class<?> niClass = nativeImageClass;
            java.util.function.Consumer<Object> consumer = new java.util.function.Consumer<Object>() {
                @Override
                public void accept(Object nativeImage) {
                    try {
                        java.io.File tmpFile = java.io.File.createTempFile("mcp_screenshot_", ".png");
                        tmpFile.deleteOnExit();
                        niClass.getMethod("writeToFile", java.io.File.class).invoke(nativeImage, tmpFile);
                        byte[] data = new byte[(int) tmpFile.length()];
                        java.io.FileInputStream fis = new java.io.FileInputStream(tmpFile);
                        try { fis.read(data); } finally { fis.close(); }
                        tmpFile.delete();
                        imageHolder[0] = data;
        } catch (Exception e) {
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            throw new RuntimeException("glReadPixels failed: " + cause.getClass().getSimpleName() + ": " + cause.getMessage(), e);
        }
                }
            };

            takeScreenshot.setAccessible(true);
            takeScreenshot.invoke(null, renderTarget, consumer);

            if (errorHolder[0] != null) {
                Throwable err = errorHolder[0];
                System.err.println("[MCP-Native] consumer error: " + err.getMessage());
                while (err.getCause() != null) { err = err.getCause(); }
                System.err.println("[MCP-Native] root cause: " + err.getClass().getName() + ": " + err.getMessage());
                ReflectionHelper.dbg("takeScreenshot: MC native CONSUMER ERROR - " + errorHolder[0].getMessage());
                return null;
            }
            return (byte[]) imageHolder[0];
        } catch (Exception e) {
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            System.err.println("[MCP-Native] failed: " + e.getMessage() + " root=" + cause.getClass().getName() + ":" + cause.getMessage());
            ReflectionHelper.dbg("takeScreenshot: MC native EXCEPTION - " + e.getMessage());
            return null;
        }
    }

    private static byte[] takeGlScreenshot(Object mc, int width, int height) throws Exception {
        return takeGlScreenshot0(mc, width, height);
    }

    private static byte[] takeGlScreenshot0(Object mc, int width, int height) throws Exception {
        try {
            return _takeGlScreenshot0Inner(mc, width, height);
        } catch (UnsatisfiedLinkError e) {
            ReflectionHelper.dbg("takeGlScreenshot0: GL libraries unavailable (UnsatisfiedLinkError): " + e.getMessage());
            return null;
        } catch (NoClassDefFoundError e) {
            ReflectionHelper.dbg("takeGlScreenshot0: GL class not found (headless): " + e.getMessage());
            return null;
        } catch (Exception e) {
            String msg = e.getMessage();
            if (msg != null && (msg.contains("glReadPixels") || msg.contains("GL") || msg.contains("render"))) {
                ReflectionHelper.dbg("takeGlScreenshot0: GL error (headless): " + msg);
                return null;
            }
            throw e;
        }
    }

    private static byte[] _takeGlScreenshot0Inner(Object mc, int width, int height) throws Exception {
        updateSkyColor(mc);
        // The GL reads below target the real framebuffer, so prefer the live
        // size from glfwGetFramebufferSize over caller-supplied dimensions,
        // which may come from stale Window fields that stick to the
        // window-creation size after a manual resize (issue #79). The helper
        // returns 0 when GLFW is unavailable (LWJGL2, MC <= 1.12.2), so the
        // existing field heuristics below stay in charge on those versions.
        boolean glfwSizeUsed = false;
        try {
            int fbw = ReflectionHelper.getGlfwWindowSize(mc, true);
            int fbh = ReflectionHelper.getGlfwWindowSize(mc, false);
            if (fbw > 0 && fbh > 0) { width = fbw; height = fbh; glfwSizeUsed = true; }
        } catch (Exception ignored) {}
        if (width <= 0 || height <= 0) throw new RuntimeException("bad dims " + width + "x" + height);
        Object fb = getMainRenderTarget(mc);
        int colorTexId = 0;
        int fboId = 0;
        if (fb != null) {
            try {
                // 1.17-1.21.4 RenderTarget keeps the FBO and the colour
                // texture as plain int fields: take them by name. Picking
                // "the first positive int" grabbed `width` (1280), and the
                // reader below then bound a framebuffer that does not exist
                // and returned the untouched back buffer - blank screenshots
                // on those versions.
                int namedFbo = getIntFieldByName(fb, "frameBufferId", "framebufferId", "f_83920_");
                int namedTex = getIntFieldByName(fb, "colorTextureId", "f_83923_");
                if (namedFbo > 0 && isFramebufferName(namedFbo)) fboId = namedFbo;
                if (namedTex > 0) colorTexId = namedTex;
                // Structural inference is for the 1.17-1.21.4 field layout
                // only. From 1.21.5 the target holds GpuTexture objects and
                // the getFbo path below is authoritative, so an int that
                // merely happens to name a live framebuffer must not win.
                if ((fboId == 0 || colorTexId == 0) && !hasGpuTextureField(fb)) {
                    // Intermediary runtimes name these fields field_*, so ask
                    // GL which positive int is a framebuffer and which a
                    // texture: those answers cannot be guessed wrong.
                    for (Field f : ReflectionCache.getAllFields(fb.getClass())) {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                        try {
                            f.setAccessible(true);
                            int v = f.getInt(fb);
                            if (v <= 0) continue;
                            if (fboId == 0 && isFramebufferName(v)) { fboId = v; continue; }
                            if (colorTexId == 0 && isTextureName(v)) colorTexId = v;
                        } catch (Exception ignored) {}
                    }
                }
                if (fboId == 0) {
                    for (Field cf : ReflectionCache.getAllFields(fb.getClass())) {
                        if (java.lang.reflect.Modifier.isStatic(cf.getModifiers())) continue;
                        cf.setAccessible(true); Object colorTex = cf.get(fb);
                        if (colorTex == null) continue;
                        Class<?> texClass = colorTex.getClass();
                        if (texClass.getName().contains("GpuTexture") || texClass.getName().contains("GlTexture")) {
                            for (Field idf : ReflectionCache.getAllFields(texClass)) {
                                if (idf.getName().equals("id") && idf.getType() == int.class) {
                                    idf.setAccessible(true); int tid = idf.getInt(colorTex);
                                    if (tid > 0) colorTexId = tid;
                                }
                            }
                            for (Method gm : texClass.getMethods()) {
                                if (gm.getName().equals("getFbo") && gm.getParameterCount() == 2) {
                                    try {
                                        Object dsa = resolveDSA();
                                        Field depthField = null;
                                        for (Field df2 : ReflectionCache.getAllFields(fb.getClass())) {
                                            if (df2.getName().contains("depth") && df2.getName().contains("Texture")) { df2.setAccessible(true); depthField = df2; break; }
                                        }
                                        Object depthTex = depthField != null ? depthField.get(fb) : null;
                                        if (dsa != null) { int fbo = (Integer) gm.invoke(colorTex, dsa, depthTex); if (fbo > 0) fboId = fbo; }
                                    } catch (Exception ex) { ReflectionHelper.dbg("takeGl: getFbo failed: " + ex.getMessage()); }
                                    break;
                                }
                            }
                            break;
                        }
                    }
                }
                ReflectionHelper.dbgR("takeGl: fboId=" + fboId + " texId=" + colorTexId);
            } catch (Exception e) { ReflectionHelper.dbg("takeGl: failed to get fboId: " + e.getMessage()); }
        }
        if (fb != null && !glfwSizeUsed) {
            try {
                int fbw = 0, fbh = 0;
                for (Field f : ReflectionCache.getAllFields(fb.getClass())) {
                    if (f.getType() == int.class) {
                        f.setAccessible(true);
                        try { int v = f.getInt(fb); if (v > 0) { if (fbw == 0) fbw = v; else if (fbh == 0) fbh = v; } } catch (Exception ignored) {}
                    }
                }
                if (fbw > 0 && fbh > 0) { width = fbw; height = fbh; }
            } catch (Exception ignored) {}
        }
        int w = width, h = height;
        if (fboId > 0) {
            try { byte[] r = readFboDirect(fboId, w, h, fb); if (r != null) return r; }
            catch (Exception ex) { ReflectionHelper.dbg("takeGl: FBO direct read failed: " + ex.getMessage()); }
        }
        if (colorTexId > 0) {
            try { byte[] r = readTextureViaGetTexImage(colorTexId, w, h); if (r != null) return r; }
            catch (Exception ex) { ReflectionHelper.dbg("takeGl: glGetTexImage failed: " + ex.getMessage()); }
        }
        ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
        if (fb != null) {
            try { for (Method bm : fb.getClass().getMethods()) { if (bm.getName().equals("blitToScreen") && bm.getParameterCount() == 0) { bm.setAccessible(true); bm.invoke(fb); break; } } }
            catch (Exception ignored) {}
        }
        doGlReadPixels(0, 0, w, h, bb, fboId);
        bb.rewind(); int[] raw = new int[w * h];
        int sc = cachedSkyColor;
        int skyR = (sc >> 16) & 0xFF, skyG = (sc >> 8) & 0xFF, skyB = sc & 0xFF;
        for (int i = 0; i < raw.length; i++) {
            int r = bb.get() & 0xFF, g = bb.get() & 0xFF, b = bb.get() & 0xFF, a = bb.get() & 0xFF;
            if (a < 16) { r = skyR; g = skyG; b = skyB; a = 255; }
            raw[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        int[] flipped = new int[w * h];
        for (int y2 = 0; y2 < h; y2++) for (int x2 = 0; x2 < w; x2++) flipped[y2 * w + x2] = raw[(h - 1 - y2) * w + x2];
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); img.setRGB(0, 0, w, h, flipped, 0, w);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos); byte[] result = baos.toByteArray();
        if (result.length == 0) throw new RuntimeException("empty PNG w=" + w + " h=" + h);
        return result;
    }

    private static Object resolveDSA() {
        try {
            Class<?> dsaCore = Class.forName("com.mojang.blaze3d.opengl.DirectStateAccess$Core");
            for (Field f : dsaCore.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    try { f.setAccessible(true); Object v = f.get(null); if (v != null) return v; } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        try {
            Class<?> dsaEmu = Class.forName("com.mojang.blaze3d.opengl.DirectStateAccess$Emulated");
            for (Field f : dsaEmu.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    try { f.setAccessible(true); Object v = f.get(null); if (v != null) return v; } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        try {
            Class<?> dsaIface = Class.forName("com.mojang.blaze3d.opengl.DirectStateAccess");
            for (Method m : dsaIface.getMethods()) {
                if ((m.getName().equals("getInstance") || m.getName().equals("instance")) && m.getParameterCount() == 0) {
                    try { m.setAccessible(true); return m.invoke(null); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        try {
            Object renderSystem = null;
            for (Method m : Class.forName("com.mojang.blaze3d.systems.RenderSystem").getMethods()) {
                if (m.getName().equals("getDevice") && m.getParameterCount() == 0) {
                    try { m.setAccessible(true); renderSystem = m.invoke(null); break; } catch (Exception ignored) {}
                }
            }
            if (renderSystem != null) {
                for (Method m : renderSystem.getClass().getMethods()) {
                    if (m.getName().equals("directStateAccess") && m.getParameterCount() == 0) {
                        try { m.setAccessible(true); return m.invoke(renderSystem); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static byte[] pixelsToPng(ByteBuffer bb, int w, int h) throws Exception {
        bb.rewind();
        int[] raw = new int[w * h];
        for (int i = 0; i < raw.length; i++) {
            int r = bb.get() & 0xFF;
            int g = bb.get() & 0xFF;
            int b = bb.get() & 0xFF;
            int a = bb.get() & 0xFF;
            raw[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        int[] flipped = new int[w * h];
        for (int y2 = 0; y2 < h; y2++) {
            for (int x2 = 0; x2 < w; x2++) {
                flipped[y2 * w + x2] = raw[(h - 1 - y2) * w + x2];
            }
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, w, h, flipped, 0, w);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        byte[] result = baos.toByteArray();
        if (result.length == 0) throw new RuntimeException("empty PNG w=" + w + " h=" + h);
        return result;
    }

    private static byte[] readFboDirect(int fboId, int w, int h, Object fb) throws Exception {
        if (!ReflectionCache.LWJGL3) { try { Class.forName("org.lwjgl.opengl.Display").getMethod("makeCurrent").invoke(null); } catch (Exception ignored) {} }
        Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
        int GL_RGBA = gl11.getDeclaredField("GL_RGBA").getInt(null);
        int GL_UB = gl11.getDeclaredField("GL_UNSIGNED_BYTE").getInt(null);
        for (Method m : gl11.getMethods()) { if (m.getName().equals("glFinish") && m.getParameterCount() == 0) { try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}; break; } }
        // Read from the render target's own FBO: bind it as the read
        // framebuffer and select its colour attachment. glReadBuffer only
        // takes GL_FRONT/GL_BACK for the default framebuffer; on an FBO it
        // must name an attachment, and leaving the default BACK selection in
        // place returned the untouched back buffer (blank screenshots).
        int prevReadFbo = 0;
        int prevReadBuffer = GL_BACK;
        try {
            for (Method m : gl11.getMethods()) {
                if (m.getName().equals("glGetInteger") && m.getParameterCount() == 1) {
                    try { m.setAccessible(true); Integer buf = (Integer) m.invoke(null, GL_READ_BUFFER); if (buf != null) prevReadBuffer = buf; } catch (Exception ignored) {}
                    break;
                }
            }
            for (Method m : gl11.getMethods()) {
                if (m.getName().equals("glGetInteger") && m.getParameterCount() == 1) {
                    try { m.setAccessible(true); Integer bound = (Integer) m.invoke(null, GL_READ_FRAMEBUFFER_BINDING); if (bound != null) prevReadFbo = bound; } catch (Exception ignored) {}
                    break;
                }
            }
            Method bindFramebuffer = glBindFramebufferMethod();
            if (bindFramebuffer != null) bindFramebuffer.invoke(null, GL_READ_FRAMEBUFFER, fboId);
            for (Method m : gl11.getMethods()) {
                if (m.getName().equals("glReadBuffer") && m.getParameterCount() == 1) { try { m.setAccessible(true); m.invoke(null, GL_COLOR_ATTACHMENT0); } catch (Exception ignored) {}; break; }
            }
        } catch (Exception ignored) {}
        boolean ok = false;
        try {
            for (Method m : gl11.getMethods()) { if (m.getName().equals("glFinish") && m.getParameterCount() == 0) { try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}; break; } }
            ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
            for (Method m : gl11.getMethods()) {
                if (m.getName().equals("glReadPixels") && m.getParameterCount() == 7) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts[6] == java.nio.ByteBuffer.class) { m.setAccessible(true); m.invoke(null, 0, 0, w, h, GL_RGBA, GL_UB, bb); ok = true; break; }
                }
            }
            if (!ok) throw new RuntimeException("glReadPixels not found");
            bb.rewind(); int[] raw = new int[w * h];
            for (int i = 0; i < raw.length; i++) { int r = bb.get() & 0xFF, g = bb.get() & 0xFF, b = bb.get() & 0xFF, a = bb.get() & 0xFF; raw[i] = (a << 24) | (r << 16) | (g << 8) | b; }
            int[] flipped = new int[w * h];
            for (int y2 = 0; y2 < h; y2++) for (int x2 = 0; x2 < w; x2++) flipped[y2 * w + x2] = raw[(h - 1 - y2) * w + x2];
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); img.setRGB(0, 0, w, h, flipped, 0, w);
            ByteArrayOutputStream baos = new ByteArrayOutputStream(); ImageIO.write(img, "png", baos); byte[] result = baos.toByteArray();
            if (result.length == 0) throw new RuntimeException("empty PNG from FBO read"); return result;
        } finally {
            // Restore the previous read framebuffer so the game keeps
            // rendering into whatever it had bound.
            try {
                Method bindFramebuffer = glBindFramebufferMethod();
                if (bindFramebuffer != null) bindFramebuffer.invoke(null, GL_READ_FRAMEBUFFER, prevReadFbo);
                for (Method m : gl11.getMethods()) {
                    if (m.getName().equals("glReadBuffer") && m.getParameterCount() == 1) { try { m.setAccessible(true); m.invoke(null, prevReadBuffer); } catch (Exception ignored) {}; break; }
                }
            } catch (Exception ignored) {}
        }
    }

    private static final int GL_BACK = 0x0405;
    private static final int GL_READ_BUFFER = 0x0C02;
    private static final int GL_READ_FRAMEBUFFER = 0x8CA8;
    private static final int GL_READ_FRAMEBUFFER_BINDING = 0x8CAA;
    private static final int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    private static Method glBindFramebufferCached = null;
    private static boolean glBindFramebufferResolved = false;

    /** glBindFramebuffer(target, framebuffer) from GL30/GL21/GL11, or null. */
    private static Method glBindFramebufferMethod() {
        if (glBindFramebufferResolved) return glBindFramebufferCached;
        glBindFramebufferResolved = true;
        for (String cls : new String[]{"org.lwjgl.opengl.GL30", "org.lwjgl.opengl.GL21"}) {
            try {
                for (Method m : Class.forName(cls).getMethods()) {
                    if (m.getName().equals("glBindFramebuffer") && m.getParameterCount() == 2) {
                        m.setAccessible(true);
                        glBindFramebufferCached = m;
                        return m;
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    /** True when the target carries GpuTexture objects (MC 1.21.5+ layout). */
    private static boolean hasGpuTextureField(Object target) {
        for (Field f : ReflectionCache.getAllFields(target.getClass())) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            String tn = f.getType().getName();
            if (tn.contains("GpuTexture") || tn.contains("GlTexture")) return true;
        }
        return false;
    }

    /** True when the name is a live GL framebuffer (not a guessed field value). */
    private static boolean isFramebufferName(int id) {
        Object r = glQuery("glIsFramebuffer", id);
        return r instanceof Boolean && (Boolean) r;
    }

    /** True when the name is a live GL texture. */
    private static boolean isTextureName(int id) {
        Object r = glQuery("glIsTexture", id);
        return r instanceof Boolean && (Boolean) r;
    }

    /** glIsX(id) from GL30/GL21/GL11, or null when the entry point is absent. */
    private static Object glQuery(String name, int id) {
        try {
            for (String cls : new String[]{"org.lwjgl.opengl.GL30", "org.lwjgl.opengl.GL21",
                    "org.lwjgl.opengl.GL12", "org.lwjgl.opengl.GL11"}) {
                try {
                    for (Method m : Class.forName(cls).getMethods()) {
                        if (m.getName().equals(name) && m.getParameterCount() == 1) {
                            m.setAccessible(true);
                            return m.invoke(null, id);
                        }
                    }
                } catch (ClassNotFoundException ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** The named int field on the object or its superclasses, or 0. */
    private static int getIntFieldByName(Object obj, String... names) {
        for (Field f : ReflectionCache.getAllFields(obj.getClass())) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            for (String name : names) {
                if (!f.getName().equals(name)) continue;
                try { f.setAccessible(true); return f.getInt(obj); } catch (Exception ignored) {}
            }
        }
        return 0;
    }

    private static long getAddressOfBuffer(ByteBuffer bb) throws Exception {
        try {
            Class<?> muClass = Class.forName("org.lwjgl.system.MemoryUtil");
            for (Method m : muClass.getMethods()) {
                if (m.getName().equals("memAddress") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == java.nio.ByteBuffer.class) {
                    m.setAccessible(true);
                    return (Long) m.invoke(null, bb);
                }
            }
        } catch (Exception ignored) {}
        throw new RuntimeException("Cannot get buffer address: MemoryUtil.memAddress not found");
    }

    private static void suppressGlDebug(boolean suppress) {
        if (!hasCurrentGlContext()) return;
        try {
            Class<?> gl43 = Class.forName("org.lwjgl.opengl.GL43");
            int GL_DEBUG_OUTPUT = gl43.getDeclaredField("GL_DEBUG_OUTPUT").getInt(null);
            Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
            if (suppress) {
                for (Method m : gl11.getMethods()) {
                    if (m.getName().equals("glDisable") && m.getParameterCount() == 1) {
                        m.setAccessible(true); m.invoke(null, GL_DEBUG_OUTPUT); break;
                    }
                }
            } else {
                for (Method m : gl11.getMethods()) {
                    if (m.getName().equals("glEnable") && m.getParameterCount() == 1) {
                        m.setAccessible(true); m.invoke(null, GL_DEBUG_OUTPUT); break;
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private static byte[] readTextureViaGetTexImageFrom(Class<?> glClass, int texId, int w, int h) throws Exception {
        int GL_TEXTURE_2D = glClass.getDeclaredField("GL_TEXTURE_2D").getInt(null);
        int GL_RGBA = glClass.getDeclaredField("GL_RGBA").getInt(null);
        int GL_UNSIGNED_BYTE = glClass.getDeclaredField("GL_UNSIGNED_BYTE").getInt(null);
        int prevTex = 0;
        for (Method m : glClass.getMethods()) {
            if (m.getName().equals("glGetInteger") && m.getParameterCount() == 1) {
                try { m.setAccessible(true); prevTex = (Integer) m.invoke(null, GL_TEXTURE_2D); } catch (Exception ignored) {}
                break;
            }
        }
        for (Method m : glClass.getMethods()) {
            if (m.getName().equals("glBindTexture") && m.getParameterCount() == 2) {
                try { m.setAccessible(true); m.invoke(null, GL_TEXTURE_2D, texId); } catch (Exception ignored) {}
                break;
            }
        }
        for (Method m : glClass.getMethods()) {
            if (m.getName().equals("glFinish") && m.getParameterCount() == 0) {
                try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}
                break;
            }
        }
        ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
        for (Method m : glClass.getMethods()) {
            if (m.getName().equals("glGetTexImage")) {
                m.setAccessible(true);
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 5 && pts[4] == java.nio.ByteBuffer.class) {
                    m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, bb);
                } else if (pts.length == 5 && pts[4] == long.class) {
                    m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, getAddressOfBuffer(bb));
                } else if (pts.length == 6) {
                    Object[] args = new Object[6];
                    args[0] = GL_TEXTURE_2D; args[1] = 0; args[2] = GL_RGBA; args[3] = GL_UNSIGNED_BYTE;
                    if (pts[4] == int.class) args[4] = 0; else args[4] = 0L;
                    if (pts[5] == java.nio.ByteBuffer.class) args[5] = bb;
                    else if (pts[5] == long.class) args[5] = getAddressOfBuffer(bb);
                    m.invoke(null, args);
                } else if (pts.length == 5 && pts[4].isArray() && pts[4].getComponentType() == float.class) {
                    float[] floatBuf = new float[w * h * 4];
                    m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, floatBuf);
                    bb = ByteBuffer.allocate(w * h * 4);
                    for (float fv : floatBuf) bb.put((byte) (fv * 255));
                    bb.rewind();
                } else {
                    throw new RuntimeException("glGetTexImage sig mismatch: " + java.util.Arrays.toString(pts));
                }
                for (Method bm : glClass.getMethods()) {
                    if (bm.getName().equals("glBindTexture") && bm.getParameterCount() == 2) {
                        try { bm.setAccessible(true); bm.invoke(null, GL_TEXTURE_2D, prevTex); } catch (Exception ignored) {}
                        break;
                    }
                }
                return pixelsToPng(bb, w, h);
            }
        }
        throw new RuntimeException("glGetTexImage not found in " + glClass.getName());
    }

    private static byte[] readTextureViaGetTexImage(int texId, int w, int h) throws Exception {
        if (!ReflectionCache.LWJGL3) {
            try {
                Class<?> displayClass = Class.forName("org.lwjgl.opengl.Display");
                try { displayClass.getMethod("makeCurrent").invoke(null); } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        }
        Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
        int GL_TEXTURE_2D = gl11.getDeclaredField("GL_TEXTURE_2D").getInt(null);
        int GL_RGBA = gl11.getDeclaredField("GL_RGBA").getInt(null);
        int GL_UNSIGNED_BYTE = gl11.getDeclaredField("GL_UNSIGNED_BYTE").getInt(null);

        int prevTex = 0;
        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glGetInteger") && m.getParameterCount() == 1) {
                try { m.setAccessible(true); prevTex = (Integer) m.invoke(null, GL_TEXTURE_2D); } catch (Exception ignored) {}
                break;
            }
        }

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glBindTexture") && m.getParameterCount() == 2) {
                try { m.setAccessible(true); m.invoke(null, GL_TEXTURE_2D, texId); } catch (Exception ignored) {}
                break;
            }
        }

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glFinish") && m.getParameterCount() == 0) {
                try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}
                break;
            }
        }

        ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
        boolean gotPixels = false;
        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glGetTexImage")) {
                try {
                    m.setAccessible(true);
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 5 && pts[4] == java.nio.ByteBuffer.class) {
                        m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, bb);
                        gotPixels = true;
                    } else if (pts.length == 5 && pts[4] == long.class) {
                        long addr = getAddressOfBuffer(bb);
                        m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, addr);
                        gotPixels = true;
                    } else if (pts.length == 6) {
                        Object[] args = new Object[6];
                        args[0] = GL_TEXTURE_2D; args[1] = 0; args[2] = GL_RGBA; args[3] = GL_UNSIGNED_BYTE;
                        if (pts[4] == int.class) args[4] = 0; else args[4] = 0L;
                        if (pts[5] == java.nio.ByteBuffer.class) args[5] = bb;
                        else if (pts[5] == long.class) args[5] = getAddressOfBuffer(bb);
                        m.invoke(null, args);
                        gotPixels = true;
                    } else {
                        if (pts.length == 5 && pts[4].isArray() && pts[4].getComponentType() == float.class) {
                            float[] floatBuf = new float[w * h * 4];
                            m.invoke(null, GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, floatBuf);
                            bb = ByteBuffer.allocate(w * h * 4);
                            for (float fv : floatBuf) bb.put((byte) (fv * 255));
                            bb.rewind();
                            gotPixels = true;
                        } else {
                            ReflectionHelper.dbgR("readTexImg: glGetTexImage sig mismatch: " + java.util.Arrays.toString(pts));
                        }
                    }
                } catch (Exception e) {
                    ReflectionHelper.dbgR("readTexImg: glGetTexImage failed: " + e.getMessage());
                }
                break;
            }
        }
        if (!gotPixels) throw new RuntimeException("glGetTexImage method not found");

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glBindTexture") && m.getParameterCount() == 2) {
                try { m.setAccessible(true); m.invoke(null, GL_TEXTURE_2D, prevTex); } catch (Exception ignored) {}
                break;
            }
        }

        return pixelsToPng(bb, w, h);
    }

    private static void doGlReadPixels(int x, int y, int w, int h, ByteBuffer bb, int fboId) throws Exception {
        if (!ReflectionCache.LWJGL3) {
            try {
                Class<?> displayClass = Class.forName("org.lwjgl.opengl.Display");
                try { displayClass.getMethod("makeCurrent").invoke(null); } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        }
        Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
        int GL_RGBA = gl11.getDeclaredField("GL_RGBA").getInt(null);
        int GL_UB = gl11.getDeclaredField("GL_UNSIGNED_BYTE").getInt(null);

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glFinish") && m.getParameterCount() == 0) {
                try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}
                break;
            }
        }

        if (fboId > 0) {
            try {
                Class<?> gl30 = Class.forName("org.lwjgl.opengl.GL30");
                int GL_READ_FRAMEBUFFER = gl30.getDeclaredField("GL_READ_FRAMEBUFFER").getInt(null);
                for (Method m : gl30.getMethods()) {
                    if (m.getName().equals("glBindFramebuffer") && m.getParameterCount() == 2) {
                        try { m.setAccessible(true); m.invoke(null, GL_READ_FRAMEBUFFER, fboId);
                            } catch (Exception ignored) {}
                        break;
                    }
                }
            } catch (ClassNotFoundException e) {
                try {
                    Class<?> gl21 = Class.forName("org.lwjgl.opengl.GL21");
                    int GL_READ_FRAMEBUFFER = gl21.getDeclaredField("GL_READ_FRAMEBUFFER").getInt(null);
                    for (Method m : gl21.getMethods()) {
                        if (m.getName().equals("glBindFramebuffer") && m.getParameterCount() == 2) {
                            try { m.setAccessible(true); m.invoke(null, GL_READ_FRAMEBUFFER, fboId); } catch (Exception ignored) {}
                            break;
                        }
                    }
                } catch (Exception ignored) {}
            }
        } else {
            int GL_BACK = 0x0405;
            for (Method m : gl11.getMethods()) {
                if (m.getName().equals("glReadBuffer") && m.getParameterCount() == 1) {
                    try { m.setAccessible(true); m.invoke(null, GL_BACK); }
                    catch (Exception ignored3) {}
                    break;
                }
            }
        }

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glFinish") && m.getParameterCount() == 0) {
                try { m.setAccessible(true); m.invoke(null); } catch (Exception ignored) {}
                break;
            }
        }

        for (Method m : gl11.getMethods()) {
            if (m.getName().equals("glReadPixels") && m.getParameterCount() == 7) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts[6] == java.nio.ByteBuffer.class) {
                    try {
                        m.setAccessible(true);
                        m.invoke(null, x, y, w, h, GL_RGBA, GL_UB, bb);
                        return;
                    } catch (java.lang.reflect.InvocationTargetException ite) {
                        System.err.println("[MCP-GL] ByteBuffer invoke failed: " + ite.getCause());
                        throw ite;
                    }
                }
            }
        }
        throw new NoSuchMethodException("glReadPixels(int,int,int,int,int,int,ByteBuffer)");
    }

    private static Object findAndInvoke(Class<?> target, String name, Object[] args) throws Exception {
        for (Method m : target.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        }
        throw new NoSuchMethodException(name);
    }

    public static void cacheFrameFromRenderThread(Object mc) {
        if (System.currentTimeMillis() - cachedScreenshotTime < 1000) return;
        try {
            Object rt = getMainRenderTarget(mc);
            if (rt == null) return;
            int w = 0, h = 0;
            for (Field f : ReflectionCache.getAllFields(rt.getClass())) {
                f.setAccessible(true);
                if (f.getType() == int.class) {
                    try { int v = f.getInt(rt); if (v > 0) { if (w == 0) w = v; else if (h == 0) h = v; } } catch (Exception ignored) {}
                }
                if (f.getName().equals("height") && f.getType() == int.class) { try { h = f.getInt(rt); } catch (Exception ignored) {} }
            }
            if (w <= 0 || h <= 0) return;
            if (!hasCurrentGlContext()) return;
            suppressGlDebug(true);
            byte[] result = null;
            try {
                result = takeGlScreenshot0(mc, w, h);
            } catch (Exception ignored) {} finally { suppressGlDebug(false); }
            if (result != null && result.length > 0) {
                cachedScreenshot = result;
                cachedScreenshotTime = System.currentTimeMillis();
                if (System.currentTimeMillis() - lastCacheFrameLog > 30000) { ReflectionHelper.dbg("cacheFrame: cached " + result.length + " bytes via takeGl"); lastCacheFrameLog = System.currentTimeMillis(); }
            }
        } catch (Exception e) { if (System.currentTimeMillis() - lastCacheFrameLog > 5000) { ReflectionHelper.dbg("cacheFrame: " + e.getMessage()); lastCacheFrameLog = System.currentTimeMillis(); } }
    }

    public static void setVideoCaptureActive(boolean v) { videoCaptureActive = v; }
    public static boolean isVideoCaptureActive() { return videoCaptureActive; }

    public static byte[] captureFrameJpeg(Object mc) {
        try {
            if (!hasCurrentGlContext()) return null;
            updateSkyColor(mc);
            int w = ReflectionHelper.getGlfwWindowSize(mc, true);
            int h = ReflectionHelper.getGlfwWindowSize(mc, false);
            if (w <= 0 || h <= 0) return null;
            ByteBuffer bb = ByteBuffer.allocateDirect(w * h * 4);
            doGlReadPixels(0, 0, w, h, bb, 0);
            bb.rewind();
            int sc = cachedSkyColor;
            int skyR = (sc >> 16) & 0xFF, skyG = (sc >> 8) & 0xFF, skyB = sc & 0xFF;
            int replaced = 0;
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = bb.get() & 0xFF;
                    int g = bb.get() & 0xFF;
                    int b = bb.get() & 0xFF;
                    int a = bb.get() & 0xFF;
                    if (a < 16) {
                        r = skyR; g = skyG; b = skyB;
                        replaced++;
                    }
                    img.setRGB(x, h - 1 - y, (r << 16) | (g << 8) | b);
                }
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(img, "jpg", baos);
            return baos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    public static void tickVideoCapture(Object mc) {
        if (!videoCaptureActive) return;
        if (++videoFrameCounter % VIDEO_FRAME_SKIP != 0) return;
        try {
            byte[] jpeg = captureFrameJpeg(mc);
            if (jpeg != null && jpeg.length > 0) {
                ReflectionHelper.dbg("video: captured frame " + jpeg.length + " bytes (no WS client to send)");
            }
        } catch (Exception e) {
            ReflectionHelper.dbg("video: " + e.getMessage());
        }
    }

    private static void updateSkyColor(Object mc) {
        try {
            if (!skyColorPathChecked) {
                skyColorPathChecked = true;
                if (trySkyViaRenderState(mc)) skyColorPath = 1;
                else if (trySkyViaGetSkyColorInt(mc)) skyColorPath = 2;
                else if (trySkyViaGetSkyColorVec(mc)) skyColorPath = 3;
                else skyColorPath = -1;
            }
            if (skyColorPath == 1) trySkyViaRenderState(mc);
            else if (skyColorPath == 2) trySkyViaGetSkyColorInt(mc);
            else if (skyColorPath == 3) trySkyViaGetSkyColorVec(mc);
        } catch (Exception ignored) {}
    }

    private static boolean trySkyViaRenderState(Object mc) {
        try {
            Object lr = null;
            for (Field f : mc.getClass().getDeclaredFields()) {
                if (f.getType().getSimpleName().equals("LevelRenderer") || f.getType().getSimpleName().equals("WorldRenderer")) {
                    f.setAccessible(true); lr = f.get(mc); break;
                }
            }
            if (lr == null) return false;
            Object lrs = null;
            for (Field f : lr.getClass().getDeclaredFields()) {
                if (f.getType().getSimpleName().equals("LevelRenderState")) { f.setAccessible(true); lrs = f.get(lr); break; }
            }
            if (lrs == null) return false;
            Object srs = null;
            for (Field f : lrs.getClass().getDeclaredFields()) {
                if (f.getType().getSimpleName().equals("SkyRenderState")) { f.setAccessible(true); srs = f.get(lrs); break; }
            }
            if (srs == null) return false;
            for (Field f : srs.getClass().getDeclaredFields()) {
                if (f.getName().equals("skyColor") && f.getType() == int.class) {
                    f.setAccessible(true);
                    int c = f.getInt(srs);
                    if (c != 0) cachedSkyColor = c;
                    return true;
                }
            }
            return false;
        } catch (Exception e) { return false; }
    }

    private static boolean trySkyViaGetSkyColorInt(Object mc) {
        try {
            Object level = getLevelFromMc(mc);
            if (level == null) return false;
            for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
                if (m.getName().equals("getSkyColor") && m.getParameterCount() == 2 && m.getReturnType() == int.class) {
                    m.setAccessible(true);
                    Object pos = ReflectionCache.getPlayer(mc);
                    Object partialTick = getPartialTick(mc);
                    if (pos == null) return true;
                    int c = (int) m.invoke(level, pos, partialTick instanceof Float ? (Float) partialTick : 0f);
                    if (c != 0) cachedSkyColor = c;
                    return true;
                }
            }
            return false;
        } catch (Exception e) { return false; }
    }

    private static boolean trySkyViaGetSkyColorVec(Object mc) {
        try {
            Object level = getLevelFromMc(mc);
            if (level == null) return false;
            for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
                String n = m.getName();
                if ((n.equals("getSkyColor") || n.equals("func_228318_a_") || n.equals("m_171660_"))
                        && m.getParameterCount() == 2 && m.getReturnType().getSimpleName().matches("Vec3|Vector3d|Vector3f")) {
                    m.setAccessible(true);
                    Object player = ReflectionCache.getPlayer(mc);
                    if (player == null) return true;
                    float tick = 0f;
                    try {
                        for (Method pt : mc.getClass().getMethods()) {
                            if (pt.getName().equals("getDeltaTracker") || pt.getName().equals("getTickDelta")) {
                                Object dt = pt.invoke(mc);
                                if (dt != null) { for (Method gf : dt.getClass().getMethods()) { if (gf.getName().equals("getGameTimeDeltaPartialTick") || gf.getName().equals("getTickDelta")) { Object r = gf.invoke(dt); if (r instanceof Float) tick = (Float) r; break; } } break; }
                            }
                        }
                    } catch (Exception ignored) {}
                    Class<?>[] pts = m.getParameterTypes();
                    Object arg0 = player;
                    if (pts[0].getSimpleName().equals("Vec3") || pts[0].getSimpleName().equals("Vector3d")) {
                        double px = ReflectionCache.getDouble(player, "getX", "posX"), py = ReflectionCache.getDouble(player, "getEyeY", "posY") + 1, pz = ReflectionCache.getDouble(player, "getZ", "posZ");
                        arg0 = pts[0].getConstructor(double.class, double.class, double.class).newInstance(px, py, pz);
                    } else if (pts[0].getSimpleName().equals("BlockPos")) {
                        int px = (int) ReflectionCache.getDouble(player, "getX", "posX"), py = (int)(ReflectionCache.getDouble(player, "getEyeY", "posY") + 1), pz = (int) ReflectionCache.getDouble(player, "getZ", "posZ");
                        arg0 = pts[0].getConstructor(int.class, int.class, int.class).newInstance(px, py, pz);
                    }
                    Object result = m.invoke(level, arg0, tick);
                    if (result != null) {
                        double x = ReflectionCache.getDouble(result, "x", "field_72450_a"), y = ReflectionCache.getDouble(result, "y", "field_72448_b"), z = ReflectionCache.getDouble(result, "z", "field_72449_c");
                        int r = (int)(x * 255), g = (int)(y * 255), b = (int)(z * 255);
                        cachedSkyColor = (r << 16) | (g << 8) | b;
                    }
                    return true;
                }
            }
            return false;
        } catch (Exception e) { return false; }
    }

    private static Object getLevelFromMc(Object mc) {
        try { return ReflectionCache.getLevel(mc); } catch (Exception ignored) {}
        return null;
    }

    private static Object getPartialTick(Object mc) {
        try {
            for (Method m : mc.getClass().getMethods()) {
                if (m.getName().equals("getDeltaTracker") && m.getParameterCount() == 0) {
                    Object dt = m.invoke(mc);
                    if (dt != null) { for (Method gf : dt.getClass().getMethods()) { if (gf.getName().equals("getGameTimeDeltaPartialTick") && m.getParameterCount() == 0) return gf.invoke(dt); } }
                }
            }
            for (Method m : mc.getClass().getMethods()) {
                if ((m.getName().equals("getTickDelta") || m.getName().equals("getPartialTick")) && m.getParameterCount() == 0) return m.invoke(mc);
            }
        } catch (Exception ignored) {}
        return 0f;
    }

    /**
     * Runtime names of {@code Minecraft.getMainRenderTarget()}, tried in order.
     * Forge renames it per mapping era: SRG {@code m_91385_} for 1.17.1-1.20.4
     * production (the same id in every official mapping of that range), Mojang
     * names from 1.20.5 on, and Fabric's intermediary {@code method_1522} in
     * production. One list keeps the lookup in one place.
     */
    private static final String[] MAIN_RENDER_TARGET_GETTERS = {"getMainRenderTarget", "m_91385_", "method_1522"};

    private static Object getMainRenderTarget(Object mc) {
        // Without the SRG name every capture on Forge 1.17.1-1.20.4 fell through
        // to the shape probes below, which is how blank frames were produced.
        for (String name : MAIN_RENDER_TARGET_GETTERS) {
            try { return mc.getClass().getMethod(name).invoke(mc); } catch (Exception ignored) {}
        }
        Method discovered = ReflectionCache.getDiscoveredMethod("getMainRenderTarget");
        if (discovered != null) { try { discovered.setAccessible(true); return discovered.invoke(mc); } catch (Exception ignored) {} }
        // Named render target class: take the first 0-arg accessor whose return
        // type is one. Every type-named candidate is tried here before any
        // instance probe runs below, so a coincidental match cannot win against
        // a real render target.
        List<Method> accessors = new ArrayList<>();
        for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
            if (m.getParameterCount() == 0 && m.getReturnType() != void.class && !m.getReturnType().isPrimitive()) {
                String rtName = m.getReturnType().getName();
                if (rtName.contains("RenderTarget") || rtName.contains("Framebuffer") || rtName.contains("FrameBuffer")) {
                    try { m.setAccessible(true); return m.invoke(mc); } catch (Exception ignored) {}
                }
                accessors.add(m);
            }
        }
        // Opaque class name (intermediary): recognise the instance.
        for (Method m : accessors) {
            try {
                m.setAccessible(true);
                Object candidate = m.invoke(mc);
                if (isRenderTargetInstance(candidate)) return candidate;
            } catch (Exception ignored) {}
        }
        ReflectionHelper.dbg("getMainRenderTarget: unresolved on " + mc.getClass().getName()
                + " (no known name and no render-target-shaped accessor)");
        return null;
    }

    /**
     * True for a render-target-like type without relying on class or field
     * names, which are opaque on intermediary runtimes: the type carries a
     * GpuTexture (1.21.5+) or an int field whose value glIsFramebuffer
     * accepts (1.17-1.21.4). Requires a live GL context, so this is only
     * reached from the render thread.
     */
    private static boolean isRenderTargetType(Class<?> clazz) {
        for (Field f : ReflectionCache.getAllFields(clazz)) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            Class<?> t = f.getType();
            if (t.getName().contains("GpuTexture") || t.getName().contains("GlTexture")) return true;
            if (t == int.class) {
                String n = f.getName();
                // Cheap name wins first (Mojang/SRG runtimes); otherwise the
                // field is only probeable once we have an instance, which the
                // caller supplies through isRenderTargetInstance.
                if (n.equals("frameBufferId") || n.equals("framebufferId") || n.equals("colorTextureId")
                        || n.equals("f_83920_") || n.equals("f_83923_")) return true;
            }
        }
        return false;
    }

    /**
     * Instance-level companion to {@link #isRenderTargetType}: accepts the
     * type when its int fields name both a live GL framebuffer and a live GL
     * texture, which is what a pre-1.21.5 RenderTarget holds. One framebuffer
     * name alone is not enough: an arbitrary object whose int field happened
     * to equal a live name was accepted, and the capture then read an
     * unrelated, empty FBO into a blank frame. Types carrying GpuTexture
     * objects are recognised structurally instead (no GL liveness check).
     */
    private static boolean isRenderTargetInstance(Object candidate) {
        if (candidate == null) return false;
        if (isRenderTargetType(candidate.getClass())) return true;
        boolean framebuffer = false, texture = false;
        for (Field f : ReflectionCache.getAllFields(candidate.getClass())) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            try {
                f.setAccessible(true);
                int value = f.getInt(candidate);
                framebuffer |= isFramebufferName(value);
                texture |= isTextureName(value);
            } catch (Exception ignored) {}
        }
        return framebuffer && texture;
    }
}
