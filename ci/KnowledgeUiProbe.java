package studio.paper.workspace;
import android.app.*;
import android.content.Intent;
import android.content.DialogInterface;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Real dialog/button interactions on an Android Activity with synthetic content only. */
final class KnowledgeUiProbe {
 interface Step{void run()throws Exception;}
 static void check(boolean yes,String name){if(!yes)throw new AssertionError("knowledge UI "+name);}
 static void main(Instrumentation ins,Step job)throws Exception {
  AtomicReference<Throwable> error=new AtomicReference<>();
  ins.runOnMainSync(()->{try{job.run();}catch(Throwable e){error.set(e);}});
  ins.waitForIdleSync();
  if(error.get()!=null)throw new AssertionError("knowledge UI action",error.get());
 }
 static View text(View v,String exact){
  if(v instanceof TextView&&exact.contentEquals(((TextView)v).getText()))return v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View hit=text(g.getChildAt(n),exact);if(hit!=null)return hit;}}
  return null;
 }
 static View find(View v,String exact){View hit=text(v,exact);check(hit!=null,"missing control: "+exact);return hit;}
 static void click(View v,String label){check(find(v,label).performClick(),"click "+label);}
 static View dialog(Dialog d){check(d!=null&&d.isShowing(),"visible dialog");return d.getWindow().getDecorView();}
 static void item(AlertDialog d,int i){dialog(d);ListView l=d.getListView();check(l!=null&&i<l.getCount(),"choice list");check(l.performItemClick(l.getChildAt(Math.min(i,Math.max(0,l.getChildCount()-1))),i,l.getItemIdAtPosition(i)),"choice click");}
 static void value(PaperKnowledgeUi u,String val){dialog(u.entryDialog);u.entryField.setText(val);check(u.entryDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(),"save input");}
 static void switchView(PaperKnowledgeUi u,int i){click(u.body,"视图：表格 / 大纲 / 看板 / 日历 / 关系图");item(u.viewPicker,i);}
 static void closeDetail(PaperKnowledgeUi u){if(u.detailDialog!=null)u.detailDialog.dismiss();}
 static void run(Instrumentation ins,PaperStore store,String workspace)throws Exception {
  Home h=(Home)ins.startActivitySync(new Intent(ins.getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
  try{run(ins,h,store,workspace);}finally{main(ins,h::finish);}
 }
 static void run(Instrumentation ins,Home h,PaperStore store,String workspace)throws Exception{
  String note="UI synthetic note "+UUID.randomUUID();
  String refText="Synthetic source sentence";
  File root=h.getCacheDir();
  JSONObject v=store.importSource(workspace,"urn:paper:test:"+UUID.randomUUID(),"synthetic.txt","text/plain",1,new ByteArrayInputStream(refText.getBytes(StandardCharsets.UTF_8)));
  JSONObject anchor=store.saveAnchor(v.getString("version_id"),0,new JSONArray().put(new JSONArray().put(0.1).put(0.2).put(0.7).put(0.3)),refText,"synthetic context",0,refText.length());
  String aid=anchor.getString("anchor_id");
  JSONObject draft=store.createDraft(workspace,"human",refText,new JSONArray().put(aid));
  store.confirmBlock(PaperKnowledge.id(draft),draft.getLong("revision"),UUID.randomUUID().toString());
  String refId=PaperKnowledge.id(draft);
  PaperKnowledge k=new PaperKnowledge(store,workspace);
  AtomicReference<JSONObject> opened=new AtomicReference<>();AtomicReference<PaperEditor.Document> handed=new AtomicReference<>();
  PaperKnowledgeUi u=new PaperKnowledgeUi(h,k,opened::set,(title,ids)->{
   check(ids.length()==1&&ids.getString(0).equals(refId),"handoff selected ID");
   handed.set(PaperEditor.Document.fromStore(root,store,workspace,title,ids));
  });
  main(ins,()->u.show());check(u.dialog!=null&&u.dialog.isShowing(),"knowledge window shown");
  try{
   main(ins,()->{click(u.body,"快速笔记");value(u,note);});
   JSONArray all=k.search(note,"",5);check(all.length()==1,"note persisted");
   String id=all.getJSONObject(0).getString("block_id");
   main(ins,()->click(u.rows,note));check(u.detailDialog!=null&&u.detailDialog.isShowing(),"detail opens");
   main(ins,()->{click(dialog(u.detailDialog),"加标签");value(u,"UI 错题");});
   check(k.tags(id).getJSONObject(0).getString("tag").equals("UI 错题"),"tag persisted");
   main(ins,()->{check(text(dialog(u.detailDialog),"标签 "+k.tags(id))!=null,"tag displayed after edit");closeDetail(u);u.tag.setText("UI 错题");click(u.body,"查找");});
   check(k.search("","UI 错题",10).length()==1,"tag filter result");check(k.search("synthetic.txt","",10).length()==1,"source filename search");check(k.search("synthetic context","",10).length()==1,"source context search");
   main(ins,()->{View row=find(u.rows,note);ViewGroup parent=(ViewGroup)row.getParent();check(parent instanceof TableRow,"table native row");
    ((TextView)parent.getChildAt(1)).performClick();value(u,"待处理");});
   check(k.view("board").toString().contains("待处理"),"editable table state");
   main(ins,()->switchView(u,2));check("board".equals(u.mode),"board rendered");
   main(ins,()->{View caption=find(u.rows,note);ViewGroup card=(ViewGroup)caption.getParent();click(card,"移动到…");value(u,"完成");});
   check(k.view("board").toString().contains("完成"),"board state move");
   main(ins,()->{switchView(u,0);ViewGroup row=(ViewGroup)find(u.rows,note).getParent();((CheckBox)row.getChildAt(3)).performClick();switchView(u,3);});
   String today=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date());
   String day=String.valueOf(Calendar.getInstance().get(Calendar.DAY_OF_MONTH));
   main(ins,()->{click(u.rows,day);click(dialog(u.dateDialog),"将所选块安排在当天");u.dateDialog.dismiss();});
   check(k.view("calendar").toString().contains(today),"calendar assignment");
   main(ins,()->{switchView(u,0);click(u.rows,note);click(dialog(u.detailDialog),"创建复习卡");value(u,"Meaning?");closeDetail(u);click(u.body,"到期复习");});
   check(u.reviewDialog!=null&&u.reviewDialog.isShowing(),"review shown");
   main(ins,()->{u.reviewDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();item(u.reviewDialog,3);});
   check(k.history(id).length()==1,"review score stored");
   main(ins,()->{u.tag.setText("");click(u.body,"重建搜索索引");u.selection.clear();ViewGroup row=(ViewGroup)find(u.rows,refText).getParent();((CheckBox)row.getChildAt(3)).performClick();click(u.rows,note);click(dialog(u.detailDialog),"链接所选");closeDetail(u);switchView(u,4);click(u.rows,refText);click(dialog(u.detailDialog),"来源 1 · "+refText);});
   check(opened.get()!=null&&aid.equals(opened.get().getString("anchor_id")),"source callback exact anchor");
   PaperKnowledgeUi next=new PaperKnowledgeUi(h,k,opened::set,(title,ids)->{check(ids.length()==1&&ids.getString(0).equals(refId),"handoff selected source");handed.set(PaperEditor.Document.fromStore(root,store,workspace,title,ids));});
   main(ins,()->{next.show();ViewGroup row=(ViewGroup)find(next.rows,refText).getParent();((CheckBox)row.getChildAt(3)).performClick();click(next.body,"所选内容 → 复习讲义");value(next,"UI handoff");});
   PaperEditor.Document document=handed.get();check(document!=null,"editor created");
   check(document.currentPdf().length()>0&&document.currentMd().length()>0,"PDF and Markdown generated");
   JSONArray blocks=document.get().getJSONArray("blocks");
   check(blocks.length()>0&&blocks.getJSONObject(0).getJSONArray("sources").toString().contains(aid),"editor provenance preserved");
   JSONObject round=k.wordTokPayload("UI test",Collections.singletonList(id),"ui-test-"+UUID.randomUUID());
   JSONArray wb=round.getJSONArray("pages").getJSONObject(0).getJSONArray("entries").getJSONObject(0).getJSONArray("blocks");
   check(wb.length()==3&&wb.getJSONObject(0).getString("text").equals("Meaning?")&&wb.getJSONObject(0).getBoolean("initially_visible")&&!wb.getJSONObject(1).getBoolean("initially_visible"),"WordTok pages/entries/blocks mapping");
   JSONArray paste=k.wordTokImportCards("UI test",Collections.singletonList(id),"ui-paste-"+UUID.randomUUID());check(paste.length()==1&&paste.getJSONObject(0).getJSONArray("blocks").toString().equals(wb.toString()),"WordTok paste mapping preserves block IDs/text");
  }finally{main(ins,()->{closeDetail(u);if(u.entryDialog!=null)u.entryDialog.dismiss();if(u.reviewDialog!=null)u.reviewDialog.dismiss();if(u.dateDialog!=null)u.dateDialog.dismiss();if(u.dialog!=null)u.dialog.dismiss();});}
 }
}
