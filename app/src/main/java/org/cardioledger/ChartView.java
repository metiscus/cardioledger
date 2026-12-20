package org.cardioledger;

import android.content.Context;
import android.graphics.*;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Minimal line/bar chart. Lines connect readings in time order; bars are per-day totals.
 * Days without data are gaps, never zero. All series must share the same x values.
 * Touch or drag to inspect a point.
 */
final class ChartView extends View {
    static final class Series {
        final String name; final int color; final long[] x; final double[] y;
        Series(String name, int color, long[] x, double[] y) { this.name=name; this.color=color; this.x=x; this.y=y; }
    }

    private static final int INK=0xff14262f, MUTED=0xff566b76, GRID=0xffe3eaee, LIMIT=0xffe8475f;
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("MMM d"), DAY_TIME=DateTimeFormatter.ofPattern("MMM d, HH:mm");

    private float d=getResources().getDisplayMetrics().density;
    private final ZoneId zone=ZoneId.systemDefault();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG), label=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Series> series=Collections.emptyList();
    private boolean bars; private double limit; private String unit=""; private long from, to;
    private double yMin, yMax, step=1; private int sel=-1; private float downX, downY;

    ChartView(Context c) {
        super(c);
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,11,getResources().getDisplayMetrics()));
    }

    /** Pins the scale used for line widths and text, so a chart drawn into a PDF looks the same on every screen density. */
    void fixDensity(float density) { d=density; label.setTextSize(11*density); }

    void set(List<Series> series, boolean bars, double limit, String unit, long from, long to) {
        this.series=series; this.bars=bars; this.limit=limit; this.unit=unit; this.from=from; this.to=to; sel=-1;
        scale(); invalidate();
    }

    private boolean empty() { return series.isEmpty() || series.get(0).x.length==0; }

    private void scale() {
        double lo=Double.MAX_VALUE, hi=-Double.MAX_VALUE;
        for (Series s : series) for (double v : s.y) { lo=Math.min(lo,v); hi=Math.max(hi,v); }
        if (empty()) { lo=0; hi=1; }
        if (limit>0) { hi=Math.max(hi,limit); if (!bars) lo=Math.min(lo,limit); }
        if (bars) lo=0;
        if (hi==lo) { double pad=Math.max(1,Math.abs(hi)*0.05); lo-=pad; hi+=pad; }
        else if (!bars) { double pad=(hi-lo)*0.08; lo-=pad; hi+=pad; }
        else hi*=1.08;
        double raw=(hi-lo)/4, mag=Math.pow(10,Math.floor(Math.log10(raw))), f=raw/mag;
        step=(f<=1?1:f<=2?2:f<=5?5:10)*mag;
        yMin=bars?0:Math.floor(lo/step)*step; yMax=Math.ceil(hi/step)*step;
    }

    private float left() { return 40*d; }
    private float right() { return getWidth()-12*d; }
    private float top() { return (series.size()>1?28:12)*d; }
    private float bottom() { return getHeight()-26*d; }
    private float px(long t) { return left()+(float)(t-from)/(to-from)*(right()-left()); }
    private float py(double v) { return bottom()-(float)((v-yMin)/(yMax-yMin))*(bottom()-top()); }

    @Override protected void onDraw(Canvas c) {
        float l=left(), r=right(), t=top(), b=bottom();
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(GRID); label.setColor(MUTED);
        label.setTextAlign(Paint.Align.RIGHT);
        for (double v=yMin; v<=yMax+step/2; v+=step) {
            float y=py(v); c.drawLine(l,y,r,y,paint); c.drawText(Logic.number(v),l-6*d,y+4*d,label);
        }
        for (int i=0; i<=3; i++) {
            long tt=Math.min(from+(to-from)*i/3, to-1);
            label.setTextAlign(i==0?Paint.Align.LEFT:i==3?Paint.Align.RIGHT:Paint.Align.CENTER);
            c.drawText(DAY.format(Instant.ofEpochMilli(tt).atZone(zone)),i==0?l:i==3?r:l+(r-l)*i/3,getHeight()-8*d,label);
        }
        if (limit>0) {
            paint.setColor(LIMIT); paint.setStrokeWidth(1.5f*d); paint.setPathEffect(new DashPathEffect(new float[]{8*d,6*d},0));
            c.drawLine(l,py(limit),r,py(limit),paint); paint.setPathEffect(null);
            label.setColor(LIMIT); label.setTextAlign(Paint.Align.LEFT); c.drawText("prescribed limit",l+4*d,py(limit)-4*d,label);
        }
        if (empty()) {
            label.setColor(MUTED); label.setTextAlign(Paint.Align.CENTER); label.setTextSize(label.getTextSize()*1.2f);
            c.drawText("No data in this range",(l+r)/2,(t+b)/2,label); label.setTextSize(label.getTextSize()/1.2f);
            return;
        }
        for (Series s : series) { if (bars) drawBars(c,s); else drawLine(c,s); }
        if (series.size()>1) drawLegend(c);
        if (sel>=0) drawSelection(c);
    }

    private void drawBars(Canvas c, Series s) {
        float days=Math.max(1,(to-from)/86400000f), slot=(right()-left())/days, w=Math.min(24*d,Math.max(3*d,slot*0.7f));
        paint.setStyle(Paint.Style.FILL);
        for (int i=0; i<s.x.length; i++) {
            float x=px(s.x[i]); paint.setColor(i==sel?INK:s.color);
            c.drawRoundRect(new RectF(x-w/2,py(s.y[i]),x+w/2,py(0)),2*d,2*d,paint);
        }
    }

    private void drawLine(Canvas c, Series s) {
        paint.setColor(s.color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f*d); paint.setStrokeJoin(Paint.Join.ROUND);
        Path p=new Path();
        for (int i=0; i<s.x.length; i++) { if (i==0) p.moveTo(px(s.x[i]),py(s.y[i])); else p.lineTo(px(s.x[i]),py(s.y[i])); }
        if (s.x.length>1) c.drawPath(p,paint);
        paint.setStyle(Paint.Style.FILL);
        float rad=(s.x.length<=45?3.5f:2f)*d;
        for (int i=0; i<s.x.length; i++) c.drawCircle(px(s.x[i]),py(s.y[i]),rad,paint);
    }

    private void drawLegend(Canvas c) {
        float x=left(); label.setTextAlign(Paint.Align.LEFT); paint.setStyle(Paint.Style.FILL);
        for (Series s : series) {
            paint.setColor(s.color); c.drawCircle(x+5*d,12*d,4.5f*d,paint);
            label.setColor(INK); c.drawText(s.name,x+14*d,16*d,label); x+=20*d+label.measureText(s.name);
        }
    }

    private void drawSelection(Canvas c) {
        float x=px(series.get(0).x[sel]);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(MUTED);
        c.drawLine(x,top(),x,bottom(),paint);
        List<String> lines=new ArrayList<>();
        long t=series.get(0).x[sel];
        lines.add((bars?DAY:DAY_TIME).format(Instant.ofEpochMilli(t).atZone(zone)));
        for (Series s : series) {
            lines.add((series.size()>1||bars?s.name+" ":"")+Logic.number(s.y[sel])+(unit.isEmpty()?"":" "+unit));
            if (!bars) { paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); c.drawCircle(x,py(s.y[sel]),6*d,paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f*d); paint.setColor(s.color); c.drawCircle(x,py(s.y[sel]),6*d,paint); }
        }
        float w=0; for (String s : lines) w=Math.max(w,label.measureText(s)); w+=16*d;
        float h=(lines.size()*16+8)*d, bx=Math.max(left(),Math.min(x-w/2,right()-w)), by=top()+2*d;
        paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); c.drawRoundRect(new RectF(bx,by,bx+w,by+h),8*d,8*d,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(GRID); c.drawRoundRect(new RectF(bx,by,bx+w,by+h),8*d,8*d,paint);
        label.setColor(INK); label.setTextAlign(Paint.Align.LEFT);
        for (int i=0; i<lines.size(); i++) c.drawText(lines.get(i),bx+8*d,by+(16*i+16)*d,label);
    }

    private void pick(float x) {
        if (empty()) return;
        long[] xs=series.get(0).x; int best=0; float bd=Float.MAX_VALUE;
        for (int i=0; i<xs.length; i++) { float dist=Math.abs(px(xs[i])-x); if (dist<bd) { bd=dist; best=i; } }
        sel=best; invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: downX=e.getX(); downY=e.getY(); pick(e.getX()); return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX()-downX)>Math.abs(e.getY()-downY)) getParent().requestDisallowInterceptTouchEvent(true);
                pick(e.getX()); return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false); return true;
            default: return super.onTouchEvent(e);
        }
    }
}
