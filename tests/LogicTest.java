package org.cardioledger;
import java.time.*;
public class LogicTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    static byte[] b(int... v){byte[] r=new byte[v.length];for(int i=0;i<v.length;i++)r[i]=(byte)v[i];return r;}
    public static void main(String[] args){
        check(Math.abs(8*Logic.ML_PER_OZ-236.5882365)<1e-6);
        ZoneId z=ZoneId.of("America/New_York");
        check(Logic.start(LocalDate.of(2026,3,9),z)-Logic.start(LocalDate.of(2026,3,8),z)==23*3600000L);
        check(Logic.start(LocalDate.of(2026,11,2),z)-Logic.start(LocalDate.of(2026,11,1),z)==25*3600000L);
        check(Logic.positive(" 12.5 ")==12.5);check(Logic.nonnegative("0")==0);
        for(String s:new String[]{"NaN","Infinity","-1","0",""}){try{Logic.positive(s);throw new AssertionError(s);}catch(IllegalArgumentException expected){}}
        check(Logic.csv("a,\"b").equals("\"a,\"\"b\""));check(Logic.safeCsv("=1+1").equals("\"'=1+1\""));
        check(Logic.number(250).equals("250"));
        check(Logic.csvValue("meal",0).isEmpty() && Logic.csvValue("meal",2).equals("Medium"));
        check(Logic.csvValue("activity",0).isEmpty() && Logic.csvValue("activity",25).equals("25.0"));
        check(Logic.csvValue("sodium",0).equals("0.0"));
        check(Logic.journalValue("meal",3).equals("High carbs"));
        check(Logic.journalValue("activity",25).equals("25 min"));
        LocalDate journalDay=LocalDate.of(2026,12,21);
        long breakfast=Logic.timestamp(journalDay,LocalTime.of(6,0),z);
        long due=Logic.timestamp(journalDay,LocalTime.of(8,0),z);
        check(Logic.mealReminderDue(breakfast)==due);
        check(Logic.scheduleMealReminder(breakfast,breakfast,z));
        check(!Logic.scheduleMealReminder(breakfast-1,breakfast,z)); // due just before daytime
        check(!Logic.scheduleMealReminder(breakfast,due,z)); // a backdated meal already due
        check(!Logic.scheduleMealReminder(breakfast,breakfast,ZoneOffset.ofHours(13))); // due overnight after travel
        check(!Logic.scheduleMealReminder(Logic.timestamp(journalDay,LocalTime.of(19,0),z),breakfast,z));
        check(Logic.scheduleMealReminder(Logic.timestamp(journalDay,LocalTime.of(18,59),z),breakfast,z));
        check(!Logic.deliverMealReminder(breakfast,due-1,z));
        check(Logic.deliverMealReminder(breakfast,due,z));
        check(Logic.deliverMealReminder(breakfast,due+3599999,z));
        check(!Logic.deliverMealReminder(breakfast,due+3600000,z));
        long dinner=Logic.timestamp(journalDay,LocalTime.of(18,59),z);
        check(!Logic.deliverMealReminder(dinner,Logic.mealReminderDue(dinner)+60000,z)); // OS delayed past cutoff
        long springMeal=Logic.timestamp(LocalDate.of(2026,3,8),LocalTime.of(1,30),z);
        check(Instant.ofEpochMilli(Logic.mealReminderDue(springMeal)).atZone(z).toLocalTime().equals(LocalTime.of(4,30)));
        // Glucose Measurement: kg/L, 110e-5 kg/L = 110 mg/dL, 2026-03-09 07:30:15, seq 5
        Logic.Glucose g=Logic.glucose(b(0x02,5,0,0xEA,7,3,9,7,0x1E,0x0F,0x6E,0xB0,0x11),z);
        check(g.seq==5 && g.mgdl==110.0 && g.time==Logic.timestamp(LocalDate.of(2026,3,9),LocalTime.of(7,30,15),z));
        // time offset -60 min
        check(Logic.glucose(b(0x03,5,0,0xEA,7,3,9,7,0x1E,0x0F,0xC4,0xFF,0x6E,0xB0,0x11),z).time==g.time-3600000L);
        // mol/L: 0.0061 mol/L = 6.1 mmol/L = 109.9 mg/dL
        check(Logic.glucose(b(0x06,6,0,0xEA,7,3,9,7,0x1E,0x0F,0x3D,0xC0,0x11),z).mgdl==109.9);
        for(int[] bad:new int[][]{
            {0x02,5,0,0xEA,7,3,9,7,0x1E,0x0F,0xFF,0x07,0x11},      // NaN
            {0x02,5,0,0xEA,7,13,9,7,0x1E,0x0F,0x6E,0xB0,0x11},     // month 13
            {0x00,5,0,0xEA,7,3,9,7,0x1E,0x0F},                     // no value
            {0x02,5,0,0xEA,7,3,9,7,0x1E}}){                        // truncated
            try{Logic.glucose(b(bad),z);throw new AssertionError("accepted bad record");}catch(IllegalArgumentException expected){}
        }
        long now=g.time+1000;
        check(Logic.plausible(g,now)&&!Logic.plausible(g,g.time-120000)&&!Logic.plausible(new Logic.Glucose(1,0,100,1,1),now));
        check(g.type==1 && g.location==1 && !g.control());
        // synthetic records with time offset and status flags: control solution (type 10 / location 4) vs normal reading
        Logic.Glucose ctl=Logic.glucose(b(0x0b,10,0,0xEA,7,1,15,10,0,0,0x10,0xFF,0xB4,0xB0,0x4A,0,0),z);
        check(ctl.mgdl==180.0 && ctl.control());
        Logic.Glucose normal=Logic.glucose(b(0x1b,11,0,0xEA,7,1,15,10,5,0,0x10,0xFF,0x78,0xB0,0x11,0,0),z);
        check(normal.mgdl==120.0 && !normal.control());
        // context: fasting, self-tested, no health issues
        Logic.Context c=Logic.glucoseContext(b(0x06,7,0,3,0x51));
        check(c.seq==7 && c.text.equals("Fasting \u00b7 self-tested \u00b7 no health issues"));
        // context: 45 g carbs (SFLOAT 45e-3 kg), lunch, before meal
        c=Logic.glucoseContext(b(0x03,8,0,2,0x2D,0xD0,1));
        check(c.text.equals("Carbs (Lunch) 45 g \u00b7 Before meal"));
        check(Logic.glucoseContext(b(0x00,9,0)).text.isEmpty());
        try{Logic.glucoseContext(b(0x02,9,0));throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(Logic.glucoseTag("Meter reading #7 \u00b7 Fasting \u00b7 self-tested (meter clock)").equals("Fasting"));
        check(Logic.glucoseTag("Carbs (Lunch) 45 g \u00b7 Before meal").equals("Before meal"));
        check(Logic.glucoseTag("2 hrs Post-meal").equals("After meal"));
        check(Logic.glucoseTag("Meter reading #9 (meter clock)").equals("Untagged"));
        check(Math.abs(Logic.kgToLb(100)-220.46226218)<1e-8 && Math.abs(Logic.lbToKg(Logic.kgToLb(81.3))-81.3)<1e-9);
        // Health Connect conversions and helpers
        check(Math.abs(Logic.gramsToLb(Logic.lbToGrams(175.4))-175.4)<1e-9);
        check(Math.abs(Logic.gramsToLb(1000)-Logic.LB_PER_KG)<1e-9);
        check(Logic.mmolToMgdl(6.1)==109.9);
        check(Math.abs(Logic.mgdlToMmol(180.156)-10.0)<1e-9);
        check(Logic.mmolToMgdl(Logic.mgdlToMmol(123.4))==123.4);
        check(Math.abs(Logic.litersToMl(0.25)-250.0)<1e-9 && Math.abs(Logic.mlToLiters(500)-0.5)<1e-9);
        check(Math.abs(Logic.gramsToMg(1.5)-1500.0)<1e-9 && Math.abs(Logic.mgToGrams(2300)-2.3)<1e-9);
        check(Logic.plausibleTime(g.time,now) && !Logic.plausibleTime(0,now) && !Logic.plausibleTime(now+120000,now));
        check(Logic.sourceLabel("meter").equals("Meter"));
        check(Logic.sourceLabel("health_connect").equals("Health Connect"));
        check(Logic.sourceLabel("manual").equals("Manual"));
        check(Logic.sourceLabel(null).equals("Manual"));
        check(Logic.healthConnectNote("Fasting","Withings").equals("Fasting \u00b7 Health Connect (Withings)"));
        check(Logic.healthConnectNote("","Fitbit").equals("Health Connect (Fitbit)"));
        check(Logic.healthConnectNote("Resting","").equals("Resting \u00b7 Health Connect"));
        check(Logic.healthConnectNote("","").equals("Health Connect"));
        check(Logic.glucoseTag(Logic.healthConnectNote("Fasting · Breakfast","App")).equals("Fasting"));
        check(Logic.glucoseTag(Logic.healthConnectNote("Before meal","App")).equals("Before meal"));
        check(Logic.glucoseTag(Logic.healthConnectNote("After meal","App")).equals("After meal"));
        check(Logic.glucoseTag(Logic.healthConnectNote("Casual","App")).equals("Casual"));
        long[] b0=Logic.intervalBounds(100_000L,0,200_000L);
        check(b0[0]==99_000L && b0[1]==100_000L);
        long[] b1=Logic.intervalBounds(100_000L,0,90_000L);
        check(b1[0]==89_000L && b1[1]==90_000L);
        long[] b2=Logic.intervalBounds(100_000L,2,300_000L);
        check(b2[0]==100_000L && b2[1]==220_000L);
        long[] b3=Logic.intervalBounds(100_000L,2,150_000L);
        check(b3[0]==-20_000L && b3[1]==100_000L);
        long[] b4=Logic.intervalBounds(200_000L,2,150_000L);
        check(b4[0]==30_000L && b4[1]==150_000L);
        // Summary, daily ranges, and Health Connect collapsing
        check(Logic.summarize(java.util.Collections.emptyList())==null);
        long tDay1a=Logic.timestamp(LocalDate.of(2026,12,25),LocalTime.of(9,0),z);
        long tDay1b=Logic.timestamp(LocalDate.of(2026,12,25),LocalTime.of(15,0),z);
        long tDay2=Logic.timestamp(LocalDate.of(2026,12,26),LocalTime.of(8,0),z);
        java.util.List<Logic.Point> pts=java.util.Arrays.asList(
            new Logic.Point(tDay2,98.0),
            new Logic.Point(tDay1b,96.0),
            new Logic.Point(tDay1a,94.0)
        );
        Logic.Summary sm=Logic.summarize(pts);
        check(sm!=null && sm.count==3 && Math.abs(sm.avg-96.0)<1e-9 && sm.min==94.0 && sm.max==98.0 && sm.latestTime==tDay2 && sm.latestValue==98.0);
        java.util.List<Logic.DailyRange> drs=Logic.dailyRanges(pts,z);
        check(drs.size()==2);
        check(drs.get(0).day.equals(LocalDate.of(2026,12,25)) && drs.get(0).count==2 && drs.get(0).avg==95.0 && drs.get(0).min==94.0 && drs.get(0).max==96.0);
        check(drs.get(1).day.equals(LocalDate.of(2026,12,26)) && drs.get(1).count==1 && drs.get(1).avg==98.0 && drs.get(1).min==98.0 && drs.get(1).max==98.0);
        check(Logic.dailyRanges(java.util.Collections.emptyList(),z).isEmpty());
        check(!Logic.collapseHealthConnect("pulse",1) && Logic.collapseHealthConnect("pulse",2));
        check(!Logic.collapseHealthConnect("spo2",1) && Logic.collapseHealthConnect("spo2",2));
        check(!Logic.collapseHealthConnect("weight",3) && Logic.collapseHealthConnect("weight",4));
        check(!Logic.collapseHealthConnect("bp",3) && Logic.collapseHealthConnect("bp",4));
        System.out.println("Logic tests passed");
    }
}
