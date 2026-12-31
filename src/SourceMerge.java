package studio.paper.workspace;
import java.io.*;
import android.content.Intent;
import android.net.Uri;
import android.app.Dialog;
import android.view.Window;
import android.widget.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

final class SourceMerge {
 final Home h;
 final PaperEditor.Document d;
 final long revision;
 final boolean pdf;
 final String source;
 SourceMerge(Home home,PaperEditor.Document doc,boolean fromPdf)throws Exception{
  h=home;d=doc;pdf=fromPdf;
  synchronized(PaperEditor.class){revision=d.revision();source=d.markdown();}
 }
 static void pick(Home h,PaperEditor.Document doc,boolean pdf){
  try{
   h.sourceMerge=new SourceMerge(h,doc,pdf);
   Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
   if(pdf)intent.setType("application/pdf");else intent.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/markdown","text/plain","application/octet-stream"});
   h.startActivityForResult(intent,9270);
  }catch(Exception e){h.msg("无法读取当前页面");}
 }
 static String extract(PDDocument pdf)throws Exception{
  if(pdf.isEncrypted()||pdf.getNumberOfPages()>500)throw new IOException();
  PDFTextStripper stripper=new PDFTextStripper();stripper.setLineSeparator("\n");
  return stripper.getText(pdf).replace("\r","");
 }
 // Never turn an ambiguous PDF extraction into a source overwrite.
 static String merge(String source,String before,String after)throws IOException{
  String[] left=before.split("\n",-1),right=after.split("\n",-1);
  if(left.length!=right.length)throw new IOException();
  java.util.TreeMap<Integer,String[]> changes=new java.util.TreeMap<>();
  for(int i=0;i<left.length;i++){
   String a=left[i].trim(),b=right[i].trim();
   if(a.equals(b))continue;
   int at=source.indexOf(a);
   if(a.isEmpty()||b.isEmpty()||at<0||at!=source.lastIndexOf(a)||changes.containsKey(at))throw new IOException();
   changes.put(at,new String[]{a,b});
  }
  StringBuilder out=new StringBuilder(source);int limit=source.length();
  for(int pos:changes.descendingKeySet()){
   String[] pair=changes.get(pos);int end=pos+pair[0].length();
   if(end>limit)throw new IOException();
   out.replace(pos,end,pair[1]);limit=pos;
  }
  return out.toString();
 }
 void read(Uri uri){
  h.work.execute(()->{
   try(InputStream input=h.getContentResolver().openInputStream(uri)){
    if(input==null)throw new IOException();
    String incoming;
    if(pdf){
     File baseline=new File(new File(d.versions,Long.toString(revision)),"document.pdf");
     try(PDDocument a=PDDocument.load(baseline);PDDocument b=PDDocument.load(PaperModelClient.readBounded(input,48*1024*1024))){
      incoming=merge(source,extract(a),extract(b));
     }
    }else incoming=PaperEditor.readMarkdown(input);
    String diff=PaperEditor.Document.diff(source,incoming);
    h.runOnUiThread(()->{
     if(h.isDestroyed())return;
     if(incoming.equals(source)){h.msg("没有可合并的文字变化");return;}
     Dialog dialog=new Dialog(h);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
     LinearLayout box=h.box(1);box.setPadding(h.dp(16),h.dp(14),h.dp(16),h.dp(14));box.setBackground(h.round(h.sheet(),20));
     TextView title=h.label(pdf?"合并 PDF 文字":"合并 Markdown",20);title.setTypeface(h.serif());box.addView(title);
     box.addView(h.label("仅应用下方文字差异。保留旧版本，重新排版 PDF。",14));
     TextView body=h.label(diff,15);body.setTextIsSelectable(true);body.setBackground(h.round(h.bg(),12));box.addView(body);
     if(!diff.contains("已截断")&&!diff.contains("内容较大")){
      TextView confirm=h.action("确认合并",()->{dialog.dismiss();apply(incoming);});h.primary(confirm);box.addView(confirm,-1,-2);
     }
     box.addView(h.action("取消",dialog::dismiss),-1,-2);h.showSheet(dialog,box);
    });
   }catch(Exception ex){h.runOnUiThread(()->h.msg(pdf?"PDF 文字无法唯一对应原行，请改用 Markdown 合并。原文未更改":"无法读取 Markdown，原文未更改"));} 
  });
 }
 void apply(String incoming){
  h.work.execute(()->{try{
   synchronized(PaperEditor.class){if(d.revision()!=revision||d.draft()!=null)throw new IOException();d.importExternal(revision,incoming);}
   h.runOnUiThread(()->{h.refreshLibraries();h.msg("已同步 PDF 和 Markdown");});
  }catch(Exception e){h.runOnUiThread(()->h.msg("未合并，请检查当前版本和草稿"));}});
 }
}
