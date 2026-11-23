package com.github.jjojala.hereish;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;

import com.github.jjojala.hereish.ntrip.NtripConfig;

public class NtripSettingsActivity extends Activity {
    private CheckBox enabled;
    private CheckBox tls;
    private EditText host;
    private EditText port;
    private EditText mountpoint;
    private EditText user;
    private EditText password;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ntrip_settings);
        enabled = findViewById(R.id.ntrip_enabled);
        tls = findViewById(R.id.ntrip_tls);
        host = findViewById(R.id.ntrip_host);
        port = findViewById(R.id.ntrip_port);
        mountpoint = findViewById(R.id.ntrip_mountpoint);
        user = findViewById(R.id.ntrip_user);
        password = findViewById(R.id.ntrip_password);

        NtripSettings settings = new NtripSettings(this);
        NtripConfig c = settings.load();
        enabled.setChecked(settings.isEnabled());
        tls.setChecked(c.tls);
        host.setText(c.host);
        port.setText(String.valueOf(c.port));
        mountpoint.setText(c.mountpoint);
        user.setText(c.user);
        password.setText(c.password);
    }

    public void save(View view) {
        int portNumber;
        try {
            portNumber = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException e) {
            portNumber = 2101;
        }
        new NtripSettings(this).save(enabled.isChecked(), new NtripConfig(
                host.getText().toString().trim(), portNumber,
                mountpoint.getText().toString().trim().replaceFirst("^/", ""),
                user.getText().toString().trim(), password.getText().toString(),
                tls.isChecked()));
        finish();
    }
}
