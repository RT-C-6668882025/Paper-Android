package studio.paper.workspace;
import java.util.*;
import java.io.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class PageHistory{
 static final List<String> tools=Arrays.asList("list_revisions","compare_revision","restore_revision");
 static void schema(Mcp m,JSONArray t)throws Exception{
  t.put(m.tool("list_revisions","Published revisions of this Page within the authorized Book.","book:string","document_id:string"));
  t.put(m.tool("compare_revision","Compare the current Page text against a saved revision.","book:string","document_id:string","revision:integer"));
  t.put(m.tool("restore_revision","Publish old content as a new revision without moving the Page. Requires full edit.","book:string","document_id:string","revision:integer","expected_revision:integer","operation_id:string"));
 }
 static boolean allowed(Mcp.Library l,Catalog cat,JSONObject d)throws Exception{
  return !d.optBoolean("pending_review")&&cat.project(d)&&!l.excluded(d);
 }
 static JSONObject call(Mcp.Library l,String name,JSONObject a)throws Exception{
  synchronized(PaperEditor.class){
   if(l.revoked)throw new SecurityException();
   PaperEditor.Document doc=l.existing(a.getString("document_id"));
   JSONObject now=doc.get();long current=now.getLong("revision");
   Catalog cat=new Catalog(l.root);
   if(name.equals("list_revisions")){
    JSONArray result=new JSONArray();
    for(long r:doc.history()){
     File state=new File(new File(doc.versions,Long.toString(r)),"state.json");
     if(state.isFile()&&allowed(l,cat,PaperEditor.read(state)))result.put(obj("revision",r,"time",state.lastModified()));
    }
    return obj("items",result,"current",current);
   }
   long target=a.getLong("revision");
   if(target<0||target>current)throw new IllegalArgumentException();
   JSONObject old=doc.verifyVersion(target);
   if(!allowed(l,cat,old))throw new SecurityException();
   if(name.equals("compare_revision")){
    String diff=PaperEditor.Document.diff(doc.markdown(),PaperEditor.Document.toMarkdown(old.getJSONArray("blocks")));
    return obj("current",current,"revision",target,"diff",diff);
   }
   if(!name.equals("restore_revision")||!l.writable||l.textApi.approval!=null)throw new SecurityException();
   String op=a.getString("operation_id");if(!op.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException();
   String fingerprint=BookText.digest(op+"|"+target+"|"+a.getLong("expected_revision"));
   if(fingerprint.equals(now.optString("restore_op")))return obj("replayed",true,"changed_count",0,"revision",current);
   if(current!=a.getLong("expected_revision")||doc.draft()!=null||current==target)return obj("status","conflict","changed_count",0);
   for(String key:new String[]{"blocks","source_map","media"}){
    if(old.has(key))now.put(key,old.get(key));else now.remove(key);
   }
   now.put("revision",current+1).put("restore_op",fingerprint);
   doc.stage(now);l.textApi.active();if(l.trashed(doc.id))throw new SecurityException();doc.publishHead(now);
   return obj("revision",current+1,"changed_count",1);
  }
 }
 static void open(PageActions owner,Shelf.Entry page){
  Home h=owner.h;
  h.work.execute(()->{try{
   JSONObject a=obj("document_id",page.id);
   JSONObject list=call(owner.lib,"list_revisions",a);JSONArray items=list.getJSONArray("items");
   ArrayList<String> names=new ArrayList<>();ArrayList<Long> revisions=new ArrayList<>();
   for(int i=0;i<items.length();i++){
    JSONObject item=items.getJSONObject(i);long r=item.getLong("revision");if(r==list.getLong("current"))continue;
    revisions.add(r);names.add("版本 "+r+"  ·  "+android.text.format.DateFormat.format("yyyy-MM-dd HH:mm",item.getLong("time")));
   }
   h.runOnUiThread(()->{
    if(!owner.active())return;
    if(names.isEmpty()){h.msg("暂无更早版本");return;}
    h.popup("选择要对比的版本",names.toArray(new String[0]),i->compare(owner,page,revisions.get(i)));
   });
  }catch(Exception ex){h.runOnUiThread(()->h.msg("无法读取版本历史"));}});
 }
 static void compare(PageActions owner,Shelf.Entry page,long target){
  Home h=owner.h;
  h.work.execute(()->{try{
   JSONObject a=obj("document_id",page.id,"revision",target);
   JSONObject result=call(owner.lib,"compare_revision",a);
   a.put("expected_revision",result.getLong("current")).put("operation_id",UUID.randomUUID().toString());
   h.runOnUiThread(()->{
    if(!owner.active())return;
    android.app.Dialog dialog=new android.app.Dialog(h);dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
    android.widget.LinearLayout panel=h.box(1);panel.setPadding(h.dp(16),h.dp(12),h.dp(16),h.dp(12));panel.setBackground(h.round(h.sheet(),20));
    android.widget.TextView title=h.label("当前版本与版本 "+target,20);title.setTypeface(h.serif());panel.addView(title);
    panel.addView(h.label("− 当前文字　+ 恢复后文字\n恢复将生成新版本，保留当前页面位置与标签。",14));
    android.widget.TextView body=h.label(result.optString("diff","").isEmpty()?"文字相同，其他内容可能有变化":result.optString("diff"),15);
    body.setTextIsSelectable(true);body.setBackground(h.round(h.bg(),12));panel.addView(body);
    android.widget.TextView apply=h.action("恢复为新版本",()->{
     dialog.dismiss();h.work.execute(()->{try{
      JSONObject saved=call(owner.lib,"restore_revision",a);
      h.runOnUiThread(()->{h.msg(saved.optInt("changed_count")==1?"已恢复为新版本":"内容已变化或存在未保存的草稿");h.refreshLibraries();});
     }catch(Exception e){h.runOnUiThread(()->h.msg("恢复未完成，请核对页面"));}});
    });h.primary(apply);panel.addView(apply,-1,-2);panel.addView(h.action("取消",dialog::dismiss));h.showSheet(dialog,panel);
   });
  }catch(Exception e){h.runOnUiThread(()->h.msg("无法对比此版本"));}});
 }
}
