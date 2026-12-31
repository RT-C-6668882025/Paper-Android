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
