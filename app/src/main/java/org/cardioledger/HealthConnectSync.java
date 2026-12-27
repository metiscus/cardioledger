package org.cardioledger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.HealthPermissions;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.ReadRecordsRequestUsingFilters;
import android.health.connect.ReadRecordsResponse;
import android.health.connect.RecordIdFilter;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.BloodGlucoseRecord;
import android.health.connect.datatypes.BloodPressureRecord;
import android.health.connect.datatypes.DataOrigin;
import android.health.connect.datatypes.Device;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.ExerciseSessionType;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.HydrationRecord;
import android.health.connect.datatypes.MealType;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.NutritionRecord;
import android.health.connect.datatypes.OxygenSaturationRecord;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.RestingHeartRateRecord;
import android.health.connect.datatypes.WeightRecord;
import android.health.connect.datatypes.units.BloodGlucose;
import android.health.connect.datatypes.units.Mass;
import android.health.connect.datatypes.units.Percentage;
import android.health.connect.datatypes.units.Pressure;
import android.health.connect.datatypes.units.Volume;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.OutcomeReceiver;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional Android 14+ (API 34) Health Connect adapter built solely on the framework
 * android.health.connect.HealthConnectManager API. Every entry point checks supported(context)
 * so Android 8-13 never loads framework Health Connect classes.
 */
@SuppressLint("NewApi")
final class HealthConnectSync {
    static final String HC_READ="hc_read_enabled", HC_WRITE="hc_write_enabled";
    static final String HC_LAST_SYNC_TIME="hc_last_sync_time", HC_LAST_SYNC_RESULT="hc_last_sync_result";
    static final String HC_LAST_WRITE_ERROR="hc_last_write_error";
    private static final int PAGE_SIZE=1000, MAX_PAGES=50, BATCH_SIZE=500;
    private static final long SYNC_DAYS=30;

    private static final ExecutorService EXEC=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final AtomicBoolean SYNCING=new AtomicBoolean(false);

    interface SyncCallback { void done(Store.ImportResult result); }
    interface PushCallback { void done(String summary); }

    private HealthConnectSync() {}

    static boolean supported(Context c) {
        return Build.VERSION.SDK_INT>=34 && c.getSystemService(HealthConnectManager.class)!=null;
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings",Context.MODE_PRIVATE);
    }

    static boolean isSyncing() { return SYNCING.get(); }

    static String[] readPermissions(SharedPreferences prefs) {
        if (Build.VERSION.SDK_INT<34) return new String[0];
        List<String> ps=new ArrayList<>();
        ps.add(HealthPermissions.READ_WEIGHT);
        ps.add(HealthPermissions.READ_BLOOD_PRESSURE);
        ps.add(HealthPermissions.READ_HEART_RATE);
        ps.add(HealthPermissions.READ_RESTING_HEART_RATE);
        ps.add(HealthPermissions.READ_BLOOD_GLUCOSE);
        ps.add(HealthPermissions.READ_OXYGEN_SATURATION);
        ps.add(HealthPermissions.READ_EXERCISE);
        if (Charts.tracked(prefs,"fluid")) ps.add(HealthPermissions.READ_HYDRATION);
        if (Charts.tracked(prefs,"sodium")) ps.add(HealthPermissions.READ_NUTRITION);
        return ps.toArray(new String[0]);
    }

    static String[] writePermissions(SharedPreferences prefs) {
        if (Build.VERSION.SDK_INT<34) return new String[0];
        List<String> ps=new ArrayList<>();
        ps.add(HealthPermissions.WRITE_WEIGHT);
        ps.add(HealthPermissions.WRITE_BLOOD_PRESSURE);
        ps.add(HealthPermissions.WRITE_HEART_RATE);
        ps.add(HealthPermissions.WRITE_BLOOD_GLUCOSE);
        ps.add(HealthPermissions.WRITE_OXYGEN_SATURATION);
        ps.add(HealthPermissions.WRITE_EXERCISE);
        if (Charts.tracked(prefs,"fluid")) ps.add(HealthPermissions.WRITE_HYDRATION);
        if (Charts.tracked(prefs,"sodium")) ps.add(HealthPermissions.WRITE_NUTRITION);
        return ps.toArray(new String[0]);
    }

