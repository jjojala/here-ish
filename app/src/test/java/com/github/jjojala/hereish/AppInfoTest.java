package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AppInfoTest {
    @Test
    public void addsVersionToDescription() {
        assertEquals("About Here-ish\n\nVersion 0.3.0",
                AppInfo.descriptionWithVersion("About Here-ish", "0.3.0"));
    }
}
