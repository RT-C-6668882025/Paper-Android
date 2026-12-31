package studio.paper.workspace;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.content.*;
import android.text.*;
import android.text.style.BackgroundColorSpan;
import org.json.*;
import java.util.*;

final class PageText extends LinearLayout {
 final Home h;
 final EditText field;
 final TextView title,fold,tools;
 final LinearLayout commands;
 final SharedPreferences drafts;
 final ArrayList<Object> marks=new ArrayList<>();
 final Map<String,Integer> index=new HashMap<>();
 final ArrayList<BackgroundColorSpan> tints=new ArrayList<>();
 final LinkedHashMap<String,Object> tokens=new LinkedHashMap<>();
 final HashMap<String,PaperRecognition.Word> lookup=new HashMap<>();
 PaperRecognition.Word focused;
 boolean queued;
 void queueSync(){
  if(queued)return;queued=true;postOnAnimation(()->{queued=false;if(h.pageText==this&&h.intake.enabled)sync();});
 }
 void clearTints(){for(Object o:tints)field.getText().removeSpan(o);tints.clear();}
 void colorRange(int l,int r){
  if(l<0||r<=l||r>field.length())return;
  BackgroundColorSpan span=new BackgroundColorSpan(h.tint());tints.add(span);
  field.getText().setSpan(span,l,r,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
 }
 String selectedWords(List<PaperRecognition.Word> words){
  if(words.isEmpty()||data==null)return null;
  Editable e=field.getText();StringBuilder buf=new StringBuilder();int last=-1;
  for(PaperRecognition.Word w:words){
   Object token=tokens.get(w.id);if(token==null)return null;
   int a=e.getSpanStart(token),b=e.getSpanEnd(token);if(a<0||b<=a||a<last)return null;
   if(last>=0){
    String gap=e.subSequence(last,a).toString();
    if(gap.trim().isEmpty())buf.append(gap);
    else buf.append(gap.indexOf('\n')>=0?"\n":" ");
   }
   buf.append(e,a,b);last=b;
  }
  return buf.toString();
 }
 void reviewTools(){
  if(data==null||!field.isEnabled())return;
  h.popup("校对",new String[]{"撤销","重做","恢复本页识别原文"},i->{
   if(i<2){field.requestFocus();field.onTextContextMenuItem(i==0?android.R.id.undo:android.R.id.redo);return;}
   h.new PaperSheet().setTitle("恢复本页识别原文？").setMessage("本页手动修改将被替换，已生成的 PDF 不受影响。").setNegativeButton("取消",null).setPositiveButton("恢复",(d,x)->{
    if(h.pageText!=this||data==null||data!=h.intake.recognized)return;
    drafts.edit().remove(key).remove(key+"-base").remove(key+"-marks").remove(key+"-tokens").apply();
    h.intake.resetSpan();data=null;sync();h.board.invalidate();
   }).show();
  });
 }
 PaperRecognition.Page data;
 int focusLine=-1;
 String key,raw;
 boolean folded,changing; volatile boolean writing;
 float fraction=.44f,origin,initial;
 PageText(Home host){
  super(host);h=host;drafts=h.getSharedPreferences("page-text",0);

  setOrientation(VERTICAL);setBackground(h.round(h.sheet(),16));setVisibility(GONE);
  LinearLayout head=h.box(0);addView(head,-1,h.dp(48));
  title=h.label("识别全文",15);title.setTypeface(Typeface.DEFAULT_BOLD);h.cell(head,title);
  title.setOnTouchListener((v,e)->{
   if(wide())return false;
   if(e.getActionMasked()==0){origin=e.getRawY();initial=fraction;}
   if(e.getActionMasked()==2&&Math.abs(e.getRawY()-origin)>h.dp(5)){
    folded=false;fraction=Math.max(.25f,Math.min(.78f,initial+(origin-e.getRawY())/Math.max(1,h.readerRow.getHeight())));resize();
   }
   return true;
  });
  tools=h.glyph("more","校对工具",false,this::reviewTools);head.addView(tools);
  fold=h.action("收起",()->{folded=!folded;resize();});head.addView(fold);
  field=new EditText(h);field.setContentDescription("页面文字");field.setBackground(null);field.setTextColor(h.ink());field.setHintTextColor(h.gray());field.setTextSize(17);
  field.setPadding(h.dp(16),0,h.dp(16),h.dp(16));field.setGravity(Gravity.TOP|Gravity.START);
  field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  field.setLineSpacing(h.dp(5),1.05f);field.setContentDescription("可编辑的整页识别文字");field.setVerticalScrollBarEnabled(true);h.fill(this,field);
  field.setOnClickListener(v->{
   int cursor=field.getSelectionStart();focusLine=-1;
   for(int i=0;i<marks.size();i++){
    Object mark=marks.get(i);Editable t=field.getText();int start=t.getSpanStart(mark);
    if(start>=0&&start<=cursor&&cursor<=t.getSpanEnd(mark)){focusLine=i;break;}
   }
   focused=null;int distance=Integer.MAX_VALUE;
   if(focusLine>=0)for(String id:data.lines.get(focusLine).wordIds){
    Object t=tokens.get(id);if(t==null)continue;
    int a=field.getText().getSpanStart(t),b=field.getText().getSpanEnd(t);
    if(a<0||b<=a)continue;
    int delta=Math.max(a-cursor,Math.max(0,cursor-b));
    if(delta<distance&&delta<=1){distance=delta;focused=lookup.get(id);}
   }
   if(h.intake.hasSelection()){h.intake.resetSpan();h.intake.bar();}
   h.board.invalidate();
  });
  field.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(Editable s){
    if(changing||key==null)return;
    clearTints();focused=null;focusLine=-1;h.board.invalidate();persist();
   }
  });
  commands=h.box(0);addView(commands,-1,h.dp(48));
  command("复制全文",()->{if(valid()){h.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("纸页",text()));h.msg("已复制全文");}});
  command("分享",()->{if(valid())h.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text()),"分享全文"));});
  command("生成 PDF",this::generatePdf);
 }
 void command(String name,Runnable job){TextView t=h.action(name,job);t.setPadding(0,0,0,0);t.setTextSize(14);h.cell(commands,t);}
 String text(){return field.getText().toString();}
 boolean valid(){if(field.isEnabled()&&data==h.intake.recognized&&data!=null&&!text().trim().isEmpty())return true;h.msg("暂无可用文字");return false;}
 boolean wide(){android.content.res.Configuration c=h.getResources().getConfiguration();return c.screenWidthDp>=640&&c.screenWidthDp>c.screenHeightDp;}
 void resize(){
  if(h.readerRow==null||getParent()!=h.readerRow)return;
  boolean visible=getVisibility()==VISIBLE,side=visible&&wide();
  if(!visible||folded){
   if(field.hasFocus()){field.clearFocus();h.getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(),0);}
  }
  h.readerRow.setOrientation(visible&&!side?VERTICAL:HORIZONTAL);
  field.setVisibility(folded?GONE:VISIBLE);commands.setVisibility(folded?GONE:VISIBLE);
  fold.setText(folded?"展开":"收起");
  h.board.setLayoutParams(visible&&!side?new LayoutParams(-1,0,folded?1:1-fraction):new LayoutParams(0,-1,1));
  setLayoutParams(side?new LayoutParams(folded?h.dp(94):0,-1,folded?0:.88f):new LayoutParams(-1,folded?h.dp(48):0,folded?0:fraction));
  title.setVisibility(side&&folded?GONE:VISIBLE);tools.setVisibility(folded?GONE:VISIBLE);
 }
 static String clean(String line){
  return line.trim().replaceAll("([0-9])\\s+([.．])","$1$2").replaceAll("^([0-9]{1,4})\\s*([.、．])(?![0-9])\\s*","$1$2 ")
   .replaceAll("([a-zA-Z])([一-鿿])","$1 $2").replaceAll("([一-鿿])([a-zA-Z])","$1 $2")
   .replaceAll("([a-z])([,;:])([A-Za-z])","$1$2 $3");
 }
 void persist(){
  Editable e=field.getText();JSONArray positions=new JSONArray();
  for(Object o:marks)positions.put(e.getSpanStart(o)).put(e.getSpanEnd(o));
  JSONArray ranges=new JSONArray();
  for(PaperRecognition.Word w:data.words){Object t=tokens.get(w.id);ranges.put(t==null?-1:e.getSpanStart(t)).put(t==null?-1:e.getSpanEnd(t));}
  drafts.edit().putString(key+"-tokens",ranges.toString()).putString(key,text()).putString(key+"-marks",positions.toString()).putString(key+"-base",raw).apply();
 }
 void sync(){
  PaperIntake in=h.intake;
  boolean open=in.enabled&&!h.editing&&!h.tabletReviewOpen;
  if(open!=(getVisibility()==VISIBLE)){setVisibility(open?VISIBLE:GONE);resize();}
  if(!open)return;
  if(in.recognized==null){if(data!=null){changing=true;field.setText("");changing=false;data=null;key=null;focusLine=-1;}title.setText(in.recognitionFailure.isEmpty()?"正在识别…":"识别失败");field.setEnabled(false);return;}
  if(data!=in.recognized){
   data=in.recognized;key=in.workspaceId+"/"+in.versionId+"/"+h.page;
   clearTints();focused=null;tokens.clear();lookup.clear();index.clear();marks.clear();StringBuilder s=new StringBuilder();JSONArray pos=new JSONArray();
   int n=0;
   for(PaperLayout.Group line:data.lines){
    if(s.length()>0)s.append('\n');
    pos.put(s.length());s.append(clean(line.text));pos.put(s.length());
    for(String id:line.wordIds)index.put(id,n);n++;
   }
   raw=s.length()>0?s.toString():in.selectionText(data.words,data);
   String value=drafts.getString(key,raw);
   if(drafts.contains(key)&&!value.equals(raw)){
    try{pos=raw.equals(drafts.getString(key+"-base",""))?new JSONArray(drafts.getString(key+"-marks","[]")):new JSONArray();}
    catch(Exception e){pos=new JSONArray();}
   }
   changing=true;field.setText(value);Editable e=field.getText();
   for(int i=0;i<n;i++){Object mark=new Object();marks.add(mark);int l=pos.optInt(2*i,-1),r=pos.optInt(2*i+1,-1);if(l>=0&&r>l&&r<=e.length())e.setSpan(mark,l,r,Spanned.SPAN_INCLUSIVE_INCLUSIVE);}
   JSONArray ranges=null;
   if(!value.equals(raw)&&raw.equals(drafts.getString(key+"-base","")))try{ranges=new JSONArray(drafts.getString(key+"-tokens","[]"));}catch(Exception ignored){}
   HashMap<Integer,Integer> cursors=new HashMap<>();int wi=0;
   for(PaperRecognition.Word w:data.words){
    lookup.put(w.id,w);Integer line=index.get(w.id);int j=wi++;if(line==null)continue;
    int l=e.getSpanStart(marks.get(line)),r=e.getSpanEnd(marks.get(line));if(l<0||r<=l)continue;
    int a=-1,b=-1;
    if(ranges!=null&&ranges.length()==data.words.size()*2){a=ranges.optInt(j*2,-1);b=ranges.optInt(j*2+1,-1);}
    else if(value.substring(l,r).equals(clean(data.lines.get(line).text))){
     String piece=clean(w.text);if(piece.isEmpty())continue;
     a=value.indexOf(piece,cursors.getOrDefault(line,l));b=a+piece.length();
    }
    if(a<l||b<=a||b>r)continue;
    Object token=new Object();tokens.put(w.id,token);e.setSpan(token,a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);cursors.put(line,b);
   }
   changing=false;field.setEnabled(true);field.setHint("未识别到文字，可手动输入");field.setSelection(0);
   title.setText("全文 · "+n+" 行");focusLine=-1;
  }
  Editable e=field.getText();clearTints();
  if(in.span.isEmpty())return;
  focusLine=-1;focused=null;
  int first=-1,left=-1,right=-1;
  for(PaperRecognition.Word w:in.span){
   Integer line=index.get(w.id);if(line==null)continue;
   Object t=tokens.get(w.id);int a=t==null?-1:e.getSpanStart(t),b=t==null?-1:e.getSpanEnd(t);
   if(a<0||b<=a){a=e.getSpanStart(marks.get(line));b=e.getSpanEnd(marks.get(line));}
   if(a<0||b<=a)continue;
   if(first<0)first=a;
   if(left<0||a>right+1){colorRange(left,right);left=a;right=b;}else{left=Math.min(left,a);right=Math.max(right,b);}
  }
  colorRange(left,right);if(first<0)return;
  final int start=first;
  field.post(()->{Layout l=field.getLayout();if(l!=null&&start<=field.length()&&h.pageText==this){
   int line=l.getLineForOffset(start),top=l.getLineTop(line),bottom=l.getLineBottom(line);
   int height=field.getHeight()-field.getPaddingTop()-field.getPaddingBottom();
   if(top<field.getScrollY()||bottom>field.getScrollY()+height)field.scrollTo(0,Math.max(0,Math.min(l.getHeight()-height,top-h.dp(12))));
  };});
 }
 void paint(Canvas c,Board b,Paint p){
  if(getVisibility()!=VISIBLE||data==null||focusLine<0||focusLine>=data.lines.size())return;
  RectF r=h.intake.display(focused==null?data.lines.get(focusLine).rect:focused.rect);
  p.setColor(0x50438aff);c.drawRect(r.left*b.W(),r.top*b.H(),r.right*b.W(),r.bottom*b.H(),p);
 }
 void generatePdf(){
  if(writing)return;
  if(h.count<=1){generateOne();return;}
  h.popup("生成 PDF",new String[]{"当前页","全部 "+h.count+" 页","自选页码"},i->{
   if(i==0){generateOne();return;}
   if(i==1){generatePages(parsePages("1-"+h.count,h.count));return;}
   EditText input=new EditText(h);input.setSingleLine();input.setContentDescription("页码范围");input.setHint("例如 1、3、5-7");
   android.app.Dialog dialog=new android.app.Dialog(h);dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
   LinearLayout body=h.box(1);body.setBackground(h.round(h.sheet(),20));body.setPadding(h.dp(14),h.dp(8),h.dp(14),h.dp(12));
   body.addView(h.label("自选页码（按原页顺序）",19));input.setTextColor(h.ink());input.setHintTextColor(h.gray());body.addView(input,-1,-2);
   body.addView(h.action("生成",()->{try{
    int[] pages=parsePages(input.getText().toString(),h.count);dialog.dismiss();generatePages(pages);
   }catch(IllegalArgumentException bad){input.setError("请输入 1 至 "+h.count+" 之间的页码，如 1、3-5");}}),-1,-2);
   body.addView(h.action("取消",dialog::dismiss),-1,-2);dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);h.showSheet(dialog,body);
  });
 }
 static int[] parsePages(String raw,int count){
  if(count<1)throw new IllegalArgumentException();
  BitSet selected=new BitSet();
  for(String part:raw.replace('　',' ').split("[,，、;；]",-1)){
   String[] ends=part.trim().split("[-–—至~～－]",-1);
   if(ends.length>2)throw new IllegalArgumentException();
   for(String end:ends)if(!end.trim().matches("[0-9０-９]+"))throw new IllegalArgumentException();
   int a=Integer.parseInt(ends[0].trim()),b=Integer.parseInt(ends[ends.length-1].trim());
   if(a<1||a>b||b>count)throw new IllegalArgumentException();
   selected.set(a-1,b);
  }
  int[] pages=new int[selected.cardinality()];
  int i=0;
  for(int p=selected.nextSetBit(0);p>=0;p=selected.nextSetBit(p+1))pages[i++]=p;
  return pages;
 }
 static String pageLabel(int[] pages){
  StringBuilder label=new StringBuilder();
  for(int i=0;i<pages.length;i++){
   int start=pages[i];
   while(i+1<pages.length&&pages[i+1]==pages[i]+1)i++;
   if(label.length()>0)label.append("、");
   label.append(start+1);
   if(pages[i]!=start)label.append("–").append(pages[i]+1);
   if(label.length()>36)return "自选 "+pages.length+" 页";
  }
  return label+" 页";
 }
 void generatePages(int[] pages){
  int first=pages[0],last=pages[pages.length-1];
  if(writing||h.pageText!=this)return;
  if(first==last&&first==h.page){generateOne();return;}
  if(h.intake.batchRunning||h.intake.loading||data!=h.intake.recognized||!field.isEnabled()){h.msg("请先等待识别完成");return;}
  String ws=h.intake.workspaceId,vid=h.intake.versionId;
  int token=h.version;
  String label=h.title+" · "+pageLabel(pages);
  persist();writing=true;
  android.app.Dialog progress=new android.app.Dialog(h);progress.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);progress.setCancelable(false);
  LinearLayout panel=h.box(1);panel.setBackground(h.round(h.sheet(),20));panel.setPadding(h.dp(14),h.dp(8),h.dp(14),h.dp(12));
  panel.addView(h.label("合并生成 PDF",19));TextView messageView=h.label("准备识别…",16);messageView.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(messageView);
  TextView stop=h.action("停止",()->{});panel.addView(stop,-1,-2);h.showSheet(progress,panel);
  java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean();
  stop.setOnClickListener(v->{cancel.set(true);v.setEnabled(false);messageView.setText("处理完当前页后停止");});
  PaperStore store=h.intake.store;
  h.work.execute(()->{
   int pg=first;
   try{
    JSONObject version=store.getVersion(vid);
    if(!ws.equals(version.getString("workspace_id"))||last>=version.getInt("page_count"))throw new java.io.IOException("原件版本已变化");
    java.io.File file=store.openRendition(vid);if(file==null)file=store.openOriginal(vid);
    JSONArray blocks=new JSONArray();JSONObject sources=new JSONObject();
    ArrayList<String> empty=new ArrayList<>();
    try(android.graphics.pdf.PdfRenderer pdf=h.reader(file);com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(file)){
     if(!doc.getCurrentAccessPermission().canExtractContent())throw new java.io.IOException("文件不允许提取文字");
     for(int index=0;index<pages.length;index++){
      pg=pages[index];int ordinal=index+1;
      if(cancel.get()||h.version!=token)throw new java.io.IOException("已停止");
      int p=pg;h.runOnUiThread(()->{if(!cancel.get())messageView.setText("第 "+(p+1)+" 页  ·  "+ordinal+" / "+pages.length);});
      JSONArray layout=PaperRecognitionBatch.ensureLayout(store,vid,pg,pdf,doc,file);
      ArrayList<JSONObject> lines=new ArrayList<>();StringBuilder base=new StringBuilder();JSONArray positions=new JSONArray();
      for(int j=0;j<layout.length();j++){
       JSONObject item=layout.getJSONObject(j);if(!"line".equals(item.getString("kind")))continue;
       if(base.length()>0)base.append('\n');positions.put(base.length());base.append(clean(item.getString("raw_text")));positions.put(base.length());lines.add(item);
      }
      String draftKey=ws+"/"+vid+"/"+pg;
      String value=drafts.getString(draftKey,base.toString());
      if(!value.contentEquals(base)){
       if(!base.toString().equals(drafts.getString(draftKey+"-base","")))throw new java.io.IOException("校对稿和识别结果不一致，请先核对本页");
       positions=new JSONArray(drafts.getString(draftKey+"-marks","[]"));
       if(positions.length()!=lines.size()*2)throw new java.io.IOException("缺少校对定位，请先核对本页");
      }
      if(value.trim().isEmpty()){empty.add(String.valueOf(pg+1));continue;}
      if(blocks.length()>0)blocks.put(PaperEditor.Document.block(""));
      int offset=0;
      for(String line:value.split("\n",-1)){
       JSONObject block=PaperEditor.Document.block(line);JSONArray refs=block.getJSONArray("sources");
       int end=offset+line.length();
       for(int j=0;j<lines.size()&&!line.trim().isEmpty();j++){
        int a=positions.getInt(2*j),b=positions.getInt(2*j+1);
        if(a<0||b<=a||b<=offset||a>=end)continue;
        JSONObject row=lines.get(j);String raw=row.getString("raw_text");JSONArray rects=row.getJSONArray("rects");
        JSONObject anchor=store.saveAnchor(vid,pg,rects,raw,raw,-1,-1);
        String id=anchor.getString("anchor_id");refs.put(id);
        JSONObject meta=row.optJSONObject("metadata");
        sources.put(id,anchor.put("source_block",meta==null?"":meta.optString("source_block")).put("rects",rects).put("name",version.optString("name",label)).put("sha256",version.getString("sha256")));
       }
       if(refs.length()>0)block.put("source_scope","derived");
       blocks.put(block);offset=end+1;
      }
     }
    }
    if(cancel.get()||token!=h.version)throw new java.io.IOException("已停止");
    pg=last+1;
    if(blocks.length()==0)throw new java.io.IOException("没有可生成的文字");
    h.runOnUiThread(()->{stop.setEnabled(false);messageView.setText("正在合并排版…");});
    PaperEditor.Document result=PaperEditor.Document.previewPages(h.composerRoot(ws),ws,vid,label,blocks,sources);
    h.runOnUiThread(()->{
     writing=false;progress.dismiss();if(h.version!=token||h.pageText!=this||cancel.get())return;
     Runnable open=()->{try{PaperEditor.previewLinked(h,result,0,null);}catch(Exception ex){h.msg("打开预览失败");}};
     if(empty.isEmpty())open.run();else h.new PaperSheet().setTitle("部分页面没有文字").setMessage("以下原页未合并："+TextUtils.join("、",empty)).setNegativeButton("返回校对",null).setPositiveButton("继续预览",(q,i)->open.run()).show();
    });
   }catch(Exception|OutOfMemoryError ex){
    String reason=ex instanceof OutOfMemoryError?"内存不足，请缩小页码范围":ex.getMessage();
    String message=cancel.get()?"已停止，已识别的页面可复用":(pg<=last?"第 "+(pg+1)+" 页：":"")+reason;
    h.runOnUiThread(()->{writing=false;progress.dismiss();if(token==h.version)h.msg(message);});
   }
  });
 }
 void generateOne(){
  if(writing||!valid())return;
  if(data!=h.intake.recognized||!field.isEnabled()){h.msg("请等待当前页面识别完成");return;}
  String ws=h.intake.workspaceId,vid=h.intake.versionId,value=text();
  int token=h.version,pg=h.page;
  String title=h.title+" · 第 "+(pg+1)+" 页";
  PaperRecognition.Page snapshot=data;
  int[] starts=new int[marks.size()],ends=new int[marks.size()];
  Editable edit=field.getText();
  for(int i=0;i<marks.size();i++){starts[i]=edit.getSpanStart(marks.get(i));ends[i]=edit.getSpanEnd(marks.get(i));}
  writing=true;h.msg("正在排版当前页…");
  h.work.execute(()->{
   try{
    PaperEditor.Document d=PaperEditor.Document.fromRecognition(h.composerRoot(ws),h.intake.store,ws,vid,pg,title,value,snapshot,starts,ends);
    h.runOnUiThread(()->{
     writing=false;
     if(h.version!=token||h.pageText!=this||data!=snapshot||!text().equals(value)){h.msg("页面或文字已变化，请用最新内容重新生成");return;}
     try{PaperEditor.previewLinked(h,d,0,null);}
     catch(Exception e){h.msg("已生成，预览失败："+e.getMessage());h.pendingLibrary();}
    });
   }catch(Exception e){h.runOnUiThread(()->{writing=false;h.msg("未生成，识别文字已保留："+e.getMessage());});}
  });
 }
 void save(){
  if(writing||!valid())return;
  writing=true;
  String ws=h.intake.workspaceId,vid=h.intake.versionId,value=text(),before=raw;
  int page=h.page;PaperRecognition.Page snapshot=data;
  h.work.execute(()->{
   try{
    JSONArray rects=new JSONArray();
    for(PaperLayout.Group line:snapshot.lines)rects.put(PaperIntake.rect(line.rect));
    if(rects.length()==0)rects.put(PaperIntake.rect(new RectF(0,0,1,1)));
    PaperStore db=h.intake.store;
    android.database.sqlite.SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
    try{
     JSONObject src=db.saveAnchor(vid,page,rects,before,before,-1,-1);
     JSONObject note=db.createDraft(ws,"human",before,new JSONArray().put(src.getString("anchor_id")));
     String id=note.getString("block_id");
     if(!before.equals(value))note=db.editBlock(id,note.getLong("revision"),value,"human",UUID.randomUUID().toString());
     db.confirmBlock(id,note.getLong("revision"),UUID.randomUUID().toString());
     sql.setTransactionSuccessful();
    }finally{sql.endTransaction();}
    h.runOnUiThread(()->{writing=false;h.msg("全文已写入知识库");});
   }catch(Exception ex){h.runOnUiThread(()->{writing=false;h.msg("保存失败，校对文字仍保留在本机");});}
  });
 }
}

