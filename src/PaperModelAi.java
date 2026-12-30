package studio.paper.workspace;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.*;
import android.text.InputType;
import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/** Model selection is one optional intake route; no automatic model uploads. */
final class PaperModelAi {
 static void show(Home h){
  if(h.intake==null||!h.intake.available()){h.msg("请先打开已入库原件");return;}
  PaperModelClient.Credentials cfg=new PaperModelClient.Credentials(h);
  new AlertDialog.Builder(h).setTitle("模型 API 筛选").setItems(new String[]{"使用已保存的 API","设置 HTTPS API / 模型","清除 API 配置及密钥"},(d,i)->{
   if(i==0){try{chooseScope(h,cfg.load());}catch(Exception e){settings(h,cfg);}}
   else if(i==1)settings(h,cfg);
   else new AlertDialog.Builder(h).setTitle("清除模型 API 配置？").setMessage("只删除本机模型配置和密钥，不修改文档或草稿。").setNegativeButton("取消",null).setPositiveButton("清除",(a,b)->{try{cfg.clear();h.msg("模型配置已清除");}catch(Exception e){h.msg("无法清除配置");}}).show();
  }).show();
 }
 static EditText input(Context c,String hint,String text,int type){
  EditText field=new EditText(c);field.setHint(hint);field.setContentDescription(hint);field.setMinHeight(Math.round(48*c.getResources().getDisplayMetrics().density));field.setInputType(type);field.setText(text);return field;
 }
 static void settings(Home h,PaperModelClient.Credentials cfg){
  LinearLayout l=new LinearLayout(h);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(h.dp(20),h.dp(8),h.dp(20),h.dp(8));
  EditText endpoint=input(h,"https://api.example.com/v1/chat/completions",cfg.endpoint(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
  EditText model=input(h,"模型名称",cfg.model(),InputType.TYPE_CLASS_TEXT);
  EditText token=input(h,"API token（可为空）","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  token.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
  CheckBox keep=new CheckBox(h);keep.setText("留空时保留已有密钥（同一 API 地址）");keep.setChecked(cfg.hasToken());keep.setEnabled(cfg.hasToken());
  l.addView(endpoint);l.addView(model);l.addView(token);l.addView(keep);
  AlertDialog dialog=new AlertDialog.Builder(h).setTitle("模型 API（可选）").setView(h.scrollForm(l)).setNegativeButton("取消",null).setPositiveButton("保存并继续",null).create();
  dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{PaperModelClient.Config saved=cfg.save(endpoint.getText().toString(),model.getText().toString(),token.getText().toString(),keep.isChecked());token.setText("");dialog.dismiss();chooseScope(h,saved);}
   catch(Exception e){h.msg("配置无效：检查 HTTPS 地址、模型和密钥；换地址时不得复用旧密钥");}
  }));dialog.show();
 }
 static void chooseScope(Home h,PaperModelClient.Config cfg){
  if(h.intake==null||!h.intake.available()){h.msg("请先打开原件");return;}
  final int page=h.page;final String version=h.intake.versionId,workspace=h.intake.workspaceId;
  new AlertDialog.Builder(h).setTitle("选择上传范围（第 "+(page+1)+" 页）").setItems(new String[]{"本页所有已识别的词","本页已手动选中的词（仅建议，不删除原草稿）"},(d,i)->{
   if(!same(h,workspace,version,page)){h.msg("页面已改变，请重选");return;}
   EditText idea=input(h,"例如：筛出非谓语动词或陌生单词","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
   new AlertDialog.Builder(h).setTitle("本次筛选要求").setView(idea).setNegativeButton("取消",null).setPositiveButton("查看发送内容",(a,b)->prepare(h,cfg,workspace,version,page,i==1,idea.getText().toString())).show();
  }).show();
 }
 static boolean same(Home h,String w,String v,int page){return !h.isFinishing()&&!h.isDestroyed()&&h.intake!=null&&h.intake.available()&&v.equals(h.intake.versionId)&&w.equals(h.intake.workspaceId)&&page==h.page;}
 private static String fingerprint(JSONArray rows)throws Exception{
  byte[] hash=MessageDigest.getInstance("SHA-256").digest(rows.toString().getBytes(StandardCharsets.UTF_8));return android.util.Base64.encodeToString(hash,android.util.Base64.NO_WRAP);
 }
 static final class Snapshot {
  final String workspace,version,pageHash,sourceHash;
  final int page;final long revision;
  final JSONArray candidates;
  final Set<String> manual;
  Snapshot(String workspace,String version,int page,String pageHash,String sourceHash,long revision,JSONArray candidates,Set<String> manual){
   this.workspace=workspace;this.version=version;this.page=page;this.pageHash=pageHash;this.sourceHash=sourceHash;this.revision=revision;this.candidates=candidates;this.manual=manual;
  }
  String text(String id)throws Exception{for(int i=0;i<candidates.length();i++){JSONObject x=candidates.getJSONObject(i);if(id.equals(x.getString("id")))return x.getString("text");}throw new IllegalArgumentException("unknown candidate");}
 }
 static Snapshot capture(PaperStore store,String workspace,String version,int page,long revision,JSONArray selected,boolean selectedOnly)throws Exception{
  JSONObject source=store.getVersion(version);
  if(!workspace.equals(source.getString("workspace_id"))||page<0||page>=source.getInt("page_count"))throw new SecurityException("scope");
  JSONArray rows=store.listFragments(version,page),candidate=new JSONArray();
  Set<String> manual=new HashSet<>();if(selected!=null)for(int i=0;i<selected.length();i++)manual.add(selected.getString(i));
  for(int i=0;i<rows.length();i++){
   JSONObject row=rows.getJSONObject(i);String id=row.getString("fragment_id");if(selectedOnly&&!manual.contains(id))continue;
   candidate.put(Mcp.obj("id",WorkspaceMcp.identifier(id),"text",row.getString("original_text")));
  }
  if(candidate.length()==0)throw new IllegalArgumentException("empty recognized scope");
  if(candidate.length()>800||candidate.toString().getBytes(StandardCharsets.UTF_8).length>PaperModelClient.MAX_REQUEST-10000)throw new IllegalArgumentException("scope too large");
  return new Snapshot(workspace,version,page,fingerprint(rows),source.getString("sha256"),revision,candidate,manual);
 }
 static void verify(PaperStore store,Snapshot snap)throws Exception{
  JSONObject source=store.getVersion(snap.version);
  if(!snap.workspace.equals(source.getString("workspace_id"))||!snap.sourceHash.equals(source.getString("sha256"))||!snap.pageHash.equals(fingerprint(store.listFragments(snap.version,snap.page))))throw new IllegalStateException("source or recognition batch changed");
 }
 private static final class ScopedHost implements PaperWorkspaceBackend.Host {
  final Home h;final String w,v;final int page;final PaperAgentHost delegate;
  ScopedHost(Home h,String w,String v,int page){this.h=h;this.w=w;this.v=v;this.page=page;delegate=new PaperAgentHost(h,w,v);}
  void check(){if(!same(h,w,v,page))throw new SecurityException("page scope changed");}
  public JSONArray selectedIds()throws Exception{check();return delegate.selectedIds();}
  public void confirm(String id,String title,JSONObject preview,Runnable approve,Runnable reject)throws Exception{
   check();delegate.confirm(id,title,preview,()->{if(same(h,w,v,page))approve.run();else reject.run();},reject);
  }
  public JSONObject recognizePage(String version,int page)throws Exception{throw new UnsupportedOperationException("model route does not invoke OCR");}
  public JSONObject approveSelection(JSONObject result)throws Exception{return delegate.approveSelection(result);}
  public JSONObject approveAttachment(JSONObject args)throws Exception{throw new UnsupportedOperationException();}
  public JSONObject approveExport(JSONObject args)throws Exception{throw new UnsupportedOperationException();}
  public void revoked(){delegate.revoked();}
 }
 static void prepare(Home h,PaperModelClient.Config cfg,String w,String version,int page,boolean selectedOnly,String instruction){
  if(!same(h,w,version,page)||instruction.trim().isEmpty()||instruction.length()>1000){h.msg("页面已改变或筛选要求无效");return;}
  h.msg("正在准备授权范围…");
  new Thread(()->{
   WorkspaceMcp grant=null;
   try{
    PaperStore store=h.intake.store;ScopedHost host=new ScopedHost(h,w,version,page);
    PaperWorkspaceBackend backend=new PaperWorkspaceBackend(store,w,version,host);
    grant=new WorkspaceMcp(backend,w,version,true);
    JSONObject current=grant.call("get_selection",Mcp.obj("limit",1));
    Snapshot snapshot=capture(store,w,version,page,current.getLong("revision"),host.selectedIds(),selectedOnly);
    verify(store,snapshot);final WorkspaceMcp ready=grant;
    h.runOnUiThread(()->{
     if(!same(h,w,version,page)){ready.close();h.msg("页面已改变");return;}
     preview(h,cfg,instruction.trim(),snapshot,ready);
    });grant=null;
   }catch(Exception e){h.runOnUiThread(()->h.msg("本页没有可发送的识别结果，或范围过大。请先识别或缩小选区。"));}
   finally{if(grant!=null)grant.close();}
  },"Paper-model-preview").start();
 }
 private static void preview(Home h,PaperModelClient.Config cfg,String instruction,Snapshot snap,WorkspaceMcp grant){
  try{
   StringBuilder content=new StringBuilder("发送到：").append(cfg.endpoint).append("\n模型：").append(cfg.model).append("\n第 ").append(snap.page+1).append(" 页，").append(snap.candidates.length()).append(" 个词。\n只发送下方 ID、文字及筛选要求；不发送 PDF、图片、文件名或其他页。\n\n筛选要求：").append(instruction).append("\n\n");
   for(int i=0;i<snap.candidates.length();i++){JSONObject row=snap.candidates.getJSONObject(i);content.append(row.getString("id")).append("｜").append(row.getString("text")).append("\n");}
   ScrollView scroll=new ScrollView(h);TextView details=new TextView(h);details.setText(content.toString());details.setTextIsSelectable(true);details.setPadding(h.dp(20),h.dp(12),h.dp(20),h.dp(12));scroll.addView(details);
   new AlertDialog.Builder(h).setTitle("确认本次网络上传").setView(scroll).setNegativeButton("取消",(d,i)->grant.close()).setOnCancelListener(d->grant.close()).setPositiveButton("确认发送",(d,i)->send(h,cfg,instruction,snap,grant)).show();
  }catch(Exception e){grant.close();h.msg("无法显示完整发送范围");}
 }
 private static void send(Home h,PaperModelClient.Config cfg,String instruction,Snapshot snap,WorkspaceMcp grant){
  if(!same(h,snap.workspace,snap.version,snap.page)){grant.close();h.msg("页面已改变；未发送");return;}
  AtomicBoolean cancelled=new AtomicBoolean(false);
  AlertDialog loading=new AlertDialog.Builder(h).setTitle("模型筛选中").setMessage("已授权的本页词语将发送到指定 API。取消只停止使用结果，不能收回已发送信息。").setNegativeButton("取消",(d,i)->{cancelled.set(true);grant.close();}).setOnCancelListener(d->{cancelled.set(true);grant.close();}).create();loading.show();
  new Thread(()->{
   try{
    verify(h.intake.store,snap);
    if(cancelled.get()||!same(h,snap.workspace,snap.version,snap.page))throw new IllegalStateException("page changed");
    JSONObject current=grant.call("get_selection",Mcp.obj("limit",1));if(current.getLong("revision")!=snap.revision)throw new IllegalStateException("batch changed");
    JSONArray candidates=PaperModelClient.request(cfg,snap.candidates,instruction);
    verify(h.intake.store,snap);
    h.runOnUiThread(()->{loading.dismiss();if(cancelled.get()||!same(h,snap.workspace,snap.version,snap.page)){grant.close();return;}review(h,instruction,snap,candidates,grant);});
   }catch(Exception e){grant.close();h.runOnUiThread(()->{loading.dismiss();if(!cancelled.get())h.msg("模型请求失败，或页面/识别批次已变化；未修改任何草稿");});}
  },"Paper-model-http").start();
 }
 private static void review(Home h,String instruction,Snapshot snap,JSONArray result,WorkspaceMcp grant){
  try{
   ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();ArrayList<String> reasons=new ArrayList<>();
   int already=0;
   for(int i=0;i<result.length();i++){
    JSONObject row=result.getJSONObject(i);String id=row.getString("id");
    if(snap.manual.contains(id)){already++;continue;}
    ids.add(id);reasons.add(row.getString("reason"));labels.add(snap.text(id)+"\n理由："+row.getString("reason"));
   }
   if(ids.isEmpty()){grant.close();h.msg(already>0?"模型结果已在手动草稿，未重复添加":"模型未选出候选，草稿不变");return;}
   boolean[] checked=new boolean[ids.size()];Arrays.fill(checked,true);
   new AlertDialog.Builder(h).setTitle("人工复核（已有手动草稿保持不变）").setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,i,on)->checked[i]=on).setNegativeButton("取消",(d,i)->grant.close()).setOnCancelListener(d->grant.close()).setPositiveButton("提出所选草稿",(d,i)->{
    JSONArray picked=new JSONArray();StringBuilder reason=new StringBuilder("模型筛选；用户复核。要求：").append(instruction);
    for(int n=0;n<ids.size();n++)if(checked[n]){picked.put(ids.get(n));if(reason.length()+reasons.get(n).length()<3500)reason.append("\n").append(ids.get(n)).append("：").append(reasons.get(n));}
    if(picked.length()==0){grant.close();h.msg("已取消选取");return;}apply(h,snap,picked,reason.toString(),grant);
   }).show();
  }catch(Exception e){grant.close();h.msg("模型结果无法复核，未修改草稿");}
 }
 private static void apply(Home h,Snapshot snap,JSONArray ids,String reason,WorkspaceMcp grant){
  if(!same(h,snap.workspace,snap.version,snap.page)){grant.close();h.msg("页面已改变，未修改草稿");return;}
  new Thread(()->{
   try{
    verify(h.intake.store,snap);
    if(!same(h,snap.workspace,snap.version,snap.page))throw new IllegalStateException("page changed");
    JSONObject current=grant.call("get_selection",Mcp.obj("limit",1));if(current.getLong("revision")!=snap.revision)throw new IllegalStateException("batch changed");
    // Preserve anything manually selected while the model was running as well.
    JSONArray selectedNow=new PaperAgentHost(h,snap.workspace,snap.version).selectedIds();Set<String> already=new HashSet<>();for(int n=0;n<selectedNow.length();n++)already.add(selectedNow.getString(n));
    JSONArray remaining=new JSONArray();for(int n=0;n<ids.length();n++)if(!already.contains(ids.getString(n)))remaining.put(ids.getString(n));
    if(remaining.length()==0){h.runOnUiThread(()->h.msg("这些候选已手动选中，不重复添加"));return;}
    String op=UUID.randomUUID().toString();
    JSONObject response=grant.call("propose_selection",Mcp.obj("operation_id",op,"expected_revision",snap.revision,"candidate_ids",remaining,"reason",reason));
    String state=response.getString("state");
    for(int i=0;i<600&&Arrays.asList("pending","applying").contains(state);i++){
     Thread.sleep(200);state=grant.call("change_status",Mcp.obj("operation_id",op)).getString("state");
    }
    final String outcome=state;h.runOnUiThread(()->h.msg("applied".equals(outcome)?"已按原文创建可人工修改的草稿":"没有提交完成，请重新核对"));
   }catch(Exception e){h.runOnUiThread(()->h.msg("识别范围发生变化或提交失败；未自动覆盖手动草稿"));}
   finally{grant.close();}
  },"Paper-model-apply").start();
 }
}
