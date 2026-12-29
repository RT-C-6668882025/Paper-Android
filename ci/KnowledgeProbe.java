package studio.paper.workspace;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Instrumented module test: invoke on synthetic workspace (not user content). */
final class KnowledgeProbe {
 static void check(boolean result,String msg){if(!result)throw new AssertionError(msg);}
 static JSONObject cited(PaperStore store,String workspace,String filename,String text)throws Exception{
  JSONObject v=store.importSource(workspace,"urn:probe:"+UUID.randomUUID(),filename,"text/plain",1,new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
  JSONObject a=store.saveAnchor(v.getString("version_id"),0,new JSONArray().put(new JSONArray().put(0.1).put(0.1).put(0.7).put(0.2)),text,"source context",0,text.length());
  JSONObject d=store.createDraft(workspace,"human",text,new JSONArray().put(a.getString("anchor_id")));
  return store.confirmBlock(PaperKnowledge.id(d),d.getLong("revision"),UUID.randomUUID().toString());
 }
 static Set<String> ids(JSONArray a)throws Exception{Set<String> out=new HashSet<>();for(int i=0;i<a.length();i++)out.add(a.getJSONObject(i).getString("anchor_id"));return out;}
 // Compare decoded values, not JSONObject.toString(): Android escapes '/' as '\\/'.
 static String folderFor(PaperKnowledge k,String id)throws Exception{
  JSONArray notes=k.documentTree().getJSONArray("notes");String folder=null;
  for(int i=0;i<notes.length();i++){JSONObject row=notes.getJSONObject(i);if(id.equals(row.getString("block_id"))){check(folder==null,"duplicate note in tree");folder=row.getString("folder");}}
  check(folder!=null,"exact note appears in document tree");return folder;
 }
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
  JSONObject payload=k.wordTokPayload("probe",Collections.singletonList(A),"probe-2027");
  JSONArray blocks=payload.getJSONArray("pages").getJSONObject(0).getJSONArray("entries").getJSONObject(0).getJSONArray("blocks");
  check(blocks.length()==3&&blocks.getJSONObject(0).getBoolean("initially_visible")&&!blocks.getJSONObject(1).getBoolean("initially_visible"),"WordTok documented visibility");
  check(blocks.getJSONObject(0).getString("text").equals("meaning?")&&blocks.getJSONObject(1).getString("text").equals(k.block(A).getString("text")),"WordTok mapping");
  check(!payload.has("book_id"),"WordTok export does not replace library");
  JSONObject hand=k.handoff("复习讲义",Arrays.asList(A,B));
  check(hand.getString("markdown").split("\n",-1).length==hand.getJSONArray("line_sources").length(),"Markdown/source alignment");
  JSONObject backup=k.backupMetadata();k.untag(A,"wrong");k.restoreMetadata(backup);check(k.tags(A).length()==1,"metadata restore");
  k.property(A,"status","new");boolean failed=false;try{k.restoreMetadata(backup);}catch(IllegalStateException e){failed=true;}check(failed,"metadata conflicting restore blocked");
  check(k.view("board").length()>=2&&k.view("calendar").length()>=2,"view projection");
  // Two independent immutable originals, multi-source card, backlink deletion and split.
  JSONObject ca=cited(store,workspace,"a-source.txt","alpha source "+token),cb=cited(store,workspace,"b-source.txt","beta source "+token);
  String C=PaperKnowledge.id(ca),D=PaperKnowledge.id(cb);
  JSONArray as=k.sources(C),bs=k.sources(D);String va=as.getJSONObject(0).getString("version_id"),vb=bs.getJSONObject(0).getString("version_id");
  check(!va.equals(vb),"distinct source version identities");
  Set<String> expected=new HashSet<>(ids(as));expected.addAll(ids(bs));check(expected.size()==2,"two source anchors");
  byte[] beforeA=java.nio.file.Files.readAllBytes(store.openOriginal(va).toPath()),beforeB=java.nio.file.Files.readAllBytes(store.openOriginal(vb).toPath());
  JSONObject multi=k.compose("two sources",Arrays.asList(C,D));String M=PaperKnowledge.id(multi);
  check(ids(k.sources(M)).equals(expected),"multi-source card exact anchors");
  k.move(M,A,2,multi.getLong("revision"));check(ids(k.sources(M)).equals(expected),"move retains exact sources");
  JSONArray halves=k.split(M,12);
  for(int j=0;j<halves.length();j++)check(ids(k.sources(PaperKnowledge.id(halves.getJSONObject(j)))).equals(expected),"split retains inherited source anchors");
  k.link(A,M,"embed");check(k.relations(M).toString().contains("embed"),"embedded backlink");
  k.unlink(A,M,"embed");check(k.block(M)!=null&&ids(k.sources(M)).equals(expected),"remove embed retains content and anchors");
  check(Arrays.equals(beforeA,java.nio.file.Files.readAllBytes(store.openOriginal(va).toPath()))&&Arrays.equals(beforeB,java.nio.file.Files.readAllBytes(store.openOriginal(vb).toPath())),"linked originals unchanged");
  JSONObject bundle=k.provenanceBundle("two sources",Collections.singletonList(M));
  JSONObject p=bundle.getJSONArray("blocks").getJSONObject(0);
  check(ids(p.getJSONArray("anchors")).equals(expected),"export provenance has both source IDs");
  check(bundle.getString("markdown").contains("a-source.txt")&&bundle.getString("markdown").contains("b-source.txt"),"export readable source citations");
  check(bundle.getString("markdown").split("\n",-1).length==bundle.getJSONArray("line_sources").length(),"export line-source alignment");
  k.setFolder(A,"英语/错题");check("英语/错题".equals(folderFor(k,A)),"nested note folder stored");
  boolean badFolder=false;try{k.setFolder(A,"../escape");}catch(IllegalArgumentException e){badFolder=true;}check(badFolder&&"英语/错题".equals(folderFor(k,A)),"unsafe path rejected without changing folder");
  JSONArray docs=k.documentTree().getJSONArray("documents");check(docs.length()>=2&&docs.toString().contains(va)&&docs.toString().contains(vb),"source document version tree");
  JSONObject neighboring=k.context("no matching text 13e8", "",new JSONArray().put(C),100000);
  JSONArray adjacent=neighboring.getJSONArray("blocks");check(adjacent.length()>1&&C.equals(adjacent.getJSONObject(0).getString("block_id")),"selected first then source neighbor");
  boolean outside=false;PaperKnowledge other=new PaperKnowledge(store,workspace+"-other");String O=PaperKnowledge.id(other.note("outside"));try{k.context("", "",new JSONArray().put(O),2000);}catch(SecurityException e){outside=true;}check(outside,"selection from other workspace rejected");
  PaperKnowledge reopened=new PaperKnowledge(store,workspace);
  check(reopened.tags(A).length()==1&&reopened.history(A).length()==1,"persistent records");
  check(reopened.search(revised,"",20).length()>=1,"index survives re-open");
   check("英语/错题".equals(folderFor(reopened,A)),"nested folder survives re-open");
 }
}
