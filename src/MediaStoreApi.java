package studio.paper.workspace;

import android.util.Base64;
import android.util.AtomicFile;
import android.graphics.*;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

/** Immutable payloads per document; references are revisioned with Markdown. */
final class MediaStoreApi {
 static final int CHUNK=384*1024;
 static final long LIMIT=256L*1024*1024;
 static final List<String> names=Arrays.asList("list_media","read_media_chunk","media_upload_status","write_media_chunk","cancel_media_upload","finish_media","edit_media");
 static void schema(Mcp m,JSONArray t)throws Exception{
  t.put(m.tool("list_media","Page attachments with IDs, names, MIME, sizes and SHA-256.","book:string","document_id:string"));
  t.put(m.tool("read_media_chunk","Read raw attachment as standard Base64. Start at byte offset 0, use next_offset until null.","book:string","document_id:string","media_id:string","offset:integer"));
  t.put(m.tool("media_upload_status","Get next byte offset for a Book upload, expires after 24 hours.","book:string","upload_id:string"));
  t.put(m.tool("write_media_chunk","Send sequential Base64 segments up to 393216 decoded bytes. Offset counts raw bytes. Reuse upload_id. Max file 256 MiB.","book:string","upload_id:string","offset:integer","data:string","operation_id:string"));
  t.put(m.tool("cancel_media_upload","Discard unfinished upload.","book:string","upload_id:string","operation_id:string"));
  t.put(m.tool("finish_media","Attach to a Page. Supply exact byte_count, lowercase SHA-256, filename with extension. index=-1 attachment only, >=0 insert image at block index.","book:string","document_id:string","expected_revision:integer","operation_id:string","upload_id:string","filename:string","byte_count:integer","sha256:string","index:integer"));
  JSONObject edit=m.tool("edit_media","action rename (filename), insert (image index), remove (keeps version history).","book:string","document_id:string","media_id:string","action:string","expected_revision:integer","operation_id:string");
  JSONObject props=edit.getJSONObject("inputSchema").getJSONObject("properties");
  props.put("filename",obj("type","string"));props.put("index",obj("type","integer"));t.put(edit);
 }
 static String filename(String name){
  name=name.trim();
  if(name.startsWith(".")||name.length()>120||name.isEmpty()||name.matches("(?s).*[\\\\/\\p{Cntrl}\\p{Cf}].*"))throw new IllegalArgumentException("filename");
  return name;
 }
 static String mime(String name){
  String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
  String type=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
  return type==null?"application/octet-stream":type;
 }
 static void store(InputStream input,File dest)throws Exception{
  AtomicFile output=new AtomicFile(dest);FileOutputStream out=output.startWrite();
  try{
   byte[] buf=new byte[65536];int count;long n=0;
   while((count=input.read(buf))!=-1){
    n+=count;if(n>LIMIT||Thread.currentThread().isInterrupted())throw new IOException("文件超过 256 MiB 或操作已取消");
    out.write(buf,0,count);
   }
   if(n==0)throw new IOException("文件为空");
   output.finishWrite(out);
  }catch(Exception e){output.failWrite(out);throw e;}
 }
 static File part(Mcp.Library l,JSONObject a)throws Exception{
  if(l.textApi.staging==null||!l.writable)throw new SecurityException();
  File dir=new File(l.textApi.staging,"media");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
  String key=BookText.id(a,"upload_id");
  File f=new File(dir,key+".part");int count=0;File[] entries=dir.listFiles();
  if(entries==null)throw new IOException();
  for(File file:entries)if(file.getName().endsWith(".part")){
   if(System.currentTimeMillis()-file.lastModified()>86400000L)file.delete();else count++;
  }
  if(count>=4&&!f.exists()&&a.has("data"))throw new IllegalArgumentException();
  return f;
 }
 static JSONArray media(JSONObject d){JSONArray arr=d.optJSONArray("media");return arr==null?new JSONArray():arr;}
 static int index(JSONArray arr,String id)throws Exception{
  for(int i=0;i<arr.length();i++)if(id.equals(arr.getJSONObject(i).getString("media_id")))return i;
  throw new SecurityException();
 }
 static File payload(PaperEditor.Document doc,JSONObject m)throws Exception{
  String hash=m.getString("sha256");if(!hash.matches("[0-9a-f]{64}"))throw new SecurityException();
  File file=new File(doc.assets,"m-"+hash+".bin");
  if(!file.isFile()||file.length()!=m.getLong("byte_count"))throw new IOException("附件不可用");
  return file;
 }
 static JSONObject single(JSONObject m)throws Exception{
  JSONObject result=PaperEditor.copy(m);result.remove("preview");return result;
 }
 static JSONObject run(Mcp.Library l,String n,JSONObject a)throws Exception{
  if(l.revoked)throw new SecurityException();
  if(n.equals("media_upload_status")||n.equals("write_media_chunk")||n.equals("cancel_media_upload")){
   synchronized(l.textApi){
    l.textApi.active();File file=part(l,a);
    if(n.equals("cancel_media_upload")){
     if(file.exists()&&!file.delete())throw new IOException();
     return obj("status","cancelled","changed_count",0);
    }
    if(n.equals("write_media_chunk")){
     long offset=a.getLong("offset");byte[] bytes=Base64.decode(a.getString("data"),Base64.DEFAULT);
     if(offset<0||offset>LIMIT-bytes.length||bytes.length<1||bytes.length>CHUNK)throw new IllegalArgumentException();
     try(RandomAccessFile out=new RandomAccessFile(file,"rw")){
      if(offset>out.length())return obj("status","conflict","next_offset",out.length(),"changed_count",0);
      out.seek(offset);
      int overlap=(int)Math.min(out.length()-offset,bytes.length);
      if(overlap>0){
       byte[] prior=new byte[overlap];out.readFully(prior);
       if(!Arrays.equals(prior,Arrays.copyOf(bytes,overlap)))return obj("status","conflict","next_offset",out.length(),"changed_count",0);
      }
      l.textApi.active();out.write(bytes,overlap,bytes.length-overlap);out.getFD().sync();
     }
    }
    return obj("next_offset",file.length(),"chunk_bytes",CHUNK,"max_bytes",LIMIT,"changed_count",0);
   }
  }
  PaperEditor.Document doc=l.existing(a.getString("document_id"));JSONObject d=doc.get();JSONArray arr=media(d);
  if(n.equals("list_media")){
   JSONArray list=new JSONArray();for(int i=0;i<arr.length();i++)list.put(single(arr.getJSONObject(i)));
   return obj("items",list,"revision",d.getLong("revision"));
  }
  if(n.equals("read_media_chunk")){
   JSONObject m=arr.getJSONObject(index(arr,a.getString("media_id")));File f=payload(doc,m);
   long pos=a.getLong("offset");if(pos<0||pos>=f.length())throw new IllegalArgumentException();
   byte[] bytes=new byte[(int)Math.min(360*1024,f.length()-pos)];
   try(RandomAccessFile in=new RandomAccessFile(f,"r")){in.seek(pos);in.readFully(bytes);}
   return obj("data",Base64.encodeToString(bytes,Base64.NO_WRAP),"sha256",m.getString("sha256"),"next_offset",pos+bytes.length==f.length()?JSONObject.NULL:Long.valueOf(pos+bytes.length));
  }
  File upload=n.equals("finish_media")?part(l,a):null;
  return commit(l,doc,a,upload);
 }
 static JSONObject commit(Mcp.Library l,PaperEditor.Document doc,JSONObject a,File upload)throws Exception{
  l.textApi.active();
  String op=BookText.id(a,"operation_id"),action=upload!=null?"attach":a.getString("action");
  String fp=BookText.digest(a.toString());
  long revision=a.getLong("expected_revision");
  synchronized(PaperEditor.class){
   JSONObject history=l.existing(doc.id).get().optJSONObject("media_receipts");
   if(history!=null&&history.has(op)){
    JSONObject old=history.getJSONObject(op);
    if(!fp.equals(old.getString("fp")))throw new IllegalArgumentException();
    return obj("revision",old.getLong("revision"),"media_id",old.getString("media_id"),"replayed",true,"changed_count",0);
   }
  }
  String label=upload==null?filename(media(doc.get()).getJSONObject(index(media(doc.get()),a.getString("media_id"))).getString("filename")):filename(a.getString("filename"));
  if(l.textApi.approval!=null&&!l.textApi.approval.allow("附件操作 · "+l.scope+" · "+l.displayTitle(doc.get()),action+" · "+label+"\n"+a.optString("filename")+"\n"+a.optLong("byte_count")+" 字节"))throw new SecurityException();
  synchronized(PaperEditor.class){
   l.textApi.active();JSONObject d=l.existing(doc.id).get();
   JSONObject receipts=d.optJSONObject("media_receipts");if(receipts==null)receipts=obj();
   if(receipts.has(op)){
    JSONObject old=receipts.getJSONObject(op);if(!fp.equals(old.getString("fp")))throw new IllegalArgumentException();
    return obj("revision",old.getLong("revision"),"media_id",old.getString("media_id"),"replayed",true,"changed_count",0);
   }
   if(d.getLong("revision")!=revision||doc.draft()!=null)return obj("status","conflict","changed_count",0);
   JSONArray arr=media(d);JSONObject m;
   if(upload!=null){
    if(arr.length()>=128||!upload.isFile()||upload.length()==0||upload.length()>LIMIT||upload.length()!=a.getLong("byte_count")||!PaperSync.sha(upload).equals(a.getString("sha256")))
     return obj("status","conflict","reason","size_or_hash","changed_count",0);
    m=savePayload(doc,upload,label,a.getString("sha256"));
    arr.put(m);
   }else{
    int ix=index(arr,a.getString("media_id"));m=arr.getJSONObject(ix);
    if(action.equals("rename")){
     String name=filename(a.getString("filename"));if(!mime(name).equals(m.getString("mime")))throw new IllegalArgumentException();
     m.put("filename",name);
    }else if(action.equals("remove")){
     if(m.has("preview")&&doc.markdown().contains("assets/"+m.getString("preview")))return obj("status","conflict","reason","image_in_use","changed_count",0);
     arr.remove(ix);
    }else if(!action.equals("insert"))throw new IllegalArgumentException();
   }
   if(action.equals("insert")||upload!=null&&a.optInt("index",-1)>=0){
    int pos=a.getInt("index");JSONArray blocks=d.getJSONArray("blocks");
    if(pos<0||pos>blocks.length()||blocks.length()>=10000||!m.has("preview"))throw new IllegalArgumentException();
    JSONArray next=new JSONArray();
    for(int i=0;i<=blocks.length();i++){
     if(i==pos)next.put(PaperEditor.Document.block("!["+m.getString("filename").replace(']','_')+"](assets/"+m.getString("preview")+")"));
     if(i<blocks.length())next.put(blocks.get(i));
    }
    d.put("blocks",next);
   }
   String id=m.getString("media_id");receipts.put(op,obj("fp",fp,"media_id",id,"revision",revision+1));
   d.put("media",arr).put("media_receipts",receipts).put("revision",revision+1);
   doc.stage(d);l.textApi.active();if(l.trashed(doc.id))throw new SecurityException();doc.publishHead(d);
   if(upload!=null)upload.delete();
   return obj("media_id",id,"revision",revision+1,"changed_count",1,"status","applied");
  }
 }
 static JSONObject savePayload(PaperEditor.Document doc,File upload,String label,String hash)throws Exception{
    File file=new File(doc.assets,"m-"+hash+".bin");
    if(!file.exists()||!PaperSync.sha(file).equals(hash))try(InputStream in=new FileInputStream(upload)){store(in,file);}
    if(!PaperSync.sha(file).equals(hash))throw new IOException("校验失败");
    JSONObject m=obj("media_id",UUID.randomUUID().toString(),"filename",label,"mime",mime(label),"sha256",hash,"byte_count",file.length());
    if(m.getString("mime").startsWith("image/")){
     Bitmap b=MediaFiles.sample(file,2200);
     try{
      String preview="p-"+hash+".png";AtomicFile png=new AtomicFile(new File(doc.assets,preview));FileOutputStream out=png.startWrite();
      try{if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException();png.finishWrite(out);}catch(Exception e){png.failWrite(out);throw e;}
      m.put("preview",preview);
     }finally{b.recycle();}
    }
    return m;
 }
 static String importPage(File root,String book,String name,File raw,String mime)throws Exception{
  String label=filename(name),hash=PaperSync.sha(raw);
  if(raw.length()<1||raw.length()>LIMIT)throw new IOException();
  synchronized(PaperEditor.class){
   if(!PaperEditor.Document.libraryNames(root).contains(book))throw new IOException("目标知识库已变更");
   String id=UUID.randomUUID().toString();
   PaperEditor.Document doc=PaperEditor.Document.unpublished(root,id);
   try{
    JSONObject m=savePayload(doc,raw,label,hash);
    String content=label;
    if(m.has("preview"))content="![图片](assets/"+m.getString("preview")+")";
    else if(mime.startsWith("text/")&&raw.length()<=524288){
     String text=new String(java.nio.file.Files.readAllBytes(raw.toPath()),"UTF-8");
     if(!text.trim().isEmpty()&&!text.contains("\uFFFD")&&!text.contains("](assets/")&&text.split("\n",-1).length<=10000)content=text;
    }
    doc.publish(obj("document_id",id,"title",label,"revision",1,"library_name",book,"blocks",PaperEditor.Document.reconcile(new JSONArray(),content),"media",new JSONArray().put(m)));
    return id;
   }catch(Exception e){
    if(!doc.head.exists()&&!new File(doc.head+".bak").exists())discard(doc.directory);
    throw e;
   }
  }
 }
 private static void discard(File f){File[] files=f.listFiles();if(files!=null)for(File child:files)discard(child);f.delete();}
}
