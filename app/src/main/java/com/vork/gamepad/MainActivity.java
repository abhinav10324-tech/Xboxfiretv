package com.vork.gamepad;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Set;

public class MainActivity extends Activity {

    static final int REQ = 44;
    static final int DISCOVERABLE_SECONDS = 300;

    static final String[] BT_PERMISSIONS = {
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_ADVERTISE"
    };

    BluetoothAdapter adapter;
    BluetoothHidDevice hid;
    BluetoothDevice host;
    WebView web;

    boolean registered = false;
    boolean registering = false;
    boolean askedEnable = false;
    boolean pageReady = false;
    String lastStatus = "NOT CONNECTED";

    // Report ID 1 -> 9 bytes:
    //   2 bytes buttons (16 x 1 bit)
    //   1 byte  hat (4 bits) + 4 bits padding
    //   4 bytes X, Y, Z(right stick X), Rz(right stick Y)  signed -127..127
    //   2 bytes Brake (left trigger), Accelerator (right trigger)  0..255
    // Button bit positions match Android's Generic.kl (A=0x130, B=0x131, X=0x133, Y=0x134 ...)
    static final byte[] DESCRIPTOR = new byte[] {
        0x05, 0x01,                 // Usage Page (Generic Desktop)
        0x09, 0x05,                 // Usage (Game Pad)
        (byte)0xA1, 0x01,           // Collection (Application)
        (byte)0x85, 0x01,           //   Report ID 1

        0x05, 0x09,                 //   Usage Page (Button)
        0x19, 0x01,                 //   Usage Min (1)
        0x29, 0x10,                 //   Usage Max (16)
        0x15, 0x00,                 //   Logical Min 0
        0x25, 0x01,                 //   Logical Max 1
        0x75, 0x01,                 //   Report Size 1
        (byte)0x95, 0x10,           //   Report Count 16
        (byte)0x81, 0x02,           //   Input (Data,Var,Abs)

        0x05, 0x01,                 //   Usage Page (Generic Desktop)
        0x09, 0x39,                 //   Usage (Hat switch)
        0x15, 0x00,                 //   Logical Min 0
        0x25, 0x07,                 //   Logical Max 7
        0x35, 0x00,                 //   Physical Min 0
        0x46, 0x3B, 0x01,           //   Physical Max 315
        0x65, 0x14,                 //   Unit (degrees)
        0x75, 0x04,                 //   Report Size 4
        (byte)0x95, 0x01,           //   Report Count 1
        (byte)0x81, 0x42,           //   Input (Data,Var,Abs,Null state)

        0x35, 0x00,                 //   reset Physical Min
        0x45, 0x00,                 //   reset Physical Max
        0x65, 0x00,                 //   reset Unit
        0x75, 0x04,                 //   Report Size 4
        (byte)0x95, 0x01,           //   Report Count 1
        (byte)0x81, 0x03,           //   Input (Const) padding

        0x05, 0x01,                 //   Usage Page (Generic Desktop)
        0x09, 0x30,                 //   Usage (X)   left stick X
        0x09, 0x31,                 //   Usage (Y)   left stick Y
        0x09, 0x32,                 //   Usage (Z)   right stick X
        0x09, 0x35,                 //   Usage (Rz)  right stick Y
        0x15, (byte)0x81,           //   Logical Min -127
        0x25, 0x7F,                 //   Logical Max 127
        0x75, 0x08,                 //   Report Size 8
        (byte)0x95, 0x04,           //   Report Count 4
        (byte)0x81, 0x02,           //   Input (Data,Var,Abs)

        0x05, 0x02,                 //   Usage Page (Simulation Controls)
        0x09, (byte)0xC5,           //   Usage (Brake)        left trigger
        0x09, (byte)0xC4,           //   Usage (Accelerator)  right trigger
        0x15, 0x00,                 //   Logical Min 0
        0x26, (byte)0xFF, 0x00,     //   Logical Max 255
        0x75, 0x08,                 //   Report Size 8
        (byte)0x95, 0x02,           //   Report Count 2
        (byte)0x81, 0x02,           //   Input (Data,Var,Abs)

        (byte)0xC0                  // End Collection
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );

        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(16, 19, 24));
        web.getSettings().setJavaScriptEnabled(true);
        web.setLongClickable(false);
        web.setHapticFeedbackEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "bridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                pushStatus();
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");

        if (!hasBluetoothPermissions()) {
            requestPermissions(BT_PERMISSIONS, REQ);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Android silently unregisters HID apps when they leave the foreground,
        // so every time we come back we make sure we are registered again.
        if (hasBluetoothPermissions()) {
            ensureHid();
        }
    }

    boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT < 31) return true;
        for (String p : BT_PERMISSIONS) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == REQ) {
            if (hasBluetoothPermissions()) ensureHid();
            else say("Bluetooth permission denied · allow it in App Settings");
        }
    }

    // ---- status helpers ----
    void say(String message) {
        runOnUiThread(() -> {
            lastStatus = message;
            pushStatus();
        });
    }

    void pushStatus() {
        if (web != null && pageReady) {
            web.evaluateJavascript("setStatus(" + JSONObject.quote(lastStatus) + ")", null);
        }
    }

    String nameOf(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n != null ? n : d.getAddress();
        } catch (SecurityException e) {
            return "device";
        }
    }

    // ---- bluetooth setup ----
    void ensureHid() {
        try {
            if (adapter == null) {
                BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
                adapter = m != null ? m.getAdapter() : null;
            }
            if (adapter == null) {
                say("This device has no Bluetooth");
                return;
            }
            if (!adapter.isEnabled()) {
                say("Turn Bluetooth ON, then come back to the app");
                if (!askedEnable) {
                    askedEnable = true;
                    startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
                }
                return;
            }
            if (hid == null) {
                say("Starting Bluetooth gamepad…");
                adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        hid = (BluetoothHidDevice) proxy;
                        register();
                    }

                    @Override
                    public void onServiceDisconnected(int profile) {
                        hid = null;
                        registered = false;
                        registering = false;
                        say("Bluetooth HID service stopped");
                    }
                }, BluetoothProfile.HID_DEVICE);
            } else if (!registered) {
                register();
            }
        } catch (SecurityException e) {
            say("Bluetooth permission required");
        } catch (Exception e) {
            say("Bluetooth error: " + e.getMessage());
        }
    }

    void register() {
        if (hid == null || registered || registering) return;
        try {
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "VORK Gamepad",
                "VORK Virtual Gamepad",
                "VORK",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD,
                DESCRIPTOR
            );

            registering = true;
            boolean ok = hid.registerApp(sdp, null, null, getMainExecutor(),
                new BluetoothHidDevice.Callback() {

                    @Override
                    public void onAppStatusChanged(BluetoothDevice device, boolean isRegistered) {
                        registered = isRegistered;
                        registering = false;
                        if (isRegistered) {
                            if (device != null) host = device;
                            say(host != null
                                ? "Gamepad ready · tap CONNECT"
                                : "Gamepad ready · tap DISCOVERABLE, pair from Fire TV");
                        } else {
                            say("Gamepad not registered");
                        }
                    }

                    @Override
                    public void onConnectionStateChanged(BluetoothDevice device, int state) {
                        if (state == BluetoothProfile.STATE_CONNECTED) {
                            host = device;
                            say("CONNECTED · " + nameOf(device));
                        } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                            if (host != null && host.equals(device)) host = null;
                            say("Disconnected · tap CONNECT");
                        }
                    }
                });

            if (!ok) {
                registering = false;
                say("registerApp refused · this tablet may not support Bluetooth HID Device");
            }
        } catch (SecurityException e) {
            registering = false;
            say("Bluetooth permission required");
        } catch (Exception e) {
            registering = false;
            say("HID registration failed: " + e.getMessage());
        }
    }

    void makeDiscoverable() {
        if (!hasBluetoothPermissions()) {
            requestPermissions(BT_PERMISSIONS, REQ);
            return;
        }
        try {
            Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS);
            startActivity(i);
            say("Approve the prompt, then pair from Fire TV settings");
        } catch (Exception e) {
            say("Discoverable error: " + e.getMessage());
        }
    }

    // ---- bridge to the HTML ----
    class Bridge {

        @JavascriptInterface
        public void discover() {
            runOnUiThread(() -> makeDiscoverable());
        }

        @JavascriptInterface
        public void scan() {
            runOnUiThread(() -> {
                if (adapter == null || hid == null || !registered) {
                    say("Gamepad not ready yet");
                    ensureHid();
                    return;
                }
                try {
                    Set<BluetoothDevice> paired = adapter.getBondedDevices();
                    ArrayList<BluetoothDevice> list = new ArrayList<>(paired);

                    if (list.isEmpty()) {
                        say("No paired devices · pair from Fire TV first");
                        return;
                    }

                    String[] names = new String[list.size()];
                    for (int i = 0; i < list.size(); i++) {
                        names[i] = nameOf(list.get(i)) + "  ·  " + list.get(i).getAddress();
                    }

                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Choose your Fire TV")
                        .setItems(names, (dialog, index) -> {
                            BluetoothDevice target = list.get(index);
                            try {
                                host = target;
                                boolean ok = hid.connect(target);
                                say(ok ? "Connecting to " + nameOf(target) + "…"
                                       : "Connection request failed");
                            } catch (SecurityException e) {
                                say("Bluetooth permission required");
                            }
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
                if (hid != null && host != null) hid.disconnect(host);
                host = null;
                say("Disconnected");
            } catch (Exception e) {
                say("Disconnect error");
            }
        }

        @JavascriptInterface
        public void report(int mask, int hat, int lx, int ly, int rx, int ry, int lt, int rt) {
            BluetoothHidDevice h = hid;
            BluetoothDevice d = host;
            if (h == null || d == null || !registered) return;
            try {
                byte[] data = new byte[] {
                    (byte) mask,
                    (byte) (mask >> 8),
                    (byte) (hat & 0x0F),
                    (byte) lx,
                    (byte) ly,
                    (byte) rx,
                    (byte) ry,
                    (byte) lt,
                    (byte) rt
                };
                h.sendReport(d, 1, data);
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
                if (adapter != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
