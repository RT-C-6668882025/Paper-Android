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
 void show(){
  h.popup("工作区 · 知识库",new String[]{"新建知识库","重命名","移入回收站","恢复知识库","AI 管理权限"},i->{
   if(i==0)h.input("","新建知识库","输入知识库名称",v->change("create_book",null,v.trim()));
   else if(i==4)permission();
   else choose(i);
  });
 }
 void choose(int mode){
  h.work.execute(()->{try{
   final Map<String,JSONObject> choices=new TreeMap<>();
   synchronized(PaperEditor.class){
    Catalog cat=new Catalog(root);
    for(String s:PaperEditor.Document.libraryNames(root))cat.register(s);
    cat.save();
    for(String s:cat.names(mode==3))choices.put(s,Catalog.summary(cat.find(s)));
   }
   h.runOnUiThread(()->{
    if(!root.equals(h.composerRoot())||h.isDestroyed())return;
    if(choices.isEmpty()){h.msg(mode==3?"回收站为空":"暂无知识库");return;}
    String[] names=choices.keySet().toArray(new String[0]);
    h.popup("选择知识库",names,i->{
     String name=names[i];JSONObject b=choices.get(name);
     if(mode==1)h.input(name,"重命名知识库","输入知识库名称",v->change("rename_book",b,v.trim()));
     else h.new PaperSheet().setTitle((mode==3?"恢复":"移入回收站")+" · "+name)
      .setMessage("此操作包括库中的所有页面。恢复后保留原有权限。")
      .setPositiveButton("确认",(d,k)->change(mode==3?"restore_book":"delete_book",b,"")).setNegativeButton("取消",null).show();
    });
   });
  }catch(Exception e){h.runOnUiThread(()->h.msg("读取知识库失败"));}});
 }
 void change(String action,JSONObject book,String name){
  if(!root.equals(h.composerRoot())||h.isDestroyed())return;
  h.work.execute(()->{try{
   JSONObject a=obj("book",name,"operation_id",UUID.randomUUID().toString());
   if(book!=null)a.put("book_id",book.getString("book_id")).put("expected_revision",book.getLong("revision"));
   JSONObject result=Catalog.manage(h,root,action,a,true);
   h.runOnUiThread(()->{h.refreshLibraries();h.msg(result.optInt("changed_count")==1?"知识库已更新":"库已变更，请重新选择");});
  }catch(Exception e){h.runOnUiThread(()->h.msg("未完成，请检查名称是否重复、已保留或超过 64 字"));}});
 }
}
