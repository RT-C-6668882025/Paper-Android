package studio.paper.workspace;
import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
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
  float scale=Math.min(1,640f/Math.max(actual.getWidth(),actual.getHeight()));
  Bitmap sm=Bitmap.createScaledBitmap(actual,Math.max(1,Math.round(actual.getWidth()*scale)),Math.max(1,Math.round(actual.getHeight()*scale)),true);
  ByteArrayOutputStream out=new ByteArrayOutputStream();sm.compress(Bitmap.CompressFormat.JPEG,84,out);
  String data=android.util.Base64.encodeToString(out.toByteArray(),2);for(int i=0;i<data.length();i+=2400)android.util.Log.i("PaperShot",label+"="+data.substring(i,Math.min(i+2400,data.length())));
  if(sm!=actual)sm.recycle();actual.recycle();
 }
 static void run(Probe p,Context ctx)throws Exception{
  File f=File.createTempFile("paper-appearance-",".pdf",ctx.getCacheDir());p.sample(f);
  Home h=IntegrationProbe.activity(p,ctx);
  AccessibilityServiceInfo info=p.getUiAutomation().getServiceInfo();info.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;p.getUiAutomation().setServiceInfo(info);
  try{
   IntegrationProbe.await(p,()->h.dark()&&h.getResources().getConfiguration().fontScale>=1.3f,"dark large-text configuration");
   screenshot(p,"DARK_LARGE_HOME");
   p.runOnMainSync(()->h.open(Uri.fromFile(f)));
   IntegrationProbe.await(p,()->h.preview!=null&&h.intake.available()&&!h.busy,"dark document");
   p.runOnMainSync(()->{
    if(h.board.getContentDescription()==null||h.board.getContentDescription().length()==0)throw new AssertionError("reading surface name");
    for(int i=0;i<h.footer.getChildCount();i++){android.view.View v=h.footer.getChildAt(i);
     if(v.getMinimumHeight()<h.dp(48)||v.getContentDescription()==null||v.getContentDescription().length()==0)throw new AssertionError("toolbar touch/name "+i);
    }
    if(h.board.getHeight()<=h.dp(120))throw new AssertionError("document viewport obscured");
   });
   screenshot(p,"DARK_LARGE_READER");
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
