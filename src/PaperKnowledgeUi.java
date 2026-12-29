package studio.paper.workspace;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Native knowledge browser, never stores its own copy of the authoritative block content. */
final class PaperKnowledgeUi {
 interface OpenSource {void open(JSONObject anchor)throws Exception;}
 final Activity a;final PaperKnowledge k;final OpenSource opener;
 Dialog dialog; LinearLayout body,rows; EditText query,tag; String mode="table";
 final LinkedHashSet<String> selection=new LinkedHashSet<>();
 PaperKnowledgeUi(Activity a,PaperKnowledge k,OpenSource opener){this.a=a;this.k=k;this.opener=opener;}
 static void show(Activity a,PaperKnowledge k,OpenSource opener){new PaperKnowledgeUi(a,k,opener).show();}
 int dp(int n){return (int)(n*a.getResources().getDisplayMetrics().density+.5f);}
 interface Job{void run()throws Exception;}
 void run(Job j){try{j.run();}catch(Exception e){Toast.makeText(a,"操作失败："+e.getMessage(),Toast.LENGTH_LONG).show();}}
 LinearLayout col(){LinearLayout x=new LinearLayout(a);x.setOrientation(LinearLayout.VERTICAL);x.setPadding(dp(12),dp(8),dp(12),dp(8));return x;}
 TextView label(String s){TextView t=new TextView(a);t.setText(s);t.setTextSize(16);t.setPadding(0,dp(8),0,dp(8));return t;}
 EditText field(String hint,String value){EditText e=new EditText(a);e.setHint(hint);e.setText(value);return e;}
 void btn(LinearLayout parent,String title,Job j){Button b=new Button(a);b.setText(title);b.setMinHeight(dp(48));b.setOnClickListener(v->run(j));parent.addView(b,new LinearLayout.LayoutParams(-1,-2));}
 void prompt(String title,String old,Value callback){
  EditText e=field(title,old);new AlertDialog.Builder(a).setTitle(title).setView(e).setPositiveButton("保存",(d,w)->run(()->callback.take(e.getText().toString()))).setNegativeButton("取消",null).show();
 }
 interface Value{void take(String s)throws Exception;}
 void show(){run(()->{
  dialog=new Dialog(a);dialog.setTitle("知识库");
  body=col();ScrollView sc=new ScrollView(a);sc.addView(body);dialog.setContentView(sc);
  query=field("搜索正文","");tag=field("标签筛选","");body.addView(query);body.addView(tag);
  btn(body,"查找",()->{mode="table";refresh();});
  btn(body,"视图：表格 / 大纲 / 看板 / 日历 / 关系图",()->new AlertDialog.Builder(a).setItems(new String[]{"表格","大纲","看板","日历","关系图"},(d,n)->run(()->{mode=new String[]{"table","outline","board","calendar","graph"}[n];refresh();})).show());
  btn(body,"快速笔记",()->prompt("正文","",s->{k.note(s);refresh();}));
  btn(body,"学习笔记模板",()->prompt("正文","# 知识点\n\n- 规则：\n- 例题：\n- 题眼：",s->{k.note(s);refresh();}));
  btn(body,"每日笔记",()->{String date=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date());prompt("每日笔记","# "+date,s->{JSONObject b=k.note(s);k.property(PaperKnowledge.id(b),"date",date);refresh();});});
  btn(body,"合并所选为摘录卡",()->prompt("标题","",s->{k.compose(s,new ArrayList<>(selection));selection.clear();refresh();}));
  btn(body,"到期复习",()->review());
  btn(body,"导出到期复习卡 CSV",()->{String data=k.exportCards(System.currentTimeMillis());Intent send=new Intent(Intent.ACTION_SEND);send.setType("text/csv");send.putExtra(Intent.EXTRA_TEXT,data);a.startActivity(Intent.createChooser(send,"导出复习卡"));});
  rows=col();body.addView(rows);refresh();dialog.show();dialog.getWindow().setLayout(-1,-1);
 });}
 void refresh()throws Exception{
  rows.removeAllViews();
  if(mode.equals("graph")){JSONArray g=k.graph();if(g.length()==0){rows.addView(label("暂无关联"));return;}rows.addView(new GraphView(g),new LinearLayout.LayoutParams(-1,dp(480)));return;}
  JSONArray rr=mode.equals("table")?k.search(query.getText().toString(),tag.getText().toString(),200):k.view(mode);
  if(rr.length()==0)rows.addView(label("没有内容"));
  String group=null;
  for(int i=0;i<rr.length();i++){
   JSONObject b=rr.getJSONObject(i);String id=PaperKnowledge.id(b),text=b.optString("text");
   String newGroup=b.optString("group_name","");
   if(!newGroup.isEmpty()&&!newGroup.equals(group)){rows.addView(label("▾ "+newGroup));group=newGroup;}
   CheckBox check=new CheckBox(a);check.setText(text.length()>180?text.substring(0,180)+"…":text);check.setChecked(selection.contains(id));check.setOnCheckedChangeListener((v,c)->{if(c)selection.add(id);else selection.remove(id);});rows.addView(check);
   btn(rows,"打开 · "+id.substring(0,Math.min(8,id.length())),()->detail(id));
  }
 }
 void detail(String id)throws Exception{
  JSONObject b=k.block(id);LinearLayout c=col();c.addView(label(b.optString("text")));JSONArray t=k.tags(id),p=k.properties(id);c.addView(label("标签 "+t));c.addView(label("属性 "+p));
  btn(c,"编辑正文",()->prompt("正文",b.optString("text"),s->{k.edit(id,b.getLong("revision"),s);refresh();}));
  btn(c,"加标签",()->prompt("标签","",s->{k.tag(id,s);refresh();}));
  btn(c,"删除标签",()->prompt("标签","",s->{k.untag(id,s);refresh();}));
  btn(c,"设置属性（看板用 status、日历用 date）",()->prompt("属性名","status",name->prompt("属性值","",value->{k.property(id,name,value);refresh();})));
  btn(c,"移至所选父块（未选回顶层）",()->{String parent=selection.isEmpty()?null:selection.iterator().next();if(selection.size()>1||id.equals(parent))throw new IllegalArgumentException("请选择唯一其他父块");prompt("排序位置","0",pos->{k.move(id,parent,Integer.parseInt(pos),b.getLong("revision"));refresh();});});
  btn(c,"拆分为两个派生块（保留原块）",()->prompt("拆分字符位置","",offset->{k.split(id,Integer.parseInt(offset));refresh();}));
  btn(c,"嵌入所选内容",()->{for(String to:new ArrayList<>(selection))if(!id.equals(to))k.link(id,to,"embed");refresh();});
  btn(c,"链接所选",()->{for(String to:new ArrayList<>(selection))if(!id.equals(to))k.link(id,to,"reference");refresh();});
  JSONArray links=k.relations(id);c.addView(label("双向链接 / 嵌入"));
  for(int i=0;i<links.length();i++){JSONObject l=links.getJSONObject(i);String from=l.getString("from_id"),to=l.getString("to_id"),kind=l.getString("kind");String other=id.equals(from)?to:from;if("embed".equals(kind)&&id.equals(from))c.addView(label(l.optString("target_text")));btn(c,l.getString("direction")+" · "+l.optString("target_text"),()->detail(other));btn(c,"解除该关联",()->{k.unlink(from,to,kind);refresh();});}
  JSONArray src=k.sources(id);c.addView(label("原文出处："+src.length()));
  for(int i=0;i<src.length();i++){JSONObject anchor=src.getJSONObject(i);btn(c,"来源 "+(i+1)+" · "+anchor.optString("original"),()->{if(opener==null)throw new IllegalStateException("原文打开接口尚未连接");dialog.dismiss();opener.open(anchor);});}
  btn(c,"创建复习卡",()->prompt("提示面（当前正文为答案）","",s->k.reviewCard(id,s,System.currentTimeMillis())));
  ScrollView sc=new ScrollView(a);sc.addView(c);new AlertDialog.Builder(a).setTitle("内容块").setView(sc).setPositiveButton("关闭",null).show();
 }
 void review()throws Exception{
  JSONArray due=k.due(System.currentTimeMillis());if(due.length()==0){Toast.makeText(a,"没有到期复习卡",Toast.LENGTH_SHORT).show();return;}
  JSONObject card=due.getJSONObject(0);new AlertDialog.Builder(a).setTitle(card.getString("prompt")).setMessage("回想答案后点击查看").setPositiveButton("查看答案",(d,w)->run(()->new AlertDialog.Builder(a).setTitle("答案："+card.getString("answer")).setItems(new String[]{"忘记 · 0","困难 · 2","一般 · 3","简单 · 5"},(di,n)->run(()->{k.grade(card.getString("block_id"),new int[]{0,2,3,5}[n],System.currentTimeMillis(),UUID.randomUUID().toString());review();})).setNegativeButton("结束",null).show())).setNegativeButton("结束",null).show();
 }
 final class GraphView extends View{
  final JSONArray links; final ArrayList<String> ids=new ArrayList<>();final Paint paint=new Paint(3);final Map<String,String> names=new HashMap<>();
  GraphView(JSONArray links)throws Exception{super(a);this.links=links;LinkedHashSet<String> all=new LinkedHashSet<>();for(int i=0;i<links.length();i++){JSONObject l=links.getJSONObject(i);all.add(l.getString("from_id"));all.add(l.getString("to_id"));}ids.addAll(all);for(String id:ids){String s=k.block(id).optString("text");names.put(id,s.length()>12?s.substring(0,12)+"…":s);}setContentDescription("关联图，点节点打开");}
  float x(int i){return (float)(getWidth()/2.+Math.max(0,getWidth()/2.-dp(60))*Math.cos(2*Math.PI*i/ids.size()));}
  float y(int i){return (float)(getHeight()/2.+Math.max(0,getHeight()/2.-dp(36))*Math.sin(2*Math.PI*i/ids.size()));}
  protected void onDraw(Canvas c){super.onDraw(c);paint.setColor(0xff8793a5);paint.setStrokeWidth(dp(1));for(int i=0;i<links.length();i++){JSONObject l=links.optJSONObject(i);int from=ids.indexOf(l.optString("from_id")),to=ids.indexOf(l.optString("to_id"));if(from>=0&&to>=0)c.drawLine(x(from),y(from),x(to),y(to),paint);}for(int i=0;i<ids.size();i++){paint.setColor(0xff2768b7);c.drawCircle(x(i),y(i),dp(12),paint);paint.setTextSize(dp(12));paint.setColor(0xff202020);c.drawText(names.get(ids.get(i)),Math.max(0,x(i)-dp(34)),y(i)+dp(26),paint);}}
  public boolean onTouchEvent(android.view.MotionEvent e){if(e.getAction()==MotionEvent.ACTION_UP){for(int i=0;i<ids.size();i++)if(Math.hypot(e.getX()-x(i),e.getY()-y(i))<dp(22)){final String id=ids.get(i);run(()->detail(id));performClick();break;}}return true;}
  public boolean performClick(){return super.performClick();}
 }
}
