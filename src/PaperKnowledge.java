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
  JSONArray anchors=new JSONArray();Set<String> seen=new LinkedHashSet<>();for(String id:new LinkedHashSet<>(ids)){JSONObject b=block(id);md.append("\n\n").append(b.optString("text")).append("\n");JSONArray src=store.getSources(id);for(int n=0;n<src.length();n++){JSONObject a=src.getJSONObject(n);String aid=a.optString("anchor_id");if(aid.isEmpty())throw new IllegalStateException("Source ID unavailable");if(seen.add(aid))anchors.put(aid);md.append("\n> 来源：").append(aid);}}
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
 JSONArray search(String query,String tag,int limit)throws Exception{
  limit=Math.min(MAX_RESULTS,Math.max(1,limit));query=query==null?"":query.trim();tag=tag==null?"":tag.trim();
  // FTS match is an optimization: substring fallback covers Chinese characters and punctuation.
  String expr="\""+query.replace("\"","\"\"")+"\"";
  String sql="SELECT DISTINCT b.block_id,b.text,b.revision,b.updated_at FROM blocks b WHERE b.workspace_id=? AND b.status='confirmed' AND (?='' OR instr(lower(b.text),lower(?))>0 OR b.block_id IN (SELECT block_id FROM knowledge_fts WHERE text MATCH ?)) AND (?='' OR EXISTS(SELECT 1 FROM knowledge_tags t WHERE t.block_id=b.block_id AND t.tag=?)) ORDER BY b.updated_at DESC LIMIT ?";
  if(query.isEmpty())expr="\"_\"";
  try{return read(sql,workspace,query,query,expr,tag,tag,String.valueOf(limit));}catch(android.database.sqlite.SQLiteException e){
   // Punctuation-only terms not accepted by SQLite FTS lexer.
   return read("SELECT b.block_id,b.text,b.revision,b.updated_at FROM blocks b WHERE b.workspace_id=? AND b.status='confirmed' AND instr(lower(b.text),lower(?))>0 AND (?='' OR EXISTS(SELECT 1 FROM knowledge_tags t WHERE t.block_id=b.block_id AND t.tag=?)) ORDER BY b.updated_at DESC LIMIT ?",workspace,query,tag,tag,String.valueOf(limit));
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
 JSONObject context(String query,String tag,JSONArray selectedIds,int budgetChars)throws Exception{
  if(budgetChars<100||budgetChars>100000)throw new IllegalArgumentException("Budget 100–100000 UTF-16 units");
  LinkedHashSet<String> ids=new LinkedHashSet<>();
  for(int i=0;i<selectedIds.length();i++){String id=selectedIds.getString(i);block(id);ids.add(id);}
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
 String exportCards(long now)throws Exception{
  JSONArray cards=due(now);StringBuilder csv=new StringBuilder("front,back,source_ids\r\n");
  for(int i=0;i<cards.length();i++){JSONObject r=cards.getJSONObject(i);csv.append(quote(r.getString("prompt"))).append(",").append(quote(r.getString("answer"))).append(",").append(quote(sources(r.getString("block_id")).toString())).append("\r\n");}
  return csv.toString();
 }
 private static String quote(String s){return "\""+s.replace("\"","\"\"")+"\"";}
}
