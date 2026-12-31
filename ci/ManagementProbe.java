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
  TreeTools.page(l,"edit_page",item(child,1).put("action","rename").put("value","新名称").put("operation_id","rename"));
  check(l.displayTitle(l.existing(child).get()).equals("新名称")&&!l.prefs.contains(l.key(child)+"name"),"canonical title");
  TreeTools.page(l,"edit_page",item(child,2).put("action","parent").put("value",id).put("operation_id","move"));
  JSONObject a=item(id,1),b=item(child,3);
  try{
   TreeTools.page(l,"edit_page",item(id,1).put("action","parent").put("value",child).put("operation_id","cycle"));
   throw new AssertionError("cycle accepted");
  }catch(IllegalArgumentException expected){}
  check(apply(l,"trash",a,item(child,2)).getInt("changed_count")==0,"stale child revision");
  check(!l.trashed(id)&&!l.trashed(child),"no partial trash");
  check(apply(l,"trash",a).getInt("changed_count")==0,"orphan prevented");
  check(apply(l,"trash",a,b).getInt("changed_count")==2,"subtree trash");
  check(apply(l,"restore",b).getInt("changed_count")==0,"parent required");
  check(l.trashed(id)&&l.trashed(child),"no partial restore");
  check(apply(l,"restore",a,b).getInt("changed_count")==2,"subtree restored");
  Shelf.Entry top=new Shelf.Entry(),leaf=new Shelf.Entry();top.id=id;top.parent="";leaf.id=child;leaf.parent=id;
  List<Shelf.Entry> order=Shelf.ordered(Arrays.asList(leaf,top));
  check(order.get(0)==top&&order.get(1)==leaf&&leaf.depth==1,"reader tree");
 }
}
