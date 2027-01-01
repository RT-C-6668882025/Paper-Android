package studio.paper.workspace;
import android.content.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

/** Versioned workspace catalog. Legacy names are detached only after binding their pages to stable IDs. */
final class Catalog {
 final File root,file;
 final JSONObject raw,books;
 final String workspace;
 Catalog(File dir)throws Exception{
  root=dir;file=new File(dir,"paper-books.json");workspace=dir.getName();
  raw=file.exists()||new File(file+".bak").exists()?PaperEditor.read(file):obj("books",obj(),"ops",obj());
  books=raw.getJSONObject("books");
 }
 void save()throws Exception{
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException();
  byte[] data=raw.toString().getBytes("UTF-8");
  if(data.length>12000000)throw new IOException("catalog full");
  PaperEditor.write(file,data);
 }
 JSONObject find(String name)throws Exception{
  for(Iterator<String> i=books.keys();i.hasNext();){
   JSONObject b=books.getJSONObject(i.next());
   {
    JSONArray names=b.getJSONArray("names");
    for(int j=0;j<names.length();j++)if(names.getString(j).equals(name))return b;
   }
  }
  return null;
 }
 // Resolve a released legacy name and save its page bindings in the same atomic catalog write.
 void release(String name,SharedPreferences p,boolean same)throws Exception{
  JSONObject owner=find(name);if(owner==null)return;
  String id=owner.getString("book_id");
  if(!owner.optBoolean("deleted")&&name.equals(owner.getString("book")))throw new IllegalArgumentException("duplicate");
  JSONObject pins=raw.optJSONObject("page_owners");
  if(pins==null){pins=obj();raw.put("page_owners",pins);}
  File[] dirs=root.listFiles();if(dirs==null)throw new IOException("无法核对页面归属");
  for(File dir:dirs){
   if(!dir.isDirectory()||!PaperEditor.ID.matcher(dir.getName()).matches())continue;
   File head=new File(dir,"head.json");
   if(!head.exists()&&!new File(head+".bak").exists())continue;
   JSONObject d=PaperEditor.read(head);
   if(d.optBoolean("pending_review")||!name.equals(PaperEditor.Document.libraryName(d)))continue;
   String page=d.getString("document_id");
   if(!page.equals(dir.getName()))throw new IOException("页面标识不一致");
   if(!d.has("book_id")&&!pins.has(page))pins.put(page,id);
  }
  JSONArray kept=new JSONArray(),aliases=owner.getJSONArray("names");
  for(int j=0;j<aliases.length();j++)if(!name.equals(aliases.getString(j)))kept.put(aliases.getString(j));
  owner.put("names",kept);
  if(owner.optBoolean("deleted")&&name.equals(owner.getString("book"))){
   owner.put("detached",true);
   // Revoke the old name before it can identify another book. Never archive a grant in a backup.
   if(same&&p.contains("book:"+name)){
    if(!p.edit().putInt("trashGrant:"+id,p.getInt("book:"+name,0)).remove("book:"+name)
       .putString("upload_epoch",UUID.randomUUID().toString()).commit())throw new IOException("权限保存失败");
    AiConnectionService.resetGrants();
   }
  }
 }
 static int mode(SharedPreferences p,JSONObject b)throws Exception{
  String id=b.getString("book_id");
  if(b.optBoolean("deleted")&&(b.optBoolean("detached")||p.contains("trashGrant:"+id)))return p.getInt("trashGrant:"+id,0);
  return p.getInt("book:"+b.getString("book"),0);
 }
 JSONObject register(String name)throws Exception{
  JSONObject b=find(name);if(b!=null)return b;
  String id=UUID.randomUUID().toString();
  b=obj("book_id",id,"book",name,"names",new JSONArray().put(name),"revision",1);
  books.put(id,b);return b;
 }
 boolean project(JSONObject d)throws Exception{
  if(d.optBoolean("pending_review"))return true;
  JSONObject pins=raw.optJSONObject("page_owners");
  String id=d.optString("book_id",pins==null?"":pins.optString(d.optString("document_id")));
  JSONObject b=id.isEmpty()?find(PaperEditor.Document.libraryName(d)):books.getJSONObject(id);
  if(b==null)return true;
  BookTags.project(b,d);
  d.put("book_id",b.getString("book_id")).put("library_name",b.getString("book"));
  return !b.optBoolean("deleted");
 }
 TreeSet<String> names(boolean deleted)throws Exception{
  TreeSet<String> out=new TreeSet<>();
  for(Iterator<String> i=books.keys();i.hasNext();){
   JSONObject b=books.getJSONObject(i.next());if(b.optBoolean("deleted")==deleted)out.add(b.getString("book"));
  }
  return out;
 }
 static void valid(String name){
  if(name.trim().isEmpty()||!name.equals(name.trim())||name.length()>64||name.matches("(?s).*\\p{Cntrl}.*"))throw new IllegalArgumentException();
 }
 static String requireActive(File dir,String name)throws Exception{
  synchronized(PaperEditor.class){
   Catalog cat=new Catalog(dir);JSONObject b=cat.find(name);
   if(b==null){
    if(!PaperEditor.Document.libraryNames(dir).contains(name))throw new IOException("知识库不存在");
    b=cat.register(name);cat.save();
   }
   if(b.optBoolean("deleted")||!name.equals(b.getString("book")))throw new IOException("知识库已变化");
   return b.getString("book_id");
  }
 }
 static void available(File root,String name)throws Exception{
  JSONObject b=new Catalog(root).find(name);
  if(b!=null&&(b.optBoolean("deleted")||!name.equals(b.getString("book"))))throw new IOException("库名已保留，请选择其他名称");
 }
 static JSONObject summary(JSONObject b)throws Exception{
  return obj("book_id",b.getString("book_id"),"book",b.getString("book"),"revision",b.getLong("revision"),"deleted",b.optBoolean("deleted"));
 }
 static File authorized(Context c)throws Exception{
  File dir=new File(BookLink.grants(c).getString("root",""));
  if(!new File(c.getFilesDir(),"composer").getCanonicalFile().equals(dir.getCanonicalFile().getParentFile()))throw new SecurityException();
  return dir;
 }
 static JSONObject manage(Context c,File dir,String tool,JSONObject a,boolean local)throws Exception{
  synchronized(PaperEditor.class){
   SharedPreferences p=BookLink.grants(c);
   boolean same=dir.getAbsolutePath().equals(p.getString("root",""));
   if(!local&&(!same||!p.getBoolean("manage",false)||!dir.getName().equals(a.getString("workspace_id"))))throw new SecurityException();
   Catalog cat=new Catalog(dir);
   String op=a.getString("operation_id");if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   JSONObject ops=cat.raw.getJSONObject("ops");
   String fp=BookText.digest(tool+"|"+a.optString("book_id")+"|"+a.optString("book")+"|"+a.optLong("expected_revision"));
   JSONObject prior=ops.optJSONObject(op);
   if(prior!=null){
    if(!fp.equals(prior.optString("fp")))throw new IllegalArgumentException();
    return obj("status","applied","changed_count",0,"replayed",true);
   }
   boolean create=tool.equals("create_book"),rename=tool.equals("rename_book"),restore=tool.equals("restore_book");
   String next=a.optString("book");
   JSONObject b=create?null:cat.books.getJSONObject(a.getString("book_id"));
   String old=create?"":b.getString("book");int mode=create||!same?0:mode(p,b);
   if(!create){
    if(!local&&mode!=3)throw new SecurityException();
    if(b.optBoolean("deleted")!=restore||b.getLong("revision")!=a.getLong("expected_revision"))return obj("status","conflict","changed_count",0);
    if(rename&&old.equals(next))return summary(b).put("changed_count",0).put("status","applied");
   }
   if(restore&&next.isEmpty())next=old;
   if(create||rename||restore){
    valid(next);
    JSONObject occupied=cat.find(next);
    boolean own=occupied!=null&&occupied==b;
    if(PaperEditor.Document.libraryNames(dir).contains(next))throw new IllegalArgumentException("duplicate");
    if(!own)cat.release(next,p,same);
    if(!own&&same&&p.contains("book:"+next))throw new IllegalArgumentException("duplicate");
   }
   if(create)b=cat.register(next);
   else{
    if(rename||restore){
     if(cat.find(next)!=b)b.getJSONArray("names").put(next);
     b.put("book",next).remove("detached");
     if(restore)b.put("deleted",false);
    }else if(tool.equals("delete_book"))b.put("deleted",true);
    else throw new IllegalArgumentException();
    b.put("revision",b.getLong("revision")+1);
   }
   ops.put(op,obj("fp",fp));
   cat.save();
   if(create&&!local)p.edit().putInt("book:"+next,3).putString("upload_epoch",UUID.randomUUID().toString()).apply();
   if((rename||restore)&&same){
    SharedPreferences.Editor edit=p.edit();
    if(restore)edit.remove("trashGrant:"+b.getString("book_id"));
    if(mode>0){
     if(rename||cat.find(old)==b)edit.remove("book:"+old);
     edit.putInt("book:"+next,mode);
    }
    edit.putString("upload_epoch",UUID.randomUUID().toString()).apply();
   }
   AiConnectionService.resetGrants();
   return summary(b).put("changed_count",1).put("status","applied");
  }
 }
}
