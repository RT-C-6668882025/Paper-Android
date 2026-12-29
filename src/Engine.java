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
   if(b.length()>0)out.add(new Run(b.toString(),font,s));
  }catch(Exception ignore){}
 }
 static List<String> text(File source,int index,int which,String replacement,File dest)throws IOException{
  return textInternal(source,index,which,replacement,dest,null,null);
 }
 static List<String> replaceVisual(File source,int index,int[] ids,List<String> expected,String replacement,File dest)throws IOException{
  if(ids==null||ids.length==0||expected==null||ids.length!=expected.size()||dest==null)throw new IOException("文字组缺少精确定位");
  return textInternal(source,index,ids[0],replacement,dest,ids,expected);
 }
 private static List<String> textInternal(File source,int index,int which,String replacement,File dest,int[] ids,List<String> expected)throws IOException{
  try(PDDocument doc=PDDocument.load(source)){
   if(!doc.getCurrentAccessPermission().canModify())throw new IOException();
   PDPage page=doc.getPage(index);
   List<PDStream> extra=new ArrayList<>();
   page.setContents(split(page,extra));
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
    Run r=runs.get(which);if(ids!=null){
     for(int k=0;k<ids.length;k++){
      int id=ids[k];if(id!=which+k||id>=runs.size()||!runs.get(id).value.equals(expected.get(k)))throw new IOException("原文字段已改变，请重新选择");
      if(runs.get(id).font.getCOSObject()!=r.font.getCOSObject())throw new IOException("多个字体混排，请使用可重排副本");
     }
    }
    byte[] bytes=r.font.encode(replacement);
    if(!replacement.isEmpty()){
     ArrayList<Run> check=new ArrayList<>();add(check,r.font,new COSString(bytes));
     if(check.size()!=1||!replacement.equals(check.get(0).value))throw new IOException();
    }
    r.str.setValue(bytes);
    if(ids!=null)for(int k=1;k<ids.length;k++)runs.get(ids[k]).str.setValue(new byte[0]);
    PDStream stream=new PDStream(doc);
    try(OutputStream out=stream.createOutputStream(COSName.FLATE_DECODE)){new ContentStreamWriter(out).writeTokens(tokens);}
    extra.add(0,stream);page.setContents(extra);doc.save(dest);
   }
   return labels;
  }
 }
 static final COSName META=COSName.getPDFName("PaperV1");
 static final COSName DATA=COSName.getPDFName("PaperBitmap");
 static List<PDStream> split(PDPage p,List<PDStream> layers){
  List<PDStream> base=new ArrayList<>();
  Iterator<PDStream> it=p.getContentStreams();
  while(it.hasNext()){
   PDStream stream=it.next();
   if(stream.getCOSObject().containsKey(META))layers.add(stream);else base.add(stream);
  }
  return base;
 }
 static org.json.JSONArray layers(File src,int page)throws Exception{
  try(PDDocument doc=PDDocument.load(src)){
   ArrayList<PDStream> items=new ArrayList<>();split(doc.getPage(page),items);
   org.json.JSONArray list=new org.json.JSONArray();
   for(PDStream s:items)list.put(new org.json.JSONObject(s.getCOSObject().getString(META)));
   return list;
  }
 }
 static Bitmap picture(File src,int page,int id)throws Exception{
  try(PDDocument doc=PDDocument.load(src)){
   ArrayList<PDStream> items=new ArrayList<>();split(doc.getPage(page),items);
   COSStream data=(COSStream)items.get(id).getCOSObject().getDictionaryObject(DATA);
   try(InputStream in=data.createInputStream()){
    Bitmap b=android.graphics.BitmapFactory.decodeStream(in);
    if(b==null)throw new IOException();return b;
   }
  }
 }
 static void remove(File src,int index,int id,File dest)throws Exception{
  try(PDDocument doc=PDDocument.load(src)){
   if(!doc.getCurrentAccessPermission().canModify())throw new IOException();
   PDPage p=doc.getPage(index);
   ArrayList<PDStream> keep=new ArrayList<>();Iterator<PDStream> streams=p.getContentStreams();int counter=0;
   while(streams.hasNext()){
    PDStream st=streams.next();if(st.getCOSObject().containsKey(META)&&counter++==id)continue;
    keep.add(st);
   }
   if(id<0||id>=counter)throw new IOException();
   p.setContents(keep);doc.save(dest);
  }
 }
 static void overlay(File src,int index,Bitmap bitmap,File dest,String metadata,Bitmap photo)throws IOException{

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
   Iterator<PDStream> it=p.getContentStreams();PDStream last=it.next();while(it.hasNext())last=it.next();
   last.getCOSObject().setString(META,metadata);
   if(photo!=null){
    PDStream data=new PDStream(doc);
    try(OutputStream out=data.createOutputStream()){if(!photo.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException();}
    last.getCOSObject().setItem(DATA,data.getCOSObject());
   }
   doc.save(dest);
  }
 }
}
