package studio.paper.workspace;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.function.IntConsumer;
import org.json.*;

final class Reading {
 static ColorMatrixColorFilter filter(Home h){
  int mode=h.prefs.getInt("paperTone",0);
  if(mode==0)return null;
  float[] warm={1,0,0,0,0, 0,.94f,0,0,0, 0,0,.8f,0,0, 0,0,0,1,0};
  float[] dark={-.78f,0,0,0,229, 0,-.78f,0,0,230, 0,0,-.78f,0,233, 0,0,0,1,0};
  return new ColorMatrixColorFilter(mode==1?warm:dark);
 }
 static void brightness(Home h,Window window){
  WindowManager.LayoutParams a=window.getAttributes();
  int level=h.prefs.getInt("readerLight",0);
  a.screenBrightness=level==0?-1:Math.max(.04f,level/100f);
  window.setAttributes(a);
 }
 static void options(Home h,Window window,File file,int page,int count,IntConsumer jump,Runnable redraw){
  LinearLayout col=h.box(1);col.setPadding(h.dp(18),h.dp(8),h.dp(18),h.dp(12));
  RadioGroup modes=new RadioGroup(h);modes.setOrientation(0);
  String[] labels={"原色","护眼","深色"};
  for(int i=0;i<3;i++){
   RadioButton b=new RadioButton(h);b.setText(labels[i]);b.setTextColor(h.ink());b.setId(i+1);modes.addView(b,new RadioGroup.LayoutParams(0,-2,1));
  }
  modes.check(1+h.prefs.getInt("paperTone",0));col.addView(modes);
  modes.setOnCheckedChangeListener((g,id)->{h.prefs.edit().putInt("paperTone",id-1).apply();redraw.run();});
  TextView caption=h.label("阅读亮度 · 最左侧跟随系统",14);col.addView(caption);
  SeekBar bar=new SeekBar(h);bar.setMax(100);bar.setProgress(h.prefs.getInt("readerLight",0));col.addView(bar,-1,h.dp(48));
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(SeekBar v){}
   public void onStopTrackingTouch(SeekBar v){}
   public void onProgressChanged(SeekBar v,int p,boolean user){
    h.prefs.edit().putInt("readerLight",p).apply();brightness(h,window);caption.setText(p==0?"跟随系统":"阅读亮度 · "+p+"%");
   }
  });
  h.new PaperSheet().setTitle("阅读设置").setView(col).setPositiveButton("纵向连续阅读",(d,w)->flow(h,file,page,count,jump)).setNegativeButton("关闭",null).setNeutralButton("翻译设置",(d,w)->WordTools.settings(h)).show();
 }
 static ListView directory(Home h,int count,IntConsumer jump){
  ListView rail=new ListView(h);rail.setDivider(null);rail.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
  rail.setAdapter(new BaseAdapter(){
   public int getCount(){return count;}
   public Object getItem(int i){return i;}
   public long getItemId(int i){return i;}
   public View getView(int i,View old,ViewGroup group){
    TextView row=old==null?h.label("",14):(TextView)old;
    row.setGravity(Gravity.CENTER);row.setText("第 "+(i+1)+" 页");row.setMinHeight(h.dp(48));
    row.setBackgroundColor(rail.isItemChecked(i)?h.tint():h.bg());row.setTextColor(rail.isItemChecked(i)?h.blue():h.ink());return row;
   }
  });
  rail.setOnItemClickListener((p,v,i,id)->jump.accept(i));return rail;
 }
 static void locate(ListView rail,int index){
  rail.setItemChecked(index,true);
  if(index<rail.getFirstVisiblePosition()||index>=rail.getLastVisiblePosition())rail.setSelection(index);
  rail.invalidateViews();
 }
 // ListView owns visible rows. A recycled cell must never receive an earlier page.
 static Dialog flow(Home h,File file,int start,int count,IntConsumer jump){
  Dialog win=new Dialog(h,android.R.style.Theme_Material_NoActionBar);
  LinearLayout body=h.box(1),head=h.box(0);body.setBackgroundColor(h.bg());
  ListView list=new ListView(h);list.setContentDescription("连续阅读页面");list.setDividerHeight(h.dp(8));list.setBackgroundColor(0xff383838);
  TextView status=h.label((start+1)+" / "+count,14);status.setGravity(Gravity.CENTER);
  head.addView(h.action("返回翻页",win::dismiss));h.cell(head,status);head.addView(h.action("定位",()->h.input("","跳至页码","1 – "+count,s->{
   try{int i=Integer.parseInt(s)-1;if(i<0||i>=count)throw new Exception();list.setSelection(i);}catch(Exception e){h.msg("页码超出范围");}
  })));
  body.addView(head);h.fill(body,list);win.setContentView(body);
  int[] current={start};
  class Cell extends ImageView {
   volatile int position=-1;
   Cell(){super(h);setScaleType(ScaleType.FIT_CENTER);setAdjustViewBounds(true);}
  }
  class Pages extends BaseAdapter {
   volatile boolean closed;
   public int getCount(){return count;}
   public Object getItem(int i){return i;}
   public long getItemId(int i){return i;}
   public View getView(int i,View old,ViewGroup group){
    Cell v=old==null?new Cell():(Cell)old;
    if(v.position==i)return v;
    v.position=i;v.setImageDrawable(null);v.setColorFilter(filter(h));v.setContentDescription("第 "+(i+1)+" 页，点按返回单页");
    int width=group.getWidth()>0?group.getWidth():h.getResources().getDisplayMetrics().widthPixels;
    v.setLayoutParams(new AbsListView.LayoutParams(-1,Math.round(width*1.414f)));
    v.setOnClickListener(x->{current[0]=i;win.dismiss();});
    if(!h.pagesWorker.isShutdown())h.pagesWorker.execute(()->{
     if(closed||v.position!=i)return;
     try(PdfRenderer pdf=h.reader(file);PdfRenderer.Page p=pdf.openPage(i)){
      float ratio=p.getHeight()/(float)p.getWidth();
      int edge=Math.min(1600,Math.max(800,width));
      int w=Math.max(1,Math.round(edge/Math.max(1,ratio)));
      Bitmap b=Bitmap.createBitmap(w,Math.max(1,Math.min(edge,Math.round(w*ratio))),Bitmap.Config.ARGB_8888);
      b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
      h.runOnUiThread(()->{
       if(closed||v.position!=i){b.recycle();return;}
       v.getLayoutParams().height=Math.max(h.dp(64),Math.min(width*6,Math.round(width*ratio)));v.setImageBitmap(b);v.requestLayout();
      });
     }catch(Exception|OutOfMemoryError ex){h.runOnUiThread(()->{if(!closed&&v.position==i){v.setImageResource(android.R.drawable.ic_dialog_alert);v.setContentDescription("加载失败，点按单页重试");}});}
    });
    return v;
   }
  }
  Pages pages=new Pages();list.setAdapter(pages);list.setSelection(start);
  list.setRecyclerListener(v->{Cell c=(Cell)v;c.position=-1;c.setImageDrawable(null);});
  list.setOnScrollListener(new AbsListView.OnScrollListener(){
   public void onScrollStateChanged(AbsListView v,int state){}
   public void onScroll(AbsListView v,int first,int visible,int total){
    if(visible<1||pages.closed)return;
    int pos=list.pointToPosition(list.getWidth()/2,list.getHeight()/2);
    current[0]=pos<0?first:pos;status.setText((current[0]+1)+" / "+count);
   }
  });
  win.setOnDismissListener(q->{pages.closed=true;list.setAdapter(null);if(!h.isFinishing()&&!h.isDestroyed()&&current[0]!=start)jump.accept(current[0]);});
  win.show();brightness(h,win.getWindow());return win;
 }
}
