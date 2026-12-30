package studio.paper.workspace;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.PointF;
import android.graphics.pdf.PdfRenderer;
import android.os.Debug;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.database.sqlite.SQLiteDatabase;
import android.database.Cursor;
import android.content.ContentValues;
import org.json.*;
import java.io.*;
import java.util.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.graphics.PDXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.cos.COSName;

/** Worker-thread durable recognition batch. At most one rendered page resident. */
final class PaperRecognitionBatch {
 static final class Control {
  private volatile String request="running";
  private volatile Thread worker;
  void pause(){request="paused";Thread t=worker;if(t!=null)t.interrupt();}
  void cancel(){request="cancelled";Thread t=worker;if(t!=null)t.interrupt();}
  String requested(){return request;}
 }
 interface Listener { void onPage(Result progress)throws Exception; }
 static final class Result {
  int nextPage,total,scannedPages;long elapsedMs,firstPageMs,renderMs,peakHeapBytes,peakNativeBytes,peakPssKb,slowestPageMs;
  String state="running";
  JSONObject json()throws Exception{
   return new JSONObject().put("next_page",nextPage).put("total",total).put("scanned_pages",scannedPages)
    .put("elapsed_ms",elapsedMs).put("first_page_ms",firstPageMs).put("render_ms",renderMs)
    .put("slowest_page_ms",slowestPageMs).put("peak_heap_bytes",peakHeapBytes).put("peak_native_bytes",peakNativeBytes).put("peak_pss_kb",peakPssKb).put("state",state);
  }
  static Result from(String text){
   Result r=new Result();if(text==null)return r;
   try{
    JSONObject o=new JSONObject(text);r.nextPage=o.optInt("next_page");r.total=o.optInt("total");
    r.scannedPages=o.optInt("scanned_pages");r.elapsedMs=o.optLong("elapsed_ms");
    r.firstPageMs=o.optLong("first_page_ms");r.renderMs=o.optLong("render_ms");r.slowestPageMs=o.optLong("slowest_page_ms");
    r.peakHeapBytes=o.optLong("peak_heap_bytes");r.peakNativeBytes=o.optLong("peak_native_bytes");r.peakPssKb=o.optLong("peak_pss_kb");
   }catch(JSONException ignore){}
   return r;
  }
  void sample(){
   Runtime m=Runtime.getRuntime();peakHeapBytes=Math.max(peakHeapBytes,m.totalMemory()-m.freeMemory());
   peakNativeBytes=Math.max(peakNativeBytes,Debug.getNativeHeapAllocatedSize());
   Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);peakPssKb=Math.max(peakPssKb,info.getTotalPss());
  }
 }
 private static boolean images(PDResources resources,Set<Object> seen,int depth)throws IOException{
  if(resources==null||depth>8||!seen.add(resources.getCOSObject()))return depth>8;
  for(COSName name:resources.getXObjectNames()){
   PDXObject object=resources.getXObject(name);
   if(object instanceof PDImageXObject)return true;
   if(object instanceof PDFormXObject)return true; // may contain inline images even if resources are empty
  }
  return false;
 }
 private static boolean imagePage(PDPage page)throws IOException{
  if(images(page.getResources(),new HashSet<>(),0))return true;
  com.tom_roush.pdfbox.pdfparser.PDFStreamParser parser=new com.tom_roush.pdfbox.pdfparser.PDFStreamParser(page);
  parser.parse();
  for(Object token:parser.getTokens())if(token instanceof com.tom_roush.pdfbox.contentstream.operator.Operator){
   String name=((com.tom_roush.pdfbox.contentstream.operator.Operator)token).getName();
   if("BI".equals(name)||"ID".equals(name)||"EI".equals(name))return true;
  }
  return false;
 }
 /** Automatic recognition routing. Native-text-only pages do not pay ML Kit startup cost.
  * Rendered bitmap may be null only when caller intentionally requests native-only fallback;
  * scanned/mixed pages require a real rendered bitmap.
  */
 static PaperRecognition.Page recognizePage(File source,int page,Bitmap bitmap)throws IOException{
  try(PDDocument doc=PDDocument.load(source)){
   return recognizePage(source,doc,page,bitmap);
  }
 }
 private static PaperRecognition.Page recognizePage(File source,PDDocument doc,int page,Bitmap bitmap)throws IOException{
  boolean hybrid;
  try{hybrid=imagePage(doc.getPage(page));}
  catch(IOException e){
   // When parsing page operators fails, do not assume that all text is native.
   hybrid=true;
  }
  if(hybrid){
   if(bitmap==null)throw new IllegalArgumentException("mixed page needs rendered bitmap");
   return PaperRecognition.read(source,page,bitmap,true);
  }
  PaperRecognition.Page read=PaperRecognition.read(source,page,bitmap,false);
  if(read.words.isEmpty()&&bitmap!=null&&!uniformBlank(bitmap))
   return PaperRecognition.read(source,page,bitmap,true);
  return read;
 }
 /** Only skip OCR when sampled raster is entirely near-uniform. Do not classify a
  * page with actual visible differences as blank, even if it's mostly background.
  */
 private static boolean uniformBlank(Bitmap bitmap){
  int width=bitmap.getWidth(),height=bitmap.getHeight();
  int stride=1; // inspect every pixel for this decision, with one reusable row buffer
  int[] pixels=new int[width];int first=-1;
  for(int y=0;y<height;y+=stride){
   bitmap.getPixels(pixels,0,width,0,y,width,1);
   for(int x=0;x<width;x+=stride){
    int c=pixels[x],v=((c>>16&255)*30+(c>>8&255)*59+(c&255)*11)/100;
    if(first<0)first=v;else if(Math.abs(first-v)>3)return false;
   }
  }
  return true;
 }
 private static PdfRenderer openRenderer(File source)throws IOException{
  ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
  try{return new PdfRenderer(fd);}catch(IOException|RuntimeException error){fd.close();throw error;}
 }
 private static Bitmap render(PdfRenderer.Page page){
  float factor=Math.min(4f,PaperImage.limit()/(float)Math.max(page.getWidth(),page.getHeight()));
  int width=Math.max(1,Math.round(page.getWidth()*factor)),height=Math.max(1,Math.round(page.getHeight()*factor));
  Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);image.eraseColor(Color.WHITE);
  page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return image;
 }
 private static JSONArray arr(float... values)throws Exception {JSONArray a=new JSONArray();for(float v:values)a.put(v);return a;}
 private static JSONArray rect(RectF r)throws Exception{return arr(r.left,r.top,r.right,r.bottom);}
 private static JSONArray strings(List<String> list){JSONArray a=new JSONArray();for(String x:list)a.put(x);return a;}
 /** One authoritative database transaction: geometry, per-word fragments, layout and job checkpoint. */
 static void persist(PaperStore store,PaperRecognition.Page page,String versionId,String jobId,Result progress)throws Exception{
  SQLiteDatabase db=store.getWritableDatabase();db.beginTransaction();
  try{
   store.setPageGeometry(versionId,page.index,arr(page.cropX,page.cropY,page.cropX+page.cropWidth,page.cropY+page.cropHeight),page.rotation,arr(1/page.cropWidth,0,0,-1/page.cropHeight,-page.cropX/page.cropWidth,1+page.cropY/page.cropHeight));
   JSONArray fragments=new JSONArray();
   for(PaperRecognition.Word word:page.words){
    JSONObject item=new JSONObject().put("fragment_id",page.fragmentId(versionId,word)).put("original_text",word.text)
     .put("rects",new JSONArray().put(rect(word.rect)))
     .put("confidence",word.confidence<0?JSONObject.NULL:word.confidence);
    fragments.put(item);
   }
   store.replaceFragments(versionId,page.index,"paper-hybrid","1",fragments);
   store.replacePageLayout(versionId,page.index,page.layoutJson(versionId));
   if(jobId!=null)store.updateJob(jobId,page.index,progress.nextPage,progress.state,progress.json().toString());
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 /** Reopen immutable source; restart paused/failed jobs only. Cancel leaves completed pages intact. */
 static JSONArray ensureLayout(PaperStore store,String vid,int page,PdfRenderer pdf,PDDocument sourceDoc,File file)throws Exception{
  JSONArray saved=store.getPageLayout(vid,page);
  for(int i=0;i<saved.length();i++)if("page_metadata".equals(saved.getJSONObject(i).optString("kind")))return saved;
  try(PdfRenderer.Page p=pdf.openPage(page)){
   Bitmap bitmap=render(p);
   try{
    PaperRecognition.Page result=recognizePage(file,sourceDoc,page,bitmap);
    persist(store,result,vid,null,null);
   }finally{bitmap.recycle();}
  }
  return store.getPageLayout(vid,page);
 }
 static Result run(PaperStore store,String jobId,Control control,Listener listener)throws Exception{
  JSONObject job=store.getJob(jobId);
  String versionId=job.getString("version_id"),state=job.getString("state");
  Result result=Result.from(job.optString("detail"));
  result.nextPage=job.getInt("next_page");result.total=store.getVersion(versionId).getInt("page_count");
  if("complete".equals(state)||"cancelled".equals(state)){result.state=state;return result;}
  result.state="running";
  if(!"running".equals(state))store.updateJob(jobId,result.nextPage,result.nextPage,"running",result.json().toString());
  if(!"running".equals(control.requested())){
   result.state=control.requested();store.updateJob(jobId,result.nextPage,result.nextPage,result.state,result.json().toString());return result;
  }
  File source=store.openRendition(versionId);
  if(source==null){
   if(!"application/pdf".equals(store.getVersion(versionId).getString("mime"))){
    result.state="failed";store.updateJob(jobId,result.nextPage,result.nextPage,"failed",result.json().put("failure","missing PDF rendition").toString());
    throw new IOException("Missing managed PDF rendition for non-PDF original");
   }
   source=store.openOriginal(versionId);
  }
  control.worker=Thread.currentThread();
  long started=SystemClock.elapsedRealtime(),prior=result.elapsedMs;
  // PdfRenderer takes ownership of its descriptor; only renderer is closed.
  try(PdfRenderer renderer=openRenderer(source);PDDocument doc=PDDocument.load(source)){
   if(renderer.getPageCount()!=result.total||doc.getNumberOfPages()!=result.total)throw new IOException("page count mismatch");
   while(result.nextPage<result.total&&"running".equals(control.requested())){
    int current=result.nextPage;long start=SystemClock.elapsedRealtime();

    // Pages without simple image XObjects can still be scanned via inline image
    // operators. If native extraction is absent, fall back to rendered OCR.
    try(PdfRenderer.Page renderPage=renderer.openPage(current)){
     long renderStart=SystemClock.elapsedRealtime();
     Bitmap bitmap=render(renderPage);long renderedTime=SystemClock.elapsedRealtime()-renderStart;result.sample();
     try{
      PaperRecognition.Page found=recognizePage(source,doc,current,bitmap);
      if(!"running".equals(control.requested())||Thread.currentThread().isInterrupted())break;
      result.sample();long pageMs=SystemClock.elapsedRealtime()-start;
      if(result.nextPage==0)result.firstPageMs=pageMs;
      result.slowestPageMs=Math.max(result.slowestPageMs,pageMs);result.renderMs+=renderedTime;
      if(!"none".equals(found.ocrPreprocess))result.scannedPages++;
      result.elapsedMs=prior+SystemClock.elapsedRealtime()-started;result.nextPage=current+1;
      if(result.nextPage==result.total)result.state="complete";
      try{persist(store,found,versionId,jobId,result);}catch(Exception e){result.nextPage=current;throw e;}
     }finally{bitmap.recycle();}
    }
    if(listener!=null)listener.onPage(result);
   }
  }catch(Exception e){
   if("running".equals(control.requested())&&!Thread.currentThread().isInterrupted()){
    // Completed-page checkpoint remains unchanged; retry resumes there.
    result.state="failed";result.nextPage=store.getJob(jobId).getInt("next_page");
    JSONObject detail=result.json().put("failure",e.getClass().getSimpleName());
    if(!"complete".equals(store.getJob(jobId).getString("state")))store.updateJob(jobId,result.nextPage,result.nextPage,"failed",detail.toString());
    throw e;
   }
  }finally{control.worker=null;Thread.interrupted();}
  result.elapsedMs=prior+SystemClock.elapsedRealtime()-started;
  if(!"complete".equals(result.state)){
   result.state="cancelled".equals(control.requested())?"cancelled":"paused";
   result.nextPage=store.getJob(jobId).getInt("next_page");
   store.updateJob(jobId,result.nextPage,result.nextPage,result.state,result.json().toString());
  }
  return result;
 }
}

