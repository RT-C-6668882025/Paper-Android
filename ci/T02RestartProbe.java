package studio.paper.workspace;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;

/** Exact T02: UI touch each of eight pages, duplicate non-toggle submissions,
 * real review edits, then verify persisted entries and rendered highlights in a
 * separate instrumentation process after adb force-stop. */
final class T02RestartProbe {
 static final String MARKER="paper-ci-t02-eight.json";
 static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static void fixture(File f)throws Exception{
  try(PDDocument doc=new PDDocument()){
   for(int rotation:new int[]{0,90,180,270}){
    PDPage nativePage=new PDPage(new PDRectangle(400,500));nativePage.setRotation(rotation);doc.addPage(nativePage);
    try(PDPageContentStream out=new PDPageContentStream(doc,nativePage)){
     for(int y:new int[]{390,170}){
      out.beginText();out.setFont(PDType1Font.HELVETICA,28);out.newLineAtOffset(70,y);out.showText("reluctant");out.endText();
     }
    }
    PDPage scan=new PDPage(new PDRectangle(400,500));scan.setRotation(rotation);doc.addPage(scan);
    Bitmap bitmap=Bitmap.createBitmap(800,1000,Bitmap.Config.ARGB_8888);
    try{
     bitmap.eraseColor(Color.WHITE);Canvas canvas=new Canvas(bitmap);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(56);
     canvas.drawText("reluctant",140,220,paint);canvas.drawText("reluctant",140,660,paint);canvas.drawText("中文测试",140,780,paint);
     try(PDPageContentStream out=new PDPageContentStream(doc,scan)){out.drawImage(LosslessFactory.createFromImage(doc,bitmap),0,0,400,500);}
    }finally{bitmap.recycle();}
   }
   doc.getDocumentInformation().setTitle("T02-"+UUID.randomUUID());doc.save(f);
  }
 }
 static List<PaperRecognition.Word> targets(Home h,int page)throws Exception{
  require(h.intake.recognized.rotation==(page/2)*90,"wrong recognition rotation at page "+page);
  ArrayList<PaperRecognition.Word> words=new ArrayList<>();
  for(PaperRecognition.Word w:h.intake.recognized.words)if("reluctant".equalsIgnoreCase(w.text))words.add(w);
  words.sort(Comparator.comparingDouble(w->w.rect.centerY()));
  require(words.size()==2,"expected two repeated words at page "+page+", got "+words.size());
  require(words.get(0).rect.centerY()<.38f&&words.get(1).rect.centerY()>.52f&&words.get(1).rect.centerY()<.82f,"wrong first/second geometry page "+page);
  require(!words.get(0).id.equals(words.get(1).id),"identical repeated occurrence identity");
  return words;
 }
 static JSONArray entries(Home h,String ws,String version)throws Exception{
  JSONArray out=new JSONArray(),rows=h.intake.store.listBlocks(ws,false);
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);JSONArray refs=h.intake.store.getSources(row.getString("block_id"));
   boolean belongs=false;for(int j=0;j<refs.length();j++)if(version.equals(refs.getJSONObject(j).optString("version_id")))belongs=true;
   if(belongs){require(refs.length()==1,"fixture source must have exactly one anchor");out.put(new JSONObject().put("block",row).put("anchor",refs.getJSONObject(0)));}
  }
  return out;
 }
 static JSONObject onlyPage(Home h,String ws,String vid,int page)throws Exception{
  JSONArray rows=entries(h,ws,vid);JSONObject found=null;
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);if(row.getJSONObject("anchor").getInt("page")==page){require(found==null,"duplicate page "+page);found=row;}
  }
  return found;
 }
 static void drain(Probe p,Home h)throws Exception{
  h.work.submit(()->{}).get(45,TimeUnit.SECONDS);p.waitForIdleSync();
 }
 static void review(Probe p,Home h,JSONObject draft,String corrected)throws Exception{
  String id=draft.getString("block_id");
  p.runOnMainSync(()->h.intake.reviewOne(draft));
  IntegrationProbe.await(p,()->IntegrationProbe.find(p.getUiAutomation().getRootInActiveWindow(),"",true)!=null,"T02 review editor");
  AccessibilityNodeInfo edit=IntegrationProbe.find(p.getUiAutomation().getRootInActiveWindow(),"",true);
  Bundle set=new Bundle();set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,corrected);
  require(edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,set),"review edit failed");
  AccessibilityNodeInfo confirm=IntegrationProbe.find(p.getUiAutomation().getRootInActiveWindow(),"确认入库",false);
  require(confirm!=null&&confirm.performAction(AccessibilityNodeInfo.ACTION_CLICK),"review confirm failed");
  IntegrationProbe.await(p,()->"confirmed".equals(h.intake.store.getBlock(id).getString("status")),"T02 confirm persisted");
 }
 static void checkBlock(JSONObject row,String correction)throws Exception{
  require("confirmed".equals(row.getString("status")),"not confirmed");
  require(correction.equals(row.getString("text"))&&"reluctant".equalsIgnoreCase(row.getString("original_text")),"source text was overwritten or correction lost");
 }
 static void writeRestart(Probe p,Context ctx)throws Exception{
  File raw=File.createTempFile("paper-t02-eight-",".pdf",ctx.getCacheDir());fixture(raw);
  Home h=IntegrationProbe.activity(p,ctx);
  try{
   p.runOnMainSync(()->h.open(Uri.fromFile(raw)));
   IntegrationProbe.await(p,()->!h.busy&&h.preview!=null&&h.intake.available(),"T02 managed document");
   require(h.count==8,"fixture must have eight pages");
   String vid=h.intake.versionId,ws=h.intake.workspaceId;
   require(entries(h,ws,vid).length()==0,"unexpected prior fixture entries");
   p.runOnMainSync(()->h.intake.toggle());require(h.intake.enabled,"could not enable recognition");
   JSONArray expected=new JSONArray();
   for(int pg=0;pg<8;pg++){
    final int page=pg;
    if(page!=0)p.runOnMainSync(()->h.turn(1));
    IntegrationProbe.await(p,()->{
     if(h.page==page&&!h.intake.recognitionFailure.isEmpty())throw new AssertionError("T02 p"+page+": "+h.intake.recognitionFailure);
     return h.page==page&&h.intake.recognizedPage==page&&h.intake.recognized!=null;
    },"T02 recognized page "+page);
    List<PaperRecognition.Word> words=targets(h,page);PaperRecognition.Word second=words.get(1);
    RectF first=new RectF(words.get(0).rect),last=IntegrationProbe.tapSecond(p,h);
    IntegrationProbe.same(second.rect,last);
    // GestureDetector confirms a single tap only after the double-tap window.
    // The worker barrier alone can finish before the callback has enqueued its write.
    IntegrationProbe.await(p,()->onlyPage(h,ws,vid,page)!=null,"T02 real touch persisted page "+page);
    drain(p,h);
    JSONObject before=onlyPage(h,ws,vid,page);require(before!=null,"real touch failed page "+page);
    String id=before.getJSONObject("block").getString("block_id"),aid=before.getJSONObject("anchor").getString("anchor_id");
    // A point tap is intentionally a toggle. Retry the application's non-toggle
    // selection submission with the exact same word identity twice instead.
    for(int attempt=0;attempt<2;attempt++){
     p.runOnMainSync(()->h.intake.add(Collections.singletonList(second),null,false));drain(p,h);
     JSONObject current=onlyPage(h,ws,vid,page);require(current!=null&&id.equals(current.getJSONObject("block").getString("block_id"))&&aid.equals(current.getJSONObject("anchor").getString("anchor_id")),"retry changed draft/anchor id at page "+page);
     require(entries(h,ws,vid).length()==page+1,"duplicate submission created extra entry at page "+page);
    }
    JSONObject anchor=before.getJSONObject("anchor");JSONArray rects=new JSONArray(anchor.getString("rects"));
    require(rects.length()==1,"anchor must contain one word");
    IntegrationProbe.same(last,PaperIntake.rect(rects.getJSONArray(0)));
    String correction="reluctant corrected page "+(page+1);
    review(p,h,before.getJSONObject("block"),correction);
    JSONObject confirmed=h.intake.store.getBlock(id);checkBlock(confirmed,correction);
    require(entries(h,ws,vid).length()==page+1,"confirmation created extra entry");
    expected.put(new JSONObject().put("page",page).put("rotation",(page/2)*90).put("block_id",id).put("anchor_id",aid).put("correction",correction).put("revision",confirmed.getLong("revision")).put("first",PaperIntake.rect(first)).put("second",PaperIntake.rect(last)));
    android.util.Log.i("PaperProbe","T02_SEED page="+page+" kind="+(page%2==0?"native":"scan")+" rotation="+((page/2)*90)+" touch=PASS duplicate_retries=2 correction=PASS");
   }
   require(entries(h,ws,vid).length()==8,"T02 final count must be eight");
   // Preserve the previous force-stop coverage for vector annotations, away from either word.
   PaperInk.load(h.intake.store,vid,0).addStroke(PaperInk.Mode.PEN,Color.BLUE,.01f,Arrays.asList(new PaperInk.Sample(.8f,.05f,.4f),new PaperInk.Sample(.9f,.1f,1f)));
   JSONObject marker=new JSONObject().put("version_id",vid).put("workspace_id",ws).put("sha256",h.intake.store.getVersion(vid).getString("sha256")).put("expected",expected);
   try(FileOutputStream out=new FileOutputStream(new File(ctx.getFilesDir(),MARKER))){out.write(marker.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
  }finally{p.runOnMainSync(h::finish);p.waitForIdleSync();raw.delete();}
 }
 static int pixel(Board b,Bitmap drawn,RectF canonical,int rotation){
  RectF display=PaperRecognition.toDisplay(canonical,rotation);
  int x=Math.round(b.page.left+display.centerX()*b.page.width()),y=Math.round(b.page.top+display.centerY()*b.page.height());
  require(x>=0&&y>=0&&x<drawn.getWidth()&&y<drawn.getHeight(),"highlight center outside actual view");
  return drawn.getPixel(x,y);
 }
 static boolean green(int rgb){return Color.green(rgb)-Color.red(rgb)>22&&Color.green(rgb)-Color.blue(rgb)>12;}
 static void verifyPixels(Probe p,Home h,RectF first,RectF second,int rotation){
  int[] pixels=new int[2];p.runOnMainSync(()->{
   Board board=h.board;board.layoutPage();
   Bitmap bitmap=Bitmap.createBitmap(board.getWidth(),board.getHeight(),Bitmap.Config.ARGB_8888);
   try{board.draw(new Canvas(bitmap));pixels[0]=pixel(board,bitmap,first,rotation);pixels[1]=pixel(board,bitmap,second,rotation);}finally{bitmap.recycle();}
  });
  require(!green(pixels[0])&&green(pixels[1]),"actual board pixel highlight expected green only at second occurrence: "+Integer.toHexString(pixels[0])+"/"+Integer.toHexString(pixels[1]));
 }
 static void verifyRestart(Probe p,Context ctx)throws Exception{
  File marker=new File(ctx.getFilesDir(),MARKER);
  JSONObject m=new JSONObject(new String(java.nio.file.Files.readAllBytes(marker.toPath()),StandardCharsets.UTF_8));
  String vid=m.getString("version_id"),ws=m.getString("workspace_id");JSONArray expected=m.getJSONArray("expected");
  Home h=IntegrationProbe.activity(p,ctx);
  try{
   require(expected.length()==8&&entries(h,ws,vid).length()==8,"after process restart expected exactly eight entries");
   require(m.getString("sha256").equals(h.intake.store.getVersion(vid).getString("sha256")),"source hash changed");
   h.intake.store.openOriginal(vid);require(PaperInk.load(h.intake.store,vid,0).strokes().size()==1,"vector annotation lost after process restart");HashSet<String> ids=new HashSet<>();
   for(int i=0;i<8;i++){
    JSONObject e=expected.getJSONObject(i);final int page=e.getInt("page"),rotation=e.getInt("rotation");
    JSONObject row=onlyPage(h,ws,vid,page);require(row!=null,"missing persisted entry page "+page);
    JSONObject b=row.getJSONObject("block"),a=row.getJSONObject("anchor");
    require(ids.add(b.getString("block_id"))&&e.getString("block_id").equals(b.getString("block_id"))&&e.getString("anchor_id").equals(a.getString("anchor_id"))&&e.getLong("revision")==b.getLong("revision"),"persisted identity/revision mismatch page "+page);
    checkBlock(b,e.getString("correction"));
    RectF first=PaperIntake.rect(e.getJSONArray("first")),second=PaperIntake.rect(e.getJSONArray("second"));JSONArray rects=new JSONArray(a.getString("rects"));
    require(rects.length()==1,"wrong anchor rect count");IntegrationProbe.same(second,PaperIntake.rect(rects.getJSONArray(0)));
    p.runOnMainSync(()->h.openSourceAnchor(a));
    IntegrationProbe.await(p,()->h.page==page&&h.preview!=null&&h.intake.highlight.size()==1&&vid.equals(h.intake.versionId),"T02 reopened page "+page);
    require(h.intake.rotation==rotation,"wrong source display rotation page "+page);
    IntegrationProbe.same(second,h.intake.highlight.get(0));
    // Wait for the real view to have a measured layout, then draw it synchronously.
    IntegrationProbe.await(p,()->h.board!=null&&h.board.isLaidOut()&&h.board.getWidth()>0&&h.board.getHeight()>0,"T02 reopened board layout "+page);
    verifyPixels(p,h,first,second,rotation);
    android.util.Log.i("PaperProbe","T02_VERIFY page="+page+" rotation="+rotation+" exact_anchor=PASS rendered_second_only=PASS");
   }
   require(ids.size()==8&&entries(h,ws,vid).length()==8,"final persisted count");
   marker.delete();
  }finally{p.runOnMainSync(h::finish);p.waitForIdleSync();}
 }
}
