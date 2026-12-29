package studio.paper.workspace;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.UUID;

/** Transactional, app-private immutable source and canonical content store. */
public final class PaperStore extends SQLiteOpenHelper {
 private final Context context;
 private final File vault;
 public PaperStore(Context c) { this(c,"paper-workspace.db"); }
 // Test-only named database is useful for isolated migration and process-reopen probes.
 PaperStore(Context c,String dbName) {
  super(c.getApplicationContext(),dbName,null,1);
  context=c.getApplicationContext();
  vault=new File(context.getFilesDir(),"paper-originals");
 }
 @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
 @Override public void onCreate(SQLiteDatabase db){
  db.execSQL("CREATE TABLE workspaces(workspace_id TEXT PRIMARY KEY, created_at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE sources(source_id TEXT PRIMARY KEY, workspace_id TEXT NOT NULL REFERENCES workspaces(workspace_id), uri TEXT NOT NULL, UNIQUE(workspace_id,uri))");
  db.execSQL("CREATE TABLE versions(version_id TEXT PRIMARY KEY, source_id TEXT NOT NULL REFERENCES sources(source_id), workspace_id TEXT NOT NULL REFERENCES workspaces(workspace_id), uri TEXT NOT NULL, name TEXT NOT NULL,mime TEXT NOT NULL,sha256 TEXT NOT NULL,local_path TEXT NOT NULL,page_count INTEGER NOT NULL CHECK(page_count>0),byte_count INTEGER NOT NULL,created_at INTEGER NOT NULL, UNIQUE(workspace_id,sha256))");
  db.execSQL("CREATE TABLE pages(version_id TEXT NOT NULL REFERENCES versions(version_id),page INTEGER NOT NULL,page_id TEXT NOT NULL UNIQUE,crop TEXT,rotation INTEGER,transform TEXT,PRIMARY KEY(version_id,page))");
  db.execSQL("CREATE TABLE fragments(fragment_id TEXT PRIMARY KEY,version_id TEXT NOT NULL,page INTEGER NOT NULL,engine TEXT NOT NULL,engine_version TEXT NOT NULL,original_text TEXT NOT NULL,confidence REAL,reading_order INTEGER NOT NULL,rects TEXT NOT NULL,FOREIGN KEY(version_id,page) REFERENCES pages(version_id,page))");
  db.execSQL("CREATE TABLE anchors(anchor_id TEXT PRIMARY KEY,version_id TEXT NOT NULL,page INTEGER NOT NULL,rects TEXT NOT NULL,original_text TEXT NOT NULL,context TEXT NOT NULL,char_start INTEGER NOT NULL,char_end INTEGER NOT NULL,offset_encoding TEXT NOT NULL DEFAULT 'UTF-16',FOREIGN KEY(version_id,page) REFERENCES pages(version_id,page))");
  db.execSQL("CREATE TABLE blocks(block_id TEXT PRIMARY KEY,workspace_id TEXT NOT NULL REFERENCES workspaces(workspace_id),parent_id TEXT REFERENCES blocks(block_id),position INTEGER NOT NULL DEFAULT 0,type TEXT NOT NULL DEFAULT 'paragraph',original_text TEXT NOT NULL,text TEXT NOT NULL,author TEXT NOT NULL,status TEXT NOT NULL,revision INTEGER NOT NULL,created_at INTEGER NOT NULL,updated_at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE block_anchors(block_id TEXT NOT NULL REFERENCES blocks(block_id),anchor_id TEXT NOT NULL REFERENCES anchors(anchor_id),PRIMARY KEY(block_id,anchor_id))");
  db.execSQL("CREATE TABLE revisions(block_id TEXT NOT NULL REFERENCES blocks(block_id),revision INTEGER NOT NULL,text TEXT NOT NULL,author TEXT NOT NULL,status TEXT NOT NULL,updated_at INTEGER NOT NULL,PRIMARY KEY(block_id,revision))");
  db.execSQL("CREATE TABLE operations(operation_id TEXT PRIMARY KEY,block_id TEXT NOT NULL REFERENCES blocks(block_id),signature TEXT NOT NULL,result TEXT NOT NULL,updated_at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE jobs(job_id TEXT PRIMARY KEY,version_id TEXT NOT NULL REFERENCES versions(version_id),kind TEXT NOT NULL,state TEXT NOT NULL,next_page INTEGER NOT NULL,detail TEXT,updated_at INTEGER NOT NULL)");
  db.execSQL("CREATE INDEX versions_workspace ON versions(workspace_id,created_at)");
  db.execSQL("CREATE INDEX blocks_workspace ON blocks(workspace_id,status,position)");
  db.execSQL("CREATE INDEX anchors_page ON anchors(version_id,page)");
  db.execSQL("CREATE INDEX fragments_page ON fragments(version_id,page,reading_order)");
 }
 @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){throw new IllegalStateException("Unsupported workspace migration "+oldVersion+" → "+newVersion);}
 private static String id(){return UUID.randomUUID().toString();}
 private static long now(){return System.currentTimeMillis();}
 private static void require(boolean ok,String problem){if(!ok)throw new IllegalArgumentException(problem);}
 private static String str(String s,String what){require(s!=null&&!s.isEmpty(),what+" is required");return s;}
 private static ContentValues values(Object... pairs){
  ContentValues v=new ContentValues();
  for(int i=0;i<pairs.length;i+=2){String k=(String)pairs[i];Object x=pairs[i+1];if(x==null)v.putNull(k);else if(x instanceof String)v.put(k,(String)x);else if(x instanceof Integer)v.put(k,(Integer)x);else if(x instanceof Long)v.put(k,(Long)x);else if(x instanceof Double)v.put(k,(Double)x);else throw new IllegalArgumentException(k);}
  return v;
 }
 private static JSONObject row(Cursor c)throws JSONException{
  JSONObject o=new JSONObject();
  for(int i=0;i<c.getColumnCount();i++){
   String k=c.getColumnName(i);
   switch(c.getType(i)){
    case Cursor.FIELD_TYPE_NULL:o.put(k,JSONObject.NULL);break;
    case Cursor.FIELD_TYPE_INTEGER:o.put(k,c.getLong(i));break;
    case Cursor.FIELD_TYPE_FLOAT:o.put(k,c.getDouble(i));break;
    default:o.put(k,c.getString(i));
   }
  }
  return o;
 }
 private static JSONObject one(SQLiteDatabase db,String sql,String... binds)throws JSONException{
  try(Cursor c=db.rawQuery(sql,binds)){return c.moveToFirst()?row(c):null;}
 }
 private static JSONArray all(SQLiteDatabase db,String sql,String... binds)throws JSONException{
  JSONArray out=new JSONArray();try(Cursor c=db.rawQuery(sql,binds)){while(c.moveToNext())out.put(row(c));}return out;
 }
 private static JSONObject get(SQLiteDatabase db,String table,String key,String id)throws JSONException{
  JSONObject v=one(db,"SELECT * FROM "+table+" WHERE "+key+"=?",id);
  if(v==null)throw new IllegalArgumentException("Not found: "+id);return v;
 }
 private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b){int i=x&255;s.append(Character.forDigit(i>>>4,16)).append(Character.forDigit(i&15,16));}return s.toString();}
 private static String sha(File f)throws Exception {
  MessageDigest d=MessageDigest.getInstance("SHA-256");
  try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}
  return hex(d.digest());
 }
 public JSONObject importSource(String workspaceId,Uri uri,String name,String mime,int pageCount)throws Exception{
  str(uri.toString(),"uri");
  try(InputStream in=context.getContentResolver().openInputStream(uri)){
   if(in==null)throw new IOException("Original unavailable: "+uri);
   return importSource(workspaceId,uri.toString(),name,mime,pageCount,in);
  }catch(SecurityException e){throw new IOException("Source permission revoked",e);}
 }
 public JSONObject importSource(String workspaceId,String uri,String name,String mime,int pageCount,File file)throws Exception{
  try(InputStream in=new FileInputStream(file)){return importSource(workspaceId,uri,name,mime,pageCount,in);}
 }
 // Caller owns input. Page count is determined by the validated rendering/parser layer.
 public synchronized JSONObject importSource(String workspaceId,String uri,String name,String mime,int pageCount,InputStream in)throws Exception{
  str(workspaceId,"workspace_id");str(uri,"uri");str(name,"name");str(mime,"mime");require(pageCount>0,"Invalid page count");
  if(!vault.isDirectory()&&!vault.mkdirs())throw new IOException("Cannot create source vault");
  File temp=File.createTempFile("import-",".tmp",vault);String hash;long size=0;
  try{
   MessageDigest d=MessageDigest.getInstance("SHA-256");
   try(FileOutputStream out=new FileOutputStream(temp)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Import cancelled");out.write(b,0,n);d.update(b,0,n);size+=n;}out.getFD().sync();}
   if(size==0)throw new IOException("Empty source");
   hash=hex(d.digest());File dest=new File(vault,hash);
   SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
   try{
    JSONObject found=one(db,"SELECT * FROM versions WHERE workspace_id=? AND sha256=?",workspaceId,hash);
    if(!dest.isFile()){
     if(!temp.renameTo(dest))throw new IOException("Cannot commit original copy");
    }else if(!hash.equals(sha(dest)))throw new IOException("Managed original integrity failure");
    if(found!=null){
     if(found.getInt("page_count")!=pageCount)throw new IOException("Source page count mismatch");
     found.put("reused",true);db.setTransactionSuccessful();return found;
    }
    db.insertWithOnConflict("workspaces",null,values("workspace_id",workspaceId,"created_at",now()),SQLiteDatabase.CONFLICT_IGNORE);
    JSONObject source=one(db,"SELECT * FROM sources WHERE workspace_id=? AND uri=?",workspaceId,uri);
    String sid=source==null?id():source.getString("source_id"),vid=id();
    if(source==null)db.insertOrThrow("sources",null,values("source_id",sid,"workspace_id",workspaceId,"uri",uri));
    db.insertOrThrow("versions",null,values("version_id",vid,"source_id",sid,"workspace_id",workspaceId,"uri",uri,"name",name,"mime",mime,"sha256",hash,"local_path",dest.getAbsolutePath(),"page_count",pageCount,"byte_count",size,"created_at",now()));
    for(int p=0;p<pageCount;p++)db.insertOrThrow("pages",null,values("version_id",vid,"page",p,"page_id",id()));
    JSONObject result=get(db,"versions","version_id",vid);result.put("reused",false);db.setTransactionSuccessful();return result;
   }finally{db.endTransaction();}
  }finally{if(temp.exists())temp.delete();}
 }
 public synchronized JSONObject startJob(String versionId,String kind)throws Exception{
  getVersion(versionId);str(kind,"kind");SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject active=one(db,"SELECT * FROM jobs WHERE version_id=? AND kind=? AND state IN ('running','paused') ORDER BY updated_at DESC LIMIT 1",versionId,kind);
   if(active!=null){db.setTransactionSuccessful();return active;}
   String jid=id();db.insertOrThrow("jobs",null,values("job_id",jid,"version_id",versionId,"kind",kind,"state","running","next_page",0,"updated_at",now()));
   JSONObject out=get(db,"jobs","job_id",jid);db.setTransactionSuccessful();return out;
  }finally{db.endTransaction();}
 }
 public JSONObject getJob(String jobId)throws Exception{return get(getReadableDatabase(),"jobs","job_id",jobId);}
 public synchronized JSONObject updateJob(String jobId,int expectedPage,int nextPage,String state,String detail)throws Exception{
  require("running".equals(state)||"paused".equals(state)||"cancelled".equals(state)||"complete".equals(state)||"failed".equals(state),"Unknown job state");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject j=get(db,"jobs","job_id",jobId);JSONObject v=get(db,"versions","version_id",j.getString("version_id"));require(nextPage>=expectedPage&&nextPage<=v.getInt("page_count"),"Invalid checkpoint");require(!"complete".equals(state)||nextPage==v.getInt("page_count"),"Incomplete recognition job");
   require(j.getInt("next_page")==expectedPage,"Stale job checkpoint");
   String before=j.getString("state");require("running".equals(before)||"paused".equals(before)||"failed".equals(before),"Job is terminal");
   db.update("jobs",values("next_page",nextPage,"state",state,"detail",detail,"updated_at",now()),"job_id=?",new String[]{jobId});
   JSONObject result=get(db,"jobs","job_id",jobId);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
 public JSONObject getVersion(String versionId)throws Exception{return get(getReadableDatabase(),"versions","version_id",versionId);}
 public JSONArray listVersions(String workspaceId)throws Exception{return all(getReadableDatabase(),"SELECT * FROM versions WHERE workspace_id=? ORDER BY created_at DESC,version_id",workspaceId);}
 public File openOriginal(String versionId)throws Exception{
  JSONObject v=getVersion(versionId);String hash=v.getString("sha256");File f=new File(vault,hash);
  if(!f.isFile())throw new FileNotFoundException("Managed original is missing");
  if(!hash.equals(sha(f)))throw new IOException("Managed original integrity failure");
  return f;
 }
 private static JSONArray validateRects(JSONArray a)throws JSONException {
  require(a!=null&&a.length()>0,"At least one region is required");
  JSONArray canonical=new JSONArray();
  for(int i=0;i<a.length();i++){JSONArray r=a.getJSONArray(i);require(r.length()==4,"Region must have four coordinates");JSONArray box=new JSONArray();double[] b=new double[4];for(int j=0;j<4;j++){b[j]=r.getDouble(j);require(!Double.isNaN(b[j])&&!Double.isInfinite(b[j])&&b[j]>=0&&b[j]<=1,"Region outside unrotated crop");box.put(b[j]);}require(b[0]<b[2]&&b[1]<b[3],"Empty region");canonical.put(box);}
  return canonical;
 }
 public JSONObject getPage(String versionId,int page)throws Exception{
  JSONObject p=one(getReadableDatabase(),"SELECT * FROM pages WHERE version_id=? AND page=?",versionId,String.valueOf(page));
  require(p!=null,"Unknown page");return p;
 }
 public void setPageGeometry(String versionId,int page,JSONArray crop,int rotation,JSONArray transform)throws Exception{
  require(crop!=null&&crop.length()==4&&transform!=null&&transform.length()==6,"Invalid page geometry");
  require(rotation==0||rotation==90||rotation==180||rotation==270,"Invalid rotation");
  for(int i=0;i<crop.length();i++)require(Double.isFinite(crop.getDouble(i)),"Invalid crop value");
  for(int i=0;i<transform.length();i++)require(Double.isFinite(transform.getDouble(i)),"Invalid transform value");
  require(crop.getDouble(2)>crop.getDouble(0)&&crop.getDouble(3)>crop.getDouble(1),"Empty crop");
  require(getWritableDatabase().update("pages",values("crop",crop.toString(),"rotation",rotation,"transform",transform.toString()),"version_id=? AND page=?",new String[]{versionId,String.valueOf(page)})==1,"Missing page");
 }
 // Replace one recognition batch atomically. Original confirmed anchors never depend on changing fragment IDs.
 public void replaceFragments(String versionId,int page,String engine,String engineVersion,JSONArray fragments)throws Exception{
  getPage(versionId,page);str(engine,"engine");str(engineVersion,"engine_version");SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   db.delete("fragments","version_id=? AND page=?",new String[]{versionId,String.valueOf(page)});
   for(int i=0;i<fragments.length();i++){
    JSONObject f=fragments.getJSONObject(i);JSONArray rects=validateRects(f.getJSONArray("rects"));Double confidence=f.isNull("confidence")?null:f.getDouble("confidence");
    require(confidence==null||(Double.isFinite(confidence)&&confidence>=0&&confidence<=1),"Invalid confidence");
    String fid=f.has("fragment_id")?str(f.getString("fragment_id"),"fragment_id"):id();
    db.insertOrThrow("fragments",null,values("fragment_id",fid,"version_id",versionId,"page",page,"engine",engine,"engine_version",engineVersion,"original_text",f.getString("original_text"),"confidence",confidence,"reading_order",i,"rects",rects.toString()));
   }
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 public JSONArray listFragments(String versionId,int page)throws Exception{return all(getReadableDatabase(),"SELECT * FROM fragments WHERE version_id=? AND page=? ORDER BY reading_order",versionId,String.valueOf(page));}
 public synchronized JSONObject saveAnchor(String versionId,int page,JSONArray rects,String original,String context,int charStart,int charEnd)throws Exception{
  getPage(versionId,page);String r=validateRects(rects).toString();require(original!=null&&context!=null,"Original and context required");require((charStart==-1&&charEnd==-1)||(charStart>=0&&charEnd>=charStart),"Invalid UTF-16 offsets");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject found=one(db,"SELECT * FROM anchors WHERE version_id=? AND page=? AND rects=? AND original_text=? AND context=? AND char_start=? AND char_end=?",versionId,String.valueOf(page),r,original,context,String.valueOf(charStart),String.valueOf(charEnd));
   if(found!=null){db.setTransactionSuccessful();return found;}
   String aid=id();db.insertOrThrow("anchors",null,values("anchor_id",aid,"version_id",versionId,"page",page,"rects",r,"original_text",original,"context",context,"char_start",charStart,"char_end",charEnd));
   JSONObject o=get(db,"anchors","anchor_id",aid);db.setTransactionSuccessful();return o;
  }finally{db.endTransaction();}
 }
 public JSONObject getAnchor(String anchorId)throws Exception{return get(getReadableDatabase(),"anchors","anchor_id",anchorId);}
 private static void snapshot(SQLiteDatabase db,JSONObject b)throws JSONException{
  db.insertOrThrow("revisions",null,values("block_id",b.getString("block_id"),"revision",b.getLong("revision"),"text",b.getString("text"),"author",b.getString("author"),"status",b.getString("status"),"updated_at",b.getLong("updated_at")));
 }
 public JSONObject createDraft(String workspaceId,String author,String original,JSONArray anchorIds)throws Exception{
  require(original!=null,"Original required");str(workspaceId,"workspace");str(author,"author");SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   db.insertWithOnConflict("workspaces",null,values("workspace_id",workspaceId,"created_at",now()),SQLiteDatabase.CONFLICT_IGNORE);
   String bid=id();db.insertOrThrow("blocks",null,values("block_id",bid,"workspace_id",workspaceId,"original_text",original,"text",original,"author",author,"status","draft","revision",1,"created_at",now(),"updated_at",now()));
   if(anchorIds!=null)for(int i=0;i<anchorIds.length();i++){String a=anchorIds.getString(i);JSONObject x=one(db,"SELECT v.workspace_id FROM anchors a JOIN versions v ON v.version_id=a.version_id WHERE a.anchor_id=?",a);require(x!=null&&workspaceId.equals(x.getString("workspace_id")),"Unknown or foreign workspace anchor");db.insertWithOnConflict("block_anchors",null,values("block_id",bid,"anchor_id",a),SQLiteDatabase.CONFLICT_IGNORE);}
   JSONObject b=get(db,"blocks","block_id",bid);snapshot(db,b);db.setTransactionSuccessful();return b;
  }finally{db.endTransaction();}
 }
 public JSONObject getBlock(String blockId)throws Exception{return get(getReadableDatabase(),"blocks","block_id",blockId);}
 public JSONArray listBlocks(String workspaceId,boolean confirmedOnly)throws Exception{return all(getReadableDatabase(),"SELECT * FROM blocks WHERE workspace_id=?"+(confirmedOnly?" AND status='confirmed'":" AND status!='discarded'")+" ORDER BY position,created_at,block_id",workspaceId);}
 public JSONArray getSources(String blockId)throws Exception{return all(getReadableDatabase(),"SELECT a.*,v.workspace_id,v.sha256,v.name,v.mime FROM block_anchors b JOIN anchors a ON b.anchor_id=a.anchor_id JOIN versions v ON a.version_id=v.version_id WHERE b.block_id=? ORDER BY a.page,a.char_start,a.anchor_id",blockId);}
 public JSONArray getHistory(String blockId)throws Exception{return all(getReadableDatabase(),"SELECT * FROM revisions WHERE block_id=? ORDER BY revision",blockId);}
 public JSONObject editBlock(String blockId,long expectedRevision,String text,String author,String operationId)throws Exception{require(text!=null,"Text required");str(author,"author");return change(blockId,expectedRevision,text,author,operationId,"edit");}
 public JSONObject confirmBlock(String blockId,long expectedRevision,String operationId)throws Exception{return change(blockId,expectedRevision,null,null,operationId,"confirm");}
 public JSONObject removeDraft(String blockId,long expectedRevision,String operationId)throws Exception{return change(blockId,expectedRevision,null,null,operationId,"discard");}
 private synchronized JSONObject change(String blockId,long expectedRevision,String text,String author,String op,String action)throws Exception{
  boolean confirm="confirm".equals(action),discard="discard".equals(action);
  str(op,"operation_id");require(expectedRevision>0,"Invalid revision");
  String signature=new JSONArray().put(blockId).put(expectedRevision).put(action).put(text==null?JSONObject.NULL:text).put(author==null?JSONObject.NULL:author).toString();
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject prev=one(db,"SELECT * FROM operations WHERE operation_id=?",op);
   if(prev!=null){require(signature.equals(prev.getString("signature")),"operation_id payload mismatch");JSONObject replay=new JSONObject(prev.getString("result"));replay.put("replayed",true);db.setTransactionSuccessful();return replay;}
   JSONObject b=get(db,"blocks","block_id",blockId);
   long current=b.getLong("revision");
   if(current!=expectedRevision){JSONObject conflict=new JSONObject().put("result","conflict").put("current",b).put("expected_revision",expectedRevision);db.setTransactionSuccessful();return conflict;}
   if(confirm||discard)require("draft".equals(b.getString("status")),"Only drafts can be confirmed or discarded");else require(!"discarded".equals(b.getString("status")),"Discarded draft");
   db.update("blocks",values("revision",current+1,"text",confirm||discard?b.getString("text"):text,"author",confirm||discard?b.getString("author"):author,"status",confirm?"confirmed":discard?"discarded":b.getString("status"),"updated_at",now()),"block_id=? AND revision=?",new String[]{blockId,String.valueOf(current)});
   JSONObject result=get(db,"blocks","block_id",blockId);snapshot(db,result);result.put("result","applied");
   db.insertOrThrow("operations",null,values("operation_id",op,"block_id",blockId,"signature",signature,"result",result.toString(),"updated_at",now()));
   db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
}
