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
 public static void run(Context c)throws Exception {
  String dbName="paper-store-probe-"+UUID.randomUUID()+".db",ws="probe";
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
   try(FileOutputStream out=new FileOutputStream(original,true)){out.write(new byte[]{10,37,10});}
   JSONObject changed=store.importSource(ws,"probe://sheet","fixture.pdf","application/pdf",2,original);
   check(!vid.equals(changed.getString("version_id"))&&ver.getString("source_id").equals(changed.getString("source_id")),"same URI new version");
   check(store.openOriginal(vid).length()==ver.getLong("byte_count"),"old version survives");
   boolean rejected=false;try{store.createDraft("other","agent","leak",new JSONArray().put(second));}catch(IllegalArgumentException e){rejected=true;}
   check(rejected&&store.listBlocks("other",false).length()==0,"cross-workspace link rollback");
   System.out.println("PaperStoreProbe: import/dedup/version, anchors/corrections/transactions/replay/reopen, geometry/job, workspace isolation PASS");
  }finally{store.close();c.deleteDatabase(dbName);original.delete();}
 }
}
