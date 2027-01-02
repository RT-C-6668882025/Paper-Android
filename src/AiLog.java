package studio.paper.workspace;
import android.content.*;
import android.widget.*;
import android.app.Dialog;
import java.io.File;
import java.util.*;
import org.json.*;
final class AiLog {
 static volatile String active="";
 static volatile String phase="";
 static String label(String tool){
  switch(tool){
   case "read_recognition_image":return "读取共享图片";
   case "submit_recognition":return "提交识别结果";
   case "list_books":return "查看知识库";
   case "list_documents":return "查看页面列表";
   case "read_text":case "read_blocks":return "读取页面";
   case "edit_page":case "edit_blocks":case "update_block":case "append_text":return "编辑页面";
   case "create_document":return "创建页面";
   case "paper_info":return "查看连接信息";
   case "search":return "搜索资料";
   default:return tool.matches("[a-z_]{1,45}")?tool:"AI 操作";
  }
 }
 static SharedPreferences log(Context c){return c.getSharedPreferences("paper_ai_activity",0);}
 static synchronized void record(Context c,JSONObject row,String state){
  try{
   JSONArray old=new JSONArray(log(c).getString("entries","[]")),out=new JSONArray();
   JSONObject a=row.optJSONObject("arguments");String tool=row.optString("name");
   String doc=a==null?"":a.optString("document_id","");
   if(!doc.matches("[a-zA-Z0-9_-]{1,80}"))doc="";
   String book=a==null?"":a.optString("book","");
   if(!BookLink.grants(c).contains("book:"+book))book="";
   out.put(new JSONObject().put("time",System.currentTimeMillis()).put("action",label(tool)).put("state",state)
    .put("book",book).put("doc",doc).put("ws",new File(BookLink.grants(c).getString("root","")).getName()));
   for(int i=0;i<Math.min(99,old.length());i++)out.put(old.get(i));
   log(c).edit().putString("entries",out.toString()).apply();
  }catch(Exception ignored){}
 }
 static void show(Home h){
  Dialog dialog=new Dialog(h);LinearLayout body=h.box(1);body.setPadding(h.dp(16),h.dp(14),h.dp(16),h.dp(14));body.setBackground(h.round(h.sheet(),20));
  body.addView(h.label("AI 操作记录",21));body.addView(h.label("仅本机 · 最近 100 条",13));
  LinearLayout rows=h.box(1);body.addView(rows,-1,-2);
  body.addView(h.action("关闭",dialog::dismiss));
  dialog.setOnShowListener(d->rows.post(new Runnable(){
   String previous=null;
   public void run(){
    if(!dialog.isShowing())return;
    String data=log(h).getString("entries","[]"),live=active;
    String key=data+live+phase+AiConnectionService.awaiting;
    if(!key.equals(previous)){
     previous=key;rows.removeAllViews();
     if(!live.isEmpty())rows.addView(h.label(live+" · "+(AiConnectionService.awaiting?"等待确认":phase),15));
     try{
      JSONArray items=new JSONArray(data);
      if(items.length()==0&&live.isEmpty())rows.addView(h.label("暂无操作记录",15));
      for(int i=0;i<items.length();i++){
       JSONObject item=items.getJSONObject(i);
       String time=android.text.format.DateFormat.format("MM-dd HH:mm",item.getLong("time")).toString();
       String title=time+"  "+item.getString("action")+" · "+item.getString("state");
       rows.addView(h.action(title,()->detail(h,item,title)), -1,-2);
      }
     }catch(Exception ignored){}
    }
    rows.postDelayed(this,1000);
   }
  }));
  h.showSheet(dialog,body);
 }
 static void detail(Home h,JSONObject item,String title){
  String id=item.optString("doc"),book=item.optString("book");
  Home.PaperSheet sheet=h.new PaperSheet();
  sheet.setTitle(item.optString("action")).setMessage(title+(book.isEmpty()?"":"\n知识库 · "+book)+(id.isEmpty()?"":"\n页面 ID · "+id)).setNegativeButton("关闭",null);
  if(!id.isEmpty()&&h.composerRoot().getName().equals(item.optString("ws")))sheet.setPositiveButton("打开页面查看版本历史",(d,i)->{
   try{
    if(!h.composerRoot().getName().equals(item.optString("ws")))throw new IllegalStateException();
    PaperEditor.Document doc=PaperEditor.Document.existing(h.composerRoot(),id);
    PaperEditor.openDocument(h,doc,h::refreshLibraries,h::exportComposer,h::showComposerSources);
   }catch(Exception e){h.msg("当前工作区找不到该页面");}
  });
  sheet.show();
 }
}
