package studio.paper.workspace;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.*;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import static studio.paper.workspace.PaperEditor.Renderer.*;

final class Typeset implements Closeable {
 final PaperEditor.Renderer r;
 final OfflineMarkup markup;
 final File assets;
 final ArrayList<String> titles=new ArrayList<>();
 final ArrayList<Integer> pages=new ArrayList<>();
 final PDDocumentOutline outline=new PDDocumentOutline();
 final static Pattern head=Pattern.compile("^(#{1,6}) +(.+)$");
 final static Pattern rich=Pattern.compile("(?:[*_~`]|\\[[^\\]]+\\]\\(|\\$[^$]+\\$|^> |^\\s*[-+] \\[[ xX]\\])");
 boolean decorated;
 Typeset(PaperEditor.Renderer renderer,File root){r=renderer;assets=root;markup=new OfflineMarkup(root);}
 public void close(){markup.close();}
 void keep(float height)throws IOException{if(r.y+height>HEIGHT-MARGIN)r.next();}
 void paint(Bitmap b,float x,float w,float h,String text)throws IOException{
  if(!text.isEmpty())r.stream.appendRawCommands("/Span << /ActualText <"+actual(text)+"> >> BDC\n");
  try{r.stream.drawImage(LosslessFactory.createFromImage(r.pdf,b),x,HEIGHT-r.y-h,w,h);}
  finally{if(!text.isEmpty())r.stream.appendRawCommands("EMC\n");b.recycle();}
 }
 void formatted(String raw,String language,float size,boolean quote)throws IOException{
  boolean code=language!=null;
  CharSequence content;
  try{content=markup.text(raw,Math.round(size*3),code,code?language:"");}
  catch(Exception err){if(code)r.code(raw);else r.text(raw,size,false);return;}
  TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG);p.setTextSize(size*3);p.setColor(0xff242421);
  if(code)p.setTypeface(Typeface.MONOSPACE);
  int pad=code||quote?10:0;
  StaticLayout layout=StaticLayout.Builder.obtain(content,0,content.length(),p,(INNER-pad*2)*3)
    .setIncludePad(false).setLineSpacing(6,1.1f).build();
  int start=0;
  while(start<layout.getLineCount()){
   int top=layout.getLineTop(start),end=start+1;
   keep((layout.getLineBottom(start)-top)/3f+6);
   while(end<layout.getLineCount()&&layout.getLineBottom(end)-top<(HEIGHT-MARGIN-r.y-6)*3&&layout.getLineBottom(end)-top<1300)end++;
   int height=layout.getLineBottom(end-1)-top+18;
   Bitmap image=Bitmap.createBitmap(INNER*3,height,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);
   image.eraseColor(code?0xfff2f1ec:Color.WHITE);
   if(quote){Paint stripe=new Paint();stripe.setColor(0xffb15b39);canvas.drawRect(0,0,7,height,stripe);}
   canvas.translate(pad*3,9-top);layout.draw(canvas);
   String part=content.subSequence(layout.getLineStart(start),layout.getLineEnd(end-1)).toString().replace(' ',' ');
   float h=height/3f;paint(image,MARGIN,INNER,h,part);
   r.mark(MARGIN,r.y,WIDTH-MARGIN,r.y+h,(code?"code:":"rich:")+part);r.y+=h;start=end;
  }
  if(!code)r.y+=4;
 }
 void display(String tex)throws IOException{
  try{
   Drawable formula=markup.formula(tex,57);
   int w=formula.getBounds().width(),h=formula.getBounds().height();
   Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);formula.draw(new Canvas(b));
   keep(h/3f+16);r.y+=6;float left=(WIDTH-w/3f)/2;
   paint(b,left,w/3f,h/3f,tex);r.mark(left,r.y,left+w/3f,r.y+h/3f,"math:"+tex);r.y+=h/3f+10;
  }catch(Exception invalid){r.text("$$"+tex+"$$",13,false);}
 }
 void heading(String name,int level,boolean index)throws IOException{
  keep(64);
  if(index){
   titles.add(name);pages.add(r.pageNumber+1);
   PDOutlineItem item=new PDOutlineItem();item.setTitle(name);
   PDPageFitDestination dest=new PDPageFitDestination();dest.setPage(r.pdf.getPage(r.pageNumber));item.setDestination(dest);outline.addLast(item);
  }
  if(rich.matcher(name).find())formatted(name,null,level==1?22:level==2?18:15,false);
  else r.text(name,level==1?22:level==2?18:15,true);
 }
 void anchor(JSONObject b)throws JSONException{r.blockId=b.getString("block_id");r.activeBlock=b;r.regionOrdinal=0;}
 void render(JSONArray blocks)throws IOException,JSONException{
  Map<Integer,String> code=MarkdownCode.lines(PaperEditor.Document.toMarkdown(blocks));String language="";
  for(int i=0;i<blocks.length();i++){
   JSONObject block=blocks.getJSONObject(i);anchor(block);String s=block.getString("text"),trim=s.trim();
   Matcher header=head.matcher(s);
   if(code.containsKey(i)){
    decorated=true;String body=code.get(i);
    if(!code.containsKey(i-1)||trim.startsWith("~~~")||trim.startsWith("```")){
     if(!body.isEmpty())language=body.split("\\s+")[0].toLowerCase(Locale.ROOT);
     r.code(body);
    }else formatted(body,language,11,false);
   }else if("citation".equals(block.optString("type"))||s.startsWith("> 来源：")){r.text(s,13,false);}
   else if(header.matches()){heading(header.group(2),header.group(1).length(),true);}
   else if(trim.equals("$$")||trim.equals("\\[")){
    int end=i+1;StringBuilder tex=new StringBuilder();String close=trim.equals("$$")?"$$":"\\]";
    while(end<blocks.length()&&!close.equals(blocks.getJSONObject(end).getString("text").trim())&&tex.length()<4096)tex.append(blocks.getJSONObject(end++).getString("text")).append('\n');
    if(end<blocks.length()&&close.equals(blocks.getJSONObject(end).getString("text").trim())){decorated=true;display(tex.toString());i=end;}else r.text(s,13,false);
   }else if(trim.length()>4&&(trim.startsWith("$$")&&trim.endsWith("$$")||trim.startsWith("\\[")&&trim.endsWith("\\]"))){
    decorated=true;display(trim.substring(2,trim.length()-2));
   }else if(trim.startsWith("<table")&&trim.matches("(?is)<table(?:\\s.*|>.*)")){
    int end=i;StringBuilder table=new StringBuilder(s);
    while(end+1<blocks.length()&&table.indexOf("</table>")<0&&table.length()<131072)table.append('\n').append(blocks.getJSONObject(++end).getString("text"));
    if(table.indexOf("</table>")>=0&&GridTable.draw(this,table.toString())){decorated=true;i=end;}else r.text(s,13,false);
   }else if(trim.startsWith("|")&&trim.endsWith("|")&&trim.length()>2){
    int end=i;List<String> rows=new ArrayList<>();rows.add(trim);
    while(end+1<blocks.length()&&!code.containsKey(end+1)){
     String line=blocks.getJSONObject(end+1).getString("text").trim();
     if(!line.startsWith("|")||!line.endsWith("|")||line.length()<3)break;
     rows.add(line);end++;
    }
    if(rows.size()>1&&rows.get(1).matches("[|: \t-]+")){
     decorated=true;
     for(int j=0;j<rows.size();j++){
      if(j==1)continue;
      if(j>1&&r.y+27>HEIGHT-MARGIN){r.next();anchor(block);r.table(rows.get(0));}
      anchor(blocks.getJSONObject(i+j));r.table(rows.get(j));
     }
     i=end;
    }else r.table(s);
   }else if(PaperEditor.IMAGE.matcher(s).matches())PaperEditor.renderLine(r,s,assets);
   else if(trim.equals("---")||trim.equals("***")){
    keep(18);r.stream.setStrokingColor(190,190,185);r.stream.moveTo(MARGIN,HEIGHT-r.y-8);r.stream.lineTo(WIDTH-MARGIN,HEIGHT-r.y-8);r.stream.stroke();r.mark(MARGIN,r.y,WIDTH-MARGIN,r.y+16,"rule");r.y+=16;
   }else if(rich.matcher(s).find()&&!s.matches("^\\s*[-*] [^*_~`$\\[]+$")){
    decorated=true;
    boolean quote=s.startsWith("> ");
    String line=quote?s.substring(2):s.replaceFirst("^\\s*[-+] \\[[xX]\\] ","☑ ").replaceFirst("^\\s*[-+] \\[ \\] ","☐ ").replaceFirst("^[-*+] ","• ");
    formatted(line,null,13,quote);
   }else PaperEditor.renderLine(r,s,assets);
   JSONArray ink=block.optJSONArray("annotations");if(ink!=null)for(int j=0;j<ink.length();j++)if(ink.getJSONObject(j).getInt("region")>=r.regionOrdinal)block.put("annotations_need_review",true);
  }
  r.activeBlock=null;r.blockId=null;
  if(!titles.isEmpty())r.pdf.getDocumentCatalog().setDocumentOutline(outline);
  if(titles.size()>=3){
   r.next();heading("目录",1,false);
   for(int j=0;j<titles.size();j++){
    for(String line:r.wrap(titles.get(j),INNER-60,13)){
     keep(23);r.line(line,MARGIN,r.y,13);r.line(String.valueOf(pages.get(j)),WIDTH-MARGIN-32,r.y,12);r.y+=23;
    }
   }
  }
  if(r.pageNumber>0||decorated||!titles.isEmpty()){
   r.stream.close();r.stream=null;
   int count=r.pdf.getNumberOfPages();
   String label="Paper";
   for(int i=0;i<count;i++){
    try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream s=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(r.pdf,r.pdf.getPage(i),com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,true,true)){
     r.stream=s;s.appendRawCommands("/Artifact BMC\n");r.line(label,MARGIN,15,9);r.line((i+1)+" / "+count,WIDTH-MARGIN-48,HEIGHT-27,9);s.appendRawCommands("EMC\n");
    }finally{r.stream=null;}
   }
  }
 }
}
