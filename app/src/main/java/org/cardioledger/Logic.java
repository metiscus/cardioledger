package org.cardioledger;

import java.time.*;
import java.util.*;

final class Logic {
    static final double ML_PER_OZ = 29.5735295625;
    static final double MGDL_PER_MMOL = 18.0156;
    static final double LB_PER_KG = 2.2046226218;
    static double lbToKg(double lb) { return lb/LB_PER_KG; }
    static double kgToLb(double kg) { return kg*LB_PER_KG; }
    static double gramsToLb(double g) { return g/1000.0*LB_PER_KG; }
    static double lbToGrams(double lb) { return lb/LB_PER_KG*1000.0; }
    static double mmolToMgdl(double mmol) { return Math.round(mmol*MGDL_PER_MMOL*10)/10.0; }
    static double mgdlToMmol(double mgdl) { return mgdl/MGDL_PER_MMOL; }
    static double litersToMl(double l) { return l*1000.0; }
    static double mlToLiters(double ml) { return ml/1000.0; }
    static double gramsToMg(double g) { return g*1000.0; }
    static double mgToGrams(double mg) { return mg/1000.0; }
    static final long EARLIEST_PLAUSIBLE = 1420070400000L; // 2015-01-01 UTC

    static final String[] CARB_LEVELS = {"Not specified", "Low", "Medium", "High"};
    private static final long TWO_HOURS = Duration.ofHours(2).toMillis();
    private static final long REMINDER_GRACE = Duration.ofHours(1).toMillis();
    static final long REMINDER_LOOKBACK = TWO_HOURS + REMINDER_GRACE;

    static long mealReminderDue(long mealTime) { return mealTime + TWO_HOURS; }

    private static boolean daytime(long time, ZoneId zone) {
        int hour = Instant.ofEpochMilli(time).atZone(zone).getHour();
        return hour >= 8 && hour < 21;
    }

    static boolean scheduleMealReminder(long mealTime, long now, ZoneId zone) {
        long due = mealReminderDue(mealTime);
        return due > now && daytime(due, zone);
    }

    static boolean deliverMealReminder(long mealTime, long now, ZoneId zone) {
        long due = mealReminderDue(mealTime);
        return now >= due && now - due < REMINDER_GRACE && daytime(due, zone) && daytime(now, zone);
    }

    static String journalValue(String kind, double amount) {
        if (kind.equals("meal")) return amount == 0 ? "Carbs not specified" : CARB_LEVELS[(int)amount] + " carbs";
        return amount == 0 ? "Duration not specified" : number(amount) + " min";
    }

    static String csvValue(String kind, double amount) {
        switch (kind) {
            case "symptoms": return "";
            case "meal": return amount == 0 ? "" : CARB_LEVELS[(int)amount];
            case "activity": if (amount == 0) return ""; break;
        }
        return Double.toString(amount);
    }

