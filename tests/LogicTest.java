package org.cardioledger;
import java.time.*;
public class LogicTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        check(Math.abs(8*Logic.ML_PER_OZ-236.5882365)<1e-6);
        ZoneId z=ZoneId.of("America/New_York");
        check(Logic.start(LocalDate.of(2026,3,9),z)-Logic.start(LocalDate.of(2026,3,8),z)==23*3600000L);
        check(Logic.start(LocalDate.of(2026,11,2),z)-Logic.start(LocalDate.of(2026,11,1),z)==25*3600000L);
        check(Logic.positive(" 12.5 ")==12.5);check(Logic.nonnegative("0")==0);
        for(String s:new String[]{"NaN","Infinity","-1","0",""}){try{Logic.positive(s);throw new AssertionError(s);}catch(IllegalArgumentException expected){}}
        check(Logic.csv("a,\"b").equals("\"a,\"\"b\""));check(Logic.safeCsv("=1+1").equals("\"'=1+1\""));
        check(Logic.number(250).equals("250")); System.out.println("Logic tests passed");
    }
}
