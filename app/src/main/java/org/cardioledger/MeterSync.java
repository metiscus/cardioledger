package org.cardioledger;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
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

    // One GATT download at a time, shared by the manual dialog and the companion service.
    private static MeterSync active;
    private final Context ctx; private final BluetoothAdapter adapter; private final Listener ui; private final ZoneId zone;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final List<Logic.Glucose> got=new ArrayList<>();
    private final Map<Integer,String> contexts=new HashMap<>();
    private int unreadable;
    private ScanCallback scan; private BroadcastReceiver bondReceiver; private BluetoothGatt gatt; private boolean done;
    String address() { return address; }
    private String address;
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
                if (scan!=this) return;
                ScanRecord rec=r.getScanRecord(); boolean glucose=false;
                if (rec!=null && rec.getServiceUuids()!=null) for (ParcelUuid u : rec.getServiceUuids()) if (u.getUuid().equals(SERVICE)) glucose=true;
                if (glucose || looksLikeMeter(r.getDevice().getName())) ui.found(r.getDevice());
            }
            @Override public void onScanFailed(int code) { if (scan==this) fail("Scan failed (code "+code+")"); }
        };
        s.startScan(scan);
        ui.status("Searching for the meter\u2026 put it in Bluetooth mode (see its manual).");
    }

    void stopScan() {
        if (scan!=null) { BluetoothLeScanner s=adapter.getBluetoothLeScanner(); if (s!=null && adapter.isEnabled()) s.stopScan(scan); scan=null; }
    }

    /** Automatic sync never initiates pairing. */
    boolean connect(BluetoothDevice d, boolean allowPairing) {
        if (done || active==this) return false;
        if (active!=null) { ui.status("Another meter sync is running. Try again when it finishes."); return false; }
        active=this;
        address=d.getAddress();
        stopScan();
        if (d.getBondState()==BluetoothDevice.BOND_BONDED) { startGatt(d); return true; }
        if (!allowPairing) { fail("Pair the meter using Sync meter first."); return true; }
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
        return true;
    }

    private void startGatt(BluetoothDevice d) {
        ui.status("Connecting\u2026");
        arm(30000);
        gatt=d.connectGatt(ctx,false,this,BluetoothDevice.TRANSPORT_LE,BluetoothDevice.PHY_LE_1M_MASK,main);
        if (gatt==null) fail("Could not open a Bluetooth connection to the meter.");
    }

    private void arm(long ms) { main.removeCallbacks(timeout); main.postDelayed(timeout,ms); }
    private void unregisterBond() { if (bondReceiver!=null) { try { ctx.unregisterReceiver(bondReceiver); } catch (IllegalArgumentException ignored) {} bondReceiver=null; } }

    void close() {
        done=true;
        main.removeCallbacks(timeout);
        stopScan(); unregisterBond();
        if (gatt!=null) { gatt.close(); gatt=null; }
        if (active==this) active=null;
    }

    private void fail(String msg) { finish(msg); }
    private void finish(String error) {
        if (done) return;
        close();
        for (Logic.Glucose g : got) {
            String c=contexts.get(g.seq);
            if (c!=null) g.context=c;
        }
        ui.finished(got,unreadable,error);
    }

    // ---- GATT callbacks (main handler passed to connectGatt) ----
    @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
        if (g!=gatt) return;
        if (newState==BluetoothProfile.STATE_CONNECTED && status==BluetoothGatt.GATT_SUCCESS) {
            ui.status("Connected, reading\u2026");
            arm(30000);
            if (!g.discoverServices()) fail("Could not look up meter services.");
        } else if (newState==BluetoothProfile.STATE_DISCONNECTED || status!=BluetoothGatt.GATT_SUCCESS) {
            fail(status==BluetoothGatt.GATT_SUCCESS ? "Meter disconnected before finishing." : "Connection failed (status "+status+"). Another app may be using the meter.");
        }
    }

    @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
        if (g!=gatt) return;
        if (status!=BluetoothGatt.GATT_SUCCESS) { fail("Could not look up meter services (status "+status+")."); return; }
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
        if (g!=gatt) return;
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
        if (g!=gatt) return;
        // 0x80 = "procedure already in progress": the meter is already sending; wait for its completion response.
        if (status!=BluetoothGatt.GATT_SUCCESS && status!=0x80) fail("Meter rejected the record request (status "+status+").");
    }

    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
        onCharacteristicChanged(g,c,c.getValue());
    }

    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
        if (g!=gatt || v==null) return;
        arm(30000);
        if (MEASUREMENT.equals(c.getUuid())) {
            try { got.add(Logic.glucose(v,zone)); }
            catch (IllegalArgumentException e) { unreadable++; }
        } else if (CONTEXT.equals(c.getUuid())) {
            try { Logic.Context x=Logic.glucoseContext(v); contexts.put(x.seq,x.text); }
            catch (IllegalArgumentException e) { /* context is optional; keep the reading */ }
        } else if (RACP.equals(c.getUuid()) && v.length>=4 && v[0]==0x06) { // Response Code
            int code=v[3]&0xff;
            if (code==0x01 || code==0x06) finish(null);   // success / no records found
            else fail("Meter reported an error (code "+code+").");
        }
    }
}
