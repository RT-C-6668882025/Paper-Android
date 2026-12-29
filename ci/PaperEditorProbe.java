package studio.paper.workspace;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

/** Real Android instrumented check. Call run(targetContext) after initializing PDFBox. */
final class PaperEditorProbe {
 static void require(boolean ok,String label){if(!ok)throw new AssertionError("PaperEditor: "+label);}
 static void run(Context context)throws Exception{
  File root=new File(context.getCacheDir(),"editor-probe-"+UUID.randomUUID());
  PaperEditor.Document a=new PaperEditor.Document(root,"test","复习讲义","# 非谓语动词\nI want to learn English\n中文手写校对");
  String lineId=a.get().getJSONArray("blocks").getJSONObject(1).getString("block_id");
  a.attachSource(0,lineId,"test-source-anchor");
  Bitmap icon=Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888);icon.eraseColor(0xffff0000);
  ByteArrayOutputStream pic=new ByteArrayOutputStream();icon.compress(Bitmap.CompressFormat.PNG,100,pic);icon.recycle();
  String image=a.addImage(new ByteArrayInputStream(pic.toByteArray()));
  StringBuilder md=new StringBuilder("# 非谓语动词\n新增一行\nI want to learn English\n中文手写校对\n"+image+"\n| 单词 | 搭配 |\n| --- | --- |\n| enjoy | doing |\n");
  for(int i=0;i<150;i++)md.append("Page content line ").append(i).append(" 中文测试\n");
  a.save(1,md.toString());
  PaperEditor.Document restarted=new PaperEditor.Document(root,"test","ignored","ignored");
  require(restarted.revision()==2,"restart revision");
  require(restarted.markdown().equals(md.toString()),"restart Markdown");
  JSONArray blocks=restarted.get().getJSONArray("blocks");JSONObject line=blocks.getJSONObject(2);
  require(lineId.equals(line.getString("block_id")),"stable line ID after insert");
  require(line.getJSONArray("sources").getString(0).equals("test-source-anchor"),"source after edit");
  try(PDDocument doc=PDDocument.load(restarted.currentPdf())){
    require(doc.getNumberOfPages()>1,"PDF multi-page");
    String extracted=new PDFTextStripper().getText(doc);
    require(extracted.contains("I want to learn English"),"English PDF text layer");
    require(extracted.contains("非谓语动词"),"Chinese PDF text layer");
    require(extracted.contains("Page content line 149"),"tail content retained");
  }
  restarted.saveDraft(2,"草稿");
  require(restarted.draft().getString("markdown").equals("草稿"),"draft recovery");
  restarted.save(2,"human latest");
  try{a.save(2,"stale AI");throw new AssertionError("stale write accepted");}catch(PaperEditor.Conflict expected){}
  require(restarted.markdown().equals("human latest"),"stale write not published");
  require(restarted.listConflicts().getJSONObject(0).getString("markdown").equals("stale AI"),"conflict retained");
  restarted.restore(3,2);
  require(restarted.revision()==4&&restarted.markdown().equals(md.toString()),"restored version allocated new revision");
  ByteArrayOutputStream bundle=new ByteArrayOutputStream();restarted.exportBundle(bundle);
  java.util.Set<String> entries=new java.util.HashSet<>();
  try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(bundle.toByteArray()))){java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null)entries.add(entry.getName());}
  require(entries.contains("document.md")&&entries.contains("document.pdf")&&entries.contains("state.json")&&entries.stream().anyMatch(s->s.startsWith("assets/")),"portable bundle");
  PaperStore store=new PaperStore(context,"editor-probe-"+UUID.randomUUID()+".db");
  JSONObject origin=store.importSource("w","synthetic://source","source.txt","text/plain",1,new ByteArrayInputStream("source text".getBytes(StandardCharsets.UTF_8)));
  String sourceVer=origin.getString("version_id");
  JSONObject anchor=store.saveAnchor(sourceVer,0,new JSONArray().put(new JSONArray().put(.1).put(.1).put(.4).put(.2)),"source text","source text",0,11);
  String anchorId=anchor.getString("anchor_id");
  JSONObject excerpt=store.createDraft("w","human","source text\nsecond",new JSONArray().put(anchorId));
  String excerptId=excerpt.getString("block_id");store.confirmBlock(excerptId,excerpt.getLong("revision"),UUID.randomUUID().toString());
  PaperEditor.Document derived=PaperEditor.Document.fromStore(root,store,"w","derived",new JSONArray().put(excerptId));
  require(derived.revision()==1,"derived revision");
  JSONObject mapped=derived.get().getJSONArray("blocks").getJSONObject(0);
  String mappedId=mapped.getString("block_id");
  require(mapped.getString("derived_from_block").equals(excerptId)&&mapped.getJSONArray("sources").getString(0).equals(anchorId),"stored anchor provenance");
  derived.updateAnchoredBlock(1,mappedId,"corrected derivative");
  require(store.getBlock(excerptId).getString("text").equals("source text\nsecond"),"source authority not rewritten");
  derived.importExternal(1,"source text\nsecond from external");
  require(derived.revision()==3&&derived.markdown().equals("corrected derivative\nsecond from external"),"non-overlap three-way merge");
  mapped=derived.get().getJSONArray("blocks").getJSONObject(0);
  require(mapped.getString("block_id").equals(mappedId)&&mapped.getJSONArray("sources").getString(0).equals(anchorId),"source after anchored merge");
  try{derived.importExternal(1,"conflicting edit\nsecond");throw new AssertionError("overlapping edit accepted");}catch(PaperEditor.Conflict expected){}
  require(derived.revision()==3&&derived.listConflicts().length()==1,"overlap saved for comparison, latest unchanged");
  require(PaperEditor.Document.list(root).length()>=2,"composer reopening library");
  PaperEditor.Document reopened=new PaperEditor.Document(root,derived.id,"ignored","ignored");
  require(reopened.markdown().equals(derived.markdown()),"reopen derives current saved revision");
  require(reopened.getSources(store,mappedId).getJSONObject(0).getString("anchor_id").equals(anchorId),"authoritative source lookup");
  reopened.saveDraft(3,"unsaved human correction");require(reopened.applyPatch(3,"editor-unsaved",mappedId,"agent premature").getString("reason").equals("unsaved_human_draft"),"human draft protected");
  require(reopened.draft().getString("markdown").equals("unsaved human correction"),"draft retained");new android.util.AtomicFile(reopened.draft).delete();
  JSONObject applied=reopened.applyPatch(3,"editor-op",mappedId,"agent corrected");require(applied.getString("status").equals("applied")&&reopened.revision()==4,"direct block patch");
  JSONObject replay=reopened.applyPatch(3,"editor-op",mappedId,"agent corrected");require(replay.getBoolean("replayed")&&reopened.revision()==4,"operation replay");
  require(reopened.applyPatch(3,"editor-stale",mappedId,"agent stale").getString("status").equals("conflict")&&reopened.revision()==4,"stale patch rejected");
  reopened.restore(4,3);require(reopened.applyPatch(3,"editor-op",mappedId,"agent corrected").getBoolean("replayed")&&reopened.revision()==5,"replay remains durable after restore");
  require(store.getBlock(excerptId).getString("text").equals("source text\nsecond"),"agent patch did not mutate source excerpt");
  store.close();
  File original=new File(root,"original.pdf");
  try(PDDocument doc=new PDDocument()){com.tom_roush.pdfbox.pdmodel.PDPage p=new com.tom_roush.pdfbox.pdmodel.PDPage();doc.addPage(p);try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream stream=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,p)){stream.beginText();stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,16);stream.newLineAtOffset(40,700);stream.showText("hello");stream.endText();}doc.save(original);}
  File candidate=new File(root,"guarded.pdf");PaperPdfEdit.Preview result=PaperPdfEdit.preview(original,0,0,"hello","world",new android.graphics.RectF(.05f,.08f,.24f,.16f),candidate);require(result.changedPixels>0,"safe original replacement");
  require(Engine.text(original,0,-1,null,null).get(0).equals("hello"),"original immutable");
  require(Engine.text(candidate,0,-1,null,null).get(0).equals("world"),"preview content");
  File overflow=new File(root,"overflow.pdf");try{PaperPdfEdit.preview(original,0,0,"hello","a long replacement phrase that will overflow the selected original region",new android.graphics.RectF(.05f,.08f,.12f,.16f),overflow);throw new AssertionError("overflow accepted");}catch(IOException expected){}
  require(!overflow.exists(),"no failed output");
  android.util.Log.i("PaperEditorProbe","P1 renderer/history/draft/export assertions passed");
 }
}
