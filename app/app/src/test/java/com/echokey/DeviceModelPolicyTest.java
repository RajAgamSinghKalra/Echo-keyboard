package com.echokey;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DeviceModelPolicyTest {
    private static final long GIB = 1024L * 1024L * 1024L;

    @Test
    public void qualityModelRequiresAllThreeCapabilities() {
        assertEquals(
                DeviceModelPolicy.QUALITY_MODEL,
                DeviceModelPolicy.defaultTextModel(8L * GIB, false, true));
        assertEquals(
                DeviceModelPolicy.COMPACT_MODEL,
                DeviceModelPolicy.defaultTextModel(4L * GIB, false, true));
        assertEquals(
                DeviceModelPolicy.COMPACT_MODEL,
                DeviceModelPolicy.defaultTextModel(8L * GIB, true, true));
        assertEquals(
                DeviceModelPolicy.COMPACT_MODEL,
                DeviceModelPolicy.defaultTextModel(8L * GIB, false, false));
    }

    @Test
    public void sixGiBBoundarySelectsQualityModel() {
        assertEquals(
                DeviceModelPolicy.QUALITY_MODEL,
                DeviceModelPolicy.defaultTextModel(6L * GIB, false, true));
    }
}
