package studio.paper.workspace;

import android.content.Context;
import android.graphics.*;
import org.json.*;
import java.io.*;
import java.util.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;

final class RecognitionImageProbe {
 static void require(boolean b,String message){if(!b)throw new AssertionError(message);}
 static void run(Context context)throws Exception{
  PDFBoxResourceLoader.init(context);
  Bitmap paper=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888);paper.eraseColor(Color.WHITE);
  Canvas c=new Canvas(paper);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(56);
  c.drawText("reluctant",90,300,p);
  Path handwriting=new Path();handwriting.moveTo(100,490);handwriting.cubicTo(140,410,160,530,190,470);handwriting.lineTo(225,480);
  p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);c.drawPath(handwriting,p);
  Bitmap photo=Bitmap.createBitmap(800,1000,Bitmap.Config.ARGB_8888);photo.eraseColor(0xff353535);
  float[] q={.14f,.1f,.86f,.16f,.91f,.91f,.09f,.85f};
  float[] destination=q.clone();for(int i=0;i<8;i++)destination[i]*=(i%2==0?photo.getWidth():photo.getHeight());
  Matrix matrix=new Matrix();require(matrix.setPolyToPoly(new float[]{0,0,600,0,600,800,0,800},0,destination,0,4),"fixture homography");
  new Canvas(photo).drawBitmap(paper,matrix,new Paint(Paint.FILTER_BITMAP_FLAG));
  try{
   PaperRecognition.Word titleWord=new PaperRecognition.Word("title","Unit One","fixture",
    new RectF(.1f,.1f,.5f,.2f),1f,0);
   List<PaperRegions.Region> fixtures=Arrays.asList(
    new PaperRegions.Region(11,new RectF(0,0,1,.25f),.95f),
    new PaperRegions.Region(8,new RectF(0,.5f,1,1),.9f));
   require(PaperRegions.apply(fixtures,Collections.singletonList(titleWord))&&titleWord.sourceBlock.startsWith("heading:"),"map model roles");
   PaperRegions.infer(paper,0); // offline smoke test including output decoding
   require(!PaperImage.valid(new float[]{0,0,1,1,1,0,0,1}),"reject crossing quadrilateral");
   require(PaperImage.detectPaperQuad(paper)==null,"no guessed perspective on white crop");
   float[] detected=PaperImage.detectPaperQuad(photo);require(detected!=null,"observable bright paper quad not detected");
   try(PaperImage warped=PaperImage.warp(photo,detected)){
    require(warped!=null&&warped.perspective,"validated warp");
    PointF corner=warped.map(0,0);
    require(Math.abs(corner.x-detected[0])<.002&&Math.abs(corner.y-detected[1])<.002,"inverse calibration");
    PointF center=warped.map(.5f,.5f);
    require(center.x>.3&&center.x<.7&&center.y>.3&&center.y<.7,"center maps inside source");
   }
   // Simulate hard shadow across a white sheet, no geometric transform.
   Bitmap shadow=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888);
   Canvas sc=new Canvas(shadow);sc.drawBitmap(paper,0,0,null);
   p.setStyle(Paint.Style.FILL);p.setShader(new LinearGradient(0,0,600,0,0x88000000,0x00000000,Shader.TileMode.CLAMP));sc.drawRect(0,0,600,800,p);p.setShader(null);
   try(PaperImage alt=PaperImage.alternate(shadow)){
    require(alt!=null&&alt.shadows&&!alt.perspective,"shadow normalization without guessed warp");PointF fixed=alt.map(.2f,.4f);
    require(Math.abs(fixed.x-.2f)<.001&&Math.abs(fixed.y-.4f)<.001,"unchanged shadow geometry");
    File shadowPdf=writeFixture(context,"shadow",shadow);long started=android.os.SystemClock.elapsedRealtime();
    PaperRecognition.Page readShadow=PaperRecognitionBatch.recognizePage(shadowPdf,0,shadow);
    RecognitionProbe.report("T03-shadow-actual-ocr",started,readShadow);
    require(RecognitionProbe.targets(readShadow,"reluctant")==1,"shaded print must be recognized exactly once");
   }finally{shadow.recycle();}
   // Degrade source text physically instead of fabricating model confidence values.
   // The model can still assign high confidence to a wrong result: manual cropping remains available.
   Bitmap degraded=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888);degraded.eraseColor(Color.WHITE);
   Canvas dc=new Canvas(degraded);Paint dp=new Paint(Paint.ANTI_ALIAS_FLAG);dp.setColor(0xffb4b4b4);dp.setTextSize(19);
   dc.drawText("reluctant",130,390,dp);dp.setColor(0xffa0a0a0);dp.setStrokeWidth(2);dc.drawLine(125,384,235,395,dp);
   try{
    File degradedPdf=writeFixture(context,"degraded",degraded);long started=android.os.SystemClock.elapsedRealtime();
    PaperRecognition.Page lowPage=PaperRecognitionBatch.recognizePage(degradedPdf,0,degraded);
    RecognitionProbe.report("T03-degraded-no-confidence-assumption",started,lowPage);
    boolean low=false,reviewWarning=false;
    for(PaperRecognition.Word word:lowPage.words)if(word.needsReview())low=true;
    for(String warning:lowPage.warnings)if(warning.contains("置信"))reviewWarning=true;
    if(low)require(reviewWarning,"actual low-confidence words must surface a human-review warning");
    try(PaperRecognition.ManualRegion region=lowPage.manualRegion(degraded,new RectF(.1f,.4f,.5f,.6f))){
     require(region.image.getWidth()>0&&region.originalText.isEmpty(),"degraded material always retains manual correction path");
    }
   }finally{degraded.recycle();}
   File source=new File(context.getCacheDir(),"recognition-perspective.pdf");
   try(PDDocument doc=new PDDocument()){
    PDPage page=new PDPage(new PDRectangle(400,500));doc.addPage(page);
    try(PDPageContentStream stream=new PDPageContentStream(doc,page)){stream.drawImage(LosslessFactory.createFromImage(doc,photo),0,0,400,500);}
    doc.save(source);
   }
   long started=android.os.SystemClock.elapsedRealtime();
   PaperRecognition.Page read=PaperRecognitionBatch.recognizePage(source,0,photo);
   RecognitionProbe.report("T03-perspective-actual-ocr",started,read);
   boolean term=false;
   for(PaperRecognition.Word w:read.words)if(w.text.equalsIgnoreCase("reluctant")){
    term=true;require(w.rect.centerX()>.15f&&w.rect.centerX()<.7f&&w.rect.centerY()>.2f&&w.rect.centerY()<.6f,"OCR rect not mapped to source");
   }
   require(term,"perspective OCR failed");
   try(PaperRecognition.ManualRegion crop=read.manualRegion(photo,new RectF(.2f,.5f,.5f,.8f))){
    require(crop.image.getWidth()>0&&crop.originalText.isEmpty(),"handwriting region preserved without false OCR");
    require(Math.abs(crop.rect.top-.5f)<1e-6,"manual original coordinate");
   }
   String dbName="manual-correction-"+UUID.randomUUID()+".db";PaperStore store=new PaperStore(context,dbName);
   try{
    JSONObject version=store.importSource("manual","file:handwriting","handwriting.pdf","application/pdf",1,source);
    String versionId=version.getString("version_id");
    JSONObject anchor=store.saveAnchor(versionId,0,new JSONArray().put(new JSONArray().put(.2).put(.5).put(.5).put(.8)),"","handwriting; manual region",-1,-1);
    JSONObject draft=store.createDraft("manual","human","",new JSONArray().put(anchor.getString("anchor_id")));
    String block=draft.getString("block_id");
    store.editBlock(block,draft.getLong("revision"),"human transcription","human",UUID.randomUUID().toString());
    require(store.getBlock(block).getString("original_text").isEmpty(),"manual correction must not rewrite OCR/original");
    require(store.getBlock(block).getString("text").equals("human transcription"),"manual correction persisted");
    require(store.getSources(block).getJSONObject(0).getString("version_id").equals(versionId),"handwriting correction source link");
    android.util.Log.i("PaperRecognition","T03_MEASURED "+new JSONObject().put("fixture","handwriting-manual-fallback").put("source_region_preserved",true).put("original_text_unchanged",true).put("human_correction_persisted",true));
   }finally{store.close();context.deleteDatabase(dbName);}
  }finally{paper.recycle();photo.recycle();}
 }
 static File writeFixture(Context context,String name,Bitmap bitmap)throws Exception{
  File f=new File(context.getCacheDir(),"recognition-"+name+".pdf");
  try(PDDocument doc=new PDDocument()){
   PDPage page=new PDPage(new PDRectangle(300,400));doc.addPage(page);
   try(PDPageContentStream out=new PDPageContentStream(doc,page)){out.drawImage(LosslessFactory.createFromImage(doc,bitmap),0,0,300,400);}
   doc.save(f);
  }
  return f;
 }
}
