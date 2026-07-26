package com.echokey;

/** Pure device-capability policy, kept separate so every tier is unit tested. */
final class DeviceModelPolicy {
    static final String COMPACT_MODEL = "qwen2.5-0.5b-instruct-q6_k";
    static final String QUALITY_MODEL = "qwen2.5-1.5b-instruct-q4_k_m";
    private static final long SIX_GIB = 6L * 1024L * 1024L * 1024L;

    private DeviceModelPolicy() {}

    static String defaultTextModel(long totalMemoryBytes, boolean lowRam, boolean is64Bit) {
        return is64Bit && !lowRam && totalMemoryBytes >= SIX_GIB
                ? QUALITY_MODEL
                : COMPACT_MODEL;
    }
}
