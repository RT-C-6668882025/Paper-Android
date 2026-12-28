package studio.paper.workspace;
import java.io.*;
import java.util.*;
import android.graphics.Bitmap;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser;
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.*;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.util.Matrix;

final class Engine {
 static final class Run {
  String value;
  PDFont font;
  COSString str;
  Run(String v,PDFont f,COSString s){value=v;font=f;str=s;}
 }
 static void add(List<Run> out,PDFont font,Object obj){
  if(!(obj instanceof COSString)||font==null)return;
  COSString s=(COSString)obj;
  try{
   ByteArrayInputStream in=new ByteArrayInputStream(s.getBytes());
   StringBuilder b=new StringBuilder();
   while(in.available()>0){
    int before=in.available();String ch=font.toUnicode(font.readCode(in));
    if(ch==null||before==in.available())return;
    b.append(ch);
   }
   if(b.toString().trim().length()>0)out.add(new Run(b.toString(),font,s));
  }catch(Exception ignore){}
 }
 static List<String> text(File source,int index,int which,String replacement,File dest)throws IOException{
  try(PDDocument doc=PDDocument.load(source)){
   if(!doc.getCurrentAccessPermission().canModify())throw new IOException();
   PDPage page=doc.getPage(index);
   PDFStreamParser parser=new PDFStreamParser(page);parser.parse();
   List<Object> tokens=parser.getTokens();
   List<Run> runs=new ArrayList<>();
   PDFont f=null;Stack<PDFont> fonts=new Stack<>();
   for(int i=0;i<tokens.size();i++){
    Object op=tokens.get(i);if(!(op instanceof Operator))continue;
    String k=((Operator)op).getName();
    if(k.equals("q"))fonts.push(f);
    if(k.equals("Q"))f=fonts.empty()?null:fonts.pop();
    if(k.equals("Tf")&&i>=2)f=page.getResources().getFont((COSName)tokens.get(i-2));
    if(i==0)continue;
    Object a=tokens.get(i-1);
    if(k.equals("Tj")||k.equals("'")||k.equals("\""))add(runs,f,a);
    if(k.equals("TJ")&&a instanceof COSArray)for(COSBase x:(COSArray)a)add(runs,f,x);
   }
   List<String> labels=new ArrayList<>();for(Run r:runs)labels.add(r.value);
   if(which>=0){
    Run r=runs.get(which);byte[] bytes=r.font.encode(replacement);
    if(!replacement.isEmpty()){
     ArrayList<Run> check=new ArrayList<>();add(check,r.font,new COSString(bytes));
     if(check.size()!=1||!replacement.equals(check.get(0).value))throw new IOException();
    }
    r.str.setValue(bytes);
    PDStream stream=new PDStream(doc);
    try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)){new ContentStreamWriter(out).writeTokens(tokens);}
    page.setContents(stream);doc.save(dest);
   }
   return labels;
  }
 }
 static void overlay(File src,int index,Bitmap bitmap,File dest)throws IOException{
  try(PDDocument doc=PDDocument.load(src)){
   if(!doc.getCurrentAccessPermission().canModify())throw new IOException();
   PDPage p=doc.getPage(index);PDRectangle r=p.getCropBox();
   float w=r.getWidth(),h=r.getHeight(),x=r.getLowerLeftX(),y=r.getLowerLeftY();
   Matrix m=new Matrix(w,0,0,h,x,y);
   switch((p.getRotation()%360+360)%360){
    case 90:m=new Matrix(0,h,-w,0,x+w,y);break;
    case 180:m=new Matrix(-w,0,0,-h,x+w,y+h);break;
    case 270:m=new Matrix(0,-h,w,0,x,y+h);break;
   }
   try(PDPageContentStream out=new PDPageContentStream(doc,p,PDPageContentStream.AppendMode.APPEND,true,true)){
    out.drawImage(LosslessFactory.createFromImage(doc,bitmap),m);
   }
   doc.save(dest);
  }
 }
}
