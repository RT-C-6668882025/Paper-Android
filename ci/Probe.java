package studio.paper.workspace;
import android.app.*;
import android.os.*;
import android.graphics.*;
import java.io.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
public class Probe extends Instrumentation {
 static String post(String key,String body)throws Exception{
  try(java.net.Socket s=new java.net.Socket("127.0.0.1",Mcp.PORT)){
   s.setSoTimeout(5000);
   String msg="POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:"+Mcp.PORT+"\r\nAuthorization: Bearer "+key+"\r\nContent-Type: application/json\r\nContent-Length: "+body.length()+"\r\n\r\n"+body;
   s.getOutputStream().write(msg.getBytes("UTF-8"));
   BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream()));StringBuilder b=new StringBuilder();String line;
   while((line=r.readLine())!=null)b.append(line);return b.toString();
  }
 }
 static void testMcp(File doc,Bitmap pic)throws Exception{
  Mcp m=new Mcp(new Mcp.Target(){
   public String list()throws Exception{return Mcp.obj("runs",new org.json.JSONArray(Engine.text(doc,0,-1,null,null))).toString();}
   public String status(){return "ready";}
   public Bitmap preview(){return pic;}
   public String propose(String n,org.json.JSONObject a){return "pending";}
  });
  java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
  try{
   m.start(ready::countDown,()->{});if(!ready.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("start");
   String init=Mcp.obj("jsonrpc","2.0","id",1,"method","initialize").toString();
   if(!post("invalid",init).contains("401")||!post(m.token,init).contains("paper-android"))throw new AssertionError("auth");
   if(!post(m.token,Mcp.obj("jsonrpc","2.0","id",2,"method","tools/list").toString()).contains("edit_layer"))throw new AssertionError("list");
   for(String name:new String[]{"read_page","preview_page","add_text"}){
    String req=Mcp.obj("jsonrpc","2.0","id",3,"method","tools/call","params",Mcp.obj("name",name,"arguments",Mcp.obj("text","example","revision",m.rev,"x",0.1,"y",0.2,"size",1))).toString();
    String res=post(m.token,req);
    org.json.JSONObject result=new org.json.JSONObject(res.substring(res.indexOf('{'))).getJSONObject("result");
    org.json.JSONObject part=result.getJSONArray("content").getJSONObject(0);
    if(result.optBoolean("isError"))throw new AssertionError(name+": "+part);
    if(name.equals("preview_page")){
     if(!part.getString("mimeType").equals("image/jpeg"))throw new AssertionError("mime");
     byte[] raw=android.util.Base64.decode(part.getString("data"),0);
     Bitmap preview=BitmapFactory.decodeByteArray(raw,0,raw.length);
     if(preview==null||preview.getWidth()!=80||preview.getHeight()!=90)throw new AssertionError("jpeg");
    }else if(!part.getString("text").contains(name.equals("read_page")?"world":"pending"))throw new AssertionError(name);
    if(name.equals("add_text")&&!post(m.token,req.replace(m.rev,"expired")).contains("isError"))throw new AssertionError("stale");
   }
  }finally{m.close();}
 }
 void snap(Home h,String label)throws Exception{
  waitForIdleSync();Thread.sleep(350);
  Bitmap[] b=new Bitmap[1];runOnMainSync(()->{
   android.view.View v=h.getWindow().getDecorView();
   float f=Math.min(1,640f/Math.max(v.getHeight(),v.getWidth()));
   b[0]=Bitmap.createBitmap(Math.round(v.getWidth()*f),Math.round(v.getHeight()*f),Bitmap.Config.ARGB_8888);
   Canvas c=new Canvas(b[0]);c.scale(f,f);v.draw(c);
  });
  ByteArrayOutputStream out=new ByteArrayOutputStream();b[0].compress(Bitmap.CompressFormat.JPEG,84,out);
  String data=android.util.Base64.encodeToString(out.toByteArray(),2);
  for(int i=0;i<data.length();i+=2400)android.util.Log.i("PaperShot",label+"="+data.substring(i,Math.min(i+2400,data.length())));
 }
 void captureView(android.view.View v,String label){
  float scale=Math.min(1,640f/Math.max(v.getWidth(),v.getHeight()));
  Bitmap bitmap=Bitmap.createBitmap(Math.round(scale*v.getWidth()),Math.round(scale*v.getHeight()),Bitmap.Config.ARGB_8888);
  Canvas c=new Canvas(bitmap);c.scale(scale,scale);v.draw(c);
  ByteArrayOutputStream out=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,85,out);bitmap.recycle();
  String data=android.util.Base64.encodeToString(out.toByteArray(),2);
  for(int i=0;i<data.length();i+=2400)android.util.Log.i("PaperShot",label+"="+data.substring(i,Math.min(i+2400,data.length())));
 }
 void waitPage(Home h)throws Exception{
  for(int i=0;i<80;i++){waitForIdleSync();if(h.preview!=null&&!h.busy)return;Thread.sleep(100);}
  throw new AssertionError("render timed out");
 }
 void event(Board b,int kind,float x,float y){
  long time=SystemClock.uptimeMillis();android.view.MotionEvent e=android.view.MotionEvent.obtain(time,time,kind,x,y,0);b.dispatchTouchEvent(e);e.recycle();
 }
 android.view.View seek(android.view.View v,String key){
  if(key.contentEquals(String.valueOf(v.getContentDescription()))||v instanceof android.widget.TextView&&key.contentEquals(((android.widget.TextView)v).getText()))return v;
  if(v instanceof android.view.ViewGroup){
   android.view.ViewGroup group=(android.view.ViewGroup)v;
   for(int i=0;i<group.getChildCount();i++){android.view.View child=seek(group.getChildAt(i),key);if(child!=null)return child;}
  }
  return null;
 }
 void linked()throws Exception{
  Home h=(Home)startActivitySync(new android.content.Intent(getTargetContext(),Home.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK|android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK));
  ReaderAiProbe.run(this,h);
  StringBuilder text=new StringBuilder();
  for(int i=0;i<180;i++)text.append("Paragraph ").append(i).append(" in the document. 中文翻页测试\n\n");
  PaperEditor.Document d=new PaperEditor.Document(h.getCacheDir(),"linked"+System.nanoTime(),"test",text.toString());
  int count;
  try(android.graphics.pdf.PdfRenderer r=h.reader(d.currentPdf())){count=r.getPageCount();}
  if(count<3)throw new AssertionError("fixture");
  android.app.Dialog[] panel={null};
  runOnMainSync(()->{try{panel[0]=PaperEditor.previewLinked(h,d,0,null,0,1,0);}catch(Exception ex){throw new RuntimeException(ex);}});
  waitForIdleSync();
  android.view.View root=panel[0].getWindow().getDecorView(),next=seek(root,"下一页"),prev=seek(root,"上一页");
  if(next==null||prev==null)throw new AssertionError("missing controls");
  boolean[] detached={false};
  next.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener(){
   public void onViewDetachedFromWindow(android.view.View v){detached[0]=true;}
   public void onViewAttachedToWindow(android.view.View v){}
  });
  for(int target:new int[]{2,3,2,1,3}){
   runOnMainSync(()->{if(target==3&&seek(root,"1 / "+count)!=null)next.performClick();if(target==3||target==2&&seek(root,"1 / "+count)!=null)next.performClick();else prev.performClick();});
   boolean[] ok={false};
   for(int j=0;j<100&&!ok[0];j++){Thread.sleep(60);runOnMainSync(()->ok[0]=panel[0].isShowing()&&!detached[0]&&next.isAttachedToWindow()&&seek(root,target+" / "+count)!=null);}
   if(!ok[0])throw new AssertionError("linked page "+target+" detached="+detached[0]);
  }
  if(h.prefs.getInt("position:"+d.directory.getAbsolutePath(),-1)!=2)throw new AssertionError("resume page");
  if(Desk.matchPage(d.get(),"paragraph 179")<1)throw new AssertionError("search deep link");
  File file=d.currentPdf();Dialog[] flow={null};int[] selected={-1};
  runOnMainSync(()->{
   android.widget.EditText field=new android.widget.EditText(h);field.setText("abc def");field.setSelection(4,7);
   if(!"def".equals(WordTools.range(field)))throw new AssertionError("translation range");
   flow[0]=Reading.flow(h,file,1,count,i->selected[0]=i);
  });
  waitForIdleSync();
  runOnMainSync(()->{
   if(seek(flow[0].getWindow().getDecorView(),"返回翻页")==null)throw new AssertionError("continuous mode");
   android.widget.ListView pages=(android.widget.ListView)seek(flow[0].getWindow().getDecorView(),"连续阅读页面");
   if(pages.getCount()!=count)throw new AssertionError("missing PDF pages");
   pages.setSelection(count-1);
  });
  boolean[] loaded={false};
  for(int n=0;n<100&&!loaded[0];n++){
   Thread.sleep(60);
   runOnMainSync(()->{
    android.view.View last=seek(flow[0].getWindow().getDecorView(),"第 "+count+" 页，点按返回单页");
    if(last instanceof android.widget.ImageView&&((android.widget.ImageView)last).getDrawable()!=null){
     loaded[0]=true;last.performClick();
    }
   });
  }
  waitForIdleSync();
  runOnMainSync(()->{
   if(!loaded[0]||selected[0]!=count-1)throw new AssertionError("last page handoff");
   flow[0].dismiss();
  });
  waitForIdleSync();
  runOnMainSync(()->{panel[0].dismiss();h.finish();});
 }
 void ui(File doc)throws Exception{
  android.content.Intent intent=new android.content.Intent(getTargetContext(),Home.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK|android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
  Home h=(Home)startActivitySync(intent);snap(h,"HOME");
  File source=File.createTempFile("reader-",".pdf",h.getCacheDir());
  java.nio.file.Files.copy(doc.toPath(),source.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
  runOnMainSync(()->h.open(android.net.Uri.fromFile(source)));
  waitPage(h);snap(h,"PAGE");
  for(int i=0;i<50&&h.board.hits.isEmpty();i++){waitForIdleSync();Thread.sleep(100);}
  if(h.board.hits.isEmpty())throw new AssertionError("missing text hitboxes");
  runOnMainSync(()->h.footer.getChildAt(0).performClick());snap(h,"SELECT");
  runOnMainSync(()->h.mark("动名词作宾语",null));waitForIdleSync();Thread.sleep(350);
  runOnMainSync(()->{
   Board b=h.board;float x=b.page.left+b.selected.centerX()*b.s,y=b.page.top+b.selected.centerY()*b.s;
   event(b,0,x,y);event(b,2,x+b.page.width()*.2f,y+b.page.height()*.13f);event(b,1,x+b.page.width()*.2f,y+b.page.height()*.13f);
   if(b.x<.24f)throw new AssertionError("drag");
   b.scaleAt(x,y,1.1f);if(b.zoom<=1)throw new AssertionError("zoom");
  });snap(h,"MOVE");
  runOnMainSync(()->h.board.finish());Thread.sleep(250);waitPage(h);
  if(Engine.layers(h.copy,0).length()!=1)throw new AssertionError("layer save");
  runOnMainSync(()->{for(int j=0;j<h.footer.getChildCount();j++)if("画笔".contentEquals(h.footer.getChildAt(j).getContentDescription())){h.footer.getChildAt(j).performClick();return;}throw new AssertionError("missing pen");});waitForIdleSync();Thread.sleep(350);
  runOnMainSync(()->{
   Board b=h.board;
   for(int j=0;j<2;j++){
    float x=b.page.left+b.page.width()*.12f,y=b.page.top+b.page.height()*(.36f+.04f*j);
    event(b,0,x,y);event(b,2,x+b.page.width()*.45f,y);event(b,1,x+b.page.width()*.45f,y);
   }
   h.history(false);if(b.strokes.size()!=1)throw new AssertionError("undo");
   h.history(true);if(b.strokes.size()!=2)throw new AssertionError("redo");
  });snap(h,"INK");
  runOnMainSync(()->h.setRequestedOrientation(0));Thread.sleep(1400);snap(h,"WIDE");
  if(h.board.getWidth()<h.board.getHeight())throw new AssertionError("rotate");
  runOnMainSync(()->{h.home();h.open(android.net.Uri.fromFile(source));});
  waitPage(h);
  if(!h.dirty||Engine.layers(h.copy,0).length()!=1||Engine.layers(source,0).length()!=0)throw new AssertionError("draft recovery or original isolation");
  h.pdfDraft.save(null);source.delete();
  File multi=File.createTempFile("continuous-",".pdf",h.getCacheDir());
  try(PDDocument pages=new PDDocument()){
   for(int j=0;j<3;j++)pages.addPage(new PDPage());
   pages.save(multi);
  }
  runOnMainSync(()->{h.home();h.open(android.net.Uri.fromFile(multi));});
  waitPage(h);Board stable=h.board;
  runOnMainSync(()->{stable.zoom=1.2f;h.turn(1);h.turn(1);});
  for(int i=0;i<100&&h.page!=2;i++){Thread.sleep(100);waitForIdleSync();}
  if(h.page!=2||stable!=h.board||stable.zoom<1.1f)throw new AssertionError("continuous navigation");
  runOnMainSync(()->h.turn(-1));
  for(int i=0;i<100&&h.page!=1;i++){Thread.sleep(100);waitForIdleSync();}
  if(h.page!=1||stable!=h.board)throw new AssertionError("reverse navigation");
  runOnMainSync(()->{
   h.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
   if(h.nearby.size()!=0||!h.cachePaused||h.preview.isRecycled())throw new AssertionError("trim");
   h.turn(1);
  });
  for(int i=0;i<100&&h.page!=2;i++){Thread.sleep(100);waitForIdleSync();}
  if(h.page!=2||h.nearby.size()!=0||h.preview.isRecycled())throw new AssertionError("navigation after trim");
  multi.delete();
  runOnMainSync(()->h.finish());
 }
 void sample(File f)throws Exception{
  try(PDDocument doc=new PDDocument()){
   PDPage page=new PDPage();doc.addPage(page);
   try(PDPageContentStream ops=new PDPageContentStream(doc,page)){
    String[] lines={"UNIT  06      /      ENGLISH GRAMMAR","Non-finite verbs","01   Gerunds as objects","I enjoy playing badminton.","She finished reading the book.","02   Infinitives of purpose","He came here to study English.","03   Practice","We decided ____ (take) the train.","Do you mind ____ (open) the door?"};
    int[] y={730,667,589,541,502,361,310,208,150,110};
    for(int i=0;i<lines.length;i++){
     boolean strong=i==1||i==2||i==5||i==7;ops.beginText();ops.setFont(strong?PDType1Font.HELVETICA_BOLD:PDType1Font.HELVETICA,i==0?14:i==1?38:strong?23:20);
     ops.setNonStrokingColor(i==0?0.02f:.09f,i==0?.34f:.14f,i==0?.78f:.22f);ops.newLineAtOffset(54,y[i]);ops.showText(lines[i]);ops.endText();
    }
   }
   doc.save(f);
  }
 }
 boolean requireOffline,benchmark,tabletReview,uiAppearance; String restartPhase; public void onCreate(Bundle b){super.onCreate(b);requireOffline=b!=null&&"true".equals(b.getString("require_offline"));restartPhase=b==null?"":b.getString("restart_phase","");benchmark=b!=null&&"true".equals(b.getString("benchmark"));tabletReview=b!=null&&"true".equals(b.getString("tablet_review"));uiAppearance=b!=null&&"true".equals(b.getString("ui_appearance"));start();}
 void verifyOffline(android.content.Context ctx)throws Exception{if(!requireOffline)return;android.net.ConnectivityManager cm=(android.net.ConnectivityManager)ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);if(cm==null)throw new AssertionError("OFFLINE_NETWORK_STATE_UNAVAILABLE");for(int i=0;i<30;i++){android.net.Network active=cm.getActiveNetwork();android.net.NetworkCapabilities cap=active==null?null:cm.getNetworkCapabilities(active);if(active==null||cap==null||!cap.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)){android.util.Log.i("PaperProbe","PAPER_OFFLINE_NETWORK_OK");return;}Thread.sleep(1000);}throw new AssertionError("OFFLINE_NETWORK_STILL_ACTIVE");}
 interface ProbeStep{void run()throws Exception;}
 static void probe(String name,StringBuilder failures,ProbeStep step){try{step.run();android.util.Log.i("PaperProbe",name+" PASS");}catch(Throwable e){String error=name+" FAIL: "+android.util.Log.getStackTraceString(e);android.util.Log.e("PaperProbe",error);failures.append(error).append("\n");}}
 public void onStart(){
  Bundle result=new Bundle();
  try{
   android.content.Context ctx=getTargetContext(); verifyOffline(ctx);
   com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx);PaperRegions.assets=ctx.getAssets();
   if("linked".equals(restartPhase)){linked();result.putString("status","PAPER_LINKED_OK");finish(0,result);return;}
   if("seed".equals(restartPhase)){T02RestartProbe.writeRestart(this,ctx);result.putString("status","PAPER_RESTART_SEED_OK");finish(0,result);return;}
   if("verify".equals(restartPhase)){T02RestartProbe.verifyRestart(this,ctx);result.putString("status","PAPER_RESTART_VERIFY_OK");finish(0,result);return;}
   if(uiAppearance){AppearanceProbe.run(this,ctx);result.putString("status","PAPER_UI_APPEARANCE_OK");finish(0,result);return;}
   if(tabletReview){TabletReviewProbe.run(this,ctx);result.putString("status","PAPER_TABLET_REVIEW_OK");finish(0,result);return;}
   if(benchmark){RecognitionBatchProbe.run(ctx);result.putString("status","PAPER_BATCH_100_OK");finish(0,result);return;}
   File root=ctx.getCacheDir();
   File a=new File(root,"a.pdf"),b=new File(root,"b.pdf"),c=new File(root,"c.pdf");
   try(PDDocument doc=new PDDocument()){
    PDPage page=new PDPage();doc.addPage(page);
    try(PDPageContentStream ops=new PDPageContentStream(doc,page)){
     ops.beginText();ops.setFont(PDType1Font.HELVETICA,18);ops.newLineAtOffset(30,700);ops.showText("hello");ops.endText();
    }
    doc.save(a);
   }
   Bitmap pic=Bitmap.createBitmap(80,90,Bitmap.Config.ARGB_8888);pic.eraseColor(Color.BLUE);
   Engine.overlay(a,0,pic,b,"{\"kind\":\"image\"}",pic);
   Engine.text(b,0,0,"world",c);
   if(!Engine.text(c,0,-1,null,null).contains("world")||Engine.layers(c,0).length()!=1||Engine.picture(c,0,0).getWidth()!=80)throw new AssertionError();
   Engine.remove(c,0,0,b);
   if(Engine.layers(b,0).length()!=0||!Engine.text(b,0,-1,null,null).contains("world"))throw new AssertionError();
   testMcp(b,pic);sample(a);ui(a);
   StringBuilder failures=new StringBuilder();
   probe("store",failures,()->PaperStoreProbe.run(ctx));
   probe("recognition",failures,()->RecognitionProbe.run(ctx));
   probe("recognition-image",failures,()->RecognitionImageProbe.run(ctx));
   probe("editor",failures,()->PaperEditorProbe.run(ctx));
   probe("sync",failures,()->PaperSyncProbe.run(ctx));
   probe("knowledge",failures,()->{try(PaperStore db=new PaperStore(ctx,"paper-ci-knowledge.db")){KnowledgeProbe.run(db,"synthetic-"+java.util.UUID.randomUUID());}});
   probe("visual-edit",failures,()->PaperVisualEditProbe.run(ctx));
   probe("book-text",failures,()->BookTextProbe.run(ctx));
   probe("rich-pdf",failures,()->RichProbe.run(ctx));
   probe("media-attachments",failures,()->MediaProbe.run(ctx));
   probe("management",failures,()->ManagementProbe.run(ctx));
   probe("model-api",failures,()->PaperModelAiProbe.run(ctx));
   probe("workspace-mcp",failures,()->WorkspaceMcpProbe.run());
   probe("workspace-backend",failures,()->PaperWorkspaceBackendProbe.run(ctx));
   probe("ink",failures,()->InkProbe.run(ctx));
   probe("intake-ui",failures,()->IntegrationProbe.run(this,ctx));
   if(failures.length()>0)throw new AssertionError(failures.toString());
   result.putString("status","PAPER_ENGINE_OK PAPER_MCP_OK PAPER_UI_OK PAPER_MODULES_OK"+(requireOffline?" PAPER_OFFLINE_NETWORK_OK":""));
  }catch(Throwable e){result.putString("status",android.util.Log.getStackTraceString(e));}
  finish(0,result);
 }
}

