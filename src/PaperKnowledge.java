package studio.paper.workspace;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.ContentValues;
import java.util.*;
import org.json.*;

/** Knowledge metadata and derived search index in the same DB as the authoritative PaperStore. */
final class PaperKnowledge {
 final PaperStore store; final String workspace; final SQLiteDatabase db;
 static final int MAX_RESULTS=200;
 PaperKnowledge(PaperStore store,String workspace)throws Exception {
  this.store=store; this.workspace=workspace; db=store.getWritableDatabase();
  if(workspace==null||workspace.isEmpty())throw new IllegalArgumentException("workspace required");
  db.beginTransaction();
  try{
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_props (block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, name TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(block_id,name))");
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_tags (block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, tag TEXT NOT NULL, PRIMARY KEY(block_id,tag))");
   db.execSQL("CREATE INDEX IF NOT EXISTS knowledge_tag_lookup ON knowledge_tags(tag)");
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_links (from_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, to_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE, kind TEXT NOT NULL, PRIMARY KEY(from_id,to_id,kind),CHECK(from_id<>to_id))");
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_derivations (child_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE,parent_id TEXT NOT NULL REFERENCES blocks(block_id),parent_revision INTEGER NOT NULL, PRIMARY KEY(child_id,parent_id,parent_revision))");
   db.execSQL("CREATE INDEX IF NOT EXISTS knowledge_link_reverse ON knowledge_links(to_id)");
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_reviews (block_id TEXT PRIMARY KEY REFERENCES blocks(block_id) ON DELETE CASCADE, prompt TEXT NOT NULL, due INTEGER NOT NULL, repetitions INTEGER NOT NULL, interval_days INTEGER NOT NULL, ease REAL NOT NULL)");
   db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_review_log (event_id TEXT PRIMARY KEY,block_id TEXT NOT NULL REFERENCES blocks(block_id) ON DELETE CASCADE,rating INTEGER NOT NULL,at INTEGER NOT NULL)");
   // Derive index from existing rows; triggers keep all subsequent edits/deletes in sync.
   db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS knowledge_fts USING fts4(block_id,text)");
   db.execSQL("CREATE TRIGGER IF NOT EXISTS knowledge_fts_insert AFTER INSERT ON blocks WHEN NEW.status='confirmed' BEGIN INSERT INTO knowledge_fts(block_id,text) VALUES (NEW.block_id,NEW.text); END");
   db.execSQL("CREATE TRIGGER IF NOT EXISTS knowledge_fts_update AFTER UPDATE OF text,status ON blocks BEGIN DELETE FROM knowledge_fts WHERE block_id=OLD.block_id; INSERT INTO knowledge_fts(block_id,text) SELECT NEW.block_id,NEW.text WHERE NEW.status='confirmed'; END");
   db.execSQL("CREATE TRIGGER IF NOT EXISTS knowledge_fts_delete AFTER DELETE ON blocks BEGIN DELETE FROM knowledge_fts WHERE block_id=OLD.block_id; END");
   db.execSQL("INSERT INTO knowledge_fts(block_id,text) SELECT b.block_id,b.text FROM blocks b WHERE b.status='confirmed' AND NOT EXISTS(SELECT 1 FROM knowledge_fts f WHERE f.block_id=b.block_id)");
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 JSONObject block(String id)throws Exception{
  JSONObject b=store.getBlock(id);
  if(b==null||!workspace.equals(b.optString("workspace_id"))||!"confirmed".equals(b.optString("status")))throw new SecurityException("Block unavailable");
  return b;
 }
 static String id(JSONObject b){return b.optString("block_id");}
 static String clean(String s,int max){if(s==null||s.trim().isEmpty()||s.length()>max)throw new IllegalArgumentException("Invalid length");return s.trim();}
 private ContentValues val(String... pairs){ContentValues v=new ContentValues();for(int i=0;i<pairs.length;i+=2)v.put(pairs[i],pairs[i+1]);return v;}
 private JSONArray read(String sql,String... args)throws Exception{
  JSONArray a=new JSONArray();try(Cursor c=db.rawQuery(sql,args)){while(c.moveToNext()){JSONObject o=new JSONObject();for(int i=0;i<c.getColumnCount();i++){String k=c.getColumnName(i);switch(c.getType(i)){case Cursor.FIELD_TYPE_INTEGER:o.put(k,c.getLong(i));break;case Cursor.FIELD_TYPE_FLOAT:o.put(k,c.getDouble(i));break;case Cursor.FIELD_TYPE_NULL:o.put(k,JSONObject.NULL);break;default:o.put(k,c.getString(i));}}a.put(o);}}return a;
 }
 void tag(String block,String tag)throws Exception{block(block);db.insertWithOnConflict("knowledge_tags",null,val("block_id",block,"tag",clean(tag,120)),SQLiteDatabase.CONFLICT_IGNORE);}
 void untag(String block,String tag)throws Exception{block(block);db.delete("knowledge_tags","block_id=? AND tag=?",new String[]{block,tag});}
 JSONArray tags(String block)throws Exception{block(block);return read("SELECT tag FROM knowledge_tags WHERE block_id=? ORDER BY tag",block);}
 void property(String block,String name,String value)throws Exception{block(block);db.insertWithOnConflict("knowledge_props",null,val("block_id",block,"name",clean(name,120),"value",clean(value,4000)),SQLiteDatabase.CONFLICT_REPLACE);}
 JSONArray properties(String block)throws Exception{block(block);return read("SELECT name,value FROM knowledge_props WHERE block_id=? ORDER BY name",block);}
 void link(String from,String to,String kind)throws Exception{block(from);block(to);if(from.equals(to))throw new IllegalArgumentException("Self link");db.insertWithOnConflict("knowledge_links",null,val("from_id",from,"to_id",to,"kind",clean(kind,100)),SQLiteDatabase.CONFLICT_IGNORE);}
 void unlink(String from,String to,String kind)throws Exception{block(from);block(to);db.delete("knowledge_links","from_id=? AND to_id=? AND kind=?",new String[]{from,to,kind});}
 JSONArray relations(String id)throws Exception{block(id);return read("SELECT l.from_id,l.to_id,l.kind,b.text AS target_text, CASE WHEN l.from_id=? THEN 'out' ELSE 'in' END AS direction FROM knowledge_links l JOIN blocks b ON b.block_id=CASE WHEN l.from_id=? THEN l.to_id ELSE l.from_id END WHERE (l.from_id=? OR l.to_id=?) AND b.workspace_id=? AND b.status='confirmed' ORDER BY direction,l.kind",id,id,id,id,workspace);}
 JSONArray sources(String id)throws Exception{block(id);return store.getSources(id);}
 JSONObject note(String text)throws Exception{return make(clean(text,200000),new JSONArray(),Collections.emptyList());}
 JSONObject compose(String title,List<String> ids)throws Exception{
  if(ids.isEmpty()||ids.size()>50)throw new IllegalArgumentException("Choose 1–50 blocks");
  StringBuilder md=new StringBuilder("# ").append(clean(title,240));
  JSONArray anchors=new JSONArray();Set<String> seen=new LinkedHashSet<>();for(String id:new LinkedHashSet<>(ids)){JSONObject b=block(id);md.append("\n\n").append(b.optString("text")).append("\n");JSONArray src=store.getSources(id);for(int n=0;n<src.length();n++){JSONObject a=src.getJSONObject(n);String aid=a.optString("anchor_id");if(aid.isEmpty())throw new IllegalStateException("Source ID unavailable");if(seen.add(aid))anchors.put(aid);md.append("\n> 来源：").append(a.optString("name","原件")).append(" · 第 ").append(a.getInt("page")+1).append(" 页 · ").append(aid);}}
  return make(md.toString(),anchors,ids);
 }
 private JSONObject make(String text,JSONArray anchors,List<String> parents)throws Exception{
  db.beginTransaction();try {
   JSONObject draft=store.createDraft(workspace,"human",text,anchors);
   JSONObject confirmed=store.confirmBlock(id(draft),draft.getLong("revision"),UUID.randomUUID().toString());checkApplied(confirmed);
   JSONObject b=block(id(draft));
   for(String parent:new LinkedHashSet<>(parents)){
    JSONObject p=block(parent);link(id(b),parent,"derived");
    ContentValues v=val("child_id",id(b),"parent_id",parent);v.put("parent_revision",p.getLong("revision"));
    db.insertWithOnConflict("knowledge_derivations",null,v,SQLiteDatabase.CONFLICT_IGNORE);
   }
   db.setTransactionSuccessful();return b;
  }finally{db.endTransaction();}
 }
 private static void checkApplied(JSONObject result)throws Exception{if(!"applied".equals(result.optString("result")))throw new IllegalStateException("版本冲突，请重新打开内容");}
 JSONObject edit(String id,long rev,String text)throws Exception{block(id);JSONObject r=store.editBlock(id,rev,clean(text,200000),"human",UUID.randomUUID().toString());checkApplied(r);return r;}
 JSONObject move(String id,String parent,int position,long revision)throws Exception{block(id);if(parent!=null)block(parent);JSONObject r=store.moveBlock(id,parent,position,revision,UUID.randomUUID().toString());checkApplied(r);return r;}
 JSONArray split(String id,int offset)throws Exception{
  JSONObject b=block(id);String text=b.getString("text");
  if(offset<=0||offset>=text.length()||Character.isHighSurrogate(text.charAt(offset-1)))throw new IllegalArgumentException("Invalid split boundary");
  JSONArray src=sources(id),anchors=new JSONArray();for(int i=0;i<src.length();i++)anchors.put(src.getJSONObject(i).getString("anchor_id"));
  // Keep the original as reference; both parts are independent derived siblings.
  db.beginTransaction();try{JSONArray out=new JSONArray().put(make(clean(text.substring(0,offset),200000),anchors,Collections.singletonList(id))).put(make(clean(text.substring(offset),200000),anchors,Collections.singletonList(id)));db.setTransactionSuccessful();return out;}finally{db.endTransaction();}
 }
 /** Rebuild the derived full-text index from confirmed authoritative content; no content mutation. */
 void rebuildIndex() {
  db.beginTransaction();try{db.execSQL("DELETE FROM knowledge_fts");db.execSQL("INSERT INTO knowledge_fts(block_id,text) SELECT block_id,text FROM blocks WHERE status='confirmed'");db.setTransactionSuccessful();}finally{db.endTransaction();}
 }
 JSONArray search(String query,String tag,int limit)throws Exception{
  limit=Math.min(MAX_RESULTS,Math.max(1,limit));query=query==null?"":query.trim();tag=tag==null?"":tag.trim();
  if(query.length()>1000||tag.length()>120)throw new IllegalArgumentException("搜索条件过长");
  String expr="\""+query.replace("\"","\"\"")+"\"";
  String base="SELECT DISTINCT b.block_id,b.text,b.revision,b.updated_at FROM blocks b WHERE b.workspace_id=? AND b.status='confirmed' AND (?='' OR instr(lower(b.text),lower(?))>0 OR EXISTS (SELECT 1 FROM knowledge_tags t WHERE t.block_id=b.block_id AND instr(lower(t.tag),lower(?))>0) OR EXISTS (SELECT 1 FROM knowledge_props p WHERE p.block_id=b.block_id AND (instr(lower(p.name),lower(?))>0 OR instr(lower(p.value),lower(?))>0)) OR EXISTS(SELECT 1 FROM block_anchors ba JOIN anchors a ON ba.anchor_id=a.anchor_id JOIN versions v ON v.version_id=a.version_id WHERE ba.block_id=b.block_id AND v.workspace_id=b.workspace_id AND (instr(lower(v.name),lower(?))>0 OR instr(lower(a.original_text),lower(?))>0 OR instr(lower(a.context),lower(?))>0))";
  String tail=") AND (?='' OR EXISTS(SELECT 1 FROM knowledge_tags t WHERE t.block_id=b.block_id AND t.tag=?)) ORDER BY b.updated_at DESC LIMIT ?";
  ArrayList<String> args=new ArrayList<>(Arrays.asList(workspace,query,query,query,query,query,query,query,query));
  if(query.isEmpty()){args.add(tag);args.add(tag);args.add(String.valueOf(limit));return read(base+tail,args.toArray(new String[0]));}
  ArrayList<String> fallback=new ArrayList<>(args);args.add(expr);args.add(tag);args.add(tag);args.add(String.valueOf(limit));
  try{return read(base+" OR b.block_id IN (SELECT block_id FROM knowledge_fts WHERE text MATCH ?)"+tail,args.toArray(new String[0]));}catch(android.database.sqlite.SQLiteException e){
   fallback.add(tag);fallback.add(tag);fallback.add(String.valueOf(limit));return read(base+tail,fallback.toArray(new String[0]));
  }
 }
 JSONArray view(String by)throws Exception{
  if("calendar".equals(by)||"board".equals(by)){
   String name="calendar".equals(by)?"date":"status";
   return read("SELECT b.block_id,b.text,b.revision,coalesce(p.value,'未设置') AS group_name FROM blocks b LEFT JOIN knowledge_props p ON p.block_id=b.block_id AND p.name=? WHERE b.workspace_id=? AND b.status='confirmed' ORDER BY group_name,b.updated_at DESC",name,workspace);
  }
  if("outline".equals(by))return read("SELECT block_id,text,revision,parent_id,position FROM blocks WHERE workspace_id=? AND status='confirmed' ORDER BY position,created_at",workspace);
  return search("","",MAX_RESULTS);
 }
 JSONArray graph()throws Exception{return read("SELECT l.from_id,l.to_id,l.kind FROM knowledge_links l JOIN blocks a ON a.block_id=l.from_id JOIN blocks b ON b.block_id=l.to_id WHERE a.workspace_id=? AND b.workspace_id=? AND a.status='confirmed' AND b.status='confirmed' ORDER BY l.from_id,l.to_id",workspace,workspace);}
 /** Document tree uses original sources/versions from the same store; no path or title is a document identity. */
 JSONObject documentTree()throws Exception{
  JSONArray versions=store.listVersions(workspace), docs=new JSONArray();
  LinkedHashMap<String,JSONObject> groups=new LinkedHashMap<>();
  for(int i=0;i<versions.length();i++){
   JSONObject v=versions.getJSONObject(i);String source=v.getString("source_id"),version=v.getString("version_id");
   JSONObject group=groups.get(source);if(group==null){group=new JSONObject().put("source_id",source).put("name",v.getString("name")).put("versions",new JSONArray());groups.put(source,group);}
   JSONArray rows=read("SELECT b.block_id,b.text,b.revision,a.anchor_id,a.page FROM blocks b JOIN block_anchors ba ON ba.block_id=b.block_id JOIN anchors a ON a.anchor_id=ba.anchor_id WHERE b.workspace_id=? AND b.status='confirmed' AND a.version_id=? ORDER BY a.page,a.char_start,b.created_at",workspace,version);
   group.getJSONArray("versions").put(new JSONObject().put("version_id",version).put("sha256",v.getString("sha256")).put("name",v.getString("name")).put("page_count",v.getInt("page_count")).put("excerpts",rows));
  }
  for(JSONObject group:groups.values())docs.put(group);
  JSONArray notes=read("SELECT b.block_id,b.text,b.revision,b.parent_id,b.position,coalesce(p.value,'未归档') AS folder FROM blocks b LEFT JOIN knowledge_props p ON p.block_id=b.block_id AND p.name='folder' WHERE b.workspace_id=? AND b.status='confirmed' AND (p.value IS NOT NULL OR NOT EXISTS(SELECT 1 FROM block_anchors ba WHERE ba.block_id=b.block_id)) ORDER BY folder,b.position,b.created_at",workspace);
  return new JSONObject().put("documents",docs).put("notes",notes);
 }
 void setFolder(String id,String folder)throws Exception{
  folder=clean(folder,256);String[] names=folder.split("/",-1);if(names.length>6)throw new IllegalArgumentException("最多六层");
  for(String n:names)if(n.trim().isEmpty()||n.equals(".")||n.equals("..")||n.indexOf('\\')>=0)throw new IllegalArgumentException("非法目录名");
  property(id,"folder",folder);
 }
 JSONObject provenanceBundle(String title,List<String> ids)throws Exception{
  JSONObject hand=handoff(title,ids);JSONArray manifest=new JSONArray();HashSet<String> seen=new HashSet<>();
  for(String id:new LinkedHashSet<>(ids)){
   JSONObject b=block(id),item=new JSONObject().put("block_id",id).put("revision",b.getLong("revision")).put("original_text",b.optString("original_text")).put("text",b.getString("text")).put("anchors",sources(id));manifest.put(item);
  }
  return hand.put("schema","paper-provenance-v1").put("blocks",manifest);
 }
 JSONObject context(String query,String tag,JSONArray selectedIds,int budgetChars)throws Exception{
  if(budgetChars<100||budgetChars>100000)throw new IllegalArgumentException("Budget 100–100000 UTF-16 units");
  tag=tag==null?"":tag.trim();LinkedHashSet<String> ids=new LinkedHashSet<>();
  for(int i=0;i<selectedIds.length();i++){String id=selectedIds.getString(i);block(id);ids.add(id);}
  // Select current blocks first, then nearby siblings or adjacent pages of their source, then search.
  LinkedHashSet<String> near=new LinkedHashSet<>();
  for(String id:new ArrayList<>(ids)){
   JSONObject b=block(id);
   if(!b.isNull("parent_id")){
    JSONArray r=read("SELECT b.block_id FROM blocks b WHERE b.workspace_id=? AND b.status='confirmed' AND b.parent_id=? AND b.block_id<>? AND (?='' OR EXISTS(SELECT 1 FROM knowledge_tags t WHERE t.block_id=b.block_id AND t.tag=?)) ORDER BY abs(b.position-?) LIMIT 2",workspace,b.optString("parent_id"),id,tag,tag,String.valueOf(b.getInt("position")));
    for(int i=0;i<r.length();i++)near.add(id(r.getJSONObject(i)));
   }
   JSONArray r=read("SELECT DISTINCT neighbor.block_id FROM block_anchors here JOIN anchors a ON a.anchor_id=here.anchor_id JOIN anchors next ON next.version_id=a.version_id AND abs(next.page-a.page)<=1 JOIN block_anchors n ON n.anchor_id=next.anchor_id JOIN blocks neighbor ON neighbor.block_id=n.block_id WHERE here.block_id=? AND neighbor.workspace_id=? AND neighbor.status='confirmed' AND neighbor.block_id<>? AND (?='' OR EXISTS(SELECT 1 FROM knowledge_tags t WHERE t.block_id=neighbor.block_id AND t.tag=?)) ORDER BY neighbor.updated_at DESC LIMIT 2",id,workspace,id,tag,tag);
   for(int i=0;i<r.length();i++)near.add(id(r.getJSONObject(i)));
  }
  ids.addAll(near);
  JSONArray candidates=search(query,tag,MAX_RESULTS);for(int i=0;i<candidates.length();i++)ids.add(id(candidates.getJSONObject(i)));
  JSONArray out=new JSONArray();boolean cut=false;
  for(String id:ids){JSONObject b=block(id),v=new JSONObject().put("block_id",id).put("revision",b.getLong("revision")).put("text",b.optString("text")).put("sources",sources(id));
   out.put(v);JSONObject envelope=new JSONObject().put("blocks",out).put("truncated",true);
   if(envelope.toString().length()>budgetChars){out.remove(out.length()-1);cut=true;break;}}
  return new JSONObject().put("blocks",out).put("truncated",cut||candidates.length()==MAX_RESULTS);
 }
 void reviewCard(String id,String prompt,long now)throws Exception{
  block(id);ContentValues v=val("block_id",id,"prompt",clean(prompt,2000));v.put("due",now);v.put("repetitions",0);v.put("interval_days",0);v.put("ease",2.5);db.insertWithOnConflict("knowledge_reviews",null,v,SQLiteDatabase.CONFLICT_IGNORE);
 }
 JSONArray due(long now)throws Exception{return read("SELECT r.*, b.text AS answer FROM knowledge_reviews r JOIN blocks b ON b.block_id=r.block_id WHERE b.workspace_id=? AND b.status='confirmed' AND r.due<=? ORDER BY r.due LIMIT 200",workspace,String.valueOf(now));}
 void grade(String id,int score,long now,String event)throws Exception{
  if(score<0||score>5)throw new IllegalArgumentException("rating 0–5");block(id);
  db.beginTransaction();try{
   if(read("SELECT event_id FROM knowledge_review_log WHERE event_id=?",event).length()>0){db.setTransactionSuccessful();return;}
   JSONArray rows=read("SELECT * FROM knowledge_reviews WHERE block_id=?",id);if(rows.length()!=1)throw new IllegalStateException("Card missing");
   JSONObject r=rows.getJSONObject(0);int reps=r.getInt("repetitions"),interval=r.getInt("interval_days");double ease=r.getDouble("ease");
   ease=Math.max(1.3,ease+0.1-(5-score)*(0.08+(5-score)*0.02));
   if(score<3){reps=0;interval=1;}else{reps++;interval=reps==1?1:reps==2?6:(int)Math.min(36500,Math.round(Math.max(1,interval)*ease));}
   ContentValues v=new ContentValues();v.put("repetitions",reps);v.put("interval_days",interval);v.put("ease",ease);v.put("due",now+interval*86400000L);db.update("knowledge_reviews",v,"block_id=?",new String[]{id});
   ContentValues e=val("event_id",clean(event,100),"block_id",id);e.put("rating",score);e.put("at",now);db.insertOrThrow("knowledge_review_log",null,e);db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 JSONArray history(String id)throws Exception{block(id);return read("SELECT rating,at,event_id FROM knowledge_review_log WHERE block_id=? ORDER BY at",id);}
 /** A fresh WordTok compose payload; no replacement or remote write is authorized. */
 JSONObject wordTokPayload(String name, List<String> ids,String operationId)throws Exception{
  clean(name,240);clean(operationId,100);if(!operationId.matches("[A-Za-z0-9_.:-]{1,100}"))throw new IllegalArgumentException("Invalid operation ID");
  LinkedHashSet<String> selected=new LinkedHashSet<>(ids);
  if(selected.isEmpty()||selected.size()>500)throw new IllegalArgumentException("请选择 1–500 张复习卡");
  JSONArray pages=new JSONArray(),entries=new JSONArray();
  for(String id:selected){
   JSONObject b=block(id);JSONArray cards=read("SELECT prompt FROM knowledge_reviews WHERE block_id=?",id);
   if(cards.length()==0)throw new IllegalArgumentException("尚未创建复习卡："+id);
   JSONArray blocks=new JSONArray()
    .put(wordTokBlock(id+"-question","问题",cards.getJSONObject(0).getString("prompt"),true))
    .put(wordTokBlock(id+"-answer","答案",b.getString("text"),false))
    .put(wordTokBlock(id+"-source","来源",sourceLabel(id),false));
   entries.put(new JSONObject().put("id",id).put("layout","reading").put("in_whitelist",true).put("blocks",blocks));
   if(entries.length()==25){pages.put(new JSONObject().put("id","paper-"+operationId+"-"+pages.length()).put("entries",entries));entries=new JSONArray();}
  }
  if(entries.length()>0)pages.put(new JSONObject().put("id","paper-"+operationId+"-"+pages.length()).put("entries",entries));
  JSONObject result=new JSONObject().put("name",name).put("operation_id",operationId).put("pages",pages);
  if(result.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>950000)throw new IllegalArgumentException("超过 WordTok 单请求容量，请分批导出");
  return result;
 }
 /** WordTok Android paste/import parser accepts an array of entries, not the MCP envelope. */
 JSONArray wordTokImportCards(String name,List<String> ids,String operationId)throws Exception{
  JSONObject p=wordTokPayload(name,ids,operationId);JSONArray out=new JSONArray(),pages=p.getJSONArray("pages");
  for(int i=0;i<pages.length();i++){JSONArray entries=pages.getJSONObject(i).getJSONArray("entries");for(int n=0;n<entries.length();n++)out.put(entries.getJSONObject(n));}
  return out;
 }
 private JSONObject wordTokBlock(String id,String label,String text,boolean visible)throws Exception{return new JSONObject().put("id",id).put("label",label).put("text",text).put("format","text").put("initially_visible",visible);}
 JSONArray reviewCards()throws Exception{return read("SELECT r.*, b.text AS answer FROM knowledge_reviews r JOIN blocks b ON b.block_id=r.block_id WHERE b.workspace_id=? AND b.status='confirmed' ORDER BY r.due",workspace);}
 String sourceLabel(String id)throws Exception{
  JSONArray src=sources(id);if(src.length()==0)return "人工笔记 · Paper "+id;
  StringBuilder out=new StringBuilder("Paper "+id);
  for(int i=0;i<src.length();i++){JSONObject a=src.getJSONObject(i);out.append("\n").append(a.optString("name","原件")).append(" · p.").append(a.getInt("page")+1).append(" · ").append(a.getString("anchor_id"));}
  return out.toString();
 }
 /** Markdown handoff carries explicit origin IDs; the receiving editor attaches IDs to exact line blocks. */
 JSONObject handoff(String title,List<String> ids)throws Exception {
  if(ids.isEmpty()||ids.size()>50)throw new IllegalArgumentException("Choose 1–50 excerpts");
  JSONArray lines=new JSONArray(),lineSources=new JSONArray();
  lines.put("# "+clean(title,240));lineSources.put(new JSONArray());
  for(String id:new LinkedHashSet<>(ids)){
   JSONObject b=block(id);JSONArray a=sources(id),refs=new JSONArray();
   for(int i=0;i<a.length();i++)refs.put(a.getJSONObject(i).getString("anchor_id"));
   lines.put("");lineSources.put(new JSONArray());
   for(String line:b.getString("text").split("\n",-1)){lines.put(line);lineSources.put(new JSONArray(refs.toString()));}
   lines.put("> "+sourceLabel(id).replace("\n"," | "));lineSources.put(new JSONArray(refs.toString()));
  }
  StringBuilder md=new StringBuilder();for(int i=0;i<lines.length();i++){if(i>0)md.append('\n');md.append(lines.getString(i));}
  return new JSONObject().put("title",title).put("markdown",md.toString()).put("line_sources",lineSources);
 }
 /** Metadata-only export. IDs/revisions bind the backup to PaperStore; body/originals require a workspace backup. */
 JSONObject backupMetadata()throws Exception{
  JSONObject out=new JSONObject().put("schema",1).put("workspace",workspace);
  out.put("blocks",read("SELECT block_id,revision FROM blocks WHERE workspace_id=? AND status='confirmed' ORDER BY block_id",workspace));
  String scope=" JOIN blocks b ON b.block_id=t.block_id WHERE b.workspace_id=? AND b.status='confirmed'";
  for(String table:new String[]{"knowledge_tags","knowledge_props","knowledge_reviews","knowledge_review_log"})out.put(table,read("SELECT t.* FROM "+table+" t"+scope,workspace));
  out.put("knowledge_links",graph());
  out.put("knowledge_derivations",read("SELECT d.* FROM knowledge_derivations d JOIN blocks a ON a.block_id=d.child_id JOIN blocks b ON b.block_id=d.parent_id WHERE a.workspace_id=? AND b.workspace_id=? AND a.status='confirmed' AND b.status='confirmed'",workspace,workspace));
  return out;
 }
 /** Merge restores missing metadata; refuses stale/missing blocks and conflicting existing records. Atomic on all failures. */
 void restoreMetadata(JSONObject backup)throws Exception{
  if(backup.getInt("schema")!=1||!workspace.equals(backup.getString("workspace")))throw new IllegalArgumentException("备份与工作区不匹配");
  String[] tables={"knowledge_tags","knowledge_props","knowledge_reviews","knowledge_review_log","knowledge_links","knowledge_derivations"};
  String[][] keys={{"block_id","tag"},{"block_id","name"},{"block_id"},{"event_id"},{"from_id","to_id","kind"},{"child_id","parent_id","parent_revision"}};
  Set<String> permitted=new HashSet<>();db.beginTransaction();try{
   JSONArray manifest=backup.getJSONArray("blocks");
   for(int i=0;i<manifest.length();i++){JSONObject m=manifest.getJSONObject(i);String id=m.getString("block_id");if(block(id).getLong("revision")!=m.getLong("revision"))throw new IllegalStateException("块版本不同，未恢复："+id);permitted.add(id);}
   for(int t=0;t<tables.length;t++){
    JSONArray rows=backup.getJSONArray(tables[t]);for(int i=0;i<rows.length();i++){
     JSONObject row=rows.getJSONObject(i);ContentValues values=new ContentValues();Iterator<String> it=row.keys();
     while(it.hasNext()){String col=it.next();Object value=row.get(col);if(col.equals("block_id")||col.endsWith("_id")&&!col.equals("event_id"))if(!permitted.contains(String.valueOf(value)))throw new SecurityException("备份包含未授权块");
      if(value instanceof Number){if(value instanceof Double||value instanceof Float)values.put(col,((Number)value).doubleValue());else values.put(col,((Number)value).longValue());}else if(value instanceof String)values.put(col,(String)value);else throw new IllegalArgumentException("非法备份字段");}
     StringBuilder where=new StringBuilder();String[] args=new String[keys[t].length];for(int n=0;n<args.length;n++){if(n>0)where.append(" AND ");where.append(keys[t][n]).append("=?");args[n]=row.getString(keys[t][n]);}
     JSONArray existing=read("SELECT * FROM "+tables[t]+" WHERE "+where,args);
     if(existing.length()==0)db.insertOrThrow(tables[t],null,values);else{
      JSONObject prior=existing.getJSONObject(0);Iterator<String> fields=row.keys();while(fields.hasNext()){String f=fields.next();if(!prior.has(f)||!String.valueOf(prior.get(f)).equals(String.valueOf(row.get(f))))throw new IllegalStateException("元数据冲突，未恢复："+tables[t]);}
     }
    }
   }
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
 }
 String exportCards(long now)throws Exception{
  JSONArray cards=due(now);StringBuilder csv=new StringBuilder("front,back,source_ids\r\n");
  for(int i=0;i<cards.length();i++){JSONObject r=cards.getJSONObject(i);csv.append(quote(r.getString("prompt"))).append(",").append(quote(r.getString("answer"))).append(",").append(quote(sources(r.getString("block_id")).toString())).append("\r\n");}
  return csv.toString();
 }
 private static String quote(String s){return "\""+s.replace("\"","\"\"")+"\"";}
}
