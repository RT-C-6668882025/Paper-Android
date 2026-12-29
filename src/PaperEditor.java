package studio.paper.workspace;

import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.*;
import android.os.ParcelFileDescriptor;
import android.text.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Reflow workspace. Original/source version references are stored as metadata and never rewritten. */
final class PaperEditor {
 static final Pattern ID=Pattern.compile("[A-Za-z0-9_-]{1,100}");
 static final Pattern IMAGE=Pattern.compile("^!\\[(.*?)\\]\\(assets/([A-Za-z0-9_-]+\\.png)\\)$");
 static void requireId(String id){if(id==null||!ID.matcher(id).matches())throw new IllegalArgumentException("invalid document ID");}
 static JSONObject copy(JSONObject o)throws JSONException{return new JSONObject(o.toString());}
 static void write(File f,byte[] b)throws IOException{
  AtomicFile a=new AtomicFile(f);FileOutputStream s=null;
  try{s=a.startWrite();s.write(b);a.finishWrite(s);}catch(IOException e){if(s!=null)a.failWrite(s);throw e;}
 }
 static byte[] bytes(File file) throws IOException{
  try(InputStream in=new AtomicFile(file).openRead(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>16*1024*1024)throw new IOException("document metadata too large");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 static JSONObject read(File f)throws Exception{return new JSONObject(new String(bytes(f),StandardCharsets.UTF_8));}
 static final class Conflict extends IOException{Conflict(){super("文档已更新；请保留自己的草稿并比较当前版本");}}
 static final class Document {
  final File directory,assets,versions,conflicts,head,draft; 
  final String id;
  Document(File root,String id,String title,String markdown)throws Exception{
   requireId(id);this.id=id;directory=new File(root,id);
   assets=new File(directory,"assets");versions=new File(directory,"versions");conflicts=new File(directory,"conflicts");
   if(!assets.mkdirs()&&!assets.isDirectory()||!versions.mkdirs()&&!versions.isDirectory()||!conflicts.mkdirs()&&!conflicts.isDirectory())throw new IOException("cannot create document directory");
   head=new File(directory,"head.json");draft=new File(directory,"draft.json");
   synchronized(PaperEditor.class){
    if(!head.exists()&&!new File(head.getPath()+".bak").exists()){
      JSONObject state=new JSONObject().put("document_id",id).put("title",title).put("revision",0)
       .put("blocks",reconcile(new JSONArray(),markdown));publish(state);
    }
   }
  }
  JSONObject get()throws Exception{synchronized(PaperEditor.class){return read(head);}}
  long revision()throws Exception{return get().getLong("revision");}
  String markdown()throws Exception{return toMarkdown(get().getJSONArray("blocks"));}
  File currentPdf()throws Exception{return new File(new File(versions,Long.toString(revision())),"document.pdf");}
  File currentMd()throws Exception{return new File(new File(versions,Long.toString(revision())),"document.md");}
  static String toMarkdown(JSONArray blocks)throws JSONException{
   StringBuilder s=new StringBuilder();for(int i=0;i<blocks.length();i++){if(i>0)s.append('\n');s.append(blocks.getJSONObject(i).getString("text"));}return s.toString();
  }
  static JSONObject block(String text)throws JSONException{return new JSONObject().put("block_id",UUID.randomUUID().toString()).put("text",text).put("sources",new JSONArray()).put("annotations",new JSONArray());}
  /** Stable IDs follow unchanged unique lines; within changed spans, existing positional IDs are reused. */
  static JSONArray reconcile(JSONArray before,String markdown)throws Exception{
   String[] next=markdown.split("\\n",-1);if(next.length>10000)throw new IOException("文档行数过多");
   int n=before.length(),m=next.length; if((long)n*m>4000000L)throw new IOException("文档过大，请分成多个文档编辑");
   int[][] dp=new int[n+1][m+1];String[] prior=new String[n];
   for(int i=0;i<n;i++)prior[i]=before.getJSONObject(i).getString("text");
   for(int i=n-1;i>=0;i--)for(int j=m-1;j>=0;j--)dp[i][j]=prior[i].equals(next[j])?1+dp[i+1][j+1]:Math.max(dp[i+1][j],dp[i][j+1]);
   int i=0,j=0,pi=0,pj=0; JSONArray out=new JSONArray();
   while(i<n&&j<m){
    if(prior[i].equals(next[j])){span(before,next,pi,i,pj,j,out);out.put(copy(before.getJSONObject(i)));i++;j++;pi=i;pj=j;}
    else if(dp[i+1][j]>=dp[i][j+1])i++;else j++;
   }
   span(before,next,pi,n,pj,m,out);return out;
  }
  static void span(JSONArray before,String[] next,int a,int b,int c,int d,JSONArray out)throws JSONException{
   for(int j=c;j<d;j++){
    if(a+j-c<b){
     JSONObject x=copy(before.getJSONObject(a+j-c));x.put("text",next[j]);
     if(x.optJSONArray("annotations")!=null&&x.getJSONArray("annotations").length()>0)x.put("annotations_need_review",true);
     out.put(x);
    }else out.put(block(next[j]));
   }
  }
  void saveDraft(long expected,String md)throws Exception{
   synchronized(PaperEditor.class){write(draft,new JSONObject().put("base_revision",expected).put("markdown",md).toString().getBytes(StandardCharsets.UTF_8));}
  }
  JSONObject draft()throws Exception{synchronized(PaperEditor.class){try{return read(draft);}catch(FileNotFoundException e){return null;}}}
  JSONObject save(long expected,String md)throws Exception{
   synchronized(PaperEditor.class){
    JSONObject latest=get();if(latest.getLong("revision")!=expected){saveConflict(expected,latest.getLong("revision"),md);throw new Conflict();}
    JSONObject candidate=copy(latest).put("revision",expected+1).put("blocks",reconcile(latest.getJSONArray("blocks"),md));
    publish(candidate);new AtomicFile(draft).delete();return candidate;
   }
  }
  void saveConflict(long base,long current,String md)throws Exception{File file=new File(conflicts,UUID.randomUUID().toString()+".json");write(file,new JSONObject().put("base_revision",base).put("current_revision",current).put("markdown",md).toString().getBytes(StandardCharsets.UTF_8));}
  JSONArray listConflicts()throws Exception{JSONArray result=new JSONArray();File[] files=conflicts.listFiles();if(files!=null)for(File f:files)if(f.getName().endsWith(".json"))result.put(read(f).put("conflict_id",f.getName()));return result;}
  JSONObject restore(long expected,long old)throws Exception{
   synchronized(PaperEditor.class){
    if(revision()!=expected)throw new Conflict();
    JSONObject state=read(new File(new File(versions,Long.toString(old)),"state.json"));state.put("revision",expected+1);
    publish(state);new AtomicFile(draft).delete();return state;
   }
  }
  JSONObject attachSource(long expected,String blockId,String anchorId)throws Exception{
   synchronized(PaperEditor.class){JSONObject s=get();if(s.getLong("revision")!=expected)throw new Conflict();
    JSONArray arr=s.getJSONArray("blocks");for(int i=0;i<arr.length();i++){
     JSONObject b=arr.getJSONObject(i);if(!b.getString("block_id").equals(blockId))continue;
     JSONArray sources=b.getJSONArray("sources");for(int k=0;k<sources.length();k++)if(sources.getString(k).equals(anchorId))return s;
     sources.put(anchorId);s.put("revision",expected+1);publish(s);return s;
    }throw new IOException("block not found");
   }
  }
  String addImage(InputStream source)throws IOException{
   Bitmap b=BitmapFactory.decodeStream(source);if(b==null)throw new IOException("图片无法打开");
   File f=new File(assets,UUID.randomUUID().toString()+".png");
   try(ByteArrayOutputStream out=new ByteArrayOutputStream()){
    if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("图片保存失败");write(f,out.toByteArray());
   }finally{b.recycle();}
   return "![](assets/"+f.getName()+")";
  }
  void publish(JSONObject state)throws Exception{
   File ver=new File(versions,Long.toString(state.getLong("revision")));if(!ver.mkdirs()&&!ver.isDirectory())throw new IOException("版本目录无法创建");
   String md=toMarkdown(state.getJSONArray("blocks"));
   File pdf=new File(ver,"document.pdf");render(md,assets,pdf);
   write(new File(ver,"document.md"),md.getBytes(StandardCharsets.UTF_8));
   write(new File(ver,"state.json"),state.toString().getBytes(StandardCharsets.UTF_8));
   write(head,state.toString().getBytes(StandardCharsets.UTF_8));
  }
  List<Long> history()throws Exception{
   ArrayList<Long> list=new ArrayList<>();File[] files=versions.listFiles();long current=revision();
   if(files!=null)for(File f:files)try{long r=Long.parseLong(f.getName());if(r<=current&&new File(f,"state.json").isFile())list.add(r);}catch(NumberFormatException ignored){}
   Collections.sort(list,Collections.reverseOrder());return list;
  }
  void exportBundle(OutputStream stream)throws Exception{
   synchronized(PaperEditor.class){
    File v=currentPdf().getParentFile();
    try(java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(stream)){
     for(String name:new String[]{"state.json","document.md","document.pdf"})zip(z,new File(v,name),name);
     File[] files=assets.listFiles();if(files!=null)for(File f:files)if(f.isFile()&&f.getName().endsWith(".png"))zip(z,f,"assets/"+f.getName());
    }
   }
  }
  static void zip(java.util.zip.ZipOutputStream out,File f,String name)throws IOException{
   out.putNextEntry(new java.util.zip.ZipEntry(name));try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}out.closeEntry();
  }
 }
 static final class Renderer implements AutoCloseable{
  final PdfDocument pdf=new PdfDocument();PdfDocument.Page page;Canvas canvas;int count;float y;
  static final int WIDTH=595,HEIGHT=842,MARGIN=42,INNER=WIDTH-MARGIN*2;
  Renderer(){next();}
  void next(){if(page!=null)pdf.finishPage(page);page=pdf.startPage(new PdfDocument.PageInfo.Builder(WIDTH,HEIGHT,++count).create());canvas=page.getCanvas();y=MARGIN;}
  TextPaint paint(float size,boolean bold){TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));return p;}
  StaticLayout layout(String text,int width,TextPaint p){return StaticLayout.Builder.obtain(text,0,text.length(),p,width).setIncludePad(false).setLineSpacing(3,1).build();}
  void text(String text,float size,boolean bold){
   if(text.isEmpty()){y+=10;return;}
   StaticLayout l=layout(text,INNER,paint(size,bold));int start=0;
   while(start<l.getLineCount()){
    if(y+size+5>HEIGHT-MARGIN)next();
    int end=start+1;while(end<l.getLineCount()&&y+l.getLineBottom(end)-l.getLineTop(start)<=HEIGHT-MARGIN)end++;
    int top=l.getLineTop(start),bottom=l.getLineBottom(end-1);
    canvas.save();canvas.clipRect(MARGIN,y,WIDTH-MARGIN,y+bottom-top);canvas.translate(MARGIN,y-top);l.draw(canvas);canvas.restore();
    y+=bottom-top;start=end;if(start<l.getLineCount())next();
   }y+=6;
  }
  void image(Bitmap b){
   float scale=Math.min((float)INNER/b.getWidth(),(HEIGHT-2*MARGIN-12f)/b.getHeight());
   float w=b.getWidth()*scale,h=b.getHeight()*scale;if(y+h>HEIGHT-MARGIN)next();
   canvas.drawBitmap(b,null,new RectF(MARGIN,y,MARGIN+w,y+h),new Paint(3));y+=h+8;
  }
  void table(String row){
   String cleaned=row.trim();if(cleaned.startsWith("|"))cleaned=cleaned.substring(1);if(cleaned.endsWith("|"))cleaned=cleaned.substring(0,cleaned.length()-1);
   String[] cells=cleaned.split("\\|",-1); if(cells.length>12){text(row,12,false);return;}
   boolean divider=true;for(String c:cells)if(!c.trim().matches(":?-{2,}:?"))divider=false;if(divider)return;
   int width=INNER/cells.length; StaticLayout[] ls=new StaticLayout[cells.length];int h=18;
   for(int i=0;i<cells.length;i++){ls[i]=layout(cells[i].trim(),Math.max(1,width-8),paint(11,false));h=Math.max(h,ls[i].getHeight()+8);}
   if(h>HEIGHT-2*MARGIN){text(row,12,false);return;}if(y+h>HEIGHT-MARGIN)next();
   Paint border=new Paint();border.setColor(Color.LTGRAY);border.setStyle(Paint.Style.STROKE);
   for(int i=0;i<cells.length;i++){float x=MARGIN+i*width;canvas.drawRect(x,y,x+width,y+h,border);canvas.save();canvas.translate(x+4,y+4);ls[i].draw(canvas);canvas.restore();}y+=h;
  }
  void finish(File dest)throws IOException{
   if(page!=null){pdf.finishPage(page);page=null;}
   AtomicFile a=new AtomicFile(dest);FileOutputStream out=null;
   try{out=a.startWrite();pdf.writeTo(out);a.finishWrite(out);}catch(IOException e){if(out!=null)a.failWrite(out);throw e;}
  }
  public void close(){if(page!=null)pdf.finishPage(page);pdf.close();}
 }
 static void render(String md,File assets,File dest)throws IOException{
  try(Renderer r=new Renderer()){
   for(String line:md.split("\\n",-1)){
    Matcher m=IMAGE.matcher(line);
    if(m.matches()){Bitmap b=BitmapFactory.decodeFile(new File(assets,m.group(2)).getPath());if(b==null)throw new IOException("attachment missing: "+m.group(2));try{r.image(b);}finally{b.recycle();}}
    else if(line.startsWith("|")&&line.contains("|"))r.table(line);
    else if(line.matches("^#{1,6} .*$")){int n=line.indexOf(' ');r.text(line.substring(n+1),n==1?22:n==2?18:15,true);}
    else r.text(line.startsWith("- ")?"• "+line.substring(2):line,13,false);
   }r.finish(dest);
  }
 }
 interface OnExport {void export(Document document);}
 static Button button(Context c,String title,Runnable run){Button b=new Button(c);b.setText(title);b.setAllCaps(false);b.setOnClickListener(v->run.run());return b;}
 static void open(Home h,File dir,String id,String title,String markdown,Runnable done){
  open(h,dir,id,title,markdown,done,d->Toast.makeText(h,"PDF 与 Markdown 已保存到当前文档版本",Toast.LENGTH_LONG).show());
 }
 static void open(Home h,File dir,String id,String title,String markdown,Runnable done,OnExport export){
  try{Document d=new Document(dir,id,title,markdown);
   Dialog dialog=new Dialog(h,android.R.style.Theme_DeviceDefault_DialogWhenLarge);LinearLayout shell=new LinearLayout(h);shell.setOrientation(1);shell.setPadding(12,12,12,12);
   TextView header=new TextView(h);header.setText(title);header.setTextSize(20);shell.addView(header);
   EditText edit=new EditText(h);edit.setTextSize(16);edit.setGravity(Gravity.TOP);edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);edit.setSingleLine(false);
   long[] revision={d.revision()};JSONObject draft=d.draft();
   edit.setText(draft==null?d.markdown():draft.getString("markdown"));if(draft!=null)revision[0]=draft.getLong("base_revision");
   shell.addView(edit,new LinearLayout.LayoutParams(-1,0,1));
   ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();String[] previous={edit.getText().toString()};boolean[] applying={false};
   edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable s){
     String md=s.toString();if(!applying[0]&&!md.equals(previous[0])){undo.push(previous[0]);if(undo.size()>100)undo.removeLast();redo.clear();}
     previous[0]=md;try{d.saveDraft(revision[0],md);}catch(Exception e){header.setText("草稿保存失败："+e.getMessage());}
   }});
   java.util.function.Consumer<String> set=s->{applying[0]=true;edit.setText(s);edit.setSelection(edit.length());applying[0]=false;};
   Runnable save=()->{try{
    JSONObject state=d.save(revision[0],edit.getText().toString());revision[0]=state.getLong("revision");header.setText(title+" · 已保存 r"+revision[0]);
   }catch(Exception e){header.setText("未发布："+e.getMessage());}};
   LinearLayout row=new LinearLayout(h);row.addView(button(h,"撤销",()->{if(!undo.isEmpty()){redo.push(edit.getText().toString());set.accept(undo.pop());}}));row.addView(button(h,"重做",()->{if(!redo.isEmpty()){undo.push(edit.getText().toString());set.accept(redo.pop());}}));
   row.addView(button(h,"保存",save));shell.addView(row);
   LinearLayout row2=new LinearLayout(h);row2.addView(button(h,"预览 PDF",()->{try{
    File temp=new File(d.directory,"preview.pdf");render(edit.getText().toString(),d.assets,temp);preview(h,temp,0);
   }catch(Exception e){header.setText("预览失败："+e.getMessage());}}));
   row2.addView(button(h,"版本历史",()->{try{List<Long> history=d.history();String[] labels=new String[history.size()];for(int i=0;i<labels.length;i++)labels[i]="版本 "+history.get(i);
    new AlertDialog.Builder(h).setTitle("恢复版本（生成新版本）").setItems(labels,(x,k)->{try{JSONObject s=d.restore(revision[0],history.get(k));revision[0]=s.getLong("revision");set.accept(d.markdown());}catch(Exception e){header.setText(e.getMessage());}}).show();
   }catch(Exception e){header.setText(e.getMessage());}}));
   row2.addView(button(h,"对照冲突",()->{try{JSONArray entries=d.listConflicts();if(entries.length()==0){header.setText("没有保存的冲突");return;}JSONObject conflict=entries.getJSONObject(entries.length()-1);new AlertDialog.Builder(h).setTitle("当前版本 / 冲突副本").setMessage("当前 r"+d.revision()+"\n"+d.markdown()+"\n\n冲突基线 r"+conflict.getLong("base_revision")+"\n"+conflict.getString("markdown")).setPositiveButton("关闭",null).show();}catch(Exception e){header.setText(e.getMessage());}}));
   row2.addView(button(h,"导出",()->{try{JSONObject s=d.save(revision[0],edit.getText().toString());revision[0]=s.getLong("revision");export.export(d);}catch(Exception e){header.setText(e.getMessage());}}));shell.addView(row2);
   dialog.setContentView(shell);dialog.setOnDismissListener(x->{try{if(!edit.getText().toString().equals(d.markdown()))d.saveDraft(revision[0],edit.getText().toString());}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}if(done!=null)done.run();});dialog.show();dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  }catch(Exception e){Toast.makeText(h,"编辑器无法打开："+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 static void preview(Context context,File pdf,int page)throws IOException{
  try(ParcelFileDescriptor p=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(p);PdfRenderer.Page pr=renderer.openPage(page)){
   Bitmap b=Bitmap.createBitmap(pr.getWidth()*2,pr.getHeight()*2,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);pr.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
   ImageView image=new ImageView(context);image.setImageBitmap(b);image.setAdjustViewBounds(true);ScrollView sc=new ScrollView(context);sc.addView(image);int count=renderer.getPageCount();
   AlertDialog.Builder a=new AlertDialog.Builder(context).setTitle("预览 "+(page+1)+"/"+count).setView(sc).setNeutralButton("关闭",null);
   if(page>0)a.setNegativeButton("上一页",(x,k)->{try{preview(context,pdf,page-1);}catch(IOException e){Toast.makeText(context,e.getMessage(),0).show();}});
   if(page+1<count)a.setPositiveButton("下一页",(x,k)->{try{preview(context,pdf,page+1);}catch(IOException e){Toast.makeText(context,e.getMessage(),0).show();}});a.show();
  }
 }
}
