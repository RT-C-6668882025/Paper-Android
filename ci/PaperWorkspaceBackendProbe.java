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
   final Runnable[] confirmation={null};
   PaperWorkspaceBackend.Host host=new PaperWorkspaceBackend.Host(){
    public JSONArray selectedIds(){return new JSONArray();}
    public void confirm(String id,String title,JSONObject preview,Runnable approve,Runnable reject){confirmation[0]=approve;}
    public JSONObject recognizePage(String id,int p)throws Exception{return Mcp.obj("engine","test-fixture","engine_version","1","fragments",new JSONArray().put(Mcp.obj("original_text","abc","confidence",0.99,"rects",rect)));}
    public JSONObject approveSelection(JSONObject a){throw new UnsupportedOperationException();}
    public JSONObject approveAttachment(JSONObject a){throw new UnsupportedOperationException();}
    public JSONObject approveExport(JSONObject a){throw new UnsupportedOperationException();}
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
   String fid=selection.getJSONArray("items").getJSONObject(0).getString("fragment_id");JSONObject proposal=args(w,version,"operation_id","selectionop","expected_revision",selection.getLong("revision"),"candidate_ids",new JSONArray().put(fid));
   check(b.call("propose_selection",proposal).getString("state").equals("pending"));confirmation[0].run();
   for(int i=0;i<100&&!b.call("change_status",args(w,version,"operation_id","selectionop")).getString("state").equals("applied");i++)Thread.sleep(20);
   check(b.call("change_status",args(w,version,"operation_id","selectionop")).getString("state").equals("applied"));
   check(s.listBlocks(w,false).length()==2);b.revoke();b=new PaperWorkspaceBackend(s,w,version,host);
   check(b.call("propose_selection",proposal).getString("state").equals("applied"));check(s.listBlocks(w,false).length()==2);
  }finally{if(b!=null)b.revoke();s.close();c.deleteDatabase(db);}
 }
}
