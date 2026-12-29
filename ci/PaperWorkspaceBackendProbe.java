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
 static void run(Context c)throws Exception{
  String db="mcp-probe-"+UUID.randomUUID()+".db";PaperStore s=new PaperStore(c,db);
  PaperWorkspaceBackend b=null;
  try{
   String w=UUID.randomUUID().toString(),other=UUID.randomUUID().toString();
   JSONObject v=s.importSource(w,"test://paper1","fixture 1","text/plain",1,new ByteArrayInputStream("first".getBytes(StandardCharsets.UTF_8)));
   JSONObject otherV=s.importSource(other,"test://paper2","fixture 2","text/plain",1,new ByteArrayInputStream("second".getBytes(StandardCharsets.UTF_8)));
   String version=v.getString("version_id"),foreign=otherV.getString("version_id");
   JSONArray rect=new JSONArray().put(new JSONArray().put(0.1).put(0.1).put(0.3).put(0.3));
   JSONObject a1=s.saveAnchor(version,0,rect,"secret1","",0,7),a2=s.saveAnchor(foreign,0,rect,"secret2","",0,7);
   JSONObject local=s.createDraft(w,"human","secret1",new JSONArray().put(a1.getString("anchor_id")));
   JSONObject hidden=s.createDraft(other,"human","secret2",new JSONArray().put(a2.getString("anchor_id")));
   String localId=local.getString("block_id"),hiddenId=hidden.getString("block_id");
   final Runnable[] confirmation={null};final int[] effects={0,0};final boolean[] invalidLayout={false};
   PaperWorkspaceBackend.Host host=new PaperWorkspaceBackend.Host(){
    public JSONArray selectedIds(){return new JSONArray();}
    public void confirm(String id,String title,JSONObject preview,Runnable approve,Runnable reject){confirmation[0]=approve;}
    public JSONObject recognizePage(String id,int p)throws Exception{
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
  }finally{if(b!=null)b.revoke();s.close();c.deleteDatabase(db);}
 }
}
