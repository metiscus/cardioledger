package org.cardioledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Plain, uninterpreted PDF summary of the last N days for sharing with a clinician.
 * Contains the patient's own entries only: no thresholds, flags or advice.
 */
final class Report {
    private static final float W=595, H=842, M=40, CW=W-2*M, FOOT=44;
    private static final int PRIMARY=0xff12404f, MUTED=0xff566b76, RULE=0xffd5dde2;
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("MMM d, yyyy"), WHEN=DateTimeFormatter.ofPattern("MMM d HH:mm");

    private final Context ctx; private final Store store; private final ZoneId zone; private final SharedPreferences prefs; private final int days;
    private final PdfDocument doc=new PdfDocument();
    private PdfDocument.Page page; private Canvas c; private float y; private int pageNo;
    private final TextPaint body=paint(10,false,Color.BLACK), bold=paint(10,true,Color.BLACK), small=paint(8,false,MUTED), h2=paint(13,true,PRIMARY);
    private final Paint rule=new Paint();
    private String[] hdr; private float[] hdrW;
    private boolean kg;
    /** Converts a stored value (weight is stored in pounds) to the display unit. */
    private double cv(String k, double x) { return k.equals("weight") && kg ? Logic.lbToKg(x) : x; }

    private Report(Context ctx, Store store, ZoneId zone, SharedPreferences prefs, int days) {
        this.kg=Charts.kg(prefs); this.ctx=ctx; this.store=store; this.zone=zone; this.prefs=prefs; this.days=days;
        rule.setColor(RULE); rule.setStrokeWidth(0.7f);
    }

    static void write(Context ctx, Store store, ZoneId zone, SharedPreferences prefs, int days, OutputStream out) throws IOException {
        Report r=new Report(ctx,store,zone,prefs,days);
        try { r.build(); r.doc.writeTo(out); } finally { r.doc.close(); }
    }

