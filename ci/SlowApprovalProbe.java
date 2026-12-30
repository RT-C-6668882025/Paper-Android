package studio.paper.workspace;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import java.security.*;
import java.security.cert.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class SlowApprovalProbe {
 static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
 static void log(String s){android.util.Log.i("PaperProbe","SLOW_APPROVAL "+s);}
 static JSONObject call(BookLink link,String name,JSONObject args)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(link.base+"/mcp/"+link.agent).openConnection();
  try{
   c.setConnectTimeout(10000);c.setReadTimeout(35000);c.setRequestMethod("POST");c.setDoOutput(true);
   c.setRequestProperty("Content-Type","application/json");
   try(OutputStream out=c.getOutputStream()){out.write(obj("jsonrpc","2.0","id",1,"method","tools/call","params",obj("name",name,"arguments",args)).toString().getBytes("UTF-8"));}
   check(c.getResponseCode()==200,"MCP HTTP");
   try(InputStream in=c.getInputStream()){return new JSONObject(new String(PaperModelClient.readBounded(in,1048576),"UTF-8")).getJSONObject("result").getJSONObject("structuredContent");}
  }finally{c.disconnect();}
 }
 static void tap(Probe p,String label)throws Exception{
  AccessibilityNodeInfo root=p.getUiAutomation().getRootInActiveWindow();
  if(root==null)throw new AssertionError("approval dialog missing");
  java.util.List<AccessibilityNodeInfo> list=root.findAccessibilityNodeInfosByText(label);
  for(AccessibilityNodeInfo n:list)if(label.contentEquals(n.getText())&&n.isVisibleToUser()){
   android.graphics.Rect r=new android.graphics.Rect();n.getBoundsInScreen(r);
   long at=SystemClock.uptimeMillis();
   for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
    MotionEvent e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,r.centerX(),r.centerY(),0);
    e.setSource(InputDevice.SOURCE_TOUCHSCREEN);p.sendPointerSync(e);e.recycle();
   }
   return;
  }
  throw new AssertionError("approval button missing: "+label);
 }
 static boolean shown(Probe p,String text){
  AccessibilityNodeInfo node=p.getUiAutomation().getRootInActiveWindow();
  return node!=null&&!node.findAccessibilityNodeInfosByText(text).isEmpty();
 }
 static JSONObject receipt(BookLink link,String id,String expected)throws Exception{
  long end=SystemClock.uptimeMillis()+25000;
  while(SystemClock.uptimeMillis()<end){
   JSONObject r=call(link,"get_operation_result",obj("request_id",id));
   if(expected.equals(r.optString("status")))return r;
   if("failed".equals(r.optString("status"))||"succeeded".equals(r.optString("status")))throw new AssertionError("unexpected terminal status "+r.optString("status"));
   Thread.sleep(300);
  }
  throw new AssertionError("receipt timeout");
 }
 static void run(Probe p,Context ctx)throws Exception {
  // Test-run certificate only; no production trust or HTTP policy changes.
  javax.net.ssl.SSLSocketFactory original=HttpsURLConnection.getDefaultSSLSocketFactory();
  java.security.cert.Certificate cert=CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(android.util.Base64.decode(p.approvalCert,0)));
  KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());ks.load(null);ks.setCertificateEntry("fixture",cert);
  TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);
  SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,tm.getTrustManagers(),null);HttpsURLConnection.setDefaultSSLSocketFactory(ssl.getSocketFactory());
  File root=new File(ctx.getCacheDir(),"slow-approval-"+UUID.randomUUID());check(root.mkdirs(),"fixture root");
  Home h=IntegrationProbe.activity(p,ctx);
  final BookLink[] links=new BookLink[1];
  final Exception[] init=new Exception[1];
  p.runOnMainSync(()->{try{h.libraryAsk=true;links[0]=new BookLink(h,h.bookLibrary(root,true,"英语"),"ask");}catch(Exception ex){init[0]=ex;}});
  if(init[0]!=null)throw init[0];BookLink link=links[0];
  ExecutorService exec=Executors.newSingleThreadExecutor();
  try{
   link.base="https://127.0.0.1:18789";
   log("health="+link.request("/health","",null));
   // Check pairing request separately, with full failure detail, then use actual BookLink.
   JSONObject pair=new JSONObject(link.request("/pair","paper-test-only-pair-key-0123456789012345",obj("tools",link.m.tools())));
   check(pair.has("agentToken")&&pair.has("deviceToken"),"fixture pair shape");
   log("fixture pair accepted");
   link.start("https://127.0.0.1:18789","paper-test-only-pair-key-0123456789012345");
   IntegrationProbe.await(p,()->link.agent!=null,"HTTPS pair");
   Thread.sleep(1500);
   JSONObject books=call(link,"list_books",obj());
   check("ask".equals(books.getJSONObject("result").getJSONArray("items").getJSONObject(0).getString("permission")),"ask permission");
   String text="Non-finite verbs\nI enjoy playing badminton.\nHe came to study English.";
   String op=UUID.randomUUID().toString();
   JSONObject args=obj("book","英语","title","Synthetic handout","content",text,"operation_id",op);
   long begin=SystemClock.uptimeMillis();
   Future<JSONObject> create=exec.submit(()->call(link,"create_document",args));
   IntegrationProbe.await(p,()->shown(p,"仅允许这一次"),"real approval dialog");
   check(root.list().length==0,"before approval data mutated");
   JSONObject pending=create.get(32,TimeUnit.SECONDS);
   long elapsed=SystemClock.uptimeMillis()-begin;
   check(elapsed>=24000&&"running".equals(pending.optString("status"))&&op.equals(pending.getString("request_id")),"relay did not time out as running");
   check(root.list().length==0,"after timeout before approval mutated");
   log("timeout_ms="+elapsed+" status=running no_documents=0");
   // Retry same operation while still waiting; no second execution/dialog.
   Future<JSONObject> retry=exec.submit(()->call(link,"create_document",args));
   tap(p,"仅允许这一次");
   JSONObject completed=receipt(link,op,"succeeded");
   JSONObject result=completed.getJSONObject("result");
   check("applied".equals(result.getString("status"))&&result.getInt("changed_count")==1,"not persisted");
   check("succeeded".equals(retry.get(32,TimeUnit.SECONDS).getString("status")),"retry not same receipt");
   String id=result.getString("document_id");
   check(root.list().length==1,"expected one document");
   PaperEditor.Document doc=link.lib.existing(id);
   File pdf=doc.currentPdf(),md=new File(pdf.getParentFile(),"document.md");
   try(InputStream in=new FileInputStream(md)){check(text.equals(new String(PaperModelClient.readBounded(in,1048576),"UTF-8")),"exact md");}
   try(com.tom_roush.pdfbox.pdmodel.PDDocument rendered=com.tom_roush.pdfbox.pdmodel.PDDocument.load(pdf)){
    String extracted=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(rendered);
    check(extracted.contains("Non-finite verbs")&&extracted.contains("I enjoy playing badminton.")&&extracted.contains("He came to study English."),"PDF text mismatch");
   }
   long revision=doc.revision();check(revision==1&&doc.history().size()==1,"duplicate revision");
   check(text.equals(call(link,"read_text",obj("document_id",id)).getJSONObject("result").getString("content")),"remote readback");
   check(call(link,"list_documents",obj()).getJSONObject("result").getJSONArray("items").length()==1,"remote duplicate");
   log("approved exactly_one_pair=true pdf_text=true md_exact=true repeat_id=true revision="+revision);
   String denied=UUID.randomUUID().toString();
   Future<JSONObject> append=exec.submit(()->call(link,"append_text",obj("document_id",id,"expected_revision",revision,"operation_id",denied,"content","\nSHOULD NOT WRITE")));
   IntegrationProbe.await(p,()->shown(p,"拒绝"),"denial dialog");
   tap(p,"拒绝");
   JSONObject fail=append.get(32,TimeUnit.SECONDS);
   check("failed".equals(fail.getString("status")),"denial not failed");
   check("failed".equals(receipt(link,denied,"failed").getString("status")),"deny receipt");
   check(doc.revision()==revision&&doc.history().size()==1&&text.equals(doc.markdown()),"denied mutation changed revision or content");
   check(text.equals(call(link,"read_text",obj("document_id",id)).getJSONObject("result").getString("content")),"denied remote content");
   log("denied revision_unchanged=true data_changed="+fail.optString("data_changed"));
  }finally{exec.shutdownNow();link.close();p.runOnMainSync(()->h.finish());HttpsURLConnection.setDefaultSSLSocketFactory(original);}
 }
}