    static String[] missingPermissions(Context c, String[] wanted) {
        List<String> missing=new ArrayList<>();
        for (String p:wanted) {
            if (c.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED) missing.add(p);
        }
        return missing.toArray(new String[0]);
    }

    static boolean hasAnyPermission(Context c, String[] wanted) {
        for (String p:wanted) {
            if (c.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED) return true;
        }
        return false;
    }

    static Intent managePermissionsIntent(Context c) {
        return new Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                .putExtra(Intent.EXTRA_PACKAGE_NAME,c.getPackageName());
    }

    // ---- Reading ----

    static void syncRead(Context c, SharedPreferences prefs, SyncCallback cb) {
        if (!supported(c) || !prefs.getBoolean(HC_READ,false)) return;
        if (!SYNCING.compareAndSet(false,true)) return;

        Context app=c.getApplicationContext();
        HealthConnectManager hcm=app.getSystemService(HealthConnectManager.class);
        if (hcm==null) { SYNCING.set(false); return; }

        boolean trackFluid=Charts.tracked(prefs,"fluid");
        boolean trackSodium=Charts.tracked(prefs,"sodium");
        Instant end=Instant.now();
        Instant start=end.minus(SYNC_DAYS,ChronoUnit.DAYS);
        TimeInstantRangeFilter range=new TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(end).build();

        List<ReadTask<?>> tasks=new ArrayList<>();
        if (granted(app,HealthPermissions.READ_WEIGHT)) tasks.add(new ReadTask<>(WeightRecord.class,"weight"));
        if (granted(app,HealthPermissions.READ_BLOOD_PRESSURE)) tasks.add(new ReadTask<>(BloodPressureRecord.class,"blood pressure"));
        if (granted(app,HealthPermissions.READ_RESTING_HEART_RATE)) tasks.add(new ReadTask<>(RestingHeartRateRecord.class,"resting heart rate"));
        if (granted(app,HealthPermissions.READ_HEART_RATE)) tasks.add(new ReadTask<>(HeartRateRecord.class,"pulse"));
        if (granted(app,HealthPermissions.READ_BLOOD_GLUCOSE)) tasks.add(new ReadTask<>(BloodGlucoseRecord.class,"glucose"));
        if (granted(app,HealthPermissions.READ_OXYGEN_SATURATION)) tasks.add(new ReadTask<>(OxygenSaturationRecord.class,"SpO2"));
        if (trackFluid && granted(app,HealthPermissions.READ_HYDRATION)) tasks.add(new ReadTask<>(HydrationRecord.class,"water"));
        if (trackSodium && granted(app,HealthPermissions.READ_NUTRITION)) tasks.add(new ReadTask<>(NutritionRecord.class,"sodium"));
        if (granted(app,HealthPermissions.READ_EXERCISE)) tasks.add(new ReadTask<>(ExerciseSessionRecord.class,"activity"));

        if (tasks.isEmpty()) {
            Store.ImportResult res=new Store.ImportResult(0,0,0,"No Health Connect read permissions granted.");
            saveSyncStatus(prefs,res.summary);
            SYNCING.set(false);
            if (cb!=null) MAIN.post(()->cb.done(res));
            return;
        }

        ReadState state=new ReadState(app,prefs,hcm,range,tasks,cb);
        state.nextType();
    }

    private static boolean granted(Context c, String permission) {
        return c.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;
    }

    private static final class ReadTask<T extends Record> {
        final Class<T> type; final String label;
        ReadTask(Class<T> type, String label) { this.type=type; this.label=label; }
    }

    private static final class ReadState {
        final Context app; final SharedPreferences prefs; final HealthConnectManager hcm;
        final TimeInstantRangeFilter range; final List<ReadTask<?>> tasks; final SyncCallback cb;
        final String selfPkg;
        final PackageManager pm;
        final Map<String,String> originLabels=new HashMap<>();
        final List<Store.Imported> collected=new ArrayList<>();
        final List<String> errors=new ArrayList<>();
        int index, page, skipped;

