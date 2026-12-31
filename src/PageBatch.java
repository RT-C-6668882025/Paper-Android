package studio.paper.workspace;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class PageBatch {
 static void schema(Mcp m,JSONArray tools)throws Exception{
  JSONObject t=m.tool("manage_pages","action order: all visible siblings in desired order. trash: include children. restore: include deleted parents. Each item needs document_id and expected_revision. Up to 500.","book:string","action:string","items:array","operation_id:string");
  t.getJSONObject("inputSchema").getJSONObject("properties").getJSONObject("items").put("items",obj("type","object","properties",obj("document_id",obj("type","string"),"expected_revision",obj("type","integer")),"required",new JSONArray().put("document_id").put("expected_revision"),"additionalProperties",false));
  tools.put(t);
 }
 static JSONObject apply(Mcp.Library l,JSONObject a)throws Exception{
  synchronized(PaperEditor.class){
   if(l.revoked||!l.writable||l.textApi.approval!=null||l.prefs==null)throw new SecurityException();
   JSONArray items=a.getJSONArray("items");String op=a.getString("operation_id"),action=a.getString("action");
   boolean order=action.equals("order"),restore=action.equals("restore");
   if(!order&&!restore&&!action.equals("trash")||!op.matches("[A-Za-z0-9_-]{1,100}")||items.length()<1||items.length()>500)throw new IllegalArgumentException();
   String receipt="pagebatch:"+BookText.digest(l.root.getName()+"|"+l.scope+"|"+op);
   String hash=BookText.digest(action+items.toString());
   if(l.prefs.contains(receipt)){
    if(!hash.equals(l.prefs.getString(receipt,"")))throw new IllegalArgumentException();
    return obj("replayed",true,"changed_count",0);
   }
   JSONObject conflict=obj("status","conflict","changed_count",0);
   Map<String,JSONObject> docs=new HashMap<>();JSONArray all=PaperEditor.Document.list(l.root);
   for(int i=0;i<all.length();i++){JSONObject d=all.getJSONObject(i);if(!l.excluded(d))docs.put(d.getString("document_id"),d);}
   Set<String> ids=new LinkedHashSet<>();String parent=null;
   for(int i=0;i<items.length();i++){
    JSONObject item=items.getJSONObject(i);String id=item.getString("document_id");JSONObject d=docs.get(id);
    if(d==null||!ids.add(id))throw new SecurityException();
    if(l.trashed(id)!=restore||d.getLong("revision")!=item.getLong("expected_revision"))return conflict;
    if(order){
     String p=d.optString("parent_id");if(parent==null)parent=p;if(!parent.equals(p))throw new IllegalArgumentException();
     if(item.has("expected_order")&&item.getInt("expected_order")!=l.prefs.getInt(l.key(id)+"order",d.optInt("sort_order")))return conflict;
    }
    if(!order&&!restore&&PaperEditor.Document.existing(l.root,id).draft()!=null)return conflict;
   }
   for(Map.Entry<String,JSONObject> e:docs.entrySet()){
    String id=e.getKey(),p=e.getValue().optString("parent_id");
    if(order&&parent.equals(p)&&!l.trashed(id)&&!ids.contains(id))return conflict;
    if(!order&&!restore&&ids.contains(p)&&!ids.contains(id)&&!l.trashed(id))return conflict;
    if(restore&&ids.contains(id)&&!p.isEmpty()&&(!docs.containsKey(p)||l.trashed(p)&&!ids.contains(p)))return conflict;
   }
   android.content.SharedPreferences.Editor edit=l.prefs.edit();int rank=0;
   for(String id:ids){
    if(order)edit.putInt(l.key(id)+"order",rank++);
    else edit.putBoolean(l.key(id)+"trash",!restore);
   }
   l.textApi.active();
   if(!edit.putString(receipt,hash).commit())throw new java.io.IOException();
   return obj("status","applied","changed_count",ids.size());
  }
 }
}
