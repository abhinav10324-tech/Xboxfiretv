
package com.vork.gamepad;

import android.app.*;
import android.os.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.util.*;

public class MainActivity extends Activity {

    BluetoothAdapter adapter;
    BluetoothHidDevice hid;
    BluetoothDevice host;
    WebView web;
    TextView status;
    boolean registered = false;

    final int REQ = 44;
    final int DISCOVERABLE_SECONDS = 300;

    final String[] BT_PERMISSIONS = {
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_ADVERTISE"
    };

    final byte[] descriptor = new byte[] {
        (byte)0x05,0x01,(byte)0x09,0x05,(byte)0xA1,0x01,
        (byte)0x85,0x01,(byte)0x05,0x09,(byte)0x19,0x01,
        (byte)0x29,0x10,(byte)0x15,0x00,(byte)0x25,0x01,
        (byte)0x95,0x10,(byte)0x75,0x01,(byte)0x81,0x02,
        (byte)0x05,0x01,(byte)0x09,0x39,(byte)0x15,0x00,
        (byte)0x25,0x07,(byte)0x35,0x00,(byte)0x46,0x3B,
        0x01,(byte)0x65,0x14,(byte)0x75,0x04,(byte)0x95,
        0x01,(byte)0x81,0x42,(byte)0x75,0x04,(byte)0x95,
        0x01,(byte)0x81,0x03,(byte)0x05,0x01,(byte)0x09,
        0x30,(byte)0x09,0x31,(byte)0x09,0x33,(byte)0x09,
        0x34,(byte)0x15,(byte)0x81,(byte)0x25,0x7F,
        (byte)0x75,0x08,(byte)0x95,0x04,(byte)0x81,0x02,
        (byte)0x09,0x32,(byte)0x09,0x35,(byte)0x15,0x00,
        (byte)0x26,(byte)0xFF,0x00,(byte)0x75,0x08,
        (byte)0x95,0x02,(byte)0x81,0x02,(byte)0xC0
    };

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);

        getWindow().getDecorView().setSystemUiVisibility(
            5894 | 1024 | 512
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(16,19,24));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setPadding(12,8,12,8);
        status.setText("VORK GAMEPAD · Initializing Bluetooth…");
        root.addView(status);

        Button discoverButton = new Button(this);
        discoverButton.setText("MAKE DISCOVERABLE");
        discoverButton.setOnClickListener(v -> makeDiscoverable());
        root.addView(discoverButton);

        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(16,19,24));
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Bridge(), "bridge");

        root.addView(web, new LinearLayout.LayoutParams(
            -1, 0, 1
        ));

        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");

        if (Build.VERSION.SDK_INT >= 31 &&
            !hasBluetoothPermissions()) {
            requestPermissions(BT_PERMISSIONS, REQ);
        } else {
            initBluetooth();
        }
    }

    boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT < 31) return true;

        for (String permission : BT_PERMISSIONS) {
            if (checkSelfPermission(permission) !=
                PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(
        int requestCode, String[] permissions, int[] grants
    ) {
        super.onRequestPermissionsResult(
            requestCode, permissions, grants
        );

        if (requestCode == REQ) {
            if (hasBluetoothPermissions()) {
                initBluetooth();
            } else {
                say("Bluetooth permissions denied · Allow them in Settings");
            }
        }
    }

    void say(String message) {
        runOnUiThread(() -> {
            status.setText(message);

            if (web != null) {
                web.evaluateJavascript(
                    "setStatus(" + JSONObject.quote(message) + ")",
                    null
                );
            }
        });
    }

    void makeDiscoverable() {
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(
                "android.permission.BLUETOOTH_ADVERTISE"
            ) != PackageManager.PERMISSION_GRANTED) {

            requestPermissions(BT_PERMISSIONS, REQ);
            say("Allow Bluetooth permissions first");
            return;
        }

        try {
            Intent intent = new Intent(
                BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE
            );

            intent.putExtra(
                BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,
                DISCOVERABLE_SECONDS
            );

            startActivity(intent);
            say("Approve the Android prompt to make your tablet discoverable");

        } catch (Exception e) {
            say("Discoverability error: " + e.getMessage());
        }
    }

    void initBluetooth() {
        try {
            BluetoothManager manager =
                (BluetoothManager)getSystemService(BLUETOOTH_SERVICE);

            adapter = manager.getAdapter();

            if (adapter == null) {
                say("Bluetooth unavailable");
                return;
            }

            adapter.getProfileProxy(
                this,
                new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(
                        int profile, BluetoothProfile proxy
                    ) {
                        hid = (BluetoothHidDevice)proxy;
                        register();
                    }

                    @Override
                    public void onServiceDisconnected(int profile) {
                        hid = null;
                        registered = false;
                        say("Bluetooth HID disconnected");
                    }
                },
                BluetoothProfile.HID_DEVICE
            );

            say("Bluetooth ready · Registering gamepad");

        } catch (Exception e) {
            say("Bluetooth error: " + e.getMessage());
        }
    }

    void register() {
        try {
            BluetoothHidDeviceAppSdpSettings sdp =
                new BluetoothHidDeviceAppSdpSettings(
                    "VORK Gamepad",
                    "VORK Virtual Xbox-style Gamepad",
                    "VORK",
                    BluetoothHidDevice.SUBCLASS2_GAMEPAD,
                    descriptor
                );

            hid.registerApp(
                sdp,
                null,
                null,
                getMainExecutor(),
                new BluetoothHidDevice.Callback() {

                    @Override
                    public void onAppStatusChanged(
                        BluetoothDevice device, boolean plugged
                    ) {
                        registered = plugged;

                        say(plugged
                            ? "Gamepad ready · Make discoverable"
                            : "Gamepad not registered");
                    }

                    @Override
                    public void onConnectionStateChanged(
                        BluetoothDevice device, int state
                    ) {
                        if (state == BluetoothProfile.STATE_CONNECTED) {
                            host = device;
                            say("Connected to " + device.getName());

                        } else if (
                            state == BluetoothProfile.STATE_DISCONNECTED
                        ) {
                            host = null;
                            say("Disconnected · Pair from Fire TV");
                        }
                    }
                }
            );

        } catch (Exception e) {
            say("HID registration failed: " + e.getMessage());
        }
    }

    class Bridge {

        @JavascriptInterface
        public void scan() {
            runOnUiThread(() -> {
                if (adapter == null || !registered) {
                    say("Bluetooth HID not ready");
                    return;
                }

                try {
                    Set<BluetoothDevice> paired =
                        adapter.getBondedDevices();

                    ArrayList<BluetoothDevice> list =
                        new ArrayList<>();

                    for (BluetoothDevice device : paired) {
                        list.add(device);
                    }

                    if (list.isEmpty()) {
                        say("No paired devices · Pair from Fire TV first");
                        return;
                    }

                    String[] names = new String[list.size()];

                    for (int i = 0; i < list.size(); i++) {
                        names[i] = list.get(i).getName()
                            + " · " + list.get(i).getAddress();
                    }

                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Choose paired Fire TV")
                        .setItems(names, (dialog, index) -> {
                            host = list.get(index);
                            boolean ok = hid.connect(host);

                            say(ok
                                ? "Connecting to " + host.getName()
                                : "Connection request failed");
                        })
                        .setNegativeButton("Cancel", null)
                        .show();

                } catch (SecurityException e) {
                    say("Bluetooth permission required");
                }
            });
        }

        @JavascriptInterface
        public void disconnect() {
            try {
                if (hid != null && host != null) {
                    hid.disconnect(host);
                }

                host = null;
                say("Disconnected");

            } catch (Exception e) {
                say("Disconnect error");
            }
        }

        @JavascriptInterface
        public void report(
            int mask, int hat, int lx, int ly,
            int rx, int ry, int lt, int rt
        ) {
            if (hid == null || host == null || !registered) {
                return;
            }

            try {
                byte[] data = new byte[] {
                    (byte)mask,
                    (byte)(mask >> 8),
                    (byte)hat,
                    (byte)lx,
                    (byte)ly,
                    (byte)rx,
                    (byte)ry,
                    (byte)lt,
                    (byte)rt
                };

                hid.sendReport(host, 1, data);

            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (hid != null) {
                if (host != null) hid.disconnect(host);
                if (registered) hid.unregisterApp();

                if (adapter != null) {
                    adapter.closeProfileProxy(
                        BluetoothProfile.HID_DEVICE, hid
                    );
                }
            }
        } catch (Exception ignored) {
        }

        super.onDestroy();
    }
}
