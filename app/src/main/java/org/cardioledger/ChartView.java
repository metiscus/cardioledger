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
    static final class RangeBand {
        final int color; final long[] x; final double[] min; final double[] max;
        RangeBand(int color, long[] x, double[] min, double[] max) { this.color=color; this.x=x; this.min=min; this.max=max; }
    }

    private static final int INK=0xff14262f, MUTED=0xff566b76, GRID=0xffe3eaee, LIMIT=0xffe8475f;
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("MMM d"), DAY_TIME=DateTimeFormatter.ofPattern("MMM d, HH:mm"), TIME=DateTimeFormatter.ofPattern("HH:mm");

    private float d=getResources().getDisplayMetrics().density;
    private final ZoneId zone=ZoneId.systemDefault();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG), label=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Series> series=Collections.emptyList();
    private RangeBand band; private Series overlay; private boolean dayMode;
    private boolean bars; private double limit; private String unit=""; private long from, to;
    private double yMin, yMax, step=1; private int sel=-1; private boolean selOverlay; private float downX, downY;

    ChartView(Context c) {
        super(c);
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,11,getResources().getDisplayMetrics()));
    }

    /** Pins the scale used for line widths and text, so a chart drawn into a PDF looks the same on every screen density. */
    void fixDensity(float density) { d=density; label.setTextSize(11*density); }

    void set(List<Series> series, boolean bars, double limit, String unit, long from, long to) {
        this.series=series; this.bars=bars; this.limit=limit; this.unit=unit; this.from=from; this.to=to;
        this.band=null; this.overlay=null; this.dayMode=false; sel=-1; selOverlay=false;
        scale(); invalidate();
    }

    void setDayMode(boolean dayMode) { this.dayMode=dayMode; invalidate(); }
    void setRangeBand(RangeBand band) { this.band=band; scale(); invalidate(); }
    void setOverlay(Series overlay) { this.overlay=overlay; sel=-1; selOverlay=false; scale(); invalidate(); }

    private boolean primaryEmpty() { return series.isEmpty() || series.get(0).x.length==0; }
    private boolean empty() { return primaryEmpty() && (overlay==null || overlay.x.length==0); }
    private boolean hasLegend() { return series.size()>1 || overlay!=null; }

    private void scale() {
        double lo=Double.MAX_VALUE, hi=-Double.MAX_VALUE;
        for (Series s : series) for (double v : s.y) { lo=Math.min(lo,v); hi=Math.max(hi,v); }
        if (band!=null) {
            for (double v : band.min) lo=Math.min(lo,v);
            for (double v : band.max) hi=Math.max(hi,v);
        }
        if (overlay!=null) for (double v : overlay.y) { lo=Math.min(lo,v); hi=Math.max(hi,v); }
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
    private float top() { return (hasLegend()?28:12)*d; }
    private float bottom() { return getHeight()-26*d; }
    private float px(long t) { return to<=from ? left() : left()+(float)(t-from)/(to-from)*(right()-left()); }
    private float py(double v) { return bottom()-(float)((v-yMin)/(yMax-yMin))*(bottom()-top()); }

    @Override protected void onDraw(Canvas c) {
        float l=left(), r=right(), t=top(), b=bottom();
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(GRID); label.setColor(MUTED);
        label.setTextAlign(Paint.Align.RIGHT);
        for (double v=yMin; v<=yMax+step/2; v+=step) {
            float y=py(v); c.drawLine(l,y,r,y,paint); c.drawText(Logic.number(v),l-6*d,y+4*d,label);
        }
        for (int i=0; i<=3; i++) {
            long tt=to<=from ? from : Math.min(from+(to-from)*i/3, to-1);
            String tickText;
            if (dayMode) {
                tickText = (i==3 && to-from==86400000L) ? "24:00" : TIME.format(Instant.ofEpochMilli(tt).atZone(zone));
            } else {
                tickText = DAY.format(Instant.ofEpochMilli(tt).atZone(zone));
            }
            label.setTextAlign(i==0?Paint.Align.LEFT:i==3?Paint.Align.RIGHT:Paint.Align.CENTER);
            c.drawText(tickText,i==0?l:i==3?r:l+(r-l)*i/3,getHeight()-8*d,label);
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
        if (band!=null && band.x.length>0) drawBand(c,band);
        for (Series s : series) { if (bars) drawBars(c,s); else drawLine(c,s); }
        if (overlay!=null && overlay.x.length>0) drawOverlay(c,overlay);
        if (hasLegend()) drawLegend(c);
        if (sel>=0) drawSelection(c);
    }

    private void drawBand(Canvas c, RangeBand rb) {
        int rgb=rb.color & 0x00ffffff;
        if (rb.x.length>=2) {
            Path p=new Path();
            p.moveTo(px(rb.x[0]),py(rb.max[0]));
            for (int i=1; i<rb.x.length; i++) p.lineTo(px(rb.x[i]),py(rb.max[i]));
            for (int i=rb.x.length-1; i>=0; i--) p.lineTo(px(rb.x[i]),py(rb.min[i]));
            p.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((45<<24)|rgb);
            c.drawPath(p,paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2*d);
        paint.setColor((90<<24)|rgb);
        for (int i=0; i<rb.x.length; i++) {
            if (rb.max[i]<=rb.min[i]) continue;
            float x=px(rb.x[i]);
            c.drawLine(x,py(rb.min[i]),x,py(rb.max[i]),paint);
        }
    }

    private void drawBars(Canvas c, Series s) {
        float days=Math.max(1,(to-from)/86400000f), slot=(right()-left())/days, w=Math.min(24*d,Math.max(3*d,slot*0.7f));
        paint.setStyle(Paint.Style.FILL);
        for (int i=0; i<s.x.length; i++) {
            float x=px(s.x[i]); paint.setColor(i==sel&&!selOverlay?INK:s.color);
            c.drawRoundRect(new RectF(x-w/2,py(s.y[i]),x+w/2,py(0)),2*d,2*d,paint);
        }
    }

    private void drawLine(Canvas c, Series s) {
        paint.setColor(s.color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f*d); paint.setStrokeJoin(Paint.Join.ROUND);
        Path p=new Path();
        for (int i=0; i<s.x.length; i++) { if (i==0) p.moveTo(px(s.x[i]),py(s.y[i])); else p.lineTo(px(s.x[i]),py(s.y[i])); }
        if (s.x.length>1) c.drawPath(p,paint);
        if (s.x.length<=45) {
            paint.setStyle(Paint.Style.FILL);
            float rad=3.5f*d;
            for (int i=0; i<s.x.length; i++) c.drawCircle(px(s.x[i]),py(s.y[i]),rad,paint);
        }
    }

    private void drawOverlay(Canvas c, Series ov) {
        for (int i=0; i<ov.x.length; i++) {
            float x=px(ov.x[i]), y=py(ov.y[i]);
            paint.setStyle(Paint.Style.FILL); paint.setColor(ov.color);
            c.drawCircle(x,y,4.5f*d,paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f*d); paint.setColor(Color.WHITE);
            c.drawCircle(x,y,4.5f*d,paint);
        }
    }

    private void drawLegend(Canvas c) {
        float x=left(); label.setTextAlign(Paint.Align.LEFT); paint.setStyle(Paint.Style.FILL);
        for (Series s : series) {
            paint.setColor(s.color); c.drawCircle(x+5*d,12*d,4.5f*d,paint);
            label.setColor(INK); c.drawText(s.name,x+14*d,16*d,label); x+=20*d+label.measureText(s.name);
        }
        if (overlay!=null) {
            paint.setColor(overlay.color); c.drawCircle(x+5*d,12*d,4.5f*d,paint);
            label.setColor(INK); c.drawText(overlay.name,x+14*d,16*d,label);
        }
    }

    private void drawSelection(Canvas c) {
        if (selOverlay) {
            if (overlay==null || sel<0 || sel>=overlay.x.length) return;
            float x=px(overlay.x[sel]), y=py(overlay.y[sel]);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(MUTED);
            c.drawLine(x,top(),x,bottom(),paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); c.drawCircle(x,y,6*d,paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f*d); paint.setColor(overlay.color); c.drawCircle(x,y,6*d,paint);
            List<String> lines=new ArrayList<>();
            DateTimeFormatter fmt=dayMode?TIME:DAY_TIME;
            lines.add(fmt.format(Instant.ofEpochMilli(overlay.x[sel]).atZone(zone)));
            lines.add(overlay.name+" "+Logic.number(overlay.y[sel])+(unit.isEmpty()?"":" "+unit));
            drawTooltip(c,x,lines);
            return;
        }
        if (primaryEmpty() || sel<0 || sel>=series.get(0).x.length) return;
        float x=px(series.get(0).x[sel]);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(MUTED);
        c.drawLine(x,top(),x,bottom(),paint);
        List<String> lines=new ArrayList<>();
        long t=series.get(0).x[sel];
        DateTimeFormatter fmt = (bars || band!=null) ? DAY : (dayMode ? TIME : DAY_TIME);
        lines.add(fmt.format(Instant.ofEpochMilli(t).atZone(zone)));
        for (Series s : series) {
            lines.add((series.size()>1||bars?s.name+" ":"")+Logic.number(s.y[sel])+(unit.isEmpty()?"":" "+unit));
            if (!bars) { paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); c.drawCircle(x,py(s.y[sel]),6*d,paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f*d); paint.setColor(s.color); c.drawCircle(x,py(s.y[sel]),6*d,paint); }
        }
        if (band!=null && sel<band.x.length) {
            lines.add("Range "+Logic.range(band.min[sel],band.max[sel])+(unit.isEmpty()?"":" "+unit));
        }
        drawTooltip(c,x,lines);
    }

    private void drawTooltip(Canvas c, float x, List<String> lines) {
        float w=0; for (String s : lines) w=Math.max(w,label.measureText(s)); w+=16*d;
        float h=(lines.size()*16+8)*d, bx=Math.max(left(),Math.min(x-w/2,right()-w)), by=top()+2*d;
        paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); c.drawRoundRect(new RectF(bx,by,bx+w,by+h),8*d,8*d,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d); paint.setColor(GRID); c.drawRoundRect(new RectF(bx,by,bx+w,by+h),8*d,8*d,paint);
        label.setColor(INK); label.setTextAlign(Paint.Align.LEFT);
        for (int i=0; i<lines.size(); i++) c.drawText(lines.get(i),bx+8*d,by+(16*i+16)*d,label);
    }

    private void pick(float x, float y) {
        boolean hasP=!primaryEmpty();
        boolean hasO=overlay!=null && overlay.x.length>0;
        if (!hasP && !hasO) return;
        int pBest=-1; float pDistX=Float.MAX_VALUE, pDist2=Float.MAX_VALUE;
        if (hasP) {
            Series ps=series.get(0);
            for (int i=0; i<ps.x.length; i++) {
                float dx=Math.abs(px(ps.x[i])-x);
                if (dx<pDistX) {
                    pDistX=dx; pBest=i;
                    float dy=py(ps.y[i])-y;
                    pDist2=dx*dx+dy*dy;
                }
            }
        }
        int oBest=-1; float oDistX=Float.MAX_VALUE, oDist2=Float.MAX_VALUE;
        if (hasO) {
            for (int i=0; i<overlay.x.length; i++) {
                float dx=Math.abs(px(overlay.x[i])-x);
                float dy=py(overlay.y[i])-y;
                float d2=dx*dx+dy*dy;
                if (dx<oDistX || (dx==oDistX && d2<oDist2)) {
                    oDistX=dx; oDist2=d2; oBest=i;
                }
            }
        }
        if (hasO && (!hasP || oDistX<pDistX-12*d || (Math.abs(oDistX-pDistX)<=12*d && oDist2<pDist2))) {
            sel=oBest; selOverlay=true;
        } else {
            sel=pBest; selOverlay=false;
        }
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: downX=e.getX(); downY=e.getY(); pick(e.getX(),e.getY()); return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX()-downX)>Math.abs(e.getY()-downY)) getParent().requestDisallowInterceptTouchEvent(true);
                pick(e.getX(),e.getY()); return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false); return true;
            default: return super.onTouchEvent(e);
        }
    }
}
