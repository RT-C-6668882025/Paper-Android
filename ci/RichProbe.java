package studio.paper.workspace;
import java.io.*;
import org.json.*;
import android.graphics.drawable.Drawable;
import static studio.paper.workspace.Mcp.obj;
final class RichProbe {
 static void expect(boolean ok,String name){if(!ok)throw new AssertionError(name);}
 static void run(android.content.Context ctx)throws Exception{
  PaperEditor.Renderer.resources=ctx.getAssets();
  File dir=new File(ctx.getCacheDir(),"rich-"+java.util.UUID.randomUUID());expect(dir.mkdirs(),"dir");
  try(OfflineMarkup m=new OfflineMarkup(dir)){
   expect(m.call("inline","**bold**","").contains("strong"),"Markdown");
   expect(m.call("highlight","const foo = 9;","js").contains("font"),"highlight");
   Drawable formula=m.formula("\\frac{1}{2}x^2",56);expect(formula.getBounds().height()>30,"math");
   android.graphics.Bitmap glyph=android.graphics.Bitmap.createBitmap(formula.getBounds().width(),formula.getBounds().height(),android.graphics.Bitmap.Config.ARGB_8888);formula.draw(new android.graphics.Canvas(glyph));
   int top=glyph.getHeight(),bottom=-1;for(int y=0;y<glyph.getHeight();y++)for(int x=0;x<glyph.getWidth();x++)if((glyph.getPixel(x,y)>>>24)>32){top=Math.min(top,y);bottom=Math.max(bottom,y);break;}
   expect(bottom-top>glyph.getHeight()*0.65,"math viewport");glyph.recycle();
   expect(m.text("value $x^2$",40,false,"").toString().contains("\uFFFC"),"inline math");
  }
  String md="# Notes\n**正文** and *italics*\n$$\\frac{1}{2}x^2$$\n## Code\n~~~java\nint v = 3;\n~~~\n## Table\n<table><tr><th colspan='2'>Test</th></tr><tr><td rowspan='2'>A</td><td>B</td></tr><tr><td>C</td></tr></table>";
  Mcp.Library l=new Mcp.Library(dir,true,null,"Math");
  String id=l.call("create_document",obj("book","Math","title","Math","content",md,"operation_id","rich1")).getString("document_id");
  PaperEditor.Document d=l.existing(id);
  String layout=d.get().getJSONArray("layout").toString();
  expect(layout.contains("math:")&&layout.contains("grid:")&&layout.contains("rich:")&&layout.contains("code:"),"rich regions");
  expect(md.equals(d.markdown()),"lossless");
  try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(d.currentPdf(),android.os.ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer renderer=new android.graphics.pdf.PdfRenderer(fd);android.graphics.pdf.PdfRenderer.Page sheet=renderer.openPage(0)){android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(595,842,android.graphics.Bitmap.Config.ARGB_8888);b.eraseColor(android.graphics.Color.WHITE);sheet.render(b,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);AppearanceProbe.screenshot("RICH_RENDER",b);}
  try(com.tom_roush.pdfbox.pdmodel.PDDocument pdf=com.tom_roush.pdfbox.pdmodel.PDDocument.load(d.currentPdf())){
   expect(pdf.getNumberOfPages()>=2&&pdf.getDocumentCatalog().getDocumentOutline()!=null,"contents");
  }
  expect(SourceMerge.merge("A\nB","A\nB","A\nC").equals("A\nC"),"back sync");
  try{SourceMerge.merge("A\nA","A\nA","A\nC");throw new AssertionError("ambiguous");}catch(IOException ok){}
 }
}
