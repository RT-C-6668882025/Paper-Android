package studio.paper.workspace;
import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

final class PaperModelAiProbe {
 interface Action{void run()throws Exception;}
 static void check(boolean ok){if(!ok)throw new AssertionError("model route");}
 static void denied(Action a)throws Exception{try{a.run();throw new AssertionError("invalid input allowed");}catch(IllegalArgumentException|IOException|IllegalStateException|JSONException expected){}}
 static byte[] pdf(Context c)throws Exception{
  com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(c);
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=new com.tom_roush.pdfbox.pdmodel.PDDocument()){
   for(String text:new String[]{"authorized","restricted"}){
    com.tom_roush.pdfbox.pdmodel.PDPage page=new com.tom_roush.pdfbox.pdmodel.PDPage();doc.addPage(page);
    try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream s=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,page)){
     s.beginText();s.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,12);s.newLineAtOffset(20,700);s.showText(text);s.endText();
    }
   }doc.save(bytes);
  }return bytes.toByteArray();
 }
 static byte[] exchange(int port,PaperModelClient.Config cfg,byte[] payload)throws Exception{
  // Test-only raw loopback HTTP; production PaperModelClient accepts HTTPS exclusively.
  try(Socket socket=new Socket("127.0.0.1",port)){
   socket.setSoTimeout(8000);OutputStream out=socket.getOutputStream();
   out.write(("POST /v1/chat/completions HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer "+cfg.token+"\r\nContent-Type: application/json\r\nContent-Length: "+payload.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(payload);out.flush();
   ByteArrayOutputStream response=new ByteArrayOutputStream();byte[] data=new byte[8192];for(int n;(n=socket.getInputStream().read(data))!=-1;)response.write(data,0,n);
   String s=response.toString("UTF-8");check(s.startsWith("HTTP/1.1 200"));return s.substring(s.indexOf("\r\n\r\n")+4).getBytes(StandardCharsets.UTF_8);
  }
 }
 static String line(InputStream in)throws Exception{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();int n;while((n=in.read())!=-1&&n!='\n'){if(bytes.size()>16384)throw new IOException("line too long");if(n!='\r')bytes.write(n);}return bytes.toString("US-ASCII");
 }
 static void run(Context c)throws Exception{
  String nonce=UUID.randomUUID().toString(),database="model-"+nonce+".db",prefs="model-test-"+nonce;
  PaperModelClient.Credentials cfgs=new PaperModelClient.Credentials(c,prefs,prefs);
  PaperStore s=new PaperStore(c,database);
  try{
   String token="fixture_only_token-"+nonce;
   PaperModelClient.Config cfg=cfgs.save("https://model.invalid/v1/chat/completions","fixture-model",token,false);
   check(cfgs.hasToken()&&cfgs.load().token.equals(token));
   check(!c.getSharedPreferences(prefs,Context.MODE_PRIVATE).getAll().toString().contains(token));
   denied(()->cfgs.save("https://another.invalid/v1/chat/completions","fixture-model","",true));
   denied(()->new PaperModelClient.Config("http://127.0.0.1:9999","fixture",""));
   denied(()->new PaperModelClient.Config("https://a.invalid/?secret=x","fixture",""));
   String w=UUID.randomUUID().toString();JSONObject version=s.importSource(w,"test://model","model.pdf","application/pdf",2,new ByteArrayInputStream(pdf(c)));String vid=version.getString("version_id");
   JSONArray rect=new JSONArray().put(new JSONArray().put(0.1).put(0.1).put(0.4).put(0.4));
   s.replaceFragments(vid,0,"fixture","1",new JSONArray().put(Mcp.obj("fragment_id","f1","original_text","authorized","confidence",0.99,"rects",rect)).put(Mcp.obj("fragment_id","f2","original_text","existing manual draft","confidence",0.99,"rects",rect)));
   s.replaceFragments(vid,1,"fixture","1",new JSONArray().put(Mcp.obj("fragment_id","secret","original_text","restricted-other-page","confidence",0.99,"rects",rect)));
   JSONObject anchor=s.saveAnchor(vid,0,rect,"existing manual draft","",-1,-1);JSONObject draft=s.createDraft(w,"human","existing manual draft",new JSONArray().put(anchor.getString("anchor_id")));
   PaperModelAi.Snapshot snap=PaperModelAi.capture(s,w,vid,0,7,new JSONArray().put("f2"),false);
   check(snap.candidates.length()==2&&snap.manual.contains("f2")&&!snap.candidates.toString().contains("secret"));
   PaperModelAi.Snapshot narrowed=PaperModelAi.capture(s,w,vid,0,7,new JSONArray().put("f2"),true);check(narrowed.candidates.length()==1&&narrowed.text("f2").equals("existing manual draft"));
   PaperModelAi.verify(s,snap);
   JSONArray modelOutput;
   try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
    server.setSoTimeout(8000);AtomicReference<Throwable> failure=new AtomicReference<>();
    Thread fixture=new Thread(()->{
     try(Socket incoming=server.accept()){
      incoming.setSoTimeout(8000);BufferedInputStream in=new BufferedInputStream(incoming.getInputStream());
      check("POST /v1/chat/completions HTTP/1.1".equals(line(in)));String header;int length=0;boolean auth=false;
      while(!(header=line(in)).isEmpty()){if(header.startsWith("Content-Length:"))length=Integer.parseInt(header.substring(15).trim());if(header.equals("Authorization: Bearer "+token))auth=true;}
      check(auth&&length>0&&length<PaperModelClient.MAX_REQUEST);byte[] body=new byte[length];new DataInputStream(in).readFully(body);
      JSONObject req=new JSONObject(new String(body,StandardCharsets.UTF_8));check("fixture-model".equals(req.getString("model")));
      JSONObject user=new JSONObject(req.getJSONArray("messages").getJSONObject(1).getString("content"));JSONArray sent=user.getJSONArray("fragments");
      check(sent.length()==2&&!user.toString().contains("restricted-other-page")&&!user.toString().contains("local_path")&&!user.toString().contains(vid)&&!user.toString().contains(w));
      check(sent.getJSONObject(0).length()==2&&sent.getJSONObject(1).length()==2&&sent.getJSONObject(0).getString("id").equals("f1"));
      String content=Mcp.obj("candidates",new JSONArray().put(Mcp.obj("id","f1","reason","符合题目要求"))).toString();byte[] response=Mcp.obj("choices",new JSONArray().put(Mcp.obj("message",Mcp.obj("content",content)))).toString().getBytes(StandardCharsets.UTF_8);
      OutputStream out=incoming.getOutputStream();out.write(("HTTP/1.1 200 OK\r\nContent-Length: "+response.length+"\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(response);out.flush();
     }catch(Throwable e){failure.set(e);}
    });fixture.start();
    modelOutput=PaperModelClient.request(cfg,snap.candidates,"选择生词",(config,body)->exchange(server.getLocalPort(),config,body));fixture.join(8000);
    if(failure.get()!=null)throw new AssertionError(failure.get());check(!fixture.isAlive()&&modelOutput.length()==1&&modelOutput.getJSONObject(0).getString("id").equals("f1"));
   }
   Set<String> allowed=new HashSet<>(Arrays.asList("f1","f2"));
   denied(()->PaperModelClient.validate("{\"candidates\":[{\"id\":\"secret\",\"reason\":\"wrong scope\"}]}",allowed));
   denied(()->PaperModelClient.validate("{\"candidates\":[{\"id\":\"f1\",\"id\":\"f2\",\"reason\":\"dup\"}]}",allowed));
   denied(()->PaperModelClient.validate("{candidates:[]}",allowed));
   denied(()->PaperModelClient.validate("{\"candidates\":[{\"id\":\"f1\",\"reason\":\"ok\",\"text\":\"injected\"}]}",allowed));
   final Runnable[] approveCallback={null};
   PaperWorkspaceBackend backend=new PaperWorkspaceBackend(s,w,vid,new PaperWorkspaceBackend.Host(){
    public JSONArray selectedIds(){return new JSONArray().put("f2");}
    public void confirm(String id,String title,JSONObject preview,Runnable approve,Runnable reject){approveCallback[0]=approve;}
    public JSONObject recognizePage(String version,int page){throw new UnsupportedOperationException();}
    public JSONObject approveAttachment(JSONObject args){throw new UnsupportedOperationException();}
    public JSONObject approveExport(JSONObject args){throw new UnsupportedOperationException();}
   });
   WorkspaceMcp grant=new WorkspaceMcp(backend,w,vid,true);
   try{
    long batch=grant.call("get_selection",Mcp.obj("limit",1)).getLong("revision");
    JSONArray selectedIds=new JSONArray().put(modelOutput.getJSONObject(0).getString("id"));
    JSONObject proposal=Mcp.obj("operation_id","model-approved-fixture","expected_revision",batch,"candidate_ids",selectedIds,"reason",modelOutput.getJSONObject(0).getString("reason"));
    check("pending".equals(grant.call("propose_selection",proposal).getString("state")));check(s.listBlocks(w,false).length()==1);
    approveCallback[0].run();JSONObject receipt=null;
    for(int i=0;i<150;i++){receipt=grant.call("change_status",Mcp.obj("operation_id","model-approved-fixture"));if("applied".equals(receipt.getString("state")))break;Thread.sleep(20);}
    check(receipt!=null&&"applied".equals(receipt.getString("state"))&&s.listBlocks(w,false).length()==2);
    String generated=receipt.getJSONObject("result").getJSONArray("blocks").getJSONObject(0).getString("block_id");
    check("authorized".equals(s.getBlock(generated).getString("text"))&&vid.equals(s.getSources(generated).getJSONObject(0).getString("version_id")));
   }finally{grant.close();}
   s.replaceFragments(vid,0,"fixture","2",new JSONArray().put(Mcp.obj("fragment_id","f1","original_text","changed","confidence",0.99,"rects",rect)));
   denied(()->PaperModelAi.verify(s,snap));
   check(s.getBlock(draft.getString("block_id")).getString("text").equals("existing manual draft")&&s.listBlocks(w,false).length()==2);
   android.util.Log.i("PaperProbe","PAPER_MODEL_HTTP_OK: encrypted credential, scoped actual HTTP fixture, strict candidates, stale recognition refusal, manual draft untouched");
  }finally{try{cfgs.clear();}finally{s.close();c.deleteDatabase(database);}}
 }
}
