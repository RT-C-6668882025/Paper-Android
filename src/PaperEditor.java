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
  static Document newDraft(File root,String title,String markdown)throws Exception{
   Document d=new Document(root,UUID.randomUUID().toString(),title,"",false);
   JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("revision",0).put("pending_review",true).put("blocks",reconcile(new JSONArray(),markdown));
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
     sources.put(id,new JSONObject(a.toString()).put("rects",rects).put("name",version.optString("name",title)).put("sha256",version.getString("sha256")));
    }
    if(refs.length()>0)item.put("source_scope","derived");
    blocks.put(item);offset=end+1;
   }
   JSONObject state=new JSONObject().put("document_id",d.id).put("title",title).put("workspace_id",ws).put("revision",1).put("blocks",blocks).put("source_map",sources).put("pending_review",true).put("recognition_version",vid).put("recognition_page",pg);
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
   if(!dir.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!new File(dir,"head.json").isFile())throw new IOException("讲义不存在");
   return new Document(root,id,"","",false);
  }
  static JSONArray list(File root)throws Exception{
   synchronized(PaperEditor.class){return listPublished(root);}
  }
  static JSONArray listPublished(File root)throws Exception{return scan(root,false);}
  static JSONArray scan(File root,boolean includePending)throws Exception{
   JSONArray results=new JSONArray();File[] entries=root.listFiles();if(entries==null)return results;
   Arrays.sort(entries,(a,b)->Long.compare(new File(b,"head.json").lastModified(),new File(a,"head.json").lastModified()));
   for(File f:entries)if(f.isDirectory()&&ID.matcher(f.getName()).matches()){
    File state=new File(f,"head.json");if(!state.exists()&&!new File(state.getPath()+".bak").exists())continue;
    try{JSONObject doc=read(state);if(f.getName().equals(doc.optString("document_id"))&&doc.optJSONArray("blocks")!=null&&(includePending||!doc.optBoolean("pending_review")))results.put(doc);}catch(Exception bad){android.util.Log.w("Paper","Skipped unreadable document");}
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
     publish(state);return receipt;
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
   JSONArray all=list(root);for(int j=0;j<all.length();j++)names.add(libraryName(all.getJSONObject(j)));return names;
  }
  JSONObject confirmReview(long expected,String library)throws Exception{
   library=library.trim();if(library.isEmpty()||library.length()>64||library.contains("\n"))throw new IOException("请输入 1 至 64 个字符的库名");
   synchronized(PaperEditor.class){
    JSONObject state=get();
    if(!state.optBoolean("pending_review"))return state;
    if(state.getLong("revision")!=expected)throw new Conflict();
    state.put("library_name",library).put("pending_review",false).put("revision",expected+1);
    publish(state);return state;
   }
  }
  JSONObject restore(long expected,long old)throws Exception{
   synchronized(PaperEditor.class){
    if(revision()!=expected)throw new Conflict();
    JSONObject state=read(new File(new File(versions,Long.toString(old)),"state.json"));state.put("pending_review",get().optBoolean("pending_review"));if(get().has("library_name"))state.put("library_name",libraryName(get()));JSONObject receipts=get().optJSONObject("receipts");if(receipts!=null)state.put("receipts",receipts);state.put("revision",expected+1);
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
  final HashMap<Integer,Float> widths=new HashMap<>();
  static final int WIDTH=595,HEIGHT=842,MARGIN=42,INNER=WIDTH-MARGIN*2;
  float y;int pageNumber=-1,regionOrdinal;String blockId;JSONObject activeBlock;final JSONArray locations=new JSONArray();
  Renderer()throws IOException{try{next();}catch(IOException e){pdf.close();throw e;}}
  PDType0Font font()throws IOException{
   if(unicode==null)try(InputStream in=PDFBoxResourceLoader.getStream("fonts/PaperSansSC-Regular.ttf")){unicode=PDType0Font.load(pdf,in,true);}
   return unicode;
  }
  void next()throws IOException{
   if(stream!=null){stream.close();stream=null;}
   PDPage page=new PDPage(new PDRectangle(WIDTH,HEIGHT));pdf.addPage(page);
   stream=new PDPageContentStream(pdf,page);y=MARGIN;pageNumber++;
  }
  float width(int cp)throws IOException{
   Float known=widths.get(cp);if(known!=null)return known;
   try{float w=font().getStringWidth(new String(Character.toChars(cp)))/1000f;widths.put(cp,w);return w;}
   catch(IllegalArgumentException e){throw new IOException("当前字体缺字 U+"+Integer.toHexString(cp).toUpperCase(Locale.ROOT),e);}
  }
  List<String> wrap(String raw,float limit,float size)throws IOException{
   String text=raw.replace("\t","    ");ArrayList<String> out=new ArrayList<>();if(text.isEmpty()){out.add("");return out;}
   int start=0;
   while(start<text.length()){
    int pos=start,whitespace=-1;float advance=0;
    while(pos<text.length()){
     int cp=text.codePointAt(pos);int end=pos+Character.charCount(cp);
     if(Character.isISOControl(cp))throw new IOException("文本含不支持的控制字符");
     float next=advance+size*width(cp);if(next>limit&&pos>start)break;
     advance=next;pos=end;if(Character.isWhitespace(cp))whitespace=pos;
    }
    if(pos<text.length()&&whitespace>start)pos=whitespace;
    if(pos==start)throw new IOException("无法分页文字");
    out.add(text.substring(start,pos));start=pos;
   }return out;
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
  void line(String value,float x,float top,float size)throws IOException{
   if(value.isEmpty())return;
   stream.beginText();try{
    stream.setFont(font(),size);stream.setNonStrokingColor(0,0,0);stream.newLineAtOffset(x,HEIGHT-top-size);
    stream.showText(value);
   }catch(IllegalArgumentException e){throw new IOException("文字无法完整编码",e);}finally{stream.endText();}
  }
  void text(String text,float size,boolean bold)throws IOException{
   float step=size+5;if(text.isEmpty()){if(y+10>HEIGHT-MARGIN)next();y+=10;return;}
   for(String piece:wrap(text,INNER,size)){
    if(y+step>HEIGHT-MARGIN)next();line(piece,MARGIN,y,size);mark(MARGIN,y,WIDTH-MARGIN,y+step,"text:"+piece);y+=step;
   }y+=6;
  }
  void image(Bitmap b)throws IOException{
   float scale=Math.min((float)INNER/b.getWidth(),(HEIGHT-2*MARGIN-12f)/b.getHeight());
   float w=b.getWidth()*scale,h=b.getHeight()*scale;if(y+h>HEIGHT-MARGIN)next();
   stream.drawImage(LosslessFactory.createFromImage(pdf,b),MARGIN,HEIGHT-y-h,w,h);mark(MARGIN,y,MARGIN+w,y+h,"image:"+(activeBlock==null?"":activeBlock.optString("text")));y+=h+8;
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
  try(Renderer r=new Renderer()){
   for(int i=0;i<blocks.length();i++){
    JSONObject block=blocks.getJSONObject(i);r.blockId=block.getString("block_id");r.activeBlock=block;r.regionOrdinal=0;renderLine(r,block.getString("text"),assets);
    JSONArray annotations=block.optJSONArray("annotations");if(annotations!=null)for(int j=0;j<annotations.length();j++)if(annotations.getJSONObject(j).getInt("region")>=r.regionOrdinal)block.put("annotations_need_review",true);
   }r.finish(dest);return r.locations;
  }catch(JSONException e){throw new IOException("内容块无效",e);}
 }
 static void render(String md,File assets,File dest)throws IOException{
  try(Renderer r=new Renderer()){for(String line:md.split("\\n",-1))renderLine(r,line,assets);r.finish(dest);}
 }
 static void renderLine(Renderer r,String line,File assets)throws IOException{
   Matcher m=IMAGE.matcher(line);
   if(m.matches()){Bitmap b=BitmapFactory.decodeFile(new File(assets,m.group(2)).getPath());if(b==null)throw new IOException("attachment missing: "+m.group(2));try{r.image(b);}finally{b.recycle();}}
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
   JSONArray docs=Document.list(root);String[] labels=new String[docs.length()+1];labels[0]="＋ 新建讲义";
   for(int i=0;i<docs.length();i++){JSONObject x=docs.getJSONObject(i);labels[i+1]=x.optString("title","未命名")+" · r"+x.optLong("revision");}
   new AlertDialog.Builder(h).setTitle("我的讲义").setItems(labels,(a,k)->{
    try{
     if(k==0){EditText title=new EditText(h);title.setSingleLine();title.setHint("讲义标题");new AlertDialog.Builder(h).setTitle("新建讲义").setView(title).setNegativeButton("取消",null).setPositiveButton("新建",(x,y)->{String name=title.getText().toString().trim();if(name.isEmpty())name="未命名讲义";openWithExports(h,root,UUID.randomUUID().toString(),name,"# "+name+"\n",done,export,source);}).show();}
     else{JSONObject x=docs.getJSONObject(k-1);openWithExports(h,root,x.getString("document_id"),x.optString("title","未命名"),"",done,export,source);}
    }catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}
   }).setNegativeButton("关闭",null).show();
  }catch(Exception e){Toast.makeText(h,"讲义列表无法打开："+e.getMessage(),Toast.LENGTH_LONG).show();}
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
  try{String title=d.get().optString("title","未命名讲义");
   Dialog dialog=new Dialog(h,android.R.style.Theme_DeviceDefault_DialogWhenLarge);LinearLayout shell=new LinearLayout(h);shell.setOrientation(1);shell.setPadding(12,12,12,12);
   TextView header=new TextView(h);header.setText(title);header.setTextSize(20);shell.addView(header);
   EditText edit=new EditText(h);edit.setTextSize(16);edit.setGravity(Gravity.TOP);edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);edit.setSingleLine(false);
   long[] revision={d.revision()};JSONObject draft=d.draft();
   edit.setText(draft==null?d.markdown():draft.getString("markdown"));if(draft!=null)revision[0]=draft.getLong("base_revision");
   shell.addView(edit,new LinearLayout.LayoutParams(-1,0,1));
   ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();String[] previous={edit.getText().toString()};boolean[] applying={false},jumping={false};
   edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable s){
     String md=s.toString();if(!applying[0]&&!md.equals(previous[0])){undo.push(previous[0]);if(undo.size()>100)undo.removeLast();redo.clear();}
     previous[0]=md;try{d.saveDraft(revision[0],md);}catch(Exception e){header.setText("草稿保存失败："+e.getMessage());}
   }});
   java.util.function.Consumer<String> set=s->{applying[0]=true;edit.setText(s);edit.setSelection(edit.length());applying[0]=false;};
   Runnable save=()->{try{
    JSONObject state=d.save(revision[0],edit.getText().toString());revision[0]=state.getLong("revision");header.setText(title+" · 已保存 r"+revision[0]);
   }catch(Exception e){header.setText("未发布："+e.getMessage());}};
   LinearLayout row=new LinearLayout(h);row.addView(button(h,"撤销",()->{if(!undo.isEmpty()){redo.push(edit.getText().toString());set.accept(undo.pop());}}));row.addView(button(h,"重做",()->{if(!redo.isEmpty()){undo.push(edit.getText().toString());set.accept(redo.pop());}}));
   row.addView(button(h,"保存",save));
   if(source!=null)row.addView(button(h,"本行来源",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("请先保存段落，再查看来源");return;}
    int line=0;String md=edit.getText().toString();int cursor=Math.max(0,edit.getSelectionStart());
    for(int p=0;p<cursor;p++)if(md.charAt(p)=='\n')line++;
    JSONObject b=d.get().getJSONArray("blocks").getJSONObject(line);
    if(b.getJSONArray("sources").length()==0){header.setText("本行是新内容，没有直接来源");return;}
    jumping[0]=true;dialog.dismiss();source.show(d,b.getString("block_id"));
   }catch(Exception e){header.setText(e.getMessage());}}));shell.addView(row);
   LinearLayout row2=new LinearLayout(h);row2.addView(button(h,"预览 PDF",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("先保存，再在 PDF 上点选段落编辑");return;}
    previewLinked(h,d,0,newState->{try{revision[0]=newState.getLong("revision");set.accept(d.markdown());header.setText(title+" · PDF 与 Markdown 同步 r"+revision[0]);}catch(Exception e){header.setText(e.getMessage());}});
   }catch(Exception e){header.setText("预览失败："+e.getMessage());}}));
   row2.addView(button(h,"版本历史",()->{try{List<Long> history=d.history();String[] labels=new String[history.size()];for(int i=0;i<labels.length;i++)labels[i]="版本 "+history.get(i);
    new AlertDialog.Builder(h).setTitle("恢复版本（生成新版本）").setItems(labels,(x,k)->{try{JSONObject s=d.restore(revision[0],history.get(k));revision[0]=s.getLong("revision");set.accept(d.markdown());}catch(Exception e){header.setText(e.getMessage());}}).show();
   }catch(Exception e){header.setText(e.getMessage());}}));
   row2.addView(button(h,"对照冲突",()->{try{
    JSONArray entries=d.listConflicts();if(entries.length()==0){header.setText("没有保存的冲突");return;}
    String[] labels=new String[entries.length()];for(int i=0;i<labels.length;i++){JSONObject c=entries.getJSONObject(i);labels[i]="基线 r"+c.getLong("base_revision")+" / 当时当前 r"+c.getLong("current_revision")+" · "+android.text.format.DateFormat.format("MM/dd HH:mm",c.getLong("saved_at"));}
    new AlertDialog.Builder(h).setTitle("选择已保留的冲突").setItems(labels,(q,k)->{try{
     JSONObject conflict=entries.getJSONObject(k);String latest=d.markdown(),incoming=conflict.getString("markdown");String changes=Document.diff(latest,incoming);
     new AlertDialog.Builder(h).setTitle("当前 r"+d.revision()+" / 冲突差异").setMessage("− 当前内容 / + 外部内容\n"+changes)
      .setNeutralButton("关闭",null).setNegativeButton("保留当前",(x,y)->{try{if(!edit.getText().toString().equals(latest))d.saveConflict(revision[0],d.revision(),edit.getText().toString());revision[0]=d.revision();set.accept(latest);header.setText(title+" · 当前版本保留");}catch(Exception e){header.setText(e.getMessage());}})
      .setPositiveButton("载入冲突为草稿",(x,y)->{try{if(!edit.getText().toString().equals(latest))d.saveConflict(revision[0],d.revision(),edit.getText().toString());revision[0]=d.revision();set.accept(incoming);header.setText("冲突副本仅载入草稿；确认无误后保存");}catch(Exception e){header.setText(e.getMessage());}}).show();
    }catch(Exception e){header.setText(e.getMessage());}}).show();
   }catch(Exception e){header.setText(e.getMessage());}}));
   row2.addView(button(h,"移动段落",()->{try{
    if(!edit.getText().toString().equals(d.markdown())){header.setText("先保存草稿，再移动带来源的段落");return;}
    int line=0;String md=edit.getText().toString();for(int p=0;p<Math.max(0,edit.getSelectionStart());p++)if(md.charAt(p)=='\n')line++;
    final int from=line;JSONArray items=d.get().getJSONArray("blocks");String[] modes={"向上移动","向下移动"};
    new AlertDialog.Builder(h).setTitle("移动当前段落（保留编号、附件与批注）").setItems(modes,(q,which)->{try{
     int target=from+(which==0?-1:1);if(target<0||target>=items.length())return;
     ArrayList<String> ids=new ArrayList<>();for(int i=0;i<items.length();i++)ids.add(items.getJSONObject(i).getString("block_id"));Collections.swap(ids,from,target);
     JSONArray order=new JSONArray();for(String id:ids)order.put(id);
     JSONObject newState=d.reorderBlocks(revision[0],order);revision[0]=newState.getLong("revision");set.accept(d.markdown());header.setText(title+" · 顺序已保存");
    }catch(Exception e){header.setText(e.getMessage());}}).show();
   }catch(Exception e){header.setText(e.getMessage());}}));shell.addView(row2);
   LinearLayout row3=new LinearLayout(h);row3.addView(button(h,"插图",()->pick(h,PICK_IMAGE,uri->{
    try(InputStream in=h.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("无法读取图片");String img=d.addImage(in);int pos=Math.max(0,edit.getSelectionStart());edit.getText().insert(pos,"\n"+img+"\n");}
   })));
   row3.addView(button(h,"导入 MD",()->{
    try{
     if(!edit.getText().toString().equals(d.markdown())){header.setText("请先保存当前草稿，再导入外部 Markdown");return;}
     List<Long> history=d.history();String[] labels=new String[history.size()+1];labels[0]="未知基线（只保存为冲突供比较）";for(int i=0;i<history.size();i++)labels[i+1]="来源版本 r"+history.get(i);
     new AlertDialog.Builder(h).setTitle("选择外部 Markdown 修改时的基线版本").setItems(labels,(x,k)->{
      long base=k==0?-1:history.get(k-1);pick(h,PICK_MARKDOWN,uri->{try(InputStream in=h.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("无法读取文件");String md=readMarkdown(in);
       // No overwrite of a draft typed while the picker was open.
       if(!edit.getText().toString().equals(d.markdown())){d.saveConflict(base,d.revision(),md);throw new Conflict();}
       JSONObject state=d.importExternal(base,md);revision[0]=state.getLong("revision");set.accept(d.markdown());header.setText(title+" · 已合并外部版本 r"+revision[0]);
      }catch(Exception e){header.setText("未覆盖当前内容："+e.getMessage());}});
     }).show();
    }catch(Exception e){header.setText(e.getMessage());}
   }));
   row3.addView(button(h,"导出",()->{String[] labels={"PDF","Markdown","完整资料 ZIP","同步到授权工作区","同步状态 / 检查"};String[] choices={"pdf","md","bundle","sync","sync-status"};
    new AlertDialog.Builder(h).setTitle("导出与同步").setItems(labels,(x,k)->{try{
      if("sync-status".equals(choices[k])){export.export(d,"sync-status");return;}
      if(!edit.getText().toString().equals(d.markdown())){JSONObject state=d.save(revision[0],edit.getText().toString());revision[0]=state.getLong("revision");}
      if("sync".equals(choices[k])){
       new AlertDialog.Builder(h).setTitle("同步已保存版本").setMessage("只同步当前讲义及其附件到授权工作区。若失败可重试；若冲突则保留双方版本，不自动覆盖，先查看冲突后选择处理。").setNegativeButton("取消",null).setPositiveButton("同步",(q,z)->export.export(d,"sync")).show();
      }else export.export(d,choices[k]);
    }catch(Exception e){header.setText("导出失败："+e.getMessage());}}).show();
   }));shell.addView(row3);
   dialog.setContentView(shell);dialog.setOnDismissListener(x->{pendingImage.remove(h);pendingMarkdown.remove(h);try{if(!edit.getText().toString().equals(d.markdown()))d.saveDraft(revision[0],edit.getText().toString());}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}if(!jumping[0]&&done!=null)done.run();});dialog.show();dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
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
  LinearLayout body=h.box(1);body.setPadding(h.dp(20),h.dp(6),h.dp(20),0);
  EditText name=new EditText(h);name.setHint("输入知识库名称");name.setSingleLine();name.setContentDescription("知识库名称");body.addView(name,-1,-2);
  java.util.TreeSet<String> names;
  try{names=Document.libraryNames(d.directory.getParentFile());}catch(Exception e){h.msg("未读取到知识库，草稿已保留");return;}
  if(!names.isEmpty())body.addView(h.action("选择已有知识库",()->{
   String[] options=names.toArray(new String[0]);h.popup("选择已有知识库",options,i->name.setText(options[i]));
  }),-1,-2);
  AlertDialog picker=new AlertDialog.Builder(h).setTitle("保存到知识库").setView(body).setNegativeButton("稍后再说",null).setPositiveButton("保存",null).create();
  picker.show();android.widget.Button save=picker.getButton(AlertDialog.BUTTON_POSITIVE);
  Runnable update=()->{String s=name.getText().toString().trim();save.setEnabled(!s.isEmpty()&&s.length()<=64);save.setText(names.contains(s)?"加入此库":"创建并入库");};
  name.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}public void afterTextChanged(Editable s){update.run();}});update.run();
  save.setOnClickListener(v->{
   String library=name.getText().toString().trim();save.setEnabled(false);picker.dismiss();
   h.work.execute(()->{try{JSONObject saved=d.confirmReview(expected,library);
    h.runOnUiThread(()->{if(callback!=null)callback.edited(saved);h.msg("已加入「"+Document.libraryName(saved)+"」");});
   }catch(Exception err){h.runOnUiThread(()->h.msg("尚未入库，请在待确认中核对最新版本"));}});
  });
 }
 static void previewLinked(Home h,Document d,int page,LinkedEdit callback)throws Exception{
  JSONObject state=d.get();long expected=state.getLong("revision");File file=d.currentPdf();
  JSONArray layout=state.optJSONArray("layout");
  if(layout==null){file=new File(d.directory,"preview.pdf");layout=renderLayout(state.getJSONArray("blocks"),d.assets,file);}
  final JSONArray locations=layout,blocks=state.getJSONArray("blocks");final Bitmap bitmap;final int count;
  ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer;
  try{renderer=new PdfRenderer(fd);}catch(Exception e){fd.close();throw e;}
  try(PdfRenderer r=renderer;PdfRenderer.Page p=r.openPage(page)){
   count=r.getPageCount();bitmap=Bitmap.createBitmap(p.getWidth()*2,p.getHeight()*2,Bitmap.Config.ARGB_8888);bitmap.eraseColor(Color.WHITE);p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
  }
  final AlertDialog[] dialog={null};
  ImageView image=new ImageView(h){
   final Paint overlay=new Paint();
   @Override protected void onDraw(Canvas canvas){
    super.onDraw(canvas);if(getDrawable()==null)return;
    int w=getDrawable().getIntrinsicWidth(),hh=getDrawable().getIntrinsicHeight();
    canvas.save();canvas.translate(getPaddingLeft(),getPaddingTop());canvas.concat(getImageMatrix());overlay.setColor(0x2252aaff);
    try{for(int i=0;i<locations.length();i++){JSONObject item=locations.getJSONObject(i);if(item.getInt("page")!=page)continue;JSONArray box=item.getJSONArray("rect");canvas.drawRect((float)box.getDouble(0)*w,(float)box.getDouble(1)*hh,(float)box.getDouble(2)*w,(float)box.getDouble(3)*hh,overlay);}}
    catch(Exception ignored){}canvas.restore();
   }
  };
  image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription("PDF 页面，可点击蓝色段落编辑");
  image.setOnTouchListener((view,event)->{
   if(event.getAction()!=android.view.MotionEvent.ACTION_UP)return true;
   try{
    if(image.getDrawable()==null)return true;Matrix inverse=new Matrix();if(!image.getImageMatrix().invert(inverse))return true;
    float[] pos={event.getX()-image.getPaddingLeft(),event.getY()-image.getPaddingTop()};inverse.mapPoints(pos);
    float nx=pos[0]/image.getDrawable().getIntrinsicWidth(),ny=pos[1]/image.getDrawable().getIntrinsicHeight();String hit=null;JSONObject hitRegion=null;
    for(int i=0;i<locations.length();i++){JSONObject item=locations.getJSONObject(i);if(item.getInt("page")!=page)continue;JSONArray b=item.getJSONArray("rect");
     if(nx>=b.getDouble(0)&&nx<=b.getDouble(2)&&ny>=b.getDouble(1)&&ny<=b.getDouble(3)){hit=item.getString("block_id");hitRegion=item;break;}}
    if(hit==null){Toast.makeText(h,"点击蓝色段落编辑内容",Toast.LENGTH_SHORT).show();return true;}
    JSONObject selected=null;for(int i=0;i<blocks.length();i++)if(hit.equals(blocks.getJSONObject(i).getString("block_id")))selected=blocks.getJSONObject(i);
    if(selected==null)throw new IOException("内容块已丢失");String id=hit;final JSONObject inkRegion=hitRegion;final JSONObject chosenBlock=selected;
    EditText value=new EditText(h);value.setSingleLine(false);value.setText(selected.getString("text"));
    final AlertDialog[] activeEdit={null};LinearLayout editor=h.box(1);editor.addView(value,-1,-2);
    if(callback==null&&selected.getJSONArray("sources").length()>0){
     editor.addView(h.action("查看原文位置",()->{if(activeEdit[0]!=null)activeEdit[0].dismiss();dialog[0].dismiss();h.showComposerSources(d,id);}));
    }
    activeEdit[0]=new AlertDialog.Builder(h).setTitle("修改这一行").setView(editor).setNegativeButton("取消",null).setNeutralButton("手写批注",(q,z)->{try{showInkDialog(h,d,expected,id,inkRegion,chosenBlock,bitmap,updated->{if(callback!=null)callback.edited(updated);dialog[0].dismiss();try{previewLinked(h,d,page,callback);}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}});}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}}).setPositiveButton("保存",(q,z)->{
     try{JSONObject edited=d.updateAnchoredBlock(expected,id,value.getText().toString());if(callback!=null)callback.edited(edited);dialog[0].dismiss();previewLinked(h,d,page,callback);}
     catch(Exception e){Toast.makeText(h,"未保存："+e.getMessage(),Toast.LENGTH_LONG).show();}
    }).show();
   }catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}
   return true;
  });
  ScrollView sc=new ScrollView(h);sc.addView(image);
  boolean pending=state.optBoolean("pending_review");
  AlertDialog.Builder builder=new AlertDialog.Builder(h).setTitle((pending?"待确认 ":"PDF ")+(page+1)+"/"+count+" · 点文字修改").setView(sc)
   .setNeutralButton(pending?"确认 PDF":callback==null?"更多":"返回 Markdown",(q,z)->{
    if(pending){
     chooseLibrary(h,d,expected,callback);
    }else if(callback==null)h.pdfActions(d);
   });
  if(pending)builder.setOnCancelListener(q->h.msg("已保留在「知识库 → 待确认」"));
  if(page>0)builder.setNegativeButton("上一页",(q,z)->{try{previewLinked(h,d,page-1,callback);}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}});
  if(page+1<count)builder.setPositiveButton("下一页",(q,z)->{try{previewLinked(h,d,page+1,callback);}catch(Exception e){Toast.makeText(h,e.getMessage(),Toast.LENGTH_LONG).show();}});
  dialog[0]=builder.create();dialog[0].setOnDismissListener(q->{image.setImageDrawable(null);bitmap.recycle();});dialog[0].show();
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
