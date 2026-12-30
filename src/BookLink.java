package studio.paper.workspace;
import java.net.*;
import java.io.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static studio.paper.workspace.Mcp.obj;

final class BookLink implements Closeable {
 final Home home;
 final Mcp m;
 final Mcp.Library lib;
 final PaperModelClient.Credentials keys;
 volatile String base,device,agent;
 volatile boolean stopped;
 BookLink(Home h,Mcp.Library l,String mode)throws Exception{
  home=h;lib=l;m=new Mcp(l);
  String key="book-"+BookText.digest(l.root.getCanonicalPath()+"\n"+l.scope+"\n"+mode);
  keys=new PaperModelClient.Credentials(h,key,key);
 }
 String request(String path,String token,JSONObject data)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);
   c.setRequestProperty("Authorization","Bearer "+token);
   if(data!=null){
    c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
    try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(UTF_8));}
   }
   if(c.getResponseCode()==401)throw new SecurityException();
   if(c.getResponseCode()!=200)throw new IOException();
   try(InputStream in=c.getInputStream()){return new String(PaperModelClient.readBounded(in,1048576),UTF_8);}
  }finally{c.disconnect();}
 }
 void start(String url,String secret){
  new Thread(()->{
   try{
    if(keys.hasToken()){
     PaperModelClient.Config saved=keys.load();base=saved.endpoint;
     String[] tokens=saved.token.split(":");device=tokens[0];agent=tokens[1];
    }else{
     base=new PaperModelClient.Config(url,"book",secret).endpoint.replaceAll("/+$","");
     JSONObject pair=new JSONObject(request("/pair",secret,obj("tools",m.tools())));
     device=pair.getString("deviceToken");agent=pair.getString("agentToken");
     if(!device.matches("[a-f0-9]{64}")||!agent.matches("[a-f0-9]{64}"))throw new IOException();
     keys.save(base,"book",device+":"+agent,false);
    }
    boolean ready=false;JSONObject last=null;int failures=0;
    while(!stopped){
     try{
      JSONArray jobs=new JSONArray(request("/device/poll",device,null));
      if(stopped)return;
      if(!ready){ready=true;home.runOnUiThread(()->home.showAccess(m));}
      for(int i=0;i<jobs.length()&&!stopped;i++){
       JSONObject job=jobs.getJSONObject(i);String id=job.getString("id");
       if(last==null||!last.getString("id").equals(id)){
        last=obj("id",id);
        try{
         JSONObject result=lib.call(job.getString("name"),job.getJSONObject("arguments"));
         if(job.getString("name").equals("update_block"))result.remove("text");
         last.put("result",result);
        }catch(SecurityException e){last.put("error","Permission denied");}
        catch(Exception e){last.put("error","Check arguments, revision and document state");}
       }
       if(!stopped)request("/device/result",device,last);
      }
      failures=0;
     }catch(IOException e){if(++failures>=4)throw e;Thread.sleep(1500);}
    }
   }catch(Exception e){
    if(e instanceof SecurityException&&!stopped)try{keys.clear();}catch(Exception ignored){}
    home.runOnUiThread(()->{if(home.mcp==m){home.stopShare();home.msg("中继连接失败，请检查网络或重新配对");}});
   }
  },"Paper-Book").start();
 }
 public void close(){stopped=true;m.close();}
 void revoke(){
  close();
  new Thread(()->{
   try{keys.clear();request("/device/close",device,new JSONObject());home.runOnUiThread(()->home.msg("已解除配对"));}
   catch(Exception e){home.runOnUiThread(()->home.msg("已停止共享，未确认中继端注销"));}
  }).start();
 }
}
