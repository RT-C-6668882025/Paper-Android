package studio.paper.workspace;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** User-authorized per-document SAF synchronization. The manifest is the only publication point. */
final class PaperSync {
 static final class Entry{final String name,key;Entry(String n,String k){name=n;key=k;}}
 interface Folder {
  List<Entry> list()throws Exception;
  InputStream read(Entry e)throws Exception;
  Entry putNew(String name,String mime,InputStream data)throws Exception;
 }
 /** Direct children only of a single document's owned directory inside the authorized tree. */
 static final class SafFolder implements Folder{
  final ContentResolver resolver;final Uri tree;final String parent;
  SafFolder(Context c,Uri tree,String parent){resolver=c.getContentResolver();this.tree=tree;this.parent=parent;}
  static SafFolder open(Context c,Uri tree,String documentId,boolean create)throws Exception{
   PaperEditor.requireId(documentId);
   if(tree==null||!"content".equals(tree.getScheme())||!DocumentsContract.isTreeUri(tree))throw new IOException("需要授权的目录，而不是单个文件");
   String root=DocumentsContract.getTreeDocumentId(tree);SafFolder top=new SafFolder(c,tree,root);
   String name="Paper-sync-"+documentId;Entry existing=top.exact(name);
   if(existing!=null){
    Uri item=top.uri(existing);try(Cursor cur=top.resolver.query(item,new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
     if(cur==null||!cur.moveToFirst()||!DocumentsContract.Document.MIME_TYPE_DIR.equals(cur.getString(0)))throw new IOException("同步目录名称冲突");
    }return new SafFolder(c,tree,existing.key);
   }
   if(!create)return null;
   Uri folder=DocumentsContract.createDocument(top.resolver,DocumentsContract.buildDocumentUriUsingTree(tree,root),DocumentsContract.Document.MIME_TYPE_DIR,name);
   if(folder==null)throw new IOException("提供方不能创建同步目录");
   Entry found=top.exact(name);if(found==null||!found.key.equals(DocumentsContract.getDocumentId(folder)))throw new IOException("提供方更改了目录名称");
   return new SafFolder(c,tree,found.key);
  }
  Uri uri(Entry e){return DocumentsContract.buildDocumentUriUsingTree(tree,e.key);}
  Entry exact(String name)throws Exception{Entry found=null;for(Entry e:list())if(e.name.equals(name)){if(found!=null)throw new IOException("同步文件名称不唯一");found=e;}return found;}
  public List<Entry> list()throws Exception{
   ArrayList<Entry> entries=new ArrayList<>();Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent);
   try(Cursor cur=resolver.query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){
    if(cur==null)throw new IOException("目录不可访问");
    while(cur.moveToNext())entries.add(new Entry(cur.getString(0),cur.getString(1)));
   }return entries;
  }
  public InputStream read(Entry e)throws Exception{InputStream in=resolver.openInputStream(uri(e));if(in==null)throw new IOException("不能读取同步文件");return in;}
  public Entry putNew(String name,String mime,InputStream input)throws Exception{
   safe(name);if(exact(name)!=null)throw new IOException("禁止覆盖已发布版本");
   Uri created=DocumentsContract.createDocument(resolver,DocumentsContract.buildDocumentUriUsingTree(tree,parent),mime,name);
   if(created==null)throw new IOException("提供方不能创建同步文件");
   Entry e=exact(name);if(e==null||!e.key.equals(DocumentsContract.getDocumentId(created)))throw new IOException("提供方更改了同步文件名称");
   try(OutputStream out=resolver.openOutputStream(created,"w")){if(out==null)throw new IOException("不能写入同步文件");copy(input,out);}
   return e;
  }
 }
 static void safe(String n)throws IOException{if(n==null||!n.matches("[A-Za-z0-9_.-]{1,180}")||n.startsWith("."))throw new IOException("非法同步文件名");}
 static void copy(InputStream from,OutputStream to)throws IOException{byte[] b=new byte[65536];int n;while((n=from.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("同步取消");to.write(b,0,n);}}
 static byte[] readBounded(InputStream in,int max)throws IOException{
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;
  while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("清单或文本过大");out.write(b,0,n);}return out.toByteArray();
 }
 static String hex(byte[] data){StringBuilder s=new StringBuilder();for(byte b:data){int n=b&255;s.append(Character.forDigit(n>>4,16)).append(Character.forDigit(n&15,16));}return s.toString();}
 static String sha(InputStream in)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);return hex(md.digest());}
 static String sha(File f)throws Exception{try(InputStream in=new FileInputStream(f)){return sha(in);}}
 static String sha(byte[] bytes)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(bytes));}
 static String mdSha(Folder folder,Entry entry)throws Exception{try(InputStream in=folder.read(entry)){return sha(in);}}
 static Map<String,Entry> map(Folder folder)throws Exception{
  HashMap<String,Entry> map=new HashMap<>();for(Entry e:folder.list())if(map.put(e.name,e)!=null)throw new IOException("同步目录存在重复文件名");return map;
 }
 static final class Snapshot implements AutoCloseable{
  final long revision;final String documentId,stateHash;final File pdf,md,tempBundle;
  Snapshot(PaperEditor.Document doc)throws Exception{
   synchronized(PaperEditor.class){
    revision=doc.revision();documentId=doc.id;pdf=doc.currentPdf();md=doc.currentMd();
    File state=new File(pdf.getParentFile(),"state.json");stateHash=sha(state);
    tempBundle=File.createTempFile("paper-sync-",".zip",doc.directory);boolean ok=false;
    try{doc.exportBundle(new FileOutputStream(tempBundle));ok=true;}finally{if(!ok)tempBundle.delete();}
   }
  }
  public void close(){tempBundle.delete();}
 }
 static JSONObject state(PaperEditor.Document d,String status,long local,long published,String message,JSONObject manifest)throws Exception{
  JSONObject v=new JSONObject().put("state",status).put("local_revision",local).put("published_revision",published).put("message",message).put("updated_at",System.currentTimeMillis());
  if(manifest!=null)v.put("manifest",manifest);
  PaperEditor.write(new File(d.directory,"sync-status.json"),v.toString().getBytes(StandardCharsets.UTF_8));return v;
 }
 static JSONObject readStatus(PaperEditor.Document d)throws Exception{
  try{return PaperEditor.read(new File(d.directory,"sync-status.json"));}catch(FileNotFoundException e){return new JSONObject().put("state","not_synced").put("local_revision",d.revision());}
 }
 static JSONObject inspect(Context c,Uri tree,PaperEditor.Document d)throws Exception{
  SafFolder f=SafFolder.open(c,tree,d.id,false);return f==null?new JSONObject().put("state","empty").put("revision",-1):inspect(f,d.id);
 }
 /** Only fully hash-verified publications count. Same-revision different content is visible conflict. */
 static JSONObject inspect(Folder folder,String documentId)throws Exception{
  Map<String,Entry> items=map(folder);ArrayList<JSONObject> valid=new ArrayList<>();JSONArray broken=new JSONArray(),external=new JSONArray();
  for(Entry e:items.values())if(e.name.endsWith("-publication.json")){
   try{
    JSONObject m;try(InputStream in=folder.read(e)){m=new JSONObject(new String(readBounded(in,128*1024),StandardCharsets.UTF_8));}
    if(m.getInt("format")!=1||!documentId.equals(m.getString("document_id"))||m.getLong("revision")<0)throw new IOException("清单不匹配");
    String prefix=e.name.substring(0,e.name.length()-"-publication.json".length());safe(prefix);
    if(!prefix.matches("paper-r[0-9]+-[a-f0-9]{32}"))throw new IOException("同步清单名称错误");
    JSONObject files=m.getJSONObject("files");boolean editedMd=false;for(String kind:new String[]{"pdf","md","bundle"}){
     JSONObject x=files.getJSONObject(kind);String name=x.getString("name");
     if(!name.equals(prefix+(kind.equals("bundle")?".zip":"."+kind)))throw new IOException("清单文件名错误");
     Entry file=items.get(name);if(file==null)throw new IOException("同步文件缺失 "+kind);String actual=mdSha(folder,file);if(!actual.equals(x.getString("sha256"))){if(kind.equals("md")){editedMd=true;}else throw new IOException("同步文件校验失败 "+kind);}
    }
    // The state hash must agree with the state inside the validated bundle.
    String bundleName=files.getJSONObject("bundle").getString("name");String stateHash=null;
    try(ZipInputStream zip=new ZipInputStream(folder.read(items.get(bundleName)))){ZipEntry z;while((z=zip.getNextEntry())!=null){if(z.getName().equals("state.json")){stateHash=sha(readBounded(zip,16*1024*1024));break;}}}
    if(stateHash==null||!stateHash.equals(m.getString("state_sha256")))throw new IOException("版本元数据校验失败");
    m.put("manifest",e.name);if(editedMd){external.put(m);broken.put(e.name);}else valid.add(m);
   }catch(SecurityException e1){throw e1;}catch(Exception invalid){broken.put(e.name);}
  }
  valid.sort((a,b)->Long.compare(b.optLong("revision"),a.optLong("revision")));
  JSONObject result=new JSONObject().put("state",valid.isEmpty()?"empty":"complete").put("incomplete_manifests",broken).put("external_edits",external);
  if(valid.isEmpty())return result.put("revision",-1);
  JSONObject newest=valid.get(0);for(JSONObject candidate:valid)if(candidate.optLong("revision")==newest.optLong("revision")&&!candidate.optString("state_sha256").equals(newest.getString("state_sha256")))return result.put("state","conflict").put("revision",newest.getLong("revision")).put("manifest",newest).put("other",candidate);
  return result.put("revision",newest.getLong("revision")).put("manifest",newest);
 }
 static JSONObject sync(Context c,Uri tree,PaperEditor.Document d)throws Exception{
  // Save pending even if opening the provider fails, e.g. revoked permission.
  state(d,"pending",d.revision(),readStatus(d).optLong("published_revision",-1),"等待同步",null);
  try{return sync(SafFolder.open(c,tree,d.id,true),d);}
  catch(Exception e){return state(d,"failed",d.revision(),readStatus(d).optLong("published_revision",-1),"同步未完成："+e.getClass().getSimpleName(),null);}
 }
 static JSONObject sync(Folder folder,PaperEditor.Document d)throws Exception{
  long published=readStatus(d).optLong("published_revision",-1);
  state(d,"pending",d.revision(),published,"等待同步",null);
  try(Snapshot snap=new Snapshot(d)){
   JSONObject remote=inspect(folder,d.id);
   if("conflict".equals(remote.getString("state")))return state(d,"conflict",d.revision(),published,"远端同版本存在不同内容，不覆盖",remote.optJSONObject("manifest"));
   JSONArray external=remote.getJSONArray("external_edits");
   if(external.length()>0){
    Map<String,Entry> items=map(folder);
    for(int i=0;i<external.length();i++){
     JSONObject m=external.getJSONObject(i);String name=m.getJSONObject("files").getJSONObject("md").getString("name");
     String incoming;try(InputStream in=folder.read(items.get(name))){incoming=PaperEditor.readMarkdown(in);}
     JSONArray existing=d.listConflicts();boolean found=false;for(int j=0;j<existing.length();j++){JSONObject e=existing.getJSONObject(j);if(e.getLong("base_revision")==m.getLong("revision")&&e.getString("markdown").equals(incoming)){found=true;break;}}
     if(!found)d.saveConflict(m.getLong("revision"),d.revision(),incoming);
    }
    return state(d,"conflict",d.revision(),published,"检测到远端 Markdown 外部修改，冲突副本已保留，不覆盖",remote.optJSONObject("manifest"));
   }
   long previous=remote.getLong("revision");if(previous>=0){
    JSONObject base=remote.getJSONObject("manifest");long rev=snap.revision;
    File localBase=new File(new File(d.versions,Long.toString(previous)),"state.json");
    if(previous>rev||!localBase.isFile()||!sha(localBase).equals(base.getString("state_sha256")))
     return state(d,"conflict",d.revision(),published,"远端与本机版本分叉，先比较；不覆盖",base);
    published=previous;
    if(previous==rev)return state(d,d.revision()==rev?"complete":"pending",d.revision(),rev,"远端版本已完整",base);
   }
   String prefix="paper-r"+snap.revision+"-"+UUID.randomUUID().toString().replace("-","");
   JSONObject files=new JSONObject();
   String[] kinds={"pdf","md","bundle"},suffix={".pdf",".md",".zip"},mime={"application/pdf","text/markdown","application/zip"};File[] local={snap.pdf,snap.md,snap.tempBundle};
   for(int i=0;i<kinds.length;i++){
    String name=prefix+suffix[i],digest=sha(local[i]);Entry e;
    try(InputStream in=new FileInputStream(local[i])){e=folder.putNew(name,mime[i],in);}
    if(!mdSha(folder,e).equals(digest))throw new IOException("写入校验失败 "+kinds[i]);
    files.put(kinds[i],new JSONObject().put("name",name).put("sha256",digest).put("bytes",local[i].length()));
   }
   // Recheck before publishing the manifest; competing publishers never overwrite.
   JSONObject now=inspect(folder,d.id);
   if(now.getJSONArray("external_edits").length()>0||!now.getString("state").equals(remote.getString("state"))||now.optLong("revision")!=previous
      ||previous>=0&&!now.getJSONObject("manifest").getString("state_sha256").equals(remote.getJSONObject("manifest").getString("state_sha256")))
    return state(d,"conflict",d.revision(),published,"同步期间远端改变；本次未发布",now.optJSONObject("manifest"));
   JSONObject manifest=new JSONObject().put("format",1).put("document_id",d.id).put("revision",snap.revision).put("state_sha256",snap.stateHash).put("files",files).put("previous_revision",previous).put("published_at",System.currentTimeMillis());
   byte[] json=manifest.toString().getBytes(StandardCharsets.UTF_8);Entry point=folder.putNew(prefix+"-publication.json","application/json",new ByteArrayInputStream(json));
   if(!mdSha(folder,point).equals(sha(json)))throw new IOException("发布清单校验失败");
   JSONObject verified=inspect(folder,d.id);
   if(!"complete".equals(verified.getString("state"))||verified.getLong("revision")!=snap.revision||!verified.getJSONObject("manifest").getString("state_sha256").equals(snap.stateHash))
    return state(d,"conflict",d.revision(),published,"并行发布冲突，所有版本文件仍保留",verified.optJSONObject("manifest"));
   return state(d,d.revision()==snap.revision?"complete":"pending",d.revision(),snap.revision,"版本已校验并发布",verified.getJSONObject("manifest"));
  }catch(Exception e){return state(d,"failed",d.revision(),published,"同步未完成："+e.getClass().getSimpleName(),null);}
 }
 /** Download the last complete verified bundle for user recovery/export; never overwrite local document. */
 static File recoverBundle(Context c,Uri tree,PaperEditor.Document d)throws Exception{
  SafFolder folder=SafFolder.open(c,tree,d.id,false);if(folder==null)throw new IOException("工作区没有可恢复版本");return recoverBundle(folder,d);
 }
 static File recoverBundle(Folder folder,PaperEditor.Document d)throws Exception{
  JSONObject status=inspect(folder,d.id);if(!"complete".equals(status.getString("state")))throw new IOException("无唯一可恢复版本");
  JSONObject m=status.getJSONObject("manifest"),bundle=m.getJSONObject("files").getJSONObject("bundle");
  Entry e=map(folder).get(bundle.getString("name"));if(e==null)throw new IOException("版本文件已经移动");
  File temp=File.createTempFile("paper-recovery-r"+m.getLong("revision")+"-",".zip",d.directory);boolean ok=false;
  try{try(InputStream in=folder.read(e);OutputStream out=new FileOutputStream(temp)){copy(in,out);}
   if(!sha(temp).equals(bundle.getString("sha256")))throw new IOException("恢复文件校验失败");
   ok=true;return temp;
  }finally{if(!ok)temp.delete();}
 }
 /** Explicitly selected external Markdown; revision-aware import does not overwrite local drafts. */
 static JSONObject importMarkdown(Context context,Uri uri,PaperEditor.Document d,long base)throws Exception{
  try(InputStream in=context.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("不能读取外部 Markdown");return d.importExternal(base,PaperEditor.readMarkdown(in));}
 }
}