        ReadState(Context app, SharedPreferences prefs, HealthConnectManager hcm, TimeInstantRangeFilter range, List<ReadTask<?>> tasks, SyncCallback cb) {
            this.app=app; this.prefs=prefs; this.hcm=hcm; this.range=range; this.tasks=tasks; this.cb=cb;
            this.selfPkg=app.getPackageName();
            this.pm=app.getPackageManager();
        }

        void nextType() {
            if (index>=tasks.size()) { finish(); return; }
            page=0;
            fetchPage(tasks.get(index),null);
        }

        <T extends Record> void fetchPage(ReadTask<T> task, Long token) {
            ReadRecordsRequestUsingFilters.Builder<T> b=new ReadRecordsRequestUsingFilters.Builder<>(task.type)
                    .setTimeRangeFilter(range)
                    .setPageSize(PAGE_SIZE);
            if (token!=null) b.setPageToken(token);
            try {
                hcm.readRecords(b.build(),EXEC,new OutcomeReceiver<ReadRecordsResponse<T>,HealthConnectException>() {
                    @Override public void onResult(ReadRecordsResponse<T> response) {
                        for (T rec:response.getRecords()) processRecord(rec);
                        long next=response.getNextPageToken();
                        page++;
                        if (next>=0 && page<MAX_PAGES) {
                            fetchPage(task,next);
                        } else {
                            index++;
                            nextType();
                        }
                    }
                    @Override public void onError(HealthConnectException error) {
                        errors.add(task.label+": "+errorText(error));
                        index++;
                        nextType();
                    }
                });
            } catch (RuntimeException e) {
                errors.add(task.label+": "+e.getMessage());
                index++;
                nextType();
            }
        }

