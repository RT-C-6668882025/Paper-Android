package studio.paper.workspace;

import android.app.Dialog;
import android.view.Window;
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
 String batchStatus="";
 final Map<String,String> pendingEdits=new HashMap<>();
 Dialog reviewSheet;
 void recognitionAI(){hideBubble();new RecognitionPanel(this).open();}
 void updateRecognitionStatus(){
  if(h.selectionPreview==null)return;
  RecognitionRequest task=RecognitionRequest.live();
  String state=task==null?"":task.answer==null?"AI 等待中":"校对 AI 结果";
  if(!state.equals(aiState)){aiState=state;showText();}
 }
 String aiState="";
 final PaperStore store;
 String versionId,workspaceId;
 File original;
 int selectionMode=0; PaperRecognitionBatch.Control batchControl; boolean batchRunning; boolean enabled,loading,inkActive; String recognitionFailure=""; PaperInk ink;
 PaperRecognition.Page recognized;
 int rotation,recognizedPage=-1;
 final ArrayList<RectF> highlight=new ArrayList<>();
 String pendingHighlight;
 int pendingPage=-1;
 PaperIntake(Home h){this.h=h;this.store=new PaperStore(h);}
 String workspace(){return h.root==null?h.prefs.getString("managed_ws","local"):UUID.nameUUIDFromBytes(h.root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();}
 void clearDocument(){resetSpan();chosen="";total=0;
  if(batchControl!=null)batchControl.pause();batchControl=null;batchRunning=false;enabled=false;loading=false;inkActive=false;ink=null;recognized=null;recognizedPage=-1;versionId=null;original=null;highlight.clear();pendingHighlight=null;pendingPage=-1;
 }
 void bind(JSONObject v)throws Exception{
  versionId=v.getString("version_id");workspaceId=v.getString("workspace_id");original=new File(v.getString("local_path"));enabled=false;loading=false;recognized=null;recognizedPage=-1;highlight.clear();
 }
 File displayFile(JSONObject v,File candidate)throws Exception{
  String id=v.getString("version_id");File raw=store.openOriginal(id);if("application/pdf".equals(v.getString("mime")))return raw;
  File saved=store.openRendition(id);if(saved!=null)return saved;
  if(candidate==null)throw new IOException("原始版本缺少固定渲染版");store.saveRendition(id,candidate);saved=store.openRendition(id);if(saved==null)throw new IOException("固定渲染未保存");return saved;
 }
 JSONObject preserve(Uri uri,String name,String mime,File file,int count)throws Exception{
  return store.importSource(workspace(),uri.toString(),name,mime,count,file);
 }
 boolean available(){return original!=null&&versionId!=null;}
 void loadInk(){
  if(!available()||!original.equals(h.copy))return;
  final String id=versionId;final int pg=h.page,token=h.version;
  h.work.execute(()->{try{
   PaperInk model=PaperInk.load(store,id,pg);int rot;
   try(PDDocument pdf=PDDocument.load(original)){rot=pdf.getPage(pg).getRotation();}
   h.runOnUiThread(()->{if(token==h.version&&id.equals(versionId)){ink=model;rotation=rot;if(h.board!=null)h.board.invalidate();}});
  }catch(Exception e){h.runOnUiThread(()->{if(token==h.version&&inkActive)h.msg("笔迹无法加载，请重试");});}});
 }
 void inkMenu(){
  if(!available()||!original.equals(h.copy)){h.msg("请先回到原件；编辑版的旧笔迹需核对定位");return;}
  if(ink==null){loadInk();h.msg("正在加载笔迹，请稍候");return;}
  String[] labels={"钢笔","荧光笔","划线","整笔擦除","套索","移动选中笔迹","删除选中笔迹","撤销笔迹","重做笔迹","允许手指书写："+(ink.fingerDrawing?"是":"否"),"关闭手写模式"};
  h.popup("可编辑矢量批注",labels,i->{
   try{
    if(i<5){enabled=false;h.select=false;h.styleSelect();bar();inkActive=true;ink.mode=PaperInk.Mode.values()[i];if(i==1){ink.color=0x89ffcd00;ink.width=.022f;}else{ink.color=0xff142026;ink.width=.0035f;}
     h.msg("已启用"+labels[i]+"；手指默认平移/翻页");}
    else if(i==5){popupMoveInk();}
    else if(i==6)ink.deleteSelected();
    else if(i==7)ink.undo();else if(i==8)ink.redo();else if(i==9)ink.fingerDrawing=!ink.fingerDrawing;
    else inkActive=false;
    h.board.invalidate();
   }catch(Exception e){h.msg("笔迹修改失败，请重开页面");}
  });
 }
 void popupMoveInk(){
  final PaperInk m=ink;if(m==null)return;
  h.popup("移动套索选中的笔迹",new String[]{"向左","向右","向上","向下"},i->{try{m.moveSelected(i==0?-.02f:i==1?.02f:0,i==2?-.02f:i==3?.02f:0);h.board.invalidate();}catch(Exception e){h.msg("移动失败");}});
 }
 void batch(){
  if(!available()||!original.equals(h.copy)){h.msg("请先回到原件");return;}
  if(loading){h.msg("当前页正在识别，请稍候");return;}
  if(batchRunning){h.popup(batchStatus,new String[]{"暂停并保留进度","取消任务"},i->{PaperRecognitionBatch.Control c=batchControl;if(c!=null){if(i==0)c.pause();else c.cancel();batchStatus="正在结束当前页…";showText();}});return;}
  final String vid=versionId;
  try{
   JSONObject job=store.startJob(vid,"manual-batch");String jid=job.getString("job_id");
   final PaperRecognitionBatch.Control control=new PaperRecognitionBatch.Control();batchControl=control;batchRunning=true;batchStatus="批量识别 "+job.optInt("next_page")+"/"+h.count+" · 暂停或取消";showText();
   new Thread(()->{
    try{
     PaperRecognitionBatch.Result result=PaperRecognitionBatch.run(store,jid,control,progress->{final int done=progress.nextPage,total=progress.total;h.runOnUiThread(()->{if(vid.equals(versionId)&&batchControl==control){batchStatus="批量识别 "+done+"/"+total+" · 暂停或取消";showText();}});});
     final String label=result.state;h.runOnUiThread(()->{if(batchControl==control)h.msg("complete".equals(label)?"批量识别完成":("cancelled".equals(label)?"批量识别已取消":"批量识别已暂停"));});
    }catch(Exception e){h.runOnUiThread(()->{if(batchControl==control)h.msg("识别已暂停，可继续");});}
    finally{h.runOnUiThread(()->{if(batchControl==control){batchControl=null;batchRunning=false;recognizedPage=-1;showText();if(enabled&&!hasSelection())load();}});}
   },"paper-recognition").start();
   h.msg("批量识别已启动；再次点菜单可暂停或取消");
  }catch(Exception e){batchRunning=false;batchControl=null;h.msg("无法启动识别任务");}
 }
 List<PaperRecognition.Word> span=Collections.emptyList();
 int handle;
 PaperRecognition.Word fixed;
 float dxGrip,dyGrip;
 void all(){
  if(recognized==null||recognized.words.isEmpty())return;
  stage(recognized.words,null,null);h.board.invalidate();
 }
 void showText(){
  if(h.selectionPreview==null)return;
  TextView t=h.selectionPreview;
  t.setVisibility(enabled||batchRunning||!aiState.isEmpty()?View.VISIBLE:View.GONE);
  t.setOnClickListener(null);t.setClickable(false);
  if(batchRunning){t.setText(batchStatus);t.setOnClickListener(v->batch());return;}
  if(!aiState.isEmpty()){t.setText(aiState+" · 查看");t.setOnClickListener(v->recognitionAI());return;}
  if(!enabled)return;
  if(loading){t.setText("识别中…");return;}
  if(!span.isEmpty()){
   StringBuilder sb=new StringBuilder();
   for(PaperRecognition.Word w:span){appendWord(sb,w.text);if(sb.length()>80)break;}
   t.setText(sb.toString());return;
  }
  t.setText(recognized==null?"点击重试":recognized.words.isEmpty()?"请框选":"长按选句");
 }
 String chosen="";
 int total;
 RectF pendingRegion;
 List<PointF> pendingPolygon;
 PopupWindow bubble;
 boolean hasSelection(){return !span.isEmpty()||pendingRegion!=null;}
 void hideBubble(){if(bubble!=null){bubble.dismiss();bubble=null;}}
 void cancelSelection(){resetSpan();bar();h.board.invalidate();}
 void stage(List<PaperRecognition.Word> words,RectF region,List<PointF> polygon){
  resetSpan();span=new ArrayList<>(words);pendingRegion=region;pendingPolygon=polygon;
  bar();h.board.invalidate();
 }
 String selectionText(List<PaperRecognition.Word> words,PaperRecognition.Page snapshot){
  Map<String,Integer> lines=new HashMap<>();
  if(snapshot!=null)for(int i=0;i<snapshot.lines.size();i++)
   for(String id:snapshot.lines.get(i).wordIds)lines.put(id,i);
  Integer prev=null;StringBuilder out=new StringBuilder();
  for(PaperRecognition.Word w:words){
   Integer line=lines.get(w.id);
   if(prev!=null&&line!=null&&!prev.equals(line))out.append('\n');
   appendWord(out,w.text);prev=line;
  }
  return out.toString();
 }
 String selectedText(){
  if(h.pageText!=null&&h.pageText.data==recognized){
   String edited=h.pageText.selectedWords(span);if(edited!=null)return edited;
  }
  return selectionText(span,recognized);
 }
 void sendText(){
  String text=selectedText();
  if(text.isEmpty()){h.msg("选区没有文字");return;}
  android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,text);
  h.startActivity(android.content.Intent.createChooser(i,"发送选中文字到 AI 或其他应用"));
 }
 void excerpt(boolean direct){
  if(!hasSelection())return;
  save(new ArrayList<>(span),pendingRegion,false,pendingPolygon,direct);
  cancelSelection();
 }
 void floatMenu(){
  hideBubble();
  Board b=h.board;
  if(!enabled||!hasSelection()||b==null||!b.isAttachedToWindow()||b.getWidth()<h.dp(160))return;
  LinearLayout row=h.box(0);row.setBackground(h.round(0xff323230,18));
  String[] names={"复制","全选","分享","问 AI","翻译"};
  for(int i=0;i<names.length;i++){
   final int n=i;
   TextView v=h.action(n==3&&span.isEmpty()?"AI 识别":names[i],()->{
    if(n==0)copySelection();else if(n==1)all();else if(n==2)sendText();else if(n==4)WordTools.translate(h,selectedText());else if(!span.isEmpty())ReaderAI.open(h,selectedText(),"识别选区");else recognitionAI();
   });
   v.setTextSize(15);v.setTextColor(Color.WHITE);v.setPadding(0,0,0,0);
   v.setEnabled(!span.isEmpty()||i==3||i==1);if(!v.isEnabled())v.setAlpha(.4f);
   row.addView(v,new LinearLayout.LayoutParams(0,-1,1));
  }
  int width=Math.min(h.dp(316),b.getWidth()-h.dp(12)),height=Math.max(h.dp(48),Math.round(26*h.getResources().getDisplayMetrics().scaledDensity));
  bubble=new PopupWindow(row,width,height,false);bubble.setElevation(h.dp(5));bubble.setTouchModal(false);
  RectF first=display(pendingRegion!=null?pendingRegion:span.get(0).rect);
  RectF last=display(pendingRegion!=null?pendingRegion:span.get(span.size()-1).rect);
  int[] loc=new int[2];b.getLocationInWindow(loc);
  int x=(int)(b.page.left+first.centerX()*b.page.width()-width/2);
  int y=(int)(b.page.top+first.top*b.page.height())-height-h.dp(18);
  if(y<0)y=(int)(b.page.top+last.bottom*b.page.height())+h.dp(18);
  bubble.showAtLocation(b,android.view.Gravity.TOP|android.view.Gravity.LEFT,
   loc[0]+Math.max(0,Math.min(x,b.getWidth()-width)),loc[1]+Math.max(0,Math.min(y,b.getHeight()-height)));
 }
 void resetSpan(){hideBubble();pendingRegion=null;pendingPolygon=null;span=Collections.emptyList();handle=0;}
 PaperRecognition.Word nearest(float x,float y,boolean force){
  if(recognized==null)return null;
  float best=force?Float.MAX_VALUE:h.dp(15)*h.dp(15);
  PaperRecognition.Word hit=null;
  for(PaperRecognition.Word w:recognized.words){
   RectF r=display(w.rect);
   float dx=Math.max(0,Math.max(r.left-x,x-r.right))*h.board.page.width();
   float dy=Math.max(0,Math.max(r.top-y,y-r.bottom))*h.board.page.height();
   float d=dx*dx+dy*dy;
   if(d<best){best=d;hit=w;}
  }
  return hit;
 }
 void range(float ax,float ay,float bx,float by){
  PaperRecognition.Word a=nearest(ax,ay,true),b=nearest(bx,by,true);
  if(a!=null&&b!=null){
   span=recognized.range(a.id,b.id);if(h.pageText!=null)h.pageText.queueSync();showText();h.board.invalidate();
  }
 }
 boolean adjust(android.view.MotionEvent e,Board b){
  if(span.isEmpty()||!enabled||pendingRegion!=null)return false;
  int k=e.getActionMasked();
  if(e.getPointerCount()>1){handle=0;return false;}
  RectF l=display(span.get(0).rect),r=display(span.get(span.size()-1).rect);
  float x=(e.getX()-b.page.left)/b.page.width(),y=(e.getY()-b.page.top)/b.page.height();
  if(k==0){
   double left=Math.hypot((x-l.left)*b.page.width(),(y-l.top)*b.page.height()+h.dp(5));
   double right=Math.hypot((x-r.right)*b.page.width(),(y-r.bottom)*b.page.height()-h.dp(5));
   handle=Math.min(left,right)<h.dp(22)?(left<right?1:2):0;
  }
  if(k==0&&handle!=0){hideBubble();
   fixed=span.get(handle==1?span.size()-1:0);
   RectF active=handle==1?l:r;
   dxGrip=(handle==1?active.left:active.right)-x;
   dyGrip=active.centerY()-y;
   b.invalidate();
  }
  if(handle==0)return false;
  if(k==2){
   float xx=x+dxGrip,yy=y+dyGrip;
   PaperRecognition.Word next=nearest(xx,yy,true);
   if(next!=null&&fixed!=null){
    span=recognized.range(fixed.id,next.id);
    handle=span.get(0).id.equals(fixed.id)?2:1;
    b.lensX=b.page.left+xx*b.page.width();b.lensY=b.page.top+yy*b.page.height();
    if(h.pageText!=null)h.pageText.queueSync();showText();b.invalidate();
   }
  }
  if(k==1||k==3){handle=0;bar();b.invalidate();}
  return true;
 }
 void button(String name,Runnable fn,boolean strong){
  TextView t=h.action(name,fn);t.setTextSize(14);t.setSingleLine();t.setPadding(0,0,0,0);t.setMinHeight(h.dp(48));
  if(strong)h.primary(t);
  h.cell((LinearLayout)h.recognitionRow,t);
 }
 static void appendWord(StringBuilder s,String word){
  if(s.length()>0&&!Character.isWhitespace(s.charAt(s.length()-1))&&!word.isEmpty()&&s.charAt(s.length()-1)<128&&word.charAt(0)<128&&".,;:!?)]".indexOf(word.charAt(0))<0)s.append(' ');
  s.append(word);
 }
 void copySelection(){
  String value=selectedText();
  if(value.isEmpty()){h.msg("请先选择文字");return;}
  h.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Paper",value));h.msg("已复制");
 }
 void bar(){
  if(h.recognitionRow==null||h.board==null||h.editing)return;
  if(h.pageText!=null)h.pageText.sync();
  hideBubble();showText();LinearLayout row=(LinearLayout)h.recognitionRow;row.removeAllViews();
  h.floating(row);row.setPadding(h.dp(4),h.dp(3),h.dp(4),h.dp(3));
  if(enabled)h.expandedTools=false;
  h.footer.setVisibility(h.expandedTools&&!h.hidden?View.VISIBLE:View.GONE);
  h.header.setVisibility(enabled?View.GONE:View.VISIBLE);
  if(!enabled){
   if(h.pausedDraft==null&&!h.draftUnavailable){
    button(h.expandedTools?"收起工具":"编辑 PDF",()->{
     if(h.busy)return;
     h.expandedTools=!h.expandedTools;
     if(h.expandedTools){h.select=true;h.styleSelect();h.board.invalidate();}
     if(!h.expandedTools){h.select=false;h.styleSelect();h.board.invalidate();}
     bar();
    },false);
   }
   if(h.dirty)button("查看原件",h::switchPdfView,false);
   else button("识别文字",this::toggle,true);
   button("问 AI",()->ReaderAI.page(h),false);
   return;
  }
  if(hasSelection()){
   button("取消",this::cancelSelection,false);
   button("复制",this::copySelection,false);
   button("存草稿",()->excerpt(false),false);
   button("摘录",()->excerpt(true),true);

   floatMenu();return;
  }
  button("退出",this::toggle,false);
  button(loading?"识别中…":recognized==null?"重试":new String[]{"取词 ▾","框选 ▾","套索 ▾"}[selectionMode],()->{if(!loading&&recognized==null)load();else selectionOptions();},false);
  button("全选",this::all,false);
  button("AI 识别",this::recognitionAI,false);
 }
 void toggle(){
  if(enabled){enabled=false;resetSpan();bar();h.board.invalidate();return;}
  if(h.busy||h.preview==null)return;
  if(!available()){h.msg("尚未建立原件索引");return;}
  if(h.dirty||!original.equals(h.copy)){h.msg("编辑稿已存本机，点「查看原件」即可识别");return;}
  inkActive=false;enabled=!enabled;
  h.select=false;h.styleSelect();bar();h.board.invalidate();
  if(enabled){h.cacheEpoch++;h.nearby.evictAll();h.msg("轻点原图定位文字，拖动全文标题调节高度");load();}
  else if(h.board!=null)h.board.invalidate();
 }
 void pageChanged(){resetSpan();
  recognized=null;recognizedPage=-1;loading=false;recognitionFailure="";ink=null;highlight.clear();
 }
 void load(){
  if(!available()||h.preview==null||h.board==null)return;
  if(loading||recognizedPage==h.page)return;
  if(batchRunning){h.msg("批量识别中，完成或暂停后可点选本页");return;}
  if(!original.equals(h.copy)){enabled=false;return;}
  final int rev=h.version, pg=h.page; final String vid=versionId,ws=workspaceId; final File f=original;
  final Bitmap bmp=h.preview;
  loading=true;recognitionFailure="";bar();
  h.work.execute(()->{
   String stage="page-geometry";try{
    int rot;
    try(PDDocument doc=PDDocument.load(f)){rot=doc.getPage(pg).getRotation();}
    h.runOnUiThread(()->{if(rev==h.version&&vid.equals(versionId))rotation=rot;});
    stage="recognition";PaperRecognition.Page data=PaperRecognitionBatch.recognizePage(f,pg,bmp);stage="persist-layout";
    android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();db.beginTransaction();try{
    store.setPageGeometry(vid,pg,new JSONArray().put(data.cropX).put(data.cropY).put(data.cropX+data.cropWidth).put(data.cropY+data.cropHeight),data.rotation,new JSONArray().put(1.0/data.cropWidth).put(0).put(0).put(-1.0/data.cropHeight).put(-data.cropX/data.cropWidth).put(1.0+data.cropY/data.cropHeight));
    JSONArray fr=new JSONArray();
    for(PaperRecognition.Word word:data.words){
     JSONArray coords=new JSONArray().put(rect(word.rect));
     JSONObject item=new JSONObject().put("fragment_id",UUID.nameUUIDFromBytes((vid+":"+pg+":"+word.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()).put("original_text",word.text)
      .put("confidence",Float.isNaN(word.confidence)||word.confidence<0?JSONObject.NULL:word.confidence).put("rects",coords);
     fr.put(item);
    }
    store.replaceFragments(vid,pg,"hybrid","1",fr);store.replacePageLayout(vid,pg,data.layoutJson(vid));db.setTransactionSuccessful();}finally{db.endTransaction();}
    stage="read-highlights";ArrayList<RectF> selected=readHighlights(vid,pg,ws);
    h.runOnUiThread(()->{
     if(rev!=h.version||!vid.equals(versionId))return;
     rotation=rot;recognized=data;recognizedPage=pg;loading=false;highlight.clear();highlight.addAll(selected);if(enabled)bar();
     h.board.invalidate();if(enabled&&data.words.isEmpty())h.msg("本页未识别到词，可框选原图；结果需校对");else if(enabled&&!data.warnings.isEmpty())h.msg("识别存在 "+data.warnings.size()+" 项提示，请核对原件");
    });
   }catch(Exception|OutOfMemoryError e){String at=stage+":"+e.getClass().getSimpleName();for(StackTraceElement frame:e.getStackTrace())if(frame.getClassName().startsWith("studio.paper.")){at+=" @"+frame.getClassName()+"."+frame.getMethodName()+":"+frame.getLineNumber();break;}final String detail=at;android.util.Log.e("PaperIntake","recognition failure "+detail);h.runOnUiThread(()->{if(rev==h.version){loading=false;recognitionFailure=detail;if(enabled)bar();h.msg("识别失败，可重试或框选");}});}
  });
 }
 static JSONArray rect(RectF r)throws JSONException{return new JSONArray().put((double)r.left).put((double)r.top).put((double)r.right).put((double)r.bottom);}
 static RectF rect(JSONArray a)throws JSONException{return new RectF((float)a.getDouble(0),(float)a.getDouble(1),(float)a.getDouble(2),(float)a.getDouble(3));}
 private ArrayList<RectF> readHighlights(String vid,int pg,String ws)throws Exception{
  ArrayList<RectF> result=new ArrayList<>();
  JSONArray items=store.listBlocks(ws,false);StringBuilder texts=new StringBuilder();int entries=0;
  for(int k=0;k<items.length();k++){
   JSONObject b=items.getJSONObject(k);
   JSONArray sources=store.getSources(b.getString("block_id"));
   for(int j=0;j<sources.length();j++){
    JSONObject a=sources.getJSONObject(j);
    if(!vid.equals(a.optString("version_id")))continue;
    if(j==0&&"draft".equals(b.optString("status"))){entries++;if(texts.length()>0)texts.append('\n');texts.append(b.optString("text"));}
    if(pg!=a.optInt("page"))continue;
    JSONArray rr=new JSONArray(a.getString("rects"));
    for(int n=0;n<rr.length();n++)result.add(rect(rr.getJSONArray(n)));
   }
  }
  if(vid.equals(versionId)){chosen=texts.toString();total=entries;}return result;
 }
 RectF display(RectF r){return PaperRecognition.toDisplay(r,rotation);}
 RectF canonical(RectF r){return PaperRecognition.toCanonical(r,rotation);}
 void draw(Canvas c,Board b){
  if(b.paper==null||!available())return;
  if(!enabled&&highlight.isEmpty())return;
  Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  if(enabled&&h.pageText!=null)h.pageText.paint(c,b,p);
  if(enabled&&!span.isEmpty()){
   float unit=h.dp(1)/b.s;
   for(PaperRecognition.Word w:span){
    RectF t=display(w.rect);p.setColor(0x603084ff);
    c.drawRoundRect(t.left*b.W()-unit,t.top*b.H()-unit,t.right*b.W()+unit,t.bottom*b.H()+unit,unit,unit,p);
   }
   for(int i=0;i<2;i++){
    RectF t=display(span.get(i==0?0:span.size()-1).rect);
    float x=(i==0?t.left:t.right)*b.W(),y=i==0?t.top*b.H()-5*unit:t.bottom*b.H()+5*unit;
    p.setColor(h.blue());p.setStrokeWidth(2*unit);c.drawLine(x,y,x,(i==0?t.bottom:t.top)*b.H(),p);c.drawCircle(x,y,5*unit,p);
   }
  }
  if(enabled&&pendingRegion!=null){RectF r=display(pendingRegion);p.setColor(0x443388ff);c.drawRect(r.left*b.W(),r.top*b.H(),r.right*b.W(),r.bottom*b.H(),p);}
  if(!enabled)for(RectF r:highlight){
   RectF t=display(r);
   p.setColor(0x5505c56b);float pad=h.dp(1)/b.s;c.drawRoundRect(t.left*b.W()-pad,t.top*b.H()-pad,t.right*b.W()+pad,t.bottom*b.H()+pad,2*pad,2*pad,p);
  }
  if(b.intakeDrag!=null&&span.isEmpty()){
   RectF t=b.intakeDrag;
   p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(h.dp(2)/b.s);p.setColor(h.blue());
   c.drawRect(t.left*b.W(),t.top*b.H(),t.right*b.W(),t.bottom*b.H(),p);
  }
 }
 void hit(float x,float y){
  if(!enabled)return;
  if(loading||recognized==null){h.msg("正在识别，请稍候或再次点击识别");load();return;}
  RectF q=canonical(new RectF(x,y,x,y));
  PaperRecognition.Word word=recognized.hit(q.centerX(),q.centerY());
  if(word==null)word=nearest(x,y,false);if(word==null){cancelSelection();return;}
  h.board.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);if(h.selectionPreview!=null)h.selectionPreview.setText(word.text);
  ArrayList<PaperRecognition.Word> list=new ArrayList<>();list.add(word);
  stage(list,null,null);
 }
 void selectionOptions(){
  String[] choices={"点词 / 长按拖选连续句段","长按拖动框选图文","长按画套索选择图文"};
  choices[selectionMode]+=" · 当前";
  h.popup("识别选区方式",choices,i->{selectionMode=i;bar();});
 }
 void dragSelect(RectF box,List<PointF> displayed){
  if(recognized==null){if(loading){h.msg("请等待识别完成");return;}RectF r=canonical(box);if(r.width()<.004f||r.height()<.004f){h.msg("请框选有效图像区域");return;}List<PointF> p=null;if(selectionMode==2&&displayed!=null&&displayed.size()>=3){p=new ArrayList<>();for(PointF pt:displayed){RectF c=canonical(new RectF(pt.x,pt.y,pt.x,pt.y));p.add(new PointF(c.centerX(),c.centerY()));}}stage(Collections.emptyList(),r,p);h.msg("原图区域已选，识别结果需手动校对");return;}
  if(selectionMode==0&&displayed!=null&&displayed.size()>=2){
   PointF a=displayed.get(0),b=displayed.get(displayed.size()-1);
   RectF ar=canonical(new RectF(a.x,a.y,a.x,a.y)),br=canonical(new RectF(b.x,b.y,b.x,b.y));
   PaperRecognition.Word first=recognized.hit(ar.centerX(),ar.centerY()),last=recognized.hit(br.centerX(),br.centerY());
   if(first!=null&&last!=null){stage(recognized.range(first.id,last.id),null,null);return;}
  }
  if(selectionMode==2&&displayed!=null&&displayed.size()>=3){
   ArrayList<PointF> canonical=new ArrayList<>();for(PointF p:displayed){RectF r=canonical(new RectF(p.x,p.y,p.x,p.y));canonical.add(new PointF(r.centerX(),r.centerY()));}
   RectF bounds=canonical(box);stage(recognized.selectPolygon(canonical),bounds,canonical);return;
  }
  selectRegion(box);
 }
 void selectRegion(RectF box){
  if(!enabled)return;
  if(loading||recognized==null){h.msg("请等待识别完成");return;}
  if(box.width()<.004f||box.height()<.004f){h.msg("请框选完整图文区域");return;}
  RectF can=canonical(box);
  List<PaperRecognition.Word> list=recognized.select(can);
  stage(list,can,null);
 }
 void add(List<PaperRecognition.Word> words,RectF region,boolean toggle){add(words,region,toggle,null);}
 void add(List<PaperRecognition.Word> words,RectF region,boolean toggle,List<PointF> polygon){save(words,region,toggle,polygon,false);}
 void save(List<PaperRecognition.Word> words,RectF region,boolean toggle,List<PointF> polygon,boolean direct){
  final String vid=versionId,ws=workspaceId; final int pg=h.page,ui=h.version;
  if(vid==null)return;
  if(words.isEmpty()&&region==null)return;
  final PaperRecognition.Page snapshot=recognized;
  h.work.execute(()->{
   try{
    JSONArray rects=new JSONArray();
    StringBuilder text=new StringBuilder();
    for(PaperRecognition.Word w:words){appendWord(text,w.text);rects.put(rect(w.rect));}
    if(region!=null)rects.put(rect(region));
    String originalText=selectionText(words,snapshot);
    StringBuilder context=new StringBuilder();if(snapshot!=null&&snapshot.index==pg)for(PaperRecognition.Word w:snapshot.words){if(context.length()>0)context.append(' ');context.append(w.text);if(context.length()>5000)break;}
    JSONArray points=null;if(polygon!=null&&polygon.size()>=3){points=new JSONArray();for(PointF pt:polygon)points.put(new JSONArray().put(pt.x).put(pt.y));}
    android.database.sqlite.SQLiteDatabase db=store.getWritableDatabase();db.beginTransaction();try{
    JSONObject a=region==null?store.saveAnchor(vid,pg,rects,originalText,context.toString(),-1,-1):store.saveRegionAnchor(vid,pg,rects,originalText,context.toString(),-1,-1,rect(region),points);
    String aid=a.getString("anchor_id");
    JSONArray blocks=store.listBlocks(ws,false);
    JSONObject old=null;
    for(int j=0;j<blocks.length();j++){
     JSONObject candidate=blocks.getJSONObject(j);
     if(!"draft".equals(candidate.optString("status"))&&!(direct&&"confirmed".equals(candidate.optString("status"))))continue;
     JSONArray src=store.getSources(candidate.getString("block_id"));
     if(src.length()==1&&aid.equals(src.getJSONObject(0).optString("anchor_id"))){old=candidate;break;}
    }
    if(direct){
     if(old==null)old=store.createDraft(ws,"human",originalText,new JSONArray().put(aid));
     if("draft".equals(old.optString("status"))){
      if(!old.optString("text").equals(originalText))throw new IllegalStateException("已有修订草稿，请在更多中校对");
      store.confirmBlock(old.getString("block_id"),old.getLong("revision"),UUID.randomUUID().toString());
     }
    }else if(old!=null){if(toggle)store.removeDraft(old.getString("block_id"),old.getLong("revision"),UUID.randomUUID().toString());}
    else store.createDraft(ws,"human",originalText,new JSONArray().put(aid));
    db.setTransactionSuccessful();}finally{db.endTransaction();}
    ArrayList<RectF> selected=readHighlights(vid,pg,ws);
    h.runOnUiThread(()->{if(h.version==ui){highlight.clear();highlight.addAll(selected);h.board.invalidate();if(enabled)bar();h.msg(direct?"已摘录至知识库":"草稿已保存，可在更多中校对");}});
   }catch(Exception e){h.runOnUiThread(()->h.msg("选择失败，原件未改变："+e.getClass().getSimpleName()));}
  });
 }
 String oldMessage(boolean toggle,String text){return text.isEmpty()?"已保留原始区域":(toggle?"已更新选中状态":"已选中区域");}
 void closeReviewSheet(){if(reviewSheet!=null){reviewSheet.dismiss();reviewSheet=null;}}
 void review(){showReview(null);}
 void reviewOne(JSONObject b){showReview(b.optString("block_id"));}
 void showReview(String id){
  closeReviewSheet();h.tabletReviewId=id;h.tabletPendingText=null;
  if(h.tabletReviewAvailable()){
   h.tabletReviewOpen=true;populateTabletReview();h.setTabletReviewVisible();return;
  }
  h.tabletReviewOpen=false;h.setTabletReviewVisible();
  Dialog dlg=new Dialog(h);reviewSheet=dlg;dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout content=h.box(1);content.setBackground(h.round(h.sheet(),20));content.setPadding(h.dp(14),h.dp(8),h.dp(14),h.dp(12));
  fillReview(content);content.addView(h.action("关闭",dlg::dismiss),-1,-2);
  dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  dlg.setOnDismissListener(d->{if(reviewSheet==dlg)reviewSheet=null;});h.showSheet(dlg,content);
 }
 void populateTabletReview(){
  LinearLayout pane=h.tabletReviewPane;if(pane==null||!h.tabletReviewAvailable())return;pane.removeAllViews();
  LinearLayout top=h.box(0);h.cell(top,h.label("待校对",20));top.addView(h.action("关闭",h::closeTabletReview));pane.addView(top,-1,-2);
  ScrollView scroll=new ScrollView(h);LinearLayout content=h.box(1);scroll.setFillViewport(true);scroll.addView(content);h.fill(pane,scroll);
  fillReview(content);
 }
 void fillReview(LinearLayout content){
  try{
   String ws=workspaceId==null?workspace():workspaceId;
   JSONArray rows=store.listBlocks(ws,false);ArrayList<JSONObject> drafts=new ArrayList<>();JSONObject selected=null;
   for(int i=0;i<rows.length();i++){JSONObject b=rows.getJSONObject(i);if(!"draft".equals(b.optString("status")))continue;drafts.add(b);if(b.optString("block_id").equals(h.tabletReviewId))selected=b;}
   if(selected==null){
    h.tabletReviewId=null;h.tabletPendingText=null;
    content.addView(h.label(drafts.isEmpty()?"暂无待校对选区":"待校对 · "+drafts.size()+" 条",16),-1,-2);
    for(JSONObject b:drafts){TextView item=h.action(b.optString("text").isEmpty()?"图像区域":b.optString("text"),()->reviewOne(b));item.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);item.setContentDescription("校对 "+item.getText());content.addView(item,-1,-2);}
    if(drafts.size()>1)content.addView(h.action("合并选区",()->chooseMerge(drafts)),-1,-2);return;
   }
   final JSONObject block=selected;final String id=block.getString("block_id");final long rev=block.getLong("revision");JSONArray sources=store.getSources(id);
   content.addView(h.action("返回选中清单",this::review),-1,-2);content.addView(h.label("原识别："+block.optString("original_text"),14),-1,-2);
   EditText input=new EditText(h);input.setContentDescription("修订识别正文");input.setText(pendingEdits.getOrDefault(id+":"+rev,block.optString("text")));input.setTextColor(h.ink());input.setHintTextColor(h.gray());input.setTextSize(17);
   input.addTextChangedListener(new android.text.TextWatcher(){
    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
    public void onTextChanged(CharSequence s,int a,int b,int c){pendingEdits.put(id+":"+rev,s.toString());}
    public void afterTextChanged(android.text.Editable s){}
   });
   input.setMinLines(3);input.setGravity(android.view.Gravity.TOP);content.addView(input,-1,-2);
   for(int i=0;i<sources.length();i++){final JSONObject anchor=sources.getJSONObject(i);content.addView(h.action("查看原件 · 第 "+(anchor.getInt("page")+1)+" 页",()->{closeReviewSheet();h.openSourceAnchor(anchor);}),-1,-2);}
   content.addView(h.action("在光标处拆分",()->{try{if(!input.getText().toString().equals(block.optString("text")))throw new IllegalStateException();store.splitDraft(id,rev,input.getSelectionStart(),"human",UUID.randomUUID().toString());refresh();review();}catch(Exception e){h.msg("先确认修订，再在正文中间拆分");}}),-1,-2);
   content.addView(h.action("保存草稿",()->{try{
    JSONObject change=store.editBlock(id,rev,input.getText().toString(),"human",UUID.randomUUID().toString());
    if("conflict".equals(change.optString("result"))){h.msg("内容已变更，请重新校对");return;}
    pendingEdits.remove(id+":"+rev);refresh();review();h.msg("已保存草稿");
   }catch(Exception ex){h.msg("未能保存，修改仍在输入框中");}}),-1,-2);
   content.addView(h.action("确认入库",()->{try{
    JSONObject changed=store.editBlock(id,rev,input.getText().toString(),"human",UUID.randomUUID().toString());JSONObject result=store.getBlock(id);
    if("conflict".equals(changed.optString("result"))||result==null||!input.getText().toString().equals(result.optString("text"))){h.msg("内容已变更，请重新校对");return;}
    store.confirmBlock(id,result.getLong("revision"),UUID.randomUUID().toString());pendingEdits.remove(id+":"+rev);refresh();h.msg("已确认入库");review();
   }catch(Exception e){h.msg("保存失败："+e.getClass().getSimpleName());}}),-1,-2);
   content.addView(h.action("移除草稿",()->h.popup("移除这条草稿？原件会保留",new String[]{"删除草稿"},i->{try{store.removeDraft(id,rev,UUID.randomUUID().toString());pendingEdits.remove(id+":"+rev);refresh();review();}catch(Exception e){h.msg("移除失败");}})),-1,-2);
  }catch(Exception e){content.addView(h.label("校对清单暂不可用，请重试",15),-1,-2);}
 }
 void chooseMerge(ArrayList<JSONObject> drafts){
  Dialog dialog=new Dialog(h);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout panel=h.box(1);panel.setBackground(h.round(h.sheet(),20));panel.setPadding(h.dp(14),h.dp(8),h.dp(14),h.dp(12));
  panel.addView(h.label("选择要合并的草稿",19));
  boolean[] selected=new boolean[drafts.size()];
  for(int j=0;j<drafts.size();j++){
   int at=j;JSONObject draft=drafts.get(j);String text=draft.optString("text");
   CheckBox item=new CheckBox(h);item.setText(text.isEmpty()?"图像区域":text);item.setTextColor(h.ink());item.setMinHeight(h.dp(48));
   item.setOnCheckedChangeListener((v,on)->selected[at]=on);panel.addView(item,-1,-2);
  }
  panel.addView(h.action("合并",()->{
   try{
    JSONArray ids=new JSONArray(),revs=new JSONArray();
    for(int i=0;i<selected.length;i++)if(selected[i]){
     JSONObject b=drafts.get(i);String key=b.getString("block_id")+":"+b.getLong("revision");
     if(!pendingEdits.getOrDefault(key,b.optString("text")).equals(b.optString("text"))){h.msg("请先保存修改再合并");return;}
     ids.put(b.getString("block_id"));revs.put(b.getLong("revision"));
    }
    if(ids.length()<2){h.msg("至少选择两条");return;}
    store.mergeDrafts(ids,revs,"human",UUID.randomUUID().toString());dialog.dismiss();refresh();review();
   }catch(Exception e){h.msg("合并失败，请刷新草稿");}
  }),-1,-2);
  panel.addView(h.action("取消",dialog::dismiss),-1,-2);h.showSheet(dialog,panel);
 }
 void refresh(){
  if(h.board!=null&&available()){try{highlight.clear();highlight.addAll(readHighlights(versionId,h.page,workspaceId));if(enabled)bar();h.board.invalidate();}catch(Exception ignored){}}
 }
 void openAnchor(JSONObject a){h.openSourceAnchor(a);}
 void setAnchorHighlight(JSONObject a)throws Exception{
  JSONArray rr=new JSONArray(a.getString("rects"));highlight.clear();for(int n=0;n<rr.length();n++)highlight.add(rect(rr.getJSONArray(n)));
 }
}

