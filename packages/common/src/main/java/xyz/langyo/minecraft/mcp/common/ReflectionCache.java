package xyz.langyo.minecraft.mcp.common;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ReflectionCache {

    private static final Map<Class<?>, List<Method>> methodCache = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Field>> fieldCache = new ConcurrentHashMap<>();

    private static Class<?> glfwClass, gl11Class, gl30Class, displayClass, mcClass;
    private static Method mcGetInstanceMethod;
    private static volatile Object cachedMcInstance;
    private static Method glfwSetInputModeMethod, glfwSetCursorPosMethod;
    private static int GLFW_CURSOR, GLFW_CURSOR_NORMAL, GLFW_CURSOR_DISABLED;
    private static volatile boolean classCacheInit = false;

    private static final Map<String, Field> discoveredFields = new ConcurrentHashMap<>();
    private static final Map<String, Method> discoveredMethods = new ConcurrentHashMap<>();
    private static volatile boolean fieldsDiscovered = false;

    // 26.2 moved the open screen and the method that replaces it from
    // Minecraft to its gui. The setter is looked up by name: the official one,
    // and the Forge SRG ids of a production game, m_91152_ from 1.17 and
    // func_147108_a before that (read from the 1.17.1 and 1.20.1 mapping
    // files). A runtime with other names keeps failing at the same places as
    // before.
    private static final String[] SCREEN_SETTER_NAMES = {"setScreen", "displayGuiScreen", "func_147108_a", "m_91152_"};
    private static final String[] SCREEN_GETTER_NAMES = {"screen", "currentScreen"};
    private static final Set<String> noScreenSetter = ConcurrentHashMap.newKeySet();
    private static volatile Field guiField;
    private static volatile int guiFieldScans = 0;
    private static volatile long guiFieldScanTime = 0;

    static final boolean LWJGL3;

    static {
        boolean v = false;
        try { Class.forName("org.lwjgl.glfw.GLFW"); v = true; } catch (ClassNotFoundException e) {}
        LWJGL3 = v;
    }

    private ReflectionCache() {}

    static void initClassCache() {
        if (classCacheInit) return;
        try {
            try { mcClass = Class.forName("net.minecraft.client.Minecraft"); } catch (Exception ignored) {}
            if (mcClass == null) try { mcClass = Class.forName("net.minecraft.client.MinecraftClient"); } catch (Exception ignored) {}
            // Production Fabric (MC 1.14-1.21.11) runs Minecraft under
            // intermediary names: neither the Mojang nor the Yarn class name
            // exists at runtime, only net.minecraft.class_310. Without this
            // lookup every tool fails with "Failed to get Minecraft instance"
            // even though the game is fully loaded (issue #75).
            if (mcClass == null) try { mcClass = Class.forName("net.minecraft.class_310"); } catch (Exception ignored) {}
            if (mcClass != null) {
                try { mcGetInstanceMethod = mcClass.getMethod("getInstance"); } catch (Exception ignored) {}
                if (mcGetInstanceMethod == null) try { mcGetInstanceMethod = mcClass.getMethod("getMinecraft"); } catch (Exception ignored) {}
                if (mcGetInstanceMethod == null) {
                    for (Method m : mcClass.getMethods()) {
                        if (Modifier.isStatic(m.getModifiers()) && m.getReturnType() == mcClass && m.getParameterCount() == 0) {
                            mcGetInstanceMethod = m; break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        try { glfwClass = Class.forName("org.lwjgl.glfw.GLFW"); } catch (Exception ignored) {}
        try { gl11Class = Class.forName("org.lwjgl.opengl.GL11"); } catch (Exception ignored) {}
        try { gl30Class = Class.forName("org.lwjgl.opengl.GL30"); } catch (Exception ignored) {}
        try { displayClass = Class.forName("org.lwjgl.opengl.Display"); } catch (Exception ignored) {}
        if (glfwClass != null) {
            try {
                GLFW_CURSOR = glfwClass.getDeclaredField("GLFW_CURSOR").getInt(null);
                GLFW_CURSOR_NORMAL = glfwClass.getDeclaredField("GLFW_CURSOR_NORMAL").getInt(null);
                GLFW_CURSOR_DISABLED = glfwClass.getDeclaredField("GLFW_CURSOR_DISABLED").getInt(null);
                try { glfwSetInputModeMethod = glfwClass.getMethod("glfwSetInputMode", long.class, int.class, int.class); } catch (Exception ignored) {}
                try { glfwSetCursorPosMethod = glfwClass.getMethod("glfwSetCursorPos", long.class, double.class, double.class); } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        }
        classCacheInit = true;
    }

    static boolean isLwjgl3() { return LWJGL3; }

    static Class<?> getGlfwClass() { return glfwClass; }
    static Class<?> getGl11Class() { return gl11Class; }
    static Class<?> getGl30Class() { return gl30Class; }
    static Class<?> getDisplayClass() { return displayClass; }
    static Class<?> getMcClass() { return mcClass; }
    static Method getMcGetInstanceMethod() { return mcGetInstanceMethod; }
    static Method getGlfwSetInputModeMethod() { return glfwSetInputModeMethod; }
    static Method getGlfwSetCursorPosMethod() { return glfwSetCursorPosMethod; }
    static int getGlfwCursor() { return GLFW_CURSOR; }
    static int getGlfwCursorNormal() { return GLFW_CURSOR_NORMAL; }
    static int getGlfwCursorDisabled() { return GLFW_CURSOR_DISABLED; }

    public static void setMinecraftInstance(Object instance) {
        cachedMcInstance = instance;
        if (instance != null) {
            if (mcClass == null) mcClass = instance.getClass();
            if (mcGetInstanceMethod == null) {
                try { mcGetInstanceMethod = mcClass.getMethod("getInstance"); } catch (Exception ignored) {}
                if (mcGetInstanceMethod == null) try { mcGetInstanceMethod = mcClass.getMethod("getMinecraft"); } catch (Exception ignored) {}
                if (mcGetInstanceMethod == null) {
                    for (Method m : mcClass.getMethods()) {
                        if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getReturnType() == mcClass && m.getParameterCount() == 0) { mcGetInstanceMethod = m; break; }
                    }
                }
            }
            discoverFields(instance);
        }
    }

    static void discoverFields(Object mc) {
        if (fieldsDiscovered) return;
        fieldsDiscovered = true;
        try {
            Class<?> mcClazz = mc.getClass();
            List<Field> allFields = getAllFields(mcClazz);
            Map<String, List<Field>> candidates = new java.util.LinkedHashMap<>();
            candidates.put("mouseHandler", new ArrayList<>());
            candidates.put("keyboardHandler", new ArrayList<>());
            candidates.put("window", new ArrayList<>());
            candidates.put("player", new ArrayList<>());
            candidates.put("level", new ArrayList<>());
            candidates.put("gameMode", new ArrayList<>());
            candidates.put("screen", new ArrayList<>());

            for (Field f : allFields) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Class<?> ft = f.getType();
                if (ft == mcClazz) continue;
                if (ft.isPrimitive()) continue;
                if (ft.getName().startsWith("java.")) continue;

                boolean matched = false;
                try { if (isMouseHandlerType(ft)) { candidates.get("mouseHandler").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (isKeyboardHandlerType(ft)) { candidates.get("keyboardHandler").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (!matched && isWindowType(ft)) { candidates.get("window").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (!matched && isPlayerType(ft)) { candidates.get("player").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (!matched && isLevelType(ft)) { candidates.get("level").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (!matched && isGameModeType(ft)) { candidates.get("gameMode").add(f); matched = true; } } catch (Throwable ignored) {}
                try { if (!matched && isScreenType(ft)) { candidates.get("screen").add(f); } } catch (Throwable ignored) {}
            }

            Set<Field> used = new HashSet<>();
            for (Map.Entry<String, List<Field>> entry : candidates.entrySet()) {
                for (Field f : entry.getValue()) {
                    if (used.add(f)) {
                        discoveredFields.put(entry.getKey(), f);
                        dbg("discovered " + entry.getKey() + " field: " + f.getName() + " type=" + f.getType().getName());
                        break;
                    }
                }
            }

            for (Method m : getAllMethods(mcClazz)) {
                if (m.getParameterCount() == 0 && m.getReturnType() != void.class) {
                    String rtName = m.getReturnType().getName();
                    if (!discoveredMethods.containsKey("getMainRenderTarget")
                            && (rtName.contains("RenderTarget") || rtName.contains("Framebuffer") || rtName.contains("FrameBuffer"))) {
                        discoveredMethods.put("getMainRenderTarget", m);
                        dbg("discovered getMainRenderTarget: " + m.getName() + " ret=" + rtName);
                    }
                }
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == Runnable.class
                        && !m.getName().startsWith("lambda$")) {
                    if (!discoveredMethods.containsKey("execute")) {
                        discoveredMethods.put("execute", m);
                        dbg("discovered execute: " + m.getName());
                    }
                }
            }
        } catch (Exception e) {
            dbg("discoverFields failed: " + e.getMessage());
        }
    }

    private static void dbg(String msg) {
    }

    static Field getDiscoveredField(String name) { return discoveredFields.get(name); }
    static Method getDiscoveredMethod(String name) { return discoveredMethods.get(name); }

    private static boolean isPlayerType(Class<?> clazz) {
        int doubleCount = 0;
        boolean hasStringReturn = false;
        for (Method m : getAllMethods(clazz)) {
            if (m.getParameterCount() == 0) {
                if (m.getReturnType() == double.class) doubleCount++;
                if (m.getReturnType() == String.class) hasStringReturn = true;
            }
        }
        return doubleCount >= 5 && hasStringReturn;
    }

    private static boolean isLevelType(Class<?> clazz) {
        for (Method m : getAllMethods(clazz)) {
            if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) return true;
        }
        for (Method m : getAllMethods(clazz)) {
            String n = m.getName();
            if (m.getParameterCount() == 0 && (n.equals("getDifficulty") || n.equals("difficulty"))) return true;
        }
        int entityCount = 0;
        for (Method m : getAllMethods(clazz)) {
            if (m.getParameterCount() <= 1) {
                String rt = m.getReturnType().getName();
                if (rt.contains("Entity") || rt.contains("Player")) entityCount++;
            }
        }
        return entityCount >= 3;
    }

    private static boolean isScreenType(Class<?> clazz) {
        if (isScreenHolderType(clazz)) return false;
        boolean hasRender = false;
        boolean hasBoolReturn = false;
        boolean hasVoidReturn = false;
        for (Method m : getAllMethods(clazz)) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 4 && !pts[0].isPrimitive() && pts[0].getName().startsWith("net.minecraft.")
                    && pts[1] == int.class && pts[2] == int.class && pts[3] == float.class
                    && m.getReturnType() == void.class) hasRender = true;
            if (m.getParameterCount() == 0 && m.getReturnType() == boolean.class
                    && !Modifier.isStatic(m.getModifiers())) hasBoolReturn = true;
            if (m.getParameterCount() == 0 && m.getReturnType() == void.class
                    && !Modifier.isStatic(m.getModifiers())) hasVoidReturn = true;
        }
        if (hasRender) return true;
        boolean hasMouseClicked = false;
        hasBoolReturn = false;
        hasVoidReturn = false;
        for (Method m : getAllMethods(clazz)) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 3 && m.getReturnType() == boolean.class
                    && pts[0] == double.class && pts[1] == double.class && pts[2] == int.class) hasMouseClicked = true;
            if (m.getParameterCount() == 0 && m.getReturnType() == boolean.class) hasBoolReturn = true;
            if (m.getParameterCount() == 0 && m.getReturnType() == void.class) hasVoidReturn = true;
        }
        return hasMouseClicked && hasBoolReturn && hasVoidReturn;
    }

    private static boolean isMouseHandlerType(Class<?> clazz) {
        for (Method m : getAllMethods(clazz)) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 4 && pts[0] == long.class && pts[1] == int.class
                    && pts[2] == int.class && pts[3] == int.class
                    && !Modifier.isStatic(m.getModifiers())) return true;
        }
        return false;
    }

    static boolean isKeyboardHandlerType(Class<?> clazz) {
        for (Method m : getAllMethods(clazz)) {
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 5 && pts[0] == long.class && pts[1] == int.class
                    && pts[2] == int.class && pts[3] == int.class && pts[4] == int.class
                    && !Modifier.isStatic(m.getModifiers())) return true;
        }
        return false;
    }

    private static boolean isWindowType(Class<?> clazz) {
        // Same anti-misjudgment gate as WindowHelper.isWindowHolderType:
        // WorldClient (long seed + int height) and java.io.File (long
        // length) must never be discovered as the "window" field, whose
        // long values would be used as GLFW handles (issue #76 B7).
        String cn = clazz.getName();
        if (cn.startsWith("java.") || cn.contains("World") || cn.contains("Level")) return false;
        boolean hasLongReturn = false;
        boolean hasIntReturn = false;
        for (Method m : getAllMethods(clazz)) {
            if (m.getParameterCount() == 0) {
                if (m.getReturnType() == long.class) hasLongReturn = true;
                if (m.getReturnType() == int.class) hasIntReturn = true;
            }
        }
        return hasLongReturn && hasIntReturn;
    }

    private static boolean isGameModeType(Class<?> clazz) {
        for (Method m : getAllMethods(clazz)) {
            String n = m.getName();
            if (n.equals("getPlayerMode") || n.equals("getGameMode") || n.equals("getCurrentGameType")
                    || n.equals("getGameModeForPlayer")) return true;
        }
        boolean hasEnumReturn = false;
        for (Method m : getAllMethods(clazz)) {
            if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) hasEnumReturn = true;
        }
        boolean hasPlayerParam = false;
        boolean hasHandParam = false;
        for (Method m : getAllMethods(clazz)) {
            for (Class<?> pt : m.getParameterTypes()) {
                String ptn = pt.getName();
                if (ptn.contains("Player") || ptn.contains("player")) hasPlayerParam = true;
                if (ptn.contains("Hand") || ptn.contains("hand")) hasHandParam = true;
            }
        }
        return hasEnumReturn && (hasPlayerParam || hasHandParam);
    }

    static Object getMinecraftInstance() {
        if (cachedMcInstance != null) return cachedMcInstance;
        initClassCache();
        try {
            if (mcGetInstanceMethod != null) {
                Object instance = mcGetInstanceMethod.invoke(null);
                if (instance != null) { cachedMcInstance = instance; return instance; }
            }
            if (mcClass != null) {
                for (Field f : getAllFields(mcClass)) {
                    if (f.getType() == mcClass && Modifier.isStatic(f.getModifiers())) {
                        try { f.setAccessible(true); Object v = f.get(null); if (v != null) { cachedMcInstance = v; return v; } } catch (Exception ignored) {}
                    }
                }
            }
            // Diagnostic detail (issue #75): say WHICH lookups failed so a
            // broken environment is self-explanatory in tool error payloads.
            throw new RuntimeException("Minecraft instance not resolvable: class lookups for "
                + "net.minecraft.client.Minecraft / net.minecraft.client.MinecraftClient / "
                + "net.minecraft.class_310 all failed (mcClass=" + mcClass
                + ", instanceRegistered=" + (cachedMcInstance != null)
                + "). The game may still be early in startup, or this runtime uses "
                + "class names none of the probes cover.");
        } catch (Exception e) {
            throw new RuntimeException("Failed to get Minecraft instance", e);
        }
    }

    static List<Method> getAllMethods(Class<?> clazz) {
        if (clazz.getName().startsWith("org.lwjgl.") || clazz.getName().startsWith("com.mojang.blaze3d.")) {
            return collectMethods(clazz);
        }
        return methodCache.computeIfAbsent(clazz, ReflectionCache::collectMethods);
    }

    static List<Field> getAllFields(Class<?> clazz) {
        if (clazz.getName().startsWith("org.lwjgl.") || clazz.getName().startsWith("com.mojang.blaze3d.")) {
            return collectFields(clazz);
        }
        return fieldCache.computeIfAbsent(clazz, ReflectionCache::collectFields);
    }

    private static List<Method> collectMethods(Class<?> clazz) {
        List<Method> methods = new ArrayList<>();
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            for (Method m : cur.getDeclaredMethods()) methods.add(m);
            cur = cur.getSuperclass();
        }
        try {
            for (Class<?> iface : clazz.getInterfaces()) {
                for (Method m : iface.getMethods()) {
                    if (methods.stream().noneMatch(em -> em.getName().equals(m.getName())
                            && Arrays.equals(em.getParameterTypes(), m.getParameterTypes()))) {
                        methods.add(m);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return methods;
    }

    private static List<Field> collectFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            for (Field f : cur.getDeclaredFields()) fields.add(f);
            cur = cur.getSuperclass();
        }
        return fields;
    }

    static Object fieldOrNull(Object obj, String fieldName) {
        try {
            Field f = obj.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(obj);
        } catch (Exception e) { return null; }
    }

    static String invokeString(Object obj, String methodName) {
        try {
            Object r = obj.getClass().getMethod(methodName).invoke(obj);
            return r != null ? r.toString() : "";
        } catch (Exception e) { return ""; }
    }

    static Object invokeOrNull(Object obj, String methodName) {
        try { return obj.getClass().getMethod(methodName).invoke(obj); }
        catch (Exception e) { return null; }
    }

    static double getDouble(Object obj, String... names) throws Exception {
        for (String name : names) {
            try {
                for (Method m : getAllMethods(obj.getClass())) {
                    if (m.getName().equals(name) && m.getParameterCount() == 0 && (m.getReturnType() == double.class || m.getReturnType() == float.class)) {
                        m.setAccessible(true);
                        Object v = m.invoke(obj);
                        return ((Number) v).doubleValue();
                    }
                }
            } catch (Exception ignored) {}
            try {
                for (Field f : getAllFields(obj.getClass())) {
                    if (f.getName().equals(name) && (f.getType() == double.class || f.getType() == float.class)) {
                        f.setAccessible(true);
                        return f.getDouble(obj);
                    }
                }
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    static Object getPlayer(Object mc) throws Exception {
        try { return mc.getClass().getMethod("player").invoke(mc); } catch (NoSuchMethodException ignored) {}
        for (Field f : getAllFields(mc.getClass())) {
            String n = f.getName();
            // f_91074_ is the 1.17+ Forge SRG id (issue #100); the ids were
            // renumbered at 1.17, so the 1.12.2 name misses there.
            if (n.equals("player") || n.equals("thePlayer") || n.equals("field_71439_g") || n.equals("f_91074_")) {
                try { f.setAccessible(true); Object p = f.get(mc); if (p != null) return p; } catch (Exception ignored) {}
            }
        }
        Field discovered = discoveredFields.get("player");
        if (discovered != null) { try { discovered.setAccessible(true); return discovered.get(mc); } catch (Exception ignored) {} }
        return null;
    }

    static Object getLevel(Object mc) throws Exception {
        try { return mc.getClass().getMethod("level").invoke(mc); } catch (NoSuchMethodException ignored) {}
        try { return mc.getClass().getMethod("world").invoke(mc); } catch (NoSuchMethodException ignored) {}
        for (Field f : getAllFields(mc.getClass())) {
            String n = f.getName();
            // field_71441_e = theWorld in 1.12.2 and world in 1.13-1.16 SRG,
            // f_91073_ = level in the renumbered 1.17+ SRG ids (issue #100),
            // field_1687 = world in a production Fabric game
            if (n.equals("theWorld") || n.equals("field_71441_f") || n.equals("field_71441_e") || n.equals("level") || n.equals("world") || n.equals("f_91073_")
                    || n.equals("field_1687")) {
                try { f.setAccessible(true); Object v = f.get(mc); if (v != null) return v; } catch (Exception ignored) {}
            }
        }
        Field discovered = discoveredFields.get("level");
        if (discovered != null) { try { discovered.setAccessible(true); return discovered.get(mc); } catch (Exception ignored) {} }
        return null;
    }

    static Object getPlayerLevel(Object player) throws Exception {
        // m_20193_ is the 1.17+ Forge SRG id (issue #100).
        for (String name : new String[]{"level", "world", "m_20193_"}) {
            try { return player.getClass().getMethod(name).invoke(player); } catch (NoSuchMethodException ignored) {}
        }
        for (Field f : getAllFields(player.getClass())) {
            String n = f.getName();
            if (n.equals("theWorld") || n.equals("field_70170_p") || n.equals("level") || n.equals("world")) {
                try { f.setAccessible(true); Object v = f.get(player); if (v != null) return v; } catch (Exception ignored) {}
            }
        }
        for (Field f : getAllFields(player.getClass())) {
            if (!Modifier.isStatic(f.getModifiers()) && !f.getType().isPrimitive() && !f.getType().getName().startsWith("java.")) {
                try { f.setAccessible(true); Object v = f.get(player); if (v != null && isLevelType(v.getClass())) return v; } catch (Exception ignored) {}
            }
        }
        return null;
    }

    static Object getCurrentScreen(Object mc) throws Exception {
        for (Field f : getAllFields(mc.getClass())) {
            String n = f.getName();
            // field_71462_r is the screen in the SRG names up to 1.16.5,
            // f_91080_ from 1.17.1 on, and field_1755 in a production Fabric game.
            if (n.equals("currentScreen") || n.equals("screen") || n.equals("field_71462_r") || n.equals("field_175283_aN")
                    || n.equals("f_91080_") || n.equals("field_1755")) {
                try { f.setAccessible(true); return f.get(mc); } catch (Exception ignored) {}
            }
        }
        try { return mc.getClass().getMethod("screen").invoke(mc); } catch (Exception ignored) {}
        Field discovered = discoveredFields.get("screen");
        if (discovered != null) { try { discovered.setAccessible(true); return discovered.get(mc); } catch (Exception ignored) {} }
        // 26.2 keeps the screen in the gui instead of the Minecraft fields below.
        Object gui = guiScreenHolder(mc);
        if (gui != null) {
            for (String n : SCREEN_GETTER_NAMES) {
                try { return gui.getClass().getMethod(n).invoke(gui); } catch (Exception ignored) {}
            }
            for (Field f : getAllFields(gui.getClass())) {
                String n = f.getName();
                if (n.equals("screen") || n.equals("currentScreen")) {
                    try { f.setAccessible(true); return f.get(gui); } catch (Exception ignored) {}
                }
            }
        }
        for (Field f : getAllFields(mc.getClass())) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object val = f.get(mc);
                if (val != null && isScreenInstance(val)) return val;
            } catch (Exception ignored) {}
        }
        return null;
    }

    /** The object that owns the open screen: Minecraft up to 26.1, its gui from 26.2. */
    static Object getScreenHolder(Object mc) {
        if (findScreenSetter(mc.getClass(), SCREEN_SETTER_NAMES) != null) return mc;
        Object gui = guiScreenHolder(mc);
        return gui != null ? gui : mc;
    }

    /** Replaces the open screen; returns how ("setScreen", "gui.setScreen", ...) or null when there is no such method. */
    static String setScreen(Object mc, Object screen, String... names) {
        return setScreenDetail(mc, screen, names).via;
    }

    /** Outcome of a screen replacement: how it was done, or why it was not. */
    static final class ScreenSet {
        /** "setScreen", "gui.setScreen", ...; null when the screen was not replaced. */
        final String via;
        /** True when the runtime has a screen setter, even if the call failed. */
        final boolean found;
        /** Null on success, otherwise what went wrong, for the tool result. */
        final String error;

        ScreenSet(String via, boolean found, String error) {
            this.via = via;
            this.found = found;
            this.error = error;
        }
    }

    static ScreenSet setScreenDetail(Object mc, Object screen, String... names) {
        if (names.length == 0) names = SCREEN_SETTER_NAMES;
        Object holder = getScreenHolder(mc);
        Method m = findScreenSetter(holder.getClass(), names);
        String owner = holder.getClass().getSimpleName();
        if (m == null) {
            ReflectionHelper.dbg("setScreen: no screen setter on " + holder.getClass().getName()
                    + " (holder=" + (holder == mc ? "mc" : "gui") + ")");
            return new ScreenSet(null, false, "no screen setter on " + owner);
        }
        try {
            m.invoke(holder, screen);
            return new ScreenSet(holder == mc ? m.getName() : "gui." + m.getName(), true, null);
        } catch (Exception e) {
            ReflectionHelper.dbg("setScreen failed via " + holder.getClass().getName() + "." + m.getName()
                    + ": " + e);
            Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            return new ScreenSet(null, true, owner + "." + m.getName() + " failed: " + cause);
        }
    }

    /** The gui of a client that does not replace screens itself (26.2 up), or null. */
    private static Object guiScreenHolder(Object mc) {
        try {
            Field f = guiField;
            if (f != null) return f.get(mc);
            // A few scans right away, then one every two seconds: the gui can
            // still be null in the client's constructor, and giving up for good
            // would leave the client without screen access for its whole life.
            long now = System.currentTimeMillis();
            if (guiFieldScans >= 4 && now - guiFieldScanTime < 2000L) return null;
            guiFieldScans++;
            guiFieldScanTime = now;
            for (Field cand : getAllFields(mc.getClass())) {
                if (Modifier.isStatic(cand.getModifiers()) || cand.getType().isPrimitive()
                        || cand.getType().getName().startsWith("java.")) continue;
                cand.setAccessible(true);
                Object v = cand.get(mc);
                if (v != null && v != mc && isScreenHolderType(v.getClass())) {
                    guiField = cand;
                    ReflectionHelper.dbg("gui screen holder: field " + cand.getName() + " type " + cand.getType().getName());
                    return v;
                }
            }
            ReflectionHelper.dbg("gui screen holder: no field of " + mc.getClass().getName() + " exposes a screen setter");
        } catch (Exception e) {
            ReflectionHelper.dbg("gui screen holder scan failed: " + e);
        }
        return null;
    }

    /** The first of the names the class declares wins, as the tools' own lookups used to do. */
    private static Method findScreenSetter(Class<?> clazz, String... names) {
        String key = clazz.getName() + "/" + String.join(",", names);
        Method m = discoveredMethods.get(key);
        if (m != null) return m;
        if (noScreenSetter.contains(key)) return null;
        List<Method> all = getAllMethods(clazz);
        for (String name : names) {
            for (Method cand : all) {
                if (cand.getParameterCount() == 1 && !Modifier.isStatic(cand.getModifiers())
                        && cand.getName().equals(name)) {
                    cand.setAccessible(true);
                    discoveredMethods.put(key, cand);
                    return cand;
                }
            }
        }
        noScreenSetter.add(key);
        return null;
    }

    /** True when the class is a kind of the screen base class, by the names the runtimes give it. */
    static boolean isScreenKind(Class<?> clazz) {
        for (Class<?> cur = clazz; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            String n = cur.getName();
            // Mojang names, the legacy MCP name and Fabric's intermediary id.
            if (n.equals("net.minecraft.client.gui.screens.Screen") || n.equals("net.minecraft.client.gui.GuiScreen")
                    || n.equals("net.minecraft.class_437")) return true;
        }
        return false;
    }

    /**
     * The class of the object that owns the open screen without being a screen:
     * Minecraft up to 26.1, its gui from 26.2. The shape tests take such an
     * object for a screen when it renders like one: the gui of Forge 26.4
     * inherits drawScreen(X, int, int, float) from Forge's ForgeLayerInstance.
     */
    private static boolean isScreenHolderType(Class<?> clazz) {
        return !isScreenKind(clazz) && findScreenSetter(clazz, SCREEN_SETTER_NAMES) != null;
    }

    static boolean isScreenInstancePublic(Object obj) {
        Class<?> clazz = obj.getClass();
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            if (cur.getSimpleName().equals("class_437")) return true;
            cur = cur.getSuperclass();
        }
        return false;
    }

    private static boolean isScreenInstance(Object obj) {
        try {
            Class<?> clazz = obj.getClass();
            if (isScreenHolderType(clazz)) return false;
            for (Method m : getAllMethods(clazz)) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 4 && !pts[0].isPrimitive() && pts[0].getName().startsWith("net.minecraft.")
                        && pts[1] == int.class && pts[2] == int.class && pts[3] == float.class
                        && m.getReturnType() == void.class && !Modifier.isStatic(m.getModifiers())) return true;
            }
            boolean hasVoidNoArg = false;
            boolean hasBoolNoArg = false;
            boolean hasMouseClicked = false;
            for (Method m : getAllMethods(clazz)) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (m.getParameterCount() == 0) {
                    if (m.getReturnType() == void.class) hasVoidNoArg = true;
                    if (m.getReturnType() == boolean.class) hasBoolNoArg = true;
                }
                if (pts.length == 3 && m.getReturnType() == boolean.class
                        && pts[0] == double.class && pts[1] == double.class && pts[2] == int.class) hasMouseClicked = true;
                if (pts.length == 3 && m.getReturnType() == boolean.class
                        && !pts[0].isPrimitive() && pts[1] == double.class && pts[2] == double.class) hasMouseClicked = true;
            }
            return hasVoidNoArg && hasBoolNoArg && hasMouseClicked;
        } catch (Throwable t) {
            return false;
        }
    }

    static Object castParam(Class<?> type, double value) {
        if (type == int.class) return (int) value;
        if (type == long.class) return (long) value;
        if (type == float.class) return (float) value;
        if (type == double.class) return value;
        if (type == short.class) return (short) value;
        if (type == byte.class) return (byte) value;
        return value;
    }

    static Object defaultParam(Class<?> type) {
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0.0f;
        if (type == double.class) return 0.0;
        if (type == boolean.class) return false;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return '\0';
        return null;
    }

    static int getIntFieldByNames(Object obj, String... names) {
        Class<?> cl = obj.getClass();
        for (String name : names) {
            try {
                Field f = cl.getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(obj);
            } catch (Exception ignored) {}
        }
        return -1;
    }

    static String srgSafe(String name) {
        switch (name) {
            case "yRot": return "146127";
            case "xRot": return "146118";
            case "yRotO": return "146128";
            case "xRotO": return "146119";
            case "yawRot": return "36076";
            case "oYRot": return "36080";
            case "oXRot": return "36081";
            default: return name;
        }
    }

    static Object findAndInvoke(Class<?> target, String name, Object[] args) throws Exception {
        for (Method m : target.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        }
        throw new NoSuchMethodException(name);
    }

    static Method findMouseButtonMethod(Class<?> mouseHandlerClass) {
        return pickMouseButtonMethod(mouseHandlerClass.getDeclaredMethods());
    }

    /** The method a press goes through, out of the methods of a mouse
     *  handler. The methods are handed in as an array, for the test to try
     *  the rule on an order of its own: a JVM hands the methods of a class
     *  out in an order that differs from one run to the next (seen on JDK
     *  8, 17, 21 and 25; the fields keep their order), so the fallback is a
     *  guess that changes from one launch of a game to the next wherever
     *  the names are not known. */
    static Method pickMouseButtonMethod(Method[] methods) {
        Method exactMatch = null;
        Method namedMatch = null;
        Method fallback = null;
        for (Method m : methods) {
            Class<?>[] pt = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers())) continue;
            boolean isOldSig = pt.length == 4 && pt[0] == long.class && pt[1] == int.class && pt[2] == int.class && pt[3] == int.class;
            boolean isNewSig = pt.length == 3 && pt[0] == long.class && pt[2] == int.class;
            if (!isOldSig && !isNewSig) continue;
            String name = m.getName();
            if (name.equals("mouseButton")) return m;
            // onButton is the press callback by name on 26.2 and on 26.4
            // (javap of both). It used to be taken through the fallback below:
            // whichever method of the callback's shape reflection handed out
            // first, lambdas of other callbacks included - on 26.2 the one
            // for files dropped on the window has that shape as well.
            if ((name.equals("onPress") || name.equals("onButton")) && exactMatch == null) exactMatch = m;
            if (!name.startsWith("lambda$") && (name.contains("mouseButton") || name.contains("onMouse")) && namedMatch == null) namedMatch = m;
            if (fallback == null) fallback = m;
        }
        if (exactMatch != null) return exactMatch;
        if (namedMatch != null) return namedMatch;
        return fallback;
    }

    static Object getMouseHandler(Object mc) {
        // field_71417_B is the SRG id the Forge builds keep from 1.8 to
        // 1.16.4 (read from the tables of 1.8.9, of 1.12.2, of 1.13.2 and of
        // every version from 1.14.4 to 1.16.4), f_91067_ the one they keep
        // from 1.16.5 to 1.20.4.
        for (String name : new String[]{"mouseHandler", "mouse", "field_71417_B", "f_91067_"}) {
            try { return mc.getClass().getField(name).get(mc); } catch (Exception ignored) {}
            try { return mc.getClass().getDeclaredField(name).get(mc); } catch (Exception ignored) {}
        }
        Field discovered = discoveredFields.get("mouseHandler");
        if (discovered != null) { try { discovered.setAccessible(true); return discovered.get(mc); } catch (Exception ignored) {} }
        for (Field f : getAllFields(mc.getClass())) {
            if (f.getType().getSimpleName().contains("MouseHandler") || f.getType().getSimpleName().contains("Mouse")) {
                try { f.setAccessible(true); return f.get(mc); } catch (Exception ignored) {}
            }
        }
        for (Field f : getAllFields(mc.getClass())) {
            String tn = f.getType().getName();
            if (tn.contains("Mouse") && !tn.contains("MouseEvent")) {
                try { f.setAccessible(true); return f.get(mc); } catch (Exception ignored) {}
            }
        }
        for (Field f : getAllFields(mc.getClass())) {
            String tn = f.getType().getSimpleName();
            if (tn.startsWith("class_") && hasDoubleField(f.getType()) && !tn.equals(mc.getClass().getSimpleName())) {
                try { f.setAccessible(true); return f.get(mc); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private static boolean hasDoubleField(Class<?> clazz) {
        for (Field f : getAllFields(clazz)) {
            if (f.getType() == double.class) return true;
        }
        return false;
    }

    static Object getClipboardManager(Object mc) {
        try { return mc.getClass().getField("clipboardHandler").get(mc); } catch (Exception e1) {}
        try { return mc.getClass().getMethod("getClipboardHandler").invoke(mc); } catch (Exception e2) {}
        try { return mc.getClass().getField("clipboardManager").get(mc); } catch (Exception e3) {}
        for (Field f : getAllFields(mc.getClass())) {
            String fn = f.getType().getSimpleName();
            if ((fn.contains("Clipboard") || fn.contains("clipboard")) && !fn.contains("Handler")) {
                try { f.setAccessible(true); return f.get(mc); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    static int readIntField(Object obj, java.util.List<Field> fields, int index) {
        if (index < fields.size()) try { fields.get(index).setAccessible(true); return fields.get(index).getInt(obj); } catch (Exception e) {}
        return 0;
    }
}
