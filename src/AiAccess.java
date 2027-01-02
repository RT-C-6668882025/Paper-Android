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
 static String task(){
  RecognitionRequest r=RecognitionRequest.live();
  if(r==null)return "";
  if(r.answer!=null)return "识别结果待校对 · 已停止共享";
  long left=Math.max(0,(r.until-android.os.SystemClock.elapsedRealtime()+999)/1000);
  return "图片共享中 · 剩余 "+left/60+" 分 "+left%60+" 秒";
 }
}