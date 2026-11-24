package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import androidx.test.rule.ServiceTestRule;

import com.github.jjojala.hereish.nmea.GnssFix;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Starts the real service on the simulated receiver and waits for fixes. */
@RunWith(AndroidJUnit4.class)
public class ServiceSmokeTest {
    @Rule
    public final ServiceTestRule service = new ServiceTestRule();

    @Rule
    public final GrantPermissionRule permission =
            GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION);

    @Before
    public void useSimulatedReceiverWithoutNtrip() {
        Context context = ApplicationProvider.getApplicationContext();
        new GnssSettings(context).save(GnssSettings.SIMULATED, "", 10110, "", true);
        new NtripSettings(context).save(false, true,
                new com.github.jjojala.hereish.ntrip.NtripConfig("", 2101, "", "", "", false));
    }

    @Test
    public void serviceDeliversSimulatedFixes() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        IBinder binder = service.bindService(new Intent(context, ForegroundService.class));
        assertNotNull(binder);
        ForegroundService.LocalBinder local = (ForegroundService.LocalBinder) binder;

        CountDownLatch fixes = new CountDownLatch(2);
        AtomicReference<GnssFix> last = new AtomicReference<>();
        local.setFixListener(fix -> {
            last.set(fix);
            fixes.countDown();
        });

        assertTrue("no fixes from the simulated receiver", fixes.await(15, TimeUnit.SECONDS));
        assertEquals(60.17, last.get().latitude, 0.01);
        assertTrue(ForegroundService.isRunning());
        assertTrue(!local.isFixStale());
        local.setFixListener(null);
    }
}