        private void processRecord(Record rec) {
            Metadata meta=rec.getMetadata();
            DataOrigin dataOrigin=meta.getDataOrigin();
            String pkg=dataOrigin==null?"":dataOrigin.getPackageName();
            if (selfPkg.equals(pkg)) return; // Never re-import our own writes.
            String extId=meta.getId();
            if (extId==null || extId.isEmpty()) { skipped++; return; }
            String origin=originLabel(pkg,meta.getDevice());

            if (rec instanceof WeightRecord) {
                WeightRecord r=(WeightRecord)rec;
                collected.add(new Store.Imported(extId,r.getTime().toEpochMilli(),"weight",
                        Logic.gramsToLb(r.getWeight().getInGrams()),null,Logic.healthConnectNote("",origin)));
            } else if (rec instanceof BloodPressureRecord) {
                BloodPressureRecord r=(BloodPressureRecord)rec;
                String detail=bpDetail(r.getBodyPosition(),r.getMeasurementLocation());
                collected.add(new Store.Imported(extId,r.getTime().toEpochMilli(),"bp",
                        r.getSystolic().getInMillimetersOfMercury(),r.getDiastolic().getInMillimetersOfMercury(),
                        Logic.healthConnectNote(detail,origin)));
            } else if (rec instanceof RestingHeartRateRecord) {
                RestingHeartRateRecord r=(RestingHeartRateRecord)rec;
                collected.add(new Store.Imported(extId,r.getTime().toEpochMilli(),"pulse",
                        r.getBeatsPerMinute(),null,Logic.healthConnectNote("Resting",origin)));
            } else if (rec instanceof HeartRateRecord) {
                HeartRateRecord r=(HeartRateRecord)rec;
                List<HeartRateRecord.HeartRateSample> samples=r.getSamples();
                if (samples.size()!=1) return; // Skip continuous multi-sample smartwatch streams.
                HeartRateRecord.HeartRateSample s=samples.get(0);
                collected.add(new Store.Imported(extId,s.getTime().toEpochMilli(),"pulse",
                        s.getBeatsPerMinute(),null,Logic.healthConnectNote("",origin)));
            } else if (rec instanceof BloodGlucoseRecord) {
                BloodGlucoseRecord r=(BloodGlucoseRecord)rec;
                String detail=glucoseDetail(r.getRelationToMeal(),r.getMealType());
                collected.add(new Store.Imported(extId,r.getTime().toEpochMilli(),"glucose",
                        Logic.mmolToMgdl(r.getLevel().getInMillimolesPerLiter()),null,
                        Logic.healthConnectNote(detail,origin)));
            } else if (rec instanceof OxygenSaturationRecord) {
                OxygenSaturationRecord r=(OxygenSaturationRecord)rec;
                collected.add(new Store.Imported(extId,r.getTime().toEpochMilli(),"spo2",
                        r.getPercentage().getValue(),null,Logic.healthConnectNote("",origin)));
            } else if (rec instanceof HydrationRecord) {
                HydrationRecord r=(HydrationRecord)rec;
                collected.add(new Store.Imported(extId,r.getEndTime().toEpochMilli(),"fluid",
                        Logic.litersToMl(r.getVolume().getInLiters()),null,Logic.healthConnectNote("",origin)));
            } else if (rec instanceof NutritionRecord) {
                NutritionRecord r=(NutritionRecord)rec;
                Mass sodium=r.getSodium();
                if (sodium==null || sodium.getInGrams()<=0) return;
                String detail=nutritionDetail(r.getMealName(),r.getMealType());
                collected.add(new Store.Imported(extId,r.getEndTime().toEpochMilli(),"sodium",
                        Logic.gramsToMg(sodium.getInGrams()),null,Logic.healthConnectNote(detail,origin)));
            } else if (rec instanceof ExerciseSessionRecord) {
                ExerciseSessionRecord r=(ExerciseSessionRecord)rec;
                long seconds=Duration.between(r.getStartTime(),r.getEndTime()).getSeconds();
                double minutes=seconds<=0?0:Math.round((seconds/60.0)*10.0)/10.0;
                String title=r.getTitle()==null?"":r.getTitle().toString().trim();
                String notes=r.getNotes()==null?"":r.getNotes().toString().trim();
                String detail=title.isEmpty()?exerciseLabel(r.getExerciseType()):title;
                if (!notes.isEmpty() && !notes.equals(detail)) detail=detail+" ("+notes+")";
                collected.add(new Store.Imported(extId,r.getStartTime().toEpochMilli(),"activity",
                        minutes,null,Logic.healthConnectNote(detail,origin)));
            }
        }

        private String originLabel(String pkg, Device dev) {
            String appLabel="";
            if (pkg!=null && !pkg.isEmpty()) {
                appLabel=originLabels.get(pkg);
                if (appLabel==null) {
                    try {
                        ApplicationInfo info=pm.getApplicationInfo(pkg,0);
                        CharSequence cs=pm.getApplicationLabel(info);
                        appLabel=cs==null?pkg:cs.toString().trim();
                    } catch (PackageManager.NameNotFoundException e) {
                        appLabel=pkg;
                    }
                    originLabels.put(pkg,appLabel);
                }
            }
            if (dev!=null) {
                String mfg=dev.getManufacturer()==null?"":dev.getManufacturer().trim();
                String model=dev.getModel()==null?"":dev.getModel().trim();
                String devName=(mfg+(mfg.isEmpty()||model.isEmpty()?"":" ")+model).trim();
                if (devName.isEmpty()) {
                    switch (dev.getType()) {
                        case Device.DEVICE_TYPE_WATCH: devName="Watch"; break;
                        case Device.DEVICE_TYPE_FITNESS_BAND: devName="Fitness band"; break;
                        case Device.DEVICE_TYPE_RING: devName="Ring"; break;
                        case Device.DEVICE_TYPE_SCALE: devName="Scale"; break;
                        default: break;
                    }
                }
                if (!devName.isEmpty() && !appLabel.toLowerCase(Locale.ROOT).contains(devName.toLowerCase(Locale.ROOT))) {
                    return appLabel.isEmpty()?devName:appLabel+" / "+devName;
                }
            }
            return appLabel;
        }

