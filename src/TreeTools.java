package studio.paper.workspace;
import android.content.*;
import java.util.*;
import java.io.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class TreeTools {
 static final List<String> BOOK=Arrays.asList("create_book","rename_book","delete_book","restore_book");
 static final List<String> PAGE=Arrays.asList("read_pdf_page","edit_page","edit_blocks","set_page_tags","list_page_trash","restore_page");
 static void add(JSONArray list)throws Exception{
  Mcp m=new Mcp(new Mcp.Library(new File("."),false));
  Spaces.add(m,list);BookTags.schema(m,list);PageBatch.schema(m,list);PageHistory.schema(m,list);MediaStoreApi.schema(m,list);
  list.put(m.tool("paper_info","Paper capabilities and authorized workspace. Only this workspace is accessible."));
  list.put(m.tool("list_book_trash","Recoverable authorized Books in the current workspace."));
  list.put(m.tool("create_book","Create Book only with explicit workspace management grant.","workspace_id:string","book:string","operation_id:string"));
  for(String n:BOOK.subList(1,4)){
   JSONObject tool=m.tool(n,n.equals("delete_book")?"Move entire Book to trash, including Pages.":"Use Book ID and current revision.","workspace_id:string","book_id:string","expected_revision:integer","operation_id:string");
   if(n.equals("rename_book")||n.equals("restore_book")){
    JSONObject schema=tool.getJSONObject("inputSchema");
    schema.getJSONObject("properties").put("book",obj("type","string","description","New name"));
    if(n.equals("rename_book"))schema.getJSONArray("required").put("book");
   }
   list.put(tool);
  }
  list.put(m.tool("list_page_trash","List deleted Pages of this Book.","book:string"));
  list.put(m.tool("read_pdf_page","One-based physical PDF page, extracted text only. No OCR.","book:string","document_id:string","page:integer"));
  String[] base={"book:string","document_id:string","expected_revision:integer","operation_id:string"};
  list.put(m.tool("restore_page","Restore a Page from trash.",base));
  list.put(m.tool("transfer_page","Copy a Page or move a leaf Page to another fully editable Book in this workspace. action=copy or move. Result becomes a root Page.","book:string","destination:string","document_id:string","expected_revision:integer","operation_id:string","action:string"));
  list.put(m.tool("edit_page","action: rename, parent (value=parent document_id or empty for root), order (integer string), trash (leaf only).","book:string","document_id:string","expected_revision:integer","operation_id:string","action:string","value:string"));
  list.put(m.tool("set_page_tags","Replace Page tags with comma-separated names. Empty clears tags.","book:string","document_id:string","expected_revision:integer","operation_id:string","tags:string"));
  list.put(m.tool("edit_blocks","action: insert, move or delete. Zero-based final index. Empty block_id for insert. Text is one line. Use read_blocks first.","book:string","document_id:string","expected_revision:integer","operation_id:string","action:string","block_id:string","index:integer","text:string"));
 }
 static JSONObject list(Context c,BookLink link,boolean deleted)throws Exception{
  synchronized(PaperEditor.class){
   SharedPreferences p=BookLink.grants(c);
   JSONArray out=new JSONArray();
   if(!p.contains("root"))return obj("items",out);
   Catalog cat=new Catalog(Catalog.authorized(c));int initial=cat.books.length();
   if(deleted){
    for(Iterator<String> it=cat.books.keys();it.hasNext();){
     JSONObject b=cat.books.getJSONObject(it.next());if(!b.optBoolean("deleted"))continue;
     int mode=Catalog.mode(p,b);if(mode<1||mode>3)continue;
     out.put(Catalog.summary(b).put("permission",mode==3?"edit":mode==2?"ask":"read"));
    }
    return obj("workspace_id",cat.workspace,"items",out);
   }
   for(String k:new TreeSet<>(p.getAll().keySet()))if(k.startsWith("book:")){
    String name=k.substring(5);int mode=p.getInt(k,0);if(mode<1||mode>3)continue;
    JSONObject b=cat.register(name);
    if(!name.equals(b.getString("book"))||deleted!=b.optBoolean("deleted"))continue;
    out.put(Catalog.summary(b).put("permission",mode==3?"edit":mode==2?"ask":"read"));
   }
   if(initial!=cat.books.length())cat.save();
   return obj("workspace_id",cat.workspace,"items",out);
  }
 }
 static int appendOrder(Mcp.Library lib,String parent,String skip)throws Exception{
  JSONArray docs=PaperEditor.Document.list(lib.root);int next=0;
  for(int i=0;i<docs.length();i++){
   JSONObject row=docs.getJSONObject(i);String id=row.getString("document_id");
   if(id.equals(skip)||lib.excluded(row)||lib.trashed(id)||!parent.equals(row.optString("parent_id")))continue;
   int order=row.optInt("sort_order");
   if(lib.prefs!=null)order=lib.prefs.getInt(lib.key(id)+"order",order);
   if(order==Integer.MAX_VALUE)throw new IllegalArgumentException("Reorder siblings first");
   next=Math.max(next,order+1);
  }
  return next;
 }
 static JSONObject transfer(Mcp.Library source,Mcp.Library dest,JSONObject a)throws Exception{
  if(!source.root.equals(dest.root)||source.textApi.approval!=null||dest.textApi.approval!=null)throw new SecurityException();
  synchronized(PaperEditor.class){
   source.textApi.active();dest.textApi.active();
   String action=a.getString("action"),op=a.getString("operation_id");
   if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   PaperEditor.Document doc=source.existing(a.getString("document_id"));
   JSONObject d=doc.get();long rev=d.getLong("revision");
   if(rev!=a.getLong("expected_revision")||doc.draft()!=null)return obj("status","conflict","changed_count",0);
   String hash=BookText.digest(a.toString());
   if(action.equals("move")){
    JSONArray docs=PaperEditor.Document.list(source.root);
    for(int i=0;i<docs.length();i++)if(doc.id.equals(docs.getJSONObject(i).optString("parent_id")))throw new IllegalArgumentException();
    rev++;
   }else if(action.equals("copy")){
    String id="copy-"+BookText.digest(op);
    File f=new File(source.root,id);
    if(new File(f,"head.json").exists()||new File(f,"head.json.bak").exists()){
     if(!hash.equals(dest.existing(id).get().optString("copy_op")))throw new SecurityException();
     return obj("document_id",id,"changed_count",0,"replayed",true);
    }
    PaperEditor.Document copy=PaperEditor.Document.unpublished(source.root,id);
    File[] files=doc.assets.listFiles();
    if(files!=null)for(File file:files)if(file.isFile()&&(file.getName().matches("[a-zA-Z0-9_-]+[.]png")||file.getName().matches("m-[a-f0-9]{64}[.]bin")))
     java.nio.file.Files.copy(file.toPath(),new File(copy.assets,file.getName()).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    doc=copy;rev=1;
    d.put("title",source.displayTitle(d)).put("document_id",id).put("copy_op",hash);
    for(String key:new String[]{"media_receipts","receipts","tree_op","upload","create_hash","created_title","count"})d.remove(key);
   }else throw new IllegalArgumentException();
   if(!source.scope.equals(dest.scope)&&d.has("tags")){
    List<String> names=new ArrayList<>();JSONArray tags=d.getJSONArray("tags");for(int i=0;i<tags.length();i++)names.add(tags.getString(i));
    BookTags.bind(dest,d,names);
   }
   d.put("sort_order",appendOrder(dest,"",doc.id));
   Catalog destinationCatalog=new Catalog(dest.root);
   JSONObject targetBook=destinationCatalog.find(dest.scope);
   if(targetBook==null){targetBook=destinationCatalog.register(dest.scope);destinationCatalog.save();}
   if(targetBook.optBoolean("deleted")||!dest.scope.equals(targetBook.getString("book")))throw new SecurityException();
   d.put("book_id",targetBook.getString("book_id"));d.put("library_name",dest.scope).put("revision",rev).put("parent_id","");
   doc.stage(d);source.textApi.active();dest.textApi.active();doc.publishHead(d);
   if(dest.prefs!=null)dest.prefs.edit().remove(dest.key(doc.id)+"order").apply();
   return obj("document_id",doc.id,"revision",rev,"book",dest.scope,"changed_count",1);
  }
 }
 static JSONObject page(Mcp.Library l,String n,JSONObject a)throws Exception{
  if(n.equals("list_page_trash")){
   if(l.revoked||!l.writable||l.textApi.approval!=null)throw new SecurityException();
   JSONArray docs=PaperEditor.Document.list(l.root),items=new JSONArray();
   for(int i=0;i<docs.length();i++){
    JSONObject d=docs.getJSONObject(i);String id=d.getString("document_id");
    if(!l.excluded(d)&&l.trashed(id))items.put(obj("document_id",id,"title",l.displayTitle(d),"revision",d.getLong("revision")));
   }
   return obj("items",items);
  }
  String id=a.getString("document_id");
  if(n.equals("read_pdf_page")){
   int page=a.getInt("page");
   try(com.tom_roush.pdfbox.pdmodel.PDDocument pdf=com.tom_roush.pdfbox.pdmodel.PDDocument.load(l.existing(id).currentPdf())){
    if(page<1||page>pdf.getNumberOfPages())throw new IllegalArgumentException();
    com.tom_roush.pdfbox.text.PDFTextStripper stripper=new com.tom_roush.pdfbox.text.PDFTextStripper();
    stripper.setStartPage(page);stripper.setEndPage(page);
    return obj("page",page,"page_count",pdf.getNumberOfPages(),"text",stripper.getText(pdf));
   }
  }
  if(l.revoked||!l.writable||l.textApi.approval!=null)throw new SecurityException();
  synchronized(PaperEditor.class){
   boolean restore=n.equals("restore_page");
   PaperEditor.Document doc=PaperEditor.Document.existing(l.root,id);
   JSONObject d=doc.get();long rev=d.getLong("revision");
   if(l.revoked||l.excluded(d))throw new SecurityException();
   String op=a.getString("operation_id");if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   String hash=BookText.digest(n+a.toString());
   if(hash.equals(d.optString("tree_op")))return obj("replayed",true,"changed_count",0,"revision",rev);
   if(l.trashed(id)!=restore||a.getLong("expected_revision")!=rev||doc.draft()!=null)return obj("status","conflict","changed_count",0);
   String action=a.optString("action"),value=a.optString("value");
   if(restore||n.equals("edit_page")&&action.equals("trash")){
    if(l.prefs==null)throw new SecurityException();
    if(!restore){
     JSONArray docs=PaperEditor.Document.list(l.root);
     for(int i=0;i<docs.length();i++)if(id.equals(docs.getJSONObject(i).optString("parent_id"))&&!l.trashed(docs.getJSONObject(i).getString("document_id")))throw new IllegalArgumentException();
    }else if(!d.optString("parent_id").isEmpty())l.existing(d.getString("parent_id"));
    String key=l.key(id);
    if(hash.equals(l.prefs.getString(key+"lastTrash","")))return obj("changed_count",0,"replayed",true);
    if(!l.prefs.edit().putBoolean(key+"trash",!restore).putString(key+"lastTrash",hash).commit())throw new IOException();
    return obj("document_id",id,"revision",rev,"changed_count",1);
   }
   boolean moved=false;
   if(n.equals("edit_page")){
    if(action.equals("rename")){Catalog.valid(value);d.put("title",value);}
    else if(action.equals("order"))d.put("sort_order",Integer.parseInt(value));
    else if(action.equals("parent")){
     Set<String> seen=new HashSet<>();seen.add(id);
     for(String parent=value;!parent.isEmpty();parent=l.existing(parent).get().optString("parent_id"))
      if(!seen.add(parent))throw new IllegalArgumentException();
     moved=!value.equals(d.optString("parent_id"));
     if(moved)d.put("sort_order",appendOrder(l,value,id));
     d.put("parent_id",value);
    }else throw new IllegalArgumentException();
   }else if(n.equals("set_page_tags")){
    Set<String> tags=new LinkedHashSet<>();
    for(String tag:a.getString("tags").split(","))if(!tag.trim().isEmpty()){Catalog.valid(tag.trim());tags.add(tag.trim());}
    if(tags.size()>64)throw new IllegalArgumentException();
    BookTags.bind(l,d,tags);
   }else if(n.equals("edit_blocks")){
    JSONArray blocks=d.getJSONArray("blocks");JSONObject target=null;
    if(action.equals("insert")){
     String line=a.getString("text");
     if(line.length()>4096||line.contains("\n")||line.contains("\r")||blocks.length()>=10000)throw new IllegalArgumentException();
     target=PaperEditor.Document.block(line);
    }else{
     if(!action.equals("delete")&&!action.equals("move"))throw new IllegalArgumentException();
     for(int i=0;i<blocks.length();i++)if(blocks.getJSONObject(i).getString("block_id").equals(a.getString("block_id"))){target=blocks.getJSONObject(i);blocks.remove(i);break;}
     if(target==null||action.equals("delete")&&blocks.length()==0)throw new IllegalArgumentException();
    }
    if(!action.equals("delete")){
     int pos=a.getInt("index");if(pos<0||pos>blocks.length())throw new IllegalArgumentException();
     JSONArray next=new JSONArray();
     for(int i=0;i<=blocks.length();i++){if(i==pos)next.put(target);if(i<blocks.length())next.put(blocks.get(i));}
     d.put("blocks",next);
    }
   }else throw new SecurityException();
   d.put("revision",rev+1).put("tree_op",hash);
   doc.stage(d);l.textApi.active();doc.publishHead(d);
   if(n.equals("edit_page")&&(moved||action.equals("order"))&&l.prefs!=null)l.prefs.edit().remove(l.key(id)+"order").apply();
   if(n.equals("edit_page")&&action.equals("rename")&&l.prefs!=null)l.prefs.edit().remove(l.key(id)+"name").apply();
   return obj("document_id",id,"revision",rev+1,"changed_count",1);
  }
 }
}
