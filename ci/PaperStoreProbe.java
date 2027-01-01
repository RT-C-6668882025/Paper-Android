package studio.paper.workspace;

import android.content.Context;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import org.json.*;
import java.io.*;
import java.util.UUID;

/** Run via instrumentation target context. Synthetic PDF only; no real user files. */
public final class PaperStoreProbe {
 private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
 private static JSONArray rect(double y)throws JSONException{return new JSONArray().put(new JSONArray().put(.2).put(y).put(.4).put(y+.05));}
 static void testLegacyArchive(Context c,PaperStore store,File backup,int format)throws Exception{
  PaperStoreArchive.checkArchiveSize(1024L*1024*1024+1);
  PaperStoreArchive.checkArchiveSize(PaperStoreArchive.MAX_ARCHIVE);
  boolean refused=false;
  try{PaperStoreArchive.checkArchiveSize(PaperStoreArchive.MAX_ARCHIVE+1);}catch(IOException expected){refused=true;}
  check(refused,"compressed archive boundary");
  File old=File.createTempFile("legacy-paper-",".zip",c.getCacheDir());
  String target="legacy_"+UUID.randomUUID();
  File root=new File(new File(c.getFilesDir(),"composer"),target);
  try{
   try(java.util.zip.ZipFile src=new java.util.zip.ZipFile(backup);
       java.util.zip.ZipOutputStream out=new java.util.zip.ZipOutputStream(new FileOutputStream(old))){
    JSONObject m=new JSONObject(new String(PaperStoreArchive.read(src,"manifest.json",PaperStoreArchive.MAX_MANIFEST),"UTF-8"));
    m.remove("page_state");m.put("schema_version",format);
    JSONObject tables=m.getJSONObject("tables"),originals=m.getJSONObject("originals");
    if(format<5){
     tables.remove("renditions");
     JSONObject sources=new JSONObject();JSONArray versions=tables.getJSONArray("versions");
     for(int i=0;i<versions.length();i++){
      String hash=versions.getJSONObject(i).getString("sha256");sources.put(hash,originals.getLong(hash));
     }
     m.put("originals",sources);
    }
    if(format==3){tables.remove("page_layout");tables.remove("page_layout_words");}
    byte[] bytes=m.toString().getBytes("UTF-8");
    java.util.Enumeration<? extends java.util.zip.ZipEntry> entries=src.entries();
    while(entries.hasMoreElements()){
     java.util.zip.ZipEntry e=entries.nextElement();String name=e.getName();
     if(name.startsWith("originals/")&&!m.getJSONObject("originals").has(name.substring(10)))continue;
     out.putNextEntry(new java.util.zip.ZipEntry(name));
     if(name.equals("manifest.json"))out.write(bytes);
     else if(name.equals("manifest.sha256"))out.write(PaperStoreArchive.digest(bytes).getBytes("US-ASCII"));
     else try(InputStream in=src.getInputStream(e)){PaperStoreArchive.copyArchive(in,out,c.getCacheDir());}
     out.closeEntry();
    }
   }
   JSONObject result=store.restoreWorkspace(old,target);
   check(!result.getBoolean("includes_page_state")&&store.listVersions(target).length()==3&&
    new File(root,"testdoc/head.json").isFile()&&new File(root,"testdoc/assets/test.png").length()==3,"v"+format+" sources and composer without page settings");
  }finally{old.delete();PaperStoreArchive.deleteDir(root);}
 }
 static void testFaults(Context c,File fixture)throws Exception{
  String dbName="paper-fault-"+UUID.randomUUID()+".db",ws="fault_"+UUID.randomUUID();
  PaperStore store=new PaperStore(c,dbName);File copied=File.createTempFile("paper-moving-original-",".pdf",c.getCacheDir()),moved=new File(copied.getPath()+".moved"),encrypted=File.createTempFile("paper-encrypted-",".pdf",c.getCacheDir());
  try{
   try(InputStream in=new FileInputStream(fixture);OutputStream out=new FileOutputStream(copied)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
   JSONObject initial=store.importSource(ws,"file:"+copied.getPath(),"source.pdf","application/pdf",2,copied);String vid=initial.getString("version_id");
   check(copied.renameTo(moved),"external original moved");boolean absent=false;
   try{store.importSource(ws,"file:"+copied.getPath(),"source.pdf","application/pdf",2,copied);}catch(FileNotFoundException e){absent=PaperStore.userError(e).contains("移动");}
   check(absent&&store.openOriginal(vid).length()==initial.getLong("byte_count"),"external move does not lose managed original");
   byte[] replacement="different local file".getBytes(java.nio.charset.StandardCharsets.UTF_8);try(OutputStream out=new FileOutputStream(copied)){out.write(replacement);}
   boolean invalidPdf=false;try{store.importSource(ws,"file:"+copied.getPath(),"source.pdf","application/pdf",2,copied);}catch(PaperStore.SourceFailure e){invalidPdf=e.code.equals("CORRUPT_PDF");}
   check(invalidPdf&&store.listVersions(ws).length()==1&&store.openOriginal(vid).length()==initial.getLong("byte_count"),"corrupt same-name replacement rejected");
   try(PDDocument pdf=new PDDocument()){
    pdf.addPage(new PDPage());
    com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy policy=new com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy("test-owner","test-user",new com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission());policy.setEncryptionKeyLength(128);
    pdf.protect(policy);pdf.save(encrypted);
   }
   boolean locked=false;try{store.importSource(ws,"probe://encrypted","locked.pdf","application/pdf",1,encrypted);}catch(PaperStore.SourceFailure e){locked=e.code.equals("ENCRYPTED")&&PaperStore.userError(e).contains("加密");}
   check(locked&&store.listVersions(ws).length()==1,"real encrypted PDF refused with explicit reason");
   boolean invalidEncoding=false;try{store.importSource(ws,"probe://encoding","encoding.txt","text/plain",1,new ByteArrayInputStream(new byte[]{(byte)0xc3,0x28}));}catch(PaperStore.SourceFailure e){invalidEncoding="TEXT_ENCODING".equals(e.code);}
   check(invalidEncoding&&store.listVersions(ws).length()==1,"invalid UTF-8 rejected");
   for(String step:new String[]{"copy","fsync","publish","before_commit"}){
    byte[] payload=("fault-stage-"+step).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    final String where=step;store.setImportFault(s->{if(where.equals(s))throw new IOException("test injected ENOSPC",new android.system.ErrnoException("write",android.system.OsConstants.ENOSPC));});boolean failed=false;
    try{store.importSource(ws,"probe://"+step,step+".txt","text/plain",1,new ByteArrayInputStream(payload));}catch(IOException e){failed=PaperStore.userError(e).contains("空间不足");}
    finally{store.setImportFault(null);}
    check(failed&&store.listVersions(ws).length()==1,"ENOSPC rollback at "+step);
   }
   // A partial input stream stands in for an external provider which fails mid-read.
   boolean interrupted=false;
   try{
    store.importSource(ws,"probe://interrupt","interrupted.txt","text/plain",1,new InputStream(){int call;public int read()throws IOException{if(call++==0){return 'A';}throw new InterruptedIOException("cancel after partial copy");}public int read(byte[] b,int off,int len)throws IOException{if(call++==0){b[off]='A';return 1;}throw new InterruptedIOException("cancel after partial copy");}});
   }catch(InterruptedIOException e){interrupted=PaperStore.userError(e).contains("中断");}
   check(interrupted&&store.listVersions(ws).length()==1,"partial copy canceled, no version row");
   boolean denied=false;
   try{
    store.importSource(ws,"probe://revoke","revoked.txt","text/plain",1,new InputStream(){int call;public int read(){if(call++==0)return 'B';throw new SecurityException("provider access revoked");}public int read(byte[] b,int off,int len){if(call++==0){b[off]='B';return 1;}throw new SecurityException("provider access revoked");}});
   }catch(PaperStore.SourceFailure e){denied="SOURCE_REVOKED".equals(e.code)&&PaperStore.userError(e).contains("撤回");}
   check(denied&&store.listVersions(ws).length()==1,"simulated provider revoked mid-read, no version row");
   // Real SQLite engine hard page limit: a new multi-megabyte BLOB-equivalent text write must hit SQLITE_FULL.
   android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();long pages,max;
   try(android.database.Cursor q=db.rawQuery("PRAGMA page_count",null)){check(q.moveToFirst(),"page count");pages=q.getLong(0);}
   try(android.database.Cursor q=db.rawQuery("PRAGMA max_page_count",null)){check(q.moveToFirst(),"page limit");max=q.getLong(0);}
   try(android.database.Cursor q=db.rawQuery("PRAGMA max_page_count="+pages,null)){check(q.moveToFirst()&&q.getLong(0)==pages,"apply SQLite full limit");}
   boolean full=false;
   try{char[] huge=new char[4*1024*1024];java.util.Arrays.fill(huge,'x');store.createDraft(ws,"probe",new String(huge),new JSONArray());}
   catch(android.database.sqlite.SQLiteFullException e){full=PaperStore.userError(e).contains("空间不足");System.out.println("PaperStoreFaultProbe real "+e.getClass().getSimpleName()+" suppressed cleanup errors="+e.getSuppressed().length);}
   finally{try(android.database.Cursor q=db.rawQuery("PRAGMA max_page_count="+max,null)){check(q.moveToFirst(),"restore SQLite limit");}}
   check(full&&!db.inTransaction()&&store.listBlocks(ws,false).length()==0&&store.listVersions(ws).length()==1,"real SQLite full rolled back and session released");
   JSONObject healthy=store.createDraft(ws,"probe","healthy after page quota reset",new JSONArray());check(healthy.getLong("revision")==1&&store.listBlocks(ws,false).length()==1,"DB remains writable after SQLite full rollback");
   store.close();store=new PaperStore(c,dbName);
   check(store.openOriginal(vid).length()==initial.getLong("byte_count")&&store.listVersions(ws).length()==1&&store.listBlocks(ws,false).length()==1,"restart retains old complete source and later healthy draft after all faults");
   JSONObject retry=store.importSource(ws,"probe://before_commit","before_commit.txt","text/plain",1,new ByteArrayInputStream("fault-stage-before_commit".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   check(store.listVersions(ws).length()==2&&retry.getLong("byte_count")>0,"retry after interrupted publish succeeds once");
   System.out.println("PaperStoreFaultProbe: real SQLITE_FULL, encrypted PDF, corrupted replacement, move/reopen, invalid text; injected ENOSPC at four boundaries, partial read cancel/revoke, rollback/retry PASS");
  }finally{store.close();c.deleteDatabase(dbName);copied.delete();moved.delete();encrypted.delete();}
 }
 public static void run(Context c)throws Exception {
  String dbName="paper-store-probe-"+UUID.randomUUID()+".db",ws="probe_"+UUID.randomUUID();
  File original=File.createTempFile("paper-fixture-",".pdf",c.getCacheDir());
  try(PDDocument pdf=new PDDocument()){
   for(int i=0;i<2;i++){
    PDPage p=new PDPage();p.setRotation(i*90);pdf.addPage(p);
    try(PDPageContentStream out=new PDPageContentStream(pdf,p)){
     for(int y:new int[]{700,300}){out.beginText();out.setFont(PDType1Font.HELVETICA,18);out.newLineAtOffset(100,y);out.showText("reluctant");out.endText();}
    }
   }
   pdf.save(original);
  }
  {
  PdfDraft draft=new PdfDraft(c,ws,"content://test/one","v1");
  check(draft.restore(c,2)==null,"empty draft");
  draft.save(original);
  PdfDraft second=new PdfDraft(c,ws,"content://test/one","v1");
  File resumed=second.restore(c,2);
  check(resumed!=null&&resumed.length()==original.length(),"resume PDF");
  try{
   check(new PdfDraft(c,ws,"content://test/two","v1").restore(c,2)==null,"source isolation");
   check(new PdfDraft(c,ws,"content://test/one","v2").restore(c,2)==null,"version isolation");
   check(new PdfDraft(c,ws+"2","content://test/one","v1").restore(c,2)==null,"workspace isolation");
   try{second.save(new File(c.getCacheDir(),"missing-"+ws));throw new AssertionError("missing source accepted");}catch(IOException expected){}
   File prior=second.restore(c,2);check(prior!=null,"failed save lost draft");prior.delete();
   second.save(resumed);
   try{draft.save(null);throw new AssertionError("stale delete");}catch(IOException expected){}
   second.save(null);
   check(second.restore(c,2)==null&&original.isFile(),"discard keeps original");
  }finally{resumed.delete();}
  }
  testFaults(c,original);
  PaperStore store=new PaperStore(c,dbName);
  try{
   JSONObject ver=store.importSource(ws,"probe://sheet","fixture.pdf","application/pdf",2,original);
   String vid=ver.getString("version_id");
   JSONObject duplicate=store.importSource(ws,"probe://sheet","fixture.pdf","application/pdf",2,original);
   check(duplicate.getBoolean("reused")&&vid.equals(duplicate.getString("version_id")),"duplicate import");
   String first=store.saveAnchor(vid,0,rect(.1),"reluctant","first",0,9).getString("anchor_id");
   String second=store.saveAnchor(vid,0,rect(.6),"reluctant","second",10,19).getString("anchor_id");
   String other=store.saveAnchor(vid,1,rect(.6),"reluctnat","scanner",-1,-1).getString("anchor_id");
   check(!first.equals(second)&&!second.equals(other),"distinct original appearances");
   check(second.equals(store.saveAnchor(vid,0,rect(.6),"reluctant","second",10,19).getString("anchor_id")),"idempotent anchor");
   JSONObject draft=store.createDraft(ws,"user","reluctnat",new JSONArray().put(second).put(other).put(second));String bid=draft.getString("block_id");
   JSONObject edited=store.editBlock(bid,1,"reluctant","human","edit-1");
   check(edited.getLong("revision")==2&&edited.getString("original_text").equals("reluctnat"),"original/corrected split");
   check(store.editBlock(bid,1,"reluctant","human","edit-1").getBoolean("replayed"),"replayed edit");
   boolean mismatch=false;try{store.editBlock(bid,1,"different","human","edit-1");}catch(IllegalArgumentException e){mismatch=true;}
   check(mismatch,"same operation ID must reject altered payload");
   check("conflict".equals(store.editBlock(bid,1,"invalid","agent","stale").getString("result")),"stale write blocked");
   check("confirmed".equals(store.confirmBlock(bid,2,"confirm-1").getString("status")),"confirm");
   String dropped=store.createDraft(ws,"user","unselected",new JSONArray().put(first)).getString("block_id");
   check("discarded".equals(store.removeDraft(dropped,1,"discard-1").getString("status")),"deselect");
   check(store.listBlocks(ws,false).length()==1&&store.listBlocks(ws,true).length()==1,"discard filters");
   String jid=store.startJob(vid,"recognize").getString("job_id");
   store.updateJob(jid,0,1,"paused",null);
   store.setPageGeometry(vid,1,new JSONArray().put(0).put(0).put(612).put(792),90,new JSONArray().put(0).put(1).put(-1).put(0).put(792).put(0));
   store.replaceFragments(vid,1,"probe","1",new JSONArray().put(new JSONObject().put("original_text","reluctnat").put("rects",rect(.6)).put("confidence",.5)));
   store.close();store=new PaperStore(c,dbName);
   check(store.getJob(jid).getInt("next_page")==1&&"paused".equals(store.getJob(jid).getString("state")),"job restart checkpoint");
   store.updateJob(jid,1,2,"complete",null);
   check(store.getPage(vid,1).getInt("rotation")==90&&store.listFragments(vid,1).length()==1,"geometry/fragment restart");
   check(store.getBlock(bid).getString("text").equals("reluctant")&&store.getHistory(bid).length()==3,"reopened history");
   check(store.getSources(bid).length()==2&&second.equals(store.getSources(bid).getJSONObject(0).getString("anchor_id")),"selected second source persists");
   check(other.equals(store.getSources(bid).getJSONObject(1).getString("anchor_id")),"multi-page source persists");
   check(store.getSources(bid).getJSONObject(1).getString("original_text").equals("reluctnat"),"original OCR snapshot stable");
   check(store.openOriginal(vid).length()==original.length(),"immutable original reopens");
   // A changed external file with identical name/URI must produce a new version under same source ID.
   File replacementPdf=File.createTempFile("paper-changed-",".pdf",c.getCacheDir());
   try{try(PDDocument doc=PDDocument.load(original)){doc.getDocumentInformation().setTitle("changed source "+UUID.randomUUID());doc.save(replacementPdf);}java.nio.file.Files.copy(replacementPdf.toPath(),original.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}finally{replacementPdf.delete();}
   JSONObject changed=store.importSource(ws,"probe://sheet","fixture.pdf","application/pdf",2,original);
   check(!vid.equals(changed.getString("version_id"))&&ver.getString("source_id").equals(changed.getString("source_id")),"same URI new version");
   check(store.openOriginal(vid).length()==ver.getLong("byte_count"),"old version survives");
   boolean rejected=false;try{store.createDraft("other","agent","leak",new JSONArray().put(second));}catch(IllegalArgumentException e){rejected=true;}
   check(rejected&&store.listBlocks("other",false).length()==0,"cross-workspace link rollback");
   JSONObject a=store.createDraft(ws,"human","alpha",new JSONArray().put(second));
   JSONObject b=store.createDraft(ws,"human","beta",new JSONArray().put(other));
   JSONArray ids=new JSONArray().put(a.getString("block_id")).put(b.getString("block_id")),revs=new JSONArray().put(1).put(1);
   JSONObject merged=store.mergeDrafts(ids,revs,"human","merge-1").getJSONObject("block");String mid=merged.getString("block_id");
   check(merged.getString("text").equals("alpha\nbeta")&&store.getSources(mid).length()==2&&store.getDerivations(mid).length()==2,"merge preserves both original sources");
   check(store.mergeDrafts(ids,revs,"human","merge-1").getBoolean("replayed"),"merge replay");
   JSONObject split=store.splitDraft(mid,1,5,"human","split-1");JSONArray parts=split.getJSONArray("blocks");
   String left=parts.getJSONObject(0).getString("block_id"),right=parts.getJSONObject(1).getString("block_id");
   check(parts.getJSONObject(0).getString("text").equals("alpha")&&store.getSources(right).length()==2,"split retains original provenance");
   JSONArray ordered=new JSONArray().put(right).put(left);
   check("applied".equals(store.reorderDrafts(ws,ordered,revs,"reorder-1").getString("result")),"reorder complete draft set");
   check(store.getBlock(right).getInt("position")==0&&store.getBlock(left).getInt("position")==1,"persisted order");
   JSONObject parent=store.getBlock(left),child=store.getBlock(right);
   check("applied".equals(store.moveBlock(right,left,0,child.getLong("revision"),"move-1").getString("result")),"move block");
   boolean cycle=false;try{store.moveBlock(left,right,0,parent.getLong("revision"),"cycle");}catch(IllegalArgumentException e){cycle=true;}
   check(cycle,"reject outline cycles");
   store.markRegionAnchor(second,rect(.6).getJSONArray(0));
   check(store.getRegionAnchor(second)!=null&&store.getRegionAnchor(first)==null,"explicit region type");
   JSONArray polygon=new JSONArray().put(new JSONArray().put(.22).put(.61)).put(new JSONArray().put(.37).put(.61)).put(new JSONArray().put(.25).put(.64));store.markRegionPolygon(second,polygon);check(store.getRegionPolygon(second).length()==3,"polygon source");
   JSONArray region=rect(.6).getJSONArray(0);
   JSONArray alternative=new JSONArray().put(new JSONArray().put(.22).put(.61)).put(new JSONArray().put(.37).put(.61)).put(new JSONArray().put(.35).put(.64));
   String lassoA=store.saveRegionAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1,region,polygon).getString("anchor_id");
   String lassoB=store.saveRegionAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1,region,alternative).getString("anchor_id");
   String regionOnly=store.saveRegionAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1,region,null).getString("anchor_id");
   String wordOnly=store.saveAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1).getString("anchor_id");
   check(new java.util.HashSet<String>(java.util.Arrays.asList(lassoA,lassoB,regionOnly,wordOnly)).size()==4,"same bbox/disjoint lasso identities");
   check(lassoA.equals(store.saveRegionAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1,region,polygon).getString("anchor_id"))&&wordOnly.equals(store.saveAnchor(vid,0,rect(.6),"reluctant","lasso",-1,-1).getString("anchor_id")),"lasso/plain exact replay");
   check(!store.getRegionPolygon(lassoA).toString().equals(store.getRegionPolygon(lassoB).toString())&&store.getRegionPolygon(regionOnly)==null&&store.getRegionAnchor(wordOnly)==null,"separate immutable polygon and rectangular/word source types");
   PaperStoreArchive.ensureKnowledge(store.getWritableDatabase());
   JSONArray ink=new JSONArray().put(new JSONObject().put("annotation_id","stroke1").put("mode","PEN").put("color",0xff000000).put("width",.004).put("vector",new JSONArray().put(new JSONArray().put(.22).put(.61).put(.8))).put("anchor_id",second).put("block_id",bid).put("needs_review",false));
   store.getWritableDatabase().execSQL("INSERT INTO paper_ink(version_id,page,revision,strokes,undo_log,redo_log,updated_at) VALUES (?,?,?,?,?,?,?)",new Object[]{vid,0,2,ink.toString(),new JSONArray().put(ink.toString()).toString(),"[]",System.currentTimeMillis()});
   String fragment=store.listFragments(vid,1).getJSONObject(0).getString("fragment_id");
   String paragraph=UUID.randomUUID().toString();
   JSONArray layout=new JSONArray().put(new JSONObject().put("layout_id",paragraph).put("kind","paragraph").put("raw_text","reluctnat").put("rects",rect(.6)).put("child_word_ids",new JSONArray().put(fragment)).put("quality","review").put("fallback","retain image"));
   layout.put(new JSONObject().put("kind","line").put("parent_id",paragraph).put("raw_text","reluctnat").put("rects",rect(.6)).put("child_word_ids",new JSONArray().put(fragment)));
   layout.put(new JSONObject().put("kind","page_metadata").put("rects",new JSONArray()).put("metadata",new JSONObject().put("warnings",new JSONArray().put("manual table review"))));
   store.replacePageLayout(vid,1,layout);JSONArray lr=store.getPageLayout(vid,1);String lineId=lr.getJSONObject(1).getString("layout_id");
   check(lr.length()==3&&lr.getJSONObject(0).getJSONArray("child_word_ids").getString(0).equals(fragment)&&lr.getJSONObject(1).getString("parent_id").equals(paragraph)&&lr.getJSONObject(2).getJSONObject("metadata").getJSONArray("warnings").length()==1,"layout children/hierarchy/metadata");
   store.replacePageLayout(vid,1,layout);check(store.getPageLayout(vid,1).getJSONObject(1).getString("layout_id").equals(lineId),"stable layout ID on retry");
   boolean badLayout=false;try{store.replacePageLayout(vid,0,layout);}catch(IllegalArgumentException e){badLayout=true;}
   check(badLayout&&store.getPageLayout(vid,1).length()==3&&store.getPageLayout(vid,0).length()==0,"foreign layout child rejected");
   store.close();store=new PaperStore(c,dbName);check(store.getPageLayout(vid,1).getJSONObject(1).getString("layout_id").equals(lineId),"layout survives reopen");
   JSONObject selection=store.createDraftsForFragments(vid,new JSONArray().put(fragment),"agent","selection-1");
   check(selection.getJSONArray("blocks").length()==1&&store.createDraftsForFragments(vid,new JSONArray().put(fragment),"agent","selection-1").getBoolean("replayed"),"durable fragment selection");
   check(store.getOperation("selection-1")!=null,"operation lookup");
   JSONObject op=store.beginWorkspaceOperation(vid,"export-1","sha");
   check("applying".equals(op.getString("state"))&&!op.optBoolean("replayed"),"claim export");
   check(store.beginWorkspaceOperation(vid,"export-1","sha").getBoolean("replayed"),"duplicate claim does not execute");
   store.completeWorkspaceOperation(vid,"export-1","sha","done",new JSONObject().put("path","fixture"));
   check("done".equals(store.getWorkspaceOperation(vid,"export-1").getString("state")),"terminal receipt");
   JSONObject tv=store.importSource(ws,"probe://text","fixture.txt","text/plain",2,new ByteArrayInputStream("reluctant\nreluctant".getBytes(java.nio.charset.StandardCharsets.UTF_8)));String textVersion=tv.getString("version_id");check(store.openRendition(textVersion)==null,"new rendition absent");
   JSONObject rendition=store.saveRendition(textVersion,store.openOriginal(vid));check(rendition.getString("sha256").equals(ver.getString("sha256"))&&store.openRendition(textVersion).length()==ver.getLong("byte_count"),"immutable PDF surrogate");
   boolean renditionConflict=false;try{store.saveRendition(textVersion,store.openOriginal(changed.getString("version_id")));}catch(IOException e){renditionConflict=true;}check(renditionConflict&&store.openRendition(textVersion).length()==rendition.getLong("byte_count"),"no surrogate overwrite");
   File backup=File.createTempFile("paper-archive-",".zip",c.getCacheDir());check(backup.delete(),"backup path");
   File malicious=File.createTempFile("paper-unsafe-",".zip",c.getCacheDir());
   File corrupted=File.createTempFile("paper-corrupt-",".zip",c.getCacheDir());
   String destination="restored_"+UUID.randomUUID();
   android.content.SharedPreferences pagePrefs=c.getSharedPreferences("paper_library",0);
   String srcPrefix="organize:"+ws+":",dstPrefix="organize:"+destination+":";
   File sourceComposer=new File(new File(c.getFilesDir(),"composer"),ws),targetComposer=new File(new File(c.getFilesDir(),"composer"),destination),doc=new File(sourceComposer,"testdoc");
   File assets=new File(doc,"assets");check(assets.mkdirs(),"composer fixture");
   Catalog sourceBooks=new Catalog(sourceComposer);
   JSONObject priorBook=sourceBooks.register("旧名称");
   String originalBookId=priorBook.getString("book_id");
   priorBook.put("book","已改名").put("names",new JSONArray().put("已改名"));
   sourceBooks.raw.put("page_owners",new JSONObject().put("testdoc",originalBookId));
   sourceBooks.register("旧名称");sourceBooks.save();
   JSONObject state=new JSONObject().put("library_name","旧名称").put("document_id","testdoc").put("blocks",new JSONArray().put(new JSONObject().put("text","unchanged md").put("sources",new JSONArray().put(second)).put("derived_from_block",bid))).put("revision",1);
   try(FileOutputStream out=new FileOutputStream(new File(doc,"head.json"))){out.write(state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
   try(FileOutputStream out=new FileOutputStream(new File(assets,"test.png"))){out.write(new byte[]{1,2,3});}
   try{
    check(pagePrefs.edit().putStringSet(srcPrefix+"copies",new java.util.HashSet<>(java.util.Arrays.asList("link-one","link-lost")))
      .putString(srcPrefix+"link-one:origin","pdf-testdoc").putString(srcPrefix+"link-lost:origin","pdf-missing")
      .putString(srcPrefix+"link-one:name","alias").putString(srcPrefix+"link-one:path","old/path")
      .putBoolean(srcPrefix+"link-one:trash",true).putBoolean(srcPrefix+"pdf-testdoc:star",true)
      .putInt(srcPrefix+"pdf-testdoc:order",7).commit(),"seed page settings");
    store.setImportFault(step->{if("archive_before_publish".equals(step))throw new InterruptedIOException("injected backup cancellation after zip sync");});boolean backupInterrupted=false;try{store.exportWorkspace(ws,backup);}catch(InterruptedIOException e){backupInterrupted=true;}finally{store.setImportFault(null);}
    check(backupInterrupted&&!backup.exists()&&store.openOriginal(vid).length()==ver.getLong("byte_count"),"failed archive publish leaves old source");
    JSONObject summary=store.exportWorkspace(ws,backup);check(summary.getInt("originals")==3&&backup.isFile(),"source workspace export");
    store.setImportFault(step->{if("restore_before_commit".equals(step))throw new InterruptedIOException("injected restore failure after composer publication");});boolean restoreInterrupted=false;try{store.restoreWorkspace(backup,destination);}catch(InterruptedIOException e){restoreInterrupted=true;}finally{store.setImportFault(null);}
    check(restoreInterrupted&&store.listVersions(destination).length()==0&&!targetComposer.exists(),"restore rollback includes scoped composer directory");
    check(PaperStoreArchive.pageState(pagePrefs,destination).length()==0,"failed restore leaves no page settings");
    JSONObject restored=store.restoreWorkspace(backup,destination);String rvid=restored.getJSONObject("version_id_map").getString(vid),ranchor=restored.getJSONObject("anchor_id_map").getString(second),rbid=restored.getJSONObject("block_id_map").getString(bid);
    check(!vid.equals(rvid)&&!second.equals(ranchor),"restore remaps IDs");
    String restoredTextVersion=restored.getJSONObject("version_id_map").getString(textVersion);check(store.openOriginal(restoredTextVersion).length()==tv.getLong("byte_count")&&store.openRendition(restoredTextVersion).length()==rendition.getLong("byte_count"),"original and rendition restored separately");
    check(store.getVersion(rvid).getString("sha256").equals(ver.getString("sha256"))&&store.openOriginal(rvid).length()==ver.getLong("byte_count"),"restored source digest/size");
    check(store.getBlock(rbid).getString("text").equals("reluctant")&&store.getHistory(rbid).length()==3&&store.getSources(rbid).getJSONObject(0).getString("anchor_id").equals(ranchor),"restored correction/history/source");
    check(store.getRegionAnchor(ranchor)!=null&&store.getRegionPolygon(ranchor).length()==3,"region survives backup");
    JSONObject anchorMap=restored.getJSONObject("anchor_id_map");String restoredA=anchorMap.getString(lassoA),restoredB=anchorMap.getString(lassoB);
    check(!restoredA.equals(restoredB)&&store.getRegionPolygon(restoredA).toString().equals(store.getRegionPolygon(lassoA).toString())&&store.getRegionPolygon(restoredB).toString().equals(store.getRegionPolygon(lassoB).toString()),"backup restores same-bbox distinct polygons");
    JSONArray restoredLayout=store.getPageLayout(rvid,1);String rp=restored.getJSONObject("layout_id_map").getString(paragraph),rf=restored.getJSONObject("fragment_id_map").getString(fragment);check(restoredLayout.length()==3&&restoredLayout.getJSONObject(0).getString("layout_id").equals(rp)&&restoredLayout.getJSONObject(1).getString("parent_id").equals(rp)&&restoredLayout.getJSONObject(0).getJSONArray("child_word_ids").getString(0).equals(rf),"layout graph remapped");
    try(android.database.Cursor cursor=store.getReadableDatabase().rawQuery("SELECT strokes,undo_log FROM paper_ink WHERE version_id=? AND page=0",new String[]{rvid})){check(cursor.moveToFirst(),"ink row restored");JSONObject stroke=new JSONArray(cursor.getString(0)).getJSONObject(0);check(stroke.getString("anchor_id").equals(ranchor)&&stroke.getString("block_id").equals(rbid),"ink references remapped");JSONObject oldStroke=new JSONArray(new JSONArray(cursor.getString(1)).getString(0)).getJSONObject(0);check(oldStroke.getString("anchor_id").equals(ranchor),"ink undo references remapped");}
    File restoredDoc=new File(targetComposer,"testdoc");JSONObject restoredState;try(InputStream in=new FileInputStream(new File(restoredDoc,"head.json"))){restoredState=new JSONObject(new String(PaperStoreArchive.limited(in,4096),java.nio.charset.StandardCharsets.UTF_8));}
    JSONObject restoredBlock=restoredState.getJSONArray("blocks").getJSONObject(0);check(restoredBlock.getJSONArray("sources").getString(0).equals(ranchor)&&restoredBlock.getString("derived_from_block").equals(rbid)&&restoredBlock.getString("text").equals("unchanged md")&&new File(new File(restoredDoc,"assets"),"test.png").length()==3,"composer metadata and bytes restored/remapped");
    check(restored.getBoolean("includes_page_state")&&pagePrefs.getStringSet(dstPrefix+"copies",java.util.Collections.emptySet()).equals(pagePrefs.getStringSet(srcPrefix+"copies",null))&&
     "pdf-missing".equals(pagePrefs.getString(dstPrefix+"link-lost:origin",""))&&"pdf-testdoc".equals(pagePrefs.getString(dstPrefix+"link-one:origin",""))&&
     "alias".equals(pagePrefs.getString(dstPrefix+"link-one:name",""))&&"old/path".equals(pagePrefs.getString(dstPrefix+"link-one:path",""))&&
     pagePrefs.getBoolean(dstPrefix+"link-one:trash",false)&&pagePrefs.getBoolean(dstPrefix+"pdf-testdoc:star",false)&&
     pagePrefs.getInt(dstPrefix+"pdf-testdoc:order",0)==7,"v6 scoped page settings and orphan references");
    Catalog recoveredBooks=new Catalog(targetComposer);
    check(recoveredBooks.project(restoredState)&&originalBookId.equals(restoredState.getString("book_id"))&&
      "已改名".equals(restoredState.getString("library_name"))&&
      !originalBookId.equals(recoveredBooks.find("旧名称").getString("book_id")),"legacy page ownership after name reuse and ZIP restore");
    for(int format=3;format<=5;format++)testLegacyArchive(c,store,backup,format);
    boolean occupied=false;try{store.restoreWorkspace(backup,destination);}catch(IOException e){occupied=true;}
    check(occupied&&store.listVersions(destination).length()==3,"conflict-safe restore");
    try(java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(new FileOutputStream(malicious))){z.putNextEntry(new java.util.zip.ZipEntry("../escape"));z.write(0);z.closeEntry();}
    boolean unsafe=false;try{store.restoreWorkspace(malicious,"unsafe");}catch(IOException e){unsafe=true;}
    check(unsafe&&store.listVersions("unsafe").length()==0,"reject Zip traversal");
    try(java.util.zip.ZipFile src=new java.util.zip.ZipFile(backup);java.util.zip.ZipOutputStream out=new java.util.zip.ZipOutputStream(new FileOutputStream(corrupted))){java.util.Enumeration<? extends java.util.zip.ZipEntry> entries=src.entries();boolean changedBytes=false;while(entries.hasMoreElements()){java.util.zip.ZipEntry entry=entries.nextElement();out.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));try(InputStream in=src.getInputStream(entry)){byte[] data=PaperStoreArchive.limited(in,1024*1024);if(!changedBytes&&entry.getName().startsWith("originals/")){check(data.length>0,"nonempty original");data[0]^=1;changedBytes=true;}out.write(data);}out.closeEntry();}check(changedBytes,"mutated source bytes");}
    boolean badHash=false;try{store.restoreWorkspace(corrupted,"corrupt_probe");}catch(IOException e){badHash=e.getMessage().contains("checksum");}check(badHash&&store.listVersions("corrupt_probe").length()==0,"restore rejects same-length tampered source and leaves DB untouched");
   }finally{
    android.content.SharedPreferences.Editor cleanup=pagePrefs.edit();
    for(String savedKey:pagePrefs.getAll().keySet())if(savedKey.startsWith(srcPrefix)||savedKey.startsWith(dstPrefix))cleanup.remove(savedKey);
    cleanup.commit();backup.delete();malicious.delete();corrupted.delete();PaperStoreArchive.deleteDir(sourceComposer);PaperStoreArchive.deleteDir(targetComposer);}
   System.out.println("PaperStoreProbe: import/dedup/version, anchors/corrections/transactions/replay/reopen, geometry/job, workspace isolation PASS");
  }finally{store.close();c.deleteDatabase(dbName);original.delete();}
 }
}