        private void finish() {
            EXEC.execute(()->{
                String err=errors.isEmpty()?null:"Could not read some types ("+String.join("; ",errors)+").";
                Store.ImportResult res;
                try (Store store=new Store(app)) {
                    res=store.importHealthConnect(collected,skipped,err,System.currentTimeMillis());
                }
                saveSyncStatus(prefs,res.summary);
                SYNCING.set(false);
                if (cb!=null) MAIN.post(()->cb.done(res));
            });
        }
    }

    private static void saveSyncStatus(SharedPreferences prefs, String summary) {
        prefs.edit().putString(HC_LAST_SYNC_RESULT,summary)
                .putLong(HC_LAST_SYNC_TIME,System.currentTimeMillis()).apply();
    }

    // ---- Writing & deleting ----

    static void writeEntry(Context c, SharedPreferences prefs, long entryId, long time, String kind, double a, Double b, String note) {
        if (!supported(c) || !prefs.getBoolean(HC_WRITE,false) || entryId<=0) return;
        Context app=c.getApplicationContext();
        String perm=writePermissionForKind(kind);
        if (perm==null || !granted(app,perm)) return;
        HealthConnectManager hcm=app.getSystemService(HealthConnectManager.class);
        if (hcm==null) return;
        Record rec=buildRecord(app,entryId,time,kind,a,b,note==null?"":note,System.currentTimeMillis());
        if (rec==null) return;
        hcm.insertRecords(Collections.singletonList(rec),EXEC,new OutcomeReceiver<InsertRecordsResponse,HealthConnectException>() {
            @Override public void onResult(InsertRecordsResponse response) {
                if (prefs.contains(HC_LAST_WRITE_ERROR)) prefs.edit().remove(HC_LAST_WRITE_ERROR).apply();
            }
            @Override public void onError(HealthConnectException error) {
                prefs.edit().putString(HC_LAST_WRITE_ERROR,"Last write failed: "+errorText(error)).apply();
            }
        });
    }

    static void deleteManual(Context c, SharedPreferences prefs, String kind, long entryId) {
        if (!supported(c) || !prefs.getBoolean(HC_WRITE,false) || entryId<=0) return;
        Context app=c.getApplicationContext();
        String perm=writePermissionForKind(kind);
        Class<? extends Record> cls=recordClassForKind(kind);
        if (perm==null || cls==null || !granted(app,perm)) return;
        HealthConnectManager hcm=app.getSystemService(HealthConnectManager.class);
        if (hcm==null) return;
        RecordIdFilter filter=RecordIdFilter.fromClientRecordId(cls,clientId(entryId));
        hcm.deleteRecords(Collections.singletonList(filter),EXEC,new OutcomeReceiver<Void,HealthConnectException>() {
            @Override public void onResult(Void result) {}
            @Override public void onError(HealthConnectException error) {
                prefs.edit().putString(HC_LAST_WRITE_ERROR,"Last delete failed: "+errorText(error)).apply();
            }
        });
    }

    static void pushEntries(Context c, SharedPreferences prefs, List<Store.Entry> entries, PushCallback cb) {
        if (!supported(c) || !prefs.getBoolean(HC_WRITE,false)) return;
        Context app=c.getApplicationContext();
        HealthConnectManager hcm=app.getSystemService(HealthConnectManager.class);
        if (hcm==null) return;

        EXEC.execute(()->{
            long now=System.currentTimeMillis();
            List<Record> records=new ArrayList<>();
            int skipped=0;
            for (Store.Entry e:entries) {
                if (e.excluded || !"manual".equals(e.source)) continue;
                String perm=writePermissionForKind(e.kind);
                if (perm==null) continue;
                if (!granted(app,perm)) { skipped++; continue; }
                Record rec=buildRecord(app,e.id,e.time,e.kind,e.a,e.b,e.note==null?"":e.note,now);
                if (rec!=null) records.add(rec); else skipped++;
            }
            if (records.isEmpty()) {
                String msg="0 entries pushed"+(skipped>0?", "+skipped+" skipped (permission or out of range)":"")+".";
                if (cb!=null) MAIN.post(()->cb.done(msg));
                return;
            }
            List<List<Record>> batches=new ArrayList<>();
            for (int i=0;i<records.size();i+=BATCH_SIZE) {
                batches.add(new ArrayList<>(records.subList(i,Math.min(records.size(),i+BATCH_SIZE))));
            }
            final int totalSkipped=skipped;
            pushBatch(hcm,prefs,batches,0,0,new ArrayList<>(),totalSkipped,cb);
        });
    }

