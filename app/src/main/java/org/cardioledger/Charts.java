package org.cardioledger;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Builds the chart and one-line summary for a metric; used by the Trends screen and the PDF report. */
final class Charts {
    static final int ACCENT=0xffe8475f, TEAL=0xff1b7f95;

    static final class Result {
        final ChartView view; final String summary;
        Result(ChartView view, String summary) { this.view=view; this.summary=summary; }
    }

    /** Fluid, sodium and urine are opt-in; everything else is always tracked. */
    static boolean tracked(SharedPreferences prefs, String k) {
        return !(k.equals("fluid") || k.equals("sodium") || k.equals("urine")) || prefs.getBoolean("track_"+k,false);
    }

    static boolean kg(SharedPreferences prefs) { return "kg".equals(prefs.getString("weight_unit","lb")); }
    /** Display unit for a metric; weight follows the user's lb/kg setting (stored values are always pounds). */
    static String unit(SharedPreferences prefs, String k) { return k.equals("weight") && kg(prefs) ? "kg" : Logic.unit(k); }
    static boolean totals(String k) { return k.equals("fluid") || k.equals("sodium") || k.equals("urine"); }

    private static double avg(double[] a) { double s=0; for (double v : a) s+=v; return s/a.length; }

    /** @param gf glucose context filter (one of Logic.GLUCOSE_FILTERS); ignored for other metrics */
    static Result build(Context ctx, Store store, ZoneId zone, SharedPreferences prefs, String k, int days, String gf) {
        LocalDate today=LocalDate.now(zone);
        long from=Logic.start(today.minusDays(days-1),zone), to=Logic.start(today.plusDays(1),zone);
        boolean totals=totals(k); String unit=unit(prefs,k); double limit=0; boolean toKg=k.equals("weight") && kg(prefs);
        List<Store.Entry> es=store.entries(from,to,k); Collections.reverse(es);
        List<ChartView.Series> ss=new ArrayList<>(); String summary;
        if (totals) {
            TreeMap<LocalDate,Double> sums=new TreeMap<>();
            for (Store.Entry e : es) sums.merge(Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate(),e.a,Double::sum);
            long[] xs=new long[sums.size()]; double[] ys=new double[xs.length]; int i=0;
            for (Map.Entry<LocalDate,Double> m : sums.entrySet()) { xs[i]=Logic.start(m.getKey(),zone)+12*3600000L; ys[i++]=m.getValue(); }
            ss.add(new ChartView.Series(Logic.shortName(k),TEAL,xs,ys));
            if (!k.equals("urine")) limit=prefs.getFloat(k,0);
            summary=xs.length==0 ? "No entries in this range."
                : xs.length+(xs.length==1?" day":" days")+" logged \u00b7 average "+Logic.number(avg(ys))+" "+unit+" per logged day. Days without entries are blank, not zero. Totals are logged amounts only.";
        } else {
            if (k.equals("glucose") && !gf.equals("All")) es.removeIf(e->!Logic.glucoseTag(e.note).equals(gf));
            if (k.equals("bp")) es.removeIf(e->e.b==null);
            long[] xs=new long[es.size()]; double[] ys=new double[xs.length], y2=new double[xs.length];
            for (int i=0; i<xs.length; i++) { xs[i]=es.get(i).time; ys[i]=toKg?Logic.lbToKg(es.get(i).a):es.get(i).a; if (es.get(i).b!=null) y2[i]=es.get(i).b; }
            if (k.equals("bp")) { ss.add(new ChartView.Series("Systolic",ACCENT,xs,ys)); ss.add(new ChartView.Series("Diastolic",TEAL,xs,y2)); }
            else ss.add(new ChartView.Series(Logic.shortName(k),k.equals("glucose")?ACCENT:TEAL,xs,ys));
            if (xs.length==0) summary="No readings in this range.";
            else if (k.equals("bp")) summary=Logic.readings(xs.length)+" \u00b7 latest "+Logic.number(ys[ys.length-1])+"/"+Logic.number(y2[y2.length-1])+" \u00b7 average "+Logic.number(avg(ys))+"/"+Logic.number(avg(y2))+" mmHg";
            else {
                double mn=Double.MAX_VALUE, mx=-Double.MAX_VALUE;
                for (double v : ys) { mn=Math.min(mn,v); mx=Math.max(mx,v); }
                summary=Logic.readings(xs.length)+" \u00b7 latest "+Logic.number(ys[ys.length-1])+" \u00b7 average "+Logic.number(avg(ys))+" \u00b7 range "+Logic.range(mn,mx)+" "+unit;
            }
        }
        ChartView c=new ChartView(ctx);
        c.set(ss,totals,limit,unit,from,to);
        return new Result(c,summary);
    }
}
