package studio.paper.workspace;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.*;
import com.tom_roush.pdfbox.pdmodel.*;

/** Guard the legacy content-stream replacement with a rendered-page preview. */
final class PaperPdfEdit {
 static final class Preview {
  final File candidate;final int changedPixels;final RectF changedBounds;
  Preview(File file,int pixels,RectF bounds){candidate=file;changedPixels=pixels;changedBounds=bounds;}
 }
 static Bitmap render(File pdf,int page)throws IOException{
  // PdfRenderer owns its descriptor after construction.
  ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
  PdfRenderer renderer;try{renderer=new PdfRenderer(fd);}catch(Exception e){fd.close();throw new IOException("PDF 无法渲染",e);}
  try(PdfRenderer r=renderer;PdfRenderer.Page p=r.openPage(page)){
   float scale=Math.min(2f,1400f/Math.max(p.getWidth(),p.getHeight()));
   Bitmap b=Bitmap.createBitmap(Math.max(1,(int)(p.getWidth()*scale)),Math.max(1,(int)(p.getHeight()*scale)),Bitmap.Config.ARGB_8888);
   b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
  }
 }
 /** bounds in displayed rendered-page coordinates, 0...1. Caller owns only the candidate. Never writes source. */
 static Preview preview(File original,int page,int run,String expected,String replacement,RectF bounds,File candidate)throws Exception{
  if(original.getCanonicalFile().equals(candidate.getCanonicalFile())||candidate.exists())throw new IOException("候选文件必须为未存在的独立文件");
  if(bounds==null||bounds.isEmpty()||bounds.left<0||bounds.top<0||bounds.right>1||bounds.bottom>1)throw new IOException("缺少精确的原文区域");
  String prior;
  try{prior=Engine.text(original,page,-1,null,null).get(run);}catch(Exception e){throw new IOException("原文字体或内容流无法编辑；请创建可重排副本",e);}
  if(!prior.equals(expected))throw new IOException("原文字段已改变，请重新选择");
  if(replacement.equals(prior))throw new IOException("内容没有变化");
  boolean accepted=false;Bitmap a=null,b=null;
  try{
    Engine.text(original,page,run,replacement,candidate);
    try(PDDocument orig=PDDocument.load(original);PDDocument edited=PDDocument.load(candidate)){
     if(orig.getNumberOfPages()!=edited.getNumberOfPages())throw new IOException("页数改变，拒绝替换");
    }
    a=render(original,page);b=render(candidate,page);
    if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight())throw new IOException("页面大小改变");
    int w=a.getWidth(),h=a.getHeight();int[] old=new int[w],next=new int[w];int count=0,minX=w,minY=h,maxX=-1,maxY=-1;
    // Include 3px for anti-aliasing. Everything outside the chosen footprint must stay visually identical.
    RectF safe=new RectF(bounds.left*w-3,bounds.top*h-3,bounds.right*w+3,bounds.bottom*h+3);
    for(int y=0;y<h;y++){
     a.getPixels(old,0,w,0,y,w,1);b.getPixels(next,0,w,0,y,w,1);
     for(int x=0;x<w;x++)if(old[x]!=next[x]){
      if(!safe.contains(x,y))throw new IOException("替换影响邻近元素或超出原区域；请改用可重排副本");
      count++;minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);
     }
    }
    if(count==0)throw new IOException("未见文字变化，拒绝空预览");
    accepted=true;return new Preview(candidate,count,new RectF((float)minX/w,(float)minY/h,(maxX+1f)/w,(maxY+1f)/h));
  }finally{if(a!=null)a.recycle();if(b!=null)b.recycle();if(!accepted)candidate.delete();}
 }
}
