package studio.paper.workspace;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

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
  Document(File root,String id,String title,String markdown)throws Exception{this(root,id,title,markdown,true);}
  private Document(File root,String id,String title,String markdown,boolean initialize)throws Exception{
   requireId(id);this.id=id;directory=new File(root,id);
   assets=new File(directory,"assets");versions=new File(directory,"versions");conflicts=new File(directory,"conflicts");
   if(!assets.mkdirs()&&!assets.isDirectory()||!versions.mkdirs()&&!versions.isDirectory()||!conflicts.mkdirs()&&!conflicts.isDirectory())throw new IOException("cannot create document directory");
   head=new File(directory,"head.json");draft=new File(directory,"draft.json");
   synchronized(PaperEditor.class){
    if(initialize&&!head.exists()&&!new File(head.getPath()+".bak").exists()){
      JSONObject state=new JSONObject().put("document_id",id).put("title",title).put("revision",0)
       .put("blocks",reconcile(new JSONArray(),markdown));publish(state);
    }
   }
  }
  /** Construct a derived document from confirmed store blocks with immutable source references.
   * The store remains authoritative for the source/excerpt text; editing this document changes derivatives only.
   */
  static Document unpublished(File root,String id)throws Exception{return new Document(root,id,"","",false);}
  static Document newDraft(File root,String title,String markdown)throws Exception{
   Document d=new Document(root,UUID.randomUUID().toString(),title,"",false);
   JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("revision",0).put("pending_review",true).put("blocks",reconcile(new JSONArray(),markdown));
   synchronized(PaperEditor.class){d.publish(state);}return d;
  }
  static Document previewPages(File root,String ws,String vid,String title,JSONArray blocks,JSONObject sources)throws Exception{
   Document d=new Document(root,UUID.randomUUID().toString(),title,"",false);
   JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("workspace_id",ws).put("revision",1)
    .put("blocks",blocks).put("source_map",sources).put("pending_review",true).put("recognition_version",vid);
   TextStructure.annotate(blocks,sources);
   synchronized(PaperEditor.class){d.publish(state);}return d;
  }
  static Document fromRecognition(File root,PaperStore store,String ws,String vid,int pg,String title,String value,PaperRecognition.Page page,int[] starts,int[] ends)throws Exception{
   JSONObject version=store.getVersion(vid);
   if(version==null||!ws.equals(version.getString("workspace_id")))throw new IOException("原件工作区已变更");
   Document d=new Document(root,UUID.randomUUID().toString(),title,"",false);
   JSONArray blocks=new JSONArray();JSONObject sources=new JSONObject();
   int offset=0;
   for(String line:value.split("\n",-1)){
    int end=offset+line.length();
    JSONObject item=block(line);JSONArray refs=item.getJSONArray("sources");
    for(int j=0;j<starts.length;j++){
     if(starts[j]<0||ends[j]<=starts[j]||ends[j]<=offset||starts[j]>=end||line.trim().isEmpty())continue;
     PaperLayout.Group g=page.lines.get(j);
     JSONArray rects=new JSONArray().put(PaperIntake.rect(g.rect));
     JSONObject a=store.saveAnchor(vid,pg,rects,g.text,g.text,-1,-1);
     String id=a.getString("anchor_id");refs.put(id);
     sources.put(id,new JSONObject(a.toString()).put("source_block",g.sourceBlock).put("rects",rects).put("name",version.optString("name",title)).put("sha256",version.getString("sha256")));
    }
    if(refs.length()>0)item.put("source_scope","derived");
    blocks.put(item);offset=end+1;
   }
   JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("workspace_id",ws).put("revision",1).put("blocks",blocks).put("source_map",sources).put("pending_review",true).put("recognition_version",vid).put("recognition_page",pg);
   TextStructure.annotate(blocks,sources);
   synchronized(PaperEditor.class){d.publish(state);}
   return d;
  }
  static Document fromStore(File root,PaperStore store,String workspaceId,String title,JSONArray excerptIds)throws Exception{
   if(excerptIds==null||excerptIds.length()==0)throw new IOException("没有已确认摘录");
   Document d=new Document(root,UUID.randomUUID().toString(),title,"",false);
   JSONArray blocks=new JSONArray();HashSet<String> seen=new HashSet<>(),cited=new HashSet<>();JSONObject sourceMap=new JSONObject();
   for(int i=0;i<excerptIds.length();i++){
    String key=excerptIds.getString(i);if(!seen.add(key))continue;
    JSONObject src=store.getBlock(key);
    if(src==null||!workspaceId.equals(src.getString("workspace_id"))||!"confirmed".equals(src.getString("status")))throw new IOException("摘录不存在、未确认或不在当前工作区");
    JSONArray anchors=store.getSources(key),ids=new JSONArray(),images=new JSONArray();
    for(int j=0;j<anchors.length();j++){
     JSONObject a=anchors.getJSONObject(j);String aid=a.getString("anchor_id");ids.put(aid);
     JSONObject sourceInfo=new JSONObject().put("anchor_id",aid).put("version_id",a.getString("version_id")).put("sha256",a.getString("sha256")).put("name",a.getString("name")).put("page",a.getInt("page")).put("rects",new JSONArray(a.getString("rects"))).put("original_text",a.getString("original_text")).put("char_start",a.getInt("char_start")).put("char_end",a.getInt("char_end"));sourceMap.put(aid,sourceInfo);
     JSONArray region=store.getRegionAnchor(aid);
     // Old empty-content selections have only a region. Words-only old anchors must not be guessed.
     if(region==null&&a.optString("original_text","").isEmpty()){
      JSONArray rects=new JSONArray(a.getString("rects"));if(rects.length()>0)region=rects.getJSONArray(rects.length()-1);
     }
     if(region!=null){
      JSONArray polygon=store.getRegionPolygon(aid);sourceInfo.put("region",region).put("polygon",polygon==null?JSONObject.NULL:polygon);String link=d.addSourceCrop(store,a,region,polygon);
      JSONObject image=block(link).put("sources",new JSONArray().put(aid))
       .put("derived_from_block",key).put("derived_from_revision",src.getLong("revision"))
       .put("source_scope","region").put("type","image").put("source_crop",new JSONObject().put("anchor_id",aid)
       .put("version_id",a.getString("version_id")).put("page",a.getInt("page")).put("rect",region).put("polygon",polygon==null?JSONObject.NULL:polygon).put("sha256",a.getString("sha256")));
      images.put(image);
     }
    }
    String text=src.getString("text");
    if(!text.isEmpty()||images.length()==0)for(String line:text.split("\\n",-1)){
      JSONObject b=block(line).put("sources",ids).put("derived_from_block",key).put("derived_from_revision",src.getLong("revision")).put("source_scope","excerpt");blocks.put(b);
    }
    for(int j=0;j<images.length();j++)blocks.put(images.getJSONObject(j));
    for(int j=0;j<anchors.length();j++){JSONObject a=anchors.getJSONObject(j);String aid=a.getString("anchor_id");if(!cited.add(aid))continue;
     String name=a.getString("name").replace('\r',' ').replace('\n',' ');String citation="> 来源："+name+"，第 "+(a.getInt("page")+1)+" 页 · anchor:"+aid;
     blocks.put(block(citation).put("sources",new JSONArray().put(aid)).put("derived_from_block",key).put("derived_from_revision",src.getLong("revision")).put("source_scope","citation").put("type","citation"));
    }
   }
   if(blocks.length()==0)throw new IOException("没有可用摘录");
   synchronized(PaperEditor.class){
    JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("workspace_id",workspaceId).put("pending_review",true).put("revision",1).put("blocks",blocks).put("source_map",sourceMap);
    d.publish(state);return d;
   }
  }
  /** Crop the immutable original using the same page renderer and rotation transform as selection. */
  String addSourceCrop(PaperStore store,JSONObject anchor,JSONArray box,JSONArray polygon)throws Exception{
   String vid=anchor.getString("version_id");int page=anchor.getInt("page");JSONObject ver=store.getVersion(vid);
   if(ver==null||page<0||page>=ver.getInt("page_count"))throw new IOException("来源版本或页面不可用");
   File raw=store.openOriginal(vid);File pdf="application/pdf".equals(ver.getString("mime"))?raw:store.openRendition(vid);
   if(pdf==null)throw new IOException("原件的固定分页副本不存在；不能猜测历史坐标，请重新关联后选择");
   Bitmap whole=null,crop=null;
   try{
    int rotation;
    try(PDDocument geometry=PDDocument.load(pdf)){rotation=geometry.getPage(page).getRotation();}
    JSONObject meta=store.getPage(vid,page);
    if(!meta.isNull("rotation")&&meta.getInt("rotation")!=rotation)throw new IOException("来源页面旋转已不匹配；请核对后重试");
    RectF canonical=new RectF((float)box.getDouble(0),(float)box.getDouble(1),(float)box.getDouble(2),(float)box.getDouble(3));
    if(canonical.isEmpty()||canonical.left<0||canonical.top<0||canonical.right>1||canonical.bottom>1)throw new IOException("来源区域非法");
    whole=renderForCrop(pdf,page);crop=PaperRecognition.crop(whole,canonical,rotation);
    if(polygon!=null){Bitmap masked=maskPolygon(crop,whole.getWidth(),whole.getHeight(),canonical,rotation,polygon);if(crop!=whole)crop.recycle();crop=masked;}
    return writeImage(crop,"来源第 "+(page+1)+" 页");
   }finally{
    if(crop!=null&&crop!=whole)crop.recycle();if(whole!=null)whole.recycle();
    // Fixed rendering derivative belongs to the source store, not this document.
   }
  }
  static Bitmap maskPolygon(Bitmap cropped,int pageWidth,int pageHeight,RectF canonical,int rotation,JSONArray points)throws Exception{
   if(points.length()<3)throw new IOException("套索点不足");RectF display=PaperRecognition.toDisplay(canonical,rotation);
   int x=Math.max(0,(int)Math.floor(display.left*pageWidth)),y=Math.max(0,(int)Math.floor(display.top*pageHeight));
   Path path=new Path();for(int i=0;i<points.length();i++){
    JSONArray pt=points.getJSONArray(i);float u=(float)pt.getDouble(0),v=(float)pt.getDouble(1);
    if(u<canonical.left-.000002||v<canonical.top-.000002||u>canonical.right+.000002||v>canonical.bottom+.000002)throw new IOException("套索点超出来源区域");
    RectF p=PaperRecognition.toDisplay(new RectF(u,v,u,v),rotation);float px=p.left*pageWidth-x,py=p.top*pageHeight-y;
    if(i==0)path.moveTo(px,py);else path.lineTo(px,py);
   }path.close();path.setFillType(Path.FillType.EVEN_ODD);
   Bitmap masked=Bitmap.createBitmap(cropped.getWidth(),cropped.getHeight(),Bitmap.Config.ARGB_8888);
   Canvas c=new Canvas(masked);c.drawColor(Color.WHITE);c.save();c.clipPath(path);c.drawBitmap(cropped,0,0,null);c.restore();return masked;
  }
  static Bitmap renderForCrop(File pdf,int page)throws IOException{
   ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer;
   try{renderer=new PdfRenderer(fd);}catch(Exception e){fd.close();throw new IOException("原件无法渲染",e);}
   try(PdfRenderer r=renderer;PdfRenderer.Page p=r.openPage(page)){
    float scale=Math.min(3f,2600f/Math.max(p.getWidth(),p.getHeight()));
    Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(scale*p.getWidth())),Math.max(1,Math.round(scale*p.getHeight())),Bitmap.Config.ARGB_8888);
    try{b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;}
    catch(RuntimeException e){b.recycle();throw e;}
   }
  }
  static Document existing(File root,String id)throws Exception{
   requireId(id);File dir=new File(root,id);
   if(!dir.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!new File(dir,"head.json").isFile())throw new IOException("页面不存在");
   return new Document(root,id,"","",false);
  }
  static JSONArray list(File root)throws Exception{
   synchronized(PaperEditor.class){return listPublished(root);}
  }
  static JSONArray listPublished(File root)throws Exception{return scan(root,false);}
  static JSONArray scan(File root,boolean includePending)throws Exception{
   Catalog catalog=new Catalog(root);JSONArray results=new JSONArray();File[] entries=root.listFiles();if(entries==null)return results;
   Arrays.sort(entries,(a,b)->Long.compare(new File(b,"head.json").lastModified(),new File(a,"head.json").lastModified()));
   for(File f:entries)if(f.isDirectory()&&ID.matcher(f.getName()).matches()){
    File state=new File(f,"head.json");if(!state.exists()&&!new File(state.getPath()+".bak").exists())continue;
    try{JSONObject doc=read(state);if(catalog.project(doc)&&f.getName().equals(doc.optString("document_id"))&&doc.optJSONArray("blocks")!=null&&(includePending||!doc.optBoolean("pending_review")))results.put(doc);}catch(Exception bad){android.util.Log.w("Paper","Skipped unreadable document");}
   }return results;
  }
  JSONObject updateAnchoredBlock(long expected,String blockId,String text)throws Exception{
   if(text.indexOf('\n')>=0)throw new IOException("当前按行更新；整段请使用 Markdown 编辑");
   synchronized(PaperEditor.class){
    JSONObject state=get();if(state.getLong("revision")!=expected)throw new Conflict();
    JSONArray arr=state.getJSONArray("blocks");for(int i=0;i<arr.length();i++){
     JSONObject b=arr.getJSONObject(i);if(!blockId.equals(b.getString("block_id")))continue;
     b.put("text",text);if(b.getJSONArray("annotations").length()>0)b.put("annotations_need_review",true);
     if(b.getJSONArray("sources").length()>0)b.put("source_scope","derived");
     state.put("revision",expected+1);publish(state);return state;
    }
    throw new IOException("内容块不存在");
   }
  }
  /** Resolve derivative source references against the authoritative PaperStore, not a copied source table. */
  JSONArray getSources(PaperStore store,String blockId)throws Exception{
   JSONObject state=get();JSONArray blocks=state.getJSONArray("blocks");String workspace=state.optString("workspace_id","");JSONArray out=new JSONArray();
   for(int i=0;i<blocks.length();i++){
    JSONObject b=blocks.getJSONObject(i);if(!blockId.equals(b.getString("block_id")))continue;
    if(b.optBoolean("sources_need_review",false))throw new IOException("相同文本重排，来源位置需人工核对");
    JSONArray ids=b.getJSONArray("sources");for(int j=0;j<ids.length();j++){
     String key=ids.getString(j);JSONObject anchor=store.getAnchor(key);
     if(anchor==null){out.put(new JSONObject().put("anchor_id",key).put("status","missing"));continue;}
     JSONObject version=store.getVersion(anchor.getString("version_id"));
     if(version==null||(!workspace.isEmpty()&&!workspace.equals(version.getString("workspace_id"))))throw new IOException("来源不属于当前工作区");
     out.put(new JSONObject(anchor.toString()).put("version",version));
    }return out;
   }throw new IOException("内容块不存在");
  }
  /** Apply an AI edit with expected revision and operation ID; receipts are part of same head commit. */
  JSONObject applyPatch(long expected,String operationId,String blockId,String text)throws Exception{
   return applyPatch(expected,operationId,blockId,text,()->{});
  }
  JSONObject applyPatch(long expected,String operationId,String blockId,String text,BookText.Guard guard)throws Exception{
   requireId(operationId);if(text.indexOf('\n')>=0)throw new IOException("单块修改不允许换行");
   synchronized(PaperEditor.class){
    JSONObject state=get();JSONObject receipts=state.optJSONObject("receipts");if(receipts==null)receipts=new JSONObject();
    JSONObject old=receipts.optJSONObject(operationId);
    if(old!=null){if(old.getLong("expected_revision")!=expected||!blockId.equals(old.getString("block_id"))||!text.equals(old.getString("text")))throw new IOException("重复操作 ID 对应不同请求");return copy(old).put("replayed",true);}
    long rev=state.getLong("revision");
    if(rev!=expected)return new JSONObject().put("status","conflict").put("revision",rev);
    JSONObject humanDraft=draft();if(humanDraft!=null&&!humanDraft.getString("markdown").equals(toMarkdown(state.getJSONArray("blocks"))))return new JSONObject().put("status","conflict").put("revision",rev).put("reason","unsaved_human_draft");
    JSONArray arr=state.getJSONArray("blocks");for(int i=0;i<arr.length();i++){
     JSONObject b=arr.getJSONObject(i);if(!blockId.equals(b.getString("block_id")))continue;
     b.put("text",text);if(b.getJSONArray("annotations").length()>0)b.put("annotations_need_review",true);
     if(b.getJSONArray("sources").length()>0)b.put("source_scope","derived");
     JSONObject receipt=new JSONObject().put("expected_revision",expected).put("revision",rev+1).put("block_id",blockId).put("text",text).put("status","applied");
     receipts.put(operationId,receipt);state.put("receipts",receipts).put("revision",rev+1);
     stage(state);guard.check();publishHead(state);return receipt;
    }throw new IOException("内容块不存在");
   }
  }
  JSONObject importExternal(long base,String incoming)throws Exception{
   synchronized(PaperEditor.class){
    JSONObject current=get();long rev=current.getLong("revision");
    String now=toMarkdown(current.getJSONArray("blocks"));
    if(now.equals(incoming))return current;
    JSONObject humanDraft=draft();if(humanDraft!=null&&!humanDraft.getString("markdown").equals(now)){saveConflict(base,rev,incoming);throw new Conflict();}
    File past=new File(new File(versions,Long.toString(base)),"state.json");
    if(base<0||base>rev||!past.isFile()){saveConflict(base,rev,incoming);throw new Conflict();}
    String origin=toMarkdown(read(past).getJSONArray("blocks"));
    String merged=merge(origin,now,incoming);
    if(merged==null){saveConflict(base,rev,incoming);throw new Conflict();}
    return save(rev,merged);
   }
  }
  // Conservative three-way merge: one contiguous change per side, disjoint ranges only.
  static String merge(String base,String ours,String theirs){
   if(ours.equals(theirs))return ours;if(base.equals(ours))return theirs;if(base.equals(theirs))return ours;
   String[] b=base.split("\\n",-1),o=ours.split("\\n",-1),t=theirs.split("\\n",-1);Change a=Change.of(b,o),z=Change.of(b,t);
   if(a.start==z.start||!(a.end<=z.start||z.end<=a.start))return null;
   ArrayList<String> lines=new ArrayList<>(Arrays.asList(b));Change first=a.start>z.start?a:z,second=first==a?z:a;
   first.apply(lines);second.apply(lines);return android.text.TextUtils.join("\n",lines);
  }
  static final class Change{
   final int start,end;final List<String> replacement;
   Change(int start,int end,List<String> replacement){this.start=start;this.end=end;this.replacement=replacement;}
   static Change of(String[] base,String[] changed){
    int p=0,s=0;while(p<base.length&&p<changed.length&&base[p].equals(changed[p]))p++;
    while(s<base.length-p&&s<changed.length-p&&base[base.length-1-s].equals(changed[changed.length-1-s]))s++;
    return new Change(p,base.length-s,Arrays.asList(Arrays.copyOfRange(changed,p,changed.length-s)));
   }
   void apply(List<String> list){list.subList(start,end).clear();list.addAll(start,replacement);}
  }
  JSONObject get()throws Exception{synchronized(PaperEditor.class){JSONObject d=read(head);if(!new Catalog(directory.getParentFile()).project(d))throw new SecurityException();return d;}}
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
   int n=before.length(),m=next.length;if((long)n*m>4000000L)throw new IOException("文档过大，请分成多个文档编辑");
   String[] prior=new String[n];int[] match=new int[m];Arrays.fill(match,-1);boolean[] used=new boolean[n];
   HashMap<String,Integer> oldCounts=new HashMap<>(),newCounts=new HashMap<>();
   for(int i=0;i<n;i++){prior[i]=before.getJSONObject(i).getString("text");oldCounts.put(prior[i],oldCounts.getOrDefault(prior[i],0)+1);}
   for(String line:next)newCounts.put(line,newCounts.getOrDefault(line,0)+1);
   int[][] dp=new int[n+1][m+1];for(int i=n-1;i>=0;i--)for(int j=m-1;j>=0;j--)dp[i][j]=prior[i].equals(next[j])?1+dp[i+1][j+1]:Math.max(dp[i+1][j],dp[i][j+1]);
   ArrayList<int[]> boundaries=new ArrayList<>();boundaries.add(new int[]{-1,-1});int i=0,j=0;
   while(i<n&&j<m){
    if(prior[i].equals(next[j])){match[j]=i;used[i]=true;boundaries.add(new int[]{i,j});i++;j++;}
    else if(dp[i+1][j]>=dp[i][j+1])i++;else j++;
   }boundaries.add(new int[]{n,m});
   // Recover unique unchanged lines moved across LCS anchors (including source images and ink).
   Map<String,Integer> unique=new HashMap<>();for(i=0;i<n;i++)if(!used[i]&&oldCounts.get(prior[i])==1)unique.put(prior[i],i);
   for(j=0;j<m;j++)if(match[j]<0&&newCounts.get(next[j])==1&&unique.containsKey(next[j])){i=unique.get(next[j]);match[j]=i;used[i]=true;}
   // Only pair changed spans if the remaining lengths agree inside unchanged anchors.
   for(int k=1;k<boundaries.size();k++){
    int[] a=boundaries.get(k-1),b=boundaries.get(k);ArrayList<Integer> olds=new ArrayList<>(),news=new ArrayList<>();
    for(i=a[0]+1;i<b[0];i++)if(!used[i])olds.add(i);
    for(j=a[1]+1;j<b[1];j++)if(match[j]<0)news.add(j);
    if(olds.size()==news.size())for(int q=0;q<olds.size();q++){i=olds.get(q);j=news.get(q);match[j]=i;used[i]=true;}
   }
   boolean changed=!Arrays.equals(prior,next);JSONArray out=new JSONArray();
   for(j=0;j<m;j++){
    if(match[j]<0){out.put(block(next[j]));continue;}
    JSONObject x=copy(before.getJSONObject(match[j]));boolean textChanged=!x.getString("text").equals(next[j]);
    boolean ambiguous=changed&&!textChanged&&(oldCounts.getOrDefault(next[j],0)>1||newCounts.getOrDefault(next[j],0)>1);
    if(textChanged||ambiguous){
     if(x.optJSONArray("annotations")!=null&&x.getJSONArray("annotations").length()>0)x.put("annotations_need_review",true);
     if(x.optJSONArray("sources")!=null&&x.getJSONArray("sources").length()>0){x.put("source_scope","derived");if(ambiguous||textChanged)x.put("sources_need_review",true);}
    }
    x.put("text",next[j]);out.put(x);
   }return out;
  }
  /** Explicit block reorder is based on IDs, even when duplicate text exists. */
  JSONObject reorderBlocks(long expected,JSONArray ordered)throws Exception{
   synchronized(PaperEditor.class){
    JSONObject state=get();if(state.getLong("revision")!=expected)throw new Conflict();
    JSONObject pending=draft();if(pending!=null&&!pending.getString("markdown").equals(toMarkdown(state.getJSONArray("blocks"))))throw new Conflict();
    JSONArray old=state.getJSONArray("blocks");if(ordered.length()!=old.length())throw new IOException("必须保留每个内容块");
    HashMap<String,JSONObject> byId=new HashMap<>();for(int i=0;i<old.length();i++){JSONObject b=old.getJSONObject(i);byId.put(b.getString("block_id"),b);}
    JSONArray next=new JSONArray();for(int i=0;i<ordered.length();i++){JSONObject b=byId.remove(ordered.getString(i));if(b==null)throw new IOException("未知或重复块编号");next.put(b);}
    state.put("blocks",next).put("revision",expected+1);publish(state);return state;
   }
  }
  JSONObject editInk(long expected,String blockId,int ordinal,JSONArray strokes,String action)throws Exception{
   synchronized(PaperEditor.class){
    JSONObject state=get();if(state.getLong("revision")!=expected)throw new Conflict();
    JSONObject pending=draft();if(pending!=null&&!pending.getString("markdown").equals(toMarkdown(state.getJSONArray("blocks"))))throw new Conflict();
    String signature=null;JSONArray layout=state.optJSONArray("layout");if(layout!=null)for(int i=0;i<layout.length();i++){JSONObject mark=layout.getJSONObject(i);if(blockId.equals(mark.getString("block_id"))&&mark.optInt("region",-1)==ordinal){signature=mark.optString("signature","");break;}}
    if(signature==null||signature.isEmpty())throw new IOException("段落位置已变化，请重新生成页面");
    JSONArray blocks=state.getJSONArray("blocks");
    for(int i=0;i<blocks.length();i++){
     JSONObject b=blocks.getJSONObject(i);if(!blockId.equals(b.getString("block_id")))continue;
     JSONArray existing=b.getJSONArray("annotations");
     if("append".equals(action)){
      if(strokes==null||strokes.length()==0||strokes.length()>200)throw new IOException("无有效笔迹");
      if(b.optBoolean("annotations_need_review",false))throw new IOException("旧笔迹待核对，请先确认或删除");
      for(int k=0;k<strokes.length();k++){JSONObject st=strokes.getJSONObject(k);JSONArray points=st.getJSONArray("points");if(points.length()<2||points.length()>5000)throw new IOException("笔迹点数错误");
       for(int p=0;p<points.length();p++){JSONArray pt=points.getJSONArray(p);if(pt.length()!=3)throw new IOException("笔迹点格式错误");for(int q=0;q<3;q++){double v=pt.getDouble(q);if(!Double.isFinite(v)||v<0||v>1)throw new IOException("笔迹超出段落");}}
       double width=st.getDouble("width");if(!Double.isFinite(width)||width<.2||width>12)throw new IOException("画笔宽度错误");
       existing.put(new JSONObject().put("annotation_id",UUID.randomUUID().toString()).put("region",ordinal).put("signature",signature).put("points",points).put("color",st.getInt("color")).put("width",width));
      }
     }else if("undo".equals(action)){
      int index=-1;for(int k=existing.length()-1;k>=0;k--)if(existing.getJSONObject(k).getInt("region")==ordinal){index=k;break;}if(index<0)throw new IOException("这里没有可撤回笔迹");existing.remove(index);
     }else if("review".equals(action)){
      for(int k=0;k<existing.length();k++)existing.getJSONObject(k).put("region",ordinal).put("signature",signature);
      b.put("annotations_need_review",false);
     }else throw new IOException("未知笔迹操作");
     if(existing.length()==0)b.put("annotations_need_review",false);
     state.put("revision",expected+1);publish(state);return state;
    }throw new IOException("段落不存在");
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
  JSONArray listConflicts()throws Exception{JSONArray result=new JSONArray();File[] files=conflicts.listFiles();if(files!=null){Arrays.sort(files,(a,b)->Long.compare(a.lastModified(),b.lastModified()));for(File f:files)if(f.getName().endsWith(".json"))result.put(read(f).put("conflict_id",f.getName()).put("saved_at",f.lastModified()));}return result;}
  static String diff(String current,String incoming){
   String[] a=current.split("\\n",-1),b=incoming.split("\\n",-1);if((long)a.length*b.length>4000000L)return "内容较大，请分别检查完整副本。";int[][] lcs=new int[a.length+1][b.length+1];for(int i=a.length-1;i>=0;i--)for(int j=b.length-1;j>=0;j--)lcs[i][j]=a[i].equals(b[j])?1+lcs[i+1][j+1]:Math.max(lcs[i+1][j],lcs[i][j+1]);
   int i=0,j=0;StringBuilder out=new StringBuilder();while(i<a.length||j<b.length){if(i<a.length&&j<b.length&&a[i].equals(b[j])){i++;j++;continue;}if(i<a.length&&(j>=b.length||lcs[i+1][j]>=lcs[i][j+1])){out.append("- ").append(i+1).append(" | ").append(a[i++]).append('\n');}else{out.append("+ ").append(j+1).append(" | ").append(b[j++]).append('\n');}if(out.length()>24000){out.append("…（差异显示已截断，完整副本仍保留）");break;}}return out.length()==0?"没有文本差异":out.toString();
  }
  static String libraryName(JSONObject state){return state.optString("library_name","未分类");}
  static java.util.TreeSet<String> libraryNames(File root)throws Exception{
   java.util.TreeSet<String> names=new java.util.TreeSet<>();
   names.addAll(new Catalog(root).names(false));JSONArray all=list(root);for(int j=0;j<all.length();j++)names.add(libraryName(all.getJSONObject(j)));return names;
  }
  JSONObject confirmReview(long expected,String library)throws Exception{
   library=library.trim();if(library.isEmpty()||library.length()>64||library.contains("\n"))throw new IOException("请输入 1 至 64 个字符的库名");
   synchronized(PaperEditor.class){
    JSONObject state=get();
    if(!state.optBoolean("pending_review"))return state;
    if(state.getLong("revision")!=expected)throw new Conflict();
    File root=directory.getParentFile();
    Catalog.valid(library);Catalog.available(root,library);
    Catalog catalog=new Catalog(root);JSONObject owner=catalog.find(library);
    if(owner==null){owner=catalog.register(library);catalog.save();}
    state.put("book_id",owner.getString("book_id")).put("library_name",library).put("pending_review",false).put("revision",expected+1);
    publish(state);return state;
   }
  }
  JSONObject restore(long expected,long old)throws Exception{
   synchronized(PaperEditor.class){
    if(revision()!=expected)throw new Conflict();
    JSONObject state=read(new File(new File(versions,Long.toString(old)),"state.json"));state.put("pending_review",get().optBoolean("pending_review"));if(get().has("library_name"))state.put("library_name",libraryName(get()));state.remove("book_id");if(get().has("book_id"))state.put("book_id",get().getString("book_id"));JSONObject receipts=get().optJSONObject("receipts");if(receipts!=null)state.put("receipts",receipts);state.put("revision",expected+1);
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
   File input=File.createTempFile("attachment-",".tmp",assets);
   Bitmap b=null;
   try{
    try(OutputStream out=new FileOutputStream(input)){byte[] buf=new byte[8192];int n;long size=0;while((n=source.read(buf))!=-1){size+=n;if(size>64L*1024*1024)throw new IOException("图片文件超过 64 MiB");out.write(buf,0,n);}}
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(input.getPath(),bounds);
    if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("图片无法打开");
    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=1;
    while(Math.max(bounds.outWidth,bounds.outHeight)/opts.inSampleSize>4096)opts.inSampleSize*=2;
    b=BitmapFactory.decodeFile(input.getPath(),opts);if(b==null)throw new IOException("图片无法打开");
    return writeImage(b,"");
   }finally{if(b!=null)b.recycle();input.delete();}
  }
  String writeImage(Bitmap bitmap,String alt)throws IOException{
   File f=new File(assets,UUID.randomUUID().toString()+".png");AtomicFile atom=new AtomicFile(f);FileOutputStream out=null;
   try{out=atom.startWrite();if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("图片保存失败");atom.finishWrite(out);}
   catch(IOException e){if(out!=null)atom.failWrite(out);throw e;}
   return "!["+alt+"](assets/"+f.getName()+")";
  }
  void publish(JSONObject state)throws Exception{stage(state);publishHead(state);}
  void stage(JSONObject state)throws Exception{
   if(!state.optBoolean("pending_review")&&!state.has("book_id")&&state.has("library_name")){
    JSONObject owner=new Catalog(directory.getParentFile()).find(libraryName(state));
    if(owner!=null){
     if(owner.optBoolean("deleted")||!libraryName(state).equals(owner.getString("book")))throw new IOException("知识库已变化");
     state.put("book_id",owner.getString("book_id"));
    }
   }
   File ver=new File(versions,Long.toString(state.getLong("revision")));if(!ver.mkdirs()&&!ver.isDirectory())throw new IOException("版本目录无法创建");
   String md=toMarkdown(state.getJSONArray("blocks"));
   File pdf=new File(ver,"document.pdf");JSONArray layout=renderLayout(state.getJSONArray("blocks"),assets,pdf);state.put("layout",layout);
   JSONObject oldSources=state.optJSONObject("source_map");if(oldSources!=null){JSONObject retained=new JSONObject();JSONArray items=state.getJSONArray("blocks");for(int i=0;i<items.length();i++){JSONArray ids=items.getJSONObject(i).optJSONArray("sources");if(ids==null)continue;for(int j=0;j<ids.length();j++){String aid=ids.getString(j);if(oldSources.has(aid))retained.put(aid,oldSources.getJSONObject(aid));}}state.put("source_map",retained);}
   File mdFile=new File(ver,"document.md");write(mdFile,md.getBytes(StandardCharsets.UTF_8));
   state.put("outputs",new JSONObject().put("pdf_sha256",PaperSync.sha(pdf)).put("md_sha256",PaperSync.sha(mdFile)));
   write(new File(ver,"state.json"),state.toString().getBytes(StandardCharsets.UTF_8));
  }
  void publishHead(JSONObject state)throws Exception{
   long revision=state.getLong("revision");JSONObject staged=verifyVersion(revision);if(!staged.toString().equals(state.toString()))throw new IOException("暂存版本不匹配");write(head,state.toString().getBytes(StandardCharsets.UTF_8));
  }
  JSONObject verifyVersion(long revision)throws Exception{
   File ver=new File(versions,Long.toString(revision));JSONObject state=read(new File(ver,"state.json"));if(state.getLong("revision")!=revision)throw new IOException("版本编号不一致");
   File md=new File(ver,"document.md"),pdf=new File(ver,"document.pdf");if(!md.isFile()||!pdf.isFile()||pdf.length()==0)throw new IOException("版本文件缺失");
   JSONObject hashes=state.optJSONObject("outputs");if(hashes!=null&&(!hashes.getString("pdf_sha256").equals(PaperSync.sha(pdf))||!hashes.getString("md_sha256").equals(PaperSync.sha(md))))throw new IOException("版本文件校验失败");
   if(!PaperSync.sha(md).equals(PaperSync.sha(toMarkdown(state.getJSONArray("blocks")).getBytes(StandardCharsets.UTF_8))))throw new IOException("Markdown 与块版本不一致");
   return state;
  }
  List<Long> history()throws Exception{
   ArrayList<Long> list=new ArrayList<>();File[] files=versions.listFiles();long current=revision();
   if(files!=null)for(File f:files)try{long r=Long.parseLong(f.getName());if(r<=current&&new File(f,"state.json").isFile())list.add(r);}catch(NumberFormatException ignored){}
   Collections.sort(list,Collections.reverseOrder());return list;
  }
  void exportBundle(OutputStream stream)throws Exception{
   synchronized(PaperEditor.class){
    long rev=revision();verifyVersion(rev);File v=currentPdf().getParentFile();
    try(java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(stream)){
     for(String name:new String[]{"state.json","document.md","document.pdf"})zip(z,new File(v,name),name);
     LinkedHashSet<String> referenced=new LinkedHashSet<>();for(String line:markdown().split("\\n",-1)){Matcher m=IMAGE.matcher(line);if(m.matches())referenced.add(m.group(2));}
     JSONArray media=MediaStoreApi.media(get());
     for(int j=0;j<media.length();j++){
      JSONObject item=media.getJSONObject(j);File original=MediaStoreApi.payload(this,item);
      if(!PaperSync.sha(original).equals(item.getString("sha256")))throw new IOException("附件校验不符");
      referenced.add(original.getName());
      if(item.optString("preview").matches("p-[a-f0-9]{64}[.]png"))referenced.add(item.getString("preview"));
     }
     java.util.regex.Matcher refs=java.util.regex.Pattern.compile("assets/([A-Za-z0-9_-]+[.]png)").matcher(markdown());
     while(refs.find())if(new File(assets,refs.group(1)).isFile())referenced.add(refs.group(1));
     for(String name:referenced){File f=new File(assets,name);if(!f.isFile())throw new IOException("附件缺失: "+name);zip(z,f,"assets/"+name);}
    }
   }
  }
  static void zip(java.util.zip.ZipOutputStream out,File f,String name)throws IOException{
   out.putNextEntry(new java.util.zip.ZipEntry(name));try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}out.closeEntry();
  }
 }
 /** Use full Unicode CID font encoding for every visible glyph. PDFBox emits ToUnicode when subsetting,
  * avoiding Skia PdfDocument's missing CJK text map on Android 10/16. Layout and PDF share one font.
  */
 static final class Renderer implements AutoCloseable{
  final PDDocument pdf=new PDDocument();PDPageContentStream stream;PDType0Font unicode;

  static final int WIDTH=595,HEIGHT=842,MARGIN=42,INNER=WIDTH-MARGIN*2;
  float y;int pageNumber=-1,regionOrdinal;String blockId;JSONObject activeBlock;final JSONArray locations=new JSONArray();
  Renderer()throws IOException{try{next();}catch(IOException e){pdf.close();throw e;}}
  // PDFBox's stream parser duplicates the entire CJK font in the Java heap.
  // Publish a complete private cache file before opening the file-backed parser.
  static synchronized File fontFile()throws IOException{
   File dir=new File(System.getProperty("java.io.tmpdir"));
   File cached=new File(dir,"paper-sc-45.ttf");
   if(cached.isFile()&&cached.length()>0)return cached;
   File tmp=File.createTempFile("paper-sc-", ".tmp",dir);
   try{
    try(InputStream in=PDFBoxResourceLoader.getStream("fonts/PaperSansSC-Regular.ttf");FileOutputStream out=new FileOutputStream(tmp)){
     byte[] buf=new byte[32768];
     for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);
    }
    if(!tmp.renameTo(cached))throw new IOException("字体缓存写入失败");
    return cached;
   }finally{tmp.delete();}
  }
  PDType0Font font()throws IOException{
   if(unicode==null)unicode=PDType0Font.load(pdf,fontFile());
   return unicode;
  }
  void next()throws IOException{
   if(stream!=null){stream.close();stream=null;}
   PDPage page=new PDPage(new PDRectangle(WIDTH,HEIGHT));pdf.addPage(page);
   stream=new PDPageContentStream(pdf,page);y=MARGIN;pageNumber++;
  }
  // One grapheme is one wrapping, positioning and font-selection unit.
  final android.icu.text.BreakIterator graphemes=android.icu.text.BreakIterator.getCharacterInstance(Locale.ROOT);
  String segmented;
  int end(String s,int start){
   if(segmented!=s){graphemes.setText(s);segmented=s;}
   int n=graphemes.following(start);
   return n>start?n:start+Character.charCount(s.codePointAt(start));
  }
  static volatile android.content.res.AssetManager resources;
  static volatile Typeface multilingual;
  static synchronized Typeface typeface(){
   if(multilingual!=null)return multilingual;
   if(resources==null)return Typeface.DEFAULT;
   Typeface.CustomFallbackBuilder chain=null;
   try{
    for(String name:resources.list("lang")){
     if(!name.endsWith(".ttf")&&!name.endsWith(".otf"))continue;
     try{
      android.graphics.fonts.Font font=new android.graphics.fonts.Font.Builder(resources,"lang/"+name).build();
      android.graphics.fonts.FontFamily family=new android.graphics.fonts.FontFamily.Builder(font).build();
      if(chain==null)chain=new Typeface.CustomFallbackBuilder(family);else chain.addCustomFallback(family);
     }catch(Exception ex){android.util.Log.w("Paper","Skipping font "+name,ex);}
    }
    if(chain!=null)multilingual=chain.setSystemFallback("sans-serif").build();
   }catch(Exception ex){android.util.Log.w("Paper","System fonts only",ex);}
   return multilingual==null?Typeface.DEFAULT:multilingual;
  }
  final TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
  {paint.setTextSize(80);paint.setColor(Color.BLACK);paint.setTypeface(typeface());}
  PDType0Font latin;
  boolean unavailable;
  PDType0Font latin(){
   if(latin==null&&!unavailable)try(InputStream in=PDFBoxResourceLoader.getStream("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf")){
    latin=PDType0Font.load(pdf,in,true);
   }catch(Exception ex){unavailable=true;}
   return latin;
  }
  static class Glyph{
   PDType0Font face;float advance;String shown;
   com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject image;
  }
  final HashMap<String,Glyph> cache=new HashMap<>();
  boolean vector(Glyph g,PDType0Font face,String unit){
   if(face==null)return false;
   try{float width=face.getStringWidth(unit)/1000f;if(width<=0)return false;
    g.face=face;g.advance=width;return true;
   }catch(IOException|IllegalArgumentException unsupported){return false;}
  }
  Glyph glyph(String unit)throws IOException{
   Glyph g=cache.get(unit);if(g!=null)return g;
   g=new Glyph();int cp=unit.codePointAt(0);
   boolean single=unit.length()==Character.charCount(cp);
   boolean emoji=android.icu.lang.UCharacter.hasBinaryProperty(cp,android.icu.lang.UProperty.EMOJI_PRESENTATION);
   if(single&&!emoji&&cp<=0xffff&&!Character.isISOControl(cp)&&Character.getType(cp)!=Character.FORMAT
     &&(vector(g,font(),unit)||vector(g,latin(),unit))){cache.put(unit,g);return g;}
   String shown=unit;
   if(single&&Character.getType(cp)==Character.FORMAT){g.advance=0;g.shown="";cache.put(unit,g);return g;}
   if(!paint.hasGlyph(unit)){
    StringBuilder fallback=new StringBuilder();
    for(int i=0;i<unit.length();){
     int c=unit.codePointAt(i);int j=i+Character.charCount(c);String part=unit.substring(i,j);
     if(Character.getType(c)==Character.FORMAT||c==0xfe0f||c==0xfe0e||paint.hasGlyph(part))fallback.append(part);
     else fallback.append("[U+").append(Integer.toHexString(c).toUpperCase(Locale.ROOT)).append("]");
     i=j;
    }
    shown=fallback.toString();
   }
   g.shown=shown;g.advance=Math.min(10f,Math.max(.02f,paint.measureText(shown)/80f));
   cache.put(unit,g);return g;
  }
  static boolean shaped(String s){
   for(int i=0;i<s.length();){int cp=s.codePointAt(i);i+=Character.charCount(cp);
    if((cp>=0x590&&cp<=0x10ff)||(cp>=0x1780&&cp<=0x18af)||(cp>=0xa980&&cp<=0xaaff)||(cp>=0x1100&&cp<=0x11ff)||(cp>=0x1a00&&cp<=0x1cff)||(cp>=0x11000&&cp<=0x11fff)||Character.getDirectionality(cp)==Character.DIRECTIONALITY_RIGHT_TO_LEFT||Character.getDirectionality(cp)==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)return true;}
   return false;
  }
  StaticLayout layout(String s){
   return StaticLayout.Builder.obtain(s,0,s.length(),paint,Math.max(1,(int)Math.ceil(Layout.getDesiredWidth(s,paint))+8))
     .setIncludePad(false).setMaxLines(1).build();
  }
  float cursorX(String s,int offset,float size)throws IOException{
   if(shaped(s)){StaticLayout l=layout(s);return (l.getPrimaryHorizontal(Math.min(offset,s.length()))-l.getLineLeft(0))*size/80;}
   float x=0;for(int i=0;i<offset&&i<s.length();){int n=end(s,i);x+=glyph(s.substring(i,n)).advance*size;i=n;}return x;
  }
  List<String> wrap(String raw,float limit,float size)throws IOException{
   String text=raw.replace("\t","    ");ArrayList<String> out=new ArrayList<>();if(text.isEmpty()){out.add("");return out;}
   if(shaped(text)){
    StaticLayout flow=StaticLayout.Builder.obtain(text,0,text.length(),paint,Math.max(1,(int)(limit*80/size)))
     .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
    int from=0;
    for(int line=0;line<flow.getLineCount()&&from<text.length();line++){
     int to=flow.getLineEnd(line);if(to<=from)continue;
     graphemes.setText(text);segmented=text;
     if(!graphemes.isBoundary(to))to=graphemes.following(to);
     if(to<=from)to=text.length();
     out.add(text.substring(from,to));from=to;
    }
    if(from<text.length())out.add(text.substring(from));return out;
   }
   int start=0;
   while(start<text.length()){
    int pos=start,whitespace=-1;float advance=0;
    while(pos<text.length()){
     int cp=text.codePointAt(pos),n=end(text,pos);
     String unit=text.substring(pos,n);
     float next=advance+size*glyph(unit).advance;
     if(next>limit&&pos>start)break;
     advance=next;pos=n;if(Character.isWhitespace(cp))whitespace=pos;
    }
    if(pos<text.length()&&whitespace>start)pos=whitespace;
    if(pos==start)throw new IOException("无法分页文字");
    out.add(text.substring(start,pos));start=pos;
   }return out;
  }
  static String actual(String raw){
   StringBuilder hex=new StringBuilder("FEFF");String digits="0123456789ABCDEF";
   for(int i=0;i<raw.length();i++)for(int shift=12;shift>=0;shift-=4)hex.append(digits.charAt((raw.charAt(i)>>shift)&15));
   return hex.toString();
  }
  void raster(String raw,Glyph g,float x,float top,float size,StaticLayout l)throws IOException{
   if(g.advance<=0||g.shown.isEmpty())return;
   if(g.image==null){
    int w=Math.min(4096,(int)Math.ceil(g.advance*80)+12);
    Bitmap bitmap=Bitmap.createBitmap(w,224,Bitmap.Config.ARGB_8888);
    try{
     Canvas canvas=new Canvas(bitmap);
     if(l==null){
      float scale=Math.min(1,(w-12)/Math.max(1f,paint.measureText(g.shown)));
      canvas.translate(6,148);canvas.scale(scale,1);canvas.drawText(g.shown,0,0,paint);
     }else{canvas.translate(6-l.getLineLeft(0),148-l.getLineBaseline(0));l.draw(canvas);}
     g.image=LosslessFactory.createFromImage(pdf,bitmap);
    }finally{bitmap.recycle();}
   }
   stream.appendRawCommands("/Span << /ActualText <"+actual(raw)+"> >> BDC\n");
   try{stream.drawImage(g.image,x-6*size/80,HEIGHT-top-size-76*size/80,g.image.getWidth()*size/80,224*size/80);}
   finally{stream.appendRawCommands("EMC\n");}
  }
  void line(String value,float x,float top,float size)throws IOException{
   if(value.isEmpty())return;
   if(shaped(value)){
    StaticLayout l=layout(value);Glyph g=new Glyph();g.shown=value;g.advance=l.getLineWidth(0)/80;
    raster(value,g,x,top,size,l);return;
   }
   for(int i=0;i<value.length();){
    int n=end(value,i);String unit=value.substring(i,n);Glyph g=glyph(unit);
    if(g.face==null){raster(unit,g,x,top,size,null);x+=g.advance*size;i=n;continue;}
    float advance=g.advance;
    while(n<value.length()){
     int j=end(value,n);Glyph other=glyph(value.substring(n,j));if(other.face!=g.face)break;
     advance+=other.advance;n=j;
    }
    stream.beginText();try{
     stream.setFont(g.face,size);stream.setNonStrokingColor(0,0,0);stream.newLineAtOffset(x,HEIGHT-top-size);
     stream.showText(value.substring(i,n));
    }finally{stream.endText();}
    x+=advance*size;i=n;
   }
  }
  void mark(float left,float top,float right,float bottom,String signature)throws IOException{
   if(blockId==null)return;try{
    int ordinal=regionOrdinal++;locations.put(new JSONObject().put("block_id",blockId).put("page",pageNumber).put("region",ordinal).put("signature",signature).put("rect",new JSONArray().put((double)(left/WIDTH)).put((double)(top/HEIGHT)).put((double)(Math.min(WIDTH,right)/WIDTH)).put((double)(Math.min(HEIGHT,bottom)/HEIGHT))));
    if(activeBlock==null||activeBlock.optBoolean("annotations_need_review",false))return;JSONArray ink=activeBlock.optJSONArray("annotations");if(ink==null)return;
    for(int i=0;i<ink.length();i++){JSONObject a=ink.getJSONObject(i);if(a.getInt("region")!=ordinal)continue;if(!signature.equals(a.optString("signature"))){activeBlock.put("annotations_need_review",true);continue;}JSONArray points=a.getJSONArray("points");int color=a.getInt("color");
     stream.setStrokingColor(Color.red(color),Color.green(color),Color.blue(color));stream.setLineCapStyle(1);
     for(int j=1;j<points.length();j++){JSONArray p=points.getJSONArray(j-1),q=points.getJSONArray(j);float width=(float)(a.getDouble("width")*Math.max(.15,(p.getDouble(2)+q.getDouble(2))*.5));stream.setLineWidth(width);
      stream.moveTo((float)(left+p.getDouble(0)*(right-left)),HEIGHT-(float)(top+p.getDouble(1)*(bottom-top)));
      stream.lineTo((float)(left+q.getDouble(0)*(right-left)),HEIGHT-(float)(top+q.getDouble(1)*(bottom-top)));stream.stroke();}
    }
   }catch(JSONException e){throw new IOException("布局或笔迹记录失败",e);}
  }
  void text(String text,float size,boolean bold)throws IOException{
   float step=size+5;if(text.isEmpty()){if(y+10>HEIGHT-MARGIN)next();mark(MARGIN,y,WIDTH-MARGIN,y+10,"text:");y+=10;return;}
   for(String piece:wrap(text,INNER,size)){
    if(y+step>HEIGHT-MARGIN)next();float left=MARGIN;if(shaped(piece)&&TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(piece,0,piece.length()))left+=Math.max(0,INNER-layout(piece).getLineWidth(0)*size/80);line(piece,left,y,size);mark(left,y,WIDTH-MARGIN,y+step,"text:"+piece);y+=step;
   }y+=6;
  }
  void image(Bitmap b)throws IOException{
   float scale=Math.min((float)INNER/b.getWidth(),(HEIGHT-2*MARGIN-12f)/b.getHeight());
   float w=b.getWidth()*scale,h=b.getHeight()*scale;if(y+h>HEIGHT-MARGIN)next();
   stream.drawImage(LosslessFactory.createFromImage(pdf,b),MARGIN,HEIGHT-y-h,w,h);mark(MARGIN,y,MARGIN+w,y+h,"image:"+(activeBlock==null?"":activeBlock.optString("text")));y+=h+8;
  }
  void code(String raw)throws IOException{
   for(String piece:wrap(raw,INNER-20,11)){
    if(y+19>HEIGHT-MARGIN)next();
    stream.saveGraphicsState();
    stream.setNonStrokingColor(242,241,236);stream.addRect(MARGIN,HEIGHT-y-19,INNER,19);stream.fill();
    stream.restoreGraphicsState();
    if(!piece.isEmpty())line(piece,MARGIN+10,y+3,11);
    mark(MARGIN,y,WIDTH-MARGIN,y+19,"code:"+piece);y+=19;
   }
  }
  void table(String row)throws IOException{
   String cleaned=row.trim();if(cleaned.startsWith("|"))cleaned=cleaned.substring(1);if(cleaned.endsWith("|"))cleaned=cleaned.substring(0,cleaned.length()-1);
   String[] cells=cleaned.split("\\|",-1);if(cells.length>12){text(row,12,false);return;}
   boolean divider=true;for(String c:cells)if(!c.trim().matches(":?-{2,}:?"))divider=false;if(divider)return;
   float cellWidth=(float)INNER/cells.length,size=11,step=16;
   List<List<String>> all=new ArrayList<>();int count=1;
   for(String cell:cells){List<String> lines=wrap(cell.trim(),Math.max(1,cellWidth-8),size);all.add(lines);count=Math.max(count,lines.size());}
   int start=0;
   while(start<count){
    if(y+step+8>HEIGHT-MARGIN)next();
    int n=Math.min(count-start,Math.max(1,(int)((HEIGHT-MARGIN-y-8)/step)));float h=n*step+8;
    for(int col=0;col<cells.length;col++){
     float x=MARGIN+col*cellWidth;stream.setStrokingColor(205,205,205);stream.setLineWidth(.5f);stream.addRect(x,HEIGHT-y-h,cellWidth,h);stream.stroke();
     List<String> lines=all.get(col);for(int k=0;k<n&&start+k<lines.size();k++)line(lines.get(start+k),x+4,y+4+k*step,size);
    }
    mark(MARGIN,y,WIDTH-MARGIN,y+h,"table:"+start+":"+n+":"+row);y+=h;start+=n;if(start<count)next();
   }
  }
  void finish(File dest)throws IOException{
   if(stream!=null){stream.close();stream=null;}
   AtomicFile a=new AtomicFile(dest);FileOutputStream out=null;
   try{out=a.startWrite();pdf.save(out);a.finishWrite(out);}catch(IOException e){if(out!=null)a.failWrite(out);throw e;}
   catch(RuntimeException e){if(out!=null)a.failWrite(out);throw e;}
  }
  public void close()throws IOException{try{if(stream!=null)stream.close();}finally{pdf.close();}}
 }
 static void renderLiteral(String text,File dest)throws IOException{
  try(Renderer r=new Renderer()){for(String line:text.replace("\r\n","\n").replace('\r','\n').split("\\n",-1))r.text(line,13,false);r.finish(dest);}
 }
 static JSONArray renderLayout(JSONArray blocks,File assets,File dest)throws IOException{
  try(Renderer r=new Renderer();Typeset layout=new Typeset(r,assets)){
   layout.render(blocks);r.finish(dest);return r.locations;
  }catch(JSONException e){throw new IOException("内容块无效",e);}
 }
 static void render(String md,File assets,File dest)throws IOException{
  try{renderLayout(Document.reconcile(new JSONArray(),md),assets,dest);}catch(Exception error){throw new IOException(error);}
 }
 static void renderLine(Renderer r,String line,File assets)throws IOException{
   Matcher m=IMAGE.matcher(line);
   if(m.matches()){Bitmap b=MediaFiles.sample(new File(assets,m.group(2)),2400);if(b==null)throw new IOException("attachment missing: "+m.group(2));try{r.image(b);}finally{b.recycle();}}
   else if(line.startsWith("|")&&line.contains("|"))r.table(line);
   else if(line.matches("^#{1,6} .*$")){int n=line.indexOf(' ');r.text(line.substring(n+1),n==1?22:n==2?18:15,true);}
   else r.text(line.startsWith("- ")?"• "+line.substring(2):line,13,false);
 }
 interface OnExport {void export(Document document);}
 interface ExportHandler {void export(Document document,String kind);}
 interface SourceHandler {void show(Document d,String blockId);}
 static final int PICK_IMAGE=9181,PICK_MARKDOWN=9182;
 interface ImportHandler {void receive(Uri uri)throws Exception;}
 static final WeakHashMap<Home,ImportHandler> pendingImage=new WeakHashMap<>(),pendingMarkdown=new WeakHashMap<>();
 static boolean handleActivityResult(Home h,int request,int result,Intent data){
  WeakHashMap<Home,ImportHandler> actions=request==PICK_IMAGE?pendingImage:request==PICK_MARKDOWN?pendingMarkdown:null;
  if(actions==null)return false;ImportHandler action=actions.remove(h);
  if(result==Activity.RESULT_OK&&data!=null&&data.getData()!=null&&action!=null)try{action.receive(data.getData());}
  catch(Exception e){Toast.makeText(h,"导入未完成："+e.getMessage(),Toast.LENGTH_LONG).show();}return true;
 }
 static void pick(Home h,int request,ImportHandler handler){
  WeakHashMap<Home,ImportHandler> map=request==PICK_IMAGE?pendingImage:pendingMarkdown;map.put(h,handler);
  Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);
  intent.setType(request==PICK_IMAGE?"image/*":"*/*");
  if(request==PICK_MARKDOWN)intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/plain","text/markdown","application/octet-stream"});
  try{h.startActivityForResult(intent,request);}catch(Exception e){map.remove(h);Toast.makeText(h,"文件选择器不可用",Toast.LENGTH_LONG).show();}
 }
 static String readMarkdown(InputStream in)throws IOException{
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;
  while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("Markdown 超过 1 MiB");out.write(b,0,n);}
  return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString().replace("\r\n","\n").replace('\r','\n');
 }
 static void openLibrary(Home h,File root,Runnable done,ExportHandler export){openLibrary(h,root,done,export,null);}
 static void openLibrary(Home h,File root,Runnable done,ExportHandler export,SourceHandler source){
  try{
   JSONArray docs=Document.list(root);String[] labels=new String[docs.length()+1];labels[0]="＋ 新建页面";
   for(int i=0;i<docs.length();i++){JSONObject x=docs.getJSONObject(i);labels[i+1]=x.optString("title","未命名")+" · r"+x.optLong("revision");}
   h.popup("我的页面",labels,k->{
    if(!root.equals(h.composerRoot()))return;
    try{
     if(k==0)h.newHandout();
     else{JSONObject x=docs.getJSONObject(k-1);openWithExports(h,root,x.getString("document_id"),x.optString("title","未命名"),"",done,export,source);}
    }catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}
   });
  }catch(Exception e){Toast.makeText(h,"页面列表无法打开："+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 static void openFromStore(Home h,File root,PaperStore store,String workspaceId,String title,JSONArray excerpts,Runnable done,ExportHandler export){openFromStore(h,root,store,workspaceId,title,excerpts,done,export,null);}
 static void openFromStore(Home h,File root,PaperStore store,String workspaceId,String title,JSONArray excerpts,Runnable done,ExportHandler export,SourceHandler source){
  try{openDocument(h,Document.fromStore(root,store,workspaceId,title,excerpts),done,export,source);}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 static void openWithExports(Home h,File dir,String id,String title,String markdown,Runnable done,ExportHandler export){openWithExports(h,dir,id,title,markdown,done,export,null);}
 static void openWithExports(Home h,File dir,String id,String title,String markdown,Runnable done,ExportHandler export,SourceHandler source){
  try{openDocument(h,new Document(dir,id,title,markdown),done,export,source);}catch(Exception e){Toast.makeText(h,"编辑器无法打开："+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 static Button button(Context c,String title,Runnable run){Button b=new Button(c);b.setText(title);b.setAllCaps(false);b.setOnClickListener(v->run.run());return b;}
 static void open(Home h,File dir,String id,String title,String markdown,Runnable done){
  open(h,dir,id,title,markdown,done,d->Toast.makeText(h,"PDF 与 Markdown 已保存到当前文档版本",Toast.LENGTH_LONG).show());
 }
 static void open(Home h,File dir,String id,String title,String markdown,Runnable done,OnExport export){
  openWithExports(h,dir,id,title,markdown,done,(d,kind)->export.export(d));
 }
 static void openDocument(Home h,Document d,Runnable done,ExportHandler export){openDocument(h,d,done,export,null);}
 static void openDocument(Home h,Document d,Runnable done,ExportHandler export,SourceHandler source){
  try{String title=d.get().optString("title","未命名页面");
   Dialog dialog=new Dialog(h,android.R.style.Theme_DeviceDefault_DialogWhenLarge);LinearLayout shell=new LinearLayout(h);shell.setOrientation(1);shell.setPadding(h.dp(12),h.dp(8),h.dp(12),h.dp(8));shell.setBackgroundColor(h.bg());dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   LinearLayout top=h.box(0);shell.addView(top);h.limitWidth(top,720);top.addView(h.glyph("back","返回并保留草稿",false,dialog::dismiss));
   TextView header=h.label(title,18);header.setTypeface(Typeface.DEFAULT_BOLD);header.setAccessibilityHeading(true);header.setMaxLines(2);header.setEllipsize(TextUtils.TruncateAt.END);h.cell(top,header);
   EditText edit=new EditText(h);edit.setContentDescription("页面正文");edit.setTextColor(h.ink());edit.setBackground(h.round(h.sheet(),16));edit.setPadding(h.dp(16),h.dp(12),h.dp(16),h.dp(12));edit.setLineSpacing(h.dp(4),1);edit.setTextSize(17);edit.setGravity(Gravity.TOP);edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);edit.setSingleLine(false);
   long[] revision={d.revision()};JSONObject draft=d.draft();
   edit.setText(draft==null?d.markdown():draft.getString("markdown"));if(draft!=null)revision[0]=draft.getLong("base_revision");
   shell.addView(edit,new LinearLayout.LayoutParams(-1,0,1));h.limitWidth(edit,720);
   ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();String[] previous={edit.getText().toString()};boolean[] applying={false},jumping={false};
   edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable s){
     String md=s.toString();if(!applying[0]&&!md.equals(previous[0])){undo.push(previous[0]);if(undo.size()>100)undo.removeLast();redo.clear();}
     previous[0]=md;try{d.saveDraft(revision[0],md);header.setText(title+" · 草稿已自动保存");}catch(Exception e){header.setText("草稿保存失败："+e.getMessage());}
   }});
   java.util.function.Consumer<String> set=s->{applying[0]=true;edit.setText(s);edit.setSelection(edit.length());applying[0]=false;};
   Runnable save=()->{try{
    JSONObject state=d.save(revision[0],edit.getText().toString());revision[0]=state.getLong("revision");header.setText(title+" · 已保存 r"+revision[0]);
   }catch(Exception e){header.setText("未发布："+e.getMessage());}};
   java.util.LinkedHashMap<String,Runnable> actions=new java.util.LinkedHashMap<>();
   actions.put("撤销",()->{if(!undo.isEmpty()){redo.push(edit.getText().toString());set.accept(undo.pop());}});actions.put("重做",()->{if(!redo.isEmpty()){undo.push(edit.getText().toString());set.accept(redo.pop());}});
   
   if(source!=null)actions.put("本行来源",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("请先保存段落，再查看来源");return;}
    int line=0;String md=edit.getText().toString();int cursor=Math.max(0,edit.getSelectionStart());
    for(int p=0;p<cursor;p++)if(md.charAt(p)=='\n')line++;
    JSONObject b=d.get().getJSONArray("blocks").getJSONObject(line);
    if(b.getJSONArray("sources").length()==0){header.setText("本行是新内容，没有直接来源");return;}
    jumping[0]=true;dialog.dismiss();source.show(d,b.getString("block_id"));
   }catch(Exception e){header.setText(e.getMessage());}});
   actions.put("预览 PDF",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("先保存，再在 PDF 上点选段落编辑");return;}
    previewLinked(h,d,0,newState->{try{revision[0]=newState.getLong("revision");set.accept(d.markdown());header.setText(title+" · PDF 与 Markdown 同步 r"+revision[0]);}catch(Exception e){header.setText(e.getMessage());}});
   }catch(Exception e){header.setText("预览失败："+e.getMessage());}});
   actions.put("版本历史",()->{try{List<Long> history=d.history();String[] labels=new String[history.size()];for(int i=0;i<labels.length;i++)labels[i]="版本 "+history.get(i);
    h.popup("恢复版本（生成新版本）",labels,k->{try{JSONObject s=d.restore(revision[0],history.get(k));revision[0]=s.getLong("revision");set.accept(d.markdown());}catch(Exception e){header.setText(e.getMessage());}});
   }catch(Exception e){header.setText(e.getMessage());}});
   actions.put("对照冲突",()->{try{
    JSONArray entries=d.listConflicts();if(entries.length()==0){header.setText("没有保存的冲突");return;}
    String[] labels=new String[entries.length()];for(int i=0;i<labels.length;i++){JSONObject c=entries.getJSONObject(i);labels[i]="基线 r"+c.getLong("base_revision")+" / 当时当前 r"+c.getLong("current_revision")+" · "+android.text.format.DateFormat.format("MM/dd HH:mm",c.getLong("saved_at"));}
    h.popup("选择已保留的冲突",labels,k->{try{
     JSONObject conflict=entries.getJSONObject(k);String latest=d.markdown(),incoming=conflict.getString("markdown");String changes=Document.diff(latest,incoming);
     h.new PaperSheet().setTitle("当前 r"+d.revision()+" / 冲突差异").setMessage("− 当前内容 / + 外部内容\n"+changes)
      .setNeutralButton("关闭",null).setNegativeButton("保留当前",(x,y)->{try{if(!edit.getText().toString().equals(latest))d.saveConflict(revision[0],d.revision(),edit.getText().toString());revision[0]=d.revision();set.accept(latest);header.setText(title+" · 当前版本保留");}catch(Exception e){header.setText(e.getMessage());}})
      .setPositiveButton("载入冲突为草稿",(x,y)->{try{if(!edit.getText().toString().equals(latest))d.saveConflict(revision[0],d.revision(),edit.getText().toString());revision[0]=d.revision();set.accept(incoming);header.setText("冲突副本仅载入草稿；确认无误后保存");}catch(Exception e){header.setText(e.getMessage());}}).show();
    }catch(Exception e){header.setText(e.getMessage());}});
   }catch(Exception e){header.setText(e.getMessage());}});
   actions.put("移动段落",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("先保存草稿，再移动带来源的段落");return;}
    int line=0;String md=edit.getText().toString();for(int p=0;p<Math.max(0,edit.getSelectionStart());p++)if(md.charAt(p)=='\n')line++;
    final int from=line;JSONArray items=d.get().getJSONArray("blocks");String[] modes={"向上移动","向下移动"};
    h.popup("移动当前段落（保留编号、附件与批注）",modes,which->{try{
     int target=from+(which==0?-1:1);if(target<0||target>=items.length())return;
     ArrayList<String> ids=new ArrayList<>();for(int i=0;i<items.length();i++)ids.add(items.getJSONObject(i).getString("block_id"));Collections.swap(ids,from,target);
     JSONArray order=new JSONArray();for(String id:ids)order.put(id);
     JSONObject newState=d.reorderBlocks(revision[0],order);revision[0]=newState.getLong("revision");set.accept(d.markdown());header.setText(title+" · 顺序已保存");
    }catch(Exception e){header.setText(e.getMessage());}});
   }catch(Exception e){header.setText(e.getMessage());}});
   actions.put("插图",()->pick(h,PICK_IMAGE,uri->{
    try(InputStream in=h.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("无法读取图片");String img=d.addImage(in);int pos=Math.max(0,edit.getSelectionStart());edit.getText().insert(pos,"\n"+img+"\n");}
   }));
   actions.put("导入 MD",()->{
    try{
     if(!edit.getText().toString().equals(d.markdown())){header.setText("请先保存当前草稿，再导入外部 Markdown");return;}
     List<Long> history=d.history();String[] labels=new String[history.size()+1];labels[0]="未知基线（只保存为冲突供比较）";for(int i=0;i<history.size();i++)labels[i+1]="来源版本 r"+history.get(i);
     h.popup("选择外部 Markdown 修改时的基线版本",labels,k->{
      long base=k==0?-1:history.get(k-1);pick(h,PICK_MARKDOWN,uri->{try(InputStream in=h.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("无法读取文件");String md=readMarkdown(in);
       // No overwrite of a draft typed while the picker was open.
       if(!edit.getText().toString().equals(d.markdown())){d.saveConflict(base,d.revision(),md);throw new Conflict();}
       JSONObject state=d.importExternal(base,md);revision[0]=state.getLong("revision");set.accept(d.markdown());header.setText(title+" · 已合并外部版本 r"+revision[0]);
      }catch(Exception e){header.setText("未覆盖当前内容："+e.getMessage());}});
     });
    }catch(Exception e){header.setText(e.getMessage());}
   });
   actions.put("导出",()->{String[] labels={"PDF","Markdown","完整资料 ZIP","同步到授权工作区","同步状态 / 检查"};String[] choices={"pdf","md","bundle","sync","sync-status"};
    h.popup("导出与同步",labels,k->{try{
      if("sync-status".equals(choices[k])){export.export(d,"sync-status");return;}
      if(!edit.getText().toString().equals(d.markdown())){JSONObject state=d.save(revision[0],edit.getText().toString());revision[0]=state.getLong("revision");}
      if("sync".equals(choices[k])){
       h.new PaperSheet().setTitle("同步已保存版本").setMessage("只同步当前页面及其附件到授权工作区。若失败可重试；若冲突则保留双方版本，不自动覆盖，先查看冲突后选择处理。").setNegativeButton("取消",null).setPositiveButton("同步",(q,z)->export.export(d,"sync")).show();
      }else export.export(d,choices[k]);
    }catch(Exception e){header.setText("导出失败："+e.getMessage());}});
   });
   LinearLayout commands=h.dock(shell);
   commands.addView(h.glyph("undo","撤销",false,actions.remove("撤销")));
   commands.addView(h.glyph("redo","重做",false,actions.remove("重做")));
   h.cell(commands,h.action("预览 PDF",actions.remove("预览 PDF")));
   String[] labelsMenu=actions.keySet().toArray(new String[0]);
   commands.addView(h.glyph("more","更多页面操作",false,()->h.popup("页面",labelsMenu,i->actions.get(labelsMenu[i]).run())));
   top.addView(h.action("保存",save));
   dialog.setContentView(shell);dialog.setOnDismissListener(x->{pendingImage.remove(h);pendingMarkdown.remove(h);try{if(!edit.getText().toString().equals(d.markdown()))d.saveDraft(revision[0],edit.getText().toString());}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}if(!jumping[0]&&done!=null)done.run();});dialog.show();dialog.getWindow().setLayout(-1,-1);h.appear(shell,false);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  }catch(Exception e){Toast.makeText(h,"编辑器无法打开："+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 static final class InkCanvas extends View {
  final Bitmap background;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final ArrayList<JSONArray> strokes=new ArrayList<>();JSONArray current;int color=0xffe53935;
  InkCanvas(Context ctx,Bitmap bg){super(ctx);background=bg;setContentDescription("段落手写区域");}
  @Override protected void onMeasure(int w,int h){int width=MeasureSpec.getSize(w);float density=getResources().getDisplayMetrics().density;int height=(int)Math.max(96*density,Math.min(320*density,width*(float)background.getHeight()/background.getWidth()));setMeasuredDimension(width,height);}
  @Override protected void onDraw(Canvas canvas){
   canvas.drawBitmap(background,null,new Rect(0,0,getWidth(),getHeight()),p);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
   for(JSONArray points:strokes)drawStroke(canvas,points);if(current!=null)drawStroke(canvas,current);p.setStyle(Paint.Style.FILL);
  }
  void drawStroke(Canvas c,JSONArray points){try{for(int i=1;i<points.length();i++){JSONArray a=points.getJSONArray(i-1),b=points.getJSONArray(i);p.setStrokeWidth((float)(3*getResources().getDisplayMetrics().density*Math.max(.15,(a.getDouble(2)+b.getDouble(2))/2)));c.drawLine((float)(a.getDouble(0)*getWidth()),(float)(a.getDouble(1)*getHeight()),(float)(b.getDouble(0)*getWidth()),(float)(b.getDouble(1)*getHeight()),p);}}catch(Exception ignored){}}
  void point(MotionEvent e)throws JSONException{current.put(new JSONArray().put(Math.max(0,Math.min(1,e.getX()/getWidth()))).put(Math.max(0,Math.min(1,e.getY()/getHeight()))).put(Math.max(.05f,Math.min(1,e.getPressure()))));}
  @Override public boolean onTouchEvent(MotionEvent e){try{
   if(e.getActionMasked()==MotionEvent.ACTION_DOWN){current=new JSONArray();point(e);getParent().requestDisallowInterceptTouchEvent(true);}
   else if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&current!=null&&current.length()<4999)point(e);
   else if(e.getActionMasked()==MotionEvent.ACTION_UP&&current!=null){point(e);if(current.length()>=2)strokes.add(current);current=null;}
   else if(e.getActionMasked()==MotionEvent.ACTION_CANCEL)current=null;invalidate();return true;
  }catch(Exception ex){current=null;return true;}}
  JSONArray values()throws JSONException{JSONArray out=new JSONArray();for(JSONArray a:strokes)out.put(new JSONObject().put("points",a).put("color",color).put("width",2.5));return out;}
  void undo(){if(!strokes.isEmpty()){strokes.remove(strokes.size()-1);invalidate();}}
 }
 static void showInkDialog(Home h,Document d,long revision,String blockId,JSONObject loc,JSONObject block,Bitmap page,LinkedEdit callback)throws Exception{
  JSONArray rect=loc.getJSONArray("rect");int l=Math.max(0,(int)Math.floor(rect.getDouble(0)*page.getWidth())),t=Math.max(0,(int)Math.floor(rect.getDouble(1)*page.getHeight()));
  int r=Math.min(page.getWidth(),(int)Math.ceil(rect.getDouble(2)*page.getWidth())),b=Math.min(page.getHeight(),(int)Math.ceil(rect.getDouble(3)*page.getHeight()));
  Bitmap cut=Bitmap.createBitmap(page,l,t,r-l,b-t);int ordinal=loc.getInt("region");InkCanvas canvas=new InkCanvas(h,cut);
  LinearLayout layout=new LinearLayout(h);layout.setOrientation(1);TextView hint=new TextView(h);hint.setText(block.optBoolean("annotations_need_review",false)?"段落曾重排；旧笔迹未显示，请确认后重新绑定。":"在当前段落画线或圈注，保存后同步渲染到 PDF。");layout.addView(hint);layout.addView(canvas,new LinearLayout.LayoutParams(-1,-2));
  layout.addView(button(h,"撤回本次一笔",canvas::undo));
  AlertDialog.Builder builder=new AlertDialog.Builder(h).setTitle("段落手写批注").setView(layout).setNegativeButton("取消",null);
  builder.setPositiveButton(block.optBoolean("annotations_need_review",false)?"确认旧笔迹位置":"保存",(q,z)->{try{JSONObject out=d.editInk(revision,blockId,ordinal,canvas.values(),block.optBoolean("annotations_need_review",false)?"review":"append");callback.edited(out);}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}});
  builder.setNeutralButton("撤回已保存一笔",(q,z)->{try{callback.edited(d.editInk(revision,blockId,ordinal,null,"undo"));}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}});
  AlertDialog dialog=builder.create();dialog.setOnDismissListener(q->{if(cut!=page)cut.recycle();});dialog.show();
 }
 interface LinkedEdit {void edited(JSONObject state);}
 static void chooseLibrary(Home h,Document d,long expected,LinkedEdit callback){
  File root=d.directory.getParentFile();
  if(!root.equals(h.composerRoot())){h.msg("工作区已切换，草稿已保留");return;}
  java.util.TreeSet<String> names;
  try{names=Document.libraryNames(root);}catch(Exception e){h.msg("未读取到知识库，草稿已保留");return;}
  java.util.function.Consumer<String> save=library->{
   if(!root.equals(h.composerRoot())){h.msg("工作区已切换，草稿已保留");return;}
   try{
    String expectedId=Catalog.requireActive(root,library);
    h.work.execute(()->{try{
     JSONObject saved;
     synchronized(PaperEditor.class){
      if(!expectedId.equals(Catalog.requireActive(root,library)))throw new IOException();
      saved=d.confirmReview(expected,library);
     }
     h.runOnUiThread(()->{
      if(h.isDestroyed()||!root.equals(h.composerRoot()))return;
      h.refreshLibraries();if(callback!=null)callback.edited(saved);h.msg("已加入「"+Document.libraryName(saved)+"」");
     });
    }catch(Exception err){h.runOnUiThread(()->h.msg("页面或知识库已变化，请重新选择"));}});
   }catch(Exception stale){h.msg("知识库已变化，请重新选择");}
  };
  if(names.isEmpty()){new LibraryMenu(h).create(save);return;}
  ArrayList<String> choices=new ArrayList<>(names);
  if(h.chosenBook!=null&&choices.remove(h.chosenBook))choices.add(0,h.chosenBook);
  String[] labels=new String[choices.size()+1];
  for(int k=0;k<choices.size();k++)labels[k]=choices.get(k)+(choices.get(k).equals(h.chosenBook)?" · 当前":"");
  labels[choices.size()]="＋ 新建知识库";
  h.popup("保存到知识库",labels,k->{
   if(!root.equals(h.composerRoot()))return;
   if(k==choices.size())new LibraryMenu(h).create(save);else save.accept(choices.get(k));
  });
 }

 // Map a tap in a rendered PDF region back to a UTF-16 insertion point.
 static int tapOffset(JSONArray blocks,JSONArray locations,JSONObject hit,float nx,float ny,Renderer r)throws Exception{
  String id=hit.getString("block_id"),sig=hit.optString("signature");int base=0;
  for(int i=0;i<blocks.length();i++){
   JSONObject block=blocks.getJSONObject(i);String text=block.getString("text");
   if(!id.equals(block.getString("block_id"))){base+=text.length()+1;continue;}
   float x=(nx-(float)hit.getJSONArray("rect").getDouble(0))*Renderer.WIDTH;
   if(sig.startsWith("table:")){
    String[] parts=sig.split(":",4);int start=Integer.parseInt(parts[1]);
    int p=text.startsWith("|")?1:0;String row=text.substring(p);
    if(row.endsWith("|"))row=row.substring(0,row.length()-1);
    String[] cells=row.split("\\|",-1);if(cells.length==0)return base;
    float w=(float)Renderer.INNER/cells.length;
    int col=Math.max(0,Math.min(cells.length-1,(int)(x/w)));
    for(int j=0;j<col;j++)p+=cells[j].length()+1;
    String cell=cells[col].trim();p+=cells[col].indexOf(cell);
    int line=start+Math.max(0,(int)(((ny-hit.getJSONArray("rect").getDouble(1))*Renderer.HEIGHT-4)/16));
    java.util.List<String> lines=r.wrap(cell,Math.max(1,w-8),11);
    int n=0;for(int j=0;j<line&&j<lines.size();j++)n+=lines.get(j).length();
    if(line<lines.size())n+=nearest(r,lines.get(line),x-w*col-4,11);
    return base+p+unexpand(cell,n);
   }
   if(!sig.startsWith("text:"))return base;
   int skip=text.matches("^#{1,6} .*$")?text.indexOf(' ')+1:0;
   float size=skip==0?13:skip==2?22:skip==3?18:15;
   int off=0;
   for(int j=0;j<locations.length();j++){
    JSONObject loc=locations.getJSONObject(j);
    if(!id.equals(loc.optString("block_id")))continue;
    if(loc.optInt("region")==hit.optInt("region"))break;
    String prev=loc.optString("signature");if(prev.startsWith("text:"))off+=prev.length()-5;
   }
   return base+skip+unexpand(text.substring(skip),off+nearest(r,sig.substring(5),x,size));
  }
  return 0;
 }
 static int unexpand(String text,int n){
  int p=0;while(p<text.length()&&n>0){int cp=text.codePointAt(p),len=Character.charCount(cp);if(cp==9&&n<2)break;n-=cp==9?4:len;p+=len;}return p;
 }
 static int nearest(Renderer r,String s,float x,float size)throws IOException{
  if(Renderer.shaped(s)){
   StaticLayout l=r.layout(s);int k=l.getOffsetForHorizontal(0,x*80/size+l.getLineLeft(0));
   int i=0;while(i<k)i=r.end(s,i);return i;
  }
  int i=0;while(i<s.length()){int n=r.end(s,i);float w=r.glyph(s.substring(i,n)).advance*size;
   if(x<w*.5f)break;x-=w;i=n;}return i;
 }
 // Track real edit ranges. Unequal paragraphs are never matched merely by their ordinal number.
 static final class LiveLines implements TextWatcher{
  final ArrayList<JSONObject> lines=new ArrayList<>();
  int first,last;boolean startAtBoundary,endAtBoundary;boolean invalid;
  LiveLines(JSONArray original)throws Exception{for(int i=0;i<original.length();i++)lines.add(copy(original.getJSONObject(i)));}
  public void beforeTextChanged(CharSequence s,int start,int count,int after){
   first=0;for(int i=0;i<start;i++)if(s.charAt(i)=='\n')first++;
   last=first;for(int i=start;i<start+count;i++)if(s.charAt(i)=='\n')last++;
   startAtBoundary=start==0||s.charAt(start-1)=='\n';
   endAtBoundary=start+count==s.length()||s.charAt(start+count)=='\n';
  }
  public void onTextChanged(CharSequence s,int start,int before,int count){
   if(invalid)return;
   try{
    int extra=0;for(int i=start;i<start+count;i++)if(s.charAt(i)=='\n')extra++;
    if(first==last&&extra==0)return;
    ArrayList<JSONObject> old=new ArrayList<>(lines.subList(first,last+1));
    lines.subList(first,last+1).clear();
    boolean insertBefore=startAtBoundary&&before==0&&count>0&&s.charAt(start+count-1)=='\n';
    boolean insertAfter=endAtBoundary&&before==0&&count>0&&s.charAt(start)=='\n';
    boolean removeBefore=startAtBoundary&&count==0&&last>first&&(start==s.length()||s.charAt(start)!='\n')&&!endAtBoundary;
    LinkedHashSet<String> ids=new LinkedHashSet<>();
    for(JSONObject b:old){JSONArray refs=b.getJSONArray("sources");for(int k=0;k<refs.length();k++)ids.add(refs.getString(k));}
    for(int j=0;j<=extra;j++){
     JSONObject b;
     if(insertBefore||insertAfter)b=j==(insertBefore?extra:0)?old.get(0):Document.block("");
     else if(removeBefore)b=old.get(old.size()-1);
     else{
      b=j<old.size()?old.get(j):Document.block("");
      if(old.size()!=extra+1){b.put("sources",new JSONArray(ids)).put("source_scope","derived");}
     }
     if(j==extra&&old.size()>extra+1){
      for(int k=removeBefore?0:extra+1;k<(removeBefore?old.size()-1:old.size());k++){
       JSONArray ink=old.get(k).getJSONArray("annotations");
       for(int a=0;a<ink.length();a++){b.getJSONArray("annotations").put(ink.get(a));b.put("annotations_need_review",true);}
      }
     }
     lines.add(first+j,b);
    }
   }catch(Exception e){invalid=true;}
  }
  public void afterTextChanged(Editable e){}
  JSONArray finish(String md)throws Exception{
   String[] values=md.split("\n",-1);if(invalid||values.length!=lines.size()||values.length>10000)throw new IOException("无法确认段落对应关系，请撤销后重试");
   JSONArray out=new JSONArray();
   for(int i=0;i<values.length;i++){
    JSONObject b=copy(lines.get(i));
    if(!values[i].equals(b.getString("text"))){
     b.put("text",values[i]);if(b.getJSONArray("annotations").length()>0)b.put("annotations_need_review",true);
     if(b.getJSONArray("sources").length()>0)b.put("source_scope","derived");
    }
    out.put(b);
   }return out;
  }
 }
 static Dialog full(Home h,View body){
  Dialog win=new Dialog(h,h.dark()?android.R.style.Theme_DeviceDefault_NoActionBar:android.R.style.Theme_DeviceDefault_Light_NoActionBar);
  win.requestWindowFeature(Window.FEATURE_NO_TITLE);win.setContentView(body);
  Window w=win.getWindow();w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  w.setStatusBarColor(h.sheet());w.setNavigationBarColor(h.sheet());
  w.getDecorView().setSystemUiVisibility(h.dark()?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
  win.setCanceledOnTouchOutside(false);win.show();w.setLayout(-1,-1);if(h.shelfOrigin==null)h.appear(body,false);return win;
 }
 // The PDF remains the only visible document. EditText is the IME connection.
 static void inline(Home h,Document d,JSONObject state,int pos,Dialog win,int page,LinkedEdit callback,ImageView image,ScrollView sc,LinearLayout nav,LinearLayout bottom,LinearLayout body,JSONArray locations,View.OnTouchListener restore)throws Exception{
  if(state.optBoolean("pending_review"))return;
  long rev=state.getLong("revision");JSONArray blocks=state.getJSONArray("blocks");
  String original=Document.toMarkdown(blocks);JSONObject draft=d.draft();
  if(draft!=null&&!original.equals(draft.optString("markdown"))){h.msg("请先处理未保存的草稿");return;}
  File recovery=new File(h.getFilesDir(),"inline-"+UUID.nameUUIDFromBytes((d.directory.getAbsolutePath()+"@"+rev).getBytes(StandardCharsets.UTF_8))+".json");
  Bitmap originalPage=((android.graphics.drawable.BitmapDrawable)image.getDrawable()).getBitmap();
  LiveLines tracker=new LiveLines(blocks);
  class Input extends EditText{
   Runnable changed;
   Input(){super(h);}
   protected void onSelectionChanged(int a,int b){super.onSelectionChanged(a,b);if(changed!=null)changed.run();}
  }
  Input field=new Input();field.setBackground(null);field.setAlpha(0);field.setPadding(0,0,0,0);
  field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI|android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
  field.setText(original);field.setSelection(Math.min(pos,field.length()));field.addTextChangedListener(tracker);
  body.addView(field,-1,1);
  LinearLayout bar=h.box(0);bar.setBackgroundColor(h.sheet());nav.setVisibility(View.GONE);body.addView(bar,0,new LinearLayout.LayoutParams(-1,h.dp(54)));
  TextView cancel=h.action("取消",()->{}),done=h.action("完成",()->{}),status=h.label("",14);status.setGravity(Gravity.CENTER);
  bar.addView(cancel);h.cell(bar,status);bar.addView(done);
  for(int i=0;i<bottom.getChildCount();i++)if(!"zoom".equals(bottom.getChildAt(i).getTag()))bottom.getChildAt(i).setVisibility(View.GONE);
  android.graphics.drawable.ColorDrawable caret=new android.graphics.drawable.ColorDrawable(Color.rgb(0,105,245));
  image.getOverlay().add(caret);
  android.view.inputmethod.InputMethodManager ime=h.getSystemService(android.view.inputmethod.InputMethodManager.class);
  class Session{
   int pg=page,serial;boolean active=true,running,saving;String displayed=original;
   JSONArray lines=blocks,map=locations;
   float cx,cy,ch;
   void draw(){
    if(!active||!win.isShowing())return;
    float[] p={cx*image.getDrawable().getIntrinsicWidth(),cy*image.getDrawable().getIntrinsicHeight(),0,(cy+ch)*image.getDrawable().getIntrinsicHeight()};
    image.getImageMatrix().mapPoints(p);int y=Math.round(p[1]),x=Math.round(p[0]);
    PaperZoom viewport=(PaperZoom)sc;
    if(x+viewport.pan<0||x+viewport.pan>sc.getWidth()-h.dp(6))viewport.move(sc.getWidth()/2f-x);
    caret.setBounds(x,y,x+Math.max(2,h.dp(2)),Math.round(p[3]));
    if(y<sc.getScrollY()+h.dp(10))sc.scrollTo(0,Math.max(0,y-h.dp(32)));
    else if(p[3]>sc.getScrollY()+sc.getHeight()-h.dp(12))sc.scrollTo(0,(int)p[3]-sc.getHeight()+h.dp(36));
   }
   final Runnable blink=new Runnable(){public void run(){if(active&&win.isShowing()){caret.setAlpha(caret.getAlpha()==255?55:255);image.postDelayed(this,520);}}};
   int editNumber;
   final Runnable autosave=()->{
    if(!active||saving)return;
    String text=field.getText().toString();int n=editNumber;
    h.work.execute(()->{
     try{
      if(original.equals(text))new AtomicFile(recovery).delete();
      else write(recovery,new JSONObject().put("text",text).toString().getBytes(StandardCharsets.UTF_8));
      h.runOnUiThread(()->{if(active&&!saving&&n==editNumber)status.setText(original.equals(text)?"未修改":"草稿已自动保存");});
     }catch(Exception e){h.runOnUiThread(()->{if(active&&!saving&&n==editNumber)status.setText("草稿保存失败");});}
    });
   };
   final Runnable refresh=this::render;
   void request(){serial++;image.removeCallbacks(refresh);image.postDelayed(refresh,35);}
   void render(){
    if(!active||saving||running||!win.isShowing())return;
    String md=field.getText().toString();int cursor=Math.max(0,field.getSelectionEnd()),ticket=serial,previous=pg;
    boolean dirty=!displayed.equals(md);
    JSONArray data;
    try{data=dirty?tracker.finish(md):lines;}catch(Exception ex){status.setText("无法定位段落");return;}
    JSONArray prior=map;running=true;
    h.work.execute(()->{
     File tmp=new File(h.getCacheDir(),"live-"+UUID.randomUUID()+".pdf");
     try(Renderer metrics=new Renderer()){
      JSONArray layout=dirty?renderLayout(data,d.assets,tmp):prior;
      int row=0,base=0;for(int i=0;i<cursor;i++)if(md.charAt(i)=='\n'){row++;base=i+1;}
      JSONObject b=data.getJSONObject(row);String raw=b.getString("text"),id=b.getString("block_id");
      int skip=raw.matches("^#{1,6} .*$")?raw.indexOf(' ')+1:0;
      int off=raw.substring(skip,Math.min(raw.length(),Math.max(skip,cursor-base))).replace("\t","    ").length();
      float size=skip==0?13:skip==2?22:skip==3?18:15;
      float[] point={42f/595,42f/842,size/842};int dest=previous;
      for(int i=0;i<layout.length();i++){
       JSONObject loc=layout.getJSONObject(i);if(!id.equals(loc.optString("block_id")))continue;
       JSONArray box=loc.getJSONArray("rect");dest=loc.getInt("page");
       point[0]=(float)box.getDouble(0);point[1]=(float)box.getDouble(1);
       String sig=loc.optString("signature");
       if(sig.startsWith("table:")){
        int col=0;for(int j=1;j<cursor-base&&j<raw.length();j++)if(raw.charAt(j)=='|')col++;
        String[] cells=raw.substring(1).replaceFirst("[|]$","").split("[|]",-1);
        col=Math.min(col,cells.length-1);float w=511f/cells.length;
        int k=1;for(int j=0;j<col;j++)k+=cells[j].length()+1;
        String cell=cells[col].trim();k+=cells[col].indexOf(cell);
        int n=Math.min(cell.length(),Math.max(0,cursor-base-k)),line=0;
        List<String> parts=metrics.wrap(cell,Math.max(1,w-8),11);
        while(line+1<parts.size()&&n>parts.get(line).length()){n-=parts.get(line++).length();}
        String[] t=sig.split(":",4);int first=Integer.parseInt(t[1]);if(line>=first+Integer.parseInt(t[2]))continue;
        point[0]+=(w*col+4)/595;point[1]+=(4+16*(line-first))/842f;point[2]=11f/842;
        String part=parts.get(line);point[0]+=metrics.cursorX(part,n,11)/595;break;
       }
       if(!sig.startsWith("text:"))break;
       String piece=sig.substring(5);
       point[0]+=metrics.cursorX(piece,off,size)/595;
       if(off<=piece.length())break;off-=piece.length();
      }
      int target=dest;Bitmap next;
      if(dirty||target!=previous){
       File pdf=tmp;
       if(!dirty)renderLayout(data,d.assets,pdf);
       try(PdfRenderer rr=new PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY));PdfRenderer.Page pp=rr.openPage(Math.min(target,rr.getPageCount()-1))){
        next=Bitmap.createBitmap(pp.getWidth()*2,pp.getHeight()*2,Bitmap.Config.ARGB_8888);next.eraseColor(Color.WHITE);pp.render(next,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
       }finally{if(!dirty)pdf.delete();}
      }else next=null;
      h.runOnUiThread(()->{
       running=false;if(!active||!win.isShowing()||saving){if(next!=null)next.recycle();return;}
       if(ticket!=serial){if(next!=null)next.recycle();render();return;}
       if(next!=null)image.setImageBitmap(next);
       displayed=md;map=layout;lines=data;pg=target;cx=point[0];cy=point[1];ch=point[2];
       if(editNumber==0)status.setText("第 "+(pg+1)+" 页");caret.setAlpha(255);image.post(this::draw);
      });
     }catch(Exception ex){h.runOnUiThread(()->{running=false;if(ticket!=serial)render();else status.setText("预览失败，请撤销修改");});}
     finally{tmp.delete();}
    });
   }
   void tap(float x,float y){
    if(saving||!displayed.contentEquals(field.getText()))return;
    float[] pt={x,y};Matrix inv=new Matrix();if(!image.getImageMatrix().invert(inv))return;inv.mapPoints(pt);
    float nx=pt[0]/image.getDrawable().getIntrinsicWidth(),ny=pt[1]/image.getDrawable().getIntrinsicHeight();
    JSONArray l=map,a=lines;int p=pg,ticket=serial;
    h.work.execute(()->{try(Renderer r=new Renderer()){
     JSONObject best=null;double min=.03;
     for(int i=0;i<l.length();i++){JSONObject o=l.getJSONObject(i);if(o.getInt("page")!=p||o.optString("signature").startsWith("image:"))continue;
      JSONArray rect=o.getJSONArray("rect");double dist=Math.max(0,Math.max(rect.getDouble(1)-ny,ny-rect.getDouble(3)));if(dist<min){min=dist;best=o;}}
     if(best==null)return;int n=tapOffset(a,l,best,nx,ny,r);
     h.runOnUiThread(()->{if(active&&ticket==serial){field.setSelection(Math.min(n,field.length()));ime.showSoftInput(field,0);}});
    }catch(Exception ignored){}});
   }
   final View.OnLayoutChangeListener resize=(v,a,b,c,e,f,g,i,j)->{if(ch>0)draw();};
   void stop(){image.removeCallbacks(autosave);((PaperZoom)sc).onZoom=null;sc.removeOnLayoutChangeListener(resize);active=false;image.removeCallbacks(blink);image.removeCallbacks(refresh);ime.hideSoftInputFromWindow(field.getWindowToken(),0);}
   void discard(){stop();h.work.execute(()->new AtomicFile(recovery).delete());image.setImageBitmap(originalPage);image.getOverlay().remove(caret);body.removeView(field);body.removeView(bar);nav.setVisibility(View.VISIBLE);for(int i=0;i<bottom.getChildCount();i++)bottom.getChildAt(i).setVisibility(View.VISIBLE);((PaperZoom)sc).onZoom=null;win.setCancelable(true);win.setOnKeyListener(null);image.setOnTouchListener(normal);}
   View.OnTouchListener normal;
  }
  Session s=new Session();s.normal=restore;((PaperZoom)sc).onZoom=()->{if(s.ch>0)s.draw();};
  GestureDetector taps=new GestureDetector(h,new GestureDetector.SimpleOnGestureListener(){
   public boolean onDown(MotionEvent e){return true;}
   public boolean onSingleTapUp(MotionEvent e){s.tap(e.getX(),e.getY());return true;}
   public void onLongPress(MotionEvent e){h.popup("编辑",new String[]{"粘贴","撤销","重做"},i->field.onTextContextMenuItem(i==0?android.R.id.paste:i==1?android.R.id.undo:android.R.id.redo));}
  });
  image.setOnTouchListener((v,e)->taps.onTouchEvent(e));
  field.changed=s::request;field.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence v,int a,int b,int c){}
   public void onTextChanged(CharSequence v,int a,int b,int c){}
   public void afterTextChanged(Editable v){
    s.editNumber++;s.request();status.setText("正在保存草稿…");
    image.removeCallbacks(s.autosave);image.postDelayed(s.autosave,450);
   }
  });
  if(recovery.isFile()){
   try{
    String recovered=read(recovery).getString("text");
    h.new PaperSheet().setTitle("继续上次未完成的编辑？").setMessage("恢复本机草稿后，点完成写入文档。")
     .setPositiveButton("恢复",(dlg,w)->{field.setText(recovered);field.setSelection(Math.min(pos,field.length()));})
     .setNegativeButton("放弃草稿",(dlg,w)->new AtomicFile(recovery).delete()).show();
   }catch(Exception e){h.msg("草稿暂时无法读取");s.stop();win.dismiss();return;}
  }
  sc.addOnLayoutChangeListener(s.resize);
  cancel.setOnClickListener(v->{if(s.saving)return;if(original.contentEquals(field.getText()))s.discard();
   else h.new PaperSheet().setTitle("放弃本次修改？").setNegativeButton("继续编辑",null).setPositiveButton("放弃",(q,z)->s.discard()).show();});
  win.setCancelable(false);win.setOnKeyListener((q,k,e)->{if(k!=KeyEvent.KEYCODE_BACK)return false;if(e.getAction()==KeyEvent.ACTION_UP)cancel.performClick();return true;});
  done.setOnClickListener(v->{
   String text=field.getText().toString();if(original.equals(text)){s.discard();return;}
   image.removeCallbacks(s.autosave);s.saving=true;field.setEnabled(false);done.setEnabled(false);cancel.setEnabled(false);status.setText("正在保存…");
   h.work.execute(()->{try{
    JSONObject updated;
    synchronized(PaperEditor.class){
     JSONObject latest=d.get();if(latest.getLong("revision")!=rev){d.saveConflict(rev,latest.getLong("revision"),text);throw new IOException("文档已有新版，修改已保留为冲突副本");}
     updated=copy(latest).put("revision",rev+1).put("blocks",tracker.finish(text));d.publish(updated);new AtomicFile(d.draft).delete();new AtomicFile(recovery).delete();
    }
    h.runOnUiThread(()->{if(!win.isShowing())return;s.stop();win.dismiss();try{
     if(callback!=null)callback.edited(updated);previewLinked(h,d,s.pg,callback,sc.getScrollY(),((PaperZoom)sc).scale,((PaperZoom)sc).pan);
    }catch(Exception e){h.msg("已保存，请重新打开文档");}});
   }catch(Exception error){h.runOnUiThread(()->{s.saving=false;field.setEnabled(true);done.setEnabled(true);cancel.setEnabled(true);status.setText("未保存");h.msg(error.getMessage());});}});
  });
  field.requestFocus();field.post(()->ime.showSoftInput(field,0));s.request();image.postDelayed(s.blink,520);
 }
 static final class PaperZoom extends ScrollView {
  final ImageView paper;final FrameLayout frame;final ScaleGestureDetector pinch;
  float scale=1,pan,down,last,startY;boolean dragging,scaling;Runnable onZoom;
  PaperZoom(Home h,ImageView page){
   super(h);paper=page;frame=new FrameLayout(h);addView(frame,-1,-2);frame.addView(page,-1,-2);
   setFillViewport(false);setClipToPadding(true);page.setPivotX(0);page.setPivotY(0);
   pinch=new ScaleGestureDetector(h,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
    public boolean onScale(ScaleGestureDetector d){zoom(scale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
   });pinch.setQuickScaleEnabled(false);
  }
  protected void onSizeChanged(int w,int height,int old,int oldHeight){
   super.onSizeChanged(w,height,old,oldHeight);if(w!=old&&w>0)post(()->zoom(scale,w/2f,0));
  }
  void move(float target){pan=Math.min(0,Math.max(getWidth()*(1-scale),target));paper.setTranslationX(pan);}
  void zoom(float requested,float x,float y){
   if(getWidth()==0)return;
   float z=Math.max(1,Math.min(5,requested)),mult=z/scale;
   int sy=Math.max(0,Math.round((getScrollY()+y)*mult-y));scale=z;
   int pw=Math.round(getWidth()*z),ph=Math.round(pw*842f/595);
   frame.setLayoutParams(new FrameLayout.LayoutParams(-1,ph));
   FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(pw,ph);lp.gravity=Gravity.LEFT|Gravity.TOP;
   paper.setLayoutParams(lp);move(x+(pan-x)*mult);
   post(()->{scrollTo(0,sy);if(onZoom!=null)onZoom.run();});
  }
  void step(float factor){zoom(factor==0?1:scale*factor,getWidth()/2f,getHeight()/2f);}
  public boolean onInterceptTouchEvent(MotionEvent e){
   if(e.getActionMasked()==MotionEvent.ACTION_DOWN){down=last=e.getX();startY=e.getY();dragging=false;scaling=false;}
   if(e.getPointerCount()>1){scaling=true;return true;}
   if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&scale>1&&Math.abs(e.getX()-down)>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&Math.abs(e.getX()-down)>Math.abs(e.getY()-startY)){dragging=true;return true;}
   return super.onInterceptTouchEvent(e);
  }
  public boolean dispatchTouchEvent(MotionEvent e){pinch.onTouchEvent(e);return super.dispatchTouchEvent(e);}
  public boolean onTouchEvent(MotionEvent e){
   if(scaling||pinch.isInProgress())return true;
   if(dragging){if(e.getActionMasked()==MotionEvent.ACTION_MOVE){move(pan+e.getX()-last);last=e.getX();}return true;}
   return super.onTouchEvent(e);
  }
 }
 static void previewLinked(Home h,Document d,int requested,LinkedEdit callback)throws Exception{previewLinked(h,d,requested,callback,0);}
 static void previewLinked(Home h,Document d,int requested,LinkedEdit callback,int scroll)throws Exception{previewLinked(h,d,requested,callback,scroll,1,0);}
 static Dialog previewLinked(Home h,Document d,int requested,LinkedEdit callback,int scroll,float level,float left)throws Exception{
  JSONObject state=d.get();long expected=state.getLong("revision");File file=d.currentPdf();
  JSONArray layout=state.optJSONArray("layout");
  if(layout==null){file=new File(d.directory,"preview.pdf");layout=renderLayout(state.getJSONArray("blocks"),d.assets,file);}
  final JSONArray locations=layout,blocks=state.getJSONArray("blocks");final Bitmap bitmap;final int count;
  ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer;
  try{renderer=new PdfRenderer(fd);}catch(Exception e){fd.close();throw e;}
  final int page=Math.max(0,Math.min(requested,renderer.getPageCount()-1));
  try(PdfRenderer r=renderer;PdfRenderer.Page p=r.openPage(page)){
   count=r.getPageCount();bitmap=Bitmap.createBitmap(p.getWidth()*2,p.getHeight()*2,Bitmap.Config.ARGB_8888);bitmap.eraseColor(Color.WHITE);p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
  }

  LinearLayout body=h.box(1);body.setBackgroundColor(h.bg());
  LinearLayout nav=h.box(0);nav.setBackgroundColor(h.bg());nav.setMinimumHeight(h.dp(54));body.addView(nav,-1,-2);h.limitWidth(nav,720);

  String markPrefix="linked:"+d.directory.getAbsolutePath()+":"+expected+":";
  class MarkedPage extends ImageView {
   int index=page;
   final Paint marker=new Paint();
   MarkedPage(){super(h);}
   String markKey(JSONObject region){return markPrefix+region.optString("block_id")+":"+region.optInt("region");}
   protected void onDraw(Canvas canvas){
    super.onDraw(canvas);
    if(getDrawable()==null||body.getChildAt(0)!=nav)return;
    float w=getDrawable().getIntrinsicWidth(),height=getDrawable().getIntrinsicHeight();
    canvas.save();canvas.concat(getImageMatrix());
    for(int i=0;i<locations.length();i++){
     JSONObject r=locations.optJSONObject(i);if(r==null||r.optInt("page")!=index)continue;
     String id=markKey(r);boolean highlight=h.prefs.getBoolean(id,false);
     if(!highlight&&h.prefs.getString(id+":note","").isEmpty())continue;
     JSONArray rect=r.optJSONArray("rect");if(rect==null)continue;
     marker.setColor(highlight?0x60ffca28:0x5549a4ff);
     canvas.drawRect((float)rect.optDouble(0)*w,(float)rect.optDouble(1)*height,(float)rect.optDouble(2)*w,(float)rect.optDouble(3)*height,marker);
    }
    canvas.restore();
   }
  }
  MarkedPage image=new MarkedPage();image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
  PaperZoom sc=new PaperZoom(h,image);h.fill(body,sc);
  boolean pending=state.optBoolean("pending_review");
  image.setContentDescription(pending?"只读预览，确认入库后可编辑":"点文字编辑，长按查看来源或手写批注");
  LinearLayout bottom=h.box(0);h.floating(bottom);bottom.setPadding(h.dp(4),0,h.dp(4),0);bottom.setMinimumHeight(h.dp(52));body.addView(bottom,-1,-2);h.limitWidth(bottom,520);bottom.setTranslationZ(h.dp(1));
  View origin=h.shelfOrigin;
  LinearLayout spread=h.box(0);spread.setBackgroundColor(h.bg());spread.addView(body,new LinearLayout.LayoutParams(0,-1,1));
  Dialog dialog=full(h,spread);
  final File source=file;
  class Cursor {int shown=page,wanted=page;volatile int serial;Bitmap frame;boolean locating;}
  Cursor cursor=new Cursor();cursor.frame=bitmap;
  Shelf shelf=h.activeShelf;
  if(!pending&&callback==null&&shelf!=null&&h.current==null&&shelf.workspace.equals(h.intake.workspace())&&h.wide()){
   View rail=shelf.sidebar(d.id,entry->{
    if(nav.getVisibility()!=View.VISIBLE){h.msg("请先退出编辑或沉浸阅读");return;}
    dialog.dismiss();shelf.open(entry);
   });
   spread.addView(rail,0,new LinearLayout.LayoutParams(h.dp(234),-1));
   Runnable adapt=()->{int show=spread.getWidth()>=h.dp(840)&&nav.getVisibility()==View.VISIBLE?View.VISIBLE:View.GONE;if(rail.getVisibility()!=show)rail.setVisibility(show);};
   spread.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->adapt.run());
   nav.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->adapt.run());
  }
  Runnable close=()->{
   if(origin==null||!origin.isAttachedToWindow()||!h.motion()){dialog.dismiss();return;}
   if(!body.isEnabled())return;body.setEnabled(false);
   int[] a=new int[2],b=new int[2];origin.getLocationOnScreen(a);body.getLocationOnScreen(b);
   body.animate().cancel();body.setPivotX(0);body.setPivotY(0);
   body.animate().translationX(a[0]-b[0]).translationY(a[1]-b[1]).scaleX(origin.getWidth()/(float)Math.max(1,body.getWidth())).scaleY(origin.getHeight()/(float)Math.max(1,body.getHeight())).alpha(.1f).setDuration(210).withEndAction(dialog::dismiss).start();
  };
  if(origin!=null&&h.motion()){
   body.setAlpha(0f);body.post(()->{
    if(!dialog.isShowing())return;
    int[] a=new int[2],b=new int[2];origin.getLocationOnScreen(a);body.getLocationOnScreen(b);
    body.setPivotX(0);body.setPivotY(0);body.setTranslationX(a[0]-b[0]);body.setTranslationY(a[1]-b[1]);
    body.setScaleX(origin.getWidth()/(float)Math.max(1,body.getWidth()));body.setScaleY(origin.getHeight()/(float)Math.max(1,body.getHeight()));
    body.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).alpha(1).setDuration(290).setInterpolator(new android.view.animation.PathInterpolator(.2f,0,0,1)).start();
   });
   dialog.setOnKeyListener((dlg,key,event)->{if(key!=KeyEvent.KEYCODE_BACK)return false;if(event.getAction()==KeyEvent.ACTION_UP)close.run();return true;});
  }
  dialog.setOnDismissListener(q->{cursor.serial++;if(h.current==null)h.refreshLibraries();image.setImageDrawable(null);cursor.frame.recycle();});
  nav.addView(h.glyph("back","返回",false,close));
  TextView title=h.label(pending?"预览":state.optString("title","PDF"),16);title.setGravity(Gravity.CENTER);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);h.cell(nav,title);
  nav.addView(h.action(pending?"确认入库":callback==null?"更多":"返回",(()->{
   if(pending){chooseLibrary(h,d,expected,updated->{dialog.dismiss();if(callback!=null)callback.edited(updated);try{previewLinked(h,d,cursor.shown,callback,sc.getScrollY(),sc.scale,sc.pan);}catch(Exception ex){h.msg("已保存，请从知识库打开");}});}else{dialog.dismiss();if(callback==null)h.pdfActions(d);}
  })));
  sc.post(()->{sc.zoom(level,0,0);sc.move(left);sc.post(()->sc.scrollTo(0,scroll));});View.OnTouchListener[] restore=new View.OnTouchListener[1];
  Reading.brightness(h,dialog.getWindow());image.setColorFilter(Reading.filter(h));
  final java.util.function.IntConsumer[] turn={null};
  class Tap extends GestureDetector.SimpleOnGestureListener {
   
   public boolean onDown(MotionEvent e){return true;}
   public void onLongPress(MotionEvent e){hit(e,true);}
   public boolean onSingleTapConfirmed(MotionEvent e){hit(e,false);return true;}
   public boolean onDoubleTap(MotionEvent e){sc.zoom(sc.scale>1?1:2.25f,e.getX()+sc.pan,e.getY()-sc.getScrollY());return true;}
   public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
    if(a==null||sc.scale>1||Math.abs(vx)<Math.abs(vy)*1.5f||Math.abs(a.getX()-b.getX())<h.dp(48))return false;
    turn[0].accept(cursor.wanted+(vx<0?1:-1));return true;
   }
   void hit(MotionEvent event,boolean menu){
    if(cursor.wanted!=cursor.shown||cursor.locating||!dialog.isShowing())return;
    if(nav.getVisibility()!=View.VISIBLE){nav.setVisibility(View.VISIBLE);bottom.setVisibility(View.VISIBLE);h.appear(bottom,true);return;}
    if(pending){nav.setVisibility(View.GONE);bottom.setVisibility(View.GONE);return;}
    try{
     Matrix inv=new Matrix();if(!image.getImageMatrix().invert(inv)||image.getDrawable()==null)return;
     float[] xy={event.getX(),event.getY()};inv.mapPoints(xy);
     float nx=xy[0]/image.getDrawable().getIntrinsicWidth(),ny=xy[1]/image.getDrawable().getIntrinsicHeight();
     JSONObject best=null;float min=.025f;
     for(int i=0;i<locations.length();i++){
      JSONObject item=locations.getJSONObject(i);if(item.getInt("page")!=cursor.shown)continue;
      JSONArray box=item.getJSONArray("rect");float dist=(float)Math.max(0,Math.max(box.getDouble(1)-ny,ny-box.getDouble(3)));
      if(dist<min){best=item;min=dist;}
     }
     if(best==null){if(locations.length()==0)inline(h,d,state,0,dialog,cursor.shown,callback,image,sc,nav,bottom,body,locations,restore[0]);else if(!menu){nav.setVisibility(View.GONE);bottom.setVisibility(View.GONE);}return;}
     JSONObject loc=best;String id=loc.getString("block_id");
     JSONObject chosen=null;for(int i=0;i<blocks.length();i++)if(id.equals(blocks.getJSONObject(i).getString("block_id")))chosen=blocks.getJSONObject(i);
     if(chosen==null)return;JSONObject block=chosen;
     Runnable edit=()->{
      cursor.locating=true;
      h.work.execute(()->{try(Renderer r=new Renderer()){
       int offset=tapOffset(blocks,locations,loc,nx,ny,r);
       h.runOnUiThread(()->{cursor.locating=false;if(dialog.isShowing())try{inline(h,d,state,offset,dialog,cursor.shown,callback,image,sc,nav,bottom,body,locations,restore[0]);}catch(Exception err){h.msg("无法编辑："+err.getMessage());}});
      }catch(Exception ex){h.runOnUiThread(()->{cursor.locating=false;h.msg("光标定位失败");});}});
     };
     if(!menu&&!loc.optString("signature").startsWith("image:")){edit.run();return;}
     boolean sourced=block.getJSONArray("sources").length()>0;
     Runnable more=()->h.popup("段落",sourced?new String[]{"原位编辑","手写批注","查看原文位置"}:new String[]{"原位编辑","手写批注"},i->{
      if(i==0){edit.run();return;}
      if(i==2){dialog.dismiss();h.showComposerSources(d,id);return;}
      try{showInkDialog(h,d,expected,id,loc,block,cursor.frame,updated->{
       if(callback!=null)callback.edited(updated);dialog.dismiss();try{previewLinked(h,d,cursor.shown,callback);}catch(Exception err){h.msg(err.getMessage());}
      });}catch(Exception err){h.msg(err.getMessage());}
     });
     if(menu)WordTools.popup(h,image,event.getX(),event.getY(),loc.optString("signature").startsWith("text:")?loc.optString("signature").substring(5):block.optString("text"),image.markKey(loc),edit,more);
     else more.run();
    }catch(Exception e){h.msg("无法定位文字");}
   }
  }
  GestureDetector detector=new GestureDetector(h,new Tap());
  restore[0]=(v,event)->detector.onTouchEvent(event);image.setOnTouchListener(restore[0]);
  TextView number=h.label((page+1)+" / "+count,14);
  class Pager implements java.util.function.IntConsumer {
   final TextView prev=h.glyph("back","上一页",false,()->accept(cursor.wanted-1));
   final TextView next=h.glyph("next","下一页",false,()->accept(cursor.wanted+1));
   void refresh(){
    prev.setEnabled(cursor.wanted>0);prev.setAlpha(prev.isEnabled()?1:.25f);
    next.setEnabled(cursor.wanted+1<count);next.setAlpha(next.isEnabled()?1:.25f);
    if(!pending)h.prefs.edit().putInt("position:"+d.directory.getAbsolutePath(),cursor.shown).apply();
    number.setText((cursor.shown+1)+" / "+count);
   }
   public void accept(int dest){
    if(dest<0||dest>=count||cursor.locating||!body.isEnabled())return;
    int ticket=++cursor.serial;cursor.wanted=dest;refresh();
    if(dest==cursor.shown)return;
    h.pagesWorker.execute(()->{
     if(ticket!=cursor.serial)return;
     try{
      Bitmap ready=previewFrame(source,dest);
      h.runOnUiThread(()->{
       if(ticket!=cursor.serial||!dialog.isShowing()||!body.isEnabled()){ready.recycle();return;}
       cursor.frame=ready;cursor.shown=dest;image.index=dest;
       image.setImageBitmap(ready);sc.scrollTo(0,0);refresh();
      });
     }catch(Exception|OutOfMemoryError failure){
      h.runOnUiThread(()->{
       if(ticket!=cursor.serial||!dialog.isShowing())return;
       cursor.wanted=cursor.shown;refresh();
       h.new PaperSheet().setTitle("第 "+(dest+1)+" 页加载失败").setPositiveButton("重试",(v,k)->accept(dest)).setNegativeButton("取消",null).show();
      });
     }
    });
   }
  }
  Pager jump=new Pager();turn[0]=jump;jump.refresh();
  if(!pending)nav.addView(h.action("问 AI",()->ReaderAI.linked(h,locations,cursor.shown)));
  nav.addView(h.glyph("layers","阅读设置与连续滚动",false,()->Reading.options(h,dialog.getWindow(),source,cursor.shown,count,jump,()->image.setColorFilter(Reading.filter(h)))));
  bottom.addView(jump.prev);number.setGravity(Gravity.CENTER);number.setPadding(0,0,0,0);number.setSingleLine();h.cell(bottom,number);
  bottom.setGravity(Gravity.CENTER);
  bottom.addView(jump.next);
  LinearLayout zoom=h.box(0);zoom.setTag("zoom");zoom.setGravity(Gravity.CENTER);
  if(h.getResources().getConfiguration().screenWidthDp<400||h.getResources().getConfiguration().fontScale>1.25f){
   zoom.addView(h.glyph("more","缩放选项",false,()->h.popup("缩放",new String[]{"缩小","适合宽度","放大"},i->sc.step(i==0?.8f:i==1?0f:1.25f))));
  }else{zoom.addView(h.zoomKey("−","缩小",()->sc.step(.8f)));zoom.addView(h.zoomKey("复位","适合宽度",()->sc.step(0)));zoom.addView(h.zoomKey("＋","放大",()->sc.step(1.25f)));}bottom.addView(zoom);
  if(pending&&state.has("recognition_version"))bottom.addView(h.action("结构",()->{
   HashMap<String,Integer> dest=new HashMap<>();
   for(int i=0;i<locations.length();i++){
    JSONObject loc=locations.optJSONObject(i);
    if(loc!=null&&!dest.containsKey(loc.optString("block_id")))dest.put(loc.optString("block_id"),loc.optInt("page",-1));
   }
   ArrayList<String> labels=new ArrayList<>();ArrayList<Integer> pages=new ArrayList<>();
   for(int i=0;i<blocks.length();i++){
    JSONObject b=blocks.optJSONObject(i);
    if(b==null||!b.has("recognized_paragraph")||!b.optString("block_id").equals(b.optString("recognized_paragraph")))continue;
    Integer target=dest.get(b.optString("block_id"));if(target==null||target<0||target>=count)continue;
    String text=b.optString("text").trim();
    if(text.codePointCount(0,text.length())>35)text=text.substring(0,text.offsetByCodePoints(0,35))+"…";
    labels.add(("heading".equals(b.optString("recognized_role"))?"标题":"文本块")+" · 原页 "+(b.optInt("original_page")+1)+"\n"+text);
    pages.add(target);
   }
   if(labels.isEmpty()){h.msg("没有可定位的识别段落");return;}
   h.popup("识别结构 · 点按跳转",labels.toArray(new String[0]),k->jump.accept(pages.get(k)));
  }));
  if(!pending)bottom.addView(h.action("编辑",()->{if(cursor.wanted!=cursor.shown||cursor.locating)return;try{
   int pos=0;String id=null;for(int i=0;i<locations.length();i++)if(locations.getJSONObject(i).getInt("page")==cursor.shown){id=locations.getJSONObject(i).getString("block_id");break;}
   for(int i=0;id!=null&&i<blocks.length();i++){JSONObject b=blocks.getJSONObject(i);if(id.equals(b.getString("block_id")))break;pos+=b.getString("text").length()+1;}
   inline(h,d,state,pos,dialog,cursor.shown,callback,image,sc,nav,bottom,body,locations,restore[0]);
  }catch(Exception e){h.msg("无法打开编辑器");}}));
  return dialog;
 }
 static Bitmap previewFrame(File pdf,int page)throws IOException{
  try(ParcelFileDescriptor p=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer r=new PdfRenderer(p);PdfRenderer.Page pr=r.openPage(page)){
   Bitmap b=Bitmap.createBitmap(pr.getWidth()*2,pr.getHeight()*2,Bitmap.Config.ARGB_8888);
   b.eraseColor(Color.WHITE);pr.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
  }
 }
 static void preview(Context context,File pdf,int page)throws IOException{
  final int count;
  try(ParcelFileDescriptor p=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer r=new PdfRenderer(p)){count=r.getPageCount();}
  ImageView image=new ImageView(context);image.setImageBitmap(previewFrame(pdf,page));image.setAdjustViewBounds(true);
  ScrollView sc=new ScrollView(context);sc.addView(image);
  AlertDialog dialog=new AlertDialog.Builder(context).setTitle("预览 "+(page+1)+"/"+count).setView(sc).setNeutralButton("关闭",null)
   .setNegativeButton("上一页",null).setPositiveButton("下一页",null).show();
  Button prev=dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE),next=dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
  int[] pos={page};
  java.util.function.IntConsumer move=delta->{
   int target=pos[0]+delta;
   if(target<0||target>=count)return;
   try{
    if(delta!=0){image.setImageBitmap(previewFrame(pdf,target));sc.scrollTo(0,0);}
    pos[0]=target;dialog.setTitle("预览 "+(target+1)+"/"+count);
    prev.setEnabled(target>0);next.setEnabled(target+1<count);
   }catch(IOException|RuntimeException|OutOfMemoryError e){Toast.makeText(context,"加载失败，请重试",0).show();}
  };
  move.accept(0);prev.setOnClickListener(v->move.accept(-1));next.setOnClickListener(v->move.accept(1));
 }
}
