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
import java.util.concurrent.Executor;

public class MainActivity extends Activity {
  BluetoothAdapter adapter; BluetoothHidDevice hid; BluetoothDevice host;
  WebView web; TextView status; boolean registered=false;
  final int REQ=44;
  // Generic gamepad report: 16 buttons, 4-bit hat, four signed 8-bit axes, two 8-bit triggers.
  final byte[] descriptor = new byte[] {
    (byte)0x05,0x01,(byte)0x09,0x05,(byte)0xA1,0x01,
    (byte)0x85,0x01,(byte)0x05,0x09,(byte)0x19,0x01,(byte)0x29,0x10,
    (byte)0x15,0x00,(byte)0x25,0x01,(byte)0x95,0x10,(byte)0x75,0x01,(byte)0x81,0x02,
    (byte)0x05,0x01,(byte)0x09,0x39,(byte)0x15,0x00,(byte)0x25,0x07,
    (byte)0x35,0x00,(byte)0x46,0x3B,0x01,(byte)0x65,0x14,(byte)0x75,0x04,(byte)0x95,0x01,(byte)0x81,0x42,
    (byte)0x75,0x04,(byte)0x95,0x01,(byte)0x81,0x03,
    (byte)0x05,0x01,(byte)0x09,0x30,(byte)0x09,0x31,(byte)0x09,0x33,(byte)0x09,0x34,
    (byte)0x15,(byte)0x81,(byte)0x25,0x7F,(byte)0x75,0x08,(byte)0x95,0x04,(byte)0x81,0x02,
    (byte)0x09,0x32,(byte)0x09,0x35,(byte)0x15,0x00,(byte)0x26,(byte)0xFF,0x00,
    (byte)0x75,0x08,(byte)0x95,0x02,(byte)0x81,0x02,(byte)0xC0
  };
  @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().getDecorView().setSystemUiVisibility(5894|1024|512);
    LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.rgb(16,19,24));
    status=new TextView(this);status.setTextColor(Color.WHITE);status.setPadding(12,8,12,8);status.setText("VORK GAMEPAD · Initializing Bluetooth…");root.addView(status);
    web=new WebView(this);web.setBackgroundColor(Color.rgb(16,19,24));web.getSettings().setJavaScriptEnabled(true);web.addJavascriptInterface(new Bridge(),"bridge");root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);web.loadUrl("file:///android_asset/index.html");
    if(Build.VERSION.SDK_INT>=31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT","android.permission.BLUETOOTH_SCAN"},REQ);}
    else initBluetooth();
  }
  @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==REQ)initBluetooth();}
  void say(String s){runOnUiThread(()->{status.setText(s);web.evaluateJavascript("setStatus("+JSONObject.quote(s)+")",null);});}
  void initBluetooth(){
    try{BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);adapter=bm.getAdapter();if(adapter==null){say("Bluetooth unavailable");return;}
      adapter.getProfileProxy(this,new BluetoothProfile.ServiceListener(){
        public void onServiceConnected(int profile,BluetoothProfile proxy){hid=(BluetoothHidDevice)proxy;register();}
        public void onServiceDisconnected(int profile){hid=null;registered=false;say("Bluetooth HID disconnected");}
      },BluetoothProfile.HID_DEVICE);
      say("Bluetooth ready · Registering gamepad");
    }catch(Exception e){say("Bluetooth error: "+e.getMessage());}
  }
  void register(){
    try{
      BluetoothHidDeviceAppSdpSettings sdp=new BluetoothHidDeviceAppSdpSettings("VORK Gamepad","VORK Virtual Xbox-style Gamepad","VORK",BluetoothHidDevice.SUBCLASS1_JOYSTICK,descriptor);
      hid.registerApp(sdp,null,null,getMainExecutor(),new BluetoothHidDevice.Callback(){
        @Override public void onAppStatusChanged(BluetoothDevice d,boolean plugged){registered=plugged;say(plugged?"Gamepad ready · Pair from Fire TV":"Gamepad not registered");}
        @Override public void onConnectionStateChanged(BluetoothDevice d,int state){if(state==BluetoothProfile.STATE_CONNECTED){host=d;say("Connected to "+d.getName());}else if(state==BluetoothProfile.STATE_DISCONNECTED){host=null;say("Disconnected · Pair from Fire TV");}}
      });
    }catch(Exception e){say("HID registration failed: "+e.getMessage());}
  }
  class Bridge {
    @JavascriptInterface public void scan(){runOnUiThread(()->{
      if(adapter==null||!registered){say("Bluetooth HID not ready");return;}
      try{Set<BluetoothDevice> paired=adapter.getBondedDevices();ArrayList<BluetoothDevice> list=new ArrayList<>();
        for(BluetoothDevice d:paired)list.add(d);
        if(list.isEmpty()){say("No paired devices · Open Fire TV Bluetooth settings");return;}
        String[] names=new String[list.size()];for(int i=0;i<list.size();i++)names[i]=list.get(i).getName()+" · "+list.get(i).getAddress();
        new AlertDialog.Builder(MainActivity.this).setTitle("Choose paired Fire TV").setItems(names,(a,n)->{host=list.get(n);boolean ok=hid.connect(host);say(ok?"Connecting to "+host.getName():"Connection request failed");}).setNegativeButton("Cancel",null).show();
      }catch(SecurityException e){say("Bluetooth permission required");}
    });}
    @JavascriptInterface public void disconnect(){try{if(hid!=null&&host!=null)hid.disconnect(host);host=null;say("Disconnected");}catch(Exception e){say("Disconnect error");}}
    @JavascriptInterface public void report(int mask,int hat,int lx,int ly,int rx,int ry,int lt,int rt){
      if(hid==null||host==null||!registered)return;
      try{byte[] data=new byte[]{(byte)mask,(byte)(mask>>8),(byte)hat,(byte)lx,(byte)ly,(byte)rx,(byte)ry,(byte)lt,(byte)rt};hid.sendReport(host,1,data);}catch(Exception ignored){}
    }
  }
  @Override protected void onDestroy(){try{if(hid!=null){if(host!=null)hid.disconnect(host);if(registered)hid.unregisterApp();adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE,hid);}}catch(Exception ignored){}super.onDestroy();}
    }