    static final class Glucose {
        final int seq, type, location; final long time; final double mgdl; String context="";
        Glucose(int seq, long time, double mgdl, int type, int location) { this.seq=seq; this.time=time; this.mgdl=mgdl; this.type=type; this.location=location; }
        /** Sample type 10 or location 4 = control solution test, not a blood reading. */
        boolean control() { return type==10 || location==4; }
    }
    static final class Context {
        final int seq; final String text;
        Context(int seq, String text) { this.seq=seq; this.text=text; }
    }
    private static final String[] MEAL={null,"Before meal","After meal","Fasting","Casual","Bedtime"};
    private static final String[] CARB={null,"Breakfast","Lunch","Dinner","Snack","Drink","Supper","Brunch"};
    private static final String[] TESTER={null,"self-tested","tested by clinician","lab test"};
    private static final String[] HEALTH={null,"minor health issues","major health issues","during menses","under stress","no health issues"};
    private static final String[] MEDS={null,"rapid-acting insulin","short-acting insulin","intermediate-acting insulin","long-acting insulin","pre-mixed insulin"};
    private static void need(byte[] d, int n) { if (d.length<n) throw new IllegalArgumentException("Record too short"); }
    private static String pick(String[] names, int i) { return i>0 && i<names.length ? names[i] : null; }
    /** Decodes a Bluetooth Glucose Measurement Context (0x2A34) value into readable text. */
    static Context glucoseContext(byte[] d) {
        need(d,3);
        int flags=d[0]&0xff, seq=u16(d,1), p=3;
        if ((flags&0x80)!=0) { need(d,p+1); p++; }
        List<String> parts=new ArrayList<>();
        if ((flags&0x01)!=0) {
            need(d,p+3); String id=pick(CARB,d[p]&0xff); double kg=sfloat(u16(d,p+1)); p+=3;
            parts.add("Carbs"+(id==null?"":" ("+id+")")+(Double.isFinite(kg)?" "+number(kg*1000)+" g":""));
        }
        if ((flags&0x02)!=0) { need(d,p+1); String m=pick(MEAL,d[p]&0xff); p++; if (m!=null) parts.add(m); }
        if ((flags&0x04)!=0) {
            need(d,p+1); int b=d[p]&0xff; p++;
            String t=pick(TESTER,b&0xf), h=pick(HEALTH,b>>4);
            if (t!=null) parts.add(t); if (h!=null) parts.add(h);
        }
        if ((flags&0x08)!=0) {
            need(d,p+3); int sec=u16(d,p), pct=d[p+2]&0xff; p+=3;
            parts.add("Exercise"+(sec==0xffff?"":" "+number(sec/60.0)+" min")+(pct>0&&pct<=100?" at "+pct+"% intensity":""));
        }
        if ((flags&0x10)!=0) {
            need(d,p+3); String n=pick(MEDS,d[p]&0xff); double v=sfloat(u16(d,p+1)); p+=3; boolean litres=(flags&0x20)!=0;
            parts.add((n==null?"Medication":n)+(Double.isFinite(v)?" "+number(litres?v*1000:v*1e6)+(litres?" mL":" mg"):""));
        }
        if ((flags&0x40)!=0) { need(d,p+2); double v=sfloat(u16(d,p)); if (Double.isFinite(v)) parts.add("HbA1c "+number(v)+"%"); }
        return new Context(seq, String.join(" \u00b7 ", parts));
    }
    private static int u16(byte[] d, int p) { return (d[p]&0xff) | (d[p+1]&0xff)<<8; }
    /** IEEE-11073 16-bit SFLOAT; NaN for the reserved/special values. */
    static double sfloat(int raw) {
        if (raw==0x07FF || raw==0x0800 || raw==0x07FE || raw==0x0802 || raw==0x0801) return Double.NaN;
        int m=raw&0x0fff, e=raw>>12;
        if (m>=0x800) m-=0x1000;
        if (e>=8) e-=16;
        return m*Math.pow(10,e);
    }
    /** Decodes a Bluetooth Glucose Measurement (0x2A18) value. Meter time is interpreted in zone z. */
    static Glucose glucose(byte[] d, ZoneId z) {
        if (d.length<10) throw new IllegalArgumentException("Record too short");
        int flags=d[0]&0xff, seq=u16(d,1), p=10;
        LocalDateTime t;
        try { t=LocalDateTime.of(u16(d,3),d[5]&0xff,d[6]&0xff,d[7]&0xff,d[8]&0xff,d[9]&0xff); }
        catch (DateTimeException e) { throw new IllegalArgumentException("Invalid meter time"); }
        if ((flags&1)!=0) { if (d.length<p+2) throw new IllegalArgumentException("Record too short"); t=t.plusMinutes((short)u16(d,p)); p+=2; }
        if ((flags&2)==0) throw new IllegalArgumentException("No glucose value");
        if (d.length<p+3) throw new IllegalArgumentException("Record too short");
        double v=sfloat(u16(d,p));
        if (!Double.isFinite(v) || v<=0) throw new IllegalArgumentException("No usable glucose value");
        double mg=(flags&4)!=0 ? v*1000*MGDL_PER_MMOL : v*1e5;
        int tl=d[p+2]&0xff;
        return new Glucose(seq, t.atZone(z).toInstant().toEpochMilli(), Math.round(mg*10)/10.0, tl&0xf, tl>>4);
    }
    static boolean plausibleTime(long time, long now) { return time>=EARLIEST_PLAUSIBLE && time<=now+60000; }
    static boolean plausible(Glucose g, long now) { return plausibleTime(g.time, now); }
    static String sourceLabel(String source) {
        if ("meter".equals(source)) return "Meter";
        if ("health_connect".equals(source)) return "Health Connect";
        return "Manual";
    }
    static String healthConnectNote(String detail, String origin) {
        String d = detail == null ? "" : detail.trim();
        String o = origin == null ? "" : origin.trim();
        if (d.isEmpty()) return o.isEmpty() ? "Health Connect" : "Health Connect (" + o + ")";
        return o.isEmpty() ? d + " \u00b7 Health Connect" : d + " \u00b7 Health Connect (" + o + ")";
    }
    static long[] intervalBounds(long timeMs, double durationMinutes, long nowMs) {
        long dur = (Double.isFinite(durationMinutes) && durationMinutes > 0)
                ? Math.max(1000L, Math.round(durationMinutes * 60000.0))
                : 1000L;
        if (Double.isFinite(durationMinutes) && durationMinutes > 0) {
            if (timeMs + dur <= nowMs) return new long[]{timeMs, timeMs + dur};
            long end = Math.min(timeMs, nowMs);
            return new long[]{end - dur, end};
        }
        long end = Math.min(timeMs, nowMs);
        return new long[]{end - dur, end};
    }
    static final class Point {
        final long time; final double value;
        Point(long time, double value) { this.time=time; this.value=value; }
    }
    static final class Summary {
        final int count; final double avg, min, max, latestValue; final long latestTime;
        Summary(int count, double avg, double min, double max, double latestValue, long latestTime) {
            this.count=count; this.avg=avg; this.min=min; this.max=max;
            this.latestValue=latestValue; this.latestTime=latestTime;
        }
    }
    static final class DailyRange {
        final LocalDate day; final int count; final double avg, min, max;
        DailyRange(LocalDate day, int count, double avg, double min, double max) {
            this.day=day; this.count=count; this.avg=avg; this.min=min; this.max=max;
        }
    }
    static Summary summarize(List<Point> points) {
        if (points==null || points.isEmpty()) return null;
        double sum=0, mn=Double.MAX_VALUE, mx=-Double.MAX_VALUE, latestVal=0;
        long latestTime=Long.MIN_VALUE;
        for (Point p:points) {
            sum+=p.value;
            mn=Math.min(mn,p.value);
            mx=Math.max(mx,p.value);
            if (p.time>=latestTime) { latestTime=p.time; latestVal=p.value; }
        }
        return new Summary(points.size(),sum/points.size(),mn,mx,latestVal,latestTime);
    }
    static List<DailyRange> dailyRanges(List<Point> points, ZoneId zone) {
        TreeMap<LocalDate,List<Point>> byDay=new TreeMap<>();
        if (points!=null) {
            for (Point p:points) {
                LocalDate d=Instant.ofEpochMilli(p.time).atZone(zone).toLocalDate();
                byDay.computeIfAbsent(d,k->new ArrayList<>()).add(p);
            }
        }
        List<DailyRange> out=new ArrayList<>(byDay.size());
        for (Map.Entry<LocalDate,List<Point>> e:byDay.entrySet()) {
            Summary s=summarize(e.getValue());
            out.add(new DailyRange(e.getKey(),s.count,s.avg,s.min,s.max));
        }
        return out;
    }
    static boolean collapseHealthConnect(String kind, int hcCount) {
        return (hcCount>=2 && ("pulse".equals(kind) || "spo2".equals(kind))) || hcCount>3;
    }
    /** "min–max", or the single value when they print the same. */
    static String range(double mn, double mx) { return number(mn).equals(number(mx)) ? number(mn) : number(mn)+"\u2013"+number(mx); }
    static String readings(int n) { return n+(n==1?" reading":" readings"); }
    static String shortName(String k) {
        switch (k) {
            case "weight": return "Weight"; case "bp": return "Blood pressure"; case "pulse": return "Pulse"; case "glucose": return "Glucose";
            case "spo2": return "SpO\u2082"; case "fluid": return "Water"; case "sodium": return "Sodium"; case "urine": return "Urine";
            case "meal": return "Meal"; case "activity": return "Activity"; case "symptoms": return "Symptoms";
            default: return k;
        }
    }
    static String unit(String k) {
        switch (k) {
            case "weight": return "lb"; case "bp": return "mmHg"; case "pulse": return "bpm"; case "glucose": return "mg/dL"; case "spo2": return "%";
            case "fluid": case "urine": return "mL"; case "sodium": return "mg"; default: return "";
        }
    }
    static final String[] GLUCOSE_FILTERS={"All","Fasting","Before meal","After meal","Bedtime","Casual","Untagged"};
    /** Classifies a glucose entry's note (meter context or free text) into one of GLUCOSE_FILTERS[1..]. */
    static String glucoseTag(String note) {
        String n=note.toLowerCase(Locale.ROOT);
        if (n.contains("fasting")) return "Fasting";
        if (n.contains("before meal") || n.contains("pre-meal") || n.contains("premeal") || n.contains("preprandial") || n.contains("before eating")) return "Before meal";
        if (n.contains("after meal") || n.contains("post-meal") || n.contains("postmeal") || n.contains("postprandial") || n.contains("after eating")) return "After meal";
        if (n.contains("bedtime")) return "Bedtime";
        if (n.contains("casual")) return "Casual";
        return "Untagged";
    }
    static long start(LocalDate d, ZoneId z) { return d.atStartOfDay(z).toInstant().toEpochMilli(); }
    static long timestamp(LocalDate d, LocalTime t, ZoneId z) { return d.atTime(t).atZone(z).toInstant().toEpochMilli(); }
    static double positive(String s) {
        double v=Double.parseDouble(s.trim());
        if (!Double.isFinite(v) || v<=0) throw new IllegalArgumentException("Enter a positive finite number");
        return v;
    }
    static double nonnegative(String s) {
        double v=Double.parseDouble(s.trim());
        if (!Double.isFinite(v) || v<0) throw new IllegalArgumentException("Enter a nonnegative finite number");
        return v;
    }
    static String number(double v) { return String.format(Locale.US,"%.1f",v).replaceFirst("\\.0$", ""); }
    static String csv(String s) { return "\"" + s.replace("\"", "\"\"") + "\""; }
    static String safeCsv(String s) {
        String t=s.trim();
        if (!t.isEmpty() && "=+-@\t\r\n".indexOf(t.charAt(0))>=0 || !s.isEmpty() && "\t\r\n".indexOf(s.charAt(0))>=0) s="'"+s;
        return csv(s);
    }
}
