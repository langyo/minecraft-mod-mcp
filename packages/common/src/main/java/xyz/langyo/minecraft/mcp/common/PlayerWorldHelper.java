package xyz.langyo.minecraft.mcp.common;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

public final class PlayerWorldHelper {

    // Cross-version compatibility shims: the class names below are compile-time
    // fixed constants covering different Minecraft mapping eras (MCP legacy vs
    // Mojang mappings); they are never derived from user input. Every reflective
    // Class.forName() load of a packet/screen name is guarded by
    // isAllowedPacketClass(), so the loaded name is provably one of these
    // fixed constants.

    /** Serverbound chat command packet, modern Mojang mappings era. */
    private static final String[] CHAT_COMMAND_PACKET_CLASSES_MODERN = {
        "net.minecraft.network.protocol.game.ServerboundChatCommandPacket"
    };

    /** Serverbound chat message packets across mapping eras (legacy MCP + modern Mojang). */
    private static final String[] CHAT_MESSAGE_PACKET_CLASSES_CROSS_VERSION = {
        "net.minecraft.network.play.client.CPacketChatMessage",
        "net.minecraft.network.protocol.game.ServerboundChatPacket",
        "net.minecraft.network.play.client.C01PacketChatMessage"
    };

    /** ChatScreen classes across mapping eras. */
    private static final String[] CHAT_SCREEN_CLASSES_CROSS_VERSION = {
        "net.minecraft.client.gui.screens.ChatScreen",
        "net.minecraft.client.gui.screen.ChatScreen",
        "net.minecraft.client.gui.screen.inventory.ChatScreen",
        "net.minecraft.client.gui.GuiChat"
    };

    /** GameType enum classes across mapping eras. */
    private static final String[] GAME_TYPE_CLASSES_CROSS_VERSION = {
        "net.minecraft.world.level.GameType",
        "net.minecraft.world.GameType",
        "net.minecraft.server.level.GameType",
        "net.minecraft.world.WorldSettings$GameType"
    };

    /** Pause screen classes across mapping eras. */
    private static final String[] PAUSE_SCREEN_CLASSES_CROSS_VERSION = {
        "net.minecraft.client.gui.screens.PauseScreen",
        "net.minecraft.client.gui.screens.GameMenuScreen",
        "net.minecraft.client.gui.screen.IngameMenuScreen",
        "net.minecraft.client.gui.GuiIngameMenu"
    };

    /** True only when name exactly equals one of the compile-time fixed class names above. */
    private static boolean isAllowedPacketClass(String name) {
        for (String[] group : new String[][]{
                CHAT_COMMAND_PACKET_CLASSES_MODERN,
                CHAT_MESSAGE_PACKET_CLASSES_CROSS_VERSION,
                CHAT_SCREEN_CLASSES_CROSS_VERSION,
                GAME_TYPE_CLASSES_CROSS_VERSION,
                PAUSE_SCREEN_CLASSES_CROSS_VERSION}) {
            for (String allowed : group) if (allowed.equals(name)) return true;
        }
        return false;
    }

    private PlayerWorldHelper() {}

