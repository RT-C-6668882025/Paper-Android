package studio.paper.workspace;
import org.json.*;
import java.util.*;
import java.io.File;
import static studio.paper.workspace.Mcp.obj;

final class PageActions {
 final Shelf shelf;
 final Home h;
 final Mcp.Library lib;
 PageActions(Shelf s,String book){
  shelf=s;h=s.h;lib=new Mcp.Library(h.composerRoot(s.workspace),true,s.meta,book);
 }
 boolean active(){return !h.isDestroyed()&&h.activeShelf==shelf&&shelf.workspace.equals(h.intake.workspace());}
 void submit(String op,Shelf.Entry page,JSONObject tag,String value){
  if(!active())return;
  h.work.execute(()->{try{
   JSONObject a=obj("operation_id",UUID.randomUUID().toString(),"book",lib.scope,"name",value);
   if(tag!=null)a.put("tag_id",tag.getString("tag_id")).put("expected_revision",tag.getLong("revision"));
   JSONObject result;
   if(page==null)result=BookTags.run(lib,op,a);
   else{
    a.put("document_id",page.id).put("expected_revision",page.revision).put("tags",value).put("action","parent").put("value",value);
    result=TreeTools.page(lib,op,a);
   }
   h.runOnUiThread(()->{if(active()){
    if(result.optInt("changed_count")==0)h.msg("内容已更新或有未保存草稿，请核对后重试");
    else if(op.equals("edit_page"))h.foldedPages.remove(value);
    h.refreshLibraries();
   }});
  }catch(Exception error){h.runOnUiThread(()->{if(active())h.msg("操作未完成，请检查标签名称、页面层级或草稿");});}});
 }
 void organize(){
  h.popup(lib.scope,new String[]{"整理顶层页面","页面回收站","管理文档"},i->{
   if(i==2)shelf.manage(lib.scope);else new PageOrganizer(this,"",i==1).open();
  });
 }
 void page(Shelf.Entry e){
  h.popup(e.name,new String[]{"编辑标签","移动到父页面","管理本库标签","整理同级页面","版本对比与恢复","页面回收站","附件"},i->{
   if(i==0)h.input(String.join(", ",e.tags),"页面标签","多个标签用逗号分隔",v->submit("set_page_tags",e,null,v.replace('，',',')));
   else if(i==2)tags();
   else if(i==3)new PageOrganizer(this,e.parent,false).open();
   else if(i==4)PageHistory.open(this,e);
   else if(i==5)new PageOrganizer(this,"",true).open();
   else if(i==6){try{MediaPanel.open(h,lib.existing(e.id));}catch(Exception ex){h.msg("页面不可用");}}
   else{
    List<String> names=new ArrayList<>(),ids=new ArrayList<>();names.add("移到知识库顶层");ids.add("");
    for(Shelf.Entry item:shelf.books.get(e.book)){
     Shelf.Entry p=item;Set<String> seen=new HashSet<>();
     while(p!=null&&p!=e&&seen.add(p.id))p=shelf.byId.get(p.parent);
     if(p==null){names.add(shelf.path(item));ids.add(item.id);}
    }
    h.popup("移动到",names.toArray(new String[0]),n->submit("edit_page",e,null,ids.get(n)));
   }
  });
 }
 void tags(){
  h.work.execute(()->{try{
   JSONArray items=BookTags.run(lib,"list_tags",obj()).getJSONArray("items");
   List<String> names=new ArrayList<>();names.add("＋ 新建标签");names.add("显示全部页面");
   for(int j=0;j<items.length();j++){JSONObject t=items.getJSONObject(j);names.add(t.getString("name")+"  ·  "+t.getInt("page_count"));}
   h.runOnUiThread(()->{if(active())h.popup(lib.scope+" · 标签",names.toArray(new String[0]),i->{
    if(i==0){h.input("","新建标签","标签名称",v->submit("create_tag",null,null,v.trim()));return;}
    if(i==1){shelf.filter=null;shelf.draw(true);return;}
    JSONObject tag=items.optJSONObject(i-2);String name=tag.optString("name");
    h.popup(name,new String[]{"筛选页面","重命名","删除标签"},k->{
     if(k==0){shelf.filter=name;shelf.draw(true);}
     if(k==1)h.input(name,"重命名标签","标签名称",v->submit("rename_tag",null,tag,v.trim()));
     if(k==2)h.popup("删除「"+name+"」？页面会保留",new String[]{"确认删除标签"},j->submit("delete_tag",null,tag,""));
    });
   });});
  }catch(Exception ex){h.runOnUiThread(()->{if(active())h.msg("暂时无法读取本库标签");});}});
 }
}
