package studio.paper.workspace;
import android.graphics.*;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import android.text.*;

class Chrome extends android.app.Activity {
 android.content.SharedPreferences appearancePrefs(){return getSharedPreferences("paper_appearance",0);}
 @Override protected void attachBaseContext(android.content.Context base){
  int mode=base.getSharedPreferences("paper_appearance",0).getInt("mode",0);
  super.attachBaseContext(base);
  if(mode!=0){
   android.content.res.Configuration config=new android.content.res.Configuration();
   config.uiMode=mode==2?32:16;applyOverrideConfiguration(config);
  }
 }
 int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
 boolean dark(){return (getResources().getConfiguration().uiMode&48)==32;}
 int bg(){return dark()?0xff262624:0xfffaf9f5;}
 int sheet(){return dark()?0xff323230:0xfffffefa;}
 int ink(){return dark()?0xfffaf9f5:0xff141413;}
 int gray(){return dark()?0xffc5c2ba:0xff67655f;}
 int blue(){return dark()?appearancePrefs().getInt("night",0xfff1a78c):appearancePrefs().getInt("light",0xffa34427);}
 int tint(){if(blue()!=(dark()?0xfff1a78c:0xffa34427))return androidx.core.graphics.ColorUtils.blendARGB(bg(),blue(),.14f);return dark()?0xff603828:0xfff7e1d7;}
 int surface(){return dark()?0xff3e3d39:0xffeeede7;}
 int onTint(){if(blue()!=(dark()?0xfff1a78c:0xffa34427))return ink();return dark()?0xfff7e1d7:0xff772d15;}
 boolean wide(){return getResources().getConfiguration().screenWidthDp>=840;}
 boolean motion(){return android.animation.ValueAnimator.areAnimatorsEnabled();}
 void appear(View v,boolean slide){
  if(!motion())return;
  v.animate().cancel();v.setAlpha(0f);
  v.setTranslationY(slide?dp(22):0);v.setTranslationX(slide?0:dp(14));
  v.animate().alpha(1f).translationX(0).translationY(0).setDuration(slide?245:190)
    .setInterpolator(new android.view.animation.PathInterpolator(.2f,0,0,1)).start();
 }
 void leading(TextView t,String name,int color){
  Icon icon=new Icon(name,dp(22));icon.setBounds(0,0,dp(22),dp(22));
  t.setCompoundDrawablesRelative(icon,null,null,null);t.setCompoundDrawableTintList(ColorStateList.valueOf(color));t.setCompoundDrawablePadding(dp(9));
 }
 int clay(){return blue()==(dark()?0xfff1a78c:0xffa34427)?(dark()?0xffeb9979:0xffd97757):blue();}
 int rule(){return dark()?0xff494842:0xffe8e6dc;}
 private Typeface serif,roman,sans;
 Typeface font(String name,Typeface fallback){
  try{return Typeface.createFromAsset(getAssets(),"fonts/"+name+".ttf");}catch(RuntimeException bad){return fallback;}
 }
 Typeface roman(){if(roman==null)roman=font("Lora",Typeface.SERIF);return roman;}
 Typeface serif(){if(serif==null)serif=font("PaperSerifSC",Typeface.SERIF);return serif;}
 Typeface sans(){if(sans==null)sans=font("PaperSansSC-Regular",Typeface.DEFAULT);return sans;}
 View hairline(){View line=new View(this);line.setBackgroundColor(rule());return line;}
 void floating(View v){v.setBackground(round(sheet(),16));v.setElevation(dp(3));}
 int red(){return dark()?0xffffb4ab:0xffba1a1a;}
 GradientDrawable round(int color,int radius){
  GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
 }
 void touch(View v,int bg,int radius){
  v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24d97757),round(bg,radius),round(Color.WHITE,radius)));
  v.setMinimumHeight(dp(48));v.setMinimumWidth(dp(48));
 }
 LinearLayout box(int dir){
  LinearLayout l=new LinearLayout(this);l.setOrientation(dir);l.setGravity(Gravity.CENTER_VERTICAL);return l;
 }
 TextView label(String s,int size){
  TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(ink());
  t.setPadding(dp(12),dp(10),dp(12),dp(10));t.setGravity(Gravity.CENTER_VERTICAL);
  t.setTypeface(size>19?serif():sans());return t;
 }
 TextView action(String s,Runnable r){
  TextView t=label(s,16);t.setGravity(Gravity.CENTER);t.setTextColor(blue());t.setOnClickListener(v->r.run());t.setFocusable(true);t.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo n){super.onInitializeAccessibilityNodeInfo(v,n);n.setClassName(Button.class.getName());}});
  touch(t,0,12);return t;
 }
 void primary(TextView t){touch(t,blue(),14);t.setTextColor(dark()?0xff391606:Color.WHITE);t.setTypeface(Typeface.DEFAULT_BOLD);}
 void cell(LinearLayout bar,View t){bar.addView(t,new LinearLayout.LayoutParams(0,-2,1));}
 void fill(LinearLayout l,View t){l.addView(t,new LinearLayout.LayoutParams(-1,0,1));}
 void gap(LinearLayout l,int x){l.addView(new Space(this),dp(x),dp(x));}
 void narrow(LinearLayout l,View v,int max,int margin){
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.gravity=Gravity.CENTER_HORIZONTAL;
  p.setMargins(dp(margin),dp(4),dp(margin),dp(6));l.addView(v,p);
  l.addOnLayoutChangeListener((a,b,c,d,e,f,g,h,i)->{
   int w=Math.min(dp(max),d-b-dp(margin*2)-l.getPaddingLeft()-l.getPaddingRight());
   if(w>0&&p.width!=w){p.width=w;v.post(()->v.setLayoutParams(p));}
  });
 }
 void truncate(TextView t){t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);}
 TextView glyph(String name,String desc,boolean caption,Runnable r){
  TextView t=action(caption?desc:"",r);t.setTextSize(12);t.setContentDescription(desc);t.setTooltipText(desc);
  t.setPadding(0,dp(5),0,dp(5));t.setGravity(Gravity.CENTER);t.setTextColor(ink());t.setCompoundDrawablePadding(dp(2));
  if(!caption){t.setTextSize(0);t.setIncludeFontPadding(false);t.setCompoundDrawablePadding(0);}
  Icon icon=new Icon(name,dp(23));icon.setBounds(0,0,dp(23),dp(23));
  t.setCompoundDrawables(null,icon,null,null);t.setCompoundDrawableTintList(ColorStateList.valueOf(ink()));
  t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);return t;
 }
 void color(TextView t,int c){t.setTextColor(c);t.setCompoundDrawableTintList(ColorStateList.valueOf(c));}
 LinearLayout dock(LinearLayout l){
  LinearLayout b=box(0);b.setBackground(round(sheet(),18));b.setElevation(dp(1));b.setPadding(dp(5),dp(4),dp(5),dp(4));
  narrow(l,b,520,10);return b;
 }
 ScrollView scrollForm(View body){
  ScrollView scroll=new ScrollView(this);scroll.setClipToPadding(false);scroll.addView(body);return scroll;
 }
 void limitWidth(View view,int max){
  View parent=(View)view.getParent();
  parent.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
   int w=Math.min(dp(max),r-l-v.getPaddingLeft()-v.getPaddingRight());
   if(w<=0)return;
   view.post(()->{if(view.getParent()!=parent)return;
    LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)view.getLayoutParams();
    if(lp.width!=w){lp.width=w;lp.gravity=Gravity.CENTER_HORIZONTAL;view.setLayoutParams(lp);}
   });
  });
 }
 final class PaperSheet {
  private final Dialog dialog=new Dialog(Chrome.this);
  private final LinearLayout stack=box(1);
  private TextView positive,neutral,negative;
  PaperSheet(){
   dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   dialog.setCanceledOnTouchOutside(true);
   stack.setPadding(dp(14),dp(8),dp(14),dp(12));
   stack.setBackground(round(sheet(),20));
  }
  PaperSheet setTitle(String title){
   TextView heading=label(title,19);heading.setAccessibilityHeading(true);
   heading.setTypeface(serif());stack.addView(heading,-1,-2);return this;
  }
  PaperSheet setMessage(String message){
   TextView text=label(message,16);text.setLineSpacing(dp(3),1);
   stack.addView(text,-1,-2);return this;
  }
  PaperSheet setView(View view){
   if(view instanceof EditText){
    EditText field=(EditText)view;
    field.setTextColor(ink());field.setHintTextColor(gray());
    field.setBackground(round(bg(),13));field.setPadding(dp(14),dp(12),dp(14),dp(12));
    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   }
   stack.addView(view,-1,-2);return this;
  }
  private TextView button(String title,int which,DialogInterface.OnClickListener callback){
   TextView t=action(title,()->{
    if(!dialog.isShowing())return;
    // Approval must be recorded before the dismissal listener releases its waiter.
    try{if(callback!=null)callback.onClick(dialog,which);}finally{dialog.dismiss();}
   });
   t.setMinimumHeight(dp(48));
   if(title.startsWith("删除")||title.equals("解除配对")||title.equals("放弃修改"))t.setTextColor(red());
   return t;
  }
  PaperSheet setPositiveButton(String title,DialogInterface.OnClickListener fn){
   positive=button(title,DialogInterface.BUTTON_POSITIVE,fn);return this;
  }
  PaperSheet setNegativeButton(String title,DialogInterface.OnClickListener fn){
   negative=button(title,DialogInterface.BUTTON_NEGATIVE,fn);return this;
  }
  PaperSheet setNeutralButton(String title,DialogInterface.OnClickListener fn){
   neutral=button(title,DialogInterface.BUTTON_NEUTRAL,fn);return this;
  }
  PaperSheet setOnCancelListener(DialogInterface.OnCancelListener fn){dialog.setOnCancelListener(fn);return this;}
  PaperSheet setOnDismissListener(DialogInterface.OnDismissListener fn){dialog.setOnDismissListener(fn);return this;}
  Dialog show(){
   if(positive!=null)stack.addView(positive,-1,-2);
   if(neutral!=null)stack.addView(neutral,-1,-2);
   if(negative!=null)stack.addView(negative,-1,-2);
   showSheet(dialog,stack);return dialog;
  }
 }
 void popup(String title,String[] options,java.util.function.IntConsumer run){
  android.app.Dialog dialog=new android.app.Dialog(this);
  dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout stack=box(1);stack.setPadding(dp(14),dp(8),dp(14),dp(12));stack.setBackground(round(sheet(),20));
  TextView heading=label(title,19);heading.setAccessibilityHeading(true);heading.setTypeface(serif());stack.addView(heading);
  for(int j=0;j<options.length;j++){
   int id=j;TextView t=action(options[j],()->{dialog.dismiss();run.accept(id);});t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
   t.setTextColor(options[j].startsWith("删除")?red():ink());stack.addView(t,-1,-2);
  }
  stack.addView(action("取消",dialog::dismiss),-1,-2);
  showSheet(dialog,stack);
 }
 void showSheet(android.app.Dialog dialog,LinearLayout stack){
  ScrollView sc=new ScrollView(this);sc.addView(stack);dialog.setContentView(sc);
  Window win=dialog.getWindow();win.setBackgroundDrawable(new ColorDrawable(0));win.setGravity(wide()?Gravity.CENTER:Gravity.BOTTOM);win.setDimAmount(.36f);win.setWindowAnimations(0);
  dialog.show();win.setLayout(Math.min(dp(520),getResources().getDisplayMetrics().widthPixels-dp(16)),-2);appear(stack,true);
 }
 static class Icon extends Drawable{
  final Paint p=new Paint(3);final String key;final int size;
  Icon(String k,int s){key=k;size=s;p.setStrokeWidth(1.8f);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
  public int getIntrinsicWidth(){return size;} public int getIntrinsicHeight(){return size;}
  public void setAlpha(int a){p.setAlpha(a);} public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
  public void setTintList(ColorStateList t){if(t!=null)p.setColor(t.getDefaultColor());invalidateSelf();}
  public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  void path(Canvas c,float... pts){Path q=new Path();q.moveTo(pts[0],pts[1]);for(int i=2;i<pts.length;i+=2)q.lineTo(pts[i],pts[i+1]);c.drawPath(q,p);}
  public void draw(Canvas c){
   c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
   switch(key){
    case "camera":path(c,3,7,7,7,9,4,15,4,17,7,21,7,21,20,3,20,3,7);c.drawCircle(12,13,3.6f,p);break;
    case "search":c.drawCircle(10,10,6.8f,p);path(c,15,15,21,21);break;
    case "page":path(c,5,2,14,2,19,7,19,22,5,22,5,2);path(c,14,2,14,7,19,7);path(c,9,12,15,12);path(c,9,16,14,16);break;
    case "import":path(c,12,3,12,15);path(c,7,10,12,15,17,10);path(c,4,15,4,20,20,20,20,15);break;
    case "back":path(c,15,4,7,12,15,20);break;
    case "next":path(c,9,4,17,12,9,20);break;
    case "undo":case "redo":if(key.equals("redo"))c.scale(-1,1,12,12);
     path(c,9,4,3,10,9,16);Path bend=new Path();bend.moveTo(3,10);bend.lineTo(13,10);bend.cubicTo(20,10,21,14,21,20);c.drawPath(bend,p);break;
    case "more":for(int i=5;i<22;i+=7)c.drawCircle(i,12,.85f,p);break;
    case "text":path(c,4,7,4,4,20,4,20,7);path(c,12,4,12,20);path(c,8,20,16,20);break;
    case "image":c.drawRoundRect(2,3,22,21,4,4,p);c.drawCircle(8,9,2,p);path(c,3,18,8,14,12,17,17,11,22,16);break;
    case "pen":path(c,3,21,4,16,17,3,21,7,8,20,3,21);path(c,14,6,18,10);break;
    case "select":path(c,5,3,20,13,13,14,10,21,5,3);break;
    case "layers":path(c,2,8,12,3,22,8,12,13,2,8);path(c,2,12,12,17,22,12);path(c,2,16,12,21,22,16);break;
    case "delete":path(c,3,6,21,6);path(c,6,7,7,21,17,21,18,7);path(c,9,5,9,3,15,3,15,5);path(c,10,10,10,17);path(c,14,10,14,17);break;
    case "minus":path(c,5,12,19,12);break;
    case "plus":path(c,5,12,19,12);path(c,12,5,12,19);break;
    case "check":path(c,4,12,10,18,20,6);break;
    case "folder":path(c,2,19,2,5,9,5,12,8,22,8,22,19,2,19);break;
    case "save":path(c,12,3,12,15);path(c,7,10,12,15,17,10);path(c,3,15,3,21,21,21,21,15);break;
   }
   c.restore();
  }
 }
}