    public static String getPlayerInfo(Object mc) {
        try {
            Object player = getPlayer(mc);
            if (player == null) return "{\"name\":null}";
            String name = getPlayerName(player);
            double health = getPlayerHealth(player);
            double[] pos = getPlayerPosition(player);
            float[] rot = getPlayerRotation(player);
            String dim = getDimensionId(player);
            // Player-side enum scan first, then the Minecraft-instance
            // controller path: on 1.12.2 SRG runtimes the game mode lives on
            // PlayerControllerMP (Minecraft.field_71442_b), not on the player
            // (issue #76 B1).
            String gamemode = detectGameMode(player);
            if (gamemode == null) gamemode = getGameType(mc);
            int foodLevel = getPlayerFoodLevel(player);
            if (pos[0] == 0 && pos[1] == 0 && pos[2] == 0 && health == 0) {
                ReflectionHelper.dbg("playerInfo: player=" + player.getClass().getName() + " name=" + name);
                for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                    if (m.getParameterCount() == 0 && (m.getReturnType() == double.class || m.getReturnType() == float.class)) {
                        try { m.setAccessible(true); ReflectionHelper.dbg("playerInfo: " + m.getName() + "()=" + ((Number)m.invoke(player)).doubleValue()); } catch (Exception ignored) {}
                    }
                }
                for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                    if (f.getType() == double.class || f.getType() == float.class) {
                        try { f.setAccessible(true); ReflectionHelper.dbg("playerInfo: field " + f.getName() + "=" + (f.getType()==double.class?f.getDouble(player):f.getFloat(player))); } catch (Exception ignored) {}
                    }
                }
            }
            return String.format("{\"name\":\"%s\",\"health\":%.1f,\"pos\":\"%.1f %.1f %.1f\",\"rotation\":\"%.1f %.1f\",\"dimension\":\"%s\",\"gamemode\":\"%s\",\"food\":%d}",
                    JsonHelper.escape(name), health, pos[0], pos[1], pos[2], rot[0], rot[1], JsonHelper.escape(dim), gamemode, foodLevel);
        } catch (Exception e) {
            return "{\"name\":null,\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    private static String getPlayerName(Object player) {
        try {
            // 1.17+ SRG: Entity.getScoreboardName (issue #100); the loose
            // passes below know no SRG names.
            String srg = invokeExactString(player, "m_6302_");
            if (srg != null && !srg.isEmpty()) return srg;
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 0 && m.getReturnType() == String.class) {
                    String mn = m.getName();
                    ReflectionHelper.dbg("name: checking " + mn + " ret=String");
                    // getScoreboardName is the Mojang name behind m_6302_ and
                    // getPlainTextName arrived in 1.21.6; neither was known to
                    // this pass, so every Mojang-named 1.20.6+ runtime fell
                    // through every pass below to an empty name (verified on
                    // Forge 1.21.11 with a dump of the readable members).
                    if (mn.contains("74861") || mn.contains("5820") || mn.contains("5477") || mn.contains("56017") || mn.contains("5776") || mn.contains("70005") || mn.equals("getName") || mn.equals("getScoreboardName") || mn.equals("getNameForScoreboard") || mn.equals("getPlainTextName") || mn.equals("getStringifiedName") || mn.equals("asString")) {
                        try { m.setAccessible(true); Object r = m.invoke(player); if (r != null && !r.toString().isEmpty()) { ReflectionHelper.dbg("name: matched " + mn + "=" + r); return r.toString(); } } catch (Exception ignored) {}
                    }
                }
            }
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 0 && m.getReturnType().getName().contains("Text")) {
                    String mn = m.getName();
                    if (mn.contains("56017") || mn.contains("5776") || mn.equals("getName") || mn.equals("getDisplayName") || mn.contains("get")) {
                        try { m.setAccessible(true); Object r = m.invoke(player); if (r != null) return r.toString(); } catch (Exception ignored) {}
                    }
                }
            }
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 0 && m.getReturnType().getName().contains("Text")) {
                    try { m.setAccessible(true); Object r = m.invoke(player); if (r != null) { String s = r.toString(); if (s.length() < 50) return s; } } catch (Exception ignored) {}
                }
            }
            for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                if (f.getType() == String.class) {
                    String fn = f.getName();
                    if (fn.contains("56017") || fn.contains("7688") || fn.equals("name") || fn.equals("gameProfile")) {
                        try { f.setAccessible(true); Object r = f.get(player); if (r != null && !r.toString().isEmpty()) return r.toString(); } catch (Exception ignored) {}
                    }
                }
            }
            // 1.13+: getName() returns a Component, so the Text passes above
            // only fire on Yarn-shaped names ("Text"), never on Mojang's
            // "Component". authlib is never remapped, so the game profile
            // answers with the plain name on every runtime (issue #100).
            Object profile = invokeExact(player, "getGameProfile", "m_36316_");
            if (profile == null) {
                for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                    if (m.getParameterCount() == 0 && m.getReturnType().getName().equals("com.mojang.authlib.GameProfile")) {
                        try { m.setAccessible(true); profile = m.invoke(player); } catch (Exception ignored) {}
                        break;
                    }
                }
            }
            if (profile == null) {
                // 1.21.x dropped the getGameProfile accessor entirely: the
                // profile now lives in a plain field (named "profile" on
                // Mojang names). Match it by type, not by name.
                for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                    if (f.getType().getName().equals("com.mojang.authlib.GameProfile")) {
                        try { f.setAccessible(true); profile = f.get(player); } catch (Exception ignored) {}
                        if (profile != null) break;
                    }
                }
            }
            if (profile != null) {
                // authlib 6 turned GameProfile into a record: the accessor is
                // name(), not getName().
                String profileName = invokeString(profile, "getName", "name");
                if (!profileName.isEmpty()) return profileName;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static double getPlayerHealth(Object player) {
        try {
            // 1.17+ SRG: LivingEntity.getHealth (issue #100).
            Object srg = invokeExact(player, "m_21223_");
            if (srg instanceof Number) return ((Number) srg).doubleValue();
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 0 && (m.getReturnType() == float.class || m.getReturnType() == double.class)) {
                    String mn = m.getName();
                    if (mn.contains("6032") || mn.contains("6033") || mn.contains("110143") || mn.equals("getHealth")) {
                        m.setAccessible(true);
                        double val = ((Number) m.invoke(player)).doubleValue();
                        ReflectionHelper.dbg("health: " + mn + "()=" + val);
                        return val;
                    }
                }
            }
            ReflectionHelper.dbg("health: method_6032/6033 not found, trying fields");
            for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                if ((f.getType() == float.class || f.getType() == double.class)) {
                    String fn = f.getName();
                    if (fn.contains("6246") || fn.contains("6033") || fn.equals("health") || fn.equals("dataManager")) {
                        try { f.setAccessible(true); return f.getFloat(player); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
        try { return getDouble(player, "getHealth"); } catch (Exception ignored) {}
        return 0;
    }

    private static double[] getPlayerPosition(Object player) {
        double x = 0, y = 0, z = 0;
        try {
            // 1.17+ SRG: Entity.getX/getY/getZ (issue #100). Before the
            // 1.12.2 field pass: those field ids no longer exist there.
            Object sx = invokeExact(player, "m_20185_"), sy = invokeExact(player, "m_20186_"), sz = invokeExact(player, "m_20189_");
            if (sx instanceof Number && sy instanceof Number && sz instanceof Number) return new double[]{((Number) sx).doubleValue(), ((Number) sy).doubleValue(), ((Number) sz).doubleValue()};
            // 1.12.2 SRG keeps position as fields (field_70165_t/u/v), no getX()
            // methods exist on the entity hierarchy in that era.
            for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                String fn = f.getName();
                if (f.getType() != double.class) continue;
                try {
                    f.setAccessible(true);
                    if (fn.equals("field_70165_t") || fn.equals("posX")) x = f.getDouble(player);
                    else if (fn.equals("field_70163_u") || fn.equals("posY")) y = f.getDouble(player);
                    else if (fn.equals("field_70161_v") || fn.equals("posZ")) z = f.getDouble(player);
                } catch (Exception ignored) {}
            }
            if (x == 0 && y == 0 && z == 0) {
                for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                    if (m.getParameterCount() != 0 || m.getReturnType() != double.class) continue;
                    String mn = m.getName();
                    try {
                        m.setAccessible(true);
                        if (mn.contains("23317")) x = ((Number) m.invoke(player)).doubleValue();
                        else if (mn.contains("23318")) y = ((Number) m.invoke(player)).doubleValue();
                        else if (mn.contains("23321")) z = ((Number) m.invoke(player)).doubleValue();
                    } catch (Exception ignored) {}
                }
            }
            if (x == 0 && y == 0 && z == 0) {
                for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                    if (m.getParameterCount() != 0 || m.getReturnType() != double.class) continue;
                    String mn = m.getName();
                    try {
                        m.setAccessible(true);
                        double val = ((Number) m.invoke(player)).doubleValue();
                        if (mn.equals("getX")) x = val;
                        else if (mn.equals("getY")) y = val;
                        else if (mn.equals("getZ")) z = val;
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return new double[]{x, y, z};
    }

    private static float[] getPlayerRotation(Object player) {
        float yaw = 0, pitch = 0;
        try {
            // 1.17+ SRG: Entity.yRot / xRot (issue #100). Before the exact
            // 1.12.2 names, which are different ids there.
            Object sy = readFieldExact(player, "f_19857_"), sp = readFieldExact(player, "f_19858_");
            if (sy instanceof Float && sp instanceof Float) return new float[]{(Float) sy, (Float) sp};
            // Exact SRG/MCP names first: the fuzzy fragments below
            // ("126"/"125") also collide with field_70126_B
            // (prevRotationYaw) on 1.12.2 SRG runtimes.
            for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                String fn = f.getName();
                if (f.getType() != float.class) continue;
                if (fn.equals("field_70177_z") || fn.equals("rotationYaw")) {
                    try { f.setAccessible(true); yaw = f.getFloat(player); } catch (Exception ignored) {}
                } else if (fn.equals("field_70125_A") || fn.equals("rotationPitch")) {
                    try { f.setAccessible(true); pitch = f.getFloat(player); } catch (Exception ignored) {}
                }
            }
            if (yaw == 0 && pitch == 0) {
                for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                    if (f.getType() != float.class) continue;
                    String fn = f.getName();
                    try {
                        f.setAccessible(true);
                        float val = f.getFloat(player);
                        if (fn.contains("126") || fn.equals("yRot") || fn.equals("yaw")) yaw = val;
                        else if (fn.contains("125") || fn.equals("xRot") || fn.equals("pitch")) pitch = val;
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return new float[]{yaw, pitch};
    }

    /**
     * Returns the game mode read off the player entity itself, or null when
     * the player exposes no Game enum accessor (1.12.2 keeps the game mode on
     * PlayerControllerMP instead - the caller falls back to {@link #getGameType}).
     */
    private static String detectGameMode(Object player) {
        try {
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() != 0) continue;
                Class<?> rt = m.getReturnType();
                if (rt.isEnum() && rt.getSimpleName().contains("Game")) {
                    try { m.setAccessible(true); Object gm = m.invoke(player); return ((Enum<?>) gm).name().toLowerCase(); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Human-readable name of a GameType-like enum constant across mapping
     * eras: Mojang {@code getName()}, 1.12.2 SRG {@code func_77149_b}, 1.17+
     * SRG {@code m_46405_}, then the raw enum constant name (issue #76 B1).
     */
    private static String gameTypeName(Object gameType) {
        if (gameType == null) return null;
        for (String mn : new String[]{"getName", "func_77149_b", "m_46405_"}) {
            try {
                Object r = gameType.getClass().getMethod(mn).invoke(gameType);
                if (r != null && !r.toString().isEmpty()) return r.toString();
            } catch (Exception ignored) {}
        }
        try { return ((Enum<?>) gameType).name().toLowerCase(); } catch (Exception ignored) {}
        return null;
    }

    private static int getPlayerFoodLevel(Object player) {
        try {
            Object hungerManager = null;
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 0 && !m.getReturnType().isPrimitive() && !m.getReturnType().isArray()) {
                    String rt = m.getReturnType().getName();
                    if (rt.contains("Hunger") || rt.contains("Food") || rt.contains("class_1398") || rt.contains("class_1702")) {
                        try { m.setAccessible(true); hungerManager = m.invoke(player); break; } catch (Exception ignored) {}
                    }
                }
            }
            if (hungerManager == null) {
                for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                    String ft = f.getType().getName();
                    if (ft.contains("Hunger") || ft.contains("Food") || ft.contains("class_1398") || ft.contains("class_1702")) {
                        try { f.setAccessible(true); hungerManager = f.get(player); break; } catch (Exception ignored) {}
                    }
                }
            }
            if (hungerManager != null) {
                for (Field f : ReflectionCache.getAllFields(hungerManager.getClass())) {
                    if (f.getType() == int.class) {
                        String fn = f.getName();
                        if (fn.contains("foodLevel") || fn.contains("7110") || fn.contains("food") || fn.equals("field_23418") || fn.equals("f_38696_")) {
                            try { f.setAccessible(true); return f.getInt(hungerManager); } catch (Exception ignored) {}
                        }
                    }
                }
                for (Field f : ReflectionCache.getAllFields(hungerManager.getClass())) {
                    if (f.getType() == int.class) {
                        try { f.setAccessible(true); int val = f.getInt(hungerManager); if (val > 0 && val <= 40) return val; } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
        return 0;
    }

    public static String getWorldInfo(Object mc) {
        try {
            Object level = getLevel(mc);
            if (level == null) return "{\"world_name\":null}";
            // 1.13+: ClientLevel.getServer() is null and the client's own
            // LevelData only knows the "MpServer" placeholder, so the save
            // name lives on the integrated server's WorldData (issue #100).
            String worldName = integratedSaveName(mc);
            if (worldName == null) worldName = "unknown";
            String difficulty = "normal";
            String gameType = "survival";
            long worldTime = 0;
            String weather = "clear";

            Object server = findMethodOrNull(level, "getServer");
            Object wd = server != null ? findMethodOrNull(server, "getWorldData") : null;
            if (wd == null) {
                // 1.12.2 SRG runtimes name the accessors func_*/field_*, so
                // find the WorldInfo holder by its readable SRG class name
                // instead of guessing method names.
                for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
                    if (m.getParameterCount() == 0 && !m.getReturnType().isPrimitive()
                            && !m.getReturnType().isArray()
                            && m.getReturnType().getName().contains("WorldInfo")) {
                        try { m.setAccessible(true); wd = m.invoke(level); } catch (Exception ignored) {}
                        if (wd != null) break;
                    }
                }
            }
            if (wd != null) {
                for (Method m : ReflectionCache.getAllMethods(wd.getClass())) {
                    if (m.getParameterCount() == 0 && m.getReturnType() == String.class) {
                        try { m.setAccessible(true); worldName = (String) m.invoke(wd); break; } catch (Exception ignored) {}
                    }
                }
            }
            // The WorldClient's own WorldInfo is a placeholder built as
            // new WorldInfo(settings, "MpServer") on legacy versions, so the
            // name read above is "MpServer" (or empty) there. Fall back to
            // the integrated server's real WorldInfo (singleplayer) or the
            // connected server's address (multiplayer). NOTE: world_name is
            // a save name in singleplayer and a server address in
            // multiplayer - this field cannot reliably distinguish the two
            // modes (issue #76 B3).
            if (worldName == null || worldName.isEmpty() || "unknown".equals(worldName) || "MpServer".equals(worldName)) {
                String alt = resolveWorldNameFallback(mc);
                if (alt != null && !alt.isEmpty()) worldName = alt;
            }
            difficulty = getDifficultyKey(level);
            gameType = getGameType(mc);

            try {
                // Two passes: prefer the time of day (getDayTime /
                // 1.12.2 SRG func_72820_D getWorldTime) over the total world
                // time (getGameTime / func_82737_E) so "time" keeps the
                // 0-24000 day-cycle semantics on every mapping era
                // (issue #76 B2).
                boolean timeFound = false;
                // 1.17+ SRG: Level.getDayTime / getGameTime (issue #100); the
                // fragment passes below know no SRG names.
                Object srgTime = invokeExact(level, "m_46468_");
                if (srgTime == null) srgTime = invokeExact(level, "m_46467_");
                if (srgTime instanceof Number) { worldTime = ((Number) srgTime).longValue(); timeFound = true; }
                for (String[] pass : new String[][]{
                        new String[]{"getDayTime", "72820", "5430", "24025"},
                        new String[]{"getGameTime", "82737"}}) {
                    for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
                        if (timeFound) break;
                        if (m.getParameterCount() == 0 && (m.getReturnType() == long.class || m.getReturnType() == int.class)) {
                            String mn = m.getName();
                            for (String cand : pass) {
                                if (mn.equals(cand) || mn.contains(cand)) {
                                    try {
                                        m.setAccessible(true);
                                        worldTime = ((Number) m.invoke(level)).longValue();
                                        timeFound = true;
                                    } catch (Exception ignored) {}
                                    if (timeFound) break;
                                }
                            }
                        }
                    }
                    if (timeFound) break;
                }
            } catch (Exception ignored) {}

            try {
                // 1.17+ SRG: Level.isRaining / isThundering (issue #100); the
                // fragment pass below knows no SRG names.
                Object srgWeather = invokeExact(level, "m_46471_");
                Object srgThunder = invokeExact(level, "m_46470_");
                if (srgThunder instanceof Boolean && (Boolean) srgThunder) weather = "thunder";
                else if (srgWeather instanceof Boolean && (Boolean) srgWeather) weather = "rain";
                for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
                    if (srgWeather instanceof Boolean) break;
                    if (m.getParameterCount() == 0 && m.getReturnType() == boolean.class) {
                        String mn = m.getName();
                        // 1.12.2 SRG: func_72896_J isRaining / func_72911_I
                        // isThundering (issue #76 B2).
                        if (mn.contains("raining") || mn.contains("thunder") || mn.contains("14090") || mn.contains("14091")
                                || mn.contains("72896") || mn.contains("72911")) {
                            try { m.setAccessible(true); if ((boolean) m.invoke(level)) { weather = (mn.contains("thunder") || mn.contains("72911")) ? "thunder" : "rain"; } } catch (Exception ignored) {}
                        }
                    }
                }
            } catch (Exception ignored) {}

            // The save name is user text and can carry quotes or backslashes.
            return String.format("{\"world_name\":\"%s\",\"difficulty\":\"%s\",\"gametype\":\"%s\",\"time\":%d,\"weather\":\"%s\"}",
                    JsonHelper.escape(worldName), difficulty, gameType, worldTime, weather);
        } catch (Exception e) {
            return "{\"world_name\":null,\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String getDimensionId(Object player) throws Exception {
        Object level = getPlayerLevel(player);
        if (level == null) return "overworld";
        Object provider = fieldOrNull(level, "provider");
        if (provider != null) {
            Object dimId = fieldOrNull(provider, "dimensionId");
            if (dimId != null) return String.valueOf(dimId);
        }
        try {
            Object dim = invokeExact(level, "dimension", "m_46472_");
            if (dim != null) {
                Object id = invokeExact(dim, "identifier", "location", "getRegistryName", "m_135782_");
                if (id != null) return id.toString();
            }
        } catch (Exception ignored) {}
        return "overworld";
    }

    private static Object findMethodOrNull(Object obj, String... methodNames) {
        for (String name : methodNames) {
            try { return obj.getClass().getMethod(name).invoke(obj); } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Best-effort world name when the client-side WorldInfo is the vanilla
     * "MpServer" placeholder (1.7-1.12 legacy clients). Singleplayer: read
     * the integrated server's first WorldServer WorldInfo - same WorldInfo
     * class as the placeholder, so the same first String accessor returns
     * the real save name. Multiplayer: read the current ServerData's
     * address. Returns null when neither is available (issue #76 B3).
     */
    private static String resolveWorldNameFallback(Object mc) {
        try {
            Object server = findIntegratedServer(mc);
            if (server != null) {
                Object world = null;
                for (Field f : ReflectionCache.getAllFields(server.getClass())) {
                    if (f.getType().isArray() && f.getType().getComponentType().getName().contains("World")) {
                        try {
                            f.setAccessible(true);
                            Object arr = f.get(server);
                            if (arr != null && java.lang.reflect.Array.getLength(arr) > 0) {
                                world = java.lang.reflect.Array.get(arr, 0);
                            }
                        } catch (Exception ignored) {}
                        if (world != null) break;
                    }
                }
                if (world != null) {
                    for (Method m : ReflectionCache.getAllMethods(world.getClass())) {
                        if (m.getParameterCount() == 0 && !m.getReturnType().isPrimitive()
                                && !m.getReturnType().isArray()
                                && m.getReturnType().getName().contains("WorldInfo")) {
                            try { m.setAccessible(true); Object wd = m.invoke(world); if (wd != null) return firstStringOf(wd); } catch (Exception ignored) {}
                        }
                    }
                }
                return null;
            }
            // Multiplayer: no integrated server. Report the server address.
            Object sd = findMethodOrNull(mc, "getCurrentServer", "getCurrentServerData", "m_91089_", "func_71387_A", "currentServerEntry");
            if (sd != null) {
                String preferred = null;
                String anyNonEmpty = null;
                for (Field f : ReflectionCache.getAllFields(sd.getClass())) {
                    if (f.getType() != String.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(sd);
                        if (v == null || v.toString().isEmpty()) continue;
                        String fn = f.getName().toLowerCase();
                        if (anyNonEmpty == null) anyNonEmpty = v.toString();
                        if (fn.contains("ip") || fn.contains("address") || f.getName().equals("f_105363_")) { preferred = v.toString(); break; }
                    } catch (Exception ignored) {}
                }
                return preferred != null ? preferred : anyNonEmpty;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static Object findIntegratedServer(Object mc) {
        // method_1576 / field_1766 are the intermediary names of
        // Minecraft#getSingleplayerServer and the singleplayerServer field
        // (stable 1.18.2-1.21.11, verified the same way as the ids in
        // integratedSaveName); production Fabric has no other candidate.
        Object server = findMethodOrNull(mc, "getSingleplayerServer", "getServer", "getIntegratedServer", "m_91092_", "func_71401_C", "method_1576");
        if (server == null) {
            for (Field f : ReflectionCache.getAllFields(mc.getClass())) {
                String n = f.getName();
                if (n.equals("singleplayerServer") || n.contains("integratedServer") || n.equals("field_71437_Z") || n.equals("f_91007_") || n.equals("field_1766")) {
                    try { f.setAccessible(true); server = f.get(mc); } catch (Exception ignored) {}
                    if (server != null) break;
                }
            }
        }
        return server;
    }

    private static String firstStringOf(Object obj) {
        for (Method m : ReflectionCache.getAllMethods(obj.getClass())) {
            if (m.getParameterCount() == 0 && m.getReturnType() == String.class) {
                try { m.setAccessible(true); Object r = m.invoke(obj); if (r != null && !r.toString().isEmpty()) return r.toString(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    /**
     * Runs the task on the server's thread via its scheduler (execute /
     * addScheduledTask / 1.12.2 SRG func_152344_a). Returns true when the
     * task was accepted by a scheduler (it may still be running); false only
     * when no scheduler is reachable, so the caller can run the task inline
     * (issue #76 B6).
     */
    private static boolean runOnServerThread(Object server, Runnable task) {
        try {
            for (String name : new String[]{"execute", "addScheduledTask", "func_152344_a"}) {
                try {
                    final java.lang.reflect.Method sched = server.getClass().getMethod(name, Runnable.class);
                    final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                    sched.invoke(server, (Runnable) () -> {
                        try { task.run(); } finally { done.countDown(); }
                    });
                    try { done.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    return true;
                } catch (NoSuchMethodException ignored) {
                } catch (Exception e) {
                    ReflectionHelper.dbg("runOnServerThread via " + name + ": " + e.getMessage());
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static String getDifficultyKey(Object level) throws Exception {
        Object diff = null;
        // 1.17+ SRG: LevelAccessor.getDifficulty (issue #100); the fragment
        // pass below knows no SRG names.
        diff = invokeExact(level, "m_46791_");
        for (Method m : ReflectionCache.getAllMethods(level.getClass())) {
            if (diff != null) break;
            if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) {
                String mn = m.getName();
                if (mn.contains("Difficulty") || mn.contains("1675") || mn.contains("1676")) {
                    try { m.setAccessible(true); diff = m.invoke(level); break; } catch (Exception ignored) {}
                }
            }
        }
        if (diff == null) {
            try { diff = level.getClass().getMethod("getDifficulty").invoke(level); } catch (NoSuchMethodException ignored) {}
        }
        if (diff == null) return "normal";
        try { return (String) diff.getClass().getMethod("getSerializedName").invoke(diff); } catch (NoSuchMethodException ignored) {}
        try { return (String) diff.getClass().getMethod("getName").invoke(diff); } catch (NoSuchMethodException ignored) {}
        try { return ((Enum<?>) diff).name().toLowerCase(); } catch (ClassCastException ignored) {}
        return "normal";
    }

    public static String getGameType(Object mc) throws Exception {
        try {
            Object gm = null;
            try { gm = mc.getClass().getMethod("gameMode").invoke(mc); } catch (NoSuchMethodException ignored) {}
            if (gm == null) {
                java.lang.reflect.Field discovered = ReflectionCache.getDiscoveredField("gameMode");
                if (discovered != null) { try { discovered.setAccessible(true); gm = discovered.get(mc); } catch (Exception ignored) {} }
            }
            if (gm == null) {
                for (java.lang.reflect.Field f : ReflectionCache.getAllFields(mc.getClass())) {
                    String fn = f.getName().toLowerCase();
                    if (fn.contains("gamemode") || fn.contains("interaction") || fn.contains("multiplayer") || fn.contains("playercontroller") || fn.contains("field_71442_b") || fn.contains("f_91072_")) {
                        try { f.setAccessible(true); gm = f.get(mc); break; } catch (Exception ignored) {}
                    }
                }
            }
            if (gm != null) {
                for (Method m : ReflectionCache.getAllMethods(gm.getClass())) {
                    if (m.getReturnType().isEnum() && m.getParameterCount() == 0 && m.getReturnType().getSimpleName().contains("Game")) {
                        try {
                            m.setAccessible(true);
                            // 1.12.2 SRG: PlayerControllerMP.func_178889_l() returns
                            // WorldSettings$GameType whose getName is func_77149_b
                            // at runtime (issue #76 B1).
                            String name = gameTypeName(m.invoke(gm));
                            if (name != null) return name;
                        } catch (Exception ignored) {}
                    }
                }
                for (Method m : ReflectionCache.getAllMethods(gm.getClass())) {
                    if ((m.getName().equals("getPlayerMode") || m.getName().equals("func_178889_l") || m.getName().equals("m_105295_")) && m.getParameterCount() == 0) {
                        try {
                            m.setAccessible(true);
                            String name = gameTypeName(m.invoke(gm));
                            if (name != null) return name;
                        } catch (Exception ignored) {}
                    }
                }
            }
            return "survival";
        } catch (Exception e) { return "survival"; }
    }

    public static String sendCommand(Object mc, String cmd) {
        try {
            Object player = getPlayer(mc);
            if (player == null) return "{\"error\":\"no player\"}";
            String stripped = cmd.startsWith("/") ? cmd.substring(1) : cmd;

            // [DeepCraft 定制] Forge 1.20.1 生产环境的字段/方法名是 SRG 名
            // （connection 字段是 f_108617_、sendCommand 是 m_246623_ ……），
            // 原版代码只按 mojmap 名字找方法，一路落空后返回 "no command method found"。
            // 这里优先走和聊天框输入 "/xxx" 完全相同的通道：
            //   LocalPlayer.connection.sendCommand(cmd)
            // 由客户端把 ServerboundChatCommandPacket 发给服务端（单机即集成服务器），
            // @s 等选择器会正确指向玩家本人，权限也按玩家自己的权限判定。
            // 找不到这个通道时再回退到下面的旧逻辑（旧逻辑已补上 SRG 名字）。
            try {
                Object playerConn = fieldOrNull(player, "connection");
                if (playerConn == null) playerConn = fieldOrNull(player, "f_108617_");
                if (playerConn == null) {
                    try { playerConn = player.getClass().getMethod("connection").invoke(player); } catch (Exception ignored) {}
                }
                if (playerConn != null) {
                    for (String mn : new String[]{"sendCommand", "m_246623_"}) {
                        try {
                            Method sm = playerConn.getClass().getMethod(mn, String.class);
                            sm.setAccessible(true);
                            sm.invoke(playerConn, stripped);
                            return "{\"sent\":true,\"method\":\"conn." + mn + "\"}";
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception ignored) {}

            try {
                Object server = null;
                try { server = mc.getClass().getMethod("getSingleplayerServer").invoke(mc); } catch (Exception ignored) {}
                // [DeepCraft 定制] Forge 1.20.1 SRG 名
                if (server == null) server = invokeExact(mc, "m_91092_");
                if (server == null) {
                    try { server = mc.getClass().getMethod("getServer").invoke(mc); } catch (Exception ignored) {}
                }
                if (server == null) {
                    try { server = mc.getClass().getMethod("getIntegratedServer").invoke(mc); } catch (Exception ignored) {}
                }
                if (server == null) {
                    try { server = mc.getClass().getMethod("func_71401_C").invoke(mc); } catch (Exception ignored) {}
                }
                if (server == null) {
                    Object f = fieldOrNull(mc, "singleplayerServer");
                    if (f == null) f = fieldOrNull(mc, "f_91007_"); // [DeepCraft 定制] 1.20.1 SRG
                    if (f == null) f = fieldOrNull(mc, "field_71437_Z");
                    if (f != null) server = f;
                }
                if (server == null) {
                    Object level = getLevel(mc);
                    if (level != null) server = invokeOrNull(level, "getServer");
                }
                if (server != null) {
                    ReflectionHelper.dbg("sendCommand: got server " + server.getClass().getName());
                    // 1.12.2 SRG: MinecraftServer.getCommandManager = func_71187_D
                    // (issue #76 B6).
                    Object commands = invokeOrNull(server, "getCommands");
                    if (commands == null) commands = invokeOrNull(server, "m_129892_"); // [DeepCraft 定制] 1.20.1 SRG
                    if (commands == null) commands = invokeOrNull(server, "func_71187_D");
                    ReflectionHelper.dbg("sendCommand: commands=" + (commands != null ? commands.getClass().getName() : "null"));
                    if (commands != null) {
                        Object dispatcher = invokeOrNull(commands, "getDispatcher");
                        if (dispatcher == null) dispatcher = invokeOrNull(commands, "m_82094_"); // [DeepCraft 定制] 1.20.1 SRG
                        ReflectionHelper.dbg("sendCommand: dispatcher=" + (dispatcher != null ? dispatcher.getClass().getName() : "null"));
                        if (dispatcher != null) {
                            Object source = null;
                            for (String mname : new String[]{"createCommandSourceStack", "m_129893_", "createCommandSource", "getSource"}) {
                                try {
                                    for (Method sm : ReflectionCache.getAllMethods(server.getClass())) {
                                        if (sm.getName().equals(mname) && sm.getParameterCount() == 0) {
                                            sm.setAccessible(true);
                                            source = sm.invoke(server);
                                            break;
                                        }
                                    }
                                } catch (Exception ignored) {}
                                if (source != null) break;
                            }
                            if (source == null) {
                                try {
                                    for (Method sm : ReflectionCache.getAllMethods(commands.getClass())) {
                                        if ((sm.getName().contains("Source") || sm.getName().contains("source")) && sm.getParameterCount() == 0) {
                                            sm.setAccessible(true);
                                            source = sm.invoke(commands);
                                            break;
                                        }
                                    }
                                } catch (Exception ignored) {}
                            }
                            if (source != null) {
                                Object parseResult = dispatcher.getClass().getMethod("parse", String.class, Object.class)
                                        .invoke(dispatcher, stripped, source);
                                for (Method m : ReflectionCache.getAllMethods(parseResult.getClass())) {
                                    if (m.getName().equals("execute") && m.getParameterCount() == 0) {
                                        m.setAccessible(true);
                                        try { m.invoke(parseResult); return "{\"sent\":true,\"method\":\"dispatcher.execute\"}"; }
                                        catch (Exception e) { return "{\"sent\":false,\"method\":\"dispatcher\",\"error\":\"" + e.getMessage() + "\"}"; }
                                    }
                                }
                            }
                        }
                        // Legacy CommandManager (pre-brigadier, 1.12.2 era):
                        // CommandHandler.executeCommand(sender, rawCommand) =
                        // func_71556_a. This loop used to sit inside the
                        // dispatcher!=null block, i.e. it was dead code exactly
                        // where it was needed (issue #76 B6).
                        for (Method m : ReflectionCache.getAllMethods(commands.getClass())) {
                            String mn = m.getName();
                            if ((mn.equals("performCommand") || mn.equals("execute") || mn.equals("func_71556_a")) && m.getParameterCount() == 2) {
                                try {
                                    Object source = invokeOrNull(server, "createCommandSourceStack");
                                    if (source == null) source = invokeOrNull(server, "m_129893_"); // [DeepCraft 定制] 1.20.1 SRG
                                    if (source == null) {
                                        // 1.12.2 has no command-source factory; the
                                        // server (console, op level 4) and the player
                                        // both implement ICommandSender.
                                        Class<?> senderType = m.getParameterTypes()[0];
                                        if (senderType.isAssignableFrom(server.getClass())) source = server;
                                        else if (senderType.isAssignableFrom(player.getClass())) source = player;
                                    }
                                    if (source != null) {
                                        Class<?>[] ptypes = m.getParameterTypes();
                                        if (ptypes[0].isAssignableFrom(source.getClass()) && ptypes[1] == String.class) {
                                            m.setAccessible(true);
                                            // Commands mutate world state; run them on
                                            // the server thread when the server exposes
                                            // a scheduler (execute/addScheduledTask/
                                            // func_152344_a), else invoke inline.
                                            final Method fm = m;
                                            final Object fsrc = source;
                                            final Object fcommands = commands;
                                            final String fname = mn;
                                            if (runOnServerThread(server, () -> {
                                                try { fm.invoke(fcommands, fsrc, stripped); }
                                                catch (Exception e) { ReflectionHelper.dbg("sendCommand: scheduled " + fname + " failed: " + e.getMessage()); }
                                            })) {
                                                return "{\"sent\":true,\"method\":\"commands." + mn + "\"}";
                                            }
                                            m.invoke(commands, source, stripped);
                                            return "{\"sent\":true,\"method\":\"commands." + mn + "\"}";
                                        }
                                    }
                                } catch (Exception e) { ReflectionHelper.dbg("sendCommand: " + mn + " failed: " + e.getMessage()); }
                            }
                        }
                        for (Method m : ReflectionCache.getAllMethods(server.getClass())) {
                            String mn = m.getName();
                            if ((mn.contains("executeCommand") || mn.contains("runCommand") || mn.equals("execute"))
                                    && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class) {
                                try {
                                    m.setAccessible(true);
                                    m.invoke(server, stripped);
                                    return "{\"sent\":true,\"method\":\"server." + mn + "\"}";
                                } catch (Exception e) { ReflectionHelper.dbg("sendCommand: server." + mn + " failed: " + e.getMessage()); }
                            }
                        }
                    }
                }
            } catch (Exception e) { ReflectionHelper.dbg("sendCommand: dispatcher path failed: " + e.getMessage()); }

            String msg = "/" + stripped;
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if ((m.getName().equals("sendChatMessage") || m.getName().contains("sendChat") || m.getName().contains("func_71166_a"))
                        && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class) {
                    try { m.setAccessible(true); m.invoke(player, msg); return "{\"sent\":true,\"method\":\"" + m.getName() + "\"}"; }
                    catch (Exception ignored) {}
                }
            }
            Object conn = null;
            try { conn = player.getClass().getMethod("connection").invoke(player); }
            catch (NoSuchMethodException ignored) {
                conn = fieldOrNull(player, "Connection");
                if (conn == null) conn = fieldOrNull(player, "connection"); // [DeepCraft 定制] mojmap 字段名
                if (conn == null) conn = fieldOrNull(player, "f_108617_"); // [DeepCraft 定制] 1.20.1 SRG
                if (conn == null) conn = fieldOrNull(player, "field_71174_a");
            }
            if (conn != null) {
                ReflectionHelper.dbg("sendCommand: found connection " + conn.getClass().getName());
                for (Method m : ReflectionCache.getAllMethods(conn.getClass())) {
                    if ((m.getName().equals("sendPacket") || m.getName().contains("sendPacket") || m.getName().contains("func_147297_a"))
                            && m.getParameterCount() == 1) {
                        try {
                            for (String pktName : CHAT_COMMAND_PACKET_CLASSES_MODERN) {
                                if (!isAllowedPacketClass(pktName)) continue;
                                try {
                                    Class<?> pktClass = Class.forName(pktName);
                                    Object packet = pktClass.getConstructor(String.class).newInstance(stripped);
                                    m.setAccessible(true);
                                    m.invoke(conn, packet);
                                    return "{\"sent\":true,\"method\":\"packet:" + pktName + "\"}";
                                } catch (ClassNotFoundException ignored2) {}
                            }
                        } catch (Exception ignored) {}
                    }
                }
                for (Method m : ReflectionCache.getAllMethods(conn.getClass())) {
                    String mn = m.getName();
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                            && (mn.equals("sendCommand") || mn.equals("sendUnsignedCommand")
                                || mn.equals("m_246623_")) // [DeepCraft 定制] 1.20.1 SRG
                            && !mn.contains("verify") && !mn.contains("Valid") && !mn.contains("check")) {
                        try { m.setAccessible(true); m.invoke(conn, stripped); return "{\"sent\":true,\"method\":\"conn." + mn + "\"}"; }
                        catch (Exception ignored) {}
                    }
                }
                for (Method m : ReflectionCache.getAllMethods(conn.getClass())) {
                    String mn = m.getName();
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                            && (mn.equals("send") || mn.equals("sendChat") || mn.equals("sendChatMessage") || mn.equals("chat")
                                || mn.equals("m_246175_")) // [DeepCraft 定制] 1.20.1 SRG
                            && !mn.contains("verify") && !mn.contains("Valid") && !mn.contains("check") && !mn.contains("Command")) {
                        try { m.setAccessible(true); m.invoke(conn, msg); return "{\"sent\":true,\"method\":\"conn." + mn + "\"}"; }
                        catch (Exception ignored) {}
                    }
                }
                for (Method m : ReflectionCache.getAllMethods(conn.getClass())) {
                    if ((m.getName().equals("sendPacket") || m.getName().contains("sendPacket") || m.getName().contains("func_147297_a"))
                            && m.getParameterCount() == 1) {
                        try {
                            for (String pktName : CHAT_MESSAGE_PACKET_CLASSES_CROSS_VERSION) {
                                if (!isAllowedPacketClass(pktName)) continue;
                                try {
                                    Class<?> pktClass = Class.forName(pktName);
                                    if (msg.length() > 256) {
                                        // Legacy chat packet constructors hard-truncate
                                        // to 256 chars; report the protocol limit
                                        // instead of silently cutting the command
                                        // (issue #76 B6 - in singleplayer the command
                                        // manager above already handled it).
                                        return "{\"error\":\"command is " + msg.length()
                                                + " chars; the chat packet fallback is limited to 256 characters and no command manager was reachable\"}";
                                    }
                                    Object packet = pktClass.getConstructor(String.class).newInstance(msg);
                                    m.setAccessible(true);
                                    m.invoke(conn, packet);
                                    return "{\"sent\":true,\"method\":\"packet:" + pktName + "\"}";
                                } catch (ClassNotFoundException ignored2) {}
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                        && (m.getName().toLowerCase().contains("chat") || m.getName().toLowerCase().contains("command")
                            || m.getName().toLowerCase().contains("message") || m.getName().toLowerCase().contains("send"))) {
                    try { m.setAccessible(true); m.invoke(player, msg); return "{\"sent\":true,\"method\":\"" + m.getName() + "\"}"; }
                    catch (Exception ignored) {}
                }
            }
            return "{\"error\":\"no command method found\",\"player_class\":\"" + player.getClass().getName() + "\"}";
        } catch (Exception e) { return "{\"error\":\"" + e.getMessage() + "\"}"; }
    }

    public static String debugFields(Object mc) {
        StringBuilder sb = new StringBuilder("{\"class\":\"").append(mc.getClass().getName()).append("\",");
        List<Field> all = ReflectionCache.getAllFields(mc.getClass());
        sb.append("\"fieldCount\":").append(all.size()).append(",");
        sb.append("\"fields\":[");
        boolean first = true;
        for (Field f : all) {
            String n = f.getName();
            if (n.contains("Player") || n.contains("player") || n.contains("field_71439") ||
                n.contains("World") || n.contains("world") || n.contains("field_71441") || n.contains("field_71435") ||
                n.contains("Mouse") || n.contains("mouse") || n.contains("Keyboard") || n.contains("keyboard") ||
                n.contains("Screen") || n.contains("screen") || n.contains("Window") || n.contains("window") ||
                n.contains("Game") || n.contains("game")) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(mc);
                    if (!first) sb.append(",");
                    sb.append("{\"name\":\"").append(n).append("\",\"value\":\"").append(v != null ? v.getClass().getSimpleName() : "null").append("\"}");
                    first = false;
                } catch (Exception e) {
                    if (!first) sb.append(",");
                    sb.append("{\"name\":\"").append(n).append("\",\"error\":\"").append(e.getMessage()).append("\"}");
                    first = false;
                }
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    public static String setPlayerRotation(Object mc, float yaw, float pitch) {
        try {
            Object player = getPlayer(mc);
            if (player == null) return "{\"error\":\"no player\"}";
            setRotField(player, "yRot", yaw);
            setRotField(player, "xRot", pitch);
            setRotField(player, "yawRot", yaw);
            setRotField(player, "xRotO", pitch);
            setRotField(player, "yRotO", yaw);
            setRotField(player, "oYRot", yaw);
            setRotField(player, "oXRot", pitch);
            setRotField(player, "rotationYaw", yaw);
            setRotField(player, "rotationPitch", pitch);
            setRotField(player, "prevRotationYaw", yaw);
            setRotField(player, "prevRotationPitch", pitch);
            // 1.12.2 SRG runtime field names (issue #76 B5): the fuzzy
            // fragments above never match these, so the write used to fail
            // silently while the tool still reported success.
            setRotField(player, "field_70177_z", yaw);   // rotationYaw
            setRotField(player, "field_70125_A", pitch); // rotationPitch
            setRotField(player, "field_70126_B", yaw);   // prevRotationYaw
            setRotField(player, "field_70127_C", pitch); // prevRotationPitch
            // Read back and verify: never fabricate success when no rotation
            // field accepted the write (issue #76 B5).
            float[] now = getPlayerRotation(player);
            if (Math.abs(now[0] - yaw) > 0.01f && Math.abs(now[1] - pitch) > 0.01f) {
                return "{\"error\":\"rotation fields not writable on " + player.getClass().getName()
                        + "\",\"read\":[" + now[0] + "," + now[1] + "]}";
            }
            return "{\"rot_set\":true,\"yaw\":" + yaw + ",\"pitch\":" + pitch + "}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String deltaPlayerRotation(Object mc, float deltaYaw, float deltaPitch) {
        try {
            Object player = getPlayer(mc);
            if (player == null) return "{\"error\":\"no player\"}";
            float currentYaw = getRotField(player, "yRot", "rotationYaw", "field_70177_z");
            float currentPitch = getRotField(player, "xRot", "rotationPitch", "field_70125_A");
            float newYaw = currentYaw + deltaYaw;
            float newPitch = Math.max(-90f, Math.min(90f, currentPitch + deltaPitch));
            String result = setPlayerRotation(mc, newYaw, newPitch);
            if (result.contains("\"error\"")) return result;
            return "{\"rot_delta\":true,\"from\":[" + currentYaw + "," + currentPitch + "],\"to\":[" + newYaw + "," + newPitch + "]}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String doRightClick(Object mc) {
        try {
            Object screen = null;
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName();
                if ((mn.equals("screen") || mn.equals("currentScreen")) && m.getParameterCount() == 0) {
                    try { m.setAccessible(true); screen = m.invoke(mc); break; } catch (Exception ignored) {}
                }
            }
            if (screen == null) {
                for (Field f : ReflectionCache.getAllFields(mc.getClass())) {
                    if (f.getType().getSimpleName().contains("Screen") || f.getType().getSimpleName().contains("GuiScreen")) {
                        try { f.setAccessible(true); screen = f.get(mc); break; } catch (Exception ignored) {}
                    }
                }
            }
            if (screen != null) {
                long handle = WindowHelper.getWindowHandle(mc);
                Object mouseHandler = ReflectionCache.getMouseHandler(mc);
                if (mouseHandler != null && handle != 0) {
                    Method target = ReflectionCache.findMouseButtonMethod(mouseHandler.getClass());
                    if (target != null) {
                        target.setAccessible(true);
                        Class<?>[] tpt = target.getParameterTypes();
                        if (tpt.length == 3 && tpt[1] != int.class) {
                            Object mi1 = xyz.langyo.minecraft.mcp.common.InputInjectionHelper.createMouseInputPublic(tpt[1], 1, 0);
                            Object mi0 = xyz.langyo.minecraft.mcp.common.InputInjectionHelper.createMouseInputPublic(tpt[1], 1, 0);
                            if (mi1 != null && mi0 != null) {
                                target.invoke(mouseHandler, handle, mi1, 1);
                                Thread.sleep(50);
                                target.invoke(mouseHandler, handle, mi0, 0);
                            }
                        } else {
                            target.invoke(mouseHandler, handle, 1, 1, 0);
                            Thread.sleep(50);
                            target.invoke(mouseHandler, handle, 1, 0, 0);
                        }
                        return "{\"right_click\":true,\"via\":\"screen_mouseHandler\"}";
                    }
                }
                InputInjectionHelper.sendMouseButton(handle, 1, 1);
                Thread.sleep(100);
                InputInjectionHelper.sendMouseButton(handle, 1, 0);
                return "{\"right_click\":true,\"via\":\"screen_sendMouseButton\"}";
            }
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName();
                if ((mn.equals("startUseItem") || mn.equals("rightClickMouse") || mn.equals("func_147121_ag") || mn.equals("func_147118_ci"))
                        && m.getParameterCount() == 0) {
                    try {
                        m.setAccessible(true);
                        m.invoke(mc);
                        return "{\"right_click\":true,\"via\":\"startUseItem\",\"method\":\"" + mn + "\"}";
                    } catch (Exception ignored) {}
                }
            }
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName().toLowerCase();
                if (m.getParameterCount() == 0 && mn.contains("useitem") && !mn.contains("tick") && !mn.contains("render")) {
                    try {
                        m.setAccessible(true);
                        m.invoke(mc);
                        return "{\"right_click\":true,\"via\":\"useItem_generic\",\"method\":\"" + m.getName() + "\"}";
                    } catch (Exception ignored) {}
                }
            }
            return "{\"error\":\"no useItem method found for 3D rightClick\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String doUseItem(Object mc) {
        try {
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName();
                if ((mn.equals("startUseItem") || mn.equals("rightClickMouse") || mn.equals("func_147121_ag") || mn.equals("func_147118_ci"))
                        && m.getParameterCount() == 0) {
                    try {
                        m.setAccessible(true);
                        m.invoke(mc);
                        return "{\"use_item\":true,\"method\":\"" + mn + "\"}";
                    } catch (Exception ignored) {}
                }
            }
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName().toLowerCase();
                if (m.getParameterCount() == 0 && mn.contains("useitem") && !mn.contains("tick") && !mn.contains("render")) {
                    try {
                        m.setAccessible(true);
                        m.invoke(mc);
                        return "{\"use_item\":true,\"method\":\"" + m.getName() + "\"}";
                    } catch (Exception ignored) {}
                }
            }
            return "{\"error\":\"no useItem method found\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String doPlaceBlock(Object mc) {
        try {
            Object player = getPlayer(mc);
            if (player == null) return "{\"error\":\"no player\"}";
            Object gameMode = null;
            try { gameMode = mc.getClass().getMethod("gameMode").invoke(mc); } catch (Exception ignored) {}
            if (gameMode == null) {
                for (Field f : ReflectionCache.getAllFields(mc.getClass())) {
                    String fn = f.getName().toLowerCase();
                    if (fn.contains("gamemode") || fn.contains("interaction") || fn.contains("multiplayer") || fn.contains("playercontroller") || fn.contains("field_71442_b") || fn.contains("f_91072_")) {
                        try { f.setAccessible(true); gameMode = f.get(mc); ReflectionHelper.dbg("doPlaceBlock: found gameMode via field " + f.getName()); break; } catch (Exception ignored) {}
                    }
                }
            }
            if (gameMode == null) return "{\"error\":\"no gameMode\"}";
            double px = 0, py = 0, pz = 0;
            for (Method m : ReflectionCache.getAllMethods(player.getClass())) {
                if ((m.getName().equals("getX") || m.getName().equals("func_223148_aQ")) && m.getParameterCount() == 0) { m.setAccessible(true); px = ((Number)m.invoke(player)).doubleValue(); }
                if ((m.getName().equals("getY") || m.getName().equals("func_223149_e")) && m.getParameterCount() == 0) { m.setAccessible(true); py = ((Number)m.invoke(player)).doubleValue(); }
                if ((m.getName().equals("getZ") || m.getName().equals("func_223143_g")) && m.getParameterCount() == 0) { m.setAccessible(true); pz = ((Number)m.invoke(player)).doubleValue(); }
            }
            int bx = (int)Math.floor(px), by = (int)Math.floor(py) - 1, bz = (int)Math.floor(pz);
            ReflectionHelper.dbg("doPlaceBlock: player at " + px + "," + py + "," + pz + " placing at " + bx + "," + by + "," + bz);
            ReflectionHelper.dbg("doPlaceBlock: gameMode class=" + gameMode.getClass().getName());
            Class<?> vec3Class = null;
            try { vec3Class = Class.forName("net.minecraft.world.phys.Vec3"); } catch (ClassNotFoundException e) {
                vec3Class = Class.forName("net.minecraft.util.math.Vec3d");
            }
            Object hitVec = vec3Class.getConstructor(double.class, double.class, double.class).newInstance(px, by + 1.0, pz);
            Class<?> dirClass = null;
            Object dirUp = null;
            try { dirClass = Class.forName("net.minecraft.core.Direction"); } catch (ClassNotFoundException e) {
                dirClass = Class.forName("net.minecraft.util.math.Direction");
            }
            for (Object d : (Enum[])dirClass.getMethod("values").invoke(null)) { if (((Enum)d).name().equals("UP")) { dirUp = d; break; } }
            Class<?> bpClass = null;
            try { bpClass = Class.forName("net.minecraft.core.BlockPos"); } catch (ClassNotFoundException e) {
                bpClass = Class.forName("net.minecraft.util.math.BlockPos");
            }
            Object blockPos = bpClass.getConstructor(int.class, int.class, int.class).newInstance(bx, by, bz);
            Class<?> bhrClass = null;
            try { bhrClass = Class.forName("net.minecraft.world.phys.BlockHitResult"); } catch (ClassNotFoundException e) {
                bhrClass = Class.forName("net.minecraft.util.hit.BlockHitResult");
            }
            Object hitResult = bhrClass.getConstructor(vec3Class, dirClass, bpClass, boolean.class).newInstance(hitVec, dirUp, blockPos, false);
            Class<?> handClass = null;
            try { handClass = Class.forName("net.minecraft.world.InteractionHand"); } catch (ClassNotFoundException e) {
                handClass = Class.forName("net.minecraft.util.Hand");
            }
            Object mainHand = null;
            for (Object h : (Enum[])handClass.getMethod("values").invoke(null)) { if (((Enum)h).name().equals("MAIN_HAND")) { mainHand = h; break; } }
            boolean placed = false;
            StringBuilder methodsInfo = new StringBuilder();
            for (Method m : ReflectionCache.getAllMethods(gameMode.getClass())) {
                String mn = m.getName();
                Class<?>[] pts = m.getParameterTypes();
                methodsInfo.append(mn).append("(").append(pts.length).append(") ");
                if (mn.equals("useItemOn") || mn.equals("func_180517_b") || mn.contains("useItemOn")
                        || mn.startsWith("m_") || mn.startsWith("func_")) {
                    if (pts.length >= 3) {
                        try {
                            m.setAccessible(true);
                            if (pts.length == 4) {
                                m.invoke(gameMode, player, mainHand, hitResult);
                            } else if (pts.length == 3) {
                                m.invoke(gameMode, player, mainHand, hitResult);
                            }
                            placed = true;
                            ReflectionHelper.dbg("doPlaceBlock: OK via " + mn + "(" + pts.length + ")");
                            break;
                        } catch (Exception ex) {
                            ReflectionHelper.dbg("doPlaceBlock: " + mn + " failed: " + ex.getMessage());
                        }
                    }
                }
            }
            if (!placed) {
                for (Method m : ReflectionCache.getAllMethods(gameMode.getClass())) {
                    String mn = m.getName().toLowerCase();
                    if (mn.contains("useitem") && !mn.contains("continue") && m.getParameterCount() >= 2) {
                        try { m.setAccessible(true); m.invoke(gameMode, player, mainHand, hitResult); placed = true; ReflectionHelper.dbg("doPlaceBlock: OK via " + m.getName()); break; }
                        catch (Exception ex) { ReflectionHelper.dbg("doPlaceBlock: " + m.getName() + " failed: " + ex.getMessage()); }
                    }
                }
            }
            if (!placed) {
                for (Method m : ReflectionCache.getAllMethods(gameMode.getClass())) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (m.getParameterCount() >= 3 && pts.length >= 3) {
                        boolean hasPlayer = false, hasHand = false, hasHit = false;
                        for (Class<?> pt : pts) {
                            if (pt.getSimpleName().contains("Player")) hasPlayer = true;
                            if (pt.getSimpleName().contains("Hand") || pt.getSimpleName().contains("InteractionHand")) hasHand = true;
                            if (pt.getSimpleName().contains("Hit") || pt.getSimpleName().contains("BlockHit")) hasHit = true;
                        }
                        if (hasPlayer && hasHand && hasHit) {
                            try { m.setAccessible(true); m.invoke(gameMode, player, mainHand, hitResult); placed = true; ReflectionHelper.dbg("doPlaceBlock: OK via sig-match " + m.getName()); break; }
                            catch (Exception ex) { ReflectionHelper.dbg("doPlaceBlock: sig-match " + m.getName() + " failed: " + ex.getMessage()); }
                        }
                    }
                }
            }
            if (!placed) return "{\"error\":\"no useItemOn method found on gameMode\",\"methods\":\"" + methodsInfo + "\"}";
            return "{\"placed\":true,\"at\":[" + bx + "," + by + "," + bz + "]}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String openChatScreen(Object mc) {
        try {
            Class<?> chatScreenClass = null;
            for (String cn : CHAT_SCREEN_CLASSES_CROSS_VERSION) {
                if (!isAllowedPacketClass(cn)) continue;
                try { chatScreenClass = Class.forName(cn); break; } catch (ClassNotFoundException ignored) {}
            }
            if (chatScreenClass == null) return "{\"error\":\"ChatScreen class not found\"}";
            // 26.2 added a required "isDraft" flag: (String), (String, boolean)
            // and (String, boolean, boolean) are the three historical shapes.
            Object chatScreen = null;
            Object[][] ctorArgs = {{""}, {"", Boolean.FALSE}, {"", Boolean.FALSE, Boolean.FALSE}};
            for (Object[] args : ctorArgs) {
                try {
                    Class<?>[] types = new Class<?>[args.length];
                    for (int i = 0; i < args.length; i++) {
                        types[i] = args[i] instanceof Boolean ? boolean.class : String.class;
                    }
                    chatScreen = chatScreenClass.getConstructor(types).newInstance(args);
                    break;
                } catch (Exception ignored) {}
            }
            if (chatScreen == null) {
                try { chatScreen = chatScreenClass.getConstructor().newInstance(); } catch (Exception ignored) {}
            }
            if (chatScreen == null) return "{\"error\":\"ChatScreen instantiation failed\"}";
            ReflectionCache.ScreenSet set = ReflectionCache.setScreenDetail(mc, chatScreen);
            if (set.via != null) {
                return "{\"chat_opened\":true,\"screen\":\"" + chatScreenClass.getSimpleName() + "\"}";
            }
            return "{\"error\":\"" + set.error + "\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String closeScreen(Object mc) {
        try {
            Object screen = ReflectionCache.getCurrentScreen(mc);
            if (screen == null) return "{\"error\":\"no screen to close\"}";
            String sn = screen.getClass().getSimpleName();
            boolean keyPressedWorked = false;
            int[] escapeKeys = {256, 1};
            for (int escapeKey : escapeKeys) {
                for (Method m : ReflectionCache.getAllMethods(screen.getClass())) {
                    String n = m.getName();
                    if ((n.equals("keyPressed") || n.contains("keyPressed"))
                            && m.getParameterCount() >= 3) {
                        try {
                            m.setAccessible(true);
                            Object[] args = new Object[m.getParameterCount()];
                            args[0] = escapeKey;
                            args[1] = 0;
                            args[2] = 0;
                            for (int i = 3; i < args.length; i++) args[i] = 0;
                            Object result = m.invoke(screen, args);
                            if (Boolean.TRUE.equals(result)) keyPressedWorked = true;
                        } catch (Exception ignored) {}
                    }
                }
                if (keyPressedWorked) break;
            }
            if (!keyPressedWorked) {
                ReflectionCache.ScreenSet set = ReflectionCache.setScreenDetail(mc, null,
                        "setScreen", "displayGuiScreen", "setGuiScreen", "openScreen", "func_147108_a", "m_91152_");
                if (set.via != null) return "{\"screen_closed\":true,\"method\":\"" + set.via + "(null)\",\"was\":\"" + sn + "\"}";
                // A runtime that failed the call must not be told the screen is gone; one
                // without any screen setter keeps the answer it always gave.
                if (set.found) return "{\"error\":\"" + set.error + "\",\"was\":\"" + sn + "\"}";
            }
            return "{\"screen_closed\":true,\"method\":\"keyPressed(ESCAPE)\",\"was\":\"" + sn + "\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String switchTab(Object mc, int tabIndex) {
        try {
            Object screen = ReflectionCache.getCurrentScreen(mc);
            if (screen == null) return "{\"error\":\"no screen\"}";
            Object tabBar = null;
            for (Field f : ReflectionCache.getAllFields(screen.getClass())) {
                String fn = f.getName();
                if (fn.equals("tabNavigationBar") || fn.contains("tabNavigation") || fn.contains("tabBar")) {
                    try {
                        f.setAccessible(true);
                        tabBar = f.get(screen);
                        if (tabBar != null) break;
                    } catch (Exception ignored) {}
                }
            }
            if (tabBar == null) {
                for (Field f : ReflectionCache.getAllFields(screen.getClass())) {
                    try {
                        f.setAccessible(true);
                        Object val = f.get(screen);
                        if (val != null && val.getClass().getSimpleName().equals("TabNavigationBar")) {
                            tabBar = val;
                            break;
                        }
                    } catch (Exception ignored) {}
                }
            }
            if (tabBar == null) return "{\"error\":\"no TabNavigationBar found on " + screen.getClass().getSimpleName() + "\"}";
            for (Method m : ReflectionCache.getAllMethods(tabBar.getClass())) {
                if (m.getName().equals("selectTab") && m.getParameterCount() == 2) {
                    try {
                        m.setAccessible(true);
                        m.invoke(tabBar, tabIndex, true);
                        return "{\"switched\":true,\"tab\":" + tabIndex + ",\"screen\":\"" + screen.getClass().getSimpleName() + "\"}";
                    } catch (Exception e) {
                        return "{\"error\":\"selectTab failed: " + e.getMessage() + "\"}";
                    }
                }
            }
            for (Method m : ReflectionCache.getAllMethods(tabBar.getClass())) {
                String mn = m.getName();
                if (mn.contains("select") && m.getParameterCount() >= 1) {
                    try {
                        m.setAccessible(true);
                        if (m.getParameterCount() == 1) {
                            m.invoke(tabBar, tabIndex);
                        } else if (m.getParameterCount() == 2) {
                            m.invoke(tabBar, tabIndex, true);
                        }
                        return "{\"switched\":true,\"tab\":" + tabIndex + ",\"via\":\"" + mn + "\"}";
                    } catch (Exception e) {
                        return "{\"error\":\"" + mn + " failed: " + e.getMessage() + "\"}";
                    }
                }
            }
            return "{\"error\":\"no selectTab method on TabNavigationBar\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String setGameMode(Object mc, String gameMode) {
        try {
            Object server = null;
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName();
                if ((mn.equals("getSingleplayerServer") || mn.equals("getServer") || mn.equals("getIntegratedServer") || mn.equals("func_71401_C")) && m.getParameterCount() == 0) {
                    try { server = m.invoke(mc); if (server != null) break; } catch (Exception ignored) {}
                }
            }
            if (server == null) {
                for (Field f : ReflectionCache.getAllFields(mc.getClass())) {
                    String n = f.getName();
                    if (n.equals("singleplayerServer") || n.contains("integratedServer") || n.equals("field_71437_Z")) {
                        try { f.setAccessible(true); server = f.get(mc); if (server != null) break; } catch (Exception ignored) {}
                    }
                }
            }
            if (server == null) return "{\"error\":\"no singleplayer server\"}";
            for (Method m : ReflectionCache.getAllMethods(server.getClass())) {
                if (m.getName().equals("getPlayerList") && m.getParameterCount() == 0) {
                    Object playerList = m.invoke(server);
                    for (Method pm : ReflectionCache.getAllMethods(playerList.getClass())) {
                        if ((pm.getName().equals("getPlayers") || pm.getName().equals("getPlayerList"))
                                && pm.getParameterCount() == 0 && java.util.List.class.isAssignableFrom(pm.getReturnType())) {
                            java.util.List<?> players = (java.util.List<?>) pm.invoke(playerList);
                            if (!players.isEmpty()) {
                                Object serverPlayer = players.get(0);
                                for (Method sm : ReflectionCache.getAllMethods(serverPlayer.getClass())) {
                                    if (sm.getName().equals("setGameMode") || sm.getName().equals("setGameType") || sm.getName().equals("setPlayerMode")) {
                                        if (sm.getParameterCount() == 1) {
                                            Class<?> pt = sm.getParameterTypes()[0];
                                            for (String gtClass : GAME_TYPE_CLASSES_CROSS_VERSION) {
                                                if (!isAllowedPacketClass(gtClass)) continue;
                                                try {
                                                    Class<?> gc = Class.forName(gtClass);
                                                    for (Object e : gc.getEnumConstants()) {
                                                        String en = ((Enum<?>) e).name().toUpperCase();
                                                        if (en.equals(gameMode.toUpperCase()) || en.startsWith(gameMode.toUpperCase().substring(0, 3))) {
                                                            sm.setAccessible(true);
                                                            sm.invoke(serverPlayer, e);
                                                            return "{\"gamemode_set\":true,\"mode\":\"" + en + "\"}";
                                                        }
                                                    }
                                                } catch (ClassNotFoundException ignored) {}
                                            }
                                            int modeId = gameMode.toLowerCase().equals("creative") ? 1 :
                                                         gameMode.toLowerCase().equals("adventure") ? 2 :
                                                         gameMode.toLowerCase().equals("spectator") ? 3 : 0;
                                            if (pt == int.class) {
                                                sm.setAccessible(true);
                                                sm.invoke(serverPlayer, modeId);
                                                return "{\"gamemode_set\":true,\"mode_id\":" + modeId + "}";
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            for (Method m : ReflectionCache.getAllMethods(server.getClass())) {
                if ((m.getName().equals("execute") || m.getName().equals("runCommand"))
                        && m.getParameterCount() >= 1 && m.getParameterTypes()[0] == String.class) {
                    try {
                        m.setAccessible(true);
                        Object result = m.invoke(server, "gamemode " + gameMode + " Player");
                        return "{\"gamemode_set\":true,\"via\":\"server.execute\"}";
                    } catch (Exception ignored) {}
                }
            }
            for (Method m : ReflectionCache.getAllMethods(server.getClass())) {
                if (m.getName().equals("getCommands") && m.getParameterCount() == 0) {
                    Object commands = m.invoke(server);
                    for (Method cm : ReflectionCache.getAllMethods(commands.getClass())) {
                        if ((cm.getName().equals("performPrefixedCommand") || cm.getName().equals("execute"))
                                && cm.getParameterCount() >= 2) {
                            try {
                                Class<?>[] pts = cm.getParameterTypes();
                                Object source = null;
                                for (Method sm : ReflectionCache.getAllMethods(server.getClass())) {
                                    if (sm.getName().equals("createCommandSourceStack") && sm.getParameterCount() == 0) {
                                        source = sm.invoke(server); break;
                                    }
                                }
                                if (source != null) {
                                    cm.setAccessible(true);
                                    cm.invoke(commands, source, "gamemode " + gameMode);
                                    return "{\"gamemode_set\":true,\"via\":\"commands.performPrefixed\"}";
                                }
                            } catch (Exception e) { ReflectionHelper.dbg("setGameMode cmd fail: " + e.getMessage()); }
                        }
                    }
                }
            }
            return "{\"error\":\"could not set gamemode\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    public static String openPauseMenu(Object mc) {
        try {
            for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                String mn = m.getName();
                if (m.getParameterCount() == 1 && mn.equals("pause")) {
                    try {
                        m.setAccessible(true);
                        m.invoke(mc, false);
                        return "{\"paused\":true,\"method\":\"" + mn + "\"}";
                    } catch (Exception ignored) {}
                }
            }
            Class<?> screenClass = null;
            for (String cn : PAUSE_SCREEN_CLASSES_CROSS_VERSION) {
                if (!isAllowedPacketClass(cn)) continue;
                try { screenClass = Class.forName(cn); break; } catch (ClassNotFoundException ignored) {}
            }
            if (screenClass != null) {
                Object screen = null;
                try { screen = screenClass.getConstructor(boolean.class).newInstance(true); }
                catch (Exception ignored) {
                    try { screen = screenClass.getConstructor().newInstance(); }
                    catch (Exception ignored2) {}
                }
                if (screen != null) {
                    ReflectionCache.ScreenSet set = ReflectionCache.setScreenDetail(mc, screen);
                    if (set.via != null) return "{\"paused\":true,\"method\":\"" + set.via + "(" + screenClass.getSimpleName() + ")\"}";
                    if (set.found) return "{\"error\":\"" + set.error + "\"}";
                }
            }
            // A game that gives its pause screen another class name, as a
            // production Fabric game does, gets the method that the Escape key
            // calls. pauseGame takes one boolean from 1.14 on, and false opens
            // the pause menu. It does nothing while no world is loaded, so it
            // is called only then. Its names are func_71385_j in the Forge SRG
            // names up to 1.16.5, m_91358_ from 1.17.1 on, and method_20539 in
            // a production Fabric game (read from the Forge mapping files of
            // 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.20.1 and 1.20.4, the
            // intermediary files of 1.14.4, 1.15.2, 1.16.5 and 1.17.1, and the
            // Yarn file of 1.20.1).
            if (getLevel(mc) != null) {
                for (Method m : ReflectionCache.getAllMethods(mc.getClass())) {
                    String mn = m.getName();
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == boolean.class
                            && (mn.equals("pauseGame") || mn.equals("func_71385_j") || mn.equals("m_91358_") || mn.equals("method_20539"))) {
                        try {
                            m.setAccessible(true);
                            m.invoke(mc, false);
                            return "{\"paused\":true,\"method\":\"" + mn + "\"}";
                        } catch (Exception ignored) {}
                    }
                }
            }
            return "{\"error\":\"no pause method found\"}";
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    private static Object getPlayer(Object mc) throws Exception {
        return ReflectionCache.getPlayer(mc);
    }

    private static Object getLevel(Object mc) throws Exception {
        return ReflectionCache.getLevel(mc);
    }

    private static Object getPlayerLevel(Object player) throws Exception {
        return ReflectionCache.getPlayerLevel(player);
    }

    private static Object fieldOrNull(Object obj, String fieldName) {
        try {
            Field f = obj.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(obj);
        } catch (Exception e) { return null; }
    }

    private static String invokeString(Object obj, String... methodNames) {
        for (String methodName : methodNames) {
            try {
                Object r = obj.getClass().getMethod(methodName).invoke(obj);
                if (r != null && !r.toString().isEmpty()) return r.toString();
            } catch (Exception ignored) {}
        }
        return "";
    }

    private static Object invokeOrNull(Object obj, String methodName) {
        try { return obj.getClass().getMethod(methodName).invoke(obj); }
        catch (Exception e) { return null; }
    }

    /**
     * Save name from the integrated server's WorldData (1.13+), or null when
     * there is no integrated server or the accessors are not known for this
     * runtime.
     */
    private static String integratedSaveName(Object mc) {
        // Production Fabric plays on intermediary names, so the Mojang /
        // SRG candidates miss: method_27728 is MinecraftServer#getWorldData
        // and method_150 is WorldData#getLevelName - both stable across
        // 1.18.2, 1.20.6, 1.21.1 and 1.21.11 (checked descriptor-anchored
        // against each version's published intermediary file: the descriptor
        // returns the WorldData / String shape on all four).
        Object server = findIntegratedServer(mc);
        Object wd = server != null ? invokeExact(server, "getWorldData", "m_129910_", "method_27728") : null;
        return wd != null ? invokeExactString(wd, "getLevelName", "m_5462_", "method_150") : null;
    }

    // ============================================================
    // EXACT-NAME LOOKUPS (Forge SRG runtimes)
    // ============================================================
    // Forge plays 1.13-1.20.x in production on SRG names (func_*/field_* up
    // to 1.16.5, then the renumbered m_*/f_* ids from 1.17), where none of
    // the Mojang names the loose candidate passes key on exist. The 1.17+
    // ids used by the callers were read off MCPConfig + the official
    // mappings for 1.17.1, 1.18.2, 1.19.4 and 1.20.1 and are identical on
    // all four (issue #100). They return null everywhere else, so the loose
    // passes stay in charge on the other runtimes.

    /** Returned by the exact-name helpers when no method carries one of the names. */
    private static final Object NOT_FOUND = new Object();

    /** Value of the first 0-arg method carrying one of the exact names, or null. */
    private static Object invokeExact(Object obj, String... names) {
        if (obj == null) return null;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                Object r = invokeIfNamed(m, obj, names);
                if (r != NOT_FOUND) return r;
            }
            // Interface accessors dispatch to the implementation, e.g. the
            // default LevelAccessor#getDifficulty.
            for (Class<?> i : c.getInterfaces()) {
                Object r = invokeExactInterface(i, obj, names);
                if (r != NOT_FOUND) return r;
            }
        }
        return null;
    }

    private static Object invokeExactInterface(Class<?> iface, Object obj, String... names) {
        for (Method m : iface.getDeclaredMethods()) {
            Object r = invokeIfNamed(m, obj, names);
            if (r != NOT_FOUND) return r;
        }
        for (Class<?> parent : iface.getInterfaces()) {
            Object r = invokeExactInterface(parent, obj, names);
            if (r != NOT_FOUND) return r;
        }
        return NOT_FOUND;
    }

    /**
     * NOT_FOUND for a static or non-0-arg method or one carrying none of the
     * names, null when the named method throws, else its value.
     */
    private static Object invokeIfNamed(Method m, Object obj, String... names) {
        if (m.getParameterCount() != 0 || java.lang.reflect.Modifier.isStatic(m.getModifiers())) return NOT_FOUND;
        for (String name : names) {
            if (!m.getName().equals(name)) continue;
            try { m.setAccessible(true); return m.invoke(obj); } catch (Exception e) { return null; }
        }
        return NOT_FOUND;
    }

    private static String invokeExactString(Object obj, String... names) {
        Object r = invokeExact(obj, names);
        return r != null ? r.toString() : null;
    }

    /** Value of the first instance field carrying one of the exact names, or null. */
    private static Object readFieldExact(Object obj, String... names) {
        if (obj == null) return null;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                for (String name : names) {
                    if (f.getName().equals(name)) {
                        try { f.setAccessible(true); return f.get(obj); } catch (Exception e) { return null; }
                    }
                }
            }
        }
        return null;
    }

    private static double getDouble(Object obj, String... names) throws Exception {
        for (String name : names) {
            try {
                for (Method m : ReflectionCache.getAllMethods(obj.getClass())) {
                    if (m.getName().equals(name) && m.getParameterCount() == 0 && (m.getReturnType() == double.class || m.getReturnType() == float.class)) {
                        m.setAccessible(true);
                        Object v = m.invoke(obj);
                        return ((Number) v).doubleValue();
                    }
                }
            } catch (Exception ignored) {}
            try {
                for (Field f : ReflectionCache.getAllFields(obj.getClass())) {
                    if (f.getName().equals(name) && (f.getType() == double.class || f.getType() == float.class)) {
                        f.setAccessible(true);
                        return f.getDouble(obj);
                    }
                }
            } catch (Exception ignored) {}
        }
        return 0.0;
    }

    private static void setRotField(Object player, String fieldName, float value) throws Exception {
        for (Field f : ReflectionCache.getAllFields(player.getClass())) {
            if (f.getName().equals(fieldName) || f.getName().contains(srgSafe(fieldName))) {
                if (f.getType() == float.class || f.getType() == double.class) {
                    f.setAccessible(true);
                    if (f.getType() == double.class) f.setDouble(player, (double)value);
                    else f.setFloat(player, value);
                    return;
                }
            }
        }
    }

    private static float getRotField(Object player, String... fieldNames) throws Exception {
        for (String fieldName : fieldNames) {
            for (Field f : ReflectionCache.getAllFields(player.getClass())) {
                if (f.getName().equals(fieldName) || f.getName().contains(srgSafe(fieldName))) {
                    if (f.getType() == float.class || f.getType() == double.class) {
                        f.setAccessible(true);
                        if (f.getType() == double.class) return (float)f.getDouble(player);
                        return f.getFloat(player);
                    }
                }
            }
        }
        return 0f;
    }

    private static String srgSafe(String name) {
        switch (name) {
            case "yRot": return "146127";
            case "xRot": return "146118";
            case "yRotO": return "146128";
            case "xRotO": return "146119";
            case "yawRot": return "36076";
            case "oYRot": return "36080";
            case "oXRot": return "36081";
            // 1.12.2 SRG entity rotation fields (issue #76 B5). The old
            // fragments ("779"/"780"/...) matched nothing on any runtime.
            case "rotationYaw": return "70177";
            case "rotationPitch": return "70125";
            case "prevRotationYaw": return "70126";
            case "prevRotationPitch": return "70127";
            default: return name;
        }
    }
}
