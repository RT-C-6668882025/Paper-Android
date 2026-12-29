package studio.paper.workspace;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Runs on Android instrumentation using an injected local folder provider; does not claim actual SAF/cloud-provider testing. */
final class PaperSyncProbe {
 static final class FilesFolder implements PaperSync.Folder{
  final File dir;int failAfter=-1;boolean revoked=false;
  FilesFolder(File dir)throws IOException{this.dir=dir;if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("directory");}
  public List<PaperSync.Entry> list()throws Exception{
   if(revoked)throw new SecurityException("simulated revoked access");
   File[] files=dir.listFiles();if(files==null)throw new IOException("list");
   ArrayList<PaperSync.Entry> result=new ArrayList<>();for(File f:files)result.add(new PaperSync.Entry(f.getName(),f.getName()));return result;
  }
  public InputStream read(PaperSync.Entry item)throws Exception{if(revoked)throw new SecurityException("simulated revoke");PaperSync.safe(item.key);return new FileInputStream(new File(dir,item.key));}
  public PaperSync.Entry putNew(String name,String mime,InputStream data)throws Exception{
   if(revoked)throw new SecurityException("simulated revoke");PaperSync.safe(name);File f=new File(dir,name);
   if(!f.createNewFile())throw new IOException("immutable file conflict");
   try(OutputStream out=new FileOutputStream(f)){
    if(failAfter==0){byte[] small=new byte[32];int n=data.read(small);if(n>0)out.write(small,0,n);throw new IOException("simulated interrupted/disk full write");}
    PaperSync.copy(data,out);
   }
   if(failAfter>0)failAfter--;return new PaperSync.Entry(name,name);
  }
 }
 static void require(boolean value,String message){if(!value)throw new AssertionError("PaperSync: "+message);}
 static void run(Context context)throws Exception{
  File dir=new File(context.getCacheDir(),"paper-sync-probe-"+UUID.randomUUID());
  PaperEditor.Document d=new PaperEditor.Document(new File(dir,"local"),"doc","sync","initial");
  FilesFolder cloud=new FilesFolder(new File(dir,"provider"));
  JSONObject first=PaperSync.sync(cloud,d);require(first.getString("state").equals("complete"),"publish first revision");
  require(PaperSync.inspect(cloud,d.id).getLong("revision")==0,"validated first manifest");
  int initialCount=cloud.list().size();
  require(PaperSync.sync(cloud,d).getString("state").equals("complete")&&cloud.list().size()==initialCount,"repeat idempotence");
  d.save(0,"second version");
  cloud.failAfter=2;
  require(PaperSync.sync(cloud,d).getString("state").equals("failed"),"partial writes fail");
  require(PaperSync.inspect(cloud,d.id).getLong("revision")==0,"prior complete unaffected");
  File recovery=PaperSync.recoverBundle(cloud,d);try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new FileInputStream(recovery))){java.util.zip.ZipEntry item;boolean recovered=false;while((item=zip.getNextEntry())!=null)if(item.getName().equals("document.md")){require(new String(PaperSync.readBounded(zip,1024),StandardCharsets.UTF_8).equals("initial"),"recovered previous real bundle");recovered=true;}require(recovered,"previous bundle has Markdown");}finally{recovery.delete();}
  require(PaperSync.readStatus(d).getString("state").equals("failed"),"durable failed state");
  cloud.failAfter=3;
  require(PaperSync.sync(cloud,d).getString("state").equals("failed"),"partial manifest fails");
  JSONObject inspect=PaperSync.inspect(cloud,d.id);require(inspect.getLong("revision")==0&&inspect.getJSONArray("incomplete_manifests").length()>0,"ignore partial publication");
  cloud.failAfter=-1;
  JSONObject second=PaperSync.sync(cloud,d);require(second.getString("state").equals("complete")&&PaperSync.inspect(cloud,d.id).getLong("revision")==1,"retry publishes latest");
  cloud.revoked=true;require(PaperSync.sync(cloud,d).getString("state").equals("failed"),"revocation retains local content");
  require(d.markdown().equals("second version"),"local unaffected");cloud.revoked=false;
  PaperEditor.Document stale=new PaperEditor.Document(new File(dir,"other"),"doc","sync","stale");
  require(PaperSync.sync(cloud,stale).getString("state").equals("conflict"),"older divergent local version rejected");
  JSONObject manifest=PaperSync.inspect(cloud,d.id).getJSONObject("manifest");
  String name=manifest.getJSONObject("files").getJSONObject("md").getString("name");
  File edited=new File(cloud.dir,name);
  try(OutputStream out=new FileOutputStream(edited)){out.write("external human correction".getBytes(StandardCharsets.UTF_8));}
  JSONObject after=PaperSync.inspect(cloud,d.id);require(after.getLong("revision")==0&&after.getJSONArray("external_edits").length()==1,"externally edited MD classified; previous validated revision recovered");
  require(PaperSync.sync(cloud,d).getString("state").equals("conflict"),"external edit blocks publication");
  JSONArray conflicts=d.listConflicts();require(conflicts.length()==1&&conflicts.getJSONObject(0).getString("markdown").equals("external human correction"),"external text preserved");
  require(d.markdown().equals("second version"),"published local not overwritten");
  PaperSync.sync(cloud,d);require(d.listConflicts().length()==1,"retry does not duplicate conflict");
  require(new String(java.nio.file.Files.readAllBytes(edited.toPath()),StandardCharsets.UTF_8).equals("external human correction"),"remote modified file not overwritten");
  android.util.Log.i("PaperSyncProbe","manifest integrity and interruption/revocation/external-edit tests passed (file-backed provider)");
 }
}
