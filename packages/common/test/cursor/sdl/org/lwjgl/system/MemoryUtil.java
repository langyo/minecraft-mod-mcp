package org.lwjgl.system;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/** The slice of LWJGL's MemoryUtil the bindings above need: a native
 *  allocation, and its address. */
public final class MemoryUtil {
    private static final Map<Long, ByteBuffer> buffers = new HashMap<>();
    private static long nextAddress = 0x7000_0000L;

    private MemoryUtil() {}

    public static ByteBuffer memAlloc(int size) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
        buffers.put(nextAddress, buffer);
        return buffer;
    }

    public static long memAddress(ByteBuffer buffer) {
        for (Map.Entry<Long, ByteBuffer> entry : buffers.entrySet()) {
            if (entry.getValue() == buffer) return entry.getKey();
        }
        throw new IllegalArgumentException("not a buffer this util allocated");
    }

    public static ByteBuffer bufferOf(long address) {
        return buffers.get(address);
    }
}
