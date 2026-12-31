package studio.paper.workspace;
import android.app.Dialog;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import org.json.*;
import java.util.*;
import static studio.paper.workspace.Mcp.obj;

final class PageOrganizer extends RecyclerView.Adapter<PageOrganizer.Row>{
 final PageActions owner;
 final Home h;
 final List<JSONObject> rows=new ArrayList<>();
 final Set<String> selected=new HashSet<>();
 final boolean bin;
 final String parent;
 Dialog dialog;
 TextView submit;
 ItemTouchHelper helper;
 boolean busy;
 PageOrganizer(PageActions a,String parent,boolean bin){owner=a;h=a.h;this.parent=parent;this.bin=bin;}
 void open(){
  h.work.execute(()->{try{
   synchronized(PaperEditor.class){
    Mcp.Library lib=owner.lib;JSONArray docs=PaperEditor.Document.list(lib.root);
    for(int i=0;i<docs.length();i++){
     JSONObject d=docs.getJSONObject(i);String id=d.getString("document_id");
     if(lib.excluded(d)||lib.trashed(id)!=bin||!bin&&!parent.equals(d.optString("parent_id")))continue;
     rows.add(obj("document_id",id,"expected_revision",d.getLong("revision"),"expected_order",lib.prefs.getInt(lib.key(id)+"order",d.optInt("sort_order")),"label",lib.prefs.getString(lib.key(id)+"name",d.optString("title"))));
    }
    rows.sort(Comparator.comparingInt(d->d.optInt("expected_order")));
   }
   h.runOnUiThread(()->{if(owner.active())show();});
  }catch(Exception e){h.runOnUiThread(()->h.msg("无法加载页面"));}});
 }
 void show(){
  if(rows.isEmpty()){h.msg(bin?"本库页面回收站为空":"此层暂无页面");return;}
  dialog=new Dialog(h);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout panel=h.box(1);panel.setBackground(h.round(h.sheet(),20));panel.setPadding(h.dp(16),h.dp(10),h.dp(16),h.dp(12));
  TextView head=h.label(bin?"页面回收站":"整理同级页面",21);head.setTypeface(h.serif());head.setAccessibilityHeading(true);panel.addView(head);
  TextView hint=h.label(bin?"勾选要恢复的页面，已删除的父页需一并恢复。":"拖动右侧手柄排序。勾选页面可批量移入回收站，包含子页。",14);hint.setTextColor(h.gray());panel.addView(hint);
  RecyclerView rv=new RecyclerView(h);rv.setLayoutManager(new LinearLayoutManager(h));rv.setAdapter(this);
  helper=new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP|ItemTouchHelper.DOWN,0){
   public boolean isLongPressDragEnabled(){return false;}
   public void onSwiped(RecyclerView.ViewHolder v,int dir){}
   public boolean onMove(RecyclerView view,RecyclerView.ViewHolder a,RecyclerView.ViewHolder b){
    int from=a.getBindingAdapterPosition(),to=b.getBindingAdapterPosition();if(from<0||to<0||busy||!selected.isEmpty())return false;
    rows.add(to,rows.remove(from));notifyItemMoved(from,to);return true;
   }
  });
  if(!bin)helper.attachToRecyclerView(rv);
  panel.addView(rv,-1,Math.min(h.dp(rows.size()*76),h.getResources().getDisplayMetrics().heightPixels/2));
  LinearLayout bar=h.box(0);bar.addView(h.action("取消",dialog::dismiss));
  submit=h.action("",this::confirm);h.cell(bar,submit);panel.addView(bar,-1,-2);update();
  h.showSheet(dialog,panel);
 }
 void update(){
  submit.setText(selected.isEmpty()?(bin?"请选择页面":"保存排序"):(bin?"恢复 ":"移入回收站 ")+selected.size());
  submit.setEnabled(!busy&&(!bin||!selected.isEmpty()));submit.setTextColor(!bin&&!selected.isEmpty()?h.red():submit.isEnabled()?h.blue():h.gray());
 }
 void confirm(){
  if(!owner.active()){dialog.dismiss();h.msg("页面列表已更新，请重新打开");return;}
  if(bin||selected.isEmpty()){apply();return;}
  Set<String> group=new HashSet<>(selected);
  ArrayDeque<String> queue=new ArrayDeque<>(group);
  while(!queue.isEmpty()){
   String current=queue.remove();for(Shelf.Entry e:owner.shelf.books.get(owner.lib.scope))if(current.equals(e.parent)&&group.add(e.id))queue.add(e.id);
  }
  h.popup("含子页共 "+group.size()+" 页，移入回收站？",new String[]{"确认移入回收站"},i->{selected.addAll(group);apply();});
 }
 void apply(){
  if(busy||!owner.active())return;
  busy=true;update();dialog.setCancelable(false);
  final String action=bin?"restore":selected.isEmpty()?"order":"trash";
  JSONArray items=new JSONArray();
  try{
   for(JSONObject row:rows)if(selected.isEmpty()||selected.contains(row.optString("document_id"))){
    JSONObject item=PaperEditor.copy(row);item.remove("label");items.put(item);
   }
   if(action.equals("trash"))for(Shelf.Entry e:owner.shelf.all)if(selected.contains(e.id)&&!e.parent.equals(parent))
    items.put(obj("document_id",e.id,"expected_revision",e.revision));
  }catch(Exception e){dialog.dismiss();h.msg("页面信息不完整");return;}
  h.work.execute(()->{
   String message;
   try{
    JSONObject result=PageBatch.apply(owner.lib,obj("action",action,"items",items,"operation_id",UUID.randomUUID().toString()));
    message=result.optInt("changed_count")>0?"已更新 "+items.length()+" 页":"未更改，请检查草稿、父页或刷新后重试";
   }catch(Exception e){message="未完成，请检查页面范围，每批最多 500 页";}
   String feedback=message;h.runOnUiThread(()->{dialog.dismiss();if(!h.isDestroyed()){h.msg(feedback);h.refreshLibraries();}});
  });
 }
 static final class Row extends RecyclerView.ViewHolder{
  final TextView text,handle;
  Row(View layout,TextView text,TextView handle){super(layout);this.text=text;this.handle=handle;}
 }
 public int getItemCount(){return rows.size();}
 public Row onCreateViewHolder(ViewGroup parent,int type){
  LinearLayout line=h.box(0);line.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
  TextView text=h.label("",16);text.setMaxLines(2);h.cell(line,text);
  TextView handle=h.label("≡",23);handle.setGravity(Gravity.CENTER);handle.setTextColor(h.gray());
  if(!bin)line.addView(handle,h.dp(52),h.dp(56));
  Row row=new Row(line,text,handle);
  handle.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&!busy&&selected.isEmpty())helper.startDrag(row);return true;});
  return row;
 }
 public void onBindViewHolder(Row row,int pos){
  JSONObject d=rows.get(pos);String id=d.optString("document_id"),name=d.optString("label");boolean checked=selected.contains(id);
  row.text.setText((checked?"✓  ":"○  ")+name);row.text.setTextColor(checked?h.onTint():h.ink());h.touch(row.text,checked?h.tint():0,12);
  row.text.setSelected(checked);row.handle.setContentDescription("拖动排序 · "+name);
  row.text.setOnClickListener(v->{if(!busy){if(!selected.add(id))selected.remove(id);notifyDataSetChanged();update();}});
 }
}
