package studio.paper.workspace;

import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Portable, strictly scoped source-workspace archive. Never executes archived SQL. */
final class PaperStoreArchive {
 static final int FORMAT=6;
 static final long MAX_MANIFEST=32L*1024*1024,MAX_ENTRY=1024L*1024*1024,MAX_TOTAL=4L*1024*1024*1024;
 // Compressed container includes the manifest, ZIP headers and deflate overhead.
 static final long MAX_ARCHIVE=MAX_TOTAL+MAX_MANIFEST+64L*1024*1024;
 static void checkArchiveSize(long bytes)throws IOException{
  if(bytes<0||bytes>MAX_ARCHIVE)throw new PaperStore.SourceFailure("ARCHIVE_SIZE","备份文件超过 4192 MiB 上限");
 }
 static void requireSpace(File dir,long bytes)throws IOException{
  long free=dir.getUsableSpace();
  if(free>0&&free<bytes)throw new PaperStore.SourceFailure("ARCHIVE_SPACE","恢复空间不足，请释放存储空间后重试");
 }
 static void copyArchive(InputStream in,OutputStream out,File dir)throws IOException{
  if(in==null)throw new FileNotFoundException();
  byte[] buf=new byte[65536];int n;long total=0,available=0;
  while((n=in.read(buf))!=-1){
   total+=n;checkArchiveSize(total);
   if(available<n){requireSpace(dir,n);available=8L*1024*1024;}
   out.write(buf,0,n);available-=n;
  }
 }
 static final int MAX_ENTRIES=10000;
 static final String[] CORE={"workspaces","sources","versions","pages","fragments","anchors","anchor_regions","anchor_polygons","blocks","block_anchors","revisions","operations","block_derivations","jobs","workspace_operations"};
 static final String[] KNOW={"knowledge_props","knowledge_tags","knowledge_links","knowledge_derivations","knowledge_reviews","knowledge_review_log"};
 static final String V="version_id IN (SELECT version_id FROM versions WHERE workspace_id=?)";
 static final String B="block_id IN (SELECT block_id FROM blocks WHERE workspace_id=?)";
 static final String A="anchor_id IN (SELECT anchor_id FROM anchors WHERE "+V+")";
 static final LinkedHashMap<String,String> WHERE=new LinkedHashMap<>();
 static final Map<String,String[]> COLS=new HashMap<>();
 static {
  add("workspaces","workspace_id=?","workspace_id created_at");
  add("sources","workspace_id=?","source_id workspace_id uri");
  add("versions","workspace_id=?","version_id source_id workspace_id uri name mime sha256 local_path page_count byte_count created_at");
  add("renditions",V,"version_id sha256 local_path byte_count created_at");
  add("pages",V,"version_id page page_id crop rotation transform");
  add("fragments",V,"fragment_id version_id page engine engine_version original_text confidence reading_order rects");
  add("page_layout",V,"layout_id version_id page kind parent_id reading_order rects raw_text quality fallback polygon metadata");
  add("page_layout_words","layout_id IN (SELECT layout_id FROM page_layout WHERE "+V+")","layout_id fragment_id word_order");
  add("anchors",V,"anchor_id version_id page rects original_text context char_start char_end offset_encoding");
  add("anchor_regions",A,"anchor_id rect");
  add("anchor_polygons",A,"anchor_id points");
  add("blocks","workspace_id=?","block_id workspace_id parent_id position type original_text text author status revision created_at updated_at");
  add("block_anchors",B,"block_id anchor_id");
  add("revisions",B,"block_id revision text author status parent_id position updated_at");
  add("operations",B,"operation_id block_id signature result updated_at");
  add("block_derivations",B,"block_id input_block_id input_revision");
  add("jobs",V,"job_id version_id kind state next_page detail updated_at");
  add("workspace_operations",V,"version_id operation_id signature state result updated_at");
  add("knowledge_props",B,"block_id name value");
  add("knowledge_tags",B,"block_id tag");
  add("knowledge_links","from_id IN (SELECT block_id FROM blocks WHERE workspace_id=?)","from_id to_id kind");
  add("knowledge_derivations","child_id IN (SELECT block_id FROM blocks WHERE workspace_id=?)","child_id parent_id parent_revision");
  add("knowledge_reviews",B,"block_id prompt due repetitions interval_days ease");
  add("knowledge_review_log",B,"event_id block_id rating at");
  add("paper_ink",V,"version_id page revision strokes undo_log redo_log updated_at");
 }
 static void add(String t,String where,String cols){WHERE.put(t,where);COLS.put(t,cols.split(" "));}
 static void need(boolean cond,String msg)throws IOException{if(!cond)throw new IOException(msg);}
 static boolean exists(SQLiteDatabase db,String t){try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{t})){return c.moveToFirst();}}
 static JSONArray rows(SQLiteDatabase db,String t,String ws)throws Exception {
  JSONArray out=new JSONArray();
  if(!exists(db,t))return out;
  try(Cursor c=db.query(t,COLS.get(t),WHERE.get(t),new String[]{ws},null,null,null)){
   while(c.moveToNext()){
    JSONObject o=new JSONObject();
    for(int i=0;i<c.getColumnCount();i++){
     String k=c.getColumnName(i);
     switch(c.getType(i)){
      case Cursor.FIELD_TYPE_NULL:o.put(k,JSONObject.NULL);break;
      case Cursor.FIELD_TYPE_INTEGER:o.put(k,c.getLong(i));break;
      case Cursor.FIELD_TYPE_FLOAT:o.put(k,c.getDouble(i));break;
      case Cursor.FIELD_TYPE_STRING:o.put(k,c.getString(i));break;
      default:throw new IOException("Unsupported database value: "+t+"."+k);
     }
    }
    if(t.equals("versions")||t.equals("renditions"))o.put("local_path",JSONObject.NULL);
    out.put(o);
   }
  }return out;
 }
 static String digest(byte[] b)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(b));}
 static String hex(byte[] bytes){StringBuilder b=new StringBuilder();for(byte x:bytes){int i=x&255;b.append(Character.forDigit(i>>>4,16)).append(Character.forDigit(i&15,16));}return b.toString();}
 static String hash(File f)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return hex(d.digest());}
 static void zipBytes(ZipOutputStream zip,String name,byte[] bytes)throws IOException{zip.putNextEntry(new ZipEntry(name));zip.write(bytes);zip.closeEntry();}
 static void zipFile(ZipOutputStream zip,String name,File f)throws IOException{zip.putNextEntry(new ZipEntry(name));try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}zip.closeEntry();}
 static void workspaceId(String ws)throws IOException{need(ws!=null&&ws.matches("[A-Za-z0-9_-]{1,128}"),"Invalid workspace ID");}
 static Object editorLock(){try{return Class.forName("studio.paper.workspace.PaperEditor");}catch(ClassNotFoundException e){return PaperStoreArchive.class;}}
 static File composer(PaperStore s,String ws){return new File(new File(s.appContext().getFilesDir(),"composer"),ws);}
 static boolean composerPath(String name){return name.equals("paper-books.json")||name.equals("paper-books.json.bak")||name.matches("[A-Za-z0-9_-]{1,128}/(?:head\\.json(?:\\.bak)?|draft\\.json(?:\\.bak)?|assets/[A-Za-z0-9_.-]{1,128}|conflicts/[A-Za-z0-9_-]{1,128}\\.json(?:\\.bak)?|versions/[0-9]+/(?:state\\.json(?:\\.bak)?|document\\.md(?:\\.bak)?|document\\.pdf(?:\\.bak)?))")&&!name.contains("..");}
 static void collectComposer(File base,File f,Map<String,File> out)throws Exception{
  String prefix=base.getCanonicalPath()+File.separator,absolute=base.getAbsolutePath()+File.separator;
  need(f.getAbsolutePath().startsWith(absolute),"Composer path outside requested workspace");
  String path=f.getAbsolutePath().substring(absolute.length()).replace(File.separatorChar,'/');
  need(f.getCanonicalPath().equals(prefix+path.replace('/',File.separatorChar)),"Composer directory traversal or symlink");
  if(f.isDirectory()){File[] children=f.listFiles();need(children!=null,"Composer directory cannot be listed");for(File child:children)collectComposer(base,child,out);}
  else if(f.isFile()){
   if(path.endsWith("/preview.pdf")||path.endsWith(".tmp")||path.endsWith(".new"))return;
   need(composerPath(path),"Unknown composer file: "+path);
   need(out.put(path,f)==null,"Duplicate composer file");
  }
 }
 // Only page presentation and lifecycle state travels with a workspace.
 static boolean pageKey(String key){
  return key.matches("(?:pdf|link)-[A-Za-z0-9_-]{1,128}:(?:name|path|star|trash|recent|order)")||
         key.matches("link-[A-Za-z0-9_-]{1,128}:origin");
 }
 static JSONObject pageState(SharedPreferences prefs,String ws)throws Exception{
  String prefix="organize:"+ws+":";
  JSONObject result=new JSONObject();
  for(Map.Entry<String,?> entry:prefs.getAll().entrySet()){
   if(!entry.getKey().startsWith(prefix))continue;
   String key=entry.getKey().substring(prefix.length());
   if(pageKey(key))result.put(key,entry.getValue());
   else if(key.equals("copies")||key.equals("dirs"))result.put(key,new JSONArray((Set<?>)entry.getValue()));
  }
  return result;
 }
 static SharedPreferences.Editor preparePages(SharedPreferences prefs,String ws,JSONObject data)throws Exception{
  String prefix="organize:"+ws+":";
  for(String key:prefs.getAll().keySet())need(!key.startsWith(prefix),"Target page settings already exist");
  SharedPreferences.Editor edit=prefs.edit();
  for(Iterator<String> it=data.keys();it.hasNext();){
   String key=it.next(),dest=prefix+key;
   Object value=data.get(key);
   if(key.equals("copies")||key.equals("dirs")){
    JSONArray entries=data.getJSONArray(key);Set<String> values=new HashSet<>();
    for(int i=0;i<entries.length();i++){
     Object v=entries.get(i);
     need(v instanceof String&&(!key.equals("copies")||((String)v).matches("link-[A-Za-z0-9_-]{1,128}")),"Invalid legacy entry");
     values.add((String)v);
    }
    edit.putStringSet(dest,values);continue;
   }
   need(pageKey(key),"Unknown page setting");
   if(key.endsWith(":trash")||key.endsWith(":star")){
    need(value instanceof Boolean,"Invalid page flag");edit.putBoolean(dest,(Boolean)value);
   }else if(key.endsWith(":recent")||key.endsWith(":order")){
    need(value instanceof Integer||value instanceof Long,"Invalid page number");
    long n=((Number)value).longValue();
    if(key.endsWith(":order")){
     need(n==(int)n,"Invalid page order");edit.putInt(dest,(int)n);
    }else edit.putLong(dest,n);
   }else{
    need(value instanceof String,"Invalid page text");
    if(key.endsWith(":origin"))need(((String)value).matches("pdf-[A-Za-z0-9_-]{1,128}"),"Invalid legacy reference");
    edit.putString(dest,(String)value);
   }
  }
  return edit;
 }
 static JSONObject exportWorkspace(PaperStore store,String ws,File dest)throws Exception{
  synchronized(editorLock()){return exportLocked(store,ws,dest);}
 }
 private static JSONObject exportLocked(PaperStore store,String ws,File dest)throws Exception {
  workspaceId(ws);need(dest!=null&&!dest.exists(),"Backup target already exists");
  File parent=dest.getAbsoluteFile().getParentFile();need(parent!=null&&parent.isDirectory(),"Backup folder unavailable");
  File tmp=File.createTempFile("paper-backup-",".tmp",parent);
  SQLiteDatabase db=store.getReadableDatabase();
  try(PaperStore.Tx tx=new PaperStore.Tx(db)){
   JSONObject tables=new JSONObject();JSONObject manifest=new JSONObject().put("format","paper-source-workspace").put("schema_version",FORMAT).put("workspace_id",ws).put("created_at",System.currentTimeMillis()).put("tables",tables).put("includes_composer",true);
   for(String t:WHERE.keySet())tables.put(t,rows(db,t,ws));
   need(tables.getJSONArray("workspaces").length()==1,"Workspace not found");
   JSONArray versions=tables.getJSONArray("versions");JSONObject originals=new JSONObject();manifest.put("originals",originals);
   LinkedHashMap<String,File> files=new LinkedHashMap<>();long total=0;
   for(String table:new String[]{"versions","renditions"}){
    JSONArray items=tables.getJSONArray(table);for(int i=0;i<items.length();i++){
     JSONObject v=items.getJSONObject(i);String sha=v.getString("sha256");need(sha.matches("[a-f0-9]{64}"),"Bad source/rendition hash");
     File original=table.equals("versions")?store.openOriginal(v.getString("version_id")):store.openRendition(v.getString("version_id"));long n=v.getLong("byte_count");need(original!=null&&n>0&&n<=MAX_ENTRY&&original.length()==n,"Original/rendition size mismatch");
     if(!files.containsKey(sha)){files.put(sha,original);originals.put(sha,n);total+=n;need(total<=MAX_TOTAL,"Workspace archive too large");}
    }
   }
   manifest.put("page_state",pageState(store.appContext().getSharedPreferences("paper_library",0),ws));
   JSONObject composerManifest=new JSONObject();manifest.put("composer",composerManifest);LinkedHashMap<String,File> composerFiles=new LinkedHashMap<>();File composer=composer(store,ws);
   if(composer.exists()){
    need(composer.isDirectory(),"Composer root is not a folder");File[] dirs=composer.listFiles();need(dirs!=null,"Composer root unavailable");for(File f:dirs)collectComposer(composer,f,composerFiles);
   }
   for(Map.Entry<String,File> e:composerFiles.entrySet()){
    long n=e.getValue().length();need(n>=0&&n<=MAX_ENTRY,"Composer file too large");total+=n;need(total<=MAX_TOTAL,"Archive too large");composerManifest.put(e.getKey(),new JSONObject().put("byte_count",n).put("sha256",hash(e.getValue())));
   }
   need(files.size()+composerFiles.size()+2<=MAX_ENTRIES,"Too many archive entries");byte[] m=manifest.toString().getBytes(StandardCharsets.UTF_8);need(m.length<=MAX_MANIFEST,"Manifest too large");
   try(FileOutputStream raw=new FileOutputStream(tmp);ZipOutputStream z=new ZipOutputStream(raw)){
    zipBytes(z,"manifest.json",m);zipBytes(z,"manifest.sha256",digest(m).getBytes(StandardCharsets.US_ASCII));
    for(Map.Entry<String,File> e:files.entrySet())zipFile(z,"originals/"+e.getKey(),e.getValue());
    for(Map.Entry<String,File> e:composerFiles.entrySet())zipFile(z,"composer/"+e.getKey(),e.getValue());
    z.finish();raw.getFD().sync();
   }
   checkArchiveSize(tmp.length());
   // Verify copied bytes after writing, not merely the original before copy.
   try(ZipFile z=new ZipFile(tmp)){
    for(String sha:files.keySet())try(InputStream in=z.getInputStream(z.getEntry("originals/"+sha))){
     MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);need(sha.equals(hex(md.digest())),"Original changed during archive");
    }
    for(String path:composerFiles.keySet())try(InputStream in=z.getInputStream(z.getEntry("composer/"+path))){MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);need(composerManifest.getJSONObject(path).getString("sha256").equals(hex(md.digest())),"Composer changed during archive");}
   }
   store.importPoint("archive_before_publish");need(tmp.renameTo(dest),"Unable to publish complete backup");
   db.setTransactionSuccessful();
   return new JSONObject().put("workspace_id",ws).put("archive_bytes",dest.length()).put("originals",files.size()).put("blocks",tables.getJSONArray("blocks").length()).put("includes_composer",true).put("composer_files",composerFiles.size());
  }finally{if(tmp.exists())tmp.delete();}
 }
 static byte[] limited(InputStream in,long max)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;long total=0;while((n=in.read(buf))!=-1){total+=n;need(total<=max,"Archive entry exceeds size limit");out.write(buf,0,n);}return out.toByteArray();}
 static byte[] read(ZipFile z,String name,long max)throws Exception{ZipEntry e=z.getEntry(name);need(e!=null&&!e.isDirectory()&&e.getSize()>=0&&e.getSize()<=max,"Missing or oversized entry "+name);try(InputStream in=z.getInputStream(e)){return limited(in,max);}}
 static Map<String,String> newMap(JSONArray rows,String col)throws Exception{Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<rows.length();i++){String old=rows.getJSONObject(i).getString(col);need(!old.isEmpty()&&old.length()<=512&&!m.containsKey(old),"Duplicate/bad ID in "+col);m.put(old,UUID.randomUUID().toString());}return m;}
 static String mapped(Map<String,String> m,String id)throws IOException{String r=m.get(id);need(r!=null,"Unknown/foreign referenced ID");return r;}
 static void remap(JSONObject o,String key,Map<String,String> ids)throws Exception{if(!o.isNull(key))o.put(key,mapped(ids,o.getString(key)));}
 static void checkWs(JSONObject o,String old,String nw)throws Exception{need(old.equals(o.getString("workspace_id")),"Foreign workspace row");o.put("workspace_id",nw);}
 static Object mapOperation(Object value,Map<String,String> idMap)throws Exception{
  if(value instanceof JSONArray){JSONArray a=(JSONArray)value,b=new JSONArray();for(int i=0;i<a.length();i++)b.put(mapOperation(a.get(i),idMap));return b;}
  if(value instanceof JSONObject){JSONObject a=(JSONObject)value,b=new JSONObject();Iterator<String> it=a.keys();while(it.hasNext()){String k=it.next();Object v=a.get(k);if(k.equals("text")||k.equals("original_text")||k.equals("author")||k.equals("context"))b.put(k,v);else b.put(k,mapOperation(v,idMap));}return b;}
  return value instanceof String&&idMap.containsKey(value)?idMap.get(value):value;
 }
 static String remapJson(String s,Map<String,String> ids)throws Exception {return mapOperation(new JSONTokener(s).nextValue(),ids).toString();}
 static ContentValues cv(JSONObject o,String t)throws Exception{
  ContentValues v=new ContentValues();String[] cols=COLS.get(t);need(o.length()==cols.length,"Unexpected columns in "+t);
  for(String k:cols){
   need(o.has(k),"Missing column "+t+"."+k);Object x=o.get(k);
   if(x==JSONObject.NULL)v.putNull(k);else if(x instanceof String)v.put(k,(String)x);else if(x instanceof Integer)v.put(k,(Integer)x);else if(x instanceof Long)v.put(k,(Long)x);else if(x instanceof Number)v.put(k,((Number)x).doubleValue());else throw new IOException("Bad column value "+k);
  }return v;
 }
 static void ensureKnowledge(SQLiteDatabase db){
  db.execSQL("CREATE TABLE IF NOT EXISTS paper_ink(version_id TEXT NOT NULL,page INTEGER NOT NULL,revision INTEGER NOT NULL,strokes TEXT NOT NULL,undo_log TEXT NOT NULL,redo_log TEXT NOT NULL,updated_at INTEGER NOT NULL,PRIMARY KEY(version_id,page),FOREIGN KEY(version_id,page) REFERENCES pages(version_id,page))");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_props (block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, name TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(block_id,name))");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_tags (block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, tag TEXT NOT NULL, PRIMARY KEY(block_id,tag))");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_links (from_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, to_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, kind TEXT NOT NULL, PRIMARY KEY(from_id,to_id,kind),CHECK(from_id<>to_id))");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_derivations (child_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE,parent_id TEXT NOT NULL REFERENCES blocks(block_id),parent_revision INTEGER NOT NULL, PRIMARY KEY(child_id,parent_id,parent_revision))");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_reviews (block_id TEXT PRIMARY KEY REFERENCES blocks(block_id) ON DELETE CASCADE, prompt TEXT NOT NULL, due INTEGER NOT NULL, repetitions INTEGER NOT NULL, interval_days INTEGER NOT NULL, ease REAL NOT NULL)");
  db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_review_log (event_id TEXT PRIMARY KEY,block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE,rating INTEGER NOT NULL,at INTEGER NOT NULL)");
 }
 static String remapStrokes(String raw,Map<String,String> anchors,Map<String,String> blocks)throws Exception{
  JSONArray in=new JSONArray(raw),out=new JSONArray();for(int i=0;i<in.length();i++){JSONObject s=in.getJSONObject(i);if(!s.isNull("anchor_id"))remap(s,"anchor_id",anchors);if(!s.isNull("block_id"))remap(s,"block_id",blocks);out.put(s);}return out.toString();
 }
 static String remapInkHistory(String raw,Map<String,String> anchors,Map<String,String> blocks)throws Exception{
  JSONArray in=new JSONArray(raw),out=new JSONArray();for(int i=0;i<in.length();i++)out.put(remapStrokes(in.getString(i),anchors,blocks));return out.toString();
 }
 static void deleteDir(File dir){File[] list=dir.listFiles();if(list!=null)for(File x:list){if(x.isDirectory())deleteDir(x);else x.delete();}dir.delete();}
 static JSONObject restoreWorkspace(PaperStore store,File archive,String nw)throws Exception{
  synchronized(editorLock()){return restoreLocked(store,archive,nw);}
 }
 static Object remapComposer(Object v,Map<String,String> anchors,Map<String,String> blocks,Map<String,String> versions)throws Exception{
  if(v instanceof JSONArray){JSONArray in=(JSONArray)v,out=new JSONArray();for(int i=0;i<in.length();i++)out.put(remapComposer(in.get(i),anchors,blocks,versions));return out;}
  if(v instanceof JSONObject){JSONObject in=(JSONObject)v,out=new JSONObject();Iterator<String> keys=in.keys();
   while(keys.hasNext()){
    String key=keys.next();Object value=in.get(key);
    if(key.equals("sources")&&value instanceof JSONArray){JSONArray arr=(JSONArray)value,mapped=new JSONArray();for(int i=0;i<arr.length();i++)mapped.put(mapped(anchors,arr.getString(i)));out.put(key,mapped);}
    else if(key.equals("anchor_id")&&value instanceof String)out.put(key,mapped(anchors,(String)value));
    else if(key.equals("derived_from_block")&&value instanceof String)out.put(key,mapped(blocks,(String)value));
    else if(key.equals("version_id")&&value instanceof String)out.put(key,mapped(versions,(String)value));
    else if(key.equals("receipts")){/* do not replay old workspace write operations */}
    else out.put(key,remapComposer(value,anchors,blocks,versions));
   }return out;
  }return v;
 }
 static JSONObject restoreLocked(PaperStore store,File archive,String nw)throws Exception{
  workspaceId(nw);checkArchiveSize(archive.length());
  File staging=new File(store.appContext().getCacheDir(),"paper-restore-"+UUID.randomUUID());need(staging.mkdir(),"Restore staging unavailable");
  try(ZipFile z=new ZipFile(archive)){
   Set<String> entries=new HashSet<>();Enumeration<? extends ZipEntry> enumeration=z.entries();
   while(enumeration.hasMoreElements()){
    ZipEntry e=enumeration.nextElement();String name=e.getName();
    need(!e.isDirectory()&&(name.equals("manifest.json")||name.equals("manifest.sha256")||name.matches("originals/[a-f0-9]{64}")||(name.startsWith("composer/")&&composerPath(name.substring(9)))),"Unexpected/unsafe ZIP entry");
    need(entries.add(name)&&entries.size()<=MAX_ENTRIES,"Duplicate/too many ZIP entries");
   }
   byte[] bytes=read(z,"manifest.json",MAX_MANIFEST);String check=new String(read(z,"manifest.sha256",64),StandardCharsets.US_ASCII);need(digest(bytes).equals(check),"Manifest checksum mismatch");
   JSONObject m=new JSONObject(new String(bytes,StandardCharsets.UTF_8));int format=m.optInt("schema_version");need("paper-source-workspace".equals(m.optString("format"))&&(format==FORMAT||format==5||format==4||format==3),"Unsupported archive format");
   String old=m.getString("workspace_id");workspaceId(old);JSONObject tables=m.getJSONObject("tables"),originals=m.getJSONObject("originals");
   if(format==3){need(!tables.has("page_layout")&&!tables.has("page_layout_words"),"Unexpected version-3 layout tables");tables.put("page_layout",new JSONArray()).put("page_layout_words",new JSONArray());}
   if(format<5){need(!tables.has("renditions"),"Unexpected pre-v5 rendition table");tables.put("renditions",new JSONArray());}
   need(tables.length()==WHERE.size(),"Unexpected archive table count");for(String t:WHERE.keySet())need(tables.has(t),"Missing archive table "+t);
   JSONArray versions=tables.getJSONArray("versions");Set<String> expected=new HashSet<>();long total=0;
   JSONArray fileRows=new JSONArray();for(String table:new String[]{"versions","renditions"}){JSONArray items=tables.getJSONArray(table);for(int i=0;i<items.length();i++)fileRows.put(items.getJSONObject(i));}
   for(int i=0;i<fileRows.length();i++){
    JSONObject v=fileRows.getJSONObject(i);String sha=v.getString("sha256");long n=v.getLong("byte_count");need(sha.matches("[a-f0-9]{64}")&&n>0&&n<=MAX_ENTRY&&originals.getLong(sha)==n,"Bad original/rendition metadata");
    if(expected.add(sha)){total+=n;need(total<=MAX_TOTAL,"Archive expansion exceeds size limit");requireSpace(staging,n);
     ZipEntry e=z.getEntry("originals/"+sha);need(e!=null&&e.getSize()==n,"Missing or invalid original");
     File staged=new File(staging,sha);MessageDigest md=MessageDigest.getInstance("SHA-256");
     try(InputStream in=z.getInputStream(e);FileOutputStream out=new FileOutputStream(staged)){byte[] b=new byte[65536];long seen=0;int len;while((len=in.read(b))!=-1){seen+=len;need(seen<=n,"Original exceeds declared size");out.write(b,0,len);md.update(b,0,len);}need(seen==n,"Truncated original");out.getFD().sync();}
     need(hex(md.digest()).equals(sha),"Original checksum mismatch");
    }
   }
      // Validate content through the same import validators, before any DB or app-private publication.
   // Earlier versions are not trusted just because their archived digests are self-consistent.
   for(int i=0;i<versions.length();i++){
    JSONObject v=versions.getJSONObject(i);
    PaperStore.validateImport(new File(staging,v.getString("sha256")),v.getString("mime"),v.getInt("page_count"));
   }
   JSONObject cm=m.getJSONObject("composer");File stagedComposer=new File(staging,"composer");need(stagedComposer.mkdir(),"Composer staging failed");Iterator<String> ck=cm.keys();
   while(ck.hasNext()){
    String path=ck.next();need(composerPath(path),"Invalid composer path in manifest");JSONObject f=cm.getJSONObject(path);long n=f.getLong("byte_count");String sha=f.getString("sha256");
    need(n>=0&&n<=MAX_ENTRY&&sha.matches("[a-f0-9]{64}"),"Invalid composer metadata");total+=n;need(total<=MAX_TOTAL,"Archive expansion exceeds size limit");requireSpace(staging,n);
    ZipEntry e=z.getEntry("composer/"+path);need(e!=null&&e.getSize()==n,"Composer entry missing or wrong size");File staged=new File(stagedComposer,path);File parent=staged.getParentFile();need(parent.isDirectory()||parent.mkdirs(),"Composer staging directory failed");
    MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=z.getInputStream(e);FileOutputStream out=new FileOutputStream(staged)){byte[] b=new byte[65536];int len;long seen=0;while((len=in.read(b))!=-1){seen+=len;need(seen<=n,"Composer entry exceeds declared size");out.write(b,0,len);md.update(b,0,len);}need(seen==n,"Truncated composer entry");out.getFD().sync();}
    need(hex(md.digest()).equals(sha),"Composer checksum mismatch");
   }
   need(expected.size()==originals.length()&&entries.size()==expected.size()+cm.length()+2,"Unreferenced ZIP entry");
   Map<String,String> ids=new HashMap<>(),sources=newMap(tables.getJSONArray("sources"),"source_id"),vers=newMap(versions,"version_id"),pages=newMap(tables.getJSONArray("pages"),"page_id"),fragments=newMap(tables.getJSONArray("fragments"),"fragment_id"),layouts=newMap(tables.getJSONArray("page_layout"),"layout_id"),anchors=newMap(tables.getJSONArray("anchors"),"anchor_id"),blocks=newMap(tables.getJSONArray("blocks"),"block_id"),jobs=newMap(tables.getJSONArray("jobs"),"job_id"),ops=newMap(tables.getJSONArray("operations"),"operation_id"),reviews=newMap(tables.getJSONArray("knowledge_review_log"),"event_id");
   for(Map<String,String> map:Arrays.asList(sources,vers,pages,fragments,layouts,anchors,blocks,jobs,ops,reviews))for(Map.Entry<String,String> e:map.entrySet())need(ids.put(e.getKey(),e.getValue())==null,"Ambiguous archive ID");
   ids.put(old,nw);
   ck=cm.keys();while(ck.hasNext()){
    String path=ck.next();if(!path.endsWith(".json")&&!path.endsWith(".json.bak"))continue;File f=new File(stagedComposer,path);byte[] json;try(InputStream in=new FileInputStream(f)){json=limited(in,MAX_MANIFEST);}
    JSONObject value=new JSONObject(new String(json,StandardCharsets.UTF_8));byte[] updated=remapComposer(value,anchors,blocks,vers).toString().getBytes(StandardCharsets.UTF_8);
    try(FileOutputStream out=new FileOutputStream(f)){out.write(updated);out.getFD().sync();}
   }
   File composerTarget=composer(store,nw);need(!composerTarget.exists(),"Restore composer target exists");
   SQLiteDatabase db=store.getWritableDatabase();
   SharedPreferences prefs=store.appContext().getSharedPreferences("paper_library",0);
   JSONObject settings=format>=6?m.getJSONObject("page_state"):new JSONObject();
   SharedPreferences.Editor pageEdit=preparePages(prefs,nw,settings);
   boolean publishedComposer=false,success=false,wrotePages=false;
   try(PaperStore.Tx tx=new PaperStore.Tx(db)){
    try(Cursor c=db.rawQuery("SELECT 1 FROM workspaces WHERE workspace_id=?",new String[]{nw})){need(!c.moveToFirst(),"Restore target workspace already exists");}
    need(tables.getJSONArray("workspaces").length()==1,"Exactly one workspace required");
    File vault=store.originalVault();need(vault.isDirectory()||vault.mkdirs(),"Original vault unavailable");
    // Files are content-addressed; publishing before SQL commit cannot overwrite another version.
    // A transaction failure may leave an unreferenced original, intentionally not delete shared content.
    for(String sha:expected){File f=new File(vault,sha),staged=new File(staging,sha);if(f.exists())need(f.isFile()&&hash(f).equals(sha),"Existing original has invalid content");else need(staged.renameTo(f),"Could not publish validated original");}
    ensureKnowledge(db);
    Map<String,String> parents=new LinkedHashMap<>();
    for(String t:WHERE.keySet()){
     JSONArray array=tables.getJSONArray(t);
     for(int i=0;i<array.length();i++){
      JSONObject o=new JSONObject(array.getJSONObject(i).toString());
      switch(t){
       case "workspaces":checkWs(o,old,nw);break;
       case "sources":checkWs(o,old,nw);remap(o,"source_id",sources);break;
       case "versions":checkWs(o,old,nw);remap(o,"version_id",vers);remap(o,"source_id",sources);o.put("local_path",new File(vault,o.getString("sha256")).getAbsolutePath());break;
       case "renditions":remap(o,"version_id",vers);o.put("local_path",new File(vault,o.getString("sha256")).getAbsolutePath());break;
       case "pages":remap(o,"version_id",vers);remap(o,"page_id",pages);break;
       case "fragments":remap(o,"fragment_id",fragments);remap(o,"version_id",vers);break;
       case "page_layout":remap(o,"layout_id",layouts);remap(o,"version_id",vers);remap(o,"parent_id",layouts);o.put("metadata",remapJson(o.getString("metadata"),ids));break;
       case "page_layout_words":remap(o,"layout_id",layouts);remap(o,"fragment_id",fragments);break;
       case "anchors":remap(o,"anchor_id",anchors);remap(o,"version_id",vers);break;
       case "anchor_regions":case "anchor_polygons":remap(o,"anchor_id",anchors);break;
       case "blocks":checkWs(o,old,nw);remap(o,"block_id",blocks);if(!o.isNull("parent_id")){remap(o,"parent_id",blocks);parents.put(o.getString("block_id"),o.getString("parent_id"));o.put("parent_id",JSONObject.NULL);}break;
       case "block_anchors":remap(o,"block_id",blocks);remap(o,"anchor_id",anchors);break;
       case "revisions":remap(o,"block_id",blocks);remap(o,"parent_id",blocks);break;
       case "operations":remap(o,"block_id",blocks);remap(o,"operation_id",ops);o.put("signature",remapJson(o.getString("signature"),ids));o.put("result",remapJson(o.getString("result"),ids));break;
       case "block_derivations":remap(o,"block_id",blocks);remap(o,"input_block_id",blocks);break;
       case "jobs":remap(o,"job_id",jobs);remap(o,"version_id",vers);if(o.getString("state").equals("running"))o.put("state","paused");break;
       case "workspace_operations":remap(o,"version_id",vers);o.put("operation_id",UUID.randomUUID().toString());/* retain opaque external receipt; never replay an operation in restored workspace */break;
       case "knowledge_props":case "knowledge_tags":case "knowledge_reviews":remap(o,"block_id",blocks);break;
       case "knowledge_links":remap(o,"from_id",blocks);remap(o,"to_id",blocks);break;
       case "knowledge_derivations":remap(o,"child_id",blocks);remap(o,"parent_id",blocks);break;
       case "knowledge_review_log":remap(o,"event_id",reviews);remap(o,"block_id",blocks);break;
       case "paper_ink":remap(o,"version_id",vers);o.put("strokes",remapStrokes(o.getString("strokes"),anchors,blocks));o.put("undo_log",remapInkHistory(o.getString("undo_log"),anchors,blocks));o.put("redo_log",remapInkHistory(o.getString("redo_log"),anchors,blocks));break;
      }
      db.insertOrThrow(t,null,cv(o,t));
     }
    }
    for(Map.Entry<String,String> e:parents.entrySet()){
     Set<String> seen=new HashSet<>();String at=e.getKey();while(at!=null){need(seen.add(at),"Archived block tree cycle");at=parents.get(at);}
     ContentValues v=new ContentValues();v.put("parent_id",e.getValue());db.update("blocks",v,"block_id=?",new String[]{e.getKey()});
    }
    // Validate remapped layout relationships: both ends must refer to the same source/page.
    try(Cursor invalid=db.rawQuery("SELECT 1 FROM page_layout l JOIN page_layout_words w ON w.layout_id=l.layout_id JOIN fragments f ON f.fragment_id=w.fragment_id WHERE (l.version_id!=f.version_id OR l.page!=f.page) AND l.version_id IN (SELECT version_id FROM versions WHERE workspace_id=?) LIMIT 1",new String[]{nw})){need(!invalid.moveToFirst(),"Cross-page layout word reference");}
    try(Cursor invalid=db.rawQuery("SELECT 1 FROM page_layout c JOIN page_layout p ON p.layout_id=c.parent_id WHERE (c.version_id!=p.version_id OR c.page!=p.page) AND c.version_id IN (SELECT version_id FROM versions WHERE workspace_id=?) LIMIT 1",new String[]{nw})){need(!invalid.moveToFirst(),"Cross-page layout parent reference");}
    // Page slots must exist exactly once for every declared page; foreign keys cover all linked rows.
    for(int i=0;i<versions.length();i++){JSONObject before=versions.getJSONObject(i);String id=mapped(vers,before.getString("version_id"));
     try(Cursor c=db.rawQuery("SELECT page FROM pages WHERE version_id=? ORDER BY page",new String[]{id})){int p=0;while(c.moveToNext())need(c.getInt(0)==p++,"Non-contiguous source pages");need(p==before.getInt("page_count"),"Missing page records");}
    }
    if(cm.length()>0){
     File p=composerTarget.getParentFile();need(p.isDirectory()||p.mkdirs(),"Composer target unavailable");
     need(stagedComposer.renameTo(composerTarget),"Composer publish failed");publishedComposer=true;
    }
    // Ensure every stored rendition still parses as a PDF with the expected page count.
    JSONArray rs=tables.getJSONArray("renditions");for(int i=0;i<rs.length();i++){String version=mapped(vers,rs.getJSONObject(i).getString("version_id"));File rendition=store.openRendition(version);JSONObject v=store.getVersion(version);need(rendition!=null,"Restored rendition missing");android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(rendition,android.os.ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer renderer=null;try{renderer=new android.graphics.pdf.PdfRenderer(fd);need(renderer.getPageCount()==v.getInt("page_count"),"Restored rendition page count mismatch");}finally{if(renderer!=null)renderer.close();else fd.close();}}
    if(settings.length()>0){
     wrotePages=true;need(pageEdit.commit(),"Page settings restore failed");
    }
    store.importPoint("restore_before_commit");db.setTransactionSuccessful();success=true;
    return new JSONObject().put("workspace_id",nw).put("includes_page_state",format>=6).put("source_workspace_id",old).put("originals",expected.size()).put("blocks",blocks.size()).put("version_id_map",new JSONObject(vers)).put("anchor_id_map",new JSONObject(anchors)).put("layout_id_map",new JSONObject(layouts)).put("fragment_id_map",new JSONObject(fragments)).put("block_id_map",new JSONObject(blocks)).put("includes_composer",true).put("composer_files",cm.length());
   }catch(Exception|Error e){
    // A failure before requesting commit is rolled back; a failure from endTransaction
    // after commit request leaves commit status uncertain. Never remove the composer
    // if the restored workspace did commit (or cannot be safely checked).
    if(success){
     try(Cursor c=db.rawQuery("SELECT 1 FROM workspaces WHERE workspace_id=?",new String[]{nw})){success=c.moveToFirst();}
     catch(Exception verification){e.addSuppressed(verification);}
    }
    throw e;
   }finally{
    if(publishedComposer&&!success)deleteDir(composerTarget);
    if(wrotePages&&!success){
     SharedPreferences.Editor undo=prefs.edit();
     for(Iterator<String> it=settings.keys();it.hasNext();)undo.remove("organize:"+nw+":"+it.next());
     undo.commit();
    }
   }
  }finally{deleteDir(staging);}
 }
}

