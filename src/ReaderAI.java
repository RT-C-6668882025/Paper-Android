package studio.paper.workspace;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import org.json.*;

final class ReaderAI {
 static PaperModelClient.Credentials keys(Home h){
  return new PaperModelClient.Credentials(h,"paper-reader-api","paper-reader-key-v1");
 }
 static EditText field(Home h,String hint,String value,int type){
  EditText input=PaperModelAi.input(h,hint,value,type);
  input.setTextColor(h.ink());input.setHintTextColor(h.gray());input.setTypeface(h.sans());input.setTextSize(15);
  input.setBackground(h.round(h.bg(),12));input.setPadding(h.dp(12),h.dp(8),h.dp(12),h.dp(8));
  input.setSaveEnabled(false);return input;
 }
 static int window(Home h){return h.prefs.getInt("readerWindow",ReaderContext.DEFAULT_WINDOW);}
 static void settings(Home h,Runnable after){
  PaperModelClient.Credentials prefs=keys(h);
  LinearLayout form=h.box(1);
  form.addView(h.label("OpenAI 兼容接口 · 仅发送你确认的文字和本次对话。费用由服务商收取。",14));
  EditText url=field(h,"https://…/v1/chat/completions",prefs.endpoint(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
  EditText model=field(h,"模型名称",prefs.model(),InputType.TYPE_CLASS_TEXT);
  EditText token=field(h,"API Key","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
  EditText size=field(h,"上下文窗口",String.valueOf(window(h)),InputType.TYPE_CLASS_NUMBER);
  for(EditText t:new EditText[]{url,model,token}){form.addView(t);h.gap(form,8);}
  CheckBox retain=new CheckBox(h);retain.setText("留空时保留同一地址的密钥");retain.setTextColor(h.ink());retain.setChecked(prefs.hasToken());retain.setEnabled(prefs.hasToken());form.addView(retain);
  form.addView(h.label("模型窗口（token）· 不确定时使用 8192",14));form.addView(size);
  TextView error=h.label("",13);error.setTextColor(h.red());error.setVisibility(View.GONE);form.addView(error);
  Dialog[] sheet={null};
  TextView save=h.action("保存",()->{
   try{
    int n=Integer.parseInt(size.getText().toString().trim());
    if(n<4096||n>2000000)throw new NumberFormatException();
    prefs.save(url.getText().toString().trim(),model.getText().toString().trim(),token.getText().toString().trim(),retain.isChecked());
    h.prefs.edit().putInt("readerWindow",n).apply();token.setText("");sheet[0].dismiss();after.run();
   }catch(Exception e){error.setVisibility(View.VISIBLE);error.setText("请检查 HTTPS 完整地址、模型名、密钥和窗口（4096–2000000）。换地址须重填密钥。");}
  });h.primary(save);form.addView(save);
  if(!prefs.endpoint().isEmpty())form.addView(h.action("清除本机配置",()->h.new PaperSheet().setTitle("清除阅读助手配置和密钥？").setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->{
   try{prefs.clear();h.prefs.edit().remove("readerWindow").apply();sheet[0].dismiss();}catch(Exception e){h.msg("清除失败");}
  }).show()));
  sheet[0]=h.new PaperSheet().setTitle("阅读助手 · 模型 API").setView(form).show();
 }
 static void page(Home h){
  StringBuilder text=new StringBuilder();
  if(h.board!=null)for(Board.Hit hit:h.board.hits)if(hit.value!=null)text.append(hit.value).append('\n');
  if(text.length()==0){h.msg("暂时没有可读文字，请等待加载或先识别并选词");return;}
  open(h,text.toString(),"第 "+(h.page+1)+" 页 · 可提取文字");
 }
 static void linked(Home h,JSONArray layout,int index){
  StringBuilder text=new StringBuilder();
  for(int i=0;i<layout.length();i++){
   JSONObject block=layout.optJSONObject(i);if(block==null||block.optInt("page")!=index)continue;
   String sig=block.optString("signature");if(sig.startsWith("text:"))text.append(sig.substring(5)).append('\n');
  }
  if(text.toString().trim().isEmpty()){h.msg("没有可提取文字，请先选取段落");return;}
  open(h,text.toString(),"第 "+(index+1)+" 页 · 可提取文字");
 }
 static void open(Home h,String text,String scope){
  if(h.isFinishing()||h.isDestroyed()||text.trim().isEmpty())return;
  new ReaderAI(h,text,scope).show();
 }
 final Home h;final String scope;
 final Dialog panel;final LinearLayout thread;final ScrollView scroll;
 final TextView status,send;final EditText input;
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 ReaderContext context;
 int generation;boolean busy;
 ReaderAI(Home h,String source,String scope){
  this.h=h;this.scope=scope;context=new ReaderContext(source,window(h));
  panel=new Dialog(h);panel.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout shell=h.box(1);shell.setBackground(h.round(h.sheet(),20));shell.setPadding(h.dp(12),h.dp(10),h.dp(12),h.dp(10));
  LinearLayout head=h.box(0);TextView title=h.label("阅读助手",19);title.setTypeface(h.serif());h.cell(head,title);
  head.addView(h.action("设置",()->{if(!busy)settings(h,()->{reset();describe();});}));
  head.addView(h.action("关闭",panel::dismiss));shell.addView(head);
  status=h.label("",13);status.setTextColor(h.gray());status.setMaxLines(2);shell.addView(status);
  TextView ref=h.label(scope+"  ·  "+ReaderContext.clip(source,80),14);ref.setMaxLines(3);ref.setBackground(h.round(h.tint(),12));ref.setTextColor(h.onTint());
  ref.setOnClickListener(v->h.new PaperSheet().setTitle(scope).setMessage(source).show());shell.addView(ref);
  scroll=new ScrollView(h);thread=h.box(1);scroll.addView(thread);h.fill(shell,scroll);
  input=field(h,"就这段文字提问","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setMaxLines(3);
  HorizontalScrollView shortcuts=new HorizontalScrollView(h);shortcuts.setHorizontalScrollBarEnabled(false);LinearLayout row=h.box(0);shortcuts.addView(row);
  String[] labels={"AI 翻译","解释","总结","清空对话"};
  String[] prompts={"翻译引用原文，英语译成中文，中文译成英文。保留术语，不添加解释。","用通俗的中文解释引用原文，说明关键术语。","用中文简要总结引用原文的核心观点。"};
  for(int i=0;i<labels.length;i++){int k=i;row.addView(h.action(labels[i],()->{if(busy)return;if(k==3){reset();describe();return;}input.setText(prompts[k]);input.setSelection(input.length());}));}
  shell.addView(shortcuts);
  LinearLayout composer=h.box(0);h.cell(composer,input);send=h.action("发送",this::prepare);h.primary(send);composer.addView(send);shell.addView(composer);
  panel.setContentView(shell);panel.setOnDismissListener(d->{generation++;worker.shutdownNow();context.history.clear();});
 }
 void describe(){
  PaperModelClient.Credentials cfg=keys(h);
  status.setText(cfg.endpoint().isEmpty()?"设置 API 后即可提问 · 关闭即清除对话":cfg.model()+" · "+android.net.Uri.parse(cfg.endpoint()).getHost()+" · 关闭即清除对话");
 }
 void show(){
  describe();Window w=panel.getWindow();w.setBackgroundDrawable(new ColorDrawable(0));
  w.setGravity(h.wide()?Gravity.END:Gravity.BOTTOM);w.setDimAmount(.12f);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  panel.show();int height=h.getResources().getDisplayMetrics().heightPixels;
  w.setLayout(h.wide()?h.dp(392):-1,h.wide()?-1:Math.min(height,Math.max(h.dp(420),height*2/3)));
 }
 void reset(){generation++;context=new ReaderContext(context.reference,window(h));thread.removeAllViews();}
 void prepare(){
  if(busy)return;
  String question=input.getText().toString().trim();if(question.isEmpty()){input.requestFocus();h.msg("请输入问题或选择快捷指令");return;}
  PaperModelClient.Config config;
  try{config=keys(h).load();}catch(Exception ex){settings(h,()->{reset();describe();});return;}
  try{
   boolean translate=question.startsWith("翻译引用原文");
   ReaderContext.Plan plan=context.plan(question,translate);
   StringBuilder preview=new StringBuilder(config.endpoint+"\n"+config.model+" · 输出上限 "+plan.output+" tokens\n");
   if(plan.shortened)preview.append("引用过长，仅发送首尾节选。\n");
   for(int i=1;i<plan.messages.length();i++){
    JSONObject item=plan.messages.getJSONObject(i);
    preview.append("\n").append("assistant".equals(item.getString("role"))?"上次回答\n":"").append(item.getString("content")).append("\n");
   }
   h.new PaperSheet().setTitle("确认发送内容").setMessage(preview.toString()).setNegativeButton("返回修改",null).setPositiveButton("发送",(d,w)->{
    if(panel.isShowing()&&!busy)request(config,plan,question);
   }).show();
  }catch(IllegalArgumentException e){h.msg(e.getMessage());}catch(Exception e){h.msg("无法准备请求");}
 }
 void request(PaperModelClient.Config cfg,ReaderContext.Plan plan,String q){
  int ticket=++generation;busy=true;input.setEnabled(false);send.setEnabled(false);status.setText("正在回答 · "+cfg.model);
  worker.execute(()->{
   try{
    String answer=ReaderContext.call(cfg,plan,PaperModelClient::https);
    h.runOnUiThread(()->{
     if(!restore(ticket))return;
     context.remember(q,answer);input.setText("");
     TextView query=h.label(q,15);query.setTextColor(h.onTint());query.setBackground(h.round(h.tint(),14));thread.addView(query);
     TextView reply=h.label(answer,16);reply.setTextIsSelectable(true);reply.setLineSpacing(h.dp(4),1);thread.addView(reply);
     thread.addView(h.action("复制回答",()->WordTools.copy(h,answer)));
     while(thread.getChildCount()>36)thread.removeViews(0,3);
     scroll.post(()->scroll.scrollTo(0,query.getTop()));describe();
    });
   }catch(Exception e){h.runOnUiThread(()->{if(restore(ticket))status.setText("未收到回答，请检查网络、API 地址、密钥及模型后重试");});}
  });
 }
 boolean restore(int ticket){
  if(ticket!=generation||!panel.isShowing()||h.isDestroyed())return false;
  busy=false;input.setEnabled(true);send.setEnabled(true);return true;
 }
}
