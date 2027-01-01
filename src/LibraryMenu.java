package studio.paper.workspace;
import android.content.SharedPreferences;
import java.io.*;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class LibraryMenu {
 final Home h;final File root;
 LibraryMenu(Home home){h=home;root=h.composerRoot();}
 void permission(){
  SharedPreferences p=BookLink.grants(h);
  String previous=p.getString("root","");
  boolean same=root.getAbsolutePath().equals(previous);
  boolean enabled=same&&p.getBoolean("manage",false);
  h.new PaperSheet().setTitle("知识库管理权限")
   .setMessage(enabled?"关闭后，AI 仍可按各库权限访问内容，但不能新建、改名、删除或恢复库。":
   "允许 AI 在当前工作区新建知识库，新库自动授予完全编辑。AI 也可重命名、移入回收站和恢复已授权完全编辑的库。私密库和只读库不受影响。"+(!same&&p.contains("root")?"切换授权工作区会撤销原工作区授权。":""))
   .setPositiveButton(enabled?"关闭管理":"允许管理",(d,i)->{
    if(!root.equals(h.composerRoot()))return;
    synchronized(PaperEditor.class){
     if(!previous.equals(p.getString("root",""))||(same&&enabled!=p.getBoolean("manage",false))){h.msg("授权已变化，请重新选择");return;}
     SharedPreferences.Editor e=p.edit();if(!same)e.clear();
     e.putString("root",root.getAbsolutePath()).putBoolean("manage",!enabled).apply();
     AiConnectionService.resetGrants();
    }
    h.msg(enabled?"已关闭知识库管理":"已允许管理当前工作区的库");
   }).setNegativeButton("取消",null).show();
 }
 void create(){create(null);}
 void create(java.util.function.Consumer<String> after){
  if(!root.equals(h.composerRoot()))return;
  h.input("","新建知识库","输入知识库名称",v->change("create_book",null,v.trim(),after));
 }
 void show(){
  h.popup("管理知识库",new String[]{"重命名","移入回收站","恢复知识库","AI 管理权限"},i->{
   if(i==3)permission();else choose(i+1);
  });
 }
 void choose(int mode){
  h.work.execute(()->{try{
   ArrayList<JSONObject> choices=new ArrayList<>();Set<String> active;
   synchronized(PaperEditor.class){
    Catalog cat=new Catalog(root);
    active=PaperEditor.Document.libraryNames(root);
    for(String s:active)cat.register(s);
    cat.save();
    for(Iterator<String> it=cat.books.keys();it.hasNext();){
     JSONObject b=cat.books.getJSONObject(it.next());
     if(b.optBoolean("deleted")== (mode==3))choices.add(Catalog.summary(b));
    }
   }
   choices.sort(Comparator.comparing(b->b.optString("book")));
   String[] names=new String[choices.size()];Set<String> seen=new HashSet<>();
   for(int k=0;k<names.length;k++){
    JSONObject b=choices.get(k);String n=b.getString("book");
    names[k]=seen.add(n)?n:n+" · "+b.getString("book_id").substring(0,8);
   }
   h.runOnUiThread(()->{
    if(!root.equals(h.composerRoot())||h.isDestroyed())return;
    if(choices.isEmpty()){h.msg(mode==3?"回收站为空":"暂无知识库");return;}
    h.popup(mode==3?"恢复知识库":"选择知识库",names,i->{
     JSONObject b=choices.get(i);String name=b.optString("book");
     if(mode==1)h.input(name,"重命名知识库","输入知识库名称",v->change("rename_book",b,v.trim(),null));
     else if(mode==3&&active.contains(name))restoreAs(b,name+"（恢复）");
     else h.new PaperSheet().setTitle((mode==3?"恢复":"移入回收站")+" · "+name)
      .setMessage("此操作包括库中的所有页面。恢复后保留原有权限。")
      .setPositiveButton("确认",(d,k)->change(mode==3?"restore_book":"delete_book",b,"",null)).setNegativeButton("取消",null).show();
    });
   });
  }catch(Exception e){h.runOnUiThread(()->h.msg("读取知识库失败"));}});
 }
 void restoreAs(JSONObject book,String suggestion){
  h.input(suggestion,"同名库已存在，请另取名称","恢复后的知识库名称",v->{
   if(v.trim().isEmpty()){restoreAs(book,suggestion);return;}
   change("restore_book",book,v.trim(),null);
  });
 }
 void change(String action,JSONObject book,String name,java.util.function.Consumer<String> after){
  if(!root.equals(h.composerRoot())||h.isDestroyed())return;
  h.work.execute(()->{try{
   JSONObject a=obj("book",name,"operation_id",UUID.randomUUID().toString());
   if(book!=null)a.put("book_id",book.getString("book_id")).put("expected_revision",book.getLong("revision"));
   JSONObject result=Catalog.manage(h,root,action,a,true);
   h.runOnUiThread(()->{
    if(!root.equals(h.composerRoot())||h.isDestroyed())return;
    if(!"applied".equals(result.optString("status"))){h.msg("知识库已变化，请重新选择");h.refreshLibraries();return;}
    String target=result.optString("book");
    if(action.equals("create_book")||action.equals("restore_book")||action.equals("rename_book")&&book.optString("book").equals(h.chosenBook))h.chosenBook=target;
    h.refreshLibraries();
    if(after!=null)after.accept(target);else h.msg(action.equals("create_book")?"已创建「"+target+"」":"知识库已更新");
   });
  }catch(IllegalArgumentException e){h.runOnUiThread(()->{
   if(!root.equals(h.composerRoot())||h.isDestroyed())return;
   String reason="duplicate".equals(e.getMessage())?"知识库名称已存在":"请输入 1–64 个有效字符";
   h.input(name,reason,"知识库名称",v->change(action,book,v.trim(),after));
  });}catch(Exception e){h.runOnUiThread(()->h.msg("未能保存知识库，请检查存储空间后重试"));}});
 }
}
