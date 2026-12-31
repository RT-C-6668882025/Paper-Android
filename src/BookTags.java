package studio.paper.workspace;

import org.json.*;
import java.util.*;
import static studio.paper.workspace.Mcp.obj;

/** Book-local vocabulary. Read old name-only references without rewriting original PDFs. */
final class BookTags {
 static final List<String> tools=Arrays.asList("list_tags","create_tag","rename_tag","delete_tag","pages_by_tag");
 static void schema(Mcp m,JSONArray list)throws Exception{
  list.put(m.tool("list_tags","Book tags with stable IDs, revisions and visible Page counts.","book:string"));
  list.put(m.tool("create_tag","Create a Book tag.","book:string","name:string","operation_id:string"));
  list.put(m.tool("rename_tag","Rename a tag on all linked Pages.","book:string","tag_id:string","name:string","expected_revision:integer","operation_id:string"));
  list.put(m.tool("delete_tag","Remove a tag and its links, keeping Pages.","book:string","tag_id:string","expected_revision:integer","operation_id:string"));
  list.put(m.tool("pages_by_tag","Visible Pages with this tag. Start offset at zero.","book:string","tag_id:string","offset:integer"));
 }
 static JSONObject defs(JSONObject b)throws Exception{
  if(!b.has("vocabulary"))b.put("vocabulary",obj());
  return b.getJSONObject("vocabulary");
 }
 static String resolve(JSONObject defs,String name,boolean legacy)throws Exception{
  Catalog.valid(name);if(name.contains(","))throw new IllegalArgumentException();
  for(Iterator<String> it=defs.keys();it.hasNext();){
   String id=it.next();JSONObject t=defs.getJSONObject(id);
   if(legacy?name.equals(t.optString("legacy")):!t.optBoolean("deleted")&&name.equals(t.getString("name")))return id;
  }
  String id=UUID.randomUUID().toString();
  JSONObject t=obj("tag_id",id,"name",name,"revision",1);
  if(legacy)t.put("legacy",name);
  defs.put(id,t);return id;
 }
 static void project(JSONObject b,JSONObject d)throws Exception{
  JSONObject defs=b.optJSONObject("vocabulary");
  if(defs==null)return;
  JSONArray ids=d.optJSONArray("tag_ids"),old=d.optJSONArray("tags");
  if(ids==null){
   if(old==null)return;
   ids=new JSONArray();
   for(int j=0;j<old.length();j++){
    String name=old.getString(j);String found=null;
    for(Iterator<String> it=defs.keys();it.hasNext();){String id=it.next();if(name.equals(defs.getJSONObject(id).optString("legacy"))){found=id;break;}}
    if(found==null)return;
    ids.put(found);
   }
  }
  JSONArray names=new JSONArray(),links=new JSONArray();
  for(int i=0;i<ids.length();i++){
   JSONObject t=defs.optJSONObject(ids.getString(i));if(t==null||t.optBoolean("deleted"))continue;
   links.put(t.getString("tag_id"));names.put(t.getString("name"));
  }
  d.put("tag_ids",links).put("tags",names);
 }
 static JSONObject vocabulary(Catalog cat,String book)throws Exception{
  Catalog.available(cat.root,book);JSONObject b=cat.register(book);
  boolean migrate=!b.has("vocabulary");JSONObject defs=defs(b);
  if(migrate){
   JSONArray docs=PaperEditor.Document.list(cat.root);
   for(int i=0;i<docs.length();i++){
    JSONObject d=docs.getJSONObject(i);
    if(!book.equals(PaperEditor.Document.libraryName(d)))continue;
    JSONArray tags=d.optJSONArray("tags");if(tags!=null)for(int j=0;j<tags.length();j++)resolve(defs,tags.getString(j),true);
   }
   cat.save();
  }
  return defs;
 }
 static void bind(Mcp.Library l,JSONObject d,Collection<String> names)throws Exception{
  Catalog cat=new Catalog(l.root);JSONObject defs=vocabulary(cat,l.scope);
  JSONArray ids=new JSONArray();int before=defs.length();
  for(String name:names)ids.put(resolve(defs,name,false));
  if(before!=defs.length())cat.save();
  d.put("tag_ids",ids).put("tags",new JSONArray(names));
 }
 static JSONObject run(Mcp.Library l,String tool,JSONObject a)throws Exception{
  synchronized(PaperEditor.class){
   if(l.revoked)throw new SecurityException();
   if(!tool.equals("list_tags")&&!tool.equals("pages_by_tag")&&(!l.writable||l.textApi.approval!=null))throw new SecurityException();
   Catalog cat=new Catalog(l.root);JSONObject defs=vocabulary(cat,l.scope);
   JSONArray items=new JSONArray();
   if(tool.equals("list_tags")||tool.equals("pages_by_tag")){
    boolean filter=tool.equals("pages_by_tag");
    String selected=filter?a.getString("tag_id"):"";int offset=a.optInt("offset",0),seen=0;
    if(offset<0)throw new IllegalArgumentException();
    Map<String,Integer> counts=new HashMap<>();
    JSONArray docs=PaperEditor.Document.list(l.root);
    for(int i=0;i<docs.length();i++){
     JSONObject d=docs.getJSONObject(i);String id=d.getString("document_id");
     if(l.excluded(d)||l.trashed(id))continue;
     JSONArray ids=d.optJSONArray("tag_ids");if(ids==null)continue;
     for(int j=0;j<ids.length();j++){
      String key=ids.getString(j);counts.put(key,counts.getOrDefault(key,0)+1);
      if(filter&&selected.equals(key)&&seen++>=offset){
       if(items.length()==25)return obj("items",items,"next_offset",offset+25);
       items.put(obj("document_id",id,"revision",d.getLong("revision"),"title",l.prefs==null?d.optString("title"):l.prefs.getString(l.key(id)+"name",d.optString("title"))));
      }
     }
    }
    if(!filter)for(Iterator<String> it=defs.keys();it.hasNext();){
     String id=it.next();JSONObject t=defs.getJSONObject(id);if(!t.optBoolean("deleted"))items.put(PaperEditor.copy(t).put("page_count",counts.getOrDefault(id,0)));
    }
    return obj("items",items,"next_offset",JSONObject.NULL);
   }
   if(!l.writable||l.textApi.approval!=null)throw new SecurityException();
   String op=a.getString("operation_id");if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   String fp=BookText.digest(new JSONArray().put(tool).put(l.scope).put(a.optString("tag_id")).put(a.optString("name")).put(a.optLong("expected_revision")).toString());
   JSONObject ops=cat.raw.getJSONObject("ops");
   if(ops.has(op)){
    if(!fp.equals(ops.getJSONObject(op).getString("fp")))throw new IllegalArgumentException();
    return obj("changed_count",0,"replayed",true);
   }
   String name=a.optString("name");boolean del=tool.equals("delete_tag");
   if(!del){
    Catalog.valid(name);if(name.contains(","))throw new IllegalArgumentException();
    for(Iterator<String> it=defs.keys();it.hasNext();){JSONObject t=defs.getJSONObject(it.next());if(!t.optBoolean("deleted")&&name.equals(t.optString("name")))throw new IllegalArgumentException();}
   }
   JSONObject t;
   if(tool.equals("create_tag"))t=defs.getJSONObject(resolve(defs,name,false));
   else{
    t=defs.getJSONObject(a.getString("tag_id"));
    if(t.optBoolean("deleted")||t.getLong("revision")!=a.getLong("expected_revision"))return obj("status","conflict","changed_count",0);
    if(del)t.put("deleted",true);else t.put("name",name);
    t.put("revision",t.getLong("revision")+1);
   }
   ops.put(op,obj("fp",fp));l.textApi.active();cat.save();
   return PaperEditor.copy(t).put("changed_count",1);
  }
 }
}
