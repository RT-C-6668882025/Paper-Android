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
  long end=SystemClock.uptimeMillis()+45000;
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
   b.recycle();
   PDPage vocab=new PDPage(new com.tom_roush.pdfbox.pdmodel.common.PDRectangle(800,600));doc.addPage(vocab);
   Bitmap v=Bitmap.createBitmap(1600,1200,Bitmap.Config.ARGB_8888);Canvas vc=new Canvas(v);vc.drawColor(Color.WHITE);
   Paint vp=new Paint(Paint.ANTI_ALIAS_FLAG);vp.setColor(Color.BLACK);vp.setTextSize(48);vp.setTypeface(Typeface.DEFAULT_BOLD);
   String[] left={"21. reluctant 不情愿","22. look after 照顾","23. giveup 放弃"};
   String[] right={"24. reluctant 不情愿","25. come across 偶遇","26. take off 起飞"};
   for(int i=0;i<3;i++){vc.drawText(left[i],75,240+i*280,vp);vc.drawText(right[i],875,240+i*280,vp);}
   try(PDPageContentStream st=new PDPageContentStream(doc,vocab)){st.drawImage(LosslessFactory.createFromImage(doc,v),0,0,800,600);}
   v.recycle();doc.save(f);
  }
 }
 static PaperRecognition.Word target(Home h){
  List<PaperRecognition.Word> words=new ArrayList<>();
  for(PaperRecognition.Word w:h.intake.recognized.words)if("reluctant".equalsIgnoreCase(w.text))words.add(w);
  words.sort(Comparator.comparingDouble(w->w.rect.centerY()));
  if(words.size()!=2)throw new AssertionError("expected 2 reluctant, saw "+words.size()+" at page "+h.page);
  return words.get(1);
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
   if(h.pageText.field.getText().getSpanStart(h.pageText.tint)<0)throw new AssertionError("word to line");
   if(h.intake.bubble==null||!h.intake.bubble.isShowing())throw new AssertionError("missing inline actions");
   h.intake.copySelection();
   ((android.view.ViewGroup)h.recognitionRow).getChildAt(direct?2:1).performClick();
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
 static JSONObject vocabProbe(Probe p,Home h)throws Exception{
  p.runOnMainSync(()->h.turn(1));
  await(p,()->h.page==2&&h.intake.recognizedPage==2&&h.intake.recognized!=null&&h.pageText.data==h.intake.recognized,"bilingual scanned two-column page");
  String out=h.pageText.text();
  android.util.Log.i("PaperFulltextQA","actual OCR output: "+out.replace("\n"," | "));
  int prev=-1;
  for(int num=21;num<=26;num++){int offset=out.indexOf(num+".");if(offset<0||offset<=prev)throw new AssertionError("two-column reading order expected 21 to 26: "+out);prev=offset;}
  List<PaperRecognition.Word> words=new ArrayList<>();
  List<PaperLayout.Group> repeats=new ArrayList<>();
  for(PaperLayout.Group line:h.intake.recognized.lines)if(line.text.toLowerCase(java.util.Locale.ROOT).contains("reluctant"))repeats.add(line);
  if(repeats.size()!=2)throw new AssertionError("expected repeated line across columns: "+out);
  repeats.sort(Comparator.comparingDouble(line->line.rect.centerX()));
  for(PaperLayout.Group line:repeats){
   PaperRecognition.Word chosen=null;
   for(PaperRecognition.Word w:h.intake.recognized.words)if(line.wordIds.contains(w.id)){
    if(chosen==null)chosen=w;
    if(w.text.toLowerCase(java.util.Locale.ROOT).contains("reluctant")){chosen=w;break;}
   }
   if(chosen==null)throw new AssertionError("repeated line missing word geometry");words.add(chosen);
  }
  PaperRecognition.Word right=words.get(1);
  int rightLine=h.pageText.index.get(right.id);
  p.runOnMainSync(()->{
   Board b=h.board;b.layoutPage();RectF d=h.intake.display(right.rect);
   float x=b.page.left+d.centerX()*b.page.width(),y=b.page.top+d.centerY()*b.page.height();
   p.event(b,MotionEvent.ACTION_DOWN,x,y);p.event(b,MotionEvent.ACTION_UP,x,y);
  });
  await(p,()->!h.intake.span.isEmpty(),"right repeated occurrence selected");
  if(!h.intake.span.get(0).id.equals(right.id)||h.pageText.field.getText().getSpanStart(h.pageText.tint)!=h.pageText.field.getText().getSpanStart(h.pageText.marks.get(rightLine)))throw new AssertionError("original to exact repeated line");
  p.snap(h,"QA_VOCAB_ORIGINAL_TO_TEXT");
  int leftLine=h.pageText.index.get(words.get(0).id);
  p.runOnMainSync(()->{
   int at=h.pageText.field.getText().getSpanStart(h.pageText.marks.get(leftLine))+4;
   h.pageText.field.requestFocus();h.pageText.field.setSelection(at);h.pageText.field.performClick();
  });
  if(h.pageText.focusLine!=leftLine||!h.intake.span.isEmpty())throw new AssertionError("text to exact repeated original line");
  p.snap(h,"QA_VOCAB_TEXT_TO_ORIGINAL");
  String fused=PageText.clean("23.giveup放弃");
  if(!fused.equals("23. giveup 放弃"))throw new AssertionError("unexpected spacing behavior in exact candidate: "+fused);
  android.util.Log.i("PaperFulltextQA","automatic fused-token splitting unsupported: "+fused);
  String corrected=out.replace("giveup","give up")+"\n人工校对 QA-052";
  p.runOnMainSync(()->{int start=h.pageText.text().indexOf("giveup");if(start>=0)h.pageText.field.getText().replace(start,start+6,"give up");h.pageText.field.getText().append("\n人工校对 QA-052");h.pageText.save();});
  await(p,()->!h.pageText.writing,"vocabulary note persisted");
  JSONObject note=blockForPage(h,2);
  if(note==null||!"confirmed".equals(note.getString("status"))||!corrected.equals(note.getString("text"))||!out.equals(note.getString("original_text")))throw new AssertionError("full text correction and original mismatch");
  JSONObject anchor=h.intake.store.getSources(note.getString("block_id")).getJSONObject(0);
  if(anchor.getInt("page")!=2||!h.intake.versionId.equals(anchor.getString("version_id")))throw new AssertionError("vocabulary note source anchor");
  return new JSONObject().put("anchor",anchor).put("id",note.getString("block_id")).put("before",out).put("after",corrected);
 }
 static JSONObject seed(Probe p,Context ctx)throws Exception{
  File raw=File.createTempFile("paper-t02-ui-",".pdf",ctx.getCacheDir());fixture(raw);
  Home h=activity(p,ctx);
  p.runOnMainSync(()->h.open(Uri.fromFile(raw)));
  await(p,()->!h.busy&&h.preview!=null&&h.intake.available(),"managed original");
  p.runOnMainSync(()->h.intake.toggle());
  if(!h.intake.enabled)throw new AssertionError("intake did not enable");
  await(p,()->{if(!h.intake.recognitionFailure.isEmpty())throw new AssertionError("native recognition: "+h.intake.recognitionFailure);return h.intake.recognizedPage==0&&h.intake.recognized!=null;},"native recognition");
  await(p,()->h.pageText!=null&&h.pageText.isShown()&&h.pageText.field.getHeight()>0&&h.pageText.text().contains("reluctant"),"inline full text");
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
   ((android.view.ViewGroup)h.recognitionRow).getChildAt(0).performClick();
   if(!h.intake.span.isEmpty())throw new AssertionError("selection did not cancel");
  });
  RectF first=tapSecond(p,h,true);await(p,()->blockForPage(h,0)!=null&&"confirmed".equals(blockForPage(h,0).optString("status")),"explicit excerpt");
  p.runOnMainSync(()->h.turn(1));
  await(p,()->{if(!h.intake.recognitionFailure.isEmpty())throw new AssertionError("rotated OCR: "+h.intake.recognitionFailure);return h.intake.recognizedPage==1&&h.intake.recognized!=null;},"rotated OCR");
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
  JSONObject vocab=vocabProbe(p,h);
  JSONObject marker=new JSONObject().put("vocab",vocab).put("vid",vid).put("sha",sha).put("block_id",id).put("anchor0",anchor0).put("anchor1",anchor1).put("first",PaperIntake.rect(first)).put("second",PaperIntake.rect(second));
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
   await(p,()->reopened.pageText!=null&&reopened.pageText.data!=null&&reopened.pageText.isShown(),"scan text panel");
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
   await(p,()->reopened.page==1&&reopened.pageText.text().endsWith(check),"retained correction");
   JSONObject v=m.getJSONObject("vocab");
   p.runOnMainSync(()->{try{reopened.openSourceAnchor(v.getJSONObject("anchor"));}catch(Exception ex){throw new RuntimeException(ex);}});
   await(p,()->reopened.page==2&&reopened.preview!=null&&!reopened.intake.highlight.isEmpty(),"full page vocabulary original return after process restart");
   JSONObject saved=reopened.intake.store.getBlock(v.getString("id"));
   if(!saved.getString("text").equals(v.getString("after"))||!saved.getString("original_text").equals(v.getString("before")))throw new AssertionError("full-page edit lost after process restart");
   p.runOnMainSync(()->{if(!reopened.intake.enabled)reopened.intake.toggle();});
   await(p,()->reopened.pageText.text().equals(v.getString("after")),"full-page editable text survives restart");
   p.snap(reopened,"QA_VOCAB_RESTART");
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
