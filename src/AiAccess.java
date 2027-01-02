package studio.paper.workspace;

import java.io.File;
import android.content.SharedPreferences;

final class AiAccess {
 static String mode(SharedPreferences p,File root,String name){
  if(!root.getAbsolutePath().equals(p.getString("root","")))return "私密";
  int m=p.getInt("book:"+name,0);
  return m>=0&&m<BookLink.MODES.length?BookLink.MODES[m]:"私密";
 }
 static String summary(SharedPreferences p,File root,String name){
  String path=p.getString("root","");
  if(!path.isEmpty()&&!root.getAbsolutePath().equals(path))return "授权在其他工作区";
  if(name!=null)return name+" · "+mode(p,root,name);
  int count=0;
  for(String k:p.getAll().keySet())if(k.startsWith("book:")&&p.getInt(k,0)>0)count++;
  boolean admin=p.getBoolean("spaces",false)||p.getBoolean("manage",false);
  return (admin?"有管理权限 · ":"")+(count==0?"未授权知识库":count+" 项库授权");
 }
 static java.util.TreeMap<String,String> snapshot(File dir)throws Exception{
  synchronized(PaperEditor.class){
   java.util.TreeMap<String,String> ids=new java.util.TreeMap<>();
   for(String name:PaperEditor.Document.libraryNames(dir))ids.put(name,Catalog.requireActive(dir,name));
   return ids;
  }
 }
 static void grantAll(Home h){
  File dir=h.composerRoot();SharedPreferences p=BookLink.grants(h);
  java.util.Map<String,?> before=p.getAll();
  h.work.execute(()->{try{
   java.util.TreeMap<String,String> ids=snapshot(dir);
   h.runOnUiThread(()->{
    if(h.isDestroyed()||!dir.equals(h.composerRoot()))return;
    String previous=p.getString("root","");
    String warning=!previous.isEmpty()&&!previous.equals(dir.getAbsolutePath())?"原工作区授权将被撤销。":"";
    h.new PaperSheet().setTitle("一键全局授权").setMessage(warning+"允许 AI 管理工作区和知识库，完全编辑当前工作区现有的 "+ids.size()+" 个知识库（含私密库）。可改名、移入回收站和恢复。以后手动新建的库仍默认私密，AI 新建库沿用原规则。授权后可逐项修改。")
     .setNegativeButton("取消",null).setPositiveButton("确认授权",(d,i)->{
      if(!dir.equals(h.composerRoot())||!BookLink.keys(h).hasToken())return;
      h.work.execute(()->{try{
       synchronized(PaperEditor.class){
        if(!before.equals(p.getAll())||!dir.equals(h.composerRoot())||!ids.equals(snapshot(dir))||!BookLink.keys(h).hasToken())throw new IllegalStateException();
        SharedPreferences.Editor e=p.edit();
        if(!previous.equals(dir.getAbsolutePath()))e.clear();
        if(!previous.equals(dir.getAbsolutePath())||!p.getBoolean("spaces",false))e.putString("initial",dir.getName());
        for(String name:ids.keySet())e.putInt("book:"+name,3);
        e.putString("root",dir.getAbsolutePath()).putBoolean("spaces",true).putBoolean("manage",true).putString("upload_epoch",java.util.UUID.randomUUID().toString()).apply();
        AiConnectionService.resetGrants();
       }
       h.runOnUiThread(()->{h.updateAi();h.msg("已授权 "+ids.size()+" 个知识库");});
      }catch(Exception changed){h.runOnUiThread(()->h.msg("授权或知识库已变化，请重新确认"));}});
     }).show();
   });
  }catch(Exception ex){h.runOnUiThread(()->h.msg("未能核对全部知识库，未授权"));}});
 }
 static String task(){
  RecognitionRequest r=RecognitionRequest.live();
  if(r==null)return "";
  if(r.answer!=null)return "识别结果待校对 · 已停止共享";
  long left=Math.max(0,(r.until-android.os.SystemClock.elapsedRealtime()+999)/1000);
  return "图片共享中 · 剩余 "+left/60+" 分 "+left%60+" 秒";
 }
}