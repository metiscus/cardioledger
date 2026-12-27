package org.cardioledger;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class Store extends SQLiteOpenHelper {
    static final class Entry {
        long id, time; String kind, note, source; double a; Double b; boolean excluded;
        Entry(Cursor c) { id=c.getLong(0); time=c.getLong(1); kind=c.getString(2); a=c.getDouble(3); b=c.isNull(4)?null:c.getDouble(4); note=c.getString(5); source=c.getString(6); excluded=c.getInt(7)==1; }
    }
    static final class Med {
        long id; String name,dose,time; boolean active;
        Med(Cursor c) { id=c.getLong(0); name=c.getString(1); dose=c.getString(2); time=c.getString(3); active=c.getInt(4)==1; }
    }
    static final class Dose {
        long id,medId,recorded; String day,name,dose,scheduled,status;
        Dose(Cursor c) { id=c.getLong(0); medId=c.getLong(1); day=c.getString(2); name=c.getString(3); dose=c.getString(4); scheduled=c.getString(5); status=c.getString(6); recorded=c.getLong(7); }
    }
    static final class Imported {
        final String extId, kind, note; final long time; final double a; final Double b;
        Imported(String extId, long time, String kind, double a, Double b, String note) {
            this.extId=extId; this.time=time; this.kind=kind; this.a=a; this.b=b; this.note=note==null?"":note;
        }
    }
    static final class ImportResult {
        final int added, duplicates, skipped; final String summary;
        ImportResult(int added, int duplicates, int skipped, String summary) {
            this.added=added; this.duplicates=duplicates; this.skipped=skipped; this.summary=summary;
        }
    }
    Store(Context c) { super(c,"ledger.db",null,4); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY, time INTEGER NOT NULL, kind TEXT NOT NULL, a REAL NOT NULL, b REAL, note TEXT NOT NULL, source TEXT NOT NULL, ext_id TEXT, excluded INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE UNIQUE INDEX entries_ext ON entries(source,ext_id)");
        db.execSQL("CREATE INDEX entries_time ON entries(time)");
        db.execSQL("CREATE INDEX entries_kind_time ON entries(kind,time)");
        db.execSQL("CREATE TABLE meds(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, dose TEXT NOT NULL, time TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1)");
        db.execSQL("CREATE TABLE doses(id INTEGER PRIMARY KEY, med_id INTEGER NOT NULL, day TEXT NOT NULL, name TEXT NOT NULL, dose TEXT NOT NULL, scheduled TEXT NOT NULL, status TEXT NOT NULL, recorded INTEGER NOT NULL, UNIQUE(med_id,day))");
        db.execSQL("CREATE TABLE deleted_ext(source TEXT NOT NULL, ext_id TEXT NOT NULL, PRIMARY KEY(source, ext_id))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV) {
        if (oldV<1 || newV!=4) throw new IllegalStateException("Migration required");
        if (oldV<2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN ext_id TEXT");
            db.execSQL("CREATE UNIQUE INDEX entries_ext ON entries(source,ext_id)");
        }
        if (oldV<3) db.execSQL("ALTER TABLE entries ADD COLUMN excluded INTEGER NOT NULL DEFAULT 0");
        if (oldV<4) db.execSQL("CREATE TABLE IF NOT EXISTS deleted_ext(source TEXT NOT NULL, ext_id TEXT NOT NULL, PRIMARY KEY(source, ext_id))");
    }
    long save(long id,long time,String kind,double a,Double b,String note,boolean excluded) {
        ContentValues v=new ContentValues(); v.put("time",time); v.put("kind",kind); v.put("a",a); if(b==null)v.putNull("b");else v.put("b",b); v.put("note",note); v.put("excluded",excluded?1:0);
        // Edits keep the original source/ext_id so imported readings are not re-imported as duplicates.
        if(id==0){v.put("source","manual");return getWritableDatabase().insertOrThrow("entries",null,v);}
        getWritableDatabase().update("entries",v,"id=?",new String[]{""+id});
        return id;
    }
    String importMeter(List<Logic.Glucose> readings,int unreadable,String error,long now) {
        int added=0,duplicates=0,control=0,excluded=0,skipped=unreadable;
        if (!readings.isEmpty()) {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                for (Logic.Glucose g:readings) {
                    String key=g.seq+"@"+g.time;
                    if (g.control()) {
                        control++;
                        if (excludeImported("meter",key)) excluded++;
                    } else if (!Logic.plausible(g,now)) {
                        skipped++;
                    } else {
                        String note="Meter reading #"+g.seq+(g.context.isEmpty()?"":" · "+g.context)+" (meter clock)";
                        if (saveImported("meter",key,g.time,g.mgdl,note)) added++; else duplicates++;
                    }
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        return (error==null?"Done. ":error+"\n")+added+" new, "+duplicates+" already saved"
                +(control>0?", "+control+" control-solution tests ignored"+(excluded>0?" ("+excluded+" previously saved, now excluded)":""):"")
                +(skipped>0?", "+skipped+" skipped (unreadable or implausible time)":"")+".";
    }

    /** Inserts an imported glucose reading; false if (source,extId) already exists. */
    boolean saveImported(String source,String extId,long time,double mgdl,String note) {
        ContentValues v=new ContentValues(); v.put("time",time); v.put("kind","glucose"); v.put("a",mgdl); v.putNull("b"); v.put("note",note); v.put("source",source); v.put("ext_id",extId);
        SQLiteDatabase db=getWritableDatabase();
        if (db.insertWithOnConflict("entries",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1) return true;
        // Already imported: refresh the note (e.g. newly available meal context) unless the user has edited it.
        ContentValues n=new ContentValues(); n.put("note",note);
        db.update("entries",n,"source=? AND ext_id=? AND note LIKE 'Meter reading #%'",new String[]{source,extId});
        return false;
    }
    private static boolean validImported(Imported item, long now) {
        if (item.extId==null || item.extId.isEmpty() || !Logic.plausibleTime(item.time,now)) return false;
        if (!Double.isFinite(item.a)) return false;
        switch (item.kind) {
            case "bp": return item.a>0 && item.b!=null && Double.isFinite(item.b) && item.b>0;
            case "spo2": return item.a>0 && item.a<=100;
            case "weight": case "pulse": case "glucose": case "fluid": return item.a>0;
            case "sodium": case "activity": return item.a>=0;
            default: return false;
        }
    }
    ImportResult importHealthConnect(List<Imported> items, int skippedIn, String error, long now) {
        int added=0, duplicates=0, skipped=skippedIn;
        if (!items.isEmpty()) {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                for (Imported item:items) {
                    if (!validImported(item,now)) { skipped++; continue; }
                    boolean deleted;
                    try (Cursor c=db.rawQuery("SELECT 1 FROM deleted_ext WHERE source='health_connect' AND ext_id=?",new String[]{item.extId})) {
                        deleted=c.moveToFirst();
                    }
                    if (deleted) { duplicates++; continue; }
                    ContentValues v=new ContentValues();
                    v.put("time",item.time); v.put("kind",item.kind); v.put("a",item.a);
                    if (item.b==null) v.putNull("b"); else v.put("b",item.b);
                    v.put("note",item.note); v.put("source","health_connect"); v.put("ext_id",item.extId);
                    if (db.insertWithOnConflict("entries",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1) added++;
                    else duplicates++;
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        String summary=(error==null?"Done. ":error+"\n")+added+" new, "+duplicates+" already saved"
                +(skipped>0?", "+skipped+" skipped":"")+".";
        return new ImportResult(added,duplicates,skipped,summary);
    }
    void delete(long id) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor c=db.rawQuery("SELECT source,ext_id FROM entries WHERE id=?",new String[]{""+id})) {
                if (c.moveToFirst()) {
                    String source=c.getString(0), extId=c.isNull(1)?null:c.getString(1);
                    if ("health_connect".equals(source) && extId!=null) {
                        ContentValues v=new ContentValues();
                        v.put("source",source); v.put("ext_id",extId);
                        db.insertWithOnConflict("deleted_ext",null,v,SQLiteDatabase.CONFLICT_IGNORE);
                    }
                }
            }
            db.delete("entries","id=?",new String[]{""+id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    List<Entry> manualEntries(long start, long end) {
        ArrayList<Entry> r=new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery("SELECT id,time,kind,a,b,note,source,excluded FROM entries WHERE time>=? AND time<? AND excluded=0 AND source='manual' ORDER BY time ASC,id ASC",new String[]{""+start,""+end})) {
            while (c.moveToNext()) r.add(new Entry(c));
        }
        return r;
    }
    Long mealTime(long id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT time FROM entries WHERE id=? AND kind='meal'",new String[]{""+id})) {
            return c.moveToFirst()?c.getLong(0):null;
        }
    }
    /** Entries for charts, summaries and reports: readings marked as test are left out. */
    List<Entry> entries(long start,long end,String kind) { return query(start,end,kind,false); }
    /** Every entry, including readings marked as test. */
    List<Entry> allEntries(long start,long end,String kind) { return query(start,end,kind,true); }
    /** Marks an already-imported reading as test (used for control-solution results imported by an earlier version). */
    boolean excludeImported(String source,String extId) {
        ContentValues v=new ContentValues(); v.put("excluded",1);
        return getWritableDatabase().update("entries",v,"source=? AND ext_id=? AND excluded=0",new String[]{source,extId})>0;
    }
    private List<Entry> query(long start,long end,String kind,boolean withExcluded) {
        ArrayList<Entry> r=new ArrayList<>(); String sql="SELECT id,time,kind,a,b,note,source,excluded FROM entries WHERE time>=? AND time<?"+(withExcluded?"":" AND excluded=0"); String[] args={""+start,""+end};
        if(kind!=null){sql+=" AND kind=?";args=new String[]{""+start,""+end,kind};}
        try(Cursor c=getReadableDatabase().rawQuery(sql+" ORDER BY time DESC,id DESC",args)){while(c.moveToNext())r.add(new Entry(c));}return r;
    }
    List<Med> meds() { ArrayList<Med> r=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name,dose,time,active FROM meds WHERE active=1 ORDER BY time,id",null)){while(c.moveToNext())r.add(new Med(c));}return r; }
    void addMed(String n,String d,String t) { ContentValues v=new ContentValues();v.put("name",n);v.put("dose",d);v.put("time",t);getWritableDatabase().insertOrThrow("meds",null,v); }
    void archive(long id) { ContentValues v=new ContentValues();v.put("active",0);getWritableDatabase().update("meds",v,"id=?",new String[]{""+id}); }
    List<Dose> doses(String day) { ArrayList<Dose> r=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT id,med_id,day,name,dose,scheduled,status,recorded FROM doses"+(day==null?"":" WHERE day=?")+" ORDER BY day DESC,scheduled",day==null?null:new String[]{day})){while(c.moveToNext())r.add(new Dose(c));}return r; }
    void mark(Med m,String day,String status,long at) { ContentValues v=new ContentValues();v.put("med_id",m.id);v.put("day",day);v.put("name",m.name);v.put("dose",m.dose);v.put("scheduled",m.time);v.put("status",status);v.put("recorded",at);getWritableDatabase().insertWithOnConflict("doses",null,v,SQLiteDatabase.CONFLICT_REPLACE); }
    void clearDose(long id) { getWritableDatabase().delete("doses","id=?",new String[]{""+id}); }
}