    private static TextPaint paint(float size, boolean bold, int color) {
        TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG); p.setTextSize(size); p.setColor(color);
        p.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT); return p;
    }

    // ---- page / text primitives ----
    private void newPage() {
        if (page!=null) closePage();
        pageNo++; page=doc.startPage(new PdfDocument.PageInfo.Builder((int)W,(int)H,pageNo).create()); c=page.getCanvas(); y=M;
    }
    private void closePage() {
        c.drawText("CardioLedger \u00b7 self-recorded data, not a validated medical record \u00b7 page "+pageNo,M,H-24,small);
        doc.finishPage(page); page=null;
    }
    private void ensure(float h) { if (y+h>H-FOOT) newPage(); }
    private StaticLayout layout(String s, TextPaint p, float w) {
        return StaticLayout.Builder.obtain(s,0,s.length(),p,(int)w).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
    }
    private void text(String s, TextPaint p) {
        StaticLayout l=layout(s,p,CW); ensure(l.getHeight());
        c.save(); c.translate(M,y); l.draw(c); c.restore(); y+=l.getHeight()+3;
    }
    private void heading(String s) {
        ensure(110); y+=12; text(s,h2); c.drawLine(M,y,W-M,y,rule); y+=6;
    }
    private void row(String[] cells, float[] w, TextPaint p, boolean isHeader) {
        StaticLayout[] ls=new StaticLayout[cells.length]; float h=0;
        for (int i=0; i<cells.length; i++) { ls[i]=layout(cells[i],p,w[i]-6); h=Math.max(h,ls[i].getHeight()); }
        h+=5;
        if (y+h>H-FOOT) { newPage(); if (!isHeader && hdr!=null) row(hdr,hdrW,bold,true); }
        float x=M;
        for (int i=0; i<cells.length; i++) { c.save(); c.translate(x+2,y+2); ls[i].draw(c); c.restore(); x+=w[i]; }
        y+=h; c.drawLine(M,y,W-M,y,rule);
    }
    private void table(String[] header, float[] widths, List<String[]> rows) {
        hdr=header; hdrW=widths;
        ensure(60); row(header,widths,bold,true);
        for (String[] r : rows) row(r,widths,body,false);
        hdr=null; y+=4;
    }

    // ---- content ----
    private void build() {
        LocalDate today=LocalDate.now(zone), first=today.minusDays(days-1);
        long from=Logic.start(first,zone), to=Logic.start(today.plusDays(1),zone);
        List<Store.Entry> all=store.entries(from,to,null); Collections.reverse(all);
        Map<String,List<Store.Entry>> byKind=new HashMap<>();
        for (Store.Entry e : all) byKind.computeIfAbsent(e.kind,k->new ArrayList<>()).add(e);
        List<String> kinds=new ArrayList<>();
        for (String k : new String[]{"weight","bp","pulse","glucose","spo2","fluid","sodium","urine"}) if (Charts.tracked(prefs,k)) kinds.add(k);

        newPage();
        Paint bar=new Paint(); bar.setColor(PRIMARY); c.drawRect(0,0,W,70,bar);
        TextPaint title=paint(20,true,Color.WHITE); c.drawText("CardioLedger report",M,32,title);
        c.drawText(DAY.format(first)+" \u2013 "+DAY.format(today)+"  ("+days+" days)",M,55,paint(11,false,0xffd0e1e8));
        y=86;
        String name=prefs.getString("pt_name","").trim(), dob=prefs.getString("pt_dob","").trim();
        if (!name.isEmpty()||!dob.isEmpty()) text("Patient: "+name+(dob.isEmpty()?"":"   Date of birth: "+dob),bold);
        text("Generated "+DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm").format(ZonedDateTime.now(zone)),small);
        y+=4;
        text("This is a plain record of values the patient entered by hand or imported from a Bluetooth glucose meter or Health Connect. Meter readings use the meter's own clock. "
            +"Meter control-solution tests and readings the patient marked as test are excluded. The report makes no interpretation: it contains no targets, alerts or advice.",body);

        heading("Summary");
        List<String[]> rows=new ArrayList<>();
        for (String k : kinds) rows.add(summaryRow(k,byKind.getOrDefault(k,Collections.emptyList())));
        table(new String[]{"Metric","Readings","Latest","Average","Range"},new float[]{125,65,95,95,135},rows);
        if (kinds.contains("fluid")||kinds.contains("sodium")) {
            float fl=prefs.getFloat("fluid",0), so=prefs.getFloat("sodium",0);
            StringBuilder sb=new StringBuilder("Prescribed daily limits as entered by the patient:");
            if (kinds.contains("fluid")) sb.append(fl>0?" fluid "+Logic.number(fl)+" mL;":" fluid none set;");
            if (kinds.contains("sodium")) sb.append(so>0?" sodium "+Logic.number(so)+" mg;":" sodium none set;");
            text(sb.toString(),small);
        }

        heading("Charts");
        for (String k : kinds) {
            Charts.Result r=Charts.build(ctx,store,zone,prefs,k,days,"All");
            ensure(240);
            text(Logic.shortName(k)+" ("+Charts.unit(prefs,k)+")",bold);
            chart(r.view); text(r.summary,small); y+=8;
        }

        List<Store.Entry> weights=byKind.getOrDefault("weight",Collections.emptyList());
        if (!weights.isEmpty()) {
            heading("Daily weight");
            TreeMap<LocalDate,List<Store.Entry>> perDay=new TreeMap<>();
            for (Store.Entry e : weights) perDay.computeIfAbsent(Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate(),d->new ArrayList<>()).add(e);
            String wu=Charts.unit(prefs,"weight"); List<String[]> wr=new ArrayList<>();
            for (Map.Entry<LocalDate,List<Store.Entry>> m : perDay.entrySet()) {
                double firstW=cv("weight",m.getValue().get(0).a); List<Store.Entry> prev=perDay.get(m.getKey().minusDays(1));
                String change=prev==null?"\u2014":String.format(Locale.US,"%+.1f %s",firstW-cv("weight",prev.get(0).a),wu);
                wr.add(new String[]{DAY.format(m.getKey()),Logic.number(firstW)+" "+wu,change,""+m.getValue().size()});
            }
            table(new String[]{"Date","First reading","Change from previous day","Readings that day"},new float[]{110,110,170,125},wr);
            text("Uses the first weight logged each day. A dash means the previous calendar day has no reading.",small);
        }

        List<Store.Entry> glucose=byKind.getOrDefault("glucose",Collections.emptyList());
        if (!glucose.isEmpty()) {
            heading("Glucose by context");
            List<String[]> g=new ArrayList<>();
            for (int i=1; i<Logic.GLUCOSE_FILTERS.length; i++) {
                String tag=Logic.GLUCOSE_FILTERS[i]; double sum=0, mn=Double.MAX_VALUE, mx=-Double.MAX_VALUE; int n=0;
                for (Store.Entry e : glucose) if (Logic.glucoseTag(e.note).equals(tag)) { n++; sum+=e.a; mn=Math.min(mn,e.a); mx=Math.max(mx,e.a); }
                if (n>0) g.add(new String[]{tag,""+n,Logic.number(sum/n)+" mg/dL",Logic.range(mn,mx)});
            }
            table(new String[]{"Context","Readings","Average","Range"},new float[]{150,80,140,145},g);
            text("Context comes from the meter's meal markers or from words in the entry's note; readings with neither are \"Untagged\".",small);
        }

        List<Store.Entry> symptoms=byKind.getOrDefault("symptoms",Collections.emptyList());
        if (!symptoms.isEmpty()) {
            heading("Symptom notes");
            List<String[]> s=new ArrayList<>();
            for (Store.Entry e : symptoms) s.add(new String[]{when(e.time),e.note});
            table(new String[]{"When","Note"},new float[]{95,420},s);
        }

        heading("Medication doses recorded");
        medication(first,today);

        heading("All journal entries");
        Map<String,List<Store.Entry>> hcGroups=new HashMap<>();
        for (Store.Entry e : all) {
            if ("health_connect".equals(e.source)) {
                String key=Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate()+"\u0000"+e.kind;
                hcGroups.computeIfAbsent(key,k->new ArrayList<>()).add(e);
            }
        }
        Set<String> emittedGroups=new HashSet<>();
        List<String[]> all2=new ArrayList<>();
        for (Store.Entry e : all) {
            if ("health_connect".equals(e.source)) {
                String key=Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate()+"\u0000"+e.kind;
                List<Store.Entry> group=hcGroups.get(key);
                if (group!=null && Logic.collapseHealthConnect(e.kind,group.size())) {
                    if (!emittedGroups.add(key)) continue;
                    LocalDate d=Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate();
                    String u=Charts.unit(prefs,e.kind);
                    String valStr;
                    if (e.kind.equals("bp")) {
                        double sa=0,sb=0;int nb=0;
                        for (Store.Entry ge : group) { sa+=ge.a; if (ge.b!=null) { sb+=ge.b; nb++; } }
                        valStr="avg "+Logic.number(sa/group.size())+(nb>0?"/"+Logic.number(sb/nb):"")+(u.isEmpty()?"":" "+u);
                    } else {
                        List<Logic.Point> pts=new ArrayList<>(group.size());
                        for (Store.Entry ge : group) pts.add(new Logic.Point(ge.time,cv(e.kind,ge.a)));
                        Logic.Summary s=Logic.summarize(pts);
                        valStr="avg "+Logic.number(s.avg)+" ("+Logic.range(s.min,s.max)+")"+(u.isEmpty()?"":" "+u);
                    }
                    all2.add(new String[]{DAY.format(d),Logic.shortName(e.kind),valStr,"Health Connect",group.size()+" readings"});
                    continue;
                }
            }
            all2.add(new String[]{when(e.time),Logic.shortName(e.kind),value(e),Logic.sourceLabel(e.source),e.note});
        }
        if (all2.isEmpty()) text("No entries in this period.",body);
        else table(new String[]{"When","Type","Value","Source","Note"},new float[]{80,85,85,50,215},all2);
        closePage();
    }

    private void chart(ChartView v) {
        v.fixDensity(2.6f);
        int pw=1400, ph=520; float h=ph*(CW/pw);
        ensure(h+6);
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(pw,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(ph,android.view.View.MeasureSpec.EXACTLY));
        v.layout(0,0,pw,ph);
        c.save(); c.translate(M,y); c.scale(CW/pw,CW/pw); v.draw(c); c.restore(); y+=h+2;
    }

    private String when(long t) { return WHEN.format(Instant.ofEpochMilli(t).atZone(zone)); }
    private String value(Store.Entry e) {
        if (e.kind.equals("symptoms")) return "\u2014";
        if (e.kind.equals("meal") || e.kind.equals("activity")) return Logic.journalValue(e.kind,e.a);
        String u=Charts.unit(prefs,e.kind);
        return Logic.number(cv(e.kind,e.a))+(e.b==null?"":" / "+Logic.number(e.b))+(u.isEmpty()?"":" "+u);
    }

    private String[] summaryRow(String k, List<Store.Entry> es) {
        String name=Logic.shortName(k)+" ("+Charts.unit(prefs,k)+")";
        if (es.isEmpty()) return new String[]{name,"0","\u2014","\u2014","\u2014"};
        if (Charts.totals(k)) {
            TreeMap<LocalDate,Double> sums=new TreeMap<>();
            for (Store.Entry e : es) sums.merge(Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate(),e.a,Double::sum);
            double s=0, mn=Double.MAX_VALUE, mx=-Double.MAX_VALUE;
            for (double v : sums.values()) { s+=v; mn=Math.min(mn,v); mx=Math.max(mx,v); }
            return new String[]{name,sums.size()+" days",Logic.number(sums.lastEntry().getValue())+" (daily total)",Logic.number(s/sums.size())+" per day",Logic.range(mn,mx)};
        }
        boolean bp=k.equals("bp");
        double sa=0,sb=0,mna=Double.MAX_VALUE,mxa=-Double.MAX_VALUE,mnb=Double.MAX_VALUE,mxb=-Double.MAX_VALUE; int n=0,nb=0;
        for (Store.Entry e : es) { double ea=cv(k,e.a); n++; sa+=ea; mna=Math.min(mna,ea); mxa=Math.max(mxa,ea); if (e.b!=null) { nb++; sb+=e.b; mnb=Math.min(mnb,e.b); mxb=Math.max(mxb,e.b); } }
        Store.Entry last=es.get(es.size()-1);
        if (bp && nb>0) return new String[]{name,""+n,Logic.number(last.a)+"/"+(last.b==null?"?":Logic.number(last.b)),Logic.number(sa/n)+"/"+Logic.number(sb/nb),Logic.range(mna,mxa)+" / "+Logic.range(mnb,mxb)};
        return new String[]{name,""+n,Logic.number(cv(k,last.a)),Logic.number(sa/n),Logic.range(mna,mxa)};
    }

    private void medication(LocalDate first, LocalDate last) {
        String lo=first.toString(), hi=last.toString();
        // key: name | dose | scheduled time -> {taken, marked not taken}
        TreeMap<String,int[]> counts=new TreeMap<>();
        for (Store.Dose d : store.doses(null)) {
            if (d.day.compareTo(lo)<0 || d.day.compareTo(hi)>0) continue;
            int[] n=counts.computeIfAbsent(d.name+"\u0000"+d.dose+"\u0000"+d.scheduled,k->new int[2]);
            if (d.status.equals("Taken")) n[0]++; else n[1]++;
        }
        if (counts.isEmpty()) { text("No dose records in this period.",body); return; }
        List<String[]> rows=new ArrayList<>();
        for (Map.Entry<String,int[]> e : counts.entrySet()) {
            String[] p=e.getKey().split("\u0000");
            rows.add(new String[]{p[0],p[1],p[2],""+e.getValue()[0],""+e.getValue()[1]});
        }
        table(new String[]{"Medication","Dose","Scheduled","Marked taken","Marked not taken"},new float[]{150,120,70,85,90},rows);
        text("Counts only include days the patient recorded a dose. A day with no record is not counted here: it may be a missed record or a missed dose, and the app does not know when each schedule started.",small);
    }
}
