package studio.paper.workspace;
import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.File;

/** Software tablet viewport regression; physical stylus/keyboard remains a separate test. */
final class TabletReviewProbe {
 static View text(View v,String label){
  if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View found=text(g.getChildAt(i),label);if(found!=null)return found;}}
  return null;
 }
 static EditText edit(View v){
  if(v instanceof EditText)return (EditText)v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText found=edit(g.getChildAt(i));if(found!=null)return found;}}
  return null;
 }
 static void run(Probe p,Context ctx)throws Exception{
  File raw=File.createTempFile("paper-tablet-",".pdf",ctx.getCacheDir());IntegrationProbe.fixture(raw);Home h=IntegrationProbe.activity(p,ctx);
  try{
   p.runOnMainSync(()->{h.setRequestedOrientation(0);});
   IntegrationProbe.await(p,()->h.list!=null&&h.list.getChildCount()>0,"tablet library");
   AppearanceProbe.sampleBooks(p,h);Thread.sleep(1600);
   AppearanceProbe.screenshot(p,"TABLET_SHELF");
   java.util.concurrent.atomic.AtomicReference<File> location=new java.util.concurrent.atomic.AtomicReference<>();
   p.runOnMainSync(()->location.set(h.composerRoot()));
   String scope="英语复习";
   Mcp.Library lib=new Mcp.Library(location.get(),true,null,scope);
   String rootPage=lib.call("create_document",Mcp.obj("book",scope,"title","英语语法","content","# Grammar","operation_id","tree-main")).getString("document_id");
   String parent=rootPage;
   for(int j=0;j<2;j++){
    String id=lib.call("create_document",Mcp.obj("book",scope,"title",j==0?"非谓语动词":"动名词练习","content","Practice","operation_id","tree-child-"+j)).getString("document_id");
    long rev=lib.existing(id).get().getLong("revision");
    JSONObject moved=TreeTools.page(lib,"edit_page",Mcp.obj("action","parent","value",parent,"document_id",id,"expected_revision",rev,"operation_id","move-child-"+j));
    TreeTools.page(lib,"set_page_tags",Mcp.obj("document_id",id,"tags","语法,复习","operation_id","tree-tags-"+j,"expected_revision",moved.getLong("revision")));
    parent=id;
   }
   try{
    TreeTools.page(lib,"edit_page",Mcp.obj("document_id",rootPage,"action","parent","value",parent,"expected_revision",lib.existing(rootPage).get().getLong("revision"),"operation_id","cycle"));
    throw new AssertionError("cycle allowed");
   }catch(IllegalArgumentException expected){}
   lib.textApi.staging=new File(h.getCacheDir(),"fixture-parts");
   MediaProbe.attach(lib,rootPage,"示意图.png",MediaProbe.png(),1);
   MediaProbe.attach(lib,rootPage,"录音.wav",MediaProbe.wav(),-1);
   final String leaf=parent;
   p.runOnMainSync(()->{h.chosenBook=scope;h.refreshLibraries();});
   IntegrationProbe.await(p,()->h.activeShelf.byId.containsKey(leaf)&&h.activeShelf.byId.get(leaf).depth==2,"nested shelf");
   Thread.sleep(600);AppearanceProbe.screenshot(p,"TABLET_TREE");
   MediaPanel mediaPanel=new MediaPanel(h,lib.existing(rootPage));
   p.runOnMainSync(mediaPanel::show);Thread.sleep(500);AppearanceProbe.screenshot(p,"TABLET_MEDIA");
   p.runOnMainSync(()->mediaPanel.panelDialog.dismiss());
   java.util.concurrent.atomic.AtomicReference<PageOrganizer> organizer=new java.util.concurrent.atomic.AtomicReference<>();
   p.runOnMainSync(()->{
    PageOrganizer panel=new PageOrganizer(new PageActions(h.activeShelf,scope),"",false);
    organizer.set(panel);panel.open();
   });
   IntegrationProbe.await(p,()->organizer.get().dialog!=null&&organizer.get().dialog.isShowing(),"page organizer");
   Thread.sleep(450);AppearanceProbe.screenshot(p,"TABLET_ORGANIZE");
   p.runOnMainSync(()->{
    PageOrganizer panel=organizer.get();if(panel.rows.size()<2)throw new AssertionError("missing sibling");
    panel.selected.add(rootPage);panel.update();
   });
   Thread.sleep(300);AppearanceProbe.screenshot(p,"TABLET_BATCH");
   p.runOnMainSync(()->organizer.get().dialog.dismiss());
   p.runOnMainSync(()->{View arrow=text(h.activeShelf.details,"⌄");if(arrow==null||!arrow.performClick())throw new AssertionError("no disclosure");});
   IntegrationProbe.await(p,()->text(h.activeShelf.details,"动名词练习")==null,"folded tree");
   p.runOnMainSync(()->{h.activeShelf.filter="语法";h.activeShelf.draw(false);});
   IntegrationProbe.await(p,()->text(h.activeShelf.details,"动名词练习")!=null&&text(h.activeShelf.details,"英语语法")==null,"tag results");
   Thread.sleep(450);AppearanceProbe.screenshot(p,"TABLET_TAGS");
   p.runOnMainSync(()->{h.chosenBook=null;h.foldedPages.clear();h.activeShelf.filter=null;h.activeShelf.draw(false);});
   p.runOnMainSync(()->h.open(Uri.fromFile(raw)));
   IntegrationProbe.await(p,()->h.preview!=null&&h.intake.available()&&h.tabletReviewAvailable()&&!h.busy,"tablet landscape ready");
   p.runOnMainSync(()->h.intake.toggle());
   IntegrationProbe.await(p,()->h.intake.recognized!=null&&h.intake.recognizedPage==0,"tablet native recognition");
   android.graphics.RectF expected=IntegrationProbe.tapSecond(p,h);
   IntegrationProbe.await(p,()->IntegrationProbe.blockForPage(h,0)!=null,"tablet draft");
   JSONObject draft=IntegrationProbe.blockForPage(h,0);String id=draft.getString("block_id");
   p.runOnMainSync(()->h.intake.reviewOne(draft));
   IntegrationProbe.await(p,()->h.tabletReviewPane!=null&&h.tabletReviewPane.getVisibility()==View.VISIBLE&&h.board.getWidth()>0&&h.tabletReviewPane.getWidth()>0&&edit(h.tabletReviewPane)!=null,"tablet pane");
   p.runOnMainSync(()->{if(h.board.getParent()!=h.tabletReviewPane.getParent())throw new AssertionError("not side by side");EditText e=edit(h.tabletReviewPane);e.setText("reluctant tablet corrected");View link=text(h.tabletReviewPane,"查看原件 · 第 1 页");if(link==null||!link.performClick())throw new AssertionError("tablet source control");});
   IntegrationProbe.await(p,()->h.preview!=null&&h.intake.highlight.size()==1&&h.tabletReviewPane!=null&&edit(h.tabletReviewPane)!=null,"tablet source return");
   IntegrationProbe.same(expected,h.intake.highlight.get(0));
   p.runOnMainSync(()->{if(!"reluctant tablet corrected".contentEquals(edit(h.tabletReviewPane).getText()))throw new AssertionError("draft lost on source return");});
   p.snap(h,"TABLET_REVIEW");
   p.runOnMainSync(()->{View save=text(h.tabletReviewPane,"确认入库");if(save==null||!save.performClick())throw new AssertionError("tablet save control");});
   IntegrationProbe.await(p,()->"confirmed".equals(h.intake.store.getBlock(id).optString("status")),"tablet confirm");
   if(!"reluctant tablet corrected".equals(h.intake.store.getBlock(id).optString("text")))throw new AssertionError("tablet correction");
  }finally{p.runOnMainSync(h::finish);raw.delete();}
 }
}