    private static void pushBatch(HealthConnectManager hcm, SharedPreferences prefs, List<List<Record>> batches,
                                  int idx, int pushed, List<String> errors, int skipped, PushCallback cb) {
        if (idx>=batches.size()) {
            if (errors.isEmpty()) prefs.edit().remove(HC_LAST_WRITE_ERROR).apply();
            else prefs.edit().putString(HC_LAST_WRITE_ERROR,"Push error: "+String.join("; ",errors)).apply();
            String msg=(errors.isEmpty()?"Done. ":"Finished with errors. ")
                    +pushed+" pushed"+(skipped>0?", "+skipped+" skipped":"")
                    +(errors.isEmpty()?"":" ("+String.join("; ",errors)+")")+".";
            if (cb!=null) MAIN.post(()->cb.done(msg));
            return;
        }
        List<Record> batch=batches.get(idx);
        try {
            hcm.insertRecords(batch,EXEC,new OutcomeReceiver<InsertRecordsResponse,HealthConnectException>() {
                @Override public void onResult(InsertRecordsResponse response) {
                    pushBatch(hcm,prefs,batches,idx+1,pushed+batch.size(),errors,skipped,cb);
                }
                @Override public void onError(HealthConnectException error) {
                    errors.add(errorText(error));
                    pushBatch(hcm,prefs,batches,idx+1,pushed,errors,skipped,cb);
                }
            });
        } catch (RuntimeException e) {
            errors.add(e.getMessage());
            pushBatch(hcm,prefs,batches,idx+1,pushed,errors,skipped,cb);
        }
    }

    private static String clientId(long entryId) { return "cardioledger-"+entryId; }

    private static String writePermissionForKind(String kind) {
        switch (kind) {
            case "weight": return HealthPermissions.WRITE_WEIGHT;
            case "bp": return HealthPermissions.WRITE_BLOOD_PRESSURE;
            case "pulse": return HealthPermissions.WRITE_HEART_RATE;
            case "glucose": return HealthPermissions.WRITE_BLOOD_GLUCOSE;
            case "spo2": return HealthPermissions.WRITE_OXYGEN_SATURATION;
            case "fluid": return HealthPermissions.WRITE_HYDRATION;
            case "sodium": return HealthPermissions.WRITE_NUTRITION;
            case "activity": return HealthPermissions.WRITE_EXERCISE;
            default: return null;
        }
    }

    private static Class<? extends Record> recordClassForKind(String kind) {
        switch (kind) {
            case "weight": return WeightRecord.class;
            case "bp": return BloodPressureRecord.class;
            case "pulse": return HeartRateRecord.class;
            case "glucose": return BloodGlucoseRecord.class;
            case "spo2": return OxygenSaturationRecord.class;
            case "fluid": return HydrationRecord.class;
            case "sodium": return NutritionRecord.class;
            case "activity": return ExerciseSessionRecord.class;
            default: return null;
        }
    }

