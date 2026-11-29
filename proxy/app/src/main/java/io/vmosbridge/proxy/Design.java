package io.vmosbridge.proxy;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
final class Design {
 static final int BG=0xfff4f6f9, INK=0xff182638, MUTED=0xff526579, BLUE=0xff2159bb, LINE=0xffdce3ec, GREEN=0xff176c4b, AMBER=0xff9a5818;
 final Activity a;
 Design(Activity a){this.a=a;}
 int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
 GradientDrawable shape(int c,int r){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(r));return g;}
 GradientDrawable border(int c,int r){GradientDrawable g=shape(c,r);g.setStroke(dp(1),LINE);return g;}
 LinearLayout vertical(){LinearLayout l=new LinearLayout(a);l.setOrientation(1);return l;}
 LinearLayout root(){a.getWindow().setStatusBarColor(BG);a.getWindow().setNavigationBarColor(BG);a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);ScrollView s=new ScrollView(a);s.setFillViewport(true);s.setBackgroundColor(BG);LinearLayout l=vertical();l.setPadding(dp(18),dp(16),dp(18),dp(24));l.setFocusableInTouchMode(true);s.addView(l);a.setContentView(s);l.requestFocus();return l;}
 LinearLayout card(LinearLayout l){LinearLayout v=vertical();v.setPadding(dp(16),dp(16),dp(16),dp(16));v.setBackground(border(Color.WHITE,18));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(12);l.addView(v,p);return v;}
 TextView text(LinearLayout l,String value,int sp,int color,boolean bold){TextView v=new TextView(a);v.setText(value);v.setTextSize(sp);v.setTextColor(color);v.setLineSpacing(dp(2),1);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(7);l.addView(v,p);return v;}
 Button button(LinearLayout l,String title,boolean primary,Runnable task){Button b=new Button(a);b.setText(title);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(primary?Color.WHITE:INK);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setMinHeight(dp(46));b.setPadding(dp(12),dp(8),dp(12),dp(8));b.setStateListAnimator(null);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22526985),primary?shape(BLUE,12):border(0xfff4f6fa,12),null));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(7);l.addView(b,p);b.setOnClickListener(v->task.run());return b;}
 EditText field(LinearLayout l,String name,String hint,int type){text(l,name,13,INK,true);EditText e=new EditText(a);e.setTextColor(INK);e.setHintTextColor(MUTED);e.setTextSize(15);e.setSingleLine(true);e.setInputType(type);e.setHint(hint);e.setBackground(border(0xfff8fafc,10));e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setMinHeight(dp(46));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);l.addView(e,p);return e;}
 static void update(TextView t,String s){if(!s.contentEquals(t.getText()))t.setText(s);}
}
