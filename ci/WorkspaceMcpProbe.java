package studio.paper.workspace;
import org.json.*;
import java.util.*;
import java.security.MessageDigest;
import android.util.Base64;

/** Call run() from an Android instrumentation test, never from release UI. */
final class WorkspaceMcpProbe {
 interface Op{void run()throws Exception;}
 static void rejected(Op op)throws Exception{try{op.run();throw new AssertionError("not rejected");}catch(SecurityException|IllegalArgumentException expected){}}
 static void check(boolean b){if(!b)throw new AssertionError();}
 static void run()throws Exception{
  final int[] writes={0}; final Map<String,JSONObject> receipts=new HashMap<>();
  WorkspaceMcp.Backend bk=new WorkspaceMcp.Backend(){public JSONObject call(String name,JSONObject a)throws Exception{
   check("workspace-1".equals(a.getString("workspace_id"))&&"doc-1".equals(a.getString("document_id")));
   if(name.equals("recognize"))return Mcp.obj("job_id","job-1");
   if(name.equals("get_job"))return Mcp.obj("state","done");
   if(name.equals("change_status"))return receipts.get(a.getString("operation_id"));
   if(name.equals("finish_upload")){byte[] b=Base64.decode(a.getString("base64"),Base64.NO_WRAP);check(b.length>1048576);writes[0]++;JSONObject result=Mcp.obj("state","pending","operation_id",a.getString("operation_id"));receipts.put(a.getString("operation_id"),result);return result;}
   return Mcp.obj("limit",a.optInt("limit"));
  }};
  WorkspaceMcp ws=new WorkspaceMcp(bk,"workspace-1","doc-1",true);
  rejected(()->ws.call("search",Mcp.obj("query","x","workspace_id","wrong")));
  check(ws.call("search",Mcp.obj("query","x")).getInt("limit")==25);
  rejected(()->ws.call("get_job",Mcp.obj("job_id","job-2")));
  ws.call("recognize",Mcp.obj()); check(ws.call("get_job",Mcp.obj("job_id","job-1")).getString("state").equals("done"));
  android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(768,768,android.graphics.Bitmap.Config.ARGB_8888);
  int[] pixels=new int[768*768];Random random=new Random(4);for(int i=0;i<pixels.length;i++)pixels[i]=0xff000000|random.nextInt(0x1000000);bitmap.setPixels(pixels,0,768,0,0,768,768);
  java.io.ByteArrayOutputStream stream=new java.io.ByteArrayOutputStream();check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream));bitmap.recycle();byte[] data=stream.toByteArray();check(data.length>1048576);
  StringBuilder sha=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(data))sha.append(String.format(Locale.ROOT,"%02x",b&255));
  for(int offset=0;offset<data.length;offset+=262144){
   byte[] chunk=Arrays.copyOfRange(data,offset,Math.min(data.length,offset+262144)); JSONObject a=Mcp.obj("upload_id","u1","offset",offset,"total_bytes",data.length,"sha256",sha.toString(),"mime_type","image/png","data",Base64.encodeToString(chunk,Base64.NO_WRAP));
   check(ws.call("put_chunk",a).getInt("next_offset")==offset+chunk.length);
   check(ws.call("put_chunk",a).getInt("next_offset")==offset+chunk.length);
  }
  JSONObject f=Mcp.obj("upload_id","u1","operation_id","op1","expected_revision",1);
  ws.call("finish_upload",f);ws.call("finish_upload",f);check(writes[0]==1);
  rejected(()->ws.call("finish_upload",Mcp.obj("upload_id","u1","operation_id","op1","expected_revision",2)));ws.close();
  rejected(()->ws.call("search",Mcp.obj("query","x")));
  WorkspaceMcp ro=new WorkspaceMcp(bk,"workspace-1","doc-1",false);
  check(!ro.recognizes("propose_patch"));rejected(()->ro.call("finish_upload",f));
  final int[] legacyCalls={0};
  Mcp.WorkspaceTarget target=new Mcp.WorkspaceTarget(){
   public WorkspaceMcp workspace(){return ro;}
   public String list()throws Exception{legacyCalls[0]++;return "{}";}
   public android.graphics.Bitmap preview(){legacyCalls[0]++;return null;}
   public String propose(String name,JSONObject a){legacyCalls[0]++;return "bad";}
   public String status(){legacyCalls[0]++;return "bad";}
  };
  Mcp scoped=new Mcp(target);
  try{
   String toolList=scoped.tools().toString();check(toolList.contains("read_blocks")&&!toolList.contains("read_page")&&!toolList.contains("preview_page")&&!toolList.contains("replace_text")&&!toolList.contains("propose_patch"));
   for(String name:new String[]{"read_page","preview_page","replace_text","add_text","delete_layer","change_status"}){
    JSONObject q=Mcp.obj("jsonrpc","2.0","id",1,"method","tools/call","params",Mcp.obj("name",name,"arguments",Mcp.obj("revision",scoped.rev,"id",0,"text","unauthorized")));
    check(scoped.rpc(q).getJSONObject("result").getBoolean("isError"));
   }
   check(legacyCalls[0]==0);
  }finally{scoped.close();}
  Mcp page=new Mcp(new Mcp.Target(){
   public String list(){legacyCalls[0]++;return "{}";}
   public android.graphics.Bitmap preview(){return null;}
   public String propose(String name,JSONObject a){return "pending";}
   public String status(){return "ready";}
  });
  try{
   String toolList=page.tools().toString();check(toolList.contains("read_page")&&!toolList.contains("read_blocks"));
   JSONObject q=Mcp.obj("jsonrpc","2.0","id",1,"method","tools/call","params",Mcp.obj("name","read_page","arguments",Mcp.obj()));
   check(!page.rpc(q).getJSONObject("result").optBoolean("isError")&&legacyCalls[0]==1);
  }finally{page.close();}
 }
}
