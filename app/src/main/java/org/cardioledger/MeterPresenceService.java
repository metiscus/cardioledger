package org.cardioledger;

import android.annotation.TargetApi;
import android.bluetooth.BluetoothDevice;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceService;
import android.content.SharedPreferences;

import java.time.ZoneId;
import java.util.List;

@TargetApi(31)
public final class MeterPresenceService extends CompanionDeviceService {
    private MeterSync sync;

    @Override public void onDeviceAppeared(String address) { startSync(address); }

    @TargetApi(33)
    @Override public void onDeviceAppeared(AssociationInfo info) {
        if (info.getDeviceMacAddress()!=null) startSync(info.getDeviceMacAddress().toString());
    }

    private void startSync(String address) {
        SharedPreferences prefs=MeterAutoSync.prefs(this);
        if (sync!=null || !address.equalsIgnoreCase(prefs.getString(MeterAutoSync.METER,null))) return;
        BluetoothDevice device=MeterAutoSync.bondedMeter(this,address);
        if (device==null) {
            recordResult(prefs,"Meter detected, but Bluetooth access or pairing is unavailable. Check Nearby devices permission and run a manual sync.");
            return;
        }
        sync=new MeterSync(this,MeterAutoSync.adapter(this),ZoneId.systemDefault(),new MeterSync.Listener() {
            public void found(BluetoothDevice d) {}
            public void status(String message) {}
            public void finished(List<Logic.Glucose> readings,int unreadable,String error) {
                sync=null;
                if (!address.equalsIgnoreCase(prefs.getString(MeterAutoSync.METER,null))) return;
                try (Store store=new Store(MeterPresenceService.this)) {
                    recordResult(prefs,store.importMeter(readings,unreadable,error,System.currentTimeMillis()));
                }
            }
        });
        if (!sync.connect(device,false)) sync=null; // A manual download may already be in progress.
    }

    private static void recordResult(SharedPreferences prefs,String result) {
        prefs.edit().putString(MeterAutoSync.ATTEMPT_RESULT,result)
                .putLong(MeterAutoSync.ATTEMPT_TIME,System.currentTimeMillis()).apply();
    }

    @Override public void onDestroy() {
        if (sync!=null) sync.close();
        super.onDestroy();
    }
}
