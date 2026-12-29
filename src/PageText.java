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
 final TextView title,fold;
 final LinearLayout commands;
 final SharedPreferences drafts;
 final ArrayList<Object> marks=new ArrayList<>();
 final Map<String,Integer> index=new HashMap<>();
 final BackgroundColorSpan tint;
 PaperRecognition.Page data;
 int focusLine=-1;
 String key,raw;
 boolean folded,changing; volatile boolean writing;
 float fraction=.44f,origin,initial;
 PageText(Home host){
  super(host);h=host;drafts=h.getSharedPreferences("page-text",0);
  tint=new BackgroundColorSpan(h.tint());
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
  fold=h.action("收起",()->{folded=!folded;resize();});head.addView(fold);
  field=new EditText(h);field.setBackground(null);field.setTextColor(h.ink());field.setHintTextColor(h.gray());field.setTextSize(17);
  field.setPadding(h.dp(16),0,h.dp(16),h.dp(16));field.setGravity(Gravity.TOP|Gravity.START);
  field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  field.setLineSpacing(h.dp(5),1.05f);field.setContentDescription("可编辑的整页识别文字");field.setVerticalScrollBarEnabled(true);h.fill(this,field);
  field.setOnClickListener(v->{
   int cursor=field.getSelectionStart();focusLine=-1;
   for(int i=0;i<marks.size();i++){
    Object mark=marks.get(i);Editable t=field.getText();int start=t.getSpanStart(mark);
    if(start>=0&&start<=cursor&&cursor<=t.getSpanEnd(mark)){focusLine=i;break;}
   }
   if(h.intake.hasSelection()){h.intake.resetSpan();h.intake.bar();}
   h.board.invalidate();
  });
  field.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(Editable s){
    if(changing||key==null)return;
    s.removeSpan(tint);focusLine=-1;h.board.invalidate();persist();
   }
  });
  commands=h.box(0);addView(commands,-1,h.dp(48));
  command("复制全文",()->{if(valid()){h.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("纸页",text()));h.msg("已复制全文");}});
  command("分享",()->{if(valid())h.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text()),"分享全文"));});
  command("写入笔记",this::save);command("生成 PDF",this::generatePdf);
 }
 void command(String name,Runnable job){TextView t=h.action(name,job);t.setPadding(0,0,0,0);t.setTextSize(14);h.cell(commands,t);}
 String text(){return field.getText().toString();}
 boolean valid(){if(data!=null&&!text().trim().isEmpty())return true;h.msg("暂无可用文字");return false;}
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
  title.setVisibility(side&&folded?GONE:VISIBLE);
 }
 static String clean(String line){
  return line.trim().replaceAll("([0-9])\\s+([.．])","$1$2").replaceAll("^([0-9]{1,4})\\s*([.、．])\\s*","$1$2 ")
   .replaceAll("([a-zA-Z])([一-鿿])","$1 $2").replaceAll("([一-鿿])([a-zA-Z])","$1 $2")
   .replaceAll("([a-z])([,;:])([A-Za-z])","$1$2 $3");
 }
 void persist(){
  Editable e=field.getText();JSONArray positions=new JSONArray();
  for(Object o:marks)positions.put(e.getSpanStart(o)).put(e.getSpanEnd(o));
  drafts.edit().putString(key,text()).putString(key+"-marks",positions.toString()).putString(key+"-base",raw).apply();
 }
 void sync(){
  PaperIntake in=h.intake;
  boolean open=in.enabled&&!h.editing&&!h.tabletReviewOpen;
  if(open!=(getVisibility()==VISIBLE)){setVisibility(open?VISIBLE:GONE);resize();}
  if(!open)return;
  if(in.recognized==null){title.setText(in.recognitionFailure.isEmpty()?"正在识别…":"识别失败");field.setEnabled(false);return;}
  if(data!=in.recognized){
   data=in.recognized;key=in.workspaceId+"/"+in.versionId+"/"+h.page;
   index.clear();marks.clear();StringBuilder s=new StringBuilder();JSONArray pos=new JSONArray();
   int n=0;
   for(PaperLayout.Group line:data.lines){
    if(s.length()>0)s.append('\n');
    pos.put(s.length());s.append(clean(line.text));pos.put(s.length());
    for(String id:line.wordIds)index.put(id,n);n++;
   }
   raw=s.length()>0?s.toString():in.selectionText(data.words,data);
   String value=drafts.getString(key,raw);
   if(drafts.contains(key)){
    try{pos=raw.equals(drafts.getString(key+"-base",""))?new JSONArray(drafts.getString(key+"-marks","[]")):new JSONArray();}
    catch(Exception e){pos=new JSONArray();}
   }
   changing=true;field.setText(value);Editable e=field.getText();
   for(int i=0;i<n;i++){Object mark=new Object();marks.add(mark);int l=pos.optInt(2*i,-1),r=pos.optInt(2*i+1,-1);if(l>=0&&r>l&&r<=e.length())e.setSpan(mark,l,r,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
   changing=false;field.setEnabled(true);field.setHint("未识别到文字，可手动输入");field.setSelection(0);
   title.setText("全文 · "+n+" 行");focusLine=-1;
  }
  Editable e=field.getText();e.removeSpan(tint);
  if(in.span.isEmpty())return;
  focusLine=-1;
  Integer i=index.get(in.span.get(0).id);
  if(i==null)return;
  int start=e.getSpanStart(marks.get(i)),end=e.getSpanEnd(marks.get(i));
  if(start<0||end<=start)return;
  e.setSpan(tint,start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
  field.post(()->{Layout l=field.getLayout();if(l!=null&&start<=field.length())field.scrollTo(0,Math.max(0,Math.min(l.getHeight()-field.getHeight()+field.getPaddingBottom(),l.getLineTop(l.getLineForOffset(start))-h.dp(12))));});
 }
 void paint(Canvas c,Board b,Paint p){
  if(getVisibility()!=VISIBLE||data==null||focusLine<0||focusLine>=data.lines.size())return;
  RectF r=h.intake.display(data.lines.get(focusLine).rect);
  p.setColor(0x50438aff);c.drawRect(r.left*b.W(),r.top*b.H(),r.right*b.W(),r.bottom*b.H(),p);
 }
 void generatePdf(){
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
     if(h.version!=token||h.pageText!=this||data!=snapshot||!text().equals(value)){h.msg("已保存生成时的版本，可在已有讲义中打开");return;}
     try{PaperEditor.previewLinked(h,d,0,null);}
     catch(Exception e){h.msg("已生成，预览失败："+e.getMessage());h.pdfActions(d);}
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
