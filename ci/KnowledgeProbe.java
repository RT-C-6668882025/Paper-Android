package studio.paper.workspace;
import org.json.*;
import java.util.*;

/** Instrumented module test: invoke on synthetic workspace (not user content). */
final class KnowledgeProbe {
 static void check(boolean result,String msg){if(!result)throw new AssertionError(msg);}
 static void run(PaperStore store,String workspace)throws Exception{
  PaperKnowledge k=new PaperKnowledge(store,workspace);
  String token=UUID.randomUUID().toString();
  JSONObject a=k.note("reluctant "+token), b=k.note("中文 "+token+" term");
  String A=PaperKnowledge.id(a),B=PaperKnowledge.id(b);
  check(!A.equals(B),"stable unique ids");
  k.tag(A,"wrong");k.tag(A,"wrong");
  check(k.tags(A).length()==1,"tag dedup");
  k.property(A,"status","复习");k.property(A,"date","2027-01-02");
  check(k.properties(A).length()==2,"properties");
  k.link(A,B,"reference");k.link(A,B,"reference");
  check(k.relations(A).length()==1,"forward");
  check(k.relations(B).length()==1,"backlink");
  check(k.search(token,"wrong",20).length()==1,"tag filter");
  check(k.search("中文","",20).length()>=1,"Chinese substring");
  String revised="changed "+UUID.randomUUID();
  k.edit(B,b.getLong("revision"),revised);
  check(k.search(revised,"",20).length()==1,"index update");
  JSONObject ctx=k.context(token,"wrong",new JSONArray().put(A),10000);
  check(ctx.getJSONArray("blocks").length()==1,"scoped context");
  JSONObject tiny=k.context(token,"wrong",new JSONArray().put(A),100);
  check(tiny.toString().length()<=100&&tiny.getBoolean("truncated"),"budget");
  long now=System.currentTimeMillis();k.reviewCard(A,"meaning?",now);k.reviewCard(A,"dup",now);
  check(k.due(now).length()==1,"review card dedup");
  String event=UUID.randomUUID().toString();k.grade(A,4,now,event);k.grade(A,4,now,event);
  check(k.history(A).length()==1,"retry idempotent");
  check(k.due(now).length()==0,"next review future");
  check(k.due(now+86400000L).length()==1,"first interval one day");
  check(k.exportCards(now+86400000L).contains("meaning?"),"CSV");
  k.unlink(A,B,"reference");
  check(k.relations(B).length()==0,"unlink not source delete");
  check(k.block(B).getString("text").equals(revised),"linked source retained");
  JSONObject moved=k.move(B,A,1,k.block(B).getLong("revision"));
  check(A.equals(k.block(B).optString("parent_id")),"outline parent");
  boolean conflict=false;try{k.edit(B,b.getLong("revision"),"bad stale write");}catch(IllegalStateException e){conflict=true;}
  check(conflict&&k.block(B).getString("text").equals(revised),"stale write rejected");
  JSONArray split=k.split(A,9);check(split.length()==2&&k.block(A).getString("text").contains(token),"split preserves parent");
  JSONObject composite=k.compose("combined",Arrays.asList(A,B));check(k.relations(PaperKnowledge.id(composite)).length()==2,"composed parent links");
  PaperKnowledge reopened=new PaperKnowledge(store,workspace);
  check(reopened.tags(A).length()==1&&reopened.history(A).length()==1,"persistent records");
  check(reopened.search(revised,"",20).length()>=1,"index survives re-open");
 }
}