    private static Record buildRecord(Context app, long entryId, long time, String kind, double a, Double b, String note, long now) {
        try {
            Metadata meta=new Metadata.Builder()
                    .setClientRecordId(clientId(entryId))
                    .setClientRecordVersion(System.currentTimeMillis())
                    .setRecordingMethod(Metadata.RECORDING_METHOD_MANUAL_ENTRY)
                    .setDataOrigin(new DataOrigin.Builder().setPackageName(app.getPackageName()).build())
                    .build();
            Instant instant=Instant.ofEpochMilli(time);
            ZoneOffset offset=ZoneId.systemDefault().getRules().getOffset(instant);
            switch (kind) {
                case "weight":
                    return new WeightRecord.Builder(meta,instant,Mass.fromGrams(Logic.lbToGrams(a)))
                            .setZoneOffset(offset).build();
                case "bp":
                    if (b==null) return null;
                    return new BloodPressureRecord.Builder(meta,instant,
                            BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_UNKNOWN,
                            Pressure.fromMillimetersOfMercury(a),Pressure.fromMillimetersOfMercury(b),
                            BloodPressureRecord.BodyPosition.BODY_POSITION_UNKNOWN)
                            .setZoneOffset(offset).build();
                case "pulse": {
                    long[] bounds=Logic.intervalBounds(time,0,now);
                    Instant start=Instant.ofEpochMilli(bounds[0]), end=Instant.ofEpochMilli(bounds[1]);
                    HeartRateRecord.HeartRateSample sample=new HeartRateRecord.HeartRateSample(Math.round(a),end);
                    return new HeartRateRecord.Builder(meta,start,end,Collections.singletonList(sample))
                            .setStartZoneOffset(offset).setEndZoneOffset(offset).build();
                }
                case "glucose":
                    return new BloodGlucoseRecord.Builder(meta,instant,
                            BloodGlucoseRecord.SpecimenSource.SPECIMEN_SOURCE_UNKNOWN,
                            BloodGlucose.fromMillimolesPerLiter(Logic.mgdlToMmol(a)),
                            relationFromNote(note),MealType.MEAL_TYPE_UNKNOWN)
                            .setZoneOffset(offset).build();
                case "spo2":
                    return new OxygenSaturationRecord.Builder(meta,instant,Percentage.fromValue(a))
                            .setZoneOffset(offset).build();
                case "fluid": {
                    long[] bounds=Logic.intervalBounds(time,0,now);
                    Instant start=Instant.ofEpochMilli(bounds[0]), end=Instant.ofEpochMilli(bounds[1]);
                    return new HydrationRecord.Builder(meta,start,end,Volume.fromLiters(Logic.mlToLiters(a)))
                            .setStartZoneOffset(offset).setEndZoneOffset(offset).build();
                }
                case "sodium": {
                    long[] bounds=Logic.intervalBounds(time,0,now);
                    Instant start=Instant.ofEpochMilli(bounds[0]), end=Instant.ofEpochMilli(bounds[1]);
                    NutritionRecord.Builder nb=new NutritionRecord.Builder(meta,start,end)
                            .setSodium(Mass.fromGrams(Logic.mgToGrams(a)))
                            .setStartZoneOffset(offset).setEndZoneOffset(offset);
                    if (!note.isEmpty()) nb.setMealName(note);
                    return nb.build();
                }
                case "activity": {
                    long[] bounds=Logic.intervalBounds(time,a,now);
                    Instant start=Instant.ofEpochMilli(bounds[0]), end=Instant.ofEpochMilli(bounds[1]);
                    ExerciseSessionRecord.Builder eb=new ExerciseSessionRecord.Builder(meta,start,end,exerciseTypeFromNote(note))
                            .setStartZoneOffset(offset).setEndZoneOffset(offset);
                    if (!note.isEmpty()) eb.setTitle(note);
                    return eb.build();
                }
                default:
                    return null;
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- Label & enum mapping ----

    private static String errorText(HealthConnectException e) {
        switch (e.getErrorCode()) {
            case HealthConnectException.ERROR_SECURITY: return "permission denied";
            case HealthConnectException.ERROR_RATE_LIMIT_EXCEEDED: return "rate limit reached, try later";
            case HealthConnectException.ERROR_DATA_SYNC_IN_PROGRESS: return "Health Connect is busy syncing";
            default: return e.getMessage()==null?"error "+e.getErrorCode():e.getMessage();
        }
    }

    private static int relationFromNote(String note) {
        switch (Logic.glucoseTag(note)) {
            case "Fasting": return BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_FASTING;
            case "Before meal": return BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_BEFORE_MEAL;
            case "After meal": return BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_AFTER_MEAL;
            case "Casual": return BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_GENERAL;
            default: return BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_UNKNOWN;
        }
    }

    private static String glucoseDetail(int relation, int mealType) {
        List<String> parts=new ArrayList<>();
        switch (relation) {
            case BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_FASTING: parts.add("Fasting"); break;
            case BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_BEFORE_MEAL: parts.add("Before meal"); break;
            case BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_AFTER_MEAL: parts.add("After meal"); break;
            case BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_GENERAL: parts.add("Casual"); break;
            default: break;
        }
        String meal=mealTypeLabel(mealType);
        if (!meal.isEmpty()) parts.add(meal);
        return String.join(" \u00b7 ",parts);
    }

    private static String nutritionDetail(String mealName, int mealType) {
        String name=mealName==null?"":mealName.trim();
        if (!name.isEmpty()) return name;
        return mealTypeLabel(mealType);
    }

    private static String mealTypeLabel(int mealType) {
        switch (mealType) {
            case MealType.MEAL_TYPE_BREAKFAST: return "Breakfast";
            case MealType.MEAL_TYPE_LUNCH: return "Lunch";
            case MealType.MEAL_TYPE_DINNER: return "Dinner";
            case MealType.MEAL_TYPE_SNACK: return "Snack";
            default: return "";
        }
    }

    private static String bpDetail(int position, int location) {
        List<String> parts=new ArrayList<>();
        switch (position) {
            case BloodPressureRecord.BodyPosition.BODY_POSITION_SITTING_DOWN: parts.add("sitting"); break;
            case BloodPressureRecord.BodyPosition.BODY_POSITION_STANDING_UP: parts.add("standing"); break;
            case BloodPressureRecord.BodyPosition.BODY_POSITION_LYING_DOWN: parts.add("lying down"); break;
            case BloodPressureRecord.BodyPosition.BODY_POSITION_RECLINING: parts.add("reclining"); break;
            default: break;
        }
        switch (location) {
            case BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_LEFT_UPPER_ARM: parts.add("left arm"); break;
            case BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_RIGHT_UPPER_ARM: parts.add("right arm"); break;
            case BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_LEFT_WRIST: parts.add("left wrist"); break;
            case BloodPressureRecord.BloodPressureMeasurementLocation.BLOOD_PRESSURE_MEASUREMENT_LOCATION_RIGHT_WRIST: parts.add("right wrist"); break;
            default: break;
        }
        return String.join(", ",parts);
    }

    private static int exerciseTypeFromNote(String note) {
        String n=note.toLowerCase(Locale.ROOT);
        if (n.contains("walk")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_WALKING;
        if (n.contains("run") || n.contains("jog")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING;
        if (n.contains("bike") || n.contains("cycl")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING;
        if (n.contains("swim")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_SWIMMING_POOL;
        if (n.contains("yoga")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_YOGA;
        if (n.contains("hike") || n.contains("hik")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_HIKING;
        if (n.contains("strength") || n.contains("weight")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_STRENGTH_TRAINING;
        if (n.contains("stretch")) return ExerciseSessionType.EXERCISE_SESSION_TYPE_STRETCHING;
        return ExerciseSessionType.EXERCISE_SESSION_TYPE_OTHER_WORKOUT;
    }

    private static String exerciseLabel(int type) {
        switch (type) {
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_WALKING: return "Walking";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING: return "Running";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING_TREADMILL: return "Treadmill run";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING: return "Biking";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING_STATIONARY: return "Stationary biking";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_SWIMMING_POOL:
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_SWIMMING_OPEN_WATER: return "Swimming";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_STRENGTH_TRAINING:
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_WEIGHTLIFTING: return "Strength training";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_YOGA: return "Yoga";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_HIKING: return "Hiking";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_STRETCHING: return "Stretching";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_ELLIPTICAL: return "Elliptical";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_ROWING:
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_ROWING_MACHINE: return "Rowing";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_PILATES: return "Pilates";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_DANCING: return "Dancing";
            case ExerciseSessionType.EXERCISE_SESSION_TYPE_WHEELCHAIR: return "Wheelchair";
            default: return "Workout";
        }
    }
}
