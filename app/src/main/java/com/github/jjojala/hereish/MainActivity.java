package com.github.jjojala.hereish;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.widget.TextView;

import com.github.jjojala.hereish.nmea.GnssFix;

public class MainActivity extends Activity {
    private TextView fixView;
    private ForegroundService.LocalBinder binder;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            binder = (ForegroundService.LocalBinder) service;
            binder.setFixListener(MainActivity.this::showFix);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            binder = null;
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        fixView = findViewById(R.id.fix);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // No BIND_AUTO_CREATE: only observe a service that is already running.
        bindService(new Intent(this, ForegroundService.class), connection, 0);
    }

    @Override
    protected void onStop() {
        unbind();
        super.onStop();
    }

    public void startService(View view) {
        Intent intent = new Intent(this, ForegroundService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        if (binder == null) {
            bindService(intent, connection, 0);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    public void stopService(View view) {
        unbind();
        stopService(new Intent(this, ForegroundService.class));
        fixView.setText(R.string.no_fix);
    }

    private void unbind() {
        if (binder != null) {
            binder.setFixListener(null);
            binder = null;
        }
        try {
            unbindService(connection);
        } catch (IllegalArgumentException ignored) {
            // not bound
        }
    }

    private void showFix(GnssFix fix) {
        fixView.setText(getString(R.string.fix_format, fix.utcTime, fix.latitude,
                fix.longitude, fix.satellites, fix.quality));
    }
}
