package studio.paper.workspace;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

// An outbound, opt-in connection. No inbound network listener beyond loopback.
final class Relay implements Closeable {
 final String base,credential;
 final Mcp service;
 final String session=java.util.UUID.randomUUID().toString();
 volatile boolean stopped;
 volatile HttpsURLConnection connection;
 Relay(String url,String secret,Mcp m)throws Exception{
  URI u=new URI(url);
  if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!secret.matches("[a-zA-Z0-9_-]{32,128}"))throw new IOException();
  base=url.replaceAll("/+$","");credential=secret;service=m;
 }
 String post(String path,String data)throws Exception{
  return post(path,data,false);
 }
 String post(String path,String data,boolean revoking)throws Exception{
  HttpsURLConnection c=(HttpsURLConnection)new URL(base+path).openConnection();
  if(!revoking)connection=c;
  try{
   if(stopped&&!revoking)throw new IOException();
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(6000);c.setReadTimeout(revoking?4000:26000);
   c.setRequestMethod("POST");c.setRequestProperty("Authorization","Bearer "+credential);
   c.setRequestProperty("Content-Type","application/json");c.setDoOutput(true);
   try(OutputStream o=c.getOutputStream()){o.write(new JSONObject(data).put("session",session).toString().getBytes(StandardCharsets.UTF_8));}
   if(c.getResponseCode()!=200)throw new IOException();
   try(InputStream in=c.getInputStream()){
    ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
    while((n=in.read(buf))!=-1){if(b.size()+n>1600000)throw new IOException();b.write(buf,0,n);}
    return b.toString("UTF-8");
   }
  }finally{c.disconnect();}
 }
 void start(Runnable online,Runnable error){
  new Thread(()->{
   int failures=0;
   while(!stopped){try{
    post("/device/hello","{}");if(!stopped)online.run();
    while(!stopped){
     JSONObject packet=new JSONObject(post("/device/poll","{}"));
     failures=0;
     if(stopped||!packet.has("job"))continue;
     JSONObject response=service.rpc(packet.getJSONObject("request"));
     if(!stopped)post("/device/reply",Mcp.obj("job",packet.getString("job"),"response",response==null?JSONObject.NULL:response).toString());
    }
   }catch(Exception ex){if(stopped)return;if(++failures>=4){error.run();return;}try{Thread.sleep(1000L*failures);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}}
   }
  },"Paper-Relay").start();
 }
 public void close(){stopped=true;new Thread(()->{if(connection!=null)connection.disconnect();try{post("/device/revoke","{}",true);}catch(Exception ignored){}}, "Paper-Relay-Revoke").start();}
}
