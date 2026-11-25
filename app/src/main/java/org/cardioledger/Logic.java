package org.cardioledger;

import java.time.*;
import java.util.*;

final class Logic {
    static final double ML_PER_OZ = 29.5735295625;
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
