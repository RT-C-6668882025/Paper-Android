package studio.paper.workspace;
import android.content.Context;
import org.json.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class PaperWorkspaceBackendProbe {
 interface Step{void run()throws Exception;}
 static void expectReject(Step action)throws Exception{try{action.run();throw new AssertionError("scope allowed");}catch(SecurityException|IllegalArgumentException expected){}}
 static void check(boolean b){if(!b)throw new AssertionError();}
 static JSONObject args(String workspace,String version,Object... more)throws Exception{JSONObject a=Mcp.obj(more);return a.put("workspace_id",workspace).put("document_id",version);}
 static byte[] pdf(Context c,String text)throws Exception{
  com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(c);
  java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
  try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=new com.tom_roush.pdfbox.pdmodel.PDDocument()){
   com.tom_roush.pdfbox.pdmodel.PDPage page=new com.tom_roush.pdfbox.pdmodel.PDPage();doc.addPage(page);
   try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream stream=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,page)){
    stream.beginText();stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,12);stream.newLineAtOffset(20,700);stream.showText(text);stream.endText();
   }
   doc.save(bytes);
  }return bytes.toByteArray();
 }
 static final class HttpResult {
  final int status;final JSONObject payload;
  HttpResult(int s,JSONObject j){status=s;payload=j;}
  JSONObject result()throws Exception{return payload.getJSONObject("result");}
  JSONObject data()throws Exception{return new JSONObject(result().getJSONArray("content").getJSONObject(0).getString("text"));}
 }
 static HttpResult http(Mcp server,String key,String name,JSONObject args)throws Exception{
  JSONObject request=Mcp.obj("jsonrpc","2.0","id",1,"method","tools/call","params",Mcp.obj("name",name,"arguments",args));
  byte[] body=request.toString().getBytes(StandardCharsets.UTF_8);
  try(java.net.Socket socket=new java.net.Socket("127.0.0.1",Mcp.PORT)){
   socket.setSoTimeout(8000);
   byte[] header=("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:"+Mcp.PORT+"\r\nAuthorization: Bearer "+key+"\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
   java.io.OutputStream out=socket.getOutputStream();out.write(header);out.flush();
   // Force a separate request body packet for the unauthorized regression.
   if("invalid".equals(key))Thread.sleep(50);
   out.write(body);out.flush();
   java.io.InputStream in=socket.getInputStream();
   java.io.ByteArrayOutputStream response=new java.io.ByteArrayOutputStream();int last=0;
   while(last!=0x0d0a0d0a){int b=in.read();check(b>=0&&response.size()<16384);response.write(b);last=(last<<8)|b;}
   String reply=response.toString("US-ASCII");String[] lines=reply.split("\r\n");
   int status=Integer.parseInt(lines[0].split(" ")[1]);int length=-1;
   for(String line:lines)if(line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(15).trim());
   check(length>=0&&length<=4000000);
   byte[] dataBytes=new byte[length];new java.io.DataInputStream(in).readFully(dataBytes);
   String data=new String(dataBytes,StandardCharsets.UTF_8);
   return new HttpResult(status,data.isEmpty()?new JSONObject():new JSONObject(data));
  }
 }
 static void run(Context c)throws Exception{
  String db="mcp-probe-"+UUID.randomUUID()+".db";PaperStore s=new PaperStore(c,db);
  PaperWorkspaceBackend b=null;
  try{
   String w=UUID.randomUUID().toString(),other=UUID.randomUUID().toString();
   JSONObject v=s.importSource(w,"test://paper1","fixture 1.pdf","application/pdf",1,new ByteArrayInputStream(pdf(c,"secret1")));
   JSONObject otherV=s.importSource(other,"test://paper2","fixture 2.pdf","application/pdf",1,new ByteArrayInputStream(pdf(c,"secret2")));
   String version=v.getString("version_id"),foreign=otherV.getString("version_id");
   JSONArray rect=new JSONArray().put(new JSONArray().put(0.1).put(0.1).put(0.3).put(0.3));
   JSONObject a1=s.saveAnchor(version,0,rect,"secret1","",0,7),a2=s.saveAnchor(foreign,0,rect,"secret2","",0,7);
   JSONObject local=s.createDraft(w,"human","secret1",new JSONArray().put(a1.getString("anchor_id")));
   JSONObject hidden=s.createDraft(other,"human","secret2",new JSONArray().put(a2.getString("anchor_id")));
   String localId=local.getString("block_id"),hiddenId=hidden.getString("block_id");
   final Runnable[] confirmation={null};final int[] effects={0,0};final boolean[] invalidLayout={false},slowRecognition={false};
   PaperWorkspaceBackend.Host host=new PaperWorkspaceBackend.Host(){
    public JSONArray selectedIds(){return new JSONArray();}
    public void confirm(String id,String title,JSONObject preview,Runnable approve,Runnable reject){confirmation[0]=approve;}
    public JSONObject recognizePage(String id,int p)throws Exception{
     if(slowRecognition[0])Thread.sleep(26000);
     JSONArray fragments=new JSONArray().put(Mcp.obj("fragment_id","fixture-word","original_text","abc","confidence",0.99,"rects",rect));
     JSONArray layout=new JSONArray().put(Mcp.obj("layout_id","fixture-line","kind","line","raw_text","abc","rects",rect,"child_word_ids",new JSONArray().put(invalidLayout[0]?"unknown-word":"fixture-word")));
     return Mcp.obj("engine","test-fixture","engine_version","1","fragments",fragments,"layout",layout);
    }
    public JSONObject approveSelection(JSONObject a){throw new UnsupportedOperationException();}
    public JSONObject approveAttachment(JSONObject a)throws Exception{
     effects[0]++;String id=a.getString("attachment_id");byte[] raw=android.util.Base64.decode(a.getString("base64"),android.util.Base64.NO_WRAP);
     JSONObject src=s.importSource(w,"test://attachment/"+id,id+".png","image/png",1,new ByteArrayInputStream(raw));String source=src.getString("version_id");
     JSONObject anchor=s.saveAnchor(source,0,rect,"","",-1,-1);JSONObject draft=s.createDraft(w,"agent","",new JSONArray().put(anchor.getString("anchor_id")));
     return Mcp.obj("attachment_id",id,"source_version_id",source,"block_id",draft.getString("block_id"));
    }
    public JSONObject approveExport(JSONObject a)throws Exception{
     effects[1]++;java.io.File file=java.io.File.createTempFile("mcp-export-",".md",c.getCacheDir());
     try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){out.write(s.getBlock(localId).getString("text").getBytes(StandardCharsets.UTF_8));}
     long bytes=file.length();file.delete();return Mcp.obj("document_id",UUID.randomUUID().toString(),"format",a.getString("format"),"bytes",bytes,"revision",1);
    }
   };
   b=new PaperWorkspaceBackend(s,w,version,host);
   final PaperWorkspaceBackend test=b;
   check(b.call("list_documents",args(w,version)).getJSONArray("items").length()==1);
   check(!b.call("list_documents",args(w,version)).toString().contains("local_path"));
   check(b.call("read_blocks",args(w,version)).getJSONArray("items").length()==1);
   expectReject(()->test.call("read_blocks",args(w,version,"block_ids",new JSONArray().put(hiddenId))));
   expectReject(()->test.call("read_blocks",args(w,foreign)));
   check(b.call("get_sources",args(w,version,"block_id",localId)).getJSONArray("items").length()==1);
   JSONObject patch=args(w,version,"operation_id","probeop","block_id",localId,"expected_revision",1,"text","corrected");
   check(b.call("propose_patch",patch).getString("state").equals("pending"));
   check(s.getBlock(localId).getString("text").equals("secret1"));
   confirmation[0].run();
   for(int i=0;i<100&&!s.getBlock(localId).getString("text").equals("corrected");i++)Thread.sleep(20);
   check(s.getBlock(localId).getString("text").equals("corrected"));
   for(int i=0;i<100&&!b.call("change_status",args(w,version,"operation_id","probeop")).getString("state").equals("applied");i++)Thread.sleep(20);
   check(b.call("change_status",args(w,version,"operation_id","probeop")).getString("state").equals("applied"));
   b.revoke();b=new PaperWorkspaceBackend(s,w,version,host);
   check(b.call("propose_patch",patch).getString("state").equals("applied"));
   check(s.getBlock(localId).getLong("revision")==2);
   JSONObject job=b.call("recognize",args(w,version));String jid=job.getString("job_id");
   for(int i=0;i<100&&!"complete".equals(b.call("get_job",args(w,version,"job_id",jid)).getString("state"));i++)Thread.sleep(20);
   check("complete".equals(b.call("get_job",args(w,version,"job_id",jid)).getString("state")));
   JSONObject selection=b.call("get_selection",args(w,version));check(selection.getJSONArray("items").length()==1);
   JSONObject group=b.call("get_selection",args(w,version,"view","layout"));check(group.getJSONArray("items").length()==1);
   check("fixture-line".equals(group.getJSONArray("items").getJSONObject(0).getString("fragment_id")));
   String fid=group.getJSONArray("items").getJSONObject(0).getString("fragment_id");JSONObject proposal=args(w,version,"operation_id","selectionop","expected_revision",selection.getLong("revision"),"candidate_ids",new JSONArray().put(fid));
   check(b.call("propose_selection",proposal).getString("state").equals("pending"));confirmation[0].run();
   for(int i=0;i<100&&!b.call("change_status",args(w,version,"operation_id","selectionop")).getString("state").equals("applied");i++)Thread.sleep(20);
   check(b.call("change_status",args(w,version,"operation_id","selectionop")).getString("state").equals("applied"));
   check(s.listBlocks(w,false).length()==2);b.revoke();b=new PaperWorkspaceBackend(s,w,version,host);
   check(b.call("propose_selection",proposal).getString("state").equals("applied"));check(s.listBlocks(w,false).length()==2);
   long rev=b.call("list_documents",args(w,version)).getJSONArray("items").getJSONObject(0).getLong("document_revision");
   JSONObject staleExport=args(w,version,"operation_id","stale_export","expected_revision",rev,"format","md");
   check(b.call("export_document",staleExport).getString("state").equals("pending"));
   s.editBlock(localId,2,"human correction","human","humanop");confirmation[0].run();
   for(int i=0;i<100&&!"conflict".equals(b.call("change_status",args(w,version,"operation_id","stale_export")).getString("state"));i++)Thread.sleep(20);
   check("conflict".equals(b.call("change_status",args(w,version,"operation_id","stale_export")).getString("state"))&&effects[1]==0);
   rev=b.call("list_documents",args(w,version)).getJSONArray("items").getJSONObject(0).getLong("document_revision");
   JSONObject export=args(w,version,"operation_id","export1","expected_revision",rev,"format","md");
   check("pending".equals(b.call("export_document",export).getString("state")));confirmation[0].run();
   for(int i=0;i<100&&!"applied".equals(b.call("change_status",args(w,version,"operation_id","export1")).getString("state"));i++)Thread.sleep(20);
   check("applied".equals(b.call("change_status",args(w,version,"operation_id","export1")).getString("state"))&&effects[1]==1);
   android.graphics.Bitmap png=android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888);java.io.ByteArrayOutputStream stream=new java.io.ByteArrayOutputStream();png.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream);png.recycle();byte[] raw=stream.toByteArray();StringBuilder sha=new StringBuilder();for(byte x:java.security.MessageDigest.getInstance("SHA-256").digest(raw))sha.append(String.format(java.util.Locale.ROOT,"%02x",x&255));
   JSONObject attachment=args(w,version,"operation_id","attachment1","expected_revision",rev,"upload_id","file1","total_bytes",raw.length,"sha256",sha.toString(),"mime_type","image/png","attachment_id",UUID.randomUUID().toString(),"base64",android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP));
   check("pending".equals(b.call("finish_upload",attachment).getString("state")));confirmation[0].run();
   for(int i=0;i<100&&!"applied".equals(b.call("change_status",args(w,version,"operation_id","attachment1")).getString("state"));i++)Thread.sleep(20);
   check("applied".equals(b.call("change_status",args(w,version,"operation_id","attachment1")).getString("state"))&&effects[0]==1);
   b.revoke();b=new PaperWorkspaceBackend(s,w,version,host);
   check("applied".equals(b.lookupReceipt("attachment1").getString("state")));check("applied".equals(b.call("export_document",export).getString("state")));attachment.put("attachment_id",UUID.randomUUID().toString());check("applied".equals(b.call("finish_upload",attachment).getString("state")));
   check(effects[0]==1&&effects[1]==1&&s.listBlocks(w,false).length()==3);
   invalidLayout[0]=true;JSONObject bad=b.call("recognize",args(w,version));String badId=bad.getString("job_id");
   for(int i=0;i<100&&!"failed".equals(b.call("get_job",args(w,version,"job_id",badId)).getString("state"));i++)Thread.sleep(20);
   JSONObject failed=b.call("get_job",args(w,version,"job_id",badId));check("failed".equals(failed.getString("state"))&&failed.getInt("next_page")==0);
   check(s.listFragments(version,0).getJSONObject(0).getString("fragment_id").equals("fixture-word"));
   check(s.getPageLayout(version,0).getJSONObject(0).getJSONArray("child_word_ids").getString(0).equals("fixture-word"));
   invalidLayout[0]=false;slowRecognition[0]=true;
   final PaperWorkspaceBackend transportBackend=b;WorkspaceMcp grant=new WorkspaceMcp(transportBackend,w,version,true);
   Mcp server=new Mcp(new Mcp.WorkspaceTarget(){
    public WorkspaceMcp workspace(){return grant;}
    public String list(){throw new AssertionError("legacy page fallback");}
    public android.graphics.Bitmap preview(){throw new AssertionError("legacy page fallback");}
    public String propose(String name,JSONObject a){throw new AssertionError("legacy page fallback");}
    public String status(){throw new AssertionError("legacy page fallback");}
   });
   java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
   try{
    server.start(ready::countDown,()->{});check(ready.await(5,java.util.concurrent.TimeUnit.SECONDS));
    check(http(server,"invalid","list_documents",Mcp.obj()).status==401);
    check(http(server,server.token,"read_blocks",Mcp.obj("block_ids",new JSONArray().put(hiddenId))).result().optBoolean("isError"));
    check(http(server,server.token,"read_page",Mcp.obj()).result().optBoolean("isError"));
    JSONObject docs=http(server,server.token,"list_documents",Mcp.obj()).data();
    check(docs.getJSONArray("items").length()==1&&!docs.toString().contains("local_path"));
    long started=android.os.SystemClock.elapsedRealtime();String longId=http(server,server.token,"recognize",Mcp.obj()).data().getString("job_id");
    check(android.os.SystemClock.elapsedRealtime()-started<7000);
    check("running".equals(http(server,server.token,"get_job",Mcp.obj("job_id",longId)).data().getString("state")));
    for(int i=0;i<160;i++){if("complete".equals(http(server,server.token,"get_job",Mcp.obj("job_id",longId)).data().getString("state")))break;Thread.sleep(200);}
    check(android.os.SystemClock.elapsedRealtime()-started>=25000);
    check("complete".equals(http(server,server.token,"get_job",Mcp.obj("job_id",longId)).data().getString("state")));
    // Actual Android PNG and PaperStore import round-trip over the local HTTP socket.
    android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(768,768,android.graphics.Bitmap.Config.ARGB_8888);
    int[] pixels=new int[768*768];java.util.Random random=new java.util.Random(12);
    for(int i=0;i<pixels.length;i++)pixels[i]=0xff000000|random.nextInt(0x1000000);image.setPixels(pixels,0,768,0,0,768,768);
    java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes));image.recycle();byte[] big=bytes.toByteArray();check(big.length>1048576);
    StringBuilder bigSha=new StringBuilder();for(byte x:java.security.MessageDigest.getInstance("SHA-256").digest(big))bigSha.append(String.format(java.util.Locale.ROOT,"%02x",x&255));
    long docRevision=http(server,server.token,"list_documents",Mcp.obj()).data().getJSONArray("items").getJSONObject(0).getLong("document_revision");
    for(int offset=0;offset<big.length;offset+=262144){
     byte[] chunk=java.util.Arrays.copyOfRange(big,offset,Math.min(big.length,offset+262144));
     JSONObject ca=Mcp.obj("upload_id","http-file","offset",offset,"total_bytes",big.length,"sha256",bigSha.toString(),"mime_type","image/png","data",android.util.Base64.encodeToString(chunk,android.util.Base64.NO_WRAP));
     check(http(server,server.token,"put_chunk",ca).data().getInt("next_offset")==offset+chunk.length);
     if(offset==0)check(http(server,server.token,"put_chunk",ca).data().getInt("next_offset")==chunk.length);
    }
    JSONObject fargs=Mcp.obj("upload_id","http-file","operation_id","http-attachment","expected_revision",docRevision);
    check("pending".equals(http(server,server.token,"finish_upload",fargs).data().getString("state")));confirmation[0].run();
    JSONObject receiptArgs=Mcp.obj("operation_id","http-attachment"),rr=null;
    for(int i=0;i<150;i++){rr=http(server,server.token,"change_status",receiptArgs).data();if("applied".equals(rr.getString("state")))break;Thread.sleep(20);}
    check(rr!=null&&"applied".equals(rr.getString("state"))&&effects[0]==2);
    String actualSource=rr.getJSONObject("result").getString("source_version_id");
    check(s.getVersion(actualSource).getString("sha256").equals(bigSha.toString()));
    check("applied".equals(http(server,server.token,"finish_upload",fargs).data().getString("state"))&&effects[0]==2);
    JSONObject blocked=Mcp.obj("operation_id","revoked-patch","expected_revision",s.getBlock(localId).getLong("revision"),"block_id",localId,"text","must not apply");
    check("pending".equals(http(server,server.token,"propose_patch",blocked).data().getString("state")));
    Runnable deferred=confirmation[0];server.close();deferred.run();Thread.sleep(100);
    check("human correction".equals(s.getBlock(localId).getString("text")));
    android.util.Log.i("PaperProbe","PAPER_MCP_HTTP_OK: >1MiB PNG verified, >25s job returned promptly, scope/retry/revocation");
   }finally{server.close();}
  }finally{if(b!=null)b.revoke();s.close();c.deleteDatabase(db);}
 }
}
