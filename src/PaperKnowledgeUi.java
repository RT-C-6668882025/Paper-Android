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
 interface OpenEditor {void open(String title,JSONArray confirmedIds)throws Exception;}
 final Activity a;final PaperKnowledge k;final OpenSource opener;final OpenEditor editor;
 final Calendar month=Calendar.getInstance();String sort="updated";
 Dialog dialog; AlertDialog entryDialog,viewPicker,detailDialog,reviewDialog,dateDialog; EditText entryField; LinearLayout body,rows; EditText query,tag; String mode="table";
 final LinkedHashSet<String> selection=new LinkedHashSet<>();
 PaperKnowledgeUi(Activity a,PaperKnowledge k,OpenSource opener,OpenEditor editor){this.a=a;this.k=k;this.opener=opener;this.editor=editor;}
 static void show(Activity a,PaperKnowledge k,OpenSource opener){new PaperKnowledgeUi(a,k,opener,null).show();}
 static void show(Activity a,PaperKnowledge k,OpenSource opener,OpenEditor editor){new PaperKnowledgeUi(a,k,opener,editor).show();}
 int dp(int n){return (int)(n*a.getResources().getDisplayMetrics().density+.5f);}
 interface Job{void run()throws Exception;}
 void run(Job j){try{j.run();}catch(Exception e){Toast.makeText(a,"操作失败："+e.getMessage(),Toast.LENGTH_LONG).show();}}
 LinearLayout col(){LinearLayout x=new LinearLayout(a);x.setOrientation(LinearLayout.VERTICAL);x.setPadding(dp(12),dp(8),dp(12),dp(8));return x;}
 TextView label(String s){TextView t=new TextView(a);t.setText(s);t.setTextSize(16);t.setPadding(0,dp(8),0,dp(8));return t;}
 EditText field(String hint,String value){EditText e=new EditText(a);e.setHint(hint);e.setText(value);return e;}
 void btn(LinearLayout parent,String title,Job j){Button b=new Button(a);b.setText(title);b.setMinHeight(dp(48));b.setOnClickListener(v->run(j));parent.addView(b,new LinearLayout.LayoutParams(-1,-2));}
 void prompt(String title,String old,Value callback){
  EditText e=field(title,old);entryField=e;AlertDialog d=new AlertDialog.Builder(a).setTitle(title).setView(e).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
  entryDialog=d;d.show();
  d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
   try{callback.take(e.getText().toString());d.dismiss();}
   catch(Exception error){e.setError(String.valueOf(error.getMessage()));}
  });
 }
 interface Value{void take(String s)throws Exception;}
 void show(){run(()->{
  dialog=new Dialog(a);dialog.setTitle("知识库");
  body=col();ScrollView sc=new ScrollView(a);sc.addView(body);dialog.setContentView(sc);
  query=field("搜索正文、标签、属性、来源","");tag=field("标签筛选","");body.addView(query);body.addView(tag);
  btn(body,"查找",()->{mode="table";refresh();});
  btn(body,"重建搜索索引",()->{k.rebuildIndex();mode="table";refresh();});
  btn(body,"来源文档树 / 笔记目录",()->{mode="documents";refresh();});
  btn(body,"视图：表格 / 大纲 / 看板 / 日历 / 关系图",()->viewPicker=new AlertDialog.Builder(a).setItems(new String[]{"表格","大纲","看板","日历","关系图"},(d,n)->run(()->{mode=new String[]{"table","outline","board","calendar","graph"}[n];refresh();})).show());
  btn(body,"快速笔记",()->prompt("正文","",s->{k.note(s);refresh();}));
  btn(body,"学习笔记模板",()->prompt("正文","# 知识点\n\n- 规则：\n- 例题：\n- 题眼：",s->{k.note(s);refresh();}));
  btn(body,"每日笔记",()->{String date=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date());prompt("每日笔记","# "+date,s->{JSONObject b=k.note(s);k.property(PaperKnowledge.id(b),"date",date);refresh();});});
  btn(body,"合并所选为摘录卡",()->prompt("标题","",s->{k.compose(s,new ArrayList<>(selection));selection.clear();refresh();}));
  btn(body,"所选内容 → 复习讲义",()->prompt("讲义标题","复习讲义",title->{JSONArray ids=new JSONArray(selection);if(editor!=null){dialog.dismiss();editor.open(title,ids);}else send(k.handoff(title,new ArrayList<>(selection)).getString("markdown"),"text/markdown");}));
  btn(body,"导出所选溯源包（JSON + Markdown正文）",()->prompt("讲义标题","复习资料",title->send(k.provenanceBundle(title,new ArrayList<>(selection)).toString(2),"application/json")));
  btn(body,"到期复习",()->review());
  btn(body,"导出 WordTok 复习卡 · Agent MCP",()->prompt("词库名称","Paper 复习",name->{List<String> ids=new ArrayList<>(selection);if(ids.isEmpty()){JSONArray cards=k.reviewCards();for(int i=0;i<cards.length();i++)ids.add(cards.getJSONObject(i).getString("block_id"));}send(k.wordTokPayload(name,ids,UUID.randomUUID().toString()).toString(2),"application/json");}));
  btn(body,"导出 WordTok 复习卡 · App 粘贴导入",()->{List<String> ids=new ArrayList<>(selection);if(ids.isEmpty()){JSONArray cards=k.reviewCards();for(int i=0;i<cards.length();i++)ids.add(cards.getJSONObject(i).getString("block_id"));}send(k.wordTokImportCards("Paper 复习",ids,UUID.randomUUID().toString()).toString(2),"text/plain");});
  btn(body,"导出知识元数据（不含原件）",()->send(k.backupMetadata().toString(2),"application/json"));
  btn(body,"恢复知识元数据",()->prompt("粘贴备份 JSON（仅恢复相同块版本；冲突拒绝）","",json->{k.restoreMetadata(new JSONObject(json));refresh();}));
  btn(body,"导出到期复习卡 CSV",()->{String data=k.exportCards(System.currentTimeMillis());Intent send=new Intent(Intent.ACTION_SEND);send.setType("text/csv");send.putExtra(Intent.EXTRA_TEXT,data);a.startActivity(Intent.createChooser(send,"导出复习卡"));});
  rows=col();body.addView(rows);refresh();dialog.show();dialog.getWindow().setLayout(-1,-1);
 });}
 void refresh()throws Exception{
  rows.removeAllViews();
  if(mode.equals("documents")){showDocuments();return;}
  if(mode.equals("graph")){JSONArray g=k.graph();if(g.length()==0){rows.addView(label("暂无关联"));return;}if(g.length()<=200)rows.addView(new GraphView(g),new LinearLayout.LayoutParams(-1,dp(480)));else rows.addView(label("关联过多，请从下方节点打开"));
   LinkedHashSet<String> nodes=new LinkedHashSet<>();for(int i=0;i<g.length();i++){JSONObject edge=g.getJSONObject(i);nodes.add(edge.getString("from_id"));nodes.add(edge.getString("to_id"));}for(String node:nodes)btn(rows,k.block(node).optString("text"),()->detail(node));return;}
  JSONArray rr=mode.equals("table")?k.search(query.getText().toString(),tag.getText().toString(),200):k.view(mode);
  if(mode.equals("table")){table(rr);return;}if(mode.equals("calendar")){calendar(rr);return;}if(mode.equals("board")){board(rr);return;}
  outline(rr);
 }
 void showDocuments()throws Exception{
  JSONObject tree=k.documentTree();JSONArray docs=tree.getJSONArray("documents"),notes=tree.getJSONArray("notes");
  rows.addView(label("原件文档 / 不可变版本"));
  if(docs.length()==0)rows.addView(label("尚无受管原件"));
  for(int i=0;i<docs.length();i++){
   JSONObject source=docs.getJSONObject(i);LinearLayout versions=collapsible(rows,source.getString("name"),false);JSONArray v=source.getJSONArray("versions");
   for(int j=0;j<v.length();j++){
    JSONObject version=v.getJSONObject(j);String hash=version.getString("sha256");LinearLayout excerpts=collapsible(versions,version.getString("name")+" · "+version.getInt("page_count")+"页 · "+hash.substring(0,Math.min(12,hash.length())),false);
    JSONArray items=version.getJSONArray("excerpts");if(items.length()==0)excerpts.addView(label("该版本尚无已确认摘录"));
    for(int k0=0;k0<items.length();k0++){JSONObject b=items.getJSONObject(k0);checkRow(excerpts,b,1);JSONObject anchor=k.store.getAnchor(b.getString("anchor_id"));
     btn(excerpts,"跳转原件 · 第 "+(anchor.getInt("page")+1)+" 页 · "+anchor.getString("original_text"),()->goSource(anchor));}
   }
  }
  rows.addView(label("人工笔记 / 目录"));
  if(notes.length()==0)rows.addView(label("尚无人工笔记"));
  HashMap<String,LinearLayout> folders=new HashMap<>();folders.put("",rows);
  for(int i=0;i<notes.length();i++){
   JSONObject b=notes.getJSONObject(i);String path="",folder=b.getString("folder");
   for(String name:folder.split("/")){String parent=path;path=path.isEmpty()?name:path+"/"+name;if(!folders.containsKey(path))folders.put(path,collapsible(folders.get(parent),name,true));}
   checkRow(folders.get(path),b,1);
  }
 }
 LinearLayout collapsible(LinearLayout parent,String title,boolean expanded){
  LinearLayout child=col();child.setPadding(dp(12),0,0,0);child.setVisibility(expanded?View.VISIBLE:View.GONE);
  Button heading=new Button(a);heading.setText((expanded?"▾ ":"▸ ")+title);heading.setMinHeight(dp(44));
  heading.setOnClickListener(v->{boolean open=child.getVisibility()!=View.VISIBLE;child.setVisibility(open?View.VISIBLE:View.GONE);heading.setText((open?"▾ ":"▸ ")+title);});
  parent.addView(heading,new LinearLayout.LayoutParams(-1,-2));parent.addView(child);return child;
 }
 void goSource(JSONObject anchor)throws Exception{
  if(opener==null)throw new IllegalStateException("原文打开接口尚未连接");
  if(detailDialog!=null)detailDialog.dismiss();dialog.dismiss();opener.open(anchor);
 }
 void send(String text,String mime)throws Exception{
  if(text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>700000)throw new IllegalArgumentException("分享内容过大，请按块分批导出");
  Intent i=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT,text);a.startActivity(Intent.createChooser(i,"分享"));
 }
 void checkRow(LinearLayout holder,JSONObject b,int depth)throws Exception{
  String id=PaperKnowledge.id(b),text=b.optString("text");LinearLayout line=new LinearLayout(a);line.setPadding(dp(Math.min(10,depth)*18),0,0,0);
  CheckBox check=new CheckBox(a);check.setContentDescription("选择内容");check.setChecked(selection.contains(id));check.setOnCheckedChangeListener((v,c)->{if(c)selection.add(id);else selection.remove(id);});line.addView(check);
  TextView caption=label(text.length()>160?text.substring(0,160)+"…":text);caption.setMinHeight(dp(48));caption.setOnClickListener(v->run(()->detail(id)));line.addView(caption,new LinearLayout.LayoutParams(0,-2,1));holder.addView(line);
 }
 void outline(JSONArray rr)throws Exception{
  HashMap<String,ArrayList<JSONObject>> children=new HashMap<>();Set<String> all=new HashSet<>();
  for(int i=0;i<rr.length();i++)all.add(PaperKnowledge.id(rr.getJSONObject(i)));
  for(int i=0;i<rr.length();i++){JSONObject b=rr.getJSONObject(i);String p=b.optString("parent_id","");if(!all.contains(p))p="";children.computeIfAbsent(p,c->new ArrayList<>()).add(b);}
  renderBranch("",0,children,new HashSet<>());
 }
 void renderBranch(String parent,int depth,Map<String,ArrayList<JSONObject>> children,Set<String> seen)throws Exception{
  List<JSONObject> kids=children.get(parent);if(kids==null)return;
  for(JSONObject b:kids){String id=PaperKnowledge.id(b);if(seen.add(id)){checkRow(rows,b,depth);renderBranch(id,depth+1,children,seen);}}
 }
 String prop(String id,String name)throws Exception{
  JSONArray p=k.properties(id);for(int n=0;n<p.length();n++){JSONObject row=p.getJSONObject(n);if(name.equals(row.optString("name")))return row.optString("value");}return "";
 }
 void table(JSONArray rr)throws Exception{
  final ArrayList<JSONObject> items=new ArrayList<>();final Map<String,String> statuses=new HashMap<>(),dates=new HashMap<>();
  for(int n=0;n<rr.length();n++){JSONObject b=rr.getJSONObject(n);String id=PaperKnowledge.id(b);items.add(b);statuses.put(id,prop(id,"status"));dates.put(id,prop(id,"date"));}
  if("text".equals(sort))items.sort(Comparator.comparing(b->b.optString("text")));
  if("status".equals(sort))items.sort(Comparator.comparing(b->statuses.get(PaperKnowledge.id(b))));
  if("date".equals(sort))items.sort(Comparator.comparing(b->dates.get(PaperKnowledge.id(b))));
  btn(rows,"排序："+sort,()->new AlertDialog.Builder(a).setItems(new String[]{"最近修改","正文","状态","日期"},(d,n)->run(()->{sort=new String[]{"updated","text","status","date"}[n];refresh();})).show());
  HorizontalScrollView hsv=new HorizontalScrollView(a);TableLayout grid=new TableLayout(a);hsv.addView(grid);rows.addView(hsv);
  TableRow head=new TableRow(a);for(String v:new String[]{"正文 / 打开","状态","日期","选择"})head.addView(label(v));grid.addView(head);
  for(JSONObject b:items){String id=PaperKnowledge.id(b),text=b.optString("text");TableRow row=new TableRow(a);TextView content=label(text.length()>180?text.substring(0,180)+"…":text);content.setWidth(dp(260));content.setOnClickListener(v->run(()->detail(id)));row.addView(content);
   TextView status=label(statuses.get(id).isEmpty()?"未设置":statuses.get(id));status.setMinWidth(dp(105));status.setOnClickListener(v->prompt("看板状态",statuses.get(id),x->{k.property(id,"status",x);refresh();}));row.addView(status);
   TextView date=label(dates.get(id).isEmpty()?"设置日期":dates.get(id));date.setMinWidth(dp(125));date.setOnClickListener(v->datePicker(id));row.addView(date);
   CheckBox select=new CheckBox(a);select.setContentDescription("选择条目");select.setChecked(selection.contains(id));select.setOnCheckedChangeListener((v,c)->{if(c)selection.add(id);else selection.remove(id);});row.addView(select);grid.addView(row);}
 }
 void board(JSONArray rr)throws Exception{
  LinkedHashMap<String,List<JSONObject>> groups=new LinkedHashMap<>();
  for(int i=0;i<rr.length();i++){JSONObject b=rr.getJSONObject(i);groups.computeIfAbsent(b.optString("group_name","未设置"),g->new ArrayList<>()).add(b);}
  HorizontalScrollView hsv=new HorizontalScrollView(a);LinearLayout columns=new LinearLayout(a);hsv.addView(columns);rows.addView(hsv);
  for(Map.Entry<String,List<JSONObject>> group:groups.entrySet()){
   LinearLayout column=col();column.setBackgroundColor(0xff30445f);columns.addView(column,new LinearLayout.LayoutParams(dp(250),-2));
   TextView name=label(group.getKey()+" · "+group.getValue().size());name.setTextColor(Color.WHITE);column.addView(name);
   column.setOnDragListener((v,e)->{if(e.getAction()==DragEvent.ACTION_DROP){Object state=e.getLocalState();if(state instanceof String)run(()->{k.property((String)state,"status",group.getKey());refresh();});}return true;});
   for(JSONObject b:group.getValue()){String id=PaperKnowledge.id(b);LinearLayout card=col();card.setBackgroundColor(Color.WHITE);column.addView(card,new LinearLayout.LayoutParams(-1,-2));TextView caption=label(b.optString("text"));caption.setTextColor(Color.BLACK);caption.setOnClickListener(v->run(()->detail(id)));caption.setOnLongClickListener(v->v.startDragAndDrop(ClipData.newPlainText("block",id),new View.DragShadowBuilder(v),id,0));card.addView(caption);
    btn(card,"移动到…",()->prompt("目标状态",group.getKey(),to->{k.property(id,"status",to);refresh();}));}
  }
 }
 String dateString(Calendar c){return new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(c.getTime());}
 void datePicker(String id){Calendar now=Calendar.getInstance();new DatePickerDialog(a,(v,y,m,d)->run(()->{Calendar c=Calendar.getInstance();c.set(y,m,d);k.property(id,"date",dateString(c));refresh();}),now.get(Calendar.YEAR),now.get(Calendar.MONTH),now.get(Calendar.DAY_OF_MONTH)).show();}
 void calendar(JSONArray rr)throws Exception{
  btn(rows,"‹ 上月",()->{month.add(Calendar.MONTH,-1);refresh();});rows.addView(label(new java.text.SimpleDateFormat("yyyy 年 MM 月",Locale.ROOT).format(month.getTime())));btn(rows,"下月 ›",()->{month.add(Calendar.MONTH,1);refresh();});
  HashMap<String,List<JSONObject>> byDate=new HashMap<>();for(int i=0;i<rr.length();i++){JSONObject b=rr.getJSONObject(i);byDate.computeIfAbsent(b.optString("group_name"),x->new ArrayList<>()).add(b);}
  TableLayout grid=new TableLayout(a);grid.setStretchAllColumns(true);rows.addView(grid);TableRow weekdays=new TableRow(a);for(String day:new String[]{"日","一","二","三","四","五","六"})weekdays.addView(label(day));grid.addView(weekdays);
  Calendar cursor=(Calendar)month.clone();cursor.set(Calendar.DAY_OF_MONTH,1);cursor.add(Calendar.DAY_OF_MONTH,1-cursor.get(Calendar.DAY_OF_WEEK));int activeMonth=month.get(Calendar.MONTH);
  for(int w=0;w<6;w++){TableRow row=new TableRow(a);for(int n=0;n<7;n++){final String date=dateString(cursor);final List<JSONObject> day=byDate.getOrDefault(date,Collections.emptyList());TextView cell=label(cursor.get(Calendar.MONTH)==activeMonth?(cursor.get(Calendar.DAY_OF_MONTH)+(day.isEmpty()?"":"\n"+day.size()+"项")):"");cell.setMinHeight(dp(58));cell.setGravity(Gravity.CENTER);cell.setBackgroundColor(day.isEmpty()?0xffdddddd:0xffaac9ef);cell.setTextColor(Color.BLACK);if(cursor.get(Calendar.MONTH)==activeMonth)cell.setOnClickListener(v->run(()->showDate(date,day)));row.addView(cell,new TableRow.LayoutParams(0,-2,1));cursor.add(Calendar.DAY_OF_MONTH,1);}grid.addView(row);}
 }
 void showDate(String date,List<JSONObject> day)throws Exception{
  LinearLayout c=col();for(JSONObject b:day)btn(c,b.optString("text"),()->detail(PaperKnowledge.id(b)));
  btn(c,"新建当天笔记",()->prompt(date,"# "+date,s->{JSONObject b=k.note(s);k.property(PaperKnowledge.id(b),"date",date);refresh();}));
  btn(c,"将所选块安排在当天",()->{for(String id:selection)k.property(id,"date",date);refresh();});dateDialog=new AlertDialog.Builder(a).setTitle(date).setView(c).setPositiveButton("关闭",null).show();
 }
 void detail(String id)throws Exception{
  if(detailDialog!=null)detailDialog.dismiss();
  JSONObject b=k.block(id);LinearLayout c=col();c.addView(label(b.optString("text")));JSONArray t=k.tags(id),p=k.properties(id);c.addView(label("标签 "+t));c.addView(label("属性 "+p));
  btn(c,"编辑正文",()->prompt("正文",b.optString("text"),s->{k.edit(id,b.getLong("revision"),s);refresh();detail(id);}));
  btn(c,"加标签",()->prompt("标签","",s->{k.tag(id,s);refresh();detail(id);}));
  btn(c,"删除标签",()->prompt("标签","",s->{k.untag(id,s);refresh();detail(id);}));
  btn(c,"移动人工笔记至目录",()->prompt("目录（用 / 分隔）",prop(id,"folder"),folder->{k.setFolder(id,folder);refresh();detail(id);}));
  btn(c,"设置属性（看板用 status、日历用 date）",()->prompt("属性名","status",name->prompt("属性值","",value->{k.property(id,name,value);refresh();detail(id);})));
  btn(c,"移至所选父块（未选回顶层）",()->{String parent=selection.isEmpty()?null:selection.iterator().next();if(selection.size()>1||id.equals(parent))throw new IllegalArgumentException("请选择唯一其他父块");prompt("排序位置","0",pos->{k.move(id,parent,Integer.parseInt(pos),b.getLong("revision"));refresh();detail(id);});});
  btn(c,"拆分为两个派生块（保留原块）",()->prompt("拆分字符位置","",offset->{k.split(id,Integer.parseInt(offset));refresh();detail(id);}));
  btn(c,"嵌入所选内容",()->{for(String to:new ArrayList<>(selection))if(!id.equals(to))k.link(id,to,"embed");refresh();detail(id);});
  btn(c,"链接所选",()->{for(String to:new ArrayList<>(selection))if(!id.equals(to))k.link(id,to,"reference");refresh();detail(id);});
  JSONArray links=k.relations(id);c.addView(label("双向链接 / 嵌入"));
  for(int i=0;i<links.length();i++){JSONObject l=links.getJSONObject(i);String from=l.getString("from_id"),to=l.getString("to_id"),kind=l.getString("kind");String other=id.equals(from)?to:from;if("embed".equals(kind)&&id.equals(from))c.addView(label(l.optString("target_text")));btn(c,l.getString("direction")+" · "+l.optString("target_text"),()->detail(other));btn(c,"解除该关联",()->{k.unlink(from,to,kind);refresh();detail(id);});}
  JSONArray src=k.sources(id);c.addView(label("原文出处："+src.length()));
  for(int i=0;i<src.length();i++){JSONObject anchor=src.getJSONObject(i);btn(c,"来源 "+(i+1)+" · "+anchor.optString("original_text"),()->goSource(anchor));}
  btn(c,"创建复习卡",()->prompt("提示面（当前正文为答案）","",s->k.reviewCard(id,s,System.currentTimeMillis())));
  ScrollView sc=new ScrollView(a);sc.addView(c);detailDialog=new AlertDialog.Builder(a).setTitle("内容块").setView(sc).setPositiveButton("关闭",null).show();
 }
 void review()throws Exception{
  JSONArray due=k.due(System.currentTimeMillis());if(due.length()==0){Toast.makeText(a,"没有到期复习卡",Toast.LENGTH_SHORT).show();return;}
  JSONObject card=due.getJSONObject(0);reviewDialog=new AlertDialog.Builder(a).setTitle(card.getString("prompt")).setMessage("回想答案后点击查看").setPositiveButton("查看答案",(d,w)->run(()->reviewDialog=new AlertDialog.Builder(a).setTitle("答案："+card.getString("answer")).setItems(new String[]{"忘记 · 0","困难 · 2","一般 · 3","简单 · 5"},(di,n)->run(()->{k.grade(card.getString("block_id"),new int[]{0,2,3,5}[n],System.currentTimeMillis(),UUID.randomUUID().toString());review();})).setNegativeButton("结束",null).show())).setNegativeButton("结束",null).show();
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
