package studio.paper.workspace;
import android.content.*;
import java.util.*;
import java.io.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

/** The device UI and the remote session have independent current workspaces. */
final class Spaces {
 static final List<String> TOOLS=Arrays.asList("list_workspaces","create_workspace","switch_workspace","rename_workspace","delete_workspace","restore_workspace");
 static void add(Mcp m,JSONArray t)throws Exception{
  t.put(m.tool("list_workspaces","Authorized workspaces. Only the mobile user can extend scope."));
  t.put(m.tool("create_workspace","Create an isolated managed workspace. Does not switch.","name:string","operation_id:string"));
  t.put(m.tool("rename_workspace","Rename a managed workspace.","workspace_id:string","name:string","operation_id:string"));
  for(String action:TOOLS)if(!action.equals("rename_workspace")&&!action.equals("create_workspace")&&!action.equals("list_workspaces"))
   t.put(m.tool(action,"Switch remote context only, or trash/restore an inactive managed workspace.","workspace_id:string","operation_id:string"));
 }
 static void toggle(Home h){
  SharedPreferences g=BookLink.grants(h);
  boolean enabled=g.getBoolean("spaces",false);
  new android.app.AlertDialog.Builder(h).setTitle("工作区管理权限")
   .setMessage(enabled?"关闭后，AI 仅保留当前连接所选工作区的原有库授权。":"允许 AI 创建独立工作区，在新工作区管理库（新建库自动完全编辑），切换 MCP 当前工作区，以及重命名和回收由本次授权创建的工作区。不会开放其他本地工作区。")
   .setPositiveButton(enabled?"关闭":"允许",(d,i)->{
    synchronized(PaperEditor.class){
     SharedPreferences.Editor e=g.edit();
     if(!g.contains("root"))e.putString("root",h.composerRoot().getAbsolutePath());
     for(String k:g.getAll().keySet())if(k.startsWith("profile:")||k.startsWith("remote:"))e.remove(k);
     e.putBoolean("spaces",!enabled).putString("initial",new File(g.getString("root",h.composerRoot().getAbsolutePath())).getName()).apply();
     AiConnectionService.resetGrants();
    }
    h.msg(enabled?"已关闭工作区管理":"已允许创建独立工作区");
   }).setNegativeButton("取消",null).show();
 }
 static JSONObject run(Context c,String n,JSONObject a)throws Exception{
  synchronized(PaperEditor.class){
   SharedPreferences g=BookLink.grants(c),ui=c.getSharedPreferences("paper",0);
   boolean enabled=g.getBoolean("spaces",false);
   String current=g.contains("root")?Catalog.authorized(c).getName():"",initial=g.getString("initial","");
   Set<String> ids=new TreeSet<>();
   if(!current.isEmpty())ids.add(current);
   if(enabled){
    ids.add(initial);
    for(String k:g.getAll().keySet())if(k.startsWith("remote:"))ids.add(k.substring(7));
   }
   if(n.equals("list_workspaces")){
    JSONArray out=new JSONArray();for(String id:ids)out.put(obj("workspace_id",id,"name",ui.getString("workspace:"+id,id),"deleted",ui.getBoolean("bin:"+id,false),"active",id.equals(current)));
    return obj("items",out,"management",enabled);
   }
   if(!enabled)throw new SecurityException();
   String op=a.getString("operation_id");if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   String fp=BookText.digest(n+a.toString());
   if(g.contains("spaceop:"+op)){
    if(!fp.equals(g.getString("spaceop:"+op,"")))throw new IllegalArgumentException();
    return obj("replayed",true,"changed_count",0);
   }
   String id=a.optString("workspace_id"),name=a.optString("name");
   SharedPreferences.Editor e=g.edit(),v=ui.edit();
   Set<String> visible=new HashSet<>(ui.getStringSet("restored_workspaces",Collections.emptySet()));
   if(n.equals("create_workspace")){
    Catalog.valid(name);id=UUID.randomUUID().toString();
    if(!new File(new File(c.getFilesDir(),"composer"),id).mkdirs())throw new IOException();
    e.putBoolean("remote:"+id,true);v.putString("workspace:"+id,name);visible.add(id);
   }else{
    if(!ids.contains(id))throw new SecurityException();
    boolean deleted=ui.getBoolean("bin:"+id,false);
    if(n.equals("switch_workspace")){
     if(deleted)throw new SecurityException();
     if(!id.equals(current)){
      JSONObject old=obj("manage",g.getBoolean("manage",false));
      for(String k:g.getAll().keySet())if(k.startsWith("book:")){old.put(k,g.getInt(k,0));e.remove(k);}
      e.putString("profile:"+current,old.toString());
      JSONObject next=new JSONObject(g.getString("profile:"+id,"{}"));
      for(Iterator<String> it=next.keys();it.hasNext();){String k=it.next();if(k.startsWith("book:"))e.putInt(k,next.getInt(k));}
      e.putBoolean("manage",next.optBoolean("manage",!id.equals(initial)));
      e.putString("root",new File(new File(c.getFilesDir(),"composer"),id).getAbsolutePath());
     }
    }else{
     if(!g.getBoolean("remote:"+id,false))throw new SecurityException();
     if(n.equals("rename_workspace")){Catalog.valid(name);v.putString("workspace:"+id,name);}
     else{
      boolean restore=n.equals("restore_workspace");
      if(current.equals(id)||ui.getString("managed_ws","local").equals(id)||restore!=deleted)throw new SecurityException();
      if(restore)visible.add(id);else visible.remove(id);
      v.putBoolean("bin:"+id,!restore);
     }
    }
   }
   if(!v.putStringSet("restored_workspaces",visible).commit())throw new IOException();
   if(!e.putString("spaceop:"+op,fp).commit())throw new IOException();
   AiConnectionService.resetGrants();
   return obj("workspace_id",id,"changed_count",1);
  }
 }
}
