package studio.paper.workspace;
import android.app.AlertDialog;
import android.graphics.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.util.*;

/** Bridges an explicitly selected immutable document to the real workspace store/UI. */
final class PaperAgentHost implements PaperWorkspaceBackend.Host {
 final Home home;final PaperStore store;final String ws,version;
 volatile boolean active=true;
 PaperAgentHost(Home h,String workspace,String version){home=h;store=h.intake.store;ws=workspace;this.version=version;}
 private void check(){if(!active||!version.equals(home.intake.versionId))throw new SecurityException("授权已撤销或页面已更改");}
 public JSONArray selectedIds()throws Exception{
  check();HashSet<String> selected=new HashSet<>();
  JSONArray rows=store.listBlocks(ws,false);int pageCount=store.getVersion(version).getInt("page_count");
  for(int p=0;p<pageCount;p++){
   JSONArray fs=store.listFragments(version,p);
   for(int j=0;j<rows.length();j++){
    JSONObject b=rows.getJSONObject(j);JSONArray anchors=store.getSources(b.getString("block_id"));
    for(int a=0;a<anchors.length();a++){
     JSONObject anchor=anchors.getJSONObject(a);if(!version.equals(anchor.optString("version_id"))||anchor.optInt("page")!=p)continue;
     JSONArray rects=new JSONArray(anchor.getString("rects"));
     for(int i=0;i<fs.length();i++){
      JSONObject f=fs.getJSONObject(i);JSONArray fr=new JSONArray(f.getString("rects"));
      boolean matched=false;
      for(int x=0;x<rects.length();x++)for(int y=0;y<fr.length();y++)if(PaperIntake.rect(rects.getJSONArray(x)).contains(PaperIntake.rect(fr.getJSONArray(y)).centerX(),PaperIntake.rect(fr.getJSONArray(y)).centerY()))matched=true;
      if(matched)selected.add(f.getString("fragment_id"));
     }
    }
   }
  }
  return new JSONArray(selected);
 }
 public void confirm(String op,String title,JSONObject safePreview,Runnable approve,Runnable reject){
  home.runOnUiThread(()->{
   try{check();}catch(Exception e){reject.run();return;}
   String text=safePreview.toString();
   new AlertDialog.Builder(home).setTitle(title).setMessage(text.length()>3000?text.substring(0,3000)+"…":text)
    .setOnCancelListener(d->reject.run()).setNegativeButton("拒绝",(d,i)->reject.run())
    .setPositiveButton("确认",(d,i)->{try{check();approve.run();}catch(Exception e){reject.run();}}).show();
  });
 }
 public JSONObject recognizePage(String requested,int page)throws Exception{
  check();if(!version.equals(requested))throw new SecurityException("文档不在当前授权");
  JSONObject v=store.getVersion(version);File pdf=home.intake.displayFile(v,null);Bitmap bitmap=null;
  try{
   bitmap=PaperPdfEdit.render(pdf,page);
   PaperRecognition.Page data=PaperRecognitionBatch.recognizePage(pdf,page,bitmap);
   store.setPageGeometry(version,page,new JSONArray().put(data.cropX).put(data.cropY).put(data.cropX+data.cropWidth).put(data.cropY+data.cropHeight),data.rotation,
     new JSONArray().put(1.0/data.cropWidth).put(0).put(0).put(-1.0/data.cropHeight).put(-data.cropX/data.cropWidth).put(1.0+data.cropY/data.cropHeight));
   JSONArray fragments=new JSONArray();
   for(PaperRecognition.Word w:data.words){
    String id=UUID.nameUUIDFromBytes((version+":"+page+":"+w.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    fragments.put(new JSONObject().put("fragment_id",id).put("original_text",w.text).put("confidence",Float.isNaN(w.confidence)||w.confidence<0?JSONObject.NULL:w.confidence).put("rects",new JSONArray().put(PaperIntake.rect(w.rect))));
   }
   check();return new JSONObject().put("engine","hybrid").put("engine_version","1").put("fragments",fragments).put("layout",data.layoutJson(version));
  }finally{if(bitmap!=null)bitmap.recycle();}
 }
 public JSONObject approveSelection(JSONObject result){home.runOnUiThread(()->{if(active)home.intake.refresh();});return result;}
 public JSONObject approveAttachment(JSONObject args)throws Exception{
  check();String id=WorkspaceMcp.identifier(args.getString("attachment_id"));String mime=args.getString("mime_type");
  byte[] bytes=Base64.decode(args.getString("base64"),Base64.NO_WRAP);
  if(bytes.length!=args.getInt("total_bytes"))throw new IOException("附件大小不符");
  JSONObject v=store.importSource(ws,"paper-attachment:"+id,id+("image/png".equals(mime)?".png":".jpg"),mime,1,new ByteArrayInputStream(bytes));
  String newId=v.getString("version_id");File raw=store.openOriginal(newId);File view=PaperSourceView.pdf(home,raw,mime);try{home.intake.displayFile(v,view);}finally{if(!view.equals(raw))view.delete();}
  JSONArray region=new JSONArray().put(0).put(0).put(1).put(1);JSONObject anchor=store.saveRegionAnchor(newId,0,new JSONArray().put(region),"","",-1,-1,region,null);
  JSONObject draft=store.createDraft(ws,"agent","",new JSONArray().put(anchor.getString("anchor_id")));
  check();return new JSONObject().put("status","stored").put("attachment_id",id).put("source_version_id",newId).put("block_id",draft.getString("block_id")).put("sha256",v.getString("sha256"));
 }
 public JSONObject approveExport(JSONObject args)throws Exception{
  check();JSONArray all=store.listBlocks(ws,true),ids=new JSONArray();
  for(int i=0;i<all.length();i++){
   JSONObject b=all.getJSONObject(i);JSONArray a=store.getSources(b.getString("block_id"));boolean ok=a.length()>0;
   for(int j=0;j<a.length();j++)ok&=version.equals(a.getJSONObject(j).optString("version_id"));
   if(ok)ids.put(b.getString("block_id"));
  }
  if(ids.length()==0)throw new IOException("没有本授权文档的已确认摘录");
  PaperEditor.Document d=PaperEditor.Document.fromStore(home.composerRoot(ws),store,ws,"AI 复习讲义",ids);
  String kind=args.getString("format");long length;
  if("pdf".equals(kind))length=d.currentPdf().length();
  else if("md".equals(kind))length=d.currentMd().length();
  else{File file=new File(d.directory,"export-"+UUID.randomUUID()+".zip");try(OutputStream out=new FileOutputStream(file)){d.exportBundle(out);}length=file.length();}
  check();home.runOnUiThread(()->home.msg("已生成讲义，在「讲义」中打开并导出"));
  return new JSONObject().put("status","prepared_on_device").put("document_id",d.id).put("format",kind).put("bytes",length).put("revision",d.revision());
 }
 public void revoked(){active=false;}
}
