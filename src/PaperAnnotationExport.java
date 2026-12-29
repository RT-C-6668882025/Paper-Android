package studio.paper.workspace;
import android.content.Context;
import android.graphics.*;
import com.tom_roush.pdfbox.pdmodel.*;
import java.io.*;
import org.json.JSONObject;
/** Produce a portable PDF snapshot. Editable vectors remain in SQLite; original stays immutable. */
final class PaperAnnotationExport {
 static File snapshot(Context ctx,PaperStore store,String vid,File base)throws Exception{
  int pages;try(PDDocument pdf=PDDocument.load(base)){pages=pdf.getNumberOfPages();}
  File current=base;
  try{
   for(int pg=0;pg<pages;pg++){
    PaperInk ink=PaperInk.load(store,vid,pg);if(ink.strokes().isEmpty())continue;
    int rot;float width,height;try(PDDocument pdf=PDDocument.load(current)){PDPage p=pdf.getPage(pg);rot=p.getRotation();width=p.getCropBox().getWidth();height=p.getCropBox().getHeight();}
    if(rot==90||rot==270){float temp=width;width=height;height=temp;}
    float scale=1800f/Math.max(width,height);int w=Math.max(1,Math.round(width*scale)),h=Math.max(1,Math.round(height*scale));
    Bitmap layer=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);File next=File.createTempFile("paper-annotated-",".pdf",ctx.getCacheDir());
    boolean ok=false;
    try{
     ink.draw(new Canvas(layer),new RectF(0,0,w,h),rot);
     Engine.overlay(current,pg,layer,next,new JSONObject().put("kind","ink").put("source_version_id",vid).put("editable_vectors","workspace").toString(),null);ok=true;
    }finally{layer.recycle();if(!ok)next.delete();}
    if(!current.equals(base))current.delete();current=next;
   }
   return current;
  }catch(Exception|OutOfMemoryError ex){if(!current.equals(base))current.delete();throw ex;}
 }
}
