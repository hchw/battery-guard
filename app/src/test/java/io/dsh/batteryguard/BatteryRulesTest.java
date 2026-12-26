package io.dsh.batteryguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BatteryRulesTest {
    private static final int UNPLUGGED = 0;
    private static final int USB = 2;
    private static final int AC = 1;

    @Test
    public void percentHandlesScale() {
        assertEquals(5, BatteryRules.percent(5, 100));
        assertEquals(50, BatteryRules.percent(50, 100));
        assertEquals(0, BatteryRules.percent(0, 100));
        assertEquals(-1, BatteryRules.percent(-1, 100));
        assertEquals(-1, BatteryRules.percent(50, 0));
    }

    @Test
    public void triggersAtOrBelowThresholdOnlyWhileDischarging() {
        assertTrue(BatteryRules.shouldTrigger(5, 100, 5, UNPLUGGED, 3));
        assertTrue(BatteryRules.shouldTrigger(4, 100, 5, UNPLUGGED, 3));
        assertTrue(BatteryRules.shouldTrigger(0, 100, 5, UNPLUGGED, 3));
        assertFalse(BatteryRules.shouldTrigger(6, 100, 5, UNPLUGGED, 3));
        assertFalse(BatteryRules.shouldTrigger(50, 100, 5, UNPLUGGED, 3));
    }

    @Test
    public void neverTriggersWhilePluggedOrCharging() {
        assertFalse(BatteryRules.shouldTrigger(5, 100, 5, USB, 3));
        assertFalse(BatteryRules.shouldTrigger(5, 100, 5, AC, 3));
        assertFalse(BatteryRules.shouldTrigger(5, 100, 5, USB, BatteryRules.STATUS_CHARGING));
        assertFalse(BatteryRules.shouldTrigger(5, 100, 5, UNPLUGGED, BatteryRules.STATUS_CHARGING));
        assertFalse(BatteryRules.shouldTrigger(100, 100, 5, USB, BatteryRules.STATUS_FULL));
    }

    @Test
    public void thresholdComparisonScalesWithConfiguredValue() {
        assertTrue(BatteryRules.shouldTrigger(10, 100, 10, UNPLUGGED, 3));
        assertFalse(BatteryRules.shouldTrigger(10, 100, 9, UNPLUGGED, 3));
        assertTrue(BatteryRules.shouldTrigger(10, 200, 5, UNPLUGGED, 3));
    }
}
