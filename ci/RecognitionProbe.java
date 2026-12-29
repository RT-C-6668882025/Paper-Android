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
   PaperRecognition.Page result=PaperRecognition.read(f,p,null,false);
   require(result.words.size()==5,"T01 exact five logical words page "+p+" got "+result.words.size());
   String[] a={"I","want","to","learn","English"};
   for(int i=0;i<5;i++)require(result.words.get(i).text.equals(a[i]),"T01 wrong word "+i);
  }
  for(int p=3;p<11;p++){
   boolean scan=p%2==0;Bitmap bmp=scan?render(f,p):null;
   try{
    PaperRecognition.Page page=PaperRecognition.read(f,p,bmp,scan);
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
   PaperRecognition.Page page=PaperRecognition.read(mixed,0,m,true);
   int nativeHeader=0,target=0;
   for(PaperRecognition.Word v:page.words){if(v.text.equalsIgnoreCase("header"))nativeHeader++;if(v.text.equalsIgnoreCase("reluctant"))target++;}
   require(target==2&&nativeHeader==1,"T03 hybrid dedup target="+target+" header="+nativeHeader+" warnings="+page.warnings);
  }finally{m.recycle();}
 }
}
