package studio.paper.workspace;

import android.app.AlertDialog;
import android.graphics.*;
import android.net.Uri;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;

/** Recognition runs against a managed immutable original, never an editable copy. */
final class PaperIntake {
 final Home h;
 final PaperStore store;
 String versionId,workspaceId;
 File original;
 boolean enabled,loading;
 PaperRecognition.Page recognized;
 int rotation,recognizedPage=-1;
 final ArrayList<RectF> highlight=new ArrayList<>();
 String pendingHighlight;
 int pendingPage=-1;
 PaperIntake(Home h){this.h=h;this.store=new PaperStore(h);}
 String workspace(){return h.root==null?"local":UUID.nameUUIDFromBytes(h.root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();}
 void clearDocument(){
  enabled=false;loading=false;recognized=null;recognizedPage=-1;versionId=null;original=null;highlight.clear();pendingHighlight=null;pendingPage=-1;
 }
 void bind(JSONObject v)throws Exception{
  versionId=v.getString("version_id");workspaceId=v.getString("workspace_id");original=new File(v.getString("local_path"));enabled=false;loading=false;recognized=null;recognizedPage=-1;highlight.clear();
 }
 JSONObject preserve(Uri uri,String name,String mime,File file,int count)throws Exception{
  return store.importSource(workspace(),uri.toString(),name,mime,count,file);
 }
 boolean available(){return original!=null&&versionId!=null;}
 void toggle(){
  if(h.busy||h.preview==null)return;
  if(!available()){h.msg("尚未建立原件索引");return;}
  if(h.dirty||!original.equals(h.copy)){h.msg("请先另存编辑版，或从知识库回到原件再识别");return;}
  enabled=!enabled;
  h.select=false;h.styleSelect();
  if(enabled){h.msg("识别模式：点词选择，再点取消；长按拖动框选；可跨页累计");load();}
  else if(h.board!=null)h.board.invalidate();
 }
 void pageChanged(){
  recognized=null;recognizedPage=-1;loading=false;highlight.clear();
 }
 void load(){
  if(!available()||h.preview==null||h.board==null)return;
  if(loading||recognizedPage==h.page)return;
  if(!original.equals(h.copy)){enabled=false;return;}
  final int rev=h.version, pg=h.page; final String vid=versionId,ws=workspaceId; final File f=original;
  final Bitmap bmp=h.preview;
  loading=true;h.msg("正在识别本页…");
  h.work.execute(()->{
   try{
    int rot;
    try(PDDocument doc=PDDocument.load(f)){rot=doc.getPage(pg).getRotation();}
    PaperRecognition.Page data=PaperRecognition.read(f,pg,bmp,true);
    store.setPageGeometry(vid,pg,new JSONArray().put(data.cropX).put(data.cropY).put(data.cropX+data.cropWidth).put(data.cropY+data.cropHeight),data.rotation,new JSONArray().put(1.0/data.cropWidth).put(0).put(0).put(-1.0/data.cropHeight).put(-data.cropX/data.cropWidth).put(1.0+data.cropY/data.cropHeight));
    JSONArray fr=new JSONArray();
    for(PaperRecognition.Word word:data.words){
     JSONArray coords=new JSONArray().put(rect(word.rect));
     JSONObject item=new JSONObject().put("fragment_id",UUID.nameUUIDFromBytes((vid+":"+pg+":"+word.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()).put("original_text",word.text)
      .put("confidence",Float.isNaN(word.confidence)||word.confidence<0?JSONObject.NULL:word.confidence).put("rects",coords);
     fr.put(item);
    }
    store.replaceFragments(vid,pg,"hybrid","1",fr);
    ArrayList<RectF> selected=readHighlights(vid,pg,ws);
    h.runOnUiThread(()->{
     if(rev!=h.version||!vid.equals(versionId))return;
     rotation=rot;recognized=data;recognizedPage=pg;loading=false;highlight.clear();highlight.addAll(selected);
     h.board.invalidate();if(enabled&&data.words.isEmpty())h.msg("本页带文字或 OCR 结果未识别到词，可框选图像；结果需校对");
    });
   }catch(Exception|OutOfMemoryError e){h.runOnUiThread(()->{if(rev==h.version){loading=false;h.msg("识别失败，可重试或框选");}});}
  });
 }
 static JSONArray rect(RectF r)throws JSONException{return new JSONArray().put((double)r.left).put((double)r.top).put((double)r.right).put((double)r.bottom);}
 static RectF rect(JSONArray a)throws JSONException{return new RectF((float)a.getDouble(0),(float)a.getDouble(1),(float)a.getDouble(2),(float)a.getDouble(3));}
 private ArrayList<RectF> readHighlights(String vid,int pg,String ws)throws Exception{
  ArrayList<RectF> result=new ArrayList<>();
  JSONArray items=store.listBlocks(ws,false);
  for(int k=0;k<items.length();k++){
   JSONObject b=items.getJSONObject(k);
   JSONArray sources=store.getSources(b.getString("block_id"));
   for(int j=0;j<sources.length();j++){
    JSONObject a=sources.getJSONObject(j);
    if(!vid.equals(a.optString("version_id"))||pg!=a.optInt("page"))continue;
    JSONArray rr=new JSONArray(a.getString("rects"));
    for(int n=0;n<rr.length();n++)result.add(rect(rr.getJSONArray(n)));
   }
  }
  return result;
 }
 RectF display(RectF r){return PaperRecognition.toDisplay(r,rotation);}
 RectF canonical(RectF r){return PaperRecognition.toCanonical(r,rotation);}
 void draw(Canvas c,Board b){
  if(b.paper==null||!available())return;
  if(!enabled&&highlight.isEmpty())return;
  Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  if(enabled&&recognized!=null){
   for(PaperRecognition.Word w:recognized.words){
    RectF t=display(w.rect);
    p.setColor(0x220077ff);c.drawRect(t.left*b.W(),t.top*b.H(),t.right*b.W(),t.bottom*b.H(),p);
   }
  }
  for(RectF r:highlight){
   RectF t=display(r);
   p.setColor(0x6600b65e);c.drawRect(t.left*b.W(),t.top*b.H(),t.right*b.W(),t.bottom*b.H(),p);
  }
  if(b.intakeDrag!=null){
   RectF t=b.intakeDrag;
   p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(h.dp(2)/b.s);p.setColor(0xff0067d9);
   c.drawRect(t.left*b.W(),t.top*b.H(),t.right*b.W(),t.bottom*b.H(),p);
  }
 }
 void hit(float x,float y){
  if(!enabled)return;
  if(loading||recognized==null){h.msg("正在识别，请稍候或再次点击识别");load();return;}
  RectF q=canonical(new RectF(x,y,x,y));
  PaperRecognition.Word word=recognized.hit(q.centerX(),q.centerY());
  if(word==null){h.msg("此处无文字，可长按拖动选择区域");return;}
  ArrayList<PaperRecognition.Word> list=new ArrayList<>();list.add(word);
  add(list,null,true);
 }
 void selectRegion(RectF box){
  if(!enabled)return;
  if(loading||recognized==null){h.msg("请等待识别完成");return;}
  RectF can=canonical(box);
  List<PaperRecognition.Word> list=recognized.select(can);
  add(list,can,false);
 }
 void add(List<PaperRecognition.Word> words,RectF region,boolean toggle){
  final String vid=versionId,ws=workspaceId; final int pg=h.page,ui=h.version;
  if(vid==null)return;
  if(words.isEmpty()&&region==null)return;
  final PaperRecognition.Page snapshot=recognized;
  h.work.execute(()->{
   try{
    JSONArray rects=new JSONArray();
    StringBuilder text=new StringBuilder();
    for(PaperRecognition.Word w:words){if(text.length()>0)text.append(' ');text.append(w.text);rects.put(rect(w.rect));}
    if(region!=null)rects.put(rect(region));
    String originalText=text.toString();
    StringBuilder context=new StringBuilder();if(snapshot!=null&&snapshot.index==pg)for(PaperRecognition.Word w:snapshot.words){if(context.length()>0)context.append(' ');context.append(w.text);if(context.length()>5000)break;}
    JSONObject a=store.saveAnchor(vid,pg,rects,originalText,context.toString(),-1,-1);
    String aid=a.getString("anchor_id");
    JSONArray blocks=store.listBlocks(ws,false);
    JSONObject old=null;
    for(int j=0;j<blocks.length();j++){
     JSONObject candidate=blocks.getJSONObject(j);
     if(!"draft".equals(candidate.optString("status")))continue;
     JSONArray src=store.getSources(candidate.getString("block_id"));
     if(src.length()==1&&aid.equals(src.getJSONObject(0).optString("anchor_id"))){old=candidate;break;}
    }
    if(old!=null){if(toggle)store.removeDraft(old.getString("block_id"),old.getLong("revision"),UUID.randomUUID().toString());}
    else store.createDraft(ws,"human",originalText,new JSONArray().put(aid));
    ArrayList<RectF> selected=readHighlights(vid,pg,ws);
    h.runOnUiThread(()->{if(h.version==ui){highlight.clear();highlight.addAll(selected);h.board.invalidate();h.msg(oldMessage(toggle,originalText));}});
   }catch(Exception e){h.runOnUiThread(()->h.msg("选择失败，原件未改变："+e.getClass().getSimpleName()));}
  });
 }
 String oldMessage(boolean toggle,String text){return text.isEmpty()?"已保留原始区域":(toggle?"已更新选中状态":"已选中区域");}
 void review(){
  final String ws=workspaceId==null?workspace():workspaceId;
  try{
   JSONArray rows=store.listBlocks(ws,false);
   ArrayList<JSONObject> drafts=new ArrayList<>();
   for(int i=0;i<rows.length();i++){JSONObject b=rows.getJSONObject(i);if("draft".equals(b.optString("status")))drafts.add(b);}
   if(drafts.isEmpty()){h.msg("暂无待校对选区");return;}
   ScrollView scroll=new ScrollView(h);LinearLayout lay=new LinearLayout(h);lay.setOrientation(LinearLayout.VERTICAL);scroll.addView(lay);
   final AlertDialog dlg=new AlertDialog.Builder(h).setTitle("待校对 · "+drafts.size()+" 条").setView(scroll).setPositiveButton("关闭",null).setNeutralButton("合并选区",(d,i)->chooseMerge(drafts)).create();
   for(JSONObject b:drafts){
    TextView item=new TextView(h);item.setPadding(h.dp(16),h.dp(14),h.dp(12),h.dp(14));item.setText(b.optString("text").isEmpty()?"图像区域":b.optString("text"));
    item.setOnClickListener(v->{dlg.dismiss();reviewOne(b);});lay.addView(item,-1,-2);
   }
   dlg.show();
  }catch(Exception e){h.msg("无法打开校对清单");}
 }
 void chooseMerge(ArrayList<JSONObject> drafts){
  String[] items=new String[drafts.size()];boolean[] selected=new boolean[drafts.size()];
  for(int i=0;i<items.length;i++)items[i]=drafts.get(i).optString("text","图像选区");
  new AlertDialog.Builder(h).setTitle("选择要合并的草稿").setMultiChoiceItems(items,selected,(d,i,checked)->selected[i]=checked)
   .setNegativeButton("取消",null).setPositiveButton("合并",(d,i)->{
    try{JSONArray ids=new JSONArray(),revs=new JSONArray();for(int j=0;j<selected.length;j++)if(selected[j]){ids.put(drafts.get(j).getString("block_id"));revs.put(drafts.get(j).getLong("revision"));}
     if(ids.length()<2){h.msg("至少选择两条");return;}store.mergeDrafts(ids,revs,"human",UUID.randomUUID().toString());refresh();review();
    }catch(Exception e){h.msg("合并失败，请刷新草稿");}
   }).show();
 }
 void reviewOne(JSONObject b){
  try{
   final String id=b.getString("block_id");long revision=b.getLong("revision");JSONArray src=store.getSources(id);
   EditText input=new EditText(h);input.setText(b.optString("text"));input.setMinLines(3);input.setGravity(android.view.Gravity.TOP);
   final AlertDialog[] dialog={null};LinearLayout view=new LinearLayout(h);view.setOrientation(LinearLayout.VERTICAL);
   TextView original=new TextView(h);original.setText("原识别："+b.optString("original_text"));view.addView(original);view.addView(input);
   Button split=new Button(h);split.setText("在光标处拆分");split.setOnClickListener(v->{try{int offset=input.getSelectionStart();if(!input.getText().toString().equals(b.optString("text"))){h.msg("请先确认编辑或撤销后拆分");return;}store.splitDraft(id,revision,offset,"human",UUID.randomUUID().toString());if(dialog[0]!=null)dialog[0].dismiss();refresh();review();}catch(Exception e){h.msg("请选择正文中间拆分");}});view.addView(split);
   for(int i=0;i<src.length();i++){
    final JSONObject a=src.getJSONObject(i);Button btn=new Button(h);btn.setText("查看原件 · 第 "+(a.getInt("page")+1)+" 页");
    btn.setOnClickListener(v->{if(dialog[0]!=null)dialog[0].dismiss();h.openSourceAnchor(a);});view.addView(btn);
   }
   dialog[0]=new AlertDialog.Builder(h).setTitle("校对选中内容").setView(view).setNegativeButton("返回",(d,i)->review())
    .setNeutralButton("取消选择",(d,i)->{try{store.removeDraft(id,revision,UUID.randomUUID().toString());refresh();}catch(Exception e){h.msg("取消失败");}})
    .setPositiveButton("确认入库",(d,i)->{
     try{
      JSONObject changed=store.editBlock(id,revision,input.getText().toString(),"human",UUID.randomUUID().toString());
      JSONObject block=store.getBlock(id);
      if(block==null||!input.getText().toString().equals(block.optString("text"))){h.msg("内容已变更，请重新校对");return;}
      store.confirmBlock(id,block.getLong("revision"),UUID.randomUUID().toString());h.msg("已确认入库");refresh();
     }catch(Exception e){h.msg("保存失败："+e.getClass().getSimpleName());}
    }).create();dialog[0].show();
  }catch(Exception e){h.msg("无法打开内容");}
 }
 void refresh(){
  if(h.board!=null&&available()){try{highlight.clear();highlight.addAll(readHighlights(versionId,h.page,workspaceId));h.board.invalidate();}catch(Exception ignored){}}
 }
 void openAnchor(JSONObject a){h.openSourceAnchor(a);}
 void setAnchorHighlight(JSONObject a)throws Exception{
  JSONArray rr=new JSONArray(a.getString("rects"));highlight.clear();for(int n=0;n<rr.length();n++)highlight.add(rect(rr.getJSONArray(n)));
 }
}
