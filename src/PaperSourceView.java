package studio.paper.workspace;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** A rendering surrogate for image/text input; source bytes live separately in PaperStore. */
final class PaperSourceView {
 static String mime(String reported,String name){
  String n=name.toLowerCase(java.util.Locale.ROOT);
  if(n.endsWith(".pdf")||"application/pdf".equals(reported))return "application/pdf";
  if(n.endsWith(".md"))return "text/markdown";
  if(n.endsWith(".txt"))return "text/plain";
  if(reported!=null&&(reported.startsWith("image/")||reported.startsWith("text/")))return reported;
  if(n.endsWith(".png"))return "image/png";
  if(n.endsWith(".jpg")||n.endsWith(".jpeg"))return "image/jpeg";
  return "";
 }
 static File pdf(Context ctx,File source,String mime)throws Exception{
  if("application/pdf".equals(mime))return source;
  if(!mime.startsWith("image/")&&!mime.startsWith("text/"))throw new IOException("不支持此文件格式");
  File out=File.createTempFile("paper-source-view-",".pdf",ctx.getCacheDir());boolean ok=false;
  PdfDocument document=new PdfDocument();
  try{
   if(mime.startsWith("image/")){
    Bitmap image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(source),(decoder,info,src)->{
     decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
     int max=Math.max(info.getSize().getWidth(),info.getSize().getHeight());
     decoder.setTargetSampleSize(Math.max(1,(max+2399)/2400));
    });
    int w=image.getWidth(),h=image.getHeight();
    int pw=Math.max(1,Math.round(842f*w/Math.max(w,h))),ph=Math.max(1,Math.round(842f*h/Math.max(w,h)));
    PdfDocument.Page page=document.startPage(new PdfDocument.PageInfo.Builder(pw,ph,1).create());
    page.getCanvas().drawColor(Color.WHITE);page.getCanvas().drawBitmap(image,null,new Rect(0,0,pw,ph),new Paint(Paint.FILTER_BITMAP_FLAG));document.finishPage(page);image.recycle();
   }else{
    if(source.length()>8L*1024*1024)throw new IOException("文字文件超过 8 MiB");
    String text;try(InputStream input=new FileInputStream(source)){ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=input.read(buffer))!=-1)bytes.write(buffer,0,n);text=new String(bytes.toByteArray(),StandardCharsets.UTF_8);}
    TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(13);
    int w=595,h=842,margin=36;
    StaticLayout layout=StaticLayout.Builder.obtain(text,0,text.length(),paint,w-2*margin).setLineSpacing(2f,1.0f).setIncludePad(false).build();
    int first=0,num=1;
    do{
     int last=first+1;while(last<layout.getLineCount()&&layout.getLineBottom(last)-layout.getLineTop(first)<=h-2*margin)last++;
     PdfDocument.Page page=document.startPage(new PdfDocument.PageInfo.Builder(w,h,num++).create());Canvas c=page.getCanvas();
     int start=layout.getLineStart(first),end=layout.getLineEnd(last-1);
     StaticLayout section=StaticLayout.Builder.obtain(text,start,end,paint,w-2*margin).setLineSpacing(2f,1.0f).setIncludePad(false).build();
     c.drawColor(Color.WHITE);c.save();c.translate(margin,margin);section.draw(c);c.restore();document.finishPage(page);
     first=last;
    }while(first<layout.getLineCount());
   }
   try(OutputStream f=new FileOutputStream(out)){document.writeTo(f);}ok=true;return out;
  }finally{document.close();if(!ok)out.delete();}
 }
}
