package studio.paper.workspace;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.util.*;
import org.json.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;

final class RecognitionBatchProbe {
 static void require(boolean b,String message){if(!b)throw new AssertionError(message);}
 static void run(Context context)throws Exception{
  PDFBoxResourceLoader.init(context);
  String dbName="recognition-batch-probe-"+UUID.randomUUID()+".db";
  File pdf=new File(context.getCacheDir(),"recognition-100-mixed.pdf");
  try(PDDocument doc=new PDDocument()){
   for(int i=0;i<100;i++){
    PDPage p=new PDPage(new PDRectangle(360,440));doc.addPage(p);
    Bitmap b=null;
    try(PDPageContentStream out=new PDPageContentStream(doc,p)){
     if(i%10==0){
      b=Bitmap.createBitmap(720,880,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
      Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(48);
      Canvas c=new Canvas(b);c.drawText("reluctant",90,300,paint);c.drawText("reluctant",90,650,paint);
      out.drawImage(LosslessFactory.createFromImage(doc,b),0,0,360,440);
     }
     RecognitionProbe.nativeText(out,"Page "+i,40,420,false);
     if(i%10!=0)RecognitionProbe.nativeText(out,"The ordinary text page",40,360,false);
    }finally{if(b!=null)b.recycle();}
   }
   doc.save(pdf);
  }
  PaperStore store=new PaperStore(context,dbName);
  try{
   JSONObject original=store.importSource("batch-probe","content://fixture/mixed","mixed.pdf","application/pdf",100,pdf);
   String versionId=original.getString("version_id");
   String job=store.startJob(versionId,"recognize").getString("job_id");
   PaperRecognitionBatch.Control control=new PaperRecognitionBatch.Control();
   PaperRecognitionBatch.Result first=PaperRecognitionBatch.run(store,job,control,p->{if(p.nextPage==13)control.pause();});
   require(first.nextPage==13&&"paused".equals(first.state),"durable pause after 13 completed pages");
   require(store.listFragments(versionId,12).length()>0&&store.listFragments(versionId,13).length()==0,"only completed pages persisted");
   store.close();store=new PaperStore(context,dbName);
   require(store.getJob(job).getInt("next_page")==13,"restart resumed checkpoint");
   PaperRecognitionBatch.Control resumed=new PaperRecognitionBatch.Control();
   PaperRecognitionBatch.Result result=PaperRecognitionBatch.run(store,job,resumed,null);
   require(result.nextPage==100&&"complete".equals(result.state),"100 pages complete");
   require(result.scannedPages==10,"expected ten hybrid image pages: "+result.scannedPages);
   for(int i=0;i<100;i++){
    JSONArray fragments=store.listFragments(versionId,i),layout=store.getPageLayout(versionId,i);
    require(fragments.length()>0&&layout.length()>0,"missing persisted recognition page "+i);
    if(i%10==0){
     int n=0;for(int j=0;j<fragments.length();j++)if(fragments.getJSONObject(j).getString("original_text").equalsIgnoreCase("reluctant"))n++;
     require(n==2,"duplicate/missing repeated phrase in scan page "+i+": "+n);
    }
   }
   // Create a distinct cancel job, and ensure no page begins.
   String cancelId=store.startJob(versionId,"recognize-cancel-fixture").getString("job_id");
   PaperRecognitionBatch.Control cancel=new PaperRecognitionBatch.Control();cancel.cancel();
   PaperRecognitionBatch.Result cancelled=PaperRecognitionBatch.run(store,cancelId,cancel,null);
   require("cancelled".equals(cancelled.state)&&cancelled.nextPage==0,"terminal cancellation");
   require(result.firstPageMs>0&&result.elapsedMs>0&&result.peakHeapBytes>0&&result.peakNativeBytes>0&&result.peakPssKb>0,"measurement missing");
   android.util.Log.i("PaperBench","T07_ANDROID_100_MIXED "+result.json().toString());
  }finally{store.close();context.deleteDatabase(dbName);}
 }
}
