package studio.paper.workspace;
import android.app.*;
import android.os.*;
import android.graphics.*;
import java.io.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
public class Probe extends Instrumentation {
 static String post(String key,String body)throws Exception{
  try(java.net.Socket s=new java.net.Socket("127.0.0.1",Mcp.PORT)){
   s.setSoTimeout(5000);
   String msg="POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:"+Mcp.PORT+"\r\nAuthorization: Bearer "+key+"\r\nContent-Type: application/json\r\nContent-Length: "+body.length()+"\r\n\r\n"+body;
   s.getOutputStream().write(msg.getBytes("UTF-8"));
   BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream()));StringBuilder b=new StringBuilder();String line;
   while((line=r.readLine())!=null)b.append(line);return b.toString();
  }
 }
 static void testMcp(File doc,Bitmap pic)throws Exception{
  Mcp m=new Mcp(new Mcp.Target(){
   public String list()throws Exception{return Mcp.obj("runs",new org.json.JSONArray(Engine.text(doc,0,-1,null,null))).toString();}
   public String status(){return "ready";}
   public Bitmap preview(){return pic;}
   public String propose(String n,org.json.JSONObject a){return "pending";}
  });
  java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
  try{
   m.start(ready::countDown,()->{});if(!ready.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("start");
   String init=Mcp.obj("jsonrpc","2.0","id",1,"method","initialize").toString();
   if(!post("invalid",init).contains("401")||!post(m.token,init).contains("paper-android"))throw new AssertionError("auth");
   if(!post(m.token,Mcp.obj("jsonrpc","2.0","id",2,"method","tools/list").toString()).contains("edit_layer"))throw new AssertionError("list");
   for(String name:new String[]{"read_page","preview_page","add_text"}){
    String req=Mcp.obj("jsonrpc","2.0","id",3,"method","tools/call","params",Mcp.obj("name",name,"arguments",Mcp.obj("text","example","revision",m.rev,"x",0.1,"y",0.2,"size",1))).toString();
    String res=post(m.token,req);
    org.json.JSONObject result=new org.json.JSONObject(res.substring(res.indexOf('{'))).getJSONObject("result");
    org.json.JSONObject part=result.getJSONArray("content").getJSONObject(0);
    if(result.optBoolean("isError"))throw new AssertionError(name+": "+part);
    if(name.equals("preview_page")){
     if(!part.getString("mimeType").equals("image/jpeg"))throw new AssertionError("mime");
     byte[] raw=android.util.Base64.decode(part.getString("data"),0);
     Bitmap preview=BitmapFactory.decodeByteArray(raw,0,raw.length);
     if(preview==null||preview.getWidth()!=80||preview.getHeight()!=90)throw new AssertionError("jpeg");
    }else if(!part.getString("text").contains(name.equals("read_page")?"world":"pending"))throw new AssertionError(name);
    if(name.equals("add_text")&&!post(m.token,req.replace(m.rev,"expired")).contains("isError"))throw new AssertionError("stale");
   }
  }finally{m.close();}
 }
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void onStart(){
  Bundle result=new Bundle();
  try{
   android.content.Context ctx=getTargetContext();
   com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx);
   File root=ctx.getCacheDir();
   File a=new File(root,"a.pdf"),b=new File(root,"b.pdf"),c=new File(root,"c.pdf");
   try(PDDocument doc=new PDDocument()){
    PDPage page=new PDPage();doc.addPage(page);
    try(PDPageContentStream ops=new PDPageContentStream(doc,page)){
     ops.beginText();ops.setFont(PDType1Font.HELVETICA,18);ops.newLineAtOffset(30,700);ops.showText("hello");ops.endText();
    }
    doc.save(a);
   }
   Bitmap pic=Bitmap.createBitmap(80,90,Bitmap.Config.ARGB_8888);pic.eraseColor(Color.BLUE);
   Engine.overlay(a,0,pic,b,"{\"kind\":\"image\"}",pic);
   Engine.text(b,0,0,"world",c);
   if(!Engine.text(c,0,-1,null,null).contains("world")||Engine.layers(c,0).length()!=1||Engine.picture(c,0,0).getWidth()!=80)throw new AssertionError();
   Engine.remove(c,0,0,b);
   if(Engine.layers(b,0).length()!=0||!Engine.text(b,0,-1,null,null).contains("world"))throw new AssertionError();
   testMcp(b,pic);result.putString("status","PAPER_ENGINE_OK PAPER_MCP_OK");
  }catch(Throwable e){result.putString("status",android.util.Log.getStackTraceString(e));}
  finish(0,result);
 }
}
