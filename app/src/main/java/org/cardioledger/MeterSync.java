package org.cardioledger;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.time.ZoneId;
import java.util.*;

/**
 * Read-only download of stored readings from a Bluetooth LE glucose meter using the standard
 * Glucose Service (0x1808): subscribe to Glucose Measurement, then ask the Record Access Control
 * Point to report all stored records. All Listener callbacks run on the main thread.
 */
@SuppressLint("MissingPermission")
final class MeterSync extends BluetoothGattCallback {
    static final UUID SERVICE=uuid(0x1808), MEASUREMENT=uuid(0x2A18), CONTEXT=uuid(0x2A34), RACP=uuid(0x2A52), CCCD=uuid(0x2902);
    private static UUID uuid(int s) { return UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", s)); }

    interface Listener {
        void found(BluetoothDevice d);
        void status(String s);
        void finished(List<Logic.Glucose> records, int unreadable, String error);
    }

    private static final String TAG="MeterSync";
    private static String hex(byte[] v) { StringBuilder s=new StringBuilder(); for (byte b : v) s.append(String.format("%02x",b)); return s.toString(); }
    private final Context ctx; private final BluetoothAdapter adapter; private final Listener ui; private final ZoneId zone;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final List<Logic.Glucose> got=new ArrayList<>();
    private final Map<Integer,String> contexts=new HashMap<>();
    private int unreadable;
    private ScanCallback scan; private BroadcastReceiver bondReceiver; private BluetoothGatt gatt; private boolean done;
    private final Runnable timeout=()->fail("Timed out waiting for the meter. Make sure it is awake and in Bluetooth mode, then try again.");

    MeterSync(Context ctx, BluetoothAdapter adapter, ZoneId zone, Listener ui) { this.ctx=ctx; this.adapter=adapter; this.zone=zone; this.ui=ui; }

    static boolean looksLikeMeter(String name) {
        if (name==null) return false;
        String n=name.toLowerCase(Locale.ROOT);
        return n.startsWith("meter+") || n.contains("accu-chek") || n.contains("accu chek");
    }

    void startScan() {
        for (BluetoothDevice d : adapter.getBondedDevices()) if (looksLikeMeter(d.getName())) ui.found(d);
        BluetoothLeScanner s=adapter.getBluetoothLeScanner();
        if (s==null) { fail("Bluetooth scanner unavailable"); return; }
        scan=new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                ScanRecord rec=r.getScanRecord(); boolean glucose=false;
                if (rec!=null && rec.getServiceUuids()!=null) for (ParcelUuid u : rec.getServiceUuids()) if (u.getUuid().equals(SERVICE)) glucose=true;
                if (glucose || looksLikeMeter(r.getDevice().getName())) ui.found(r.getDevice());
            }
            @Override public void onScanFailed(int code) { fail("Scan failed (code "+code+")"); }
        };
        s.startScan(scan);
        ui.status("Searching for the meter\u2026 put it in Bluetooth mode (see its manual).");
    }

    void stopScan() {
        if (scan!=null) { BluetoothLeScanner s=adapter.getBluetoothLeScanner(); if (s!=null && adapter.isEnabled()) s.stopScan(scan); scan=null; }
    }

    /** Pairs if needed (Android shows the PIN prompt; the PIN is on the meter screen), then downloads. */
    void connect(BluetoothDevice d) {
        stopScan();
        if (d.getBondState()==BluetoothDevice.BOND_BONDED) { startGatt(d); return; }
        ui.status("Pairing\u2026 enter the PIN shown on the meter when Android asks.");
        arm(90000);
        bondReceiver=new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                BluetoothDevice dev=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (dev==null || !dev.getAddress().equals(d.getAddress())) return;
                int state=i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                if (state==BluetoothDevice.BOND_BONDED) { unregisterBond(); startGatt(d); }
                else if (state==BluetoothDevice.BOND_NONE) { unregisterBond(); fail("Pairing failed or was cancelled."); }
            }
        };
        IntentFilter f=new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if (Build.VERSION.SDK_INT>=33) ctx.registerReceiver(bondReceiver,f,Context.RECEIVER_EXPORTED); else ctx.registerReceiver(bondReceiver,f);
        if (!d.createBond()) { unregisterBond(); fail("Could not start pairing."); }
    }

    private void startGatt(BluetoothDevice d) {
        ui.status("Connecting\u2026");
        arm(30000);
        gatt=d.connectGatt(ctx,false,this,BluetoothDevice.TRANSPORT_LE);
    }

    private void arm(long ms) { main.removeCallbacks(timeout); main.postDelayed(timeout,ms); }
    private void unregisterBond() { if (bondReceiver!=null) { try { ctx.unregisterReceiver(bondReceiver); } catch (IllegalArgumentException ignored) {} bondReceiver=null; } }

    void close() {
        done=true;
        main.removeCallbacks(timeout);
        stopScan(); unregisterBond();
        if (gatt!=null) { gatt.close(); gatt=null; }
    }

    private synchronized void fail(String msg) { finish(msg); }
    private synchronized void finish(String error) {
        if (done) return;
        done=true;
        List<Logic.Glucose> copy; int bad;
        synchronized (got) {
            copy=new ArrayList<>(got); bad=unreadable;
            for (Logic.Glucose g : copy) { String c=contexts.get(g.seq); if (c!=null) g.context=c; }
        }
        main.post(()->{ ui.finished(copy,bad,error); });
        main.post(this::close);
    }

    // ---- GATT callbacks (binder thread) ----
    @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
        if (newState==BluetoothProfile.STATE_CONNECTED && status==BluetoothGatt.GATT_SUCCESS) {
            main.post(()->ui.status("Connected, reading\u2026")); main.post(()->arm(30000)); g.discoverServices();
        } else if (newState==BluetoothProfile.STATE_DISCONNECTED) {
            fail(status==BluetoothGatt.GATT_SUCCESS ? "Meter disconnected before finishing." : "Connection failed (status "+status+"). If this meter is paired with another app, unpair it there first.");
        }
    }

    @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
        BluetoothGattService s=g.getService(SERVICE);
        BluetoothGattCharacteristic m=s==null?null:s.getCharacteristic(MEASUREMENT), r=s==null?null:s.getCharacteristic(RACP);
        if (m==null || r==null) { fail("This device does not offer the standard glucose service."); return; }
        subscribe(g,m,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
    }

    private void subscribe(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
        BluetoothGattDescriptor d=c.getDescriptor(CCCD);
        if (d==null) { fail("Meter is missing a required Bluetooth descriptor."); return; }
        g.setCharacteristicNotification(c,true);
        d.setValue(value);
        if (!g.writeDescriptor(d)) fail("Could not subscribe to meter data.");
    }

    @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
        if (status!=BluetoothGatt.GATT_SUCCESS) { fail("Meter refused the connection (status "+status+"). Pairing may be required."); return; }
        BluetoothGattService s=g.getService(SERVICE);
        UUID u=d.getCharacteristic().getUuid();
        BluetoothGattCharacteristic ctx=s.getCharacteristic(CONTEXT);
        if (MEASUREMENT.equals(u) && ctx!=null) {
            subscribe(g,ctx,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        } else if (MEASUREMENT.equals(u) || CONTEXT.equals(u)) {
            subscribe(g,s.getCharacteristic(RACP),BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
        } else {
            BluetoothGattCharacteristic r=s.getCharacteristic(RACP);
            r.setValue(new byte[]{0x01,0x01}); // Report stored records: all records
            if (!g.writeCharacteristic(r)) fail("Could not request records from the meter.");
        }
    }

    @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
        Log.d(TAG,"RACP write status "+status);
        // 0x80 = "procedure already in progress": the meter is already sending; wait for its completion response.
        if (status!=BluetoothGatt.GATT_SUCCESS && status!=0x80) fail("Meter rejected the record request (status "+status+").");
    }

    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
        byte[] v=c.getValue();
        if (v==null) return;
        Log.d(TAG,c.getUuid().toString().substring(4,8)+" "+hex(v));
        main.post(()->arm(30000));
        if (MEASUREMENT.equals(c.getUuid())) {
            try { Logic.Glucose r=Logic.glucose(v,zone); synchronized (got) { got.add(r); } }
            catch (IllegalArgumentException e) { synchronized (got) { unreadable++; } }
        } else if (CONTEXT.equals(c.getUuid())) {
            try { Logic.Context x=Logic.glucoseContext(v); synchronized (got) { contexts.put(x.seq,x.text); } }
            catch (IllegalArgumentException e) { /* context is optional; keep the reading */ }
        } else if (RACP.equals(c.getUuid()) && v.length>=4 && v[0]==0x06) { // Response Code
            int code=v[3]&0xff;
            if (code==0x01 || code==0x06) finish(null);   // success / no records found
            else fail("Meter reported an error (code "+code+").");
        }
    }
}
