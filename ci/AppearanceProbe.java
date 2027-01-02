package studio.paper.workspace;
import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;
import java.io.*;
import java.util.concurrent.atomic.AtomicReference;

/** Real emulator viewport appearance and accessible input smoke; not physical IME composition certification. */
final class AppearanceProbe {
 static AccessibilityNodeInfo find(Probe p,String label,boolean editor){
  UiAutomation u=p.getUiAutomation();
  AccessibilityNodeInfo n=IntegrationProbe.find(u.getRootInActiveWindow(),label,editor);
  if(n!=null)return n;
  for(AccessibilityWindowInfo w:u.getWindows()){if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;n=IntegrationProbe.find(w.getRoot(),label,editor);if(n!=null)return n;}
  return null;
 }
 static void screenshot(Probe p,String label)throws Exception{
  p.waitForIdleSync();Bitmap actual=p.getUiAutomation().takeScreenshot();if(actual==null)throw new AssertionError("screen screenshot unavailable");
  screenshot(label,actual);
 }
 /** Publish the precise frame that passed validation, not a later unverified capture. */
 static void screenshot(String label,Bitmap actual)throws Exception{
  float scale=Math.min(1,640f/Math.max(actual.getWidth(),actual.getHeight()));
  Bitmap sm=Bitmap.createScaledBitmap(actual,Math.max(1,Math.round(actual.getWidth()*scale)),Math.max(1,Math.round(actual.getHeight()*scale)),true);
  ByteArrayOutputStream out=new ByteArrayOutputStream();sm.compress(Bitmap.CompressFormat.JPEG,84,out);
  String data=android.util.Base64.encodeToString(out.toByteArray(),2);for(int i=0;i<data.length();i+=2400)android.util.Log.i("PaperShot",label+"="+data.substring(i,Math.min(i+2400,data.length())));
  if(sm!=actual)sm.recycle();actual.recycle();
 }
 static void target(Home h,View v,String label){
  Rect shown=new Rect();
  if(!v.isShown()||!v.getGlobalVisibleRect(shown)||shown.width()<h.dp(48)||shown.height()<h.dp(48)
     ||shown.width()!=v.getWidth()||shown.height()!=v.getHeight())
   throw new AssertionError("control clipped or below 48dp: "+label+" "+shown+" actual "+v.getWidth()+"x"+v.getHeight());
 }
 static void controls(Home h,ViewGroup group,int expected,String name){
  int count=0;
  for(int i=0;i<group.getChildCount();i++){View v=group.getChildAt(i);
   if(!v.isClickable()||v.getVisibility()!=View.VISIBLE)continue;
   String label=v.getContentDescription()==null?"":v.getContentDescription().toString();
   if(label.isEmpty()&&v instanceof TextView)label=((TextView)v).getText().toString();
   if(label.isEmpty())throw new AssertionError("unnamed "+name+" control "+i);
   target(h,v,name+" "+label);count++;
  }
  if(count!=expected)throw new AssertionError("missing "+name+" primary controls: "+count+" expected "+expected);
 }
 static Bitmap renderedFrame(Probe p,Home h)throws Exception{
  // Do not modify/dismiss the real toast; allow Android to clear its transient overlay.
  Thread.sleep(4500);
  AtomicReference<Bitmap> verified=new AtomicReference<>();
  IntegrationProbe.await(p,()->{
   AtomicReference<Rect> bounds=new AtomicReference<>();
   p.runOnMainSync(()->{
    if(h.board==null||!h.board.isShown()||h.board.page.isEmpty())return;
    int[] loc=new int[2];h.board.getLocationOnScreen(loc);
    Rect b=new Rect(Math.round(loc[0]+h.board.page.left),Math.round(loc[1]+h.board.page.top),
      Math.round(loc[0]+h.board.page.right),Math.round(loc[1]+h.board.page.bottom));
    b.inset(Math.max(1,b.width()/40),Math.max(1,b.height()/40));
    bounds.set(b);
   });
   Rect b=bounds.get();if(b==null)return false;
   Bitmap frame=p.getUiAutomation().takeScreenshot();if(frame==null)return false;
   if(b.left<0||b.top<0||b.right>frame.getWidth()||b.bottom>frame.getHeight()||b.width()<h.dp(80)||b.height()<h.dp(120)){frame.recycle();return false;}
   // This fixture is white paper with ten lines of real dark text. Sample only the
   // observed Board.page interior, ignoring border/shadow and surrounding chrome.
   long white=0,dark=0,total=(long)b.width()*b.height();int textRows=0;
   int[] row=new int[b.width()];
   for(int y=b.top;y<b.bottom;y++){frame.getPixels(row,0,row.length,b.left,y,row.length,1);int rowDark=0;
    for(int c:row){int r=(c>>16)&255,g=(c>>8)&255,blue=c&255;
     if(r>=235&&g>=235&&blue>=235)white++;
     if(r<170&&g<170&&blue<190){dark++;rowDark++;}
    }
    if(rowDark>=Math.max(4,row.length/100))textRows++;
   }
   if(white*100<total*65||dark*1000<total||textRows<10){frame.recycle();return false;}
   android.util.Log.i("PaperProbe","PAPER_READER_PIXELS_OK bounds="+b+" white="+white+" dark="+dark+" total="+total+" rows="+textRows);
   verified.set(frame);return true;
  },"displayed document white paper and dark text");
  return verified.get();
 }
 static void sampleBooks(Probe p,Home h)throws Exception{
  java.util.concurrent.atomic.AtomicReference<File> root=new java.util.concurrent.atomic.AtomicReference<>();
  p.runOnMainSync(()->root.set(h.composerRoot()));
  String[][] pages={{"阅读笔记","阅读与写作 · 十二月","阅读笔记\\n\\n观察叙事方式与段落节奏。"},{"设计手记","版式与留白","Typography\\n\\n留白与信息层次\\n阅读顺序与字号"},{"日语学习","日语基础 · 第一课","Japanese\\n\\n第一课  常用表达"},{"英语复习","非谓语动词复习讲义","Non-finite verbs\\n\\n01  Infinitives\\nI want to study English.\\n\\n02  Gerunds\\nI enjoy reading."}};
  for(int i=0;i<pages.length;i++){
   String[] sample=pages[i];
   Mcp.Library library=new Mcp.Library(root.get(),true,null,sample[0]);
   library.call("create_document",Mcp.obj("book",sample[0],"title",sample[1],"content",sample[2].replace("\\n","\n"),"operation_id","shelf-test-"+i));
  }
  p.runOnMainSync(h::refreshLibraries);
  IntegrationProbe.await(p,()->h.activeShelf!=null&&h.activeShelf.books.size()>=4,"sample library");
 }
 static void run(Probe p,Context ctx)throws Exception{
  File f=File.createTempFile("paper-appearance-",".pdf",ctx.getCacheDir());p.sample(f);
  Home h=IntegrationProbe.activity(p,ctx);
  AccessibilityServiceInfo info=p.getUiAutomation().getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;p.getUiAutomation().setServiceInfo(info);
  try{
   IntegrationProbe.await(p,()->h.dark()&&h.getResources().getConfiguration().fontScale>=1.3f,"dark large-text configuration");
   android.content.pm.PackageInfo pkg=h.getPackageManager().getPackageInfo(h.getPackageName(),0);
   String identity="v"+pkg.versionName+" · "+pkg.getLongVersionCode();
   IntegrationProbe.await(p,()->h.buildLabel!=null&&identity.contentEquals(h.buildLabel.getText()),"home build identity");
   IntegrationProbe.await(p,()->h.list!=null&&h.list.getChildCount()>0,"library snapshot");
   sampleBooks(p,h);Thread.sleep(3600);
   screenshot(p,"DARK_LARGE_HOME");
   p.runOnMainSync(()->h.open(Uri.fromFile(f)));
   IntegrationProbe.await(p,()->h.preview!=null&&h.intake.available()&&!h.busy,"dark document");
   p.runOnMainSync(()->{
    if(h.board.getContentDescription()==null||h.board.getContentDescription().length()==0)throw new AssertionError("reading surface name");
    if(h.board.getHeight()<=h.dp(120))throw new AssertionError("document viewport obscured");
   });
   Bitmap reader=renderedFrame(p,h);
   try{
    p.runOnMainSync(()->{
     controls(h,h.header,3,"header");
     View settings=p.seek(h.header,"阅读设置与连续滚动");
     if(settings==null)throw new AssertionError("missing reader settings");
     target(h,settings,"reader settings");
     if(h.footer.isShown())throw new AssertionError("editing tools visible before editing");
     controls(h,(ViewGroup)h.pageBar,6,"page navigation");
     controls(h,(ViewGroup)h.recognitionRow,3,"reader actions");
     ViewGroup dockRow=(ViewGroup)h.recognitionRow;
     if(TabletReviewProbe.text(dockRow,"问 AI")==null)throw new AssertionError("missing reader assistant");
     if(TabletReviewProbe.text(dockRow,"编辑 PDF")==null)throw new AssertionError("missing PDF editing entry");
     if(TabletReviewProbe.text(dockRow,"识别文字")==null)throw new AssertionError("missing recognition entry");
     for(String name:new String[]{"上一页","下一页","缩小","适合窗口","放大"}){
      boolean found=false;ViewGroup nav=(ViewGroup)h.pageBar;
      for(int i=0;i<nav.getChildCount();i++)if(name.equals(nav.getChildAt(i).getContentDescription()))found=true;
      if(!found)throw new AssertionError("missing reader action: "+name);
     }
     android.util.Log.i("PaperProbe","PAPER_READER_CONTROLS_OK");
    });
   }catch(Throwable e){reader.recycle();throw e;}
   screenshot("DARK_LARGE_READER",reader);
   AtomicReference<String> accepted=new AtomicReference<>();
   p.runOnMainSync(()->h.input("English",accepted::set));
   IntegrationProbe.await(p,()->find(p,"",true)!=null,"visible editor");
   AccessibilityNodeInfo edit=find(p,"",true);
   Rect bounds=new Rect();edit.getBoundsInScreen(bounds);if(bounds.height()<=0||bounds.width()<=0)throw new AssertionError("input hidden");
   Bundle set=new Bundle();set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"中文 English");
   if(!edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,set))throw new AssertionError("accessible input");
   IntegrationProbe.await(p,()->{AccessibilityNodeInfo x=find(p,"",true);return x!=null&&"中文 English".contentEquals(x.getText());},"input preserved");
   // The screenshot includes the actual window/soft keyboard, unlike activity-only render.
   IntegrationProbe.await(p,()->{for(AccessibilityWindowInfo w:p.getUiAutomation().getWindows())if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)return true;return false;},"soft keyboard shown");
   screenshot(p,"DARK_LARGE_IME");
   AccessibilityNodeInfo done=find(p,"完成",false);if(done==null||!done.performAction(AccessibilityNodeInfo.ACTION_CLICK))throw new AssertionError("accessible confirm");
   IntegrationProbe.await(p,()->"中文 English".equals(accepted.get()),"input confirmation");
  }finally{p.runOnMainSync(h::finish);f.delete();}
 }
}
