package org.cardioledger;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanFilter;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.BluetoothDeviceFilter;
import android.companion.BluetoothLeDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceNotAssociatedException;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

@SuppressLint("NewApi") // Companion observation is only used on Android 12 and newer.
final class MeterAutoSync {
    static final String LAST_MANUAL_METER="last_manual_meter", METER="automatic_meter";
    static final String ATTEMPT_TIME="automatic_meter_attempt_time", ATTEMPT_RESULT="automatic_meter_attempt_result";

    private MeterAutoSync() {}

    static boolean supported(Context c) {
        return Build.VERSION.SDK_INT>=31 && c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP);
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings",Context.MODE_PRIVATE); }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager manager=c.getSystemService(BluetoothManager.class);
        return manager==null?null:manager.getAdapter();
    }

    static AssociationRequest request(String address) {
        return new AssociationRequest.Builder().setSingleDevice(true)
                .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(address).build())
                .addDeviceFilter(new BluetoothLeDeviceFilter.Builder().setScanFilter(new ScanFilter.Builder().setDeviceAddress(address).build()).build())
                .build();
    }

    static boolean associated(CompanionDeviceManager manager,String address) {
        return manager.getAssociations().stream().anyMatch(address::equalsIgnoreCase);
    }

    static boolean enable(Context c,String address) {
        CompanionDeviceManager manager=c.getSystemService(CompanionDeviceManager.class);
        try {
            manager.startObservingDevicePresence(address);
        } catch (DeviceNotAssociatedException e) { return false; }
        prefs(c).edit().putString(METER,address).remove(ATTEMPT_RESULT).remove(ATTEMPT_TIME).apply();
        return true;
    }

    static void disable(Context c,String address) {
        CompanionDeviceManager manager=c.getSystemService(CompanionDeviceManager.class);
        if (Build.VERSION.SDK_INT>=33) {
            for (AssociationInfo info:manager.getMyAssociations()) {
                if (info.getDeviceMacAddress()!=null && address.equalsIgnoreCase(info.getDeviceMacAddress().toString())) {
                    manager.disassociate(info.getId());
                }
            }
        } else if (associated(manager,address)) manager.disassociate(address);
        prefs(c).edit().remove(METER).remove(ATTEMPT_RESULT).remove(ATTEMPT_TIME).apply();
    }

    @SuppressLint("MissingPermission")
    static BluetoothDevice bondedMeter(Context c,String address) {
        BluetoothAdapter adapter=adapter(c);
        if (address==null || adapter==null || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED || !adapter.isEnabled()) return null;
        for (BluetoothDevice device:adapter.getBondedDevices()) {
            if (address.equalsIgnoreCase(device.getAddress())) return device;
        }
        return null;
    }
}
