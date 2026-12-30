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
 static String codepoints(String text){StringBuilder out=new StringBuilder();text.codePoints().limit(200).forEach(cp->out.append(String.format(java.util.Locale.ROOT,"U+%04X ",cp)));return out.toString();}
 static boolean published(File root,String id)throws Exception{
  JSONArray docs=PaperEditor.Document.list(root);
  for(int i=0;i<docs.length();i++)if(id.equals(docs.getJSONObject(i).getString("document_id")))return true;
  return false;
 }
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
  JSONArray layout=restarted.get().getJSONArray("layout");boolean linkedLine=false;for(int i=0;i<layout.length();i++){JSONObject loc=layout.getJSONObject(i);if(loc.getString("block_id").equals(lineId)){JSONArray bb=loc.getJSONArray("rect");require(loc.getInt("page")==0&&bb.getDouble(0)>=0&&bb.getDouble(1)>=0&&bb.getDouble(2)<=1&&bb.getDouble(3)<=1&&bb.getDouble(0)<bb.getDouble(2)&&bb.getDouble(1)<bb.getDouble(3),"linked paragraph position");linkedLine=true;}}require(linkedLine,"PDF layout points to stable Markdown block");
  try(PDDocument doc=PDDocument.load(restarted.currentPdf())){
    require(doc.getNumberOfPages()>1,"PDF multi-page");
    String extracted=new PDFTextStripper().getText(doc);
    require(extracted.contains("I want to learn English"),"English PDF text layer");
    require(extracted.contains("非谓语动词"),"Chinese PDF text layer; extracted first 200 codepoints="+codepoints(extracted)+"; text="+extracted.substring(0,Math.min(200,extracted.length())));require(extracted.indexOf("非谓语动词")==extracted.lastIndexOf("非谓语动词"),"Chinese text not duplicated");
    require(extracted.contains("Page content line 149"),"tail content retained");
  }
  File aliases=new File(root,"unicode-aliases.pdf");
  String exactChars="非⾮ 食⻝ 谓语动词";
  PaperEditor.renderLiteral(exactChars,aliases);
  try(PDDocument aliasPdf=PDDocument.load(aliases)){
   String actual=new PDFTextStripper().getText(aliasPdf).trim();
   require(exactChars.equals(actual),"exact shared-glyph Unicode roundtrip; expected "+codepoints(exactChars)+"; actual "+codepoints(actual));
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
  String citation=derived.get().getJSONArray("blocks").getJSONObject(2).getString("text");require(citation.contains("source.txt")&&citation.contains(anchorId)&&derived.get().getJSONObject("source_map").has(anchorId),"visible citation and source map");
  JSONObject mapped=derived.get().getJSONArray("blocks").getJSONObject(0);
  String mappedId=mapped.getString("block_id");
  require(mapped.getString("derived_from_block").equals(excerptId)&&mapped.getJSONArray("sources").getString(0).equals(anchorId),"stored anchor provenance");
  derived.updateAnchoredBlock(1,mappedId,"corrected derivative");
  require(store.getBlock(excerptId).getString("text").equals("source text\nsecond"),"source authority not rewritten");
  derived.importExternal(1,"source text\nsecond from external\n"+citation);
  require(derived.revision()==3&&derived.markdown().equals("corrected derivative\nsecond from external\n"+citation),"non-overlap three-way merge");
  mapped=derived.get().getJSONArray("blocks").getJSONObject(0);
  require(mapped.getString("block_id").equals(mappedId)&&mapped.getJSONArray("sources").getString(0).equals(anchorId),"source after anchored merge");
  try{derived.importExternal(1,"conflicting edit\nsecond\n"+citation);throw new AssertionError("overlapping edit accepted");}catch(PaperEditor.Conflict expected){}
  require(derived.revision()==3&&derived.listConflicts().length()==1,"overlap saved for comparison, latest unchanged");
  require(published(root,a.id)&&!published(root,derived.id)&&derived.get().getBoolean("pending_review"),"pending composer hidden from library");
  PaperEditor.Document reopened=new PaperEditor.Document(root,derived.id,"ignored","ignored");
  require(reopened.markdown().equals(derived.markdown()),"reopen derives current saved revision");
  require(reopened.getSources(store,mappedId).getJSONObject(0).getString("anchor_id").equals(anchorId),"authoritative source lookup");
  reopened.saveDraft(3,"unsaved human correction");require(reopened.applyPatch(3,"editor-unsaved",mappedId,"agent premature").getString("reason").equals("unsaved_human_draft"),"human draft protected");
  require(reopened.draft().getString("markdown").equals("unsaved human correction"),"draft retained");new android.util.AtomicFile(reopened.draft).delete();
  JSONObject applied=reopened.applyPatch(3,"editor-op",mappedId,"agent corrected");require(applied.getString("status").equals("applied")&&reopened.revision()==4,"direct block patch");
  JSONObject replay=reopened.applyPatch(3,"editor-op",mappedId,"agent corrected");require(replay.getBoolean("replayed")&&reopened.revision()==4,"operation replay");
  require(reopened.applyPatch(3,"editor-stale",mappedId,"agent stale").getString("status").equals("conflict")&&reopened.revision()==4,"stale patch rejected");
  reopened.restore(4,3);require(reopened.applyPatch(3,"editor-op",mappedId,"agent corrected").getBoolean("replayed")&&reopened.revision()==5,"replay remains durable after restore");
  reopened.confirmReview(reopened.revision(),"复习");
  require(published(root,a.id)&&published(root,derived.id)&&PaperEditor.Document.list(root).length()>=2,"composer reopening library after confirmation");
  require(store.getBlock(excerptId).getString("text").equals("source text\nsecond"),"agent patch did not mutate source excerpt");
  // Actual immutable rotated PDF crop: red is top-left in the unrotated crop box, blue everywhere else.
  File regions=new File(root,"regions.pdf");
  try(PDDocument document=new PDDocument()){
   com.tom_roush.pdfbox.pdmodel.PDPage p=new com.tom_roush.pdfbox.pdmodel.PDPage(new com.tom_roush.pdfbox.pdmodel.common.PDRectangle(250,160));
   p.setCropBox(new com.tom_roush.pdfbox.pdmodel.common.PDRectangle(10,20,200,100));p.setRotation(90);document.addPage(p);
   try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream out=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(document,p)){
    out.setNonStrokingColor(0,0,255);out.addRect(10,20,200,100);out.fill();
    out.setNonStrokingColor(255,0,0);out.addRect(10,70,100,50);out.fill();
   }document.save(regions);
  }
  byte[] originalBytes=java.nio.file.Files.readAllBytes(regions.toPath());
  JSONObject regionVersion=store.importSource("w","synthetic://regions","regions.pdf","application/pdf",1,regions);
  String vid=regionVersion.getString("version_id");
  store.setPageGeometry(vid,0,new JSONArray().put(10).put(20).put(210).put(120),90,new JSONArray().put(.005).put(0).put(0).put(-.01).put(-.05).put(1.2));
  JSONArray region=new JSONArray().put(.07).put(.07).put(.43).put(.43);
  JSONObject selected=store.saveAnchor(vid,0,new JSONArray().put(region),"boxed exercise","boxed exercise",-1,-1);
  String regionId=selected.getString("anchor_id");store.markRegionAnchor(regionId,region);
  JSONObject regionBlock=store.createDraft("w","human","boxed exercise",new JSONArray().put(regionId));
  String regionBid=regionBlock.getString("block_id");store.confirmBlock(regionBid,regionBlock.getLong("revision"),UUID.randomUUID().toString());
  PaperEditor.Document cropDoc=PaperEditor.Document.fromStore(root,store,"w","boxed",new JSONArray().put(regionBid));
  JSONArray cropBlocks=cropDoc.get().getJSONArray("blocks");require(cropBlocks.length()==3,"boxed text, crop and citation retained");
  JSONObject imageBlock=cropBlocks.getJSONObject(1);String imageLine=imageBlock.getString("text");
  java.util.regex.Matcher imageRef=PaperEditor.IMAGE.matcher(imageLine);require(imageRef.matches(),"Markdown image path");
  File attached=new File(cropDoc.assets,imageRef.group(2));
  Bitmap actual=android.graphics.BitmapFactory.decodeFile(attached.getPath());require(actual!=null,"decoded attachment");
  int center=actual.getPixel(actual.getWidth()/2,actual.getHeight()/2);actual.recycle();
  require(android.graphics.Color.red(center)>200&&android.graphics.Color.blue(center)<50,"rotated canonical region selected red, not blue");
  require(imageBlock.getJSONObject("source_crop").getString("anchor_id").equals(regionId)&&imageBlock.getJSONObject("source_crop").getString("version_id").equals(vid),"region provenance");
  require(cropDoc.getSources(store,imageBlock.getString("block_id")).getJSONObject(0).getString("anchor_id").equals(regionId),"crop anchor resolves");
  require(new String(java.nio.file.Files.readAllBytes(cropDoc.currentMd().toPath()),StandardCharsets.UTF_8).contains(imageLine),"MD export contains crop reference");
  try(PDDocument resultDoc=PDDocument.load(cropDoc.currentPdf())){
   // The tall rotated crop may legitimately paginate after the preceding text.
   JSONObject cropLocation=null;JSONArray cropLayout=cropDoc.get().getJSONArray("layout");
   for(int i=0;i<cropLayout.length();i++){JSONObject loc=cropLayout.getJSONObject(i);if(loc.getString("block_id").equals(imageBlock.getString("block_id"))){require(cropLocation==null,"one crop layout region");cropLocation=loc;}}
   require(cropLocation!=null,"real crop layout location");int imagePage=cropLocation.getInt("page");require(imagePage>=0&&imagePage<resultDoc.getNumberOfPages(),"crop page exists");
   boolean embeddedImage=false;for(com.tom_roush.pdfbox.cos.COSName name:resultDoc.getPage(imagePage).getResources().getXObjectNames())if(resultDoc.getPage(imagePage).getResources().isImageXObject(name))embeddedImage=true;
   require(embeddedImage,"PDF embeds real crop on its linked layout page "+imagePage);
   Bitmap actualPdfCrop=PaperEditor.Document.renderForCrop(cropDoc.currentPdf(),imagePage);try{
    JSONArray coords=cropLocation.getJSONArray("rect");int x=(int)((coords.getDouble(0)+coords.getDouble(2))*.5*actualPdfCrop.getWidth()),y=(int)((coords.getDouble(1)+coords.getDouble(3))*.5*actualPdfCrop.getHeight());int pixel=actualPdfCrop.getPixel(x,y);
    require(android.graphics.Color.red(pixel)>200&&android.graphics.Color.green(pixel)<50&&android.graphics.Color.blue(pixel)<50,"PDF actually renders linked red source pixels on page "+imagePage);
   }finally{actualPdfCrop.recycle();}
   String cited=new PDFTextStripper().getText(resultDoc);require(cited.contains("来源")&&cited.contains("regions.pdf"),"human PDF has source citation");
  }
  ByteArrayOutputStream cropZip=new ByteArrayOutputStream();cropDoc.exportBundle(cropZip);boolean imageInZip=false;
  try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(cropZip.toByteArray()))){java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null)if(entry.getName().equals("assets/"+attached.getName())){ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;while((n=zip.read(buffer))!=-1)data.write(buffer,0,n);require(java.util.Arrays.equals(data.toByteArray(),java.nio.file.Files.readAllBytes(attached.toPath())),"exported crop bytes");imageInZip=true;}}
  require(imageInZip,"ZIP includes crop");
  require(java.util.Arrays.equals(originalBytes,java.nio.file.Files.readAllBytes(store.openOriginal(vid).toPath())),"source bytes immutable");
  JSONArray triangle=new JSONArray().put(new JSONArray().put(.07).put(.07)).put(new JSONArray().put(.43).put(.07)).put(new JSONArray().put(.07).put(.43));
  store.markRegionPolygon(regionId,triangle);
  PaperEditor.Document lasso=PaperEditor.Document.fromStore(root,store,"w","lasso",new JSONArray().put(regionBid));
  JSONObject lassoBlock=lasso.get().getJSONArray("blocks").getJSONObject(1);
  require(lassoBlock.getJSONObject("source_crop").getJSONArray("polygon").length()==3,"polygon provenance retained");
  java.util.regex.Matcher maskRef=PaperEditor.IMAGE.matcher(lassoBlock.getString("text"));require(maskRef.matches(),"lasso attachment link");
  Bitmap mask=android.graphics.BitmapFactory.decodeFile(new File(lasso.assets,maskRef.group(2)).getPath());
  require(mask!=null,"lasso crop decoded");
  int inside=mask.getPixel(mask.getWidth()*3/4,mask.getHeight()/4),outside=mask.getPixel(mask.getWidth()/10,mask.getHeight()*9/10);mask.recycle();
  require(android.graphics.Color.red(inside)>200&&android.graphics.Color.green(inside)<50,"rotated polygon interior keeps source pixels");
  require(android.graphics.Color.red(outside)>245&&android.graphics.Color.green(outside)>245&&android.graphics.Color.blue(outside)>245,"polygon excludes exterior");
  // T04: ink on source region survives >=2 inserted real PDF pages and explicit reorder.
  String imageId=imageBlock.getString("block_id"),rawMd=cropDoc.markdown();
  int sourcePage=-1;for(int i=0;i<cropDoc.get().getJSONArray("layout").length();i++){JSONObject item=cropDoc.get().getJSONArray("layout").getJSONObject(i);if(imageId.equals(item.getString("block_id")))sourcePage=item.getInt("page");}require(sourcePage>=0,"source image layout");
  JSONArray inkPoints=new JSONArray().put(new JSONArray().put(.2).put(.5).put(1)).put(new JSONArray().put(.8).put(.5).put(1));
  JSONArray stroke=new JSONArray().put(new JSONObject().put("points",inkPoints).put("color",0xff00aa00).put("width",5));
  cropDoc.editInk(1,imageId,0,stroke,"append");require(cropDoc.revision()==2,"ink is same document revision");
  String inkId=cropDoc.get().getJSONArray("blocks").getJSONObject(1).getJSONArray("annotations").getJSONObject(0).getString("annotation_id");
  StringBuilder insert=new StringBuilder();for(int i=0;i<110;i++)insert.append("New page content ").append(i).append('\n');
  cropDoc.save(2,insert.toString()+rawMd);
  int afterPage=-1;JSONArray afterLayout=cropDoc.get().getJSONArray("layout");JSONObject regionLayout=null;
  for(int i=0;i<afterLayout.length();i++){JSONObject item=afterLayout.getJSONObject(i);if(imageId.equals(item.getString("block_id"))){afterPage=item.getInt("page");regionLayout=item;break;}}
  require(afterPage>=sourcePage+2,"at least two actual PDF pages inserted before source");
  require(cropDoc.get().getJSONObject("source_map").has(regionId)&&cropDoc.getSources(store,imageId).length()==1,"source map still resolves after insertion");
  JSONArray beforeOrder=cropDoc.get().getJSONArray("blocks");JSONArray order=new JSONArray();String lastId=beforeOrder.getJSONObject(beforeOrder.length()-1).getString("block_id");order.put(lastId);
  for(int i=0;i<beforeOrder.length()-1;i++)order.put(beforeOrder.getJSONObject(i).getString("block_id"));
  cropDoc.reorderBlocks(3,order);
  JSONObject inkBlock=null;JSONArray reordered=cropDoc.get().getJSONArray("blocks");for(int i=0;i<reordered.length();i++)if(imageId.equals(reordered.getJSONObject(i).getString("block_id")))inkBlock=reordered.getJSONObject(i);
  require(inkBlock!=null&&inkBlock.getJSONArray("annotations").getJSONObject(0).getString("annotation_id").equals(inkId)&&!inkBlock.optBoolean("annotations_need_review",false),"same image and ink after ID reorder");
  require(cropDoc.verifyVersion(4).getLong("revision")==4,"same revision PDF and MD hashes");
  JSONArray newLayout=cropDoc.get().getJSONArray("layout");for(int i=0;i<newLayout.length();i++){JSONObject item=newLayout.getJSONObject(i);if(imageId.equals(item.getString("block_id"))){regionLayout=item;break;}}
  Bitmap rendered=PaperEditor.Document.renderForCrop(cropDoc.currentPdf(),regionLayout.getInt("page"));
  JSONArray box=regionLayout.getJSONArray("rect");int x=(int)((box.getDouble(0)+box.getDouble(2))/2*rendered.getWidth()),y=(int)((box.getDouble(1)+box.getDouble(3))/2*rendered.getHeight());boolean greenInk=false;
  for(int dy=-8;dy<=8;dy++)for(int dx=-8;dx<=8;dx++){int c=rendered.getPixel(Math.max(0,Math.min(rendered.getWidth()-1,x+dx)),Math.max(0,Math.min(rendered.getHeight()-1,y+dy)));if(android.graphics.Color.green(c)>100&&android.graphics.Color.red(c)<70)greenInk=true;}rendered.recycle();require(greenInk,"ink visually rendered at moved image");
  require(new String(java.nio.file.Files.readAllBytes(cropDoc.currentMd().toPath()),StandardCharsets.UTF_8).equals(cropDoc.markdown()),"MD and state identical at revision 4");
  JSONObject staged=cropDoc.get().put("revision",5).put("blocks",PaperEditor.Document.reconcile(cropDoc.get().getJSONArray("blocks"),"unpublished candidate"));
  cropDoc.stage(staged);
  PaperEditor.Document reopenedCrop=new PaperEditor.Document(root,cropDoc.id,"ignored","ignored");
  require(reopenedCrop.revision()==4&&!reopenedCrop.history().contains(5L),"reopen after interruption before head keeps previous complete revision");
  require(reopenedCrop.verifyVersion(4).getLong("revision")==4,"previous revision still valid");
  reopenedCrop.restore(4,2);
  require(reopenedCrop.revision()==5&&reopenedCrop.markdown().equals(rawMd)&&reopenedCrop.get().getJSONArray("blocks").getJSONObject(1).getJSONArray("annotations").length()==1,"restore exact MD, image and ink as new revision");
  require(reopenedCrop.verifyVersion(5).getLong("revision")==5,"restored output hashes");
  String[] restoredLines=reopenedCrop.markdown().split("\\n",-1);reopenedCrop.importExternal(5,restoredLines[2]+"\n"+restoredLines[0]+"\n"+restoredLines[1]);
  JSONArray movedFromMd=reopenedCrop.get().getJSONArray("blocks");boolean preservedMove=false;for(int i=0;i<movedFromMd.length();i++){JSONObject item=movedFromMd.getJSONObject(i);if(imageId.equals(item.getString("block_id"))){preservedMove=item.getJSONArray("annotations").getJSONObject(0).getString("annotation_id").equals(inkId)&&item.getJSONArray("sources").getString(0).equals(regionId);}}
  require(preservedMove,"external MD unique reorder retains stable image ID and ink");
  String diff=PaperEditor.Document.diff("alpha\nbeta","alpha\ngamma");require(diff.contains("- 2 | beta")&&diff.contains("+ 2 | gamma"),"real conflict line diff");
  // Image-only selection has no text; derive a single actual image block from the rendering surrogate.
  Bitmap rawImage=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888);rawImage.eraseColor(0xff00ff00);
  ByteArrayOutputStream imageBytes=new ByteArrayOutputStream();rawImage.compress(Bitmap.CompressFormat.PNG,100,imageBytes);rawImage.recycle();
  JSONObject pngVersion=store.importSource("w","synthetic://image","image.png","image/png",1,new ByteArrayInputStream(imageBytes.toByteArray()));
  File fixed=PaperSourceView.pdf(context,store.openOriginal(pngVersion.getString("version_id")),"image/png");try{store.saveRendition(pngVersion.getString("version_id"),fixed);}finally{fixed.delete();}
  JSONObject empty=store.saveAnchor(pngVersion.getString("version_id"),0,new JSONArray().put(region),"","",-1,-1);
  JSONObject emptyBlock=store.createDraft("w","human","",new JSONArray().put(empty.getString("anchor_id")));
  store.confirmBlock(emptyBlock.getString("block_id"),emptyBlock.getLong("revision"),UUID.randomUUID().toString());
  PaperEditor.Document imageOnly=PaperEditor.Document.fromStore(root,store,"w","image only",new JSONArray().put(emptyBlock.getString("block_id")));
  JSONArray onlyBlocks=imageOnly.get().getJSONArray("blocks");require(onlyBlocks.length()==2&&onlyBlocks.getJSONObject(0).getString("type").equals("image")&&onlyBlocks.getJSONObject(1).getString("type").equals("citation"),"empty-text excerpt retains image and citation");
  java.util.regex.Matcher onlyRef=PaperEditor.IMAGE.matcher(onlyBlocks.getJSONObject(0).getString("text"));require(onlyRef.matches(),"image source reference");
  Bitmap green=android.graphics.BitmapFactory.decodeFile(new File(imageOnly.assets,onlyRef.group(2)).getPath());require(green!=null&&android.graphics.Color.green(green.getPixel(green.getWidth()/2,green.getHeight()/2))>200,"actual original image crop");green.recycle();
  store.close();
  File original=new File(root,"original.pdf");
  try(PDDocument doc=new PDDocument()){com.tom_roush.pdfbox.pdmodel.PDPage p=new com.tom_roush.pdfbox.pdmodel.PDPage();doc.addPage(p);try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream stream=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,p)){stream.beginText();stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,16);stream.newLineAtOffset(40,700);stream.showText("hello");stream.endText();}doc.save(original);}
  File candidate=new File(root,"guarded.pdf");PaperPdfEdit.Preview result=PaperPdfEdit.preview(original,0,0,"hello","world",new android.graphics.RectF(.05f,.08f,.24f,.16f),candidate);require(result.changedPixels>0,"safe original replacement");
  require(Engine.text(original,0,-1,null,null).get(0).equals("hello"),"original immutable");
  require(Engine.text(candidate,0,-1,null,null).get(0).equals("world"),"preview content");
  File overflow=new File(root,"overflow.pdf");try{PaperPdfEdit.preview(original,0,0,"hello","a long replacement phrase that will overflow the selected original region",new android.graphics.RectF(.05f,.08f,.12f,.16f),overflow);throw new AssertionError("overflow accepted");}catch(IOException expected){}
  require(!overflow.exists(),"no failed output");
  File literal=new File(root,"literal.pdf");PaperEditor.renderLiteral("# 中文原文\n- **不要改写**",literal);try(PDDocument lit=PDDocument.load(literal)){String txt=new PDFTextStripper().getText(lit);require(txt.contains("# 中文原文")&&txt.contains("- **不要改写**"),"literal TXT/MD source not reformatted");}
  android.util.Log.i("PaperEditorProbe","P1 renderer/history/draft/export assertions passed");
 }
}
