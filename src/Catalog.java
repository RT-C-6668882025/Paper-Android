package studio.paper.workspace;
import android.content.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

/** Versioned workspace catalog. Original Book names remain reserved for legacy document heads. */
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
   if(b.getJSONArray("names").toString().contains(JSONObject.quote(name))){
    JSONArray names=b.getJSONArray("names");
    for(int j=0;j<names.length();j++)if(names.getString(j).equals(name))return b;
   }
  }
  return null;
 }
 JSONObject register(String name)throws Exception{
  JSONObject b=find(name);if(b!=null)return b;
  String id=UUID.randomUUID().toString();
  b=obj("book_id",id,"book",name,"names",new JSONArray().put(name),"revision",1);
  books.put(id,b);return b;
 }
 boolean project(JSONObject d)throws Exception{
  if(d.optBoolean("pending_review"))return true;
  JSONObject b=find(PaperEditor.Document.libraryName(d));
  if(b==null)return true;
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
   if(create||rename){
    valid(next);
    if(cat.find(next)!=null||PaperEditor.Document.libraryNames(dir).contains(next)||same&&p.contains("book:"+next))throw new IllegalArgumentException();
   }
   JSONObject b=create?cat.register(next):cat.books.getJSONObject(a.getString("book_id"));
   String old=b.getString("book");int mode=same?p.getInt("book:"+old,0):0;
   if(!create){
    if(!local&&mode!=3)throw new SecurityException();
    if(b.optBoolean("deleted")!=restore||b.getLong("revision")!=a.getLong("expected_revision"))return obj("status","conflict","changed_count",0);
    if(rename){b.getJSONArray("names").put(next);b.put("book",next);}
    else if(restore||tool.equals("delete_book"))b.put("deleted",!restore);
    else throw new IllegalArgumentException();
    b.put("revision",b.getLong("revision")+1);
   }
   ops.put(op,obj("fp",fp));
   cat.save();
   if(create&&!local)p.edit().putInt("book:"+next,3).apply();
   if(rename&&mode>0)p.edit().remove("book:"+old).putInt("book:"+next,mode).apply();
   AiConnectionService.resetGrants();
   return summary(b).put("changed_count",1).put("status","applied");
  }
 }
}
