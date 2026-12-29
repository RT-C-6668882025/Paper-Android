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
 interface ImportFault {void hit(String stage)throws IOException;}
 private ImportFault importFault;
 // Package-private deterministic failpoint injection. Production never sets a hook.
 synchronized void setImportFault(ImportFault hook){importFault=hook;}
 void importPoint(String step)throws IOException{if(importFault!=null)importFault.hit(step);}
 static final class SourceFailure extends IOException {final String code;SourceFailure(String code,String message){super(message);this.code=code;}SourceFailure(String code,String message,Throwable cause){super(message,cause);this.code=code;}}
 public static String userError(Throwable error){
  for(Throwable t=error;t!=null;t=t.getCause()){
   if(t instanceof SourceFailure)return t.getMessage();
   if(t instanceof android.database.sqlite.SQLiteFullException||(t instanceof android.system.ErrnoException&&((android.system.ErrnoException)t).errno==android.system.OsConstants.ENOSPC))return "存储空间不足；原有资料及记录仍保留，请释放空间后重试";
   if(t instanceof InterruptedIOException||t instanceof java.util.concurrent.CancellationException||t instanceof InterruptedException)return "已取消或中断；已完整保存的版本仍可打开";
   if(t instanceof SecurityException)return "文件权限不足或 PDF 已加密；请重新授权或先解密，再导入";
   if(t instanceof FileNotFoundException)return "原文件已移动、删除或授权失效；已入库的受管原件仍可回查";
  }
  if(error instanceof android.database.sqlite.SQLiteException)return "本地数据库写入失败；请检查空间并重试，已有版本未被覆盖";
  if(error instanceof IOException)return "文件读取或保存失败；请核对格式、存储空间与权限后重试";
  return "操作未能完成；请检查资料格式与权限后重试";
 }
 public PaperStore(Context c) { this(c,"paper-workspace.db"); }
 // Test-only named database is useful for isolated migration and process-reopen probes.
 PaperStore(Context c,String dbName) {
  super(c.getApplicationContext(),dbName,null,6);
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
  db.execSQL("CREATE TABLE revisions(block_id TEXT NOT NULL REFERENCES blocks(block_id),revision INTEGER NOT NULL,text TEXT NOT NULL,author TEXT NOT NULL,status TEXT NOT NULL,parent_id TEXT,position INTEGER NOT NULL,updated_at INTEGER NOT NULL,PRIMARY KEY(block_id,revision))");
  db.execSQL("CREATE TABLE operations(operation_id TEXT PRIMARY KEY,block_id TEXT NOT NULL REFERENCES blocks(block_id),signature TEXT NOT NULL,result TEXT NOT NULL,updated_at INTEGER NOT NULL)");
  db.execSQL("CREATE TABLE block_derivations(block_id TEXT NOT NULL REFERENCES blocks(block_id),input_block_id TEXT NOT NULL REFERENCES blocks(block_id),input_revision INTEGER NOT NULL,PRIMARY KEY(block_id,input_block_id,input_revision))");
  db.execSQL("CREATE TABLE jobs(job_id TEXT PRIMARY KEY,version_id TEXT NOT NULL REFERENCES versions(version_id),kind TEXT NOT NULL,state TEXT NOT NULL,next_page INTEGER NOT NULL,detail TEXT,updated_at INTEGER NOT NULL)");
  addRegionSchema(db);addWorkspaceOperations(db);addPolygonSchema(db);addLayoutSchema(db);addRenditionSchema(db);
  db.execSQL("CREATE INDEX versions_workspace ON versions(workspace_id,created_at)");
  db.execSQL("CREATE INDEX blocks_workspace ON blocks(workspace_id,status,position)");
  db.execSQL("CREATE INDEX anchors_page ON anchors(version_id,page)");
  db.execSQL("CREATE INDEX fragments_page ON fragments(version_id,page,reading_order)");
 }
 private static void addWorkspaceOperations(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS workspace_operations(version_id TEXT NOT NULL REFERENCES versions(version_id),operation_id TEXT NOT NULL,signature TEXT NOT NULL,state TEXT NOT NULL,result TEXT,updated_at INTEGER NOT NULL,PRIMARY KEY(version_id,operation_id))");
 }
 public JSONObject getWorkspaceOperation(String versionId,String operationId)throws Exception{return one(getReadableDatabase(),"SELECT * FROM workspace_operations WHERE version_id=? AND operation_id=?",versionId,operationId);}
 public synchronized JSONObject beginWorkspaceOperation(String versionId,String operationId,String signature)throws Exception{
  str(operationId,"operation_id");str(signature,"signature");SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   get(db,"versions","version_id",versionId);JSONObject r=one(db,"SELECT * FROM workspace_operations WHERE version_id=? AND operation_id=?",versionId,operationId);
   if(r==null){db.insertOrThrow("workspace_operations",null,values("version_id",versionId,"operation_id",operationId,"signature",signature,"state","applying","updated_at",now()));r=one(db,"SELECT * FROM workspace_operations WHERE version_id=? AND operation_id=?",versionId,operationId);}
   else {require(signature.equals(r.getString("signature")),"operation_id payload mismatch");r.put("replayed",true);}
   db.setTransactionSuccessful();return r;
  }finally{db.endTransaction();}
 }
 public synchronized JSONObject completeWorkspaceOperation(String versionId,String operationId,String signature,String state,JSONObject result)throws Exception{
  require("done".equals(state)||"failed".equals(state)||"cancelled".equals(state),"Invalid final operation state");require(result!=null,"Result required");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject r=one(db,"SELECT * FROM workspace_operations WHERE version_id=? AND operation_id=?",versionId,operationId);require(r!=null&&signature.equals(r.getString("signature")),"Unknown or conflicting operation");
   if("applying".equals(r.getString("state")))db.update("workspace_operations",values("state",state,"result",result.toString(),"updated_at",now()),"version_id=? AND operation_id=?",new String[]{versionId,operationId});
   else require(state.equals(r.getString("state"))&&result.toString().equals(r.optString("result")),"Terminal receipt immutable");
   JSONObject out=one(db,"SELECT * FROM workspace_operations WHERE version_id=? AND operation_id=?",versionId,operationId);db.setTransactionSuccessful();return out;
  }finally{db.endTransaction();}
 }
 private static void addRenditionSchema(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS renditions(version_id TEXT PRIMARY KEY REFERENCES versions(version_id),sha256 TEXT NOT NULL,local_path TEXT NOT NULL,byte_count INTEGER NOT NULL CHECK(byte_count>0),created_at INTEGER NOT NULL)");
 }
 /** Stable PDF rendering used for non-PDF originals. Never overwrites referenced bytes. */
 public synchronized JSONObject saveRendition(String versionId,File pdf)throws Exception{
  JSONObject v=getVersion(versionId);require(pdf!=null&&pdf.isFile(),"Rendition file unavailable");
  if(!vault.isDirectory()&&!vault.mkdirs())throw new IOException("Cannot create source vault");
  File temp=File.createTempFile("rendition-",".tmp",vault);long size=0;
  try{
   MessageDigest digest=MessageDigest.getInstance("SHA-256");
   try(InputStream in=new FileInputStream(pdf);FileOutputStream out=new FileOutputStream(temp)){
    byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){out.write(b,0,n);digest.update(b,0,n);size+=n;}out.getFD().sync();
   }
   require(size>0,"Empty rendition");
   String hash=hex(digest.digest());File dest=new File(vault,hash);
   JSONObject recorded=one(getReadableDatabase(),"SELECT * FROM renditions WHERE version_id=?",versionId);
   if(recorded!=null){if(!hash.equals(recorded.getString("sha256")))throw new IOException("Rendition immutable; create a separate source version instead");openRendition(versionId);return recorded;}
   android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(temp,android.os.ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer renderer=null;
   try{renderer=new android.graphics.pdf.PdfRenderer(fd);require(renderer.getPageCount()==v.getInt("page_count"),"Rendition page count mismatch");}
   finally{if(renderer!=null)renderer.close();else fd.close();}
   SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
   try{
    JSONObject existing=one(db,"SELECT * FROM renditions WHERE version_id=?",versionId);
    if(existing!=null){
     if(!hash.equals(existing.getString("sha256")))throw new IOException("Rendition immutable; create a separate source version instead");
     File stable=openRendition(versionId);require(stable!=null,"Rendition missing");
     db.setTransactionSuccessful();return existing;
    }
    if(dest.exists()){if(!dest.isFile()||!hash.equals(sha(dest)))throw new IOException("Rendition integrity failure");}
    else if(!temp.renameTo(dest))throw new IOException("Cannot commit rendition");
    db.insertOrThrow("renditions",null,values("version_id",versionId,"sha256",hash,"local_path",dest.getAbsolutePath(),"byte_count",size,"created_at",now()));
    JSONObject out=one(db,"SELECT * FROM renditions WHERE version_id=?",versionId);db.setTransactionSuccessful();return out;
   }finally{db.endTransaction();}
  }finally{if(temp.exists())temp.delete();}
 }
 public File openRendition(String versionId)throws Exception{
  getVersion(versionId);JSONObject meta=one(getReadableDatabase(),"SELECT * FROM renditions WHERE version_id=?",versionId);if(meta==null)return null;
  String hash=meta.getString("sha256");if(!hash.matches("[a-f0-9]{64}"))throw new IOException("Rendition invalid hash metadata");
  File f=new File(vault,hash);if(!f.isFile()||f.length()!=meta.getLong("byte_count")||!hash.equals(sha(f)))throw new IOException("Managed rendition integrity failure");
  return f;
 }
 private static void addLayoutSchema(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS page_layout(layout_id TEXT PRIMARY KEY,version_id TEXT NOT NULL,page INTEGER NOT NULL,kind TEXT NOT NULL,parent_id TEXT REFERENCES page_layout(layout_id) DEFERRABLE INITIALLY DEFERRED,reading_order INTEGER NOT NULL,rects TEXT NOT NULL,raw_text TEXT NOT NULL,quality TEXT NOT NULL,fallback TEXT NOT NULL,polygon TEXT,metadata TEXT NOT NULL,FOREIGN KEY(version_id,page) REFERENCES pages(version_id,page))");
  db.execSQL("CREATE INDEX IF NOT EXISTS page_layout_page ON page_layout(version_id,page,reading_order)");
  db.execSQL("CREATE TABLE IF NOT EXISTS page_layout_words(layout_id TEXT NOT NULL REFERENCES page_layout(layout_id) ON DELETE CASCADE,fragment_id TEXT NOT NULL REFERENCES fragments(fragment_id) ON DELETE CASCADE,word_order INTEGER NOT NULL,PRIMARY KEY(layout_id,fragment_id),UNIQUE(layout_id,word_order))");
 }
 private static String stableLayoutId(String versionId,int page,String kind,int order,String rects,String raw,String childIds){
  String key=versionId+"\u001f"+page+"\u001f"+kind+"\u001f"+order+"\u001f"+rects+"\u001f"+raw+"\u001f"+childIds;
  return UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
 }
 /** Stores an ordered recognition layout separately from word fragments and user-selected anchors. */
 public synchronized void replacePageLayout(String versionId,int page,JSONArray groups)throws Exception {
  getPage(versionId,page);require(groups!=null&&groups.length()<=25000,"Invalid layout count");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   java.util.LinkedHashMap<String,String> parentIds=new java.util.LinkedHashMap<>();
   java.util.ArrayList<ContentValues> rows=new java.util.ArrayList<>();
   java.util.ArrayList<JSONArray> children=new java.util.ArrayList<>();
   java.util.HashSet<String> kinds=new java.util.HashSet<>(java.util.Arrays.asList("page_metadata","word_geometry","line","paragraph","table","cell","image","column","manual_image","region","heading","row","block","list","caption"));
   for(int i=0;i<groups.length();i++){
    JSONObject g=groups.getJSONObject(i);String kind=g.getString("kind");require(kinds.contains(kind),"Unknown layout kind");
    JSONArray rawRects=g.optJSONArray("rects");if(rawRects==null)rawRects=new JSONArray();
    JSONArray rects="page_metadata".equals(kind)&&rawRects.length()==0?new JSONArray():validateRects(rawRects);
    JSONArray childIds=g.optJSONArray("child_word_ids");if(childIds==null)childIds=new JSONArray();
    require(childIds.length()<=10000,"Too many child words");
    java.util.HashSet<String> seen=new java.util.HashSet<>();
    for(int j=0;j<childIds.length();j++){
     String fid=str(childIds.getString(j),"child_word_id");require(seen.add(fid),"Duplicate layout child word");
     JSONObject f=one(db,"SELECT version_id,page FROM fragments WHERE fragment_id=?",fid);
     require(f!=null&&versionId.equals(f.getString("version_id"))&&page==f.getInt("page"),"Unknown or foreign layout child word");
    }
    String raw=g.optString("raw_text","");require(raw.length()<=1000000,"Layout text too long");
    String quality=g.optString("quality","unknown"),fallback=g.optString("fallback","");
    require(quality.length()<=1024&&fallback.length()<=4096,"Layout quality/fallback too long");
    String layoutId=g.optString("layout_id",g.optString("id",""));
    if(layoutId.isEmpty())layoutId=stableLayoutId(versionId,page,kind,i,rects.toString(),raw,childIds.toString());
    require(layoutId.length()<=512&&!parentIds.containsKey(layoutId),"Duplicate or invalid layout ID");
    String parent=g.isNull("parent_id")?null:g.optString("parent_id",null);if(parent!=null&&parent.isEmpty())parent=null;
    JSONArray polygon=g.optJSONArray("polygon"),canonical=null;
    if(polygon!=null&&polygon.length()>0){
     require(polygon.length()>=3&&polygon.length()<=5000,"Invalid layout polygon");canonical=new JSONArray();
     for(int j=0;j<polygon.length();j++){JSONArray p=polygon.getJSONArray(j);require(p.length()==2,"Polygon point must be [x,y]");double x=p.getDouble(0),y=p.getDouble(1);require(Double.isFinite(x)&&Double.isFinite(y)&&x>=0&&x<=1&&y>=0&&y<=1,"Layout polygon outside source");canonical.put(new JSONArray().put(x).put(y));}
    }
    JSONObject metadata=g.optJSONObject("metadata");if(metadata==null)metadata=new JSONObject();
    String meta=metadata.toString();require(meta.length()<=1000000,"Layout metadata too large");
    parentIds.put(layoutId,parent);children.add(childIds);rows.add(values("layout_id",layoutId,"version_id",versionId,"page",page,"kind",kind,"parent_id",parent,"reading_order",i,"rects",rects.toString(),"raw_text",raw,"quality",quality,"fallback",fallback,"polygon",canonical==null?null:canonical.toString(),"metadata",meta));
   }
   // Validate the hierarchy before destructive replacement.
   for(String layoutId:parentIds.keySet()){
    java.util.HashSet<String> visited=new java.util.HashSet<>();String cursor=layoutId;
    while(cursor!=null){require(parentIds.containsKey(cursor)&&visited.add(cursor),"Missing layout parent or hierarchy cycle");cursor=parentIds.get(cursor);}
   }
   db.delete("page_layout","version_id=? AND page=?",new String[]{versionId,String.valueOf(page)});
   for(int i=0;i<rows.size();i++){ContentValues row=rows.get(i);db.insertOrThrow("page_layout",null,row);JSONArray kids=children.get(i);for(int j=0;j<kids.length();j++)db.insertOrThrow("page_layout_words",null,values("layout_id",row.getAsString("layout_id"),"fragment_id",kids.getString(j),"word_order",j));}
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 public JSONArray getPageLayout(String versionId,int page)throws Exception{
  getPage(versionId,page);SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
  try{
   JSONArray rows=all(db,"SELECT * FROM page_layout WHERE version_id=? AND page=? ORDER BY reading_order",versionId,String.valueOf(page));
   for(int i=0;i<rows.length();i++){
    JSONObject g=rows.getJSONObject(i);JSONArray childIds=new JSONArray();
    try(Cursor r=db.rawQuery("SELECT fragment_id FROM page_layout_words WHERE layout_id=? ORDER BY word_order",new String[]{g.getString("layout_id")})){while(r.moveToNext())childIds.put(r.getString(0));}
    g.put("child_word_ids",childIds).put("rects",new JSONArray(g.getString("rects"))).put("metadata",new JSONObject(g.getString("metadata")));
    if(!g.isNull("polygon"))g.put("polygon",new JSONArray(g.getString("polygon")));
   }
   db.setTransactionSuccessful();return rows;
  }finally{db.endTransaction();}
 }
 private static void addPolygonSchema(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS anchor_polygons(anchor_id TEXT PRIMARY KEY REFERENCES anchor_regions(anchor_id),points TEXT NOT NULL)");
 }
 private static JSONArray canonicalPolygon(JSONArray bounds,JSONArray points)throws JSONException{
  require(bounds!=null,"Mark source rectangle first");require(points!=null&&points.length()>=3&&points.length()<=5000,"Invalid polygon");
  JSONArray canonical=new JSONArray();double area=0;double[] x=new double[points.length()],y=new double[points.length()];
  for(int i=0;i<points.length();i++){
   JSONArray point=points.getJSONArray(i);require(point.length()==2,"Point must have two coordinates");x[i]=point.getDouble(0);y[i]=point.getDouble(1);
   require(Double.isFinite(x[i])&&Double.isFinite(y[i])&&x[i]>=0&&x[i]<=1&&y[i]>=0&&y[i]<=1&&x[i]>=bounds.getDouble(0)-.000001&&x[i]<=bounds.getDouble(2)+.000001&&y[i]>=bounds.getDouble(1)-.000001&&y[i]<=bounds.getDouble(3)+.000001,"Point outside region");
   canonical.put(new JSONArray().put(x[i]).put(y[i]));
  }
  for(int i=0;i<x.length;i++){int j=(i+1)%x.length;area+=x[i]*y[j]-x[j]*y[i];}
  require(Math.abs(area)>1e-10,"Empty polygon");

  return canonical;
 }
 public synchronized void markRegionPolygon(String anchorId,JSONArray points)throws Exception{
  JSONArray canonical=canonicalPolygon(getRegionAnchor(anchorId),points);
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject old=one(db,"SELECT * FROM anchor_polygons WHERE anchor_id=?",anchorId);
   if(old!=null)require(canonical.toString().equals(old.getString("points")),"Region polygon immutable");else db.insertOrThrow("anchor_polygons",null,values("anchor_id",anchorId,"points",canonical.toString()));
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 public JSONArray getRegionPolygon(String anchorId)throws Exception{
  JSONObject row=one(getReadableDatabase(),"SELECT * FROM anchor_polygons WHERE anchor_id=?",anchorId);return row==null?null:new JSONArray(row.getString("points"));
 }
 private static void addRegionSchema(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS anchor_regions(anchor_id TEXT PRIMARY KEY REFERENCES anchors(anchor_id),rect TEXT NOT NULL)");
 }
 @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
  if(oldVersion<2)addRegionSchema(db);
  if(oldVersion<3&&newVersion>=3)addWorkspaceOperations(db);
  if(oldVersion<4&&newVersion>=4)addPolygonSchema(db);
  if(oldVersion<5&&newVersion>=5)addLayoutSchema(db);
  if(oldVersion<6&&newVersion>=6)addRenditionSchema(db);
  if(oldVersion>=1&&newVersion==6)return;
  throw new IllegalStateException("Unsupported workspace migration "+oldVersion+" → "+newVersion);
 }
 Context appContext(){return context;}
 File originalVault(){return vault;}
 public synchronized JSONObject exportWorkspace(String workspaceId,File archive)throws Exception{return PaperStoreArchive.exportWorkspace(this,workspaceId,archive);}
 public synchronized JSONObject restoreWorkspace(File archive,String newWorkspaceId)throws Exception{return PaperStoreArchive.restoreWorkspace(this,archive,newWorkspaceId);}
 public synchronized void markRegionAnchor(String anchorId,JSONArray rect)throws Exception{
  validateRects(new JSONArray().put(rect));SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try {
   JSONObject a=get(db,"anchors","anchor_id",anchorId);JSONArray existing=new JSONArray(a.getString("rects"));
   String canonical=validateRects(new JSONArray().put(rect)).getJSONArray(0).toString();
   boolean found=false;for(int i=0;i<existing.length();i++)if(existing.getJSONArray(i).toString().equals(canonical))found=true;
   require(found,"Region must be part of source anchor, cannot invent coordinates");
   JSONObject old=one(db,"SELECT * FROM anchor_regions WHERE anchor_id=?",anchorId);
   if(old!=null)require(old.getString("rect").equals(canonical),"Region anchor immutable");else db.insertOrThrow("anchor_regions",null,values("anchor_id",anchorId,"rect",canonical));
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 public JSONArray getRegionAnchor(String anchorId)throws Exception{
  JSONObject row=one(getReadableDatabase(),"SELECT * FROM anchor_regions WHERE anchor_id=?",anchorId);
  return row==null?null:new JSONArray(row.getString("rect"));
 }
 public JSONObject getOperation(String operationId)throws Exception{
  return one(getReadableDatabase(),"SELECT * FROM operations WHERE operation_id=?",operationId);
 }
 /** Applies only current fragment IDs of a single immutable source and records receipt atomically.
  * Caller enforces workspace/document/fragment ACL before calling this entry point. */
 public synchronized JSONObject createDraftsForFragments(String versionId,JSONArray fragmentIds,String author,String operationId)throws Exception{
  str(author,"author");str(operationId,"operation_id");require(fragmentIds!=null&&fragmentIds.length()>0&&fragmentIds.length()<=500,"Selection size");
  String sig=new JSONArray().put("selection").put(versionId).put(fragmentIds).put(author).toString();SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject replay=replay(db,operationId,sig);if(replay!=null){db.setTransactionSuccessful();return replay;}
   JSONObject v=get(db,"versions","version_id",versionId);String ws=v.getString("workspace_id");JSONArray out=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
   for(int i=0;i<fragmentIds.length();i++){
    String fid=fragmentIds.getString(i);require(seen.add(fid),"Duplicate fragment");JSONObject f=get(db,"fragments","fragment_id",fid);
    require(versionId.equals(f.getString("version_id")),"Fragment belongs to another source");
    String text=f.getString("original_text");
    JSONObject a=saveAnchor(versionId,f.getInt("page"),new JSONArray(f.getString("rects")),text,text,-1,-1);
    JSONObject b=createDraft(ws,author,text,new JSONArray().put(a.getString("anchor_id")));out.put(b);
   }
   JSONObject result=new JSONObject().put("result","applied").put("blocks",out);receipt(db,operationId,out.getJSONObject(0).getString("block_id"),sig,result);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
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
 static void validateImport(File data,String mime,int pageCount)throws IOException{
  if("application/pdf".equals(mime)){
   try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(data)){
    if(doc.isEncrypted())throw new SourceFailure("ENCRYPTED","PDF 已加密；请先在可信工具中解密再导入");
    if(doc.getNumberOfPages()!=pageCount)throw new SourceFailure("PAGE_COUNT","PDF 页数校验失败；请重新选择原文件");
   }catch(SourceFailure e){throw e;}catch(com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException e){throw new SourceFailure("ENCRYPTED","PDF 已加密；请先解密再导入",e);}catch(IOException|RuntimeException e){throw new SourceFailure("CORRUPT_PDF","PDF 已损坏或格式无效，未写入资料库",e);}
   android.os.ParcelFileDescriptor fd=null;android.graphics.pdf.PdfRenderer renderer=null;
   try{fd=android.os.ParcelFileDescriptor.open(data,android.os.ParcelFileDescriptor.MODE_READ_ONLY);renderer=new android.graphics.pdf.PdfRenderer(fd);if(renderer.getPageCount()!=pageCount)throw new SourceFailure("PAGE_COUNT","PDF 页数校验失败；请重新选择原文件");}
   catch(SourceFailure e){throw e;}catch(SecurityException e){throw new SourceFailure("ENCRYPTED","PDF 已加密；请先解密再导入",e);}catch(IOException|RuntimeException e){throw new SourceFailure("CORRUPT_PDF","PDF 无法正常渲染，未写入资料库",e);}
   finally{if(renderer!=null)renderer.close();else if(fd!=null)fd.close();}
  }else if(mime.startsWith("image/")){
   android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(data.getPath(),opts);
   if(opts.outWidth<=0||opts.outHeight<=0||pageCount!=1)throw new SourceFailure("CORRUPT_IMAGE","图片已损坏或页数无效，未写入资料库");
  }else if(mime.startsWith("text/")){
   java.nio.charset.CharsetDecoder decoder=java.nio.charset.StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
   try(java.io.Reader reader=new InputStreamReader(new FileInputStream(data),decoder)){char[] chars=new char[4096];while(reader.read(chars)!=-1){}}
   catch(java.nio.charset.CharacterCodingException e){throw new SourceFailure("TEXT_ENCODING","文本编码不是有效 UTF-8；请转换编码后重试",e);}
  }else throw new SourceFailure("FORMAT","不支持此文件格式；请选择 PDF、图片、TXT 或 Markdown");
 }
 public JSONObject importSource(String workspaceId,Uri uri,String name,String mime,int pageCount)throws Exception{
  str(uri.toString(),"uri");
  try(InputStream in=context.getContentResolver().openInputStream(uri)){
   if(in==null)throw new SourceFailure("SOURCE_UNAVAILABLE","无法打开原文件；请检查文件是否已移动");
   return importSource(workspaceId,uri.toString(),name,mime,pageCount,in);
  }catch(SecurityException e){throw new SourceFailure("SOURCE_REVOKED","原文件访问权限已撤回，请重新授权；已有受管原件不受影响",e);}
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
   try(FileOutputStream out=new FileOutputStream(temp)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Import cancelled");importPoint("copy");out.write(b,0,n);d.update(b,0,n);size+=n;}importPoint("fsync");out.getFD().sync();}
   if(size==0)throw new SourceFailure("EMPTY","资料为空，无法导入");
   validateImport(temp,mime,pageCount);
   hash=hex(d.digest());File dest=new File(vault,hash);
   SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
   try{
    JSONObject found=one(db,"SELECT * FROM versions WHERE workspace_id=? AND sha256=?",workspaceId,hash);
    importPoint("publish");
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
    JSONObject result=get(db,"versions","version_id",vid);result.put("reused",false);importPoint("before_commit");db.setTransactionSuccessful();return result;
   }finally{db.endTransaction();}
  }catch(SecurityException e){throw new SourceFailure("SOURCE_REVOKED","原文件访问权限已撤回，请重新授权；已有受管原件不受影响",e);}finally{if(temp.exists())temp.delete();}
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
   db.delete("page_layout","version_id=? AND page=?",new String[]{versionId,String.valueOf(page)}); // new recognition invalidates prior group/word relationship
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
   JSONObject found=one(db,"SELECT a.* FROM anchors a WHERE a.version_id=? AND a.page=? AND a.rects=? AND a.original_text=? AND a.context=? AND a.char_start=? AND a.char_end=? AND NOT EXISTS(SELECT 1 FROM anchor_regions r WHERE r.anchor_id=a.anchor_id)",versionId,String.valueOf(page),r,original,context,String.valueOf(charStart),String.valueOf(charEnd));
   if(found!=null){db.setTransactionSuccessful();return found;}
   String aid=id();db.insertOrThrow("anchors",null,values("anchor_id",aid,"version_id",versionId,"page",page,"rects",r,"original_text",original,"context",context,"char_start",charStart,"char_end",charEnd));
   JSONObject o=get(db,"anchors","anchor_id",aid);db.setTransactionSuccessful();return o;
  }finally{db.endTransaction();}
 }
 /** Save a region and optional lasso geometry together, before exposing its stable source ID.
  * Two shapes sharing their text and bounding rectangle must never collapse to one anchor. */
 public synchronized JSONObject saveRegionAnchor(String versionId,int page,JSONArray rects,String original,String context,int charStart,int charEnd,JSONArray regionRect,JSONArray polygonOrNull)throws Exception{
  getPage(versionId,page);JSONArray normalized=validateRects(rects);
  JSONArray bounds=validateRects(new JSONArray().put(regionRect)).getJSONArray(0);String bound=bounds.toString();boolean foundRect=false;
  for(int i=0;i<normalized.length();i++)if(normalized.getJSONArray(i).toString().equals(bound))foundRect=true;
  require(foundRect,"Region must be part of source anchor, cannot invent coordinates");
  String r=normalized.toString(),polygon=polygonOrNull==null?null:canonicalPolygon(bounds,polygonOrNull).toString();
  require(original!=null&&context!=null,"Original and context required");require((charStart==-1&&charEnd==-1)||(charStart>=0&&charEnd>=charStart),"Invalid UTF-16 offsets");
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   String sql="SELECT a.* FROM anchors a JOIN anchor_regions r ON r.anchor_id=a.anchor_id LEFT JOIN anchor_polygons p ON p.anchor_id=a.anchor_id WHERE a.version_id=? AND a.page=? AND a.rects=? AND a.original_text=? AND a.context=? AND a.char_start=? AND a.char_end=? AND r.rect=? AND ";
   JSONObject found=polygon==null?one(db,sql+"p.points IS NULL",versionId,String.valueOf(page),r,original,context,String.valueOf(charStart),String.valueOf(charEnd),bound):one(db,sql+"p.points=?",versionId,String.valueOf(page),r,original,context,String.valueOf(charStart),String.valueOf(charEnd),bound,polygon);
   if(found!=null){db.setTransactionSuccessful();return found;}
   String aid=id();db.insertOrThrow("anchors",null,values("anchor_id",aid,"version_id",versionId,"page",page,"rects",r,"original_text",original,"context",context,"char_start",charStart,"char_end",charEnd));
   db.insertOrThrow("anchor_regions",null,values("anchor_id",aid,"rect",bound));
   if(polygon!=null)db.insertOrThrow("anchor_polygons",null,values("anchor_id",aid,"points",polygon));
   JSONObject o=get(db,"anchors","anchor_id",aid);db.setTransactionSuccessful();return o;
  }finally{db.endTransaction();}
 }
 public JSONObject getAnchor(String anchorId)throws Exception{return get(getReadableDatabase(),"anchors","anchor_id",anchorId);}
 private static void snapshot(SQLiteDatabase db,JSONObject b)throws JSONException{
  db.insertOrThrow("revisions",null,values("block_id",b.getString("block_id"),"revision",b.getLong("revision"),"text",b.getString("text"),"author",b.getString("author"),"status",b.getString("status"),"parent_id",b.isNull("parent_id")?null:b.getString("parent_id"),"position",b.getInt("position"),"updated_at",b.getLong("updated_at")));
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
 private JSONObject replay(SQLiteDatabase db,String op,String signature)throws JSONException {
  JSONObject prev=one(db,"SELECT * FROM operations WHERE operation_id=?",op);
  if(prev==null)return null;
  require(signature.equals(prev.getString("signature")),"operation_id payload mismatch");
  return new JSONObject(prev.getString("result")).put("replayed",true);
 }
 private static JSONObject conflict(JSONObject b,long expected)throws JSONException{return new JSONObject().put("result","conflict").put("current",b).put("expected_revision",expected);}
 private static void receipt(SQLiteDatabase db,String op,String blockId,String signature,JSONObject result){
  db.insertOrThrow("operations",null,values("operation_id",op,"block_id",blockId,"signature",signature,"result",result.toString(),"updated_at",now()));
 }
 private static JSONObject requireDraft(SQLiteDatabase db,String bid)throws JSONException{
  JSONObject b=get(db,"blocks","block_id",bid);require("draft".equals(b.getString("status")),"Only drafts can be changed");return b;
 }
 private static JSONObject addDerived(SQLiteDatabase db,String workspace,String author,String text,String original,int position,JSONArray inputs)throws JSONException{
  String bid=id();db.insertOrThrow("blocks",null,values("block_id",bid,"workspace_id",workspace,"position",position,"original_text",original,"text",text,"author",author,"status","draft","revision",1,"created_at",now(),"updated_at",now()));
  for(int i=0;i<inputs.length();i++){
   JSONObject in=inputs.getJSONObject(i);String old=in.getString("block_id");
   db.execSQL("INSERT OR IGNORE INTO block_anchors(block_id,anchor_id) SELECT ?,anchor_id FROM block_anchors WHERE block_id=?",new Object[]{bid,old});
   db.insertOrThrow("block_derivations",null,values("block_id",bid,"input_block_id",old,"input_revision",in.getLong("revision")));
  }
  JSONObject b=get(db,"blocks","block_id",bid);snapshot(db,b);return b;
 }
 private static void discardForTransform(SQLiteDatabase db,JSONObject b)throws JSONException{
  String bid=b.getString("block_id");long rev=b.getLong("revision");
  db.update("blocks",values("revision",rev+1,"status","discarded","updated_at",now()),"block_id=? AND revision=?",new String[]{bid,String.valueOf(rev)});
  snapshot(db,get(db,"blocks","block_id",bid));
 }
 // Inputs must be distinct draft IDs from one workspace; their revisions are explicit.
 public synchronized JSONObject mergeDrafts(JSONArray ids,JSONArray revisions,String author,String operationId)throws Exception{
  require(ids!=null&&revisions!=null&&ids.length()>=2&&ids.length()==revisions.length(),"At least two drafts and their revisions required");
  str(author,"author");str(operationId,"operation_id");String sig=new JSONArray().put("merge").put(ids).put(revisions).put(author).toString();
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject replay=replay(db,operationId,sig);if(replay!=null){db.setTransactionSuccessful();return replay;}
   JSONArray inputs=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();String workspace=null;StringBuilder text=new StringBuilder(),original=new StringBuilder();int position=Integer.MAX_VALUE;
   for(int i=0;i<ids.length();i++){
    String bid=ids.getString(i);require(seen.add(bid),"Duplicate draft");JSONObject b=get(db,"blocks","block_id",bid);if(b.getLong("revision")!=revisions.getLong(i))return conflict(b,revisions.getLong(i));
    require("draft".equals(b.getString("status")),"Only drafts can merge");
    if(workspace==null)workspace=b.getString("workspace_id");else require(workspace.equals(b.getString("workspace_id")),"Different workspaces");
    if(i>0){text.append("\n");original.append("\n");}text.append(b.getString("text"));original.append(b.getString("original_text"));position=Math.min(position,b.getInt("position"));inputs.put(b);
   }
   JSONObject merged=addDerived(db,workspace,author,text.toString(),original.toString(),position,inputs);
   for(int i=0;i<inputs.length();i++)discardForTransform(db,inputs.getJSONObject(i));
   JSONObject result=new JSONObject().put("result","applied").put("block",merged);receipt(db,operationId,merged.getString("block_id"),sig,result);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
 // Split at a UTF-16 offset in corrected text. Both descendants retain full source snapshots.
 // The split is a derivation, not an assertion that OCR offsets exactly correspond.
 public synchronized JSONObject splitDraft(String blockId,long expectedRevision,int offset,String author,String operationId)throws Exception{
  str(author,"author");str(operationId,"operation_id");String sig=new JSONArray().put("split").put(blockId).put(expectedRevision).put(offset).put(author).toString();
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject replay=replay(db,operationId,sig);if(replay!=null){db.setTransactionSuccessful();return replay;}
   JSONObject b=get(db,"blocks","block_id",blockId);if(b.getLong("revision")!=expectedRevision)return conflict(b,expectedRevision);
   require("draft".equals(b.getString("status")),"Only drafts can split");String text=b.getString("text"),original=b.getString("original_text"),workspace=b.getString("workspace_id");
   require(offset>0&&offset<text.length(),"Split offset outside body");
   require(!(Character.isHighSurrogate(text.charAt(offset-1))&&Character.isLowSurrogate(text.charAt(offset))),"Split inside surrogate pair");
   JSONArray inputs=new JSONArray().put(b);int pos=b.getInt("position");
   JSONObject left=addDerived(db,workspace,author,text.substring(0,offset),original,pos,inputs);
   JSONObject right=addDerived(db,workspace,author,text.substring(offset),original,pos+1,inputs);
   discardForTransform(db,b);
   JSONObject result=new JSONObject().put("result","applied").put("blocks",new JSONArray().put(left).put(right)).put("source_scope","inherited_full");receipt(db,operationId,blockId,sig,result);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
 public synchronized JSONObject moveBlock(String blockId,String parentId,int position,long expectedRevision,String operationId)throws Exception{
  require(position>=0,"Invalid position");str(operationId,"operation_id");String sig=new JSONArray().put("move").put(blockId).put(parentId==null?JSONObject.NULL:parentId).put(position).put(expectedRevision).toString();
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject replay=replay(db,operationId,sig);if(replay!=null){db.setTransactionSuccessful();return replay;}
   JSONObject b=get(db,"blocks","block_id",blockId);if(b.getLong("revision")!=expectedRevision)return conflict(b,expectedRevision);
   require(!"discarded".equals(b.getString("status")),"Discarded block");String ancestor=parentId;java.util.HashSet<String> seen=new java.util.HashSet<>();
   while(ancestor!=null){
    require(!blockId.equals(ancestor)&&seen.add(ancestor),"Block tree cycle");JSONObject p=get(db,"blocks","block_id",ancestor);
    require(b.getString("workspace_id").equals(p.getString("workspace_id"))&&!"discarded".equals(p.getString("status")),"Invalid parent");
    ancestor=p.isNull("parent_id")?null:p.getString("parent_id");
   }
   db.update("blocks",values("parent_id",parentId,"position",position,"revision",expectedRevision+1,"updated_at",now()),"block_id=?",new String[]{blockId});
   JSONObject result=get(db,"blocks","block_id",blockId);snapshot(db,result);result.put("result","applied");receipt(db,operationId,blockId,sig,result);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
 public JSONArray getDerivations(String blockId)throws Exception{return all(getReadableDatabase(),"SELECT * FROM block_derivations WHERE block_id=?",blockId);}
 public synchronized JSONObject reorderDrafts(String workspaceId,JSONArray ids,JSONArray revisions,String operationId)throws Exception{
  str(workspaceId,"workspace");str(operationId,"operation_id");require(ids!=null&&revisions!=null&&ids.length()>0&&ids.length()==revisions.length(),"IDs and revisions required");
  String sig=new JSONArray().put("reorder").put(workspaceId).put(ids).put(revisions).toString();SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{
   JSONObject replay=replay(db,operationId,sig);if(replay!=null){db.setTransactionSuccessful();return replay;}
   JSONArray allDrafts=all(db,"SELECT * FROM blocks WHERE workspace_id=? AND status='draft'",workspaceId);require(allDrafts.length()==ids.length(),"Order must include every workspace draft");
   java.util.HashSet<String> seen=new java.util.HashSet<>();JSONArray inputs=new JSONArray(),out=new JSONArray();
   for(int i=0;i<ids.length();i++){
    String bid=ids.getString(i);require(seen.add(bid),"Duplicate block");JSONObject b=get(db,"blocks","block_id",bid);
    require(workspaceId.equals(b.getString("workspace_id"))&&"draft".equals(b.getString("status")),"Foreign or non-draft block");
    if(b.getLong("revision")!=revisions.getLong(i))return conflict(b,revisions.getLong(i));inputs.put(b);
   }
   for(int i=0;i<inputs.length();i++){
    JSONObject b=inputs.getJSONObject(i);String bid=b.getString("block_id");
    if(b.getInt("position")!=i){db.update("blocks",values("position",i,"revision",b.getLong("revision")+1,"updated_at",now()),"block_id=?",new String[]{bid});b=get(db,"blocks","block_id",bid);snapshot(db,b);}out.put(b);
   }
   JSONObject result=new JSONObject().put("result","applied").put("blocks",out);receipt(db,operationId,ids.getString(0),sig,result);db.setTransactionSuccessful();return result;
  }finally{db.endTransaction();}
 }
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
