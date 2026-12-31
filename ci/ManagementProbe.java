package studio.paper.workspace;
import java.io.*;
import org.json.*;
import java.util.*;
import static studio.paper.workspace.Mcp.obj;
final class ManagementProbe {
 static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
 static JSONObject item(String id,long rev)throws Exception{return obj("document_id",id,"expected_revision",rev);}
 static JSONObject apply(Mcp.Library l,String action,JSONObject... items)throws Exception{
  JSONArray arr=new JSONArray();for(JSONObject e:items)arr.put(e);
  return PageBatch.apply(l,obj("items",arr,"action",action,"operation_id",UUID.randomUUID().toString()));
 }
 static void run(android.content.Context ctx)throws Exception{
  File root=new File(ctx.getCacheDir(),"manage-"+UUID.randomUUID());check(root.mkdirs(),"fixture");
  Mcp.Library l=new Mcp.Library(root,true,ctx.getSharedPreferences("paper_library",0),"测试库");
  String id=l.call("create_document",obj("book",l.scope,"title","父页","content","测试","operation_id","root")).getString("document_id");
  File raw=new File(root,"text.txt");
  java.nio.file.Files.write(raw.toPath(),"导入文字".getBytes("UTF-8"));
  String child=MediaStoreApi.importPage(root,l.scope,"示例.txt",raw,"text/plain");
  check(l.existing(child).markdown().equals("导入文字")&&MediaStoreApi.media(l.existing(child).get()).length()==1,"text and original");
  try{MediaStoreApi.importPage(root,"不存在","示例.txt",raw,"text/plain");throw new AssertionError("wrong book");}catch(IOException expected){}
  l.prefs.edit().putString(l.key(child)+"name","旧别名").commit();
  check(l.displayTitle(l.existing(child).get()).equals("旧别名"),"legacy alias");
  Mcp.Library other=new Mcp.Library(root,true,l.prefs,"副本库");
  JSONObject copied=TreeTools.transfer(l,other,item(child,1).put("action","copy").put("destination",other.scope).put("operation_id","copy-alias"));
  JSONObject copy=other.existing(copied.getString("document_id")).get();
  check("旧别名".equals(copy.getString("title"))&&MediaStoreApi.media(copy).length()==1,"alias and attachment copied");
  TreeTools.page(l,"edit_page",item(child,1).put("action","rename").put("value","新名称").put("operation_id","rename"));
  check(l.displayTitle(l.existing(child).get()).equals("新名称")&&!l.prefs.contains(l.key(child)+"name"),"canonical title");
  l.prefs.edit().putInt(l.key(child)+"order",97).commit();
  TreeTools.page(l,"edit_page",item(child,2).put("action","parent").put("value",id).put("operation_id","move"));
  check(!l.prefs.contains(l.key(child)+"order")&&l.existing(child).get().getInt("sort_order")==0,"new sibling order");
  JSONObject a=item(id,1),b=item(child,3);
  try{
   TreeTools.page(l,"edit_page",item(id,1).put("action","parent").put("value",child).put("operation_id","cycle"));
   throw new AssertionError("cycle accepted");
  }catch(IllegalArgumentException expected){}
  check(apply(l,"trash",a,item(child,2)).getInt("changed_count")==0,"stale child revision");
  check(!l.trashed(id)&&!l.trashed(child),"no partial trash");
  check(apply(l,"trash",a).getInt("changed_count")==0,"orphan prevented");
  check(apply(l,"trash",a,b).getInt("changed_count")==2,"subtree trash");
  String restored="probe-"+UUID.randomUUID();
  l.prefs.edit().putString(l.key(child)+"path","/旧目录").putBoolean(l.key(child)+"star",true).commit();
  JSONObject state=PaperStoreArchive.pageState(l.prefs,root.getName());
  check(PaperStoreArchive.preparePages(l.prefs,restored,new JSONObject(state.toString())).commit(),"restore settings");
  String restoredKey="organize:"+restored+":pdf-"+child+":";
  check(l.prefs.getBoolean(restoredKey+"trash",false)&&l.prefs.getBoolean(restoredKey+"star",false)
    &&"/旧目录".equals(l.prefs.getString(restoredKey+"path","")),"restored page state");
  check(apply(l,"restore",b).getInt("changed_count")==0,"parent required");
  check(l.trashed(id)&&l.trashed(child),"no partial restore");
  check(apply(l,"restore",a,b).getInt("changed_count")==2,"subtree restored");
  Shelf.Entry top=new Shelf.Entry(),leaf=new Shelf.Entry();top.id=id;top.parent="";leaf.id=child;leaf.parent=id;
  List<Shelf.Entry> order=Shelf.ordered(Arrays.asList(leaf,top));
  leaf.tags.add("示例标签");
  List<Shelf.Entry> filtered=Shelf.tree(Arrays.asList(leaf,top),"示例标签",new HashMap<>(),Collections.singleton(id));
  check(filtered.size()==1&&filtered.get(0)==leaf&&leaf.depth==1,"filtered hierarchy");
  check(order.get(0)==top&&order.get(1)==leaf&&leaf.depth==1,"reader tree");
 }
}
