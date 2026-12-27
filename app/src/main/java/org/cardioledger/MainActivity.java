package org.cardioledger;

import android.app.*;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.companion.CompanionDeviceManager;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int EXPORT=10, INK=0xff14262f, MUTED=0xff566b76, BG=0xfff3f6f8, PRIMARY=0xff12404f, ACCENT=0xffe8475f, TONE=0xffe4eef2, TEAL=0xff1b7f95;
    private static final String[] KINDS={"weight","bp","pulse","fluid","glucose","sodium","spo2","urine","symptoms"};
    private static final String[] LABELS={"Weight (lb)","Blood pressure (mmHg)","Pulse (bpm)","Fluid (mL)","Glucose (mg/dL)","Sodium (mg)","Oxygen saturation (%)","Urine output (mL)","Symptoms"};
    private final ZoneId zone=ZoneId.systemDefault();
    private Store store; private android.content.SharedPreferences prefs; private LinearLayout root,body; private LocalDate day=LocalDate.now(); private String page="Today";
    @Override public void onCreate(Bundle b){super.onCreate(b);store=new Store(this);prefs=getSharedPreferences("settings",MODE_PRIVATE); if(b!=null){day=LocalDate.parse(b.getString("day",day.toString()));page=b.getString("page","Today");}if(MealReminder.enabled(this))MealReminder.reschedule(this,store);prefs.registerOnSharedPreferenceChangeListener(meterUpdate);render();}
    @Override protected void onResume(){super.onResume();
        if(!HealthConnectSync.supported(this))return;
        if(page.equals("Settings"))render();
        if(prefs.getBoolean(HealthConnectSync.HC_READ,false)&&System.currentTimeMillis()-lastAutoHcSync>=60_000L){
            lastAutoHcSync=System.currentTimeMillis();
            syncHealthConnect(false);
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("day",day.toString());b.putString("page",page);}
    @Override protected void onDestroy(){prefs.unregisterOnSharedPreferenceChangeListener(meterUpdate);if(meter!=null)meter.close();store.close();super.onDestroy();}
    int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
    void title(LinearLayout l,String s){TextView t=text(s,18,INK);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(2),0,dp(8));l.addView(t);}
    void line(LinearLayout l,String s){l.addView(text(s,15,MUTED));}
    Button button(String s,Runnable f){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(PRIMARY);b.setStateListAnimator(null);b.setBackground(ripple(TONE,dp(12)));b.setMinHeight(dp(46));b.setMinimumHeight(dp(46));b.setOnClickListener(v->f.run());return b;}
    void addButton(LinearLayout l,String s,Runnable f){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(6);l.addView(button(s,f),p);}
    void split(LinearLayout l,String a,Runnable x,String b,Runnable y){LinearLayout r=row();LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.rightMargin=dp(3);LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.leftMargin=dp(3);r.addView(button(a,x),p);r.addView(button(b,y),q);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=dp(6);l.addView(r,rp);}
    LinearLayout card(){LinearLayout l=column();android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(Color.WHITE);g.setCornerRadius(dp(16));g.setStroke(dp(1),0xffe0e8ec);l.setBackground(g);l.setPadding(dp(16),dp(14),dp(16),dp(14));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);body.addView(l,p);return l;}
    long start(LocalDate d){return Logic.start(d,zone);}
    List<Store.Entry> entries(LocalDate d,String k){return store.entries(start(d),start(d.plusDays(1)),k);}
    boolean kg(){return Charts.kg(prefs);}
    String weightUnit(){return kg()?"kg":"lb";}
    double wDisp(double lb){return kg()?Logic.lbToKg(lb):lb;}
    List<Store.Entry> allEntries(LocalDate d,String k){return store.allEntries(start(d),start(d.plusDays(1)),k);}
    /** First non-test weight logged on a day, in pounds, or null. */
    Double dailyWeight(LocalDate d){List<Store.Entry> es=entries(d,"weight");return es.isEmpty()?null:es.get(es.size()-1).a;}
    String label(String k){if(k.equals("weight"))return "Weight ("+weightUnit()+")";for(int i=0;i<KINDS.length;i++)if(KINDS[i].equals(k))return LABELS[i];return Logic.shortName(k);}
    String num(double x){return Logic.number(x);}
    String clock(long t){return Instant.ofEpochMilli(t).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"));}
    String value(Store.Entry e){if(e.kind.equals("symptoms"))return e.note;return num(e.kind.equals("weight")?wDisp(e.a):e.a)+(e.b==null?"":" / "+num(e.b));}
    void dayBar(){LinearLayout l=card();title(l,day.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")));split(l,"Previous day",()->{day=day.minusDays(1);render();},"Next day",()->{if(day.isBefore(LocalDate.now(zone)))day=day.plusDays(1);render();});addButton(l,"Choose date",()->new DatePickerDialog(this,(v,y,m,d)->{LocalDate chosen=LocalDate.of(y,m+1,d);if(!chosen.isAfter(LocalDate.now(zone))){day=chosen;render();}},day.getYear(),day.getMonthValue()-1,day.getDayOfMonth()).show());}
    double sum(String k,LocalDate d){double s=0;for(Store.Entry e:entries(d,k))s+=e.a;return s;}
    void medication(){LinearLayout l=card();title(l,"Medication schedule");if(day.equals(LocalDate.now(zone))){List<Store.Dose> ds=store.doses(day.toString());Map<Long,Store.Dose> map=new HashMap<>();for(Store.Dose d:ds)map.put(d.medId,d);for(Store.Med m:store.meds()){Store.Dose d=map.remove(m.id);line(l,m.time+" · "+m.name+" · "+m.dose+(d==null?"\nNot recorded":"\n"+d.status+" at "+clock(d.recorded)));if(d==null)addButton(l,"Record dose",()->markDose(m));else addButton(l,"Correct record",()->doseOptions(d));}for(Store.Dose d:map.values())showDose(l,d);addButton(l,"Manage schedule",()->{page="Settings";render();});}else{line(l,"Historical recorded doses only; current prescriptions are not projected backwards.");for(Store.Dose d:store.doses(day.toString()))showDose(l,d);}}
    void showDose(LinearLayout l,Store.Dose d){line(l,d.scheduled+" · "+d.name+" · "+d.dose+" · "+d.status+" at "+clock(d.recorded));addButton(l,"Correct record",()->doseOptions(d));}
    void doseOptions(Store.Dose d){new AlertDialog.Builder(this).setTitle("Remove incorrect dose record?").setMessage("This does not change your prescription.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(x,y)->{store.clearDose(d.id);render();}).show();}
    void markDose(Store.Med m){new AlertDialog.Builder(this).setTitle(m.name+" · "+m.dose).setItems(new String[]{"Taken now","Taken at another time today","Not taken (record only)"},(d,w)->{if(w==1){LocalTime t=LocalTime.now(zone);new TimePickerDialog(this,(v,h,min)->{long at=Logic.timestamp(day,LocalTime.of(h,min),zone);if(at>System.currentTimeMillis()){toast("Time cannot be in the future");return;}store.mark(m,day.toString(),"Taken",at);render();},t.getHour(),t.getMinute(),true).show();}else{store.mark(m,day.toString(),w==0?"Taken":"Not taken",System.currentTimeMillis());render();}}).show();}
    EditText field(LinearLayout l,String hint,String initial,boolean numeric){EditText e=new EditText(this);e.setHint(hint);e.setText(initial);e.setInputType(numeric?InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_MULTI_LINE);l.addView(e);return e;}
    LinearLayout dialogBody(){LinearLayout l=column();l.setPadding(dp(20),dp(8),dp(20),dp(8));return l;}
    String input(EditText e){return e.getText().toString().trim();}
    void editEntry(String k,Store.Entry old,Double preset){LinearLayout l=dialogBody();boolean symptoms=k.equals("symptoms"),bp=k.equals("bp"),liquid=k.equals("fluid")||k.equals("urine");
        LocalTime now=LocalTime.now(zone);LocalTime defaultTime=old==null?now:Instant.ofEpochMilli(old.time).atZone(zone).toLocalTime();final long[] time={old==null?Math.min(System.currentTimeMillis(),Logic.timestamp(day,now,zone)):old.time};
        TextView timeLabel=text("Measured: "+clock(time[0]),15,INK);l.addView(timeLabel);addButton(l,"Change time",()->new TimePickerDialog(this,(v,h,m)->{time[0]=Logic.timestamp(day,LocalTime.of(h,m),zone);timeLabel.setText("Measured: "+clock(time[0]));},defaultTime.getHour(),defaultTime.getMinute(),true).show());
        EditText a=symptoms?null:field(l,bp?"Systolic (mmHg)":label(k),old!=null?num(k.equals("weight")?wDisp(old.a):old.a):preset==null?"":num(preset),true);
        EditText b=bp?field(l,"Diastolic (mmHg)",old!=null&&old.b!=null?num(old.b):"",true):null;
        Spinner units=new Spinner(this);if(liquid){units.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"mL","US fl oz"}));l.addView(units);}
        if(symptoms)line(l,"Describe breathlessness, swelling, dizziness, fatigue, trouble lying flat, or other changes. Record absence of symptoms if desired.");
        EditText note=field(l,symptoms?"Symptoms / severity":k.equals("glucose")?"Context (fasting, before/after meal, etc.)":"Context / note (optional)",old==null?"":old.note,false);CheckBox excl=new CheckBox(this);excl.setText("Test reading: leave out of charts, summaries and reports");excl.setChecked(old!=null&&old.excluded);l.addView(excl);
        ScrollView scroll=new ScrollView(this);scroll.addView(l);AlertDialog d=new AlertDialog.Builder(this).setTitle(label(k)).setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{if(time[0]>System.currentTimeMillis())throw new IllegalArgumentException("Measurement cannot be in the future");double val=symptoms?0:(k.equals("sodium")||k.equals("urine")?Logic.nonnegative(input(a)):Logic.positive(input(a)));Double second=bp?Logic.positive(input(b)):null;if(liquid&&units.getSelectedItemPosition()==1)val*=Logic.ML_PER_OZ;if(k.equals("weight")&&kg())val=Logic.kgToLb(val);if(!Double.isFinite(val))throw new IllegalArgumentException("Invalid amount");if(k.equals("spo2")&&val>100)throw new IllegalArgumentException("Oxygen saturation cannot exceed 100%");if(symptoms&&input(note).isEmpty())throw new IllegalArgumentException("Enter a symptom note");long savedId=store.save(old==null?0:old.id,time[0],k,val,second,input(note),excl.isChecked());if(old==null||"manual".equals(old.source)){if(excl.isChecked()){if(old!=null)HealthConnectSync.deleteManual(this,prefs,k,savedId);}else HealthConnectSync.writeEntry(this,prefs,savedId,time[0],k,val,second,input(note));}d.dismiss();render();}catch(IllegalArgumentException ex){toast("Check entry: "+ex.getMessage());}}));d.show();}
    private void editJournal(String kind, Store.Entry old) {
        boolean meal=kind.equals("meal");
        LinearLayout l=dialogBody();
        long now=System.currentTimeMillis();
        LocalTime localNow=Instant.ofEpochMilli(now).atZone(zone).toLocalTime();
        long[] time={old!=null?old.time:day.equals(LocalDate.now(zone))?now:Logic.timestamp(day,localNow,zone)};
        TextView timeLabel=text("Time: "+clock(time[0]),15,INK);
        l.addView(timeLabel);
        addButton(l,"Change time",()->{
            LocalTime current=Instant.ofEpochMilli(time[0]).atZone(zone).toLocalTime();
            new TimePickerDialog(this,(v,h,m)->{
                time[0]=Logic.timestamp(day,LocalTime.of(h,m),zone);
                timeLabel.setText("Time: "+clock(time[0]));
            },current.getHour(),current.getMinute(),true).show();
        });
        Spinner carbs;
        EditText duration;
        if (meal) {
            line(l,"Carb level (optional)");
            carbs=new Spinner(this);
            carbs.setContentDescription("Carb level");
            carbs.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Logic.CARB_LEVELS));
            carbs.setSelection(old==null?0:(int)old.a);
            l.addView(carbs);
            duration=null;
        } else {
            carbs=null;
            duration=field(l,"Duration (minutes, optional)",old==null||old.a==0?"":Double.toString(old.a),true);
        }
        EditText note=field(l,meal?"Meal note (optional)":"Activity (e.g. walk)",old==null?"":old.note,false);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(l);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(label(kind)).setView(scroll)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(x->dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String description=input(note);
            try {
                if(time[0]>System.currentTimeMillis())throw new IllegalArgumentException("Time cannot be in the future");
                if(!meal&&description.isEmpty())throw new IllegalArgumentException("Enter an activity");
                double amount=meal?carbs.getSelectedItemPosition():input(duration).isEmpty()?0:Logic.positive(input(duration));
                long id=store.save(old==null?0:old.id,time[0],kind,amount,null,description,false);
                if(meal&&(old==null||old.time!=time[0]))MealReminder.update(this,id,time[0]);
                if(!meal&&(old==null||"manual".equals(old.source)))HealthConnectSync.writeEntry(this,prefs,id,time[0],kind,amount,null,description);
                dialog.dismiss();
                render();
            }catch(IllegalArgumentException e){toast("Check entry: "+e.getMessage());}
        }));
        dialog.show();
    }
    private boolean isJournal(Store.Entry e){return e.kind.equals("meal")||e.kind.equals("activity");}
    private void showEntry(LinearLayout l, Store.Entry e) {
        boolean journal=isJournal(e);
        String src="manual".equals(e.source)?"":" · "+Logic.sourceLabel(e.source);
        line(l,clock(e.time)+" · "+label(e.kind)+" · "+(journal?Logic.journalValue(e.kind,e.a):value(e))+src
                +(e.excluded?" (test: left out of charts and reports)":"")
                +(e.note.isEmpty()||e.kind.equals("symptoms")?"":"\n"+e.note));
        split(l,"Edit",()->{if(journal)editJournal(e.kind,e);else editEntry(e.kind,e,null);},
                "Delete",()->new AlertDialog.Builder(this).setTitle("Delete this entry?")
                        .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                            store.delete(e.id);
                            if("manual".equals(e.source))HealthConnectSync.deleteManual(this,prefs,e.kind,e.id);
                            if(e.kind.equals("meal"))MealReminder.cancel(this,e.id);
                            render();
                        }).show());
    }
    void history(){dayBar();LinearLayout l=card();title(l,"Journal entries");
        List<Store.Entry> es=allEntries(day,null);
        if(es.isEmpty()){line(l,"No entries for this date.");medication();return;}
        Map<String,List<Store.Entry>> hcByKind=new LinkedHashMap<>();
        for(Store.Entry e:es)if("health_connect".equals(e.source))hcByKind.computeIfAbsent(e.kind,k->new ArrayList<>()).add(e);
        Set<String> collapsedKinds=new HashSet<>();
        for(Map.Entry<String,List<Store.Entry>> en:hcByKind.entrySet())if(Logic.collapseHealthConnect(en.getKey(),en.getValue().size()))collapsedKinds.add(en.getKey());
        for(Store.Entry e:es){
            if("health_connect".equals(e.source)&&collapsedKinds.contains(e.kind))continue;
            showEntry(l,e);
        }
        for(String k:collapsedKinds){
            List<Store.Entry> group=new ArrayList<>(hcByKind.get(k));
            Collections.reverse(group); // ascending for stats/display
            List<Store.Entry> real=new ArrayList<>();
            for(Store.Entry e:group)if(!e.excluded)real.add(e);
            String u=Charts.unit(prefs,k);
            String summaryText;
            if(real.isEmpty())summaryText=group.size()+" test readings (left out of charts and reports)";
            else summaryText=hcSummaryText(k,real,u);
            line(l,label(k)+" · Health Connect ("+group.size()+" readings)\n"+summaryText);
            addButton(l,"Inspect readings ("+group.size()+")",()->showDayHcReadingsDialog(k,group));
        }
        medication();}
    void addMed(){LinearLayout l=dialogBody();EditText n=field(l,"Medication name","",false),dose=field(l,"Prescribed dose (include units)","",false);final LocalTime[] time={LocalTime.of(8,0)};TextView t=text("Scheduled: 08:00",15,INK);l.addView(t);addButton(l,"Choose time",()->new TimePickerDialog(this,(v,h,m)->{time[0]=LocalTime.of(h,m);t.setText("Scheduled: "+time[0]);},time[0].getHour(),time[0].getMinute(),true).show());AlertDialog d=new AlertDialog.Builder(this).setTitle("Daily dose schedule").setView(l).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{if(input(n).isEmpty()||input(dose).isEmpty()){toast("Enter medication name and prescribed dose");return;}store.addMed(input(n),input(dose),time[0].toString());d.dismiss();render();}));d.show();}
    String stamp(long t){return Instant.ofEpochMilli(t).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
        if(req==ASSOCIATE_METER){finishMeterSetup(result);return;}
        if(req==REPORT){saveReport(result,data);return;}if(req!=EXPORT||result!=RESULT_OK||data==null||data.getData()==null)return;try(OutputStream out=getContentResolver().openOutputStream(data.getData());Writer w=new OutputStreamWriter(Objects.requireNonNull(out),StandardCharsets.UTF_8)){w.write("type,timestamp,local_day,value,secondary,note,source,medication,dose,scheduled,status,excluded\n");for(Store.Entry e:store.allEntries(Long.MIN_VALUE,Long.MAX_VALUE,null)){w.write(Logic.csv(e.kind)+","+Logic.csv(stamp(e.time))+","+Logic.csv(Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate().toString())+","+Logic.csvValue(e.kind,e.a)+","+(e.b==null?"":e.b)+","+Logic.safeCsv(e.note)+","+Logic.csv(e.source)+",,,,"+(e.excluded?"yes":"")+"\n");}for(Store.Dose d:store.doses(null)){w.write("medication,"+Logic.csv(stamp(d.recorded))+","+Logic.csv(d.day)+",,,,manual,"+Logic.safeCsv(d.name)+","+Logic.safeCsv(d.dose)+","+Logic.csv(d.scheduled)+","+Logic.csv(d.status)+",\n");}w.flush();toast("CSV exported");}catch(Exception e){toast("Export failed: "+e.getMessage());}}
    // ---- layout, charts, optional tracking ----
    boolean tracked(String k){return Charts.tracked(prefs,k);}
    android.graphics.drawable.Drawable ripple(int fill,int radius){android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(fill);g.setCornerRadius(radius);return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000),g,null);}
    private LinearLayout navBar;

    void render(){
        root=column();root.setBackgroundColor(PRIMARY);
        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(16),dp(6),dp(16),dp(14));
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_logo);logo.setContentDescription("CardioLedger");header.addView(logo,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout titles=column();titles.setPadding(dp(12),0,0,0);
        TextView h=text("CardioLedger",22,Color.WHITE);h.setTypeface(null,Typeface.BOLD);h.setPadding(0,0,0,0);titles.addView(h);
        TextView sub=text(page,13,0xffbfd3db);sub.setPadding(0,0,0,0);titles.addView(sub);header.addView(titles);root.addView(header);
        navBar=row();navBar.setBackgroundColor(Color.WHITE);
        for(String p:new String[]{"Today","History","Trends","Settings"}){boolean on=p.equals(page);LinearLayout tab=column();tab.setGravity(Gravity.CENTER_HORIZONTAL);
            View bar=new View(this);bar.setBackgroundColor(on?ACCENT:Color.TRANSPARENT);tab.addView(bar,new LinearLayout.LayoutParams(dp(28),dp(3)));
            TextView tx=text(p,13,on?PRIMARY:MUTED);tx.setPadding(0,dp(8),0,dp(8));tx.setGravity(Gravity.CENTER);if(on)tx.setTypeface(null,Typeface.BOLD);tab.addView(tx);
            tab.setOnClickListener(v->{page=p;if(p.equals("Today"))day=LocalDate.now(zone);render();});navBar.addView(tab,new LinearLayout.LayoutParams(0,-2,1));}
        ScrollView sc=new ScrollView(this);float r=dp(22);android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(BG);bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});sc.setBackground(bg);
        body=column();body.setPadding(dp(12),dp(16),dp(12),dp(20));sc.addView(body);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));root.addView(navBar);
        root.setOnApplyWindowInsetsListener((v,i)->{int a=0,t,c=0,b;if(Build.VERSION.SDK_INT>=30){android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());a=s.left;t=s.top;c=s.right;b=s.bottom;}else{t=i.getSystemWindowInsetTop();b=i.getSystemWindowInsetBottom();}
            v.setPadding(a,t,c,0);navBar.setPadding(0,dp(6),0,b+dp(4));return i;});
        setContentView(root);root.requestApplyInsets();
        switch(page){case "History": history();break;case "Trends": trends();break;case "Settings":settings();meterCard();healthConnectCard();reportCard();break;default:today();}
    }


    /** One metric on Today: manual/meter entries as rows; dense Health Connect / watch readings collapsed into avg, range & graph. */
    void metricBlock(LinearLayout l,String k){
        List<Store.Entry> es=allEntries(day,k);Collections.reverse(es);
        LinearLayout box=column();box.setBackground(ripple(BG,dp(12)));box.setPadding(dp(14),dp(8),dp(14),dp(10));
        LinearLayout head=row();head.setGravity(Gravity.CENTER_VERTICAL);TextView a=text(label(k),13,MUTED);a.setPadding(0,0,0,0);head.addView(a,new LinearLayout.LayoutParams(0,-2,1));
        TextView add=text("+ Add",14,ACCENT);add.setTypeface(null,Typeface.BOLD);add.setPadding(dp(12),dp(6),0,dp(6));head.addView(add);head.setOnClickListener(v->editEntry(k,null,null));box.addView(head);
        if(es.isEmpty())box.addView(text("Not logged",16,MUTED));
        List<Store.Entry> manual=new ArrayList<>(), hc=new ArrayList<>();
        for(Store.Entry e:es){if("health_connect".equals(e.source))hc.add(e);else manual.add(e);}
        if(!manual.isEmpty()&&!hc.isEmpty()){
            TextView ml=text("Manual",11,MUTED);ml.setTypeface(null,Typeface.BOLD);ml.setPadding(0,dp(2),0,0);box.addView(ml);
        }
        List<Store.Entry> manualReal=new ArrayList<>();
        for(Store.Entry e:manual){if(!e.excluded)manualReal.add(e);metricEntryRow(box,k,e,"");}
        if(manualReal.size()>1)box.addView(text(dayStats(k,manualReal),12,MUTED));
        if(!hc.isEmpty()){
            if(Logic.collapseHealthConnect(k,hc.size())){
                List<Store.Entry> hcReal=new ArrayList<>();
                for(Store.Entry e:hc)if(!e.excluded)hcReal.add(e);
                LinearLayout sub=column();
                android.graphics.drawable.GradientDrawable sg=new android.graphics.drawable.GradientDrawable();
                sg.setColor(Color.WHITE);sg.setCornerRadius(dp(10));sg.setStroke(dp(1),0xffe0e8ec);
                sub.setBackground(sg);sub.setPadding(dp(12),dp(8),dp(12),dp(10));
                LinearLayout sh=row();sh.setGravity(Gravity.CENTER_VERTICAL);
                TextView sl=text("Watch / Health Connect",12,MUTED);sl.setTypeface(null,Typeface.BOLD);sl.setPadding(0,0,0,0);
                sh.addView(sl,new LinearLayout.LayoutParams(0,-2,1));
                TextView viewAll=text("View all ("+hc.size()+")",12,TEAL);viewAll.setTypeface(null,Typeface.BOLD);viewAll.setPadding(dp(8),dp(2),0,dp(2));
                viewAll.setOnClickListener(v->showDayHcReadingsDialog(k,hc));
                sh.addView(viewAll);
                sub.addView(sh);
                if(hcReal.isEmpty()){
                    sub.addView(text(hc.size()+" test readings (left out of charts and reports)",13,MUTED));
                }else{
                    String u=Charts.unit(prefs,k);
                    TextView avgLine=text(hcSummaryText(k,hcReal,u),15,INK);avgLine.setTypeface(null,Typeface.BOLD);avgLine.setPadding(0,dp(4),0,dp(2));sub.addView(avgLine);
                    sub.addView(text(hcLatestText(k,hcReal),12,MUTED));
                    if(hcReal.size()>=2&&!k.equals("bp")){
                        ChartView cv=Charts.intraday(this,hcReal,zone,u,start(day),start(day.plusDays(1)));
                        cv.setContentDescription(label(k)+" Health Connect intraday graph. "+hcSummaryText(k,hcReal,u));
                        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,dp(120));cp.topMargin=dp(4);sub.addView(cv,cp);
                        TextView hint=text("Touch graph to inspect",11,MUTED);hint.setPadding(0,dp(2),0,0);sub.addView(hint);
                    }
                }
                LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=dp(6);box.addView(sub,sp);
            }else{
                for(Store.Entry e:hc)metricEntryRow(box,k,e,"  \u00b7  HC");
            }
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);l.addView(box,p);}
    private void metricEntryRow(LinearLayout box,String k,Store.Entry e,String suffix){
        String tag=k.equals("glucose")&&!Logic.glucoseTag(e.note).equals("Untagged")?"  \u00b7  "+Logic.glucoseTag(e.note):"";
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setOnClickListener(v->editEntry(k,e,null));
        TextView t=text(clock(e.time),13,MUTED);t.setPadding(0,dp(6),dp(14),dp(6));
        TextView val=text(value(e)+tag+suffix+(e.excluded?"  (test)":""),e.excluded?15:18,e.excluded?MUTED:INK);val.setPadding(0,dp(6),0,dp(6));
        if(e.excluded)val.setPaintFlags(val.getPaintFlags()|android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);else val.setTypeface(null,Typeface.BOLD);
        r.addView(t);r.addView(val);box.addView(r);
    }
    private String hcSummaryText(String k,List<Store.Entry> hcReal,String u){
        if(k.equals("bp")){
            double sa=0,sb=0;int nb=0;
            for(Store.Entry e:hcReal){sa+=e.a;if(e.b!=null){sb+=e.b;nb++;}}
            return "Avg "+num(sa/hcReal.size())+(nb>0?"/"+num(sb/nb):"")+(u.isEmpty()?"":" "+u);
        }
        List<Logic.Point> pts=new ArrayList<>(hcReal.size());
        for(Store.Entry e:hcReal)pts.add(new Logic.Point(e.time,k.equals("weight")?wDisp(e.a):e.a));
        Logic.Summary s=Logic.summarize(pts);
        return "Avg "+num(s.avg)+" \u00b7 Range "+Logic.range(s.min,s.max)+(u.isEmpty()?"":" "+u);
    }
    private String hcLatestText(String k,List<Store.Entry> hcReal){
        if(k.equals("bp")){
            Store.Entry last=hcReal.get(hcReal.size()-1);
            return "Latest "+value(last)+" at "+clock(last.time);
        }
        List<Logic.Point> pts=new ArrayList<>(hcReal.size());
        for(Store.Entry e:hcReal)pts.add(new Logic.Point(e.time,k.equals("weight")?wDisp(e.a):e.a));
        Logic.Summary s=Logic.summarize(pts);
        String out="Latest "+num(s.latestValue)+" at "+clock(s.latestTime);
        if(k.equals("pulse")){
            for(int i=hcReal.size()-1;i>=0;i--){
                if(hcReal.get(i).note!=null&&hcReal.get(i).note.startsWith("Resting")){
                    out+=" \u00b7 Resting "+num(hcReal.get(i).a);
                    break;
                }
            }
        }
        return out;
    }
    private void showDayHcReadingsDialog(String k,List<Store.Entry> hc){
        List<Store.Entry> items=new ArrayList<>(hc);
        Collections.reverse(items); // newest first inside the dialog
        String[] rows=new String[items.size()];
        for(int i=0;i<items.size();i++){
            Store.Entry e=items.get(i);
            rows[i]=clock(e.time)+" \u00b7 "+value(e)+(e.excluded?" (test)":"")+(e.note.isEmpty()?"":"\n"+e.note);
        }
        ListView lv=new ListView(this);
        lv.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,rows));
        AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle(label(k)+" \u00b7 Health Connect ("+items.size()+")")
                .setView(lv)
                .setNegativeButton("Close",null)
                .create();
        lv.setOnItemClickListener((parent,view,pos,id)->{
            Store.Entry chosen=items.get(pos);
            dialog.dismiss();
            new AlertDialog.Builder(this)
                    .setTitle(clock(chosen.time)+" \u00b7 "+value(chosen))
                    .setItems(new String[]{"Edit","Delete"},(d,w)->{
                        if(w==0)editEntry(k,chosen,null);
                        else new AlertDialog.Builder(this).setTitle("Delete this entry?")
                                .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d2,w2)->{
                                    store.delete(chosen.id);
                                    render();
                                }).show();
                    }).show();
        });
        dialog.show();
    }
    String dayStats(String k,List<Store.Entry> es){
        double sa=0,sb=0,mn=Double.MAX_VALUE,mx=-Double.MAX_VALUE;int nb=0;
        for(Store.Entry e:es){double a=k.equals("weight")?wDisp(e.a):e.a;sa+=a;mn=Math.min(mn,a);mx=Math.max(mx,a);if(e.b!=null){sb+=e.b;nb++;}}
        return es.size()+" readings \u00b7 average "+num(sa/es.size())+(k.equals("bp")?(nb>0?"/"+num(sb/nb):""):" \u00b7 range "+Logic.range(mn,mx));}
    void row3(LinearLayout l,String a,String b,String c,boolean head){
        LinearLayout r=row();int col=head?MUTED:INK;
        TextView x=text(a,head?12:14,col),y=text(b,head?12:14,col),z=text(c,head?12:14,col);if(head){x.setTypeface(null,Typeface.BOLD);y.setTypeface(null,Typeface.BOLD);z.setTypeface(null,Typeface.BOLD);}
        r.addView(x,new LinearLayout.LayoutParams(0,-2,1.3f));r.addView(y,new LinearLayout.LayoutParams(0,-2,1f));r.addView(z,new LinearLayout.LayoutParams(0,-2,1f));l.addView(r);}
    /** Day-to-day weight: first reading of each day and the change from the previous calendar day. */
    void weightDays(){
        LinearLayout l=card();title(l,"Day to day");
        line(l,"First weight logged each day, and the change from the day before. (n) is the number of readings that day. A dash means the previous day has no reading.");
        row3(l,"Date","Weight","Change",true);LocalDate today=LocalDate.now(zone);boolean any=false;
        for(int i=0;i<14;i++){LocalDate d=today.minusDays(i);Double w=dailyWeight(d);if(w==null)continue;any=true;int n=entries(d,"weight").size();Double p=dailyWeight(d.minusDays(1));
            row3(l,d.format(DateTimeFormatter.ofPattern("EEE MMM d"))+(n>1?" ("+n+")":""),num(wDisp(w))+" "+weightUnit(),p==null?"\u2014":String.format(Locale.US,"%+.1f %s",wDisp(w)-wDisp(p),weightUnit()),false);}
        if(!any)line(l,"No weights in the last 14 days.");}
    void chips(LinearLayout parent,String[] names,int selected,java.util.function.IntConsumer pick){
        HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);LinearLayout r=row();hs.addView(r);View sel=null;
        for(int i=0;i<names.length;i++){final int idx=i;boolean on=i==selected;TextView c=text(names[i],14,on?Color.WHITE:PRIMARY);c.setPadding(dp(14),dp(8),dp(14),dp(8));c.setGravity(Gravity.CENTER);c.setBackground(ripple(on?PRIMARY:TONE,dp(20)));c.setOnClickListener(v->pick.accept(idx));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.rightMargin=dp(8);r.addView(c,p);if(on)sel=c;}
        final View s=sel;if(s!=null)hs.post(()->hs.scrollTo(Math.max(0,s.getLeft()-dp(48)),0));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.bottomMargin=dp(8);parent.addView(hs,hp);}

    void today(){dayBar();
        LinearLayout journal=card();title(journal,"Meals & activity");
        split(journal,"Log meal",()->editJournal("meal",null),"Log activity",()->editJournal("activity",null));
        List<Store.Entry> logs=entries(day,"meal");
        logs.addAll(entries(day,"activity"));
        logs.sort(Comparator.comparingLong((Store.Entry e)->e.time).thenComparingLong(e->e.id).reversed());
        for(Store.Entry e:logs)showEntry(journal,e);
        LinearLayout l=card();title(l,"Daily measurements");
        for(String k:new String[]{"weight","bp","pulse","glucose","spo2"})metricBlock(l,k);
        Double curW=dailyWeight(day);
        if(curW!=null){for(int n:new int[]{1,7}){Double oldW=dailyWeight(day.minusDays(n));line(l,(n==1?"Weight vs yesterday: ":"Weight vs 7 days ago: ")+(oldW==null?"no comparison":String.format(Locale.US,"%+.1f %s",wDisp(curW)-wDisp(oldW),weightUnit())));}line(l,"Compares the first weight logged each day.");}
        if(tracked("fluid")){l=card();title(l,"Water & fluids");double fluid=sum("fluid",day),limit=prefs.getFloat("fluid",0);line(l,num(fluid)+" mL logged"+(limit>0?" / "+num(limit)+" mL prescribed\n"+(fluid>limit?num(fluid-limit)+" mL above recorded limit":num(limit-fluid)+" mL remaining"):" \u00b7 No prescribed limit set"));
            if(limit>0){ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);bar.setProgress((int)Math.min(1000,1000*fluid/limit));bar.getProgressDrawable().setTint(fluid>limit?ACCENT:TEAL);l.addView(bar);}
            split(l,"+ 250 mL",()->editEntry("fluid",null,250.0),"+ 500 mL",()->editEntry("fluid",null,500.0));addButton(l,"Other amount / fl oz",()->editEntry("fluid",null,null));}
        l=card();title(l,"Other logs");
        if(tracked("sodium")){double sodium=prefs.getFloat("sodium",0);line(l,"Sodium: "+num(sum("sodium",day))+" mg logged"+(sodium>0?" / "+num(sodium)+" mg prescribed":""));addButton(l,"Add sodium",()->editEntry("sodium",null,null));}
        if(tracked("urine"))addButton(l,"Urine output: "+num(sum("urine",day))+" mL logged",()->editEntry("urine",null,null));
        addButton(l,"Record symptoms",()->editEntry("symptoms",null,null));for(Store.Entry e:entries(day,"symptoms"))line(l,clock(e.time)+" \u00b7 "+e.note);
        medication();l=card();line(l,"For logging only. Follow your clinician's action plan. Do not wait for this app if you have urgent symptoms.");}

    void trends(){
        List<String> kinds=new ArrayList<>();for(String k:new String[]{"weight","bp","pulse","glucose","spo2","fluid","sodium","urine"})if(tracked(k))kinds.add(k);
        String k=prefs.getString("chart_kind","weight");if(!kinds.contains(k))k=kinds.get(0);final String kind=k;
        int days=prefs.getInt("chart_days",30);int[] ranges={7,30,90};int ri=Math.max(0,Arrays.binarySearch(ranges,days));days=ranges[ri];
        String gf=prefs.getString("chart_gf","All");int gi=Math.max(0,Arrays.asList(Logic.GLUCOSE_FILTERS).indexOf(gf));gf=Logic.GLUCOSE_FILTERS[gi];
        LinearLayout l=card();String[] names=new String[kinds.size()];for(int i=0;i<names.length;i++)names[i]=Logic.shortName(kinds.get(i));
        chips(l,names,kinds.indexOf(k),i->{prefs.edit().putString("chart_kind",kinds.get(i)).apply();render();});
        chips(l,new String[]{"7 days","30 days","90 days"},ri,i->{prefs.edit().putInt("chart_days",ranges[i]).apply();render();});
        if(kind.equals("glucose")){line(l,"Filter by meal context (from the meter, or words like \"fasting\" in a note)");chips(l,Logic.GLUCOSE_FILTERS,gi,i->{prefs.edit().putString("chart_gf",Logic.GLUCOSE_FILTERS[i]).apply();render();});}
        l=card();title(l,label(k)+(kind.equals("glucose")&&gi>0?" \u00b7 "+gf:""));chart(l,kind,days,gf);if(kind.equals("weight"))weightDays();}


    void chart(LinearLayout l,String k,int days,String gf){
        Charts.Result r=Charts.build(this,store,zone,prefs,k,days,gf);
        r.view.setContentDescription(label(k)+" chart. "+r.summary);
        l.addView(r.view,new LinearLayout.LayoutParams(-1,dp(260)));line(l,r.summary);line(l,"Touch the chart to see a value. Gaps mean no reading.");}

    private static final int REPORT=12, REPORT_DAYS=30;
    private EditText reportName,reportDob;
    void reportCard(){LinearLayout l=card();title(l,"Report for your doctor");
        line(l,"A PDF of the last "+REPORT_DAYS+" days: summary, charts, glucose by meal context, symptoms, recorded doses and journal entries. It lists your entries only, with no interpretation. Name and date of birth are optional.");
        reportName=field(l,"Name (optional)",prefs.getString("pt_name",""),false);reportDob=field(l,"Date of birth (optional)",prefs.getString("pt_dob",""),false);
        addButton(l,"Share PDF (email, messages\u2026)",this::shareReport);addButton(l,"Save PDF to device\u2026",this::createReport);
        line(l,"A report contains private health information. Email and messaging apps may not encrypt it, and CardioLedger cannot control where it goes after you share it.");}
    void rememberReportDetails(){prefs.edit().putString("pt_name",input(reportName)).putString("pt_dob",input(reportDob)).apply();}
    void createReport(){rememberReportDetails();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/pdf");i.putExtra(Intent.EXTRA_TITLE,"cardioledger-report-"+LocalDate.now(zone)+".pdf");startActivityForResult(i,REPORT);}
    void saveReport(int result,Intent data){if(result!=RESULT_OK||data==null||data.getData()==null)return;
        try(OutputStream out=getContentResolver().openOutputStream(data.getData())){Report.write(this,store,zone,prefs,REPORT_DAYS,Objects.requireNonNull(out));toast("Report saved");}catch(Exception e){toast("Report failed: "+e.getMessage());}}
    void shareReport(){rememberReportDetails();
        try{File dir=ReportProvider.dir(this);File[] old=dir.listFiles();if(old!=null)for(File f:old)f.delete();dir.mkdirs();
            File f=new File(dir,"cardioledger-report-"+LocalDate.now(zone)+".pdf");try(OutputStream out=new FileOutputStream(f)){Report.write(this,store,zone,prefs,REPORT_DAYS,out);}
            android.net.Uri u=android.net.Uri.parse("content://"+ReportProvider.AUTHORITY+"/"+f.getName());
            Intent s=new Intent(Intent.ACTION_SEND);s.setType("application/pdf");s.putExtra(Intent.EXTRA_STREAM,u);s.putExtra(Intent.EXTRA_SUBJECT,"CardioLedger report, last "+REPORT_DAYS+" days");s.setClipData(ClipData.newRawUri("",u));s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s,"Share report"));}catch(Exception e){toast("Report failed: "+e.getMessage());}}

    private static final int REMINDER_PERMISSION=13;
    private void setMealReminders(boolean on) {
        prefs.edit().putBoolean(MealReminder.ENABLED,on).apply();
        MealReminder.reschedule(this,store);
        render();
    }
    private void reminderSettings() {
        LinearLayout l=card();title(l,"Post-meal glucose reminders");
        line(l,"Reminds you about 2 hours after a logged meal, only from 8:00 AM to 9:00 PM local time. Android may delay delivery. Not an alarm or a substitute for your usual monitoring routine.");
        Switch sw=new Switch(this);
        sw.setText("Remind me after meals");
        sw.setChecked(MealReminder.enabled(this));
        sw.setOnCheckedChangeListener((b,on)->{
            if(on&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},REMINDER_PERMISSION);
            }else setMealReminders(on);
        });
        l.addView(sw);
        if(!MealReminder.notificationsAllowed(this)){
            line(l,"Notifications are currently blocked.");
            addButton(l,"Android notification settings",()->startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName())));
        }
    }
    void settings(){
        reminderSettings();
        LinearLayout u=card();title(u,"Units");line(u,"Weight is stored in pounds and shown in the unit you choose. CSV exports always use pounds.");
        chips(u,new String[]{"Pounds (lb)","Kilograms (kg)"},kg()?1:0,i->{prefs.edit().putString("weight_unit",i==1?"kg":"lb").apply();render();});
        LinearLayout l=card();title(l,"Optional tracking");line(l,"Turn on only what your care team asked you to track. Hidden items stay off Today and Trends; anything already logged is kept.");
        String[][] opts={{"fluid","Water & fluid intake"},{"sodium","Sodium intake"},{"urine","Urine output"}};
        for(String[] o:opts){Switch sw=new Switch(this);sw.setText(o[1]);sw.setTextSize(16);sw.setTextColor(INK);sw.setPadding(0,dp(8),0,dp(8));sw.setChecked(tracked(o[0]));sw.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("track_"+o[0],on).apply();render();});l.addView(sw);}
        if(tracked("fluid")||tracked("sodium")){l=card();title(l,"Prescribed limits");line(l,"Leave blank if none was prescribed. Do not infer a treatment target from this app.");
            EditText fl=tracked("fluid")?field(l,"Daily fluid limit (mL)",prefs.getFloat("fluid",0)==0?"":num(prefs.getFloat("fluid",0)),true):null;
            EditText so=tracked("sodium")?field(l,"Daily sodium limit (mg)",prefs.getFloat("sodium",0)==0?"":num(prefs.getFloat("sodium",0)),true):null;
            addButton(l,"Save limits",()->{try{SharedPreferences.Editor ed=prefs.edit();
                if(fl!=null){double f=input(fl).isEmpty()?0:Logic.positive(input(fl));if(f>Float.MAX_VALUE)throw new IllegalArgumentException("Invalid limit");ed.putFloat("fluid",(float)f);}
                if(so!=null){double s=input(so).isEmpty()?0:Logic.positive(input(so));if(s>Float.MAX_VALUE)throw new IllegalArgumentException("Invalid limit");ed.putFloat("sodium",(float)s);}
                ed.apply();toast("Limits saved");render();}catch(IllegalArgumentException x){toast("Check limits");}});}
        l=card();title(l,"Medication schedule");line(l,"Add one schedule per daily dose time. Archive old schedules and add new ones when prescriptions change. No dose reminders.");
        for(Store.Med m:store.meds()){line(l,m.time+" \u00b7 "+m.name+" \u00b7 "+m.dose);addButton(l,"Archive schedule",()->new AlertDialog.Builder(this).setTitle("Archive "+m.name+"?").setMessage("Past recorded doses are retained.").setNegativeButton("Cancel",null).setPositiveButton("Archive",(d,w)->{store.archive(m.id);render();}).show());}
        addButton(l,"Add daily dose schedule",this::addMed);
        l=card();title(l,"Data and privacy");line(l,"Stored on this device. No network permission, cloud sync or analytics. CSV exports contain private health information and are not restorable backups.");
        addButton(l,"Export all recorded data (CSV)",()->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"cardioledger-"+LocalDate.now(zone)+".csv");startActivityForResult(i,EXPORT);});}
    private static final int BT=11, ASSOCIATE_METER=14, HC_READ_PERM=15, HC_WRITE_PERM=16;
    private long lastAutoHcSync;
    private TextView hcStatus;
    private MeterSync meter;
    private TextView autoStatus;
    private boolean associationPending;
    private final SharedPreferences.OnSharedPreferenceChangeListener meterUpdate=(p,k)->{
        if(!MeterAutoSync.ATTEMPT_TIME.equals(k))return;
        if(page.equals("Settings")){
            if(autoStatus!=null)autoStatus.setText(automaticMeterStatus());
        }else render();
    };
    void meterCard(){LinearLayout l=card();title(l,"Blood glucose meter");
        line(l,"Downloads stored results from an Accu-Chek Guide over Bluetooth (read-only). Readings use the meter's own clock; check a few against the meter screen. Meal markers (fasting, before/after meal) are imported when the meter recorded them. Control-solution tests are ignored. A reading you delete will come back on the next sync.");
        addButton(l,"Sync meter",this::syncMeter);
        autoStatus=null;
        if(!MeterAutoSync.supported(this))return;
        String address=prefs.getString(MeterAutoSync.METER,null);
        autoStatus=text(automaticMeterStatus(),15,MUTED);l.addView(autoStatus);
        if(address!=null){
            addButton(l,"Turn off automatic sync",()->{MeterAutoSync.disable(this,address);render();});
        }else if(prefs.contains(MeterAutoSync.LAST_MANUAL_METER)){
            addButton(l,"Enable automatic sync",this::setUpAutomaticMeter);
        }
    }
    private String automaticMeterStatus(){
        String address=prefs.getString(MeterAutoSync.METER,null);
        if(address==null)return prefs.contains(MeterAutoSync.LAST_MANUAL_METER)
                ?"Automatic sync is off."
                :"Automatic sync is off. Sync your meter once to set it up.";
        if(!MeterAutoSync.associated(getSystemService(CompanionDeviceManager.class),address))
            return "Automatic sync needs setup again. Turn it off here, then enable it again.";
        if(checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "Automatic sync needs Nearby devices permission. Use Sync meter to grant it again.";
        long last=prefs.getLong(MeterAutoSync.ATTEMPT_TIME,0);
        if(last==0)return "Automatic sync is on. Waiting for Android to detect your meter.";
        String at=Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, HH:mm"));
        return "Automatic sync is on.\nLast automatic attempt: "+at+"\n"+prefs.getString(MeterAutoSync.ATTEMPT_RESULT,"");
    }
    private void setUpAutomaticMeter(){
        if(associationPending)return;
        String address=prefs.getString(MeterAutoSync.LAST_MANUAL_METER,null);
        if(MeterAutoSync.bondedMeter(this,address)==null){
            toast("Turn on Bluetooth and sync the paired meter first.");
            return;
        }
        CompanionDeviceManager manager=getSystemService(CompanionDeviceManager.class);
        if(MeterAutoSync.associated(manager,address)){finishMeterSetup(RESULT_OK);return;}
        associationPending=true;
        toast("Wake the meter and approve Android's request to connect.");
        manager.associate(MeterAutoSync.request(address),new CompanionDeviceManager.Callback(){
            @Override public void onDeviceFound(IntentSender chooser){
                if(isDestroyed())return;
                try{startIntentSenderForResult(chooser,ASSOCIATE_METER,null,0,0,0);}
                catch(IntentSender.SendIntentException e){onFailure("Could not open the Android device chooser.");}
            }
            @Override public void onFailure(CharSequence error){
                associationPending=false;
                if(!isDestroyed())toast("Could not set up automatic sync: "+error);
            }
        },null);
    }
    private void finishMeterSetup(int result){
        associationPending=false;
        if(result!=RESULT_OK)return;
        String address=prefs.getString(MeterAutoSync.LAST_MANUAL_METER,null);
        if(address==null||!MeterAutoSync.enable(this,address)){
            toast("Android didn't associate the meter. Try enabling automatic sync again.");
            return;
        }
        render();
    }
    void syncMeter(){
        String[] want=Build.VERSION.SDK_INT>=31?new String[]{android.Manifest.permission.BLUETOOTH_SCAN,android.Manifest.permission.BLUETOOTH_CONNECT}:new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION};
        List<String> missing=new ArrayList<>();for(String p:want)if(checkSelfPermission(p)!=android.content.pm.PackageManager.PERMISSION_GRANTED)missing.add(p);
        if(!missing.isEmpty()){requestPermissions(missing.toArray(new String[0]),BT);return;}
        meterDialog();}
    void healthConnectCard(){
        hcStatus=null;
        if(!HealthConnectSync.supported(this))return;
        LinearLayout l=card();title(l,"Health Connect");
        line(l,"Optional integration with Android's built-in Health Connect (Android 14+). Both directions are off by default. Core vitals and activities sync; water and sodium sync when enabled in Optional tracking.");
        boolean readOn=prefs.getBoolean(HealthConnectSync.HC_READ,false);
        boolean writeOn=prefs.getBoolean(HealthConnectSync.HC_WRITE,false);
        Switch readSw=new Switch(this);
        readSw.setText("Read from Health Connect");
        readSw.setTextSize(16);readSw.setTextColor(INK);readSw.setPadding(0,dp(8),0,dp(8));
        readSw.setChecked(readOn);
        readSw.setOnCheckedChangeListener((b,on)->{
            if(!on){prefs.edit().putBoolean(HealthConnectSync.HC_READ,false).apply();render();return;}
            String[] missing=HealthConnectSync.missingPermissions(this,HealthConnectSync.readPermissions(prefs));
            if(missing.length>0)requestPermissions(missing,HC_READ_PERM);
            else{prefs.edit().putBoolean(HealthConnectSync.HC_READ,true).apply();lastAutoHcSync=System.currentTimeMillis();syncHealthConnect(true);render();}
        });
        l.addView(readSw);
        Switch writeSw=new Switch(this);
        writeSw.setText("Write to Health Connect");
        writeSw.setTextSize(16);writeSw.setTextColor(INK);writeSw.setPadding(0,dp(8),0,dp(8));
        writeSw.setChecked(writeOn);
        writeSw.setOnCheckedChangeListener((b,on)->{
            if(!on){prefs.edit().putBoolean(HealthConnectSync.HC_WRITE,false).apply();render();return;}
            String[] missing=HealthConnectSync.missingPermissions(this,HealthConnectSync.writePermissions(prefs));
            if(missing.length>0)requestPermissions(missing,HC_WRITE_PERM);
            else{prefs.edit().putBoolean(HealthConnectSync.HC_WRITE,true).apply();render();}
        });
        l.addView(writeSw);
        hcStatus=text(healthConnectStatusText(),14,MUTED);
        l.addView(hcStatus);
        List<String> missingAll=new ArrayList<>();
        if(readOn)Collections.addAll(missingAll,HealthConnectSync.missingPermissions(this,HealthConnectSync.readPermissions(prefs)));
        if(writeOn)Collections.addAll(missingAll,HealthConnectSync.missingPermissions(this,HealthConnectSync.writePermissions(prefs)));
        if(!missingAll.isEmpty()){
            line(l,"Some Health Connect permissions are not granted (for example, after turning on Water or Sodium tracking).");
            addButton(l,"Grant missing permissions",()->requestPermissions(missingAll.toArray(new String[0]),readOn?HC_READ_PERM:HC_WRITE_PERM));
        }
        if(readOn)addButton(l,"Sync now",()->syncHealthConnect(true));
        if(writeOn)addButton(l,"Push last 30 days",()->{
            long now=System.currentTimeMillis();
            long from=Logic.start(LocalDate.now(zone).minusDays(29),zone);
            List<Store.Entry> entries=store.manualEntries(from,now+60000);
            toast("Pushing manual entries to Health Connect\u2026");
            HealthConnectSync.pushEntries(this,prefs,entries,summary->{
                toast(summary);
                if(hcStatus!=null)hcStatus.setText(healthConnectStatusText());
            });
        });
        addButton(l,"Manage Health Connect permissions",()->{
            try{startActivity(HealthConnectSync.managePermissionsIntent(this));}
            catch(ActivityNotFoundException e){toast("Health Connect settings are unavailable on this device.");}
        });
    }
    private String healthConnectStatusText(){
        boolean readOn=prefs.getBoolean(HealthConnectSync.HC_READ,false);
        boolean writeOn=prefs.getBoolean(HealthConnectSync.HC_WRITE,false);
        StringBuilder sb=new StringBuilder();
        if(readOn){
            long last=prefs.getLong(HealthConnectSync.HC_LAST_SYNC_TIME,0);
            if(last==0)sb.append("Read: on (not synced yet).");
            else{
                String at=Instant.ofEpochMilli(last).atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, HH:mm"));
                sb.append("Read: last synced ").append(at).append("\n").append(prefs.getString(HealthConnectSync.HC_LAST_SYNC_RESULT,""));
            }
        }else sb.append("Read: off.");
        sb.append("\n");
        if(writeOn){
            String err=prefs.getString(HealthConnectSync.HC_LAST_WRITE_ERROR,null);
            sb.append(err==null?"Write: on (pushes new and edited manual entries).":"Write: on.\n"+err);
        }else sb.append("Write: off.");
        return sb.toString();
    }
    private void syncHealthConnect(boolean manual){
        if(!HealthConnectSync.supported(this)||!prefs.getBoolean(HealthConnectSync.HC_READ,false))return;
        if(manual)toast("Syncing Health Connect\u2026");
        HealthConnectSync.syncRead(this,prefs,res->{
            if(manual)toast(res.summary);
            if(page.equals("Settings")){
                if(hcStatus!=null)hcStatus.setText(healthConnectStatusText());
            }else if(res.added>0){
                render();
            }
        });
    }
    @Override public void onRequestPermissionsResult(int req,String[] perms,int[] res){super.onRequestPermissionsResult(req,perms,res);
        if(req==REMINDER_PERMISSION){setMealReminders(res.length>0&&res[0]==android.content.pm.PackageManager.PERMISSION_GRANTED);return;}
        if(req==HC_READ_PERM){
            if(HealthConnectSync.hasAnyPermission(this,HealthConnectSync.readPermissions(prefs))){
                prefs.edit().putBoolean(HealthConnectSync.HC_READ,true).apply();
                lastAutoHcSync=System.currentTimeMillis();
                syncHealthConnect(true);
            }else{
                toast("Health Connect read permissions were not granted. Use Manage Health Connect permissions to allow access.");
            }
            render();return;
        }
        if(req==HC_WRITE_PERM){
            if(HealthConnectSync.hasAnyPermission(this,HealthConnectSync.writePermissions(prefs))){
                prefs.edit().putBoolean(HealthConnectSync.HC_WRITE,true).apply();
            }else{
                toast("Health Connect write permissions were not granted. Use Manage Health Connect permissions to allow access.");
            }
            render();return;
        }
        if(req!=BT)return;for(int r:res)if(r!=android.content.pm.PackageManager.PERMISSION_GRANTED){toast("Bluetooth permission is needed to sync the meter");return;}meterDialog();}
    void meterDialog(){
        BluetoothAdapter ad=MeterAutoSync.adapter(this);
        if(ad==null||!ad.isEnabled()){toast("Turn Bluetooth on first");return;}
        LinearLayout list=dialogBody();TextView status=text("",15,INK);list.addView(status);Set<String> seen=new HashSet<>();
        meter=new MeterSync(this,ad,zone,new MeterSync.Listener(){
            @android.annotation.SuppressLint("MissingPermission") public void found(BluetoothDevice d){if(!seen.add(d.getAddress()))return;String n=d.getName()==null?d.getAddress():d.getName();list.addView(button("Use "+n,()->meter.connect(d,true)));}
            public void status(String s){status.setText(s);}
            public void finished(List<Logic.Glucose> rs,int unreadable,String error){
               status.setText(store.importMeter(rs,unreadable,error,System.currentTimeMillis()));
               if(error==null&&MeterAutoSync.supported(MainActivity.this))prefs.edit().putString(MeterAutoSync.LAST_MANUAL_METER,meter.address()).apply();
               render();}});
        ScrollView sv=new ScrollView(this);sv.addView(list);
        new AlertDialog.Builder(this).setTitle("Sync glucose meter").setView(sv).setNegativeButton("Close",null).setOnDismissListener(x->{meter.close();meter=null;}).show();
        meter.startScan();}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
}
