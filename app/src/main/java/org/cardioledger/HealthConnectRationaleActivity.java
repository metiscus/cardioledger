package org.cardioledger;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class HealthConnectRationaleActivity extends Activity {
    private static final int INK=0xff14262f, MUTED=0xff566b76, BG=0xfff3f6f8, PRIMARY=0xff12404f, TONE=0xffe4eef2;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PRIMARY);

        LinearLayout header=new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16),dp(14),dp(16),dp(14));
        TextView title=text("Health Connect & Privacy",20,Color.WHITE,true);
        header.addView(title);
        root.addView(header);

        ScrollView sc=new ScrollView(this);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(BG);
        float r=dp(22);
        bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        sc.setBackground(bg);

        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14),dp(16),dp(14),dp(20));

        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cg=new GradientDrawable();
        cg.setColor(Color.WHITE);
        cg.setCornerRadius(dp(16));
        cg.setStroke(dp(1),0xffe0e8ec);
        card.setBackground(cg);
        card.setPadding(dp(16),dp(14),dp(16),dp(16));

        card.addView(text("Local-only health journal",17,INK,true));
        card.addView(text("CardioLedger stores all data on this device. It has no internet permission, no cloud sync, no accounts, and no analytics.",15,MUTED,false));

        card.addView(text("Optional Health Connect access",17,INK,true));
        card.addView(text("Reading from and writing to Health Connect are separate, optional settings and are both off by default.",15,MUTED,false));

        card.addView(text("What CardioLedger can read",16,INK,true));
        card.addView(text("If you turn on Read, CardioLedger imports the last 30 days of weight, blood pressure, resting heart rate, single-sample pulse readings, blood glucose, oxygen saturation, exercise sessions, and (only when enabled in Optional tracking) water and sodium. Continuous smartwatch heart-rate streams are skipped, and CardioLedger ignores its own writes.",15,MUTED,false));

        card.addView(text("What CardioLedger can write",16,INK,true));
        card.addView(text("If you turn on Write, CardioLedger shares manual entries you add or edit (and entries you explicitly push from Settings) for weight, blood pressure, pulse, blood glucose, oxygen saturation, activity, and (when enabled) water and sodium. Readings imported from a Bluetooth meter or Health Connect are not re-exported. Deleting a manual entry or marking it as a test reading removes the copy CardioLedger wrote.",15,MUTED,false));

        card.addView(text("Your control",16,INK,true));
        card.addView(text("You can turn Read or Write off inside CardioLedger Settings or revoke individual permissions at any time in Android Health Connect settings.",15,MUTED,false));

        Button close=new Button(this);
        close.setText("Close");
        close.setAllCaps(false);
        close.setTextSize(14);
        close.setTextColor(PRIMARY);
        close.setStateListAnimator(null);
        GradientDrawable btnBg=new GradientDrawable();
        btnBg.setColor(TONE);
        btnBg.setCornerRadius(dp(12));
        close.setBackground(btnBg);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight(dp(46));
        close.setOnClickListener(v->finish());
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);
        bp.topMargin=dp(14);
        card.addView(close,bp);

        body.addView(card);
        sc.addView(body);
        root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));

        root.setOnApplyWindowInsetsListener((v,i)->{
            if (Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(s.left,s.top,s.right,s.bottom);
            } else {
                v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom());
            }
            return i;
        });
        setContentView(root);
        root.requestApplyInsets();
    }

    private int dp(float v) { return (int)(v*getResources().getDisplayMetrics().density+.5f); }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t=new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null,Typeface.BOLD);
        t.setPadding(0,dp(bold?10:3),0,dp(bold?4:6));
        return t;
    }
}
