package studio.paper.workspace;
import android.app.*;
import android.os.*;
import android.graphics.*;
import java.io.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
public class Probe extends Instrumentation {
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void onStart(){
  Bundle result=new Bundle();
  try{
   android.content.Context ctx=getTargetContext();
   com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx);
   File root=ctx.getCacheDir();
   File a=new File(root,"a.pdf"),b=new File(root,"b.pdf"),c=new File(root,"c.pdf");
   try(PDDocument doc=new PDDocument()){
    PDPage page=new PDPage();doc.addPage(page);
    try(PDPageContentStream ops=new PDPageContentStream(doc,page)){
     ops.beginText();ops.setFont(PDType1Font.HELVETICA,18);ops.newLineAtOffset(30,700);ops.showText("hello");ops.endText();
    }
    doc.save(a);
   }
   Bitmap pic=Bitmap.createBitmap(80,90,Bitmap.Config.ARGB_8888);pic.eraseColor(Color.BLUE);
   Engine.overlay(a,0,pic,b,"{\"kind\":\"image\"}",pic);
   Engine.text(b,0,0,"world",c);
   if(!Engine.text(c,0,-1,null,null).contains("world")||Engine.layers(c,0).length()!=1||Engine.picture(c,0,0).getWidth()!=80)throw new AssertionError();
   Engine.remove(c,0,0,b);
   if(Engine.layers(b,0).length()!=0||!Engine.text(b,0,-1,null,null).contains("world"))throw new AssertionError();
   result.putString("status","PAPER_ENGINE_OK");
  }catch(Throwable e){result.putString("status",android.util.Log.getStackTraceString(e));}
  finish(0,result);
 }
}
