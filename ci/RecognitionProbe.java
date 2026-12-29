package studio.paper.workspace;
import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.util.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;

final class RecognitionProbe {
 static void report(String fixture,long started,PaperRecognition.Page page)throws Exception{
  int cjk=0,low=0,ocr=0,nativeWords=0;
  org.json.JSONArray engines=new org.json.JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
  for(PaperRecognition.Word w:page.words){
   if(!w.text.isEmpty()&&Character.UnicodeScript.of(w.text.codePointAt(0))==Character.UnicodeScript.HAN)cjk++;
   if(w.needsReview())low++;
   if(w.engine.startsWith("mlkit-"))ocr++;else nativeWords++;
   if(seen.add(w.engine))engines.put(w.engine);
  }
  org.json.JSONObject result=new org.json.JSONObject().put("fixture",fixture).put("page",page.index).put("rotation",page.rotation)
    .put("elapsed_ms",android.os.SystemClock.elapsedRealtime()-started).put("n_words",page.words.size())
    .put("target_reluctant",targets(page,"reluctant")).put("cjk_words",cjk).put("low_confidence",low)
    .put("ocr_words",ocr).put("native_words",nativeWords).put("engines",engines)
    .put("lines",page.lines.size()).put("paragraphs",page.paragraphs.size()).put("tables",page.tables.size())
    .put("preprocess",page.ocrPreprocess);
  org.json.JSONArray grid=new org.json.JSONArray();for(PaperLayout.Table table:page.tables)grid.put(new org.json.JSONObject().put("rows",table.rows).put("columns",table.columns).put("cells",table.cells.size()));
  result.put("table_grids",grid);
  org.json.JSONArray warnings=new org.json.JSONArray();for(String warning:page.warnings)warnings.put(warning);
  result.put("warnings",warnings);
  android.util.Log.i("PaperRecognition","T03_MEASURED "+result.toString());
 }
 static void require(boolean b,String text){if(!b)throw new AssertionError(text);}
 static Bitmap render(File f,int index)throws Exception{
  try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(f,android.os.ParcelFileDescriptor.MODE_READ_ONLY);
      android.graphics.pdf.PdfRenderer renderer=new android.graphics.pdf.PdfRenderer(fd);
      android.graphics.pdf.PdfRenderer.Page page=renderer.openPage(index)){
   Bitmap b=Bitmap.createBitmap(page.getWidth()*2,page.getHeight()*2,Bitmap.Config.ARGB_8888);
   b.eraseColor(Color.WHITE);page.render(b,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
   return b;
  }
 }
 static void run(Context ctx)throws Exception{
  PDFBoxResourceLoader.init(ctx);
  File f=new File(ctx.getCacheDir(),"recognition-probe.pdf");
  try(PDDocument doc=new PDDocument()){
   for(int split:new int[]{1,5,19}){
    PDPage p=new PDPage(new PDRectangle(612,792));doc.addPage(p);
    try(PDPageContentStream c=new PDPageContentStream(doc,p)){
     String sentence="I want to learn English";
     c.beginText();c.setFont(PDType1Font.HELVETICA,20);c.newLineAtOffset(90,500);
     if(split==1)c.showText(sentence);
     if(split==5){String[] a=sentence.split(" ");for(int i=0;i<a.length;i++)c.showText(a[i]+(i==a.length-1?"":" "));}
     if(split==19){for(int i=0;i<sentence.length();i++)c.showText(sentence.substring(i,i+1));}
     c.endText();
    }
   }
   for(int rotation:new int[]{0,90,180,270}){
    PDPage p=new PDPage(new PDRectangle(400,500));p.setRotation(rotation);doc.addPage(p);
    try(PDPageContentStream c=new PDPageContentStream(doc,p)){
     c.beginText();c.setFont(PDType1Font.HELVETICA,28);c.newLineAtOffset(70,390);c.showText("reluctant");c.endText();
     c.beginText();c.setFont(PDType1Font.HELVETICA,28);c.newLineAtOffset(70,170);c.showText("reluctant");c.endText();
    }
    PDPage scan=new PDPage(new PDRectangle(400,500));scan.setRotation(rotation);doc.addPage(scan);
    Bitmap image=Bitmap.createBitmap(800,1000,Bitmap.Config.ARGB_8888);
    image.eraseColor(Color.WHITE);Canvas g=new Canvas(image);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(56);paint.setColor(Color.BLACK);
    g.drawText("reluctant",140,220,paint);g.drawText("reluctant",140,660,paint);
    g.drawText("中文测试",140,780,paint);
    try(PDPageContentStream c=new PDPageContentStream(doc,scan)){
     c.drawImage(LosslessFactory.createFromImage(doc,image),0,0,400,500);
    }finally{image.recycle();}
   }
   doc.save(f);
  }
  for(int p=0;p<3;p++){
   long started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page result=PaperRecognitionBatch.recognizePage(f,p,null);
   report("T01-native-"+p,started,result);
   require("none".equals(result.ocrPreprocess),"native text page should not use OCR");
   require(result.words.size()==5,"T01 exact five logical words page "+p+" got "+result.words.size());
   String[] a={"I","want","to","learn","English"};
   for(int i=0;i<5;i++)require(result.words.get(i).text.equals(a[i]),"T01 wrong word "+i);
  }
  for(int p=3;p<11;p++){
   boolean scan=p%2==0;Bitmap bmp=scan?render(f,p):null;
   try{
    long started=android.os.SystemClock.elapsedRealtime();
    PaperRecognition.Page page=PaperRecognition.read(f,p,bmp,scan);
    report("T02-"+(scan?"scan":"native")+"-"+p,started,page);
    ArrayList<PaperRecognition.Word> hits=new ArrayList<>();
    for(PaperRecognition.Word word:page.words)if(word.text.equalsIgnoreCase("reluctant"))hits.add(word);
    require(hits.size()==2,"T02 two repeated words, page "+p+" rotation "+page.rotation+": "+hits.size()+" warnings: "+page.warnings);
    hits.sort(Comparator.comparingDouble(a->a.rect.centerY()));
    PaperRecognition.Word second=hits.get(1);
    require(second.rect.centerY()>.52&&second.rect.centerY()<.82,"T02 second occurrence coordinates "+second.rect);
    require(!hits.get(0).id.equals(second.id),"T02 duplicate identity");
    RectF displayed=PaperRecognition.toDisplay(second.rect,page.rotation);
    RectF canonical=PaperRecognition.toCanonical(displayed,page.rotation);
    require(Math.abs(canonical.centerY()-second.rect.centerY())<1e-5,"rotation inverse");
    require(page.hit(canonical.centerX(),canonical.centerY()).id.equals(second.id),"T02 exact hit");
    require(page.select(second.rect).size()==1,"T02 area select");
    PaperRecognition.Page again=PaperRecognition.read(f,p,bmp,scan);
    require(again.hit(canonical.centerX(),canonical.centerY()).id.equals(second.id),"stable repeated read id");
    if(scan){
     Bitmap crop=PaperRecognition.crop(bmp,second.rect,page.rotation);require(crop.getWidth()>0&&crop.getHeight()>0,"source image crop");crop.recycle();
    }
   }finally{if(bmp!=null)bmp.recycle();}
  }
  // A hybrid page with native text only in a header, a scanned target below it:
  File mixed=new File(ctx.getCacheDir(),"recognition-mixed.pdf");
  try(PDDocument doc=new PDDocument()){
   PDPage p=new PDPage(new PDRectangle(400,500));doc.addPage(p);
   Bitmap b=Bitmap.createBitmap(800,800,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
   Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(54);
   Canvas c=new Canvas(b);c.drawText("reluctant",100,200,paint);c.drawText("reluctant",100,500,paint);
   try(PDPageContentStream out=new PDPageContentStream(doc,p)){
    out.drawImage(LosslessFactory.createFromImage(doc,b),0,0,400,400);
    out.beginText();out.setFont(PDType1Font.HELVETICA,28);out.newLineAtOffset(80,460);out.showText("header");out.endText();
   }finally{b.recycle();}
   doc.save(mixed);
  }
  Bitmap m=render(mixed,0);
  try{
   long started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page page=PaperRecognition.read(mixed,0,m,true);
   report("T03-mixed-header",started,page);
   int nativeHeader=0,target=0;
   for(PaperRecognition.Word v:page.words){if(v.text.equalsIgnoreCase("header"))nativeHeader++;if(v.text.equalsIgnoreCase("reluctant"))target++;}
   require(target==2&&nativeHeader==1,"T03 hybrid dedup target="+target+" header="+nativeHeader+" warnings="+page.warnings);
  }finally{m.recycle();}
  testT03(ctx);
 }
 static void nativeText(PDPageContentStream out,String text,float x,float y,boolean hidden)throws Exception{
  out.beginText();out.setFont(PDType1Font.HELVETICA,20);out.newLineAtOffset(x,y);
  if(hidden)out.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
  out.showText(text);out.endText();
  if(hidden){out.beginText();out.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.FILL);out.endText();}
 }
 static int targets(PaperRecognition.Page p,String text){int count=0;for(PaperRecognition.Word w:p.words)if(w.text.equalsIgnoreCase(text))count++;return count;}
 static void testT03(Context ctx)throws Exception{
  File f=new File(ctx.getCacheDir(),"recognition-layout-t03.pdf");
  try(PDDocument doc=new PDDocument()){
   // Three mixed pages: only native page-number, partial hidden layer, complete hidden layer.
   for(int scenario=0;scenario<3;scenario++){
    PDPage page=new PDPage(new PDRectangle(400,500));doc.addPage(page);
    Bitmap b=Bitmap.createBitmap(800,1000,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(40);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
    Canvas c=new Canvas(b);c.drawText("reluctant",100,260,p);c.drawText("reluctant",100,600,p);c.drawText("中文测试",100,800,p);
    try(PDPageContentStream out=new PDPageContentStream(doc,page)){
     out.drawImage(LosslessFactory.createFromImage(doc,b),0,0,400,500);
     nativeText(out,"1",380,480,false);
     if(scenario>=1)nativeText(out,"reluctant",50,370,true);
     if(scenario>=2)nativeText(out,"reluctant",50,200,true);
    }finally{b.recycle();}
   }
   PDPage columns=new PDPage(new PDRectangle(400,500));doc.addPage(columns);
   try(PDPageContentStream out=new PDPageContentStream(doc,columns)){
    // Intentionally draw interleaved rows and put a title across central gutter.
    nativeText(out,"Wide title for both columns",80,460,false);
    for(int i=0;i<4;i++){nativeText(out,"alpha"+i+" well-known",20,400-i*32,false);nativeText(out,"beta"+i,240,400-i*32,false);}
    nativeText(out,"trans-",20,255,false);nativeText(out,"lation",20,235,false);
   }
   PDPage table=new PDPage(new PDRectangle(400,500));doc.addPage(table);
   try(PDPageContentStream out=new PDPageContentStream(doc,table)){
    out.setLineWidth(2);
    for(int x:new int[]{40,180,320}){out.moveTo(x,100);out.lineTo(x,400);}
    for(int y:new int[]{100,250,400}){out.moveTo(40,y);out.lineTo(320,y);}
    out.stroke();
    nativeText(out,"one",70,330,false);nativeText(out,"two",210,330,false);
    nativeText(out,"three",70,175,false);nativeText(out,"four",210,175,false);
   }
   PDPage skew=new PDPage(new PDRectangle(400,500));doc.addPage(skew);
   Bitmap b=Bitmap.createBitmap(800,1000,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(58);
   Canvas c=new Canvas(b);c.rotate(-8,400,500);c.drawText("reluctant",130,480,p);
   try(PDPageContentStream out=new PDPageContentStream(doc,skew)){out.drawImage(LosslessFactory.createFromImage(doc,b),0,0,400,500);}finally{b.recycle();}
   // An incomplete inner ruling creates an intentionally merged-cell table.
   PDPage merged=new PDPage(new PDRectangle(400,500));doc.addPage(merged);
   try(PDPageContentStream out=new PDPageContentStream(doc,merged)){
    out.setLineWidth(2);for(int x:new int[]{40,320}){out.moveTo(x,100);out.lineTo(x,400);}
    out.moveTo(180,100);out.lineTo(180,250);
    for(int y:new int[]{100,250,400}){out.moveTo(40,y);out.lineTo(320,y);}out.stroke();
    nativeText(out,"merged header",70,330,false);nativeText(out,"left",70,175,false);nativeText(out,"right",210,175,false);
   }
   // Same complete ruled grid but displayed rotated. Output cells stay canonical.
   PDPage turned=new PDPage(new PDRectangle(400,500));turned.setRotation(90);doc.addPage(turned);
   try(PDPageContentStream out=new PDPageContentStream(doc,turned)){
    out.setLineWidth(2);
    for(int x:new int[]{40,180,320}){out.moveTo(x,100);out.lineTo(x,400);}
    for(int y:new int[]{100,250,400}){out.moveTo(40,y);out.lineTo(320,y);}out.stroke();
    nativeText(out,"one",70,330,false);nativeText(out,"two",210,330,false);
    nativeText(out,"three",70,175,false);nativeText(out,"four",210,175,false);
   }
   doc.save(f);
  }
  for(int i=0;i<3;i++){
   Bitmap b=render(f,i);
   try{
    long started=android.os.SystemClock.elapsedRealtime();
    PaperRecognition.Page page=PaperRecognitionBatch.recognizePage(f,i,b);
    report("T03-hidden-layer-"+i,started,page);
    require(!"none".equals(page.ocrPreprocess),"mixed image/native page must use OCR");
    require(targets(page,"reluctant")==2,"T03 hidden-layer "+i+" duplicates/loss: "+targets(page,"reluctant"));
    boolean han=false,ocr=false;
    for(PaperRecognition.Word w:page.words){
     if(!w.text.isEmpty()&&Character.UnicodeScript.of(w.text.codePointAt(0))==Character.UnicodeScript.HAN)han=true;
     if(w.engine.startsWith("mlkit-")&&w.polygon.size()>=3)ocr=true;
    }
    require(han&&ocr,"T03 bundled Chinese vision, positioned model corners: page "+i+" "+page.warnings);
   }finally{b.recycle();}
  }
  long started=android.os.SystemClock.elapsedRealtime();
  PaperRecognition.Page columns=PaperRecognition.read(f,3,null,false);
  report("T03-columns-hyphens",started,columns);
  int lastAlpha=-1,firstBeta=999;
  for(PaperRecognition.Word word:columns.words){
   if(word.text.startsWith("alpha"))lastAlpha=Math.max(lastAlpha,word.order);
   if(word.text.startsWith("beta"))firstBeta=Math.min(firstBeta,word.order);
  }
  require(lastAlpha>=0&&firstBeta<999&&lastAlpha<firstBeta,"T03 columns interleaved: "+lastAlpha+"/"+firstBeta);
  require(targets(columns,"well-known")==4,"T03 compound hyphens lost");
  boolean joined=false;for(PaperLayout.Group paragraph:columns.paragraphs)
   if(paragraph.text.contains("trans-\nlation")&&paragraph.joinedText.contains("trans-lation"))joined=true;
  require(joined,"T03 hyphenated line-break review candidate absent");
  Bitmap table=render(f,4);
  try{
   started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page page=PaperRecognition.read(f,4,table,false);
   report("T03-ruled-table",started,page);
   require(page.tables.size()==1,"T03 table grid not detected: "+page.warnings);
   PaperLayout.Table grid=page.tables.get(0);require(grid.rows==2&&grid.columns==2&&grid.cells.size()==4,"T03 cell count");
   String[] expected={"one","two","three","four"};
   for(int i=0;i<4;i++)require(grid.cells.get(i).text.equals(expected[i]),"T03 table cell "+i+"="+grid.cells.get(i).text);
  }finally{table.recycle();}
  Bitmap skew=render(f,5);
  try{
   started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page page=PaperRecognition.read(f,5,skew,true);
   report("T03-skew",started,page);
   require(targets(page,"reluctant")==1,"T03 mildly skewed scan");
   for(PaperRecognition.Word word:page.words)if(word.text.equals("reluctant"))require(word.polygon.size()>=3,"T03 OCR polygon");
  }finally{skew.recycle();}
  Bitmap merged=render(f,6);
  try{
   started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page page=PaperRecognition.read(f,6,merged,false);
   report("T03-merged-table-no-hallucination",started,page);
   require(page.tables.isEmpty(),"merged/incomplete grid must not invent rectangular cells");
   boolean flagged=false;for(String warning:page.warnings)if(warning.contains("表格"))flagged=true;
   require(flagged,"unsupported table must be visible as a review/manual fallback");
   try(PaperRecognition.ManualRegion region=page.manualRegion(merged,new RectF(.1f,.2f,.8f,.8f))){
    require(region.image.getWidth()>0&&region.originalText.isEmpty(),"preserve original table crop; never guess missing cells");
   }
  }finally{merged.recycle();}
  Bitmap turned=render(f,7);
  try{
   started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page page=PaperRecognition.read(f,7,turned,false);
   report("T03-rotated-table",started,page);
   require(page.tables.size()==1,"rotated table detection");
   PaperLayout.Table grid=page.tables.get(0);require(grid.rows==2&&grid.columns==2&&grid.cells.size()==4,"rotated table cell count");
   String[] expected={"one","two","three","four"};
   for(int i=0;i<4;i++)require(grid.cells.get(i).text.equals(expected[i]),"rotated table cell "+i+"="+grid.cells.get(i).text);
  }finally{turned.recycle();}
 }
}
