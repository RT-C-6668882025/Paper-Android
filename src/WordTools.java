package studio.paper.workspace;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;
import com.google.mlkit.nl.translate.*;

final class WordTools {
 static String token="",tokenUrl="";
 static void settings(Home h){
  LinearLayout box=h.box(1);box.setPadding(h.dp(18),0,h.dp(18),0);
  EditText url=new EditText(h),key=new EditText(h);
  for(EditText t:new EditText[]{url,key}){t.setTextColor(h.ink());t.setHintTextColor(h.gray());t.setTypeface(h.sans());}
  url.setHint("https://…/translate");url.setSingleLine();url.setText(h.prefs.getString("translationURL",""));
  key.setHint("API Key（可选，仅本次运行）");key.setInputType(129);key.setSaveEnabled(false);
  box.addView(h.label("默认 Google 端侧翻译。自定义服务使用 LibreTranslate 格式，只向该地址发送选中文字。",14));box.addView(url);box.addView(key);
  h.new PaperSheet().setTitle("中英互译").setView(box).setNegativeButton("取消",null)
   .setNeutralButton("Google 离线",(d,w)->{token=tokenUrl="";h.prefs.edit().remove("translationURL").apply();})
   .setPositiveButton("使用外部 API",(d,w)->{
    try{
     String endpoint=url.getText().toString().trim();URL u=new URL(endpoint);
     if(!"https".equals(u.getProtocol())||u.getHost().isEmpty()||u.getUserInfo()!=null||u.getQuery()!=null||u.getRef()!=null)throw new IOException();
     tokenUrl=endpoint;token=key.getText().toString().trim();h.prefs.edit().putString("translationURL",endpoint).apply();
    }catch(Exception e){h.msg("请使用不含账号和查询参数的 HTTPS 接口地址");}
   }).show();
 }
 static String request(String endpoint,String secret,String text,String src,String dst)throws Exception{
  HttpsURLConnection c=(HttpsURLConnection)new URL(endpoint).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(20000);c.setDoOutput(true);
   c.setRequestMethod("POST");c.setRequestProperty("Content-Type","application/json; charset=utf-8");
   JSONObject j=new JSONObject().put("q",text).put("source",src).put("target",dst).put("format","text");
   if(!secret.isEmpty())j.put("api_key",secret);
   try(OutputStream out=c.getOutputStream()){out.write(j.toString().getBytes("UTF-8"));}
   if(c.getResponseCode()!=200)throw new IOException();
   try(InputStream in=c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
    byte[] buf=new byte[4096];int n;
    while((n=in.read(buf))!=-1){if(data.size()+n>262144)throw new IOException();data.write(buf,0,n);}
    return new JSONObject(data.toString("UTF-8")).getString("translatedText");
   }
  }finally{c.disconnect();}
 }
 static void translate(Home h,String text){
  if(text.trim().isEmpty()||text.length()>5000){h.msg("请选取 1 至 5000 个字符");return;}
  boolean zh=text.codePoints().anyMatch(c->c>=0x3400&&c<=0x9fff);
  String src=zh?"zh":"en",dst=zh?"en":"zh",endpoint=h.prefs.getString("translationURL","");
  TextView result=h.label(endpoint.isEmpty()?"正在准备 Google 翻译，首次使用需要联网下载语言包…":"正在翻译…",17);
  result.setTextIsSelectable(true);
  Home.PaperSheet sheet=h.new PaperSheet().setTitle(zh?"中文 → 英文":"英文 → 中文").setView(result).setPositiveButton("关闭",null).setNeutralButton("翻译设置",(d,w)->settings(h));
  if(!endpoint.isEmpty()){
   String secret=endpoint.equals(tokenUrl)?token:"";
   h.new PaperSheet().setTitle("发送选区到外部服务？").setMessage(endpoint+"\n\n"+text).setNegativeButton("取消",null).setPositiveButton("发送",(d,w)->{
    Dialog dialog=sheet.show();
    java.util.concurrent.ForkJoinPool.commonPool().execute(()->{
     String reply;
     try{reply=request(endpoint,secret,text,src,dst);}catch(Exception e){reply="翻译失败，请检查网络、地址和密钥";}
     String value=reply;h.runOnUiThread(()->{if(dialog.isShowing())result.setText(value);});
    });
   }).show();return;
  }
  Dialog dialog=sheet.show();
  Translator client=Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build());
  client.downloadModelIfNeeded().onSuccessTask(unused->client.translate(text)).addOnCompleteListener(task->{
   client.close();if(dialog.isShowing())result.setText(task.isSuccessful()?task.getResult():"语言包未就绪，请联网重试或选择外部翻译服务");
  });
 }
 static String key(Home h,int page){return "marks:"+h.intake.workspace()+":"+h.intake.versionId+":"+page;}
 static void popup(Home h,View anchor,float x,float y,String value,String id,Runnable edit,Runnable extra){
  LinearLayout row=h.box(0);row.setBackground(h.round(h.sheet(),18));row.setPadding(h.dp(6),0,h.dp(6),0);
  HorizontalScrollView scroll=new HorizontalScrollView(h);scroll.addView(row);
  PopupWindow pop=new PopupWindow(scroll,-2,-2,true);pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));pop.setElevation(h.dp(8));pop.setOutsideTouchable(true);
  java.util.function.BiConsumer<String,Runnable> add=(name,run)->{
   TextView t=h.action(name,()->{pop.dismiss();if(anchor.isAttachedToWindow())run.run();});t.setTextSize(14);t.setPadding(h.dp(10),0,h.dp(10),0);row.addView(t);
  };
  if(value!=null&&!value.isEmpty()){
   add.accept("复制",()->copy(h,value));
   add.accept("翻译",()->translate(h,value));
   add.accept("问 AI",()->ReaderAI.open(h,value,"选中文字"));
   add.accept("选词",()->{
    EditText field=new EditText(h);field.setText(value);field.setSelectAllOnFocus(true);field.setMaxLines(8);
    h.new PaperSheet().setTitle("拖动选择范围").setView(field).setPositiveButton("翻译",(d,w)->translate(h,range(field))).setNeutralButton("复制",(d,w)->copy(h,range(field))).setNegativeButton("问 AI",(d,w)->ReaderAI.open(h,range(field),"选中文字")).show();
   });
   if(id!=null){
    boolean marked=h.prefs.getBoolean(id,false);
    add.accept(marked?"取消高亮":"高亮",()->{h.prefs.edit().putBoolean(id,!marked).apply();anchor.invalidate();});
    add.accept("批注",()->h.input(h.prefs.getString(id+":note",""),"本机批注","清空以移除",s->{h.prefs.edit().putString(id+":note",s).apply();anchor.invalidate();}));
   }
  }
  if(edit!=null)add.accept("编辑",edit);
  if(extra!=null)add.accept("更多",extra);
  row.measure(0,0);int[] where=new int[2];anchor.getLocationOnScreen(where);
  int w=Math.min(row.getMeasuredWidth(),h.getResources().getDisplayMetrics().widthPixels-h.dp(16));
  pop.setWidth(w);pop.showAtLocation(anchor,Gravity.TOP|Gravity.LEFT,Math.max(h.dp(8),where[0]+(int)x-w/2),Math.max(h.dp(24),where[1]+(int)y-h.dp(66)));
 }
 static String range(EditText v){int a=v.getSelectionStart(),b=v.getSelectionEnd();return a<0||b<0||a==b?v.getText().toString():v.getText().subSequence(Math.min(a,b),Math.max(a,b)).toString();}
 static void copy(Home h,String text){h.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Paper",text));h.msg("已复制");}
}
