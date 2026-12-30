package studio.paper.workspace;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.net.Uri;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.json.*;
import java.io.*;
import java.util.*;
/** Real activity path from immutable source through touch selection, correction, reopen, and source highlight. */
final class IntegrationProbe {
 interface Condition {boolean ready()throws Exception;}
 static void await(Probe p,Condition c,String label)throws Exception{
  await(p,c,label,45000);
 }
 static void await(Probe p,Condition c,String label,long timeout)throws Exception{
  long end=SystemClock.uptimeMillis()+timeout;
  while(SystemClock.uptimeMillis()<end){p.waitForIdleSync();if(c.ready())return;Thread.sleep(140);}
  throw new AssertionError(label+" timed out");
 }
 static void fixture(File f)throws Exception{
  try(PDDocument doc=new PDDocument()){
   PDPage nativePage=new PDPage();doc.addPage(nativePage);
   try(PDPageContentStream s=new PDPageContentStream(doc,nativePage)){
    for(int y:new int[]{690,350}){s.beginText();s.setFont(PDType1Font.HELVETICA,30);s.newLineAtOffset(90,y);s.showText("reluctant");s.endText();}
   }
   PDPage scan=new PDPage();scan.setRotation(90);doc.addPage(scan);
   Bitmap b=Bitmap.createBitmap(1200,1600,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(Color.WHITE);
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(60);p.setTypeface(Typeface.DEFAULT_BOLD);
   c.drawText("reluctant",155,340,p);c.drawText("中英试卷",155,620,p);c.drawText("reluctant",155,1120,p);
   try(PDPageContentStream s=new PDPageContentStream(doc,scan)){s.drawImage(LosslessFactory.createFromImage(doc,b),0,0,scan.getMediaBox().getWidth(),scan.getMediaBox().getHeight());}
   b.recycle();doc.save(f);
  }
 }
 static PaperRecognition.Word target(Home h){
  List<PaperRecognition.Word> words=new ArrayList<>();
  for(PaperRecognition.Word w:h.intake.recognized.words)if("reluctant".equalsIgnoreCase(w.text))words.add(w);
  words.sort(Comparator.comparingDouble(w->w.rect.centerY()));
  if(words.size()!=2)throw new AssertionError("expected 2 reluctant, saw "+words.size()+" at page "+h.page);
  return words.get(1);
 }
 static void clickSelection(Home h,String name){
  View action=TabletReviewProbe.text(h.recognitionRow,name);
  if(action==null||!action.isShown()||!action.isEnabled()||!action.performClick())
   throw new AssertionError("missing selection action: "+name);
 }
 static RectF tapSecond(Probe p,Home h)throws Exception{return tapSecond(p,h,false);}
 static RectF tapSecond(Probe p,Home h,boolean direct)throws Exception{
  PaperRecognition.Word w=target(h);RectF expected=new RectF(w.rect);
  p.runOnMainSync(()->{
   RectF display=h.intake.display(w.rect);Board b=h.board;b.layoutPage();float x=b.page.left+display.centerX()*b.page.width(),y=b.page.top+display.centerY()*b.page.height();
   p.event(b,MotionEvent.ACTION_DOWN,x,y);p.event(b,MotionEvent.ACTION_UP,x,y);
  });
  await(p,()->!h.intake.span.isEmpty(),"transient selection");
  if(blockForPage(h,h.page)!=null)throw new AssertionError("tap persisted before excerpt");
  p.runOnMainSync(()->{
   if(h.pageText.tints.isEmpty()||h.pageText.field.getText().getSpanStart(h.pageText.tints.get(0))<0)throw new AssertionError("word to line");
   if(h.intake.bubble==null||!h.intake.bubble.isShowing())throw new AssertionError("missing inline actions");
   h.intake.copySelection();
   clickSelection(h,direct?"摘录":"存草稿");
  });
  return expected;
 }
 static JSONObject blockForPage(Home h,int pg)throws Exception{
  JSONArray items=h.intake.store.listBlocks(h.intake.workspaceId,false);
  for(int i=0;i<items.length();i++){JSONObject b=items.getJSONObject(i);JSONArray refs=h.intake.store.getSources(b.getString("block_id"));for(int j=0;j<refs.length();j++)if(h.intake.versionId.equals(refs.getJSONObject(j).optString("version_id"))&&refs.getJSONObject(j).optInt("page")==pg)return b;}
  return null;
 }
 static void same(RectF a,RectF b){if(Math.abs(a.left-b.left)>.004||Math.abs(a.top-b.top)>.004||Math.abs(a.right-b.right)>.004||Math.abs(a.bottom-b.bottom)>.004)throw new AssertionError("wrong source rectangle "+a+" != "+b);}
 static AccessibilityNodeInfo find(AccessibilityNodeInfo root,String label,boolean edit){
  if(root==null)return null;
  if(edit&&"android.widget.EditText".contentEquals(root.getClassName()==null?"":root.getClassName())||!edit&&label.contentEquals(root.getText()==null?"":root.getText()))return root;
  for(int i=0;i<root.getChildCount();i++){AccessibilityNodeInfo found=find(root.getChild(i),label,edit);if(found!=null)return found;}return null;
 }
 static Home activity(Probe p,Context ctx){return (Home)p.startActivitySync(new Intent(ctx,Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));}
 static JSONObject seed(Probe p,Context ctx)throws Exception{
  File raw=File.createTempFile("paper-t02-ui-",".pdf",ctx.getCacheDir());fixture(raw);
  Home h=activity(p,ctx);
  p.runOnMainSync(()->h.open(Uri.fromFile(raw)));
  await(p,()->!h.busy&&h.preview!=null&&h.intake.available(),"managed original");
  p.runOnMainSync(()->h.intake.toggle());
  if(!h.intake.enabled)throw new AssertionError("intake did not enable");
  await(p,()->{if(!h.intake.recognitionFailure.isEmpty())throw new AssertionError("native recognition: "+h.intake.recognitionFailure);return h.intake.recognizedPage==0&&h.intake.recognized!=null;},"native recognition");
  await(p,()->h.pageText!=null&&h.pageText.isShown()&&h.pageText.field.getHeight()>0&&h.pageText.text().contains("reluctant"),"inline full text");
  {
   PaperRecognition.Page snap=h.pageText.data;
   String line=snap.lines.get(0).text;
   File multilingual=File.createTempFile("paper-script-", ".pdf",h.getCacheDir());
   try(PaperEditor.Renderer test=new PaperEditor.Renderer()){
    for(int cp=0x250;cp<=0x2af;cp++)if(test.glyph(String.valueOf((char)cp)).face==null)throw new AssertionError("IPA "+cp);
    for(String cluster:new String[]{"👍🏽","👨‍👩‍👧‍👦","🇨🇳","é","1️⃣"})
     if(test.end(cluster,0)!=cluster.length())throw new AssertionError("split "+cluster);
    test.text("英语 /ˈɪŋɡlɪʃ/ 日本語 한국어 ✔ ✘ ❤️ 🌚 🤓 ✅ 👩🏽‍💻",13,false);
    test.text("العربية हिन्दी ไทย",13,false);
    if(PaperEditor.Renderer.typeface()==android.graphics.Typeface.DEFAULT)throw new AssertionError("language assets not loaded");
    for(String sample:new String[]{"مرحبا بالعالم","שלום עולם","বাংলা নমস্কার","ไทย สวัสดี","한국어 안녕하세요","မြန်မာ မင်္ဂလာပါ","தமிழ் வணக்கம்"}){
     for(String unit:test.wrap(sample,511,13))if(unit.isEmpty())throw new AssertionError("empty language run");
     test.text(sample,13,false);
    }test.text("fallback "+new String(Character.toChars(0x10ffff)),13,false);
    test.finish(multilingual);
   }
   try(PDDocument rendered=PDDocument.load(multilingual)){
    if(rendered.getNumberOfPages()!=1)throw new AssertionError("multilingual PDF");
   }finally{multilingual.delete();}
   PaperEditor.Document result=PaperEditor.Document.fromRecognition(h.composerRoot(),h.intake.store,h.intake.workspaceId,h.intake.versionId,0,"OCR to PDF test",line,snap,new int[]{0},new int[]{line.length()});
   String block=result.get().getJSONArray("blocks").getJSONObject(0).getString("block_id");
   if(result.currentPdf().length()==0||result.getSources(h.intake.store,block).length()!=1)throw new AssertionError("missing PDF or source");
   result.updateAnchoredBlock(result.revision(),block,"corrected phrase");
   if(!result.markdown().contains("corrected phrase")||result.getSources(h.intake.store,block).getJSONObject(0).getInt("page")!=0)throw new AssertionError("edit lost source");
   Mcp.Library libraryProbe=new Mcp.Library(h.composerRoot(),false);
   if(libraryProbe.call("list_documents",Mcp.obj()).toString().contains(result.id))throw new AssertionError("preview leaked");
   try{libraryProbe.call("read_blocks",Mcp.obj("document_id",result.id));throw new AssertionError("preview readable");}catch(SecurityException ok){}
   try{result.confirmReview(result.revision()," ");throw new AssertionError("blank name accepted");}catch(java.io.IOException ok){}
   result.confirmReview(result.revision(),"英语复习");if(!"英语复习".equals(result.get().optString("library_name")))throw new AssertionError("library name");long confirmedRevision=result.revision();
   result.confirmReview(confirmedRevision,"英语复习");if(result.revision()!=confirmedRevision)throw new AssertionError("duplicate confirmation");
   if(!libraryProbe.call("search",Mcp.obj("query","corrected phrase")).toString().contains(result.id))throw new AssertionError("library discovery");
   Mcp.Library otherScope=new Mcp.Library(h.composerRoot(),false,null,"另一个库");
   try{otherScope.call("read_blocks",Mcp.obj("document_id",result.id));throw new AssertionError("cross-library read");}catch(SecurityException ok){}
   JSONObject params=Mcp.obj("document_id",result.id,"block_id",block,"text","reviewed","expected_revision",result.revision(),"operation_id",java.util.UUID.randomUUID().toString());
   if(!libraryProbe.call("read_blocks",params).toString().contains("corrected phrase")||libraryProbe.call("get_sources",params).getJSONArray("items").length()!=1)throw new AssertionError("library read");
   try{libraryProbe.call("update_block",params);throw new AssertionError("readonly");}catch(SecurityException ok){}
   Mcp.Library writer=new Mcp.Library(h.composerRoot(),true);
   writer.call("update_block",params);if(!result.markdown().contains("reviewed"))throw new AssertionError("library write");
   writer.revoked=true;try{writer.call("list_documents",Mcp.obj());throw new AssertionError("revocation");}catch(SecurityException ok){}
  }
  if(!"24. give up 放弃".equals(PageText.clean("24.give up放弃")))throw new AssertionError("numbered bilingual formatting");
  p.snap(h,"FULLTEXT");
  PaperRecognition.Word pressed=target(h);
  float[] xy=new float[2];
  p.runOnMainSync(()->{
   Board b=h.board;b.layoutPage();RectF d=h.intake.display(pressed.rect);
   xy[0]=b.page.left+d.centerX()*b.page.width();xy[1]=b.page.top+d.centerY()*b.page.height();
   p.event(b,MotionEvent.ACTION_DOWN,xy[0],xy[1]);
  });
  Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+300);
  p.runOnMainSync(()->{
   p.event(h.board,MotionEvent.ACTION_UP,xy[0],xy[1]);
   if(h.intake.span.isEmpty()||h.footer.getVisibility()!=android.view.View.GONE)throw new AssertionError("long press did not enter focused selection");
   Board live=h.board;
   RectF tip=h.intake.display(pressed.rect);
   float rx=live.page.left+tip.right*live.page.width(),ry=live.page.top+tip.bottom*live.page.height()+h.dp(5);
   p.event(live,MotionEvent.ACTION_DOWN,rx,ry);
   if(h.intake.handle==0)throw new AssertionError("no handle");
   p.event(live,MotionEvent.ACTION_MOVE,rx-1,ry);
   p.event(live,MotionEvent.ACTION_UP,rx-1,ry);
   if(h.intake.handle!=0||h.intake.span.isEmpty())throw new AssertionError("grip lost");
   h.intake.all();
   if(h.intake.span.size()!=h.intake.recognized.words.size())throw new AssertionError("select all");
   clickSelection(h,"取消");
   if(!h.intake.span.isEmpty())throw new AssertionError("selection did not cancel");
  });
  RectF first=tapSecond(p,h,true);await(p,()->blockForPage(h,0)!=null&&"confirmed".equals(blockForPage(h,0).optString("status")),"explicit excerpt");
  p.runOnMainSync(()->h.turn(1));
  await(p,()->{if(!h.intake.recognitionFailure.isEmpty())throw new AssertionError("rotated OCR: "+h.intake.recognitionFailure);return h.intake.recognizedPage==1&&h.intake.recognized!=null;},"rotated OCR",120000);
  RectF second=tapSecond(p,h);await(p,()->blockForPage(h,1)!=null,"OCR touch draft");
  JSONObject draft=blockForPage(h,1);String id=draft.getString("block_id");
  p.runOnMainSync(()->h.intake.reviewOne(draft));
  await(p,()->find(p.getUiAutomation().getRootInActiveWindow(),"",true)!=null,"correction EditText");
  AccessibilityNodeInfo edit=find(p.getUiAutomation().getRootInActiveWindow(),"",true);
  Bundle set=new Bundle();set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"reluctant corrected");
  if(!edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,set))throw new AssertionError("correction input");
  AccessibilityNodeInfo confirm=find(p.getUiAutomation().getRootInActiveWindow(),"确认入库",false);
  if(confirm==null||!confirm.performAction(AccessibilityNodeInfo.ACTION_CLICK))throw new AssertionError("confirm button");
  await(p,()->"confirmed".equals(h.intake.store.getBlock(id).optString("status")),"confirmed persisted");
  JSONObject b=h.intake.store.getBlock(id);if(!"reluctant corrected".equals(b.getString("text"))||!"reluctant".equalsIgnoreCase(b.getString("original_text")))throw new AssertionError("original vs corrected");
  JSONObject anchor0=h.intake.store.getSources(blockForPage(h,0).getString("block_id")).getJSONObject(0);
  JSONObject anchor1=h.intake.store.getSources(id).getJSONObject(0);
  String vid=h.intake.versionId;String sha=h.intake.store.getVersion(vid).getString("sha256");
  // Save an actual vector mark on the original and export a PDF snapshot without touching source bytes.
  PaperInk ink=PaperInk.load(h.intake.store,vid,0);
  ink.addStroke(PaperInk.Mode.PEN,Color.BLUE,.01f,Arrays.asList(new PaperInk.Sample(.2f,.1f,.4f),new PaperInk.Sample(.65f,.14f,1f)));
  File original=h.intake.store.openOriginal(vid),export=PaperAnnotationExport.snapshot(ctx,h.intake.store,vid,original);
  try{if(export.equals(original)||Engine.layers(export,0).length()<1||Engine.text(export,0,-1,null,null).stream().noneMatch(x->x.contains("reluctant")))throw new AssertionError("ink snapshot or searchable source lost");h.intake.store.openOriginal(vid);}finally{if(!export.equals(original))export.delete();}
  JSONObject marker=new JSONObject().put("vid",vid).put("sha",sha).put("block_id",id).put("anchor0",anchor0).put("anchor1",anchor1).put("first",PaperIntake.rect(first)).put("second",PaperIntake.rect(second));
  p.runOnMainSync(h::finish);p.waitForIdleSync();raw.delete();
  return marker;
 }
 static void verify(Probe p,Context ctx,JSONObject m)throws Exception{
  JSONObject anchor0=m.getJSONObject("anchor0"),anchor1=m.getJSONObject("anchor1");String vid=m.getString("vid");
  RectF first=PaperIntake.rect(m.getJSONArray("first")),second=PaperIntake.rect(m.getJSONArray("second"));
  Home reopened=activity(p,ctx);
  try{
   p.runOnMainSync(()->reopened.openSourceAnchor(anchor0));
   await(p,()->reopened.preview!=null&&reopened.intake.highlight.size()==1&&reopened.page==0,"native source return");
   same(first,reopened.intake.highlight.get(0));p.snap(reopened,"SOURCE_NATIVE");
   p.runOnMainSync(()->reopened.openSourceAnchor(anchor1));
   await(p,()->reopened.preview!=null&&reopened.intake.highlight.size()==1&&reopened.page==1,"OCR source return");
   same(second,reopened.intake.highlight.get(0));p.snap(reopened,"SOURCE_SCAN");
   if(!m.getString("sha").equals(reopened.intake.store.getVersion(vid).getString("sha256")))throw new AssertionError("source changed");
   reopened.intake.store.openOriginal(vid);
   JSONObject block=reopened.intake.store.getBlock(m.getString("block_id"));
   if(!"reluctant corrected".equals(block.getString("text"))||!"reluctant".equalsIgnoreCase(block.getString("original_text")))throw new AssertionError("correction not retained");
   if(PaperInk.load(reopened.intake.store,vid,0).strokes().size()!=1)throw new AssertionError("ink not retained");
   p.runOnMainSync(()->{if(!reopened.intake.enabled)reopened.intake.toggle();});
   await(p,()->reopened.pageText!=null&&reopened.pageText.data!=null&&reopened.pageText.isShown(),"scan text panel",120000);
   String check="校对 "+java.util.UUID.randomUUID();
   p.runOnMainSync(()->{reopened.pageText.field.append(check);reopened.pageText.save();});
   await(p,()->!reopened.pageText.writing,"note written");
   JSONArray entries=reopened.intake.store.listBlocks(reopened.intake.workspaceId,false);
   boolean found=false;
   for(int n=0;n<entries.length();n++){
    JSONObject note=entries.getJSONObject(n);
    if(note.optString("text").endsWith(check)&&"confirmed".equals(note.optString("status"))){
     JSONArray links=reopened.intake.store.getSources(note.getString("block_id"));
     found=links.length()>0&&vid.equals(links.getJSONObject(0).optString("version_id"))&&links.getJSONObject(0).getInt("page")==1;
    }
   }
   if(!found)throw new AssertionError("full text provenance");
   p.runOnMainSync(()->{reopened.turn(-1);});
   await(p,()->reopened.page==0&&reopened.pageText.data!=null,"back to first");
   p.runOnMainSync(()->reopened.turn(1));
   await(p,()->reopened.page==1&&reopened.pageText.text().endsWith(check),"retained correction",120000);
  }finally{p.runOnMainSync(reopened::finish);}
 }
 static void run(Probe p,Context ctx)throws Exception{verify(p,ctx,seed(p,ctx));}
 static void writeRestart(Probe p,Context ctx)throws Exception{
  JSONObject m=seed(p,ctx);File marker=new File(ctx.getFilesDir(),"paper-ci-restart.json");
  try(FileOutputStream out=new FileOutputStream(marker)){out.write(m.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));out.getFD().sync();}
 }
 static void verifyRestart(Probe p,Context ctx)throws Exception{
  File mark=new File(ctx.getFilesDir(),"paper-ci-restart.json");String text=new String(java.nio.file.Files.readAllBytes(mark.toPath()),java.nio.charset.StandardCharsets.UTF_8);
  verify(p,ctx,new JSONObject(text));mark.delete();
 }
}
