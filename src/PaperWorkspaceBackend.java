package studio.paper.workspace;

import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/** One immutable source version is the authorization boundary. A block with no
 * source anchor, or with even one anchor outside this grant, is not shared. */
final class PaperWorkspaceBackend implements WorkspaceMcp.Backend {
 interface Host {
  JSONArray selectedIds()throws Exception;
  void confirm(String operationId,String title,JSONObject safePreview,Runnable approve,Runnable reject)throws Exception;
  JSONObject recognizePage(String versionId,int page)throws Exception;
  // Optional UI refresh after backend committed the selected drafts. No extra writes.
  default JSONObject approveSelection(JSONObject result)throws Exception{return result;}
  JSONObject approveAttachment(JSONObject args)throws Exception;
  JSONObject approveExport(JSONObject args)throws Exception;
  default String documentRevision()throws Exception{return "";}
  default void revoked(){}
 }
 private final PaperStore store;
 private final String workspace,version;
 private final Host host;
 private final ExecutorService work=Executors.newSingleThreadExecutor();
 private final ExecutorService recognition=Executors.newSingleThreadExecutor();
 private final Map<String,JSONObject> receipts=new HashMap<>();
 private final Map<String,String> fingerprints=new HashMap<>();
 private final Set<String> running=new HashSet<>();
 private volatile boolean revoked;
 PaperWorkspaceBackend(PaperStore store,String workspaceId,String versionId,Host host)throws Exception{
  this.store=Objects.requireNonNull(store);workspace=WorkspaceMcp.identifier(workspaceId);version=WorkspaceMcp.identifier(versionId);this.host=Objects.requireNonNull(host);
  if(!workspace.equals(store.getVersion(version).getString("workspace_id")))throw new SecurityException("foreign version");
 }
 private void active(){if(revoked)throw new SecurityException("grant revoked");}
 private void scope(JSONObject a)throws JSONException{
  active();if(!workspace.equals(a.getString("workspace_id"))||!version.equals(a.getString("document_id")))throw new SecurityException("outside grant");
 }
 private JSONObject versionInfo()throws Exception{
  JSONObject r=store.getVersion(version);
  return Mcp.obj("document_id",version,"source_id",r.getString("source_id"),"name",r.getString("name"),"mime",r.getString("mime"),"sha256",r.getString("sha256"),"page_count",r.getInt("page_count"),"byte_count",r.getLong("byte_count"),"document_revision",documentRevision());
 }
 private boolean allowed(JSONObject b)throws Exception{
  if(!workspace.equals(b.getString("workspace_id"))||"discarded".equals(b.getString("status")))return false;
  JSONArray a=store.getSources(b.getString("block_id"));if(a.length()==0)return false;
  for(int i=0;i<a.length();i++)if(!version.equals(a.getJSONObject(i).getString("version_id")))return false;
  return true;
 }
 private JSONObject block(String id)throws Exception{
  JSONObject b=store.getBlock(WorkspaceMcp.identifier(id));if(!allowed(b))throw new SecurityException("block outside grant");return b;
 }
 private String clip(String s,int max){
  if(s.length()<=max)return s;int at=max;
  if(at>0&&Character.isHighSurrogate(s.charAt(at-1)))at--;
  return s.substring(0,at);
 }
 private JSONObject safeBlock(JSONObject b,int max)throws Exception{
  String text=b.getString("text"),original=b.getString("original_text");
  JSONObject o=Mcp.obj("block_id",b.getString("block_id"),"revision",b.getLong("revision"),"status",b.getString("status"),"type",b.getString("type"),"text",clip(text,max),"original_text",clip(original,max),"truncated",text.length()>max||original.length()>max);
  return o;
 }
 private JSONObject safeAnchor(JSONObject a,int max)throws Exception{
  String original=a.getString("original_text"),context=a.getString("context");
  return Mcp.obj("anchor_id",a.getString("anchor_id"),"version_id",version,"page",a.getInt("page"),"rects",new JSONArray(a.getString("rects")),"original_text",clip(original,max),"context",clip(context,max),"char_start",a.getInt("char_start"),"char_end",a.getInt("char_end"),"offset_encoding",a.getString("offset_encoding"),"sha256",a.getString("sha256"),"truncated",original.length()>max||context.length()>max);
 }
 private JSONObject safeFragment(JSONObject f)throws Exception{
  String original=f.getString("original_text");
  JSONArray allRects=new JSONArray(f.getString("rects")),rects=new JSONArray();for(int i=0;i<Math.min(128,allRects.length());i++)rects.put(allRects.get(i));
  JSONObject item=Mcp.obj("fragment_id",f.getString("fragment_id"),"version_id",version,"page",f.getInt("page"),"rects",rects,"original_text",clip(original,4096),"confidence",f.opt("confidence"),"reading_order",f.getInt("reading_order"),"engine",f.getString("engine"),"engine_version",f.getString("engine_version"),"truncated",original.length()>4096||allRects.length()>128);
  if(f.has("layout_kind")){JSONArray all=f.getJSONArray("child_word_ids"),children=new JSONArray();for(int i=0;i<Math.min(128,all.length());i++)children.put(all.get(i));item.put("layout_kind",f.getString("layout_kind")).put("quality",f.optString("quality")).put("fallback",f.optString("fallback")).put("child_word_ids",children).put("child_words_truncated",all.length()>128);}return item;
 }
 private int start(JSONObject a)throws Exception{
  String c=a.optString("cursor","");if(c.isEmpty())return 0;
  if(!c.matches("[0-9]{1,8}"))throw new IllegalArgumentException("cursor");return Integer.parseInt(c);
 }
 private JSONObject page(JSONArray all,JSONObject a)throws Exception{
  int from=start(a),limit=Math.min(a.optInt("limit",25),50);
  if(from>all.length())throw new IllegalArgumentException("cursor");
  JSONArray rows=new JSONArray();int to=Math.min(all.length(),from+limit);
  for(int i=from;i<to;i++)rows.put(all.get(i));
  return Mcp.obj("items",rows,"next_cursor",to<all.length()?String.valueOf(to):JSONObject.NULL,"truncated",to<all.length());
 }
 private List<JSONObject> blocks(JSONObject a,boolean search)throws Exception{
  List<JSONObject> out=new ArrayList<>();JSONArray ids=a.optJSONArray("block_ids");
  String query=a.optString("query","").toLowerCase(Locale.ROOT);
  if(ids!=null&&ids.length()>0){Set<String> seen=new HashSet<>();for(int i=0;i<ids.length();i++){String id=ids.getString(i);if(seen.add(id))out.add(block(id));}}
  else {JSONArray all=store.listBlocks(workspace,false);for(int i=0;i<all.length();i++){if(revoked)throw new SecurityException("revoked");JSONObject b=all.getJSONObject(i);if(allowed(b)&&(!search||b.getString("text").toLowerCase(Locale.ROOT).contains(query)))out.add(b);}}
  return out;
 }
 private JSONObject readBlocks(JSONObject a,boolean search)throws Exception{
  List<JSONObject> bs=blocks(a,search);int from=start(a),limit=Math.min(a.optInt("limit",25),50);
  if(from>bs.size())throw new IllegalArgumentException("cursor");int to=Math.min(bs.size(),from+limit);
  JSONArray items=new JSONArray();for(int i=from;i<to;i++)items.put(safeBlock(bs.get(i),4096));
  return Mcp.obj("items",items,"next_cursor",to<bs.size()?String.valueOf(to):JSONObject.NULL,"truncated",to<bs.size());
 }
 private JSONObject selectableLayout(JSONObject g)throws Exception{
  String kind=g.getString("kind"),id=g.getString("layout_id");
  if(!Arrays.asList("line","paragraph","heading","cell","row","list","caption","block").contains(kind))return null;
  if(!id.matches("[a-zA-Z0-9_-]{1,128}"))return null;
  JSONArray rects=g.getJSONArray("rects");String text=g.getString("raw_text");
  if(rects.length()==0||text.trim().isEmpty())return null;
  return Mcp.obj("fragment_id",id,"page",g.getInt("page"),"rects",rects.toString(),"original_text",text,"confidence",JSONObject.NULL,"reading_order",g.getInt("reading_order"),"engine","layout","engine_version","1","layout_kind",kind,"quality",clip(g.optString("quality"),256),"fallback",clip(g.optString("fallback"),512),"child_word_ids",g.getJSONArray("child_word_ids"));
 }
 private Map<String,JSONObject> findFragments(Set<String> wanted)throws Exception{
  Map<String,JSONObject> out=new HashMap<>();int pages=store.getVersion(version).getInt("page_count");
  for(int p=0;p<pages;p++){active();JSONArray rows=store.listFragments(version,p);for(int i=0;i<rows.length();i++){JSONObject f=rows.getJSONObject(i);String id=f.getString("fragment_id");if(wanted.contains(id)&&out.put(id,f)!=null)throw new IllegalStateException("ambiguous candidate ID");}
   JSONArray layouts=store.getPageLayout(version,p);for(int i=0;i<layouts.length();i++){JSONObject f=selectableLayout(layouts.getJSONObject(i));if(f!=null){String id=f.getString("fragment_id");if(wanted.contains(id)&&out.put(id,f)!=null)throw new IllegalStateException("ambiguous candidate ID");}}
  }
  if(out.size()!=wanted.size())throw new SecurityException("unknown or stale fragment");return out;
 }
 private long documentRevision()throws Exception{
  MessageDigest d=MessageDigest.getInstance("SHA-256");JSONObject v=store.getVersion(version);
  d.update((version+"\n"+v.getString("sha256")+"\n"+v.getInt("page_count")+"\n"+host.documentRevision()).getBytes(StandardCharsets.UTF_8));
  JSONArray all=store.listBlocks(workspace,false);for(int i=0;i<all.length();i++){JSONObject row=all.getJSONObject(i);if(allowed(row)){d.update(row.toString().getBytes(StandardCharsets.UTF_8));d.update((byte)0);d.update(store.getSources(row.getString("block_id")).toString().getBytes(StandardCharsets.UTF_8));d.update((byte)0);}}
  byte[] h=d.digest();long r=0;for(int i=0;i<6;i++)r=(r<<8)|(h[i]&255);return r;
 }
 private long selectionRevision()throws Exception{
  MessageDigest d=MessageDigest.getInstance("SHA-256");int pages=store.getVersion(version).getInt("page_count");
  for(int p=0;p<pages;p++){active();d.update(store.listFragments(version,p).toString().getBytes(StandardCharsets.UTF_8));d.update((byte)0);d.update(store.getPageLayout(version,p).toString().getBytes(StandardCharsets.UTF_8));d.update((byte)0);}
  byte[] b=d.digest();long value=0;for(int i=0;i<6;i++)value=(value<<8)|(b[i]&255);return value;
 }
 private JSONObject selection(JSONObject a)throws Exception{
  long revision=selectionRevision();
  JSONArray selected=host.selectedIds();Set<String> chosen=new LinkedHashSet<>();
  if(selected!=null)for(int i=0;i<selected.length();i++)chosen.add(WorkspaceMcp.identifier(selected.getString(i)));
  int pages=store.getVersion(version).getInt("page_count"),from=start(a),limit=Math.min(a.optInt("limit",25),50),index=0;
  JSONArray items=new JSONArray();boolean more=false;String view=a.optString("view","words");if(!Arrays.asList("words","layout").contains(view))throw new IllegalArgumentException("view");
  outer:for(int p=0;p<pages;p++){
   active();JSONArray rows=view.equals("layout")?store.getPageLayout(version,p):store.listFragments(version,p);for(int i=0;i<rows.length();i++){
    JSONObject f=view.equals("layout")?selectableLayout(rows.getJSONObject(i)):rows.getJSONObject(i);if(f==null)continue;if(index++<from)continue;
    if(items.length()>=limit){more=true;break outer;}
    JSONObject safe=safeFragment(f);boolean isSelected=chosen.contains(f.getString("fragment_id"));JSONArray children=f.optJSONArray("child_word_ids");
    if(children!=null&&children.length()>0){isSelected=true;for(int child=0;child<children.length();child++)if(!chosen.contains(children.getString(child))){isSelected=false;break;}}
    safe.put("selected",isSelected);items.put(safe);
   }
  }
  if(index<from)throw new IllegalArgumentException("cursor");
  if(revision!=selectionRevision())throw new IllegalStateException("recognition batch changed; reread");
  return Mcp.obj("items",items,"view",view,"revision",revision,"document_revision",documentRevision(),"selected_count",chosen.size(),"next_cursor",more?String.valueOf(from+items.length()):JSONObject.NULL,"truncated",more);
 }
 private JSONObject context(JSONObject a)throws Exception{
  int budget=a.optInt("budget",8000);List<JSONObject> bs=blocks(a,true);JSONArray rows=new JSONArray();boolean truncated=false;
  String query=a.optString("query","");JSONArray ids=a.optJSONArray("block_ids");
  if(ids!=null&&ids.length()>0&& !query.isEmpty()){
   Set<String> seen=new HashSet<>();for(JSONObject b:bs)seen.add(b.getString("block_id"));
   JSONObject q=Mcp.obj("query",query);for(JSONObject b:blocks(q,true))if(seen.add(b.getString("block_id")))bs.add(b);
  }
  for(JSONObject b:bs){
   int available=budget-rows.toString().length()-100;if(available<128){truncated=true;break;}
   JSONObject item=safeBlock(b,Math.min(4096,available/4));
   JSONArray source=store.getSources(b.getString("block_id")),refs=new JSONArray();
   for(int i=0;i<source.length();i++){JSONObject x=source.getJSONObject(i);refs.put(Mcp.obj("anchor_id",x.getString("anchor_id"),"version_id",version,"page",x.getInt("page")));if(refs.toString().length()>Math.max(32,available/3)){refs.remove(refs.length()-1);item.put("sources_truncated",true);truncated=true;break;}}
   item.put("sources",refs);
   if(rows.toString().length()+item.toString().length()+100>budget){truncated=true;break;}
   if(item.getBoolean("truncated"))truncated=true;rows.put(item);
  }
  JSONObject out=Mcp.obj("blocks",rows,"budget_chars",budget,"truncated",truncated);
  if(out.toString().length()>budget)throw new IllegalArgumentException("budget too small");
  return out;
 }
 private JSONObject job(String id)throws Exception{
  JSONObject j=store.getJob(id);if(!version.equals(j.getString("version_id")))throw new SecurityException("job outside grant");
  return Mcp.obj("job_id",id,"state",j.getString("state"),"next_page",j.getInt("next_page"),"page_count",store.getVersion(version).getInt("page_count"));
 }
 private JSONObject recognize(JSONObject a)throws Exception{
  final int count=store.getVersion(version).getInt("page_count");final SortedSet<Integer> requested=new TreeSet<>();JSONArray ar=a.optJSONArray("page_indices");
  if(ar==null||ar.length()==0){for(int i=0;i<count;i++)requested.add(i);}else for(int i=0;i<ar.length();i++){int p=ar.getInt(i);if(p<0||p>=count)throw new IllegalArgumentException("page");requested.add(p);}
  String kind="mcp-recognize-"+hash(requested.toString());
  JSONObject j=store.startJob(version,kind);String id=j.getString("job_id");int begin=j.getInt("next_page");
  synchronized(running){if(running.add(id))recognition.execute(()->{
   int page=begin;
   try{
    JSONObject current=store.getJob(id);if("paused".equals(current.getString("state")))store.updateJob(id,page,page,"running",null);
    for(;page<count;page++){
     active();current=store.getJob(id);if("cancelled".equals(current.getString("state")))return;
     JSONObject recognized=requested.contains(page)?host.recognizePage(version,page):null;
     active();
     // Recognition may be expensive; only hold the database transaction for the validated result,
     // layout hierarchy, and checkpoint. A failure must not replace a previous valid page.
     synchronized(store){
      android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();db.beginTransaction();
      try{
       active();current=store.getJob(id);if("cancelled".equals(current.getString("state")))return;
       if(current.getInt("next_page")!=page)throw new IllegalStateException("recognition checkpoint changed");
       if(recognized!=null){
        store.replaceFragments(version,page,recognized.getString("engine"),recognized.getString("engine_version"),recognized.getJSONArray("fragments"));
        JSONArray layout=recognized.optJSONArray("layout");
        if(recognized.has("layout")&&layout==null)throw new IllegalArgumentException("invalid layout");
        if(layout!=null)store.replacePageLayout(version,page,layout);
       }
       store.updateJob(id,page,page+1,page+1==count?"complete":"running",null);
       db.setTransactionSuccessful();
      }finally{db.endTransaction();}
     }
    }
   }catch(Exception ex){try{JSONObject now=store.getJob(id);if("running".equals(now.getString("state")))store.updateJob(id,now.getInt("next_page"),now.getInt("next_page"),revoked?"paused":"failed",revoked?null:"recognition failed");}catch(Exception ignored){}}
   finally{synchronized(running){running.remove(id);}}
  });}
  return job(id);
 }
 private JSONObject cancel(JSONObject a)throws Exception{
  String id=a.getString("job_id");JSONObject j=job(id);if(Arrays.asList("running","paused","failed").contains(j.getString("state"))){int p=store.getJob(id).getInt("next_page");store.updateJob(id,p,p,"cancelled",null);}
  return job(id);
 }
 private static String hash(String x)throws Exception{return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(x.getBytes(StandardCharsets.UTF_8)),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);}
 private JSONObject status(String id)throws Exception{
  synchronized(receipts){JSONObject r=receipts.get(id);if(r==null)throw new SecurityException("unknown receipt");return new JSONObject(r.toString());}
 }
 private void receipt(String id,String state,JSONObject record){
  try{synchronized(receipts){receipts.put(id,Mcp.obj("operation_id",id,"state",state,"result",record==null?JSONObject.NULL:record));}}catch(Exception ignored){}
 }
 private JSONObject durablePatch(JSONObject a)throws Exception{
  String op=a.getString("operation_id"),bid=a.getString("block_id");block(bid);
  try(android.database.Cursor c=store.getReadableDatabase().rawQuery("SELECT block_id,signature,result FROM operations WHERE operation_id=?",new String[]{op})){
   if(!c.moveToFirst())return null;
   String signature=new JSONArray().put(bid).put(a.getLong("expected_revision")).put("edit").put(a.getString("text")).put("agent").toString();
   if(!bid.equals(c.getString(0))||!signature.equals(c.getString(1)))throw new IllegalArgumentException("operation ID reused");
   JSONObject result=new JSONObject(c.getString(2));return safeBlock(result,4096);
  }
 }
 private String selectionSignature(JSONObject a)throws Exception{return new JSONArray().put("selection").put(version).put(a.getLong("expected_revision")).put(a.getJSONArray("candidate_ids")).put(a.optString("reason","")).toString();}
 private JSONObject durableSelection(JSONObject a)throws Exception{
  String op=a.getString("operation_id");try(android.database.Cursor c=store.getReadableDatabase().rawQuery("SELECT block_id,signature,result FROM operations WHERE operation_id=?",new String[]{op})){
   if(!c.moveToFirst())return null;block(c.getString(0));if(!selectionSignature(a).equals(c.getString(1)))throw new IllegalArgumentException("operation ID reused");
   JSONObject out=new JSONObject(c.getString(2));JSONArray rows=out.getJSONArray("blocks");for(int i=0;i<rows.length();i++)block(rows.getJSONObject(i).getString("block_id"));return out;
  }
 }
 private JSONObject applySelection(JSONObject a)throws Exception{
  synchronized(store){android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();db.beginTransaction();try{
   active();JSONObject replay=durableSelection(a);if(replay!=null){db.setTransactionSuccessful();return replay;}
   long rev=selectionRevision();if(rev!=a.getLong("expected_revision"))return Mcp.obj("state","conflict","current_revision",rev);
   JSONArray ids=a.getJSONArray("candidate_ids"),rows=new JSONArray();Set<String> seen=new LinkedHashSet<>();for(int i=0;i<ids.length();i++)if(!seen.add(ids.getString(i)))throw new IllegalArgumentException("duplicate fragment");
   Map<String,JSONObject> fs=findFragments(seen);for(String id:seen){JSONObject f=fs.get(id);String original=f.getString("original_text");
    JSONObject anchor=store.saveAnchor(version,f.getInt("page"),new JSONArray(f.getString("rects")),original,"",-1,-1);
    JSONObject draft=store.createDraft(workspace,"agent",original,new JSONArray().put(anchor.getString("anchor_id")));rows.put(safeBlock(draft,4096));}
   if(rows.length()==0)throw new IllegalArgumentException("empty selection");JSONObject result=Mcp.obj("blocks",rows);
   android.content.ContentValues record=new android.content.ContentValues();record.put("operation_id",a.getString("operation_id"));record.put("block_id",rows.getJSONObject(0).getString("block_id"));record.put("signature",selectionSignature(a));record.put("result",result.toString());record.put("updated_at",System.currentTimeMillis());db.insertOrThrow("operations",null,record);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}}
 }
 private boolean external(String name){return name.equals("finish_upload")||name.equals("export_document");}
 private String externalSignature(String name,JSONObject a)throws Exception{
  JSONArray sig=new JSONArray().put(name).put(version).put(a.getLong("expected_revision"));
  if(name.equals("finish_upload"))sig.put(a.getString("upload_id")).put(a.getString("sha256")).put(a.getString("mime_type")).put(a.getInt("total_bytes"));
  else sig.put(a.getString("format"));
  return sig.toString();
 }
 private JSONObject externalReceipt(JSONObject row)throws Exception{
  String state=row.getString("state");Object value=row.opt("result");JSONObject result=null;
  if(value instanceof JSONObject)result=(JSONObject)value;
  else if(value instanceof String&&!((String)value).isEmpty())result=new JSONObject((String)value);
  return Mcp.obj("operation_id",row.getString("operation_id"),"state","done".equals(state)?"applied":"applying".equals(state)?"ambiguous":state,"result",result==null?JSONObject.NULL:result);
 }
 private JSONObject persisted(String name,JSONObject a)throws Exception{
  JSONObject row=store.getWorkspaceOperation(version,a.getString("operation_id"));
  if(row==null)return null;if(!externalSignature(name,a).equals(row.getString("signature")))throw new IllegalArgumentException("operation ID reused");return externalReceipt(row);
 }
 private JSONObject safeExternalResult(String name,JSONObject result,JSONObject args)throws Exception{
  if(name.equals("finish_upload")){
   String id=result.getString("attachment_id"),sourceId=result.getString("source_version_id"),bid=result.getString("block_id");
   JSONObject source=store.getVersion(sourceId),draft=store.getBlock(bid);
   if(!workspace.equals(source.getString("workspace_id"))||!workspace.equals(draft.getString("workspace_id"))||!args.getString("attachment_id").equals(id)||!args.getString("sha256").equals(source.getString("sha256")))throw new SecurityException("attachment receipt mismatch");
   JSONArray anchors=store.getSources(bid);boolean attached=false;for(int i=0;i<anchors.length();i++)if(sourceId.equals(anchors.getJSONObject(i).getString("version_id")))attached=true;if(!attached)throw new IllegalStateException("attachment draft has no source");
   return Mcp.obj("status","stored","attachment_id",id,"source_version_id",sourceId,"block_id",bid,"sha256",source.getString("sha256"));
  }
  if(!args.getString("format").equals(result.getString("format"))||result.getLong("bytes")<=0)throw new IllegalStateException("export receipt mismatch");
  return Mcp.obj("status","prepared_on_device","document_id",WorkspaceMcp.identifier(result.getString("document_id")),"format",result.getString("format"),"bytes",result.getLong("bytes"),"revision",result.getLong("revision"));
 }
 private JSONObject applyExternal(String name,JSONObject a)throws Exception{
  String op=a.getString("operation_id"),sig=externalSignature(name,a);
  synchronized(store){
   active();if(store.getOperation(op)!=null)throw new IllegalArgumentException("operation ID belongs to another action");JSONObject prior=persisted(name,a);if(prior!=null)return prior;
   long rev=documentRevision();if(rev!=a.getLong("expected_revision"))return Mcp.obj("operation_id",op,"state","conflict","current_revision",rev);
   JSONObject claim=store.beginWorkspaceOperation(version,op,sig);
   if(claim.optBoolean("replayed")||!"applying".equals(claim.getString("state")))return externalReceipt(claim);
   if(name.equals("finish_upload"))a.put("attachment_id",UUID.nameUUIDFromBytes((version+":"+op).getBytes(StandardCharsets.UTF_8)).toString());
   android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();boolean attachment=name.equals("finish_upload");
   try{
    // The export snapshot must be stable throughout generation as well as attachments.
    db.beginTransaction();
    try{
     active();if(documentRevision()!=a.getLong("expected_revision")){JSONObject row=store.completeWorkspaceOperation(version,op,sig,"cancelled",Mcp.obj("reason","revision conflict"));db.setTransactionSuccessful();return externalReceipt(row);}
     JSONObject result=attachment?host.approveAttachment(a):host.approveExport(a);
     active();JSONObject safe=safeExternalResult(name,result,a);
     JSONObject done=store.completeWorkspaceOperation(version,op,sig,"done",safe);
     db.setTransactionSuccessful();return externalReceipt(done);
    }finally{db.endTransaction();}
   }catch(Exception e){
    // External output can already exist if storage failed after writing. Retain claiming receipt
    // if finalization fails: never retry automatically after an ambiguous result.
    JSONObject row=store.completeWorkspaceOperation(version,op,sig,"failed",Mcp.obj("reason","approval action failed; verify on device before another request"));
    return externalReceipt(row);
   }
  }
 }
 @Override public JSONObject lookupReceipt(String id)throws Exception{
  active();JSONObject row=store.getWorkspaceOperation(version,id);if(row!=null)return externalReceipt(row);
  JSONObject op=store.getOperation(id);if(op==null)return null;
  block(op.getString("block_id"));JSONObject result=new JSONObject(op.getString("result"));
  // Other store operation types may involve other source versions. Do not expose arbitrary results.
  String signature=op.getString("signature");JSONArray s=new JSONArray(signature);
  if(s.length()>=3&&"edit".equals(s.optString(2))){return Mcp.obj("operation_id",id,"state","applied","result",safeBlock(result,4096));}
  if("selection".equals(s.optString(0))&&version.equals(s.optString(1))){JSONArray rows=result.getJSONArray("blocks");for(int i=0;i<rows.length();i++)block(rows.getJSONObject(i).getString("block_id"));return Mcp.obj("operation_id",id,"state","applied","result",result);}
  return null;
 }
 private JSONObject proposal(String name,JSONObject a)throws Exception{
  final String op=a.getString("operation_id");final JSONObject preview=new JSONObject(a.toString());preview.remove("base64");
  if(external(name)){
   if(store.getOperation(op)!=null)throw new IllegalArgumentException("operation ID belongs to another action");
   JSONObject prior=persisted(name,a);if(prior!=null){synchronized(receipts){receipts.put(op,prior);}return prior;}
   long rev=documentRevision();if(rev!=a.getLong("expected_revision"))return Mcp.obj("operation_id",op,"state","conflict","current_revision",rev);
  }
  if(!external(name)&&store.getWorkspaceOperation(version,op)!=null)throw new IllegalArgumentException("operation ID belongs to another action");
  if(name.equals("propose_patch")){
   JSONObject prior=durablePatch(a);if(prior!=null){receipt(op,"applied",prior);return status(op);}
   JSONObject b=block(a.getString("block_id"));
   if(b.getLong("revision")!=a.getLong("expected_revision"))return Mcp.obj("operation_id",op,"state","conflict","current",safeBlock(b,4096));
   preview.put("current",clip(b.getString("text"),4096));preview.put("text",clip(a.getString("text"),64000));
  }
  if(name.equals("propose_selection")){
   JSONObject prior=durableSelection(a);if(prior!=null){receipt(op,"applied",prior);return status(op);}
   long revision=selectionRevision();if(revision!=a.getLong("expected_revision"))return Mcp.obj("operation_id",op,"state","conflict","current_revision",revision);
   JSONArray ids=a.getJSONArray("candidate_ids");if(ids.length()==0)throw new IllegalArgumentException("empty selection");Set<String> seen=new LinkedHashSet<>();for(int i=0;i<ids.length();i++)if(!seen.add(ids.getString(i)))throw new IllegalArgumentException("duplicate fragment");
   Map<String,JSONObject> f=findFragments(seen);JSONArray items=new JSONArray();for(String id:seen)items.put(safeFragment(f.get(id)));preview.put("candidates",items);
  }
  final String signature=hash(external(name)?externalSignature(name,a):name+":"+a.toString());
  synchronized(receipts){String old=fingerprints.get(op);if(old!=null){if(!old.equals(signature))throw new IllegalArgumentException("operation reuse");return status(op);}if(receipts.size()>=1024)throw new IllegalStateException("receipt capacity");fingerprints.put(op,signature);receipt(op,"pending",null);}
  Runnable reject=()->{synchronized(receipts){try{if("pending".equals(status(op).getString("state")))receipt(op,"rejected",null);}catch(Exception ignored){}}};
  Runnable approve=()->{
   synchronized(receipts){try{if(revoked||!"pending".equals(status(op).getString("state")))return;receipt(op,"applying",null);}catch(Exception e){return;}}
   try{work.execute(()->{
    try{
     active();JSONObject result;
     switch(name){
      case "propose_patch":
       block(a.getString("block_id"));result=store.editBlock(a.getString("block_id"),a.getLong("expected_revision"),a.getString("text"),"agent",op);
       if("conflict".equals(result.optString("result"))){receipt(op,"conflict",safeBlock(result.getJSONObject("current"),4096));return;}
       result=safeBlock(result,4096);break;
      case "propose_selection":
       Set<String> ids=new HashSet<>();JSONArray candidates=a.getJSONArray("candidate_ids");for(int i=0;i<candidates.length();i++)ids.add(candidates.getString(i));findFragments(ids);result=applySelection(a);if("conflict".equals(result.optString("state"))){receipt(op,"conflict",result);return;}
       try{host.approveSelection(result);}catch(Exception ignored){}break;
      case "finish_upload":case "export_document":result=applyExternal(name,a);synchronized(receipts){receipts.put(op,result);}return;
      default:throw new IllegalArgumentException("unsupported proposal");
     }
     if(result==null)throw new IllegalStateException("missing result");
     receipt(op,"applied",result);
    }catch(Exception e){receipt(op,"failed",null);}
   });}catch(RejectedExecutionException ex){receipt(op,"revoked",null);}
  };
  try{host.confirm(op,name,preview,approve,reject);}catch(Exception e){receipt(op,"failed",null);}
  return status(op);
 }
 @Override public JSONObject call(String name,JSONObject a)throws Exception{
  scope(a);
  switch(name){
   case "list_documents": return page(new JSONArray().put(versionInfo()),a);
   case "get_selection":return selection(a);
   case "read_blocks":return readBlocks(a,false);
   case "get_sources":{JSONObject b=block(a.getString("block_id"));JSONArray src=store.getSources(b.getString("block_id")),items=new JSONArray();
    int from=start(a),limit=Math.min(a.optInt("limit",25),50);if(from>src.length())throw new IllegalArgumentException("cursor");
    int to=Math.min(src.length(),from+limit);for(int i=from;i<to;i++)items.put(safeAnchor(src.getJSONObject(i),2048));return Mcp.obj("items",items,"next_cursor",to<src.length()?String.valueOf(to):JSONObject.NULL,"truncated",to<src.length());}
   case "search":return readBlocks(a,true);
   case "get_context":return context(a);
   case "recognize":return recognize(a);
   case "get_job":return job(a.getString("job_id"));
   case "cancel_job":return cancel(a);
   case "change_status":{String id=a.getString("operation_id");synchronized(receipts){if(receipts.containsKey(id))return status(id);}JSONObject row=lookupReceipt(id);if(row==null)throw new SecurityException("unknown receipt");return row;}
   case "propose_patch":case "propose_selection":case "finish_upload":case "export_document":return proposal(name,a);
   default:throw new IllegalArgumentException("unsupported operation");
  }
 }
 @Override public void revoke(){revoked=true;work.shutdownNow();recognition.shutdownNow();synchronized(receipts){for(String id:new ArrayList<>(receipts.keySet()))if("pending".equals(receipts.get(id).optString("state")))receipt(id,"revoked",null);}host.revoked();}
}
